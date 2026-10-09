package dev.vfyjxf.cloudlib.uitest.agent;

import org.jspecify.annotations.Nullable;

/**
 * The in-process JVM debugger behind the {@code /debug/*} HTTP routes: JDI breakpoints and
 * watchpoints on this very JVM, a stored stack-and-locals snapshot per hit, and Minecraft-side
 * value trackers that ride the client tick instead of the debugger.
 *
 * <p><b>Two halves with different requirements.</b> Breakpoints, watchpoints and event snapshots
 * need a debugger transport, which the JVM only offers when it was launched with one (see
 * {@link #attach()}); value trackers are plain reflection over the client's own objects and work
 * whether or not a session is attached. Every call that needs a session answers
 * {@link AgentErrors#notRunning} while there is none.
 *
 * <p><b>Threading.</b> Unlike the rest of the agent service, these calls do not have to run on the
 * Minecraft client thread: the debug session owns a daemon event-reader thread of its own and every
 * method here is safe from the HTTP handler thread. {@link #addTrack} is the exception — it
 * resolves its root against live client state — and the transport hops exactly that one. The
 * reader thread never touches Minecraft and the client thread is never blocked on JDI, which is
 * what keeps {@link #resume()} usable: a held breakpoint on the client thread would otherwise
 * deadlock any call that had to reach it first.
 *
 * <p><b>Suspension.</b> A hit suspends only the thread that hit it
 * ({@code EventRequest.SUSPEND_EVENT_THREAD}) and is released immediately unless the probe asked to
 * hold — suspending every thread, or holding the client thread, would stall the render loop the
 * whole surface depends on.
 */
public interface DebugService {

    /**
     * Connects a JDI session to the JDWP listener this JVM was launched with, and starts the event
     * reader. Idempotent: an already attached session is reported back unchanged.
     *
     * @return {@code {attached, jdwpPort}}, or {@link AgentErrors#internal} naming the launch flag
     *     when no listener is configured or reachable
     */
    AgentResult attach();

    /** Disconnects the session, deleting every probe request and forgetting every recorded event. */
    AgentResult detach();

    /**
     * Whether a session is attached, the JDWP port it is on, and the current breakpoints,
     * watchpoints and trackers.
     */
    AgentResult status();

    /**
     * Registers a breakpoint on {@code className}, either at a source {@code line} or at the first
     * location of a {@code method} — exactly one of the two.
     *
     * @param hold {@code true} to keep the hitting thread suspended until {@link #resume()},
     *     {@code false} to capture the snapshot and release it immediately
     * @return {@code {id, state}}, where {@code state} is {@code PENDING} while the class is not
     *     loaded yet, {@code ARMED} once its location is bound, and {@code FAILED} (with an
     *     {@code error} member) when the class did load but could not be resolved
     */
    AgentResult addBreakpoint(String className, @Nullable Integer line, @Nullable String method, boolean hold);

    /**
     * Deletes one breakpoint and its requests.
     *
     * @return the remaining breakpoints, or {@link AgentErrors#notFound} for an unknown id
     */
    AgentResult removeBreakpoint(int id);

    /** Every registered breakpoint with its state. */
    AgentResult breakpoints();

    /**
     * Registers an access and/or modification watchpoint on a field, on the same
     * pending-until-the-class-loads terms as {@link #addBreakpoint}.
     *
     * @return {@code {id, state}}, or {@link AgentErrors#badRequest} when neither {@code access}
     *     nor {@code modify} is set
     */
    AgentResult addWatchpoint(String className, String field, boolean access, boolean modify);

    /**
     * Deletes one watchpoint and its requests.
     *
     * @return the remaining watchpoints, or {@link AgentErrors#notFound} for an unknown id
     */
    AgentResult removeWatchpoint(int id);

    /** Every registered watchpoint with its state. */
    AgentResult watchpoints();

    /**
     * The recorded events with a sequence number above {@code after}, oldest first.
     *
     * @return {@code {events, latestSeq}}
     */
    AgentResult events(long after, int limit);

    /**
     * The stored hit snapshot of one event: probe, thread, location and the top frames with their
     * locals, exactly as captured when the hit happened.
     *
     * @return the snapshot, or {@link AgentErrors#notFound} when no such event is stored
     */
    AgentResult frames(long eventSeq);

    /** Releases every thread held by a {@code hold} probe. */
    AgentResult resume();

    /**
     * Registers a tick-polled value tracker: once per client tick the {@code root} object is
     * resolved, {@code path} is walked over it, and any change to the ending value is appended to
     * the event log.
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
    AgentResult addTrack(String name, String root, String path, boolean fieldOnly);

    /**
     * Removes one tracker.
     *
     * @return {@code {name, removed}}, or {@link AgentErrors#notFound} for an unknown name
     */
    AgentResult removeTrack(String name);

    /** Every registered tracker. */
    AgentResult tracks();
}
