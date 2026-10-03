package dev.vfyjxf.cloudlib.ui.widget;

import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.base.CompositeWidget;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionInfoCollector;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionProperty;
import dev.vfyjxf.cloudlib.api.ui.style.StyleContext;
import dev.vfyjxf.cloudlib.api.ui.style.StyleVar;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import dev.vfyjxf.cloudlib.api.ui.texture.BorderTexture;
import dev.vfyjxf.cloudlib.api.ui.texture.ColorTexture;
import dev.vfyjxf.cloudlib.api.ui.texture.VisualTexture;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.DoubleSupplier;

/**
 * The meter of a target info panel: one bar, one or more segments, optional
 * threshold marks.
 * <p>
 * A single segment is the common case —
 * {@code InfoBarWidget.of(() -> health / maxHealth)} — and a stack of segments
 * covers the compound readings a Jade-style panel wants (health, then the
 * absorption sitting after it, then a shield charge). Segments are laid out in
 * declaration order: each one starts where the previous one ended and owns the
 * fraction of the bar it declares, so {@code 0.6} + {@code 0.2} paints
 * {@code [0.0, 0.6)} and {@code [0.6, 0.8)}, and a stack whose fractions
 * overrun the bar is clipped at the end. {@link #segmentGap} px are taken off
 * every segment but the first, which is the hairline that keeps two readings
 * from reading as one.
 * <p>
 * <b>Semantic colour lives in the theme, never here.</b> A segment carries only
 * a style class ({@link #styleOk}, {@link #styleWarn}, {@link #styleDanger},
 * {@link #styleInfo}, or any name a mod's sheet defines), which lands on that
 * segment's {@code ::part(fill)} node: {@code info-bar .danger::part(fill) {
 * background: var(--bar-danger) }}. The code-side textures are achromatic on
 * purpose — the bar is a meter, and only the sheet knows what "danger" means.
 * <p>
 * Parts: {@code ::part(track)} is the trough, {@code ::part(fill)} one per
 * segment (each carrying its own class), {@code ::part(mark)} one per threshold,
 * {@code ::part(frame)} the ring around the whole bar. The sheet owns the look —
 * every part's texture and the height ({@code info-bar { height: … }}), which the
 * code only declares a fallback for. The frame is the one piece of chrome the code
 * owns a default for: a 1px dark outline drawn <em>over</em> the trough, with
 * {@link #frameThickness} px kept free inside it, so a bar reads as a framed
 * channel even with no sheet in play and a full bar of ink can never cover its own
 * outline. Rounded corners come from whichever texture the sheet picks for a part —
 * a nine-slice with rounded edges, or the {@code sdf(...)} function — and never
 * from the code, which draws rectangles only.
 * <p>
 * <b>A fill carries shape as well as colour.</b> The sheet can say the band a
 * second time without hue: {@code --pattern: stripes|hatch|dots} overlays a
 * texture on the fill in {@code --pattern-ink}, {@code --fill-bevel: off}
 * removes the one-pixel top-light / bottom-dark edge every fill carries by
 * default, {@code --fill-wash} lays a texture under that overlay, and
 * {@code --fill-rule: under|through|meniscus} draws a hairline of
 * {@code --fill-rule-ink} along the bottom or the middle of the band, or — for
 * {@code meniscus} — across the fill's own advancing edge with a black shadow
 * row behind it, which is what makes a vertical tank read as liquid.
 * {@code --frame-thickness} says the px the ring and the content band are inset
 * by. All of them are the sheet's call — the code ships the solid, bevelled
 * baseline inside its own frame and knows nothing of what a band means.
 * <p>
 * <b>The bar has two axes and can fill from either end.</b>
 * {@code --bar-orient: horizontal|vertical} turns the whole channel on its side:
 * a vertical bar fills bottom to top, stacks its segments the same way, and
 * turns every threshold marker into a horizontal slot spanning the band's width,
 * while its intrinsic fallback swaps from a height to a width. {@code
 * --fill-side: start|end} mirrors the stack, so a converging in/out pair can
 * grow one bar from the left and the other from the right (or one from the
 * bottom and the other from the top) with the segment order mirrored with it.
 * {@code --lead-gap} trims up to 4px off a non-empty fill's far edge — the
 * daylight that keeps a 1–2% fill legible — and a fill that would drop below one
 * pixel keeps exactly one. {@code --min-fill} is the opposite guard at the other
 * end of the scale: a fill that declares any fraction at all keeps at least that
 * many px, so an 8% reading stays a reading instead of collapsing to nought, while
 * a fraction of exactly zero still paints nothing and the floor never grows a fill
 * past the band's far edge. All of them are measured through the same
 * {@link #pixelAt(int, double)}, so adjacent edges stay shared exactly on either
 * axis and an unknown ident falls back to the horizontal, start-side baseline.
 * <p>
 * <b>The tick ladder is the bar's own ruler.</b> {@code --tick-ladder:
 * below|above} lays a ruler just outside the bar along the horizontal axis —
 * minor ticks every {@code --tick-minor} percent (3px) and major ticks every
 * {@code --tick-major} percent (5px), in {@code --tick-ink} and
 * {@code --tick-major-ink} — and the widget's intrinsic height grows by
 * {@link #tickLadderHeight} px to hold it. {@code inside} instead graduates the
 * channel itself, at no extra height: its ticks rise from the band's floor over
 * the fills, sized against the band ({@code --tick-length-*} declaring an override),
 * with {@code --tick-baseline-ink} drawing the channel's 1px bottom wall. A vertical
 * bar ignores the ladder: a ruler needs a horizontal run to read against.
 * <p>
 * A supplier segment is read on every pass — through the parts' layout handler
 * and again right before the children render — so a live value moves the fill
 * with no setter call, no style write and no relayout, exactly like
 * {@link ProgressBarWidget}.
 */
public final class InfoBarWidget extends CompositeWidget<Widget> {

    // region parts

    /** {@code ::part(track)} — the trough the segments sit in. */
    static final String partTrack = "track";
    /** {@code ::part(fill)} — one node per segment, carrying that segment's class. */
    static final String partFill = "fill";
    /** {@code ::part(mark)} — one node per threshold. */
    static final String partMark = "mark";
    /** {@code ::part(frame)} — the ring around the trough. */
    static final String partFrame = "frame";

    // endregion

    // region semantic vocabulary

    /** The class name the shipped sheets paint as "healthy" — {@code info-bar .ok::part(fill)}. */
    public static final String styleOk = "ok";
    /** The class name the shipped sheets paint as "getting low". */
    public static final String styleWarn = "warn";
    /** The class name the shipped sheets paint as "critical". */
    public static final String styleDanger = "danger";
    /** The class name the shipped sheets paint as neutral information. */
    public static final String styleInfo = "info";

    // endregion

    // region axes

    /**
     * The axis the channel runs along — {@code --bar-orient}. The constant name is
     * the css ident; a name this build does not know is the horizontal baseline
     * rather than a broken bar.
     */
    public enum Orientation {
        horizontal, vertical;

        static Orientation of(String name) {
            for (Orientation value : values()) {
                if (value.name().equalsIgnoreCase(name)) {
                    return value;
                }
            }
            return horizontal;
        }
    }

    /**
     * The end a fill grows from — {@code --fill-side}. {@code start} is the left
     * end of a horizontal bar and the bottom of a vertical one; {@code end}
     * mirrors the stack to the right / top. An unknown ident is {@code start}.
     */
    public enum FillSide {
        start, end;

        static FillSide of(String name) {
            for (FillSide value : values()) {
                if (value.name().equalsIgnoreCase(name)) {
                    return value;
                }
            }
            return start;
        }
    }

    // endregion

    // region fallbacks (achromatic by contract)

    private static final int defaultBarHeight = 7;
    private static final int defaultMarkThickness = 1;
    private static final int defaultFrameThickness = 1;
    private static final int defaultSegmentGap = 1;
    private static final int maxFrameThickness = 3;
    private static final int maxSegmentGap = 3;
    private static final int maxLeadGap = 4;
    private static final int maxMinFill = 3;

    /**
     * The height the tick ladder reserves below or above the bar — the length of
     * its major tick, and the px the widget's intrinsic height grows by while the
     * ladder is on.
     */
    public static final int tickLadderHeight = 5;

    private static final int defaultTickMinor = 5;
    private static final int defaultTickMajor = 25;
    private static final int defaultTickLengthMinor = 3;
    private static final int defaultTickLengthMajor = tickLadderHeight;
    private static final int defaultTickInk = 0x29FFFFFF;
    private static final int defaultTickMajorInk = 0x61FFFFFF;
    private static final int defaultTickBaselineInk = 0x00000000;
    private static final int meniscusShadowInk = 0x59000000;

    private @Nullable VisualTexture trackTexture = new ColorTexture(0xC0000000);
    private @Nullable VisualTexture fillTexture = new ColorTexture(0xFF9E9E9E);
    private @Nullable VisualTexture markTexture = new ColorTexture(0xFFFFFFFF);
    private @Nullable VisualTexture frameTexture = BorderTexture.of(0xFF000000, defaultFrameThickness);

    // endregion

    // region state

    private final TrackPart trackPart;
    private final FramePart framePart;
    private final List<SegmentPart> fills = new ArrayList<>();
    private final List<MarkPart> marks = new ArrayList<>();

    private int barHeight = defaultBarHeight;
    private int markThickness = defaultMarkThickness;
    private int frameThickness = defaultFrameThickness;
    private int segmentGap = defaultSegmentGap;
    private @Nullable UIStyle declaredFallback;

    // endregion

    // region factories

    /** A one-segment bar holding {@code fraction} of its width. */
    public static InfoBarWidget of(double fraction) {
        return new InfoBarWidget().setFraction(fraction);
    }

    /** A one-segment bar whose fraction is re-read every frame. */
    public static InfoBarWidget of(DoubleSupplier fraction) {
        return new InfoBarWidget().setFraction(fraction);
    }

    /** A stacked bar — the segments in declaration order, left to right. */
    public static InfoBarWidget segmented(Segment... segments) {
        return new InfoBarWidget().setSegments(List.of(segments));
    }

    /** A stacked bar — the segments in declaration order, left to right. */
    public static InfoBarWidget segmented(List<Segment> segments) {
        return new InfoBarWidget().setSegments(segments);
    }

    private InfoBarWidget() {
        // the trough is the first child, so it paints under every segment; the frame
        // joins last and paints over all of them
        trackPart = addWidget(new TrackPart(this));
        framePart = addWidget(new FramePart(this));
        syncIntrinsicSize();
    }

    // endregion

    // region segments

    /**
     * One segment of a stacked bar: the fraction of the bar it owns and the
     * style class its {@code ::part(fill)} node carries. A null class leaves the
     * segment to the sheet's bare {@code info-bar::part(fill)} rule.
     */
    public record Segment(DoubleSupplier fraction, @Nullable String styleClass) {

        /** A neutral segment — no semantic class. */
        public static Segment of(double fraction) {
            return new Segment(() -> fraction, null);
        }

        /** A fixed segment painted by {@code info-bar .<styleClass>::part(fill)}. */
        public static Segment of(double fraction, String styleClass) {
            return new Segment(() -> fraction, styleClass);
        }

        /** A live segment painted by {@code info-bar .<styleClass>::part(fill)}. */
        public static Segment of(DoubleSupplier fraction, String styleClass) {
            return new Segment(fraction, styleClass);
        }

        /** The segment's share of the bar, clamped to {@code [0, 1]}. */
        public double value() {
            return Math.clamp(fraction.getAsDouble(), 0.0, 1.0);
        }
    }

    public List<Segment> segments() {
        return fills.stream().map(SegmentPart::segment).toList();
    }

    /**
     * The first segment's share — the whole bar in the single-segment case.
     */
    public double fraction() {
        return fills.isEmpty() ? 0.0 : fills.getFirst().fraction();
    }

