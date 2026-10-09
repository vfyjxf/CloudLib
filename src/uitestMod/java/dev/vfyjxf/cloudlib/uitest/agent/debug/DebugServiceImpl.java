package dev.vfyjxf.cloudlib.uitest.agent.debug;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import dev.vfyjxf.cloudlib.uitest.agent.AgentErrors;
import dev.vfyjxf.cloudlib.uitest.agent.AgentResult;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServices;
import dev.vfyjxf.cloudlib.uitest.agent.DebugService;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

import java.io.IOException;

/**
 * {@link DebugService} as the seam sees it: the registries that need no debugger (value trackers,
 * the event log) live here, and everything that needs one is delegated to a {@link DebugSession}
 * created on the first {@link #attach()}.
 *
 * <p><b>Why this class is thin, and why that is load-bearing.</b> The JDI and attach APIs live in
 * {@code jdk.jdi} and {@code jdk.attach}, which are not modules an ordinary classpath application
 * loads: the mods run in a layer where a missing module is a {@code NoClassDefFoundError} the first
 * time a type is resolved. {@link AgentServices} builds this implementation during its own static
 * initialisation, so a reference to a JDI type in this class — even a field declaration or a
 * signature — would take the whole agent surface down on a run that has no debugger at all. Every
 * such reference therefore sits in {@link DebugSession}, {@link DebugProbes} and
 * {@link ValueRenderer}, none of which is touched before {@link #attach()}, and the one failure
 * that can still happen there is reported with the flag that fixes it.
 *
 * <p><b>Why the port is configured, not chosen.</b> JDWP has to be running before a debugger can
 * connect, and it can only start with the JVM: the JDK's {@code libjdwp} exports
 * {@code Agent_OnLoad} and no {@code Agent_OnAttach}, so loading it into a live JVM — the classic
 * {@code VirtualMachine.loadAgentLibrary("jdwp", …)} recipe, which also needs
 * {@code jdk.attach.allowAttachSelf} — fails with {@code Agent_OnAttach is not available in jdwp}.
 * The launcher flag is therefore the only way in, and the port it binds is passed along in
 * {@value #jdwpPortProperty} so that {@code /debug/attach} knows what to connect to.
 *
 * <p><b>Tick polling.</b> {@link #onClientTick()} is called by {@link DebugTickWatcher} on the
 * client thread and runs whether or not a session is attached, because trackers are reflection
 * over client state rather than debugger requests.
 */
public final class DebugServiceImpl implements DebugService {

    /** The system property carrying the JDWP port this JVM was launched with. */
    public static final String jdwpPortProperty = "cloudlib.debug.jdwpPort";

    /** What {@link #attach()} says when the JVM was launched without a debugger. */
    static final String launchGuidance = "this JVM has no JDWP listener: launch it with "
            + "-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=127.0.0.1:<port> and set -D"
            + jdwpPortProperty + "=<port> to the same port. A running JVM cannot be made debuggable "
            + "afterwards, because this JDK's libjdwp has no Agent_OnAttach entry point.";

    /** What every session-bound call answers while no session is attached. */
    static final String notAttached = "the debug session is not attached";

    private final DebugEventLog log = new DebugEventLog();

    private final TickTracker tracker = new TickTracker(log);

    private final Object lock = new Object();

    private volatile @Nullable DebugSession session;

    /**
     * The single instance the seams serve, which is the one {@link AgentServices} was handed by
     * {@code ServiceLoader}. The tick watcher goes through here so it always pumps the instance the
     * HTTP surface talks to.
     *
     * @return the shared debug service, or {@code null} when no implementation is registered
     */
    public static @Nullable DebugServiceImpl instance() {
        return AgentServices.debug() instanceof DebugServiceImpl debug ? debug : null;
    }

    @Override
    public AgentResult attach() {
        DebugSession live = openSession();
        if (live != null) {
            return AgentResult.ok(attached(live.jdwpPort()));
        }
        String configured = System.getProperty(jdwpPortProperty);
        if (configured == null || configured.isBlank()) {
            return AgentResult.error(AgentErrors.internal, launchGuidance);
        }
        int port;
        try {
            port = Integer.parseInt(configured.trim());
        } catch (NumberFormatException e) {
            return AgentResult.error(
                AgentErrors.internal,
                "the system property " + jdwpPortProperty + " is not a port: " + configured
            );
        }
        synchronized (lock) {
            live = openSession();
            if (live != null) {
                return AgentResult.ok(attached(live.jdwpPort()));
            }
            try {
                DebugSession opened = DebugSession.attach(port, log);
                session = opened;
                return AgentResult.ok(attached(opened.jdwpPort()));
            } catch (LinkageError e) {
                return AgentResult.error(AgentErrors.internal, missingModules(e));
            } catch (IOException | RuntimeException e) {
                return AgentResult.error(
                    AgentErrors.internal,
                    "the debug session could not attach to 127.0.0.1:" + port + ": " + e
                );
            }
        }
    }

