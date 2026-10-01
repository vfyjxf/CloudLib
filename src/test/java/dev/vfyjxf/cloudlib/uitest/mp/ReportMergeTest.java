package dev.vfyjxf.cloudlib.uitest.mp;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vfyjxf.cloudlib.uitest.api.Status;
import dev.vfyjxf.cloudlib.uitest.engine.report.Environment;
import dev.vfyjxf.cloudlib.uitest.engine.report.ReportWriter;
import dev.vfyjxf.cloudlib.uitest.engine.report.RunReport;
import dev.vfyjxf.cloudlib.uitest.engine.report.ScenarioReport;
import dev.vfyjxf.cloudlib.uitest.engine.report.StepReport;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The merged report is the only thing a multi-process run is judged by, and the failure it most
 * needs to catch is the quiet one: a process that died and therefore reported nothing at all.
 */
class ReportMergeTest {

    @Test
    void aRoleThatLeftNoReportBecomesASyntheticError(@TempDir Path dir) throws IOException {
        Path clientA = writePart(dir, "clientA", part(120L, scenario("demo", Status.pass, 100L)));

        RunReport merged = ReportMerge.merge(
            "all",
            List.of(
                new ReportMerge.Part("server", dir.resolve("server").resolve(ReportMerge.jsonFile)),
                new ReportMerge.Part("clientA", clientA)
            ),
            false
        );

        assertEquals("ERROR", merged.status());
        List<ScenarioReport> scenarios = merged.scenarios();
        assertEquals(2, scenarios.size());
        assertEquals("server", scenarios.get(0).name());
        assertEquals("ERROR", scenarios.get(0).status());
        @Nullable
        String missing = scenarios.get(0).message();
        if (missing == null) {
            throw new AssertionError("a role with no report must say so");
        }
        assertTrue(missing.contains("left no readable report"), missing);
        assertEquals("demo", scenarios.get(1).name());
        assertEquals("PASS", scenarios.get(1).status());
    }

    @Test
    void anUnreadablePartIsTreatedAsNoReportAtAll(@TempDir Path dir) throws IOException {
        Path clientA = writePart(dir, "clientA", part(120L, scenario("demo", Status.pass, 100L)));
        Files.writeString(clientA, "{ this is not a report", StandardCharsets.UTF_8);

        RunReport merged = ReportMerge.merge("all", List.of(new ReportMerge.Part("clientA", clientA)), false);

        assertEquals("ERROR", merged.status());
        assertEquals("clientA", merged.scenarios().get(0).name());
    }

    @Test
    void aTimedOutRunIsAtLeastHungEvenWhenEveryPartPassed(@TempDir Path dir) throws IOException {
        Path clientA = writePart(dir, "clientA", part(120L, scenario("demo", Status.pass, 100L)));
        List<ReportMerge.Part> parts = List.of(new ReportMerge.Part("clientA", clientA));

        assertEquals("PASS", ReportMerge.merge("all", parts, false).status());
        assertEquals("HUNG", ReportMerge.merge("all", parts, true).status());
    }

    @Test
    void scenariosAreUnionedInFirstSeenOrder(@TempDir Path dir) throws IOException {
        Path server = writePart(
            dir,
            "server",
            part(200L, scenario("a", Status.pass, 100L), scenario("b", Status.pass, 100L))
        );
        Path clientA = writePart(
            dir,
            "clientA",
            part(200L, scenario("b", Status.pass, 100L), scenario("c", Status.pass, 100L))
        );
        Path clientB = writePart(dir, "clientB", part(200L, scenario("a", Status.pass, 100L)));

        RunReport merged = ReportMerge.merge(
            "all",
            List.of(
                new ReportMerge.Part("server", server),
                new ReportMerge.Part("clientA", clientA),
                new ReportMerge.Part("clientB", clientB)
            ),
            false
        );

        assertEquals(List.of("a", "b", "c"), names(merged));
        assertEquals("PASS", merged.status());
    }

    @Test
    void aScenarioIsAsWorstAsItsPartsAndAsLongAsItsSlowest(@TempDir Path dir) throws IOException {
        ScenarioReport failed = scenario("demo", Status.fail, 250L);
        step(failed, 1, "click:release", "", Status.fail, new IllegalStateException("the block was never placed"));
        Path server = writePart(dir, "server", part(400L, scenario("demo", Status.pass, 100L)));
        Path clientA = writePart(dir, "clientA", part(400L, failed));

        RunReport merged = ReportMerge.merge(
            "all",
            List.of(new ReportMerge.Part("server", server), new ReportMerge.Part("clientA", clientA)),
            false
        );

        ScenarioReport scenario = merged.scenarios().get(0);
        assertEquals("FAIL", merged.status());
        assertEquals("FAIL", scenario.status());
        assertEquals(250L, scenario.durationMs());
        assertEquals(400L, merged.durationMs());
        assertEquals("click:release: the block was never placed", scenario.message());
    }

    @Test
    void aPartThatDidNotTakePartCannotDecideAScenarioAnotherPartRan(@TempDir Path dir) throws IOException {
        Path server = writePart(dir, "server", part(200L, scenario("demo", Status.pass, 100L)));
        Path clientA = writePart(dir, "clientA", part(50L, scenario("demo", Status.skipped, 0L)));

        RunReport merged = ReportMerge.merge(
            "all",
            List.of(new ReportMerge.Part("server", server), new ReportMerge.Part("clientA", clientA)),
            false
        );

        assertEquals("PASS", merged.status());
        assertEquals("PASS", merged.scenarios().get(0).status());
    }

