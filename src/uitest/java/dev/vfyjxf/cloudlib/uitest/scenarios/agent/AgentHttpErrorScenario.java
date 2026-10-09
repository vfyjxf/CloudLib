package dev.vfyjxf.cloudlib.uitest.scenarios.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.ui.widget.ButtonWidget;
import dev.vfyjxf.cloudlib.ui.widget.ColumnWidget;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServerState;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServers;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import dev.vfyjxf.cloudlib.uitest.api.Selectors;
import dev.vfyjxf.taffy.style.TaffyDimension;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.alignItemsFlexStart;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.flexShrink;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.padding;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.sizeOf;

/**
 * The HTTP error contract of the agent debug server, pinned request by request.
 *
 * <p>Every answer is the shared envelope {@code {schema:1, ok, tick, data|error}}. This scenario
 * fixes the three layers that envelope separates: an unknown route is HTTP {@code 404} with
 * {@code ok:false} and {@code error.code == "NOT_FOUND"}; a request that omits or malforms a
 * required parameter is HTTP {@code 400} with {@code "BAD_REQUEST"}; and a well-formed request
 * against a live scene whose domain lookup fails is HTTP {@code 200} with {@code ok:false} and the
 * service's own code — {@code "STALE_SCENE"} for a scene index that is not in the live snapshot,
 * {@code "ROUTE_NOT_FOUND"} for a route that resolves to no widget. The statuses are read from
 * {@link HttpResponse#statusCode()}, so a domain failure that was wrongly rendered as a transport
 * error (or vice versa) cannot pass.
 *
 * <p>The query decoder is pinned on a widget key of {@code "err+a"}: {@code %2B} must resolve to
 * the literal {@code +} the key contains, while a literal {@code +} and an encoded {@code %20}
 * must stay distinct — a decoder that folded {@code +} into a space would resolve {@code %20} to
 * the button and is caught by the {@code ROUTE_NOT_FOUND} check. The route is read from the tree
 * dump rather than hard-coded, so the scenario tracks the route grammar instead of a literal.
 *
 * <p><b>Why the requests are not made from a step.</b> Every agent handler hops onto the Minecraft
 * client thread and waits for it, so a client-thread step that blocked on a request to itself would
 * deadlock. All requests are therefore fired from one background daemon thread and the client
 * thread only polls the completed probe from {@code waitUntil} and {@code check} steps.
 */
@ClientScenario(
    name = "cloudlib.agentHttpErrors",
    group = "agenttools",
    tags = {"agenttools"},
    requiresWorld = false,
    hideGui = true,
    timeoutMs = 60_000,
    scenarioTimeoutMs = 120_000
)
public final class AgentHttpErrorScenario {

    private static final String buttonKey = "cloudlib.uitest.agentHttpErrorTarget";

    /** The key exercising the query decoder: a widget key that literally contains {@code +}. */
    private static final String plusKey = "err+a";

