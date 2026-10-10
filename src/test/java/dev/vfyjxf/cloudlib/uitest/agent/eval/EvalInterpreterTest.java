package dev.vfyjxf.cloudlib.uitest.agent.eval;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ast.expr.Expression;
import com.google.gson.JsonElement;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The interpreter tier's own contract, exercised with no frame and no session: literals, Java's
 * arithmetic and its precedence, short-circuit laziness, the ternary, string concatenation, the
 * primitive conversions of a cast, {@code instanceof}, and every failure mode it must turn into an
 * {@link EvalOutcome} instead of an exception.
 *
 * <p><b>Why the context-free half alone is here.</b> Everything that touches the debuggee — a local
 * of a frame, a private field of {@code this}, a static field of a resolved class, an invocation and
 * its overload resolution, the boxing of an argument — needs a mirrored value that only a live
 * suspended thread has. Those paths are pinned end to end by the harness scenario over HTTP against
 * a real client, which is also the only place a JDWP listener exists; a fake {@code VirtualMachine}
 * here would pin the stub, not the interpreter. What is left is exactly the half whose answers are
 * defined by the JLS on the values themselves, and it is the half where a wrong answer would be
 * hardest to notice: an int division that silently becomes a double, a {@code &&} that evaluates
 * its right-hand side anyway, a {@code 1 + 2L} that forgets to widen.
 *
 * <p>The {@code thread} argument is therefore null throughout, which is the "no target VM at all"
 * mode the interpreter documents: an operation that would need the debuggee reports that need
 * instead of throwing.
 *
 * <p><b>A note on parse errors.</b> They are not testable through this class and not testable here
 * at all: parsing happens in {@link EvalEngine}, and the interpreter only ever receives an
 * {@link Expression}. That seam currently lets a {@code NoSuchElementException} escape for a
 * malformed source — JavaParser returns an empty result with problems rather than throwing, so
 * {@code EvalEngine}'s {@code ParseProblemException} catch is unreachable — which is why the
 * malformed-input cases below assert on the interpreter's own rejection of a node it cannot
 * evaluate rather than on a parse diagnostic.
 */
class EvalInterpreterTest {

    // region literals

    @Test
    void everyLiteralKeepsItsWrittenTypeAndValue() {
        assertEquals("1", text("1"));
        assertEquals("255", text("0xff"));
        assertEquals("10", text("0b1010"));
        assertEquals("1000", text("1_000"));
        assertEquals("-2147483648", text("0x80000000"));
        assertEquals("2", text("2L"));
        assertEquals("1.5", text("1.5"));
        assertEquals("1.5", text("1.5d"));
        assertEquals("1.5", text("1.5f"));
        assertEquals("0.25", text(".25"));
        assertEquals("true", text("true"));
        assertEquals("a", text("'a'"));
        assertEquals("ab", text("\"ab\""));
    }

    @Test
    void anEscapeIsUnescapedBeforeItBecomesAValue() {
        assertEquals("\n", text("'\\n'"));
        assertEquals("a\tb", text("\"a\\tb\""));
        assertEquals("A", text("\"\\u0041\""));
        assertEquals("a\"b", text("\"a\\\"b\""));
    }

    @Test
    void theNullLiteralRendersAsJsonNull() {
        EvalOutcome outcome = eval("null");
        assertTrue(outcome.isOk(), () -> "null must evaluate: " + outcome.error());
        assertNotNull(outcome.value());
        assertTrue(outcome.value().isJsonNull());
    }

    // endregion

    // region arithmetic

    @Test
    void precedenceAndAssociativityFollowJava() {
        assertEquals("14", text("2 + 3 * 4"));
        assertEquals("20", text("(2 + 3) * 4"));
        assertEquals("5", text("10 - 2 - 3"));
        assertEquals("5", text("1 + 2 * 3 - 4 / 2"));
        assertEquals("9", text("(1 + 2) * 3"));
        assertEquals("2", text("7 % 5"));
    }

    @Test
    void integerDivisionStaysInteger() {
        assertEquals("3", text("7 / 2"));
        assertEquals("-3", text("-7 / 2"));
        assertEquals("0", text("1 / 2"));
        assertEquals("3.5", text("7.0 / 2"));
        assertEquals("3.5", text("7 / 2.0"));
        assertEquals("1", text("7 % 2"));
    }

    @Test
    void numericWideningPicksTheWidestOperand() {
        assertEquals("3", text("1 + 2L"));
        assertEquals("3.0", text("1 + 2.0"));
        assertEquals("3.0", text("1L + 2.0"));
        assertEquals("97", text("'a' + 0"));
        assertEquals("2.0", text("1.5 + 0.5"));
    }

    @Test
    void anIntResultOverflowsTheWayAnIntDoes() {
        assertEquals("-2147483648", text("2147483647 + 1"));
        assertEquals("2147483648", text("2147483647 + 1L"));
        assertEquals("-2", text("2147483647 + 2147483647"));
    }

