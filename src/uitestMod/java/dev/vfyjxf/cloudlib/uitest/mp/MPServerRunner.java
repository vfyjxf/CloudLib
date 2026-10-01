package dev.vfyjxf.cloudlib.uitest.mp;

import dev.vfyjxf.cloudlib.uitest.api.CheckResult;
import dev.vfyjxf.cloudlib.uitest.api.RunConfig;
import dev.vfyjxf.cloudlib.uitest.api.Status;
import dev.vfyjxf.cloudlib.uitest.engine.WorldRules;
import dev.vfyjxf.cloudlib.uitest.engine.report.Environment;
import dev.vfyjxf.cloudlib.uitest.engine.report.ReportWriter;
import dev.vfyjxf.cloudlib.uitest.engine.report.RunReport;
import dev.vfyjxf.cloudlib.uitest.engine.report.ScenarioReport;
import dev.vfyjxf.cloudlib.uitest.engine.report.StepReport;
import dev.vfyjxf.cloudlib.uitest.mp.MpMessages.Msg;
import net.minecraft.SharedConstants;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The dedicated server's half of a multi-process run.
 *
 * <p>It is driven from the tick loop, because that is where a dedicated server's world work has to
 * happen, and it walks the same segment list every client walks. What is different from a client is
 * that the server never waits on a barrier of its own: its own segments are simply run, and for
 * everybody else's it mirrors their announced status and yields. Probes are serviced at the top of
 * every tick, so a server parked in front of a client's segment still answers that client's sync.
 *
 * <p>Two rules are worth reading the code for:
 *
 * <ul>
 *   <li>a scenario that throws announces {@code ERROR} for the segment that threw and
 *       {@code ABORTED} for every owned segment it never reached, so the other processes' barriers
 *       fail at once instead of waiting out the scenario's whole budget;</li>
 *   <li>the server does <b>not</b> stop when its own scenarios are over. It drains: it keeps
 *       running until every client reported its run finished or died. Stopping at the end of the
 *       last segment would sever clients still in their own teardown, whose close-screen steps then
 *       fail on "trying to return to in-game GUI during disconnection".</li>
 * </ul>
 */
public final class MPServerRunner {

    /** How long the server waits for the hub to release the run. */
    public static final int beginBudgetMs = 420_000;

    /** How long a {@code serverWaitUntil} waits when the segment asked for no budget. */
    public static final int defaultWaitBudgetMs = 30_000;

    /** How long the server waits for the clients after its own scenarios are over. */
    public static final int drainBudgetMs = 60_000;

    private static final Logger log = LoggerFactory.getLogger("cloudlib-uitest");

    private static final Duration connectBudget = Duration.ofSeconds(60);

    private enum State {
        awaitBegin, run, draining, done
    }

    private final MpHubClient hub;

    private final RunReport report;

    private final Path outDir;

    private final Map<String, Object> scratch = new HashMap<>();

    private final Set<Integer> announced = new HashSet<>();

    private final long startedAt = System.currentTimeMillis();

    private List<MpScenarioPlan> plans = List.of();

    private State state = State.awaitBegin;

    private int scenarioIndex;

    private @Nullable MpScenarioPlan plan;

    private @Nullable ScenarioReport scenarioReport;

    private int cursor;

    private long scenarioStartedAt;

    private long waitStartedAt;

    private int waitingIndex = -1;

    private long drainingStartedAt;

    private Status runStatus = Status.pass;

    private MPServerRunner(MpHubClient hub, RunReport report, Path outDir) {
        this.hub = hub;
        this.report = report;
        this.outDir = outDir;
    }

    /** Connects to the hub on a background thread and prepares the server's own report. */
    public static MPServerRunner create(RunConfig.MultiProcess config) {
        RunReport report = new RunReport("mp_server_" + config.role(), "all", environment(), Instant.now().toString());
        return new MPServerRunner(
            MpHubClient.spawn(config.hubHost(), config.hubPort(), MpMessages.serverRole, connectBudget),
            report,
            config.outDir()
        );
    }

    /** The dedicated server is up: pin the world, then tell the hub where to find it. */
    public void onServerStarted(MinecraftServer server) {
        WorldRules.pin(server);
        hub.sendServerReady(server.getPort());
        log.info("cloudlib-mptest: the dedicated server is ready on port {}", server.getPort());
    }

