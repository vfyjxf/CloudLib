package dev.vfyjxf.cloudlib.api.ui.canvas;

import org.jspecify.annotations.Nullable;

/**
 * The six themed count-badge looks a slot cell can select with
 * {@code --count-style}. An absent or unknown ident is no look at all — the
 * cell then draws the byte-identical vanilla decoration and none of the look
 * geometry below is consulted.
 * <p>
 * The cell is 18×18 with the 16×16 icon inset one px on each side. Every look
 * keeps the count inside that box; {@link #d3} is the single exception, and
 * only vertically: its full-width tab sits under the icon so the cell grows
 * to {@link #tabCellHeight}.
 */
public enum CountLook {

    /** Vanilla position, themed ink and a 1px hard shadow, no plate. */
    d1,
    /** Rounded plate behind the count, bottom-right, 1px inset. */
    d2,
    /** Full-width 7px tab under the icon — the cell grows to 23px tall. */
    d3,
    /** {@link #d2}'s plate at the top-left corner, clearing a durability bar. */
    d4,
    /** Full-width 7px strip flush to the cell's top edge, in-cell. */
    d5,
    /** The same strip flush to the cell's bottom edge. */
    d6;

    /** The cell width every look shares. */
    public static final int cellWidth = 18;

    /** The stock cell height. */
    public static final int baseCellHeight = 18;

    /** The icon's edge, the sprite slot inside the cell. */
    public static final int iconSize = 16;

    /** The icon's inset on the cell's left and right edges. */
    public static final int iconInset = 1;

    /** The height of the d3 tab and of both banners. */
    public static final int tabHeight = 7;

    /** The height of a d2/d4 plate whose label drew on the four-glyph rung — one step under {@link #tabHeight}. */
    public static final int smallPlateHeight = 6;

    /** {@link #d3}'s cell height — the icon plus its tab. */
    public static final int tabCellHeight = 23;

    /** The look an ident names — {@code d1}..{@code d6}, case-insensitive; unknown or null reads no look. */
    public static @Nullable CountLook byIdent(@Nullable String ident) {
        if (ident == null) {
            return null;
        }
        for (CountLook look : values()) {
            if (look.name().equalsIgnoreCase(ident)) {
                return look;
            }
        }
        return null;
    }

    /** The cell height the look wants — 23 for {@link #d3}, 18 otherwise. */
    public int cellHeight() {
        return this == d3 ? tabCellHeight : baseCellHeight;
    }

    /** Whether the look grows the cell beyond the stock 18px. */
    public boolean growsCell() {
        return this == d3;
    }

    /** The icon's top inset — d3 tucks the icon to the cell top so its tab fits below. */
    public int iconInsetY() {
        return this == d3 ? 0 : iconInset;
    }
}