    @Override
    public AgentResult detach() {
        DebugSession live;
        synchronized (lock) {
            live = session;
            session = null;
        }
        if (live == null) {
            return AgentResult.error(AgentErrors.notRunning, notAttached);
        }
        live.close();
        log.clear();
        JsonObject data = new JsonObject();
        data.addProperty("attached", false);
        data.addProperty("detached", true);
        return AgentResult.ok(data);
    }

    @Override
    public AgentResult status() {
        DebugSession live = openSession();
        JsonObject data = live == null ? detachedStatus() : live.status();
        data.add("tracks", tracker.tracksArray());
        return AgentResult.ok(data);
    }

    @Override
    public AgentResult addBreakpoint(String className, @Nullable Integer line, @Nullable String method, boolean hold) {
        DebugSession live = openSession();
        return live == null ? notRunning() : live.addBreakpoint(className, line, method, hold);
    }

    @Override
    public AgentResult removeBreakpoint(int id) {
        DebugSession live = openSession();
        return live == null ? notRunning() : live.removeBreakpoint(id);
    }

    @Override
    public AgentResult breakpoints() {
        DebugSession live = openSession();
        return live == null ? notRunning() : live.breakpoints();
    }

    @Override
    public AgentResult addWatchpoint(String className, String field, boolean access, boolean modify) {
        DebugSession live = openSession();
        return live == null ? notRunning() : live.addWatchpoint(className, field, access, modify);
    }

    @Override
    public AgentResult removeWatchpoint(int id) {
        DebugSession live = openSession();
        return live == null ? notRunning() : live.removeWatchpoint(id);
    }

    @Override
    public AgentResult watchpoints() {
        DebugSession live = openSession();
        return live == null ? notRunning() : live.watchpoints();
    }

    @Override
    public AgentResult events(long after, int limit) {
        return AgentResult.ok(log.page(after, limit));
    }

    @Override
    public AgentResult frames(long eventSeq) {
        JsonObject event = log.event(eventSeq);
        if (event == null) {
            return AgentResult.error(AgentErrors.notFound, "no stored event with seq " + eventSeq);
        }
        return AgentResult.ok(event);
    }

    @Override
    public AgentResult resume() {
        DebugSession live = openSession();
        return live == null ? notRunning() : live.resume();
    }

    @Override
    public AgentResult addTrack(String name, String root, String path, boolean fieldOnly) {
        return tracker.add(name, root, path, fieldOnly);
    }

    @Override
    public AgentResult removeTrack(String name) {
        return tracker.remove(name);
    }

    @Override
    public AgentResult tracks() {
        return tracker.tracks();
    }

    /**
     * One client tick: publishes the tick every later event is stamped with and samples the value
     * trackers. Runs whether or not a session is attached. Called by {@link DebugTickWatcher} on the
     * client thread.
     */
    public void onClientTick() {
        Minecraft minecraft = Minecraft.getInstance();
        log.noteTick(minecraft == null || minecraft.level == null ? -1L : minecraft.level.getGameTime());
        tracker.onTick();
    }

    private @Nullable DebugSession openSession() {
        DebugSession live = session;
        return live != null && live.isOpen() ? live : null;
    }

    private static JsonObject attached(int port) {
        JsonObject data = new JsonObject();
        data.addProperty("attached", true);
        data.addProperty("jdwpPort", port);
        return data;
    }

    private static JsonObject detachedStatus() {
        JsonObject data = new JsonObject();
        data.addProperty("attached", false);
        data.add("jdwpPort", JsonNull.INSTANCE);
        data.add("breakpoints", new JsonArray());
        data.add("watchpoints", new JsonArray());
        return data;
    }

    private static AgentResult notRunning() {
        return AgentResult.error(AgentErrors.notRunning, notAttached);
    }

    private static String missingModules(LinkageError failure) {
        return "the JVM debug API is not on this JVM's module graph (" + failure + "): launch with "
                + "--add-modules jdk.attach,jdk.jdi";
    }
}
