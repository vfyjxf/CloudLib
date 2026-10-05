package dev.vfyjxf.cloudlib.api.ui.canvas;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The badge value type: token fallbacks and the alpha re-composition the looks share. */
class CountStyleTest {

    @Test
    void missingTokensFallBackToTheVanillaInks() {
        CountStyle style = CountStyle.of(CountLook.d1, null, null, null);
        assertEquals(CountStyle.defaultInk, style.ink());
        assertEquals(CountStyle.defaultPlate, style.plate());
        assertEquals(CountStyle.defaultShadow, style.shadow());
        assertEquals(0xFFFFFFFF, style.ink(), "vanilla's bright white count");
        assertEquals(0xFF3C3C3C, style.shadow(), "vanilla's dark outline");
    }

    @Test
    void declaredTokensWin() {
        CountStyle style = CountStyle.of(CountLook.d2, 0xFF112233, 0x80131A26, 0xFF000000);
        assertEquals(0xFF112233, style.ink());
        assertEquals(0x80131A26, style.plate());
        assertEquals(0xFF000000, style.shadow());
    }

    @Test
    void plateAlphaIsRecomposedNotMultiplied() {
        // the declared plate is 0x80 alpha; the derived one replaces the channel
        CountStyle style = CountStyle.of(CountLook.d5, null, 0x80131A26, null);
        assertEquals(0x99131A26, style.plateAt(CountStyle.chipAlpha), "60% of 255 rounds to 0x99");
        assertEquals(0xEB131A26, style.plateAt(CountStyle.bannerAlpha), "92% of 255 rounds to 0xEB");
        assertEquals(0x00131A26, style.plateAt(0f));
        assertEquals(0xFF131A26, style.plateAt(1f), "an over-saturated fraction clamps to full");
    }

    @Test
    void recomposeKeepsTheRgbAndReplacesAlpha() {
        assertEquals(0x40112233, CountStyle.recompose(0xFF112233, 0.25f));
        assertEquals(0xFF112233, CountStyle.recompose(0x00112233, 2f));
    }

    @Test
    @SuppressWarnings("NullAway")
    void aLookIsRequired() {
        assertThrows(NullPointerException.class, () -> new CountStyle(null, 0, 0, 0));
    }
}
