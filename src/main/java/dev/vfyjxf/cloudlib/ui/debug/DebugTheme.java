package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.ui.style.StyleVar;

/**
 * Design tokens for the DevTools overlay.
 * <p>
 * Every colour the overlay paints resolves through a {@code --devtools-*} theme
 * custom property: each token below is a {@link StyleVar} lens, read with
 * {@code style().var(...)} at the draw site, so a theme can restyle the whole
 * inspector without touching this package. DevTools therefore keeps no palette
 * of its own — the ints carried by the lenses are their code-side fallbacks, the
 * dark board this overlay paints when no theme declares the property.
 * <p>
 * Layout metrics stay plain ints: they are geometry rather than colour, and live
 * on a <strong>4px grid</strong> — every spacing and control size below is a
 * multiple of 4 (the exception, the box-model band widths, is a diagram measure
 * rather than a padding token).
 * <p>
 * The class is deliberately free of any Minecraft dependency: it is plain
 * {@code int}/{@link StyleVar} data plus one layout helper, so it can be
 * referenced from anywhere in the pipeline — including from code that must not
 * touch the client — without dragging the game in. Vector iconography is the
 * sibling {@link DevIcons} class.
 */
final class DebugTheme {

    private DebugTheme() {}

    // region palette (theme-declared)

    /** {@code --devtools-panel-bg} — the window body and docked split background; near-black at 95%. */
    static final StyleVar<Integer> panelBgVar = StyleVar.color("--devtools-panel-bg").orElse(0xF216191E);

    /** {@code --devtools-panel-header-bg} — the title bar / toolbar band, one step lighter than {@link #panelBgVar}. */
    static final StyleVar<Integer> panelHeaderBgVar = StyleVar.color("--devtools-panel-header-bg").orElse(0xF21E232B);

    /** {@code --devtools-panel-elevated-bg} — raised surfaces: cards, popups and the overflow menu body. */
    static final StyleVar<Integer> panelElevatedBgVar = StyleVar.color("--devtools-panel-elevated-bg")
            .orElse(0xF2262B34);

    /** {@code --devtools-panel-border} — the hairline around panels and separators; white at 18%. */
    static final StyleVar<Integer> panelBorderVar = StyleVar.color("--devtools-panel-border").orElse(0x2EFFFFFF);

    /** {@code --devtools-panel-border-strong} — the emphasised edge of focused or selected containers. */
    static final StyleVar<Integer> panelBorderStrongVar = StyleVar.color("--devtools-panel-border-strong")
            .orElse(0x46FFFFFF);

    /** {@code --devtools-text} — primary body text. */
    static final StyleVar<Integer> textVar = StyleVar.color("--devtools-text").orElse(0xFFE8EAED);

    /** {@code --devtools-text-dim} — secondary text: labels, property names, readable-but-muted values. */
    static final StyleVar<Integer> textDimVar = StyleVar.color("--devtools-text-dim").orElse(0xFF9AA0A6);

    /** {@code --devtools-text-faint} — placeholders, timestamps and empty-state hints. */
    static final StyleVar<Integer> textFaintVar = StyleVar.color("--devtools-text-faint").orElse(0xFF6B7280);

    /** {@code --devtools-accent} — selection, focus rings and active controls. */
    static final StyleVar<Integer> accentVar = StyleVar.color("--devtools-accent").orElse(0xFF4F8CFF);

    /** {@code --devtools-accent-soft} — the accent at low alpha, for selection fills and soft active states. */
    static final StyleVar<Integer> accentSoftVar = StyleVar.color("--devtools-accent-soft").orElse(0x264F8CFF);

    /** {@code --devtools-hover} — the neutral hover wash laid over any surface. */
    static final StyleVar<Integer> hoverVar = StyleVar.color("--devtools-hover").orElse(0x14FFFFFF);

    /** {@code --devtools-close-hover} — the destructive hover of the window close button. */
    static final StyleVar<Integer> closeHoverVar = StyleVar.color("--devtools-close-hover").orElse(0xFFFF6B6B);

    /** {@code --devtools-chip-bg} — the background of a small chip or badge. */
    static final StyleVar<Integer> chipBgVar = StyleVar.color("--devtools-chip-bg").orElse(0x1FFFFFFF);

    /** {@code --devtools-section-label} — section and group heading text. */
    static final StyleVar<Integer> sectionLabelVar = StyleVar.color("--devtools-section-label").orElse(0xFF8A93A6);

    /** {@code --devtools-value-string} — string values in the property inspector. */
    static final StyleVar<Integer> valueStringVar = StyleVar.color("--devtools-value-string").orElse(0xFFE5A663);

    /** {@code --devtools-value-number} — numeric values in the property inspector. */
    static final StyleVar<Integer> valueNumberVar = StyleVar.color("--devtools-value-number").orElse(0xFF7EC7A8);

    /** {@code --devtools-value-bool} — boolean values in the property inspector. */
    static final StyleVar<Integer> valueBoolVar = StyleVar.color("--devtools-value-bool").orElse(0xFF82A8FF);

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
    /** Nominal edge length of a vector icon; {@link DevIcons} draws at this design size. */
    static final int devIconSize = 14;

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
