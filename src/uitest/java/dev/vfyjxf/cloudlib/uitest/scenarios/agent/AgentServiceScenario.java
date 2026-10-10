package dev.vfyjxf.cloudlib.uitest.scenarios.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.ui.widget.ButtonWidget;
import dev.vfyjxf.cloudlib.ui.widget.ColumnWidget;
import dev.vfyjxf.cloudlib.uitest.agent.AgentResult;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServices;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import dev.vfyjxf.cloudlib.uitest.api.Selectors;
import dev.vfyjxf.taffy.style.TaffyDimension;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.alignItemsFlexStart;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.flexShrink;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.padding;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.sizeOf;

/**
 * The agent tool service driven in process: a real screen is opened, then {@code scenes()},
 * {@code uiTree()}, {@code uiInspect()} and {@code uiScreenshot()} are called straight on
 * {@link AgentServices#tools()} from the step's client thread, with every payload asserted.
 *
 * <p>This is the layer below the HTTP transport: it pins that the service reads the live scene
 * registry (the scene of the screen this scenario opened shows up in {@code scenes()}), that the
 * route the tree dump prints is the route {@code uiInspect} resolves, that the inspect dump really
 * carries geometry, a parent route and child routes, and that a {@code path}-mode screenshot writes
 * a non-empty file. The HTTP envelope is a separate scenario's business
 * ({@code scenario:cloudlib.agentHttp}) — nothing here goes through a socket.
 *
 * <p>The screen is built here rather than borrowed from a {@code @TestScreen}: only a local screen
 * gives this scenario a button with a key of its own and a fixed-size layout, which is what the
 * route and the geometry assertions are read against.
 */
@ClientScenario(
    name = "cloudlib.agentService",
    group = "agenttools",
    tags = {"agenttools"},
    requiresWorld = false,
    hideGui = true,
    timeoutMs = 30_000,
    scenarioTimeoutMs = 90_000
)
public final class AgentServiceScenario {

    private static final String buttonKey = "cloudlib.uitest.agentServiceTarget";

    public void define(ScenarioBuilder build) {
        Probe probe = new Probe();
        build.guiScale(2).log("agentService: call the agent tool service in process and assert its payloads")
                .openScreen(() -> new AgentServiceScreen(probe)).awaitScreen(AgentServiceScreen.class)
                .checkScreen(AgentServiceScreen.class).checkExists(Selectors.byKey(buttonKey))

                .action("call scenes() and locate the open screen's scene", context -> probe.readScenes())
                .check(
                    "scenes() succeeded",
                    () -> probe.scenes != null && probe.scenes.ok(),
                    () -> failure(probe.scenes)
                )
                .check(
                    "scenes() lists the open screen as a screen scene",
                    () -> probe.sceneIndex >= 0,
                    () -> "sceneIndex=" + probe.sceneIndex + " screenClass=" + AgentServiceScreen.class.getName()
                )

                .action("call uiTree() and find the button's route", context -> probe.readTree())
                .check("uiTree() succeeded", () -> probe.tree != null && probe.tree.ok(), () -> failure(probe.tree))
                .check(
                    "the tree contains the button route",
                    () -> probe.buttonRoute != null,
                    () -> "buttonRoute=" + probe.buttonRoute
                )

                .action("call uiInspect() on the button", context -> probe.readInspect())
                .check(
                    "uiInspect() succeeded",
                    () -> probe.inspect != null && probe.inspect.ok(),
                    () -> failure(probe.inspect)
                )
                .check(
                    "inspect resolves the same route the tree printed",
                    () -> probe.string(probe.inspect, "route") != null
                            && probe.string(probe.inspect, "route").equals(probe.buttonRoute),
                    () -> "route=" + probe.string(probe.inspect, "route") + " expected=" + probe.buttonRoute
                )
                .check(
                    "inspect reports the button type",
                    () -> "ButtonWidget".equals(probe.string(probe.inspect, "type")),
                    () -> "type=" + probe.string(probe.inspect, "type")
                )
                .check(
                    "inspect carries geometry with a positive size",
                    () -> probe.inspectedWidth() > 0 && probe.inspectedHeight() > 0,
                    () -> "absoluteBounds=" + probe.geometry()
                )
                .check(
                    "inspect carries a parentRoute",
                    () -> probe.string(probe.inspect, "parentRoute") != null,
                    () -> "parentRoute=" + probe.string(probe.inspect, "parentRoute")
                )
                .check(
                    "inspect carries a childRoutes array",
                    () -> probe.inspectField("childRoutes") instanceof JsonArray,
                    () -> "childRoutes=" + probe.inspectField("childRoutes")
                )

                .action("call uiScreenshot() in path mode", context -> probe.readScreenshot())
                .check(
                    "uiScreenshot() succeeded",
                    () -> probe.screenshot != null && probe.screenshot.ok(),
                    () -> failure(probe.screenshot)
                )
                .check(
                    "the screenshot file exists and is not empty",
                    () -> probe.shotIsNonEmpty(),
                    () -> "path=" + probe.string(probe.screenshot, "path") + " bytes=" + probe.shotBytes()
                )

                .teardown(() -> Minecraft.getInstance().setScreen(null));
    }

