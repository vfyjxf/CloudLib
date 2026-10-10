package dev.vfyjxf.cloudlib.uitest.agent.debug;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import dev.vfyjxf.cloudlib.uitest.agent.AgentErrors;
import dev.vfyjxf.cloudlib.uitest.agent.AgentResult;
import dev.vfyjxf.cloudlib.uitest.agent.AgentScopes;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServices;
import dev.vfyjxf.cloudlib.uitest.agent.DebugService;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * {@link DebugService} as the seam sees it: the registries that need no debugger (value trackers,
 * the event log) live here, and everything that needs one is delegated to a {@link DebugSession}
 * created on the first {@link #attach(Integer, String)}.
 *
 * <p><b>Why this class is thin, and why that is load-bearing.</b> The JDI and attach APIs live in
 * {@code jdk.jdi} and {@code jdk.attach}, which are not modules an ordinary classpath application
 * loads: the mods run in a layer where a missing module is a {@code NoClassDefFoundError} the first
 * time a type is resolved. {@link AgentServices} builds this implementation during its own static
 * initialisation, so a reference to a JDI type in this class — even a field declaration or a
 * signature — would take the whole agent surface down on a run that has no debugger at all. Every
 * such reference therefore sits in {@link DebugSession}, {@link DebugProbes} and
 * {@link ValueRenderer}, none of which is touched before {@link #attach(Integer, String)}, and the
 * one failure that can still happen there is reported with the flag that fixes it.
 *
 * <p><b>Why the port is configured, not chosen.</b> JDWP has to be running before a debugger can
 * connect, and it can only start with the JVM: the JDK's {@code libjdwp} exports
 * {@code Agent_OnLoad} and no {@code Agent_OnAttach}, so loading it into a live JVM — the classic
 * {@code VirtualMachine.loadAgentLibrary("jdwp", …)} recipe, which also needs
 * {@code jdk.attach.allowAttachSelf} — fails with {@code Agent_OnAttach is not available in jdwp}.
 * The launcher flag is therefore the only way in, and the port it binds is passed along in
 * {@value #jdwpPortProperty} so that {@code /debug/attach} knows what to connect to.
 *
 * <p><b>Scopes and the one session.</b> There is still one JDI session, but it is now shared: each
 * caller owns a named scope (see {@link AgentScopes}) and {@link #attach(Integer, String)} counts
 * holders rather than attaching per caller, so one scope's {@link #detach(Integer, String)} only
 * drops its own hold and the session is disposed once the last holder lets go. Every probe and
 * tracker records its owner scope and every read filters on the caller's, so a caller never sees,
 * removes or reads the frames of another's resource; a call naming a scope without its token, or a
 * resource another scope owns, is answered {@code NOT_FOUND} exactly as if it did not exist.
 * Unscoped calls act as scope {@link AgentScopes#defaultScope}, which keeps the existing
 * {@code cloudlib.agentDebug} conversation working unchanged.
 *
 * <p><b>Why the registry is shared and the cleanup is a listener.</b> The scope registry belongs to
 * {@link AgentServices}, not to this class, so the debugger and the namespaces still to come
 * (data-flow taps, UI snapshots) draw scopes from one place and cannot mint colliding ids. What
 * belongs here is only the debugger's own cleanup, which is why this class registers a
 * {@link AgentScopes.ReapListener} in its constructor: whenever a scope is closed or its TTL lapses,
 * the registry calls back and this class deletes that scope's probes, trackers and attach hold. The
 * listener runs outside the registry lock and on the thread that closed or reaped the scope, which
 * is what lets {@link #closeScope(int, String)} still report the counts — the listener stashes them
 * on the calling thread, and the close reads them back once the registry's call returns.
 *
 * <p><b>Tick polling.</b> {@link #onClientTick()} is called by {@link DebugTickWatcher} on the
 * client thread and runs whether or not a session is attached, because trackers are reflection over
 * client state rather than debugger requests. It is also where scope TTLs are harvested: it asks the
 * shared registry to expire what has gone stale, and the reap listener deletes the probes, trackers
 * and attach hold each expired scope owned, so a caller that crashes or forgets to close leaves
 * nothing behind.
 */
public final class DebugServiceImpl implements DebugService {

    /** The system property carrying the JDWP port this JVM was launched with. */
    public static final String jdwpPortProperty = "cloudlib.debug.jdwpPort";

    /** What {@link #attach(Integer, String)} says when the JVM was launched without a debugger. */
    static final String launchGuidance = "this JVM has no JDWP listener: launch it with "
            + "-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=127.0.0.1:<port> and set -D"
            + jdwpPortProperty + "=<port> to the same port. A running JVM cannot be made debuggable "
            + "afterwards, because this JDK's libjdwp has no Agent_OnAttach entry point.";

    /** What every session-bound call answers while no session is attached. */
    static final String notAttached = "the debug session is not attached";

    private final DebugEventLog log = new DebugEventLog();

    private final TickTracker tracker = new TickTracker(log);

    /** The process-wide registry from {@link AgentServices}; this class owns only its cleanup. */
    private final AgentScopes scopes = AgentServices.scopes();

    private final Object lock = new Object();

    private volatile @Nullable DebugSession session;

    /** The scopes currently holding the session open; the session dies with the last one. */
    private final Set<Integer> attachHolders = new LinkedHashSet<>();

    /**
     * What the reap listener deleted for the scope the calling thread is closing. The listener runs
     * synchronously on that thread — {@link AgentScopes#close} fires it after releasing its own lock
     * — so a thread-local hands the counts from the callback back to {@code closeScope} without the
     * two racing each other when two handler threads close two scopes at once.
     */
    private final ThreadLocal<ReapSummary> reaped = new ThreadLocal<>();

    /**
     * Subscribes this instance's cleanup to the shared registry. One instance is created per process
     * by {@link AgentServices}, which is why registering here rather than lazily costs nothing; a
     * listener added twice would only repeat work that is already idempotent.
     */
    public DebugServiceImpl() {
        scopes.addReapListener(this::onScopeReaped);
    }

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
    public AgentResult openScope(@Nullable String name, @Nullable Integer ttlSeconds) {
        AgentScopes.Scope opened = scopes.open(name, ttlSeconds);
        JsonObject data = new JsonObject();
        data.addProperty("scope", opened.id());
        data.addProperty("name", opened.name());
        data.addProperty("token", opened.token());
        data.addProperty("ttlSeconds", opened.ttlMs() / 1000L);
        return AgentResult.ok(data);
    }

    @Override
    public AgentResult closeScope(int scope, @Nullable String token) {
        reaped.remove();
        AgentScopes.Scope closed = scopes.close(scope, token);
        if (closed == null) {
            reaped.remove();
            return scopeNotFound();
        }
        ReapSummary summary = reaped.get();
        reaped.remove();
        JsonObject data = new JsonObject();
        data.addProperty("scope", scope);
        data.addProperty("closed", true);
        data.addProperty("probesRemoved", summary == null ? 0 : summary.probes());
        data.addProperty("trackersRemoved", summary == null ? 0 : summary.trackers());
        data.addProperty("attachReleased", summary != null && summary.attachReleased());
        return AgentResult.ok(data);
    }

    @Override
    public AgentResult scopes() {
        DebugSession live = openSession();
        JsonArray array = new JsonArray();
        for (AgentScopes.Scope scope : scopes.list()) {
            int id = scope.id();
            JsonObject entry = new JsonObject();
            entry.addProperty("scope", id);
            entry.addProperty("name", scope.name());
            entry.addProperty("createdAtMs", scope.createdAtMs());
            entry.addProperty("lastSeenAtMs", scope.lastSeenAtMs());
            entry.addProperty("ttlSeconds", scope.ttlMs() / 1000L);
            entry.addProperty("breakpoints", live == null ? 0 : live.breakpointCount(id));
            entry.addProperty("watchpoints", live == null ? 0 : live.watchpointCount(id));
            entry.addProperty("exceptions", live == null ? 0 : live.exceptionCount(id));
            entry.addProperty("tracks", tracker.count(id));
            entry.addProperty("attachHeld", isHeld(id));
            array.add(entry);
        }
        JsonObject data = new JsonObject();
        data.add("scopes", array);
        return AgentResult.ok(data);
    }

    @Override
    public AgentResult attach(@Nullable Integer scope, @Nullable String token) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        DebugSession live = openSession();
        if (live != null) {
            addHolder(owned);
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
                attachHolders.add(owned);
                return AgentResult.ok(attached(live.jdwpPort()));
            }
            try {
                DebugSession opened = DebugSession.attach(port, log);
                session = opened;
                attachHolders.add(owned);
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
    public AgentResult detach(@Nullable Integer scope, @Nullable String token) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        DebugSession live;
        boolean last;
        synchronized (lock) {
            live = session;
            if (live == null || !live.isOpen()) {
                return notRunning();
            }
            if (!attachHolders.remove(owned)) {
                return notRunning();
            }
            last = attachHolders.isEmpty();
            if (last) {
                session = null;
            }
        }
        if (last) {
            live.close();
            log.clear();
        }
        JsonObject data = new JsonObject();
        data.addProperty("attached", !last);
        data.addProperty("detached", true);
        return AgentResult.ok(data);
    }

    @Override
    public AgentResult status(@Nullable Integer scope, @Nullable String token) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        DebugSession live = openSession();
        JsonObject data = live == null ? detachedStatus() : live.status(owned);
        data.add("tracks", tracker.tracksArray(owned));
        return AgentResult.ok(data);
    }

    @Override
    public AgentResult addBreakpoint(
        @Nullable Integer scope,
        @Nullable String token,
        String className,
        @Nullable Integer line,
        @Nullable String method,
        boolean hold,
        @Nullable String condition,
        @Nullable String log,
        boolean logHit
    ) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        DebugSession live = openSession();
        return live == null
                ? notRunning()
                : live.addBreakpoint(owned, className, line, method, hold, condition, log, logHit);
    }

    @Override
    public AgentResult removeBreakpoint(@Nullable Integer scope, @Nullable String token, int id) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        DebugSession live = openSession();
        return live == null ? notRunning() : live.removeBreakpoint(owned, id);
    }

    @Override
    public AgentResult breakpoints(@Nullable Integer scope, @Nullable String token) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        DebugSession live = openSession();
        return live == null ? notRunning() : live.breakpoints(owned);
    }

    @Override
    public AgentResult addException(
        @Nullable Integer scope,
        @Nullable String token,
        String className,
        boolean caught,
        boolean uncaught,
        boolean hold
    ) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        DebugSession live = openSession();
        return live == null ? notRunning() : live.addException(owned, className, caught, uncaught, hold);
    }

    @Override
    public AgentResult removeException(@Nullable Integer scope, @Nullable String token, int id) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        DebugSession live = openSession();
        return live == null ? notRunning() : live.removeException(owned, id);
    }

    @Override
    public AgentResult exceptions(@Nullable Integer scope, @Nullable String token) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        DebugSession live = openSession();
        return live == null ? notRunning() : live.exceptions(owned);
    }

    @Override
    public AgentResult addWatchpoint(
        @Nullable Integer scope,
        @Nullable String token,
        String className,
        String field,
        boolean access,
        boolean modify
    ) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        DebugSession live = openSession();
        return live == null ? notRunning() : live.addWatchpoint(owned, className, field, access, modify);
    }

    @Override
    public AgentResult removeWatchpoint(@Nullable Integer scope, @Nullable String token, int id) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        DebugSession live = openSession();
        return live == null ? notRunning() : live.removeWatchpoint(owned, id);
    }

    @Override
    public AgentResult watchpoints(@Nullable Integer scope, @Nullable String token) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        DebugSession live = openSession();
        return live == null ? notRunning() : live.watchpoints(owned);
    }

    @Override
    public AgentResult events(long after, int limit, @Nullable Integer scope, @Nullable String token) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        return AgentResult.ok(log.page(after, limit, owned));
    }

    @Override
    public AgentResult frames(long eventSeq, @Nullable Integer scope, @Nullable String token) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        JsonObject event = log.event(eventSeq, owned);
        if (event == null) {
            return AgentResult.error(AgentErrors.notFound, "no stored event with seq " + eventSeq);
        }
        return AgentResult.ok(event);
    }

    @Override
    public AgentResult resume(@Nullable Integer scope, @Nullable String token) {
        DebugSession live = openSession();
        if (live == null) {
            return notRunning();
        }
        if (scope == null) {
            return live.resumeAll();
        }
        if (!scopes.validate(scope, token)) {
            return scopeNotFound();
        }
        return live.resume(scope);
    }

    @Override
    public AgentResult evaluate(
        @Nullable Integer scope,
        @Nullable String token,
        String expression,
        @Nullable Long threadId,
        int frame,
        boolean allowInvoke,
        boolean compile
    ) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        DebugSession live = openSession();
        return live == null ? notRunning() : live.eval(owned, threadId, frame, expression, allowInvoke, compile);
    }

    @Override
    public AgentResult addTrack(
        @Nullable Integer scope,
        @Nullable String token,
        String name,
        String root,
        String path,
        boolean fieldOnly
    ) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        return tracker.add(owned, name, root, path, fieldOnly);
    }

    @Override
    public AgentResult removeTrack(@Nullable Integer scope, @Nullable String token, String name) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        return tracker.remove(owned, name);
    }

    @Override
    public AgentResult tracks(@Nullable Integer scope, @Nullable String token) {
        Integer owned = scopeOrNull(scope, token);
        if (owned == null) {
            return scopeNotFound();
        }
        return tracker.tracks(owned);
    }

    /**
     * One client tick: publishes the tick every later event is stamped with, harvests expired
     * scopes, and samples the value trackers. Runs whether or not a session is attached. Called by
     * {@link DebugTickWatcher} on the client thread.
     */
    public void onClientTick() {
        Minecraft minecraft = Minecraft.getInstance();
        log.noteTick(minecraft == null || minecraft.level == null ? -1L : minecraft.level.getGameTime());
        scopes.expireAll();
        tracker.onTick();
    }

    /**
     * Resolves a call's effective scope and checks its token. A call that names no scope, or the
     * default scope, is always accepted; a named scope is accepted only while it is open and its
     * token matches, which also refreshes the scope's last-seen stamp.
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

    /**
     * The shared registry's call for every scope it reaps, whether by an explicit close or by an
     * expired TTL: it deletes the scope's probes, trackers and attach hold. The registry calls it
     * outside its own lock and on the closing or ticking thread, so the counts are stashed on that
     * thread for {@link #closeScope(int, String)} to read back — the same callback serves the TTL
     * harvest, which reads nothing back.
     */
    private void onScopeReaped(int scopeId) {
        DebugSession live = openSession();
        int probes = live == null ? 0 : live.removeProbes(scopeId);
        int trackers = tracker.removeByScope(scopeId);
        boolean released = releaseHolder(scopeId);
        reaped.set(new ReapSummary(probes, trackers, released));
    }

    /** What one reap deleted, handed from the listener to the close that triggered it. */
    private record ReapSummary(int probes, int trackers, boolean attachReleased) {}

    /** Registers one more scope as holding the session open. */
    private void addHolder(int scope) {
        synchronized (lock) {
            attachHolders.add(scope);
        }
    }

    /**
     * Drops one scope's hold on the session, disposing it once no holder is left.
     *
     * @return whether that scope was in fact holding the session
     */
    private boolean releaseHolder(int scope) {
        DebugSession toClose = null;
        synchronized (lock) {
            if (!attachHolders.remove(scope)) {
                return false;
            }
            if (attachHolders.isEmpty()) {
                toClose = session;
                session = null;
            }
        }
        if (toClose != null) {
            toClose.close();
            log.clear();
        }
        return true;
    }

    /** Whether {@code scope} currently holds the session open. */
    private boolean isHeld(int scope) {
        synchronized (lock) {
            return attachHolders.contains(scope);
        }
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

    private static AgentResult scopeNotFound() {
        return AgentResult.error(AgentErrors.notFound, "no such scope, or the scope token does not match");
    }

    private static String missingModules(LinkageError failure) {
        return "the JVM debug API is not on this JVM's module graph (" + failure + "): launch with "
                + "--add-modules jdk.attach,jdk.jdi";
    }
}
