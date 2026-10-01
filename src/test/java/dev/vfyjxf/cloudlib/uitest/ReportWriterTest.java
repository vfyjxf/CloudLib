package dev.vfyjxf.cloudlib.uitest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vfyjxf.cloudlib.uitest.api.CaptureRef;
import dev.vfyjxf.cloudlib.uitest.api.CheckResult;
import dev.vfyjxf.cloudlib.uitest.api.Status;
import dev.vfyjxf.cloudlib.uitest.engine.report.Environment;
import dev.vfyjxf.cloudlib.uitest.engine.report.ReportWriter;
import dev.vfyjxf.cloudlib.uitest.engine.report.RunReport;
import dev.vfyjxf.cloudlib.uitest.engine.report.ScenarioReport;
import dev.vfyjxf.cloudlib.uitest.engine.report.StepReport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The report is the only thing a run leaves behind for a human or a CI job to read, so its shape is
 * asserted rather than assumed: every artifact written, atomically, with counts that agree with the
 * scenarios they came from, and a JUnit rendering that is well-formed XML.
 */
class ReportWriterTest {

    @Test
    void writesEveryArtifactAndLeavesNoTemporaryBehind(@TempDir Path outDir) throws IOException {
        ReportWriter.write(passingReport(), outDir);

        assertTrue(Files.isRegularFile(outDir.resolve(ReportWriter.jsonFile)), "report.json");
        assertTrue(Files.isRegularFile(outDir.resolve(ReportWriter.textFile)), "report.txt");
        assertTrue(Files.isRegularFile(outDir.resolve(ReportWriter.junitFile)), "junit.xml");
        try (Stream<Path> files = Files.list(outDir)) {
            assertTrue(
                files.noneMatch(path -> path.getFileName().toString().endsWith(".tmp")),
                "the atomic write must not leave its temporary file behind"
            );
        }
    }

    @Test
    void jsonCarriesTheRunShape(@TempDir Path outDir) throws IOException {
        ReportWriter.write(passingReport(), outDir);

        JsonObject json = json(outDir);
        assertEquals(1, json.get("schema").getAsInt());
        assertEquals("PASS", json.get("status").getAsString());
        assertEquals("all", json.get("selection").getAsString());
        assertEquals("1.21.1", json.get("environment").getAsJsonObject().get("minecraft").getAsString());
        JsonObject totals = json.get("totals").getAsJsonObject();
        assertEquals(1, totals.get("scenarios").getAsInt());
        assertEquals(1, totals.get("passed").getAsInt());
        assertEquals(2, totals.get("steps").getAsInt());
        assertEquals(1, totals.get("checks").getAsInt());
        assertEquals(1, json.get("scenarios").getAsJsonArray().size());
    }

    @Test
    void jsonCarriesAFailureWithItsChecksAndCaptures(@TempDir Path outDir) throws IOException {
        ReportWriter.write(failingReport(), outDir);

        JsonObject json = json(outDir);
        assertEquals("FAIL", json.get("status").getAsString());
        JsonObject scenario = json.get("scenarios").getAsJsonArray().get(0).getAsJsonObject();
        assertEquals("FAIL", scenario.get("status").getAsString());
        JsonObject step = scenario.get("steps").getAsJsonArray().get(1).getAsJsonObject();
        assertEquals("FAIL", step.get("status").getAsString());
        JsonObject check = step.get("checks").getAsJsonArray().get(0).getAsJsonObject();
        assertEquals("hovered key=demo.button", check.get("label").getAsString());
        assertFalse(check.get("passed").getAsBoolean());
        JsonObject capture = step.get("captures").getAsJsonArray().get(0).getAsJsonObject();
        assertEquals("screenshots/demo/01_error.png", capture.get("path").getAsString());
        assertTrue(capture.get("suspect").getAsBoolean());
    }

