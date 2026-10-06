package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;

/**
 * Hand-drawn pixel icon set for the DevTools overlay.
 * <p>
 * Every glyph is a 9x9 character grid: {@code '#'} is one solid cell of ink and
 * {@code '.'} is empty, one string per row from the top down and one character per
 * column from the left across. {@link #draw} paints each inked cell as a
 * {@code scale x scale} {@code fill}, where {@code scale} is {@code max(1, size / 9)}.
 * The scale is an integer, so a glyph is only ever drawn at a whole multiple of its
 * design size and is never resampled; a box smaller than nine cells draws the glyph
 * at one canvas unit per cell instead of squeezing it into fractional pixels.
 * <p>
 * The grid is the whole of a glyph's shape and {@code color} is the whole of its
 * palette — the single tint every cell is painted with, resolved by the caller from
 * the theme vars in {@link DebugTheme}. There is no PNG sprite, no atlas lookup and
 * no vector stroke anywhere in this class; the earlier {@code DevToolsTextures} icon
 * set, its {@code textures/gui/devtools} PNGs and the line-drawn glyphs all retired
 * once every call site migrated to these grids.
 */
public final class DevIcons {

    /** The design grid's edge in cells — every glyph is {@code gridSize} rows of {@code gridSize} cells. */
    private static final int gridSize = 9;

    /** The inked cell of a grid row; every character that is not this one is empty. */
    private static final char ink = '#';

    /** The empty cell a short authored row is padded out with. */
    private static final char blank = '.';

    private DevIcons() {}

    /** The glyphs the overlay draws. */
    public enum Icon {
        chevronDown, chevronRight, picker, highlight, refresh, dockFloat, dockRight, dockLeft, dockTop, dockBottom, more, close, search, grip
    }

    /**
     * Draws {@code icon} into the square {@code (x, y, size, size)}, tinted
     * {@code color}.
     * <p>
     * The glyph is painted at {@code max(1, size / 9)} canvas units per cell — integer
     * scaling only, so the pixels stay square and never resample. A {@code size} below
     * the nine-cell grid still draws nine units per axis; the caller's scissor is what
     * clips an overflow.
     *
     * @param icon   the glyph to draw
     * @param canvas destination canvas
     * @param x      left edge of the icon box
     * @param y      top edge of the icon box
     * @param size   edge length of the icon box; a non-positive size draws nothing
     * @param color  the single ARGB tint the whole glyph is painted with
     */
    public static void draw(Icon icon, SceneCanvas canvas, int x, int y, int size, int color) {
        if (size <= 0) {
            return;
        }
        int scale = Math.max(1, size / gridSize);
        String[] rows = gridOf(icon);
        for (int row = 0; row < rows.length; row++) {
            String cells = rows[row];
            for (int col = 0; col < cells.length(); col++) {
                if (cells.charAt(col) == ink) {
                    canvas.fill(x + col * scale, y + row * scale, scale, scale, color);
                }
            }
        }
    }

    /**
     * A copy of {@code icon}'s padded cells, one string per row — the grid
     * {@link #draw} paints. Package-private so the grid test can pin every glyph's
     * shape; the copy keeps the stored table internal.
     */
    static String[] grid(Icon icon) {
        return gridOf(icon).clone();
    }

    /** The stored cells of {@code icon}, one string per row — the table {@link #draw} reads. */
    private static String[] gridOf(Icon icon) {
        return switch (icon) {
            case chevronDown -> chevronDownGrid;
            case chevronRight -> chevronRightGrid;
            case picker -> pickerGrid;
            case highlight -> highlightGrid;
            case refresh -> refreshGrid;
            case dockFloat -> dockFloatGrid;
            case dockRight -> dockRightGrid;
            case dockLeft -> dockLeftGrid;
            case dockTop -> dockTopGrid;
            case dockBottom -> dockBottomGrid;
            case more -> moreGrid;
            case close -> closeGrid;
            case search -> searchGrid;
            case grip -> gripGrid;
        };
    }

    // region grids

