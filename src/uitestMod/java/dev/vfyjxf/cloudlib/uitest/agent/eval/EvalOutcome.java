package dev.vfyjxf.cloudlib.uitest.agent.eval;

import com.google.gson.JsonElement;
import org.jspecify.annotations.Nullable;

/**
 * The outcome of evaluating one expression against one frame: either a rendered value or an error
 * message, plus the tier that produced it. An evaluation that failed is not an HTTP failure — the
 * route answers 200 with this record either way, because a mistyped expression is data the caller
 * asked about, not a broken request.
 *
 * @param value the rendered value, in {@code ValueRenderer}'s shape; null on error
 * @param error what went wrong (parse, resolution, invocation); null on success
 * @param tier  {@link #tierInterpreter} or {@link #tierCompiler}
 */
public record EvalOutcome(@Nullable JsonElement value, @Nullable String error, String tier) {

    /** The JDI-mirror interpreter tier: no code is ever generated for it. */
    public static final String tierInterpreter = "interpreter";

    /** The javac snippet-compiler tier: the expression ran as real bytecode in the target. */
    public static final String tierCompiler = "compiler";

    public static EvalOutcome ok(JsonElement value, String tier) {
        return new EvalOutcome(value, null, tier);
    }

    public static EvalOutcome error(String message, String tier) {
        return new EvalOutcome(null, message, tier);
    }

    public boolean isOk() {
        return error == null;
    }

    /** The rendered value, or the string {@code "<error>"} — the shape a log template wants. */
    public String display() {
        if (error != null) {
            return "<eval error: " + error + ">";
        }
        return value == null ? "null" : value.toString();
    }
}