    /** Replaces every segment with one neutral segment holding {@code fraction}. */
    public InfoBarWidget setFraction(double fraction) {
        return setFraction(() -> fraction);
    }

    /** Replaces every segment with one neutral segment re-read every frame. */
    public InfoBarWidget setFraction(DoubleSupplier fraction) {
        return setSegments(List.of(new Segment(fraction, null)));
    }

    /** Replaces the stack; parts are reused positionally, the rest is added or dropped. */
    public InfoBarWidget setSegments(List<Segment> segments) {
        List<Segment> next = List.copyOf(segments);
        for (int i = 0; i < Math.min(fills.size(), next.size()); i++) {
            fills.get(i).setSegment(next.get(i));
        }
        while (fills.size() > next.size()) {
            remove(fills.removeLast());
        }
        while (fills.size() < next.size()) {
            SegmentPart added = new SegmentPart(this, next.get(fills.size()));
            fills.add(added);
            addWidget(added);
        }
        invalidateParts();
        return this;
    }

    /** Appends one segment after the ones already declared. */
    public InfoBarWidget addSegment(Segment segment) {
        List<Segment> next = new ArrayList<>(segments());
        next.add(segment);
        return setSegments(next);
    }

    /** Appends one segment painted by {@code info-bar .<styleClass>::part(fill)}. */
    public InfoBarWidget addSegment(double fraction, String styleClass) {
        return addSegment(Segment.of(fraction, styleClass));
    }

    // endregion

    // region marks

    /** The thresholds, as positions in {@code [0, 1]} in declaration order. */
    public List<Double> marks() {
        return marks.stream().map(MarkPart::position).toList();
    }

    /** Adds a threshold marker at {@code position} — 0.25 is a quarter in from the left. */
    public InfoBarWidget mark(double position) {
        MarkPart added = new MarkPart(this, position);
        marks.add(added);
        addWidget(added);
        invalidateParts();
        return this;
    }

    /** Drops every marker. */
    public InfoBarWidget clearMarks() {
        for (MarkPart mark : marks) {
            remove(mark);
        }
        marks.clear();
        invalidateParts();
        return this;
    }

    /** The width of a marker slot in px — a 1px tick by default. */
    public int markThickness() {
        return markThickness;
    }

    /** Sets the marker width; kept inside {@code [1, 2]} px, the batchable slot width. */
    public InfoBarWidget setMarkThickness(int thickness) {
        int clamped = Math.max(1, Math.min(2, thickness));
        if (this.markThickness != clamped) {
            this.markThickness = clamped;
            invalidateParts();
        }
        return this;
    }

    // endregion

    // region metrics

    /** The bar height in px when the sheet declares none. */
    public int barHeight() {
        return barHeight;
    }

    /** The fallback height, below the theme — {@code info-bar { height: … }} still wins. */
    public InfoBarWidget setBarHeight(int height) {
        int clamped = Math.max(1, height);
        if (this.barHeight != clamped) {
            this.barHeight = clamped;
            syncIntrinsicSize();
        }
        return this;
    }

    /**
     * The px the ring takes on every side of the bar — {@code 1} by default, and the
     * same number the fills and the markers are inset by.
     */
    public int frameThickness() {
        return frameThickness;
    }

    /**
     * Sets how far the frame cuts into the bar. Kept inside {@code [0, 3]} px:
     * {@code 0} turns the ring off and lets the fills reach the bar's own edges,
     * and past 3 px the frame starts eating the channel it is meant to outline.
     * The sheet's own outline ({@code info-bar::part(frame) { background:
     * border-texture(…, n) }}) has to agree with it, exactly as a nine-slice's
     * border has to agree with the box it paints.
     */
    public InfoBarWidget setFrameThickness(int thickness) {
        int clamped = Math.max(0, Math.min(maxFrameThickness, thickness));
        if (this.frameThickness != clamped) {
            this.frameThickness = clamped;
            invalidateParts();
        }
        return this;
    }

    /** The px between two segments — {@code 1} by default, the hairline that separates two readings. */
    public int segmentGap() {
        return segmentGap;
    }

    /** Sets the segment hairline; kept inside {@code [0, 3]} px, {@code 0} tiling the stack edge to edge. */
    public InfoBarWidget setSegmentGap(int gap) {
        int clamped = Math.max(0, Math.min(maxSegmentGap, gap));
        if (this.segmentGap != clamped) {
            this.segmentGap = clamped;
            invalidateParts();
        }
        return this;
    }

    // endregion

    // region textures

    public @Nullable VisualTexture trackTexture() {
        return trackTexture;
    }

    public InfoBarWidget setTrackTexture(@Nullable VisualTexture texture) {
        this.trackTexture = texture;
        return this;
    }

    public @Nullable VisualTexture fillTexture() {
        return fillTexture;
    }

    public InfoBarWidget setFillTexture(@Nullable VisualTexture texture) {
        this.fillTexture = texture;
        return this;
    }

    public @Nullable VisualTexture markTexture() {
        return markTexture;
    }

    public InfoBarWidget setMarkTexture(@Nullable VisualTexture texture) {
        this.markTexture = texture;
        return this;
    }

    /**
     * The ring around the bar — a {@code BorderTexture} by default, so the outline
     * is there with no sheet in play. A sheet replaces it through
     * {@code info-bar::part(frame)}; the code texture is the fallback, exactly as
     * the trough's and the fills' are.
     */
    public @Nullable VisualTexture frameTexture() {
        return frameTexture;
    }

    public InfoBarWidget setFrameTexture(@Nullable VisualTexture texture) {
        this.frameTexture = texture;
        return this;
    }

    // endregion

    // region geometry (pure — the headless tests drive these)

    /**
     * The px offset of {@code fraction} along the bar. Every edge of every
     * segment goes through this one function, so adjacent segments share an edge
     * exactly: no seams from rounding, and a stack's widths always add up to the
     * width of the whole stack. A negative width reads as an empty bar.
     */
    public static int pixelAt(int width, double fraction) {
        if (width <= 0) {
            return 0;
        }
        double clamped = Math.clamp(fraction, 0.0, 1.0);
        return (int) Math.floor(width * clamped + 1e-6);
    }

    /**
     * A segment's rect: from {@code start} to {@code start + fraction}, both read
     * through {@link #pixelAt}, clipped at the right edge of the bar.
     */
    public static Rect segmentBounds(int width, int height, double start, double fraction) {
        int from = pixelAt(width, start);
        int to = pixelAt(width, start + fraction);
        return new Rect(from, 0, Math.max(0, to - from), height);
    }

    /**
     * The band the segments and the markers are drawn in: the bar inset by
     * {@code border} px on every side, which is exactly the room the frame's ring
     * takes. Every edge of the stack is measured against this band, so a full bar
     * of ink stops at the ring instead of painting over it, and a bar too small to
     * hold its own frame keeps at least a pixel of channel.
     */
    public static Rect contentBounds(int width, int height, int border) {
        int insetX = Math.max(0, Math.min(border, width / 2));
        int insetY = Math.max(0, Math.min(border, height / 2));
        return new Rect(insetX, insetY, Math.max(0, width - 2 * insetX), Math.max(0, height - 2 * insetY));
    }

    /**
     * One segment inside a content band — the {@link #segmentBounds(int, int, double, double)}
     * form, with the band's own origin carried in and {@code leadGap} px trimmed
     * off the segment's leading edge. The gap comes off the leading edge so a
     * segment that is not the stack's first leaves the hairline in front of it,
     * while the last one still reaches the band's trailing edge exactly: a stack
     * keeps tiling the bar, however it is split.
     */
    public static Rect segmentBounds(Rect content, double start, double fraction, int leadGap) {
        int from = pixelAt(content.width(), start) + Math.max(0, leadGap);
        int to = pixelAt(content.width(), start + fraction);
        int left = Math.min(from, to);
        return new Rect(content.x() + left, content.y(), to - left, content.height());
    }

    /** The px length a content band runs along {@code orientation} — the axis the stack is measured on. */
    private static int axisLength(Rect content, Orientation orientation) {
        return orientation == Orientation.horizontal ? content.width() : content.height();
    }

    /**
     * Places a 1-D interval measured from the band's origin end into the band on
     * {@code orientation} and {@code side}. {@code start} is the left end of a
     * horizontal {@code start}-side bar and the bottom of a vertical one; any other
     * combination mirrors the interval about the band's centre. Every stack rect
     * and every marker goes through this one mapping, so the mirrored forms share
     * their edges exactly the way the baseline form does.
     */
    private static Rect axisBounds(Rect content, Orientation orientation, FillSide side, int from, int to) {
        int span = Math.max(0, to - from);
        if (orientation == Orientation.horizontal) {
            int x = side == FillSide.end ? content.right() - to : content.x() + from;
            return new Rect(x, content.y(), span, content.height());
        }
        int y = side == FillSide.end ? content.y() + from : content.bottom() - to;
        return new Rect(content.x(), y, content.width(), span);
    }

    /**
     * One segment of a stack on an explicit axis and side — the
     * {@link #segmentBounds( Rect, double, double, int)} form with the band's
     * orientation carried in. {@code gapAtStart} px come off the edge facing the
     * origin (the hairline between two readings) and {@code gapAtEnd} px come off
     * the far, advancing edge — the {@code --lead-gap} daylight. A fill the far gap
     * would empty keeps exactly one pixel; a fill already empty stays empty.
     * <p>
     * {@code minFill} is the px floor under a segment that declares any fraction at
     * all — the form of {@link #segmentBounds(Rect, double, double, int, int, int,
     * Orientation, FillSide)} with no floor, so the baseline geometry is unchanged.
     */
    public static Rect segmentBounds(
        Rect content,
        double start,
        double fraction,
        int gapAtStart,
        int gapAtEnd,
        Orientation orientation,
        FillSide side
    ) {
        return segmentBounds(content, start, fraction, gapAtStart, gapAtEnd, 0, orientation, side);
    }

    /**
     * One segment of a stack on an explicit axis and side, with a px floor under a
     * non-empty fill. The floor is applied <em>after</em> both gaps, so it is what
     * keeps a 1% reading legible: the extent-encoded fill collapses to nought or one
     * px there, and the bar would otherwise read as "no data" instead of "low". A
     * segment whose declared {@code fraction} is exactly zero stays empty — the
     * floor is for a fill that exists, not one that does not — and the floor can
     * never push the advancing edge past the band's far end, so a minimum fill
     * grows only into the room the band actually has. {@code minFill} is itself kept
     * inside the knob's own {@code [0, 3]} range.
     */
    public static Rect segmentBounds(
        Rect content,
        double start,
        double fraction,
        int gapAtStart,
        int gapAtEnd,
        int minFill,
        Orientation orientation,
        FillSide side
    ) {
        int length = axisLength(content, orientation);
        if (length <= 0) {
            return orientation == Orientation.horizontal
                    ? new Rect(content.x(), content.y(), 0, content.height())
                    : new Rect(content.x(), content.y(), content.width(), 0);
        }
        int from = pixelAt(length, start);
        int to = pixelAt(length, start + fraction);
        if (to > from) {
            from = Math.min(to, from + Math.max(0, gapAtStart));
            int width = to - from;
            if (width > 0) {
                to = from + Math.max(1, width - Math.max(0, gapAtEnd));
            }
        }
        if (fraction > 0) {
            int floor = Math.clamp(minFill, 0, Math.min(maxMinFill, length));
            if (to - from < floor) {
                to = Math.min(length, from + floor);
            }
        }
        return axisBounds(content, orientation, side, from, to);
    }

    /**
     * The px offset a stack has accumulated by the time {@code index} starts — the
     * running sum every stack rect is cut at, so two neighbours share their edge
     * exactly and a stack's widths always add up to the width of the whole stack.
     */
    private static double startOf(List<Double> fractions, int index) {
        double start = 0;
        for (int i = 0; i < index && i < fractions.size(); i++) {
            start += Math.clamp(fractions.get(i), 0.0, 1.0);
        }
        return start;
    }