    /**
     * A glyph's rows as authored, right-padded to the {@link #gridSize}-cell grid.
     * A row wider than the grid is a malformed glyph and fails class initialisation
     * rather than silently overflowing its box.
     */
    private static String[] cells(String... rows) {
        if (rows.length != gridSize) {
            throw new IllegalStateException("a glyph needs " + gridSize + " rows, got " + rows.length);
        }
        String[] padded = new String[gridSize];
        for (int i = 0; i < rows.length; i++) {
            String row = rows[i];
            if (row.length() > gridSize) {
                throw new IllegalStateException("row " + i + " is wider than the " + gridSize + "-cell grid: " + row);
            }
            padded[i] = row.length() == gridSize ? row : row + String.valueOf(blank).repeat(gridSize - row.length());
        }
        return padded;
    }

    /** A right-pointing chevron, vertex right. */
    private static final String[] chevronRightGrid = cells(
        "..##.....",
        "...##....",
        "....##...",
        ".....##..",
        "......##.",
        ".....##..",
        "....##...",
        "...##....",
        "..##....."
    );

    /** A down-pointing chevron, vertex down. */
    private static final String[] chevronDownGrid = cells(
        "##.....##",
        "##.....##",
        ".##...##.",
        ".##...##.",
        "..##.##..",
        "..##.##..",
        "...###...",
        ".........",
        "........."
    );

    /** The cursor pointer: a filled arrowhead with its short handle. */
    private static final String[] pickerGrid = cells(
        "#........",
        "##.......",
        "###......",
        "####.....",
        "#####....",
        "######...",
        "#######..",
        "##.####..",
        ".#......."
    );

    /** The viewfinder frame: four corner blocks around a centre dot. */
    private static final String[] highlightGrid = cells(
        "##.....##",
        "##.....##",
        "........",
        "........",
        "...##...",
        "........",
        "........",
        "##.....##",
        "##.....##"
    );

    /** The reload glyph: an open circular arrow with a squared tail. */
    private static final String[] refreshGrid = cells(
        "..####...",
        ".#....##.",
        "#.....###",
        "#......##",
        "#........",
        "#........",
        "#.......#",
        ".#.....#.",
        "..#####.."
    );

    /** The floating dock: a raised frame over a second frame, with its title bar. */
    private static final String[] dockFloatGrid = cells(
        ".........",
        ".#######.",
        ".#.....#.",
        ".#######.",
        "..#####..",
        "..#...#..",
        "..#####..",
        ".........",
        "........."
    );

    /** The right dock: an outer frame with a solid bar against its right edge. */
    private static final String[] dockRightGrid = cells(
        "#########",
        "#......##",
        "#......##",
        "#......##",
        "#......##",
        "#......##",
        "#......##",
        "#......##",
        "#########"
    );

    /** The left dock: an outer frame with a solid bar against its left edge. */
    private static final String[] dockLeftGrid = cells(
        "#########",
        "##......#",
        "##......#",
        "##......#",
        "##......#",
        "##......#",
        "##......#",
        "##......#",
        "#########"
    );

    /** The top dock: an outer frame with a solid bar against its top edge. */
    private static final String[] dockTopGrid = cells(
        "#########",
        "#########",
        "##.....##",
        "##.....##",
        "#.......#",
        "#.......#",
        "#.......#",
        "#.......#",
        "#########"
    );

    /** The bottom dock: an outer frame with a solid bar against its bottom edge. */
    private static final String[] dockBottomGrid = cells(
        "#########",
        "#.......#",
        "#.......#",
        "#.......#",
        "#.......#",
        "##.....##",
        "##.....##",
        "#########",
        "#########"
    );

    /** The overflow glyph: three stacked dots. */
    private static final String[] moreGrid = cells(
        "...##....",
        "...##....",
        ".........",
        "...##....",
        "...##....",
        ".........",
        "...##....",
        "...##....",
        "........."
    );

    /** The close glyph: two diagonals crossing in the centre. */
    private static final String[] closeGrid = cells(
        "##.....##",
        "###...###",
        ".##...##.",
        "..##.##..",
        "...###...",
        "..##.##..",
        ".##...##.",
        "###...###",
        "##.....##"
    );

    /** The search glyph: a ring with its handle running to the bottom-right corner. */
    private static final String[] searchGrid = cells(
        ".#####...",
        "#.....#..",
        "#.....#..",
        "#.....#..",
        "#.....#..",
        ".#####...",
        ".....##..",
        "......##.",
        ".......##"
    );

    /** The splitter grip: three stacked bars. */
    private static final String[] gripGrid = cells(
        ".........",
        ".........",
        ".#######.",
        ".........",
        ".#######.",
        ".........",
        ".#######.",
        ".........",
        "........."
    );

    // endregion
}
