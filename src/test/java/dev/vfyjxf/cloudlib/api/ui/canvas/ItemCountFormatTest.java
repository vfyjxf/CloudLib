package dev.vfyjxf.cloudlib.api.ui.canvas;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The count ladder and the two scale rules the badge geometry reads. */
class ItemCountFormatTest {

    @Test
    void rawDigitsBelowAThousand() {
        assertEquals("1", ItemCountFormat.abbreviate(1));
        assertEquals("64", ItemCountFormat.abbreviate(64));
        assertEquals("999", ItemCountFormat.abbreviate(999));
        assertEquals("0", ItemCountFormat.abbreviate(-7), "a negative count reads zero");
    }

    @Test
    void oneDecimalIntoKWithTheTrailingZeroDropped() {
        assertEquals("1k", ItemCountFormat.abbreviate(1000));
        assertEquals("1.2k", ItemCountFormat.abbreviate(1200));
        assertEquals("2k", ItemCountFormat.abbreviate(2000));
        assertEquals("1.5k", ItemCountFormat.abbreviate(1500));
        assertEquals("20k", ItemCountFormat.abbreviate(19_999));
        assertEquals("100k", ItemCountFormat.abbreviate(99_999));
    }

    @Test
    void aValueThatRoundsUpCrossesToTheNextRung() {
        assertEquals("1M", ItemCountFormat.abbreviate(999_999), "1000.0k is not a label");
        assertEquals("1M", ItemCountFormat.abbreviate(1_000_000));
        assertEquals("1.2M", ItemCountFormat.abbreviate(1_200_000));
        assertEquals("2M", ItemCountFormat.abbreviate(2_000_000));
    }

    @Test
    void theLabelNeverWidensForLocaleOrNumberFormat() {
        // no grouping separators, no locale-dependent decimal mark
        assertEquals("1.2k", ItemCountFormat.abbreviate(1234));
        assertEquals("10M", ItemCountFormat.abbreviate(10_000_000));
    }

    @Test
    void nominalScaleDropsAtFourGlyphs() {
        assertEquals(0.75f, ItemCountFormat.nominalScale("1"));
        assertEquals(0.75f, ItemCountFormat.nominalScale("999"));
        assertEquals(0.5f, ItemCountFormat.nominalScale("1.2k"));
        assertEquals(0.5f, ItemCountFormat.nominalScale("999k"));
    }

    @Test
    void fitScaleNeverExceedsTheBoxAndNeverExceedsNominal() {
        // room to spare: the nominal scale stands
        assertEquals(0.75f, ItemCountFormat.fitScale(6, 0.75f, 16));
        assertEquals(0.75f, ItemCountFormat.fitScale(12, 0.75f, 12));
        assertEquals(0.75f, ItemCountFormat.fitScale(18, 0.75f, 16), "16/18 is above the rung, so nothing shrinks");
        // the label overruns: shrink to the box
        assertEquals(16f / 40f, ItemCountFormat.fitScale(40, 0.5f, 16), 1e-6f);
        // degenerate box: the nominal scale is returned unchanged
        assertEquals(0.5f, ItemCountFormat.fitScale(24, 0.5f, 0));
        assertEquals(0.75f, ItemCountFormat.fitScale(0, 0.75f, 16));
    }

    @Test
    void glyphHeightFollowsTheScaleWithAOnePxFloor() {
        assertEquals(8, ItemCountFormat.glyphHeight(1.0f));
        assertEquals(6, ItemCountFormat.glyphHeight(0.75f));
        assertEquals(4, ItemCountFormat.glyphHeight(0.5f));
        assertEquals(1, ItemCountFormat.glyphHeight(0.05f));
    }
}
