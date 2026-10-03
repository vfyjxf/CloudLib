package dev.vfyjxf.cloudlib.ui.widget;

import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionInfoCollector;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionProperty;
import dev.vfyjxf.cloudlib.api.ui.style.StyleContext;
import dev.vfyjxf.cloudlib.api.ui.style.StyleVar;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;

import java.util.function.DoubleSupplier;

/**
 * An arc gauge — one fraction swept around a ring.
 * <p>
 * A ring is the compact form of a meter: it occupies a square where a bar needs a
 * row, which is what makes it the right read for an icon-status corner or a hero
 * figure. The sweep starts at 12 o'clock by default and runs clockwise, so a
 * fraction of {@code 0.5} fills the right half and a quarter fills the
 * twelve-to-three quadrant; {@link #setSweep(int, int)} moves both ends for the
 * partial arcs (240° speedometers, 180° half dials) with no other change.
 * <p>
 * <b>This widget is colour-driven by contract.</b> An arc cannot carry a texture
 * — a nine-slice or sprite would have to be bent around the circle, which the
 * canvas does not do — so the ring paints itself as thin coloured segments and
 * reads two {@code --*} variables instead of a part texture:
 * {@code --ring-track} (default white 12%) is the unfilled groove and
 * {@code --ring-fill} (default white) the swept value. A sheet maps them to a
 * state with an ordinary custom-property rule —
 * {@code ring-widget.ok { --ring-fill: var(--bar-ok) }} — and the ring follows,
 * because the code defaults are achromatic and carry no meaning of their own.
 * <p>
 * The fallback is a square whose side the code declares below the theme; a sheet
 * that wants a 48px dial writes {@code ring-widget { width: 48px; height: 48px }}
 * and the ring re-fits itself to the smaller side, staying circular in a
 * non-square box rather than stretching.
 */
public final class RingWidget extends Widget {

    // region style tag

    /**
     * The ring answers to {@code ring-widget} rather than the tag derived from
     * its class name, so the documented selector {@code ring-widget.ok} is what a
     * sheet writes.
     */
    @Override
    public String styleTag() {
        return "ring-widget";
    }

    // endregion

    // region metrics

    /** The number of radial segments an arc is quantised into — 96 is smooth at every size a panel uses. */
    public static final int segmentCount = 96;

    private static final int defaultThickness = 4;
    private static final int minThickness = 2;
    private static final int maxThickness = 6;
    private static final int defaultStartDegrees = -90;
    private static final int defaultExtentDegrees = 360;
    private static final int defaultRingSize = 24;

    // endregion

    // region theme-declared colours

    /** {@code --ring-track} — the unfilled arc. */
    static final StyleVar<Integer> ringTrackVar = StyleVar.color("--ring-track");

    /** {@code --ring-fill} — the swept part of the arc. */
    static final StyleVar<Integer> ringFillVar = StyleVar.color("--ring-fill");

    /** The track of an undeclared {@code --ring-track} — white at 12%, an achromatic groove. */
    static final int defaultRingTrack = 0x1FFFFFFF;

    /** The fill of an undeclared {@code --ring-fill} — white, the neutral reading. */
    static final int defaultRingFill = 0xFFFFFFFF;

    // endregion

    // region state

    private DoubleSupplier fractionSupplier = () -> 0.0;
    private int thickness = defaultThickness;
    private int startDegrees = defaultStartDegrees;
    private int extentDegrees = defaultExtentDegrees;

    // endregion

    // region factories

    /** A ring holding {@code fraction} of its sweep. */
    public static RingWidget of(double fraction) {
        return new RingWidget().setFraction(fraction);
    }

    /** A ring whose fraction is re-read every frame. */
    public static RingWidget of(DoubleSupplier fraction) {
        return new RingWidget().setFraction(fraction);
    }

    private RingWidget() {
        syncIntrinsicSize();
    }

    // endregion

    // region configuration

    /** The fraction of the sweep that is filled, clamped to {@code [0, 1]}. */
    public double fraction() {
        return Math.clamp(fractionSupplier.getAsDouble(), 0.0, 1.0);
    }

    /** Sets a fixed fraction. */
    public RingWidget setFraction(double fraction) {
        return setFraction(() -> fraction);
    }

    /** Sets the fraction supplier re-read every pass. */
    public RingWidget setFraction(DoubleSupplier fraction) {
        this.fractionSupplier = fraction;
        return this;
    }

    /** The radial thickness of the band in px — {@code 4} by default. */
    public int thickness() {
        return thickness;
    }

    /** Sets the band thickness; kept inside {@code [2, 6]} px, below which a ring stops reading as a ring. */
    public RingWidget setThickness(int thickness) {
        this.thickness = Math.clamp(thickness, minThickness, maxThickness);
        return this;
    }

    /** The sweep's start, in degrees, clockwise from 3 o'clock — {@code -90} is 12 o'clock. */
    public int sweepStartDegrees() {
        return startDegrees;
    }

