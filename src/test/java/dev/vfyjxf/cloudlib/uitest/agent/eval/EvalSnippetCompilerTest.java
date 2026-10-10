package dev.vfyjxf.cloudlib.uitest.agent.eval;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ast.expr.Expression;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The compiler tier's VM-free proof: a fake {@link EvalFrame} over a real carrier object, the real
 * javac behind {@link InMemoryCompiler}, and invocation by reflection — the lambda bodies execute
 * as genuine bytecode, which is the property this tier exists for.
 */
public class EvalSnippetCompilerTest {

    /** The stand-in for a debuggee frame's class: fields of every access flag, plus a method. */
    @SuppressWarnings("unused")
    public static final class Carrier {
        public int health = 20;
        private String secret = "s3cr3t";
        static int shared = 7;
        private static final String privateStatic = "ps";

        public List<String> names = List.of("ab", "abcd", "abcdef");

        public int heal(int amount) {
            return health + amount;
        }

        private int hidden() {
            return -1;
        }
    }

    /** A fake frame whose receiver is a live {@link Carrier} and whose locals come from a map. */
    private static class FakeFrame implements EvalFrame<Object> {
        private final Carrier carrier = new Carrier();
        private final Map<String, Binding<Object>> locals = new HashMap<>();

        FakeFrame withLocal(String name, String typeText, Object value) {
            locals.put(name, new Binding<>(typeText, value));
            return this;
        }

        @Override
        public Optional<Binding<Object>> local(String name) {
            return Optional.ofNullable(locals.get(name));
        }

        @Override
        public Optional<Binding<Object>> receiver() {
            return Optional.of(new Binding<>(Carrier.class.getCanonicalName(), carrier));
        }

        @Override
        public Optional<FieldInfo<Object>> field(String name) {
            try {
                var field = Carrier.class.getDeclaredField(name);
                field.setAccessible(true);
                String typeText = field.getGenericType().getTypeName();
                boolean isStatic = Modifier.isStatic(field.getModifiers());
                Object snapshot = field.get(isStatic ? null : carrier);
                return Optional
                        .of(new FieldInfo<>(typeText, isStatic, !Modifier.isPublic(field.getModifiers()), snapshot));
            } catch (NoSuchFieldException | IllegalAccessException e) {
                return Optional.empty();
            }
        }

        @Override
        public Optional<MethodInfo> method(String name) {
            var overloads = Arrays.stream(Carrier.class.getDeclaredMethods()).filter(m -> m.getName().equals(name))
                    .toList();
            if (overloads.isEmpty()) {
                return Optional.empty();
            }
            boolean anyStatic = overloads.stream().anyMatch(m -> Modifier.isStatic(m.getModifiers()));
            boolean anyAccessible = overloads.stream().anyMatch(m -> Modifier.isPublic(m.getModifiers()));
            return Optional.of(new MethodInfo(anyStatic, anyAccessible));
        }

        @Override
        public String thisTypeName() {
            return Carrier.class.getName();
        }

        @Override
        public String packageName() {
            return Carrier.class.getPackageName();
        }

        @Override
        public ClassLoader classLoader() {
            return FakeFrame.class.getClassLoader();
        }
    }

    private static Expression parse(String source) {
        return new JavaParser().parseExpression(source).getResult().orElseThrow();
    }

    /** Compiles the expression against the frame and invokes the snippet by reflection. */
    private static Object run(String source, EvalFrame<Object> frame) throws Exception {
        FrameBindings<Object> bindings = FrameBindings.bind(parse(source), frame);
        Class<?> snippet = EvalSnippetCompiler.snippetClass(source, bindings);
        Object[] args = bindings.params.stream().map(FrameBindings.Param::value).toArray();
        return evalMethod(snippet).invoke(null, args);
    }

    /** The snippet's single {@code eval} method, whose signature the caller reads rather than assumes. */
    private static Method evalMethod(Class<?> snippet) {
        return Arrays.stream(snippet.getDeclaredMethods()).filter(method -> method.getName().equals("eval")).findFirst()
                .orElseThrow();
    }

    @Test
    void lambdaRunsAsRealBytecode() throws Exception {
        FakeFrame frame = new FakeFrame()
                .withLocal("names", "java.util.List<java.lang.String>", List.of("ab", "abcd", "abcdef"));
        // A lambda over a captured local — the case IDE evaluators fumble.
        assertEquals(2L, run("names.stream().filter(n -> n.length() > 3).count()", frame));
    }

    @Test
    void lambdaCapturingThisAndField() throws Exception {
        FakeFrame frame = new FakeFrame();
        // 'health' is a public instance field -> rewritten to __this.health; the lambda closes over it.
        assertEquals(3L, run("names.stream().filter(n -> n.length() > 0).map(n -> n + health).count()", frame));
    }

    @Test
    void privateFieldIsPreCaptured() throws Exception {
        assertEquals("s3cr3t", run("secret", new FakeFrame()));
    }

    @Test
    void privateStaticFieldIsPreCaptured() throws Exception {
        assertEquals("ps", run("privateStatic", new FakeFrame()));
    }

