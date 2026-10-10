package dev.vfyjxf.cloudlib.uitest.agent.eval;

import java.util.function.Function;

/**
 * The text of a logging breakpoint, with {@code {expression}} holes the evaluator fills in.
 *
 * <p><b>Why it is pure string logic.</b> A logging breakpoint's template is submitted long before
 * any hit, and the same template is used on every hit on whatever thread the debuggee happened to
 * stop on. Keeping the expansion free of JDI means the shape of a template — which braces are
 * holes, which are literal — can be pinned by unit tests on this side of the debugger, and only the
 * evaluator it is handed knows about a VM. It also keeps the one thing that must never happen here
 * out of reach: throwing. An evaluator that fails yields an error outcome, whose
 * {@link EvalOutcome#display()} is the text the hole shows, so a mistyped expression degrades the
 * log line instead of losing the hit.
 *
 * <p><b>The escapes.</b> {@code {{} and {@code }} are the way to write a literal brace, because a
 * lone one would otherwise open a hole; an unclosed {@code {} renders literally rather than
 * swallowing the rest of the line, since a half-typed template is far more likely to be a typo than
 * an intent to end the message early.
 *
 * <p>What the expansion deliberately does not do: nest holes, resolve a hole spanning a brace, or
 * trim the expression — the evaluator receives the text between the braces exactly as written.
 */
public final class LogTemplate {

    private LogTemplate() {}

    /**
     * Expands every {@code {expression}} in {@code template}, asking {@code evaluator} for each
     * one. Each hole becomes the outcome's {@link EvalOutcome#display()}, so a failed evaluation
     * appears in place as {@code <eval error: …>} and the rest of the line still renders.
     *
     * @param evaluator called once per hole, in order, with the raw text between the braces
     */
    public static String render(String template, Function<String, EvalOutcome> evaluator) {
        StringBuilder rendered = new StringBuilder(template.length());
        int index = 0;
        while (index < template.length()) {
            char current = template.charAt(index);
            if (current == '{') {
                if (peek(template, index + 1) == '{') {
                    rendered.append('{');
                    index += 2;
                    continue;
                }
                int close = template.indexOf('}', index + 1);
                if (close < 0) {
                    // An unclosed hole is a half-typed template, not a message to cut short.
                    rendered.append(template, index, template.length());
                    break;
                }
                EvalOutcome outcome = evaluator.apply(template.substring(index + 1, close));
                rendered.append(outcome == null ? "<eval error: the evaluator returned nothing>" : outcome.display());
                index = close + 1;
                continue;
            }
            if (current == '}' && peek(template, index + 1) == '}') {
                rendered.append('}');
                index += 2;
                continue;
            }
            rendered.append(current);
            index++;
        }
        return rendered.toString();
    }

    private static char peek(String template, int index) {
        return index < template.length() ? template.charAt(index) : '\0';
    }
}