    @Test
    void unaryPlusMinusAndComplementApplyInTheIntegerType() {
        assertEquals("-3", text("-3"));
        assertEquals("-6", text("-3 * 2"));
        assertEquals("3", text("+3"));
        assertEquals("-1", text("~0"));
        assertEquals("-1.5", text("-1.5"));
        assertEquals("1", text("- -1"));
    }

    @Test
    void aZeroDivisorIsAnErrorRatherThanAWrongNumber() {
        assertTrue(error("1 / 0").contains("divides by zero"), () -> error("1 / 0"));
        assertTrue(error("1 % 0").contains("divides by zero"));
    }

    @Test
    void arithmeticOnSomethingThatIsNotANumberIsAnError() {
        assertTrue(error("\"a\" - \"b\"").contains("is not defined between"), () -> error("\"a\" - \"b\""));
        assertTrue(error("true + 1").contains("needs two numbers"));
    }

    // endregion

    // region comparisons and logic

    @Test
    void comparisonsCoverEveryOperator() {
        assertEquals("true", text("1 < 2"));
        assertEquals("false", text("2 < 2"));
        assertEquals("true", text("2 <= 2"));
        assertEquals("false", text("3 > 4"));
        assertEquals("true", text("4 >= 4"));
        assertEquals("true", text("'a' < 'b'"));
        assertEquals("true", text("1.5 > 1"));
    }

    @Test
    void equalityComparesPrimitivesByValueAcrossTheirTypes() {
        assertEquals("true", text("1 == 1"));
        assertEquals("false", text("1 == 2"));
        assertEquals("true", text("1 != 2"));
        assertEquals("true", text("1 == 1L"));
        assertEquals("true", text("1.0 == 1"));
        assertEquals("true", text("'a' == 97"));
        assertEquals("true", text("true == true"));
    }

    @Test
    void equalityOnStringsComparesTheirText() {
        assertEquals("true", text("\"a\" == \"a\""));
        assertEquals("false", text("\"a\" == \"b\""));
        assertEquals("true", text("\"a\" != \"b\""));
    }

    @Test
    void nullComparesEqualOnlyToItself() {
        assertEquals("true", text("null == null"));
        assertEquals("false", text("1 == null"));
        assertEquals("false", text("\"a\" == null"));
        assertEquals("true", text("null != 1"));
    }

    @Test
    void aComparisonNeedsTwoNumbers() {
        assertTrue(error("\"a\" < \"b\"").contains("needs two numbers"), () -> error("\"a\" < \"b\""));
    }

    @Test
    void logicalNotFlipsABooleanAndRefusesAnythingElse() {
        assertEquals("false", text("!true"));
        assertEquals("true", text("!!true"));
        assertEquals("true", text("!false && true"));
        assertTrue(error("!1").contains("needs a boolean"), () -> error("!1"));
    }

    // endregion

    // region short-circuiting

    @Test
    void aShortCircuitSkipsTheRightOperandEntirely() {
        assertEquals("false", text("false && missing"));
        assertEquals("true", text("true || missing"));
        assertEquals("false", text("false && (1 / 0 == 0)"));
        assertEquals("true", text("true || 1 / 0 == 0"));
    }

    @Test
    void theRightOperandStillRunsWhenTheLeftDoesNotDecide() {
        assertTrue(error("true && missing").contains("no name 'missing'"), () -> error("true && missing"));
        assertTrue(error("false || missing").contains("no name 'missing'"));
        assertTrue(error("false || 1 / 0 == 0").contains("divides by zero"));
    }

    @Test
    void andOrComposeWithComparisons() {
        assertEquals("true", text("1 < 2 && 3 > 2"));
        assertEquals("false", text("1 < 2 && 3 < 2"));
        assertEquals("true", text("1 < 2 || 3 < 2"));
    }

    // endregion

    // region the ternary

    @Test
    void theTernaryEvaluatesOnlyTheChosenArm() {
        assertEquals("1", text("true ? 1 : 2"));
        assertEquals("2", text("false ? 1 : 2"));
        assertEquals("7", text("false ? missing : 7"));
        assertEquals("yes", text("1 < 2 ? \"yes\" : \"no\""));
        assertEquals("a", text("1 < 2 ? 'a' : 'b'"));
    }

    @Test
    void aTernaryConditionMustBeABoolean() {
        assertTrue(error("1 ? 2 : 3").contains("needs a boolean"), () -> error("1 ? 2 : 3"));
    }

    // endregion

    // region string concatenation

