package dev.vfyjxf.cloudlib.uitest.mp;

import dev.vfyjxf.cloudlib.uitest.api.Status;
import dev.vfyjxf.cloudlib.uitest.engine.report.RunReport;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * The multi-process run's entry point: it prepares the world, hosts the hub, starts one Gradle
 * build per process, and merges what they leave behind.
 *
 * <p>It is deliberately a plain {@code main} on a classpath holding this project and gson and
 * nothing else — no Minecraft, no NeoForge, no slf4j — so the orchestrator can run in whatever JVM
 * Gradle happens to be using, and the classes it touches can be unit-tested without a game.
 *
 * <p>The process graph is a star, not a chain: the hub is the only thing the children talk to, and
 * the orchestrator only waits, enforces the deadline, and reads the reports back.
 *
 * <pre>
 *   gradlew runMpTest
 *     +- MpTestOrchestrator (this class)
 *          +- Hub on 127.0.0.1:&lt;hubPort&gt;
 *          +- gradlew runMpServer      -PMpHub=127.0.0.1:&lt;hubPort&gt;
 *          +- gradlew runMpClientA     -PMpHub=127.0.0.1:&lt;hubPort&gt;
 *          +- gradlew runMpClientB     -PMpHub=127.0.0.1:&lt;hubPort&gt;
 * </pre>
 *
 * <p>Exit codes: {@code 0} only when the merged report says PASS, {@code 1} for a run that failed
 * or could not be started, and {@code 2} for a dedicated server that never reported ready. The
 * Gradle verification task is the authority; these codes are for a human reading a log.
 */
public final class MpTestOrchestrator {

    private static final String defaultSelection = "all";

    private static final String defaultClients = "A,B";

    private static final int defaultTimeoutSec = 1500;

    private static final int defaultServerStartTimeoutSec = 420;

    private static final int gracefulShutdownSec = 30;

    private static final String serverRole = "server";

    private static final String outDirName = "cloudlib-mptest";

    private static final String serverDirName = "mpServer";

    private static final String gradleLogName = "gradle.log";

    private MpTestOrchestrator() {}

    /** Command line of the harness. */
    public static void main(String[] args) {
        Options options;
        try {
            options = Options.parse(args);
        } catch (IllegalArgumentException e) {
            log("bad command line: " + e.getMessage());
            log(usage());
            terminate(2);
            return;
        }
        terminate(run(options));
    }

