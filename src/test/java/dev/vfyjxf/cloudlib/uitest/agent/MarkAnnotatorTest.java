package dev.vfyjxf.cloudlib.uitest.agent;

import dev.vfyjxf.cloudlib.api.math.Rect;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * The numbered-box renderer, driven against a plain {@code int[]} surface: borders ring exactly
 * the box, the label badge carries the manifest number in the 3x5 font, everything clamps to the
 * frame, and a thicker cell scales every stroke.
 */
class MarkAnnotatorTest {

    @Test
    void aBoxGetsABorderAndItsNumber() {
        ArrayPixels pixels = new ArrayPixels(32, 24);
        MarkAnnotator.annotate(pixels, List.of(new Rect(4, 3, 10, 8)), 1);

        // the border rings the box, one pixel thick
        assertEquals(MarkAnnotator.markArgb, pixels.at(4, 10));
        assertEquals(MarkAnnotator.markArgb, pixels.at(13, 3));
        assertEquals(MarkAnnotator.markArgb, pixels.at(13, 10));
        assertEquals(MarkAnnotator.markArgb, pixels.at(4, 3));

        // the label badge sits at the top-left corner: 5x7 of accent for a one-digit number
        assertEquals(MarkAnnotator.markArgb, pixels.at(4, 5));
        assertEquals(MarkAnnotator.markArgb, pixels.at(8, 9));

        // digit 1, centered column inked: the badge's top row middle is ink, its neighbours fill
        assertEquals(MarkAnnotator.inkArgb, pixels.at(6, 4));
        assertEquals(MarkAnnotator.markArgb, pixels.at(5, 4));
        assertEquals(MarkAnnotator.inkArgb, pixels.at(6, 8));
    }

    @Test
    void theLabelSpellsTheManifestNumber() {
        ArrayPixels pixels = new ArrayPixels(48, 24);
        // digit 5's glyph is ### / #.. / ### / ..# / ###
        MarkAnnotator.annotate(
            pixels,
            List.of(
                new Rect(0, 0, 4, 4),
                new Rect(0, 0, 4, 4),
                new Rect(0, 0, 4, 4),
                new Rect(0, 0, 4, 4),
                new Rect(20, 10, 8, 8)
            ),
            1
        );

        // box five's label starts at (20,10); digit 5 inks row 0 across, column 0 of row 1
        assertEquals(MarkAnnotator.inkArgb, pixels.at(21, 11));
        assertEquals(MarkAnnotator.inkArgb, pixels.at(22, 11));
        assertEquals(MarkAnnotator.inkArgb, pixels.at(23, 11));
        assertEquals(MarkAnnotator.inkArgb, pixels.at(21, 12));
        assertEquals(MarkAnnotator.markArgb, pixels.at(22, 12));
        assertEquals(MarkAnnotator.inkArgb, pixels.at(23, 14));
        assertEquals(MarkAnnotator.markArgb, pixels.at(21, 14));
    }

    @Test
    void aTwoDigitNumberWidensTheBadge() {
        ArrayPixels pixels = new ArrayPixels(64, 24);
        List<Rect> boxes = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            boxes.add(new Rect(0, 0, 2, 2));
        }
        boxes.add(new Rect(20, 10, 8, 8));
        MarkAnnotator.annotate(pixels, boxes, 1);

        // badge twelve is (2*4+1)=9 wide, 7 tall: still accent at its far edge, none beyond it
        assertEquals(MarkAnnotator.markArgb, pixels.at(28, 16));
        assertNotEquals(MarkAnnotator.markArgb, pixels.at(29, 16));
        // digit 1 then digit 2: digit 2's bottom row is fully inked at x+5..x+7
        assertEquals(MarkAnnotator.inkArgb, pixels.at(25, 15));
        assertEquals(MarkAnnotator.inkArgb, pixels.at(26, 15));
        assertEquals(MarkAnnotator.inkArgb, pixels.at(27, 15));
    }

    @Test
    void everythingClampsToTheFrame() {
        ArrayPixels pixels = new ArrayPixels(16, 16);
        // reaching past every edge at once; the int[] surface throws if any write escapes
        MarkAnnotator.annotate(pixels, List.of(new Rect(-4, -4, 12, 12), new Rect(8, 8, 20, 20)), 1);

        assertEquals(MarkAnnotator.markArgb, pixels.at(0, 0));
        assertEquals(MarkAnnotator.markArgb, pixels.at(15, 15));
        // the first box's clamped border still runs along the image edge
        assertEquals(MarkAnnotator.markArgb, pixels.at(4, 0));
    }

    @Test
    void aThickerCellScalesBorderAndFont() {
        ArrayPixels pixels = new ArrayPixels(48, 32);
        MarkAnnotator.annotate(pixels, List.of(new Rect(6, 6, 12, 10)), 2);

        // two-pixel border
        assertEquals(MarkAnnotator.markArgb, pixels.at(6, 7));
        assertEquals(MarkAnnotator.markArgb, pixels.at(7, 7));
        // badge is 10x14 at cell 2, digit 1's column is two cells wide
        assertEquals(MarkAnnotator.inkArgb, pixels.at(10, 8));
        assertEquals(MarkAnnotator.inkArgb, pixels.at(11, 8));
        assertEquals(MarkAnnotator.markArgb, pixels.at(8, 8));
    }

    @Test
    void coincidentBoxesShiftTheirBadgesApart() {
        ArrayPixels pixels = new ArrayPixels(48, 24);
        // two identical boxes: badge 1 keeps the corner, badge 2 stands one badge-width right
        MarkAnnotator.annotate(pixels, List.of(new Rect(2, 2, 20, 12), new Rect(2, 2, 20, 12)), 1);

        // badge 1 at (2,2): digit 1's inked column
        assertEquals(MarkAnnotator.inkArgb, pixels.at(4, 3));
        // badge 2 at (7,2): digit 2's fully inked top row
        assertEquals(MarkAnnotator.inkArgb, pixels.at(8, 3));
        assertEquals(MarkAnnotator.inkArgb, pixels.at(9, 3));
        assertEquals(MarkAnnotator.inkArgb, pixels.at(10, 3));
    }

    /** A pixel surface over a flat array, so a write outside the frame fails the test. */
    private static final class ArrayPixels implements MarkAnnotator.Pixels {

        private final int width;
        private final int height;
        private final int[] data;

        ArrayPixels(int width, int height) {
            this.width = width;
            this.height = height;
            this.data = new int[width * height];
        }

        @Override
        public int width() {
            return width;
        }

        @Override
        public int height() {
            return height;
        }

        @Override
        public void set(int x, int y, int argb) {
            data[y * width + x] = argb;
        }

        int at(int x, int y) {
            return data[y * width + x];
        }
    }
}
