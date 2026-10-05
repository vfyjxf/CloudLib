package dev.vfyjxf.cloudlib.ui.debug;

/**
 * Design tokens for the DevTools overlay — the single source of visual truth
 * for every dark-theme inspector surface in this package.
 * <p>
 * The palette is a flat dark inspector theme (near-black panels, a single blue
 * accent, muted greys for secondary text) laid out on a <strong>4px grid</strong>:
 * every spacing, radius and control size below is a multiple of 4 (the two
 * exceptions, {@code hlPadding} and the box-model band widths, are legacy
 * geometry rather than padding tokens). Values are ARGB, so a token carries its
 * own alpha and can be handed straight to the canvas primitives.
 * <p>
 * The class is deliberately free of any Minecraft dependency: it is plain
 * {@code int}/{@code String}-free data plus one layout helper, so it can be
 * referenced from anywhere in the pipeline — including from code that must not
 * touch the client — without dragging the game in. Vector iconography is the
 * sibling {@link DevIcons} class.
 */
final class DebugTheme {

    private DebugTheme() {}

    // region panel surfaces

    /** Base panel background — the window body and docked split background. */
    static final int panelBg = 0xF216191E;
    /** Title bar / toolbar background, one step lighter than {@link #panelBg}. */
    static final int panelHeaderBg = 0xF21E232B;
    /** Raised surface: cards, popups and the overflow menu body. */
    static final int panelElevatedBg = 0xF2262B34;
    /** Hairline border around panels and separators. */
    static final int panelBorder = 0x2EFFFFFF;
    /** Emphasised border for focused or selected containers. */
    static final int panelBorderStrong = 0x46FFFFFF;
    /** Drop shadow cast by floating windows. */
    static final int panelShadow = 0x66000000;

    // endregion

    // region text

    /** Primary body text. */
    static final int textPrimary = 0xFFE8EAED;
    /** Secondary text: labels, property names, disabled-but-readable values. */
    static final int textSecondary = 0xFF9AA0A6;
    /** Faint text: placeholders, timestamps, empty-state hints. */
    static final int textFaint = 0xFF6B7280;

    /** Section/group heading text. */
    static final int sectionLabel = 0xFF8A93A6;

    /** String value colour in the property inspector. */
    static final int valueString = 0xFFE5A663;
    /** Numeric value colour in the property inspector. */
    static final int valueNumber = 0xFF7EC7A8;
    /** Boolean value colour in the property inspector. */
    static final int valueBool = 0xFF82A8FF;

    // endregion

    // region interaction

    /** Primary accent: selection, focus rings, active controls. */
    static final int accent = 0xFF4F8CFF;
    /** Accent at low alpha, for selection fills and soft active states. */
    static final int accentSoft = 0x264F8CFF;
    /** Neutral hover wash applied over any surface. */
    static final int hoverFill = 0x14FFFFFF;
    /** Destructive hover (window close button). */
    static final int closeHover = 0xFFFF6B6B;
    /** Small chip / badge background. */
    static final int chipBg = 0x1FFFFFFF;

    // endregion

    // region text (legacy aliases kept for the migration)

    static final int text = 0xFFE8EAED;
    static final int textDim = 0xFF9AA0A6;
    static final int category = 0xFF8A93A6;
    static final int propName = 0xFF9AA0A6;
    static final int propValueString = 0xFFE5A663;
    static final int propValueNumber = 0xFF7EC7A8;
    static final int propValueBool = 0xFF82A8FF;
    static final int propValueDefault = 0xFF9AA0A6;

    // endregion

    // region controls

    static final int buttonHoverBg = 0x14FFFFFF;
    static final int buttonActiveBg = 0x264F8CFF;
    static final int icon = 0xFF9AA0A6;
    static final int iconHover = 0xFFE8EAED;
    static final int iconActive = 0xFFE8EAED;
    static final int iconCloseHover = 0xFFFF6B6B;

    static final int rowSelectedBg = 0x264F8CFF;
    static final int rowHoverBg = 0x14FFFFFF;
    static final int indentGuide = 0x24FFFFFF;
    static final int sectionLine = 0x24FFFFFF;

    // endregion

    // region window metrics

    static final int windowBg = 0xF216191E;
    static final int titleSeparator = 0x2EFFFFFF;

    static final int defaultWidth = 260;
    static final int minWidth = 200;
    static final int minHeight = 140;
    static final int dockMinSize = 160;
    static final int titleBarHeight = 28;

    // endregion

    // region radii, spacing and control sizes (4px grid)

    /** Floating window corner radius. */
    static final int radiusWindow = 8;
    /** Card / popup corner radius. */
    static final int radiusCard = 6;
    /** Chip and small button corner radius. */
    static final int radiusChip = 4;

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
