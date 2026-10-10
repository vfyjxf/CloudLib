package dev.vfyjxf.cloudlib.uitest.agent.eval;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ast.expr.Expression;
import com.google.gson.JsonNull;
import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The logging breakpoint's template expansion, with no debug session anywhere: which braces open a
 * hole, which are literal, what an unclosed one does, what each hole is handed, and what a hole
 * shows when the evaluator fails.
 *
 * <p>A hole's text is the outcome's {@link EvalOutcome#display()}, which is the JSON text of the
 * rendered value — so a string shows quoted and a number or a boolean does not. That is the
 * contract {@link EvalOutcome} states and this test pins it rather than second-guessing it.
 *
 * <p>The last test drives the real {@link EvalInterpreter} through the template, so the two halves
 * of the tier — the expansion and the evaluation — are shown to compose and to degrade together.
 */
class LogTemplateTest {

    @Test
    void aTemplateWithoutHolesIsUnchanged() {
        assertEquals("", LogTemplate.render("", counting(new ArrayList<>())));
        assertEquals("nothing to say", LogTemplate.render("nothing to say", counting(new ArrayList<>())));
        assertEquals("a } b", LogTemplate.render("a } b", counting(new ArrayList<>())));
        assertEquals("tail {", LogTemplate.render("tail {", counting(new ArrayList<>())));
    }

    @Test
    void eachHoleBecomesTheEvaluatedValue() {
        assertEquals("x=1", LogTemplate.render("x={a}", counting(new ArrayList<>())));
        assertEquals("x=1 y=2", LogTemplate.render("x={a} y={b}", counting(new ArrayList<>())));
        assertEquals("1-2-3", LogTemplate.render("{a}-{b}-{c}", counting(new ArrayList<>())));
    }

    @Test
    void holesAreEvaluatedOnceEachAndInOrder() {
        List<String> asked = new ArrayList<>();
        assertEquals("1|2", LogTemplate.render("{first}|{second}", counting(asked)));
        assertEquals(List.of("first", "second"), asked);
    }

    @Test
    void theExpressionIsHandedOverExactlyAsWritten() {
        List<String> asked = new ArrayList<>();
        LogTemplate.render("{ 1 + 2 }{a.b.c}{}{ x }", counting(asked));
        assertEquals(List.of(" 1 + 2 ", "a.b.c", "", " x "), asked);
    }

    @Test
    void aDoubledBraceIsALiteralOne() {
        assertEquals("{a}", LogTemplate.render("{{a}}", counting(new ArrayList<>())));
        assertEquals("{}", LogTemplate.render("{{}}", counting(new ArrayList<>())));
        assertEquals("{", LogTemplate.render("{{", counting(new ArrayList<>())));
        assertEquals("}", LogTemplate.render("}}", counting(new ArrayList<>())));
    }

    @Test
    void anEscapedBraceNextToAHoleStaysLiteral() {
        List<String> asked = new ArrayList<>();
        assertEquals("{1}", LogTemplate.render("{{{x}}}", counting(asked)));
        assertEquals(List.of("x"), asked, "the escaped braces must not swallow the hole");
    }

    @Test
    void aHoleAfterAnEscapedBraceStillOpens() {
        // {{a}} is the literal text {a}, so the only hole is {b} — and it is the first one asked,
        // which is why the numbering starts at 1 there.
        assertEquals("{a} 1", LogTemplate.render("{{a}} {b}", counting(new ArrayList<>())));
    }

    @Test
    void anUnclosedBraceRendersLiterallyToTheEndOfTheLine() {
        assertEquals("before {a", LogTemplate.render("before {a", counting(new ArrayList<>())));
        assertEquals("x={a", LogTemplate.render("x={a", counting(new ArrayList<>())));
        assertEquals("{", LogTemplate.render("{", counting(new ArrayList<>())));
        assertEquals("x={a + ", LogTemplate.render("x={a + ", counting(new ArrayList<>())));
    }

    @Test
    void aLoneClosingBraceIsLiteral() {
        assertEquals("1}b", LogTemplate.render("{a}}b", counting(new ArrayList<>())));
        assertEquals("1 }b", LogTemplate.render("{a} }b", counting(new ArrayList<>())));
    }

    @Test
    void bracesAreNotNested() {
        List<String> asked = new ArrayList<>();
        assertEquals("1c}", LogTemplate.render("{a{b}c}", counting(asked)));
        assertEquals(List.of("a{b"), asked, "a hole ends at the first closing brace, without nesting");
    }

    @Test
    void anEmptyHoleIsEvaluatedWithAnEmptyExpression() {
        List<String> asked = new ArrayList<>();
        assertEquals("1", LogTemplate.render("{}", counting(asked)));
        assertEquals(List.of(""), asked);
    }

    @Test
    void aFailedEvaluationDegradesInPlace() {
        Function<String, EvalOutcome> evaluator = expression -> EvalOutcome
                .error("no name '" + expression + "' is visible", EvalOutcome.tierInterpreter);

        String rendered = LogTemplate.render("hp={health} ({missing})", evaluator);
        assertEquals(
            "hp=<eval error: no name 'health' is visible> (<eval error: no name 'missing' is visible>)",
            rendered
        );
    }

    @Test
    void aHoleOnALaterLineStillDegradesOnlyItself() {
        Function<String, EvalOutcome> evaluator = expression -> expression.equals("ok")
                ? EvalOutcome.ok(new JsonPrimitive(1), EvalOutcome.tierInterpreter)
                : EvalOutcome.error("boom", EvalOutcome.tierInterpreter);

        assertEquals("a=1\nb=<eval error: boom>\nc=1", LogTemplate.render("a={ok}\nb={no}\nc={ok}", evaluator));
    }

    @Test
    void aNullValueShowsAsTheWordNull() {
        Function<String, EvalOutcome> evaluator = expression -> EvalOutcome
                .ok(JsonNull.INSTANCE, EvalOutcome.tierInterpreter);
        assertEquals("held=null", LogTemplate.render("held={thing}", evaluator));
    }

    @Test
    void aStringValueShowsAsItsJsonText() {
        // display() is the rendered JSON, so a string arrives quoted; a caller that wants bare text
        // reads the outcome's value instead of the template's rendering.
        assertEquals("name=\"Steve\"", LogTemplate.render("name={name}", value("Steve")));
        assertEquals("count=3", LogTemplate.render("count={count}", integer(3)));
    }

    @Test
    void anEvaluatorThatAnswersWithNothingSaysSoInsteadOfThrowing() {
        String rendered = LogTemplate.render("a={x} b={y}", expression -> null);
        assertEquals(
            "a=<eval error: the evaluator returned nothing> b=<eval error: the evaluator returned nothing>",
            rendered
        );
    }

    @Test
    void theInterpreterFeedsTheHoles() {
        assertEquals("v=3", LogTemplate.render("v={1 + 2}", LogTemplateTest::interpret));
        assertEquals("v=6", LogTemplate.render("v={2 * 3}", LogTemplateTest::interpret));

        String failed = LogTemplate.render("v={missing}", LogTemplateTest::interpret);
        assertTrue(failed.startsWith("v=<eval error:"), () -> failed);
        assertTrue(failed.contains("no name 'missing'"), () -> failed);
        assertTrue(failed.endsWith(">"), () -> failed);
    }

    // region helpers

    /** Numbers the holes in call order and records each expression it was handed. */
    private static Function<String, EvalOutcome> counting(List<String> asked) {
        int[] counter = {0};
        return expression -> {
            asked.add(expression);
            return EvalOutcome.ok(new JsonPrimitive(++counter[0]), EvalOutcome.tierInterpreter);
        };
    }

    private static Function<String, EvalOutcome> value(String text) {
        return expression -> EvalOutcome.ok(new JsonPrimitive(text), EvalOutcome.tierInterpreter);
    }

    private static Function<String, EvalOutcome> integer(int number) {
        return expression -> EvalOutcome.ok(new JsonPrimitive(number), EvalOutcome.tierInterpreter);
    }

    /** The real interpreter, with no frame and no session: the mode a template's holes run in here. */
    private static EvalOutcome interpret(String source) {
        ParseResult<Expression> parsed = new JavaParser().parseExpression(source);
        Expression expression = parsed.getResult().orElseThrow(
            () -> new AssertionError(
                "the test's own expression does not parse: '" + source + "' " + parsed.getProblems()
            )
        );
        EvalOutcome outcome = EvalInterpreter.eval(expression, null, null, false);
        assertNotNull(outcome);
        return outcome;
    }

    // endregion
}
