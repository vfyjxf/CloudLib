package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.ui.style.StyleContext;
import dev.vfyjxf.cloudlib.api.ui.style.StyleVar;
import dev.vfyjxf.cloudlib.api.ui.texture.VisualTexture;
import org.jspecify.annotations.Nullable;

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
 * OreUI's light look is the reference frame: its panels are a light grey, so the
 * inspector's text is a dark ink ({@code --text-on-accent}, the token OreUI pairs with
 * the accent) and its muted tiers resolve to {@code --text-dim-strong}. Selection,
 * hover and active states are never an opaque accent fill here — a flat cyan block on
 * a light panel reads as a hole — so consumers derive a wash from the accent with
 * {@link #wash}, keeping the accent hue at a low alpha that lets the panel show
 * through.
 * <p>
 * A colour lens always resolves to an int; a texture lens resolves to {@code null}
 * when the theme declares no such property, and the caller skips the fill rather than
 * painting a guess.
 * <p>
 * What is left here that is DevTools' own is geometry and the inspector's own
 * instrument colours: the layout metrics below stay plain ints and live on a
 * <strong>4px grid</strong> — every spacing and control size is a multiple of 4 (the
 * exception, the box-model band widths, is a diagram measure rather than a padding
 * token) — and the box-model highlight and diagram bands are fixed overlay colours no
 * themed surface has an equivalent for. Reading a lens is the other shared piece:
 * {@link #ink} and {@link #inkTex} are the only two ways the views resolve a token.
 * Pixel iconography is the sibling {@link DevIcons} class; the tree's expand arrows are
 * theme sprites read through the two {@code --icon-arrow-*} lenses below.
 */
final class DebugTheme {

    private DebugTheme() {}

    /**
     * Reads a colour token through its lens. Every colour lens carries its own
     * fallback, so a property the theme does not declare still paints; the null check
     * only unbinds the nullable result of {@code style().var(lens)} and never throws.
     *
     * @param style the style context of the drawing node
     * @param lens  the token lens to resolve
     * @return the resolved ARGB, or {@code 0} for the unreachable case of a lens with
     *         neither a declared property nor a fallback
     */
    static int ink(StyleContext style, StyleVar<Integer> lens) {
        Integer value = style.var(lens);
        return value == null ? 0 : value;
    }

    /**
     * Reads a material token through its lens. A texture lens has no fallback:
     * {@code null} means the theme declares no such surface, and the draw site paints
     * its own fallback rather than guessing one.
     *
     * @param style the style context of the drawing node
     * @param lens  the material lens to resolve
     * @return the resolved texture, or {@code null} when the theme declares none
     */
    static @Nullable VisualTexture inkTex(StyleContext style, StyleVar<VisualTexture> lens) {
        return style.var(lens);
    }

    // region colours (theme-declared)

    /** {@code --text-on-accent} — primary body text, the dark ink OreUI puts on light panels. */
    static final StyleVar<Integer> textVar = StyleVar.color("--text-on-accent").orElse(0xFF10141A);

    /** {@code --text-dim-strong} — secondary text: labels, property names, readable-but-muted values. */
    static final StyleVar<Integer> textDimVar = StyleVar.color("--text-dim-strong").orElse(0xFF4E575F);

    /** {@code --text-dim-strong} — placeholders, timestamps and empty-state hints. */
    static final StyleVar<Integer> textFaintVar = StyleVar.color("--text-dim-strong").orElse(0xFF4E575F);

    /** {@code --accent} — selection, focus rings and active controls; consumers wash it rather than filling solid. */
    static final StyleVar<Integer> accentVar = StyleVar.color("--accent").orElse(0xFF5BC0EB);

    /** {@code --accent} — the accent a consumer washes with {@link #wash} for soft active states. */
    static final StyleVar<Integer> accentSoftVar = StyleVar.color("--accent").orElse(0xFF5BC0EB);

    /** {@code --accent} — the accent a consumer washes with {@link #wash} for the surface under the pointer. */
    static final StyleVar<Integer> hoverVar = StyleVar.color("--accent").orElse(0xFF5BC0EB);

    /** {@code --danger} — the destructive hover of the window close button. */
    static final StyleVar<Integer> closeHoverVar = StyleVar.color("--danger").orElse(0xFFE05252);

    /** {@code --text-dim-strong} — section and group heading text. */
    static final StyleVar<Integer> sectionLabelVar = StyleVar.color("--text-dim-strong").orElse(0xFF4E575F);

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

    /** {@code --panel-flat} — a flush surface without the panel's edge, such as a card or the overflow menu. */
    static final StyleVar<VisualTexture> flatTextureVar = StyleVar.texture("--panel-flat");

    /** {@code --panel-inset} — a recessed surface, such as a field well. */
    static final StyleVar<VisualTexture> insetTextureVar = StyleVar.texture("--panel-inset");

    /** {@code --icon-arrow-down} — the expanded-row disclosure arrow, a 10x10 theme sprite. */
    static final StyleVar<VisualTexture> arrowDownVar = StyleVar.texture("--icon-arrow-down");

    /** {@code --icon-arrow-right} — the collapsed-row disclosure arrow, a 10x10 theme sprite. */
    static final StyleVar<VisualTexture> arrowRightVar = StyleVar.texture("--icon-arrow-right");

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
     * Derives a wash from {@code argb}: the RGB channels are kept and the alpha byte is
     * replaced with {@code alpha}.
     * <p>
     * Selection, hover and active states on OreUI's light panels are the accent at low
     * alpha, never an opaque fill — this is the one place that arithmetic lives, so
     * every consumer derives its wash the same way from the resolved {@link #accentVar}.
     *
     * @param argb  the source colour whose RGB is kept
     * @param alpha the replacement alpha byte, {@code 0-255}
     * @return {@code argb}'s RGB with {@code alpha} as its alpha byte
     */
    public static int wash(int argb, int alpha) {
        return (argb & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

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