    /** The rect of one segment of a stack, by its index — the running-offset form of {@link #segmentBounds(int, int, double, double)}. */
    public static Rect nthSegmentBounds(int width, int height, List<Double> fractions, int index) {
        double fraction = index >= 0 && index < fractions.size() ? Math.clamp(fractions.get(index), 0.0, 1.0) : 0.0;
        return segmentBounds(width, height, startOf(fractions, index), fraction);
    }

    /**
     * The rect of one segment of a stack laid out inside {@code content} — the band
     * form of {@link #nthSegmentBounds(int, int, List, int)}, with {@code gap} px of
     * the band taken off every segment but the first: the hairline that separates
     * two readings the way {@link #markBounds(Rect, double, int)} separates two
     * thresholds.
     */
    public static Rect nthSegmentBounds(Rect content, List<Double> fractions, int index, int gap) {
        double fraction = index >= 0 && index < fractions.size() ? Math.clamp(fractions.get(index), 0.0, 1.0) : 0.0;
        return segmentBounds(content, startOf(fractions, index), fraction, index == 0 ? 0 : gap);
    }

    /**
     * The rect of one segment of a stack on an explicit axis and side — the
     * {@link #nthSegmentBounds(Rect, List, int, int)} form with {@code gap} px taken
     * off every segment but the first and {@code leadGap} px off every non-empty
     * segment's advancing edge.
     */
    public static Rect nthSegmentBounds(
        Rect content,
        List<Double> fractions,
        int index,
        int gap,
        int leadGap,
        Orientation orientation,
        FillSide side
    ) {
        return nthSegmentBounds(content, fractions, index, gap, leadGap, 0, orientation, side);
    }

    /**
     * The rect of one segment of a stack on an explicit axis and side, with a px
     * floor under a non-empty fill — the {@code minFill} form of
     * {@link #segmentBounds(Rect, double, double, int, int, int, Orientation, FillSide)}
     * resolved for {@code index}, so a stack's trailing segments get the same
     * legibility floor as a single bar.
     */
    public static Rect nthSegmentBounds(
        Rect content,
        List<Double> fractions,
        int index,
        int gap,
        int leadGap,
        int minFill,
        Orientation orientation,
        FillSide side
    ) {
        double fraction = index >= 0 && index < fractions.size() ? Math.clamp(fractions.get(index), 0.0, 1.0) : 0.0;
        return segmentBounds(
            content,
            startOf(fractions, index),
            fraction,
            index == 0 ? 0 : gap,
            leadGap,
            minFill,
            orientation,
            side
        );
    }

    /** A threshold marker: a vertical slot of {@code thickness} px, centred on {@code position}. */
    public static Rect markBounds(int width, int height, double position, int thickness) {
        if (width <= 0) {
            return new Rect(0, 0, 0, height);
        }
        return markBounds(new Rect(0, 0, width, height), position, thickness, Orientation.horizontal, FillSide.start);
    }

    /**
     * A threshold marker inside a content band: the {@link #markBounds(int, int, double, int)}
     * slot, spanning the band's height — a marker that stood on the bar's own edge
     * would read as part of the frame.
     */
    public static Rect markBounds(Rect content, double position, int thickness) {
        return markBounds(content, position, thickness, Orientation.horizontal, FillSide.start);
    }

    /**
     * A threshold marker on an explicit axis and side: a slot {@code thickness} px
     * across the axis, centred on {@code position} measured from the band's origin
     * end, and spanning the band's other axis. A vertical band turns the marker
     * into a horizontal slot, and {@code end} measures it from the far end so the
     * mirrored stack keeps its thresholds in the same relative place.
     */
    public static Rect markBounds(
        Rect content,
        double position,
        int thickness,
        Orientation orientation,
        FillSide side
    ) {
        int length = axisLength(content, orientation);
        if (length <= 0) {
            return new Rect(content.x(), content.y(), 0, 0);
        }
        int slot = Math.max(1, Math.min(thickness, length));
        int centred = Math.max(0, Math.min(pixelAt(length, position) - slot / 2, length - slot));
        return axisBounds(content, orientation, side, centred, centred + slot);
    }

    /**
     * The length of one ladder tick when the sheet declares none: a full strip for
     * a major tick, 3px for a minor one. {@code --tick-length-minor} /
     * {@code --tick-length-major} replace it per bar.
     */
    public static int tickLength(boolean major) {
        return major ? defaultTickLengthMajor : defaultTickLengthMinor;
    }

    /**
     * One ladder tick for {@code position} in {@code [0, 1]}: a 1px column whose
     * length is {@link #tickLength(boolean)}, hung inside the
     * {@link #tickLadderHeight} px strip at the far end of the widget — the bottom
     * strip for {@code below}, the top one for {@code above}. The major tick runs
     * the whole strip flush to the bar, the minor one is inset a pixel; a tick
     * outside the strip (a widget shorter than the ladder itself) collapses to an
     * empty rect rather than overflowing the bar.
     */
    public static Rect tickBounds(int width, int height, double position, boolean major, boolean below) {
        return tickBounds(width, height, position, major, below, tickLength(major));
    }

    /**
     * One ladder tick with an explicit px length — the {@code --tick-length-*}
     * form of {@link #tickBounds(int, int, double, boolean, boolean)}. The length
     * is kept inside {@code [1, tickLadderHeight]} and then reduced so a tick the
     * strip cannot hold stays within it, whatever a sheet asked for.
     */
    public static Rect tickBounds(int width, int height, double position, boolean major, boolean below, int length) {
        if (width <= 0 || height < tickLadderHeight) {
            return new Rect(0, 0, 0, 0);
        }
        int x = Math.max(0, Math.min(pixelAt(width, position), width - 1));
        int offset = major ? 0 : 1;
        int strip = height - tickLadderHeight + offset;
        int tick = Math.min(Math.clamp(length, 1, tickLadderHeight), tickLadderHeight - offset);
        return new Rect(x, below ? strip : offset, 1, tick);
    }

    /**
     * The 1px baseline a {@code --tick-baseline-ink} ruler draws across the
     * widget's full width: the ladder strip's outer boundary — the row furthest
     * from the bar, the widget's bottom row for {@code below} and its top row for
     * {@code above} (the html {@code bottom: 0} rail under the ticks). A widget too
     * short to hold the strip, or one with no width, gets an empty rect.
     */
    public static Rect tickBaselineBounds(int width, int height, boolean below) {
        if (width <= 0 || height < tickLadderHeight) {
            return new Rect(0, 0, 0, 0);
        }
        return new Rect(0, below ? height - 1 : 0, width, 1);
    }

    /**
     * An {@code inside} ruler's minor length — the html {@code max(2, h // 4)}: the
     * sheet's declared px when it gave one, else a quarter of the band's cross extent,
     * either way kept inside {@code [1, extent / 2]} so a graduation never outgrows the
     * channel it stands in.
     */
    public static int insideMinorLength(int crossExtent, @Nullable Integer declared) {
        int cap = Math.max(1, crossExtent / 2);
        return Math.clamp(declared != null ? declared : crossExtent / 4, 1, cap);
    }

    /**
     * An {@code inside} ruler's major length — the html {@code max(3, h // 2)}: the
     * sheet's declared px when it gave one, else half the band's cross extent, kept
     * inside {@code [1, extent / 2]} like {@link #insideMinorLength(int, Integer)}.
     */
    public static int insideMajorLength(int crossExtent, @Nullable Integer declared) {
        int cap = Math.max(1, crossExtent / 2);
        return Math.clamp(declared != null ? declared : crossExtent / 2, 1, cap);
    }

    /**
     * One {@code inside} graduation: a 1px column {@code length} px tall rising from
     * {@code band}'s floor edge — its bottom row — at {@code position} across the band.
     * The horizontal axis only, like {@link #tickBounds(int, int, double, boolean,
     * boolean)}: a vertical bar ignores the ladder, so there is no vertical form to
     * keep in step. A non-positive length or a collapsed band yields nothing rather
     * than a rect outside the channel, and an over-long one is reduced to the band.
     */
    public static Rect insideTickBounds(Rect band, double position, int length) {
        if (band.width() <= 0 || band.height() <= 0 || length <= 0) {
            return Rect.empty;
        }
        int x = Math.max(0, Math.min(pixelAt(band.width(), position), band.width() - 1));
        int tick = Math.min(length, band.height());
        return new Rect(band.x() + x, band.bottom() - tick, 1, tick);
    }

    /**
     * The floor row an {@code inside} channel paints its wall in — a 1px span the full
     * width of {@code box}, the channel's own bottom edge under the fill. A box with no
     * room yields nothing.
     */
    public static Rect tickWallBounds(Rect box) {
        if (box.width() <= 0 || box.height() <= 0) {
            return Rect.empty;
        }
        return new Rect(box.x(), box.bottom() - 1, box.width(), 1);
    }

    /**
     * The px an {@code inside} wall takes off the band's floor edge: {@code 1} while the
     * wall ink is non-transparent <em>and</em> {@code crossExtent} leaves the band a
     * pixel to keep, else {@code 0}. A transparent or undeclared rail is no wall at all,
     * and a one-pixel band keeps its pixel instead of handing it to the wall.
     */
    public static int wallInset(int crossExtent, int wallInk) {
        return (wallInk >>> 24) != 0 && crossExtent >= 2 ? 1 : 0;
    }

    /**
     * {@code band} with {@code inset} px taken off its floor (bottom) edge — the band an
     * {@code inside} channel's fills and marks live in above the wall. A non-positive
     * inset returns the band unchanged.
     */
    public static Rect floorInsetBounds(Rect band, int inset) {
        if (inset <= 0) {
            return band;
        }
        return new Rect(band.x(), band.y(), band.width(), Math.max(0, band.height() - inset));
    }

    /**
     * The two hairlines a {@code meniscus} fill rule paints across the fill's
     * advancing edge, in paint order: the {@code --fill-rule-ink} surface line and,
     * one px behind it, the 35% black shadow. {@code start} fills advance away from
     * the band's origin (the top row of a vertical fill, the right column of a
     * horizontal one) and {@code end} fills the other way. A fill too thin to hold
     * both lines keeps only the surface one.
     */
    public static List<Rect> meniscusLines(int width, int height, Orientation orientation, FillSide side) {
        if (width <= 0 || height <= 0) {
            return List.of();
        }
        boolean far = side == FillSide.start;
        if (orientation == Orientation.horizontal) {
            int tip = far ? width - 1 : 0;
            int behind = far ? width - 2 : 1;
            List<Rect> lines = new ArrayList<>(2);
            lines.add(new Rect(tip, 0, 1, height));
            if (behind >= 0 && behind < width && behind != tip) {
                lines.add(new Rect(behind, 0, 1, height));
            }
            return lines;
        }
        int tip = far ? 0 : height - 1;
        int behind = far ? 1 : height - 2;
        List<Rect> lines = new ArrayList<>(2);
        lines.add(new Rect(0, tip, width, 1));
        if (behind >= 0 && behind < height && behind != tip) {
            lines.add(new Rect(0, behind, width, 1));
        }
        return lines;
    }

    /**
     * One convex, triangle-friendly shape painted in a single flat ink — the
     * primitive the shaped fills and track ends decompose into. The four corners
     * are stored in perimeter order as floats, so a 45° cut and its head share one
     * representation; a triangle is a quad whose last corner repeats its third,
     * which is what a GPU draws as a degenerate second triangle.
     */
    public record Quad(float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3) {

        /** An axis-aligned rect as a quad, its corners in perimeter order. */
        public static Quad of(Rect rect) {
            return new Quad(
                rect.x(),
                rect.y(),
                rect.right(),
                rect.y(),
                rect.right(),
                rect.bottom(),
                rect.x(),
                rect.bottom()
            );
        }

