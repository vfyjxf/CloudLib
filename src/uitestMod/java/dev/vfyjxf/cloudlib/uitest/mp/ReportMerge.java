package dev.vfyjxf.cloudlib.uitest.mp;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.vfyjxf.cloudlib.uitest.api.CheckResult;
import dev.vfyjxf.cloudlib.uitest.api.Status;
import dev.vfyjxf.cloudlib.uitest.engine.report.Environment;
import dev.vfyjxf.cloudlib.uitest.engine.report.RunReport;
import dev.vfyjxf.cloudlib.uitest.engine.report.ScenarioReport;
import dev.vfyjxf.cloudlib.uitest.engine.report.StepReport;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns the per-process reports into the one report a run is judged by.
 *
 * <p>Each process writes its own {@code report.json}, because that is what its own run produced;
 * this class reads them back, in role order ({@code server} first, then the clients), and merges
 * them the way the run actually happened:
 * <ul>
 *   <li>a part that is missing or unreadable is a <b>failure</b>, not a skip: the role gets a
 *       synthetic error scenario saying it left no readable report, so a crashed process can never
 *       hide behind the other processes' green scenarios;</li>
 *   <li>scenarios are the union of all parts in first-seen order, so the merged report reads in
 *       the order the selection defined rather than in role order;</li>
 *   <li>a scenario's outcome is the worst its parts reported, its duration the longest, and its
 *       message the first one a part gave — with one exception: a process that did not take part
 *       reports {@code SKIPPED}, and a skip never decides an outcome that another process actually
 *       ran;</li>
 *   <li>steps are concatenated in role order, each carrying the role that produced it, so
 *       {@code report.txt} says which process failed which step;</li>
 *   <li>a run that hit the orchestrator's deadline is at least {@code HUNG}, whatever the parts
 *       claimed;</li>
 *   <li>a selection that matched nothing anywhere becomes a synthetic error scenario named after
 *       the selection, because a typo must not read as a pass.</li>
 * </ul>
 *
 * <p>Nothing here touches Minecraft or slf4j: the orchestrator writes these artifacts from a bare
 * JVM whose classpath holds this project and gson only.
 */
public final class ReportMerge {

    /** The merged, machine-readable report. */
    public static final String jsonFile = "report.json";

    /** The same report as text, with the owning role on every step. */
    public static final String textFile = "report.txt";

    /**
     * One process's contribution.
     *
     * @param role the role name, which is also the directory the orchestrator asked it to write to
     * @param file that role's own {@code report.json}
     */
    public record Part(String role, Path file) {}

    private static final Gson gson = new GsonBuilder().setPrettyPrinting().serializeNulls().create();

    private ReportMerge() {}

    /**
     * Merges the parts.
     *
     * @param selection the selection the run was started with, for the empty-selection guard
     * @param parts     the parts in role order
     * @param timedOut  whether the orchestrator's deadline expired
     */
    public static RunReport merge(String selection, List<Part> parts, boolean timedOut) {
        Map<String, MergedScenario> union = new LinkedHashMap<>();
        @Nullable
        Environment environment = null;
        long durationMs = 0L;
        for (Part part : parts) {
            RunReport report = read(part);
            if (report == null) {
                synthetic(
                    union,
                    part.role(),
                    part.role() + " left no readable report - it crashed or never got that far"
                );
                continue;
            }
            if (environment == null) {
                environment = report.environment();
            }
            durationMs = Math.max(durationMs, report.durationMs());
            for (ScenarioReport scenario : report.scenarios()) {
                union.computeIfAbsent(scenario.name(), MergedScenario::new).absorb(scenario);
            }
        }
        if (union.isEmpty()) {
            synthetic(
                union,
                selection,
                "no process reported a scenario for '" + selection + "' - the selection matches nothing"
            );
        }

        RunReport merged = new RunReport(
            "mp_" + ProcessHandle.current().pid(),
            selection,
            environment == null ? emptyEnvironment() : environment,
            Instant.now().toString()
        );
        Status runStatus = Status.pass;
        for (MergedScenario scenario : union.values()) {
            ScenarioReport report = merged
                    .addScenario(new ScenarioReport(scenario.name, scenario.group, scenario.tags));
            Status status = scenario.status();
            report.complete(status, scenario.durationMs, scenario.note());
            for (StepReport step : scenario.steps) {
                report.addStep(step);
                merged.totals().countStep(
                    Status.fromWire(step.status()),
                    step.checks().size(),
                    failedChecks(step),
                    step.captures().size()
                );
            }
            merged.totals().countScenario(status);
            runStatus = Status.worst(runStatus, status);
        }
        if (timedOut) {
            runStatus = Status.worst(runStatus, Status.hung);
        }
        merged.complete(runStatus, Instant.now().toString(), durationMs);
        return merged;
    }

