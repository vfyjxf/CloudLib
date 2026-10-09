package dev.vfyjxf.cloudlib.uitest.agent;

import org.jspecify.annotations.Nullable;

/**
 * The in-process JVM debugger behind the {@code /debug/*} HTTP routes: JDI breakpoints and
 * watchpoints on this very JVM, a stored stack-and-locals snapshot per hit, and Minecraft-side
 * value trackers that ride the client tick instead of the debugger.
 *
 * <p><b>Two halves with different requirements.</b> Breakpoints, watchpoints and event snapshots
 * need a debugger transport, which the JVM only offers when it was launched with one (see
 * {@link #attach(Integer, String)}); value trackers are plain reflection over the client's own
 * objects and work whether or not a session is attached. Every call that needs a session answers
 * {@link AgentErrors#notRunning} while there is none.
 *
 * <p><b>Scopes.</b> The debugger is one JVM-wide resource shared by every caller, so a call may
 * name a scope it opened with {@link #openScope(String, Integer)} and prove it with that scope's
 * token. A scoped call registers resources owned by the scope or reads only the scope's own;
 * naming another scope's resource, or the wrong token, reads as absent
 * ({@link AgentErrors#notFound}) rather than as a distinct refusal. A call that names no scope acts
 * in the default scope, which keeps the existing unscoped conversation unchanged. Because the
 * session is shared, {@link #attach(Integer, String)} counts holders and the session is disposed
 * only when the last holder detaches.
 *
 * <p><b>Threading.</b> Unlike the rest of the agent service, these calls do not have to run on the
 * Minecraft client thread: the debug session owns a daemon event-reader thread of its own and every
 * method here is safe from the HTTP handler thread. {@link #addTrack} is the exception — it
 * resolves its root against live client state — and the transport hops exactly that one. The
 * reader thread never touches Minecraft and the client thread is never blocked on JDI, which is
 * what keeps {@link #resume(Integer, String)} usable: a held breakpoint on the client thread would
 * otherwise deadlock any call that had to reach it first.
 *
 * <p><b>Suspension.</b> A hit suspends only the thread that hit it
 * ({@code EventRequest.SUSPEND_EVENT_THREAD}) and is released immediately unless the probe asked to
 * hold — suspending every thread, or holding the client thread, would stall the render loop the
 * whole surface depends on.
 */
public interface DebugService {

    /**
     * Opens a named scope and returns its handle and token. Every later call may pass the scope and
     * token to register into, read from and clean up only that scope.
     *
     * @param name a display name, or {@code null}/blank for {@code "scope-<id>"}
     * @param ttlSeconds how long the scope survives without a call, {@code 0} for never, clamped to
     *     {@code [0, 3600]}; {@code null} for the 600-second default. An expired scope has its
     *     probes and trackers deleted and its attach hold released by the client-tick harvest
     * @return {@code {scope, name, token, ttlSeconds}} — the token is only ever returned here
     */
    AgentResult openScope(@Nullable String name, @Nullable Integer ttlSeconds);

    /**
     * Closes a scope: deletes its probes and trackers and drops its attach hold, disposing the
     * session if it was the last holder.
     *
     * @return {@code {scope, closed:true, probesRemoved, trackersRemoved, attachReleased}}, or
     *     {@link AgentErrors#notFound} for an unknown scope or a mismatched token
     */
    AgentResult closeScope(int scope, @Nullable String token);

    /**
     * Every open named scope with its liveness stamps, resource counts and attach state. The
     * default scope is not listed, and no scope's token is ever rendered.
     *
     * @return {@code {scopes:[{scope, name, createdAtMs, lastSeenAtMs, ttlSeconds, breakpoints,
     *     watchpoints, tracks, attachHeld}]}}
     */
    AgentResult scopes();

    /**
     * Connects a JDI session to the JDWP listener this JVM was launched with, and starts the event
     * reader. Idempotent and reference-counted: an already attached session is reported back
     * unchanged and simply gains {@code scope} as a holder.
     *
     * @return {@code {attached, jdwpPort}}, or {@link AgentErrors#internal} naming the launch flag
     *     when no listener is configured or reachable, or {@link AgentErrors#notFound} for a bad
     *     scope token
     */
    AgentResult attach(@Nullable Integer scope, @Nullable String token);

    /**
     * Releases {@code scope}'s hold on the session, disposing it — and forgetting every recorded
     * event — only once no other scope holds it.
     *
     * @return {@code {attached, detached:true}} where {@code attached} says whether the session
     *     outlived this call, or {@link AgentErrors#notRunning} when there is none or {@code scope}
     *     held nothing
     */
    AgentResult detach(@Nullable Integer scope, @Nullable String token);