        /** A triangle as a degenerate quad — the fourth corner repeats the third. */
        public static Quad triangle(float x0, float y0, float x1, float y1, float x2, float y2) {
            return new Quad(x0, y0, x1, y1, x2, y2, x2, y2);
        }
    }

    /**
     * The 45° cut actually in force for a {@code chamfer} edge: the sheet's
     * {@code --edge-cut} when it pins one, else 4px on a shape at least 12px across
     * and 3px on anything thinner. Kept inside {@code [0, 6]}; a requested cut of
     * {@code 0} means "let the cross-extent choose".
     */
    public static int edgeCut(int crossExtent, int requested) {
        int cut = requested > 0 ? requested : (crossExtent >= largeCutCrossExtent ? defaultEdgeCut : smallEdgeCut);
        return Math.clamp(cut, 0, maxEdgeCut);
    }

    /**
     * The arrowhead length of a {@code chevron} edge: 35% of the fill's own extent
     * along the axis, floored at 3px and never longer than the band is across — the
     * html {@code c = min(h, max(3, int(fw * 0.35)))}. A collapsed extent has no
     * head at all rather than a negative one.
     */
    public static int chevronCut(int alongExtent, int crossExtent) {
        if (alongExtent <= 0 || crossExtent <= 0) {
            return 0;
        }
        return Math.min(crossExtent, Math.max(3, alongExtent * 35 / 100));
    }

    /**
     * The {@code --track-caps} size actually painted: the sheet's pixel count
     * reduced to the auto cap for the bar's cross-extent — 4px on a bar at least
     * 12px across, 3px on anything thinner, the html {@code cap = 4 if h >= 12 else
     * 3}. A knob of {@code 0} (the default) means no caps at all.
     */
    public static int trackCap(int crossExtent, int requested) {
        int auto = crossExtent >= largeCutCrossExtent ? defaultTrackCap : smallTrackCap;
        return Math.clamp(requested, 0, Math.min(maxTrackCaps, auto));
    }

    /**
     * The cap px a band of {@code axisLength} can actually give up: the knob's
     * count reduced so the band keeps at least one pixel plus its one-pixel
     * daylight on either side — {@code cap + 1} comes off each end.
     */
    public static int capInset(int axisLength, int cap) {
        int room = Math.max(0, (axisLength - 3) / 2);
        return Math.clamp(cap, 0, room);
    }

    /**
     * The two solid caps a cartridge form paints at both ends of the track on
     * {@code orientation}'s axis — left and right of a horizontal bar, top and
     * bottom of a vertical one. A cap wider than the axis is clipped to it so the
     * rects never leave the bar.
     */
    public static List<Rect> capRects(int width, int height, int cap, Orientation orientation) {
        if (width <= 0 || height <= 0 || cap <= 0) {
            return List.of();
        }
        int value = Math.min(cap, orientation == Orientation.vertical ? height : width);
        if (value <= 0) {
            return List.of();
        }
        if (orientation == Orientation.vertical) {
            return List.of(new Rect(0, 0, width, value), new Rect(0, height - value, width, value));
        }
        return List.of(new Rect(0, 0, value, height), new Rect(width - value, 0, value, height));
    }

    /**
     * A content band with the caps' room taken off both ends of {@code orientation}'s
     * axis — {@code cap + 1} px each side, the caps themselves plus the 1px daylight
     * between a cap and the channel (the html {@code left: cap + 1} inset).
     */
    public static Rect capInsetBounds(Rect band, int cap, Orientation orientation) {
        if (cap <= 0) {
            return band;
        }
        int span = orientation == Orientation.vertical ? band.height() : band.width();
        int inset = Math.min(cap + 1, Math.max(0, (span - 1) / 2));
        if (orientation == Orientation.vertical) {
            return new Rect(band.x(), band.y() + inset, band.width(), Math.max(0, band.height() - 2 * inset));
        }
        return new Rect(band.x() + inset, band.y(), Math.max(0, band.width() - 2 * inset), band.height());
    }

    /**
     * The four L brackets of a {@code --corner-brackets: on} bar, in paint order:
     * at each corner a horizontal arm {@code size} long and one vertical arm of the
     * same length, both 2px thick (the html pair {@code width:arm/height:2} and
     * {@code width:2/height:arm}). Arms too long for the bar are clipped to it, so
     * an 8px-tall bar keeps four corner pieces inside its own rect.
     */
    public static List<Rect> bracketRects(int width, int height, int size) {
        return bracketRects(width, height, size, defaultBracketArm);
    }

    /**
     * The {@code --bracket-arm} form of {@link #bracketRects(int, int, int)}: the L's
     * two strokes are {@code thickness} px wide instead of the shipped 2, the arm length
     * unchanged. The thickness is kept inside {@code [1, 2]} and clipped to the bar, so a
     * 1px-tall bar still gets pieces the bar can hold rather than negative rects.
     */
    public static List<Rect> bracketRects(int width, int height, int size, int thickness) {
        if (width <= 0 || height <= 0) {
            return List.of();
        }
        int stroke = Math.min(Math.clamp(thickness, minBracketArm, maxBracketArm), Math.min(width, height));
        if (stroke <= 0) {
            return List.of();
        }
        int arm = Math.min(Math.clamp(size, minBracketSize, maxBracketSize), Math.min(width, height));
        int horizontal = Math.min(arm, width);
        int vertical = Math.min(arm, height);
        List<Rect> rects = new ArrayList<>(8);
        rects.add(new Rect(0, 0, horizontal, stroke));
        rects.add(new Rect(0, 0, stroke, vertical));
        rects.add(new Rect(width - horizontal, 0, horizontal, stroke));
        rects.add(new Rect(width - stroke, 0, stroke, vertical));
        rects.add(new Rect(0, height - stroke, horizontal, stroke));
        rects.add(new Rect(0, height - vertical, stroke, vertical));
        rects.add(new Rect(width - horizontal, height - stroke, horizontal, stroke));
        rects.add(new Rect(width - stroke, height - vertical, stroke, vertical));
        return rects;
    }

    /**
     * The four 2×2 rivets of a {@code --rivets: on} bar, inset 2px from the four
     * corners of {@code content} — the band the sheet's channel leaves. A band too
     * small to hold a rivet and its inset collapses the inset first and yields
     * nothing below the rivet's own size, so the squares never leave the band.
     */
    public static List<Rect> rivetRects(Rect content) {
        if (content.width() < rivetSize || content.height() < rivetSize) {
            return List.of();
        }
        int dx = Math.min(rivetInset, content.width() - rivetSize);
        int dy = Math.min(rivetInset, content.height() - rivetSize);
        int right = content.right() - dx - rivetSize;
        int bottom = content.bottom() - dy - rivetSize;
        return List.of(
            new Rect(content.x() + dx, content.y() + dy, rivetSize, rivetSize),
            new Rect(right, content.y() + dy, rivetSize, rivetSize),
            new Rect(content.x() + dx, bottom, rivetSize, rivetSize),
            new Rect(right, bottom, rivetSize, rivetSize)
        );
    }

    /**
     * The quads of a {@code chamfer} fill's advancing edge: the square-based shaft
     * plus the 45° tip, the html {@code chamfer_lead(fw, h, min(c, fw // 2))}
     * decomposition. {@code cut} is the requested depth ({@code 0} lets the shape's
     * own cross-extent choose it) and is always kept inside half the fill's extent,
     * so a 1px fill stays a square rather than inverting.
     */
    public static List<Quad> chamferLeadQuads(int width, int height, int cut, Orientation orientation, FillSide side) {
        int along = orientation == Orientation.horizontal ? width : height;
        int cross = orientation == Orientation.horizontal ? height : width;
        return leadQuads(width, height, Math.min(edgeCut(cross, cut), along / 2), orientation, side);
    }

    /**
     * The quads of a {@code chevron} fill's advancing edge: the same square-based
     * shaft and head as {@link #chamferLeadQuads}, but the head length is the html
     * {@code min(h, max(3, int(fw * 0.35)))} — a genuine arrowhead rather than a
     * fixed 4px cut, and never longer than the fill itself.
     */
    public static List<Quad> chevronLeadQuads(int width, int height, Orientation orientation, FillSide side) {
        int along = orientation == Orientation.horizontal ? width : height;
        int cross = orientation == Orientation.horizontal ? height : width;
        return leadQuads(width, height, chevronCut(along, cross), orientation, side);
    }

    /**
     * The quads of a track whose two ends are cut at 45° — the html
     * {@code chamfer_both(w, h, c)} octagon, decomposed into its full-width middle
     * row, its full-height middle column and the four corner triangles. The cut is
     * clamped to half the shorter side, so a bar narrower than its own cut degrades
     * to the plain rect instead of inverting.
     */
    public static List<Quad> chamferBothQuads(int width, int height, int cut, Orientation orientation) {
        if (width <= 0 || height <= 0) {
            return List.of();
        }
        int cross = orientation == Orientation.horizontal ? height : width;
        int applied = Math.min(edgeCut(cross, cut), Math.min(width, height) / 2);
        if (applied <= 0) {
            return List.of(Quad.of(new Rect(0, 0, width, height)));
        }
        List<Quad> quads = new ArrayList<>(6);
        int row = height - 2 * applied;
        if (row > 0) {
            quads.add(Quad.of(new Rect(0, applied, width, row)));
        }
        int column = width - 2 * applied;
        if (column > 0) {
            quads.add(Quad.of(new Rect(applied, 0, column, height)));
        }
        quads.add(Quad.triangle(applied, 0, 0, applied, applied, applied));
        quads.add(Quad.triangle(width - applied, 0, width, applied, width - applied, applied));
        quads.add(Quad.triangle(applied, height, 0, height - applied, applied, height - applied));
        quads.add(Quad.triangle(width - applied, height, width, height - applied, width - applied, height - applied));
        return quads;
    }

    /**
     * The shaft and head of a lead-edge shape in the fill's own local space,
     * following the axis and mirroring with the side. {@code cut} is already
     * resolved and clamped; a cut of {@code 0}, or a fill with no extent left for a
     * shaft, draws the plain rect the baseline would.
     */
    private static List<Quad> leadQuads(int width, int height, int cut, Orientation orientation, FillSide side) {
        if (width <= 0 || height <= 0) {
            return List.of();
        }
        int along = orientation == Orientation.horizontal ? width : height;
        int cross = orientation == Orientation.horizontal ? height : width;
        int applied = Math.clamp(cut, 0, along);
        if (applied <= 0) {
            return List.of(Quad.of(new Rect(0, 0, width, height)));
        }
        List<Quad> quads = new ArrayList<>(2);
        int shaft = along - applied;
        if (shaft > 0) {
            quads.add(mapped(Quad.of(new Rect(0, 0, shaft, cross)), width, height, orientation, side));
        }
        quads.add(mapped(Quad.triangle(shaft, 0, along, cross / 2, shaft, cross), width, height, orientation, side));
        return quads;
    }

    /** One canonical lead-edge quad mapped into the fill's local space on {@code orientation} and {@code side}. */
    private static Quad mapped(Quad quad, int width, int height, Orientation orientation, FillSide side) {
        float[] p0 = axisPoint(quad.x0(), quad.y0(), width, height, orientation, side);
        float[] p1 = axisPoint(quad.x1(), quad.y1(), width, height, orientation, side);
        float[] p2 = axisPoint(quad.x2(), quad.y2(), width, height, orientation, side);
        float[] p3 = axisPoint(quad.x3(), quad.y3(), width, height, orientation, side);
        return new Quad(p0[0], p0[1], p1[0], p1[1], p2[0], p2[1], p3[0], p3[1]);
    }

    /**
     * A canonical point — {@code along} measured from the fill's base edge, {@code cross}
     * across it — into the part's local space. {@code start} advances away from the
     * band's origin (the right edge of a horizontal fill, the top of a vertical one)
     * and {@code end} mirrors the whole shape the way {@code --fill-side} mirrors
     * the stack.
     */
    private static float[] axisPoint(
        float along,
        float cross,
        int width,
        int height,
        Orientation orientation,
        FillSide side
    ) {
        if (orientation == Orientation.horizontal) {
            return new float[]{side == FillSide.end ? width - along : along, cross};
        }
        return new float[]{cross, side == FillSide.end ? along : height - along};
    }

