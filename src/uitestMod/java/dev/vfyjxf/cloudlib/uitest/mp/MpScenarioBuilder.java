package dev.vfyjxf.cloudlib.uitest.mp;

import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Declares one multi-process scenario's segments, in the order every process walks them.
 *
 * <p>{@code define} is called in the dedicated server too, and the builder is the boundary the
 * dist-safety rule is written on:
 *
 * <ul>
 *   <li><b>Fine</b> — a lambda whose <em>erased</em> signature names only JDK types, with the
 *       client-only work inside its body: {@code client("A", b -> b.check(..., () ->
 *       Minecraft.getInstance().level != null))}. The body is linked when the owning client expands
 *       the segment, which the dedicated server never does.</li>
 *   <li><b>Not fine</b> — a lambda whose erased signature itself names a client-only type, such as a
 *       parameter typed as the client's own context, or a class literal evaluated while
 *       {@code define} runs. Move the work into a step body, or into a client block.</li>
 * </ul>
 *
 * <p>{@code MpScenarioDistLoadingTest} runs every registered scenario on the game-test server, which
 * is where a mistake here fails loudly instead of breaking {@code runMpTest} in a way nobody can
 * read.
 *
 * <p>Steps declared inside a {@link #client} or {@link #allClients} block are the solo DSL
 * unchanged — the same {@link ScenarioBuilder} a {@code @ClientScenario} gets — with one exception:
 * a multi-process client has no integrated server, so the server-flavoured helpers
 * ({@code setBlock}, {@code waitUntilServer}, …) throw rather than silently doing nothing.
 */
public final class MpScenarioBuilder {

    private final MpScenarioOptions options;

    private final List<MPSegment> segments = new ArrayList<>();

    private final List<MPSegment> teardownSegments = new ArrayList<>();

    MpScenarioBuilder(MpScenarioOptions options) {
        this.options = options;
    }

    // region server side

    /** Runs once on the dedicated server. */
    public MpScenarioBuilder server(String description, Consumer<MpServerContext> body) {
        add(segment(MPSegment.Kind.server, description, null).serverBody(body));
        return this;
    }

    /** Runs on the dedicated server and is re-checked every tick until the condition holds. */
    public MpScenarioBuilder serverWaitUntil(String description, Predicate<MpServerContext> condition) {
        return serverWaitUntil(description, 0, condition);
    }

    /** Runs on the dedicated server until the condition holds, or the budget runs out. */
    public MpScenarioBuilder serverWaitUntil(String description, int timeoutMs, Predicate<MpServerContext> condition) {
        add(segment(MPSegment.Kind.serverWait, description, null).serverCondition(condition).timeoutMs(timeoutMs));
        return this;
    }

    // endregion

    // region client side

    /** Runs on one named client. */
    public MpScenarioBuilder client(String role, Consumer<ScenarioBuilder> block) {
        requireClient(role);
        add(segment(MPSegment.Kind.client, "on " + role, role).clientBlock(block));
        return this;
    }

    /** Runs on one named client, under a description of its own. */
    public MpScenarioBuilder client(String role, String description, Consumer<ScenarioBuilder> block) {
        requireClient(role);
        add(segment(MPSegment.Kind.client, description, role).clientBlock(block));
        return this;
    }

    /** Runs on every client the scenario declared. */
    public MpScenarioBuilder allClients(String description, Consumer<ScenarioBuilder> block) {
        add(segment(MPSegment.Kind.allClients, description, null).clientBlock(block));
        return this;
    }

    // endregion

    // region cross-process reads

    /**
     * Compares the server's view of something with one client's.
     *
     * <p>The client asks the server over the control channel and compares canonical Gson JSON, so
     * this is right for what has a canonical form — block states, counts, names, positions — and
     * wrong for a live float, which is what {@link #fetch} is for. The comparison retries until the
     * two agree or the segment's budget runs out, which is what makes it a <em>convergence</em>
     * check rather than a race.
     */
    public MpScenarioBuilder sync(
        String description,
        String role,
        Function<MpServerContext, Object> serverGetter,
        Supplier<Object> clientGetter
    ) {
        requireClient(role);
        add(segment(MPSegment.Kind.sync, description, role).serverGetter(serverGetter).clientGetter(clientGetter));
        return this;
    }

    /** Compares the server's view of something with every client's. */
    public MpScenarioBuilder syncAll(
        String description,
        Function<MpServerContext, Object> serverGetter,
        Supplier<Object> clientGetter
    ) {
        add(segment(MPSegment.Kind.sync, description, null).serverGetter(serverGetter).clientGetter(clientGetter));
        return this;
    }

    /**
     * Stores the server's answer in the client's scratch state instead of comparing it.
     *
     * <p>The stored value is what a later step reads by {@code stateKey}, so this segment's position
     * in the scenario is meaningful: the reading is taken when it runs. A fetch of something that
     * never arrives leaves the key absent, which a later step sees as "the fetch never ran".
     *
     * @param stateKey  the key a later client step reads the value under
     * @param valueType what to decode the answer as; use {@code Double.class} for anything numeric,
     *                  because Gson decodes a bare JSON number as a double
     */
    public MpScenarioBuilder fetch(
        String stateKey,
        String description,
        Class<?> valueType,
        Function<MpServerContext, Object> serverGetter
    ) {
        return fetchOn(null, stateKey, description, valueType, serverGetter);
    }

    /** Fetches on one named client rather than on all of them. */
    public MpScenarioBuilder fetchOn(
        @Nullable String role,
        String stateKey,
        String description,
        Class<?> valueType,
        Function<MpServerContext, Object> serverGetter
    ) {
        if (role != null) {
            requireClient(role);
        }
        add(
            segment(MPSegment.Kind.fetch, description, role).serverGetter(serverGetter).stateKey(stateKey)
                    .valueType(valueType)
        );
        return this;
    }

    // endregion

    // region teardown

    /** Server cleanup that runs after the scenario's segments, aborted or not. */
    public MpScenarioBuilder teardownServer(String description, Consumer<MpServerContext> body) {
        teardownSegments.add(
            segment(MPSegment.Kind.server, "teardown: " + description, null).serverBody(body).build(segments.size())
        );
        return this;
    }

    /** Cleanup on one named client that runs after the scenario's segments, aborted or not. */
    public MpScenarioBuilder teardownClient(String role, Consumer<ScenarioBuilder> block) {
        requireClient(role);
        return teardownClient0(role, block);
    }

    /** Cleanup on every client that runs after the scenario's segments, aborted or not. */
    public MpScenarioBuilder teardownAllClients(Consumer<ScenarioBuilder> block) {
        return teardownClient0(null, block);
    }

    private MpScenarioBuilder teardownClient0(@Nullable String role, Consumer<ScenarioBuilder> block) {
        teardownSegments.add(
            segment(role == null ? MPSegment.Kind.allClients : MPSegment.Kind.client, "teardown", role)
                    .clientBlock(block).build(segments.size())
        );
        return this;
    }

    // endregion

    List<MPSegment> segments() {
        return List.copyOf(segments);
    }

    List<MPSegment> teardownSegments() {
        return List.copyOf(teardownSegments);
    }

    private SegmentDraft segment(MPSegment.Kind kind, String description, @Nullable String role) {
        return new SegmentDraft(kind, description, role);
    }

    private void add(SegmentDraft draft) {
        segments.add(draft.build(segments.size()));
    }

    /**
     * Rejects a segment naming a role the scenario never declared.
     *
     * <p>It has to fail here rather than at run time: a segment nobody owns would leave every other
     * process parked on its barrier until the scenario's budget ran out, which reads as a timeout
     * instead of as the typo it is.
     */
    private void requireClient(String role) {
        if (!options.clients().contains(role)) {
            throw new IllegalArgumentException(
                "role '" + role + "' is not one of the declared clients " + options.clients()
            );
        }
    }

    /** One segment under construction; the segment index is fixed when it is added to a list. */
    private final class SegmentDraft {

        private final MPSegment.Kind kind;

        private final String description;

        private final @Nullable String role;

        private @Nullable Consumer<MpServerContext> serverBody;

        private @Nullable Predicate<MpServerContext> serverCondition;

        private @Nullable Consumer<ScenarioBuilder> clientBlock;

        private @Nullable Function<MpServerContext, Object> serverGetter;

        private @Nullable Supplier<Object> clientGetter;

        private @Nullable String stateKey;

        private @Nullable Class<?> valueType;

        private int timeoutMs;

        SegmentDraft(MPSegment.Kind kind, String description, @Nullable String role) {
            this.kind = kind;
            this.description = description;
            this.role = role;
        }

        SegmentDraft serverBody(Consumer<MpServerContext> body) {
            this.serverBody = body;
            return this;
        }

        SegmentDraft serverCondition(Predicate<MpServerContext> condition) {
            this.serverCondition = condition;
            return this;
        }

        SegmentDraft clientBlock(Consumer<ScenarioBuilder> block) {
            this.clientBlock = block;
            return this;
        }

        SegmentDraft serverGetter(Function<MpServerContext, Object> getter) {
            this.serverGetter = getter;
            return this;
        }

        SegmentDraft clientGetter(Supplier<Object> getter) {
            this.clientGetter = getter;
            return this;
        }

        SegmentDraft stateKey(String key) {
            this.stateKey = key;
            return this;
        }

        SegmentDraft valueType(Class<?> type) {
            this.valueType = type;
            return this;
        }

        SegmentDraft timeoutMs(int millis) {
            this.timeoutMs = millis;
            return this;
        }

        MPSegment build(int index) {
            return new MPSegment(
                index,
                kind,
                description,
                role,
                serverBody,
                serverCondition,
                clientBlock,
                serverGetter,
                clientGetter,
                stateKey,
                valueType,
                timeoutMs
            );
        }
    }
}
