package dev.vfyjxf.cloudlib.uitest.scenarios.agent;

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
 * The agent HTTP surface end to end: the transport is started on an ephemeral port, a background
 * thread calls {@code /health}, {@code /scenes} and {@code /ui/tree?scene=0} with the JDK's
 * {@link HttpClient}, and the client thread polls the results from wait steps.
 *
 * <p><b>Why the requests are not made from a step.</b> Every agent handler hops onto the Minecraft
 * client thread and waits for it, so a client-thread step that blocked on a request to itself would
 * deadlock: the handler would be waiting for the very thread that is waiting for the handler. The
 * scenario therefore only starts the thread and then holds the clock with {@code waitUntil} until
 * the responses are in.
 *
 * <p>The asserted contract is the shared envelope — {@code {schema, ok, tick, data}} — plus
 * {@code ok:true} on all three routes, which is what pins that a domain failure would have been
 * rendered as {@code ok:false} with an {@code error} member instead of being silently dropped. The
 * screen is opened so a live scene exists for {@code /ui/tree?scene=0} to resolve against.
 */
@ClientScenario(
    name = "cloudlib.agentHttp",
    group = "agenttools",
    tags = {"agenttools"},
    requiresWorld = false,
    hideGui = true,
    timeoutMs = 60_000,
    scenarioTimeoutMs = 120_000
)
public final class AgentHttpScenario {

    private static final String buttonKey = "cloudlib.uitest.agentHttpTarget";

    public void define(ScenarioBuilder build) {
        HttpProbe probe = new HttpProbe();
        build.guiScale(2).log("agentHttp: GET /health, /scenes and /ui/tree through the loopback transport")
                .openScreen(() -> new AgentHttpScreen(probe)).awaitScreen(AgentHttpScreen.class)
                .checkScreen(AgentHttpScreen.class).checkExists(Selectors.byKey(buttonKey))

                .action("start the agent server on an OS-chosen port", context -> probe.startServer())
                .check(
                    "the agent server is running",
                    AgentServers::isRunning,
                    () -> "running=" + AgentServers.isRunning()
                ).check("the server published a bound port", () -> probe.port > 0, () -> "port=" + probe.port)

                .action("fire the three requests from a background thread", context -> probe.fireRequests())
                .waitUntil("the three HTTP responses are in", probe::finished)

                .check(
                    "the background thread completed without a transport failure",
                    () -> probe.failure == null,
                    () -> String.valueOf(probe.failure)
                )
                .check(
                    "/health answers the shared envelope with ok:true",
                    () -> envelopeOk(probe.health),
                    () -> describe(probe.health)
                )
                .check(
                    "/scenes answers the shared envelope with ok:true",
                    () -> envelopeOk(probe.scenes),
                    () -> describe(probe.scenes)
                )
                .check(
                    "/scenes lists at least one live scene",
                    () -> sceneCount(probe.scenes) >= 1,
                    () -> "scenes=" + describe(probe.scenes)
                )
                .check(
                    "/ui/tree?scene=0 answers the shared envelope with ok:true",
                    () -> envelopeOk(probe.tree),
                    () -> describe(probe.tree)
                )
                .check(
                    "/ui/tree?scene=0 returns the scene's root node",
                    () -> treeScene(probe.tree) == 0 && treeHasRoot(probe.tree),
                    () -> describe(probe.tree)
                )

                .teardown(() -> {
                    AgentServers.stop();
                    Minecraft.getInstance().setScreen(null);
                });
    }

    /** Whether the body is the shared envelope with {@code schema:1}, {@code ok:true} and data. */
    private static boolean envelopeOk(@Nullable String body) {
        JsonObject envelope = parse(body);
        if (envelope == null) return false;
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

    /** How many scenes the {@code /scenes} payload lists, or {@code -1}. */
    private static int sceneCount(@Nullable String body) {
        JsonObject data = data(body);
        if (data == null) return -1;
        JsonElement scenes = data.get("scenes");
        return scenes != null && scenes.isJsonArray() ? scenes.getAsJsonArray().size() : -1;
    }

    /** The scene index the {@code /ui/tree} payload was taken from, or {@code -1}. */
    private static int treeScene(@Nullable String body) {
        JsonObject data = data(body);
        JsonElement scene = data == null ? null : data.get("scene");
        return scene == null || !scene.isJsonPrimitive() ? -1 : scene.getAsInt();
    }

    /** Whether the {@code /ui/tree} payload carries the serialized root node. */
    private static boolean treeHasRoot(@Nullable String body) {
        JsonObject data = data(body);
        return data != null && data.get("root") instanceof JsonObject;
    }

    private static @Nullable JsonObject parse(@Nullable String body) {
        if (body == null) return null;
        try {
            JsonElement parsed = JsonParser.parseString(body);
            return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static @Nullable JsonObject data(@Nullable String body) {
        JsonObject envelope = parse(body);
        JsonElement data = envelope == null ? null : envelope.get("data");
        return data instanceof JsonObject object ? object : null;
    }

    /** A short rendering of a response body, so a failed check says what actually came back. */
    private static String describe(@Nullable String body) {
        if (body == null) return "no response";
        return body.length() <= 400 ? body : body.substring(0, 400) + "…";
    }

    /** The bound port and the three response bodies, handed between the client thread and the worker. */
    static final class HttpProbe {

        private final boolean[] pressed = new boolean[1];

        private volatile int port = -1;
        private volatile boolean finished;
        private volatile @Nullable String failure;
        private volatile @Nullable String health;
        private volatile @Nullable String scenes;
        private volatile @Nullable String tree;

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

        /** Runs the three GETs on a daemon thread, so the client thread stays free to answer them. */
        void fireRequests() {
            finished = false;
            Thread worker = new Thread(this::requestAll, "cloudlib-agent-scenario-http");
            worker.setDaemon(true);
            worker.start();
        }

        /** Whether the background thread has run to its end, succeed or fail. */
        boolean finished() {
            return finished;
        }

        private void requestAll() {
            try {
                health = get("/health");
                scenes = get("/scenes");
                tree = get("/ui/tree?scene=0");
            } catch (Throwable t) {
                failure = "request failed: " + t;
            } finally {
                finished = true;
            }
        }

        private String get(String path) throws Exception {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .timeout(Duration.ofSeconds(10)).GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return response.body();
        }
    }

    /** One column holding one button, so a live scene exists for {@code /ui/tree} to dump. */
    static final class AgentHttpScreen extends BasicScreen {

        AgentHttpScreen(HttpProbe probe) {
            ColumnWidget column = ColumnWidget.create(8);
            column.useStyle(UIStyle.of(alignItemsFlexStart(), padding(8), sizeOf(TaffyDimension.percent(1f))));
            ButtonWidget button = ButtonWidget.of("press me", () -> probe.pressed[0] = true);
            button.setKey(buttonKey);
            button.useStyle(UIStyle.of(sizeOf(140, 32), flexShrink(0)));
            column.addWidget(button);
            mainGroup().addWidget(column);
        }
    }
}
