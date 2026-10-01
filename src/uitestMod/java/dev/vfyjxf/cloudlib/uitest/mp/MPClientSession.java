package dev.vfyjxf.cloudlib.uitest.mp;

import dev.vfyjxf.cloudlib.uitest.api.RunConfig;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import dev.vfyjxf.cloudlib.uitest.api.StepBody;
import dev.vfyjxf.cloudlib.uitest.api.StepKind;
import dev.vfyjxf.cloudlib.uitest.api.TestContext;
import dev.vfyjxf.cloudlib.uitest.mp.MpMessages.Msg;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * One client's half of a multi-process run: the control channel, the compiled scenario list, and the
 * expansion of a scenario's segments into the solo step list the engine already knows how to run.
 *
 * <p>The expansion is the whole trick of the lockstep. A segment this client owns becomes its real
 * steps, then an <em>announce</em> step, then — only when more than one process reports it — a
 * barrier. A segment it does not own becomes one barrier step. Every process therefore walks the
 * same segment order, and the only thing that ever waits is a barrier polling the hub's mirror of
 * the other processes' progress; nothing blocks on a socket.
 *
 * <p>The two cross-process primitives are two-frame round trips, because a step body may not block:
 * frame one asks the server, later frames read the answer. {@code sync} compares the answer with the
 * client's own reading as canonical Gson JSON and keeps asking until they agree, which makes it a
 * convergence check; {@code fetch} stores the answer in the client's scratch state for a later step
 * to assert whatever it likes about it.
 *
 * <p>Barriers use the scenario's budget, not a step's: a barrier legitimately spans another
 * process's whole segment.
 */
public final class MPClientSession implements AutoCloseable {

    /** How long a sync or fetch may keep asking before the step gives up, in milliseconds. */
    public static final int defaultSyncTimeoutMs = 30_000;

    private static final Duration connectBudget = Duration.ofSeconds(60);

    private final String role;

    private final MpHubClient hub;

    private final List<MpScenarioPlan> plans = new ArrayList<>();

    private final Set<Integer> announced = new HashSet<>();

    private @Nullable MpScenarioPlan running;

    private int connectAttempts;

    private MPClientSession(String role, MpHubClient hub) {
        this.role = role;
        this.hub = hub;
    }

    /** Connects to the hub on a background thread; the connection shows up through the mirror. */
    public static MPClientSession spawn(RunConfig.MultiProcess config) {
        return new MPClientSession(
            config.role(),
            MpHubClient.spawn(config.hubHost(), config.hubPort(), config.role(), connectBudget)
        );
    }

    /** The control channel. */
    public MpHubClient hub() {
        return hub;
    }

    /** The role this client answers to. */
    public String role() {
        return role;
    }

    /** The selection the hub broadcast, or the empty string before its configuration arrived. */
    public String selection() {
        MpHubClient.Config config = hub.config();
        return config == null ? "" : config.selection();
    }

    /**
     * Compiles the selection into plans, once.
     *
     * <p>Compiling is {@code configure} plus {@code define}, and it has to happen before the first
     * barrier: a plan the client could not build would leave it walking a different segment list
     * from everybody else.
     */
    public List<MpScenarioPlan> selectPlans() {
        if (plans.isEmpty()) {
            plans.addAll(MpScenarioRegistry.plans(selection()));
        }
        return List.copyOf(plans);
    }

    /** Whether this client takes part in the scenario at all. */
    public boolean participates(MpScenarioPlan plan) {
        return plan.clients().contains(role);
    }

    /** How many times this client has started a connect to the dedicated server. */
    public int connectAttempts() {
        return connectAttempts;
    }

    /** Records that a connect attempt is being made. */
    public void noteConnectAttempt() {
        connectAttempts++;
    }

    /** Remembers which scenario is running, so an abort can name the segments it never announced. */
    public void enter(MpScenarioPlan plan) {
        running = plan;
        announced.clear();
    }

    /** Announces one owned segment as done, and mirrors it locally. */
    public void announce(MpScenarioPlan plan, int index) {
        announced.add(index);
        hub.sendSegmentDone(plan.name(), index, role, MpMessages.done);
    }