    // endregion

    // region fill shape (theme-declared)

    /** {@code --pattern} — the texture a fill paints over its own background: {@code none|stripes|hatch|dots}. */
    private static final StyleVar<String> patternVar = StyleVar.ident("--pattern");

    /** {@code --pattern-ink} — the ink that texture is drawn in. */
    private static final StyleVar<Integer> patternInkVar = StyleVar.color("--pattern-ink");

    /** {@code --fill-bevel} — the 1px top-light / bottom-dark edge; on unless the sheet opts out. */
    private static final StyleVar<Boolean> fillBevelVar = StyleVar.bool("--fill-bevel");

    /** {@code --fill-wash} — a texture laid over the fill's own background, under the bevel and pattern. */
    private static final StyleVar<VisualTexture> fillWashVar = StyleVar.texture("--fill-wash");

    /** {@code --fill-rule} — the hairline a fill draws across its band: {@code under|through|none}. */
    private static final StyleVar<String> fillRuleVar = StyleVar.ident("--fill-rule");

    /** {@code --fill-rule-ink} — the ink of that hairline. */
    private static final StyleVar<Integer> fillRuleInkVar = StyleVar.color("--fill-rule-ink");

    /** {@code --frame-thickness} — the px the ring and the content band are inset by; {@code 1} by default. */
    private static final StyleVar<Integer> frameThicknessVar = StyleVar.integer("--frame-thickness");

    /** {@code --bar-orient} — the axis the channel runs on: {@code horizontal|vertical}. */
    private static final StyleVar<String> barOrientVar = StyleVar.ident("--bar-orient");

    /** {@code --fill-side} — the end the stack grows from: {@code start|end}. */
    private static final StyleVar<String> fillSideVar = StyleVar.ident("--fill-side");

    /** {@code --lead-gap} — px trimmed off a non-empty fill's advancing edge; {@code 0} by default. */
    private static final StyleVar<Integer> leadGapVar = StyleVar.integer("--lead-gap");

    /** {@code --min-fill} — the px floor under any non-empty fill; {@code 0} by default. */
    private static final StyleVar<Integer> minFillVar = StyleVar.integer("--min-fill");

    /** {@code --tick-ladder} — where the ruler hangs: {@code none|below|above|inside}. */
    private static final StyleVar<String> tickLadderVar = StyleVar.ident("--tick-ladder");

    /** {@code --tick-minor} — the percent between minor ticks; {@code 5} by default. */
    private static final StyleVar<Integer> tickMinorVar = StyleVar.integer("--tick-minor");

    /** {@code --tick-major} — the percent between major ticks; {@code 25} by default. */
    private static final StyleVar<Integer> tickMajorVar = StyleVar.integer("--tick-major");

    /** {@code --tick-ink} — the minor ticks' ink; white at 16% by default. */
    private static final StyleVar<Integer> tickInkVar = StyleVar.color("--tick-ink");

    /** {@code --tick-major-ink} — the major ticks' ink; white at 38% by default. */
    private static final StyleVar<Integer> tickMajorInkVar = StyleVar.color("--tick-major-ink");

    /** {@code --tick-length-minor} — a minor tick's px length; {@code 3} by default. */
    private static final StyleVar<Integer> tickLengthMinorVar = StyleVar.integer("--tick-length-minor");

    /** {@code --tick-length-major} — a major tick's px length; the whole strip by default. */
    private static final StyleVar<Integer> tickLengthMajorVar = StyleVar.integer("--tick-length-major");

    /** {@code --tick-baseline-ink} — the rail under the ruler; fully transparent by default, so none. */
    private static final StyleVar<Integer> tickBaselineInkVar = StyleVar.color("--tick-baseline-ink");

    /** The pattern of an undeclared {@code --pattern} — the solid baseline. */
    private static final String solidPattern = "none";

    /** The ink of an undeclared {@code --pattern-ink} — a mid black, the wash that reads on most fills. */
    private static final int defaultPatternInk = 0x59000000;

    /** The rule of an undeclared {@code --fill-rule} — no hairline. */
    private static final String noFillRule = "none";

    /** The ink of an undeclared {@code --fill-rule-ink} — opaque white. */
    private static final int defaultFillRuleInk = 0xFFFFFFFF;

    /** The bevel's two washes: white over the top row, black under the bottom one. */
    private static final int bevelLight = 0x33FFFFFF;
    private static final int bevelDark = 0x40000000;

    /** The stripe run — 2px of ink and 2px of the fill behind it, measured across the stripes. */
    private static final float stripeThickness = 2f;
    private static final float stripePitch = 4f;

    /** The dot lattice — a 2px dot every 4px, both ways. */
    private static final int dotThickness = 2;
    private static final int dotPitch = 4;

    /**
     * The texture a fill carries over its own background. The constant name is the
     * css ident; a name this build does not know is the solid baseline rather than
     * a broken fill.
     */
    private enum FillPattern {
        none, stripes, hatch, dots;

        static FillPattern of(String name) {
            for (FillPattern pattern : values()) {
                if (pattern.name().equalsIgnoreCase(name)) {
                    return pattern;
                }
            }
            return none;
        }
    }

    /**
     * The hairline a fill draws across its own band. The constant name is the css
     * ident; a name this build does not know is no hairline rather than a broken
     * fill.
     */
    enum FillRule {
        none, under, through, meniscus;

        static FillRule of(String name) {
            for (FillRule rule : values()) {
                if (rule.name().equalsIgnoreCase(name)) {
                    return rule;
                }
            }
            return none;
        }
    }

    /**
     * Where the tick ladder hangs — {@code --tick-ladder}. The constant name is the
     * css ident; a name this build does not know is no ladder rather than a broken
     * ruler. A vertical bar ignores it whatever it says.
     * <p>
     * {@code below} and {@code above} hang a ruler outside the bar, inside the fixed
     * {@link #tickLadderHeight} px strip the intrinsic height reserves for them;
     * {@code inside} reserves no strip and instead graduates the channel itself —
     * its ticks rise from the band's floor and paint over the fills, with the
     * {@code --tick-baseline-ink} rail as the channel's 1px bottom wall.
     */
    enum TickLadder {
        none, below, above, inside;

        static TickLadder of(String name) {
            for (TickLadder ladder : values()) {
                if (ladder.name().equalsIgnoreCase(name)) {
                    return ladder;
                }
            }
            return none;
        }

        /** Whether this ladder hangs its ruler outside the bar in a strip. */
        boolean outside() {
            return this == below || this == above;
        }
    }

    /**
     * The shape drawn over a fill's own texture: the bevel first, then the pattern,
     * both inside the segment's rect. The pattern's strokes run past that rect on
     * purpose — a 45° stripe that stopped at the edge would leave the far corners
     * bare — so the scissor the caller pushes is what cuts the pattern to the fill.
     */
    private static void paintFillShape(
        SceneCanvas canvas,
        int width,
        int height,
        boolean bevel,
        FillPattern pattern,
        int ink
    ) {
        if (bevel && height >= 2) {
            canvas.fill(0, 0, width, 1, bevelLight);
            canvas.fill(0, height - 1, width, 1, bevelDark);
        }
        if (pattern == FillPattern.stripes || pattern == FillPattern.hatch) {
            stripe(canvas, width, height, ink, pattern == FillPattern.hatch);
        } else if (pattern == FillPattern.dots) {
            dot(canvas, width, height, ink);
        }
    }

    /**
     * The {@code --fill-rule} hairline: one row along the bottom of the band, one
     * through its middle, or — for {@code meniscus} — the surface line plus its
     * shadow across the fill's advancing edge. A rule of {@code none} draws nothing.
     */
    private static void paintFillRule(
        SceneCanvas canvas,
        int width,
        int height,
        FillRule rule,
        int ink,
        Orientation orientation,
        FillSide side
    ) {
        if (rule == FillRule.under) {
            canvas.fill(0, height - 1, width, 1, ink);
        } else if (rule == FillRule.through) {
            canvas.fill(0, (height - 1) / 2, width, 1, ink);
        } else if (rule == FillRule.meniscus) {
            List<Rect> lines = meniscusLines(width, height, orientation, side);
            if (!lines.isEmpty()) {
                canvas.fill(lines.getFirst(), ink);
            }
            if (lines.size() > 1) {
                canvas.fill(lines.get(1), meniscusShadowInk);
            }
        }
    }

    /**
     * Both 45° families, or the down-right one alone. The two are mirror images, so
     * they share one parameter: the line at {@code t} runs from {@code t - height}
     * to {@code t} along x, and over {@code t} in {@code [0, width + height]} both
     * families sweep the whole rect — a line whose ink falls outside it is clipped
     * by the caller's scissor, which is what keeps the stripes square at the fill's
     * own edges.
     */
    private static void stripe(SceneCanvas canvas, int width, int height, int ink, boolean crossed) {
        float pitch = (float) (stripePitch * Math.sqrt(2.0));
        int count = (int) Math.ceil((width + height) / pitch);
        for (int i = 0; i <= count; i++) {
            float t = i * pitch;
            canvas.line(t - height, 0, t, height, stripeThickness, ink);
            if (crossed) {
                canvas.line(t - height, height, t, 0, stripeThickness, ink);
            }
        }
    }

    /** A 2px dot on a 4px lattice, both ways. */
    private static void dot(SceneCanvas canvas, int width, int height, int ink) {
        for (int y = 0; y < height; y += dotPitch) {
            for (int x = 0; x < width; x += dotPitch) {
                canvas.fill(x, y, Math.min(dotThickness, width - x), Math.min(dotThickness, height - y), ink);
            }
        }
    }

    /** A style read that hands back the default for an undeclared knob — never null, never a bare fill. */
    private static <T> T knob(StyleContext style, StyleVar<T> lens, T fallback) {
        T value = style.var(lens);
        return value == null ? fallback : value;
    }

    // endregion

    // region character chrome (theme-declared)

    /** The cross-extent at which a cut/cap steps up to its larger auto size. */
    private static final int largeCutCrossExtent = 12;
    private static final int defaultEdgeCut = 4;
    private static final int smallEdgeCut = 3;
    private static final int maxEdgeCut = 6;
    private static final int defaultTrackCap = 4;
    private static final int smallTrackCap = 3;
    private static final int maxTrackCaps = 6;
    private static final int defaultCapInk = 0xCCFFFFFF;
    private static final int bracketPadding = 2;
    private static final int defaultBracketInk = 0x99FFFFFF;
    private static final int defaultBracketSize = 6;
    private static final int minBracketSize = 4;
    private static final int maxBracketSize = 10;
    private static final int defaultBracketArm = 2;
    private static final int minBracketArm = 1;
    private static final int maxBracketArm = 2;
    private static final int defaultRivetInk = 0xA6FFFFFF;
    private static final int rivetSize = 2;
    private static final int rivetInset = 2;

    /** {@code --fill-edge} — the shape of a fill's advancing edge: {@code square|chamfer|chevron}. */
    private static final StyleVar<String> fillEdgeVar = StyleVar.ident("--fill-edge");

    /** {@code --track-edge} — both trough ends cut at 45°: {@code square|chamfer}. */
    private static final StyleVar<String> trackEdgeVar = StyleVar.ident("--track-edge");

    /** {@code --edge-cut} — the 45° cut depth in px; {@code 0} lets the cross-extent choose. */
    private static final StyleVar<Integer> edgeCutVar = StyleVar.integer("--edge-cut");

    /** {@code --track-caps} — the cartridge caps' px; {@code 0} (the default) paints none. */
    private static final StyleVar<Integer> trackCapsVar = StyleVar.integer("--track-caps");

