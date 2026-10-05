package dev.vfyjxf.cloudlib.uitest.scenarios.agent;

import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.debug.DebugOverlay;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.ui.widget.ButtonWidget;
import dev.vfyjxf.cloudlib.ui.widget.ColumnWidget;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import dev.vfyjxf.cloudlib.uitest.api.Scenes;
import dev.vfyjxf.cloudlib.uitest.api.Selectors;
import dev.vfyjxf.cloudlib.uitest.api.TestContext;
import dev.vfyjxf.taffy.style.TaffyDimension;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.alignItemsFlexStart;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.padding;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.sizeOf;

/**
 * Captures the DevTools window in its two working states — freshly opened, and with a selection
 * populating the details view — so a restyle has before/after frames and the window's presence
 * stays covered by a real run. The inspected screen keeps a two-level tree so the tree view has
 * something to show.
 */
@ClientScenario(
    name = "cloudlib.devtoolsSnapshot",
    group = "agenttools",
    tags = {"agenttools", "devtools"},
    requiresWorld = false,
    hideGui = true,
    timeoutMs = 30_000,
    scenarioTimeoutMs = 90_000
)
public final class DevtoolsSnapshotScenario {

    private static final String primary = "cloudlib.devtools.primary";
    private static final String secondary = "cloudlib.devtools.secondary";

    public void define(ScenarioBuilder build) {
        build.guiScale(2).log("devtoolsSnapshot: open DevTools, capture empty and selected states")
                .openScreen(ProbeScreen::new).awaitScreen(ProbeScreen.class).checkScreen(ProbeScreen.class)
                .action("open the dev overlay", DevtoolsSnapshotScenario::openOverlay)
                .check("the overlay reports itself open", () -> overlay().isOpen()).frames(30)
                .screenshot("devtoolsOpen")
                .action("select the secondary button", DevtoolsSnapshotScenario::selectSecondary).frames(30)
                .screenshot("devtoolsSelected")
                .teardown(() -> build.action("close the overlay and the probe screen", context -> {
                    Screen current = Minecraft.getInstance().screen;
                    if (current instanceof ProbeScreen probe) {
                        Scenes.sceneOf(probe).debugOverlay().close();
                    }
                    Minecraft.getInstance().setScreen(null);
                }));
    }

    private static DebugOverlay overlay() {
        Screen screen = Minecraft.getInstance().screen;
        return Scenes.sceneOf(screen).debugOverlay();
    }

    private static void openOverlay(TestContext context) {
        overlay().open();
    }

    private static void selectSecondary(TestContext context) {
        Widget widget = context.single(Selectors.byKey(secondary));
        overlay().select(widget);
    }

    /** A two-level column tree: three buttons so the element tree and details view have content. */
    static final class ProbeScreen extends BasicScreen {
        ProbeScreen() {
            ColumnWidget column = ColumnWidget.create(8);
            column.useStyle(UIStyle.of(alignItemsFlexStart(), padding(8), sizeOf(TaffyDimension.percent(1f))));
            ButtonWidget first = ButtonWidget.of("primary action", () -> {});
            first.setKey(primary);
            first.useStyle(UIStyle.of(sizeOf(150, 32)));
            ButtonWidget second = ButtonWidget.of("secondary action", () -> {});
            second.setKey(secondary);
            second.useStyle(UIStyle.of(sizeOf(150, 32)));
            ButtonWidget third = ButtonWidget.of("tertiary", () -> {});
            third.useStyle(UIStyle.of(sizeOf(150, 32)));
            column.addWidget(first);
            column.addWidget(second);
            column.addWidget(third);
            mainGroup().addWidget(column);
        }
    }
}
