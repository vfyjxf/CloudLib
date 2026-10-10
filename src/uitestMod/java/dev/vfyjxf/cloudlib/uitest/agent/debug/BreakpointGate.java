package dev.vfyjxf.cloudlib.uitest.agent.debug;

import com.google.gson.JsonElement;
import dev.vfyjxf.cloudlib.uitest.agent.eval.EvalOutcome;
import dev.vfyjxf.cloudlib.uitest.agent.eval.LogTemplate;
import org.jspecify.annotations.Nullable;

import java.util.function.Function;

/**
 * The decision a conditional or logging breakpoint hit takes while its hitting thread is still
 * suspended: whether the hit is a hit at all, and what the log made of it.
 *
 * <p><b>Why this is not part of {@link DebugSession}.</b> A hit is captured on the event-reader
 * thread with the debuggee thread stopped, so the surrounding code is JDI-heavy and cannot be loaded
 * without the {@code jdk.jdi} module. The decision itself is pure — an expression goes in through a
 * {@code Function}, a rendered value comes back — so it lives here where a unit test can pin the
 * fail-open and never-hold rules without faking a single JDI mirror.
 *
 * <p><b>Fail open.</b> A condition that cannot be evaluated (a typo, a name the frame does not
 * carry) does not suppress the hit: it is reported as {@code conditionError} and the hit is stored
 * as usual. Silently dropping a hit because the condition was malformed would make the debugger look
 * like it had seen nothing, which is the one answer an operator cannot act on.
 *
 * <p><b>A logging breakpoint never holds.</b> The whole point of {@code log}/{@code logHit} is to
 * leave a message and keep the program moving; a hit that logged and then parked the thread would
 * contradict the reason the caller asked for a log instead of a snapshot. The caller combines this
 * with the probe's own hold flag, so an explicit {@code hold} on a logging breakpoint is ignored
 * rather than half-honoured.
 */
final class BreakpointGate {

    /** What separates a rendered log from the hit marker when a hit carries both. */
    static final String join = " | ";

    /** Said in the marker when the thread had no frame to name — a native or empty stack. */
    static final String noFrame = "<no frame>";

    private BreakpointGate() {}

    /**
     * Decides one candidate hit.
     *
     * @param condition the probe's condition expression, or {@code null} when none was set
     * @param log the probe's log template, or {@code null} when none was set; it is expanded through
     *     {@link LogTemplate} only once the condition has let the hit through, so a dropped hit never
     *     runs an expression its caller asked not to hear about
     * @param logHit whether the probe asked for the {@code hit at class.method:line} marker
     * @param location the innermost frame as {@code class.method:line}, or {@code null} when the
     *     thread had no frame to read
     * @param evaluator evaluates one expression against the suspended frame; the condition is asked
     *     for by its own text, each log hole by the text between its braces
     * @return the decision; {@link Decision#skip()} means the thread must be released and nothing
     *     recorded
     */
    static Decision decide(
        @Nullable String condition,
        @Nullable String log,
        boolean logHit,
        @Nullable String location,
        Function<String, EvalOutcome> evaluator
    ) {
        @Nullable
        String conditionError = null;
        if (condition != null) {
            EvalOutcome outcome = evaluator.apply(condition);
            if (outcome.isOk()) {
                if (isFalse(outcome.value())) {
                    return new Decision(true, false, null, null);
                }
            } else {
                conditionError = outcome.error();
            }
        }
        @Nullable
        String rendered = log == null ? null : LogTemplate.render(log, evaluator);
        boolean logging = log != null || logHit;
        return new Decision(false, logging, conditionError, message(rendered, logHit, location));
    }

    /**
     * Whether a rendered condition is JSON {@code false}. Anything else — {@code true}, a number, an
     * object, JSON null, or no value at all — is not a false condition, so the hit stands; the
     * condition is a filter, and only an explicit "no" may drop a hit.
     */
    static boolean isFalse(@Nullable JsonElement value) {
        return value != null
                && value.isJsonPrimitive()
                && value.getAsJsonPrimitive().isBoolean()
                && !value.getAsBoolean();
    }

    /** The rendered log, the hit marker, or both joined; {@code null} when neither was asked for. */
    private static @Nullable String message(@Nullable String rendered, boolean logHit, @Nullable String location) {
        @Nullable
        String marker = logHit ? "hit at " + (location == null ? noFrame : location) : null;
        if (rendered == null) {
            return marker;
        }
        return marker == null ? rendered : rendered + join + marker;
    }

    /**
     * One hit's decision.
     *
     * @param skip drop the hit entirely — do not record it and do not hold the thread
     * @param logging the hit produced a message, so the thread must be released whatever the probe's
     *     hold flag says
     * @param conditionError why the condition could not be evaluated, or {@code null} when it was
     *     absent or evaluated
     * @param message the rendered log and/or hit marker, or {@code null} when neither was asked for
     */
    record Decision(boolean skip, boolean logging, @Nullable String conditionError, @Nullable String message) {}
}
