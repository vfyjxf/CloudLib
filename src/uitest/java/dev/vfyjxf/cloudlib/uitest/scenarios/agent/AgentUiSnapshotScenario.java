package dev.vfyjxf.cloudlib.uitest.scenarios.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.ui.widget.ButtonWidget;
import dev.vfyjxf.cloudlib.ui.widget.ColumnWidget;
import dev.vfyjxf.cloudlib.ui.widget.LabelWidget;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServerState;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServers;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The UI-snapshot surface end to end: a tree captured, a second one captured after the client
 * thread changes the screen, and a diff that says which widget moved and how.
 *
 * <p><b>Why the requests are not made from a step.</b> {@code POST /ui/snapshot} reads the live
 * scene, so the transport hops it onto the Minecraft client thread and waits there; a client-thread
 * step that blocked on such a request would deadlock. The capture therefore runs on a worker and
 * the client thread only opens the screen, mutates it and reads the captured replies from
 * {@code waitUntil} polls, which is what lets the queued hops run. The two other routes the
 * scenario calls — the listing and the diff — are answered on the handler thread straight from the
 * store, so they need no such arrangement and are the reason {@code /ui/diff} stays callable while
 * an agent has the client thread parked.
 *
 * <p><b>What it pins.</b> Snapshot A is captured under a named scope and B after the mutation, both
 * auto-named, and the diff between them must name the rule the endpoint exists for: the label's
 * {@code text} field changed from {@code before} to {@code after}, and the widget the client thread
 * added is a route the first tree never had. Around that: an unknown snapshot name is
 * {@code NOT_FOUND} on both the diff and the remove, re-capturing under an existing name replaces it
 * rather than adding a second entry, a second scope sees an empty list and cannot diff or delete the
 * first scope's snapshots, a wrong token reads as {@code NOT_FOUND}, and closing the owning scope
 * takes its snapshots with it.
 *
 * <p><b>Why the diff is asserted through route suffixes.</b> The screen's scene is the harness's
 * own — a root group plus an overlay group — so the absolute route of a widget is a detail of the
 * {@code BasicScreen} tree rather than of the snapshot contract. A suffix check reads the same
 * widget without pinning a prefix the screen base owns.
 *
 * <p><b>Why the scene index is looked up, not assumed.</b> The whole group runs in one shared
 * client, so a scene an earlier scenario left behind is still live and takes an index of its own;
 * the scenario therefore asks {@code /scenes} for the slot whose {@code screenClass} is this
 * screen before it captures anything.
 */
@ClientScenario(
    name = "cloudlib.agentUiSnapshot",
    group = "agenttools",
    tags = {"agenttools"},
    requiresWorld = false,
    hideGui = true,
    timeoutMs = 60_000,
    scenarioTimeoutMs = 180_000
)
public final class AgentUiSnapshotScenario {

    /** The label whose text moves between the two captures. */
    private static final String labelKey = "snapLabel";

    /** The widget the client thread adds between the two captures. */
    private static final String addedKey = "snapAdded";

    /** What the label says in snapshot A. */
    private static final String textBefore = "before";

    /** What the label says in snapshot B. */
    private static final String textAfter = "after";

    /**
     * How the tree publishes a text property: the inspection collector wraps a {@code String} in
     * quotes, so the value the diff reports is {@code "before"} rather than {@code before}. The
     * assertion spells the wire form out instead of normalising it away, because the quoting is
     * part of what the endpoint returns.
     */
    private static String quoted(String text) {
        return "\"" + text + "\"";
    }

    /** The screen class whose scene the captures are taken from; the live index is resolved per run. */
    private static final String sceneScreenClass = SnapshotScreen.class.getName();

    /** How long the worker waits for the client thread to release the mutation gate. */
    private static final long gateDeadlineMs = 20_000L;

