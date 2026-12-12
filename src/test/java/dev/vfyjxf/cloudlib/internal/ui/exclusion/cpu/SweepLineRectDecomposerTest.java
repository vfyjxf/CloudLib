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

    @Test
    void decomposesDenseFragmentedJeiLikeScreenRapidlyWithinBudget() {
        // Simulate a 1080p GUI scale 2 screen (960x540) at cellSize=2 with 200+ jagged JEI item icons
        // that previously produced ~1,500+ strips and stalled the render thread in O(N^3) merging.
        OccupancyBitmap bitmap = new OccupancyBitmap(960, 540, 2);
        // Center crafting container
        bitmap.mark(new Rect(392, 187, 176, 166));
        // 12x16 grid of jagged diamond-shaped 16x16 JEI icons on the right side
        for (int row = 0; row < 16; row++) {
            int baseY = 20 + row * 24;
            for (int col = 0; col < 12; col++) {
                int baseX = 680 + col * 22;
                for (int dy = 0; dy < 8; dy++) {
                    int inset = Math.abs(dy - 3);
                    bitmap.mark(new Rect(baseX + inset * 2, baseY + dy * 2, 16 - inset * 4, 2));
                }
            }
        }

        // Warm up JIT once so timing measures algorithm cost rather than cold classloading/compilation.
        SweepLineRectDecomposer.decompose(bitmap, 960, 540, 2, 32);

        long startNs = System.nanoTime();
        List<Rect> rects = SweepLineRectDecomposer.decompose(bitmap, 960, 540, 2, 32);
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;

        assertFalse(rects.isEmpty());
        assertTrue(rects.size() <= 32, "must honor maxRects budget, got " + rects.size());
        assertTrue(elapsedMs < 100L, "dense decomposition must finish in milliseconds, took " + elapsedMs + "ms");
    }
}