    /**
     * Announces {@code ABORTED} for every owned segment this process never announced.
     *
     * <p>Without it a process that threw would leave everybody else's barriers waiting out the
     * scenario's whole budget before failing with a timeout, instead of being told at once that the
     * segment will never arrive.
     */
    public void abortUnannounced() {
        MpScenarioPlan plan = running;
        if (plan == null) {
            return;
        }
        for (MPSegment segment : plan.segments()) {
            if (segment.ownedByClient(role) && !announced.contains(segment.index())) {
                hub.sendSegmentDone(plan.name(), segment.index(), role, MpMessages.aborted);
            }
        }
        announced.clear();
        running = null;
    }

    /** Tells the hub this process finished one scenario. */
    public void scenarioDone(MpScenarioPlan plan, int index) {
        hub.sendScenarioDone(plan.name(), index, role);
    }

    /** Tells the hub this process finished the whole selection. */
    public void runDone() {
        hub.sendRunDone();
    }

    /**
     * Expands one scenario's segments into the client's step list.
     *
     * <p>Declared on the solo {@link ScenarioBuilder} on purpose: an MP client's own work is the
     * solo DSL, and only the segments around it are new. The one difference is that a multi-process
     * client has no integrated server, so the server-flavoured helpers throw.
     */
    public void expand(MpScenarioPlan plan, ScenarioBuilder builder) {
        List<String> clients = plan.clients();
        int scenarioBudget = plan.scenarioTimeoutMs();
        for (MPSegment segment : plan.segments()) {
            Set<String> reporters = segment.reporters(clients);
            if (segment.ownedByClient(role)) {
                expandOwned(plan, segment, builder);
                int index = segment.index();
                builder.step(StepKind.announce, "announce segment " + index, context -> announce(plan, index));
                if (reporters.size() > 1) {
                    barrier(plan, segment, reporters, builder, scenarioBudget);
                }
            } else {
                barrier(plan, segment, reporters, builder, scenarioBudget);
            }
        }
        for (MPSegment teardown : plan.teardownSegments()) {
            if (teardown.ownedByClient(role)) {
                builder.teardown(() -> teardown.clientBlock().accept(builder));
            }
        }
    }

    /** Releases the control channel. The run is over by the time anyone calls this. */
    @Override
    public void close() {
        hub.close();
    }

    // region expansion

    private void expandOwned(MpScenarioPlan plan, MPSegment segment, ScenarioBuilder builder) {
        switch (segment.kind()) {
            case client,
                    allClients ->
                builder.group(
                    "segment " + segment.index() + ": " + segment.description(),
                    () -> segment.clientBlock().accept(builder)
                );
            case sync -> {
                int budget = syncBudget(segment, plan.scenarioTimeoutMs());
                builder.timeoutMs(budget);
                builder.step(StepKind.sync, "sync '" + segment.description() + "'", syncBody(plan, segment));
                builder.timeoutMs(0);
            }
            case fetch -> {
                int budget = syncBudget(segment, plan.scenarioTimeoutMs());
                builder.timeoutMs(budget);
                builder.step(StepKind.fetch, "fetch '" + segment.description() + "'", fetchBody(plan, segment));
                builder.timeoutMs(0);
            }
            default -> throw new IllegalStateException(
                "a client cannot own the " + segment.kind() + " segment " + segment.index()
            );
        }
    }

    private void barrier(
        MpScenarioPlan plan,
        MPSegment segment,
        Set<String> reporters,
        ScenarioBuilder builder,
        int scenarioBudget
    ) {
        int index = segment.index();
        String description = segment.description();
        builder.timeoutMs(scenarioBudget);
        builder.step(StepKind.barrier, "barrier: segment " + index + " '" + description + "'", context -> {
            for (String reporter : reporters) {
                String status = hub.segmentStatus(plan.name(), index, reporter);
                if (status == null) {
                    if (hub.isRoleDead(reporter)) {
                        throw new IllegalStateException(
                            "the '" + reporter + "' process died before finishing segment " + index + " '" + description
                                    + "'"
                        );
                    }
                    context.repeat("segment " + index + " on '" + reporter + "'");
                    return;
                }
                if (!MpMessages.done.equals(status)) {
                    throw new IllegalStateException(
                        "segment " + index + " '" + description + "' ended " + status + " on '" + reporter
                                + "' - aborting this scenario here too"
                    );
                }
            }
        });
        builder.timeoutMs(0);
    }

