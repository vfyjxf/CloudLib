package dev.vfyjxf.cloudlib.internal.ui.exclusion.cpu;

import dev.vfyjxf.cloudlib.api.ui.inworld.space.OccupancyBitmap;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;

/**
 * Temporal hysteresis filter for screen occupancy grids: fast attack (newly occupied cells take
 * effect immediately) paired with slow release (vacated cells remain occupied for
 * {@code releaseHysteresisFrames} captures before clearing) to eliminate 1-frame flicker from
 * animated widgets, blinking cursors, or transient sprite changes.
 */
public final class OccupancyStabilizer {

    private int cols;
    private int rows;
    private int cellSize;
    private int screenWidth;
    private int screenHeight;
    private int[] holdFrames = new int[0];
    private boolean[] stable = new boolean[0];
    private long version;
    private boolean initialized;

    public record Result(
        OccupancyBitmap stabilizedBitmap,
        long version,
        boolean changed,
        boolean hasPendingRelease
    ) {}

    public long version() {
        return version;
    }

    public void reset() {
        Arrays.fill(holdFrames, 0);
        Arrays.fill(stable, false);
        initialized = false;
    }

    public Result observe(
        OccupancyBitmap raw,
        int screenWidth,
        int screenHeight,
        int releaseHysteresisFrames
    ) {
        int nextCols = raw.cellsWide();
        int nextRows = raw.cellsHigh();
        int nextCellSize = raw.cellSize();
        int safeHysteresis = Math.max(0, releaseHysteresisFrames);

        boolean dimensionsChanged = !initialized
                || nextCols != cols
                || nextRows != rows
                || nextCellSize != cellSize
                || screenWidth != this.screenWidth
                || screenHeight != this.screenHeight;

        if (dimensionsChanged) {
            cols = nextCols;
            rows = nextRows;
            cellSize = nextCellSize;
            this.screenWidth = Math.max(1, screenWidth);
            this.screenHeight = Math.max(1, screenHeight);
            int total = cols * rows;
            if (holdFrames.length != total) {
                holdFrames = new int[total];
                stable = new boolean[total];
            } else {
                Arrays.fill(holdFrames, 0);
                Arrays.fill(stable, false);
            }
            initialized = true;
        }

        OccupancyBitmap out = new OccupancyBitmap(this.screenWidth, this.screenHeight, cellSize);
        boolean changed = dimensionsChanged;
        boolean hasPendingRelease = false;
        for (int cy = 0; cy < rows; cy++) {
            int rowBase = cy * cols;
            for (int cx = 0; cx < cols; cx++) {
                int idx = rowBase + cx;
                boolean rawOccupied = raw.isCellOccupied(cx, cy);
                boolean nextOccupied;
                if (rawOccupied) {
                    holdFrames[idx] = safeHysteresis;
                    nextOccupied = true;
                } else if (holdFrames[idx] > 0) {
                    holdFrames[idx]--;
                    nextOccupied = true;
                    hasPendingRelease = true;
                } else {
                    nextOccupied = false;
                }
                if (stable[idx] != nextOccupied) {
                    stable[idx] = nextOccupied;
                    changed = true;
                }
                if (nextOccupied) {
                    out.setCell(cx, cy, true);
                }
            }
        }

        if (changed) {
            version++;
        }
        return new Result(out, version, changed, hasPendingRelease);
    }

    public @Nullable OccupancyBitmap currentBitmap() {
        if (!initialized || cols <= 0 || rows <= 0) {
            return null;
        }
        OccupancyBitmap out = new OccupancyBitmap(screenWidth, screenHeight, cellSize);
        for (int cy = 0; cy < rows; cy++) {
            int rowBase = cy * cols;
            for (int cx = 0; cx < cols; cx++) {
                if (stable[rowBase + cx]) {
                    out.setCell(cx, cy, true);
                }
            }
        }
        return out;
    }
}
