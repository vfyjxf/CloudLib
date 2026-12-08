package dev.vfyjxf.cloudlib.internal.ui.exclusion.cpu;

import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.inworld.space.OccupancyBitmap;

import java.util.ArrayList;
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

        mergeExactUnions(rects);
        if (maxRects > 0 && rects.size() > maxRects) {
            mergeToBudget(rects, maxRects);
        }

        rects.sort(
            Comparator.comparingInt(Rect::y)
                    .thenComparingInt(Rect::x)
                    .thenComparingInt(Rect::height)
                    .thenComparingInt(Rect::width)
        );
        return List.copyOf(rects);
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
            for (OpenSpan span : open) {
                span.extended = false;
            }
            int rowBase = cy * cols;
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

                OpenSpan matched = null;
                for (OpenSpan span : open) {
                    if (!span.extended && span.x0 == runStart && span.x1 == runEnd) {
                        matched = span;
                        break;
                    }
                }
                if (matched != null) {
                    matched.y1 = cy + 1;
                    matched.extended = true;
                    nextOpen.add(matched);
                } else {
                    nextOpen.add(new OpenSpan(runStart, runEnd, cy));
                }
            }

            for (OpenSpan span : open) {
                if (!span.extended) {
                    emitSpan(span, cellSize, screenWidth, screenHeight, rects);
                }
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

    private static void mergeExactUnions(List<Rect> rects) {
        boolean changed = true;
        while (changed) {
            changed = false;
            outer : for (int i = 0; i < rects.size(); i++) {
                for (int j = i + 1; j < rects.size(); j++) {
                    Rect a = rects.get(i);
                    Rect b = rects.get(j);
                    Rect bbox = boundingBox(a, b);
                    long unionArea = area(a) + area(b) - intersectionArea(a, b);
                    if (area(bbox) == unionArea) {
                        rects.set(i, bbox);
                        rects.remove(j);
                        changed = true;
                        break outer;
                    }
                }
            }
        }
    }

    private static void mergeToBudget(List<Rect> rects, int maxRects) {
        while (rects.size() > maxRects) {
            int bestI = 0;
            int bestJ = 1;
            long bestWaste = Long.MAX_VALUE;
            long bestBboxArea = Long.MAX_VALUE;

            for (int i = 0; i < rects.size(); i++) {
                Rect a = rects.get(i);
                for (int j = i + 1; j < rects.size(); j++) {
                    Rect b = rects.get(j);
                    Rect bbox = boundingBox(a, b);
                    long bboxArea = area(bbox);
                    long unionArea = area(a) + area(b) - intersectionArea(a, b);
                    long waste = bboxArea - unionArea;
                    if (waste < bestWaste || (waste == bestWaste && bboxArea < bestBboxArea)) {
                        bestWaste = waste;
                        bestBboxArea = bboxArea;
                        bestI = i;
                        bestJ = j;
                    }
                }
            }

            Rect merged = boundingBox(rects.get(bestI), rects.get(bestJ));
            rects.set(bestI, merged);
            rects.remove(bestJ);
        }
    }

    private static Rect boundingBox(Rect a, Rect b) {
        int x = Math.min(a.x(), b.x());
        int y = Math.min(a.y(), b.y());
        int right = Math.max(a.right(), b.right());
        int bottom = Math.max(a.bottom(), b.bottom());
        return new Rect(x, y, right - x, bottom - y);
    }

    private static long area(Rect r) {
        return (long) r.width() * r.height();
    }

    private static long intersectionArea(Rect a, Rect b) {
        Rect inter = a.intersection(b);
        return (long) inter.width() * inter.height();
    }
}
