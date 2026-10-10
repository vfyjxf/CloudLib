package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.style.StyleContext;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import dev.vfyjxf.cloudlib.api.ui.texture.VisualTexture;
import dev.vfyjxf.cloudlib.ui.widget.ButtonWidget;
import dev.vfyjxf.taffy.style.TaffyDimension;

/**
 * The popup surfaces the window floats above its panels: their geometry, their
 * clamping into the window frame, and the three tool popups themselves.
 */
final class DevToolsMenus {

    /** The dock-mode column: one tool-sized button per mode, plus the card padding. */
    static final int dockMenuWidth = DebugTheme.toolSize + 2 * DebugTheme.padCard;
    static final int dockMenuHeight = DockMode.values().length * DebugTheme.toolSize
            + (DockMode.values().length - 1) * DebugTheme.gapTool
            + 2 * DebugTheme.padCard;
    /** The value popups (zoom, gui scale): one 56px column of 20px rows. */
    static final int valueMenuWidth = 56;
    static final int scaleMenuHeight = 5 * DebugTheme.rowHeight + 4 * DebugTheme.gapTool + 2 * DebugTheme.padCard;
    static final int zoomMenuHeight = DebugOverlayImpl.zoomLevels.length * DebugTheme.rowHeight
            + (DebugOverlayImpl.zoomLevels.length - 1) * DebugTheme.gapTool
            + 2 * DebugTheme.padCard;

    private DevToolsMenus() {}

    /** The glyph that stands for a dock mode, on the dock tool and in the dock popup. */
    static DevIcons.Icon modeIcon(DockMode mode) {
        return switch (mode) {
            case floating -> DevIcons.Icon.dockFloat;
            case dockRight -> DevIcons.Icon.dockRight;
            case dockLeft -> DevIcons.Icon.dockLeft;
            case dockTop -> DevIcons.Icon.dockTop;
            case dockBottom -> DevIcons.Icon.dockBottom;
        };
    }

    /**
     * Clamps a popup's left edge so the whole popup stays within the window frame,
     * never hanging off the panel's left or right border.
     */
    static int clampMenuX(DockLayout dockLayout, int desiredX, int menuWidth) {
        int min = (int) dockLayout.x();
        int max = (int) (dockLayout.x() + dockLayout.width()) - menuWidth;
        return Math.max(min, Math.min(desiredX, Math.max(min, max)));
    }

    /**
     * Clamps a popup's top edge so the whole popup stays within the window frame,
     * never hanging off the panel's top or bottom border.
     */
    static int clampMenuY(DockLayout dockLayout, int desiredY, int menuHeight) {
        int min = (int) dockLayout.y();
        int max = (int) (dockLayout.y() + dockLayout.height()) - menuHeight;
        return Math.max(min, Math.min(desiredY, Math.max(min, max)));
    }

    /** A menu row: transparent at rest so the popup card shows through, washed on hover and press. */
    static void styleMenuItem(ButtonWidget btn) {
        StyleContext style = btn.style();
        btn.setTextColor(DebugTheme.ink(style, DebugTheme.textVar));
        btn.setTextShadow(false);
        btn.setColors(
            0x00000000,
            DebugTheme.wash(DebugTheme.ink(style, DebugTheme.hoverVar), 0x14),
            DebugTheme.wash(DebugTheme.ink(style, DebugTheme.accentSoftVar), 0x26)
        );
        btn.useStyle(
            UIStyle.of(
                UIStyles.widthOf(TaffyDimension.percent(1f)),
                UIStyles.heightOf(DebugTheme.rowHeight),
                UIStyles.flexShrink(0)
            )
        );
    }

    /**
     * Paints a floating popup surface from the flat panel material. With no material
     * declared, leave it transparent and outline it in the theme's rule colour.
     */
    static void paintPopup(StyleContext style, SceneCanvas canvas, int width, int height) {
        VisualTexture flat = DebugTheme.inkTex(style, DebugTheme.flatTextureVar);
        if (flat != null && !flat.isEmpty()) {
            canvas.texture(flat, 0, 0, width, height);
        } else {
            canvas.strokeRect(0, 0, width, height, DebugTheme.ink(style, DebugTheme.panelBorderVar), 1);
        }
    }
}