    /** One server tick. */
    public void onTick(MinecraftServer server) {
        if (state == State.done) {
            return;
        }
        serviceProbes(server);
        switch (state) {
            case awaitBegin -> awaitBegin(server);
            case run -> runTick(server);
            case draining -> drain(server);
            case done -> {}
        }
    }

    // region state machine

    private void awaitBegin(MinecraftServer server) {
        if (hub.isBegun()) {
            plans = MpScenarioRegistry.plans(selection());
            state = State.run;
            log.info("cloudlib-mptest: the run began with {} scenario(s)", plans.size());
            return;
        }
        if (hub.isLost()) {
            fail(server, "the control hub connection was lost before the run began");
            return;
        }
        if (System.currentTimeMillis() - startedAt > beginBudgetMs) {
            fail(server, "the run never began within " + beginBudgetMs + " ms");
        }
    }

    private void runTick(MinecraftServer server) {
        MpScenarioPlan current = plan;
        if (current == null) {
            if (!beginNextScenario()) {
                return;
            }
            current = require(plan);
        }
        if (System.currentTimeMillis() - scenarioStartedAt > current.scenarioTimeoutMs()) {
            endScenario(
                server,
                "the scenario budget of " + current.scenarioTimeoutMs() + " ms was exhausted",
                Status.error
            );
            return;
        }
        if (cursor >= current.segments().size()) {
            endScenario(server, null, Status.pass);
            return;
        }
        MPSegment segment = current.segments().get(cursor);
        if (!segment.ownedByServer()) {
            mirrorForeignSegment(server, current, segment);
            return;
        }
        if (segment.kind() == MPSegment.Kind.server) {
            runServerSegment(server, current, segment);
        } else {
            waitForSegment(server, current, segment);
        }
    }

    private void drain(MinecraftServer server) {
        List<String> roles = hub.config() == null ? List.of() : hub.config().clientRoles();
        boolean waiting = false;
        for (String role : roles) {
            if (!hub.isRoleFinished(role)) {
                waiting = true;
                break;
            }
        }
        if (waiting && System.currentTimeMillis() - drainingStartedAt < drainBudgetMs) {
            return;
        }
        state = State.done;
        finish(server);
    }

    private boolean beginNextScenario() {
        if (scenarioIndex >= plans.size()) {
            finishing();
            return false;
        }
        MpScenarioPlan next = plans.get(scenarioIndex);
        plan = next;
        scenarioReport = report.addScenario(new ScenarioReport(next.name(), next.group(), next.tags()));
        cursor = 0;
        announced.clear();
        scratch.clear();
        waitingIndex = -1;
        scenarioStartedAt = System.currentTimeMillis();
        log.info("cloudlib-mptest: scenario '{}' begins on the server", next.name());
        return true;
    }

    private void finishing() {
        state = State.draining;
        drainingStartedAt = System.currentTimeMillis();
        hub.sendRunDone();
        log.info("cloudlib-mptest: the server finished its scenarios; draining until every client is done");
    }

    // endregion

    // region segments

    private void runServerSegment(MinecraftServer server, MpScenarioPlan current, MPSegment segment) {
        long started = System.currentTimeMillis();
        StepReport step = stepReport(segment);
        MpServerContext context = new MpServerContext(server, scratch);
        try {
            segment.serverBody().accept(context);
        } catch (Throwable thrown) {
            step.failed(thrown);
            copy(context, step);
            step.complete(Status.error, System.currentTimeMillis() - started, 1);
            report.totals().countStep(Status.error, context.checks().size(), failedChecks(context), 0);
            announce(current, segment, MpMessages.error);
            endScenario(
                server,
                "segment " + segment.index() + " '" + segment.description() + "' threw " + describe(thrown),
                Status.error
            );
            return;
        }
        copy(context, step);
        step.complete(Status.pass, System.currentTimeMillis() - started, 1);
        report.totals().countStep(Status.pass, context.checks().size(), failedChecks(context), 0);
        announce(current, segment, MpMessages.done);
        cursor++;
    }

