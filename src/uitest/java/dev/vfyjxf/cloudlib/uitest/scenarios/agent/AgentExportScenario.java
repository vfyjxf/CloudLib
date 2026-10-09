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
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.alignItemsFlexStart;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.flexShrink;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.padding;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.sizeOf;

/**
 * The annotated export end to end: {@code GET /ui/export} over the loopback transport has to
 * answer the shared envelope, its manifest has to ground the screen's button — route, text,
 * pixel bounds — and the annotated PNG has to exist on disk at the frame's size. The
 * {@code all=true} variant has to annotate at least as much as the interactive default, and
 * {@code format=base64} has to inline real bytes. Requests run on a background thread for the
 * same reason {@link AgentHttpScenario} documents: a client-thread step blocking on a request to
 * itself would deadlock the hop.
 */
@ClientScenario(
    name = "cloudlib.agentExport",
    group = "agenttools",
    tags = {"agenttools"},
    requiresWorld = false,
    hideGui = true,
    timeoutMs = 60_000,
    scenarioTimeoutMs = 120_000
)
public final class AgentExportScenario {

    private static final String buttonKey = "cloudlib.uitest.agentExportTarget";

    public void define(ScenarioBuilder build) {
        ExportProbe probe = new ExportProbe();
        build.guiScale(2).log("agentExport: GET /ui/export through the loopback transport")
                .openScreen(() -> new AgentExportScreen()).awaitScreen(AgentExportScreen.class)
                .checkScreen(AgentExportScreen.class).checkExists(Selectors.byKey(buttonKey))

                .action("start the agent server on an OS-chosen port", context -> probe.startServer())
                .check(
                    "the agent server is running",
                    AgentServers::isRunning,
                    () -> "running=" + AgentServers.isRunning()
                )

                .action("fire the export requests from a background thread", context -> probe.fireRequests())
                .waitUntil("the export responses are in", probe::finished)

                .check(
                    "the background thread completed without a transport failure",
                    () -> probe.failure == null,
                    () -> String.valueOf(probe.failure)
                )
                .check(
                    "the scene snapshot answers ok:true",
                    () -> envelopeOk(probe.scenes),
                    () -> describe(probe.scenes)
                )
                .check(
                    "the default export answers ok:true",
                    () -> envelopeOk(probe.interactive),
                    () -> describe(probe.interactive)
                )
                .check(
                    "the manifest grounds the button with its route, text and pixel bounds",
                    () -> buttonMarked(probe.interactive),
                    () -> describe(probe.interactive)
                )
                .check(
                    "the annotated PNG exists at the frame's size",
                    () -> imageWritten(probe.interactive),
                    () -> describe(probe.interactive)
                )
                .check(
                    "annotating everything covers at least the interactive marks",
                    () -> markCount(probe.all) >= markCount(probe.interactive) && markCount(probe.interactive) > 0,
                    () -> "interactive=" + markCount(probe.interactive) + " all=" + markCount(probe.all)
                )
                .check(
                    "format=base64 inlines the PNG bytes",
                    () -> base64Length(probe.base64) > 128,
                    () -> describe(probe.base64)
                )

                .teardown(() -> {
                    AgentServers.stop();
                    Minecraft.getInstance().setScreen(null);
                });
    }

    /** Whether the manifest carries a mark naming the button key, its label text and a real box. */
    private static boolean buttonMarked(@Nullable String body) {
        JsonObject mark = buttonMark(body);
        if (mark == null) return false;
        JsonElement text = mark.get("text");
        JsonObject pixel = mark.get("boundsPixel") instanceof JsonObject object ? object : null;
        return mark.get("n").getAsInt() >= 1
                && mark.get("route").getAsString().endsWith(buttonKey)
                && text != null
                && text.isJsonPrimitive()
                && text.getAsString().contains("press")
                && pixel != null
                && pixel.get("width").getAsInt() > 0
                && pixel.get("height").getAsInt() > 0;
    }