    public void define(ScenarioBuilder build) {
        SnapshotProbe probe = new SnapshotProbe();
        build.guiScale(2).log("agentUiSnapshot: capture two trees, diff them, isolate them by scope, reap them")
                .action("start the agent server on an OS-chosen port", context -> probe.startServer())
                .check(
                    "the agent server is running",
                    AgentServers::isRunning,
                    () -> "running=" + AgentServers.isRunning()
                ).check("the server published a bound port", () -> probe.port > 0, () -> "port=" + probe.port)

                .openScreen(probe::newScreen).awaitScreen(SnapshotScreen.class)

                .action("capture snapshot A under a named scope", context -> probe.startCapture())
                .waitUntil("snapshot A is taken", probe::aTaken)
                .action("change the label text and add a widget on the client thread", context -> probe.mutate())
                .waitUntil("the added widget is mounted", probe::mutationMounted)
                .action("release the capture worker to take snapshot B", context -> probe.releaseMutation())
                .waitUntil("the capture and diff conversation finished", probe::captureReady)

                .check(
                    "POST /ui/snapshot answers with a name, a tick and a widget count",
                    () -> snapshotShape(probe.snapshotA) && snapshotShape(probe.snapshotB),
                    () -> describe(probe.snapshotA) + " / " + describe(probe.snapshotB)
                )
                .check(
                    "the auto names count up per scope: snap-1 then snap-2",
                    () -> "snap-1".equals(probe.nameA) && "snap-2".equals(probe.nameB),
                    () -> "nameA=" + probe.nameA + " nameB=" + probe.nameB
                )
                .check(
                    "GET /ui/snapshots lists A and B under their scope",
                    () -> listShape(probe.listA, "snap-1", "snap-2"),
                    () -> describe(probe.listA)
                )
                .check(
                    "GET /ui/diff reports the label's text change",
                    () -> textChangedShape(probe.diffAB),
                    () -> describe(probe.diffAB)
                )
                .check(
                    "GET /ui/diff reports the route the second tree added",
                    () -> addedShape(probe.diffAB),
                    () -> describe(probe.diffAB)
                )
                .check(
                    "GET /ui/diff over an unknown snapshot is NOT_FOUND",
                    () -> envelopeError(probe.diffMissing, 200, "NOT_FOUND"),
                    () -> describe(probe.diffMissing)
                )
                .check(
                    "POST /ui/snapshot/remove of an unknown name is NOT_FOUND",
                    () -> envelopeError(probe.removeMissing, 200, "NOT_FOUND"),
                    () -> describe(probe.removeMissing)
                )
                .check(
                    "re-capturing an existing name replaces it instead of adding an entry",
                    () -> envelopeOk(probe.overwrite) && listShape(probe.listAfterOverwrite, "snap-1", "snap-2"),
                    () -> describe(probe.overwrite) + " / " + describe(probe.listAfterOverwrite)
                )
                .check(
                    "the capture and diff conversation reported no failure",
                    () -> probe.captureFailure == null,
                    () -> String.valueOf(probe.captureFailure)
                )

                .action("run the isolation and close conversation", context -> probe.startIsolation())
                .waitUntil("the isolation and close conversation finished", probe::isolationReady)

                .check(
                    "the second scope's snapshot list is empty",
                    () -> listIsEmpty(probe.listB),
                    () -> describe(probe.listB)
                )
                .check(
                    "the second scope cannot diff the first scope's snapshots: NOT_FOUND",
                    () -> envelopeError(probe.diffForeign, 200, "NOT_FOUND"),
                    () -> describe(probe.diffForeign)
                )
                .check(
                    "the second scope cannot remove the first scope's snapshot: NOT_FOUND",
                    () -> envelopeError(probe.removeForeign, 200, "NOT_FOUND"),
                    () -> describe(probe.removeForeign)
                )
                .check(
                    "a snapshot listing under the owning scope with a wrong token is NOT_FOUND",
                    () -> envelopeError(probe.listWrongToken, 200, "NOT_FOUND"),
                    () -> describe(probe.listWrongToken)
                )
                .check(
                    "POST /debug/scope/close reports the owning scope closed",
                    () -> closeShape(probe.closeA),
                    () -> describe(probe.closeA)
                )
                .check(
                    "after the owning scope is closed its snapshot listing is NOT_FOUND",
                    () -> envelopeError(probe.listAfterClose, 200, "NOT_FOUND"),
                    () -> describe(probe.listAfterClose)
                )
                .check(
                    "a scope opened after the close starts with no snapshots",
                    () -> listIsEmpty(probe.listC),
                    () -> describe(probe.listC)
                )
                .check(
                    "the isolation and close conversation reported no failure",
                    () -> probe.isolationFailure == null,
                    () -> String.valueOf(probe.isolationFailure)
                )

                .teardown(() -> {
                    probe.shutdown();
                    AgentServers.stop();
                    Minecraft.getInstance().setScreen(null);
                });
    }

    // region checks

