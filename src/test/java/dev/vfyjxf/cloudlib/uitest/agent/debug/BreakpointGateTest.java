package dev.vfyjxf.cloudlib.uitest.agent.debug;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.vfyjxf.cloudlib.uitest.agent.eval.EvalOutcome;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The decision a conditional or logging breakpoint hit takes, driven through the evaluator seam
 * {@link BreakpointGate} takes — no JDI mirror is faked, because the gate never sees one. The rules
 * worth pinning are the ones a live session would hide: a condition only drops a hit on an explicit
 * JSON {@code false}, a broken condition keeps the hit, a dropped hit never expands its log, and a
 * hit that logs never holds.
 */
class BreakpointGateTest {

    /** An evaluator that answers every expression with the same outcome. */
    private static Function<String, EvalOutcome> answering(EvalOutcome outcome) {
        return expression -> outcome;
    }

    private static EvalOutcome value(JsonElement value) {
        return EvalOutcome.ok(value, EvalOutcome.tierInterpreter);
    }

    private static EvalOutcome failure(String message) {
        return EvalOutcome.error(message, EvalOutcome.tierInterpreter);
    }

    @Test
    void aFalseConditionDropsTheHitEntirely() {
        BreakpointGate.Decision decision = BreakpointGate
                .decide("health <= 0", null, false, null, answering(value(new JsonPrimitive(false))));

        assertTrue(decision.skip());
        assertFalse(decision.logging());
        assertNull(decision.message());
        assertNull(decision.conditionError());
    }

    @Test
    void onlyAnExplicitJsonFalseDropsTheHit() {
        assertTrue(proceed("x", new JsonPrimitive(true)));
        assertTrue(proceed("x", new JsonPrimitive(0)));
        assertTrue(proceed("x", new JsonPrimitive("false")));
        assertTrue(proceed("x", JsonNull.INSTANCE));
        assertTrue(proceed("x", new JsonObject()));
    }

    @Test
    void aBrokenConditionKeepsTheHitAndReportsItself() {
        BreakpointGate.Decision decision = BreakpointGate
                .decide("nope", null, false, null, answering(failure("cannot resolve 'nope'")));

        assertFalse(decision.skip());
        assertFalse(decision.logging());
        assertEquals("cannot resolve 'nope'", decision.conditionError());
    }

    @Test
    void aBareHitWithNoConditionOrLogIsNeverEvaluated() {
        AtomicInteger calls = new AtomicInteger();
        BreakpointGate.Decision decision = BreakpointGate.decide(null, null, false, null, expression -> {
            calls.incrementAndGet();
            return value(new JsonPrimitive(false));
        });

        assertEquals(0, calls.get());
        assertFalse(decision.skip());
        assertFalse(decision.logging());
        assertNull(decision.message());
    }

    @Test
    void aDroppedHitNeverRendersItsLog() {
        AtomicInteger calls = new AtomicInteger();
        BreakpointGate.Decision decision = BreakpointGate.decide("x", "{y}", false, null, expression -> {
            calls.incrementAndGet();
            return value(new JsonPrimitive(false));
        });

        assertTrue(decision.skip());
        assertEquals(1, calls.get(), "only the condition is evaluated; the log is never expanded");
    }

    @Test
    void theRenderedLogBecomesTheMessageAndTheHitIsALoggingOne() {
        BreakpointGate.Decision decision = BreakpointGate
                .decide(null, "hp=20", false, null, answering(value(new JsonPrimitive(true))));

        assertFalse(decision.skip());
        assertTrue(decision.logging());
        assertEquals("hp=20", decision.message());
    }

    @Test
    void aLogHoleIsFilledByTheEvaluator() {
        BreakpointGate.Decision decision = BreakpointGate
                .decide(null, "hp={health}", false, null, answering(value(new JsonPrimitive(20))));

        assertEquals("hp=20", decision.message());
    }

    @Test
    void aFailingLogHoleDegradesIntoTheLine() {
        BreakpointGate.Decision decision = BreakpointGate
                .decide(null, "hp={health}", false, null, answering(failure("no local named health")));

        assertTrue(decision.logging());
        assertEquals("hp=<eval error: no local named health>", decision.message());
    }

    @Test
    void theHitMarkerNamesTheTopFrame() {
        BreakpointGate.Decision decision = BreakpointGate
                .decide(null, null, true, "dev.foo.Bar.baz:42", answering(value(new JsonPrimitive(true))));

        assertTrue(decision.logging());
        assertEquals("hit at dev.foo.Bar.baz:42", decision.message());
    }

    @Test
    void theHitMarkerSaysSoWhenThereIsNoFrame() {
        BreakpointGate.Decision decision = BreakpointGate
                .decide(null, null, true, null, answering(value(new JsonPrimitive(true))));

        assertEquals("hit at " + BreakpointGate.noFrame, decision.message());
    }

    @Test
    void aLogAndAHitMarkerCombine() {
        BreakpointGate.Decision decision = BreakpointGate
                .decide(null, "hp=20", true, "dev.foo.Bar.baz:42", answering(value(new JsonPrimitive(true))));

        assertEquals("hp=20" + BreakpointGate.join + "hit at dev.foo.Bar.baz:42", decision.message());
    }

    @Test
    void aConditionStillDropsALoggingHitWhenItRendersFalse() {
        BreakpointGate.Decision decision = BreakpointGate
                .decide("health <= 0", "hp={health}", false, null, answering(value(new JsonPrimitive(false))));

        assertTrue(decision.skip());
        assertNull(decision.message());
    }

    @Test
    void isFalseReadsOnlyAJsonBooleanFalse() {
        assertTrue(BreakpointGate.isFalse(new JsonPrimitive(false)));
        assertFalse(BreakpointGate.isFalse(new JsonPrimitive(true)));
        assertFalse(BreakpointGate.isFalse(new JsonPrimitive("false")));
        assertFalse(BreakpointGate.isFalse(new JsonPrimitive(0)));
        assertFalse(BreakpointGate.isFalse(JsonNull.INSTANCE));
        assertFalse(BreakpointGate.isFalse(new JsonObject()));
        assertFalse(BreakpointGate.isFalse(null));
    }

    /** Whether a hit on {@code condition} rendering {@code rendered} is kept. */
    private static boolean proceed(String condition, JsonElement rendered) {
        return !BreakpointGate.decide(condition, null, false, null, answering(value(rendered))).skip();
    }
}