    @Test
    void accessibleStaticFieldIsQualified() throws Exception {
        assertEquals(7, run("shared", new FakeFrame()));
    }

    @Test
    void scopelessInstanceMethodGainsThisScope() throws Exception {
        assertEquals(25, run("heal(5)", new FakeFrame()));
    }

    @Test
    void privateMethodIsRefusedWithInterpreterPointer() {
        Expression expression = parse("hidden()");
        FrameBindings.BindException error = assertThrows(
            FrameBindings.BindException.class,
            () -> FrameBindings.bind(expression, new FakeFrame())
        );
        assertTrue(error.getMessage().contains("interpreter"));
    }

    @Test
    void arithmeticAndLocalsKeepDeclaredTypes() throws Exception {
        FakeFrame frame = new FakeFrame().withLocal("a", "int", 6).withLocal("b", "int", 7);
        assertEquals(42, run("a * b", frame));
    }

    @Test
    void referenceParametersPassAsObjectAndKeepTheirDeclaredTypes() throws Exception {
        // Regression for the real-client ClassNotLoadedException: the JDWP backend refuses to
        // invoke a custom-loader class whose signature names an unloaded reference type, so a
        // reference parameter is declared Object and cast back in the prologue, while a primitive
        // keeps its declared type — which is why javac still infers the lambda parameter types.
        FakeFrame frame = new FakeFrame().withLocal("names", "java.util.List<java.lang.String>", List.of("ab", "abcd"))
                .withLocal("count", "int", 3);
        FrameBindings<Object> bindings = FrameBindings.bind(parse("names.size() + count"), frame);
        Class<?> snippet = EvalSnippetCompiler.snippetClass("names.size() + count", bindings);
        assertArrayEquals(new Class<?>[]{Object.class, int.class}, evalMethod(snippet).getParameterTypes());
        assertEquals(5, run("names.size() + count", frame));
    }

    @Test
    void assignmentToPreCapturedPrivateFieldIsRefused() {
        Expression expression = parse("secret = \"x\"");
        assertThrows(FrameBindings.BindException.class, () -> FrameBindings.bind(expression, new FakeFrame()));
    }

    @Test
    void thisInStaticFrameIsAnError() {
        FakeFrame staticFrame = new FakeFrame() {
            @Override
            public Optional<Binding<Object>> receiver() {
                return Optional.empty();
            }
        };
        assertThrows(FrameBindings.BindException.class, () -> FrameBindings.bind(parse("this.health"), staticFrame));
    }

    @Test
    void contextFreeExpressionNeedsNoFrame() throws Exception {
        FrameBindings<Object> bindings = FrameBindings.bind(parse("1 + 2"), null);
        assertNull(bindings.thisTypeSource);
        assertTrue(bindings.params.isEmpty());
        Class<?> snippet = EvalSnippetCompiler.snippetClass("1 + 2", bindings);
        assertEquals(3, snippet.getMethod("eval").invoke(null));
    }

    @Test
    void voidExpressionFallsBackToStatementShape() throws Exception {
        FakeFrame frame = new FakeFrame().withLocal("sb", "java.lang.StringBuilder", new StringBuilder("abc"));
        // StringBuilder.setLength returns void — the snippet must compile as a statement.
        assertNull(run("sb.setLength(1)", frame));
    }

    @Test
    void frameClassOutsideTheAppClasspathStillCompiles() throws Exception {
        // Regression for the real-client failure: a harness/mod frame class lives in an output
        // root the assembled classpath does not name, so the unit's `import <package>.*;` fails
        // unless the root is recovered from the frame class itself (classpathRoot).
        Path dir = Files.createTempDirectory("eval-frame-root");
        Map<String, byte[]> compiled = InMemoryCompiler
                .compile("package isolated; public class Packet { public int n = 5; }", "isolated.Packet");
        Path classFile = dir.resolve("isolated/Packet.class");
        Files.createDirectories(classFile.getParent());
        Files.write(classFile, compiled.get("isolated.Packet"));
        URLClassLoader isolatedLoader = new URLClassLoader(new URL[]{dir.toUri().toURL()}, null);
        try {
            EvalFrame<Object> frame = new EvalFrame<>() {
                @Override
                public Optional<Binding<Object>> local(String name) {
                    return Optional.empty();
                }

                @Override
                public Optional<Binding<Object>> receiver() {
                    return Optional.empty();
                }

                @Override
                public Optional<FieldInfo<Object>> field(String name) {
                    return Optional.empty();
                }

                @Override
                public Optional<MethodInfo> method(String name) {
                    return Optional.empty();
                }

                @Override
                public String thisTypeName() {
                    return "isolated.Packet";
                }

                @Override
                public String packageName() {
                    return "isolated";
                }

                @Override
                public ClassLoader classLoader() {
                    return isolatedLoader;
                }
            };
            assertEquals(3, run("1 + 2", frame));
            assertNull(InMemoryCompiler.classpathRoot("isolated.Missing", isolatedLoader));
        } finally {
            isolatedLoader.close();
        }
    }
}
