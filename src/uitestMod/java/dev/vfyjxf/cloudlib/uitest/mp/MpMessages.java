package dev.vfyjxf.cloudlib.uitest.mp;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * The control channel of the multi-process harness: one flat JSON object per line, and nothing else.
 *
 * <p>The protocol is deliberately free of every Minecraft type, because three very different
 * processes have to speak it: the orchestrator (a bare {@code java} process on a classpath holding
 * this project and gson), the dedicated server and each client. Everything here is read and written
 * through Gson, and every message is the same {@link Msg} class with unused fields left unset, so a
 * new field cannot break an older reader.
 *
 * <p>Two directions, both relayed verbatim by {@link Hub}:
 * <ul>
 *   <li><b>child to hub</b> — {@link #hello}, {@link #serverReady}, {@link #joined},
 *       {@link #segmentDone}, {@link #scenarioDone}, {@link #probeRequest}, {@link #probeResponse},
 *       {@link #runDone};</li>
 *   <li><b>hub to child</b> — {@link #config}, {@link #begin}, {@link #fatal}, {@link #shutdown}.</li>
 * </ul>
 *
 * <p>The hub derives exactly one message of its own ({@link #begin}) and otherwise relays; every
 * piece of segment semantics stays in the processes that defined the scenario. That is what keeps
 * the hub, and therefore this file, Minecraft-free.
 *
 * <p>Barrier identity is the {@code (scenario, segment, role)} triple, rendered by
 * {@link #statusKey} because a process's mirror of the other processes' progress is a map keyed by
 * it.
 */
public final class MpMessages {

    /** The role name the dedicated server always answers to. */
    public static final String serverRole = "server";

    /** Child to hub: this process is connected, and this is who it is. */
    public static final String hello = "hello";

    /** Child to hub: the dedicated server is listening on {@code port}. */
    public static final String serverReady = "serverReady";

    /** Child to hub: a client is in the world. */
    public static final String joined = "joined";

    /** Child to hub: one {@code (scenario, segment, role)} finished with {@code status}. */
    public static final String segmentDone = "segmentDone";

    /** Child to hub: one scenario finished in this process. */
    public static final String scenarioDone = "scenarioDone";

    /** Child to hub: asks {@code role} to answer a probe about one segment. */
    public static final String probeRequest = "probeRequest";

    /** Child to hub: the answer to a probe request, either {@code valueJson} or {@code error}. */
    public static final String probeResponse = "probeResponse";

    /** Child to hub: this process finished the whole selection. */
    public static final String runDone = "runDone";

    /** Hub to child: the run's content, so no child has to derive it. */
    public static final String config = "config";

    /** Hub to child: the server is ready and every client is in the world, so the segments may run. */
    public static final String begin = "begin";

    /** Hub to child: {@code role} died, so every barrier waiting on it must fail. */
    public static final String fatal = "fatal";

    /** Hub to child: the orchestrator is going away, so stop now. */
    public static final String shutdown = "shutdown";

    /**
     * A segment finished. The segment statuses are a different vocabulary from
     * {@link dev.vfyjxf.cloudlib.uitest.api.Status}: a segment is either done, thrown, or never
     * reached, and a soft check failure does not gate the other processes.
     */
    public static final String done = "DONE";

    /** A segment threw, or a step failed hard enough to abort the scenario. */
    public static final String error = "ERROR";

    /** A segment was never reached because an earlier one in the same scenario failed. */
    public static final String aborted = "ABORTED";

    private static final Gson gson = new Gson();

    private MpMessages() {}

    /**
     * The mirror key for one segment's outcome: {@code scenario#segment#role}.
     *
     * <p>The scenario name is part of the key because a process that skips a scenario sits in the
     * next scenario's first barrier while the others are still on the earlier one — without the name
     * the two would collide.
     */
    public static String statusKey(String scenario, int segment, String role) {
        return scenario + '#' + segment + '#' + role;
    }

    /** One message as one line, without its newline. */
    public static String json(Msg msg) {
        return gson.toJson(msg);
    }

    /**
     * Canonical Gson JSON for a value that crosses the control channel as a probe answer.
     *
     * <p>The clients compare their own readings with the server's answer as <em>strings</em> of this
     * form, which is why both sides have to render a value the same way and why the two processes
     * share this one Gson instance rather than each building their own.
     */
    public static String toJson(@Nullable Object value) {
        return gson.toJson(value);
    }

    /** Reads a probe answer back with the type the caller asked for. */
    public static <T> @Nullable T fromJson(@Nullable String json, Class<T> type) {
        return json == null ? null : gson.fromJson(json, type);
    }

    /** Reads one line back. */
    public static Msg parse(String line) {
        Msg msg = gson.fromJson(line, Msg.class);
        if (msg == null) {
            throw new JsonSyntaxException("an empty control message");
        }
        return msg;
    }

    /**
     * One control message. Every field is optional: which ones are set is decided by the factory
     * that built it, and a reader only looks at the fields its own message type defines.
     */
    public static final class Msg {

        private @Nullable String type;

        private @Nullable String role;

        private long pid;

        private int port;

        private @Nullable String selection;

        private @Nullable List<String> clientRoles;

        private @Nullable String scenario;

        private int index;

        private @Nullable String status;

        private @Nullable String probeId;

        private @Nullable String valueJson;

        private @Nullable String error;

        Msg() {}

        /** Child to hub: who this connection is. */
        public static Msg hello(String role, long pid) {
            Msg msg = new Msg();
            msg.type = hello;
            msg.role = role;
            msg.pid = pid;
            return msg;
        }

        /** Child to hub: the dedicated server's game port. */
        public static Msg serverReady(int port) {
            Msg msg = new Msg();
            msg.type = serverReady;
            msg.port = port;
            return msg;
        }

        /** Child to hub: this client is in the world. */
        public static Msg joined(String role) {
            Msg msg = new Msg();
            msg.type = joined;
            msg.role = role;
            return msg;
        }

        /** Child to hub: this process finished the given segment. */
        public static Msg segmentDone(String scenario, int index, String role, String status) {
            Msg msg = new Msg();
            msg.type = segmentDone;
            msg.scenario = scenario;
            msg.index = index;
            msg.role = role;
            msg.status = status;
            return msg;
        }

        /** Child to hub: this process finished the given scenario. */
        public static Msg scenarioDone(String scenario, int index, String role) {
            Msg msg = new Msg();
            msg.type = scenarioDone;
            msg.scenario = scenario;
            msg.index = index;
            msg.role = role;
            return msg;
        }

        /** Child to hub: ask {@code role} to answer a probe. */
        public static Msg probeRequest(String probeId, String role, String scenario, int index) {
            Msg msg = new Msg();
            msg.type = probeRequest;
            msg.probeId = probeId;
            msg.role = role;
            msg.scenario = scenario;
            msg.index = index;
            return msg;
        }

        /** Child to hub: the answer to a probe, either a value or the reason it failed. */
        public static Msg probeResponse(String probeId, @Nullable String valueJson, @Nullable String error) {
            Msg msg = new Msg();
            msg.type = probeResponse;
            msg.probeId = probeId;
            msg.valueJson = valueJson;
            msg.error = error;
            return msg;
        }

        /** Child to hub: this process has finished the whole selection. */
        public static Msg runDone(String role) {
            Msg msg = new Msg();
            msg.type = runDone;
            msg.role = role;
            return msg;
        }

        /** Hub to child: the run's content. */
        public static Msg config(String selection, List<String> clientRoles, int gamePort) {
            Msg msg = new Msg();
            msg.type = config;
            msg.selection = selection;
            msg.clientRoles = List.copyOf(clientRoles);
            msg.port = gamePort;
            return msg;
        }

        /** Hub to child: run the segments now. */
        public static Msg begin() {
            Msg msg = new Msg();
            msg.type = begin;
            return msg;
        }

        /** Hub to child: this role is gone. */
        public static Msg fatal(String role) {
            Msg msg = new Msg();
            msg.type = fatal;
            msg.role = role;
            return msg;
        }

        /** Hub to child: stop. */
        public static Msg shutdown() {
            Msg msg = new Msg();
            msg.type = shutdown;
            return msg;
        }

        /** The message type, or the empty string for a line that carried none. */
        public String type() {
            return type == null ? "" : type;
        }

        /** The role this message is about, when it has one. */
        public @Nullable String role() {
            return role;
        }

        /** The sending process's pid, on a {@code hello}. */
        public long pid() {
            return pid;
        }

        /** The game port, on {@code serverReady} and {@code config}. */
        public int port() {
            return port;
        }

        /** The selection, on {@code config}. */
        public @Nullable String selection() {
            return selection;
        }

        /** The client roles the run has, on {@code config}. */
        public List<String> clientRoles() {
            List<String> roles = clientRoles;
            return roles == null ? List.of() : List.copyOf(roles);
        }

        /** The scenario a segment belongs to. */
        public @Nullable String scenario() {
            return scenario;
        }

        /** The segment's index inside its scenario. */
        public int index() {
            return index;
        }

        /** The segment's outcome, one of {@link #done}, {@link #error}, {@link #aborted}. */
        public @Nullable String status() {
            return status;
        }

        /** The probe's identity, {@code <asking role>#<counter>}. */
        public @Nullable String probeId() {
            return probeId;
        }

        /** A probe's answer, as canonical Gson JSON. */
        public @Nullable String valueJson() {
            return valueJson;
        }

        /** Why a probe could not be answered. */
        public @Nullable String error() {
            return error;
        }

        /** Whether this message carries a probe failure rather than a value. */
        public boolean hasError() {
            return error != null;
        }

        @Override
        public String toString() {
            return json(this);
        }
    }
}
