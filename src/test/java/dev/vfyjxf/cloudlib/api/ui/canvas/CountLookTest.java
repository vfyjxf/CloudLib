package dev.vfyjxf.cloudlib.api.ui.canvas;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The six looks: ident resolution, the cell height each wants and where the icon sits. */
class CountLookTest {

    @Test
    void identsResolveCaseInsensitively() {
        assertSame(CountLook.d1, CountLook.byIdent("d1"));
        assertSame(CountLook.d6, CountLook.byIdent("D6"));
        assertNull(CountLook.byIdent("d7"), "an unknown ident is no look");
        assertNull(CountLook.byIdent("vanilla"));
        assertNull(CountLook.byIdent(null));
    }

    @Test
    void onlyTheCornerTabGrowsTheCell() {
        assertEquals(18, CountLook.baseCellHeight);
        for (CountLook look : CountLook.values()) {
            assertEquals(look == CountLook.d3 ? 23 : 18, look.cellHeight(), look.name());
            assertEquals(look == CountLook.d3, look.growsCell(), look.name());
        }
    }

    @Test
    void theCornerTabTucksTheIconToTheCellTop() {
        assertEquals(0, CountLook.d3.iconInsetY(), "the tab needs the icon's row freed");
        for (CountLook look : CountLook.values()) {
            if (look != CountLook.d3) {
                assertEquals(1, look.iconInsetY(), look.name());
            }
        }
    }

    @Test
    void everyLookSharesTheCellBox() {
        assertEquals(18, CountLook.cellWidth);
        assertEquals(16, CountLook.iconSize);
        assertEquals(1, CountLook.iconInset);
        assertTrue(CountLook.tabCellHeight > CountLook.baseCellHeight);
        assertFalse(CountLook.d1.growsCell());
    }
}