    /** {@code --cap-ink} — the caps' ink; white at 80% by default. */
    private static final StyleVar<Integer> capInkVar = StyleVar.color("--cap-ink");

    /** {@code --corner-brackets} — the four corner L pieces: {@code off|on}. */
    private static final StyleVar<String> cornerBracketsVar = StyleVar.ident("--corner-brackets");

    /** {@code --bracket-ink} — the brackets' ink; white at 60% by default. */
    private static final StyleVar<Integer> bracketInkVar = StyleVar.color("--bracket-ink");

    /** {@code --bracket-size} — one bracket arm's length in px; {@code 6} by default. */
    private static final StyleVar<Integer> bracketSizeVar = StyleVar.integer("--bracket-size");

    /** {@code --bracket-arm} — the L's stroke weight in px; {@code 2} by default. */
    private static final StyleVar<Integer> bracketArmVar = StyleVar.integer("--bracket-arm");

    /** {@code --rivets} — the four 2px corner rivets: {@code off|on}. */
    private static final StyleVar<String> rivetsVar = StyleVar.ident("--rivets");

    /** {@code --rivet-ink} — the rivets' ink; white at 65% by default. */
    private static final StyleVar<Integer> rivetInkVar = StyleVar.color("--rivet-ink");

    /**
     * The fill's advancing-edge shape. The constant name is the css ident; a name
     * this build does not know is the solid square baseline rather than a broken
     * fill. The shape only ever paints when the segment's resolved background is a
     * plain {@link ColorTexture} — any other texture falls back to this baseline.
     */
    enum FillEdge {
        square, chamfer, chevron;

        static FillEdge of(String name) {
            for (FillEdge edge : values()) {
                if (edge.name().equalsIgnoreCase(name)) {
                    return edge;
                }
            }
            return square;
        }
    }

    /**
     * The trough's end shape. The constant name is the css ident; a name this build
     * does not know is the square baseline. Like {@link FillEdge}, {@code chamfer}
     * needs a plain-colour background to paint.
     */
    enum TrackEdge {
        square, chamfer;

        static TrackEdge of(String name) {
            for (TrackEdge edge : values()) {
                if (edge.name().equalsIgnoreCase(name)) {
                    return edge;
                }
            }
            return square;
        }
    }

    /**
     * The two-valued on/off idents the chrome knobs share. The constant name is the
     * css ident; a name this build does not know is {@code off} rather than a broken
     * ornament.
     */
    enum OnOff {
        off, on;

        static OnOff of(String name) {
            for (OnOff value : values()) {
                if (value.name().equalsIgnoreCase(name)) {
                    return value;
                }
            }
            return off;
        }
    }

    /**
     * The edge a segment paints: the declared ident only while its resolved
     * background is a plain colour, which is the only texture the shape can be cut
     * out of. A nine-slice, an SDF, an image — anything else — degrades to
     * {@code square} so the fill is never broken, only plain.
     */
    static FillEdge resolveFillEdge(FillEdge declared, @Nullable VisualTexture background) {
        return declared != FillEdge.square && background instanceof ColorTexture ? declared : FillEdge.square;
    }

    /** The trough's end shape under the same plain-colour gate as {@link #resolveFillEdge}. */
    static TrackEdge resolveTrackEdge(TrackEdge declared, @Nullable VisualTexture background) {
        return declared == TrackEdge.chamfer && background instanceof ColorTexture ? declared : TrackEdge.square;
    }

    /** The plain colour a resolved background paints, or null when it is any other texture. */
    private static @Nullable ColorTexture plainColor(@Nullable VisualTexture texture) {
        return texture instanceof ColorTexture color ? color : null;
    }

    /** Paints a decomposed shape in one flat ink, each triangle its degenerate quad. */
    private static void paintQuads(SceneCanvas canvas, List<Quad> quads, int ink) {
        for (Quad quad : quads) {
            canvas.coloredQuad(
                quad.x0(),
                quad.y0(),
                quad.x1(),
                quad.y1(),
                quad.x2(),
                quad.y2(),
                quad.x3(),
                quad.y3(),
                ink,
                ink,
                ink,
                ink
            );
        }
    }

    /** Paints a list of rects in one ink. */
    private static void paintRects(SceneCanvas canvas, List<Rect> rects, int ink) {
        for (Rect rect : rects) {
            canvas.fill(rect, ink);
        }
    }

    // endregion

    // region layout

    /**
     * The size the bar falls back to. The parts make this node a taffy
     * <em>container</em>, and taffy only consults a measure function on a node
     * without children — so the fallback is declared as a default style instead,
     * which sits below the theme: {@code info-bar { height: … }} overrides it,
     * exactly like {@link SlotGridWidget} declares its grid size.
     * <p>
     * The fallback follows the two axis knobs: a horizontal bar declares a height
     * (grown by {@link #tickLadderHeight} px while its ladder is on, so the ruler
     * has the strip it needs), a vertical bar declares the same number as a width
     * and leaves the length to the sheet. {@link #applyThemeStyle} re-declares it
     * whenever the theme moves, because the orientation and the ladder both arrive
     * through the theme.
     */
    private void syncIntrinsicSize() {
        int strip = effectiveLadder().outside() ? tickLadderHeight : 0;
        UIStyle next = effectiveOrientation() == Orientation.vertical
                ? UIStyle.of(UIStyles.widthOf(barHeight))
                : UIStyle.of(UIStyles.heightOf(barHeight + strip));
        if (Objects.equals(next, declaredFallback)) {
            return;
        }
        declaredFallback = next;
        defaultStyle(next);
        if (lifecycle().mounted()) {
            scene().layoutTree().markDirty(nodeId());
        }
    }

    /**
     * The bar itself — the widget minus the tick ladder's strip while one hangs
     * outside it. {@code none} and {@code inside} reserve no strip: an inside ruler
     * graduates the channel, so it needs no room beyond it.
     */
    private Rect barBounds() {
        TickLadder ladder = effectiveLadder();
        if (!ladder.outside()) {
            return new Rect(0, 0, width(), height());
        }
        int strip = Math.min(tickLadderHeight, Math.max(0, height()));
        boolean below = ladder == TickLadder.below;
        return new Rect(0, below ? 0 : strip, width(), Math.max(0, height() - strip));
    }

    /**
     * The channel the trough and the content band live in — the bar itself, or the
     * bar inside the two-pixel breathing room the corner brackets need while they
     * are on (the html {@code padding: 2px}). The brackets paint on the bar's own
     * rect, so only the channel moves.
     */
    private Rect channelBounds() {
        Rect bar = barBounds();
        if (effectiveCornerBrackets() != OnOff.on) {
            return bar;
        }
        Rect inner = contentBounds(bar.width(), bar.height(), bracketPadding);
        return new Rect(bar.x() + inner.x(), bar.y() + inner.y(), inner.width(), inner.height());
    }

    /**
     * The band the segments and the markers live in — the channel inside its own
     * frame, then above an {@code inside} ruler's 1px wall, then inside the cartridge
     * caps with their 1px daylight. A cap count large enough to eat the band is
     * reduced until at least one pixel of channel is left, so the fills never lose
     * their place. Only an {@code inside} ladder with a non-transparent rail takes
     * the wall row, so every other form's band is exactly what it was.
     */
    private Rect contentBounds() {
        Rect channel = channelBounds();
        Orientation orientation = effectiveOrientation();
        Rect inner = contentBounds(channel.width(), channel.height(), effectiveFrameThickness());
        int cross = orientation == Orientation.vertical ? channel.width() : channel.height();
        if (effectiveLadder() == TickLadder.inside) {
            int framedCross = orientation == Orientation.vertical ? inner.width() : inner.height();
            inner = floorInsetBounds(inner, wallInset(framedCross, effectiveTickBaselineInk()));
        }
        int caps = trackCap(cross, effectiveTrackCaps());
        if (caps > 0) {
            int axis = orientation == Orientation.vertical ? inner.height() : inner.width();
            inner = capInsetBounds(inner, capInset(axis, caps), orientation);
        }
        return new Rect(channel.x() + inner.x(), channel.y() + inner.y(), inner.width(), inner.height());
    }

    /**
     * The 1px wall an {@code inside} channel paints under its fill, in widget-local
     * space — the floor row of the frame-inset channel, the same box
     * {@link #contentBounds()} takes the row off. Empty when the ladder is not
     * {@code inside} or the rail's ink is transparent, so nothing is painted.
     */
    private Rect wallBounds() {
        if (effectiveLadder() != TickLadder.inside) {
            return Rect.empty;
        }
        Rect channel = channelBounds();
        Rect framed = contentBounds(channel.width(), channel.height(), effectiveFrameThickness());
        int framedCross = effectiveOrientation() == Orientation.vertical ? framed.width() : framed.height();
        if (wallInset(framedCross, effectiveTickBaselineInk()) <= 0) {
            return Rect.empty;
        }
        Rect row = tickWallBounds(framed);
        return new Rect(channel.x() + row.x(), channel.y() + row.y(), row.width(), row.height());
    }

    /** The ring thickness actually in force — the sheet's knob when declared, else the code fallback. */
    private int effectiveFrameThickness() {
        return Math.clamp(knob(style(), frameThicknessVar, frameThickness), 0, maxFrameThickness);
    }

    /** The axis actually in force — the sheet's {@code --bar-orient} or the horizontal baseline. */
    Orientation effectiveOrientation() {
        return Orientation.of(knob(style(), barOrientVar, Orientation.horizontal.name()));
    }

    /** The fill origin actually in force — the sheet's {@code --fill-side} or the start baseline. */
    FillSide effectiveFillSide() {
        return FillSide.of(knob(style(), fillSideVar, FillSide.start.name()));
    }

    /** The daylight actually in force, kept inside {@code [0, 4]} px. */
    int effectiveLeadGap() {
        return Math.clamp(knob(style(), leadGapVar, 0), 0, maxLeadGap);
    }

    /** The fill floor actually in force, kept inside {@code [0, 3]} px. */
    int effectiveMinFill() {
        return Math.clamp(knob(style(), minFillVar, 0), 0, maxMinFill);
    }

    /**
     * The ladder actually in force — never on a vertical bar, and {@code none} for
     * an ident this build does not know.
     */
    TickLadder effectiveLadder() {
        if (effectiveOrientation() == Orientation.vertical) {
            return TickLadder.none;
        }
        return TickLadder.of(knob(style(), tickLadderVar, TickLadder.none.name()));
    }

    /** The minor-tick spacing in percent, kept inside {@code [0, 100]}. */
    int effectiveTickMinor() {
        return Math.clamp(knob(style(), tickMinorVar, defaultTickMinor), 0, 100);
    }

    /** The major-tick spacing in percent, kept inside {@code [0, 100]}. */
    int effectiveTickMajor() {
        return Math.clamp(knob(style(), tickMajorVar, defaultTickMajor), 0, 100);
    }

    /** The minor ticks' ink actually in force — the sheet's {@code --tick-ink} or white at 16%. */
    int effectiveTickInk() {
        return knob(style(), tickInkVar, defaultTickInk);
    }

    /** The major ticks' ink actually in force — the sheet's {@code --tick-major-ink} or white at 38%. */
    int effectiveTickMajorInk() {
        return knob(style(), tickMajorInkVar, defaultTickMajorInk);
    }

    /** A minor tick's length actually in force, kept inside {@code [1, tickLadderHeight]} px. */
    int effectiveTickLengthMinor() {
        return Math.clamp(knob(style(), tickLengthMinorVar, defaultTickLengthMinor), 1, tickLadderHeight);
    }

    /** A major tick's length actually in force, kept inside {@code [1, tickLadderHeight]} px. */
    int effectiveTickLengthMajor() {
        return Math.clamp(knob(style(), tickLengthMajorVar, defaultTickLengthMajor), 1, tickLadderHeight);
    }

