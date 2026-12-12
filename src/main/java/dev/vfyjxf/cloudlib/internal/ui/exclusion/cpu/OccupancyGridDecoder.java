package dev.vfyjxf.cloudlib.internal.ui.exclusion.cpu;

import dev.vfyjxf.cloudlib.api.ui.inworld.space.OccupancyBitmap;

import java.nio.ByteBuffer;

/**
 * Pure-Java decoder that converts GPU-reduced RGBA8 occupancy grid bytes (or raw stencil grids)
 * into a CloudLib {@link OccupancyBitmap}, automatically detecting and subtracting uniform
 * full-screen backdrop baselines (e.g. modded screens drawing a custom dim overlay without calling
 * {@code Screen#renderTransparentBackground}).
 */
public final class OccupancyGridDecoder {

    /** Threshold for normalized 0..255 boolean channel output from the max-reduction shader. */
    private static final int channelThreshold = 128;
    private static final ThreadLocal<byte[]> scratchRgba = ThreadLocal.withInitial(() -> new byte[0]);

    private OccupancyGridDecoder() {}

    public record DecodedGrid(OccupancyBitmap bitmap, int baselineLevel, int occupiedCells) {}

    /**
     * Decodes a top-down {@code gridW × gridH} RGBA8 buffer produced by the GPU reduction shader:
     * <ul>
     *   <li>{@code R >= 128}: at least one pixel in the cell had {@code stencil >= 1}</li>
     *   <li>{@code G >= 128}: at least one pixel in the cell had {@code stencil >= 2}</li>
     *   <li>{@code B >= 128}: every pixel in the cell had {@code stencil >= 1}</li>
     *   <li>{@code A}: normalized coverage hint</li>
     * </ul>
     */
    public static DecodedGrid decodeRgbaGrid(
        ByteBuffer rgbaBytes,
        int gridW,
        int gridH,
        int screenWidth,
        int screenHeight,
        int cellSize
    ) {
        if (gridW <= 0 || gridH <= 0) {
            throw new IllegalArgumentException("grid dimensions must be positive: " + gridW + "x" + gridH);
        }
        int totalCells = gridW * gridH;
        int totalBytes = totalCells * 4;
        if (rgbaBytes.remaining() < totalBytes) {
            throw new IllegalArgumentException(
                "RGBA buffer too small: need " + totalBytes + ", got " + rgbaBytes.remaining()
            );
        }

        // Bulk-copy direct PBO bytes into a reusable heap array once to avoid per-byte JNI overhead.
        byte[] bytes = scratchRgba.get();
        if (bytes.length < totalBytes) {
            bytes = new byte[totalBytes];
            scratchRgba.set(bytes);
        }
        rgbaBytes.duplicate().get(bytes, 0, totalBytes);

        int fullyCoveredAt1 = 0;
        boolean anyCellEmptyAt2 = false;
        for (int offset = 0; offset < totalBytes; offset += 4) {
            int g = bytes[offset + 1] & 0xFF;
            int b = bytes[offset + 2] & 0xFF;
            if (b >= channelThreshold) {
                fullyCoveredAt1++;
            }
            if (g < channelThreshold) {
                anyCellEmptyAt2 = true;
            }
        }
        boolean cornersCoveredAt1 = isChannelSet(bytes, gridW, 0, 0, 2)
                && isChannelSet(bytes, gridW, gridW - 1, 0, 2)
                && isChannelSet(bytes, gridW, 0, gridH - 1, 2)
                && isChannelSet(bytes, gridW, gridW - 1, gridH - 1, 2);

        // If all four corners and >= 98% of cells have every pixel >= 1 AND free space exists at
        // level 2, an un-gated fullscreen dimmer wrote stencil=1 everywhere: lift baseline to 1.
        boolean fullscreenBackdropDetected = cornersCoveredAt1
                && (long) fullyCoveredAt1 * 100L >= (long) totalCells * 98L
                && anyCellEmptyAt2;
        int baseline = fullscreenBackdropDetected ? 1 : 0;
        int channelOffset = baseline == 1 ? 1 : 0;

        OccupancyBitmap bitmap = new OccupancyBitmap(Math.max(1, screenWidth), Math.max(1, screenHeight), cellSize);
        int maxCx = Math.min(gridW, bitmap.cellsWide());
        int maxCy = Math.min(gridH, bitmap.cellsHigh());
        int occupied = 0;

        for (int cy = 0; cy < maxCy; cy++) {
            int rowStart = cy * gridW * 4 + channelOffset;
            for (int cx = 0; cx < maxCx; cx++) {
                if ((bytes[rowStart + cx * 4] & 0xFF) >= channelThreshold) {
                    bitmap.setCell(cx, cy, true);
                    occupied++;
                }
            }
        }
        return new DecodedGrid(bitmap, baseline, occupied);
    }

    private static boolean isChannelSet(byte[] bytes, int gridW, int cx, int cy, int channelOffset) {
        int offset = (cy * gridW + cx) * 4 + channelOffset;
        return (bytes[offset] & 0xFF) >= channelThreshold;
    }

    /**
     * Decodes a synthetic or raw {@code gridW × gridH} pair of {@code (cellMin, cellMax)} 8-bit
     * stencil values into an {@link OccupancyBitmap} with automatic baseline subtraction.
     * Primarily useful for deterministic headless unit testing of arbitrary overdraw levels.
     */
    public static DecodedGrid decodeMinMaxGrid(
        byte[] cellMin,
        byte[] cellMax,
        int gridW,
        int gridH,
        int screenWidth,
        int screenHeight,
        int cellSize
    ) {
        int totalCells = gridW * gridH;
        if (cellMin.length < totalCells || cellMax.length < totalCells) {
            throw new IllegalArgumentException("min/max arrays smaller than grid " + gridW + "x" + gridH);
        }

        int globalMin = 255;
        for (int i = 0; i < totalCells; i++) {
            int v = cellMin[i] & 0xFF;
            if (v < globalMin) {
                globalMin = v;
                if (globalMin == 0) {
                    break;
                }
            }
        }

        int baseline = 0;
        if (globalMin > 0) {
            boolean hasBackdropCells = false;
            for (int i = 0; i < totalCells; i++) {
                if ((cellMax[i] & 0xFF) == globalMin) {
                    hasBackdropCells = true;
                    break;
                }
            }
            if (hasBackdropCells) {
                baseline = globalMin;
            }
        }

        OccupancyBitmap bitmap = new OccupancyBitmap(Math.max(1, screenWidth), Math.max(1, screenHeight), cellSize);
        int maxCx = Math.min(gridW, bitmap.cellsWide());
        int maxCy = Math.min(gridH, bitmap.cellsHigh());
        int occupied = 0;
        for (int cy = 0; cy < maxCy; cy++) {
            int row = cy * gridW;
            for (int cx = 0; cx < maxCx; cx++) {
                if ((cellMax[row + cx] & 0xFF) > baseline) {
                    bitmap.setCell(cx, cy, true);
                    occupied++;
                }
            }
        }
        return new DecodedGrid(bitmap, baseline, occupied);
    }
}
