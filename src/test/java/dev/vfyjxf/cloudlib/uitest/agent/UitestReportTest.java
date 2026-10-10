package dev.vfyjxf.cloudlib.uitest.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.vfyjxf.cloudlib.uitest.api.Status;
import dev.vfyjxf.cloudlib.uitest.engine.report.Environment;
import dev.vfyjxf.cloudlib.uitest.engine.report.ReportWriter;
import dev.vfyjxf.cloudlib.uitest.engine.report.RunReport;
import dev.vfyjxf.cloudlib.uitest.engine.report.ScenarioReport;
import dev.vfyjxf.cloudlib.uitest.engine.report.StepReport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The {@code GET /uitest/report} summary: the report the harness itself writes is reduced to the
 * verdict, the counters, one row per scenario and the file's absolute path — and a report that is
 * not there yet answers with where it will appear and how to make one, rather than failing.
 */
class UitestReportTest {

    @Test
    void summarizesTheReportTheHarnessWrote(@TempDir Path outDir) throws IOException {
        ReportWriter.write(twoScenarioReport(), outDir);
        Path reportFile = outDir.resolve(ReportWriter.jsonFile);

        AgentResult result = UitestServiceImpl.summarizeReport(reportFile);

        assertTrue(result.ok(), result.errorMessage());
        JsonObject data = Objects.requireNonNull(result.data());
        assertTrue(data.get("exists").getAsBoolean());
        assertEquals("FAIL", data.get("status").getAsString());
        assertEquals("all", data.get("selection").getAsString());
        assertEquals("2026-01-01T00:00:02Z", data.get("finishedAt").getAsString());
        assertEquals(2_000L, data.get("durationMs").getAsLong());
        assertEquals(reportFile.toAbsolutePath().normalize().toString(), data.get("path").getAsString());

        JsonObject totals = data.getAsJsonObject("totals");
        assertEquals(2, totals.get("scenarios").getAsInt());
        assertEquals(1, totals.get("passed").getAsInt());
        assertEquals(1, totals.get("failed").getAsInt());
        assertEquals(0, totals.get("errored").getAsInt());
        assertEquals(2, totals.get("steps").getAsInt());

        JsonArray scenarios = data.getAsJsonArray("scenarios");
        assertEquals(2, scenarios.size());
        assertScenario(scenarios.get(0).getAsJsonObject(), "demo", "PASS", 100L);
        assertScenario(scenarios.get(1).getAsJsonObject(), "broken", "FAIL", 50L);
    }

    @Test
    void aMissingReportNamesTheRunEntryPoints(@TempDir Path outDir) {
        Path reportFile = outDir.resolve(ReportWriter.jsonFile);

        AgentResult result = UitestServiceImpl.summarizeReport(reportFile);

        assertTrue(result.ok(), result.errorMessage());
        JsonObject data = Objects.requireNonNull(result.data());
        assertFalse(data.get("exists").getAsBoolean());
        assertEquals(reportFile.toAbsolutePath().normalize().toString(), data.get("path").getAsString());
        String hint = data.get("hint").getAsString();
        assertTrue(hint.contains("/uitest/run"), hint);
        assertTrue(hint.contains("/cloudlib uitest run"), hint);
    }

    @Test
    void anUnreadableReportIsAnInternalError(@TempDir Path outDir) throws IOException {
        Path reportFile = outDir.resolve(ReportWriter.jsonFile);
        Files.writeString(reportFile, "not a report", StandardCharsets.UTF_8);

        AgentResult result = UitestServiceImpl.summarizeReport(reportFile);

        assertFalse(result.ok());
        assertEquals(AgentErrors.internal, result.errorCode());
    }

    @Test
    void theReportLivesWhereAnInGameRunWritesIt() {
        assumeTrue(
            System.getProperty("cloudlib.uitest.out") == null,
            "a pinned -Dcloudlib.uitest.out decides the directory on its own"
        );

        Path reportFile = UitestServiceImpl.reportFile();

        assertTrue(reportFile.isAbsolute(), reportFile.toString());
        assertTrue(
            reportFile.endsWith(Path.of("build", "cloudlib-uitest", ReportWriter.jsonFile)),
            reportFile.toString()
        );
    }

    private static void assertScenario(JsonObject row, String name, String status, long durationMs) {
        assertEquals(name, row.get("name").getAsString());
        assertEquals(status, row.get("status").getAsString());
        assertEquals(durationMs, row.get("durationMs").getAsLong());
    }

    /** One passing scenario and one failing one, written by the harness's own writer. */
    private static RunReport twoScenarioReport() {
        RunReport report = new RunReport(
            "4242_deadbeef",
            "all",
            new Environment(
                "1.21.1",
                "21.1.219",
                "21.0.1",
                "Mac OS X 14.5",
                List.of("cloudlib", "minecraft", "neoforge"),
                2,
                1280,
                720,
                2560,
                1440,
                "SYNTHETIC",
                false
            ),
            "2026-01-01T00:00:00Z"
        );
        ScenarioReport passing = report.addScenario(new ScenarioReport("demo", "smoke", List.of("smoke")));
        passing.addStep(new StepReport(0, "click:hover", "click", "step", null)).complete(Status.pass, 40L, 1);
        passing.complete(Status.pass, 100L, null);
        ScenarioReport failing = report.addScenario(new ScenarioReport("broken", "smoke", List.of("smoke")));
        failing.addStep(new StepReport(0, "click:release", "click", "step", null)).complete(Status.fail, 20L, 1);
        failing.complete(Status.fail, 50L, "step 0 click:release FAIL");
        report.totals().countStep(Status.pass, 0, 0, 0);
        report.totals().countStep(Status.fail, 0, 0, 0);
        report.totals().countScenario(Status.pass);
        report.totals().countScenario(Status.fail);
        report.complete(Status.fail, "2026-01-01T00:00:02Z", 2_000L);
        return report;
    }
}
