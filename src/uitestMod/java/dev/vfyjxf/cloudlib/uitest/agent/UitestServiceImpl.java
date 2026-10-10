package dev.vfyjxf.cloudlib.uitest.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.vfyjxf.cloudlib.uitest.api.RunConfig;
import dev.vfyjxf.cloudlib.uitest.engine.UITestBootstrap;
import dev.vfyjxf.cloudlib.uitest.engine.UITestRunner;
import dev.vfyjxf.cloudlib.uitest.engine.report.ReportWriter;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The uitest bridge: {@code POST /uitest/run} starts a selection the way the in-game
 * {@code /cloudlib uitest run} command does, and {@code GET /uitest/report} reads back what the run
 * left on disk.
 *
 * <p><b>{@link #run} does not wait for the run.</b> {@link UITestRunner#runInteractive(String)}
 * (UITestRunner.java:233-247) selects the scenarios, installs the runner into the frame pump and
 * returns its own message; the rendered frames carry the run from there and nothing blocks. So this
 * method returns as soon as the selection was accepted, and a caller that wants an outcome polls
 * {@link #report()}. Waiting for the whole run here would park the client thread for its entire
 * duration, which the frame-driven design forbids.
 *
 * <p>A run needs a loaded world: the harness drives scenarios against the world the player is
 * already in and never creates one (see {@code interactivePrologue}, UITestRunner.java:255-279), so
 * without a world this answers {@link AgentErrors#notRunning} instead of letting the client fail
 * halfway into a run.
 *
 * <p><b>Report location.</b> {@code report.json} is read from the directory {@link RunConfig}
 * resolves: an in-game run — the only kind {@link #run} starts — writes into
 * {@link RunConfig#interactive(String)}'s own directory ({@code build/cloudlib-uitest}, relative to
 * the client process's working directory), while a batch run that pinned
 * {@code -Dcloudlib.uitest.out} keeps that instead. The response always carries the resolved
 * absolute path, so a caller never has to reproduce the resolution itself.
 */
public final class UitestServiceImpl implements UitestService {

    /** The term the harness uses for "every scenario"; where a report lands does not depend on it. */
    private static final String allScenarios = "all";

    private static final Logger log = LoggerFactory.getLogger("cloudlib-agent");

    @Override
    public AgentResult run(String selection) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.level == null) {
            return AgentResult.error(
                AgentErrors.notRunning,
                "no world is loaded: the harness runs scenarios against the world you are in, so join one first"
            );
        }
        UITestRunner before = UITestBootstrap.runner();
        String message;
        try {
            message = UITestRunner.runInteractive(selection);
        } catch (RuntimeException e) {
            // a malformed selection (a bad regex, say) is the caller's, not an internal failure
            String detail = e.getMessage() == null ? e.toString() : e.getMessage();
            log.warn("uitest selection '{}' was refused before it started: {}", selection, detail);
            return AgentResult.error(AgentErrors.badRequest, detail);
        }
        // runInteractive installs a runner only once it accepted the selection: every refusal — a
        // live run, no match, no world — returns before that, so a replaced runner is the acceptance
        boolean started = UITestBootstrap.runner() != before;
        JsonObject data = new JsonObject();
        data.addProperty("started", started);
        data.addProperty("message", message);
        data.addProperty("reportHint", "GET /uitest/report");
        return AgentResult.ok(data);
    }

    @Override
    public AgentResult report() {
        return summarizeReport(reportFile());
    }

    /** The report the harness writes, and the one {@link #report()} reads back. */
    static Path reportFile() {
        return reportDir().resolve(ReportWriter.jsonFile).toAbsolutePath().normalize();
    }

    /**
     * The output directory the harness resolves for this process: {@code -Dcloudlib.uitest.out} when
     * a batch run pinned one, the in-game run's own directory otherwise.
     */
    private static Path reportDir() {
        String pinned = System.getProperty(RunConfig.prefix + "out");
        if (pinned != null && !pinned.isBlank()) {
            return Path.of(pinned.trim());
        }
        return RunConfig.interactive(allScenarios).outDir();
    }

    /**
     * Reduces a report to what a caller wants to know: the verdict, the counters, one row per
     * scenario and where the file sits. The counters and scenario rows keep the report's own member
     * names, so a reader can line them up with {@code report.json} itself.
     *
     * @param reportFile the report to read; a file that is not there is not a failure, it is the
     *     answer {@code exists:false} with a pointer to the run entry points
     */
    static AgentResult summarizeReport(Path reportFile) {
        Path path = reportFile.toAbsolutePath().normalize();
        if (!Files.isRegularFile(path)) {
            JsonObject missing = new JsonObject();
            missing.addProperty("exists", false);
            missing.addProperty("path", path.toString());
            missing.addProperty(
                "hint",
                "no report yet - start a run with POST /uitest/run {\"selection\":\"all\"} or /cloudlib uitest run all"
            );
            return AgentResult.ok(missing);
        }
        JsonObject report;
        try {
            report = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException | JsonParseException | IllegalStateException e) {
            return AgentResult.error(AgentErrors.internal, "report " + path + " is not readable: " + e);
        }
        JsonObject data = new JsonObject();
        data.addProperty("exists", true);
        data.addProperty("path", path.toString());
        data.addProperty("runId", stringMember(report, "runId"));
        data.addProperty("selection", stringMember(report, "selection"));
        data.addProperty("status", stringMember(report, "status"));
        data.addProperty("startedAt", stringMember(report, "startedAt"));
        data.addProperty("finishedAt", stringMember(report, "finishedAt"));
        data.addProperty("durationMs", longMember(report, "durationMs"));
        data.add("totals", objectMember(report, "totals"));
        JsonArray scenarios = new JsonArray();
        for (JsonElement element : arrayMember(report, "scenarios")) {
            if (!element.isJsonObject()) continue;
            JsonObject scenario = element.getAsJsonObject();
            JsonObject row = new JsonObject();
            row.addProperty("name", stringMember(scenario, "name"));
            row.addProperty("status", stringMember(scenario, "status"));
            row.addProperty("durationMs", longMember(scenario, "durationMs"));
            scenarios.add(row);
        }
        data.add("scenarios", scenarios);
        return AgentResult.ok(data);
    }

    private static String stringMember(JsonObject parent, String member) {
        JsonElement value = parent.get(member);
        return value == null || value.isJsonNull() ? "" : value.getAsString();
    }

    private static long longMember(JsonObject parent, String member) {
        JsonElement value = parent.get(member);
        return value == null || !value.isJsonPrimitive() ? 0L : value.getAsLong();
    }

    private static JsonObject objectMember(JsonObject parent, String member) {
        JsonElement value = parent.get(member);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }

    private static JsonArray arrayMember(JsonObject parent, String member) {
        JsonElement value = parent.get(member);
        return value != null && value.isJsonArray() ? value.getAsJsonArray() : new JsonArray();
    }
}
