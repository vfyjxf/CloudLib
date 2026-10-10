package dev.vfyjxf.cloudlib.uitest.agent.expose;

import dev.vfyjxf.cloudlib.uitest.agent.AgentErrors;
import dev.vfyjxf.cloudlib.uitest.agent.AgentHttpServer;
import dev.vfyjxf.cloudlib.uitest.agent.AgentResult;
import dev.vfyjxf.cloudlib.uitest.agent.AgentRoutesProvider;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServices;
import org.jspecify.annotations.Nullable;

/**
 * The {@code /expose} namespace of the agent debug surface: what the client's expose sessions are
 * right now, and how the values they carry moved.
 *
 * <p><b>Why this namespace exists.</b> An expose session's ask, its offer, the generation its mirror
 * was built under and the value each granted channel holds are spread over the client runtime's own
 * bookkeeping, and the frames that move them are gone by the time a caller looks. Debugging a
 * subscription therefore needs two observations the game itself never prints: a snapshot of the live
 * sessions, and a history of the values that actually changed.
 *
 * <p><b>Two routes, two threads.</b> {@code GET /expose/sessions} reads the live sessions and the
 * values in their handles, so it hops onto the client thread like every other route that touches the
 * client. {@code GET /expose/values} reads the change ring alone — a guarded buffer that holds no
 * client object — so it answers on the handler thread, exactly as the debugger's event ring does.
 * Both return the shared envelope, and neither is an error when nothing is there: a client with no
 * world and no session answers an empty {@code sessions} array, and one that never changed a value
 * answers an empty {@code events} array, because "nothing subscribed" is an observation and not a
 * failure.
 *
 * <p><b>Scopes are checked, not applied.</b> Both routes accept the optional {@code scope}/{@code
 * token} pair the whole surface takes, and a caller that names a scope with a missing or wrong token
 * is answered {@code NOT_FOUND} as if it did not exist. What a scope does <em>not</em> do here is
 * partition the answer: the ring is one global history of every session's value changes, and both
 * routes report all of it. That is deliberate — an expose session belongs to the subject it mirrors
 * rather than to a caller, so there is no scope-owned resource to hide, and a ring filtered by scope
 * would have to lie about which changes exist. The pair is accepted so that an adapter can carry it
 * uniformly across the surface.
 */
public final class ExposeRoutes implements AgentRoutesProvider {

    /** The page {@code /expose/values} returns when the caller omits {@code limit}. */
    private static final int defaultLimit = 200;

    @Override
    public void registerRoutes() {
        // The sessions route reads live client state — the session handles and the values in them —
        // so it hops onto the client thread, the only thread those objects may be read on.
        AgentHttpServer.route("GET", "/expose/sessions", (query, body) -> {
            @Nullable
            Integer scope = AgentHttpServer.optionalInt(query, "scope");
            @Nullable
            String token = query.get("token");
            return () -> sessions(scope, token);
        });
        // The change ring is a guarded buffer of rendered strings that holds no client object, so this
        // route answers where it is asked, for the reason /debug/events does.
        AgentHttpServer.routeDirect("GET", "/expose/values", (query, body) -> {
            @Nullable
            Integer scope = AgentHttpServer.optionalInt(query, "scope");
            @Nullable
            String token = query.get("token");
            @Nullable
            String kindId = query.get("kindId");
            long after = AgentHttpServer.optionalLong(query, "after", 0L);
            @Nullable
            Integer requested = AgentHttpServer.optionalInt(query, "limit");
            int limit = requested == null ? defaultLimit : requested;
            return () -> values(scope, token, kindId, after, limit);
        });
    }

    /**
     * The live session snapshot: one entry per session the client holds, each with its subject, where
     * it stands, what it asks for, what it holds and the value every granted channel carries now.
     * A value the client cannot read is explicitly {@code null} rather than absent, so an entry's
     * shape does not depend on whether a value has arrived.
     */
    static AgentResult sessions(@Nullable Integer scope, @Nullable String token) {
        if (!AgentServices.scopes().validate(scope, token)) {
            return scopeNotFound();
        }
        return AgentResult.ok(ExposeSessionWatcher.instance().sessionsData());
    }

    /**
     * The value-change history above the caller's cursor: {@code {seq, tick, kindId, locator,
     * channel, from, to}} per change, oldest first, with {@code limit} clamped to the ring's own
     * bounds and the high-water {@code latestSeq} to hand back as the next {@code after}. The
     * optional {@code kindId} narrows the page to one kind by the rendered id, which is the same
     * string the entries carry.
     */
    static AgentResult values(
        @Nullable Integer scope,
        @Nullable String token,
        @Nullable String kindId,
        long after,
        int limit
    ) {
        if (!AgentServices.scopes().validate(scope, token)) {
            return scopeNotFound();
        }
        return AgentResult.ok(ExposeSessionWatcher.instance().valuesData(kindId, after, limit));
    }

    private static AgentResult scopeNotFound() {
        return AgentResult.error(AgentErrors.notFound, "no such scope, or the scope token does not match");
    }
}
