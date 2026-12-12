package dev.vfyjxf.cloudlib.internal.ui.exclusion.cpu;

import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.inworld.space.OccupancyBitmap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Deterministic, exact rectilinear decomposition from an {@link OccupancyBitmap} into a compact
 * list of screen-space {@link Rect}s.
 * <p>
 * Stages:
 * <ol>
 *   <li>Optional connected-component despeckle dropping components smaller than
 *       {@code minComponentCells} (filters 1-cell stray cursor/particle artifacts).</li>
 *   <li>Sweep-line horizontal run extraction + exact vertical span merging: preserves concave,
 *       L-shaped, U-shaped, and hollow UI layouts without inflating them into giant AABBs.</li>
 *   <li>Exact rectangular-union merge followed by a budgeted minimum-waste merge when the count
 *       exceeds {@code maxRects}.</li>
 * </ol>
 */
public final class SweepLineRectDecomposer {

    private SweepLineRectDecomposer() {}

    public static List<Rect> decompose(
        OccupancyBitmap bitmap,
        int screenWidth,
        int screenHeight,
        int minComponentCells,
        int maxRects
    ) {
        int cols = bitmap.cellsWide();
        int rows = bitmap.cellsHigh();
        int cellSize = bitmap.cellSize();
        if (cols <= 0 || rows <= 0 || screenWidth <= 0 || screenHeight <= 0) {
            return List.of();
        }

        boolean[] grid = new boolean[cols * rows];
        int occupiedCount = 0;
        for (int cy = 0; cy < rows; cy++) {
            int rowBase = cy * cols;
            for (int cx = 0; cx < cols; cx++) {
                if (bitmap.isCellOccupied(cx, cy)) {
                    grid[rowBase + cx] = true;
                    occupiedCount++;
                }
            }
        }
        if (occupiedCount == 0) {
            return List.of();
        }

        if (minComponentCells > 1) {
            despeckle(grid, cols, rows, minComponentCells);
        }

        List<Rect> rects = sweepLineMerge(grid, cols, rows, cellSize, screenWidth, screenHeight);
        if (rects.isEmpty()) {
            return List.of();
        }

        int n = rects.size();
        int[] x0 = new int[n];
        int[] y0 = new int[n];
        int[] x1 = new int[n];
        int[] y1 = new int[n];
        for (int i = 0; i < n; i++) {
            Rect r = rects.get(i);
            x0[i] = r.x();
            y0[i] = r.y();
            x1[i] = r.right();
            y1[i] = r.bottom();
        }

        n = mergeExactUnions(x0, y0, x1, y1, n);
        if (maxRects > 0 && n > maxRects) {
            n = mergeToBudget(x0, y0, x1, y1, n, maxRects);
        }

        List<Rect> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            out.add(new Rect(x0[i], y0[i], x1[i] - x0[i], y1[i] - y0[i]));
        }
        out.sort(
            Comparator.comparingInt(Rect::y)
                    .thenComparingInt(Rect::x)
                    .thenComparingInt(Rect::height)
                    .thenComparingInt(Rect::width)
        );
        return List.copyOf(out);
    }

    private static void despeckle(boolean[] grid, int cols, int rows, int minComponentCells) {
        int total = cols * rows;
        boolean[] visited = new boolean[total];
        int[] queue = new int[total];
        for (int start = 0; start < total; start++) {
            if (!grid[start] || visited[start]) {
                continue;
            }
            int head = 0;
            int tail = 0;
            queue[tail++] = start;
            visited[start] = true;
            while (head < tail) {
                int idx = queue[head++];
                int cx = idx % cols;
                int cy = idx / cols;
                if (cx > 0) {
                    int n = idx - 1;
                    if (grid[n] && !visited[n]) {
                        visited[n] = true;
                        queue[tail++] = n;
                    }
                }
                if (cx + 1 < cols) {
                    int n = idx + 1;
                    if (grid[n] && !visited[n]) {
                        visited[n] = true;
                        queue[tail++] = n;
                    }
                }
                if (cy > 0) {
                    int n = idx - cols;
                    if (grid[n] && !visited[n]) {
                        visited[n] = true;
                        queue[tail++] = n;
                    }
                }
                if (cy + 1 < rows) {
                    int n = idx + cols;
                    if (grid[n] && !visited[n]) {
                        visited[n] = true;
                        queue[tail++] = n;
                    }
                }
            }
            if (tail < minComponentCells) {
                for (int i = 0; i < tail; i++) {
                    grid[queue[i]] = false;
                }
            }
        }
    }

    private static final class OpenSpan {
        final int x0;
        final int x1;
        final int y0;
        int y1;
        boolean extended;

        OpenSpan(int x0, int x1, int y0) {
            this.x0 = x0;
            this.x1 = x1;
            this.y0 = y0;
            this.y1 = y0 + 1;
            this.extended = true;
        }
    }

    private static List<Rect> sweepLineMerge(
        boolean[] grid,
        int cols,
        int rows,
        int cellSize,
        int screenWidth,
        int screenHeight
    ) {
        List<Rect> rects = new ArrayList<>();
        List<OpenSpan> open = new ArrayList<>();
        List<OpenSpan> nextOpen = new ArrayList<>();

        for (int cy = 0; cy < rows; cy++) {
            int rowBase = cy * cols;
            int openIdx = 0;
            int openSize = open.size();
            int cx = 0;
            while (cx < cols) {
                if (!grid[rowBase + cx]) {
                    cx++;
                    continue;
                }
                int runStart = cx;
                while (cx < cols && grid[rowBase + cx]) {
                    cx++;
                }
                int runEnd = cx;

                // Both `open` and current row runs are strictly sorted by x0, so matching is O(1) amortized.
                while (openIdx < openSize && open.get(openIdx).x0 < runStart) {
                    emitSpan(open.get(openIdx), cellSize, screenWidth, screenHeight, rects);
                    openIdx++;
                }
                if (openIdx < openSize) {
                    OpenSpan candidate = open.get(openIdx);
                    if (candidate.x0 == runStart && candidate.x1 == runEnd) {
                        candidate.y1 = cy + 1;
                        nextOpen.add(candidate);
                        openIdx++;
                        continue;
                    }
                }
                nextOpen.add(new OpenSpan(runStart, runEnd, cy));
            }

            while (openIdx < openSize) {
                emitSpan(open.get(openIdx), cellSize, screenWidth, screenHeight, rects);
                openIdx++;
            }
            open.clear();
            List<OpenSpan> swap = open;
            open = nextOpen;
            nextOpen = swap;
        }

        for (OpenSpan span : open) {
            emitSpan(span, cellSize, screenWidth, screenHeight, rects);
        }
        return rects;
    }

    private static void emitSpan(
        OpenSpan span,
        int cellSize,
        int screenWidth,
        int screenHeight,
        List<Rect> out
    ) {
        int x0 = Math.max(0, span.x0 * cellSize);
        int y0 = Math.max(0, span.y0 * cellSize);
        int x1 = Math.min(screenWidth, span.x1 * cellSize);
        int y1 = Math.min(screenHeight, span.y1 * cellSize);
        if (x1 > x0 && y1 > y0) {
            out.add(new Rect(x0, y0, x1 - x0, y1 - y0));
        }
    }

    /**
     * Exact rectangular-union merge in O(N log N) per pass via sorted horizontal and vertical sweeps
     * over primitive arrays (zero {@link Rect} allocations).
     */
    private static int mergeExactUnions(int[] x0, int[] y0, int[] x1, int[] y1, int count) {
        if (count <= 1) {
            return count;
        }
        Integer[] order = new Integer[count];
        int[] tx0 = new int[count];
        int[] ty0 = new int[count];
        int[] tx1 = new int[count];
        int[] ty1 = new int[count];

        boolean changed = true;
        int n = count;
        while (changed && n > 1) {
            changed = false;

            // Horizontal pass: same [y0, y1] and touching/overlapping along X
            int mergedH = sortAndMergeAxis(x0, y0, x1, y1, n, order, tx0, ty0, tx1, ty1, true);
            if (mergedH < n) {
                n = mergedH;
                changed = true;
            }

            // Vertical pass: same [x0, x1] and touching/overlapping along Y
            if (n > 1) {
                int mergedV = sortAndMergeAxis(x0, y0, x1, y1, n, order, tx0, ty0, tx1, ty1, false);
                if (mergedV < n) {
                    n = mergedV;
                    changed = true;
                }
            }
        }
        return n;
    }

    private static int sortAndMergeAxis(
        int[] x0,
        int[] y0,
        int[] x1,
        int[] y1,
        int n,
        Integer[] order,
        int[] tx0,
        int[] ty0,
        int[] tx1,
        int[] ty1,
        boolean horizontal
    ) {
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        if (horizontal) {
            Arrays.sort(order, 0, n, (a, b) -> {
                int cmp = Integer.compare(y0[a], y0[b]);
                if (cmp != 0) return cmp;
                cmp = Integer.compare(y1[a], y1[b]);
                if (cmp != 0) return cmp;
                return Integer.compare(x0[a], x0[b]);
            });
        } else {
            Arrays.sort(order, 0, n, (a, b) -> {
                int cmp = Integer.compare(x0[a], x0[b]);
                if (cmp != 0) return cmp;
                cmp = Integer.compare(x1[a], x1[b]);
                if (cmp != 0) return cmp;
                return Integer.compare(y0[a], y0[b]);
            });
        }

        int out = 0;
        for (int i = 0; i < n; i++) {
            int idx = order[i];
            int ax0 = x0[idx];
            int ay0 = y0[idx];
            int ax1 = x1[idx];
            int ay1 = y1[idx];
            if (out > 0) {
                int prev = out - 1;
                if (horizontal && ty0[prev] == ay0 && ty1[prev] == ay1 && ax0 <= tx1[prev]) {
                    if (ax1 > tx1[prev]) {
                        tx1[prev] = ax1;
                    }
                    continue;
                }
                if (!horizontal && tx0[prev] == ax0 && tx1[prev] == ax1 && ay0 <= ty1[prev]) {
                    if (ay1 > ty1[prev]) {
                        ty1[prev] = ay1;
                    }
                    continue;
                }
            }
            tx0[out] = ax0;
            ty0[out] = ay0;
            tx1[out] = ax1;
            ty1[out] = ay1;
            out++;
        }
        System.arraycopy(tx0, 0, x0, 0, out);
        System.arraycopy(ty0, 0, y0, 0, out);
        System.arraycopy(tx1, 0, x1, 0, out);
        System.arraycopy(ty1, 0, y1, 0, out);
        return out;
    }

    /**
     * Reduces {@code count} rectangles down to {@code maxRects} with zero inner-loop allocations:
     * <ol>
     *   <li>When {@code count > 128} (e.g. dense item-grid screens with 1,000+ jagged strips),
     *       runs O(N log N) spatial-window batch merges until {@code count <= 96}.</li>
     *   <li>Finishes with exact minimum-waste pairwise greedy merging on the remaining compact set.</li>
     * </ol>
     */
    private static int mergeToBudget(int[] x0, int[] y0, int[] x1, int[] y1, int count, int maxRects) {
        int n = count;
        int windowThreshold = Math.max(96, maxRects * 3);
        if (n > windowThreshold) {
            n = spatialBatchReduce(x0, y0, x1, y1, n, windowThreshold);
        }

        // Exact greedy min-waste merge on the remaining <= windowThreshold rects (primitive arrays, 0 allocs).
        while (n > maxRects) {
            int bestI = 0;
            int bestJ = 1;
            long bestWaste = Long.MAX_VALUE;
            long bestBboxArea = Long.MAX_VALUE;

            for (int i = 0; i < n; i++) {
                int ax0 = x0[i];
                int ay0 = y0[i];
                int ax1 = x1[i];
                int ay1 = y1[i];
                long areaA = (long) (ax1 - ax0) * (ay1 - ay0);
                for (int j = i + 1; j < n; j++) {
                    int bx0 = x0[j];
                    int by0 = y0[j];
                    int bx1 = x1[j];
                    int by1 = y1[j];
                    int mx0 = Math.min(ax0, bx0);
                    int my0 = Math.min(ay0, by0);
                    int mx1 = Math.max(ax1, bx1);
                    int my1 = Math.max(ay1, by1);
                    long bboxArea = (long) (mx1 - mx0) * (my1 - my0);
                    long areaB = (long) (bx1 - bx0) * (by1 - by0);
                    int ix = Math.min(ax1, bx1) - Math.max(ax0, bx0);
                    int iy = Math.min(ay1, by1) - Math.max(ay0, by0);
                    long interArea = (ix > 0 && iy > 0) ? (long) ix * iy : 0L;
                    long waste = bboxArea - (areaA + areaB - interArea);
                    if (waste < bestWaste || (waste == bestWaste && bboxArea < bestBboxArea)) {
                        bestWaste = waste;
                        bestBboxArea = bboxArea;
                        bestI = i;
                        bestJ = j;
                    }
                }
            }

            x0[bestI] = Math.min(x0[bestI], x0[bestJ]);
            y0[bestI] = Math.min(y0[bestI], y0[bestJ]);
            x1[bestI] = Math.max(x1[bestI], x1[bestJ]);
            y1[bestI] = Math.max(y1[bestI], y1[bestJ]);
            int last = n - 1;
            if (bestJ != last) {
                x0[bestJ] = x0[last];
                y0[bestJ] = y0[last];
                x1[bestJ] = x1[last];
                y1[bestJ] = y1[last];
            }
            n = last;
        }
        return n;
    }

    private static int spatialBatchReduce(int[] x0, int[] y0, int[] x1, int[] y1, int count, int targetCount) {
        final int lookahead = 16;
        int n = count;
        Integer[] order = new Integer[n];
        boolean[] consumed = new boolean[n];
        int[] nx0 = new int[n];
        int[] ny0 = new int[n];
        int[] nx1 = new int[n];
        int[] ny1 = new int[n];

        while (n > targetCount) {
            for (int i = 0; i < n; i++) {
                order[i] = i;
                consumed[i] = false;
            }
            // Sort by coarse vertical bands (32px) then X so spatially adjacent item-grid strips sit together.
            Arrays.sort(order, 0, n, (a, b) -> {
                int bandCmp = Integer.compare(y0[a] >>> 5, y0[b] >>> 5);
                if (bandCmp != 0) return bandCmp;
                int xCmp = Integer.compare(x0[a], x0[b]);
                if (xCmp != 0) return xCmp;
                return Integer.compare(y0[a], y0[b]);
            });

            int out = 0;
            int remaining = n;
            for (int pos = 0; pos < n; pos++) {
                int i = order[pos];
                if (consumed[i]) {
                    continue;
                }
                if (remaining <= targetCount) {
                    consumed[i] = true;
                    nx0[out] = x0[i];
                    ny0[out] = y0[i];
                    nx1[out] = x1[i];
                    ny1[out] = y1[i];
                    out++;
                    continue;
                }
                int ax0 = x0[i];
                int ay0 = y0[i];
                int ax1 = x1[i];
                int ay1 = y1[i];
                long areaA = (long) (ax1 - ax0) * (ay1 - ay0);

                int bestJ = -1;
                long bestWaste = Long.MAX_VALUE;
                long bestBboxArea = Long.MAX_VALUE;
                int limit = Math.min(n, pos + 1 + lookahead);
                for (int nextPos = pos + 1; nextPos < limit; nextPos++) {
                    int j = order[nextPos];
                    if (consumed[j]) {
                        continue;
                    }
                    int bx0 = x0[j];
                    int by0 = y0[j];
                    int bx1 = x1[j];
                    int by1 = y1[j];
                    int mx0 = Math.min(ax0, bx0);
                    int my0 = Math.min(ay0, by0);
                    int mx1 = Math.max(ax1, bx1);
                    int my1 = Math.max(ay1, by1);
                    long bboxArea = (long) (mx1 - mx0) * (my1 - my0);
                    long areaB = (long) (bx1 - bx0) * (by1 - by0);
                    int ix = Math.min(ax1, bx1) - Math.max(ax0, bx0);
                    int iy = Math.min(ay1, by1) - Math.max(ay0, by0);
                    long interArea = (ix > 0 && iy > 0) ? (long) ix * iy : 0L;
                    long waste = bboxArea - (areaA + areaB - interArea);
                    if (waste < bestWaste || (waste == bestWaste && bboxArea < bestBboxArea)) {
                        bestWaste = waste;
                        bestBboxArea = bboxArea;
                        bestJ = j;
                    }
                }

                consumed[i] = true;
                if (bestJ >= 0) {
                    consumed[bestJ] = true;
                    nx0[out] = Math.min(ax0, x0[bestJ]);
                    ny0[out] = Math.min(ay0, y0[bestJ]);
                    nx1[out] = Math.max(ax1, x1[bestJ]);
                    ny1[out] = Math.max(ay1, y1[bestJ]);
                    remaining--;
                } else {
                    nx0[out] = ax0;
                    ny0[out] = ay0;
                    nx1[out] = ax1;
                    ny1[out] = ay1;
                }
                out++;
            }

            if (out >= n) {
                break;
            }
            System.arraycopy(nx0, 0, x0, 0, out);
            System.arraycopy(ny0, 0, y0, 0, out);
            System.arraycopy(nx1, 0, x1, 0, out);
            System.arraycopy(ny1, 0, y1, 0, out);
            n = out;
        }
        return n;
    }
}
