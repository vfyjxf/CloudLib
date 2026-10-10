package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.event.EventDispatch;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import org.jspecify.annotations.Nullable;

import java.util.function.BooleanSupplier;

/**
 * Vector-icon tool button: a transparent chip that takes an accent wash while
 * hovered and a ringed accent wash while toggled, and tints its {@link DevIcons}
 * glyph to stay legible on either — {@code textDimVar} at rest, {@code textVar}
 * under the pointer and while toggled, {@code closeHoverVar} for the window's
 * destructive close button.
 */
final class IconButton extends Widget {

    private DevIcons.Icon icon;
    private final @Nullable BooleanSupplier toggled;
    private boolean toggledState;
    private boolean destructive;

    IconButton(DevIcons.Icon icon, Runnable action, @Nullable BooleanSupplier toggled) {
        this.icon = icon;
        this.toggled = toggled;
        onMouseClick((input, clickCount, context) -> {
            action.run();
            context.consume();
            return EventDispatch.consumed;
        });
    }

    void setIcon(DevIcons.Icon icon) {
        this.icon = icon;
    }

    void setToggled(boolean toggled) {
        this.toggledState = toggled;
    }

    void sync() {
        if (toggled != null) setToggled(toggled.getAsBoolean());
    }

    /** Marks the button as the window's destructive action (close). */
    void setDestructive() {
        this.destructive = true;
    }

    @Override
    protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
        int w = width();
        int h = height();
        boolean hovered = isMouseOver(mouseX, mouseY);
        ToolChip.paintFace(style(), canvas, w, h, hovered, toggledState);
        int color = toggledState
                ? DebugTheme.ink(style(), DebugTheme.textVar)
                : hovered
                        ? DebugTheme.ink(style(), destructive ? DebugTheme.closeHoverVar : DebugTheme.textVar)
                        : DebugTheme.ink(style(), DebugTheme.textDimVar);
        int iconOffset = (w - DebugTheme.devIconSize) / 2;
        int iconY = (h - DebugTheme.devIconSize) / 2;
        DevIcons.draw(icon, canvas, iconOffset, iconY, DebugTheme.devIconSize, color);
    }
}
