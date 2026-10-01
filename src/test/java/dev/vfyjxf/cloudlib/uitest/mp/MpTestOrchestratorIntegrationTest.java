package dev.vfyjxf.cloudlib.uitest.mp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * The orchestrator, the hub and the merge, end to end, without Minecraft.
 *
 * <p>The Gradle wrapper is replaced by a script that runs {@link FakeMpChild} instead of a game
 * build, so this test exercises everything the harness does around the game: the command line the
 * children receive (the hub address and nothing else), the free ports, the prepared server
 * directory, one report per role, the merged verdict and the exit code.
 */
class MpTestOrchestratorIntegrationTest {

    private static final int timeoutSec = 40;

    @Test
    void drivesTheHubAndEveryRoleIntoOnePassingMergedReport(@TempDir Path projectDir) throws Exception {
        assumeFalse(
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows"),
            "the stand-in for the Gradle wrapper is a shell script"
        );
        Path out = projectDir.resolve("build").resolve("cloudlib-mptest");
        writeWrapperStandIn(projectDir);

        Process orchestrator = new ProcessBuilder(orchestratorCommand(projectDir, out)).redirectErrorStream(true)
                .start();
        String output = new String(orchestrator.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = orchestrator.waitFor();

        assertEquals(0, exit, output);
        JsonObject merged = JsonParser.parseString(Files.readString(out.resolve(ReportMerge.jsonFile)))
                .getAsJsonObject();
        assertEquals("PASS", merged.get("status").getAsString(), output);
        assertEquals(1, merged.getAsJsonArray("scenarios").size());
        JsonObject scenario = merged.getAsJsonArray("scenarios").get(0).getAsJsonObject();
        assertEquals(FakeMpChild.scenarioName, scenario.get("name").getAsString());

        JsonArray steps = scenario.getAsJsonArray("steps");
        assertEquals(3, steps.size(), "one step per role");
        Set<String> roles = new LinkedHashSet<>();
        for (var step : steps) {
            roles.add(step.getAsJsonObject().get("role").getAsString());
        }
        assertEquals(Set.of("server", "clientA", "clientB"), roles, "every step names the process it came from");

        for (String roleDir : List.of("server", "clientA", "clientB")) {
            assertTrue(Files.isRegularFile(out.resolve(roleDir).resolve("report.json")), roleDir + " report");
            assertTrue(Files.isRegularFile(out.resolve(roleDir).resolve("gradle.log")), roleDir + " log");
        }
        Path serverDir = projectDir.resolve("runs").resolve("mpServer");
        String properties = Files.readString(serverDir.resolve("server.properties"));
        assertTrue(properties.contains("server-port="), properties);
        assertTrue(properties.contains("online-mode=false"), properties);
        assertTrue(Files.isRegularFile(serverDir.resolve("eula.txt")));
        assertFalse(Files.exists(serverDir.resolve("world")), "the world starts empty");
    }

    private static List<String> orchestratorCommand(Path projectDir, Path out) {
        List<String> command = new ArrayList<>();
        command.add(javaBinary());
        command.add("-cp");
        command.add(String.join(File.pathSeparator, childClasspath()));
        command.add(MpTestOrchestrator.class.getName());
        command.add("--projectDir");
        command.add(projectDir.toString());
        command.add("--out");
        command.add(out.toString());
        command.add("--selection");
        command.add("all");
        command.add("--clients");
        command.add("A,B");
        command.add("--timeoutSec");
        command.add(Integer.toString(timeoutSec));
        command.add("--serverStartTimeoutSec");
        command.add(Integer.toString(timeoutSec / 2));
        return command;
    }

    /**
     * The classpath the children run on: the test JVM's own, which Gradle built and which therefore
     * holds this project's output, the test output, gson and the logging API.
     *
     * <p>The test JVM loads its classes through a mod-transforming classloader whose code sources are
     * union paths inside the jar handler — locating them by asking a class where it came from is not
     * possible here, and the JVM's own classpath is the honest source.
     */
    private static List<String> childClasspath() {
        String classpath = System.getProperty("java.class.path", "");
        List<String> entries = new ArrayList<>();
        for (String entry : classpath.split(File.pathSeparator)) {
            if (!entry.isEmpty() && Files.exists(Path.of(entry))) {
                entries.add(entry);
            }
        }
        if (entries.isEmpty()) {
            throw new IllegalStateException("the test JVM has no usable classpath: " + classpath);
        }
        return entries;
    }

    private static String javaBinary() {
        return Path.of(System.getProperty("java.home"), "bin", "java").toString();
    }

    private static void writeWrapperStandIn(Path projectDir) throws IOException {
        Path wrapper = projectDir.resolve("gradlew");
        Files.writeString(
            wrapper,
            "#!/bin/sh\n" + "# a stand-in for the Gradle wrapper: the harness passes a task name and -P flags,"
                    + " nothing else\n" + "exec \"" + javaBinary() + "\" -cp \""
                    + String.join(File.pathSeparator, childClasspath()) + "\" " + FakeMpChild.class.getName()
                    + " \"$@\"\n",
            StandardCharsets.UTF_8
        );
        Files.setPosixFilePermissions(wrapper, PosixFilePermissions.fromString("rwxr-xr-x"));
    }
}