    /** The sweep's extent, in degrees — {@code 360} by default. */
    public int sweepExtentDegrees() {
        return extentDegrees;
    }

    /**
     * Sets both ends of the arc. The extent is kept inside {@code [0, 360]}: a
     * negative sweep draws nothing rather than unwinding back over the start, and
     * past a full turn the extra degrees would only overpaint the first ones.
     */
    public RingWidget setSweep(int startDegrees, int extentDegrees) {
        this.startDegrees = startDegrees;
        this.extentDegrees = Math.clamp(extentDegrees, 0, defaultExtentDegrees);
        return this;
    }

    // endregion

    // region geometry (pure — the headless tests drive these)

    /**
     * The centre angle of segment {@code index}, in degrees — clockwise from
     * 3 o'clock, so {@code -90} is 12 o'clock. The centre, not an edge, is what
     * the segment is drawn at: the half-step keeps the sweep symmetric under
     * {@link #segmentLit(int, int, double)}.
     */
    public static double segmentAngle(int index, int segments, int startDegrees, int extentDegrees) {
        int count = Math.max(1, segments);
        return startDegrees + extentDegrees * (index + 0.5) / count;
    }

    /**
     * Whether segment {@code index} falls inside a {@code fraction} of the sweep.
     * The fraction is measured by segment centre, so a 50% ring lights the first
     * 48 of 96 segments and leaves the rest on the track; an index outside the
     * ring, or a fraction outside {@code [0, 1]}, degrades to the nearest end
     * instead of a broken arc.
     */
    public static boolean segmentLit(int index, int segments, double fraction) {
        if (segments <= 0 || index < 0 || index >= segments) {
            return false;
        }
        return (index + 0.5) / segments <= Math.clamp(fraction, 0.0, 1.0);
    }

    // endregion

    // region theme reads

    /** The track ink in force — the sheet's {@code --ring-track} when declared, else the code fallback. */
    static int trackInk(StyleContext style) {
        return knob(style, ringTrackVar, defaultRingTrack);
    }

    /** The fill ink in force — the sheet's {@code --ring-fill} when declared, else the code fallback. */
    static int fillInk(StyleContext style) {
        return knob(style, ringFillVar, defaultRingFill);
    }

    /** A style read that hands back the default for an undeclared knob — never null, never a bare ring. */
    private static <T> T knob(StyleContext style, StyleVar<T> lens, T fallback) {
        T value = style.var(lens);
        return value == null ? fallback : value;
    }

    // endregion

    // region layout

    /**
     * The square the ring falls back to. The sheet owns the size — this only
     * sits below it in the style order, exactly as {@link InfoBarWidget} declares
     * its fallback height.
     */
    private void syncIntrinsicSize() {
        defaultStyle(UIStyle.of(UIStyles.sizeOf(defaultRingSize, defaultRingSize)));
    }

    // endregion

    // region rendering

    /**
     * The arc, drawn as {@link #segmentCount} radial strokes from the inner to the
     * outer edge. The stroke is a share of the circumference wide enough that
     * neighbouring segments meet, so the band reads as a continuous arc; each
     * segment picks the fill or the track colour from its own position, and a
     * fully transparent colour is skipped rather than drawn.
     */
    @Override
    protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
        int width = width();
        int height = height();
        if (width <= 0 || height <= 0 || extentDegrees <= 0) {
            return;
        }
        float outer = Math.min(width, height) / 2f - 0.5f;
        if (outer <= 0f) {
            return;
        }
        float inner = Math.max(0f, outer - thickness);
        float centerX = width / 2f;
        float centerY = height / 2f;
        float stroke = Math.max(1f, outer * (float) (2.0 * Math.PI / segmentCount));
        double fraction = fraction();
        int track = trackInk(style());
        int fill = fillInk(style());
        for (int i = 0; i < segmentCount; i++) {
            int color = segmentLit(i, segmentCount, fraction) ? fill : track;
            if ((color >>> 24) == 0) {
                continue;
            }
            double angle = Math.toRadians(segmentAngle(i, segmentCount, startDegrees, extentDegrees));
            float cos = (float) Math.cos(angle);
            float sin = (float) Math.sin(angle);
            canvas.line(
                centerX + inner * cos,
                centerY + inner * sin,
                centerX + outer * cos,
                centerY + outer * sin,
                stroke,
                color
            );
        }
    }

    // endregion

    // region inspection

    @Override
    public void collectInspectionInfo(InspectionInfoCollector collector) {
        super.collectInspectionInfo(collector);
        collector.addFormatted(
            "fraction",
            String.format("%.1f%%", fraction() * 100),
            null,
            InspectionProperty.categoryData
        );
        collector.addWithDefault("thickness", thickness, defaultThickness, InspectionProperty.categoryLayout);
        collector.addWithDefault("sweepStart", startDegrees, defaultStartDegrees, InspectionProperty.categoryVisual);
        collector.addWithDefault("sweepExtent", extentDegrees, defaultExtentDegrees, InspectionProperty.categoryVisual);
    }

    // endregion
}
