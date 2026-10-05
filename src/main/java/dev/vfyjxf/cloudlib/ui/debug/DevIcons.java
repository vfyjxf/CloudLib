package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;

/**
 * Vector icon set for the DevTools overlay — the library's first canvas-drawn
 * iconography.
 * <p>
 * Every icon is a small piece of procedural geometry painted straight onto a
 * {@link SceneCanvas} in a single tint colour. It replaced the white-on-transparent
 * PNG sprites the overlay originally shipped with — the {@code DevToolsTextures}
 * icon set and its {@code textures/gui/devtools} PNGs, both retired once every
 * call site had migrated here.
 * <p>
 * <strong>Design grid.</strong> Each glyph is authored on a 14x14 grid with a
 * 1px safety margin, a 1.5px stroke and the origin at the box's top-left corner
 * (x right, y down). {@link #draw} maps that grid onto the requested
 * {@code (x, y, size, size)} box with integer arithmetic, so a glyph stays crisp
 * at any size — including sizes below the 14px design size — with at most a
 * half-pixel of rounding error per coordinate. Stroke width scales with the
 * glyph and never drops below one pixel.
 * <p>
 * <strong>Cost.</strong> Geometry is built from the batchable primitives
 * ({@code fill}, {@code line}, {@code strokeRect}, {@code coloredQuad}), so a
 * toolbar full of icons collapses into the canvas' existing colour batch. Only
 * {@link Icon#search} spends a shader primitive, on its circle, and no icon uses
 * more than one.
 * <p>
 * The palette this draws with lives in {@link DebugTheme}; the {@code color}
 * argument is the glyph's only colour, so callers tint from the resolved theme
 * vars (for example {@code style().var(DebugTheme.textDimVar)} at rest and
 * {@code textVar} while hovered).
 */
public final class DevIcons {

    /** Authoring grid edge, in design units. */
    private static final int designGrid = 14;

    /** Design-unit stroke width; scaled per glyph and rounded up to 1px minimum. */
    private static final float designStroke = 1.5f;

    private DevIcons() {}

    /** The glyphs the overlay draws. */
    public enum Icon {
        chevronDown, chevronRight, picker, highlight, refresh, dockFloat, dockRight, dockLeft, dockTop, dockBottom, more, close, search, grip
    }

    /**
     * Draws {@code icon} into the square {@code (x, y, size, size)}, tinted
     * {@code color}.
     *
     * @param icon   the glyph to draw
     * @param canvas destination canvas
     * @param x      left edge of the icon box
     * @param y      top edge of the icon box
     * @param size   edge length of the icon box; a non-positive size draws nothing
     * @param color  the single ARGB tint the whole glyph is painted with
     */
    public static void draw(Icon icon, SceneCanvas canvas, int x, int y, int size, int color) {
        if (size <= 0) {
            return;
        }
        switch (icon) {
            case chevronDown -> chevronDown(canvas, x, y, size, color);
            case chevronRight -> chevronRight(canvas, x, y, size, color);
            case picker -> picker(canvas, x, y, size, color);
            case highlight -> highlight(canvas, x, y, size, color);
            case refresh -> refresh(canvas, x, y, size, color);
            case dockFloat -> dockFloat(canvas, x, y, size, color);
            case dockRight, dockLeft, dockTop, dockBottom -> dock(icon, canvas, x, y, size, color);
            case more -> more(canvas, x, y, size, color);
            case close -> close(canvas, x, y, size, color);
            case search -> search(canvas, x, y, size, color);
            case grip -> grip(canvas, x, y, size, color);
        }
    }

    // region glyphs

    /** A single centred polyline chevron, vertex down, each arm 4 grid units. */
    private static void chevronDown(SceneCanvas canvas, int x, int y, int size, int color) {
        seg(canvas, x, y, size, 3, 5, 7, 9, color);
        seg(canvas, x, y, size, 7, 9, 11, 5, color);
        joint(canvas, x, y, size, 7, 9, color);
    }

    /** A single centred polyline chevron, vertex right, each arm 4 grid units. */
    private static void chevronRight(SceneCanvas canvas, int x, int y, int size, int color) {
        seg(canvas, x, y, size, 5, 3, 9, 7, color);
        seg(canvas, x, y, size, 9, 7, 5, 11, color);
        joint(canvas, x, y, size, 9, 7, color);
    }