    /**
     * The parsed command line.
     *
     * @param projectDir            the directory holding {@code gradlew} and {@code runs/}
     * @param outDir                where the merged report and the per-role logs go; wiped first
     * @param selection             what every process expands
     * @param clients               the client roles, in the order they are started
     * @param headless              whether the clients hide their windows
     * @param serverDir             the dedicated server's game directory
     * @param timeoutSec            the whole run's budget
     * @param serverStartTimeoutSec how long to wait for {@code serverReady} before giving up
     */
    record Options(
        Path projectDir,
        Path outDir,
        String selection,
        List<String> clients,
        boolean headless,
        Path serverDir,
        int timeoutSec,
        int serverStartTimeoutSec
    ) {

        Options {
            if (clients.isEmpty()) {
                throw new IllegalArgumentException("--clients must name at least one client role");
            }
            if (timeoutSec <= 0 || serverStartTimeoutSec <= 0) {
                throw new IllegalArgumentException("the timeouts must be positive whole seconds");
            }
            clients = List.copyOf(clients);
        }

        static Options parse(String[] args) {
            Path projectDir = Path.of("").toAbsolutePath();
            @Nullable
            Path out = null;
            @Nullable
            Path serverDir = null;
            String selection = defaultSelection;
            List<String> clients = splitClients(defaultClients);
            boolean headless = false;
            int timeoutSec = defaultTimeoutSec;
            int serverStartTimeoutSec = defaultServerStartTimeoutSec;
            int index = 0;
            while (index < args.length) {
                String argument = args[index++];
                switch (argument) {
                    case "--projectDir" -> projectDir = Path.of(value(args, index++, argument)).toAbsolutePath();
                    case "--out" -> out = Path.of(value(args, index++, argument)).toAbsolutePath();
                    case "--selection" -> selection = value(args, index++, argument);
                    case "--clients" -> clients = splitClients(value(args, index++, argument));
                    case "--serverDir" -> serverDir = Path.of(value(args, index++, argument)).toAbsolutePath();
                    case "--timeoutSec" -> timeoutSec = positive(value(args, index++, argument), argument);
                    case "--serverStartTimeoutSec" ->
                        serverStartTimeoutSec = positive(value(args, index++, argument), argument);
                    case "--headless" -> headless = true;
                    default -> throw new IllegalArgumentException("unknown argument '" + argument + "'");
                }
            }
            return new Options(
                projectDir,
                out == null ? projectDir.resolve("build").resolve(outDirName) : out,
                selection,
                clients,
                headless,
                serverDir == null ? projectDir.resolve("runs").resolve(serverDirName) : serverDir,
                timeoutSec,
                serverStartTimeoutSec
            );
        }

        /** The output directory one role writes into, as the Gradle script lays it out. */
        Path roleDir(String role) {
            return outDir.resolve(serverRole.equals(role) ? serverRole : "client" + role);
        }

        private static String value(String[] args, int index, String argument) {
            if (index >= args.length) {
                throw new IllegalArgumentException("'" + argument + "' needs a value");
            }
            return args[index];
        }

        private static int positive(String raw, String argument) {
            int parsed;
            try {
                parsed = Integer.parseInt(raw.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("'" + argument + "' needs a whole number, not '" + raw + "'", e);
            }
            if (parsed <= 0) {
                throw new IllegalArgumentException("'" + argument + "' must be positive");
            }
            return parsed;
        }

        private static List<String> splitClients(String raw) {
            List<String> roles = new ArrayList<>();
            for (String role : raw.split(",")) {
                String trimmed = role.trim();
                if (!trimmed.isEmpty()) {
                    roles.add(trimmed);
                }
            }
            return roles;
        }
    }

    private static int run(Options options) {
        Hub hub;
        List<Process> children = new ArrayList<>();
        try {
            wipe(options.outDir());
            int gamePort = ChildBuilds.pickFreePort();
            prepareServerDir(options.serverDir(), gamePort);
            hub = new Hub(options.selection(), options.clients(), gamePort, MpTestOrchestrator::log);
            // the hub bound its own ephemeral port, so that is the port the children are told about
            int hubPort = hub.port();
            log(
                "hub 127.0.0.1:" + hubPort + ", game port " + gamePort + ", selection '" + options.selection()
                        + "', clients " + options.clients()
            );
            children.add(spawn(options, hubPort, "runMpServer", serverRole));
            Process server = children.get(0);
            if (!awaitServerReady(
                hub,
                server,
                Duration.ofSeconds(Math.min(options.serverStartTimeoutSec(), options.timeoutSec()))
            )) {
                log(
                    "FAILED: the dedicated server never reported ready"
                            + (server.isAlive()
                                    ? " within its budget"
                                    : " - its build already exited with " + server.exitValue())
                            + " - see " + options.roleDir(serverRole).resolve(gradleLogName)
                );
                hub.close();
                ChildBuilds.killAll(children);
                return 2;
            }
            for (String role : options.clients()) {
                children.add(spawn(options, hubPort, "runMpClient" + role, role));
            }
            boolean timedOut = !ChildBuilds.awaitAll(children, Duration.ofSeconds(options.timeoutSec()));
            if (timedOut) {
                log(
                    "the run did not finish within " + options.timeoutSec()
                            + "s - closing the hub and stopping the children"
                );
                hub.close();
                ChildBuilds.awaitAll(children, Duration.ofSeconds(gracefulShutdownSec));
                ChildBuilds.killAll(children);
            }
            hub.close();
            return mergeAndReport(options, timedOut);
        } catch (IOException e) {
            log("FAILED: " + e);
            return 1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log("FAILED: interrupted while waiting for the children");
            return 1;
        } finally {
            ChildBuilds.killAll(children);
        }
    }

    /**
     * Waits for {@code serverReady}, and stops waiting early when the server's own build is gone:
     * a dedicated server that died during boot can never report ready, so there is nothing to wait
     * for and no reason to hold the run for the whole budget.
     */
    private static boolean awaitServerReady(Hub hub, Process server, Duration budget) throws InterruptedException {
        long deadline = System.nanoTime() + budget.toNanos();
        while (true) {
            if (hub.awaitServerReady(Duration.ofMillis(200L))) {
                return true;
            }
            if (!server.isAlive() || System.nanoTime() >= deadline) {
                return false;
            }
        }
    }

    private static Process spawn(Options options, int hubPort, String task, String role) throws IOException {
        List<String> properties = new ArrayList<>();
        properties.add("-PMpHub=127.0.0.1:" + hubPort);
        if (options.headless()) {
            properties.add("-PclTestHeadless");
        }
        return ChildBuilds.spawn(options.projectDir(), task, properties, options.roleDir(role).resolve(gradleLogName));
    }

    private static int mergeAndReport(Options options, boolean timedOut) throws IOException {
        List<ReportMerge.Part> parts = new ArrayList<>();
        parts.add(new ReportMerge.Part(serverRole, options.roleDir(serverRole).resolve(ReportMerge.jsonFile)));
        for (String role : options.clients()) {
            parts.add(new ReportMerge.Part("client" + role, options.roleDir(role).resolve(ReportMerge.jsonFile)));
        }
        RunReport merged = ReportMerge.merge(options.selection(), parts, timedOut);
        ReportMerge.write(merged, options.outDir());
        log(
            "merged report: " + merged.status() + " - " + merged.totals().passed() + "/" + merged.totals().scenarios()
                    + " scenarios passed, written to " + options.outDir().resolve(ReportMerge.textFile)
        );
        return Status.fromWire(merged.status()) == Status.pass ? 0 : 1;
    }

    /**
     * Makes the dedicated server's game directory a fresh, offline, flat, peaceful world.
     *
     * <p>Offline mode because the clients are launched with a fixed {@code --username} and there is
     * no session server in a test run; flat, structure-free and peaceful because a lockstep
     * barriered run must not stall on terrain, mobs or a watchdog; and the world itself is deleted
     * so every run starts in the same place.
     */
    static void prepareServerDir(Path serverDir, int gamePort) throws IOException {
        Files.createDirectories(serverDir);
        Files.writeString(serverDir.resolve("eula.txt"), "eula=true\n", StandardCharsets.UTF_8);
        Files.writeString(serverDir.resolve("server.properties"), serverProperties(gamePort), StandardCharsets.UTF_8);
        deleteRecursively(serverDir.resolve("world"));
    }

    /** The server's settings, one per line, in the order a reader can check them against the list. */
    static String serverProperties(int gamePort) {
        return String.join(
            "\n",
            "online-mode=false",
            "server-port=" + gamePort,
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
        ) + "\n";
    }

    private static void wipe(Path outDir) throws IOException {
        deleteRecursively(outDir);
        Files.createDirectories(outDir);
    }

    /** Deletes a tree; a missing root is not an error. */
    static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(root)) {
            List<Path> all = paths.sorted(Comparator.reverseOrder()).toList();
            for (Path path : all) {
                Files.deleteIfExists(path);
            }
        }
    }

    private static String usage() {
        return "usage: MpTestOrchestrator --projectDir <dir> --out <dir> [--selection <selection>] "
                + "[--clients A,B] [--headless] [--serverDir <dir>] [--timeoutSec <sec>] "
                + "[--serverStartTimeoutSec <sec>]";
    }

    /** The orchestrator's only output channel is the log of the build that started it. */
    private static void log(String line) {
        System.out.println("[mptest] " + line); // NOPMD - a bare JVM has no logging backend
    }

    /** The one place this process ends, so the gate needs a single escape. */
    private static void terminate(int code) {
        System.exit(code); // NOPMD - the exit code is this process's result
    }
}
