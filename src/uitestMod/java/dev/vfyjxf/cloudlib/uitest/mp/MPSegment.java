package dev.vfyjxf.cloudlib.uitest.mp;

import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * One step of a multi-process scenario, and the unit of lockstep: a segment is owned by exactly one
 * kind of process, and every other process parks on a barrier keyed by
 * {@code (scenario, segment index, reporter role)} until the owner announced it.
 *
 * <p>Because {@code define} runs in every process, a segment has to hold payloads that only its
 * owner can run — and, crucially, that the other processes can hold <em>without ever evaluating</em>.
 * The client block is a {@link Consumer} of the solo {@link ScenarioBuilder}: on the dedicated
 * server it is stored, never invoked, and never even inspected, which is what keeps a scenario class
 * free to reference client-only types inside its lambda bodies. Only the erased signature of the
 * lambda has to be loadable on both dists.
 *
 * <p>Which process runs what, and therefore who a barrier waits for:
 *
 * <table border="1">
 *   <caption>segment kinds</caption>
 *   <tr><th>kind</th><th>run by</th><th>reported by</th></tr>
 *   <tr><td>{@link Kind#server}</td><td>the dedicated server, once</td><td>the server</td></tr>
 *   <tr><td>{@link Kind#serverWait}</td><td>the dedicated server, re-checked every tick</td>
 *       <td>the server</td></tr>
 *   <tr><td>{@link Kind#client}</td><td>the one named client</td><td>that client</td></tr>
 *   <tr><td>{@link Kind#allClients}</td><td>every client</td><td>every client</td></tr>
 *   <tr><td>{@link Kind#sync}</td><td>{@code role}, or every client when there is none</td>
 *       <td>the runner(s)</td></tr>
 *   <tr><td>{@link Kind#fetch}</td><td>same as {@code sync}</td><td>same as {@code sync}</td></tr>
 * </table>
 */
public final class MPSegment {

    /** What kind of work a segment is, which decides who runs it and who reports it. */
    public enum Kind {
        /** Runs once on the dedicated server. */
        server,
        /** Runs on the dedicated server and is re-evaluated every tick until it holds. */
        serverWait,
        /** Runs on one named client. */
        client,
        /** Runs on every client that takes part in the scenario. */
        allClients,
        /** Asks the server for a value and compares it with the client's own. */
        sync,
        /** Asks the server for a value and stores it in the client's scratch state. */
        fetch
    }

    private final int index;

    private final Kind kind;

    private final String description;

    private final @Nullable String role;

    private final @Nullable Consumer<MpServerContext> serverBody;

    private final @Nullable Predicate<MpServerContext> serverCondition;

    private final @Nullable Consumer<ScenarioBuilder> clientBlock;

    private final @Nullable Function<MpServerContext, Object> serverGetter;

    private final @Nullable Supplier<Object> clientGetter;

    private final @Nullable String stateKey;

    private final @Nullable Class<?> valueType;

    private final int timeoutMs;

    @SuppressWarnings("PMD.ExcessiveParameterList") // a segment is the one place every payload meets
    MPSegment(
        int index,
        Kind kind,
        String description,
        @Nullable String role,
        @Nullable Consumer<MpServerContext> serverBody,
        @Nullable Predicate<MpServerContext> serverCondition,
        @Nullable Consumer<ScenarioBuilder> clientBlock,
        @Nullable Function<MpServerContext, Object> serverGetter,
        @Nullable Supplier<Object> clientGetter,
        @Nullable String stateKey,
        @Nullable Class<?> valueType,
        int timeoutMs
    ) {
        this.index = index;
        this.kind = kind;
        this.description = description;
        this.role = role;
        this.serverBody = serverBody;
        this.serverCondition = serverCondition;
        this.clientBlock = clientBlock;
        this.serverGetter = serverGetter;
        this.clientGetter = clientGetter;
        this.stateKey = stateKey;
        this.valueType = valueType;
        this.timeoutMs = timeoutMs;
    }

    /** Position inside its scenario's segment list, and half of a barrier's identity. */
    public int index() {
        return index;
    }

    /** What kind of work this segment is. */
    public Kind kind() {
        return kind;
    }

    /** What the segment claims to do, for the report. */
    public String description() {
        return description;
    }

    /** The client role this segment is limited to, or {@code null} when it is not. */
    public @Nullable String role() {
        return role;
    }

    /** The wait budget for this segment, or {@code 0} for the scenario's default. */
    int timeoutMs() {
        return timeoutMs;
    }

    Consumer<MpServerContext> serverBody() {
        return require(serverBody, "a server body");
    }

    Predicate<MpServerContext> serverCondition() {
        return require(serverCondition, "a server condition");
    }

    Consumer<ScenarioBuilder> clientBlock() {
        return require(clientBlock, "a client block");
    }

    Function<MpServerContext, Object> serverGetter() {
        return require(serverGetter, "a server getter");
    }

    Supplier<Object> clientGetter() {
        return require(clientGetter, "a client getter");
    }

    String stateKey() {
        return require(stateKey, "a state key");
    }

    Class<?> valueType() {
        return require(valueType, "a value type");
    }

    /** Whether the dedicated server runs and reports this segment. */
    public boolean ownedByServer() {
        return kind == Kind.server || kind == Kind.serverWait;
    }

    /**
     * Whether the given client role runs and reports this segment.
     *
     * <p>A client that does not own a segment still walks it — as a barrier — so this is what
     * decides between "do the work" and "wait for whoever does".
     */
    public boolean ownedByClient(String clientRole) {
        return switch (kind) {
            case server, serverWait -> false;
            case client -> clientRole.equals(role);
            case allClients -> true;
            case sync, fetch -> role == null || clientRole.equals(role);
        };
    }

    /**
     * The roles a barrier on this segment waits for.
     *
     * @param scenarioClients the client roles the scenario declared
     */
    public Set<String> reporters(List<String> scenarioClients) {
        return switch (kind) {
            case server, serverWait -> Set.of(MpMessages.serverRole);
            case client -> Set.of(require(role, "an owning role"));
            case allClients -> new LinkedHashSet<>(scenarioClients);
            case sync, fetch ->
                role == null ? new LinkedHashSet<>(scenarioClients) : Set.of(require(role, "an owning role"));
        };
    }

    @Override
    public String toString() {
        return kind + "(" + index + ") " + description;
    }

    private static <T> T require(@Nullable T value, String what) {
        if (value == null) {
            throw new IllegalStateException("this segment kind has no " + what);
        }
        return value;
    }
}
