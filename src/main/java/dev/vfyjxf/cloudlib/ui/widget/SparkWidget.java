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
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleSupplier;

/**
 * A rolling history — the last few readings as a polyline, with the area under
 * it washed and the newest value marked.
 * <p>
 * A bar answers "how much", a spark answers "which way". The widget keeps a ring
 * buffer of samples and draws them oldest-to-newest across its width, so the
 * newest value sits on the right edge and the shape to its left is where the
 * reading has been. {@link #push(double)} feeds it by hand; {@link #of(DoubleSupplier)}
 * feeds it from a live reading, taking a sample each render it changes — a
 * duplicate would flush real history out of the window, so only new values are
 * recorded.
 * <p>
 * <b>Two parts, both code-drawn.</b> {@code ::part(line)} carries the area wash,
 * the baseline and the polyline; {@code ::part(dot)} is the 2px marker on the
 * last value, z-ordered over the line so the current reading is never buried in
 * its own history. The colours are {@code --*} variables rather than textures:
 * {@code --spark-ink} (default white) is the stroke and the dot,
 * {@code --spark-area} (default white 12%) the wash and the baseline, and
 * {@code --spark-baseline: on|off} (default on) the 1px floor line — all
 * achromatic by default, every colour decision the sheet's.
 * <p>
 * The fallback height is 20px, the smallest a 1px polyline and its dot read in;
 * a sheet owns both dimensions, and the polyline re-fits to whatever box it gets.
 */
public final class SparkWidget extends CompositeWidget<Widget> {

    // region style tag

    /**
     * The spark answers to {@code spark-widget} rather than the tag derived from
     * its class name, so the documented selector {@code spark-widget.danger} is
     * what a sheet writes.
     */
    @Override
    public String styleTag() {
        return "spark-widget";
    }

    // endregion

    // region parts

    /** {@code ::part(line)} — the area wash, the baseline and the polyline. */
    static final String partLine = "line";
    /** {@code ::part(dot)} — the 2px marker on the newest sample. */
    static final String partDot = "dot";

    private static final int lineZIndex = 0;
    private static final int dotZIndex = 1;

    // endregion

    // region fallbacks (achromatic by contract)

    private static final int minWindow = 8;
    private static final int maxWindow = 64;
    private static final int defaultWindow = 16;
    private static final int defaultHeight = 20;

    /** The last-value dot's side, in px. */
    public static final int dotSize = 2;

    // endregion

    // region theme-declared ink

    /** {@code --spark-ink} — the polyline and the dot. */
    static final StyleVar<Integer> sparkInkVar = StyleVar.color("--spark-ink");

    /** {@code --spark-area} — the wash under the line and the baseline. */
    static final StyleVar<Integer> sparkAreaVar = StyleVar.color("--spark-area");

    /** {@code --spark-baseline} — the 1px floor line; on unless the sheet opts out. */
    static final StyleVar<Boolean> sparkBaselineVar = StyleVar.bool("--spark-baseline");

    /** The stroke and dot of an undeclared {@code --spark-ink} — white. */
    static final int defaultSparkInk = 0xFFFFFFFF;

    /** The wash of an undeclared {@code --spark-area} — white at 12%. */
    static final int defaultSparkArea = 0x1FFFFFFF;

    // endregion

    // region state

    /**
     * The ring buffer's backing store — {@code maxWindow} long, so a window
     * change never reallocates. {@link #start} is the oldest live sample and
     * {@link #count} how many are live; together they are the whole buffer.
     */
    private final double[] buffer = new double[maxWindow];

    private final LinePart linePart;
    private final DotPart dotPart;
    private int start;
    private int count;
    private int window = defaultWindow;
    private @Nullable DoubleSupplier latestSupplier;

    // endregion

    // region factories

    /** A spark fed by hand through {@link #push(double)}. */
    public static SparkWidget create() {
        return new SparkWidget();
    }

    /**
     * A spark that samples {@code latest} on every render it changes — the live
     * reading path, with no setter call and no layout input of its own.
     */
    public static SparkWidget of(DoubleSupplier latest) {
        SparkWidget spark = new SparkWidget();
        spark.latestSupplier = latest;
        return spark;
    }

    private SparkWidget() {
        linePart = addWidget(new LinePart(this));
        dotPart = addWidget(new DotPart(this));
        linePart.useStyle(UIStyle.of(UIStyles.zIndex(lineZIndex)));
        dotPart.useStyle(UIStyle.of(UIStyles.zIndex(dotZIndex)));
        syncIntrinsicSize();
    }

