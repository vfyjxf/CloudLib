package dev.vfyjxf.cloudlib.uitest.agent.eval;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ThisExpr;
import com.github.javaparser.ast.expr.TypePatternExpr;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Binds a parsed expression to a frame: works out which free names are locals, the receiver or
 * members of the receiver's class, rewrites the AST so the snippet can say them, and produces the
 * snippet method's parameter list with the captured values. This is the piece that lets a compiled
 * expression read its frame — javac never sees the frame, so every value it needs arrives as a
 * parameter.
 *
 * <p><b>The rewrite rules.</b> A visible local or argument becomes a parameter under its own name.
 * {@code this} becomes the {@code __this} parameter. An accessible field of the receiver's class
 * is qualified ({@code __this.health}, {@code TheClass.MAX}); a <em>private</em> field is instead
 * read through the frame up front — JDI field reads ignore access control — and its snapshot
 * arrives as a {@code __f_}/{@code __s_} parameter, which is why private state still works in the
 * compiled tier. A scopeless call to a receiver-class method gains an explicit scope; a method
 * that only exists in private overloads is refused with a pointer at the interpreter tier, because
 * bytecode access checks cannot be talked around.
 */
final class FrameBindings<V> {

    /** One snippet parameter: source name, declared type text, and the value to pass. */
    record Param<V>(String name, String typeText, @Nullable V value) {}

    /** The expression, rewritten in place so it can be compiled outside the frame's class. */
    final Expression expression;

    /** The snippet's parameters, in declaration order. */
    final List<Param<V>> params;

    /** The receiver's class as source text ({@code $} already translated), or null without a frame. */
    final @Nullable String thisTypeSource;

    /** The package the frame's class lives in, for the snippet's import; empty without a frame. */
    final String packageName;

    /** The loader snippets must be defined into — the one that sees the frame's class. */
    final @Nullable ClassLoader classLoader;

    /** The binary name of the frame's declaring class, or null without a frame. */
    final @Nullable String frameClassName;

    private FrameBindings(
        Expression expression,
        List<Param<V>> params,
        @Nullable String thisTypeSource,
        String packageName,
        @Nullable ClassLoader classLoader,
        @Nullable String frameClassName
    ) {
        this.expression = expression;
        this.params = params;
        this.thisTypeSource = thisTypeSource;
        this.packageName = packageName;
        this.classLoader = classLoader;
        this.frameClassName = frameClassName;
    }

    static final class BindException extends Exception {
        BindException(String message) {
            super(message);
        }
    }