    private void waitForSegment(MinecraftServer server, MpScenarioPlan current, MPSegment segment) {
        if (waitingIndex != segment.index()) {
            waitingIndex = segment.index();
            waitStartedAt = System.currentTimeMillis();
        }
        MpServerContext context = new MpServerContext(server, scratch);
        int budget = segment.timeoutMs() > 0 ? segment.timeoutMs() : defaultWaitBudgetMs;
        boolean satisfied;
        try {
            satisfied = segment.serverCondition().test(context);
        } catch (Throwable thrown) {
            failSegment(server, current, segment, budget, thrown);
            return;
        }
        if (!satisfied) {
            if (System.currentTimeMillis() - waitStartedAt > budget) {
                failSegment(server, current, segment, budget, null);
            }
            return;
        }
        StepReport step = stepReport(segment);
        copy(context, step);
        step.complete(Status.pass, System.currentTimeMillis() - waitStartedAt, 1);
        report.totals().countStep(Status.pass, context.checks().size(), failedChecks(context), 0);
        waitingIndex = -1;
        announce(current, segment, MpMessages.done);
        cursor++;
    }

    private void failSegment(
        MinecraftServer server,
        MpScenarioPlan current,
        MPSegment segment,
        int budget,
        @Nullable Throwable thrown
    ) {
        StepReport step = stepReport(segment);
        if (thrown != null) {
            step.failed(thrown);
        } else {
            step.failed(
                new IllegalStateException(
                    "the server waited longer than " + budget + " ms for " + segment.description()
                )
            );
            step.setWaitingFor(segment.description());
        }
        step.complete(Status.error, System.currentTimeMillis() - waitStartedAt, 1);
        report.totals().countStep(Status.error, 0, 0, 0);
        announce(current, segment, MpMessages.error);
        endScenario(
            server,
            "segment " + segment.index() + " '" + segment.description() + "' did not become true in " + budget + " ms",
            Status.error
        );
    }

    /** Mirrors one segment owned by somebody else, advancing the cursor once it has been reported. */
    private void mirrorForeignSegment(MinecraftServer server, MpScenarioPlan current, MPSegment segment) {
        for (String reporter : segment.reporters(current.clients())) {
            String status = hub.segmentStatus(current.name(), segment.index(), reporter);
            if (status == null) {
                if (hub.isRoleDead(reporter)) {
                    endScenario(
                        server,
                        "the '" + reporter + "' process died before finishing segment " + segment.index(),
                        Status.error
                    );
                }
                return;
            }
            if (!MpMessages.done.equals(status)) {
                endScenario(
                    server,
                    "segment " + segment.index() + " '" + segment.description() + "' ended " + status + " on '"
                            + reporter + "'",
                    Status.error
                );
                return;
            }
        }
        cursor++;
    }

    // endregion

    // region scenario bookkeeping

    /**
     * Closes the running scenario: announce what never happened, run the server teardowns, and tell
     * the hub.
     *
     * @param note the reason the scenario did not simply pass, or {@code null} when it did
     */
    private void endScenario(MinecraftServer server, @Nullable String note, Status status) {
        MpScenarioPlan current = plan;
        ScenarioReport scenario = scenarioReport;
        if (current == null || scenario == null) {
            return;
        }
        if (status != Status.pass) {
            for (MPSegment segment : current.segments()) {
                if (segment.ownedByServer() && !announced.contains(segment.index())) {
                    hub.sendSegmentDone(current.name(), segment.index(), MpMessages.serverRole, MpMessages.aborted);
                }
            }
        }
        for (MPSegment teardown : current.teardownSegments()) {
            runTeardown(server, teardown);
        }
        scenario.complete(status, System.currentTimeMillis() - scenarioStartedAt, note);
        report.totals().countScenario(status);
        runStatus = Status.worst(runStatus, status);
        hub.sendScenarioDone(current.name(), scenarioIndex, MpMessages.serverRole);
        log.info("cloudlib-mptest: scenario '{}' finished on the server as {}", current.name(), status.wire());
        plan = null;
        scenarioReport = null;
        scenarioIndex++;
    }

    private void runTeardown(MinecraftServer server, MPSegment teardown) {
        StepReport step = stepReport(teardown);
        long started = System.currentTimeMillis();
        MpServerContext context = new MpServerContext(server, scratch);
        try {
            teardown.serverBody().accept(context);
        } catch (Throwable thrown) {
            // best effort: a teardown that fails must not change the verdict the scenario already
            // reached, and must never leave the run without its own report
            step.failed(thrown);
            copy(context, step);
            step.complete(Status.error, System.currentTimeMillis() - started, 1);
            log.warn("cloudlib-mptest: a server teardown threw", thrown);
            return;
        }
        copy(context, step);
        step.complete(Status.pass, System.currentTimeMillis() - started, 1);
    }

    // endregion

    // region probes

