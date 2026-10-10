package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import dev.vfyjxf.cloudlib.ui.widget.ButtonWidget;

import java.util.function.Consumer;

/** The overlay zoom popup: one row per {@code DebugOverlayImpl.zoomLevels} step. */
final class ZoomMenu extends WidgetGroup<Widget> {

    ZoomMenu(Consumer<Float> setZoom) {
        for (float value : DebugOverlayImpl.zoomLevels) {
            String label = Float.toString(value).replaceAll("\\.0$", "") + "x";
            ButtonWidget btn = ButtonWidget.of(label, () -> setZoom.accept(value));
            DevToolsMenus.styleMenuItem(btn);
            addWidget(btn);
        }
        useStyle(
            UIStyle.of(
                UIStyles.positionAbsolute(),
                UIStyles.sizeOf(DevToolsMenus.valueMenuWidth, DevToolsMenus.zoomMenuHeight),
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
