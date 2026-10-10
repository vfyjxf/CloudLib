package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import dev.vfyjxf.cloudlib.ui.widget.ButtonWidget;

import java.util.function.Consumer;

/** The gui-scale popup: an {@code Auto} row followed by the four fixed scales. */
final class ScaleMenu extends WidgetGroup<Widget> {

    ScaleMenu(Consumer<Integer> setScale) {
        String[] labels = {"Auto", "1", "2", "3", "4"};
        int[] values = {0, 1, 2, 3, 4};
        for (int i = 0; i < labels.length; i++) {
            int value = values[i];
            ButtonWidget btn = ButtonWidget.of(labels[i], () -> setScale.accept(value));
            DevToolsMenus.styleMenuItem(btn);
            addWidget(btn);
        }
        useStyle(
            UIStyle.of(
                UIStyles.positionAbsolute(),
                UIStyles.sizeOf(DevToolsMenus.valueMenuWidth, DevToolsMenus.scaleMenuHeight),
                UIStyles.flexColumn(),
                UIStyles.padding(DebugTheme.padCard),
                UIStyles.rowGap(DebugTheme.gapTool)
            )
        );
    }

    @Override
    protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
        DevToolsMenus.paintPopup(style(), canvas, width(), height());
    }
}
