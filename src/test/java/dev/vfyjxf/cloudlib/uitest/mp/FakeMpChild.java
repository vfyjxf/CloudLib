package dev.vfyjxf.cloudlib.uitest.mp;

import dev.vfyjxf.cloudlib.uitest.api.CheckResult;
import dev.vfyjxf.cloudlib.uitest.api.Status;
import dev.vfyjxf.cloudlib.uitest.engine.report.Environment;
import dev.vfyjxf.cloudlib.uitest.engine.report.ReportWriter;
import dev.vfyjxf.cloudlib.uitest.engine.report.RunReport;
import dev.vfyjxf.cloudlib.uitest.engine.report.ScenarioReport;
import dev.vfyjxf.cloudlib.uitest.engine.report.StepReport;
import dev.vfyjxf.cloudlib.uitest.mp.MpHubClient.Config;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * A stand-in for a game-side child, used by the orchestrator's integration test.
 *
 * <p>It takes its role from the task name the orchestrator passed — there is no other channel, and
 * that is the point — then speaks the same protocol through the same {@link MpHubClient} a client
 * or the dedicated server will, writes its own report through the same writer, and stops. What it
 * deliberately does not do is start Minecraft: everything the orchestrator does can be tested
 * without one, and this is the class that makes that true.
 */
public final class FakeMpChild {

    /** The one scenario every fake child runs, so the parts have something to merge. */
    static final String scenarioName = "fake_sync_smoke";

    private static final String hubPropertyPrefix = "-PMpHub=";

    private static final Duration budget = Duration.ofSeconds(30);

    private FakeMpChild() {}

    public static void main(String[] args) throws Exception {
        String task = args.length > 0 ? args[0] : "";
        boolean server = "runMpServer".equals(task);
        @Nullable
        String role = server ? MpMessages.serverRole : roleOf(task);
        @Nullable
        String hub = hubOf(args);
        if (role == null || hub == null) {
            fail("the orchestrator must pass the task name and " + hubPropertyPrefix + "<host>:<port>");
            return;
        }
        int separator = hub.lastIndexOf(':');
        int port = Integer.parseInt(hub.substring(separator + 1));
        try (MpHubClient client = MpHubClient.spawn("127.0.0.1", port, role, budget)) {
            if (!client.awaitConfig(budget)) {
                fail("the hub never sent its config");
            }
            Config config = config(client);
            if (server) {
                client.sendServerReady(config.gamePort());
            } else {
                client.sendJoined();
            }
            if (!await(client::isBegun, budget)) {
                fail("the run never began");
            }
            if (!server && !await(() -> client.isSegmentDone(scenarioName, 0, MpMessages.serverRole), budget)) {
                fail("the server's segment never reached this client");
            }
            writeReport(server, role);
            client.sendSegmentDone(scenarioName, 0, role, MpMessages.done);
            client.sendScenarioDone(scenarioName, 0, role);
            client.sendRunDone();
            Thread.sleep(500L);
        }
        System.exit(0);
    }

    private static @Nullable String roleOf(String task) {
        String prefix = "runMpClient";
        return task.startsWith(prefix) ? task.substring(prefix.length()) : null;
    }

    private static @Nullable String hubOf(String[] args) {
        for (String argument : args) {
            if (argument.startsWith(hubPropertyPrefix)) {
                return argument.substring(hubPropertyPrefix.length());
            }
        }
        return null;
    }

    private static Config config(MpHubClient client) {
        @Nullable
        Config config = client.config();
        if (config == null) {
            fail("the hub never sent its config");
            throw new IllegalStateException("unreachable");
        }
        return config;
    }

    private static void writeReport(boolean server, String role) throws IOException {
        String roleDir = server ? MpMessages.serverRole : "client" + role;
        Path outDir = Path.of("").toAbsolutePath().resolve("build").resolve("cloudlib-mptest").resolve(roleDir);
        RunReport report = new RunReport(roleDir, "all", environment(), Instant.now().toString());
        ScenarioReport scenario = report.addScenario(new ScenarioReport(scenarioName, null, List.of()));
        StepReport step = scenario
                .addStep(new StepReport(0, roleDir + " took part", "MP", server ? MpMessages.serverRole : "", null));
        step.addCheck(CheckResult.of("the role is in the world", true));
        step.complete(Status.pass, 1L, 1);
        scenario.complete(Status.pass, 2L, null);
        report.totals().countScenario(Status.pass);
        report.totals().countStep(Status.pass, 1, 0, 0);
        report.complete(Status.pass, Instant.now().toString(), 3L);
        ReportWriter.write(report, outDir);
    }

    private static Environment environment() {
        return new Environment("", "", "", "", List.of(), 0, 0, 0, 0, 0, "", false);
    }

    private static boolean await(BooleanSupplier condition, Duration wait) throws InterruptedException {
        long deadline = System.nanoTime() + wait.toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() >= deadline) {
                return false;
            }
            Thread.sleep(20L);
        }
        return true;
    }

    private static void fail(String message) {
        System.err.println("FakeMpChild: " + message);
        System.exit(3);
    }
}