    /** Whether the manifest's image path exists and matches the reported frame size. */
    private static boolean imageWritten(@Nullable String body) {
        JsonObject data = data(body);
        if (data == null) return false;
        JsonObject image = data.get("image") instanceof JsonObject object ? object : null;
        JsonObject frame = data.get("frame") instanceof JsonObject object ? object : null;
        if (image == null || frame == null) return false;
        return Files.isRegularFile(Path.of(image.get("path").getAsString()))
                && image.get("width").getAsInt() == frame.get("pixelWidth").getAsInt()
                && image.get("height").getAsInt() == frame.get("pixelHeight").getAsInt();
    }

    private static @Nullable JsonObject buttonMark(@Nullable String body) {
        JsonObject data = data(body);
        JsonElement marks = data == null ? null : data.get("marks");
        if (!(marks instanceof JsonArray array)) return null;
        for (JsonElement element : array) {
            if (element instanceof JsonObject mark) {
                JsonElement key = mark.get("key");
                if (key != null && key.isJsonPrimitive() && buttonKey.equals(key.getAsString())) {
                    return mark;
                }
            }
        }
        return null;
    }

    private static int markCount(@Nullable String body) {
        JsonObject data = data(body);
        JsonElement count = data == null ? null : data.get("markCount");
        return count != null && count.isJsonPrimitive() ? count.getAsInt() : -1;
    }

    private static int base64Length(@Nullable String body) {
        JsonObject data = data(body);
        JsonObject image = data == null || !(data.get("image") instanceof JsonObject object) ? null : object;
        JsonElement base64 = image == null ? null : image.get("base64");
        return base64 != null && base64.isJsonPrimitive() ? base64.getAsString().length() : -1;
    }

    private static boolean envelopeOk(@Nullable String body) {
        JsonObject envelope = parse(body);
        if (envelope == null) return false;
        JsonElement schema = envelope.get("schema");
        JsonElement ok = envelope.get("ok");
        return schema != null
                && schema.isJsonPrimitive()
                && schema.getAsInt() == 1
                && ok != null
                && ok.isJsonPrimitive()
                && ok.getAsBoolean()
                && envelope.has("data");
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

    private static String describe(@Nullable String body) {
        if (body == null) return "no response";
        return body.length() <= 400 ? body : body.substring(0, 400) + "…";
    }

    /** The bound port and the three response bodies, handed between the client thread and the worker. */
    static final class ExportProbe {

        private volatile boolean finished;
        private volatile @Nullable String failure;
        private volatile @Nullable String scenes;
        private volatile @Nullable String interactive;
        private volatile @Nullable String all;
        private volatile @Nullable String base64;

        private static final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

        void startServer() {
            failure = null;
            try {
                AgentServers.start(0);
                if (AgentServerState.boundPort() <= 0) {
                    failure = "the agent server published no port";
                }
            } catch (RuntimeException e) {
                failure = "could not start the agent server: " + e;
            }
        }

        void fireRequests() {
            finished = false;
            Thread worker = new Thread(this::requestAll, "cloudlib-agent-scenario-export");
            worker.setDaemon(true);
            worker.start();
        }

        boolean finished() {
            return finished;
        }

        private void requestAll() {
            try {
                // the exports resolve against the snapshot /scenes publishes, so it goes first
                scenes = get("/scenes");
                interactive = get("/ui/export?scene=0");
                all = get("/ui/export?scene=0&all=true");
                base64 = get("/ui/export?scene=0&format=base64");
            } catch (Throwable t) {
                failure = "request failed: " + t;
            } finally {
                finished = true;
            }
        }

        private String get(String path) throws Exception {
            HttpRequest request = HttpRequest
                    .newBuilder(URI.create("http://127.0.0.1:" + AgentServerState.boundPort() + path))
                    .timeout(Duration.ofSeconds(10)).GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return response.body();
        }
    }

    /** One column holding one button, so the export has a known interactive element to ground. */
    static final class AgentExportScreen extends BasicScreen {

        AgentExportScreen() {
            ColumnWidget column = ColumnWidget.create(8);
            column.useStyle(UIStyle.of(alignItemsFlexStart(), padding(8), sizeOf(TaffyDimension.percent(1f))));
            ButtonWidget button = ButtonWidget.of("press me", () -> {});
            button.setKey(buttonKey);
            button.useStyle(UIStyle.of(sizeOf(140, 32), flexShrink(0)));
            column.addWidget(button);
            mainGroup().addWidget(column);
        }
    }
}