    @Test
    void stepsAreConcatenatedInRoleOrderWithTheOwningRoleFilledIn(@TempDir Path dir) throws IOException {
        ScenarioReport serverScenario = scenario("demo", Status.pass, 200L);
        step(serverScenario, 0, "set the block", "server", Status.pass, null);
        ScenarioReport clientScenario = scenario("demo", Status.pass, 200L);
        step(clientScenario, 0, "see the block", "", Status.pass, null);
        step(clientScenario, 1, "close the screen", "", Status.pass, null);
        Path server = writePart(dir, "server", part(300L, serverScenario));
        Path clientA = writePart(dir, "clientA", part(300L, clientScenario));

        RunReport merged = ReportMerge.merge(
            "all",
            List.of(new ReportMerge.Part("server", server), new ReportMerge.Part("clientA", clientA)),
            false
        );

        List<String> roles = new ArrayList<>();
        for (StepReport step : merged.scenarios().get(0).steps()) {
            roles.add(step.role());
        }
        assertEquals(List.of("server", "clientA", "clientA"), roles);
        assertEquals(3, merged.totals().steps());
        assertNull(merged.scenarios().get(0).message(), "a clean scenario has nothing to explain");

        String text = ReportMerge.textOf(merged);
        assertTrue(text.contains("step server 0 set the block: PASS"), text);
        assertTrue(text.contains("step clientA 1 close the screen: PASS"), text);
    }

    @Test
    void aStepRoleIsAlwaysTheProcessThePartCameFrom(@TempDir Path dir) throws IOException {
        // the engine labels its own steps step/teardown/... for the per-role report; in the merged
        // one the role has to name the process, or three processes' steps read alike
        ScenarioReport clientScenario = scenario("demo", Status.pass, 100L);
        step(clientScenario, 0, "set the block", "step", Status.pass, null);
        step(clientScenario, 1, "put it back", "teardown", Status.pass, null);
        Path clientA = writePart(dir, "clientA", part(300L, clientScenario));

        RunReport merged = ReportMerge.merge("all", List.of(new ReportMerge.Part("clientA", clientA)), false);

        List<String> roles = new ArrayList<>();
        for (StepReport step : merged.scenarios().get(0).steps()) {
            roles.add(step.role());
        }
        assertEquals(List.of("clientA", "clientA"), roles);
    }

    @Test
    void aSelectionThatMatchedNothingIsAnErrorNamedAfterTheSelection() {
        RunReport merged = ReportMerge.merge("mp_ghost", List.of(), false);

        assertEquals("ERROR", merged.status());
        assertTrue(merged.failed());
        assertEquals(1, merged.scenarios().size());
        assertEquals("mp_ghost", merged.scenarios().get(0).name());
        assertEquals("ERROR", merged.scenarios().get(0).status());
    }

    @Test
    void writesTheMergedJsonAndTextAndTakesItsEnvironmentFromTheFirstPart(@TempDir Path dir) throws IOException {
        Path server = writePart(dir, "server", part(200L, scenario("demo", Status.pass, 100L)));
        Path out = dir.resolve("merged");

        ReportMerge.write(ReportMerge.merge("all", List.of(new ReportMerge.Part("server", server)), false), out);

        JsonObject json = JsonParser.parseString(Files.readString(out.resolve(ReportMerge.jsonFile))).getAsJsonObject();
        assertEquals("PASS", json.get("status").getAsString());
        assertEquals("21.1.219", json.get("environment").getAsJsonObject().get("neoforge").getAsString());
        assertEquals("demo", json.get("scenarios").getAsJsonArray().get(0).getAsJsonObject().get("name").getAsString());

        String text = Files.readString(out.resolve(ReportMerge.textFile));
        assertTrue(text.contains("status: PASS"), text);
        assertTrue(text.contains("scenario demo: PASS"), text);
        try (Stream<Path> files = Files.list(out)) {
            assertTrue(
                files.noneMatch(path -> path.getFileName().toString().endsWith(".tmp")),
                "the merged artifacts are written atomically"
            );
        }
    }

    private static List<String> names(RunReport report) {
        List<String> names = new ArrayList<>();
        for (ScenarioReport scenario : report.scenarios()) {
            names.add(scenario.name());
        }
        return names;
    }

    private static RunReport part(long durationMs, ScenarioReport... scenarios) {
        RunReport report = new RunReport("part", "all", environment(), "2026-09-30T00:00:00Z");
        for (ScenarioReport scenario : scenarios) {
            report.addScenario(scenario);
            report.totals().countScenario(Status.fromWire(scenario.status()));
            for (StepReport step : scenario.steps()) {
                report.totals().countStep(Status.fromWire(step.status()), step.checks().size(), 0, 0);
            }
        }
        report.complete(Status.pass, "2026-09-30T00:00:03Z", durationMs);
        return report;
    }

    private static ScenarioReport scenario(String name, Status status, long durationMs) {
        ScenarioReport scenario = new ScenarioReport(name, null, List.of());
        scenario.complete(status, durationMs, null);
        return scenario;
    }

    private static void step(
        ScenarioReport scenario,
        int index,
        String name,
        String role,
        Status status,
        @Nullable RuntimeException failure
    ) {
        StepReport step = scenario.addStep(new StepReport(index, name, "STEP", role, null));
        if (failure == null) {
            step.complete(status, 5L, 1);
        } else {
            step.failed(failure);
        }
    }

    private static Path writePart(Path dir, String role, RunReport report) throws IOException {
        Path target = dir.resolve(role).resolve(ReportMerge.jsonFile);
        Path parent = target.getParent();
        if (parent == null) {
            throw new IllegalStateException("no directory for " + target);
        }
        ReportWriter.write(report, parent);
        return target;
    }

    private static Environment environment() {
        return new Environment(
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
        );
    }
}
