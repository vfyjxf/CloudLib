package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.event.EventDispatch;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;

import java.util.function.Supplier;

/**
 * Small text button (used for the zoom and gui-scale values).
 */
final class TextIconButton extends Widget {

    private final Supplier<String> labelSupplier;
    private String label;

    TextIconButton(Runnable action, Supplier<String> labelSupplier) {
        this.labelSupplier = labelSupplier;
        sync();
        onMouseClick((input, clickCount, context) -> {
            action.run();
            context.consume();
            return EventDispatch.consumed;
        });
    }

    void sync() {
        this.label = labelSupplier.get();
    }

    @Override
    protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
        int w = width();
        int h = height();
        boolean hovered = isMouseOver(mouseX, mouseY);
        ToolChip.paintFace(style(), canvas, w, h, hovered, false);
        var font = context().font();
        int tw = font.width(label);
        int tx = (w - tw) / 2;
        int ty = DebugTheme.textY(h, font.lineHeight);
        canvas.drawString(label, tx, ty, DebugTheme.ink(style(), DebugTheme.textVar), false);
    }
}
