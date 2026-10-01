package dev.vfyjxf.cloudlib.uitest.scenarios;

import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.ui.widget.ButtonWidget;
import dev.vfyjxf.cloudlib.ui.widget.ColumnWidget;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import dev.vfyjxf.cloudlib.uitest.api.Selectors;
import dev.vfyjxf.taffy.style.TaffyDimension;
import net.minecraft.client.Minecraft;

import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.alignItemsFlexStart;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.flexShrink;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.padding;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.sizeOf;

/**
 * The click path: a screen with one ready-made button, resolved by selector, hovered and clicked by
 * the scripted pointer, with the callback and the resulting widget tree both asserted.
 *
 * <p>The screen is built here rather than taken from a {@code @TestScreen} class: only three of the
 * dev screens are annotated, the scan keeps whichever it sees last, and their buttons print instead
 * of leaving a fact to assert. A local screen also pins the tree the baseline is recorded from.
 *
 * <p>This scenario does not need a world ({@code requiresWorld = false}), so running it alone skips
 * world creation entirely; in the smoke group it runs against the world bootSmoke created. The HUD
 * is hidden either way, because CloudLib lays the scene out inside insets that keep the vanilla HUD
 * clear — so with the HUD up the pinned tree would depend on whether a world happened to be loaded,
 * and on lives, hunger and the selected slot.
 */
@ClientScenario(
    name = "cloudlib.widgetClick",
    group = "smoke",
    tags = {"smoke"},
    requiresWorld = false,
    hideGui = true,
    timeoutMs = 30_000,
    scenarioTimeoutMs = 90_000
)
public final class WidgetClickScenario {

    private static final String buttonKey = "cloudlib.uitest.clickTarget";

    public void define(ScenarioBuilder build) {
        boolean[] pressed = new boolean[1];
        build.guiScale(2).log("widgetClick: hover, click and assert a button's callback and tree")
                .openScreen(() -> new ClickScreen(pressed)).awaitScreen(ClickScreen.class)
                .checkScreen(ClickScreen.class).checkExists(Selectors.byKey(buttonKey))
                .checkCount(Selectors.byKey(buttonKey), 1).checkClass(Selectors.byKey(buttonKey), ButtonWidget.class)
                .check("the callback has not fired yet", () -> !pressed[0]).hover(Selectors.byKey(buttonKey))
                .checkHovered(Selectors.byKey(buttonKey)).click(Selectors.byKey(buttonKey))
                .check("the button callback fired", () -> pressed[0])
                .screenshotElement(Selectors.byKey(buttonKey), "button").checkCaptured("button")
                // re-hover before the tree: the baseline is the button's hovered form, and hover is
                // event-driven state (Scene recomputes it inside mouseMoved), so a run whose frames
                // stretch can reach the snapshot with the pointer's hover already dropped. Asserting on
                // event-driven state means putting the pointer back on it, not assuming it survived.
                .hover(Selectors.byKey(buttonKey)).assertTree().teardown(() -> Minecraft.getInstance().setScreen(null));
    }

    /** One column holding one fixed-size button, so the tree is short and its layout is stable. */
    static final class ClickScreen extends BasicScreen {

        ClickScreen(boolean[] pressed) {
            ColumnWidget column = ColumnWidget.create(8);
            column.useStyle(UIStyle.of(alignItemsFlexStart(), padding(8), sizeOf(TaffyDimension.percent(1f))));
            ButtonWidget button = ButtonWidget.of("press me", () -> pressed[0] = true);
            button.setKey(buttonKey);
            button.useStyle(UIStyle.of(sizeOf(140, 32), flexShrink(0)));
            column.addWidget(button);
            mainGroup().addWidget(column);
        }
    }
}
