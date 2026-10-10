package dev.vfyjxf.cloudlib.uitest.agent.eval;

import org.jspecify.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

/**
 * Compiles snippet source with the JDK's own compiler, in memory: the source never touches a file
 * and the bytecode lands in a byte array for {@link EvalClassLoader}. Using {@code javac} itself —
 * rather than hand-emitting bytecode — is what makes lambdas and method references work: the
 * compiler generates the invokedynamic bootstrap and the VM spins the lambda when the snippet runs.
 *
 * <p><b>The classpath.</b> A dev client does not carry the game on {@code java.class.path} — the
 * JVM boots from a bootstrap classpath and ModLauncher serves the game from its own module layer.
 * The compiler's classpath is therefore assembled from three sources: the legacy classpath file
 * NeoGradle hands the launcher ({@code -DlegacyClassPath.file}), the ordinary
 * {@code java.class.path} (which is everything in a plain unit-test JVM), and the code-source
 * locations of anchor classes already loaded in this VM, recovered through their class loaders —
 * that last hop is what finds the merged Minecraft artifact behind a {@code union:} URL.
 */
final class InMemoryCompiler {

    private static final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();

    /** The assembled classpath, computed once per process; paths that vanished are harmless. */
    private static volatile List<String> classpath;

    private InMemoryCompiler() {}

    static boolean available() {
        return compiler != null;
    }

    /**
     * Compiles {@code source} (a complete compilation unit) and returns its classes keyed by binary
     * name. A failure raises {@link CompileFailed} carrying javac's own diagnostics — they name the
     * line and the symbol, which is exactly what the caller wants to show.
     */
    static Map<String, byte[]> compile(String source, String primaryClassName) throws CompileFailed {
        return compile(source, primaryClassName, List.of());
    }

