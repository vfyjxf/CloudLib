package dev.vfyjxf.cloudlib.uitest.scenarios.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.debug.DebugOverlay;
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
 * The in-game picker: arming it, picking a known button with the scripted pointer, and the pick
 * artifact the service publishes.
 *
 * <p><b>The click selects, it does not press.</b> While the picker is armed the scene routes pointer
 * input to its debug overlay first, and that overlay consumes the click to select the element under
 * the pointer ({@code DebugOverlayImpl.mouseClicked}). The button's own callback must therefore
 * never fire — that is asserted before and after the click, and it is what distinguishes a pick from
 * a real press. The button sits at the top-left, clear of the floating DevTools panel the arming
 * opens on the right.
 *
 * <p>The picker arms only for scenes hosted by a screen, and it disarms itself on the first pick, so
 * the scenario polls {@code pickerStatus()} for a pick newer than the one that existed before arming
 * — a leftover from an earlier DevTools session is never mistaken for this scenario's pick. The
 * route the pick reports is compared against the route the tree dump prints for the same button, so
 * the picker's route is pinned to the service's route grammar rather than to a literal.
 *
 * <p>The second half pins the {@code stoppedReason} contract: a pick reports {@code "picked"},
 * re-arming clears the reason, and dropping inspect mode without a selection — what ESC and a click
 * on empty space both do — is noticed by the tick watcher and reported as {@code "disarmed"} instead
 * of leaving the picker armed forever.
 */
@ClientScenario(
    name = "cloudlib.agentPicker",
    group = "agenttools",
    tags = {"agenttools"},
    requiresWorld = false,
    hideGui = true,
    timeoutMs = 60_000,
    scenarioTimeoutMs = 120_000
)
public final class AgentPickerScenario {

    private static final String buttonKey = "cloudlib.uitest.agentPickerTarget";

    public void define(ScenarioBuilder build) {
        PickerProbe probe = new PickerProbe();
        build.guiScale(2).log("agentPicker: arm the element picker, pick the button and assert the artifact")
                .openScreen(() -> new AgentPickerScreen(probe)).awaitScreen(AgentPickerScreen.class)
                .checkScreen(AgentPickerScreen.class).checkExists(Selectors.byKey(buttonKey))

                .action("call scenes() and locate the open screen's scene", context -> probe.readScenes())
                .check(
                    "scenes() succeeded",
                    () -> probe.scenes != null && probe.scenes.ok(),
                    () -> failure(probe.scenes)
                ).action("call uiTree() and find the button's route", context -> probe.readTree())
                .check(
                    "the tree contains the button route",
                    () -> probe.buttonRoute != null,
                    () -> "buttonRoute=" + probe.buttonRoute
                )

                .action("arm the picker", context -> probe.armPicker())
                .check(
                    "pickerStart() succeeded",
                    () -> probe.startResult != null && probe.startResult.ok(),
                    () -> failure(probe.startResult)
                )
                .check(
                    "the picker watches the open screen's scene",
                    () -> probe.watchedScenes > 0,
                    () -> "watchedScenes=" + probe.watchedScenes
                )

                .hover(Selectors.byKey(buttonKey))
                .check(
                    "hovering under the picker does not press the button",
                    () -> !probe.pressed[0],
                    () -> "pressed=" + probe.pressed[0]
                ).click(Selectors.byKey(buttonKey))
                .check(
                    "the picker consumed the click instead of pressing the button",
                    () -> !probe.pressed[0],
                    () -> "pressed=" + probe.pressed[0]
                )

                .waitUntil("the picker publishes a fresh pick", probe::pollPick)
                .check(
                    "the pick reports the button type",
                    () -> "ButtonWidget".equals(probe.pickMember("type")),
                    () -> "type=" + probe.pickMember("type")
                )
                .check(
                    "the pick reports the button's route",
                    () -> probe.buttonRoute != null && probe.buttonRoute.equals(probe.pickMember("route")),
                    () -> "route=" + probe.pickMember("route") + " expected=" + probe.buttonRoute
                )
                .check(
                    "the pick's crop exists and is not empty",
                    () -> probe.pickShotBytes() > 0,
                    () -> "screenshotPath=" + probe.pickMember("screenshotPath") + " bytes=" + probe.pickShotBytes()
                )
                .check(
                    "the pick is why the picker stopped",
                    () -> "picked".equals(probe.stoppedReason()),
                    () -> "stoppedReason=" + probe.stoppedReason()
                )

                .action("re-arm the picker", context -> probe.rearm())
                .check(
                    "re-arming clears the stopped reason",
                    () -> probe.stoppedReason() == null,
                    () -> "stoppedReason=" + probe.stoppedReason()
                ).action("drop inspect mode the way ESC does", context -> probe.disarmAsEscape())
                .waitUntil("the watcher notices the selection-less exit", probe::pollDisarmed)
                .check(
                    "the picker reports the disarm instead of staying armed forever",
                    () -> "disarmed".equals(probe.disarmedReason),
                    () -> "stoppedReason=" + probe.disarmedReason
                )

                .teardown(() -> {
                    AgentServices.tools().pickerCancel();
                    Minecraft.getInstance().setScreen(null);
                });
    }

    /** A failure detail, or the fact that the call was never made. */
    private static String failure(@Nullable AgentResult result) {
        if (result == null) return "the call was never made";
        return result.ok() ? "ok" : result.errorCode() + ": " + result.errorMessage();
    }

