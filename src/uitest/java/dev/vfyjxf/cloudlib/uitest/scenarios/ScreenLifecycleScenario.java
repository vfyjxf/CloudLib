package dev.vfyjxf.cloudlib.uitest.scenarios;

import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.ui.widget.ColumnWidget;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import dev.vfyjxf.cloudlib.uitest.api.Scenes;
import dev.vfyjxf.taffy.style.TaffyDimension;
import net.minecraft.client.Minecraft;

import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.alignItemsFlexStart;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.flexShrink;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.padding;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.sizeOf;

/**
 * The teardown contract: closing a {@code BasicScreen} destroys its scene, and everything the scene
 * owned goes with it.
 *
 * <p>Two facts make the assertions non-trivial. First, only {@code onClose} reaches
 * {@code scene.destroy()} — {@code Minecraft.setScreen(null)} calls {@code removed()}, which
 * detaches overlays and stops there — so the scenario closes the screen through its own hook
 * instead of the ordinary {@code closeScreen} step. Second, nothing in CloudLib asserts any of
 * this: there is no leak detector, and a listener that outlived its widget is invisible until it
 * fires. The scenario therefore holds three observables that only a real destroy produces: the
 * scene leaving {@code Scene.liveScenes()}, the widget's node id being gone, and a tick listener
 * that no longer fires when the widget is ticked directly.
 *
 * <p>The listener check is deliberately direct: the widget is ticked by hand both before and after
 * the close, so the same call is observed to work and then to do nothing. A scene-level input event
 * would not do, because after destruction there is no path to the widget anyway.
 */
@ClientScenario(
    name = "cloudlib.screenLifecycle",
    group = "suite",
    tags = {"suite"},
    requiresWorld = false,
    hideGui = true,
    timeoutMs = 30_000,
    scenarioTimeoutMs = 90_000
)
public final class ScreenLifecycleScenario {

    private static final String probeKey = "cloudlib.uitest.lifecycleProbe";

    public void define(ScenarioBuilder build) {
        LifecycleState state = new LifecycleState();
        build.guiScale(2).log("screenLifecycle: closing a BasicScreen destroys the scene and its listeners")
                .openScreen(() -> new LifecycleScreen(state)).awaitScreen(LifecycleScreen.class)
                .check(
                    "the open screen owns the captured scene",
                    () -> Scenes.sceneOf(Minecraft.getInstance().screen) == state.scene
                ).check("the scene is in the live set", () -> Scene.liveScenes().contains(state.scene))
                .check("the probe widget is mounted", () -> state.probe.lifecycle().mounted())
                .check("the probe widget has a node id while mounted", () -> state.probe.nodeId() != null)
                .check("the tick listener fires while mounted", () -> {
                    int before = state.ticks[0];
                    state.probe.tick();
                    return state.ticks[0] == before + 1;
                })

                .action("close the screen through its own close hook", context -> state.screen.onClose())

                .waitUntil("the scene is destroyed", () -> state.scene.root().lifecycle().destroyed())
                .check("the scene root is destroyed", () -> state.scene.root().lifecycle().destroyed())
                .check("the scene left the live set", () -> !Scene.liveScenes().contains(state.scene))
                .check("the close hook unset the screen", () -> Minecraft.getInstance().screen == null)
                .check("the probe widget is destroyed", () -> state.probe.lifecycle().destroyed())
                .check("the probe widget lost its parent", () -> state.probe.parent() == null)
                .check("the probe widget lost its key", () -> state.probe.key() == null)
                .check("the probe widget lost its node id", () -> nodeIdGone(state.probe))
                .check("the tick listener was cleared with the widget", () -> {
                    int before = state.ticks[0];
                    state.probe.tick();
                    return state.ticks[0] == before;
                }).teardown(() -> Minecraft.getInstance().setScreen(null));
    }

    /** Whether reading the widget's node id now fails, which is what a destroyed widget does. */
    private static boolean nodeIdGone(Widget widget) {
        try {
            widget.nodeId();
            return false;
        } catch (RuntimeException expected) {
            return true;
        }
    }

    /** The screen, its scene and its probe widget, captured so the scenario can keep asking. */
    static final class LifecycleState {

        private final int[] ticks = new int[1];

        private Scene scene;

        private Widget probe;

        private BasicScreen screen;
    }

    /** One column holding one probe widget whose tick listener the scenario counts. */
    static final class LifecycleScreen extends BasicScreen {

        LifecycleScreen(LifecycleState state) {
            ColumnWidget column = ColumnWidget.create(8);
            column.useStyle(UIStyle.of(alignItemsFlexStart(), padding(8), sizeOf(TaffyDimension.percent(1f))));
            Widget probe = new Widget();
            probe.setKey(probeKey);
            probe.useStyle(UIStyle.of(sizeOf(160, 20), flexShrink(0)));
            probe.onTick(() -> state.ticks[0]++);
            column.addWidget(probe);
            mainGroup().addWidget(column);
            state.probe = probe;
            state.screen = this;
            state.scene = scene();
        }
    }
}