    private StepBody syncBody(MpScenarioPlan plan, MPSegment segment) {
        String key = pendingKey(plan, segment);
        String description = segment.description();
        return context -> {
            String clientJson = clientJson(segment, description);
            String pending = pendingProbe(context, key);
            if (pending == null) {
                context.state().put(key, hub.sendProbeRequest(MpMessages.serverRole, plan.name(), segment.index()));
                context.repeat("asking the server about '" + description + "'");
                return;
            }
            Msg response = awaitResponse(context, key, pending, description);
            if (response == null) {
                return;
            }
            if (response.hasError()) {
                throw new IllegalStateException(
                    "the server-side getter of sync '" + description + "' failed: " + response.error()
                );
            }
            if (!Objects.equals(response.valueJson(), clientJson)) {
                context.log("server=" + response.valueJson() + ", client=" + clientJson);
                context.repeat("waiting for sync '" + description + "' to converge");
                return;
            }
            context.log("sync '" + description + "' converged on " + clientJson);
        };
    }

    private StepBody fetchBody(MpScenarioPlan plan, MPSegment segment) {
        String key = pendingKey(plan, segment);
        String description = segment.description();
        return context -> {
            String pending = pendingProbe(context, key);
            if (pending == null) {
                context.state().put(key, hub.sendProbeRequest(MpMessages.serverRole, plan.name(), segment.index()));
                context.repeat("asking the server for '" + description + "'");
                return;
            }
            Msg response = awaitResponse(context, key, pending, description);
            if (response == null) {
                return;
            }
            if (response.hasError()) {
                throw new IllegalStateException(
                    "the server-side getter of fetch '" + description + "' failed: " + response.error()
                );
            }
            context.state().put(segment.stateKey(), MpMessages.fromJson(response.valueJson(), segment.valueType()));
            context.log("fetched '" + description + "' from the server: " + response.valueJson());
        };
    }

    /**
     * The pending probe id, or {@code null} when this frame has to ask.
     *
     * <p>The id is dropped as soon as an answer is read, so a retry starts from a clean slate and
     * every comparison is against the server's state as it is now rather than as it was.
     */
    private @Nullable String pendingProbe(TestContext context, String key) {
        Object pending = context.state().get(key);
        return pending instanceof String id ? id : null;
    }

    /**
     * Waits for one probe's answer.
     *
     * @return the answer, or {@code null} when the step has to run again and the caller must return
     */
    private @Nullable Msg awaitResponse(TestContext context, String key, String pending, String description) {
        Msg response = hub.probeResponse(pending);
        if (response != null) {
            hub.removeProbeResponse(pending);
            context.state().remove(key);
            return response;
        }
        if (hub.isRoleDead(MpMessages.serverRole)) {
            throw new IllegalStateException("the dedicated server died before answering '" + description + "'");
        }
        context.repeat("waiting for the server's answer to '" + description + "'");
        return null;
    }

    private String clientJson(MPSegment segment, String description) {
        try {
            return MpMessages.toJson(segment.clientGetter().get());
        } catch (RuntimeException e) {
            throw new IllegalStateException("the client-side getter of sync '" + description + "' failed", e);
        }
    }

    private static int syncBudget(MPSegment segment, int scenarioBudget) {
        return segment.timeoutMs() > 0 ? segment.timeoutMs() : Math.min(defaultSyncTimeoutMs, scenarioBudget);
    }

    private static String pendingKey(MpScenarioPlan plan, MPSegment segment) {
        return "mp.pending." + plan.name() + '#' + segment.index();
    }

    // endregion
}
