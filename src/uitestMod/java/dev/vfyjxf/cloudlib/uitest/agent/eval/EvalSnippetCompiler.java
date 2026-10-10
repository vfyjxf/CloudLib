package dev.vfyjxf.cloudlib.uitest.agent.eval;

import com.github.javaparser.ast.expr.Expression;
import com.google.gson.JsonElement;
import com.sun.jdi.ClassType;
import com.sun.jdi.Field;
import com.sun.jdi.InvocationException;
import com.sun.jdi.Method;
import com.sun.jdi.ObjectReference;
import com.sun.jdi.ReferenceType;
import com.sun.jdi.StackFrame;
import com.sun.jdi.ThreadReference;
import com.sun.jdi.Value;
import dev.vfyjxf.cloudlib.uitest.agent.debug.ValueRenderer;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Tier 2 of the expression evaluator: the expression is compiled to a real class by the JDK's own
 * {@code javac} and run as bytecode in the target VM. That is the whole trick behind lambda
 * support — the compiler emits the invokedynamic bootstrap, so the VM's LambdaMetafactory spins
 * the lambda at run time, exactly as it does for code the mod shipped with. Nothing here interprets
 * or re-implements Java.
 *
 * <p><b>The pipeline.</b> {@link FrameBindings} rewrites the expression so every value it needs is
 * a parameter (locals keep their names, {@code this} becomes {@code __this}, private fields arrive
 * pre-captured through JDI), {@link InMemoryCompiler} compiles the generated snippet against the
 * dev runtime's assembled classpath, {@link EvalClassLoader} defines the class with the frame's
 * class loader as parent — so the snippet resolves the same transformed game classes the frame
 * sees — and the static {@code eval} method is invoked through JDI on the suspended thread.
 *
 * <p><b>Why reference parameters arrive as {@code Object}.</b> A snippet is defined by a custom
 * loader, and the JDWP backend refuses to invoke a method of such a class when any reference
 * parameter type is not loaded in the target VM: it reports {@code ClassNotLoadedException} even
 * for a boot type such as {@code java.util.List}. The generated signature therefore declares every
 * reference parameter as {@code java.lang.Object} under a {@code __ref_} name and the method body
 * opens with a cast back to the declared type, so the expression body still sees the local under
 * its own name with its generic signature — which is what lambda parameter inference needs.
 * Primitive parameters keep their declared types, which the backend accepts as-is.
 *
 * <p><b>What this tier cannot do.</b> Bytecode plays by access rules: a private <em>method</em> of
 * the frame's class is unreachable from a snippet (private <em>fields</em> are pre-captured, so
 * they work), and {@code super} has no meaning there. Both are answered by the interpreter tier,
 * whose JDI access ignores access control. Compiled snippets are cached by expression and frame
 * class, so a repeated probe pays javac once.
 */
public final class EvalSnippetCompiler {

    /** The package every generated snippet lives in; it must not collide with a real one. */
    static final String snippetPackage = "dev.vfyjxf.cloudlib.uitest.agent.eval.snippet";

    private static final AtomicLong sequence = new AtomicLong();

    /** Compiled snippet classes by cache key; bounded, oldest evicted. */
    private static final int maxCachedSnippets = 64;

