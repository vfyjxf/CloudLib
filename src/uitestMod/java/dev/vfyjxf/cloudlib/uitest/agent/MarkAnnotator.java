package dev.vfyjxf.cloudlib.uitest.agent;

import dev.vfyjxf.cloudlib.api.math.Rect;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws the numbered boxes of a {@code /ui/export} annotated screenshot: every mark gets a border
 * in the accent colour and a dark-on-accent label carrying its manifest number, rendered with a
 * tiny 3x5 pixel font so the picture stays legible at any GUI scale.
 *
 * <p>The annotator works against the {@link Pixels} seam rather than {@code NativeImage} directly:
 * the export binds the downloaded frame to it, and unit tests drive it with a plain {@code int[]},
 * so every geometric rule — clamping at the frame edge, label placement, digit shapes — is
 * verifiable off-screen. Colours flow through as logical ARGB; converting to the framebuffer's
 * own packing is the sink's job. When several boxes coincide, their badges would stack on the
 * same corner and hide every number but the last, so a badge that would overlap an already drawn
 * one shifts right along the box's top edge until it stands alone (falling back to the overlap
 * only when the row has no room left).
 */
final class MarkAnnotator {

    /** Border and label-fill colour, ARGB — the same accent cyan the DevTools window uses. */
    static final int markArgb = 0xFF5BC0EB;

    /** Label digit colour, ARGB — the dark ink that reads on the accent fill. */
    static final int inkArgb = 0xFF10141A;

    /** 3x5 digit glyphs, row-major, {@code '#'} inked. */
    private static final String[][] digitGlyphs = {{"###", "#.#", "#.#", "#.#", "###"},
            {".#.", "##.", ".#.", ".#.", "###"}, {"###", "..#", "###", "#..", "###"},
            {"###", "..#", "###", "..#", "###"}, {"#.#", "#.#", "###", "..#", "..#"},
            {"###", "#..", "###", "..#", "###"}, {"###", "#..", "###", "#.#", "###"},
            {"###", "..#", "..#", "..#", "..#"}, {"###", "#.#", "###", "#.#", "###"},
            {"###", "#.#", "###", "..#", "###"},};

    private MarkAnnotator() {}

    /** A pixel surface in logical ARGB, top-left origin. */
    interface Pixels {

        int width();

        int height();

        void set(int x, int y, int argb);
    }

    /**
     * Draws {@code boxes} with 1-based numbers: the box at index {@code i} is labelled {@code i+1},
     * matching the {@code n} of its manifest entry.
     *
     * @param cell border thickness and font cell size in pixels — the frame's GUI scale, at least 1
     */
    static void annotate(Pixels pixels, List<Rect> boxes, int cell) {
        int thickness = Math.max(1, cell);
        List<Rect> drawnLabels = new ArrayList<>();
        for (int index = 0; index < boxes.size(); index++) {
            drawBox(pixels, boxes.get(index), index + 1, thickness, drawnLabels);
        }
    }

    private static void drawBox(Pixels pixels, Rect box, int number, int cell, List<Rect> drawnLabels) {
        int x0 = Math.max(0, box.x());
        int y0 = Math.max(0, box.y());
        int x1 = Math.min(pixels.width(), box.right());
        int y1 = Math.min(pixels.height(), box.bottom());
        if (x1 <= x0 || y1 <= y0) {
            return;
        }
        for (int t = 0; t < cell; t++) {
            fill(pixels, x0, y0 + t, x1 - x0, 1, markArgb);
            fill(pixels, x0, y1 - 1 - t, x1 - x0, 1, markArgb);
            fill(pixels, x0 + t, y0, 1, y1 - y0, markArgb);
            fill(pixels, x1 - 1 - t, y0, 1, y1 - y0, markArgb);
        }
        drawLabel(pixels, x0, y0, number, cell, drawnLabels);
    }

    /** The number badge at the box's top-left corner, shifted right past any badge already there. */
    private static void drawLabel(Pixels pixels, int x, int y, int number, int cell, List<Rect> drawnLabels) {
        String text = Integer.toString(number);
        int width = (text.length() * 4 + 1) * cell;
        int height = 7 * cell;
        Rect placed = placeLabel(pixels, x, y, width, height, drawnLabels);
        fill(pixels, placed.x(), placed.y(), width, height, markArgb);
        for (int i = 0; i < text.length(); i++) {
            drawDigit(pixels, text.charAt(i) - '0', placed.x() + (i * 4 + 1) * cell, placed.y() + cell, cell);
        }
    }

    /**
     * The badge's rectangle: clamped into the frame, then stepped right in whole badge widths
     * while it would cover a badge drawn earlier, so coincident boxes keep every number readable.
     * When the row runs out, the badge accepts the overlap rather than vanishing off-frame.
     */
    private static Rect placeLabel(Pixels pixels, int x, int y, int width, int height, List<Rect> drawn) {
        int homeX = Math.min(x, Math.max(0, pixels.width() - width));
        int placedY = Math.min(y, Math.max(0, pixels.height() - height));
        int placedX = homeX;
        while (placedX + width <= pixels.width() && intersectsAny(drawn, placedX, placedY, width, height)) {
            placedX += width;
        }
        if (placedX + width > pixels.width()) {
            placedX = homeX;
        }
        Rect placed = new Rect(placedX, placedY, width, height);
        drawn.add(placed);
        return placed;
    }

    private static boolean intersectsAny(List<Rect> drawn, int x, int y, int width, int height) {
        for (Rect rect : drawn) {
            if (x < rect.right() && rect.x() < x + width && y < rect.bottom() && rect.y() < y + height) {
                return true;
            }
        }
        return false;
    }

    private static void drawDigit(Pixels pixels, int digit, int x, int y, int cell) {
        String[] glyph = digitGlyphs[digit];
        for (int row = 0; row < glyph.length; row++) {
            for (int column = 0; column < glyph[row].length(); column++) {
                if (glyph[row].charAt(column) == '#') {
                    fill(pixels, x + column * cell, y + row * cell, cell, cell, inkArgb);
                }
            }
        }
    }

    private static void fill(Pixels pixels, int x, int y, int width, int height, int argb) {
        int x1 = Math.min(pixels.width(), x + width);
        int y1 = Math.min(pixels.height(), y + height);
        for (int py = Math.max(0, y); py < y1; py++) {
            for (int px = Math.max(0, x); px < x1; px++) {
                pixels.set(px, py, argb);
            }
        }
    }
}