    /** Answers every probe the server has been asked, at the top of a tick. */
    private void serviceProbes(MinecraftServer server) {
        Msg request;
        while ((request = hub.pollProbeRequest()) != null) {
            String probeId = request.probeId();
            if (probeId != null) {
                answerProbe(server, request, probeId);
            }
        }
    }

    private void answerProbe(MinecraftServer server, Msg request, String probeId) {
        String scenarioName = request.scenario();
        MpScenarioPlan target = scenarioNamed(scenarioName);
        if (target == null) {
            hub.sendProbeResponse(probeId, null, "no scenario named '" + scenarioName + "' in this run");
            return;
        }
        int index = request.index();
        if (index < 0 || index >= target.segments().size()) {
            hub.sendProbeResponse(probeId, null, "scenario '" + scenarioName + "' has no segment " + index);
            return;
        }
        MPSegment segment = target.segments().get(index);
        try {
            Object value = segment.serverGetter().apply(new MpServerContext(server, scratch));
            hub.sendProbeResponse(probeId, MpMessages.toJson(value), null);
        } catch (Throwable thrown) {
            hub.sendProbeResponse(probeId, null, describe(thrown));
        }
    }

    private @Nullable MpScenarioPlan scenarioNamed(@Nullable String name) {
        if (name == null) {
            return null;
        }
        for (MpScenarioPlan candidate : plans) {
            if (candidate.name().equals(name)) {
                return candidate;
            }
        }
        return null;
    }

    // endregion

    // region finishing

    private void fail(MinecraftServer server, String message) {
        log.error("cloudlib-mptest: {}", message);
        ScenarioReport scenario = report.addScenario(new ScenarioReport(MpMessages.serverRole, null, List.of()));
        scenario.complete(Status.error, 0L, message);
        report.totals().countScenario(Status.error);
        runStatus = Status.error;
        state = State.done;
        finish(server);
    }

    private void finish(MinecraftServer server) {
        report.complete(runStatus, Instant.now().toString(), System.currentTimeMillis() - startedAt);
        try {
            ReportWriter.write(report, outDir);
        } catch (IOException e) {
            log.error("cloudlib-mptest: the dedicated server could not write its report", e);
        }
        hub.close();
        server.halt(false);
    }

    // endregion

    // region helpers

    private String selection() {
        MpHubClient.Config config = hub.config();
        return config == null ? "" : config.selection();
    }

    private StepReport stepReport(MPSegment segment) {
        ScenarioReport scenario = require(scenarioReport);
        return scenario.addStep(
            new StepReport(
                segment.index(),
                segment.description(),
                segment.kind().name().toUpperCase(Locale.ROOT),
                "step",
                null
            )
        );
    }

    private void announce(MpScenarioPlan current, MPSegment segment, String status) {
        // "announced" means "this process reported this segment", whatever the outcome: recording
        // only the clean ones would make the abort sweep below re-announce a failing segment as
        // ABORTED, which reads as "never reached" when it actually ran and threw
        announced.add(segment.index());
        hub.sendSegmentDone(current.name(), segment.index(), MpMessages.serverRole, status);
    }

    private static void copy(MpServerContext context, StepReport step) {
        for (CheckResult check : context.checks()) {
            step.addCheck(check);
        }
        for (String line : context.log()) {
            step.addLog(line);
        }
    }

    private static int failedChecks(MpServerContext context) {
        int failed = 0;
        for (CheckResult check : context.checks()) {
            if (!check.passed()) {
                failed++;
            }
        }
        return failed;
    }

    private static String describe(Throwable thrown) {
        return thrown.getClass().getSimpleName() + ": " + thrown.getMessage();
    }

    private static <T> T require(@Nullable T value) {
        if (value == null) {
            throw new IllegalStateException("the server has no scenario in flight");
        }
        return value;
    }

    private static Environment environment() {
        List<String> mods = new ArrayList<>();
        for (IModInfo info : ModList.get().getMods()) {
            mods.add(info.getModId());
        }
        mods.sort(String::compareTo);
        String neoforge = ModList.get().getModContainerById("neoforge")
                .map(container -> container.getModInfo().getVersion().toString()).orElse("unknown");
        return new Environment(
            SharedConstants.getCurrentVersion().getName(),
            neoforge,
            System.getProperty("java.version", "unknown"),
            System.getProperty("os.name", "unknown") + " " + System.getProperty("os.version", ""),
            mods,
            0,
            0,
            0,
            0,
            0,
            "",
            false
        );
    }

    // endregion
}
