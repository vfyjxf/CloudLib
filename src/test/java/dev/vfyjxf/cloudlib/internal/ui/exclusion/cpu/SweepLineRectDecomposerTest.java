package dev.vfyjxf.cloudlib.internal.ui.exclusion.cpu;

import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.inworld.space.OccupancyBitmap;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SweepLineRectDecomposerTest {

    @Test
    void decomposesLShapeWithoutInflatingConcaveNotch() {
        OccupancyBitmap bitmap = new OccupancyBitmap(64, 64, 8);
        // Main panel: [8, 40) x [8, 40)
        bitmap.mark(new Rect(8, 8, 32, 32));
        // Side tab attached to top-right: [40, 56) x [8, 24)
        bitmap.mark(new Rect(40, 8, 16, 16));

        List<Rect> rects = SweepLineRectDecomposer.decompose(bitmap, 64, 64, 1, 32);

        assertEquals(2, rects.size());
        assertEquals(new Rect(8, 8, 48, 16), rects.get(0));
        assertEquals(new Rect(8, 24, 32, 16), rects.get(1));

        // Verify the empty concave notch [40, 56) x [24, 40) is NOT covered by any emitted rect
        Rect notch = new Rect(40, 24, 16, 16);
        for (Rect rect : rects) {
            assertFalse(rect.intersects(notch), "concave notch must remain free");
        }
    }

    @Test
    void despecklesIsolatedSingleCellArtifacts() {
        OccupancyBitmap bitmap = new OccupancyBitmap(64, 64, 8);
        // Isolated 1-cell noise at (0, 0)
        bitmap.setCell(0, 0, true);
        // Real 2x2 widget at (3..4, 3..4)
        bitmap.mark(new Rect(24, 24, 16, 16));

        List<Rect> rects = SweepLineRectDecomposer.decompose(bitmap, 64, 64, 2, 32);

        assertEquals(List.of(new Rect(24, 24, 16, 16)), rects);
    }

    @Test
    void respectsMaxRectsBudgetByMergingMinimumWastePairs() {
        OccupancyBitmap bitmap = new OccupancyBitmap(128, 64, 8);
        // Four separate 2x2 islands spaced along X
        bitmap.mark(new Rect(0, 8, 16, 16));
        bitmap.mark(new Rect(24, 8, 16, 16));
        bitmap.mark(new Rect(64, 8, 16, 16));
        bitmap.mark(new Rect(88, 8, 16, 16));

        List<Rect> rects = SweepLineRectDecomposer.decompose(bitmap, 128, 64, 1, 2);

        assertEquals(2, rects.size());
        assertEquals(new Rect(0, 8, 40, 16), rects.get(0));
        assertEquals(new Rect(64, 8, 40, 16), rects.get(1));
    }

    @Test
    void clipsLastCellColumnAndRowToExactScreenDimensions() {
        OccupancyBitmap bitmap = new OccupancyBitmap(50, 30, 8);
        bitmap.mark(new Rect(0, 0, 50, 30));

        List<Rect> rects = SweepLineRectDecomposer.decompose(bitmap, 50, 30, 1, 32);

        assertEquals(List.of(new Rect(0, 0, 50, 30)), rects);
        assertTrue(rects.get(0).right() <= 50 && rects.get(0).bottom() <= 30);
    }
}
