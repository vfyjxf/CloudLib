package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.ui.style.StyleVar;
import dev.vfyjxf.cloudlib.api.ui.texture.VisualTexture;

/**
 * Design tokens for the DevTools overlay.
 * <p>
 * The overlay owns no palette and no material of its own. Every colour it paints is a
 * {@link StyleVar} lens onto a custom property the theme already declares — the stock
 * OreUI {@code standard} sheet is the factory look — and every surface it fills is a
 * texture lens onto the same themed surfaces the rest of the library uses; the ints
 * and the {@code null} carried by the lenses are only code-side fallbacks for a theme
 * that declares nothing. DevTools is therefore restyled by editing the theme, not this
 * package.
 * <p>
 * A colour lens always resolves to an int; a texture lens resolves to {@code null}
 * when the theme declares no such property, and the caller skips the fill rather than
 * painting a guess.
 * <p>
 * What is left here that is DevTools' own is geometry: the layout metrics below stay
 * plain ints and live on a <strong>4px grid</strong> — every spacing and control size
 * is a multiple of 4 (the exception, the box-model band widths, is a diagram measure
 * rather than a padding token). Pixel iconography is the sibling {@link DevIcons}
 * class.
 */
final class DebugTheme {

    private DebugTheme() {}

    // region colours (theme-declared)

    /** {@code --text} — primary body text. */
    static final StyleVar<Integer> textVar = StyleVar.color("--text").orElse(0xFFF4F4F4);

    /** {@code --text-dim} — secondary text: labels, property names, readable-but-muted values. */
    static final StyleVar<Integer> textDimVar = StyleVar.color("--text-dim").orElse(0xFFA8B0B8);

    /** {@code --text-dim-strong} — placeholders, timestamps and empty-state hints. */
    static final StyleVar<Integer> textFaintVar = StyleVar.color("--text-dim-strong").orElse(0xFF4E575F);

    /** {@code --accent} — selection, focus rings and active controls. */
    static final StyleVar<Integer> accentVar = StyleVar.color("--accent").orElse(0xFF5BC0EB);

    /** {@code --accent-dim} — the accent at low alpha, for selection fills and soft active states. */
    static final StyleVar<Integer> accentSoftVar = StyleVar.color("--accent-dim").orElse(0x665BC0EB);

    /** {@code --accent-dim} — the wash laid over any surface under the pointer. */
    static final StyleVar<Integer> hoverVar = StyleVar.color("--accent-dim").orElse(0x665BC0EB);

    /** {@code --danger} — the destructive hover of the window close button. */
    static final StyleVar<Integer> closeHoverVar = StyleVar.color("--danger").orElse(0xFFE05252);

    /** {@code --text-dim} — section and group heading text. */
    static final StyleVar<Integer> sectionLabelVar = StyleVar.color("--text-dim").orElse(0xFFA8B0B8);

    /** {@code --bar-warn} — string values in the property inspector. */
    static final StyleVar<Integer> valueStringVar = StyleVar.color("--bar-warn").orElse(0xFFE0A93B);

    /** {@code --ok} — numeric values in the property inspector. */
    static final StyleVar<Integer> valueNumberVar = StyleVar.color("--ok").orElse(0xFF6BCB77);

    /** {@code --bar-info} — boolean values in the property inspector. */
    static final StyleVar<Integer> valueBoolVar = StyleVar.color("--bar-info").orElse(0xFF4FA6D8);

    /** {@code --rule} — the hairline around panels, separators and guide lines. */
    static final StyleVar<Integer> panelBorderVar = StyleVar.color("--rule").orElse(0xFFA8B0B8);

    // endregion

    // region materials (theme-declared)

    /** {@code --window} — the window chrome; {@code null} when the theme declares no texture. */
    static final StyleVar<VisualTexture> windowTextureVar = StyleVar.texture("--window");

    /** {@code --panel} — a card or raised surface; {@code null} when the theme declares no texture. */
    static final StyleVar<VisualTexture> panelTextureVar = StyleVar.texture("--panel");

    /** {@code --panel-flat} — a flush surface without the panel's edge, such as the overflow menu. */
    static final StyleVar<VisualTexture> flatTextureVar = StyleVar.texture("--panel-flat");

    /** {@code --panel-inset} — a recessed surface, such as a field well. */
    static final StyleVar<VisualTexture> insetTextureVar = StyleVar.texture("--panel-inset");

    /** {@code --btn-hover} — the button face a hovered chip wears. */
    static final StyleVar<VisualTexture> chipHoverTextureVar = StyleVar.texture("--btn-hover");

    // endregion

    // region window metrics

    static final int defaultWidth = 260;
    static final int minWidth = 200;
    static final int minHeight = 140;
    static final int dockMinSize = 160;
    static final int titleBarHeight = 28;

    // endregion

    // region spacing and control sizes (4px grid)

    /** Outer padding of a window body. */
    static final int padWindow = 8;
    /** Inner padding of a card. */
    static final int padCard = 8;
    /** Vertical gap between two groups of controls. */
    static final int gapGroup = 8;
    /** Gap between adjacent toolbar buttons. */
    static final int gapTool = 4;

    /** Toolbar height. */
    static final int toolbarHeight = 28;
    /** Edge length of a square toolbar button. */
    static final int toolSize = 22;
    /** Nominal edge length of a pixel icon; {@link DevIcons} draws its 9-cell grid at this size. */
    static final int devIconSize = 9;

    static final int rowHeight = 20;
    static final int rowIndent = 16;
    static final int splitterHeight = 8;

    /** Hit box (thickness) of a splitter grip. */
    static final int splitterGrip = 8;

    // endregion

    // region box-model highlight (DevTools colors)

    static final int hlMargin = 0x59F2994A;
    static final int hlBorder = 0x59FFE082;
    static final int hlPadding = 0x5934C759;
    static final int hlContent = 0x594A90D9;
    static final int hlOutline = 0xE03794FF;
    static final int hlOutlineHover = 0x803794FF;
    static final int hlLabelBg = 0xE0101318;
    static final int hlLabelText = 0xFFE8EAED;

    // endregion

    // region box-model diagram

    static final int bmMargin = 0x66F2994A;
    static final int bmBorder = 0x66FFE082;
    static final int bmPadding = 0x6634C759;
    static final int bmContent = 0x664A90D9;
    static final int bmText = 0xFFE8EAED;
    static final int bmBand = 12;
    static final int bmContentMin = 16;

    // endregion

    /**
     * Vertically centres a single text line of {@code lineHeight} inside a box
     * of {@code height} pixels, returning the y of the line's top edge.
     * <p>
     * This is the one baseline rule shared by every DevTools text draw, so rows,
     * toolbar labels and detail values all sit on the same optical centre.
     * The {@code + 1} keeps the line one pixel lower on odd remainders, which
     * reads as centred against the taller glyph box.
     *
     * @param height     the containing box height in pixels
     * @param lineHeight the rendered line height in pixels
     * @return the y offset of the line's top edge
     */
    public static int textY(int height, int lineHeight) {
        return (height - lineHeight + 1) / 2;
    }
}
