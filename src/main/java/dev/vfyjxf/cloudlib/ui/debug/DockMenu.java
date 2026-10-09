package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;

import java.util.function.Consumer;

/** The dock-mode popup: one icon button per {@link DockMode}, centred in the card. */
final class DockMenu extends WidgetGroup<Widget> {

    DockMenu(Consumer<DockMode> setMode) {
        for (DockMode mode : DockMode.values()) {
            IconButton btn = new IconButton(DevToolsMenus.modeIcon(mode), () -> setMode.accept(mode), null);
            btn.useStyle(UIStyle.of(UIStyles.sizeOf(DebugTheme.toolSize, DebugTheme.toolSize), UIStyles.flexShrink(0)));
            addWidget(btn);
        }
        useStyle(
            UIStyle.of(
                UIStyles.positionAbsolute(),
                UIStyles.sizeOf(DevToolsMenus.dockMenuWidth, DevToolsMenus.dockMenuHeight),
                UIStyles.flexColumn(),
                UIStyles.alignItemsCenter(),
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
