package dev.vfyjxf.cloudlib.uitest.agent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Output locations of the agent debug tooling: {@code build/cloudlib-agent} by default.
 *
 * <p>The base directory comes from {@code -Dcloudlib.agent.out} when set, so a Gradle run can pin
 * an absolute path; otherwise it resolves relative to the client process's working directory.
 * Directories are created on first use. Nothing in the tooling cleans them — callers decide when
 * artifacts are stale.
 */
public final class AgentPaths {

    private AgentPaths() {}

    /** The tooling's base output directory, created on first use. */
    public static Path baseDir() {
        return mkdirs(Path.of(System.getProperty("cloudlib.agent.out", "build/cloudlib-agent")));
    }

    /** Screenshots taken by {@code /ui/screenshot} and by the picker's selection artifacts. */
    public static Path shotsDir() {
        return mkdirs(baseDir().resolve("shots"));
    }

    /** The annotated screenshots written by {@code /ui/export}. */
    public static Path exportsDir() {
        return mkdirs(baseDir().resolve("exports"));
    }

    /** The port-discovery file {@code agent-server.json} for out-of-process clients. */
    public static Path serverInfoFile() {
        return baseDir().resolve("agent-server.json");
    }

    /** The rolling pick history rewritten after every picker selection. */
    public static Path picksFile() {
        return baseDir().resolve("picks.json");
    }

    private static Path mkdirs(Path dir) {
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new IllegalStateException("agent output directory unavailable: " + dir, e);
        }
        return dir;
    }
}