    /** Writes the merged report as {@code report.json} and {@code report.txt}, atomically. */
    public static void write(RunReport merged, Path outDir) throws IOException {
        Files.createDirectories(outDir);
        writeAtomically(outDir.resolve(jsonFile), gson.toJson(merged));
        writeAtomically(outDir.resolve(textFile), textOf(merged));
    }

    /**
     * The merged report as text.
     *
     * <p>Role-aware on purpose: the per-scenario roll-up says what failed, and only the step lines
     * say <em>which process</em> was holding the failure.
     */
    public static String textOf(RunReport merged) {
        StringBuilder text = new StringBuilder(1024);
        text.append("status: ").append(merged.status()).append("   run: ").append(merged.runId())
                .append("   duration: ").append(merged.durationMs()).append(" ms\n");
        text.append("selection: ").append(merged.selection()).append('\n');
        text.append("totals: scenarios=").append(merged.totals().passed()).append('/')
                .append(merged.totals().scenarios()).append(" passed, failed=").append(merged.totals().failed())
                .append(", errored=").append(merged.totals().errored()).append(", skipped=")
                .append(merged.totals().skipped()).append(", steps=").append(merged.totals().steps())
                .append(", checks=").append(merged.totals().checks() - merged.totals().checksFailed()).append('/')
                .append(merged.totals().checks()).append(", captures=").append(merged.totals().captures()).append('\n');
        for (ScenarioReport scenario : merged.scenarios()) {
            text.append("scenario ").append(scenario.name()).append(": ").append(scenario.status()).append(" (")
                    .append(scenario.durationMs()).append(" ms)");
            if (scenario.message() != null) {
                text.append("  ").append(scenario.message());
            }
            text.append('\n');
            appendSteps(text, scenario);
        }
        return text.toString();
    }

    private static void appendSteps(StringBuilder text, ScenarioReport scenario) {
        for (StepReport step : scenario.steps()) {
            boolean interesting = !"PASS".equals(step.status());
            text.append("  step ").append(step.role()).append(' ').append(step.index()).append(' ').append(step.name())
                    .append(": ").append(step.status()).append(" (").append(step.durationMs()).append(" ms)");
            if (step.attempts() > 1) {
                text.append(" attempts=").append(step.attempts());
            }
            if (step.waitingFor() != null) {
                text.append(" waitingFor=").append(step.waitingFor());
            }
            text.append('\n');
            for (CheckResult check : step.checks()) {
                if (check.passed() && !interesting) {
                    continue;
                }
                text.append("    check ").append(check.label()).append(": ").append(check.passed() ? "ok" : "FAILED");
                if (check.detail() != null) {
                    text.append(" (").append(check.detail()).append(')');
                }
                text.append('\n');
            }
            if (step.error() != null) {
                text.append("    error ").append(step.error().type()).append(": ").append(step.error().message())
                        .append('\n');
            }
            for (var capture : step.captures()) {
                text.append("    capture ").append(capture.path());
                if (capture.suspect()) {
                    text.append("  SUSPECT flat colour");
                }
                text.append('\n');
            }
            for (String line : step.log()) {
                text.append("    log ").append(line).append('\n');
            }
        }
    }