    /**
     * Compiles with {@code extraRoots} appended to the assembled classpath — the per-frame roots
     * {@link #classpathRoot} recovers, which is how harness and consumer-mod classes the static
     * assembly cannot name become visible to the snippet.
     */
    static Map<String, byte[]> compile(String source, String primaryClassName, List<String> extraRoots)
            throws CompileFailed {
        if (compiler == null) {
            throw new CompileFailed("this JVM has no system compiler (a JDK, not a JRE, is required)");
        }
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        MemoryFileManager files = new MemoryFileManager(compiler.getStandardFileManager(diagnostics, null, null));
        List<String> options = new ArrayList<>(List.of("-proc:none", "-nowarn", "-parameters"));
        List<String> cp = new ArrayList<>(classpath());
        for (String root : extraRoots) {
            if (!cp.contains(root)) {
                cp.add(root);
            }
        }
        if (!cp.isEmpty()) {
            options.add("-classpath");
            options.add(String.join(File.pathSeparator, cp));
        }
        JavaFileObject sourceObject = new SourceFileObject(primaryClassName, source);
        Boolean ok = compiler.getTask(null, files, diagnostics, options, null, List.of(sourceObject)).call();
        if (!Boolean.TRUE.equals(ok)) {
            StringBuilder message = new StringBuilder("snippet compilation failed:");
            for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) {
                if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
                    message.append(" line ").append(diagnostic.getLineNumber()).append(": ")
                            .append(diagnostic.getMessage(null));
                }
            }
            throw new CompileFailed(message.toString());
        }
        return files.bytes();
    }

    static final class CompileFailed extends Exception {
        CompileFailed(String message) {
            super(message);
        }
    }

    private static List<String> classpath() {
        List<String> cached = classpath;
        if (cached == null) {
            cached = assembleClasspath();
            classpath = cached;
        }
        return cached;
    }

    /**
     * The union of every place game and library classes can be found on disk. Entries that do not
     * exist are kept — javac ignores them — because this runs once and a later task may create them.
     */
    private static List<String> assembleClasspath() {
        Set<String> paths = new LinkedHashSet<>();
        String legacyFile = System.getProperty("legacyClassPath.file");
        if (legacyFile != null) {
            try {
                String content = Files.readString(Path.of(legacyFile)).trim();
                for (String entry : content.split(Pattern.quote(File.pathSeparator))) {
                    if (!entry.isEmpty()) {
                        paths.add(entry);
                    }
                }
            } catch (IOException ignored) {
                // A missing file just means this source contributes nothing.
            }
        }
        String javaClassPath = System.getProperty("java.class.path");
        if (javaClassPath != null) {
            for (String entry : javaClassPath.split(Pattern.quote(File.pathSeparator))) {
                if (!entry.isEmpty()) {
                    paths.add(entry);
                }
            }
        }
        // The merged Minecraft artifact is not on either list: ModLauncher serves it from its own
        // module layer. Recover the on-disk jar through the resource URL of a class that must
        // already be loaded — this class's own loader is the one that sees the game.
        addAnchorPath(paths, "net.minecraft.SharedConstants");
        addAnchorPath(paths, "dev.vfyjxf.cloudlib.CloudLib");
        return List.copyOf(paths);
    }

    /**
     * Recovers the jar or classes directory {@code className} was loaded from and adds it to
     * {@code paths}. Handles the three URL shapes a dev runtime produces: {@code union:} (the
     * secure-jar filesystem ModLauncher mounts the game through), {@code jar:file:} and a plain
     * {@code file:} classes directory. Anything unrecognized contributes nothing.
     */
    private static void addAnchorPath(Set<String> paths, String className) {
        String resource = className.replace('.', '/') + ".class";
        URL url = InMemoryCompiler.class.getClassLoader().getResource(resource);
        String path = url == null ? null : rootFromUrl(url.toString(), resource);
        if (path != null && !path.isEmpty()) {
            paths.add(path);
        }
    }

    /**
     * The classpath root the class {@code binaryName} was loaded from, resolved through
     * {@code loader} first (the loader that sees the frame's class) and then this class's own
     * loader, the thread's loader and the system loader — in a dev runtime those are usually one
     * transforming loader, but a plain JVM spreads them. Null when no loader can find the class.
     */
    static @Nullable String classpathRoot(String binaryName, @Nullable ClassLoader loader) {
        String resource = binaryName.replace('.', '/') + ".class";
        for (ClassLoader candidate : candidateLoaders(loader)) {
            // The code source first: a dev runtime's union filesystem overlays several output
            // roots behind one resource URL, so the URL names only the first root — the class's
            // own code source names where it actually came from.
            try {
                Class<?> cls = Class.forName(binaryName, false, candidate);
                CodeSource source = cls.getProtectionDomain().getCodeSource();
                if (source != null && source.getLocation() != null) {
                    String root = rootFromCodeSource(source.getLocation());
                    if (root != null) {
                        return root;
                    }
                }
            } catch (ClassNotFoundException | RuntimeException | LinkageError ignored) {
                // This loader does not see the class (or may not say) — fall through to the URL.
            }
            URL url = candidate.getResource(resource);
            if (url != null) {
                String root = rootFromUrl(url.toString(), resource);
                if (root != null && !root.isEmpty()) {
                    return root;
                }
            }
        }
        return null;
    }

    /**
     * A code-source location worth handing to javac: a plain {@code file:} URL — the jar to add
     * whole, or the classes directory itself. Anything else (a {@code union:} URI behind an
     * overlaid filesystem) is left to the resource-URL fallback.
     */
    private static @Nullable String rootFromCodeSource(URL location) {
        if (!"file".equals(location.getProtocol())) {
            return null;
        }
        try {
            return new File(location.toURI()).getAbsolutePath();
        } catch (URISyntaxException | IllegalArgumentException e) {
            return URLDecoder.decode(location.getPath(), StandardCharsets.UTF_8);
        }
    }

    /**
     * What every candidate loader reports for {@code binaryName}'s class file — the raw URL and
     * the root it decoded to, or {@code unseen} / {@code unrecognized shape} — so a compile
     * failure against a frame class says exactly why its root never reached javac.
     */
    static String describeClasspathRoots(String binaryName, @Nullable ClassLoader loader) {
        String resource = binaryName.replace('.', '/') + ".class";
        StringBuilder out = new StringBuilder();
        for (ClassLoader candidate : candidateLoaders(loader)) {
            URL url = candidate.getResource(resource);
            if (url == null) {
                continue;
            }
            String root = rootFromUrl(url.toString(), resource);
            out.append(candidate.getClass().getSimpleName()).append(": ").append(url)
                    .append(root == null ? " (unrecognized shape)" : " => " + root);
            return out.toString();
        }
        return "no candidate loader sees the class";
    }

    private static List<ClassLoader> candidateLoaders(@Nullable ClassLoader loader) {
        List<ClassLoader> candidates = new ArrayList<>(4);
        if (loader != null) {
            candidates.add(loader);
        }
        candidates.add(InMemoryCompiler.class.getClassLoader());
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        if (context != null) {
            candidates.add(context);
        }
        candidates.add(ClassLoader.getSystemClassLoader());
        candidates.removeIf(Objects::isNull);
        return candidates;
    }

    /**
     * The on-disk classpath root behind a class-resource URL, or null for a shape this does not
     * know: {@code union:} (the secure-jar filesystem ModLauncher mounts the game through),
     * {@code jar:file:} and a plain {@code file:} classes directory are recognized.
     */
    private static @Nullable String rootFromUrl(String text, String resource) {
        String path = null;
        if (text.startsWith("union:")) {
            int hash = text.indexOf("%23");
            if (hash > 0) {
                path = text.substring("union:".length(), hash);
            }
        } else if (text.startsWith("jar:file:")) {
            int bang = text.indexOf("!/");
            if (bang > 0) {
                path = text.substring("jar:file:".length(), bang);
            }
        } else if (text.startsWith("file:") && text.endsWith(resource)) {
            path = text.substring("file:".length(), text.length() - resource.length());
        }
        return path == null ? null : URLDecoder.decode(path, StandardCharsets.UTF_8);
    }

    /** A source string presented to javac as a compilation unit. */
    private static final class SourceFileObject extends SimpleJavaFileObject {
        private final String source;

        SourceFileObject(String className, String source) {
            super(
                URI.create("string:///" + className.replace('.', '/') + JavaFileObject.Kind.SOURCE.extension),
                JavaFileObject.Kind.SOURCE
            );
            this.source = source;
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return source;
        }
    }

    /** Collects the compiled classes in memory instead of writing class files. */
    private static final class MemoryFileManager extends ForwardingJavaFileManager<JavaFileManager> {
        private final Map<String, BytecodeFileObject> written = new ConcurrentHashMap<>();

        MemoryFileManager(JavaFileManager delegate) {
            super(delegate);
        }

        @Override
        public JavaFileObject getJavaFileForOutput(
            Location location,
            String className,
            JavaFileObject.Kind kind,
            FileObject sibling
        ) {
            BytecodeFileObject out = new BytecodeFileObject(className, kind);
            written.put(className, out);
            return out;
        }

        Map<String, byte[]> bytes() {
            Map<String, byte[]> result = new LinkedHashMap<>();
            for (Map.Entry<String, BytecodeFileObject> entry : written.entrySet()) {
                result.put(entry.getKey(), entry.getValue().bytes());
            }
            return result;
        }
    }

    private static final class BytecodeFileObject extends SimpleJavaFileObject {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        BytecodeFileObject(String className, Kind kind) {
            super(URI.create("mem:///" + className.replace('.', '/') + kind.extension), kind);
        }

        @Override
        public OutputStream openOutputStream() {
            return out;
        }

        byte[] bytes() {
            return out.toByteArray();
        }
    }
}