    /**
     * The rail's ink actually in force — the sheet's {@code --tick-baseline-ink} or
     * the fully transparent default. The paint site treats any ink whose alpha is
     * {@code 0} as "no rail", so the default and a transparent declaration are one
     * behaviour.
     */
    int effectiveTickBaselineInk() {
        return knob(style(), tickBaselineInkVar, defaultTickBaselineInk);
    }

    /** The fill-edge ident actually in force — {@code square} for an undeclared or unknown one. */
    FillEdge effectiveFillEdge() {
        return FillEdge.of(knob(style(), fillEdgeVar, FillEdge.square.name()));
    }

    /** The track-edge ident actually in force — {@code square} for an undeclared or unknown one. */
    TrackEdge effectiveTrackEdge() {
        return TrackEdge.of(knob(style(), trackEdgeVar, TrackEdge.square.name()));
    }

    /** The 45° cut actually in force, kept inside {@code [0, 6]} px; {@code 0} means the auto size. */
    int effectiveEdgeCut() {
        return Math.clamp(knob(style(), edgeCutVar, 0), 0, maxEdgeCut);
    }

    /** The cap count actually in force, kept inside {@code [0, 6]} px — the auto reduction is per bar. */
    int effectiveTrackCaps() {
        return Math.clamp(knob(style(), trackCapsVar, 0), 0, maxTrackCaps);
    }

    /** The caps' ink actually in force — the sheet's {@code --cap-ink} or white at 80%. */
    int effectiveCapInk() {
        return knob(style(), capInkVar, defaultCapInk);
    }

    /** Whether the corner brackets are on — {@code off} for an undeclared or unknown ident. */
    OnOff effectiveCornerBrackets() {
        return OnOff.of(knob(style(), cornerBracketsVar, OnOff.off.name()));
    }

    /** The brackets' ink actually in force — the sheet's {@code --bracket-ink} or white at 60%. */
    int effectiveBracketInk() {
        return knob(style(), bracketInkVar, defaultBracketInk);
    }

    /** The bracket arm length actually in force, kept inside {@code [4, 10]} px. */
    int effectiveBracketSize() {
        return Math.clamp(knob(style(), bracketSizeVar, defaultBracketSize), minBracketSize, maxBracketSize);
    }

    /** The bracket stroke weight actually in force, kept inside {@code [1, 2]} px. */
    int effectiveBracketArm() {
        return Math.clamp(knob(style(), bracketArmVar, defaultBracketArm), minBracketArm, maxBracketArm);
    }

    /**
     * An {@code inside} ruler's minor length actually in force: the sheet's declared
     * {@code --tick-length-minor} when it gave one, else a quarter of the band's
     * {@code crossExtent}, kept inside {@code [1, extent / 2]}.
     */
    int effectiveInsideTickLengthMinor(int crossExtent) {
        return insideMinorLength(crossExtent, style().var(tickLengthMinorVar));
    }

    /**
     * An {@code inside} ruler's major length actually in force: the sheet's declared
     * {@code --tick-length-major} when it gave one, else half the band's
     * {@code crossExtent}, kept inside {@code [1, extent / 2]}.
     */
    int effectiveInsideTickLengthMajor(int crossExtent) {
        return insideMajorLength(crossExtent, style().var(tickLengthMajorVar));
    }

    /** Whether the corner rivets are on — {@code off} for an undeclared or unknown ident. */
    OnOff effectiveRivets() {
        return OnOff.of(knob(style(), rivetsVar, OnOff.off.name()));
    }

    /** The rivets' ink actually in force — the sheet's {@code --rivet-ink} or white at 65%. */
    int effectiveRivetInk() {
        return knob(style(), rivetInkVar, defaultRivetInk);
    }

    /** The rect of one segment — derived from the stack and the segment's place in it. */
    private Rect boundsOf(SegmentPart part) {
        int index = fills.indexOf(part);
        if (index < 0) {
            return Rect.empty;
        }
        double start = 0;
        for (int i = 0; i < index; i++) {
            start += fills.get(i).fraction();
        }
        return segmentBounds(
            contentBounds(),
            start,
            part.fraction(),
            index == 0 ? 0 : segmentGap,
            effectiveLeadGap(),
            effectiveMinFill(),
            effectiveOrientation(),
            effectiveFillSide()
        );
    }

    /** The rect of one marker. */
    private Rect boundsOf(MarkPart part) {
        return markBounds(contentBounds(), part.position(), markThickness, effectiveOrientation(), effectiveFillSide());
    }

    // endregion

    // region parts

    /**
     * Paint order: the trough under everything, the segments over it, the
     * markers over the segments, and the frame over all of them — a full bar of
     * ink can then never cover the outline that frames it.
     * <p>
     * Order is expressed as a z-index rather than as child order, because a
     * segment declared after a marker has to keep painting under it — and a
     * widget joined to the tree later has no way to be inserted "before" its
     * siblings (the child API only appends).
     */
    private static final int trackZIndex = 0;
    private static final int fillZIndex = 1;
    private static final int markZIndex = 2;
    private static final int frameZIndex = 3;

    /** The trough — the channel, the widget minus any tick-ladder strip and bracket room. */
    private static final class TrackPart extends WidgetPart {

        private final InfoBarWidget owner;

        TrackPart(InfoBarWidget owner) {
            super(owner, partTrack, null, () -> owner.trackTexture);
            this.owner = owner;
            useStyle(UIStyle.of(UIStyles.zIndex(trackZIndex)));
        }

        @Override
        protected Rect resolveBounds() {
            return owner.channelBounds();
        }

        /**
         * The trough's background, then its chrome: a {@code --track-edge: chamfer}
         * replaces the plain rect with the octagon's quads in the same resolved
         * colour (only while that background is a plain {@link ColorTexture}), and
         * the {@code --track-caps} blocks paint over it at the same z-order.
         */
        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            int width = width();
            int height = height();
            VisualTexture resolved = texture();
            TrackEdge edge = resolveTrackEdge(owner.effectiveTrackEdge(), resolved);
            ColorTexture ink = plainColor(resolved);
            if (width > 0 && height > 0 && edge == TrackEdge.chamfer && ink != null) {
                paintQuads(
                    canvas,
                    chamferBothQuads(width, height, owner.effectiveEdgeCut(), owner.effectiveOrientation()),
                    ink.color()
                );
            } else {
                super.renderInternal(canvas, mouseX, mouseY, partialTicks);
            }
            paintCaps(canvas, width, height);
        }