    private static int failedChecks(StepReport step) {
        int failed = 0;
        for (CheckResult check : step.checks()) {
            if (!check.passed()) {
                failed++;
            }
        }
        return failed;
    }

    private static void synthetic(Map<String, MergedScenario> union, String name, String note) {
        union.computeIfAbsent(name, MergedScenario::new).markError(note);
    }

    /**
     * Reads one part.
     *
     * <p>Each step is stamped with the role that produced it before the model is built. A part
     * describes one process's own work, so the step's own role can only be one of the harness's
     * internal labels ({@code step}, {@code teardown}, …) — never the process — and the merge is
     * exactly the place that knows which process the file belonged to. Stamping is therefore
     * unconditional: the merged report says {@code clientA}, which is what makes a failure readable
     * when the same scenario ran in three processes.
     */
    private static @Nullable RunReport read(Part part) {
        Path file = part.file();
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            JsonObject tree = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            stampRoles(tree, part.role());
            return gson.fromJson(tree, RunReport.class);
        } catch (IOException | JsonParseException | IllegalStateException e) {
            return null;
        }
    }

    private static void stampRoles(JsonObject tree, String role) {
        JsonElement scenariosElement = tree.get("scenarios");
        if (!(scenariosElement instanceof JsonArray scenarios)) {
            return;
        }
        for (JsonElement scenarioElement : scenarios) {
            JsonElement stepsElement = scenarioElement.getAsJsonObject().get("steps");
            if (!(stepsElement instanceof JsonArray steps)) {
                continue;
            }
            for (JsonElement stepElement : steps) {
                stepElement.getAsJsonObject().addProperty("role", role);
            }
        }
    }

    private static Environment emptyEnvironment() {
        return new Environment("", "", "", "", List.of(), 0, 0, 0, 0, 0, "", false);
    }

    private static void writeAtomically(Path target, String content) throws IOException {
        Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(temporary, content, StandardCharsets.UTF_8);
        try {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** One scenario as all the parts together describe it. */
    private static final class MergedScenario {

        private final String name;

        private @Nullable String group;

        private List<String> tags = List.of();

        private Status status = Status.pass;

        private boolean ran;

        private long durationMs;

        private @Nullable String message;

        private final List<StepReport> steps = new ArrayList<>();

        MergedScenario(String name) {
            this.name = name;
        }

        void absorb(ScenarioReport scenario) {
            if (group == null) {
                group = scenario.group();
            }
            if (tags.isEmpty()) {
                tags = scenario.tags();
            }
            Status partStatus = Status.fromWire(scenario.status());
            if (partStatus != Status.skipped || !scenario.steps().isEmpty()) {
                ran = true;
                status = Status.worst(status, partStatus);
            }
            durationMs = Math.max(durationMs, scenario.durationMs());
            if (message == null) {
                message = scenario.message();
            }
            steps.addAll(scenario.steps());
        }

        /** A whole role that never produced a report. */
        void markError(String note) {
            ran = true;
            status = Status.worst(status, Status.error);
            if (message == null) {
                message = note;
            }
        }

        Status status() {
            return ran ? status : Status.skipped;
        }

        @Nullable
        String note() {
            if (message != null) {
                return message;
            }
            if (!status().failed()) {
                return null;
            }
            for (StepReport step : steps) {
                if (step.error() != null) {
                    return step.name() + ": " + step.error().message();
                }
                if (step.waitingFor() != null) {
                    return step.name() + " was waiting for " + step.waitingFor();
                }
                if (!"PASS".equals(step.status())) {
                    return step.name() + " ended " + step.status();
                }
            }
            return null;
        }
    }
}
