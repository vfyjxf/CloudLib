package dev.vfyjxf.cloudlib.uitest.scenarios;

import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.ui.widget.ColumnWidget;
import dev.vfyjxf.cloudlib.ui.widget.TextFieldWidget;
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
 * The typing path: a focused text field receives one character per step through the driver's
 * {@code charTyped} seam, the field's value is asserted, and a crop of the field reaches the
 * capture pipeline.
 *
 * <p>Typing is the path where the pointer seams do not help at all: a character goes to whatever the
 * scene has focused, so the scenario has to take focus first — which is exactly the contract a
 * widget author has to get right. The HUD is hidden for the same reason as in the click scenario:
 * the vanilla HUD's exclusion struts would otherwise move the widget with the world.
 */
@ClientScenario(
    name = "cloudlib.typeAndCapture",
    group = "smoke",
    tags = {"smoke"},
    requiresWorld = false,
    hideGui = true,
    timeoutMs = 30_000,
    scenarioTimeoutMs = 90_000
)
public final class TypeAndCaptureScenario {

    private static final String fieldKey = "cloudlib.uitest.textField";

    public void define(ScenarioBuilder build) {
        TextFieldWidget[] field = new TextFieldWidget[1];
        build.guiScale(2).log("typeAndCapture: focus a text field, type through the driver, crop the element")
                .openScreen(() -> new TypeScreen(field)).awaitScreen(TypeScreen.class)
                .checkExists(Selectors.byKey(fieldKey)).checkClass(Selectors.byKey(fieldKey), TextFieldWidget.class)
                .checkEquals("the field starts empty", "", () -> field[0].text()).focus(Selectors.byKey(fieldKey))
                .checkFocused(Selectors.byKey(fieldKey)).type("hello")
                .checkEquals("the field holds what was typed", "hello", () -> field[0].text())
                .screenshotElement(Selectors.byKey(fieldKey), "field").checkCaptured("field")
                .teardown(() -> Minecraft.getInstance().setScreen(null));
    }

    /** One column holding one text field with a fixed size, so the crop is a stable rectangle. */
    static final class TypeScreen extends BasicScreen {

        TypeScreen(TextFieldWidget[] field) {
            ColumnWidget column = ColumnWidget.create(8);
            column.useStyle(UIStyle.of(alignItemsFlexStart(), padding(8), sizeOf(TaffyDimension.percent(1f))));
            TextFieldWidget textField = TextFieldWidget.create();
            textField.setKey(fieldKey);
            textField.useStyle(UIStyle.of(sizeOf(200, 24), flexShrink(0)));
            field[0] = textField;
            column.addWidget(textField);
            mainGroup().addWidget(column);
        }
    }
}
