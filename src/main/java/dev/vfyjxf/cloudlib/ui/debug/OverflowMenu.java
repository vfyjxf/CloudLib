package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.math.Pos;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;

import java.util.List;

/**
 * Overflow menu shown when the title bar is too narrow for all tools.
 */
final class OverflowMenu extends WidgetGroup<Widget> {

    private static final int overflowMenuWidth = DebugTheme.toolSize + 2 * DebugTheme.padCard;

    private final List<Tool> allTools;
    private final DockLayout dockLayout;
    private Pos pos = Pos.origin;
    private int itemCount;

    OverflowMenu(List<Tool> allTools, DockLayout dockLayout) {
        this.allTools = allTools;
        this.dockLayout = dockLayout;
        for (Tool t : allTools) addWidget(t.overflow);
        setVisible(false);
    }

    void setTools(List<Tool> hidden) {
        int count = 0;
        for (Tool t : allTools) {
            boolean shown = hidden.contains(t);
            t.setOverflowVisible(shown);
            if (shown) count++;
        }
        itemCount = count;
        if (count == 0) {
            setVisible(false);
            return;
        }
        if (visible()) applyStyle();
    }

    void setPosition(Pos pos) {
        this.pos = pos;
        applyStyle();
    }

    private void applyStyle() {
        int h = itemCount * DebugTheme.toolSize
                + Math.max(0, itemCount - 1) * DebugTheme.gapTool
                + 2 * DebugTheme.padCard;
        useStyle(
            UIStyle.of(
                UIStyles.positionAbsolute(),
                UIStyles.insetLeft(DevToolsMenus.clampMenuX(dockLayout, pos.x(), overflowMenuWidth)),
                UIStyles.insetTop(DevToolsMenus.clampMenuY(dockLayout, pos.y() + DebugTheme.toolSize, h)),
                UIStyles.sizeOf(overflowMenuWidth, h),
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