        /** The two caps at the ends of the track, sized by the knob reduced to the bar's auto cap. */
        private void paintCaps(SceneCanvas canvas, int width, int height) {
            Orientation orientation = owner.effectiveOrientation();
            int cross = orientation == Orientation.vertical ? width : height;
            int axis = orientation == Orientation.vertical ? height : width;
            int caps = trackCap(cross, owner.effectiveTrackCaps());
            if (caps <= 0) {
                return;
            }
            paintRects(canvas, capRects(width, height, capInset(axis, caps), orientation), owner.effectiveCapInk());
        }
    }

    /**
     * The ring around the trough. It paints the bar's rect and lets its
     * texture decide which pixels are ink — a {@code BorderTexture} strokes the
     * four sides at the rect's edge, which is exactly the outline, and it stays
     * one batchable quad however thick the frame is. A frame thickness of 0 takes
     * the code ring away with the inset it belongs to (a sheet that still paints
     * {@code ::part(frame)} keeps whatever it paints: that is the sheet's call).
     * The ladder's strip stays outside it: the ruler is not part of the channel.
     * <p>
     * The frame's z-order carries the ornaments too: the {@code --corner-brackets}
     * L pieces paint on the bar's own corners after the ring — so they survive
     * {@code --frame-thickness: 0} — an {@code inside} ladder's wall and its
     * graduations paint after them, over the fills and the marks, and the
     * {@code --rivets} squares paint last, over everything.
     */
    private static final class FramePart extends WidgetPart {

        private final InfoBarWidget owner;

        FramePart(InfoBarWidget owner) {
            super(owner, partFrame, null, () -> owner.effectiveFrameThickness() == 0 ? null : owner.frameTexture);
            this.owner = owner;
            useStyle(UIStyle.of(UIStyles.zIndex(frameZIndex)));
        }

        @Override
        protected Rect resolveBounds() {
            return owner.barBounds();
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            super.renderInternal(canvas, mouseX, mouseY, partialTicks);
            if (owner.effectiveCornerBrackets() == OnOff.on) {
                paintRects(
                    canvas,
                    bracketRects(width(), height(), owner.effectiveBracketSize(), owner.effectiveBracketArm()),
                    owner.effectiveBracketInk()
                );
            }
            paintInsideLadder(canvas);
            if (owner.effectiveRivets() == OnOff.on) {
                paintRects(canvas, rivetRects(localBand()), owner.effectiveRivetInk());
            }
        }

        /**
         * The {@code inside} ruler: the wall row under the band first — the channel's
         * own floor, in the rail's ink — then a 1px graduation every
         * {@code --tick-minor} percent rising off that floor, its feet continuous with
         * the fill it is drawn over. Both paint here rather than in the widget's own
         * pass because a graduation belongs over the fills and the marks, which only
         * this z-order reaches. A {@code --tick-minor} of 0 draws nothing rather than
         * looping.
         */
        private void paintInsideLadder(SceneCanvas canvas) {
            if (owner.effectiveLadder() != TickLadder.inside) {
                return;
            }
            Rect bar = owner.barBounds();
            Rect wall = owner.wallBounds();
            if (wall.width() > 0 && wall.height() > 0) {
                canvas.fill(
                    new Rect(wall.x() - bar.x(), wall.y() - bar.y(), wall.width(), wall.height()),
                    owner.effectiveTickBaselineInk()
                );
            }
            int minor = owner.effectiveTickMinor();
            Rect band = localBand();
            if (minor <= 0 || band.width() <= 0 || band.height() <= 0) {
                return;
            }
            int cross = band.height();
            int minorLength = owner.effectiveInsideTickLengthMinor(cross);
            int majorLength = owner.effectiveInsideTickLengthMajor(cross);
            int major = owner.effectiveTickMajor();
            int ink = owner.effectiveTickInk();
            int majorInk = owner.effectiveTickMajorInk();
            for (int percent = minor; percent < 100; percent += minor) {
                boolean isMajor = major > 0 && percent % major == 0;
                Rect tick = insideTickBounds(band, percent / 100.0, isMajor ? majorLength : minorLength);
                if (tick.width() > 0 && tick.height() > 0) {
                    canvas.fill(tick, isMajor ? majorInk : ink);
                }
            }
        }

        /**
         * The content band in this part's own space — the frame's rect is the bar, so the
         * widget-local band has to come back to the bar's origin (the ladder's strip sits
         * outside the channel and would otherwise shift every rivet by its height).
         */
        private Rect localBand() {
            Rect bar = owner.barBounds();
            Rect band = owner.contentBounds();
            return new Rect(band.x() - bar.x(), band.y() - bar.y(), band.width(), band.height());
        }
    }

    /**
     * One segment. Every segment shares the {@code fill} part name — they are the
     * same role repeated — and is told apart by its own style class.
     */
    private static final class SegmentPart extends WidgetPart {

        private final InfoBarWidget owner;
        private Segment segment;

        SegmentPart(InfoBarWidget owner, Segment segment) {
            super(owner, partFill, null, () -> owner.fillTexture);
            this.owner = owner;
            this.segment = segment;
            useStyle(UIStyle.of(UIStyles.zIndex(fillZIndex)));
            if (segment.styleClass() != null) {
                addStyleClass(segment.styleClass());
            }
        }

        @Override
        protected Rect resolveBounds() {
            return owner.boundsOf(this);
        }

        /**
         * The segment's themed (or fallback) texture, then the fill's shape: the
         * {@code --fill-wash} field under the overlay, the pattern/bevel overlay, and
         * the {@code --fill-rule} hairline over it. The wash runs from the segment's
         * origin edge to the content band's far edge along the bar's axis, so a
         * zero-length segment still shows the field its class marks; the overlay and
         * the rule stay clipped to the segment's own rect, so neither bleeds into a
         * neighbour's fill or the frame.
         * <p>
         * A {@code --fill-edge} of {@code chamfer} or {@code chevron} replaces the
         * plain rectangular background with that shape's quads in the same resolved
         * colour. The shape is only ever cut out of a plain {@link ColorTexture}: any
         * other background falls back to the square paint, so a sheet can never break
         * a fill by asking for a silhouette its texture cannot take.
         */
        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            int width = width();
            int height = height();
            VisualTexture wash = knob(style(), fillWashVar, VisualTexture.empty);
            if (width <= 0 || height <= 0) {
                // a collapsed segment paints nothing of its own, but its field is
                // still there for the wash to mark
                if (!wash.isEmpty()) {
                    paintWash(canvas, wash);
                }
                return;
            }
            VisualTexture resolved = texture();
            FillEdge edge = resolveFillEdge(owner.effectiveFillEdge(), resolved);
            ColorTexture edgeInk = plainColor(resolved);
            if (edge != FillEdge.square && edgeInk != null) {
                paintFillEdge(canvas, edge, edgeInk.color(), width, height);
            } else {
                super.renderInternal(canvas, mouseX, mouseY, partialTicks);
            }
            if (!wash.isEmpty()) {
                paintWash(canvas, wash);
            }
            boolean bevel = knob(style(), fillBevelVar, true);
            FillPattern pattern = FillPattern.of(knob(style(), patternVar, solidPattern));
            FillRule rule = FillRule.of(knob(style(), fillRuleVar, noFillRule));
            if (!bevel && pattern == FillPattern.none && rule == FillRule.none) {
                return;
            }
            int ink = knob(style(), patternInkVar, defaultPatternInk);
            int ruleInk = knob(style(), fillRuleInkVar, defaultFillRuleInk);
            canvas.withClip(0, 0, width, height, () -> {
                paintFillShape(canvas, width, height, bevel, pattern, ink);
                paintFillRule(
                    canvas,
                    width,
                    height,
                    rule,
                    ruleInk,
                    owner.effectiveOrientation(),
                    owner.effectiveFillSide()
                );
            });
        }

        /**
         * The wash across the field a segment marks: from the segment's origin edge
         * to the content band's far edge along the bar's axis — the whole remainder
         * on the origin's side, so even a zero-length segment shows the field its
         * class marks. Mirrored with the stack when {@code --fill-side: end}.
         */
        private void paintWash(SceneCanvas canvas, VisualTexture wash) {
            Rect own = resolveBounds();
            Rect band = owner.contentBounds();
            boolean vertical = owner.effectiveOrientation() == Orientation.vertical;
            boolean fromEnd = owner.effectiveFillSide() == FillSide.end;
            Rect field;
            if (vertical) {
                int from = fromEnd ? band.y() - own.y() : 0;
                int to = fromEnd ? height() : band.bottom() - own.y();
                field = new Rect(0, Math.min(from, to), width(), Math.abs(to - from));
            } else {
                int from = fromEnd ? band.x() - own.x() : 0;
                int to = fromEnd ? width() : band.right() - own.x();
                field = new Rect(Math.min(from, to), 0, Math.abs(to - from), height());
            }
            if (field.width() <= 0 || field.height() <= 0) {
                return;
            }
            canvas.withClip(field, () -> canvas.texture(wash, field.x(), field.y(), field.width(), field.height()));
        }

        /** The shaped advancing edge, in the resolved background's own colour, following the bar's axis and side. */
        private void paintFillEdge(SceneCanvas canvas, FillEdge edge, int ink, int width, int height) {
            Orientation orientation = owner.effectiveOrientation();
            FillSide side = owner.effectiveFillSide();
            List<Quad> quads = edge == FillEdge.chevron
                    ? chevronLeadQuads(width, height, orientation, side)
                    : chamferLeadQuads(width, height, owner.effectiveEdgeCut(), orientation, side);
            paintQuads(canvas, quads, ink);
        }

        Segment segment() {
            return segment;
        }

        double fraction() {
            return segment.value();
        }

        /** Swaps the semantic class — the class is what the sheet selects the segment by. */
        void setSegment(Segment segment) {
            String previous = this.segment.styleClass();
            String next = segment.styleClass();
            if (!Objects.equals(previous, next)) {
                if (previous != null) {
                    removeStyleClass(previous);
                }
                if (next != null) {
                    addStyleClass(next);
                }
            }
            this.segment = segment;
        }
    }

    /** One threshold marker. */
    private static final class MarkPart extends WidgetPart {

        private final InfoBarWidget owner;
        private final double position;

        MarkPart(InfoBarWidget owner, double position) {
            super(owner, partMark, null, () -> owner.markTexture);
            this.owner = owner;
            this.position = Math.clamp(position, 0.0, 1.0);
            useStyle(UIStyle.of(UIStyles.zIndex(markZIndex)));
        }

        @Override
        protected Rect resolveBounds() {
            return owner.boundsOf(this);
        }

        double position() {
            return position;
        }
    }

    // endregion

    // region hooks

    /**
     * Paints the tick ladder — the one piece of the bar that lives outside the
     * parts. It is a ruler along the horizontal axis: a 1px tick at every
     * {@code --tick-minor} percent, lengthened and brightened at every
     * {@code --tick-major} percent, hanging inside the fixed
     * {@link #tickLadderHeight} px strip at the widget's bottom ({@code below}) or
     * top ({@code above}). A vertical bar never reaches this method — its
     * {@link #effectiveLadder()} is {@code none} — and a degenerate spacing of 0
     * percent draws nothing rather than looping.
     * <p>
     * The sheet can size the two tick families with {@code --tick-length-minor} /
     * {@code --tick-length-major}, and lay a rail under them with
     * {@code --tick-baseline-ink}: one 1px row across the widget's full width at the
     * strip's outer boundary, painted after the ticks. A rail ink whose alpha is
     * zero — the transparent default included — draws nothing, so an undeclared
     * sheet keeps the baseline ruler exactly as it was.
     * <p>
     * Only the two outside forms reach here: an {@code inside} ruler's wall and
     * graduations belong over the fills, so they paint from the frame part instead
     * (see the frame's {@code paintInsideLadder}).
     */
    @Override
    protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
        TickLadder ladder = effectiveLadder();
        int minor = effectiveTickMinor();
        if (!ladder.outside() || minor <= 0) {
            return;
        }
        int major = effectiveTickMajor();
        boolean below = ladder == TickLadder.below;
        int ink = effectiveTickInk();
        int majorInk = effectiveTickMajorInk();
        int minorLength = effectiveTickLengthMinor();
        int majorLength = effectiveTickLengthMajor();
        for (int percent = minor; percent < 100; percent += minor) {
            boolean isMajor = major > 0 && percent % major == 0;
            Rect tick = tickBounds(
                width(),
                height(),
                percent / 100.0,
                isMajor,
                below,
                isMajor ? majorLength : minorLength
            );
            if (tick.width() > 0 && tick.height() > 0) {
                canvas.fill(tick, isMajor ? majorInk : ink);
            }
        }
        int baselineInk = effectiveTickBaselineInk();
        if ((baselineInk >>> 24) != 0) {
            Rect baseline = tickBaselineBounds(width(), height(), below);
            if (baseline.width() > 0 && baseline.height() > 0) {
                canvas.fill(baseline, baselineInk);
            }
        }
    }

    /**
     * The axis and ladder knobs arrive through the theme, and the intrinsic
     * fallback follows them — so a landing theme re-declares it. A theme that
     * moved nothing keeps the declaration it already has.
     */
    @Override
    public void applyThemeStyle(UIStyle resolved) {
        super.applyThemeStyle(resolved);
        syncIntrinsicSize();
    }

    @Override
    public void render(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
        // a supplier can move a segment or the bar can be resized with no layout
        // change of our own — re-read every part's rect before the canvas
        // translates to them
        WidgetPart.syncAll(this);
        super.render(canvas, mouseX, mouseY, partialTicks);
    }

    /** The parts mirror this widget's selector surface — a state flip has to re-resolve them too. */
    @Override
    public void markStyleDirty() {
        super.markStyleDirty();
        WidgetPart.markStyleDirtyAll(this);
    }

    /** Re-runs the parts' layout handlers after a change taffy cannot see. */
    private void invalidateParts() {
        if (!lifecycle().mounted()) {
            return;
        }
        for (Widget part : children()) {
            // a part queued for creation this frame has no node yet — the next
            // pass mounts it and lays it out
            if (part.lifecycle().mounted()) {
                scene().layoutTree().markDirty(part.nodeId());
            }
        }
    }

    // endregion

    // region inspection

    @Override
    public void collectInspectionInfo(InspectionInfoCollector collector) {
        super.collectInspectionInfo(collector);
        collector.add("segments", fills.size(), InspectionProperty.categoryData);
        if (!fills.isEmpty()) {
            collector.add(
                "fractions",
                fills.stream().map(part -> String.format("%.1f%%", part.fraction() * 100)).toList(),
                InspectionProperty.categoryData
            );
        }
        collector.addWithDefault("marks", marks(), List.of(), InspectionProperty.categoryData);
        collector.addWithDefault("barHeight", barHeight, defaultBarHeight, InspectionProperty.categoryLayout);
        collector.addWithDefault(
            "frameThickness",
            frameThickness,
            defaultFrameThickness,
            InspectionProperty.categoryLayout
        );
        collector.addWithDefault("segmentGap", segmentGap, defaultSegmentGap, InspectionProperty.categoryLayout);
        collector.addWithDefault(
            "orientation",
            effectiveOrientation(),
            Orientation.horizontal,
            InspectionProperty.categoryLayout
        );
        collector.addWithDefault("fillSide", effectiveFillSide(), FillSide.start, InspectionProperty.categoryLayout);
        collector.addWithDefault("leadGap", effectiveLeadGap(), 0, InspectionProperty.categoryLayout);
        collector.addWithDefault("minFill", effectiveMinFill(), 0, InspectionProperty.categoryLayout);
        collector.addWithDefault("tickLadder", effectiveLadder(), TickLadder.none, InspectionProperty.categoryVisual);
        collector
                .addWithDefault("tickMinor", effectiveTickMinor(), defaultTickMinor, InspectionProperty.categoryVisual);
        collector
                .addWithDefault("tickMajor", effectiveTickMajor(), defaultTickMajor, InspectionProperty.categoryVisual);
        collector.addWithDefault(
            "tickLengthMinor",
            effectiveTickLengthMinor(),
            defaultTickLengthMinor,
            InspectionProperty.categoryVisual
        );
        collector.addWithDefault(
            "tickLengthMajor",
            effectiveTickLengthMajor(),
            defaultTickLengthMajor,
            InspectionProperty.categoryVisual
        );
        collector.addWithDefault("fillEdge", effectiveFillEdge(), FillEdge.square, InspectionProperty.categoryVisual);
        collector
                .addWithDefault("trackEdge", effectiveTrackEdge(), TrackEdge.square, InspectionProperty.categoryVisual);
        collector.addWithDefault("edgeCut", effectiveEdgeCut(), 0, InspectionProperty.categoryVisual);
        collector.addWithDefault("trackCaps", effectiveTrackCaps(), 0, InspectionProperty.categoryVisual);
        collector.addWithDefault(
            "cornerBrackets",
            effectiveCornerBrackets(),
            OnOff.off,
            InspectionProperty.categoryVisual
        );
        collector.addWithDefault(
            "bracketArm",
            effectiveBracketArm(),
            defaultBracketArm,
            InspectionProperty.categoryVisual
        );
        collector.addWithDefault("rivets", effectiveRivets(), OnOff.off, InspectionProperty.categoryVisual);
        collector.add("track", trackPart.bounds(), InspectionProperty.categoryLayout);
        collector.add("frame", framePart.bounds(), InspectionProperty.categoryLayout);
    }

    // endregion
}
