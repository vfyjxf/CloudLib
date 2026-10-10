package dev.vfyjxf.cloudlib.uitest.agent.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vfyjxf.cloudlib.api.network.payload.PayloadTaps;
import dev.vfyjxf.cloudlib.uitest.agent.AgentHttpServer;
import dev.vfyjxf.cloudlib.uitest.agent.AgentRoutesProvider;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The {@code /net} payload-traffic namespace, registered through the route-provider SPI so it lands
 * without editing {@link AgentHttpServer}.
 *
 * <p><b>The routes.</b> {@code POST /net/tap} registers a subscription in the caller's scope and
 * {@code POST /net/tap/remove} drops one; {@code GET /net/taps} lists the caller's own; {@code GET
 * /net/packets} polls the ring with a sequence cursor and optional type-prefix and direction
 * filters; {@code GET /net/stats} answers the per-type counters. Every route takes the optional
 * {@code scope}/{@code token} pair the debug namespace defined, reads it from the body on a POST and
 * from the query on a GET, and answers the default scope when neither is named — so an unscoped
 * caller works with no session call at all, exactly as {@code /debug} does.
 *
 * <p><b>Why every route is direct.</b> The handler thread may not read client state, and these
 * routes read none: taps and their events live in this namespace's own guarded structures, which are
 * written by the payload seam on whichever network thread delivered the payload and read by the
 * handler here. Nothing on this surface hops onto the client thread, so a client stuck inside a
 * held breakpoint — or simply busy — still answers {@code /net/packets}. The tick an event carries
 * is published by the tick watcher rather than read here, which is what keeps this true; the only
 * route that would need a hop would be one that read the client, and there is none.
 *
 * <p><b>The seam is installed here, once.</b> {@link AgentHttpServer}'s static initialiser discovers
 * this provider exactly once, and its first step installs {@link NetProbe}'s callback into
 * {@link PayloadTaps} — the one global observation point every CloudLib payload passes. Installing
 * it is what turns the feed on; until a tap is registered the callback does nothing but a volatile
 * read, so the harness never pays for a probe nobody asked for.
 */
public final class NetRoutes implements AgentRoutesProvider {

    /** The page {@code /net/packets} returns when the caller omits {@code limit}. */
    private static final int defaultPacketLimit = 200;

    @Override
    public void registerRoutes() {
        NetProbe probe = NetProbe.shared();
        PayloadTaps.set(probe);

        AgentHttpServer.routeDirect("POST", "/net/tap", (query, body) -> {
            JsonObject request = AgentHttpServer.requireJsonObject(body);
            Integer scope = AgentHttpServer.optionalIntField(request, "scope");
            String token = AgentHttpServer.optionalStringField(request, "token");
            List<String> types = typePatterns(request);
            boolean decode = AgentHttpServer.optionalBoolField(request, "decode", false);
            return () -> probe.openTap(scope, token, types, decode);
        });
        AgentHttpServer.routeDirect("POST", "/net/tap/remove", (query, body) -> {
            JsonObject request = AgentHttpServer.requireJsonObject(body);
            Integer scope = AgentHttpServer.optionalIntField(request, "scope");
            String token = AgentHttpServer.optionalStringField(request, "token");
            int id = AgentHttpServer.requireIntField(request, "id");
            return () -> probe.removeTap(scope, token, id);
        });
        AgentHttpServer.routeDirect("GET", "/net/taps", (query, body) -> {
            Integer scope = AgentHttpServer.optionalInt(query, "scope");
            String token = query.get("token");
            return () -> probe.taps(scope, token);
        });
        AgentHttpServer.routeDirect("GET", "/net/packets", (query, body) -> {
            long after = AgentHttpServer.optionalLong(query, "after", 0L);
            Integer requested = AgentHttpServer.optionalInt(query, "limit");
            int limit = requested == null ? defaultPacketLimit : requested;
            String typePrefix = query.get("type");
            PayloadTaps.Direction direction = direction(query);
            Integer scope = AgentHttpServer.optionalInt(query, "scope");
            String token = query.get("token");
            return () -> probe.packets(after, limit, typePrefix, direction, scope, token);
        });
        AgentHttpServer.routeDirect("GET", "/net/stats", (query, body) -> {
            Integer scope = AgentHttpServer.optionalInt(query, "scope");
            String token = query.get("token");
            return () -> probe.stats(scope, token);
        });
    }

    /**
     * The {@code types} field: at least one non-blank pattern. An exact {@code namespace:path} or a
     * pattern ending in {@code *} for a prefix; an absent, empty or non-string array is the route's
     * 400 {@code BAD_REQUEST}, like any other malformed parameter.
     */
    private static List<String> typePatterns(JsonObject request) {
        JsonElement value = request.get("types");
        if (value == null || value.isJsonNull()) {
            throw new AgentHttpServer.BadRequest("missing required field: types");
        }
        if (!value.isJsonArray()) {
            throw new AgentHttpServer.BadRequest("field 'types' is not an array");
        }
        JsonArray array = value.getAsJsonArray();
        List<String> patterns = new ArrayList<>(array.size());
        for (JsonElement element : array) {
            if (element.isJsonNull() || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
                throw new AgentHttpServer.BadRequest("every entry of 'types' must be a string");
            }
            String pattern = element.getAsString();
            if (pattern.isBlank()) {
                throw new AgentHttpServer.BadRequest("every entry of 'types' must be non-blank");
            }
            patterns.add(pattern);
        }
        if (patterns.isEmpty()) {
            throw new AgentHttpServer.BadRequest("field 'types' must name at least one type pattern");
        }
        return patterns;
    }

    /**
     * The optional {@code direction} parameter: the name of one of the seam's directions, or
     * {@code null} when the caller named none. An unknown value is the route's 400 {@code
     * BAD_REQUEST} — a direction that is not one of the two is a malformed request, not a filter
     * that matches nothing.
     */
    private static PayloadTaps.@Nullable Direction direction(Map<String, String> query) {
        String value = query.get("direction");
        if (value == null) {
            return null;
        }
        for (PayloadTaps.Direction candidate : PayloadTaps.Direction.values()) {
            if (candidate.name().equalsIgnoreCase(value)) {
                return candidate;
            }
        }
        throw new AgentHttpServer.BadRequest("parameter 'direction' is not clientbound or serverbound: " + value);
    }
}
