package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.style.StyleContext;

/** The chip face shared by the toolbar's two button flavours. */
final class ToolChip {

    private ToolChip() {}

    /**
     * Paints a button chip's face: nothing at rest, a low-alpha accent wash under the
     * pointer, and — while toggled — a stronger accent wash ringed by a 1px accent
     * stroke. The accent is read through its lens and washed rather than filled
     * opaque, so the light panel stays visible through every state.
     */
    static void paintFace(
        StyleContext style,
        SceneCanvas canvas,
        int width,
        int height,
        boolean hovered,
        boolean toggled
    ) {
        int accent = DebugTheme.ink(style, DebugTheme.accentVar);
        if (toggled) {
            canvas.fill(0, 0, width, height, DebugTheme.wash(accent, 0x40));
            canvas.strokeRect(0, 0, width, height, accent, 1);
        } else if (hovered) {
            canvas.fill(0, 0, width, height, DebugTheme.wash(accent, 0x24));
        }
    }
}
