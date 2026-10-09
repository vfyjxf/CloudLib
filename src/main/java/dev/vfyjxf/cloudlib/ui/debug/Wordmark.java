package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import dev.vfyjxf.taffy.geometry.FloatSize;

/**
 * The "DevTools" wordmark followed by the accent logo mark. Self-measuring,
 * and hidden by the toolbar once the bar gets too narrow to spare the room.
 */
final class Wordmark extends Widget {

    private final UIStyle visibleStyle;
    private boolean shown = true;

    Wordmark() {
        visibleStyle = UIStyle.of(UIStyles.flexShrink(0), UIStyles.flexGrow(0));
        onMount(
            (scene, context, handle) -> scene.layoutTree().setMeasureFunc(
                nodeId(),
                (style, availableSpace) -> new FloatSize(
                    context.font().width(ToolBar.wordmarkText) + ToolBar.wordmarkGap + ToolBar.logoSize,
                    DebugTheme.toolbarHeight
                )
            )
        );
        useStyle(visibleStyle);
    }

    boolean shown() {
        return shown;
    }

    void setShown(boolean shown) {
        if (this.shown == shown) return;
        this.shown = shown;
        useStyle(visibleStyle.with(shown ? UIStyles.displayFlex() : UIStyles.displayNone()));
        setVisible(shown);
    }

    @Override
    protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
        var font = context().font();
        canvas.drawString(
            ToolBar.wordmarkText,
            0,
            DebugTheme.textY(DebugTheme.toolbarHeight, font.lineHeight),
            DebugTheme.ink(style(), DebugTheme.textVar),
            false
        );
        int dotY = (DebugTheme.toolbarHeight - ToolBar.logoSize) / 2;
        canvas.fill(
            font.width(ToolBar.wordmarkText) + ToolBar.wordmarkGap,
            dotY,
            ToolBar.logoSize,
            ToolBar.logoSize,
            DebugTheme.ink(style(), DebugTheme.accentVar)
        );
    }
}
