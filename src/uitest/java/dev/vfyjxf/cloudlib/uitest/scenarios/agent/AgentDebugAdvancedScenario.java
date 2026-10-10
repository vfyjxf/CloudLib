package dev.vfyjxf.cloudlib.uitest.scenarios.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServerState;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServers;
import dev.vfyjxf.cloudlib.uitest.agent.debug.DebugPracticeScreen;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The advanced half of the {@code /debug} surface end to end: a held frame is evaluated in both
 * tiers, and then a conditional breakpoint, three logging breakpoints and an exception probe are
 * armed on this scenario's own fixture and read back from the event ring.
 *
 * <p><b>What it pins.</b> Everything hangs off one fact — a {@code hold} breakpoint parks the
 * hitting thread, and while it is parked the debugger can compute with its frame. So the fixture
 * trigger runs on a daemon thread of this scenario's own making rather than on the client thread: a
 * held hit on the client thread would freeze the frame pump the whole scenario runs on, while a
 * parked worker leaves the client ticking and the HTTP conversation free to proceed. That thread
 * calls {@link #advancedTarget(int, String, List)} with a known {@code int}, {@code String} and
 * {@code List<String>}, and the four evals then read exactly those locals out of the parked frame:
 * {@code hp + 5} through the interpreter, a {@code names.stream().filter(n -> n.length() > 3).count()}
 * lambda through the javac snippet compiler (the headline of the tier split — the expression's
 * {@code tier} must come back {@code "compiler"} and its value the computed count), the same
 * {@code word.length()} call refused without {@code allowInvoke} and answered with it set, and a
 * resume that reports exactly the one parked thread.
 *
 * <p><b>What the probe halves pin.</b> A condition that renders false must record nothing, which is
 * only worth asserting against a live breakpoint on a method that really ran — so the false-condition
 * phase checks the three client-thread calls actually landed, and then that the scope's page holds no
 * event for that probe; the same probe shape with {@code hp >= 0} must record its hit with the
 * condition echoed back. A logging breakpoint renders its {@code {hp}} hole into the event's
 * {@code message} and never parks: one of the three log probes is armed with {@code hold:true}
 * precisely to show the log wins, and the resume that follows must report zero parked threads. The
 * exception probe is armed on its documented defaults — {@code uncaught} on, {@code caught} off —
 * and the fixture throws its NPE on a thread the scenario lets it escape, so the recorded event's
 * {@code exceptionClass} is the thrown type, its {@code throwClass} is this class, and its
 * {@code caught} flag is the {@code false} that setup produces.
 *
 * <p><b>The practice fixture.</b> {@link DebugPracticeScreen} is opened through the DSL, so the
 * scenario runs on the playbook's own fixture rather than on a bare title screen. The probes target
 * this class instead, because the eval tiers need a frame with known <em>locals</em> — the practice
 * screen carries its state in fields and has no {@code List<String>} in reach, and a lambda needs
 * exactly that to prove the compiler tier binds generic signatures.
 *
 * <p><b>Why the requests are not made from a step.</b> As in the sibling scenarios, every
 * {@code /debug/*} route is answered by the HTTP handler thread directly (only {@code /debug/track}
 * hops), so the conversation runs on its own daemon thread while the client thread supplies the
 * triggers a hold probe must not see. Each phase is one such thread: it arms, publishes itself
 * {@code ARMED} for the client to read, waits for the client-side trigger where the phase needs one,
 * and polls the scope's event page; the checks then assert on the captured replies. A phase that
 * throws still publishes {@code ready} in its {@code finally}, so the report says what failed instead
 * of hanging on a wait.
 *
 * <p><b>Why the teardown registers a step rather than running a body.</b> The scope has to be closed
 * on the abort path too — the abort is exactly what skips the scenario's own cleanup phase, and a
 * scope left open outlives the scenario in this shared client, where the next {@code agenttools}
 * scenario asserts that only its own scopes are listed. {@link ScenarioBuilder#teardown(Runnable)}
 * runs its body while the steps are being defined, not after them, so a body of plain statements
 * registers nothing; the cleanup is therefore registered as a step from inside that body, the
 * idiom {@code DevtoolsSnapshotScenario} uses. That step runs after the scenario's steps whether it
 * passed or aborted, releases whatever the scope parked and closes it.
 */
@ClientScenario(
    name = "cloudlib.agentDebugAdvanced",
    group = "agenttools",
    tags = {"agenttools"},
    requiresWorld = false,
    hideGui = true,
    timeoutMs = 60_000,
    scenarioTimeoutMs = 180_000
)
public final class AgentDebugAdvancedScenario {

    /** The JDWP port the harness launches the client with, which the attach must report. */
    private static final int jdwpPort = 8791;

    /** How long a background phase polls for an expected reply or event before giving up. */
    private static final long deadlineMs = 20_000L;

    /** How often a background phase re-reads a page while it waits. */
    private static final long pollIntervalMs = 50L;

    /**
     * How long the evals retry while the hit they follow has not parked its thread yet: the event is
     * recorded an instant before the thread is registered as parked, so the first eval can race it.
     */
    private static final long parkDeadlineMs = 5_000L;

    /** The name the scenario's scope is opened under, echoed by the open and by the close. */
    private static final String scopeName = "cloudlib.agentDebugAdvanced";

    /** The fixture method every breakpoint of this scenario is armed on. */
    private static final String targetMethod = "advancedTarget";

    /** The {@code int} local the held trigger passes; the arithmetic eval is pinned to it. */
    private static final int holdHp = 32;

    /** The {@code String} local the held trigger passes; its {@code length()} is the invoked value. */
    private static final String holdWord = "hold";

    /** The {@code List<String>} local the held trigger passes; two of its names are longer than three. */
    private static final List<String> holdNames = List.of("diamond", "ore", "netherite");

    /** {@code hp + 5} through the interpreter — the arithmetic tier's answer. */
    private static final int arithmeticValue = holdHp + 5;

    /** The lambda's answer: only "diamond" and "netherite" are longer than three characters. */
    private static final int lambdaValue = 2;

    /** The lambda expression the compiler tier must run as real bytecode. */
    private static final String lambdaExpression = "names.stream().filter(n -> n.length() > 3).count()";

    /** The expression whose method call the {@code allowInvoke} gate refuses first. */
    private static final String invokeExpression = "word.length()";

    /** What {@link #holdWord}{@code .length()} returns once the gate is open. */
    private static final int invokeValue = holdWord.length();

    /** What {@link #advancedTarget(int, String, List)} returns for the held trigger. */
    private static final int holdReturnValue = holdHp + holdNames.size();

    /** The condition a hit must fail so the hit is dropped unrecorded. */
    private static final String droppedCondition = "hp > 9999";

    /** How many client-thread calls the false-condition phase makes. */
    private static final int droppedCalls = 3;

    /** The condition a hit must pass, whose echo the recorded event must carry. */
    private static final String keptCondition = "hp >= 0";

    /** What the kept-condition trigger passes. */
    private static final int keptHp = 5;

    /** What the logging triggers pass; the rendered template names it. */
    private static final int logHp = 7;

    /** The log template one probe renders; its {@code {hp}} hole must become the value above. */
    private static final String logTemplate = "hp is {hp}";

    /** What that template must render to. */
    private static final String expectedLogMessage = "hp is " + logHp;

    /** The exception glob a bare class name turns into a substring filter for. */
    private static final String exceptionGlob = "NullPointerException";

    /** The thrown type {@link #exceptionTarget()} throws. */
    private static final String exceptionClassName = "java.lang.NullPointerException";

    /** The message the deliberate exception carries, so a stray NPE is distinguishable. */
    private static final String exceptionMessage = "cloudlib agentDebugAdvanced deliberate throw";

    /** Counts the fixture target's invocations, the only evidence a client-thread trigger landed. */
    private static final AtomicInteger targetInvocations = new AtomicInteger();

    /** Counts the exception fixture's invocations, for the same reason. */
    private static final AtomicInteger exceptionInvocations = new AtomicInteger();

    /**
     * The fixture every breakpoint is armed on: three parameters of three different kinds, so the
     * evals have an {@code int} to compute with, a {@code String} to invoke a method on and a
     * {@code List<String>} whose generic signature lets javac infer a lambda parameter's type.
     */
    static int advancedTarget(int hp, String word, List<String> names) {
        targetInvocations.incrementAndGet();
        return hp + names.size();
    }

    /**
     * The exception fixture: an explicit throw the caller lets escape, which is what the probe's
     * default {@code uncaught:true} half reports and what makes the event's {@code caught} flag a
     * {@code false} the scenario can pin. The throw cannot be folded away, and the fixture counts its
     * invocations so the report can show the trigger really ran.
     */
    static void exceptionTarget() {
        exceptionInvocations.incrementAndGet();
        throw new NullPointerException(exceptionMessage);
    }

    public void define(ScenarioBuilder build) {
        DebugProbe probe = new DebugProbe();
        build.guiScale(2).log("agentDebugAdvanced: park a frame, eval both tiers, then condition/log/exception probes")
                .action("start the agent server on an OS-chosen port", context -> probe.startServer())
                .check(
                    "the agent server is running",
                    AgentServers::isRunning,
                    () -> "running=" + AgentServers.isRunning()
                ).check("the server published a bound port", () -> probe.port > 0, () -> "port=" + probe.port)

                .openScreen(DebugPracticeScreen::new).awaitScreen(DebugPracticeScreen.class)

                .action("open a named scope and attach to the launch JDWP listener", context -> probe.startSetup())
                .waitUntil("the scope is open and the session attached", probe::phaseReady)

                .check(
                    "POST /debug/scope opens the named scope with a token",
                    () -> scopeShape(probe),
                    () -> describe(probe.open)
                ).check(
                    "POST /debug/attach reports the session on the launch JDWP port",
                    () -> attachShape(probe),
                    () -> describe(probe.attach)
                ).check(
                    "the setup conversation reported no failure",
                    () -> probe.phaseFailure == null,
                    () -> String.valueOf(probe.phaseFailure)
                )

                .action("arm a hold breakpoint and run the eval conversation", context -> probe.startHoldEval())
                .waitUntil("the held frame was evaluated and released", probe::phaseReady)

                .check(
                    "POST /debug/breakpoint with hold:true arms the fixture method",
                    () -> armShape(probe.armHold, targetMethod, true),
                    () -> describe(probe.armHold)
                ).check(
                    "the held hit parked the trigger with the fixture's own locals in its frame",
                    () -> heldHitShape(probe),
                    () -> describe(probe.holdEvent)
                ).check(
                    "POST /debug/eval evaluates hp + 5 in the interpreter tier",
                    () -> evalShape(probe.evalArithmetic, "interpreter", arithmeticValue),
                    () -> describe(probe.evalArithmetic)
                ).check(
                    "POST /debug/eval runs the lambda in the compiler tier and answers its count",
                    () -> evalShape(probe.evalLambda, "compiler", lambdaValue),
                    () -> describe(probe.evalLambda)
                ).check(
                    "POST /debug/eval refuses the method call without allowInvoke",
                    () -> evalGateShape(probe.evalGate),
                    () -> describe(probe.evalGate)
                ).check(
                    "POST /debug/eval answers the same call with allowInvoke:true",
                    () -> evalShape(probe.evalInvoke, "interpreter", invokeValue),
                    () -> describe(probe.evalInvoke)
                ).check(
                    "POST /debug/resume releases exactly the parked trigger thread",
                    () -> intMemberIs(data(probe.resume), "resumed", 1),
                    () -> describe(probe.resume)
                ).check(
                    "the parked fixture call returned its value once the thread was released",
                    () -> probe.holdReturn == holdReturnValue,
                    () -> "returned=" + probe.holdReturn
                ).check(
                    "POST /debug/breakpoint/remove answers with the remaining (empty) list",
                    () -> emptyRemovalShape(probe.removeHold),
                    () -> describe(probe.removeHold)
                ).check(
                    "the hold-and-eval conversation reported no failure",
                    () -> probe.phaseFailure == null,
                    () -> String.valueOf(probe.phaseFailure)
                )

                .action("arm a false condition on the fixture", context -> probe.startDropped())
                .waitUntil("the false-conditioned breakpoint is armed", probe::phaseArmed)
                .action("call the fixture three times on the client thread", context -> probe.triggerDropped())
                .waitUntil("the dropped-hit conversation finished", probe::phaseReady)

                .check(
                    "POST /debug/breakpoint echoes the condition that must drop every hit",
                    () -> armShape(probe.armDropped, targetMethod, false)
                            && droppedCondition.equals(text(data(probe.armDropped), "condition")),
                    () -> describe(probe.armDropped)
                ).check(
                    "the three client-thread calls reached the falsely conditioned method",
                    () -> probe.droppedCalls == droppedCalls,
                    () -> "calls=" + probe.droppedCalls
                ).check(
                    "a false condition records no event for the hits it dropped",
                    () -> pageHasNoProbe(probe.eventsAfterDropped, "breakpoint", probe.droppedProbeId),
                    () -> describe(probe.eventsAfterDropped)
                ).check(
                    "the dropped-conditioned probe removes cleanly",
                    () -> emptyRemovalShape(probe.removeDropped),
                    () -> describe(probe.removeDropped)
                ).check(
                    "the dropped-hit conversation reported no failure",
                    () -> probe.phaseFailure == null,
                    () -> String.valueOf(probe.phaseFailure)
                )

                .action("re-arm the fixture with a condition that must keep its hit", context -> probe.startKept())
                .waitUntil("the kept-conditioned breakpoint is armed", probe::phaseArmed)
                .action("call the fixture once on the client thread", context -> probe.triggerKept())
                .waitUntil("the kept-hit conversation finished", probe::phaseReady)

                .check(
                    "POST /debug/breakpoint arms the condition the hit must pass",
                    () -> armShape(probe.armKept, targetMethod, false)
                            && keptCondition.equals(text(data(probe.armKept), "condition")),
                    () -> describe(probe.armKept)
                )
                .check(
                    "the kept hit is recorded with the condition the probe carries",
                    () -> keptHitShape(probe),
                    () -> describe(probe.keptEvent)
                )
                .check(
                    "the kept-conditioned probe removes cleanly",
                    () -> emptyRemovalShape(probe.removeKept),
                    () -> describe(probe.removeKept)
                )
                .check(
                    "the kept-hit conversation reported no failure",
                    () -> probe.phaseFailure == null,
                    () -> String.valueOf(probe.phaseFailure)
                )

                .action("arm three logging breakpoints on the fixture", context -> probe.startLogging())
                .waitUntil("the logging breakpoints are armed", probe::phaseArmed)
                .action("call the fixture once on the client thread", context -> probe.triggerLogging())
                .waitUntil("the logging conversation finished", probe::phaseReady)

                .check(
                    "POST /debug/breakpoint echoes the log template, the hit marker and hold:true",
                    () -> loggingArmShape(probe),
                    () -> describe(probe.armLog) + " / " + describe(probe.armLogHit) + " / "
                            + describe(probe.armLogBoth)
                )
                .check(
                    "the log template renders its {hp} hole into the event's message",
                    () -> loggingMessageShape(probe.logEvent, expectedLogMessage),
                    () -> describe(probe.logEvent)
                )
                .check(
                    "logHit renders the hit marker instead of a template",
                    () -> hitMarkerShape(probe.logHitEvent),
                    () -> describe(probe.logHitEvent)
                )
                .check(
                    "log and logHit together join the rendered line and the marker",
                    () -> combinedLogShape(probe.logBothEvent),
                    () -> describe(probe.logBothEvent)
                )
                .check(
                    "a logging breakpoint never parks its thread, whatever hold says",
                    () -> intMemberIs(data(probe.resumeAfterLogging), "resumed", 0) && probe.loggingCalls == 1,
                    () -> describe(probe.resumeAfterLogging) + " calls=" + probe.loggingCalls
                )
                .check(
                    "the logging conversation reported no failure",
                    () -> probe.phaseFailure == null,
                    () -> String.valueOf(probe.phaseFailure)
                )

                .action("arm an exception probe on the deliberate throw", context -> probe.startException())
                .waitUntil("the exception probe is armed", probe::phaseArmed)
                .action("throw the deliberate exception on a thread of its own", context -> probe.triggerException())
                .waitUntil("the exception conversation finished", probe::phaseReady)

                .check(
                    "POST /debug/exception arms the bare class name on the route's defaults",
                    () -> exceptionArmShape(probe),
                    () -> describe(probe.armException)
                )
                .check(
                    "the deliberate NullPointerException is recorded against that probe",
                    () -> exceptionEventShape(probe),
                    () -> describe(probe.exceptionEvent) + " calls=" + probe.exceptionCalls + " failure="
                            + probe.phaseFailure + " page=" + summarize(probe.exceptionPage)
                )
                .check(
                    "the fixture let its throw escape, so the event is an uncaught one",
                    () -> boolMember(probe.exceptionEvent, "caught") == Boolean.FALSE && probe.exceptionCalls == 1,
                    () -> describe(probe.exceptionEvent) + " calls=" + probe.exceptionCalls
                )
                .check(
                    "POST /debug/exception/remove removes the probe",
                    () -> emptyExceptionRemovalShape(probe.removeException),
                    () -> describe(probe.removeException)
                )
                .check(
                    "the exception conversation reported no failure",
                    () -> probe.phaseFailure == null,
                    () -> String.valueOf(probe.phaseFailure)
                )

                .action("read the scope's own events and close it", context -> probe.startCleanup())
                .waitUntil("the scope is closed", probe::phaseReady)

                .check(
                    "nothing is left parked in the scope before it closes",
                    () -> intMemberIs(data(probe.resumeBeforeClose), "resumed", 0),
                    () -> describe(probe.resumeBeforeClose)
                )
                .check(
                    "every event of a scoped read belongs to this scope",
                    () -> pageScopedTo(probe.eventsScoped, probe.scope),
                    () -> describe(probe.eventsScoped)
                )
                .check(
                    "the scoped page holds an event for each probe the scenario armed",
                    () -> pageHoldsEveryProbe(probe),
                    () -> describe(probe.eventsScoped)
                )
                .check(
                    "an unscoped read never sees this scope's events",
                    () -> pageHasNoScope(probe.eventsUnscoped, probe.scope),
                    () -> describe(probe.eventsUnscoped)
                )
                .check(
                    "POST /debug/scope/close reports the logging probes and its attach hold",
                    () -> closeShape(probe),
                    () -> describe(probe.close)
                )
                .check(
                    "after the close the scope is gone and its events are NOT_FOUND",
                    () -> envelopeError(probe.eventsAfterClose, 200, "NOT_FOUND")
                            && !listsScope(probe.scopesAfterClose, probe.scope),
                    () -> describe(probe.eventsAfterClose) + " / " + describe(probe.scopesAfterClose)
                )
                .check(
                    "the cleanup conversation reported no failure",
                    () -> probe.phaseFailure == null,
                    () -> String.valueOf(probe.phaseFailure)
                )

                .teardown(() -> {
                    probe.shutdown();
                    AgentServers.stop();
                    Minecraft.getInstance().setScreen(null);
                });
    }

    // region checks

    /** Whether a {@code /debug/scope} reply carries a positive id, the name and a non-blank token. */
    private static boolean scopeShape(DebugProbe probe) {
        if (!envelopeOk(probe.open)) {
            return false;
        }
        JsonObject data = data(probe.open);
        Integer scope = intMember(data, "scope");
        String token = text(data, "token");
        return scope != null
                && scope > 0
                && scope == probe.scope
                && scopeName.equals(text(data, "name"))
                && token != null
                && !token.isBlank();
    }

    /** Whether {@code /debug/attach} answers {@code attached:true} on the launch JDWP port. */
    private static boolean attachShape(DebugProbe probe) {
        if (!envelopeOk(probe.attach)) {
            return false;
        }
        JsonObject data = data(probe.attach);
        return boolMember(data, "attached") == Boolean.TRUE && intMemberIs(data, "jdwpPort", jdwpPort);
    }

    /** Whether a breakpoint reply is {@code ARMED} on {@code method} with the requested hold flag. */
    private static boolean armShape(@Nullable Reply reply, String method, boolean hold) {
        if (!envelopeOk(reply)) {
            return false;
        }
        JsonObject data = data(reply);
        Integer id = intMember(data, "id");
        return id != null
                && id > 0
                && "ARMED".equals(text(data, "state"))
                && method.equals(text(data, "method"))
                && boolMember(data, "hold") == hold;
    }

    /**
     * Whether the held hit is a scope-owned breakpoint event whose innermost frame is the fixture
     * method carrying the three locals the evals read. The frame is the whole point of the phase: an
     * event without it would leave the evals nothing to evaluate against.
     */
    private static boolean heldHitShape(DebugProbe probe) {
        JsonObject event = probe.holdEvent;
        if (event == null || probe.holdProbeId < 0) {
            return false;
        }
        if (!"breakpoint".equals(text(event, "kind"))
                || !intMemberIs(event, "probeId", probe.holdProbeId)
                || !intMemberIs(event, "scope", probe.scope)) {
            return false;
        }
        JsonObject location = objectMember(event, "location");
        if (location == null
                || !AgentDebugAdvancedScenario.class.getName().equals(text(location, "class"))
                || !targetMethod.equals(text(location, "method"))) {
            return false;
        }
        JsonObject locals = objectMember(innermostFrame(event), "locals");
        return intMemberIs(locals, "hp", holdHp)
                && holdWord.equals(text(locals, "word"))
                && objectMember(locals, "names") != null;
    }

    /**
     * Whether an eval reply answers in {@code tier} with the computed {@code value} and no error. The
     * value is read as a number: the compiler tier boxes whatever the snippet returned, and the
     * contract of the route is that the caller sees the value, not the box it travelled in.
     */
    private static boolean evalShape(@Nullable Reply reply, String tier, int value) {
        if (!envelopeOk(reply)) {
            return false;
        }
        JsonObject data = data(reply);
        Integer threadId = intMember(data, "threadId");
        return tier.equals(text(data, "tier"))
                && intMemberIs(data, "value", value)
                && text(data, "error") == null
                && intMemberIs(data, "frame", 0)
                && threadId != null
                && threadId > 0;
    }

    /**
     * Whether the eval answered {@code ok} with the interpreter's {@code allowInvoke} gate as its
     * {@code error} and JSON null as its value: a refused method call is data the caller asked about,
     * so the envelope stays ok and the refusal travels in {@code error}.
     */
    private static boolean evalGateShape(@Nullable Reply reply) {
        if (!envelopeOk(reply)) {
            return false;
        }
        JsonObject data = data(reply);
        String error = text(data, "error");
        return error != null
                && error.contains("allowInvoke")
                && "interpreter".equals(text(data, "tier"))
                && data.has("value")
                && data.get("value").isJsonNull();
    }

    /** Whether a remove reply is the probe list the scope has left, and it is empty. */
    private static boolean emptyRemovalShape(@Nullable Reply reply) {
        JsonArray remaining = arrayMember(data(reply), "breakpoints");
        return envelopeOk(reply) && remaining != null && remaining.isEmpty();
    }

    /** Whether an exception-remove reply is the probe list the scope has left, and it is empty. */
    private static boolean emptyExceptionRemovalShape(@Nullable Reply reply) {
        JsonArray remaining = arrayMember(data(reply), "exceptions");
        return envelopeOk(reply) && remaining != null && remaining.isEmpty();
    }

    /** Whether the kept hit is a scope-owned event for the probe, with the condition echoed back. */
    private static boolean keptHitShape(DebugProbe probe) {
        JsonObject event = probe.keptEvent;
        if (event == null || probe.keptProbeId < 0) {
            return false;
        }
        return "breakpoint".equals(text(event, "kind"))
                && intMemberIs(event, "probeId", probe.keptProbeId)
                && intMemberIs(event, "scope", probe.scope)
                && keptCondition.equals(text(event, "condition"));
    }

    /** Whether the three logging probes armed with the flags each one was asked for. */
    private static boolean loggingArmShape(DebugProbe probe) {
        return probe.logProbeId > 0
                && probe.logHitProbeId > 0
                && probe.logBothProbeId > 0
                && boolMember(data(probe.armLog), "hold") == Boolean.TRUE
                && logTemplate.equals(text(data(probe.armLog), "log"))
                && boolMember(data(probe.armLog), "logHit") == Boolean.FALSE
                && boolMember(data(probe.armLogHit), "logHit") == Boolean.TRUE
                && text(data(probe.armLogHit), "log") == null
                && logTemplate.equals(text(data(probe.armLogBoth), "log"))
                && boolMember(data(probe.armLogBoth), "logHit") == Boolean.TRUE;
    }

    /** Whether a logging hit is scope-owned and its message is exactly {@code expected}. */
    private static boolean loggingMessageShape(@Nullable JsonObject event, String expected) {
        return event != null
                && "breakpoint".equals(text(event, "kind"))
                && expected.equals(text(event, "message"))
                && text(event, "conditionError") == null;
    }

    /** Whether the bare {@code logHit} breakpoint rendered exactly the hit marker. */
    private static boolean hitMarkerShape(@Nullable JsonObject event) {
        return event != null
                && "breakpoint".equals(text(event, "kind"))
                && text(event, "conditionError") == null
                && hasLineNumber(text(event, "message"), hitMarkerPrefix());
    }

    /**
     * Whether the combined logging hit's message is the rendered line and the hit marker joined by
     * the separator the breakpoint gate documents, with a real line number after the colon.
     */
    private static boolean combinedLogShape(@Nullable JsonObject event) {
        return event != null
                && "breakpoint".equals(text(event, "kind"))
                && text(event, "conditionError") == null
                && hasLineNumber(text(event, "message"), expectedLogMessage + " | " + hitMarkerPrefix());
    }

    /** The {@code hit at class.method:} prefix a {@code logHit} breakpoint renders. */
    private static String hitMarkerPrefix() {
        return "hit at " + AgentDebugAdvancedScenario.class.getName() + "." + targetMethod + ":";
    }

    /** Whether {@code message} is {@code prefix} followed by a line number and nothing else. */
    private static boolean hasLineNumber(@Nullable String message, String prefix) {
        if (message == null || !message.startsWith(prefix)) {
            return false;
        }
        String line = message.substring(prefix.length());
        return !line.isEmpty() && line.chars().allMatch(Character::isDigit);
    }

    /**
     * Whether the exception probe armed with the bare class name and the route's defaults — nothing
     * was sent for {@code caught}/{@code uncaught}, so the reply must pin caught off and uncaught on.
     */
    private static boolean exceptionArmShape(DebugProbe probe) {
        if (!envelopeOk(probe.armException) || probe.exceptionProbeId < 0) {
            return false;
        }
        JsonObject data = data(probe.armException);
        return intMemberIs(data, "id", probe.exceptionProbeId)
                && "ARMED".equals(text(data, "state"))
                && exceptionGlob.equals(text(data, "className"))
                && boolMember(data, "caught") == Boolean.FALSE
                && boolMember(data, "uncaught") == Boolean.TRUE
                && boolMember(data, "hold") == Boolean.FALSE;
    }

    /**
     * Whether the recorded exception is the deliberate one: scope-owned, on the probe, of the thrown
     * type, and thrown from this scenario's own fixture class. The method and line of the reported
     * location are the VM's choice between the throw site and the catch site, so the class is what is
     * pinned and the rest is left to the check's detail.
     */
    private static boolean exceptionEventShape(DebugProbe probe) {
        JsonObject event = probe.exceptionEvent;
        if (event == null || probe.exceptionProbeId < 0) {
            return false;
        }
        return "exception".equals(text(event, "kind"))
                && intMemberIs(event, "probeId", probe.exceptionProbeId)
                && intMemberIs(event, "scope", probe.scope)
                && exceptionClassName.equals(text(event, "exceptionClass"))
                && AgentDebugAdvancedScenario.class.getName().equals(text(event, "throwClass"))
                && text(event, "throwMethod") != null
                && intMember(event, "throwLine") != null;
    }

    /** Whether every event of a page belongs to {@code scope}. */
    private static boolean pageScopedTo(@Nullable Reply reply, int scope) {
        JsonArray events = arrayMember(data(reply), "events");
        if (!envelopeOk(reply) || events == null || events.isEmpty()) {
            return false;
        }
        for (JsonElement element : events) {
            if (!intMemberIs(asObject(element), "scope", scope)) {
                return false;
            }
        }
        return true;
    }

    /** Whether a page holds no event of {@code kind} for {@code probeId}. */
    private static boolean pageHasNoProbe(@Nullable Reply reply, String kind, int probeId) {
        JsonArray events = arrayMember(data(reply), "events");
        if (!envelopeOk(reply) || events == null || probeId < 0) {
            return false;
        }
        for (JsonElement element : events) {
            JsonObject event = asObject(element);
            if (event == null) {
                continue;
            }
            if (kind.equals(text(event, "kind")) && intMemberIs(event, "probeId", probeId)) {
                return false;
            }
        }
        return true;
    }

    /** Whether a page holds no event belonging to {@code scope}. */
    private static boolean pageHasNoScope(@Nullable Reply reply, int scope) {
        JsonArray events = arrayMember(data(reply), "events");
        if (!envelopeOk(reply) || events == null) {
            return false;
        }
        for (JsonElement element : events) {
            if (intMemberIs(asObject(element), "scope", scope)) {
                return false;
            }
        }
        return true;
    }

    /** Whether the scoped page holds an event for the hold, kept, log and exception probes. */
    private static boolean pageHoldsEveryProbe(DebugProbe probe) {
        return pageHoldsProbe(probe.eventsScoped, "breakpoint", probe.holdProbeId)
                && pageHoldsProbe(probe.eventsScoped, "breakpoint", probe.keptProbeId)
                && pageHoldsProbe(probe.eventsScoped, "breakpoint", probe.logProbeId)
                && pageHoldsProbe(probe.eventsScoped, "exception", probe.exceptionProbeId);
    }

    /** Whether a page holds one event of {@code kind} for {@code probeId}. */
    private static boolean pageHoldsProbe(@Nullable Reply reply, String kind, int probeId) {
        JsonArray events = arrayMember(data(reply), "events");
        if (events == null || probeId < 0) {
            return false;
        }
        for (JsonElement element : events) {
            JsonObject event = asObject(element);
            if (event != null && kind.equals(text(event, "kind")) && intMemberIs(event, "probeId", probeId)) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code /debug/scopes} lists {@code scope}. */
    private static boolean listsScope(@Nullable Reply reply, int scope) {
        JsonArray scopes = arrayMember(data(reply), "scopes");
        if (scopes == null || scope < 0) {
            return false;
        }
        for (JsonElement element : scopes) {
            if (intMemberIs(asObject(element), "scope", scope)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the close reports the three logging probes it still owned, no tracker and its attach
     * hold — the probes the scenario removed by hand are gone before this, which is what makes the
     * count a check on the close rather than on the removals.
     */
    private static boolean closeShape(DebugProbe probe) {
        if (!envelopeOk(probe.close)) {
            return false;
        }
        JsonObject data = data(probe.close);
        return intMemberIs(data, "scope", probe.scope)
                && boolMember(data, "closed") == Boolean.TRUE
                && intMemberIs(data, "probesRemoved", 3)
                && intMemberIs(data, "trackersRemoved", 0)
                && boolMember(data, "attachReleased") == Boolean.TRUE;
    }

    // endregion

    // region parsing

    /** The innermost frame of an event, or null when it was recorded without one. */
    private static @Nullable JsonObject innermostFrame(JsonObject event) {
        JsonArray frames = arrayMember(event, "frames");
        if (frames == null || frames.isEmpty()) {
            return null;
        }
        return asObject(frames.get(0));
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
     * is reference identity, which only happens to hold inside the {@link Integer} cache — a scope id
     * or a probe id outside it would compare unequal to itself.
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

    /** The HTTP status and a short rendering of the body, for the checks that assert on an event. */
    private static String describe(@Nullable JsonObject event) {
        return event == null ? "no event" : event.toString();
    }

    /**
     * A compact rendering of an event page — {@code seq:kind:probeId} per event, plus the
     * {@code caught} flag where the event has one — so a failed check says what the ring held
     * without pasting a whole stack snapshot.
     */
    private static String summarize(@Nullable Reply reply) {
        JsonArray events = arrayMember(data(reply), "events");
        if (events == null) {
            return describe(reply);
        }
        StringBuilder summary = new StringBuilder();
        for (JsonElement element : events) {
            JsonObject event = asObject(element);
            if (event == null) {
                continue;
            }
            if (!summary.isEmpty()) {
                summary.append("; ");
            }
            summary.append(intMember(event, "seq")).append(':').append(text(event, "kind"));
            summary.append(":probe=").append(intMember(event, "probeId"));
            Boolean caught = boolMember(event, "caught");
            if (caught != null) {
                summary.append(":caught=").append(caught);
            }
            if (text(event, "throwClass") != null) {
                summary.append(":throwClass=").append(text(event, "throwClass"));
                summary.append(":throwMethod=").append(text(event, "throwMethod"));
            }
        }
        return summary.isEmpty() ? "no events" : summary.toString();
    }

    // endregion

    /** One HTTP answer: the status the probe must judge on and the body it must parse. */
    record Reply(int status, String body) {}

    /**
     * The bound port, the scope and every captured reply, handed between the client thread and the
     * seven worker phases. Each phase writes its fields once and then its {@code phaseReady} flag, so
     * the flag is the whole handshake; a phase that needs a client-thread trigger publishes
     * {@code phaseArmed} first and waits for {@code triggerDone}.
     */
    static final class DebugProbe {

        private static final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

        private volatile int port = -1;

        private volatile boolean phaseArmed;
        private volatile boolean phaseReady;
        private volatile boolean triggerDone;
        private volatile @Nullable String phaseFailure;

        private volatile int scope = -1;
        private volatile @Nullable String token;

        private volatile @Nullable Reply open;
        private volatile @Nullable Reply attach;

        private volatile int holdProbeId = -1;
        private volatile @Nullable Reply armHold;
        private volatile @Nullable JsonObject holdEvent;
        private volatile @Nullable Reply evalArithmetic;
        private volatile @Nullable Reply evalLambda;
        private volatile @Nullable Reply evalGate;
        private volatile @Nullable Reply evalInvoke;
        private volatile @Nullable Reply resume;
        private volatile int holdReturn = Integer.MIN_VALUE;
        private volatile @Nullable Reply removeHold;

        private volatile int droppedProbeId = -1;
        private volatile @Nullable Reply armDropped;
        private volatile int droppedCalls;
        private volatile @Nullable Reply eventsAfterDropped;
        private volatile @Nullable Reply removeDropped;

        private volatile int keptProbeId = -1;
        private volatile @Nullable Reply armKept;
        private volatile @Nullable JsonObject keptEvent;
        private volatile @Nullable Reply removeKept;

        private volatile int logProbeId = -1;
        private volatile int logHitProbeId = -1;
        private volatile int logBothProbeId = -1;
        private volatile @Nullable Reply armLog;
        private volatile @Nullable Reply armLogHit;
        private volatile @Nullable Reply armLogBoth;
        private volatile @Nullable JsonObject logEvent;
        private volatile @Nullable JsonObject logHitEvent;
        private volatile @Nullable JsonObject logBothEvent;
        private volatile int loggingCalls;
        private volatile @Nullable Reply resumeAfterLogging;

        private volatile int exceptionProbeId = -1;
        private volatile @Nullable Reply armException;
        private volatile @Nullable JsonObject exceptionEvent;

        /** The last event page read while polling for the exception, kept for a failed check's detail. */
        private volatile @Nullable Reply exceptionPage;
        private volatile int exceptionCalls;
        private volatile @Nullable Reply removeException;

        private volatile @Nullable Reply resumeBeforeClose;
        private volatile @Nullable Reply eventsScoped;
        private volatile @Nullable Reply eventsUnscoped;
        private volatile @Nullable Reply close;
        private volatile @Nullable Reply scopesAfterClose;
        private volatile @Nullable Reply eventsAfterClose;

        /** Binds the loopback transport and reads the port it landed on. */
        void startServer() {
            port = -1;
            try {
                AgentServers.start(0);
                port = AgentServerState.boundPort();
            } catch (RuntimeException e) {
                phaseFailure = "could not start the agent server: " + e;
            }
        }

        boolean phaseArmed() {
            return phaseArmed;
        }

        boolean phaseReady() {
            return phaseReady;
        }

        void startSetup() {
            start("cloudlib-agent-advanced-1", this::runSetup);
        }

        void startHoldEval() {
            start("cloudlib-agent-advanced-2", this::runHoldEval);
        }

        void startDropped() {
            start("cloudlib-agent-advanced-3", this::runDropped);
        }

        void startKept() {
            start("cloudlib-agent-advanced-4", this::runKept);
        }

        void startLogging() {
            start("cloudlib-agent-advanced-5", this::runLogging);
        }

        void startException() {
            start("cloudlib-agent-advanced-6", this::runException);
        }

        void startCleanup() {
            start("cloudlib-agent-advanced-7", this::runCleanup);
        }

        /**
         * Opens a phase on its own daemon thread: the flags the DSL reads are cleared here, on the
         * client thread, so the {@code waitUntil} that follows can never read a previous phase's.
         */
        private void start(String name, Runnable body) {
            phaseArmed = false;
            phaseReady = false;
            triggerDone = false;
            phaseFailure = null;
            Thread worker = new Thread(body, name);
            worker.setDaemon(true);
            worker.start();
        }

        // region client-thread triggers

        /** Calls the armed method three times; a false condition must drop every one of the hits. */
        void triggerDropped() {
            int before = targetInvocations.get();
            advancedTarget(1, "dropped-one", holdNames);
            advancedTarget(2, "dropped-two", holdNames);
            advancedTarget(3, "dropped-three", holdNames);
            droppedCalls = targetInvocations.get() - before;
            triggerDone = true;
        }

        /** Calls the armed method once with a value the condition keeps. */
        void triggerKept() {
            advancedTarget(keptHp, "kept", holdNames);
            triggerDone = true;
        }

        /** Calls the armed method once; three logging probes must each record the same hit. */
        void triggerLogging() {
            int before = targetInvocations.get();
            advancedTarget(logHp, "logged", holdNames);
            loggingCalls = targetInvocations.get() - before;
            triggerDone = true;
        }

        /**
         * Throws the deliberate exception: the fixture runs on a thread of its own so the NPE escapes
         * that thread, which is the half a probe's default {@code uncaught:true} reports. The
         * headless handler swallows the escape so the harness log keeps only the probe's evidence.
         */
        void triggerException() {
            int before = exceptionInvocations.get();
            Thread thrower = new Thread(AgentDebugAdvancedScenario::exceptionTarget, "cloudlib-advanced-throw");
            thrower.setUncaughtExceptionHandler((thread, error) -> {});
            thrower.start();
            try {
                thrower.join(deadlineMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exceptionCalls = exceptionInvocations.get() - before;
            triggerDone = true;
        }

        // endregion

        // region phases

        /** Phase 1: open the named scope first and attach the one session every later call uses. */
        private void runSetup() {
            try {
                open = post("/debug/scope", namedScope(scopeName, null));
                scope = scopeOf(open);
                token = tokenOf(open);
                if (scope < 0 || token == null) {
                    phaseFailure = "the scope was not opened: " + describe(open);
                    return;
                }
                attach = post("/debug/attach", scopedBody(scope, token));
            } catch (Throwable t) {
                phaseFailure = "the setup conversation failed: " + t;
            } finally {
                phaseArmed = true;
                phaseReady = true;
            }
        }

        /**
         * Phase 2: arm a hold breakpoint, call the target on a thread of this scenario's own so the
         * client keeps ticking, evaluate the parked frame in both tiers, and release it.
         */
        private void runHoldEval() {
            try {
                armHold = post(
                    "/debug/breakpoint",
                    breakpointBody(scope, token, targetMethod, true, null, null, false)
                );
                holdProbeId = orMinusOne(intMember(data(armHold), "id"));
                if (holdProbeId < 0) {
                    phaseFailure = "the hold breakpoint was not registered: " + describe(armHold);
                    return;
                }
                Thread trigger = new Thread(this::callTargetForHold, "cloudlib-agent-advanced-hold");
                trigger.setDaemon(true);
                trigger.start();
                phaseArmed = true;

                holdEvent = pollProbeEvent("breakpoint", holdProbeId);
                if (holdEvent == null) {
                    phaseFailure = "the hold breakpoint recorded no hit within " + deadlineMs + " ms";
                    return;
                }
                evalArithmetic = evalParked(holdHp + " + 5");
                evalLambda = evalParked(lambdaExpression);
                evalGate = evalParked(invokeExpression);
                evalInvoke = evalParked(invokeExpression, true);
                resume = post("/debug/resume", scopedBody(scope, token));
                trigger.join(deadlineMs);
                removeHold = post("/debug/breakpoint/remove", removeBody(scope, token, holdProbeId));
            } catch (Throwable t) {
                phaseFailure = "the hold-and-eval conversation failed: " + t;
            } finally {
                phaseReady = true;
            }
        }

        /**
         * Phase 3: arm the condition that must drop every hit, wait for the client's three calls,
         * and read the scope's page — which must hold no event for the probe at all.
         */
        private void runDropped() {
            try {
                armDropped = post(
                    "/debug/breakpoint",
                    breakpointBody(scope, token, targetMethod, false, droppedCondition, null, false)
                );
                droppedProbeId = orMinusOne(intMember(data(armDropped), "id"));
                if (droppedProbeId < 0) {
                    phaseFailure = "the dropped-conditioned breakpoint was not registered: " + describe(armDropped);
                    return;
                }
                phaseArmed = true;
                if (!awaitTrigger()) {
                    return;
                }
                eventsAfterDropped = get(scoped("/debug/events?after=0&limit=200", scope, token));
                removeDropped = post("/debug/breakpoint/remove", removeBody(scope, token, droppedProbeId));
            } catch (Throwable t) {
                phaseFailure = "the dropped-hit conversation failed: " + t;
            } finally {
                phaseReady = true;
            }
        }

        /** Phase 4: arm the condition the hit must pass, wait for the client's call and poll its hit. */
        private void runKept() {
            try {
                armKept = post(
                    "/debug/breakpoint",
                    breakpointBody(scope, token, targetMethod, false, keptCondition, null, false)
                );
                keptProbeId = orMinusOne(intMember(data(armKept), "id"));
                if (keptProbeId < 0) {
                    phaseFailure = "the kept-conditioned breakpoint was not registered: " + describe(armKept);
                    return;
                }
                phaseArmed = true;
                if (!awaitTrigger()) {
                    return;
                }
                keptEvent = pollProbeEvent("breakpoint", keptProbeId);
                removeKept = post("/debug/breakpoint/remove", removeBody(scope, token, keptProbeId));
            } catch (Throwable t) {
                phaseFailure = "the kept-hit conversation failed: " + t;
            } finally {
                phaseReady = true;
            }
        }

        /**
         * Phase 5: arm the three logging probes — a template, a bare hit marker, and both — on one
         * location, so a single client-thread call must produce all three messages. One of them asks
         * for {@code hold:true} on purpose: a logging breakpoint must never park its thread.
         */
        private void runLogging() {
            try {
                armLog = post(
                    "/debug/breakpoint",
                    breakpointBody(scope, token, targetMethod, true, null, logTemplate, false)
                );
                logProbeId = orMinusOne(intMember(data(armLog), "id"));
                armLogHit = post(
                    "/debug/breakpoint",
                    breakpointBody(scope, token, targetMethod, false, null, null, true)
                );
                logHitProbeId = orMinusOne(intMember(data(armLogHit), "id"));
                armLogBoth = post(
                    "/debug/breakpoint",
                    breakpointBody(scope, token, targetMethod, false, null, logTemplate, true)
                );
                logBothProbeId = orMinusOne(intMember(data(armLogBoth), "id"));
                if (logProbeId < 0 || logHitProbeId < 0 || logBothProbeId < 0) {
                    phaseFailure = "the logging breakpoints were not registered: " + describe(armLog) + " / "
                            + describe(armLogHit) + " / " + describe(armLogBoth);
                    return;
                }
                phaseArmed = true;
                if (!awaitTrigger()) {
                    return;
                }
                logEvent = pollProbeEvent("breakpoint", logProbeId);
                logHitEvent = pollProbeEvent("breakpoint", logHitProbeId);
                logBothEvent = pollProbeEvent("breakpoint", logBothProbeId);
                resumeAfterLogging = post("/debug/resume", scopedBody(scope, token));
            } catch (Throwable t) {
                phaseFailure = "the logging conversation failed: " + t;
            } finally {
                phaseReady = true;
            }
        }

        /** Phase 6: arm the exception probe on its defaults, wait for the deliberate throw, remove it. */
        private void runException() {
            try {
                armException = post("/debug/exception", exceptionBody(scope, token));
                exceptionProbeId = orMinusOne(intMember(data(armException), "id"));
                if (exceptionProbeId < 0) {
                    phaseFailure = "the exception probe was not registered: " + describe(armException);
                    return;
                }
                phaseArmed = true;
                if (!awaitTrigger()) {
                    return;
                }
                exceptionEvent = pollExceptionEvent(exceptionProbeId);
                removeException = post("/debug/exception/remove", removeBody(scope, token, exceptionProbeId));
            } catch (Throwable t) {
                phaseFailure = "the exception conversation failed: " + t;
            } finally {
                phaseReady = true;
            }
        }

        /** Phase 7: read the scope's own page, close the scope last and prove it is gone. */
        private void runCleanup() {
            try {
                resumeBeforeClose = post("/debug/resume", scopedBody(scope, token));
                eventsScoped = get(scoped("/debug/events?after=0&limit=200", scope, token));
                eventsUnscoped = get("/debug/events?after=0&limit=200");
                close = post("/debug/scope/close", scopedBody(scope, token));
                scopesAfterClose = get("/debug/scopes");
                eventsAfterClose = get(scoped("/debug/events?after=0&limit=200", scope, token));
            } catch (Throwable t) {
                phaseFailure = "the cleanup conversation failed: " + t;
            } finally {
                phaseArmed = true;
                phaseReady = true;
            }
        }

        // endregion

        // region conversation helpers

        /** Calls the fixture on the hold-trigger thread and keeps what it returned. */
        private void callTargetForHold() {
            holdReturn = advancedTarget(holdHp, holdWord, holdNames);
        }

        /** Waits until the client thread has made the call this phase armed its probe for. */
        private boolean awaitTrigger() throws InterruptedException {
            long deadline = System.currentTimeMillis() + deadlineMs;
            while (System.currentTimeMillis() < deadline) {
                if (triggerDone) {
                    return true;
                }
                Thread.sleep(pollIntervalMs);
            }
            phaseFailure = "the client-side trigger never ran within " + deadlineMs + " ms";
            return false;
        }

        /**
         * Evaluates against the scope's parked thread, retrying while the hit that just appeared has
         * not registered its thread as parked yet — the event is recorded an instant before the park,
         * so exactly that refusal is worth retrying and any other answer is the answer.
         */
        private Reply evalParked(String expression) throws Exception {
            return evalParked(expression, false);
        }

        private Reply evalParked(String expression, boolean allowInvoke) throws Exception {
            long deadline = System.currentTimeMillis() + parkDeadlineMs;
            Reply reply = null;
            while (System.currentTimeMillis() < deadline) {
                reply = post("/debug/eval", evalBody(scope, token, expression, allowInvoke));
                if (!isNoHeldThread(reply)) {
                    return reply;
                }
                Thread.sleep(pollIntervalMs);
            }
            return reply;
        }

        /** Whether the reply is the {@code BAD_REQUEST} that says the scope holds no parked thread. */
        private static boolean isNoHeldThread(@Nullable Reply reply) {
            if (reply == null) {
                return false;
            }
            JsonObject envelope = parse(reply.body());
            JsonElement ok = envelope == null ? null : envelope.get("ok");
            if (ok == null || !ok.isJsonPrimitive() || ok.getAsBoolean()) {
                return false;
            }
            JsonObject error = objectMember(envelope, "error");
            String message = text(error, "message");
            return "BAD_REQUEST".equals(text(error, "code")) && message != null && message.contains("no held thread");
        }

        /** Polls the scope's page until the probe's event of {@code kind} appears, or gives up. */
        private @Nullable JsonObject pollProbeEvent(String kind, int probeId) throws Exception {
            if (probeId < 0) {
                return null;
            }
            long deadline = System.currentTimeMillis() + deadlineMs;
            while (System.currentTimeMillis() < deadline) {
                JsonObject found = findProbeEvent(
                    get(scoped("/debug/events?after=0&limit=200", scope, token)),
                    kind,
                    probeId
                );
                if (found != null) {
                    return found;
                }
                Thread.sleep(pollIntervalMs);
            }
            return null;
        }

        /**
         * Polls until the exception probe has recorded the deliberate throw. Every page read is kept
         * so a check that failed can say what the scope's event ring actually held, and the event is
         * taken whatever its {@code caught} flag says — the flag is what the checks judge.
         */
        private @Nullable JsonObject pollExceptionEvent(int probeId) throws Exception {
            if (probeId < 0) {
                return null;
            }
            long deadline = System.currentTimeMillis() + deadlineMs;
            while (System.currentTimeMillis() < deadline) {
                exceptionPage = get(scoped("/debug/events?after=0&limit=200", scope, token));
                JsonArray events = arrayMember(data(exceptionPage), "events");
                if (events != null) {
                    for (JsonElement element : events) {
                        JsonObject event = asObject(element);
                        if (event != null
                                && "exception".equals(text(event, "kind"))
                                && intMemberIs(event, "probeId", probeId)) {
                            return event;
                        }
                    }
                }
                Thread.sleep(pollIntervalMs);
            }
            return null;
        }

        /** The first event of {@code kind} recorded for {@code probeId} in a page, or null. */
        private static @Nullable JsonObject findProbeEvent(@Nullable Reply reply, String kind, int probeId) {
            JsonArray events = arrayMember(data(reply), "events");
            if (events == null) {
                return null;
            }
            for (JsonElement element : events) {
                JsonObject event = asObject(element);
                if (event != null && kind.equals(text(event, "kind")) && intMemberIs(event, "probeId", probeId)) {
                    return event;
                }
            }
            return null;
        }

        // endregion

        /**
         * Best-effort cleanup for an aborted run: release whatever this scope parked — a hold probe
         * left parked would keep a thread suspended — and then close the scope, which deletes every
         * probe and tracker it owns and drops its attach hold.
         */
        void shutdown() {
            if (port <= 0) {
                return;
            }
            if (scope > 0 && token != null) {
                try {
                    post("/debug/resume", scopedBody(scope, token));
                } catch (Throwable ignored) {
                    // Nothing parked, or the session is already gone; either way there is nothing to release.
                }
            }
            closeQuietly();
        }

        private void closeQuietly() {
            if (scope <= 0 || token == null) {
                return;
            }
            try {
                post("/debug/scope/close", scopedBody(scope, token));
            } catch (Throwable ignored) {
                // Already closed or reaped; nothing left to release.
            }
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

        private static JsonObject breakpointBody(
            int scope,
            String token,
            String method,
            boolean hold,
            @Nullable String condition,
            @Nullable String log,
            boolean logHit
        ) {
            JsonObject body = scopedBody(scope, token);
            body.addProperty("className", AgentDebugAdvancedScenario.class.getName());
            body.addProperty("method", method);
            body.addProperty("hold", hold);
            if (condition != null) {
                body.addProperty("condition", condition);
            }
            if (log != null) {
                body.addProperty("log", log);
            }
            if (logHit) {
                body.addProperty("logHit", true);
            }
            return body;
        }

        /**
         * The exception probe's body: the glob is the bare class name, which the route widens to a
         * substring pattern, and neither {@code caught} nor {@code uncaught} is sent — the fixture's
         * NPE escapes its thread, so the route's defaults (caught off, uncaught on) are the half this
         * setup produces, and leaving them out is what makes the arm reply pin them.
         */
        private static JsonObject exceptionBody(int scope, String token) {
            JsonObject body = scopedBody(scope, token);
            body.addProperty("className", exceptionGlob);
            return body;
        }

        private static JsonObject evalBody(int scope, String token, String expression, boolean allowInvoke) {
            JsonObject body = scopedBody(scope, token);
            body.addProperty("expression", expression);
            body.addProperty("allowInvoke", allowInvoke);
            return body;
        }

        private static JsonObject removeBody(int scope, String token, int id) {
            JsonObject body = scopedBody(scope, token);
            body.addProperty("id", id);
            return body;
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