    /** The button's pressed flag and the picker's state across the scenario's steps. */
    static final class PickerProbe {

        private final boolean[] pressed = new boolean[1];

        private @Nullable AgentResult scenes;
        private @Nullable AgentResult startResult;
        private int sceneIndex = -1;
        private @Nullable String buttonRoute;
        private int watchedScenes = -1;
        private long baselinePickAt = Long.MIN_VALUE;
        private @Nullable JsonObject pick;
        private @Nullable String disarmedReason;

        /** Snapshots the live scenes and resolves this scenario's screen scene. */
        void readScenes() {
            scenes = AgentServices.tools().scenes();
            sceneIndex = -1;
            JsonObject data = scenes == null ? null : scenes.data();
            JsonElement scenesElement = data == null ? null : data.get("scenes");
            if (!(scenesElement instanceof JsonArray array)) return;
            for (JsonElement element : array) {
                if (!element.isJsonObject()) continue;
                JsonObject scene = element.getAsJsonObject();
                if (!"screen".equals(text(scene, "kind"))) continue;
                if (!AgentPickerScreen.class.getName().equals(text(scene, "screenClass"))) continue;
                JsonElement index = scene.get("index");
                if (index != null) sceneIndex = index.getAsInt();
                return;
            }
        }

        /** Dumps the scene's tree and walks it for the button's key. */
        void readTree() {
            buttonRoute = null;
            if (sceneIndex < 0) return;
            AgentResult tree = AgentServices.tools().uiTree(sceneIndex, null, null);
            JsonObject data = tree.data();
            if (data == null) return;
            JsonElement root = data.get("root");
            if (root instanceof JsonObject rootObject) buttonRoute = routeOf(rootObject, buttonKey);
        }

        /** Arms the picker, remembering the pick that already existed so a stale one cannot pass. */
        void armPicker() {
            baselinePickAt = pickAt(AgentServices.tools().pickerStatus());
            startResult = AgentServices.tools().pickerStart();
            watchedScenes = watchedCount(startResult);
        }

        /** Arms again after the first pick disarmed the picker. */
        void rearm() {
            disarmedReason = null;
            startResult = AgentServices.tools().pickerStart();
        }

        /** The current {@code stoppedReason}, or {@code null} while armed. */
        @Nullable
        String stoppedReason() {
            AgentResult status = AgentServices.tools().pickerStatus();
            JsonObject data = status == null ? null : status.data();
            return data == null ? null : text(data, "stoppedReason");
        }

        /**
         * What ESC does while the picker is armed: inspect mode drops on the overlay without a
         * selection. Driving the overlay directly keeps the scenario off the input queue's timing.
         */
        void disarmAsEscape() {
            for (Scene scene : Scene.liveScenes()) {
                DebugOverlay overlay = scene.debugOverlay();
                if (overlay != null && overlay.inspectMode()) {
                    overlay.setInspectMode(false);
                }
            }
        }

        /** Polls the picker until it reports the selection-less exit. */
        boolean pollDisarmed() {
            if (disarmedReason != null) return true;
            AgentResult status = AgentServices.tools().pickerStatus();
            JsonObject data = status == null ? null : status.data();
            if (data == null) return false;
            JsonElement active = data.get("active");
            if (active != null && active.isJsonPrimitive() && active.getAsBoolean()) return false;
            String reason = text(data, "stoppedReason");
            if (reason == null) return false;
            disarmedReason = reason;
            return true;
        }

        /** Polls the picker, latching the first pick newer than the pre-arming baseline. */
        boolean pollPick() {
            if (pick != null) return true;
            AgentResult status = AgentServices.tools().pickerStatus();
            JsonObject candidate = lastPick(status);
            if (candidate == null) return false;
            if (pickAt(status) == baselinePickAt) return false;
            pick = candidate;
            return true;
        }

        /** A string member of the pick artifact, or {@code null}. */
        @Nullable
        String pickMember(String member) {
            return pick == null ? null : text(pick, member);
        }

        /** The pick's crop size on disk, or {@code -1} when there is no readable file. */
        long pickShotBytes() {
            String path = pickMember("screenshotPath");
            if (path == null) return -1L;
            Path file = Path.of(path);
            try {
                return Files.isRegularFile(file) ? Files.size(file) : -1L;
            } catch (IOException e) {
                return -1L;
            }
        }

        private static int watchedCount(@Nullable AgentResult status) {
            JsonObject data = status == null ? null : status.data();
            JsonElement watched = data == null ? null : data.get("watchedScenes");
            return watched instanceof JsonArray array ? array.size() : -1;
        }

        private static @Nullable JsonObject lastPick(@Nullable AgentResult status) {
            JsonObject data = status == null ? null : status.data();
            JsonElement lastPick = data == null ? null : data.get("lastPick");
            return lastPick instanceof JsonObject object ? object : null;
        }

        private static long pickAt(@Nullable AgentResult status) {
            JsonObject pick = lastPick(status);
            JsonElement atMs = pick == null ? null : pick.get("atMs");
            return atMs == null || !atMs.isJsonPrimitive() ? Long.MIN_VALUE : atMs.getAsLong();
        }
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

    /**
     * One column holding one button at the top-left, clear of the DevTools panel that arming opens
     * on the right, so the click reaches the picker's element rather than the panel.
     */
    static final class AgentPickerScreen extends BasicScreen {

        AgentPickerScreen(PickerProbe probe) {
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
