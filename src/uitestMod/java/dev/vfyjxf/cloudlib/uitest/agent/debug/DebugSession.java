package dev.vfyjxf.cloudlib.uitest.agent.debug;

import com.google.gson.JsonArray;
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
import com.sun.jdi.event.ModificationWatchpointEvent;
import com.sun.jdi.event.WatchpointEvent;
import com.sun.jdi.request.EventRequest;
import dev.vfyjxf.cloudlib.uitest.agent.AgentResult;
import dev.vfyjxf.cloudlib.util.Checks;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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
 * probe asked to hold it, in which case it is parked here until {@link #resume()}. Nothing ever
 * suspends the whole VM: the agent surface answers HTTP on other threads and the client thread is
 * frequently the hitting thread, so a global suspend would wedge the debugger's own control path.
 *
 * <p><b>Why a location can be resolved without a suspend.</b> Arming a prepare request runs with
 * {@code SUSPEND_NONE} — see {@link DebugProbes}.
 *
 * <p><b>Detach is not exit.</b> {@link #close()} disposes the mirror, which closes the debugger's
 * connection but leaves the debuggee running; nothing here ever terminates the target VM.
 */
public final class DebugSession {

    private static final Logger logger = LoggerFactory.getLogger("cloudlib/agent");

    /** The connector name that attaches over a socket, which is what a JDWP listener serves. */
    private static final String socketAttachConnector = "com.sun.jdi.SocketAttach";

    /** Frames captured per hit, innermost first. */
    private static final int maxFrames = 8;

    private final VirtualMachine vm;

    private final int jdwpPort;

    private final DebugEventLog events;

    private final DebugProbes probes;

    private final Thread reader;

    private final List<ThreadReference> held = new ArrayList<>();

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
     * events.
     *
     * @throws IOException when the listener is unreachable or the connector rejects the address —
     *     including the case of a listener that has already served a debugger and gone away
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

    /** {@code {attached, jdwpPort, breakpoints, watchpoints}} — the session's own half of status. */
    public JsonObject status() {
        JsonObject data = new JsonObject();
        data.addProperty("attached", true);
        data.addProperty("jdwpPort", jdwpPort);
        data.add("breakpoints", probes.breakpointsArray());
        data.add("watchpoints", probes.watchpointsArray());
        return data;
    }

    /** Registers a breakpoint; see {@link DebugProbes#addBreakpoint}. */
    public AgentResult addBreakpoint(String className, @Nullable Integer line, @Nullable String method, boolean hold) {
        return probes.addBreakpoint(className, line, method, hold);
    }

    /** Deletes one breakpoint. */
    public AgentResult removeBreakpoint(int id) {
        return probes.removeBreakpoint(id);
    }

    /** Every registered breakpoint. */
    public AgentResult breakpoints() {
        return AgentResult.ok(probes.breakpointsResponse());
    }

    /** Registers a watchpoint; see {@link DebugProbes#addWatchpoint}. */
    public AgentResult addWatchpoint(String className, String field, boolean access, boolean modify) {
        return probes.addWatchpoint(className, field, access, modify);
    }

    /** Deletes one watchpoint. */
    public AgentResult removeWatchpoint(int id) {
        return probes.removeWatchpoint(id);
    }

    /** Every registered watchpoint. */
    public AgentResult watchpoints() {
        return AgentResult.ok(probes.watchpointsResponse());
    }

    /** Releases every thread held by a {@code hold} breakpoint. */
    public AgentResult resume() {
        JsonObject data = new JsonObject();
        data.addProperty("resumed", releaseHeld());
        return AgentResult.ok(data);
    }

    /**
     * Ends the session: deletes every probe request, releases held threads, closes the connection
     * and stops the reader. The debuggee itself keeps running — the JDWP listener was started by
     * whoever launched this JVM, not by the debugger.
     */
    public void close() {
        closed = true;
        probes.clear();
        resume();
        try {
            vm.dispose();
        } catch (RuntimeException ignored) {
            // Already gone; the point was to let it go.
        }
        reader.interrupt();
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
            parked = List.copyOf(held);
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
     * Handles one event and reports whether its thread has to stay suspended. Only a breakpoint can
     * ask for that: a watchpoint's schema carries no hold flag, and a class preparation is pure
     * bookkeeping that must never stop the thread that triggered the load.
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
        return false;
    }

    /**
     * Stores one hit: which probe fired, where, on which thread, and the top frames with their
     * visible locals. The capture happens here, while the hitting thread is still stopped, because
     * a frame and its locals cannot be read once it runs again.
     *
     * @return whether the hit asked for its thread to stay suspended
     */
    private boolean capture(String kind, EventRequest request, ThreadReference thread, JsonObject extra) {
        DebugProbes.Hit hit = probes.hitOf(request);
        JsonObject payload = new JsonObject();
        payload.addProperty("probeId", hit == null ? -1 : hit.probeId());
        payload.addProperty("thread", threadName(thread));
        payload.addProperty("threadId", thread.uniqueID());
        JsonArray frames = frames(thread);
        payload.add("location", location(frames));
        payload.add("frames", frames);
        for (String name : extra.keySet()) {
            payload.add(name, extra.get(name));
        }
        events.record(kind, payload);
        if (hit == null || !hit.hold()) {
            return false;
        }
        synchronized (held) {
            if (!held.contains(thread)) {
                held.add(thread);
            }
        }
        return true;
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
