package dev.vfyjxf.cloudlib.uitest.agent.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vfyjxf.cloudlib.api.network.payload.PayloadTaps;
import dev.vfyjxf.cloudlib.uitest.agent.AgentErrors;
import dev.vfyjxf.cloudlib.uitest.agent.AgentResult;
import dev.vfyjxf.cloudlib.uitest.agent.AgentScopes;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServices;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * The payload-traffic probe of the agent surface: the {@code /net} namespace's state and the one
 * callback that fills it.
 *
 * <p><b>What it answers.</b> A caller taps a set of payload types in its scope and gets an event
 * per matching payload, in the ring {@code /net/packets} polls, plus per-type counters from
 * {@code /net/stats}. Both directions of the seam are observed — clientbound payloads and
 * serverbound ones, and in a single-player world the serverbound half runs in this same JVM, so
 * one tap sees a whole round trip: the request the client sent and the answer it got back.
 *
 * <p><b>Where the callback runs, and what that forbids.</b> {@link #onPayload} is called from the
 * seam installed in {@link NetRoutes}, on whichever thread is delivering the payload — the client
 * thread for a clientbound payload, the server thread for a serverbound one — and it must not read
 * any client state, allocate a hop or block. It therefore touches only guarded in-memory
 * structures: the tap registry, the ring, and the renderer, which is handed the payload instance and
 * nothing else. That is also why the tick every event is stamped with comes from
 * {@link NetTickWatcher}'s published value rather than from a live read here.
 *
 * <p><b>When the feed is off.</b> The seam stays installed for the life of the client, but with no
 * tap registered {@link NetTaps#isEmpty()} short-circuits before anything is allocated or recorded,
 * so an unmatched payload costs one volatile read. The ring is not recording at all in that state,
 * which is the property the scenario pins by watching the high-water sequence hold still while real
 * traffic keeps flowing.
 *
 * <p><b>Scopes and cleanup.</b> Scopes come from the shared {@link AgentScopes} registry, so {@code
 * /net} cannot mint an id that collides with the debugger's; every tap is stamped with its owner and
 * every read filters on the caller's, and a call naming a scope without its token — or a tap another
 * scope owns — is answered {@code NOT_FOUND}, exactly as a missing resource is. The probe subscribes
 * a reap listener in its constructor, so a scope that is closed or whose TTL lapses loses its taps
 * and its counters whether or not its caller comes back.
 */
public final class NetProbe implements PayloadTaps.PayloadTap {

    private final NetEventLog log = new NetEventLog();

    private final NetTaps taps = new NetTaps();

    private final AgentScopes scopes;

    /**
     * The probe the harness serves. {@link NetRoutes} installs it as the payload seam when the agent
     * HTTP surface comes up; the tick watcher reads it to publish the tick. It is built eagerly with
     * the shared scope registry, so its reap listener is in place before any route can open a scope.
     */
    private static final NetProbe shared = new NetProbe(AgentServices.scopes());

    /** The process-wide probe. */
    public static NetProbe shared() {
        return shared;
    }

    /**
     * Builds a probe over {@code scopes} and subscribes its cleanup to that registry. The shared
     * probe passes the process-wide registry; a test builds one over its own.
     */
    public NetProbe(AgentScopes scopes) {
        this.scopes = scopes;
        scopes.addReapListener(this::onScopeReaped);
    }

    // region the payload seam

    /**
     * Records one event for every tap that matches the arriving payload. Runs on the delivering
     * network thread and reads no game state: the payload is only rendered, never invoked.
     */
    @Override
    public void onPayload(PayloadTaps.Direction direction, CustomPacketPayload.Type<?> type, Object payload) {
        String typeId = type.id().toString();
        List<NetTaps.Tap> matched = taps.matching(typeId);
        if (matched.isEmpty()) {
            return;
        }
        boolean decoded = false;
        for (NetTaps.Tap tap : matched) {
            if (tap.decode()) {
                decoded = true;
                break;
            }
        }
        JsonElement body = decoded ? NetPayloadRenderer.render(payload) : null;
        for (NetTaps.Tap tap : matched) {
            log.record(direction, typeId, tap.scope(), tap.decode() ? body : null);
        }
    }

    // endregion

    // region /net/tap, /net/tap/remove, /net/taps

    /** Registers one tap in the caller's scope and answers its id, patterns and decode flag. */
    public AgentResult openTap(@Nullable Integer scope, @Nullable String token, List<String> types, boolean decode) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        NetTaps.Tap tap = taps.add(owned, types, decode);
        JsonObject data = new JsonObject();
        data.addProperty("id", tap.id());
        data.add("types", patterns(tap.types()));
        data.addProperty("decode", tap.decode());
        return AgentResult.ok(data);
    }

    /** Removes one tap the caller's scope owns; an id it does not own reads as {@code NOT_FOUND}. */
    public AgentResult removeTap(@Nullable Integer scope, @Nullable String token, int id) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        if (!taps.remove(owned, id)) {
            return AgentResult.error(AgentErrors.notFound, "no tap with id " + id + " in this scope");
        }
        JsonObject data = new JsonObject();
        data.addProperty("id", id);
        data.addProperty("removed", true);
        return AgentResult.ok(data);
    }

    /** Every tap the caller's scope owns — never another scope's, and never a token. */
    public AgentResult taps(@Nullable Integer scope, @Nullable String token) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        JsonArray array = new JsonArray();
        for (NetTaps.Tap tap : taps.list(owned)) {
            JsonObject entry = new JsonObject();
            entry.addProperty("id", tap.id());
            entry.add("types", patterns(tap.types()));
            entry.addProperty("decode", tap.decode());
            array.add(entry);
        }
        JsonObject data = new JsonObject();
        data.add("taps", array);
        return AgentResult.ok(data);
    }

    // endregion

    // region /net/packets, /net/stats

    /**
     * One page of the caller's scope's recorded payloads, filtered by type prefix and direction and
     * cut to the page size.
     */
    public AgentResult packets(
        long after,
        int limit,
        @Nullable String typePrefix,
        PayloadTaps.@Nullable Direction direction,
        @Nullable Integer scope,
        @Nullable String token
    ) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        return AgentResult.ok(log.page(after, limit, owned, typePrefix, direction));
    }

    /** What the caller's scope's taps have seen, counted per payload type. */
    public AgentResult stats(@Nullable Integer scope, @Nullable String token) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        JsonObject data = new JsonObject();
        data.add("counts", log.counts(owned));
        return AgentResult.ok(data);
    }

    // endregion

    /**
     * One client tick: publishes the tick every later event is stamped with. Called by
     * {@link NetTickWatcher} on the client thread, which is the only thread allowed to read the
     * client's own level.
     */
    public void onClientTick() {
        Minecraft minecraft = Minecraft.getInstance();
        log.noteTick(minecraft == null || minecraft.level == null ? -1L : minecraft.level.getGameTime());
    }

    /**
     * The tap registry. Package-private so this namespace's own tests can assert what the reap
     * listener deleted; the HTTP surface reaches it only through the methods above.
     */
    NetTaps tapRegistry() {
        return taps;
    }

    /**
     * The event ring. Package-private for the same reason as {@link #tapRegistry()}: the tests
     * assert the ring's capacity, cursors and scope filters directly.
     */
    NetEventLog eventRing() {
        return log;
    }

    /**
     * The shared registry's call for every scope it reaps, by close or by an expired TTL: it deletes
     * that scope's taps and its counters, so the feed stops observing on its behalf. Runs outside the
     * registry's lock, and only takes this namespace's own.
     */
    private void onScopeReaped(int scopeId) {
        taps.removeByScope(scopeId);
        log.dropScope(scopeId);
    }

    /**
     * Resolves a call's effective scope and checks its token. A call that names no scope, or the
     * default scope, is always accepted; a named scope only while it is open and its token matches,
     * which also refreshes the scope's last-seen stamp.
     *
     * @return the effective scope id, or {@code null} when the call must be answered as
     *     {@code NOT_FOUND}
     */
    private @Nullable Integer scopeOrNull(@Nullable Integer scope, @Nullable String token) {
        if (!scopes.validate(scope, token)) {
            return null;
        }
        return scope == null ? AgentScopes.defaultScope : scope;
    }

    /** The scope answer shared by every route of this namespace. */
    private static AgentResult scopeNotFound() {
        return AgentResult.error(AgentErrors.notFound, "no such scope, or the scope token does not match");
    }

    /** A pattern list as a JSON array, for the tap shapes this class answers. */
    private static JsonArray patterns(List<String> patterns) {
        JsonArray array = new JsonArray();
        for (String pattern : patterns) {
            array.add(pattern);
        }
        return array;
    }
}