    public void define(ScenarioBuilder build) {
        HttpErrorProbe probe = new HttpErrorProbe();
        build.guiScale(2).log("agentHttpErrors: pin the 404, 400 and domain-failure envelopes and query decoding")
                .openScreen(() -> new AgentHttpErrorScreen(probe)).awaitScreen(AgentHttpErrorScreen.class)
                .checkScreen(AgentHttpErrorScreen.class).checkExists(Selectors.byKey(buttonKey))

                .action("start the agent server on an OS-chosen port", context -> probe.startServer())
                .check(
                    "the agent server is running",
                    AgentServers::isRunning,
                    () -> "running=" + AgentServers.isRunning()
                ).check("the server published a bound port", () -> probe.port > 0, () -> "port=" + probe.port)

                .action("fire every request from a background thread", context -> probe.fireRequests())
                .waitUntil("the HTTP responses are in", probe::finished)

                .check(
                    "the background thread completed without a transport failure",
                    () -> probe.failure == null,
                    () -> String.valueOf(probe.failure)
                )
                .check(
                    "the tree exposes the err+a button route",
                    () -> probe.route != null && probe.route.contains(plusKey),
                    () -> "scenes=" + describe(probe.scenes) + " route=" + probe.route
                )

                .check(
                    "GET /no-such-endpoint answers 404 NOT_FOUND",
                    () -> envelopeError(probe.notFound, 404, "NOT_FOUND"),
                    () -> describe(probe.notFound)
                )
                .check(
                    "GET /ui/tree without scene answers 400 BAD_REQUEST",
                    () -> envelopeError(probe.treeNoScene, 400, "BAD_REQUEST"),
                    () -> describe(probe.treeNoScene)
                )
                .check(
                    "GET /ui/tree?scene=abc answers 400 BAD_REQUEST",
                    () -> envelopeError(probe.treeBadScene, 400, "BAD_REQUEST"),
                    () -> describe(probe.treeBadScene)
                )
                .check(
                    "GET /ui/tree?scene=99 answers 200 STALE_SCENE",
                    () -> envelopeError(probe.treeStaleScene, 200, "STALE_SCENE"),
                    () -> describe(probe.treeStaleScene)
                )
                .check(
                    "GET /ui/inspect with a missing route answers 200 ROUTE_NOT_FOUND",
                    () -> envelopeError(probe.inspectMissingRoute, 200, "ROUTE_NOT_FOUND"),
                    () -> describe(probe.inspectMissingRoute)
                )

                .check(
                    "a literal '+' in the query stays a '+' and resolves the button",
                    () -> envelopeOk(probe.routeLiteralPlus) && routeEquals(probe.routeLiteralPlus, probe.route),
                    () -> describe(probe.routeLiteralPlus) + " expected route=" + probe.route
                )
                .check(
                    "an encoded %2B in the query resolves the same button",
                    () -> envelopeOk(probe.routeEncodedPlus) && routeEquals(probe.routeEncodedPlus, probe.route),
                    () -> describe(probe.routeEncodedPlus) + " expected route=" + probe.route
                )
                .check(
                    "an encoded %20 in the query is a space and does not resolve the button",
                    () -> envelopeError(probe.routeEncodedSpace, 200, "ROUTE_NOT_FOUND"),
                    () -> describe(probe.routeEncodedSpace)
                )

                .check(
                    "POST /uitest/run with a non-JSON body answers 400 BAD_REQUEST",
                    () -> envelopeError(probe.runNotJson, 400, "BAD_REQUEST"),
                    () -> describe(probe.runNotJson)
                )
                .check(
                    "POST /uitest/run without a selection answers 400 BAD_REQUEST",
                    () -> envelopeError(probe.runNoSelection, 400, "BAD_REQUEST"),
                    () -> describe(probe.runNoSelection)
                )

                .check(
                    "GET /jvm/threads reports one client thread and a non-empty roster",
                    () -> envelopeOk(probe.threads)
                            && threadCount(probe.threads) > 0
                            && jsonArraySize(probe.threads, "threads") > 0
                            && clientThreadCount(probe.threads) == 1,
                    () -> describe(probe.threads)
                )
                .check(
                    "GET /jvm/memory reports heap usage, pools and gc",
                    () -> envelopeOk(probe.memory)
                            && heapUsed(probe.memory) > 0
                            && memberIsArray(probe.memory, "pools")
                            && memberIsArray(probe.memory, "gc"),
                    () -> describe(probe.memory)
                )
                .check(
                    "GET /jvm/perf reports fps, paused and gameState",
                    () -> envelopeOk(probe.perf)
                            && memberPresent(probe.perf, "fps")
                            && memberPresent(probe.perf, "paused")
                            && memberPresent(probe.perf, "gameState"),
                    () -> describe(probe.perf)
                )

                .teardown(() -> {
                    AgentServers.stop();
                    Minecraft.getInstance().setScreen(null);
                });
    }

    /** Whether the body is the shared envelope with {@code schema:1}, {@code ok:true} and data. */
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