    // endregion

    // region history

    /** The number of samples retained — {@code 16} by default, kept inside {@code [8, 64]}. */
    public int window() {
        return window;
    }

    /**
     * Sets how many samples the history keeps; kept inside {@code [8, 64]}. Shrinking
     * drops the oldest samples, so the newest reading is always the one on the dot.
     */
    public SparkWidget setWindow(int samples) {
        int next = Math.clamp(samples, minWindow, maxWindow);
        if (next == window) {
            return this;
        }
        if (count > next) {
            start = (start + (count - next)) % buffer.length;
            count = next;
        }
        window = next;
        return this;
    }

    /**
     * Appends a reading, clamped to {@code [0, 1]} — the axis the spark shares with
     * every other meter. A full window drops its oldest sample.
     */
    public SparkWidget push(double value) {
        double clamped = Math.clamp(value, 0.0, 1.0);
        buffer[(start + count) % buffer.length] = clamped;
        if (count < window) {
            count++;
        } else {
            start = (start + 1) % buffer.length;
        }
        return this;
    }

    /** The samples, oldest first. */
    public List<Double> samples() {
        List<Double> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            out.add(sampleAt(i));
        }
        return out;
    }

    /** How many samples are held. */
    public int sampleCount() {
        return count;
    }

    /** The newest sample, or {@code 0} before the first one. */
    public double latest() {
        return count == 0 ? 0.0 : sampleAt(count - 1);
    }

    /** The sample at {@code index}, oldest first; an index outside the buffer reads as {@code 0}. */
    double sampleAt(int index) {
        if (index < 0 || index >= count) {
            return 0.0;
        }
        return buffer[(start + index) % buffer.length];
    }

    /** Drops every sample. */
    public SparkWidget clearSamples() {
        start = 0;
        count = 0;
        return this;
    }

    /**
     * The supplier's current reading, appended when it differs from the newest
     * sample. The render hook's body: a render with no new value changes nothing.
     */
    void sample() {
        if (latestSupplier == null) {
            return;
        }
        double value = Math.clamp(latestSupplier.getAsDouble(), 0.0, 1.0);
        if (count > 0 && sampleAt(count - 1) == value) {
            return;
        }
        push(value);
    }

    // endregion

    // region geometry (pure — the headless tests drive these)

    /**
     * The x of sample {@code index} across {@code width}: samples spread evenly
     * from the left edge to the right one, and the newest sample always sits on
     * the right edge. A single sample is that newest point; an empty history is
     * the right edge too, so the dot appears where the next value will land.
     */
    public static int sampleX(int index, int count, int width) {
        if (width <= 0) {
            return 0;
        }
        if (count <= 1) {
            return width - 1;
        }
        int i = Math.clamp(index, 0, count - 1);
        return (int) Math.floor((double) i * (width - 1) / (count - 1));
    }

    /**
     * The y of {@code value} in a box {@code height} tall: {@code 0} sits on the
     * bottom row and {@code 1} on the top one, floor-based so a plateau lands on
     * one row instead of smearing across two.
     */
    public static int sampleY(double value, int height) {
        if (height <= 1) {
            return 0;
        }
        return (int) Math.floor((1.0 - Math.clamp(value, 0.0, 1.0)) * (height - 1) + 1e-6);
    }

    /** The row the baseline is painted on — the last row of the box. */
    public static int baselineY(int height) {
        return Math.max(0, height - 1);
    }

    /**
     * The rect of the last-value dot: {@link #dotSize} px square, centred on the
     * newest sample and kept inside the box — at the edges it slides in whole
     * rather than hanging off. An empty history has no dot.
     */
    public static Rect dotBounds(int width, int height, int count, double last) {
        if (width <= 0 || height <= 0 || count <= 0) {
            return Rect.empty;
        }
        int maxX = Math.max(0, width - dotSize);
        int maxY = Math.max(0, height - dotSize);
        int x = Math.clamp(sampleX(count - 1, count, width) - dotSize / 2, 0, maxX);
        int y = Math.clamp(sampleY(last, height) - dotSize / 2, 0, maxY);
        return new Rect(x, y, Math.min(dotSize, width), Math.min(dotSize, height));
    }

    // endregion

    // region theme reads

    /** The stroke ink in force — the sheet's {@code --spark-ink} when declared, else the code fallback. */
    static int ink(StyleContext style) {
        return knob(style, sparkInkVar, defaultSparkInk);
    }

    /** The wash ink in force — the sheet's {@code --spark-area} when declared, else the code fallback. */
    static int areaInk(StyleContext style) {
        return knob(style, sparkAreaVar, defaultSparkArea);
    }

    /** Whether the baseline is on — the sheet's {@code --spark-baseline} when declared, else on. */
    static boolean baseline(StyleContext style) {
        return knob(style, sparkBaselineVar, true);
    }

    /** A style read that hands back the default for an undeclared knob — never null, never a broken spark. */
    private static <T> T knob(StyleContext style, StyleVar<T> lens, T fallback) {
        T value = style.var(lens);
        return value == null ? fallback : value;
    }

    // endregion

    // region layout

    /**
     * The 20px the spark falls back to. The width is the sheet's, and the
     * fallback height is declared as a default style for the same reason
     * {@link InfoBarWidget} declares its own: the parts make this a taffy
     * container, and a container is never measured through a measure function.
     */
    private void syncIntrinsicSize() {
        defaultStyle(UIStyle.of(UIStyles.heightOf(defaultHeight)));
    }

    // endregion

    // region hooks

    @Override
    public void render(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
        // the supplier can add a sample every frame — take it, then re-read every
        // part's rect before the canvas translates to them
        sample();
        WidgetPart.syncAll(this);
        super.render(canvas, mouseX, mouseY, partialTicks);
    }

    /** The parts mirror this widget's selector surface — a state flip has to re-resolve them too. */
    @Override
    public void markStyleDirty() {
        super.markStyleDirty();
        WidgetPart.markStyleDirtyAll(this);
    }

    // endregion

    // region inspection

    @Override
    public void collectInspectionInfo(InspectionInfoCollector collector) {
        super.collectInspectionInfo(collector);
        collector.add("samples", sampleCount(), InspectionProperty.categoryData);
        collector.addWithDefault("window", window, defaultWindow, InspectionProperty.categoryData);
        collector
                .addFormatted("latest", String.format("%.1f%%", latest() * 100), null, InspectionProperty.categoryData);
        collector.add("line", linePart.bounds(), InspectionProperty.categoryLayout);
        collector.add("dot", dotPart.bounds(), InspectionProperty.categoryLayout);
    }

    // endregion

    // region parts

    /** The polyline half: the area wash, the baseline, then the stroke over them. */
    private static final class LinePart extends WidgetPart {

        private final SparkWidget owner;

        LinePart(SparkWidget owner) {
            super(owner, partLine, null, null);
            this.owner = owner;
        }

        @Override
        protected Rect resolveBounds() {
            return new Rect(0, 0, owner.width(), owner.height());
        }

        /**
         * The history, drawn in ink order: the wash under the line as one quad per
         * step, the baseline across the bottom, then the 1px stroke on top.
         */
        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            int width = width();
            int height = height();
            if (width <= 0 || height <= 0) {
                return;
            }
            int area = areaInk(style());
            int ink = ink(style());
            int count = owner.sampleCount();
            if (count >= 2) {
                for (int i = 0; i < count - 1; i++) {
                    paintAreaStep(canvas, width, height, i, area);
                }
            }
            if (baseline(style())) {
                canvas.fill(0, baselineY(height), width, 1, area);
            }
            for (int i = 0; i < count - 1; i++) {
                int x1 = sampleX(i, count, width);
                int y1 = sampleY(owner.sampleAt(i), height);
                int x2 = sampleX(i + 1, count, width);
                int y2 = sampleY(owner.sampleAt(i + 1), height);
                canvas.line(x1, y1, x2, y2, 1f, ink);
            }
        }

        /** One trapezoid of the wash, from the segment down to the baseline row. */
        private void paintAreaStep(SceneCanvas canvas, int width, int height, int index, int color) {
            int count = owner.sampleCount();
            int x1 = sampleX(index, count, width);
            int y1 = sampleY(owner.sampleAt(index), height);
            int x2 = sampleX(index + 1, count, width);
            int y2 = sampleY(owner.sampleAt(index + 1), height);
            canvas.coloredQuad(x1, y1, x2, y2, x2, height, x1, height, color, color, color, color);
        }
    }

    /** The last-value dot: its whole rect, filled with the stroke ink. */
    private static final class DotPart extends WidgetPart {

        private final SparkWidget owner;

        DotPart(SparkWidget owner) {
            super(owner, partDot, null, null);
            this.owner = owner;
        }

        @Override
        protected Rect resolveBounds() {
            return dotBounds(owner.width(), owner.height(), owner.sampleCount(), owner.latest());
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            canvas.fill(0, 0, width(), height(), ink(style()));
        }
    }

    // endregion
}