    /**
     * The classic top-left cursor pointer outline: two polylines sketching the
     * head (left edge with its notch, and the tip-to-right-corner edge with the
     * underside), plus a short handle whose bottom edge is the flat base.
     */
    private static void picker(SceneCanvas canvas, int x, int y, int size, int color) {
        // head, left silhouette: tip -> left edge bottom -> notch
        seg(canvas, x, y, size, 3, 2, 3, 11, color);
        seg(canvas, x, y, size, 3, 11, 6, 8, color);
        // head, right silhouette: tip -> right corner -> underside
        seg(canvas, x, y, size, 3, 2, 11, 8, color);
        seg(canvas, x, y, size, 11, 8, 9, 8, color);
        // handle: left side -> base -> right side
        seg(canvas, x, y, size, 6, 8, 6, 12, color);
        seg(canvas, x, y, size, 6, 12, 9, 12, color);
        seg(canvas, x, y, size, 9, 12, 9, 8, color);
        joint(canvas, x, y, size, 3, 2, color);
        joint(canvas, x, y, size, 3, 11, color);
        joint(canvas, x, y, size, 11, 8, color);
        joint(canvas, x, y, size, 6, 8, color);
        joint(canvas, x, y, size, 9, 8, color);
        joint(canvas, x, y, size, 6, 12, color);
        joint(canvas, x, y, size, 9, 12, color);
    }

    /** Four 4-unit corner brackets (the viewfinder frame) around a 2x2 centre dot. */
    private static void highlight(SceneCanvas canvas, int x, int y, int size, int color) {
        // top-left
        seg(canvas, x, y, size, 2, 2, 6, 2, color);
        seg(canvas, x, y, size, 2, 2, 2, 6, color);
        // top-right
        seg(canvas, x, y, size, 8, 2, 12, 2, color);
        seg(canvas, x, y, size, 12, 2, 12, 6, color);
        // bottom-left
        seg(canvas, x, y, size, 2, 12, 6, 12, color);
        seg(canvas, x, y, size, 2, 8, 2, 12, color);
        // bottom-right
        seg(canvas, x, y, size, 8, 12, 12, 12, color);
        seg(canvas, x, y, size, 12, 8, 12, 12, color);
        joint(canvas, x, y, size, 2, 2, color);
        joint(canvas, x, y, size, 12, 2, color);
        joint(canvas, x, y, size, 2, 12, color);
        joint(canvas, x, y, size, 12, 12, color);
        int dot = sc(8, size) - sc(6, size);
        int offset = dot / 2;
        canvas.fill(x + sc(7, size) - offset, y + sc(7, size) - offset, dot, dot, color);
    }

    /** Nine-point 270-degree arc with a tangential arrowhead at its start. */
    private static void refresh(SceneCanvas canvas, int x, int y, int size, int color) {
        for (int i = 0; i + 3 < refreshArc.length; i += 2) {
            seg(canvas, x, y, size, refreshArc[i], refreshArc[i + 1], refreshArc[i + 2], refreshArc[i + 3], color);
            if (i > 0) {
                joint(canvas, x, y, size, refreshArc[i], refreshArc[i + 1], color);
            }
        }
        // arrowhead: base centred on the arc's start, apex one tangent step along
        // it. The canvas has no triangle primitive, so the apex is repeated as the
        // quad's fourth vertex — the second triangle of the quad is degenerate.
        float ax = x + sc(12, size);
        float ay = y + sc(5, size);
        float bx = x + sc(8, size);
        float by = y + sc(6, size);
        float cx = x + sc(10, size);
        float cy = y + sc(2, size);
        canvas.coloredQuad(ax, ay, bx, by, cx, cy, ax, ay, color, color, color, color);
    }

    /** Two stacked frames: a back layer offset 2 units as the shadow, and a front layer with a top bar. */
    private static void dockFloat(SceneCanvas canvas, int x, int y, int size, int color) {
        int t = stroke(size);
        canvas.strokeRect(
            x + sc(2, size),
            y + sc(2, size),
            sc(12, size) - sc(2, size),
            sc(12, size) - sc(2, size),
            color,
            t
        );
        canvas.strokeRect(
            x + sc(4, size),
            y + sc(4, size),
            sc(12, size) - sc(4, size),
            sc(12, size) - sc(4, size),
            color,
            t
        );
        canvas.fill(x + sc(5, size), y + sc(5, size), sc(11, size) - sc(5, size), sc(7, size) - sc(5, size), color);
    }