    /**
     * Whether a session is attached, the JDWP port it is on, and the current breakpoints,
     * watchpoints and trackers — the latter three only for {@code scope}.
     */
    AgentResult status(@Nullable Integer scope, @Nullable String token);

    /**
     * Registers a breakpoint on {@code className}, either at a source {@code line} or at the first
     * location of a {@code method} — exactly one of the two.
     *
     * @param hold {@code true} to keep the hitting thread suspended until a resume,
     *     {@code false} to capture the snapshot and release it immediately
     * @return {@code {id, state}}, where {@code state} is {@code PENDING} while the class is not
     *     loaded yet, {@code ARMED} once its location is bound, and {@code FAILED} (with an
     *     {@code error} member) when the class did load but could not be resolved
     */
    AgentResult addBreakpoint(
        @Nullable Integer scope,
        @Nullable String token,
        String className,
        @Nullable Integer line,
        @Nullable String method,
        boolean hold
    );

    /**
     * Deletes one breakpoint and its requests.
     *
     * @return the remaining breakpoints of {@code scope}, or {@link AgentErrors#notFound} for an
     *     unknown id or one another scope owns
     */
    AgentResult removeBreakpoint(@Nullable Integer scope, @Nullable String token, int id);

    /** Every breakpoint {@code scope} owns, with its state. */
    AgentResult breakpoints(@Nullable Integer scope, @Nullable String token);

    /**
     * Registers an access and/or modification watchpoint on a field, on the same
     * pending-until-the-class-loads terms as {@link #addBreakpoint}.
     *
     * @return {@code {id, state}}, or {@link AgentErrors#badRequest} when neither {@code access}
     *     nor {@code modify} is set
     */
    AgentResult addWatchpoint(
        @Nullable Integer scope,
        @Nullable String token,
        String className,
        String field,
        boolean access,
        boolean modify
    );

    /**
     * Deletes one watchpoint and its requests.
     *
     * @return the remaining watchpoints of {@code scope}, or {@link AgentErrors#notFound} for an
     *     unknown id or one another scope owns
     */
    AgentResult removeWatchpoint(@Nullable Integer scope, @Nullable String token, int id);

    /** Every watchpoint {@code scope} owns, with its state. */
    AgentResult watchpoints(@Nullable Integer scope, @Nullable String token);

    /**
     * The recorded events {@code scope} owns with a sequence number above {@code after}, oldest
     * first. Events are stamped with their scope, so a poll never sees another scope's history.
     *
     * @return {@code {events, latestSeq}}
     */
    AgentResult events(long after, int limit, @Nullable Integer scope, @Nullable String token);

    /**
     * The stored hit snapshot of one event: probe, thread, location and the top frames with their
     * locals, exactly as captured when the hit happened. An event another scope owns is not
     * readable here.
     *
     * @return the snapshot, or {@link AgentErrors#notFound} when no such event is stored or it
     *     belongs to another scope
     */
    AgentResult frames(long eventSeq, @Nullable Integer scope, @Nullable String token);

    /**
     * Releases held threads. A call naming no scope releases every thread any probe parked — the
     * safety valve that keeps one wedged caller from holding the client forever — while a call
     * naming a scope releases only the threads that scope's probes parked, so the valve is opt-in
     * and a scoped caller cannot free another's.
     *
     * @return {@code {resumed:n}}
     */
    AgentResult resume(@Nullable Integer scope, @Nullable String token);

    /**
     * Registers a tick-polled value tracker: once per client tick the {@code root} object is
     * resolved, {@code path} is walked over it, and any change to the ending value is appended to
     * the event log as an event owned by {@code scope}.
     *
     * <p>The root is evaluated once here, so an unknown root or a path that does not resolve is
     * rejected before the tracker exists.
     *
     * @param root {@code player}, {@code level}, {@code screen}, or {@code entity:<networkId>}
     * @param path dot-separated chain of fields and no-argument getters, {@code ""} for the root
     *     value itself
     * @param fieldOnly {@code true} to resolve the path through declared fields only and never
     *     invoke a getter, which keeps a tracker free of the side effects a lazy or computing getter
     *     would have once per tick
     * @return {@code {name, root, path, fieldOnly}}, or {@link AgentErrors#badRequest} when the root
     *     or path does not resolve
     */
    AgentResult addTrack(
        @Nullable Integer scope,
        @Nullable String token,
        String name,
        String root,
        String path,
        boolean fieldOnly
    );

    /**
     * Removes one tracker {@code scope} owns.
     *
     * @return {@code {name, removed}}, or {@link AgentErrors#notFound} for an unknown name or one
     *     another scope owns
     */
    AgentResult removeTrack(@Nullable Integer scope, @Nullable String token, String name);

    /** Every tracker {@code scope} owns. */
    AgentResult tracks(@Nullable Integer scope, @Nullable String token);
}