    /** Whether a capture answered {@code ok} with a name, a tick and a positive widget count. */
    private static boolean snapshotShape(@Nullable Reply reply) {
        if (!envelopeOk(reply)) {
            return false;
        }
        JsonObject data = data(reply);
        String name = text(data, "name");
        Integer widgets = intMember(data, "widgets");
        return name != null && !name.isBlank() && intMember(data, "tick") != null && widgets != null && widgets > 0;
    }

    /** Whether a listing holds exactly the two named snapshots. */
    private static boolean listShape(@Nullable Reply reply, String first, String second) {
        JsonArray list = arrayMember(data(reply), "snapshots");
        if (list == null || list.size() != 2) {
            return false;
        }
        return nameIn(list, first) && nameIn(list, second);
    }

    /** Whether a listing answered {@code ok} with no snapshots at all. */
    private static boolean listIsEmpty(@Nullable Reply reply) {
        JsonArray list = arrayMember(data(reply), "snapshots");
        return list != null && list.isEmpty();
    }

    private static boolean nameIn(JsonArray list, String name) {
        for (JsonElement element : list) {
            JsonObject entry = asObject(element);
            if (entry != null && name.equals(text(entry, "name"))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the diff reports the label's text moving from {@link #textBefore} to {@link #textAfter}
     * — the answer "the value changed and the UI changed with it" is supposed to produce.
     */
    private static boolean textChangedShape(@Nullable Reply reply) {
        JsonArray changed = arrayMember(data(reply), "changed");
        if (changed == null) {
            return false;
        }
        for (JsonElement element : changed) {
            JsonObject entry = asObject(element);
            if (entry == null || !"text".equals(text(entry, "field"))) {
                continue;
            }
            String widgetRoute = text(entry, "route");
            if (widgetRoute != null && widgetRoute.endsWith("/" + labelKey)) {
                return quoted(textBefore).equals(text(entry, "from")) && quoted(textAfter).equals(text(entry, "to"));
            }
        }
        return false;
    }

    /** Whether the diff lists a route for the widget the client thread added. */
    private static boolean addedShape(@Nullable Reply reply) {
        JsonArray added = arrayMember(data(reply), "added");
        if (added == null) {
            return false;
        }
        for (JsonElement element : added) {
            if (element.isJsonPrimitive() && element.getAsString().endsWith("/" + addedKey)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a scope close answered {@code ok} with {@code closed:true}. */
    private static boolean closeShape(@Nullable Reply reply) {
        if (!envelopeOk(reply)) {
            return false;
        }
        return boolMember(data(reply), "closed") == Boolean.TRUE;
    }

    // endregion

    // region parsing

    private static boolean envelopeOk(@Nullable Reply reply) {
        if (reply == null || reply.status() != 200) {
            return false;
        }
        JsonObject envelope = parse(reply.body());
        if (envelope == null) {
            return false;
        }
        JsonElement schema = envelope.get("schema");
        JsonElement ok = envelope.get("ok");
        JsonElement tick = envelope.get("tick");
        return schema != null
                && schema.isJsonPrimitive()
                && schema.getAsInt() == 1
                && ok != null
                && ok.isJsonPrimitive()
                && ok.getAsBoolean()
                && tick != null
                && tick.isJsonPrimitive()
                && envelope.has("data");
    }

    /** Whether the reply carries the given status and the failure envelope with exactly {@code code}. */
    private static boolean envelopeError(@Nullable Reply reply, int status, String code) {
        if (reply == null || reply.status() != status) {
            return false;
        }
        JsonObject envelope = parse(reply.body());
        if (envelope == null) {
            return false;
        }
        JsonElement schema = envelope.get("schema");
        JsonElement ok = envelope.get("ok");
        if (schema == null || !schema.isJsonPrimitive() || schema.getAsInt() != 1) {
            return false;
        }
        if (ok == null || !ok.isJsonPrimitive() || ok.getAsBoolean()) {
            return false;
        }
        JsonObject error = objectMember(envelope, "error");
        return error != null && code.equals(text(error, "code"));
    }

    private static @Nullable JsonObject parse(@Nullable String body) {
        if (body == null) {
            return null;
        }
        try {
            JsonElement parsed = JsonParser.parseString(body);
            return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static @Nullable JsonObject data(@Nullable Reply reply) {
        JsonObject envelope = reply == null ? null : parse(reply.body());
        JsonElement data = envelope == null ? null : envelope.get("data");
        return data instanceof JsonObject object ? object : null;
    }

    private static @Nullable JsonObject asObject(@Nullable JsonElement element) {
        return element instanceof JsonObject object ? object : null;
    }

    private static @Nullable JsonObject objectMember(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        return value instanceof JsonObject nested ? nested : null;
    }

    private static @Nullable JsonArray arrayMember(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        return value instanceof JsonArray array ? array : null;
    }

    private static @Nullable String text(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) {
            return null;
        }
        return value.getAsString();
    }

    private static @Nullable Integer intMember(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            return null;
        }
        return value.getAsInt();
    }

    private static @Nullable Boolean boolMember(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            return null;
        }
        return value.getAsBoolean();
    }

    /** The HTTP status and a short rendering of the body, so a failed check says what came back. */
    private static String describe(@Nullable Reply reply) {
        if (reply == null) {
            return "no response";
        }
        String body = reply.body();
        String shown = body == null ? "no body" : (body.length() <= 400 ? body : body.substring(0, 400) + "…");
        return "status=" + reply.status() + " body=" + shown;
    }

    // endregion

    /** One HTTP answer: the status the probe must judge on and the body it must parse. */
    record Reply(int status, String body) {}

    /**
     * The screen the captures are taken from: a labelled column holding a label and a button, with
     * one method the client thread calls to change the label and add a third widget.
     */
    static final class SnapshotScreen extends BasicScreen {

        private final ColumnWidget column = ColumnWidget.create(4);

        private final LabelWidget label = LabelWidget.of(textBefore);

        private @Nullable LabelWidget added;

        SnapshotScreen() {
            column.setKey("snapColumn");
            label.setKey(labelKey);
            column.addWidget(label);
            ButtonWidget button = ButtonWidget.of("press me");
            button.setKey("snapButton");
            column.addWidget(button);
            mainGroup().addWidget(column);
        }

        /**
         * Changes the label and appends a widget, then stabilizes the scene so the queued child is
         * mounted on this frame rather than at whatever frame next renders. The caller is the client
         * thread.
         */
        void mutate() {
            label.setText(textAfter);
            LabelWidget extra = LabelWidget.of("added");
            extra.setKey(addedKey);
            column.addWidget(extra);
            added = extra;
            scene().stabilize();
        }

        /** Whether the widget {@link #mutate()} added is mounted, so snapshot B must contain it. */
        boolean addedMounted() {
            LabelWidget widget = added;
            return widget != null && widget.lifecycle().mounted();
        }
    }

    /**
     * The bound port, the scope handles and every captured reply, handed between the client thread
     * and the two worker phases. Each phase writes its fields once and then its volatile ready flag,
     * so the flag is the whole handshake; the one exception is the mutation gate, which is how the
     * capture worker waits for the client thread to finish changing the screen.
     */
    static final class SnapshotProbe {

        private static final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

        private volatile int port = -1;

        private volatile @Nullable SnapshotScreen screen;

        /** Released by the client thread once the mutation is mounted; re-armed per capture run. */
        private volatile CountDownLatch mutationGate = new CountDownLatch(1);

        private volatile boolean aTaken;
        private volatile boolean captureReady;
        private volatile boolean isolationReady;

        private volatile @Nullable String captureFailure;
        private volatile @Nullable String isolationFailure;

        private volatile int scopeA = -1;
        private volatile int scopeB = -1;
        private volatile int scopeC = -1;
        private volatile @Nullable String tokenA;
        private volatile @Nullable String tokenB;
        private volatile @Nullable String tokenC;
        private volatile int sceneIndex = -1;

        private volatile @Nullable Reply openA;
        private volatile @Nullable Reply snapshotA;
        private volatile @Nullable Reply snapshotB;
        private volatile @Nullable String nameA;
        private volatile @Nullable String nameB;
        private volatile @Nullable Reply listA;
        private volatile @Nullable Reply diffAB;
        private volatile @Nullable Reply diffMissing;
        private volatile @Nullable Reply removeMissing;
        private volatile @Nullable Reply overwrite;
        private volatile @Nullable Reply listAfterOverwrite;

        private volatile @Nullable Reply openB;
        private volatile @Nullable Reply listB;
        private volatile @Nullable Reply diffForeign;
        private volatile @Nullable Reply removeForeign;
        private volatile @Nullable Reply listWrongToken;
        private volatile @Nullable Reply closeA;
        private volatile @Nullable Reply listAfterClose;
        private volatile @Nullable Reply openC;
        private volatile @Nullable Reply listC;
        private volatile @Nullable Reply closeC;
        private volatile @Nullable Reply closeB;

        /** Binds the loopback transport and reads the port it landed on. */
        void startServer() {
            port = -1;
            captureFailure = null;
            try {
                AgentServers.start(0);
                port = AgentServerState.boundPort();
            } catch (RuntimeException e) {
                captureFailure = "could not start the agent server: " + e;
            }
        }

        /** Builds the screen and keeps it, so a later step can mutate it on the client thread. */
        SnapshotScreen newScreen() {
            SnapshotScreen created = new SnapshotScreen();
            screen = created;
            return created;
        }

        /** Phase 1 begins: snapshot A, wait for the mutation, snapshot B, then the diff. */
        void startCapture() {
            mutationGate = new CountDownLatch(1);
            aTaken = false;
            captureReady = false;
            captureFailure = null;
            Thread worker = new Thread(this::runCapture, "cloudlib-agent-snapshot-1");
            worker.setDaemon(true);
            worker.start();
        }

        /** Phase 2 begins: the second scope, the refusals, and the close that reaps the first. */
        void startIsolation() {
            isolationReady = false;
            isolationFailure = null;
            Thread worker = new Thread(this::runIsolation, "cloudlib-agent-snapshot-2");
            worker.setDaemon(true);
            worker.start();
        }

        /** Whether snapshot A has been stored, so the client thread may now change the screen. */
        boolean aTaken() {
            return aTaken;
        }

        boolean captureReady() {
            return captureReady;
        }

        boolean isolationReady() {
            return isolationReady;
        }

        /** Changes the screen; the caller is the client thread. */
        void mutate() {
            SnapshotScreen current = screen;
            if (current != null) {
                current.mutate();
            }
        }

        /** Whether the added widget is mounted; the caller is the client thread. */
        boolean mutationMounted() {
            SnapshotScreen current = screen;
            return current != null && current.addedMounted();
        }

        /** Lets the blocked capture worker take snapshot B. The caller is the client thread. */
        void releaseMutation() {
            mutationGate.countDown();
        }

        /** Best-effort cleanup for an aborted run: close every scope this scenario opened. */
        void shutdown() {
            if (port <= 0) {
                return;
            }
            closeQuietly(scopeC, tokenC);
            closeQuietly(scopeB, tokenB);
            closeQuietly(scopeA, tokenA);
        }

        /**
         * Phase 1: open the owning scope, capture A, wait for the client thread to mutate the screen,
         * capture B, then diff the two and pin the two refusals a bad name earns — all while the
         * client thread waits, which is what lets the capture route's hop run.
         */
        private void runCapture() {
            try {
                openA = post("/debug/scope", namedScope("snap-A"));
                scopeA = scopeOf(openA);
                tokenA = tokenOf(openA);
                if (scopeA < 0 || tokenA == null) {
                    captureFailure = "the owning scope was not opened: " + describe(openA);
                    return;
                }
                sceneIndex = resolveSceneIndex();
                if (sceneIndex < 0) {
                    captureFailure = "the screen's scene is not in the live snapshot: " + sceneScreenClass;
                    return;
                }
                snapshotA = post("/ui/snapshot", snapshotBody(scopeA, tokenA, null));
                nameA = text(data(snapshotA), "name");
                aTaken = true;
                if (!mutationGate.await(gateDeadlineMs, TimeUnit.MILLISECONDS)) {
                    captureFailure = "the client thread never released the mutation gate";
                    return;
                }
                snapshotB = post("/ui/snapshot", snapshotBody(scopeA, tokenA, null));
                nameB = text(data(snapshotB), "name");
                listA = get(scoped("/ui/snapshots", scopeA, tokenA));
                diffAB = get(scoped("/ui/diff?a=" + nameA + "&b=" + nameB, scopeA, tokenA));
                diffMissing = get(scoped("/ui/diff?a=" + nameA + "&b=nope", scopeA, tokenA));
                removeMissing = post("/ui/snapshot/remove", removeBody(scopeA, tokenA, "nope"));
                overwrite = post("/ui/snapshot", snapshotBody(scopeA, tokenA, nameA));
                listAfterOverwrite = get(scoped("/ui/snapshots", scopeA, tokenA));
            } catch (Throwable t) {
                captureFailure = "the capture conversation failed: " + t;
            } finally {
                captureReady = true;
            }
        }

        /**
         * The index {@link #sceneScreenClass} holds in the live-scene snapshot, or {@code -1}. The
         * scenario cannot assume index {@code 0}: the whole group shares one client, so a scene a
         * previous scenario left behind is live too and would take the slot a capture then reads.
         * Reading {@code /scenes} first also refreshes the server's snapshot, so the index it names
         * is the one the capture resolves against.
         */
        private int resolveSceneIndex() throws Exception {
            JsonArray scenes = arrayMember(data(get("/scenes")), "scenes");
            if (scenes == null) {
                return -1;
            }
            for (JsonElement element : scenes) {
                JsonObject entry = asObject(element);
                if (entry == null || !sceneScreenClass.equals(text(entry, "screenClass"))) {
                    continue;
                }
                Integer index = intMember(entry, "index");
                if (index != null) {
                    return index;
                }
            }
            return -1;
        }

        /**
         * Phase 2: a second scope must see nothing and be refused everything the first owns, a wrong
         * token must read as an absent scope, and closing the owning scope must take its snapshots
         * with it — the last one proved by a scope opened afterwards, since a closed scope answers
         * every call as if it never existed.
         */
        private void runIsolation() {
            try {
                openB = post("/debug/scope", namedScope("snap-B"));
                scopeB = scopeOf(openB);
                tokenB = tokenOf(openB);
                if (scopeB < 0 || tokenB == null) {
                    isolationFailure = "the second scope was not opened: " + describe(openB);
                    return;
                }
                listB = get(scoped("/ui/snapshots", scopeB, tokenB));
                diffForeign = get(scoped("/ui/diff?a=" + nameA + "&b=" + nameB, scopeB, tokenB));
                removeForeign = post("/ui/snapshot/remove", removeBody(scopeB, tokenB, nameA));
                listWrongToken = get("/ui/snapshots?scope=" + scopeA + "&token=not-the-token");

                closeA = post("/debug/scope/close", scopedBody(scopeA, tokenA));
                listAfterClose = get(scoped("/ui/snapshots", scopeA, tokenA));

                openC = post("/debug/scope", namedScope("snap-C"));
                scopeC = scopeOf(openC);
                tokenC = tokenOf(openC);
                listC = get(scoped("/ui/snapshots", scopeC, tokenC));
                closeC = post("/debug/scope/close", scopedBody(scopeC, tokenC));
                closeB = post("/debug/scope/close", scopedBody(scopeB, tokenB));
            } catch (Throwable t) {
                isolationFailure = "the isolation and close conversation failed: " + t;
            } finally {
                isolationReady = true;
            }
        }

        private void closeQuietly(int scope, @Nullable String token) {
            if (scope <= 0 || token == null) {
                return;
            }
            try {
                post("/debug/scope/close", scopedBody(scope, token));
            } catch (Throwable ignored) {
                // Already closed or reaped; nothing left to release.
            }
        }

        // region request bodies and helpers

        private static JsonObject scopedBody(int scope, @Nullable String token) {
            JsonObject body = new JsonObject();
            body.addProperty("scope", scope);
            body.addProperty("token", token);
            return body;
        }

        private static JsonObject namedScope(String name) {
            JsonObject body = new JsonObject();
            body.addProperty("name", name);
            return body;
        }

        private JsonObject snapshotBody(int scope, String token, @Nullable String name) {
            JsonObject body = scopedBody(scope, token);
            body.addProperty("scene", sceneIndex);
            if (name != null) {
                body.addProperty("name", name);
            }
            return body;
        }

        private static JsonObject removeBody(int scope, String token, String name) {
            JsonObject body = scopedBody(scope, token);
            body.addProperty("name", name);
            return body;
        }

        private static String scoped(String path, int scope, @Nullable String token) {
            return path + (path.contains("?") ? "&" : "?") + "scope=" + scope + "&token=" + token;
        }

        private static int scopeOf(@Nullable Reply reply) {
            Integer opened = intMember(data(reply), "scope");
            return opened == null ? -1 : opened;
        }

        private static @Nullable String tokenOf(@Nullable Reply reply) {
            return text(data(reply), "token");
        }

        // endregion

        private Reply get(String path) throws Exception {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .timeout(Duration.ofSeconds(10)).GET().build();
            return send(request);
        }

        private Reply post(String path, JsonObject body) throws Exception {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
            return send(request);
        }

        private static Reply send(HttpRequest request) throws Exception {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return new Reply(response.statusCode(), response.body());
        }
    }
}
