package dev.vfyjxf.cloudlib.internal.ui.exclusion.cpu;

import dev.vfyjxf.cloudlib.api.math.Pos;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OccupancyGridDecoderTest {

    @Test
    void decodesCleanGridWithBaselineZero() {
        int gridW = 4;
        int gridH = 3;
        ByteBuffer buf = ByteBuffer.allocate(gridW * gridH * 4);
        // Mark cell (1, 1) and (2, 1) as occupied at stencil >= 1
        setRgba(buf, gridW, 1, 1, 255, 0, 255, 255);
        setRgba(buf, gridW, 2, 1, 255, 255, 255, 255);

        OccupancyGridDecoder.DecodedGrid decoded = OccupancyGridDecoder.decodeRgbaGrid(buf, gridW, gridH, 32, 24, 8);

        assertEquals(0, decoded.baselineLevel());
        assertEquals(2, decoded.occupiedCells());
        assertTrue(decoded.bitmap().isCellOccupied(1, 1));
        assertTrue(decoded.bitmap().isCellOccupied(2, 1));
        assertFalse(decoded.bitmap().isCellOccupied(0, 0));
        assertFalse(decoded.bitmap().isCellOccupied(3, 2));
    }

    @Test
    void detectsAndSubtractsUngatedFullscreenBackdropBaseline() {
        int gridW = 4;
        int gridH = 4;
        ByteBuffer buf = ByteBuffer.allocate(gridW * gridH * 4);
        // Simulate an un-gated modded fullscreen dim pass: every pixel has stencil >= 1 (R=255, B=255)
        for (int cy = 0; cy < gridH; cy++) {
            for (int cx = 0; cx < gridW; cx++) {
                setRgba(buf, gridW, cx, cy, 255, 0, 255, 255);
            }
        }
        // Only a 2x2 UI panel in the center has stencil >= 2 (G=255)
        setRgba(buf, gridW, 1, 1, 255, 255, 255, 255);
        setRgba(buf, gridW, 2, 1, 255, 255, 255, 255);
        setRgba(buf, gridW, 1, 2, 255, 255, 255, 255);
        setRgba(buf, gridW, 2, 2, 255, 255, 255, 255);

        OccupancyGridDecoder.DecodedGrid decoded = OccupancyGridDecoder.decodeRgbaGrid(buf, gridW, gridH, 32, 32, 8);

        assertEquals(1, decoded.baselineLevel());
        assertEquals(4, decoded.occupiedCells());
        assertFalse(decoded.bitmap().isCellOccupied(0, 0));
        assertFalse(decoded.bitmap().isCellOccupied(3, 3));
        assertTrue(decoded.bitmap().isOccupied(new Pos(10, 10)));
        assertTrue(decoded.bitmap().isOccupied(new Pos(20, 20)));
    }

    @Test
    void doesNotLiftBaselineWhenEntireScreenIsSolidUiAtLevelTwo() {
        int gridW = 3;
        int gridH = 3;
        ByteBuffer buf = ByteBuffer.allocate(gridW * gridH * 4);
        for (int cy = 0; cy < gridH; cy++) {
            for (int cx = 0; cx < gridW; cx++) {
                setRgba(buf, gridW, cx, cy, 255, 255, 255, 255);
            }
        }

        OccupancyGridDecoder.DecodedGrid decoded = OccupancyGridDecoder.decodeRgbaGrid(buf, gridW, gridH, 24, 24, 8);

        assertEquals(0, decoded.baselineLevel());
        assertEquals(9, decoded.occupiedCells());
    }

    @Test
    void decodesMultiLayerMinMaxGridWithBaselineTwo() {
        int gridW = 3;
        int gridH = 3;
        byte[] min = new byte[gridW * gridH];
        byte[] max = new byte[gridW * gridH];
        for (int i = 0; i < min.length; i++) {
            min[i] = 2;
            max[i] = 2;
        }
        max[4] = 3; // center cell has UI drawn above two fullscreen backdrops

        OccupancyGridDecoder.DecodedGrid decoded = OccupancyGridDecoder
                .decodeMinMaxGrid(min, max, gridW, gridH, 24, 24, 8);

        assertEquals(2, decoded.baselineLevel());
        assertEquals(1, decoded.occupiedCells());
        assertTrue(decoded.bitmap().isCellOccupied(1, 1));
        assertFalse(decoded.bitmap().isCellOccupied(0, 0));
    }

    private static void setRgba(ByteBuffer buf, int gridW, int cx, int cy, int r, int g, int b, int a) {
        int offset = (cy * gridW + cx) * 4;
        buf.put(offset, (byte) r);
        buf.put(offset + 1, (byte) g);
        buf.put(offset + 2, (byte) b);
        buf.put(offset + 3, (byte) a);
    }
}
