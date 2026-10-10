package dev.vfyjxf.cloudlib.ui.debug;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The grid contract behind {@link DevIcons}: every glyph is nine rows of nine cells,
 * each cell either ink ({@code '#'}) or empty ({@code '.'}). That is what lets
 * {@link DevIcons#draw} paint a glyph at an integer multiple of its design size
 * without ever resampling it.
 */
class DevIconsGridTest {

    private static final int designGrid = 9;

    @Test
    void everyGlyphIsNineRowsOfNineCells() {
        for (DevIcons.Icon icon : DevIcons.Icon.values()) {
            String[] rows = DevIcons.grid(icon);
            assertEquals(designGrid, rows.length, icon + " must have " + designGrid + " rows");
            for (int row = 0; row < rows.length; row++) {
                assertEquals(
                    designGrid,
                    rows[row].length(),
                    icon + " row " + row + " must be " + designGrid + " cells wide"
                );
            }
        }
    }

    @Test
    void everyCellIsInkOrEmpty() {
        for (DevIcons.Icon icon : DevIcons.Icon.values()) {
            for (String row : DevIcons.grid(icon)) {
                for (int col = 0; col < row.length(); col++) {
                    char cell = row.charAt(col);
                    assertTrue(cell == '#' || cell == '.', icon + " carries an unexpected cell: '" + cell + "'");
                }
            }
        }
    }

    @Test
    void everyGlyphInksAtLeastOneCell() {
        for (DevIcons.Icon icon : DevIcons.Icon.values()) {
            int inked = 0;
            for (String row : DevIcons.grid(icon)) {
                for (int col = 0; col < row.length(); col++) {
                    if (row.charAt(col) == '#') {
                        inked++;
                    }
                }
            }
            assertTrue(inked > 0, icon + " paints nothing");
        }
    }
}