    @Test
    void plusConcatenatesWhenEitherSideIsAString() {
        assertEquals("ab", text("\"a\" + \"b\""));
        assertEquals("abc", text("\"a\" + \"b\" + \"c\""));
        assertEquals("n=1", text("\"n=\" + 1"));
        assertEquals("1-x", text("1 + \"-x\""));
        assertEquals("v=1.5", text("\"v=\" + 1.5"));
        assertEquals("b=true", text("\"b=\" + true"));
        assertEquals("c=a", text("\"c=\" + 'a'"));
        assertEquals("x3", text("\"x\" + (1 + 2)"));
        assertEquals("3x", text("1 + 2 + \"x\""));
    }

    @Test
    void concatenatingNullAppendsItsName() {
        assertEquals("xnull", text("\"x\" + null"));
        assertEquals("nullx", text("null + \"x\""));
    }

    // endregion

    // region casts

    @Test
    void aPrimitiveCastConvertsOrNarrows() {
        assertEquals("3", text("(int) 3.7"));
        assertEquals("-3", text("(int) -3.7"));
        assertEquals("3", text("(long) 3"));
        assertEquals("3.0", text("(double) 3"));
        assertEquals("44", text("(byte) 300"));
        assertEquals("-1", text("(short) 65535"));
        assertEquals("97", text("(int) 'a'"));
        assertEquals("A", text("(char) 65"));
        assertEquals("1.5", text("(float) 1.5"));
    }

    @Test
    void aFloatingSourceSaturatesOnTheWayToAnIntegralType() {
        assertEquals("2147483647", text("(int) 1e30"));
        assertEquals("-2147483648", text("(int) -1e30"));
        assertEquals("-1", text("(byte) 1e30"));
    }

    @Test
    void anImpossibleCastIsAnError() {
        assertTrue(error("(boolean) 1").contains("into a boolean"), () -> error("(boolean) 1"));
        assertTrue(error("(int) \"a\"").contains("cannot turn"), () -> error("(int) \"a\""));
    }

    @Test
    void aCastToAReferenceTypeChecksTheValueAgainstIt() {
        assertEquals("a", text("(Object) \"a\""));
        assertEquals("1", text("(Number) 1"));
        assertEquals("1", text("(Comparable) 1"));
        assertTrue(error("(String) 1").contains("cannot work"), () -> error("(String) 1"));
        assertTrue(error("(Runnable) \"a\"").contains("cannot work"));
    }

    // endregion

    // region instanceof

    @Test
    void instanceofWalksTheBoxAndItsSupertypes() {
        assertEquals("true", text("1 instanceof Integer"));
        assertEquals("true", text("1 instanceof Number"));
        assertEquals("true", text("1 instanceof Object"));
        assertEquals("true", text("1 instanceof Comparable"));
        assertEquals("false", text("1 instanceof Long"));
        assertEquals("false", text("1 instanceof String"));
    }

    @Test
    void instanceofKnowsTheBoxesOfTheOtherScalars() {
        assertEquals("true", text("\"a\" instanceof CharSequence"));
        assertEquals("true", text("\"a\" instanceof String"));
        assertEquals("true", text("true instanceof Boolean"));
        assertEquals("true", text("'a' instanceof Character"));
        assertEquals("true", text("1.5 instanceof Double"));
        assertEquals("true", text("1.5 instanceof Number"));
        assertEquals("false", text("1.5 instanceof Integer"));
    }

    @Test
    void nullIsNeverAnInstance() {
        assertEquals("false", text("null instanceof Object"));
        assertEquals("false", text("null instanceof String"));
    }

    // endregion

    // region names, members and the frames it does not have

    @Test
    void anUnknownNameListsWhatWasAvailable() {
        String message = error("missing");
        assertTrue(message.contains("no name 'missing' is visible"), () -> message);
        assertTrue(message.contains("an expression with no frame"), () -> message);
        assertTrue(message.contains("available:"), () -> message);
        assertTrue(message.contains("(no frame, so no names are in scope)"), () -> message);
    }

    @Test
    void aNameIsResolvedThroughTheFrameBeforeTheAdmittingError() {
        // No frame at all, so even the first lookup the interpreter would try is skipped and the
        // message has to say why.
        assertTrue(error("player").contains("no name 'player'"), () -> error("player"));
    }

    @Test
    void thisWithoutAFrameIsAnError() {
        assertTrue(error("this").contains("'this' has no value here"), () -> error("this"));
        assertTrue(error("this.health").contains("'this' has no value here"));
    }

    @Test
    void readingAMemberOfALiteralSaysTheValueIsNotInTheDebuggee() {
        String message = error("\"abc\".length");
        assertTrue(message.contains("not a value in the debuggee"), () -> message);
        assertTrue(message.contains("a string"), () -> message);
    }

    @Test
    void aStaticAccessSaysItNeedsASession() {
        String message = error("String.CASE_INSENSITIVE_ORDER");
        assertTrue(message.contains("no class named 'String' is loaded"), () -> message);
        assertTrue(message.contains("needs a session"), () -> message);
    }

