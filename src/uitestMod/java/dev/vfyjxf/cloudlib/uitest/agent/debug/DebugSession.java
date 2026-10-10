package dev.vfyjxf.cloudlib.uitest.agent.debug;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.sun.jdi.AbsentInformationException;
import com.sun.jdi.Bootstrap;
import com.sun.jdi.Field;
import com.sun.jdi.IncompatibleThreadStateException;
import com.sun.jdi.InvalidStackFrameException;
import com.sun.jdi.LocalVariable;
import com.sun.jdi.Location;
import com.sun.jdi.ObjectCollectedException;
import com.sun.jdi.ObjectReference;
import com.sun.jdi.StackFrame;
import com.sun.jdi.ThreadReference;
import com.sun.jdi.VMDisconnectedException;
import com.sun.jdi.Value;
import com.sun.jdi.VirtualMachine;
import com.sun.jdi.connect.AttachingConnector;
import com.sun.jdi.connect.Connector;
import com.sun.jdi.connect.IllegalConnectorArgumentsException;
import com.sun.jdi.event.BreakpointEvent;
import com.sun.jdi.event.ClassPrepareEvent;
import com.sun.jdi.event.Event;
import com.sun.jdi.event.EventQueue;
import com.sun.jdi.event.EventSet;
import com.sun.jdi.event.ExceptionEvent;
import com.sun.jdi.event.ModificationWatchpointEvent;
import com.sun.jdi.event.WatchpointEvent;
import com.sun.jdi.request.EventRequest;
import dev.vfyjxf.cloudlib.uitest.agent.AgentErrors;
import dev.vfyjxf.cloudlib.uitest.agent.AgentResult;
import dev.vfyjxf.cloudlib.uitest.agent.eval.EvalEngine;
import dev.vfyjxf.cloudlib.uitest.agent.eval.EvalOutcome;
import dev.vfyjxf.cloudlib.util.Checks;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * One attached debugger session: the JDI mirror of this same JVM, the probe registry bound to it,
 * and the daemon thread that consumes its event queue.
 *
 * <p><b>Why the reader is not the client thread.</b> The client thread is the debuggee's busiest
 * thread and the one every other agent call is hopped onto; a reader running there could not
 * observe a hit on itself, and a request queue read that blocks would freeze the render loop. The
 * reader is therefore a plain daemon thread, and it is the only thread that talks to live
 * suspended state. That split is what makes an HTTP call free to attach, register probes, read
 * snapshots and resume while the debuggee runs.
 *
 * <p><b>Suspend and hold.</b> Requests suspend the hitting thread only. A hit is captured into
 * {@link DebugEventLog} while that thread is stopped, and the thread is then released unless the
 * probe asked to hold it, in which case it is parked here until a resume: {@link #resumeAll()}
 * releases every parked thread, {@link #resume(int)} only the ones parked by one scope's probes.
 * A conditional breakpoint whose condition is false never becomes a hit at all — nothing is stored
 * and the thread is released — and a logging breakpoint never holds, because the reason to ask for a
 * message instead of a snapshot is that the program should keep moving. A parked thread is also what
 * {@link #eval(int, Long, int, String, boolean, boolean)} evaluates against, so holding is the one
 * way a caller gets an expression evaluated in a live frame.
 * Nothing ever suspends the whole VM: the agent surface answers HTTP on other threads and the
 * client thread is frequently the hitting thread, so a global suspend would wedge the debugger's
 * own control path.
 *
 * <p><b>Why a location can be resolved without a suspend.</b> Arming a prepare request runs with
 * {@code SUSPEND_NONE} — see {@link DebugProbes}.
 *
 * <p><b>Detach is not exit.</b> {@link #close()} disposes the mirror, which closes the debugger's
 * connection but leaves the debuggee running; nothing here ever terminates the target VM. The
 * listener itself keeps listening, so a later {@link #attach(int, DebugEventLog)} on the same port
 * succeeds and builds a session as fully functional as the first — a disposed session is discarded,
 * not a tombstone for the port.
 */
public final class DebugSession {

    private static final Logger logger = LoggerFactory.getLogger("cloudlib/agent");

    /** The connector name that attaches over a socket, which is what a JDWP listener serves. */
    private static final String socketAttachConnector = "com.sun.jdi.SocketAttach";

    /** Frames captured per hit, innermost first. */
    private static final int maxFrames = 8;

    /** How long one capture-time JDI read may block before the event is recorded without it. */
    private static final long captureReadTimeoutMs = 3000;

    /** What an eval answers when the caller's scope holds no thread to evaluate against. */
    static final String noHeldThread = "no held thread — set a hold breakpoint first "
            + "(the hitting thread is parked only while a hold probe owns it)";

    private final VirtualMachine vm;

    private final int jdwpPort;

    private final DebugEventLog events;

    private final DebugProbes probes;

    private final Thread reader;

    /** The threads a {@code hold} probe parked, each with the scope of the probe that parked it. */
    private final Map<ThreadReference, Integer> held = new LinkedHashMap<>();

    /**
     * Runs capture-time JDI reads so the reader thread never follows a JDWP round trip into a
     * permanent block (observed live: the lazy SourceDebugExtension fetch inside
     * {@code Location.lineNumber} wedged on an exception hit whose thread was suspended
     * mid-throw). A wedged read is abandoned after {@link #captureReadTimeoutMs}; its worker
     * leaks blocked on a daemon thread while the event is recorded without the data.
     */
    private final ExecutorService capturePool = Executors.newCachedThreadPool(new CaptureThreadFactory());

    private volatile boolean closed;

    private DebugSession(VirtualMachine vm, int jdwpPort, DebugEventLog events) {
        this.vm = vm;
        this.jdwpPort = jdwpPort;
        this.events = events;
        this.probes = new DebugProbes(vm);
        this.reader = new Thread(this::readEvents, "cloudlib-debug-events");
        this.reader.setDaemon(true);
        this.reader.start();
    }

    /**
     * Attaches to the JDWP listener on {@code jdwpPort} on loopback and starts consuming its
     * events. The listener outlives every session it serves, so this may be called again after an
     * earlier session was disposed.
     *
     * @throws IOException when the listener is unreachable or the connector rejects the address
     */
    public static DebugSession attach(int jdwpPort, DebugEventLog events) throws IOException {
        AttachingConnector connector = socketConnector();
        Map<String, Connector.Argument> arguments = connector.defaultArguments();
        Connector.Argument hostname = Checks.checkNotNull(arguments.get("hostname"), "hostname");
        Connector.Argument port = Checks.checkNotNull(arguments.get("port"), "port");
        hostname.setValue("127.0.0.1");
        port.setValue(Integer.toString(jdwpPort));
        VirtualMachine vm;
        try {
            vm = connector.attach(arguments);
        } catch (IllegalConnectorArgumentsException e) {
            throw new IOException("the socket attach connector rejected port " + jdwpPort + ": " + e, e);
        }
        logger.info("[agent] debug session attached to the JDWP listener on 127.0.0.1:{}", jdwpPort);
        return new DebugSession(vm, jdwpPort, events);
    }

    /** The JDWP port this session is on. */
    public int jdwpPort() {
        return jdwpPort;
    }

    /** Whether the session is still usable; a detached one is discarded rather than reused. */
    public boolean isOpen() {
        return !closed;
    }

    /**
     * {@code {attached, jdwpPort, breakpoints, watchpoints, exceptions}} — the session's own half of
     * status.
     */
    public JsonObject status(int scope) {
        JsonObject data = new JsonObject();
        data.addProperty("attached", true);
        data.addProperty("jdwpPort", jdwpPort);
        data.add("breakpoints", probes.breakpointsArray(scope));
        data.add("watchpoints", probes.watchpointsArray(scope));
        data.add("exceptions", probes.exceptionsArray(scope));
        return data;
    }

    /** Registers a breakpoint for {@code scope}; see {@link DebugProbes#addBreakpoint}. */
    public AgentResult addBreakpoint(
        int scope,
        String className,
        @Nullable Integer line,
        @Nullable String method,
        boolean hold,
        @Nullable String condition,
        @Nullable String log,
        boolean logHit
    ) {
        return probes.addBreakpoint(scope, className, line, method, hold, condition, log, logHit);
    }

    /** Deletes one breakpoint owned by {@code scope}. */
    public AgentResult removeBreakpoint(int scope, int id) {
        return probes.removeBreakpoint(scope, id);
    }

    /** Every breakpoint owned by {@code scope}. */
    public AgentResult breakpoints(int scope) {
        return AgentResult.ok(probes.breakpointsResponse(scope));
    }

    /** How many breakpoints {@code scope} owns. */
    public int breakpointCount(int scope) {
        return probes.breakpointCount(scope);
    }

    /** Registers an exception probe for {@code scope}; see {@link DebugProbes#addException}. */
    public AgentResult addException(int scope, String className, boolean caught, boolean uncaught, boolean hold) {
        return probes.addException(scope, className, caught, uncaught, hold);
    }

    /** Deletes one exception probe owned by {@code scope}. */
    public AgentResult removeException(int scope, int id) {
        return probes.removeException(scope, id);
    }

    /** Every exception probe owned by {@code scope}. */
    public AgentResult exceptions(int scope) {
        return AgentResult.ok(probes.exceptionsResponse(scope));
    }

    /** How many exception probes {@code scope} owns. */
    public int exceptionCount(int scope) {
        return probes.exceptionCount(scope);
    }

    /** Registers a watchpoint for {@code scope}; see {@link DebugProbes#addWatchpoint}. */
    public AgentResult addWatchpoint(int scope, String className, String field, boolean access, boolean modify) {
        return probes.addWatchpoint(scope, className, field, access, modify);
    }

    /** Deletes one watchpoint owned by {@code scope}. */
    public AgentResult removeWatchpoint(int scope, int id) {
        return probes.removeWatchpoint(scope, id);
    }

    /** Every watchpoint owned by {@code scope}. */
    public AgentResult watchpoints(int scope) {
        return AgentResult.ok(probes.watchpointsResponse(scope));
    }

    /** How many watchpoints {@code scope} owns. */
    public int watchpointCount(int scope) {
        return probes.watchpointCount(scope);
    }

    /** Deletes every probe owned by {@code scope} and returns how many went. */
    public int removeProbes(int scope) {
        return probes.removeByScope(scope);
    }

    /**
     * Releases every thread parked by a {@code hold} probe, whoever's scope it was — the safety
     * valve an operator reaches for when a session is wedged. A scoped call releases only the
     * threads parked by that scope's probes; see {@link #resume(int)}.
     */
    public AgentResult resumeAll() {
        JsonObject data = new JsonObject();
        data.addProperty("resumed", releaseHeld());
        return AgentResult.ok(data);
    }

    /**
     * Releases only the threads parked by {@code scope}'s probes. Threads are tracked per thread
     * reference, so a scope that parked nothing resumes nothing; drops into the same shape as
     * {@link #resumeAll()}.
     */
    public AgentResult resume(int scope) {
        JsonObject data = new JsonObject();
        data.addProperty("resumed", releaseHeld(scope));
        return AgentResult.ok(data);
    }

    /**
     * Evaluates an expression in the frame of a thread this session parked. The thread stays parked
     * for the whole call — it has to be, since a frame is only readable and an invocation only valid
     * while the thread is stopped — and is released by a later {@link #resume(int)}.
     *
     * @param threadId the parked thread asked for, or {@code null} for the most recently parked one
     *     of {@code scope}
     * @param frameIndex which frame of that thread to evaluate against, {@code 0} being the innermost
     * @param allowInvoke permit tier-1 method calls, which run real code in the debuggee
     * @param compile force the snippet-compiler tier, which the evaluator also chooses on its own for
     *     a lambda or method reference
     * @return {@code {value, error, tier, threadId, frame}} — an expression the evaluator could not
     *     resolve is data here, not a failure, so this answers {@code ok} either way; a thread or
     *     frame that does not exist answers {@link AgentErrors#badRequest}
     */
    public AgentResult eval(
        int scope,
        @Nullable Long threadId,
        int frameIndex,
        String expression,
        boolean allowInvoke,
        boolean compile
    ) {
        ThreadReference thread = heldThread(scope, threadId);
        if (thread == null) {
            return AgentResult.error(AgentErrors.badRequest, noHeldThread);
        }
        StackFrame frame;
        try {
            frame = thread.frame(frameIndex);
        } catch (IncompatibleThreadStateException e) {
            return AgentResult.error(AgentErrors.badRequest, "the held thread is not suspended: " + e);
        } catch (IndexOutOfBoundsException e) {
            return AgentResult.error(
                AgentErrors.badRequest,
                "frame " + frameIndex + " does not exist on thread " + thread.uniqueID()
            );
        }
        EvalOutcome outcome = EvalEngine.evaluate(frame, thread, expression, allowInvoke, compile);
        JsonObject data = new JsonObject();
        data.add("value", outcome.value() == null ? JsonNull.INSTANCE : outcome.value());
        data.addProperty("error", outcome.error());
        data.addProperty("tier", outcome.tier());
        data.addProperty("threadId", thread.uniqueID());
        data.addProperty("frame", frameIndex);
        return AgentResult.ok(data);
    }

    /**
     * The parked thread {@code scope} should evaluate against: the one with the requested id, or the
     * last one this scope parked. Another scope's parked threads are never candidates — the parking
     * map is shared, but the ownership rule of {@link DebugProbes} applies to it too.
     */
    private @Nullable ThreadReference heldThread(int scope, @Nullable Long threadId) {
        List<HeldThreads.Parked> parked = new ArrayList<>();
        Map<Long, ThreadReference> byId = new LinkedHashMap<>();
        synchronized (held) {
            for (Map.Entry<ThreadReference, Integer> entry : held.entrySet()) {
                long id = entry.getKey().uniqueID();
                parked.add(new HeldThreads.Parked(id, entry.getValue()));
                byId.put(id, entry.getKey());
            }
        }
        HeldThreads.Parked picked = HeldThreads.pick(parked, scope, threadId);
        return picked == null ? null : byId.get(picked.threadId());
    }

    /**
     * Ends the session: deletes every probe request, releases held threads, closes the connection
     * and stops the reader. The debuggee itself keeps running — the JDWP listener was started by
     * whoever launched this JVM, not by the debugger.
     */
    public void close() {
        closed = true;
        probes.clear();
        resumeAll();
        try {
            vm.dispose();
        } catch (RuntimeException ignored) {
            // Already gone; the point was to let it go.
        }
        reader.interrupt();
        capturePool.shutdownNow();
        logger.info("[agent] debug session on 127.0.0.1:{} detached", jdwpPort);
    }

    private static AttachingConnector socketConnector() throws IOException {
        for (AttachingConnector connector : Bootstrap.virtualMachineManager().attachingConnectors()) {
            if (socketAttachConnector.equals(connector.name())) {
                return connector;
            }
        }
        throw new IOException("this JVM has no " + socketAttachConnector + " connector");
    }

    /**
     * Resumes every thread parked by a held breakpoint, through the VM rather than through the
     * thread reference: a suspended thread's own {@code resume} is a request on a VM that nothing
     * drains while the reader is mid-set, which would leave the thread stopped. A disconnected VM
     * has already released its threads, so a failure here is not worth reporting.
     */
    private int releaseHeld() {
        List<ThreadReference> parked;
        synchronized (held) {
            parked = List.copyOf(held.keySet());
            held.clear();
        }
        if (parked.isEmpty()) {
            return 0;
        }
        try {
            vm.resume();
        } catch (VMDisconnectedException ignored) {
            // The VM is gone; its threads went with it.
        }
        return parked.size();
    }

    /**
     * Resumes only the threads parked by {@code scope}'s probes. Each thread is resumed through its
     * own reference, because {@code VirtualMachine.resume()} would also release every other scope's
     * parked thread — which is exactly the isolation a scoped resume exists to keep. A thread whose
     * reference has gone stale is already running, so a failure is not reported.
     */
    private int releaseHeld(int scope) {
        List<ThreadReference> mine = new ArrayList<>();
        synchronized (held) {
            var entries = held.entrySet().iterator();
            while (entries.hasNext()) {
                Map.Entry<ThreadReference, Integer> entry = entries.next();
                if (entry.getValue() == scope) {
                    mine.add(entry.getKey());
                    entries.remove();
                }
            }
        }
        for (ThreadReference thread : mine) {
            try {
                thread.resume();
            } catch (RuntimeException ignored) {
                // Already running, or the connection went away; both mean nothing left to release.
            }
        }
        return mine.size();
    }

    /**
     * The event loop. Every set is handled and then released unless something asked to hold, and a
     * disconnect simply ends the thread — the session object is discarded by whoever detached.
     */
    private void readEvents() {
        EventQueue queue = vm.eventQueue();
        while (!closed) {
            EventSet set;
            try {
                set = queue.remove();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (VMDisconnectedException e) {
                return;
            }
            boolean hold = false;
            List<EventRequest> reArm = new ArrayList<>();
            try {
                for (Event event : set) {
                    hold |= handle(event, reArm);
                }
            } catch (VMDisconnectedException e) {
                return;
            } catch (RuntimeException e) {
                logger.warn("[agent] handling a debug event failed: {}", e.toString());
            }
            if (!hold) {
                release(set);
                reEnable(reArm);
            }
        }
    }

    private void release(EventSet set) {
        try {
            set.resume();
        } catch (VMDisconnectedException | ObjectCollectedException ignored) {
            // The connection went away mid-set; nothing left to release.
        }
    }

    /**
     * Re-enables requests the VM switched off after firing them, which is what a watchpoint does:
     * the VM invalidates a field watchpoint once its event is generated, and JDI only accepts the
     * request back after the event set has been resumed. Without this a watchpoint reports the first
     * change and never another, which would make it useless for following a value.
     */
    private void reEnable(List<EventRequest> requests) {
        for (EventRequest request : requests) {
            try {
                request.enable();
            } catch (RuntimeException ignored) {
                // Removed in the meantime, or not re-armable; either way there is nothing to do.
            }
        }
    }

    /**
     * Handles one event and reports whether its thread has to stay suspended. A breakpoint may ask
     * for that (unless it logs), and so may an exception probe; a watchpoint's schema carries no
     * hold flag, and a class preparation is pure bookkeeping that must never stop the thread that
     * triggered the load.
     */
    private boolean handle(Event event, List<EventRequest> reArm) {
        if (event instanceof ClassPrepareEvent prepared) {
            probes.onClassPrepare(prepared.referenceType());
            return false;
        }
        if (event instanceof WatchpointEvent watchpoint) {
            reArm.add(watchpoint.request());
            capture(
                DebugEventLog.kindWatchpoint,
                watchpoint.request(),
                watchpoint.thread(),
                watchpointExtra(watchpoint)
            );
            return false;
        }
        if (event instanceof BreakpointEvent breakpoint) {
            return capture(DebugEventLog.kindBreakpoint, breakpoint.request(), breakpoint.thread(), new JsonObject());
        }
        if (event instanceof ExceptionEvent exception) {
            // Front-end exception-class filtering: a probe armed with a wildcard or a not-yet-loaded
            // name has an unfiltered request (the VM only filters an exact loaded type), so the
            // thrown type's name is matched here before the hit costs a capture.
            String nameFilter = probes.exceptionNameFilter(exception.request());
            if (nameFilter != null) {
                String thrown;
                try {
                    thrown = exception.exception().type().name();
                } catch (RuntimeException collected) {
                    return false;
                }
                if (!ClassGlob.matches(nameFilter, thrown)) {
                    return false;
                }
            }
            return capture(
                DebugEventLog.kindException,
                exception.request(),
                exception.thread(),
                exceptionExtra(exception)
            );
        }
        return false;
    }

    /**
     * Stores one hit: which probe fired, where, on which thread, and the top frames with their
     * visible locals. The capture happens here, while the hitting thread is still stopped, because
     * a frame and its locals cannot be read once it runs again.
     *
     * <p>A conditional breakpoint is filtered first, on that same suspended thread: a condition that
     * renders false drops the hit before anything is recorded — the alternative would leave an event
     * for a hit the caller explicitly said not to report — while a condition that cannot be evaluated
     * is attached to the event as {@code conditionError} and the hit is kept. Only once the condition
     * has let the hit through is a logging breakpoint's message rendered, and it is rendered here
     * rather than later because reading the frame it may name needs the thread stopped.
     *
     * @return whether the hit asked for its thread to stay suspended
     */
    private boolean capture(String kind, EventRequest request, ThreadReference thread, JsonObject extra) {
        DebugProbes.Hit hit = probes.hitOf(request);
        int scope = hit == null ? -1 : hit.scope();
        JsonObject payload = new JsonObject();
        payload.addProperty("probeId", hit == null ? -1 : hit.probeId());
        payload.addProperty("thread", threadName(thread));
        payload.addProperty("threadId", thread.uniqueID());
        boolean logging = false;
        if (hit != null && hit.condition() != null) {
            payload.addProperty("condition", hit.condition());
        }
        if (hit != null && (hit.condition() != null || hit.log() != null || hit.logHit())) {
            BreakpointGate.Decision decision = boundedOrNull("gate", () -> {
                StackFrame top = topFrame(thread);
                // A thread with no frame to read (native, or an empty stack) has nothing to evaluate
                // the condition against, so it is treated as absent — the hit stands with no
                // conditionError.
                @Nullable
                String condition = top == null ? null : hit.condition();
                return BreakpointGate.decide(
                    condition,
                    hit.log(),
                    hit.logHit(),
                    top == null ? null : topLocation(top),
                    expression -> EvalEngine.evaluate(top, thread, expression, false, false)
                );
            }, payload);
            if (decision == null) {
                // The gate read wedged or failed outright: fail open, as a broken condition does —
                // the hit is recorded, unfiltered and unlogged, with the reason attached.
                payload.addProperty(
                    "conditionError",
                    "the condition/log read timed out or failed; the hit is kept, unfiltered"
                );
            } else {
                if (decision.skip()) {
                    return false;
                }
                logging = decision.logging();
                if (decision.conditionError() != null) {
                    payload.addProperty("conditionError", decision.conditionError());
                }
                if (decision.message() != null) {
                    payload.addProperty("message", decision.message());
                }
            }
        }
        JsonArray frames = bounded("frames", () -> frames(thread), new JsonArray(), payload);
        payload.add("location", location(frames));
        payload.add("frames", frames);
        for (String name : extra.keySet()) {
            payload.add(name, extra.get(name));
        }
        events.record(kind, scope, payload);
        if (hit == null || !hit.hold() || logging) {
            return false;
        }
        synchronized (held) {
            held.putIfAbsent(thread, scope);
        }
        return true;
    }

    /**
     * Runs one capture-time JDI read on the capture pool and waits up to
     * {@link #captureReadTimeoutMs}. On timeout the read is abandoned — the interrupt cannot reach
     * a thread parked in a JDWP reply wait, so its worker stays blocked on a daemon thread — the
     * payload's {@code captureTimeout} names the read, and the event is recorded with
     * {@code fallback} in place of the data. A read that fails outright degrades the same way:
     * an event with a hole beats no event and a dead reader.
     */
    private <T> T bounded(String what, Supplier<T> read, T fallback, JsonObject payload) {
        T out = boundedOrNull(what, read, payload);
        return out == null ? fallback : out;
    }

    /**
     * {@link #bounded} without a fallback: timeout and failure answer null, and the payload marks
     * which it was.
     */
    private <T> @Nullable T boundedOrNull(String what, Supplier<T> read, JsonObject payload) {
        Future<T> future = capturePool.submit(read::get);
        try {
            return future.get(captureReadTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            logger.warn(
                "[agent] capture read '{}' blocked past {}ms; the event is recorded without it",
                what,
                captureReadTimeoutMs
            );
            payload.addProperty("captureTimeout", what);
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException e) {
            logger.warn("[agent] capture read '{}' failed: {}", what, String.valueOf(e.getCause()));
            payload.addProperty("captureError", what + ": " + e.getCause());
            return null;
        }
    }

    /** Daemon, numbered capture workers so a wedged one is recognizable in a thread dump. */
    private static final class CaptureThreadFactory implements ThreadFactory {

        private final AtomicInteger sequence = new AtomicInteger();

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "cloudlib-debug-capture-" + sequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }

    private JsonArray frames(ThreadReference thread) {
        JsonArray frames = new JsonArray();
        int count;
        try {
            count = Math.min(thread.frameCount(), maxFrames);
        } catch (IncompatibleThreadStateException e) {
            return frames;
        }
        for (int index = 0; index < count; index++) {
            try {
                StackFrame frame = thread.frame(index);
                Location location = frame.location();
                JsonObject json = new JsonObject();
                json.addProperty("class", location.declaringType().name());
                json.addProperty("method", location.method().name());
                json.addProperty("line", lineNumber(location));
                json.add("locals", locals(frame));
                frames.add(json);
            } catch (IncompatibleThreadStateException | IndexOutOfBoundsException e) {
                break;
            }
        }
        return frames;
    }

    /** The innermost frame's location, or an empty object when the thread had no frames to read. */
    private static JsonObject location(JsonArray frames) {
        JsonObject location = new JsonObject();
        if (frames.isEmpty()) {
            return location;
        }
        JsonObject frame = frames.get(0).getAsJsonObject();
        location.addProperty("class", frame.get("class").getAsString());
        location.addProperty("method", frame.get("method").getAsString());
        location.addProperty("line", frame.get("line").getAsInt());
        return location;
    }

    /**
     * A frame's visible locals. A frame compiled without local variable information has none, and
     * a value the collector reclaimed mid-read is simply reported as null — neither is a reason to
     * lose the rest of the snapshot.
     */
    private static JsonObject locals(StackFrame frame) {
        JsonObject locals = new JsonObject();
        try {
            List<LocalVariable> variables = frame.visibleVariables();
            Map<LocalVariable, Value> values = frame.getValues(variables);
            for (LocalVariable variable : variables) {
                locals.add(variable.name(), ValueRenderer.render(values.get(variable), false));
            }
        } catch (AbsentInformationException | InvalidStackFrameException | ObjectCollectedException ignored) {
            // No variable table, or the frame went away; an empty locals object is the answer.
        }
        return locals;
    }

    private static JsonObject watchpointExtra(WatchpointEvent event) {
        JsonObject extra = new JsonObject();
        Field field = event.field();
        extra.addProperty("field", field.name());
        extra.addProperty("fieldClass", field.declaringType().name());
        @Nullable
        Value current;
        if (event instanceof ModificationWatchpointEvent modification) {
            current = modification.valueToBe();
        } else {
            current = readField(event.object(), field);
        }
        extra.add("currentValue", ValueRenderer.render(current, false));
        return extra;
    }

    /**
     * The exception half of a hit's payload. {@code exceptionClass} is the thrown type,
     * {@code throwClass}/{@code throwMethod}/{@code throwLine} say where it came from, and
     * {@code caught} separates a throw that was caught from one that left its thread.
     */
    private static JsonObject exceptionExtra(ExceptionEvent event) {
        JsonObject extra = new JsonObject();
        extra.addProperty("exceptionClass", event.exception().referenceType().name());
        Location throwLocation = event.location();
        extra.addProperty("throwClass", throwLocation.declaringType().name());
        extra.addProperty("throwMethod", throwLocation.method().name());
        extra.addProperty("throwLine", lineNumber(throwLocation));
        extra.addProperty("caught", event.catchLocation() != null);
        return extra;
    }

    /** The innermost frame of a suspended thread, or {@code null} when it has none to read. */
    private static @Nullable StackFrame topFrame(ThreadReference thread) {
        try {
            return thread.frameCount() > 0 ? thread.frame(0) : null;
        } catch (IncompatibleThreadStateException | IndexOutOfBoundsException e) {
            return null;
        }
    }

    /** A frame's own location as {@code class.method:line}, the shape a hit marker reads. */
    private static String topLocation(StackFrame frame) {
        Location location = frame.location();
        return location.declaringType().name() + "." + location.method().name() + ":" + lineNumber(location);
    }

    private static @Nullable Value readField(ObjectReference object, Field field) {
        try {
            return object.getValue(field);
        } catch (ObjectCollectedException ignored) {
            return null;
        }
    }

    private static String threadName(ThreadReference thread) {
        try {
            return thread.name();
        } catch (ObjectCollectedException ignored) {
            return "<collected>";
        }
    }

    private static int lineNumber(Location location) {
        return location.lineNumber();
    }
}
