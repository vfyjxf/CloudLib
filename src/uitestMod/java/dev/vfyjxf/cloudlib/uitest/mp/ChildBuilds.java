package dev.vfyjxf.cloudlib.uitest.mp;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Starting, watching and stopping the child Gradle builds.
 *
 * <p>Three details here are load-bearing and were paid for in debugging time elsewhere:
 * <ul>
 *   <li>a child is a <b>fresh Gradle invocation</b>, so it inherits the environment but none of the
 *       parent's project properties — everything a child must know goes on its own command line;</li>
 *   <li>nothing is <em>added</em> to the child's environment. A Gradle client whose environment
 *       differs from the running daemon's makes Gradle stop that daemon, and the parent build then
 *       dies with "Gradle build daemon disappeared unexpectedly";</li>
 *   <li>{@code GRADLE_USER_HOME} is <b>removed</b> — a project-local Gradle home puts the boot
 *       straplauncher on both the module path and the classpath, and the game's JVM dies during
 *       boot with no crash report to show for it.</li>
 * </ul>
 *
 * <p>Killing is the last line of defence, after the hub has been closed and the children have had
 * their chance to stop through their own finish path.
 */
public final class ChildBuilds {

    /** The variable a project-local Gradle home would arrive through, and the one landmine here. */
    private static final String gradleUserHome = "GRADLE_USER_HOME";

    private ChildBuilds() {}

    /** A free port, picked the one way that cannot collide with the other picks. */
    public static int pickFreePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException("could not pick a free port", e);
        }
    }

    /**
     * Starts one child Gradle build.
     *
     * @param projectDir the directory holding {@code gradlew}, and the child's working directory
     * @param task       the Gradle task to run, e.g. {@code runMpClientA}
     * @param properties the {@code -P} arguments the child gets, and nothing else
     * @param logFile    where the child's merged stdout and stderr go
     */
    public static Process spawn(Path projectDir, String task, List<String> properties, Path logFile)
            throws IOException {
        Files.createDirectories(logFile.getParent());
        List<String> command = new ArrayList<>();
        command.add(projectDir.resolve(wrapperName()).toString());
        command.add(task);
        command.add("--console=plain");
        command.addAll(properties);
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(projectDir.toFile());
        builder.redirectErrorStream(true);
        builder.redirectOutput(ProcessBuilder.Redirect.to(logFile.toFile()));
        Map<String, String> environment = builder.environment();
        environment.remove(gradleUserHome);
        return builder.start();
    }

    /** Waits for one child, treating an interrupted wait as "it did not finish". */
    public static boolean waitFor(Process child, Duration budget) {
        try {
            return child.waitFor(Math.max(1L, budget.toMillis()), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Waits for every child, sharing one budget between them.
     *
     * @return whether they all finished inside it
     */
    public static boolean awaitAll(List<Process> children, Duration budget) {
        long deadline = System.nanoTime() + budget.toNanos();
        for (Process child : children) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0L || !waitFor(child, Duration.ofNanos(remaining))) {
                return false;
            }
        }
        return true;
    }

    /** Force-kills the children and every process they spawned. */
    public static void killAll(List<Process> children) {
        for (Process child : children) {
            child.descendants().forEach(ProcessHandle::destroyForcibly);
            child.destroyForcibly();
        }
    }

    private static String wrapperName() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")
                ? "gradlew.bat"
                : "gradlew";
    }
}