    @Test
    void indexingSomethingThatIsNotAnArrayIsAnError() {
        String message = error("\"abc\"[0]");
        assertTrue(message.contains("cannot be indexed"), () -> message);
        assertTrue(message.contains("not an array"), () -> message);
    }

    // endregion

    // region the side-effect gate

    @Test
    void theGateRefusesEveryMethodCallBeforeItCanRun() {
        assertEquals("method calls need allowInvoke", error("foo()"));
        assertEquals("method calls need allowInvoke", error("\"abc\".length()"));
        assertEquals("method calls need allowInvoke", error("a.b.c()"));
        assertEquals("method calls need allowInvoke", error("Map.of()"));
        assertEquals("method calls need allowInvoke", error("1 + foo()"));
    }

    @Test
    void theGateDoesNotRefuseAFieldRead() {
        // The gate is about code that runs; a field read runs none, so it fails for its own reason
        // (there is no such value) rather than for the gate's.
        String message = error("\"abc\".length");
        assertFalse(message.contains("allowInvoke"), () -> message);
    }

    @Test
    void theGateIsWhatStopsTheCallNotTheMissingSession() {
        // With allowInvoke the very same expression moves on to needing a session, which is how the
        // gate is shown to be checked first.
        String message = error("foo()", true);
        assertTrue(message.contains("needs a session"), () -> message);
        assertFalse(message.contains("allowInvoke"), () -> message);
    }

    // endregion

    // region nodes the tier does not evaluate

    @Test
    void anAssignmentIsRefusedBecauseItWouldWrite() {
        assertTrue(error("a = 1").contains("would write to the debuggee"), () -> error("a = 1"));
        assertTrue(error("a += 1").contains("would write to the debuggee"));
    }

    @Test
    void anIncrementIsRefusedForTheSameReason() {
        assertTrue(error("a++").contains("would write to the debuggee"), () -> error("a++"));
        assertTrue(error("++a").contains("would write to the debuggee"));
        assertTrue(error("a--").contains("would write to the debuggee"));
    }

    @Test
    void anUnsupportedNodeIsReportedByNameRatherThanThrown() {
        assertTrue(error("new Object()").contains("does not support the expression node"), () -> error("new Object()"));
        assertTrue(error("x -> x").contains("does not support the expression node"));
        assertTrue(error("(1 | 2)").contains("does not support the operator"));
        assertTrue(error("(1 << 2)").contains("does not support the operator"));
    }

    // endregion

    // region the outcome shape

    @Test
    void everyOutcomeNamesTheInterpreterTier() {
        assertEquals(EvalOutcome.tierInterpreter, eval("1 + 1").tier());
        assertEquals(EvalOutcome.tierInterpreter, eval("missing").tier());
    }

    @Test
    void anErrorCarriesNoValueAndASuccessCarriesNoError() {
        EvalOutcome ok = eval("1");
        assertTrue(ok.isOk());
        assertNull(ok.error());
        assertNotNull(ok.value());

        EvalOutcome failed = eval("missing");
        assertFalse(failed.isOk());
        assertNull(failed.value());
        assertNotNull(failed.error());
        assertTrue(failed.display().startsWith("<eval error:"), () -> failed.display());
    }

    // endregion

    // region helpers

    /**
     * Evaluates {@code source} with no frame and no session — the "no target VM" mode — so every
     * answer below comes from the JLS alone.
     */
    private static EvalOutcome eval(String source) {
        return eval(source, false);
    }

    private static EvalOutcome eval(String source, boolean allowInvoke) {
        ParseResult<Expression> parsed = new JavaParser().parseExpression(source);
        Expression expression = parsed.getResult().orElseThrow(
            () -> new AssertionError(
                "the test's own expression does not parse: '" + source + "' " + parsed.getProblems()
            )
        );
        return EvalInterpreter.eval(expression, null, null, allowInvoke);
    }

    /** The rendered value of a successful evaluation, as the text a caller reads. */
    private static String text(String source) {
        EvalOutcome outcome = eval(source);
        assertTrue(outcome.isOk(), () -> "'" + source + "' must evaluate, but: " + outcome.error());
        JsonElement value = outcome.value();
        assertNotNull(value, () -> "'" + source + "' produced no value");
        return value.getAsString();
    }

    /** The message of a failed evaluation, asserting on the way that it was not thrown. */
    private static String error(String source) {
        return error(source, false);
    }

    private static String error(String source, boolean allowInvoke) {
        EvalOutcome outcome = eval(source, allowInvoke);
        assertFalse(outcome.isOk(), () -> "'" + source + "' must fail, but it produced " + outcome.display());
        assertNull(outcome.value());
        String message = outcome.error();
        assertNotNull(message, () -> "'" + source + "' failed without a message");
        return message;
    }

    // endregion
}
