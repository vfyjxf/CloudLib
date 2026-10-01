package dev.vfyjxf.cloudlib.uitest.mp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The orchestrator's two pure pieces: the command line, and the world the dedicated server will
 * find when the children start it.
 */
class MpTestOrchestratorTest {

    private static final List<String> expectedProperties = List.of(
        "online-mode=false",
        "server-port=25566",
        "level-name=world",
        "level-type=minecraft:flat",
        "generate-structures=false",
        "gamemode=creative",
        "force-gamemode=true",
        "difficulty=peaceful",
        "spawn-protection=0",
        "view-distance=6",
        "sync-chunk-writes=false",
        "max-tick-time=0",
        "allow-flight=true",
        "enable-status=false",
        "snooper-enabled=false",
        "spawn-monsters=false",
        "max-players=16"
    );

    @Test
    void defaultsToTheWholeSelectionTwoClientsAndTheStandardBudgets() {
        Path projectDir = Path.of("").toAbsolutePath();

        MpTestOrchestrator.Options options = MpTestOrchestrator.Options.parse(new String[0]);

        assertEquals(projectDir, options.projectDir());
        assertEquals(projectDir.resolve("build").resolve("cloudlib-mptest"), options.outDir());
        assertEquals("all", options.selection());
        assertEquals(List.of("A", "B"), options.clients());
        assertFalse(options.headless());
        assertEquals(projectDir.resolve("runs").resolve("mpServer"), options.serverDir());
        assertEquals(1500, options.timeoutSec());
        assertEquals(420, options.serverStartTimeoutSec());
    }

    @Test
    void readsEveryFlag() {
        MpTestOrchestrator.Options options = MpTestOrchestrator.Options.parse(
            new String[]{"--projectDir", "/tmp/project", "--out", "/tmp/out", "--selection", "group:sync", "--clients",
                    "A, B ,C", "--headless", "--serverDir", "/tmp/server", "--timeoutSec", "90",
                    "--serverStartTimeoutSec", "30"}
        );

        assertEquals(Path.of("/tmp/project"), options.projectDir());
        assertEquals(Path.of("/tmp/out"), options.outDir());
        assertEquals("group:sync", options.selection());
        assertEquals(List.of("A", "B", "C"), options.clients());
        assertTrue(options.headless());
        assertEquals(Path.of("/tmp/server"), options.serverDir());
        assertEquals(90, options.timeoutSec());
        assertEquals(30, options.serverStartTimeoutSec());
    }

    @Test
    void theClientsDirectoryIsTheOneTheGradleScriptWritesTo() {
        MpTestOrchestrator.Options options = MpTestOrchestrator.Options.parse(new String[]{"--out", "/tmp/out"});

        assertEquals(Path.of("/tmp/out/server"), options.roleDir("server"));
        assertEquals(Path.of("/tmp/out/clientA"), options.roleDir("A"));
    }

    @Test
    void rejectsAnUnknownArgumentAMissingValueAndAnImpossibleBudget() {
        assertThrows(
            IllegalArgumentException.class,
            () -> MpTestOrchestrator.Options.parse(new String[]{"--nonsense"})
        );
        assertThrows(
            IllegalArgumentException.class,
            () -> MpTestOrchestrator.Options.parse(new String[]{"--selection"})
        );
        assertThrows(
            IllegalArgumentException.class,
            () -> MpTestOrchestrator.Options.parse(new String[]{"--timeoutSec", "soon"})
        );
        assertThrows(
            IllegalArgumentException.class,
            () -> MpTestOrchestrator.Options.parse(new String[]{"--timeoutSec", "0"})
        );
        assertThrows(
            IllegalArgumentException.class,
            () -> MpTestOrchestrator.Options.parse(new String[]{"--clients", " , "})
        );
    }

    @Test
    void preparesAnOfflineFlatCreativeWorldWithAFreshWorldDirectory(@TempDir Path serverDir) throws IOException {
        Path world = serverDir.resolve("world");
        Files.createDirectories(world);
        Files.writeString(world.resolve("level.dat"), "a world from the previous run");

        MpTestOrchestrator.prepareServerDir(serverDir, 25566);

        assertEquals("eula=true\n", Files.readString(serverDir.resolve("eula.txt")));
        assertEquals(
            expectedProperties,
            Files.readAllLines(serverDir.resolve("server.properties"), StandardCharsets.UTF_8)
        );
        assertFalse(Files.exists(world), "a fresh flat world every run, the multi-process deleteStaleWorlds");
    }

    @Test
    void deletingAMissingTreeIsNotAnError(@TempDir Path dir) throws IOException {
        MpTestOrchestrator.deleteRecursively(dir.resolve("never-there"));

        assertTrue(Files.exists(dir));
    }
}
