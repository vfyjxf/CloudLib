package dev.vfyjxf.cloudlib.uitest.agent.eval;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.sun.jdi.StackFrame;
import com.sun.jdi.ThreadReference;
import org.jspecify.annotations.Nullable;

/**
 * The two-tier expression evaluator behind {@code POST /debug/eval}, conditional breakpoints and
 * logging breakpoints.
 *
 * <p><b>Tier 1 — the interpreter ({@link EvalInterpreter}).</b> The expression is parsed once and
 * its AST is walked against JDI mirrors: locals and {@code this} come from the stack frame, fields
 * and methods resolve through {@code ReferenceType}. JDI reads and invocations ignore Java access
 * control, so private members are in reach — the thing no compiled snippet can offer. Method calls
 * are gated behind {@code allowInvoke} (see the interpreter).
 *
 * <p><b>Tier 2 — the snippet compiler ({@link EvalSnippetCompiler}).</b> The expression is wrapped
 * in a generated class, compiled by the JDK's own {@code javax.tools.JavaCompiler} and defined into
 * this JVM, then invoked through JDI. Because a real compiler emits the lambda's invokedynamic
 * bootstrap, lambdas and method references just work — the case IDE evaluators are known to fumble.
 * Chosen when the caller passes {@code compile}, or when the expression contains a lambda or a
 * method reference.
 *
 * <p><b>Module discipline.</b> Every class in this package references JDI types, so the package
 * must load only where the {@code jdk.jdi} module is present — that is, on demand from the debug
 * surface, never from a startup path. {@code DebugServiceImpl}'s javadoc owns that rule.
 */
public final class EvalEngine {

    private static final JavaParser parser = new JavaParser();

    private EvalEngine() {}

    /**
     * Evaluates {@code source} against {@code frame} on {@code thread}. The thread must be
     * suspended for the duration of the call — the frame and any method invocation are only valid
     * while it is. A null frame means the expression may use no context at all: any free name is an
     * error.
     *
     * @param allowInvoke permit method calls (tier 1) — they run real code in the target
     * @param compile     force tier 2; lambdas and method references force it on their own
     */
    public static EvalOutcome evaluate(
        @Nullable StackFrame frame,
        ThreadReference thread,
        String source,
        boolean allowInvoke,
        boolean compile
    ) {
        Expression expression;
        try {
            var result = parser.parseExpression(source);
            if (result.getProblems().isEmpty()) {
                expression = result.getResult().orElseThrow();
            } else {
                return EvalOutcome.error(
                    "cannot parse the expression: " + result.getProblems().get(0),
                    EvalOutcome.tierInterpreter
                );
            }
        } catch (RuntimeException e) {
            return EvalOutcome.error("cannot parse the expression: " + e.getMessage(), EvalOutcome.tierInterpreter);
        }
        boolean needsCompiler = compile
                || !expression.findAll(LambdaExpr.class).isEmpty()
                || !expression.findAll(MethodReferenceExpr.class).isEmpty();
        if (needsCompiler) {
            return EvalSnippetCompiler.eval(expression, source, frame, thread);
        }
        return EvalInterpreter.eval(expression, frame, thread, allowInvoke);
    }
}
