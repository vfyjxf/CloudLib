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
 * The {@code /debug} scope surface end to end: two callers that must not see or delete each other's
 * resources, a reference-counted attach, per-scope event filtering, a TTL that reclaims an
 * abandoned scope, and a close that reports exactly what it deleted.
 *
 * <p><b>Why the requests are not made from a step.</b> Every {@code /debug/*} route except
 * {@code /debug/track} is a direct route answered by the HTTP handler thread — see
 * {@link dev.vfyjxf.cloudlib.uitest.agent.AgentDebugScenario}'s note on the same point — so the
 * whole conversation can run on a background daemon thread while the client thread only opens the
 * screen, moves the tracked value and reads the captured replies. The one hopped route,
 * {@code /debug/track}, is called from a worker only while the client thread is inside a
 * {@code waitUntil} poll, which lets the queued hop run.
 *
 * <p><b>What it pins.</b> Scopes A and B are opened and each gets its own token; A arms a
 * breakpoint and registers a tracker while B registers a tracker, and every listing is asserted to
 * contain only its own scope's entries. B then tries to delete A's breakpoint and A's tracker, and
 * tries a listing with A's token — all three must answer {@code NOT_FOUND}, the same answer an
 * absent resource gets. A, B and then a third scope E all attach to the one session; closing E must
 * report {@code probesRemoved:1, trackersRemoved:2, attachReleased:true} without disturbing the
 * session A and B still hold, A's detach must leave the session attached for B, and B's detach —
 * the last hold — must dispose it. A tracker change on A's scope is then visible only to A's
 * events, and A's event is unreadable through B's frames. Scope C is opened with a two-second TTL
 * and must vanish from {@code /debug/scopes} once its tracker has stopped being touched, while D's
 * long-lived tracker survives. Finally a fresh scope F re-attaches after the session was fully
 * disposed: it must report {@code attached:true} on the JDWP port, arm a breakpoint on this class's
 * own {@link #scopedTarget(int)}, capture a hit when the method is called, and on close release the
 * rebuilt session — pinning that the JDWP listener outlives a disposed session.
 *
 * <p><b>The session's lifetime spans the phases.</b> The three attaching scopes overlap on purpose:
 * E attaches while A and B still hold, so closing E exercises a non-last release and the A/B pair
 * exercises the last one. The re-attach phase then proves the opposite end of the contract — that a
 * listener whose last session was disposed serves a whole new session, with probes that really
 * fire — which is why it runs after the last detach rather than needing its own listener. Nothing
 * here is registered without a scope, so the default scope stays empty and the unscoped
 * {@code cloudlib.agentDebug} conversation is unaffected; the teardown closes every scope the
 * scenario opened.
 */
@ClientScenario(
    name = "cloudlib.agentDebugScopes",
    group = "agenttools",
    tags = {"agenttools"},
    requiresWorld = false,
    hideGui = true,
    timeoutMs = 60_000,
    scenarioTimeoutMs = 180_000
)
public final class AgentDebugScopesScenario {

    /** How long a worker polls for an expected event before giving up. */
    private static final long eventDeadlineMs = 20_000L;

    /** How often a worker re-reads a page while it waits. */
    private static final long pollIntervalMs = 50L;

    /** How long the TTL phase waits for scope C to be harvested before failing. */
    private static final long ttlDeadlineMs = 15_000L;

    /** Scope C's TTL, the value the harvest is asserted against. */
    private static final int shortTtlSeconds = 2;

    /** What the tracked marker is moved to when scope A's tracker change is staged. */
    private static final int markerAfter = 11;

    /** The JDWP port the harness launches the client with, which a rebuilt session must report. */
    private static final int jdwpPort = 8791;

    /** What the rebuilt session's breakpoint trigger passes; the captured hit is pinned to it. */
    private static final int reattachArgument = 33;

    /** The method the breakpoint is armed on; armed for scope A and re-armed for scope F. */
    private static final String targetMethod = "scopedTarget";

    /** Counts how often the target ran, so the report can pin that the rebuilt session's hit landed. */
    private static final AtomicInteger targetInvocations = new AtomicInteger();

    static int scopedTarget(int value) {
        targetInvocations.incrementAndGet();
        return value * 2;
    }

    public void define(ScenarioBuilder build) {
        DebugProbe probe = new DebugProbe();
        ScopeScreen tracked = new ScopeScreen();
        build.guiScale(2).log("agentDebugScopes: isolate two scopes, share one attach, filter events, reap a TTL")
                .action("start the agent server on an OS-chosen port", context -> probe.startServer())
                .check(
                    "the agent server is running",
                    AgentServers::isRunning,
                    () -> "running=" + AgentServers.isRunning()
                ).check("the server published a bound port", () -> probe.port > 0, () -> "port=" + probe.port)

                .openScreen(() -> tracked).awaitScreen(ScopeScreen.class)

                .action("run the scope and isolation conversation", context -> probe.startScopes())
                .waitUntil("the scope and isolation conversation finished", probe::scopesReady)
                .check(
                    "POST /debug/scope opens scope A with a token",
                    () -> scopeShape(probe.openA),
                    () -> describe(probe.openA)
                ).check(
                    "POST /debug/scope opens scope B with a token",
                    () -> scopeShape(probe.openB),
                    () -> describe(probe.openB)
                ).check(
                    "GET /debug/scopes lists exactly A and B, with counts and no token",
                    () -> scopesShape(probe),
                    () -> describe(probe.scopesList)
                ).check(
                    "GET /debug/breakpoints?scope=A sees only A's breakpoint",
                    () -> aBreakpointShape(probe),
                    () -> describe(probe.listABreakpoints)
                ).check(
                    "GET /debug/breakpoints?scope=B sees none of A's breakpoints",
                    () -> bBreakpointShape(probe),
                    () -> describe(probe.listBBreakpoints)
                ).check(
                    "GET /debug/tracks?scope=A sees only A's tracker",
                    () -> aTracksShape(probe),
                    () -> describe(probe.listATracks)
                ).check(
                    "GET /debug/tracks?scope=B sees only B's tracker",
                    () -> bTracksShape(probe),
                    () -> describe(probe.listBTracks)
                ).check(
                    "scope B cannot remove scope A's breakpoint by id: NOT_FOUND",
                    () -> envelopeError(probe.removeByB, 200, "NOT_FOUND"),
                    () -> describe(probe.removeByB)
                ).check(
                    "scope B cannot remove scope A's tracker by name: NOT_FOUND",
                    () -> envelopeError(probe.removeTrackByB, 200, "NOT_FOUND"),
                    () -> describe(probe.removeTrackByB)
                ).check(
                    "a listing under scope B with scope A's token is NOT_FOUND",
                    () -> envelopeError(probe.badToken, 200, "NOT_FOUND"),
                    () -> describe(probe.badToken)
                )
                .check(
                    "the scope and isolation conversation reported no failure",
                    () -> probe.scopesFailure == null,
                    () -> String.valueOf(probe.scopesFailure)
                )

                .action("move the value scope A's tracker follows", context -> tracked.mark(markerAfter))
                .action("run the event-filter conversation", context -> probe.startEvents())
                .waitUntil("the event-filter conversation finished", probe::eventsReady)

                .check(
                    "the tick tracker event for A carries scope A",
                    () -> eventScopeShape(probe),
                    () -> describe(probe.eventsA)
                )
                .check(
                    "scope B's events do not contain A's track event",
                    () -> bEventsExcludeA(probe),
                    () -> describe(probe.eventsB)
                )
                .check(
                    "the unscoped (default scope) events do not contain A's track event",
                    () -> defaultEventsExcludeA(probe),
                    () -> describe(probe.eventsDefault)
                )
                .check(
                    "scope A can read the frames of its own event",
                    () -> framesOfA(probe),
                    () -> describe(probe.framesA)
                )
                .check(
                    "scope B cannot read A's event through frames: NOT_FOUND",
                    () -> envelopeError(probe.framesByB, 200, "NOT_FOUND"),
                    () -> describe(probe.framesByB)
                )
                .check(
                    "the event-filter conversation reported no failure",
                    () -> probe.eventsFailure == null,
                    () -> String.valueOf(probe.eventsFailure)
                )

                .action("run the TTL and close conversations", context -> probe.startTtlClose())
                .waitUntil("the TTL and close conversations finished", probe::ttlCloseReady)

                .check(
                    "before its TTL, scope C is listed with a tracker and a two-second TTL",
                    () -> ttlBeforeShape(probe),
                    () -> describe(probe.scopesBeforeTtl)
                )
                .check(
                    "scope C disappears from /debug/scopes once its TTL is reaped",
                    () -> cReaped(probe),
                    () -> describe(probe.scopesAfterTtl)
                )
                .check(
                    "the long-lived scope D keeps its tracker through the reap",
                    () -> dSurvives(probe),
                    () -> describe(probe.scopesAfterTtl)
                )
                .check(
                    "a call to the reaped scope C is NOT_FOUND",
                    () -> envelopeError(probe.tracksC, 200, "NOT_FOUND"),
                    () -> describe(probe.tracksC)
                )
                .check(
                    "closing scope E with a wrong token is NOT_FOUND",
                    () -> envelopeError(probe.closeEWrong, 200, "NOT_FOUND"),
                    () -> describe(probe.closeEWrong)
                )
                .check(
                    "POST /debug/scope/close reports the cleanup summary",
                    () -> closeShape(probe),
                    () -> describe(probe.closeE)
                )
                .check(
                    "closing scope E left the shared session attached for A and B",
                    () -> boolMember(data(probe.statusAfterCloseE), "attached") == Boolean.TRUE,
                    () -> describe(probe.statusAfterCloseE)
                )
                .check(
                    "the closed scope E is gone while A and B stay listed",
                    () -> eGoneAfterClose(probe),
                    () -> describe(probe.scopesAfterClose)
                )
                .check(
                    "after scope A detaches, the session is still attached for B",
                    () -> boolMember(data(probe.statusAfterADetach), "attached") == Boolean.TRUE,
                    () -> describe(probe.statusAfterADetach)
                )
                .check(
                    "after scope B detaches, the last holder released the session",
                    () -> boolMember(data(probe.statusAfterBDetach), "attached") == Boolean.FALSE,
                    () -> describe(probe.statusAfterBDetach)
                )
                .check(
                    "the TTL and close conversations reported no failure",
                    () -> probe.ttlCloseFailure == null,
                    () -> String.valueOf(probe.ttlCloseFailure)
                )

                .action(
                    "open and attach a fresh scope after the session was fully disposed",
                    context -> probe.startReattach()
                ).waitUntil("the rebuilt session is attached and armed", probe::reattachReady)

                .check(
                    "after a full detach the listener serves a rebuilt session on the JDWP port",
                    () -> reattachAttachShape(probe),
                    () -> describe(probe.attachF)
                )
                .check(
                    "the rebuilt session arms a breakpoint on the target method",
                    () -> reattachBreakpointShape(probe),
                    () -> describe(probe.breakpointF)
                )

                .action("call the armed target on the rebuilt session", context -> probe.triggerReattach())
                .action(
                    "capture the rebuilt session's hit and release its scope",
                    context -> probe.startReattachCapture()
                ).waitUntil("the rebuilt session captured the hit and released scope F", probe::reattachFinished)

                .check(
                    "the rebuilt session captured a scope-F breakpoint hit at the target",
                    () -> reattachEventShape(probe),
                    () -> describe(probe.eventsF)
                )
                .check(
                    "the rebuilt session's breakpoint target ran exactly once",
                    () -> targetInvocations.get() == 1,
                    () -> "invocations=" + targetInvocations.get()
                )
                .check(
                    "POST /debug/scope/close on scope F reports its cleanup",
                    () -> reattachCloseShape(probe),
                    () -> describe(probe.closeF)
                )
                .check(
                    "closing scope F disposed the rebuilt session",
                    () -> boolMember(data(probe.statusAfterFClose), "attached") == Boolean.FALSE,
                    () -> describe(probe.statusAfterFClose)
                )
                .check(
                    "the released scope F is gone from /debug/scopes",
                    () -> fGoneAfterClose(probe),
                    () -> describe(probe.scopesAfterFClose)
                )
                .check(
                    "the rebuilt-session conversation reported no failure",
                    () -> probe.reattachFailure == null,
                    () -> String.valueOf(probe.reattachFailure)
                )

                .teardown(() -> {
                    probe.shutdown();
                    AgentServers.stop();
                    Minecraft.getInstance().setScreen(null);
                });
    }

    // region checks

    /** Whether a {@code /debug/scope} reply carries a positive id, a name and a non-blank token. */
    private static boolean scopeShape(@Nullable Reply reply) {
        if (!envelopeOk(reply)) {
            return false;
        }
        JsonObject data = data(reply);
        Integer scope = intMember(data, "scope");
        String token = text(data, "token");
        return scope != null && scope > 0 && text(data, "name") != null && token != null && !token.isBlank();
    }

    /** Whether {@code /debug/scopes} lists exactly A and B with the right counts and no token. */
    private static boolean scopesShape(DebugProbe probe) {
        JsonArray scopes = scopesArray(probe.scopesList);
        if (scopes == null || scopes.size() != 2) {
            return false;
        }
        JsonObject a = findScope(scopes, probe.scopeA);
        JsonObject b = findScope(scopes, probe.scopeB);
        if (a == null || b == null) {
            return false;
        }
        return intMemberIs(a, "breakpoints", 1)
                && intMemberIs(a, "tracks", 1)
                && boolMember(a, "attachHeld") == Boolean.TRUE
                && intMemberIs(b, "breakpoints", 0)
                && intMemberIs(b, "tracks", 1)
                && boolMember(b, "attachHeld") == Boolean.TRUE
                && a.get("token") == null
                && b.get("token") == null;
    }

    /** Whether A's breakpoint listing is exactly its own armed breakpoint. */
    private static boolean aBreakpointShape(DebugProbe probe) {
        JsonArray list = arrayMember(data(probe.listABreakpoints), "breakpoints");
        if (list == null || list.size() != 1 || probe.breakpointId < 0) {
            return false;
        }
        JsonObject probe0 = asObject(list.get(0));
        return probe0 != null && intMemberIs(probe0, "id", probe.breakpointId);
    }

    /** Whether B's breakpoint listing is empty, so A's breakpoint is invisible to it. */
    private static boolean bBreakpointShape(DebugProbe probe) {
        JsonArray list = arrayMember(data(probe.listBBreakpoints), "breakpoints");
        return list != null && list.isEmpty();
    }

    /** Whether A's tracker listing contains only {@code a.marker}. */
    private static boolean aTracksShape(DebugProbe probe) {
        return tracksAre(probe.listATracks, "a.marker");
    }

    /** Whether B's tracker listing contains only {@code b.marker}. */
    private static boolean bTracksShape(DebugProbe probe) {
        return tracksAre(probe.listBTracks, "b.marker");
    }

    /** Whether a tracks reply names exactly {@code expected} and nothing else. */
    private static boolean tracksAre(@Nullable Reply reply, String expected) {
        JsonArray list = arrayMember(data(reply), "tracks");
        if (list == null || list.size() != 1) {
            return false;
        }
        JsonObject only = asObject(list.get(0));
        return only != null && expected.equals(text(only, "name"));
    }

    /** Whether the polled A event is a scope-A track event for {@code a.marker}, 0 → {@link #markerAfter}. */
    private static boolean eventScopeShape(DebugProbe probe) {
        JsonObject event = probe.trackEvent;
        if (event == null || probe.scopeA < 0) {
            return false;
        }
        return "track".equals(text(event, "kind"))
                && "a.marker".equals(text(event, "name"))
                && intMemberIs(event, "scope", probe.scopeA)
                && intMemberIs(event, "from", 0)
                && intMemberIs(event, "to", markerAfter);
    }

    /** Whether B's own event page contains no event from scope A. */
    private static boolean bEventsExcludeA(DebugProbe probe) {
        return !containsScope(probe.eventsB, probe.scopeA);
    }

    /** Whether the default-scope event page contains no event from scope A. */
    private static boolean defaultEventsExcludeA(DebugProbe probe) {
        return !containsScope(probe.eventsDefault, probe.scopeA);
    }

    /** Whether an events reply holds no event owned by {@code scope}. */
    private static boolean containsScope(@Nullable Reply reply, int scope) {
        JsonArray events = arrayMember(data(reply), "events");
        if (events == null) {
            return true;
        }
        for (JsonElement element : events) {
            JsonObject event = asObject(element);
            if (event != null && intMemberIs(event, "scope", scope)) {
                return true;
            }
        }
        return false;
    }

    /** Whether A's own frames read returns the event A already polled. */
    private static boolean framesOfA(DebugProbe probe) {
        return envelopeOk(probe.framesA) && intMemberIs(data(probe.framesA), "seq", probe.trackEventSeq);
    }

    /** Whether C and D are both present before the reap, C with a two-second TTL and D with a tracker. */
    private static boolean ttlBeforeShape(DebugProbe probe) {
        JsonArray scopes = scopesArray(probe.scopesBeforeTtl);
        if (scopes == null) {
            return false;
        }
        JsonObject c = findScope(scopes, probe.scopeC);
        JsonObject d = findScope(scopes, probe.scopeD);
        return c != null
                && intMemberIs(c, "ttlSeconds", shortTtlSeconds)
                && intMemberIs(c, "tracks", 1)
                && d != null
                && intMemberIs(d, "tracks", 1);
    }

    /** Whether scope C is absent from the listing taken once the reap should have happened. */
    private static boolean cReaped(DebugProbe probe) {
        JsonArray scopes = scopesArray(probe.scopesAfterTtl);
        return scopes != null && findScope(scopes, probe.scopeC) == null;
    }

    /** Whether D survived the reap and still owns its tracker. */
    private static boolean dSurvives(DebugProbe probe) {
        JsonArray scopes = scopesArray(probe.scopesAfterTtl);
        if (scopes == null) {
            return false;
        }
        JsonObject d = findScope(scopes, probe.scopeD);
        JsonArray tracks = arrayMember(data(probe.tracksD), "tracks");
        return d != null
                && intMemberIs(d, "tracks", 1)
                && tracks != null
                && tracks.size() == 1
                && "d.other".equals(text(asObject(tracks.get(0)), "name"));
    }

    /** Whether the close reply reports the exact cleanup of scope E and released its attach hold. */
    private static boolean closeShape(DebugProbe probe) {
        if (!envelopeOk(probe.closeE)) {
            return false;
        }
        JsonObject data = data(probe.closeE);
        return intMemberIs(data, "scope", probe.scopeE)
                && boolMember(data, "closed") == Boolean.TRUE
                && intMemberIs(data, "probesRemoved", 1)
                && intMemberIs(data, "trackersRemoved", 2)
                && boolMember(data, "attachReleased") == Boolean.TRUE;
    }

    /** Whether scope E is absent from the listing taken after its close. */
    private static boolean eGoneAfterClose(DebugProbe probe) {
        JsonArray scopes = scopesArray(probe.scopesAfterClose);
        return scopes != null && findScope(scopes, probe.scopeE) == null;
    }

    /**
     * Whether the rebuilt session attached: {@code ok}, {@code attached:true} and the JDWP port the
     * harness launched the client with. A stale reply from before the dispose would carry the same
     * shape, which is why the phase runs only after {@code /debug/status} reported
     * {@code attached:false}.
     */
    private static boolean reattachAttachShape(DebugProbe probe) {
        if (!envelopeOk(probe.attachF)) {
            return false;
        }
        JsonObject data = data(probe.attachF);
        return boolMember(data, "attached") == Boolean.TRUE && intMemberIs(data, "jdwpPort", jdwpPort);
    }

    /** Whether the rebuilt session's breakpoint armed with a positive id. */
    private static boolean reattachBreakpointShape(DebugProbe probe) {
        if (!envelopeOk(probe.breakpointF)) {
            return false;
        }
        JsonObject data = data(probe.breakpointF);
        Integer id = intMember(data, "id");
        return id != null && id > 0 && "ARMED".equals(text(data, "state"));
    }

    /**
     * Whether the rebuilt session captured a breakpoint hit at the target method, owned by scope F
     * and carrying the argument the trigger passed in its innermost frame's locals — a live session,
     * not a detached stub that merely answers.
     */
    private static boolean reattachEventShape(DebugProbe probe) {
        JsonObject event = probe.breakpointFEvent;
        if (event == null || probe.scopeF < 0 || probe.breakpointFId < 0) {
            return false;
        }
        if (!"breakpoint".equals(text(event, "kind"))
                || !intMemberIs(event, "scope", probe.scopeF)
                || !intMemberIs(event, "probeId", probe.breakpointFId)) {
            return false;
        }
        JsonObject location = objectMember(event, "location");
        if (location == null || !targetMethod.equals(text(location, "method"))) {
            return false;
        }
        return argumentInFrame(event, reattachArgument);
    }

    /** Whether the innermost captured frame's locals hold {@code value} as {@code value}. */
    private static boolean argumentInFrame(JsonObject event, int value) {
        JsonArray frames = arrayMember(event, "frames");
        if (frames == null || frames.isEmpty()) {
            return false;
        }
        JsonObject frame = asObject(frames.get(0));
        return intMemberIs(objectMember(frame, "locals"), "value", value);
    }

    /** Whether closing scope F reported its one probe released and its attach hold dropped. */
    private static boolean reattachCloseShape(DebugProbe probe) {
        if (!envelopeOk(probe.closeF)) {
            return false;
        }
        JsonObject data = data(probe.closeF);
        return intMemberIs(data, "scope", probe.scopeF)
                && boolMember(data, "closed") == Boolean.TRUE
                && intMemberIs(data, "probesRemoved", 1)
                && intMemberIs(data, "trackersRemoved", 0)
                && boolMember(data, "attachReleased") == Boolean.TRUE;
    }

    /** Whether scope F is absent from the listing taken after its close. */
    private static boolean fGoneAfterClose(DebugProbe probe) {
        JsonArray scopes = scopesArray(probe.scopesAfterFClose);
        return scopes != null && findScope(scopes, probe.scopeF) == null;
    }

    // endregion

    // region parsing

    private static @Nullable JsonArray scopesArray(@Nullable Reply reply) {
        return arrayMember(data(reply), "scopes");
    }

    private static @Nullable JsonObject findScope(@Nullable JsonArray scopes, int id) {
        if (scopes == null || id < 0) {
            return null;
        }
        for (JsonElement element : scopes) {
            JsonObject scope = asObject(element);
            if (scope != null && intMemberIs(scope, "scope", id)) {
                return scope;
            }
        }
        return null;
    }

    private static @Nullable JsonObject asObject(@Nullable JsonElement element) {
        return element instanceof JsonObject object ? object : null;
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

    private static @Nullable JsonObject objectMember(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        return value instanceof JsonObject nested ? nested : null;
    }

    private static @Nullable JsonArray arrayMember(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        return value instanceof JsonArray array ? array : null;
    }

    private static @Nullable String text(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) {
            return null;
        }
        return value.getAsString();
    }

    private static @Nullable Integer intMember(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            return null;
        }
        return value.getAsInt();
    }

    /**
     * Whether an integer member equals {@code expected} by value. The comparison must not be
     * {@code intMember(...) == Integer.valueOf(expected)}: both sides are then boxed and {@code ==}
     * is reference identity, which only happens to hold inside the {@link Integer} cache — a port
     * like 8791 outside it would compare unequal to itself.
     */
    private static boolean intMemberIs(@Nullable JsonObject object, String member, int expected) {
        Integer actual = intMember(object, member);
        return actual != null && actual == expected;
    }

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

    // endregion

    /** One HTTP answer: the status the probe must judge on and the body it must parse. */
    record Reply(int status, String body) {}

    /** The screen the scopes follow: two private fields a tracker resolves, one of which moves. */
    static final class ScopeScreen extends Screen {

        private int marker;

        private int other;

        ScopeScreen() {
            super(Component.literal("cloudlib agentDebugScopes target"));
        }

        /** Writes the value scope A's tracker follows; the caller is the client thread. */
        void mark(int value) {
            marker = value;
        }
    }

    /**
     * The bound port, the scope handles and every captured reply, handed between the client thread
     * and the four worker phases. Each phase writes its fields once and then its volatile ready
     * flag, so the flag is the whole handshake.
     */
    static final class DebugProbe {

        private static final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

        private volatile int port = -1;

        private volatile boolean scopesReady;
        private volatile boolean eventsReady;
        private volatile boolean ttlCloseReady;

        private volatile @Nullable String scopesFailure;
        private volatile @Nullable String eventsFailure;
        private volatile @Nullable String ttlCloseFailure;

        private volatile int scopeA = -1;
        private volatile int scopeB = -1;
        private volatile int scopeC = -1;
        private volatile int scopeD = -1;
        private volatile int scopeE = -1;
        private volatile @Nullable String tokenA;
        private volatile @Nullable String tokenB;
        private volatile @Nullable String tokenC;
        private volatile @Nullable String tokenD;
        private volatile @Nullable String tokenE;

        private volatile @Nullable Reply openA;
        private volatile @Nullable Reply openB;
        private volatile @Nullable Reply openC;
        private volatile @Nullable Reply openD;
        private volatile @Nullable Reply openE;

        private volatile int breakpointId = -1;

        private volatile @Nullable Reply listABreakpoints;
        private volatile @Nullable Reply listBBreakpoints;
        private volatile @Nullable Reply listATracks;
        private volatile @Nullable Reply listBTracks;
        private volatile @Nullable Reply removeByB;
        private volatile @Nullable Reply removeTrackByB;
        private volatile @Nullable Reply badToken;
        private volatile @Nullable Reply statusAfterADetach;
        private volatile @Nullable Reply statusAfterBDetach;
        private volatile @Nullable Reply scopesList;

        private volatile @Nullable Reply eventsA;
        private volatile @Nullable Reply eventsB;
        private volatile @Nullable Reply eventsDefault;
        private volatile @Nullable Reply framesA;
        private volatile @Nullable Reply framesByB;
        private volatile @Nullable JsonObject trackEvent;
        private volatile int trackEventSeq = -1;

        private volatile @Nullable Reply scopesBeforeTtl;
        private volatile @Nullable Reply scopesAfterTtl;
        private volatile @Nullable Reply tracksD;
        private volatile @Nullable Reply tracksC;

        private volatile @Nullable Reply closeEWrong;
        private volatile @Nullable Reply closeE;
        private volatile @Nullable Reply statusAfterCloseE;
        private volatile @Nullable Reply scopesAfterClose;

        private volatile int scopeF = -1;
        private volatile @Nullable String tokenF;
        private volatile boolean reattachReady;
        private volatile boolean reattachFinished;
        private volatile int breakpointFId = -1;
        private volatile @Nullable String reattachFailure;
        private volatile @Nullable Reply openF;
        private volatile @Nullable Reply attachF;
        private volatile @Nullable Reply breakpointF;
        private volatile @Nullable Reply eventsF;
        private volatile @Nullable JsonObject breakpointFEvent;
        private volatile @Nullable Reply closeF;
        private volatile @Nullable Reply statusAfterFClose;
        private volatile @Nullable Reply scopesAfterFClose;

        /** Binds the loopback transport and reads the port it landed on. */
        void startServer() {
            port = -1;
            try {
                AgentServers.start(0);
                port = AgentServerState.boundPort();
            } catch (RuntimeException e) {
                scopesFailure = "could not start the agent server: " + e;
            }
        }

        void startScopes() {
            scopesReady = false;
            scopesFailure = null;
            Thread worker = new Thread(this::runScopes, "cloudlib-agent-scopes-1");
            worker.setDaemon(true);
            worker.start();
        }

        void startEvents() {
            eventsReady = false;
            eventsFailure = null;
            Thread worker = new Thread(this::runEvents, "cloudlib-agent-scopes-2");
            worker.setDaemon(true);
            worker.start();
        }

        void startTtlClose() {
            ttlCloseReady = false;
            ttlCloseFailure = null;
            Thread worker = new Thread(this::runTtlClose, "cloudlib-agent-scopes-3");
            worker.setDaemon(true);
            worker.start();
        }

        void startReattach() {
            reattachReady = false;
            reattachFinished = false;
            reattachFailure = null;
            Thread worker = new Thread(this::runReattachAttach, "cloudlib-agent-scopes-4");
            worker.setDaemon(true);
            worker.start();
        }

        void startReattachCapture() {
            reattachFinished = false;
            Thread worker = new Thread(this::runReattachCapture, "cloudlib-agent-scopes-5");
            worker.setDaemon(true);
            worker.start();
        }

        boolean scopesReady() {
            return scopesReady;
        }

        boolean eventsReady() {
            return eventsReady;
        }

        boolean ttlCloseReady() {
            return ttlCloseReady;
        }

        boolean reattachReady() {
            return reattachReady;
        }

        boolean reattachFinished() {
            return reattachFinished;
        }

        /** Calls the armed target once, on whichever thread the caller is on — the client thread. */
        void triggerReattach() {
            scopedTarget(reattachArgument);
        }

        /**
         * Phase 1: open A and B, attach both, register into each, and prove the isolation refusals.
         * The session is left held by A and B for the middle phases; the re-attach phase at the end
         * is the one that starts a session from scratch.
         */
        private void runScopes() {
            try {
                openA = post("/debug/scope", namedScope("A", null));
                openB = post("/debug/scope", namedScope("B", null));
                scopeA = scopeOf(openA);
                scopeB = scopeOf(openB);
                tokenA = tokenOf(openA);
                tokenB = tokenOf(openB);
                if (scopeA < 0 || scopeB < 0 || tokenA == null || tokenB == null) {
                    scopesFailure = "scopes A and B were not opened: " + describe(openA) + " / " + describe(openB);
                    return;
                }
                post("/debug/attach", scopedBody(scopeA, tokenA));
                post("/debug/attach", scopedBody(scopeB, tokenB));
                Reply breakpoint = post("/debug/breakpoint", breakpointBody(scopeA, tokenA));
                breakpointId = orMinusOne(intMember(data(breakpoint), "id"));
                post("/debug/track", trackBody(scopeA, tokenA, "a.marker", "marker"));
                post("/debug/track", trackBody(scopeB, tokenB, "b.marker", "other"));
                listABreakpoints = get(scoped("/debug/breakpoints", scopeA, tokenA));
                listBBreakpoints = get(scoped("/debug/breakpoints", scopeB, tokenB));
                listATracks = get(scoped("/debug/tracks", scopeA, tokenA));
                listBTracks = get(scoped("/debug/tracks", scopeB, tokenB));
                scopesList = get("/debug/scopes");

                removeByB = post("/debug/breakpoint/remove", removeBody(scopeB, tokenB, breakpointId));
                removeTrackByB = post("/debug/track/remove", trackRemoveBody(scopeB, tokenB, "a.marker"));
                badToken = get(scoped("/debug/tracks", scopeB, tokenA));
            } catch (Throwable t) {
                scopesFailure = "the scope conversation failed: " + t;
            } finally {
                scopesReady = true;
            }
        }

        /** Phase 2: poll A's own track event and pin the event/frame filtering against B and default. */
        private void runEvents() {
            try {
                trackEvent = pollTrackEvent(scopeA, tokenA, "a.marker");
                if (trackEvent == null) {
                    eventsFailure = "scope A's track event never appeared within " + eventDeadlineMs + " ms";
                    return;
                }
                trackEventSeq = orMinusOne(intMember(trackEvent, "seq"));
                eventsB = get(scoped("/debug/events?after=0&limit=64", scopeB, tokenB));
                eventsDefault = get("/debug/events?after=0&limit=64");
                framesA = get(scoped("/debug/frames?event=" + trackEventSeq, scopeA, tokenA));
                framesByB = get(scoped("/debug/frames?event=" + trackEventSeq, scopeB, tokenB));
            } catch (Throwable t) {
                eventsFailure = "the event-filter conversation failed: " + t;
            } finally {
                eventsReady = true;
            }
        }

        /**
         * Phase 3: the TTL pair (C reaped, D survives) and the close/refcount pair (a non-last close
         * of E leaves the session up, then A's detach leaves it up for B, then B's last detach
         * disposes it). One method because the detaches belong to the same never-dropped session.
         */
        private void runTtlClose() {
            try {
                scopesBeforeTtl = openTtlPair();
                if (scopesBeforeTtl == null) {
                    return;
                }
                scopesAfterTtl = waitForReap();
                tracksD = get(scoped("/debug/tracks", scopeD, tokenD));
                tracksC = get(scoped("/debug/tracks", scopeC, tokenC));

                openE = post("/debug/scope", namedScope("E", null));
                scopeE = scopeOf(openE);
                tokenE = tokenOf(openE);
                if (scopeE < 0 || tokenE == null) {
                    ttlCloseFailure = "scope E was not opened: " + describe(openE);
                    return;
                }
                post("/debug/attach", scopedBody(scopeE, tokenE));
                post("/debug/breakpoint", breakpointBody(scopeE, tokenE));
                post("/debug/track", trackBody(scopeE, tokenE, "e1.other", "other"));
                post("/debug/track", trackBody(scopeE, tokenE, "e2.other", "other"));
                closeEWrong = post("/debug/scope/close", closeBody(scopeE, "not-the-token"));
                closeE = post("/debug/scope/close", closeBody(scopeE, tokenE));
                statusAfterCloseE = get("/debug/status");
                scopesAfterClose = get("/debug/scopes");

                // A and B still hold the session; each detach drops only its own hold.
                post("/debug/detach", scopedBody(scopeA, tokenA));
                statusAfterADetach = get("/debug/status");
                post("/debug/detach", scopedBody(scopeB, tokenB));
                statusAfterBDetach = get("/debug/status");
            } catch (Throwable t) {
                ttlCloseFailure = "the TTL and close conversation failed: " + t;
            } finally {
                ttlCloseReady = true;
            }
        }

        /** Opens the TTL pair and returns the listing that proves both are registered, or null on failure. */
        private @Nullable Reply openTtlPair() throws Exception {
            openC = post("/debug/scope", namedScope("C", shortTtlSeconds));
            openD = post("/debug/scope", namedScope("D", null));
            scopeC = scopeOf(openC);
            scopeD = scopeOf(openD);
            tokenC = tokenOf(openC);
            tokenD = tokenOf(openD);
            if (scopeC < 0 || scopeD < 0 || tokenC == null || tokenD == null) {
                ttlCloseFailure = "scopes C and D were not opened: " + describe(openC) + " / " + describe(openD);
                return null;
            }
            post("/debug/track", trackBody(scopeC, tokenC, "c.other", "other"));
            post("/debug/track", trackBody(scopeD, tokenD, "d.other", "other"));
            return get("/debug/scopes");
        }

        /** Polls until C has been reaped, and returns the listing taken right after. */
        private Reply waitForReap() throws Exception {
            long deadline = System.currentTimeMillis() + ttlDeadlineMs;
            while (System.currentTimeMillis() < deadline) {
                JsonArray scopes = scopesArray(get("/debug/scopes"));
                if (scopes != null && findScope(scopes, scopeC) == null) {
                    break;
                }
                Thread.sleep(pollIntervalMs);
            }
            return get("/debug/scopes");
        }

        /**
         * Phase 4a: open scope F and attach it to a listener whose last session was disposed. The
         * attach is the point of the phase — it must build a working session, not merely answer — so
         * this arms a breakpoint on the target that the capture half then proves really fires.
         */
        private void runReattachAttach() {
            try {
                openF = post("/debug/scope", namedScope("F", null));
                scopeF = scopeOf(openF);
                tokenF = tokenOf(openF);
                if (scopeF < 0 || tokenF == null) {
                    reattachFailure = "scope F was not opened: " + describe(openF);
                    reattachReady = true;
                    return;
                }
                attachF = post("/debug/attach", scopedBody(scopeF, tokenF));
                breakpointF = post("/debug/breakpoint", breakpointBody(scopeF, tokenF));
                breakpointFId = orMinusOne(intMember(data(breakpointF), "id"));
            } catch (Throwable t) {
                reattachFailure = "the re-attach conversation failed: " + t;
            } finally {
                reattachReady = true;
            }
        }

        /** Phase 4b: poll for the rebuilt session's hit, then release scope F and confirm the dispose. */
        private void runReattachCapture() {
            try {
                breakpointFEvent = pollBreakpointEvent(scopeF, tokenF, breakpointFId);
                if (breakpointFEvent == null) {
                    reattachFailure = "the rebuilt session recorded no breakpoint hit within " + eventDeadlineMs
                            + " ms";
                    return;
                }
                closeF = post("/debug/scope/close", closeBody(scopeF, tokenF));
                statusAfterFClose = get("/debug/status");
                scopesAfterFClose = get("/debug/scopes");
            } catch (Throwable t) {
                reattachFailure = "capturing the rebuilt session's hit failed: " + t;
            } finally {
                reattachFinished = true;
            }
        }

        /** Best-effort cleanup for an aborted run: close every scope this scenario opened. */
        void shutdown() {
            if (port <= 0) {
                return;
            }
            closeQuietly(scopeF, tokenF);
            closeQuietly(scopeE, tokenE);
            closeQuietly(scopeA, tokenA);
            closeQuietly(scopeB, tokenB);
            closeQuietly(scopeC, tokenC);
            closeQuietly(scopeD, tokenD);
        }

        private void closeQuietly(int scope, @Nullable String token) {
            if (scope <= 0 || token == null) {
                return;
            }
            try {
                post("/debug/scope/close", closeBody(scope, token));
            } catch (Throwable ignored) {
                // Already reaped or closed; nothing left to release.
            }
        }

        private @Nullable JsonObject pollTrackEvent(int scope, @Nullable String token, String name) throws Exception {
            long deadline = System.currentTimeMillis() + eventDeadlineMs;
            while (System.currentTimeMillis() < deadline) {
                eventsA = get(scoped("/debug/events?after=0&limit=64", scope, token));
                JsonArray events = arrayMember(data(eventsA), "events");
                if (events != null) {
                    for (JsonElement element : events) {
                        JsonObject event = asObject(element);
                        if (event != null && "track".equals(text(event, "kind")) && name.equals(text(event, "name"))) {
                            return event;
                        }
                    }
                }
                Thread.sleep(pollIntervalMs);
            }
            return null;
        }

        /**
         * Polls scope F's own events until the breakpoint with {@code probeId} fires, or the deadline
         * passes. Every page read is kept so a check that failed can say what the rebuilt session saw.
         */
        private @Nullable JsonObject pollBreakpointEvent(int scope, @Nullable String token, int probeId)
                throws Exception {
            if (probeId < 0) {
                return null;
            }
            long deadline = System.currentTimeMillis() + eventDeadlineMs;
            while (System.currentTimeMillis() < deadline) {
                eventsF = get(scoped("/debug/events?after=0&limit=64", scope, token));
                JsonArray events = arrayMember(data(eventsF), "events");
                if (events != null) {
                    for (JsonElement element : events) {
                        JsonObject event = asObject(element);
                        if (event != null
                                && "breakpoint".equals(text(event, "kind"))
                                && intMemberIs(event, "probeId", probeId)) {
                            return event;
                        }
                    }
                }
                Thread.sleep(pollIntervalMs);
            }
            return null;
        }

        // region request bodies and helpers

        private static JsonObject scopedBody(int scope, @Nullable String token) {
            JsonObject body = new JsonObject();
            body.addProperty("scope", scope);
            body.addProperty("token", token);
            return body;
        }

        private static JsonObject namedScope(String name, @Nullable Integer ttlSeconds) {
            JsonObject body = new JsonObject();
            body.addProperty("name", name);
            if (ttlSeconds != null) {
                body.addProperty("ttlSeconds", ttlSeconds);
            }
            return body;
        }

        private static JsonObject breakpointBody(int scope, String token) {
            JsonObject body = scopedBody(scope, token);
            body.addProperty("className", AgentDebugScopesScenario.class.getName());
            body.addProperty("method", targetMethod);
            body.addProperty("hold", false);
            return body;
        }

        private static JsonObject trackBody(int scope, String token, String name, String path) {
            JsonObject body = scopedBody(scope, token);
            body.addProperty("name", name);
            body.addProperty("root", "screen");
            body.addProperty("path", path);
            body.addProperty("fieldOnly", true);
            return body;
        }

        private static JsonObject removeBody(int scope, String token, int id) {
            JsonObject body = scopedBody(scope, token);
            body.addProperty("id", id);
            return body;
        }

        private static JsonObject trackRemoveBody(int scope, String token, String name) {
            JsonObject body = scopedBody(scope, token);
            body.addProperty("name", name);
            return body;
        }

        private static JsonObject closeBody(int scope, String token) {
            return scopedBody(scope, token);
        }

        private static String scoped(String path, int scope, @Nullable String token) {
            return path + (path.contains("?") ? "&" : "?") + "scope=" + scope + "&token=" + token;
        }

        private static int scopeOf(@Nullable Reply reply) {
            Integer scope = intMember(data(reply), "scope");
            return scope == null ? -1 : scope;
        }

        private static @Nullable String tokenOf(@Nullable Reply reply) {
            return text(data(reply), "token");
        }

        private static int orMinusOne(@Nullable Integer value) {
            return value == null ? -1 : value;
        }

        // endregion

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

        private Reply post(String path, JsonObject body) throws Exception {
            return post(path, body.toString());
        }

        private static Reply send(HttpRequest request) throws Exception {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return new Reply(response.statusCode(), response.body());
        }
    }
}