    @Test
    void junitXmlIsWellFormedAndCountsAgree(@TempDir Path outDir) throws Exception {
        ReportWriter.write(failingReport(), outDir);

        Document document = parse(outDir.resolve(ReportWriter.junitFile));
        Element suites = document.getDocumentElement();
        assertEquals("testsuites", suites.getTagName());
        assertEquals("2", suites.getAttribute("tests"));
        assertEquals("1", suites.getAttribute("failures"));
        assertEquals("0", suites.getAttribute("errors"));

        NodeList testCases = document.getElementsByTagName("testcase");
        assertEquals(2, testCases.getLength());
        assertEquals(1, document.getElementsByTagName("failure").getLength());
        assertEquals(0, document.getElementsByTagName("error").getLength());

        Element failing = (Element) testCases.item(1);
        assertEquals("click:release", failing.getAttribute("name"));
        assertEquals("demo", failing.getAttribute("classname"));
        assertNotNull(failing.getElementsByTagName("failure").item(0));
    }

    @Test
    void skippingAScenarioShowsUpAsSkipped(@TempDir Path outDir) throws Exception {
        RunReport report = emptyReport();
        report.addScenario(new ScenarioReport("never-ran", null, List.of())).complete(Status.skipped, 0L, null);
        report.totals().countScenario(Status.skipped);
        ReportWriter.write(report, outDir);

        Document document = parse(outDir.resolve(ReportWriter.junitFile));
        Element suite = (Element) document.getElementsByTagName("testsuite").item(0);
        assertEquals("1", suite.getAttribute("skipped"));
        assertEquals(1, document.getElementsByTagName("skipped").getLength());
    }

    @Test
    void textSummaryNamesTheVerdictAndTheFailure() {
        String summary = ReportWriter.summaryOf(failingReport());

        assertTrue(summary.contains("status: FAIL"), summary);
        assertTrue(summary.contains("scenario demo: FAIL"), summary);
        assertTrue(summary.contains("step 1 click:release: FAIL"), summary);
        assertTrue(summary.contains("screenshots/demo/01_error.png"), summary);
    }

    private static JsonObject json(Path outDir) throws IOException {
        return JsonParser.parseString(Files.readString(outDir.resolve(ReportWriter.jsonFile))).getAsJsonObject();
    }

    private static Document parse(Path file) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file.toFile());
    }

    private static RunReport emptyReport() {
        return new RunReport(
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
    }

    private static RunReport passingReport() {
        RunReport report = emptyReport();
        ScenarioReport scenario = report.addScenario(new ScenarioReport("demo", null, List.of("smoke")));
        StepReport hover = scenario.addStep(new StepReport(0, "click:hover", "click", "step", null));
        hover.addCheck(CheckResult.of("exists key=demo.button", true));
        hover.complete(Status.pass, 12L, 1);
        StepReport release = scenario.addStep(new StepReport(1, "click:release", "click", "step", "input"));
        release.addCapture(new CaptureRef("FULL", "screenshots/demo/01_release.png", null, false));
        release.complete(Status.pass, 30L, 1);
        scenario.complete(Status.pass, 100L, null);
        report.totals().countStep(Status.pass, 1, 0, 0);
        report.totals().countStep(Status.pass, 0, 0, 1);
        report.totals().countScenario(Status.pass);
        report.complete(Status.pass, "2026-01-01T00:00:02Z", 2_000L);
        return report;
    }

    private static RunReport failingReport() {
        RunReport report = emptyReport();
        ScenarioReport scenario = report.addScenario(new ScenarioReport("demo", null, List.of("smoke")));
        StepReport hover = scenario.addStep(new StepReport(0, "click:hover", "click", "step", null));
        hover.addCheck(CheckResult.of("exists key=demo.button", true));
        hover.complete(Status.pass, 12L, 1);
        StepReport release = scenario.addStep(new StepReport(1, "click:release", "click", "step", "input"));
        release.addCheck(new CheckResult("hovered key=demo.button", false, "expected true but was false"));
        release.addCapture(new CaptureRef("FULL", "screenshots/demo/01_error.png", null, true));
        release.complete(Status.fail, 30L, 2);
        scenario.complete(Status.fail, 100L, "step 1 click:release FAIL");
        report.totals().countStep(Status.pass, 1, 0, 0);
        report.totals().countStep(Status.fail, 1, 1, 1);
        report.totals().countScenario(Status.fail);
        report.complete(Status.fail, "2026-01-01T00:00:02Z", 2_000L);
        return report;
    }
}