    /** A failure detail, or the fact that the call was never made. */
    private static String failure(@Nullable AgentResult result) {
        if (result == null) return "the call was never made";
        return result.ok() ? "ok" : result.errorCode() + ": " + result.errorMessage();
    }

    /** The button's pressed flag and every artifact the scenario's steps hand forward. */
    static final class Probe {

        private final boolean[] pressed = new boolean[1];

        private @Nullable AgentResult scenes;
        private @Nullable AgentResult tree;
        private @Nullable AgentResult inspect;
        private @Nullable AgentResult screenshot;
        private int sceneIndex = -1;
        private @Nullable String buttonRoute;

        /** Snapshots the live scenes and resolves this scenario's screen scene. */
        void readScenes() {
            scenes = AgentServices.tools().scenes();
            sceneIndex = -1;
            JsonObject data = data(scenes);
            if (data == null) return;
            JsonElement scenesElement = data.get("scenes");
            if (!(scenesElement instanceof JsonArray array)) return;
            for (JsonElement element : array) {
                if (!element.isJsonObject()) continue;
                JsonObject scene = element.getAsJsonObject();
                if (!"screen".equals(text(scene, "kind"))) continue;
                if (!AgentServiceScreen.class.getName().equals(text(scene, "screenClass"))) continue;
                JsonElement index = scene.get("index");
                if (index != null) sceneIndex = index.getAsInt();
                return;
            }
        }

        /** Dumps the scene's tree and walks it for the button's key. */
        void readTree() {
            buttonRoute = null;
            if (sceneIndex < 0) return;
            tree = AgentServices.tools().uiTree(sceneIndex, null, null);
            JsonObject data = data(tree);
            if (data == null) return;
            JsonElement root = data.get("root");
            if (root instanceof JsonObject rootObject) buttonRoute = routeOf(rootObject, buttonKey);
        }

        /** Inspects the button at the route the tree printed. */
        void readInspect() {
            if (sceneIndex < 0 || buttonRoute == null) return;
            inspect = AgentServices.tools().uiInspect(sceneIndex, buttonRoute);
        }

        /** Captures the whole frame under the agent output directory. */
        void readScreenshot() {
            screenshot = AgentServices.tools().uiScreenshot(sceneIndex, null, 0, "path");
        }

        /** One member of the inspect payload, or {@code null} when there is none. */
        @Nullable
        JsonElement inspectField(String member) {
            JsonObject data = data(inspect);
            return data == null ? null : data.get(member);
        }

        /** A string member of the inspect payload, or {@code null}. */
        @Nullable
        String string(@Nullable AgentResult result, String member) {
            JsonObject data = data(result);
            return data == null ? null : text(data, member);
        }

        /** The inspected element's absolute width, or {@code 0}. */
        int inspectedWidth() {
            return geometryMember("width");
        }

        /** The inspected element's absolute height, or {@code 0}. */
        int inspectedHeight() {
            return geometryMember("height");
        }

        /** The observed absolute bounds, for a failure's detail. */
        String geometry() {
            JsonObject data = data(inspect);
            if (data == null) return "none";
            JsonElement geometry = data.get("geometry");
            if (!(geometry instanceof JsonObject object)) return String.valueOf(geometry);
            return String.valueOf(object.get("absoluteBounds"));
        }

        /** Whether the screenshot's file exists and holds at least one byte. */
        boolean shotIsNonEmpty() {
            return shotBytes() > 0;
        }

        /** The screenshot's size on disk, or {@code -1} when there is no readable file. */
        long shotBytes() {
            JsonObject data = data(screenshot);
            if (data == null) return -1L;
            String path = text(data, "path");
            if (path == null) return -1L;
            Path file = Path.of(path);
            try {
                return Files.isRegularFile(file) ? Files.size(file) : -1L;
            } catch (IOException e) {
                return -1L;
            }
        }

        private int geometryMember(String member) {
            JsonObject data = data(inspect);
            if (data == null) return 0;
            JsonElement geometry = data.get("geometry");
            if (!(geometry instanceof JsonObject geometryObject)) return 0;
            JsonElement bounds = geometryObject.get("absoluteBounds");
            if (!(bounds instanceof JsonObject boundsObject)) return 0;
            JsonElement value = boundsObject.get(member);
            return value == null ? 0 : value.getAsInt();
        }
    }

    /** The payload of a successful call, or {@code null}. */
    private static @Nullable JsonObject data(@Nullable AgentResult result) {
        return result == null ? null : result.data();
    }

    /** A string member, or {@code null} when it is absent or JSON null. */
    private static @Nullable String text(JsonObject object, String member) {
        JsonElement value = object.get(member);
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) return null;
        return value.getAsString();
    }

    /** The route of the node carrying {@code key}, or {@code null}. */
    private static @Nullable String routeOf(JsonObject node, String key) {
        if (key.equals(text(node, "key"))) return text(node, "route");
        JsonElement children = node.get("children");
        if (children instanceof JsonArray array) {
            for (JsonElement child : array) {
                if (!child.isJsonObject()) continue;
                String found = routeOf(child.getAsJsonObject(), key);
                if (found != null) return found;
            }
        }
        return null;
    }

    /** One column holding one fixed-size button, so the tree is short and its route is stable. */
    static final class AgentServiceScreen extends BasicScreen {

        AgentServiceScreen(Probe probe) {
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
