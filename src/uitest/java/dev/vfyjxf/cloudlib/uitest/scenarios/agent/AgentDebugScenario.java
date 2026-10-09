package dev.vfyjxf.cloudlib.uitest.scenarios.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServerState;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServers;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The {@code /debug/*} surface end to end, against the debugger the harness client was launched
 * with: a JDI session is attached over the JDWP listener the run passes in
 * {@code -Dcloudlib.debug.jdwpPort}, a breakpoint is armed on this scenario's own
 * {@link #breakpointTarget(int)}, the method is called, and the captured hit is read back — its
 * event from {@code /debug/events} and its stack-and-locals snapshot from {@code /debug/frames} —
 * before the session is detached. The second half exercises the tick trackers, which need no
 * debugger at all: trackers on the client's current screen are registered while no session is
 * attached, the value under them is moved twice, and the resulting {@code kind:"track"} events are
 * read back — the first without and the second with a measurable {@code deltaMs}.
 *
 * <p><b>Why the breakpoint target is a method of this class.</b> The registry instantiates every
 * scenario before the run starts, so this class is loaded by the time the first step executes and
 * {@code POST /debug/breakpoint} resolves the method to {@code ARMED} straight away instead of
 * arming a class-prepare request and sitting {@code PENDING}. A target on a class the run has not
 * touched yet would make the state assertion a race against the class loader.
 *
 * <p><b>Why the requests are not made from a step, and why the conversation is not one request
 * batch.</b> Every hopped agent handler waits for the Minecraft client thread, so a client-thread
 * step that blocked on a request to itself would deadlock — but the whole {@code /debug/*} surface
 * except {@code /debug/track} is registered as a direct route that the HTTP handler thread answers
 * itself, because {@code /debug/resume} has to stay reachable while the client thread sits
 * suspended on a held breakpoint. That is what makes the split here possible: both halves run on
 * one background daemon thread and poll for their events, while the client thread only drives the
 * trigger, the tracked value and the assertions. The trigger is the one call that must happen on
 * the client thread — a breakpoint hit suspends the thread that hit it, so the probe suspends the
 * client for the moment the snapshot takes and releases it again at once ({@code hold} is false);
 * nothing in that window waits on the client thread, so the suspend cannot wedge the run.
 *
 * <p><b>Why the track half is not part of the session.</b> {@code detach} deletes every recorded
 * event, so the snapshot has to be read before it — and the trackers then demonstrate their point
 * best on an empty log with no session at all: {@code GET /debug/status} must report
 * {@code attached:false} while {@code POST /debug/track} still registers. The tracked value is the
 * {@code marker} field of a screen the scenario itself opened, sampled through the {@code screen}
 * root, so the only changes the tracker can report are the numbers this scenario wrote into it. That
 * is the tracker's documented advice taken literally — follow the value, not a mutable holder of it —
 * and it keeps the staged change independent of what the client does to its own screens: closing a
 * screen would not do, because a world-less client substitutes a fresh title screen rather than
 * {@code null}, and the scenario would then be asserting on Minecraft's screen policy rather than on
 * the tracker.
 *
 * <p><b>What the track half pins.</b> {@link TrackScreen#doubled()} is a value the screen computes
 * and stores nowhere, so {@code screen}/{@code doubled} is a path only the getter fallback can
 * resolve: registering it with {@code fieldOnly:true} must be refused with {@code BAD_REQUEST},
 * and registering the very same path without {@code fieldOnly} must succeed — one pair of requests
 * proves both the refusal and that the fallback is still there. The registered trackers watch
 * {@code marker} (a field, so {@code fieldOnly:true} resolves it as usual) while the scenario moves
 * it twice on separate steps, which is what makes the second change event measurable: every change
 * after a tracker's first carries {@code deltaMs}, and there is no predecessor to measure the first
 * one against.
 */
@ClientScenario(
    name = "cloudlib.agentDebug",
    group = "agenttools",
    tags = {"agenttools"},
    requiresWorld = false,
    hideGui = true,
    timeoutMs = 60_000,
    scenarioTimeoutMs = 180_000
)
public final class AgentDebugScenario {

    /** The argument the trigger passes; the snapshot's locals are pinned to it. */
    private static final int argumentValue = 21;

    /** The name of the value tracker the track half registers. */
    private static final String trackName = "cloudlib.agentDebug.screen";

    /** The tracker's path: the field {@link TrackScreen} carries for the scenario to move. */
    private static final String trackPath = "marker";

    /**
     * The name of the second tracker, registered over {@link #getterOnlyPath} without
     * {@code fieldOnly} — the control for the field-only refusal.
     */
    private static final String getterTrackName = "cloudlib.agentDebug.doubled";

    /** The path no type up {@link TrackScreen}'s hierarchy declares as a field. */
    private static final String getterOnlyPath = "doubled";

    /** What {@link TrackScreen#marker} holds when the trackers are registered. */
    private static final int trackBefore = 0;

    /** What the scenario writes into {@link TrackScreen#marker} to stage the first change. */
    private static final int trackAfter = 7;

    /** The second value written into {@link TrackScreen#marker}; its change event carries deltaMs. */
    private static final int trackThird = 21;

    /** The method the breakpoint is armed on. */
    private static final String targetMethod = "breakpointTarget";

    /** How long a background thread lets a debug event take to appear before giving up. */
    private static final long eventDeadlineMs = 20_000L;

    /** How often a background thread re-reads the event page while it waits. */
    private static final long pollIntervalMs = 50L;

    /** How many times the target actually ran, which is the only evidence the trigger landed. */
    private static final AtomicInteger targetInvocations = new AtomicInteger();

    /**
     * The breakpoint's target: a plain static method the probe arms and the scenario then calls. It
     * counts its own invocations so the report can pin that the trigger ran, and the scenario can
     * check its argument out of the captured frame's locals.
     */
    static int breakpointTarget(int value) {
        targetInvocations.incrementAndGet();
        return value * 2;
    }

    public void define(ScenarioBuilder build) {
        DebugProbe probe = new DebugProbe();
        TrackScreen tracked = new TrackScreen();
        build.guiScale(2).log("agentDebug: attach JDI, arm a breakpoint, read the snapshot, then track a value")
                .action("start the agent server on an OS-chosen port", context -> probe.startServer())
                .check(
                    "the agent server is running",
                    AgentServers::isRunning,
                    () -> "running=" + AgentServers.isRunning()
                ).check("the server published a bound port", () -> probe.port > 0, () -> "port=" + probe.port)

                .action("run the session conversation on a background thread", context -> probe.startSession())
                .waitUntil("the debug session is attached and the breakpoint armed", probe::sessionReady)

                .check(
                    "POST /debug/detach before any attach answers 200 NOT_RUNNING",
                    () -> envelopeError(probe.detachBeforeAttach, 200, "NOT_RUNNING"),
                    () -> describe(probe.detachBeforeAttach)
                )
                .check(
                    "POST /debug/attach answers attached:true with the JDWP port",
                    () -> attachShape(probe.attach),
                    () -> describe(probe.attach)
                )
                .check(
                    "POST /debug/breakpoint arms the target method",
                    () -> "ARMED".equals(text(data(probe.breakpoint), "state")),
                    () -> describe(probe.breakpoint)
                )
                .check(
                    "the session conversation reported no failure",
                    () -> probe.sessionFailure == null,
                    () -> String.valueOf(probe.sessionFailure)
                )

                .action("call the armed target from the client thread", context -> probe.trigger())
                .waitUntil("the breakpoint hit, its snapshot and the detach are in", probe::sessionFinished)

                .check(
                    "GET /debug/events captured the hit for that probe",
                    () -> breakpointEventShape(probe),
                    () -> describe(probe.lastEvents)
                )
                .check(
                    "GET /debug/frames names the target method",
                    () -> snapshotNamesTarget(probe),
                    () -> describe(probe.frames)
                )
                .check(
                    "GET /debug/frames carries the argument in the innermost frame's locals",
                    () -> snapshotArgument(probe, argumentValue),
                    () -> describe(probe.frames)
                )
                .check(
                    "the breakpoint target ran exactly once",
                    () -> targetInvocations.get() == 1,
                    () -> "invocations=" + targetInvocations.get()
                )
                .check(
                    "POST /debug/resume with nothing held answers resumed:0",
                    () -> resumeShape(probe.resume),
                    () -> describe(probe.resume)
                )
                .check(
                    "POST /debug/detach answers ok:true",
                    () -> boolMember(data(probe.detach), "detached") == Boolean.TRUE,
                    () -> describe(probe.detach)
                )
                .check(
                    "GET /debug/status after the detach reports attached:false",
                    () -> boolMember(data(probe.statusAfterDetach), "attached") == Boolean.FALSE,
                    () -> describe(probe.statusAfterDetach)
                )

                .openScreen(() -> tracked).awaitScreen(TrackScreen.class)
                .action("register the screen trackers on a background thread", context -> probe.startTrack())
                .waitUntil("the trackers are registered", probe::trackReady)

                .check(
                    "GET /debug/status reports no attached session before the tracker is registered",
                    () -> boolMember(data(probe.statusBeforeTrack), "attached") == Boolean.FALSE,
                    () -> describe(probe.statusBeforeTrack)
                )
                .check(
                    "POST /debug/track registers the fieldOnly screen tracker without a session",
                    () -> trackShape(probe.track),
                    () -> describe(probe.track)
                )
                .check(
                    "POST /debug/track with fieldOnly:true refuses a getter-only path",
                    () -> envelopeError(probe.fieldOnlyRefusal, 200, "BAD_REQUEST"),
                    () -> describe(probe.fieldOnlyRefusal)
                )
                .check(
                    "POST /debug/track without fieldOnly resolves that same path through the getter",
                    () -> getterTrackShape(probe.getterFallback),
                    () -> describe(probe.getterFallback)
                )

                .action("move the tracked field", context -> tracked.mark(trackAfter))
                .waitUntil("the tick tracker saw the first value change", probe::firstChangeSeen)

                .check(
                    "the tick tracker reported the first value change",
                    () -> trackEventShape(probe),
                    () -> describe(probe.lastEvents)
                )
                .check(
                    "the first change of a tracker carries no deltaMs",
                    () -> intMember(probe.firstTrackEvent, "deltaMs") == null,
                    () -> describe(probe.lastEvents)
                )

                .action("move the tracked field a second time", context -> tracked.mark(trackThird))
                .waitUntil("the tick tracker saw the second value change", probe::trackFinished)

                .check(
                    "the second change carries a positive deltaMs since the first",
                    () -> trackDeltaShape(probe),
                    () -> describe(probe.lastEvents)
                )
                .check(
                    "POST /debug/track/remove answers removed:true for every tracker",
                    () -> removalsShape(probe),
                    () -> describe(probe.remove)
                )
                .check(
                    "the track conversation reported no failure",
                    () -> probe.trackFailure == null,
                    () -> String.valueOf(probe.trackFailure)
                )

                .teardown(() -> {
                    probe.shutdown();
                    AgentServers.stop();
                    Minecraft.getInstance().setScreen(null);
                });
    }

    /** Whether the reply is {@code /debug/attach}'s payload: attached, on a real JDWP port. */
    private static boolean attachShape(@Nullable Reply reply) {
        JsonObject data = data(reply);
        if (data == null || boolMember(data, "attached") != Boolean.TRUE) {
            return false;
        }
        Integer port = intMember(data, "jdwpPort");
        return port != null && port > 0;
    }

    /** Whether {@code /debug/resume} answered that no thread was being held. */
    private static boolean resumeShape(@Nullable Reply reply) {
        Integer resumed = intMember(data(reply), "resumed");
        return resumed != null && resumed == 0;
    }

    /**
     * Whether the captured event is a breakpoint hit on this scenario's own probe and carries the
     * envelope members every event has.
     */
    private static boolean breakpointEventShape(DebugProbe probe) {
        JsonObject event = probe.breakpointEvent;
        if (event == null || probe.breakpointId < 0) {
            return false;
        }
        return "breakpoint".equals(text(event, "kind"))
                && intMember(event, "seq") != null
                && intMember(event, "tick") != null
                && intMember(event, "probeId") != null
                && intMember(event, "probeId") == probe.breakpointId;
    }

    /** Whether the snapshot's innermost frame is the armed method of this class. */
    private static boolean snapshotNamesTarget(DebugProbe probe) {
        JsonObject location = objectMember(data(probe.frames), "location");
        return location != null
                && AgentDebugScenario.class.getName().equals(text(location, "class"))
                && targetMethod.equals(text(location, "method"))
                && intMember(location, "line") != null;
    }

    /** Whether the innermost frame's locals carry {@code value} with the value the trigger passed. */
    private static boolean snapshotArgument(DebugProbe probe, int expected) {
        JsonObject frame = firstFrame(data(probe.frames));
        Integer value = intMember(objectMember(frame, "locals"), "value");
        return value != null && value == expected;
    }

    /**
     * Whether the reply is the registered {@code fieldOnly} {@code screen}/{@code marker} tracker's
     * descriptor. The descriptor has to echo the flag, or a registration that silently ignored the
     * argument would look exactly like one that honoured it.
     */
    private static boolean trackShape(@Nullable Reply reply) {
        return descriptorShape(reply, trackName, trackPath, true);
    }

    /**
     * Whether the reply is the control tracker's descriptor: the same {@code screen} root over the
     * getter-only path, registered without {@code fieldOnly}.
     */
    private static boolean getterTrackShape(@Nullable Reply reply) {
        return descriptorShape(reply, getterTrackName, getterOnlyPath, false);
    }

    /** Whether the reply is an {@code ok} tracker descriptor naming this root, path and flag. */
    private static boolean descriptorShape(@Nullable Reply reply, String name, String path, boolean fieldOnly) {
        if (!envelopeOk(reply)) {
            return false;
        }
        JsonObject data = data(reply);
        Boolean flag = boolMember(data, "fieldOnly");
        return name.equals(text(data, "name"))
                && "screen".equals(text(data, "root"))
                && path.equals(text(data, "path"))
                && flag != null
                && flag == fieldOnly;
    }

    /**
     * Whether the tracker reported the first change the scenario staged — {@link TrackScreen#marker}
     * moving from {@link #trackBefore} to {@link #trackAfter} — with both ends of the change on the
     * event, which is the tracker's whole contract: one sample per tick, and an event only when the
     * sampled value is no longer the one before it.
     */
    private static boolean trackEventShape(DebugProbe probe) {
        JsonObject event = probe.firstTrackEvent;
        if (event == null || !trackName.equals(text(event, "name"))) {
            return false;
        }
        Integer from = intMember(event, "from");
        Integer to = intMember(event, "to");
        return from != null && from == trackBefore && to != null && to == trackAfter;
    }

    /**
     * Whether the second change event — {@link TrackScreen#marker} moving from {@link #trackAfter}
     * to {@link #trackThird} — carries a {@code deltaMs} greater than zero, measured from the
     * tracker's own first change event.
     */
    private static boolean trackDeltaShape(DebugProbe probe) {
        JsonObject event = probe.secondTrackEvent;
        if (event == null || !trackName.equals(text(event, "name"))) {
            return false;
        }
        Integer from = intMember(event, "from");
        Integer to = intMember(event, "to");
        Integer delta = intMember(event, "deltaMs");
        return from != null && from == trackAfter && to != null && to == trackThird && delta != null && delta > 0;
    }

    /** Whether both trackers the scenario registered were removed, and acked by name. */
    private static boolean removalsShape(DebugProbe probe) {
        return removedShape(probe.remove, trackName) && removedShape(probe.getterRemove, getterTrackName);
    }

    /** Whether a {@code /debug/track/remove} reply is {@code {name, removed:true}} for that name. */
    private static boolean removedShape(@Nullable Reply reply, String name) {
        JsonObject data = data(reply);
        return boolMember(data, "removed") == Boolean.TRUE && name.equals(text(data, "name"));
    }

    /** The innermost frame of a {@code /debug/frames} payload, or {@code null}. */
    private static @Nullable JsonObject firstFrame(@Nullable JsonObject data) {
        JsonArray frames = arrayMember(data, "frames");
        if (frames == null || frames.isEmpty()) {
            return null;
        }
        JsonElement first = frames.get(0);
        return first instanceof JsonObject frame ? frame : null;
    }

    /** Whether the body is the shared envelope with {@code schema:1}, {@code ok:true} and data. */
    private static boolean envelopeOk(@Nullable Reply reply) {
        if (reply == null || reply.status() != 200) {
            return false;
        }
        JsonObject envelope = parse(reply.body());
        if (envelope == null) {
            return false;
        }
        JsonElement schema = envelope.get("schema");
        JsonElement ok = envelope.get("ok");
        JsonElement tick = envelope.get("tick");
        return schema != null
                && schema.isJsonPrimitive()
                && schema.getAsInt() == 1
                && ok != null
                && ok.isJsonPrimitive()
                && ok.getAsBoolean()
                && tick != null
                && tick.isJsonPrimitive()
                && envelope.has("data");
    }

    /** Whether the reply carries the given status and the failure envelope with exactly {@code code}. */
    private static boolean envelopeError(@Nullable Reply reply, int status, String code) {
        if (reply == null || reply.status() != status) {
            return false;
        }
        JsonObject envelope = parse(reply.body());
        if (envelope == null) {
            return false;
        }
        JsonElement schema = envelope.get("schema");
        JsonElement ok = envelope.get("ok");
        if (schema == null || !schema.isJsonPrimitive() || schema.getAsInt() != 1) {
            return false;
        }
        if (ok == null || !ok.isJsonPrimitive() || ok.getAsBoolean()) {
            return false;
        }
        JsonObject error = objectMember(envelope, "error");
        return error != null && code.equals(text(error, "code"));
    }

    private static @Nullable JsonObject parse(@Nullable String body) {
        if (body == null) {
            return null;
        }
        try {
            JsonElement parsed = JsonParser.parseString(body);
            return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static @Nullable JsonObject data(@Nullable Reply reply) {
        JsonObject envelope = reply == null ? null : parse(reply.body());
        JsonElement data = envelope == null ? null : envelope.get("data");
        return data instanceof JsonObject object ? object : null;
    }

    /** An object member of an object, or {@code null} when it is absent or not an object. */
    private static @Nullable JsonObject objectMember(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        return value instanceof JsonObject nested ? nested : null;
    }

    /** An array member of an object, or {@code null} when it is absent or not an array. */
    private static @Nullable JsonArray arrayMember(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        return value instanceof JsonArray array ? array : null;
    }

    /** A string member of an object, or {@code null} when it is absent, JSON null or not a string. */
    private static @Nullable String text(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) {
            return null;
        }
        return value.getAsString();
    }

    /** An integer member of an object, or {@code null} when it is absent or not a number. */
    private static @Nullable Integer intMember(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            return null;
        }
        return value.getAsInt();
    }

    /** A boolean member of an object, or {@code null} when it is absent or not a boolean. */
    private static @Nullable Boolean boolMember(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            return null;
        }
        return value.getAsBoolean();
    }

    /** The HTTP status and a short rendering of the body, so a failed check says what came back. */
    private static String describe(@Nullable Reply reply) {
        if (reply == null) {
            return "no response";
        }
        String body = reply.body();
        String shown = body == null ? "no body" : (body.length() <= 400 ? body : body.substring(0, 400) + "…");
        return "status=" + reply.status() + " body=" + shown;
    }

    /** One HTTP answer: the status the probe must judge on and the body it must parse. */
    record Reply(int status, String body) {}

    /**
     * The screen the tracked value lives on: a plain {@link Screen} whose one piece of state the
     * scenario moves under the tracker's feet. It is left private with a setter so the tracker's
     * reflection has to reach the field itself, and so the value only moves when the scenario says
     * so — a screen Minecraft resizes or re-inits must not produce a spurious event.
     */
    static final class TrackScreen extends Screen {

        /** The tracked value: sampled by the {@code screen}/{@code marker} tracker every tick. */
        private int marker = trackBefore;

        TrackScreen() {
            super(Component.literal("cloudlib agentDebug track target"));
        }

        /** Writes the tracked value; the caller is the client thread the tick sampler runs on. */
        void mark(int value) {
            marker = value;
        }

        /**
         * A value the screen computes and stores nowhere, so the only way to reach it by reflection
         * is the getter fallback — the path a {@code fieldOnly} tracker must refuse.
         */
        public int doubled() {
            return marker * 2;
        }
    }

    /**
     * The bound port and both conversations, handed between the client thread and the two workers.
     * Every field a step reads is written once by a worker before the flag the step waits on is set,
     * so the volatile flags are the whole handshake.
     */
    static final class DebugProbe {

        private volatile int port = -1;

        private volatile boolean sessionReady;
        private volatile boolean sessionFinished;
        private volatile boolean trackReady;
        private volatile boolean firstChangeSeen;
        private volatile boolean trackFinished;

        private volatile @Nullable String sessionFailure;
        private volatile @Nullable String trackFailure;

        private volatile @Nullable Reply detachBeforeAttach;
        private volatile @Nullable Reply attach;
        private volatile @Nullable Reply breakpoint;
        private volatile @Nullable Reply frames;
        private volatile @Nullable Reply resume;
        private volatile @Nullable Reply detach;
        private volatile @Nullable Reply statusAfterDetach;

        private volatile @Nullable Reply statusBeforeTrack;
        private volatile @Nullable Reply track;
        private volatile @Nullable Reply fieldOnlyRefusal;
        private volatile @Nullable Reply getterFallback;
        private volatile @Nullable Reply getterRemove;
        private volatile @Nullable Reply remove;

        /**
         * The last {@code /debug/events} page either phase read. The two phases never overlap — the
         * session phase is finished before the track phase starts — so one field serves both as the
         * evidence a failed event check is diagnosed from.
         */
        private volatile @Nullable Reply lastEvents;

        private volatile int breakpointId = -1;
        private volatile @Nullable JsonObject breakpointEvent;
        private volatile @Nullable JsonObject firstTrackEvent;
        private volatile @Nullable JsonObject secondTrackEvent;

        private static final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

        /** Binds the loopback transport and reads the port it landed on. */
        void startServer() {
            port = -1;
            try {
                AgentServers.start(0);
                port = AgentServerState.boundPort();
            } catch (RuntimeException e) {
                sessionFailure = "could not start the agent server: " + e;
            }
        }

        /** Arms the breakpoint and then waits for its hit on a daemon thread. */
        void startSession() {
            sessionReady = false;
            sessionFinished = false;
            sessionFailure = null;
            Thread worker = new Thread(this::runSession, "cloudlib-agent-debug-session");
            worker.setDaemon(true);
            worker.start();
        }

        /** Registers the trackers and then waits for their two events on a daemon thread. */
        void startTrack() {
            trackReady = false;
            firstChangeSeen = false;
            trackFinished = false;
            trackFailure = null;
            Thread worker = new Thread(this::runTrack, "cloudlib-agent-debug-track");
            worker.setDaemon(true);
            worker.start();
        }

        /** Whether the session phase has armed its breakpoint, succeed or fail. */
        boolean sessionReady() {
            return sessionReady;
        }

        /** Whether the session phase is over, succeed or fail. */
        boolean sessionFinished() {
            return sessionFinished;
        }

        /** Whether the track phase has registered its trackers, succeed or fail. */
        boolean trackReady() {
            return trackReady;
        }

        /** Whether the track phase has seen the first change, succeed or fail. */
        boolean firstChangeSeen() {
            return firstChangeSeen;
        }

        /** Whether the track phase is over, succeed or fail. */
        boolean trackFinished() {
            return trackFinished;
        }

        /** Calls the armed target once, on whichever thread the caller is on. */
        void trigger() {
            breakpointTarget(argumentValue);
        }

        /** Best-effort cleanup for an aborted run: drop every tracker, then the session. */
        void shutdown() {
            if (port <= 0) {
                return;
            }
            try {
                for (String tracker : new String[]{trackName, getterTrackName}) {
                    JsonObject name = new JsonObject();
                    name.addProperty("name", tracker);
                    post("/debug/track/remove", name.toString());
                }
            } catch (Throwable ignored) {
                // Nothing to clean up, or the server is already gone.
            }
            try {
                post("/debug/detach", "{}");
            } catch (Throwable ignored) {
                // Detach is only reachable while attached; a failure here changes nothing.
            }
        }

        private void runSession() {
            try {
                // The cursor is read before the probe is armed so the poll only ever sees events
                // recorded after this point, whatever the log already held.
                detachBeforeAttach = post("/debug/detach", "{}");
                attach = post("/debug/attach", "{}");
                if (!attachShape(attach)) {
                    sessionFailure = "the debug session did not attach: " + describe(attach);
                    sessionReady = true;
                    return;
                }
                long cursor = latestSeq(get("/debug/events?limit=1"));
                JsonObject request = new JsonObject();
                request.addProperty("className", AgentDebugScenario.class.getName());
                request.addProperty("method", targetMethod);
                request.addProperty("hold", false);
                breakpoint = post("/debug/breakpoint", request.toString());
                Integer id = intMember(data(breakpoint), "id");
                breakpointId = id == null ? -1 : id;
                sessionReady = true;
                if (breakpointId < 0) {
                    sessionFailure = "the breakpoint was not registered: " + describe(breakpoint);
                    return;
                }

                breakpointEvent = pollEvent(cursor, "breakpoint", breakpointId, null);
                if (breakpointEvent == null) {
                    sessionFailure = "no breakpoint event was recorded within " + eventDeadlineMs + " ms";
                    return;
                }
                long hitSeq = eventSeq(breakpointEvent);
                frames = get("/debug/frames?event=" + hitSeq);
                resume = post("/debug/resume", "{}");
                detach = post("/debug/detach", "{}");
                statusAfterDetach = get("/debug/status");
            } catch (Throwable t) {
                sessionFailure = "the session conversation failed: " + t;
            } finally {
                sessionFinished = true;
            }
        }

        private void runTrack() {
            try {
                statusBeforeTrack = get("/debug/status");
                JsonObject request = new JsonObject();
                request.addProperty("name", trackName);
                request.addProperty("root", "screen");
                request.addProperty("path", trackPath);
                request.addProperty("fieldOnly", true);
                track = post("/debug/track", request.toString());
                if (!envelopeOk(track)) {
                    trackFailure = "the tracker was not registered: " + describe(track);
                    trackReady = true;
                    return;
                }

                // The same getter-only path twice: refused while fieldOnly is set, accepted
                // without it, which is the pair the checks read as "the fallback is still there".
                JsonObject refused = new JsonObject();
                refused.addProperty("name", getterTrackName);
                refused.addProperty("root", "screen");
                refused.addProperty("path", getterOnlyPath);
                refused.addProperty("fieldOnly", true);
                fieldOnlyRefusal = post("/debug/track", refused.toString());

                JsonObject fallback = new JsonObject();
                fallback.addProperty("name", getterTrackName);
                fallback.addProperty("root", "screen");
                fallback.addProperty("path", getterOnlyPath);
                getterFallback = post("/debug/track", fallback.toString());
                trackReady = true;

                firstTrackEvent = pollEvent(0L, "track", -1, trackName);
                firstChangeSeen = true;
                if (firstTrackEvent == null) {
                    trackFailure = "no first track event was recorded within " + eventDeadlineMs + " ms";
                    return;
                }

                secondTrackEvent = pollEvent(eventSeq(firstTrackEvent), "track", -1, trackName);
                if (secondTrackEvent == null) {
                    trackFailure = "no second track event was recorded within " + eventDeadlineMs + " ms";
                    return;
                }

                remove = removeTracker(trackName);
                getterRemove = removeTracker(getterTrackName);
            } catch (Throwable t) {
                trackFailure = "the track conversation failed: " + t;
            } finally {
                trackFinished = true;
            }
        }

        private Reply removeTracker(String name) throws Exception {
            JsonObject request = new JsonObject();
            request.addProperty("name", name);
            return post("/debug/track/remove", request.toString());
        }

        /**
         * Polls {@code /debug/events} until one event matches, or the deadline passes. The kind, the
         * probe id ({@code -1} for any) and the tracker name ({@code null} for any) are the whole
         * filter; every page read is kept so a check that failed can say what the log held.
         */
        private @Nullable JsonObject pollEvent(long after, String kind, int probeId, @Nullable String name)
                throws Exception {
            long deadline = System.currentTimeMillis() + eventDeadlineMs;
            while (System.currentTimeMillis() < deadline) {
                lastEvents = get("/debug/events?after=" + after + "&limit=64");
                JsonArray events = arrayMember(data(lastEvents), "events");
                if (events != null) {
                    for (JsonElement element : events) {
                        if (element instanceof JsonObject event
                                && kind.equals(text(event, "kind"))
                                && (probeId < 0 || probeId == longOr(event, "probeId", -1L))
                                && (name == null || name.equals(text(event, "name")))) {
                            return event;
                        }
                    }
                }
                Thread.sleep(pollIntervalMs);
            }
            return null;
        }

        private Reply get(String path) throws Exception {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .timeout(Duration.ofSeconds(10)).GET().build();
            return send(request);
        }

        private Reply post(String path, String json) throws Exception {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json)).build();
            return send(request);
        }

        private static Reply send(HttpRequest request) throws Exception {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return new Reply(response.statusCode(), response.body());
        }

        /** The {@code latestSeq} high-water mark of an events page, or {@code 0}. */
        private static long latestSeq(@Nullable Reply reply) {
            return longOr(data(reply), "latestSeq", 0L);
        }

        /** The {@code seq} member of an event. */
        private static long eventSeq(JsonObject event) {
            return longOr(event, "seq", -1L);
        }

        private static long longOr(@Nullable JsonObject object, String member, long fallback) {
            JsonElement value = object == null ? null : object.get(member);
            if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
                return fallback;
            }
            return value.getAsLong();
        }
    }
}