    private static final Map<String, Class<?>> snippetCache = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Class<?>> eldest) {
            return size() > maxCachedSnippets;
        }
    };

    /** One defining loader per parent loader, so snippets resolve what the frame's class resolves. */
    private static final Map<ClassLoader, EvalClassLoader> loaders = new WeakHashMap<>();

    /** The eight boxed primitives, whose {@code value} field carries the scalar a snippet returned. */
    private static final Set<String> boxedPrimitives = Set.of(
        "java.lang.Boolean",
        "java.lang.Byte",
        "java.lang.Short",
        "java.lang.Character",
        "java.lang.Integer",
        "java.lang.Long",
        "java.lang.Float",
        "java.lang.Double"
    );

    private EvalSnippetCompiler() {}

    /**
     * Compiles and runs {@code expression} (its original text in {@code source}) against
     * {@code frame} (null = context-free) on the suspended {@code thread}. Every failure —
     * binding, compilation, definition, invocation — is an {@link EvalOutcome} error carrying the
     * precise cause; nothing here throws across the boundary.
     */
    public static EvalOutcome eval(
        Expression expression,
        String source,
        @Nullable StackFrame frame,
        ThreadReference thread
    ) {
        if (!InMemoryCompiler.available()) {
            return EvalOutcome.error(
                "the compiler tier needs a JDK (javax.tools.JavaCompiler is absent)",
                EvalOutcome.tierCompiler
            );
        }
        FrameBindings<Value> bindings;
        try {
            bindings = FrameBindings.bind(expression, frame == null ? null : new JdiEvalFrame(frame));
        } catch (FrameBindings.BindException e) {
            return EvalOutcome.error(e.getMessage(), EvalOutcome.tierCompiler);
        }
        try {
            Class<?> snippet = snippetClass(source, bindings);
            return invoke(snippet, bindings, thread);
        } catch (InMemoryCompiler.CompileFailed e) {
            return EvalOutcome.error(e.getMessage(), EvalOutcome.tierCompiler);
        } catch (RuntimeException | LinkageError e) {
            return EvalOutcome.error("snippet could not be defined: " + e, EvalOutcome.tierCompiler);
        }
    }

    /**
     * The compile, with two fallbacks: a void-typed expression retries as a statement, and when
     * the frame package itself is what javac cannot see (a harness/mod output root no classpath
     * source names) the unit retries without the package import — an expression naming no
     * sibling-package type compiles identically either way. A failure message names what the
     * loaders saw of the frame class, so a dev-runtime packaging surprise is debuggable from the
     * error alone.
     */
    private static Map<String, byte[]> compileWithFrameRoot(
        String className,
        FrameBindings<?> bindings,
        List<String> frameRoots,
        String qualifiedName
    ) throws InMemoryCompiler.CompileFailed {
        InMemoryCompiler.CompileFailed firstFailure = null;
        for (boolean withImport : new boolean[]{true, false}) {
            if (!withImport && bindings.packageName.isEmpty()) {
                continue;
            }
            try {
                return InMemoryCompiler
                        .compile(renderUnit(className, bindings, false, withImport), qualifiedName, frameRoots);
            } catch (InMemoryCompiler.CompileFailed e) {
                if (firstFailure == null) {
                    firstFailure = e;
                }
                if (e.getMessage().contains("void")) {
                    // A void-typed expression (a bare call) cannot be returned; run it for its
                    // result-free effect and answer null instead.
                    try {
                        return InMemoryCompiler
                                .compile(renderUnit(className, bindings, true, withImport), qualifiedName, frameRoots);
                    } catch (InMemoryCompiler.CompileFailed again) {
                        // The first failure names the interesting cause; keep it for the message.
                    }
                }
                if (!e.getMessage().contains(bindings.packageName)) {
                    // The package resolved, so the failure is the expression's own — dropping the
                    // import cannot help.
                    break;
                }
            }
        }
        throw augment(firstFailure, bindings, frameRoots);
    }

    private static InMemoryCompiler.CompileFailed augment(
        InMemoryCompiler.CompileFailed failure,
        FrameBindings<?> bindings,
        List<String> frameRoots
    ) {
        if (bindings.frameClassName == null) {
            return failure;
        }
        return new InMemoryCompiler.CompileFailed(
            failure.getMessage() + " (frame class " + bindings.frameClassName + " roots=" + frameRoots
                    + "; loaders see: "
                    + InMemoryCompiler.describeClasspathRoots(bindings.frameClassName, bindings.classLoader) + ")"
        );
    }

    /** The snippet class for this expression and binding shape, compiled on first use. */
    static synchronized Class<?> snippetClass(String source, FrameBindings<?> bindings)
            throws InMemoryCompiler.CompileFailed {
        StringBuilder key = new StringBuilder(source).append('@').append(bindings.thisTypeSource);
        for (FrameBindings.Param<?> param : bindings.params) {
            key.append('|').append(param.name()).append(':').append(param.typeText());
        }
        Class<?> cached = snippetCache.get(key.toString());
        if (cached != null) {
            return cached;
        }
        String className = "Snippet" + sequence.incrementAndGet();
        String qualifiedName = snippetPackage + "." + className;
        // The frame's own class is the one anchor the static assembly cannot name: harness and
        // consumer-mod classes live in output roots only the dev runtime has, so recover the root
        // from the class itself and hand it to javac for this one compile.
        List<String> frameRoots = new ArrayList<>(1);
        if (bindings.frameClassName != null) {
            String root = InMemoryCompiler.classpathRoot(bindings.frameClassName, bindings.classLoader);
            if (root != null) {
                frameRoots.add(root);
            }
        }
        Map<String, byte[]> classes = compileWithFrameRoot(className, bindings, frameRoots, qualifiedName);
        ClassLoader parent = bindings.classLoader != null
                ? bindings.classLoader
                : EvalSnippetCompiler.class.getClassLoader();
        EvalClassLoader loader;
        synchronized (loaders) {
            loader = loaders.computeIfAbsent(parent, EvalClassLoader::new);
        }
        Class<?> snippet = null;
        for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
            Class<?> defined = loader.define(entry.getKey(), entry.getValue());
            if (entry.getKey().equals(qualifiedName)) {
                snippet = defined;
            }
        }
        if (snippet == null) {
            throw new IllegalStateException("the compiler produced no " + qualifiedName);
        }
        // The dev runtime's JDWP backend indexes a class only once it is linked and initialized;
        // a freshly defined snippet would otherwise stay invisible to classesByName forever. The
        // generated class has no static initializer, so forcing initialization runs nothing.
        try {
            Class.forName(qualifiedName, true, loader);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("the defined snippet cannot be re-resolved", e);
        }
        snippetCache.put(key.toString(), snippet);
        return snippet;
    }

    /**
     * The generated compilation unit: the expression as the return value of a static method whose
     * parameters carry the frame, plus an import of the frame class's package so simple type names
     * resolve the way they do at the breakpoint's source location. {@code withImport} drops that
     * import for the fallback that answers a package javac cannot see. Every reference parameter is
     * declared {@code Object} and cast back in the body — see the class javadoc for why.
     */
    private static String renderUnit(
        String className,
        FrameBindings<?> bindings,
        boolean asStatement,
        boolean withImport
    ) {
        List<String> parameterNames = parameterNames(bindings);
        StringBuilder unit = new StringBuilder();
        unit.append("package ").append(snippetPackage).append(";\n");
        if (withImport && !bindings.packageName.isEmpty()) {
            unit.append("import ").append(bindings.packageName).append(".*;\n");
        }
        unit.append("public final class ").append(className).append(" {\n");
        unit.append("    public static Object eval(");
        appendParameters(unit, bindings, parameterNames);
        unit.append(") throws Exception {\n");
        appendReferenceDeclarations(unit, bindings, parameterNames);
        unit.append("        ");
        if (asStatement) {
            unit.append(bindings.expression.toString()).append(";\n        return null;\n");
        } else {
            unit.append("return ").append(bindings.expression.toString()).append(";\n");
        }
        unit.append("    }\n}\n");
        return unit.toString();
    }

    /** The parameter names of the generated method, in declaration order and free of collisions. */
    private static List<String> parameterNames(FrameBindings<?> bindings) {
        List<String> taken = new ArrayList<>(bindings.params.size());
        for (FrameBindings.Param<?> param : bindings.params) {
            taken.add(param.name());
        }
        List<String> names = new ArrayList<>(bindings.params.size());
        for (FrameBindings.Param<?> param : bindings.params) {
            if (isPrimitiveTypeText(param.typeText())) {
                names.add(param.name());
                continue;
            }
            String name = "__ref_" + param.name();
            while (taken.contains(name)) {
                name = name + "_";
            }
            taken.add(name);
            names.add(name);
        }
        return names;
    }

    private static void appendParameters(StringBuilder unit, FrameBindings<?> bindings, List<String> parameterNames) {
        for (int i = 0; i < bindings.params.size(); i++) {
            if (i > 0) {
                unit.append(", ");
            }
            FrameBindings.Param<?> param = bindings.params.get(i);
            if (isPrimitiveTypeText(param.typeText())) {
                unit.append(param.typeText()).append(' ').append(parameterNames.get(i));
            } else {
                unit.append("java.lang.Object ").append(parameterNames.get(i));
            }
        }
    }

    /** Restores each reference parameter's declared type as a body local under its own name. */
    private static void appendReferenceDeclarations(
        StringBuilder unit,
        FrameBindings<?> bindings,
        List<String> parameterNames
    ) {
        for (int i = 0; i < bindings.params.size(); i++) {
            FrameBindings.Param<?> param = bindings.params.get(i);
            if (isPrimitiveTypeText(param.typeText())) {
                continue;
            }
            unit.append("        ").append(param.typeText()).append(' ').append(param.name()).append(" = (")
                    .append(param.typeText()).append(") ").append(parameterNames.get(i)).append(";\n");
        }
    }

    /** Whether the type text names a primitive, which the JDWP backend accepts as a parameter. */
    private static boolean isPrimitiveTypeText(String typeText) {
        return switch (typeText) {
            case "boolean", "byte", "short", "char", "int", "long", "float", "double" -> true;
            default -> false;
        };
    }

    /** The snippet's JDI mirror in the debuggee, or null while the backend has not indexed it. */
    private static @Nullable ClassType mirrorOf(Class<?> snippet, ThreadReference thread) {
        for (ReferenceType candidate : thread.virtualMachine().classesByName(snippet.getName())) {
            if (candidate instanceof ClassType classType) {
                return classType;
            }
        }
        return null;
    }

    /** Invokes the snippet's {@code eval} on the suspended thread and renders what it returned. */
    private static EvalOutcome invoke(Class<?> snippet, FrameBindings<Value> bindings, ThreadReference thread) {
        ClassType mirror = mirrorOf(snippet, thread);
        if (mirror == null) {
            // A freshly defined class can lag the backend's signature index; retry once after a
            // breath, then give up with diagnostics.
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            mirror = mirrorOf(snippet, thread);
        }
        if (mirror == null) {
            String diagnostics = "";
            try {
                List<ReferenceType> all = thread.virtualMachine().allClasses();
                long matching = all.stream().filter(r -> r.name().equals(snippet.getName())).count();
                int postAttach = thread.virtualMachine()
                        .classesByName("dev.vfyjxf.cloudlib.uitest.agent.eval.EvalEngine").size();
                int preAttach = thread.virtualMachine().classesByName("dev.vfyjxf.cloudlib.CloudLib").size();
                diagnostics = " (allClasses=" + all.size() + ", named alike=" + matching + ", EvalEngine visible="
                        + postAttach + ", CloudLib visible=" + preAttach + ", defined by " + snippet.getClassLoader()
                        + ")";
            } catch (RuntimeException e) {
                diagnostics = " (allClasses probe failed: " + e + ")";
            }
            return EvalOutcome.error(
                "the defined snippet is invisible to JDI: " + snippet.getName() + diagnostics,
                EvalOutcome.tierCompiler
            );
        }
        List<Method> methods = mirror.methodsByName("eval");
        if (methods.isEmpty()) {
            return EvalOutcome.error("the snippet has no eval method", EvalOutcome.tierCompiler);
        }
        List<Value> arguments = new ArrayList<>();
        for (FrameBindings.Param<Value> param : bindings.params) {
            arguments.add(param.value());
        }
        try {
            Value result = mirror
                    .invokeMethod(thread, methods.get(0), arguments, ObjectReference.INVOKE_SINGLE_THREADED);
            JsonElement rendered = ValueRenderer.render(unboxed(result), false);
            return EvalOutcome.ok(rendered, EvalOutcome.tierCompiler);
        } catch (InvocationException e) {
            return EvalOutcome.error("the expression threw: " + describe(e.exception()), EvalOutcome.tierCompiler);
        } catch (Exception e) {
            return EvalOutcome.error("snippet invocation failed: " + e, EvalOutcome.tierCompiler);
        }
    }

    /**
     * The snippet's {@code eval} returns {@code Object}, so a scalar result arrives boxed and the
     * route would otherwise report {@code {class: java.lang.Long, id: N}} where the expression's
     * own value belongs. A boxed primitive is read out of its {@code value} field — a field read,
     * never an invocation, so nothing runs in the debuggee.
     */
    private static Value unboxed(Value result) {
        if (!(result instanceof ObjectReference reference)
                || !boxedPrimitives.contains(reference.referenceType().name())) {
            return result;
        }
        Field value = reference.referenceType().fieldByName("value");
        if (value == null) {
            return result;
        }
        Value unboxed = reference.getValue(value);
        return unboxed == null ? result : unboxed;
    }

    private static String describe(ObjectReference exception) {
        try {
            String type = exception.referenceType().name();
            @Nullable
            Value detail = exception.getValue(exception.referenceType().fieldByName("detailMessage"));
            return detail == null ? type : type + ": " + detail;
        } catch (RuntimeException ignored) {
            return "an exception";
        }
    }
}