    static <V> FrameBindings<V> bind(Expression expression, @Nullable EvalFrame<V> frame) throws BindException {
        Set<String> declared = new LinkedHashSet<>();
        for (LambdaExpr lambda : expression.findAll(LambdaExpr.class)) {
            lambda.getParameters().forEach(parameter -> declared.add(parameter.getNameAsString()));
        }
        for (TypePatternExpr pattern : expression.findAll(TypePatternExpr.class)) {
            declared.add(pattern.getNameAsString());
        }

        if (frame == null) {
            if (!expression.findAll(ThisExpr.class).isEmpty()) {
                throw new BindException("the expression uses 'this' but there is no frame");
            }
            return new FrameBindings<>(expression, List.of(), null, "", null, null);
        }

        String thisTypeSource = sourceName(frame.thisTypeName());
        String packageName = frame.packageName();

        Map<String, Param<V>> params = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();

        // this -> __this
        for (ThisExpr thisExpr : expression.findAll(ThisExpr.class)) {
            Optional<EvalFrame.Binding<V>> receiver = frame.receiver();
            if (receiver.isEmpty()) {
                throw new BindException("the expression uses 'this' but the frame is static");
            }
            addParam(params, "__this", receiver.get().typeText(), receiver.get().value());
            thisExpr.replace(new NameExpr("__this"));
        }

        // Free names, in order of first appearance.
        Map<String, List<NameExpr>> occurrences = new LinkedHashMap<>();
        for (NameExpr name : expression.findAll(NameExpr.class)) {
            if (!declared.contains(name.getNameAsString())) {
                occurrences.computeIfAbsent(name.getNameAsString(), k -> new ArrayList<>()).add(name);
            }
        }
        for (Map.Entry<String, List<NameExpr>> entry : occurrences.entrySet()) {
            String name = entry.getKey();
            List<NameExpr> sites = entry.getValue();
            Optional<EvalFrame.Binding<V>> local = frame.local(name);
            if (local.isPresent()) {
                // Locals keep their own names; the parameter list carries the value.
                String paramName = unique(params, name);
                addParam(params, paramName, local.get().typeText(), local.get().value());
                if (!paramName.equals(name)) {
                    // The local's name collided with a synthetic parameter — rename the local's uses.
                    for (NameExpr site : sites) {
                        site.setName(paramName);
                    }
                }
                continue;
            }
            Optional<EvalFrame.FieldInfo<V>> field = frame.field(name);
            if (field.isPresent()) {
                rewriteField(frame, thisTypeSource, params, problems, name, sites, field.get());
            }
            // Anything else is left for javac to resolve — a class name, a static — or to diagnose.
        }

        // Scopeless calls to receiver-class methods gain an explicit scope.
        Set<String> scoped = new LinkedHashSet<>();
        for (MethodCallExpr call : expression.findAll(MethodCallExpr.class)) {
            if (call.getScope().isPresent() || !scoped.add(call.toString())) {
                continue;
            }
            String methodName = call.getNameAsString();
            Optional<EvalFrame.MethodInfo> method = frame.method(methodName);
            if (method.isEmpty()) {
                continue;
            }
            if (!method.get().hasAccessibleOverload()) {
                throw new BindException(
                    "method " + methodName + " has no public overload on " + thisTypeSource
                            + " — compiled snippets cannot call it; use the interpreter tier with allowInvoke"
                );
            }
            if (method.get().isStatic()) {
                call.setScope(new NameExpr(thisTypeSource));
            } else {
                Optional<EvalFrame.Binding<V>> receiver = frame.receiver();
                if (receiver.isEmpty()) {
                    problems.add(methodName + " is an instance method but the frame is static");
                    continue;
                }
                addParam(params, "__this", receiver.get().typeText(), receiver.get().value());
                call.setScope(new NameExpr("__this"));
            }
        }

        if (!problems.isEmpty()) {
            throw new BindException(String.join("; ", problems));
        }
        return new FrameBindings<>(
            expression,
            List.copyOf(params.values()),
            thisTypeSource,
            packageName,
            frame.classLoader(),
            frame.thisTypeName()
        );
    }

    private static <V> void rewriteField(
        EvalFrame<V> frame,
        String thisTypeSource,
        Map<String, Param<V>> params,
        List<String> problems,
        String name,
        List<NameExpr> sites,
        EvalFrame.FieldInfo<V> field
    ) throws BindException {
        if (field.isInaccessible()) {
            if (sites.stream().anyMatch(FrameBindings::isAssignmentTarget)) {
                throw new BindException(
                    "field " + name
                            + " is not public, so it is pre-captured by value; the expression cannot assign to it"
                );
            }
            String paramName = unique(params, field.isStatic() ? "__s_" + name : "__f_" + name);
            addParam(params, paramName, field.typeText(), field.snapshot());
            sites.forEach(site -> site.setName(paramName));
            return;
        }
        if (field.isStatic()) {
            sites.forEach(site -> site.replace(new FieldAccessExpr(new NameExpr(thisTypeSource), name)));
            return;
        }
        Optional<EvalFrame.Binding<V>> receiver = frame.receiver();
        if (receiver.isEmpty()) {
            problems.add(name + " is an instance field but the frame is static");
            return;
        }
        addParam(params, "__this", receiver.get().typeText(), receiver.get().value());
        sites.forEach(site -> site.replace(new FieldAccessExpr(new NameExpr("__this"), name)));
    }

    private static boolean isAssignmentTarget(NameExpr site) {
        Optional<Node> parent = site.getParentNode();
        return parent.isPresent() && parent.get() instanceof AssignExpr assign && assign.getTarget() == site;
    }

    private static <V> void addParam(Map<String, Param<V>> params, String name, String typeText, @Nullable V value) {
        params.putIfAbsent(name, new Param<>(name, typeText, value));
    }

    /** A parameter name not already taken, so a local named {@code __this} cannot collide. */
    private static <V> String unique(Map<String, Param<V>> params, String wanted) {
        String name = wanted;
        while (params.containsKey(name)) {
            name = name + "_";
        }
        return name;
    }

    /** {@code com.foo.Outer$Inner} → {@code com.foo.Outer.Inner}; anonymous classes are refused. */
    private static String sourceName(String binaryName) throws BindException {
        if (binaryName.matches(".*\\$\\d+.*")) {
            throw new BindException(
                "the frame's class " + binaryName
                        + " is anonymous or local — the compiler tier needs a named class; use the interpreter"
            );
        }
        return binaryName.replace('$', '.');
    }
}