    /**
     * Whether the reply carries the given HTTP status and the shared failure envelope
     * {@code {schema:1, ok:false, tick, error:{code, message}}} with exactly {@code code}.
     */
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
        JsonElement error = envelope.get("error");
        if (!(error instanceof JsonObject errorObject)) {
            return false;
        }
        return code.equals(text(errorObject, "code"));
    }

    /** Whether the inspect reply echoed back exactly the route the tree reported for the button. */
    private static boolean routeEquals(@Nullable Reply reply, @Nullable String expected) {
        if (expected == null) {
            return false;
        }
        JsonObject data = data(reply);
        JsonElement route = data == null ? null : data.get("route");
        return route != null && route.isJsonPrimitive() && expected.equals(route.getAsString());
    }

    /** The reported live thread count, or {@code -1}. */
    private static int threadCount(@Nullable Reply reply) {
        JsonObject data = data(reply);
        JsonElement count = data == null ? null : data.get("threadCount");
        return count == null || !count.isJsonPrimitive() ? -1 : count.getAsInt();
    }

    /** How many roster entries carry {@code clientThread:true}, or {@code -1} without a roster. */
    private static int clientThreadCount(@Nullable Reply reply) {
        JsonObject data = data(reply);
        JsonElement threads = data == null ? null : data.get("threads");
        if (!(threads instanceof JsonArray array)) {
            return -1;
        }
        int count = 0;
        for (JsonElement element : array) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonElement clientThread = element.getAsJsonObject().get("clientThread");
            if (clientThread != null && clientThread.isJsonPrimitive() && clientThread.getAsBoolean()) {
                count++;
            }
        }
        return count;
    }

    /** The used heap in bytes from {@code data.heap.used}, or {@code -1}. */
    private static long heapUsed(@Nullable Reply reply) {
        JsonObject data = data(reply);
        JsonElement heap = data == null ? null : data.get("heap");
        JsonElement used = heap instanceof JsonObject heapObject ? heapObject.get("used") : null;
        return used == null || !used.isJsonPrimitive() ? -1L : used.getAsLong();
    }

    /** Whether a {@code data} member is a JSON array. */
    private static boolean memberIsArray(@Nullable Reply reply, String member) {
        JsonObject data = data(reply);
        return data != null && data.get(member) instanceof JsonArray;
    }

    /** Whether a {@code data} member is present and non-null. */
    private static boolean memberPresent(@Nullable Reply reply, String member) {
        JsonObject data = data(reply);
        return data != null && data.has(member) && !data.get(member).isJsonNull();
    }

    /** The size of a {@code data} array member, or {@code -1} when it is not one. */
    private static int jsonArraySize(@Nullable Reply reply, String member) {
        JsonObject data = data(reply);
        JsonElement value = data == null ? null : data.get(member);
        return value instanceof JsonArray array ? array.size() : -1;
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

    /** A string member, or {@code null} when it is absent or JSON null. */
    private static @Nullable String text(JsonObject object, String member) {
        JsonElement value = object.get(member);
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) {
            return null;
        }
        return value.getAsString();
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

    /** The serialized root node of a tree dump, or {@code null}. */
    private static @Nullable JsonObject rootOf(@Nullable Reply reply) {
        JsonObject data = data(reply);
        JsonElement root = data == null ? null : data.get("root");
        return root instanceof JsonObject object ? object : null;
    }

    /** The route of the node carrying {@code key}, or {@code null}. */
    private static @Nullable String routeOf(@Nullable JsonObject node, String key) {
        if (node == null) {
            return null;
        }
        if (key.equals(text(node, "key"))) {
            return text(node, "route");
        }
        JsonElement children = node.get("children");
        if (children instanceof JsonArray array) {
            for (JsonElement child : array) {
                if (!child.isJsonObject()) {
                    continue;
                }
                String found = routeOf(child.getAsJsonObject(), key);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** One HTTP answer: the status the probe must judge on and the body it must parse. */
    record Reply(int status, String body) {}

    /** The bound port, every response and the discovered route, handed between the two threads. */
    static final class HttpErrorProbe {

        private final boolean[] pressed = new boolean[1];
        private final boolean[] pressedPlus = new boolean[1];

        private volatile int port = -1;
        private volatile boolean finished;
        private volatile @Nullable String failure;
        private volatile @Nullable String route;
        private volatile @Nullable Reply scenes;
        private volatile @Nullable Reply notFound;
        private volatile @Nullable Reply treeNoScene;
        private volatile @Nullable Reply treeBadScene;
        private volatile @Nullable Reply treeStaleScene;
        private volatile @Nullable Reply inspectMissingRoute;
        private volatile @Nullable Reply routeLiteralPlus;
        private volatile @Nullable Reply routeEncodedPlus;
        private volatile @Nullable Reply routeEncodedSpace;
        private volatile @Nullable Reply runNotJson;
        private volatile @Nullable Reply runNoSelection;
        private volatile @Nullable Reply threads;
        private volatile @Nullable Reply memory;
        private volatile @Nullable Reply perf;

        private static final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

        /** Binds the loopback transport and reads the port it landed on. */
        void startServer() {
            port = -1;
            failure = null;
            try {
                AgentServers.start(0);
                port = AgentServerState.boundPort();
            } catch (RuntimeException e) {
                failure = "could not start the agent server: " + e;
            }
        }

        /** Runs the whole request set on a daemon thread, so the client thread stays free to answer it. */
        void fireRequests() {
            finished = false;
            Thread worker = new Thread(this::requestAll, "cloudlib-agent-http-errors");
            worker.setDaemon(true);
            worker.start();
        }

        /** Whether the background thread has run to its end, succeed or fail. */
        boolean finished() {
            return finished;
        }

        private void requestAll() {
            try {
                // /scenes is what refreshes the live-scene snapshot every scene-indexed route reads;
                // without it a scene=N request is STALE_SCENE and the tree has no root to walk.
                scenes = get("/scenes");
                // Group runs share one client, so this scenario's screen is not necessarily
                // scene 0 — the index is discovered by screen class, never assumed.
                int scene = ownSceneIndex(scenes);

                notFound = get("/no-such-endpoint");
                treeNoScene = get("/ui/tree");
                treeBadScene = get("/ui/tree?scene=abc");
                treeStaleScene = get("/ui/tree?scene=99");
                if (scene >= 0) {
                    inspectMissingRoute = get("/ui/inspect?scene=" + scene + "&route=/definitely/missing");

                    route = routeOf(rootOf(get("/ui/tree?scene=" + scene)), plusKey);
                    if (route != null) {
                        String encodedHash = route.replace("#", "%23");
                        routeLiteralPlus = get("/ui/inspect?scene=" + scene + "&route=" + encodedHash);
                        routeEncodedPlus = get(
                            "/ui/inspect?scene=" + scene + "&route=" + encodedHash.replace("+", "%2B")
                        );
                        routeEncodedSpace = get(
                            "/ui/inspect?scene=" + scene + "&route=" + encodedHash.replace("+", "%20")
                        );
                    }
                }

                runNotJson = post("/uitest/run", "not json");
                runNoSelection = post("/uitest/run", "{}");

                threads = get("/jvm/threads");
                memory = get("/jvm/memory");
                perf = get("/jvm/perf");
            } catch (Throwable t) {
                failure = "request failed: " + t;
            } finally {
                finished = true;
            }
        }

        /** This scenario's scene index in the {@code /scenes} reply, or {@code -1}. */
        private static int ownSceneIndex(@Nullable Reply reply) {
            JsonObject data = data(reply);
            JsonElement scenes = data == null ? null : data.get("scenes");
            if (!(scenes instanceof JsonArray array)) {
                return -1;
            }
            for (JsonElement element : array) {
                if (!(element instanceof JsonObject scene)) {
                    continue;
                }
                if (!AgentHttpErrorScreen.class.getName().equals(text(scene, "screenClass"))) {
                    continue;
                }
                JsonElement index = scene.get("index");
                if (index != null && index.isJsonPrimitive()) {
                    return index.getAsInt();
                }
            }
            return -1;
        }

        private Reply get(String path) throws Exception {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .timeout(Duration.ofSeconds(10)).GET().build();
            return send(request);
        }

        private Reply post(String path, String body) throws Exception {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            return send(request);
        }

        private static Reply send(HttpRequest request) throws Exception {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return new Reply(response.statusCode(), response.body());
        }
    }

    /**
     * One column holding the keyed button and the {@code err+a} button, so a live scene exists for
     * the tree dump and the query decoder has a key containing {@code +} to resolve.
     */
    static final class AgentHttpErrorScreen extends BasicScreen {

        AgentHttpErrorScreen(HttpErrorProbe probe) {
            ColumnWidget column = ColumnWidget.create(8);
            column.useStyle(UIStyle.of(alignItemsFlexStart(), padding(8), sizeOf(TaffyDimension.percent(1f))));
            ButtonWidget target = ButtonWidget.of("press me", () -> probe.pressed[0] = true);
            target.setKey(buttonKey);
            target.useStyle(UIStyle.of(sizeOf(140, 32), flexShrink(0)));
            column.addWidget(target);
            ButtonWidget encoded = ButtonWidget.of("err+a", () -> probe.pressedPlus[0] = true);
            encoded.setKey(plusKey);
            encoded.useStyle(UIStyle.of(sizeOf(140, 32), flexShrink(0)));
            column.addWidget(encoded);
            mainGroup().addWidget(column);
        }
    }
}