    /** A 12x12 outer frame with a 3-unit solid bar against the docked edge. */
    private static void dock(Icon icon, SceneCanvas canvas, int x, int y, int size, int color) {
        int t = stroke(size);
        int left = sc(1, size);
        int top = sc(1, size);
        int extent = sc(13, size) - sc(1, size);
        int bar = sc(4, size) - sc(1, size);
        int inner = extent - 2 * t;
        canvas.strokeRect(x + left, y + top, extent, extent, color, t);
        switch (icon) {
            case dockRight -> canvas.fill(x + left + extent - t - bar, y + top + t, bar, inner, color);
            case dockLeft -> canvas.fill(x + left + t, y + top + t, bar, inner, color);
            case dockTop -> canvas.fill(x + left + t, y + top + t, inner, bar, color);
            case dockBottom -> canvas.fill(x + left + t, y + top + extent - t - bar, inner, bar, color);
            default -> {
                // unreachable: only the four dock edges reach this method
            }
        }
    }

    /** Three 2x2 dots stacked vertically and centred, each placed centre-out to stay square. */
    private static void more(SceneCanvas canvas, int x, int y, int size, int color) {
        int dot = sc(8, size) - sc(6, size);
        int offset = dot / 2;
        canvas.fill(x + sc(3, size) - offset, y + sc(3, size) - offset, dot, dot, color);
        canvas.fill(x + sc(7, size) - offset, y + sc(7, size) - offset, dot, dot, color);
        canvas.fill(x + sc(11, size) - offset, y + sc(11, size) - offset, dot, dot, color);
    }

    /** Two diagonals crossing in the centre. */
    private static void close(SceneCanvas canvas, int x, int y, int size, int color) {
        seg(canvas, x, y, size, 3, 3, 11, 11, color);
        seg(canvas, x, y, size, 11, 3, 3, 11, color);
    }

    /** A ring centred slightly up-left, with a 45-degree handle to the bottom-right corner. */
    private static void search(SceneCanvas canvas, int x, int y, int size, int color) {
        int t = stroke(size);
        float ringX = x + scF(6f, size);
        float ringY = y + scF(6f, size);
        float radius = scF(4f, size);
        canvas.circle(ringX, ringY, radius, 0, t, color);
        canvas.line(x + scF(8.8f, size), y + scF(8.8f, size), x + scF(12f, size), y + scF(12f, size), t, color);
    }

    /** Three 6-unit horizontal bars, evenly stacked and centred. */
    private static void grip(SceneCanvas canvas, int x, int y, int size, int color) {
        seg(canvas, x, y, size, 4, 4, 10, 4, color);
        seg(canvas, x, y, size, 4, 7, 10, 7, color);
        seg(canvas, x, y, size, 4, 10, 10, 10, color);
    }

    // endregion

    // region geometry

    /** Seven-segment polyline approximating the 270-degree refresh arc, as x/y grid pairs. */
    private static final int[] refreshArc = {9, 4, 11, 5, 11, 8, 10, 10, 8, 11, 6, 11, 4, 9, 3, 7, 4, 5};

    /** Maps a design-grid coordinate onto the target box with round-half-up integer math. */
    private static int sc(int grid, int size) {
        return (grid * size + designGrid / 2) / designGrid;
    }

    /** Float variant of {@link #sc}, for the ring's radius where sub-unit precision matters. */
    private static float scF(float grid, int size) {
        return grid * size / designGrid;
    }

    /** Stroke width for a glyph: the design stroke scaled and rounded, never below one pixel. */
    private static int stroke(int size) {
        return Math.max(1, Math.round(designStroke * size / designGrid));
    }

    /** Strokes one segment between two design-grid points. */
    private static void seg(SceneCanvas canvas, int x, int y, int size, int gx1, int gy1, int gx2, int gy2, int color) {
        canvas.line(x + sc(gx1, size), y + sc(gy1, size), x + sc(gx2, size), y + sc(gy2, size), stroke(size), color);
    }

    /**
     * Fills the seam where segments meet at a shared design-grid vertex. The
     * canvas lines carry no cap or join style, so this small square is what
     * merges two strokes into one corner.
     */
    private static void joint(SceneCanvas canvas, int x, int y, int size, int gx, int gy, int color) {
        int t = stroke(size);
        canvas.fill(x + sc(gx, size) - t / 2, y + sc(gy, size) - t / 2, t, t, color);
    }

    // endregion
}
