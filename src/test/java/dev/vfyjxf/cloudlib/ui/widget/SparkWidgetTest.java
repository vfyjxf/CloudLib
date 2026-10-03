package dev.vfyjxf.cloudlib.ui.widget;

import dev.vfyjxf.cloudlib.api.css.CssParser;
import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.base.CompositeWidget;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.style.Theme;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SparkWidget: the ring buffer ({@code push}/{@code setWindow}), the pure
 * polyline geometry, the {@code ::part(line|dot)} surface, the
 * {@code --spark-ink}/{@code --spark-area}/{@code --spark-baseline} contract and
 * the mounted layout.
 */
class SparkWidgetTest {

    // region history

    @Test
    void theWindowDefaultsToSixteenAndStaysInsideEightToSixtyFour() {
        SparkWidget spark = SparkWidget.create();
        assertEquals(16, spark.window());
        spark.setWindow(24);
        assertEquals(24, spark.window());
        spark.setWindow(1);
        assertEquals(8, spark.window(), "below 8 samples a trend has nothing to say");
        spark.setWindow(200);
        assertEquals(64, spark.window(), "past 64 the polyline is denser than the pixels");
    }

    @Test
    void aFullWindowDropsItsOldestSample() {
        SparkWidget spark = SparkWidget.create();
        for (int i = 1; i <= 20; i++) {
            spark.push(i / 32.0);
        }
        assertEquals(16, spark.sampleCount(), "the window keeps the last sixteen");
        assertEquals(5 / 32.0, spark.samples().getFirst(), 1e-12);
        assertEquals(20 / 32.0, spark.latest(), 1e-12);
    }

    @Test
    void shrinkingTheWindowKeepsTheNewestSamples() {
        SparkWidget spark = SparkWidget.create();
        for (int i = 1; i <= 20; i++) {
            spark.push(i / 32.0);
        }
        spark.setWindow(8);
        assertEquals(8, spark.sampleCount());
        assertEquals(13 / 32.0, spark.samples().getFirst(), 1e-12, "the newest eight survive");
        assertEquals(20 / 32.0, spark.samples().getLast(), 1e-12);
    }

    @Test
    void aReadingIsClampedToTheUnitAxis() {
        SparkWidget spark = SparkWidget.create();
        spark.push(4.0);
        assertEquals(1.0, spark.latest());
        spark.push(-1.0);
        assertEquals(0.0, spark.latest());
        assertEquals(0.0, SparkWidget.create().latest(), "an empty history reads as zero");
    }

    @Test
    void aSupplierSamplesOnlyWhenTheReadingChanges() {
        double[] value = {0.2};
        SparkWidget spark = SparkWidget.of(() -> value[0]);
        spark.sample();
        assertEquals(1, spark.sampleCount());
        spark.sample();
        assertEquals(1, spark.sampleCount(), "a duplicate would flush real history out of the window");
        value[0] = 0.8;
        spark.sample();
        assertEquals(2, spark.sampleCount());
        assertEquals(0.8, spark.latest(), 1e-12);
        value[0] = 4.0;
        spark.sample();
        assertEquals(1.0, spark.latest(), "the supplier's reading is clamped like a manual push");
        SparkWidget.create().sample();
    }

    @Test
    void clearingTheHistoryLeavesTheDotHidden() {
        SparkWidget spark = SparkWidget.create().push(0.5);
        assertEquals(1, spark.sampleCount());
        spark.clearSamples();
        assertEquals(0, spark.sampleCount());
        assertEquals(Rect.empty, SparkWidget.dotBounds(100, 20, spark.sampleCount(), spark.latest()));
    }

    // endregion

    // region geometry

    @Test
    void samplesSpreadAcrossTheWidthAndTheNewestSitsOnTheRightEdge() {
        assertEquals(0, SparkWidget.sampleX(0, 2, 100));
        assertEquals(99, SparkWidget.sampleX(1, 2, 100));
        assertEquals(33, SparkWidget.sampleX(1, 4, 100));
        assertEquals(99, SparkWidget.sampleX(3, 4, 100));
        assertEquals(99, SparkWidget.sampleX(0, 1, 100), "a lone sample is where the next value will land");
        assertEquals(0, SparkWidget.sampleX(0, 4, 1), "a one-pixel box has one column");
        assertEquals(0, SparkWidget.sampleX(0, 4, 0));
    }

    @Test
    void zeroSitsOnTheBottomRowAndOneOnTheTop() {
        assertEquals(19, SparkWidget.sampleY(0.0, 20));
        assertEquals(0, SparkWidget.sampleY(1.0, 20));
        assertEquals(9, SparkWidget.sampleY(0.5, 20));
        assertEquals(0, SparkWidget.sampleY(9.0, 20), "an overrun still draws the top row");
        assertEquals(19, SparkWidget.sampleY(-2.0, 20));
        assertEquals(0, SparkWidget.sampleY(0.5, 1), "a one-row box has nowhere to ramp");
    }

    @Test
    void theBaselineIsTheLastRow() {
        assertEquals(19, SparkWidget.baselineY(20));
        assertEquals(0, SparkWidget.baselineY(1));
        assertEquals(0, SparkWidget.baselineY(0));
    }

    @Test
    void theDotIsTwoPixelsCentredOnTheLastSampleAndInsideTheBox() {
        assertEquals(new Rect(98, 8, 2, 2), SparkWidget.dotBounds(100, 20, 1, 0.5));
        assertEquals(new Rect(98, 0, 2, 2), SparkWidget.dotBounds(100, 20, 2, 1.0));
        assertEquals(Rect.empty, SparkWidget.dotBounds(100, 20, 0, 0.5), "no samples, no dot");
        assertEquals(new Rect(0, 0, 1, 1), SparkWidget.dotBounds(1, 1, 1, 0.5), "a 1px box keeps the dot inside");
    }

    // endregion

    // region parts

    @Test
    void theSparkCarriesALineAndADotWithTheDotOverIt() {
        SparkWidget spark = SparkWidget.create();
        assertEquals(List.of("line", "dot"), partNames(spark));
        Widget line = part(spark, "line");
        Widget dot = part(spark, "dot");
        for (Widget part : spark.children()) {
            assertEquals("spark-widget", part.styleTag(), "a part answers to the spark's tag");
            assertFalse(part.interactive(), "parts never take the pointer away from the spark");
        }
        assertTrue(line.zIndex() < dot.zIndex(), "the dot paints over the line");
    }

    // endregion

    // region ink

    @Test
    void theCodeInksAreAchromaticFallbacks() {
        Widget line = part(SparkWidget.create(), "line");
        assertEquals(0xFFFFFFFF, SparkWidget.ink(line.style()), "white by default");
        assertEquals(0x1FFFFFFF, SparkWidget.areaInk(line.style()), "white 12% by default");
        assertTrue(SparkWidget.baseline(line.style()), "the baseline is on by default");
    }

    @Test
    void aSemanticClassMapsTheInks() {
        SparkWidget spark = SparkWidget.create();
        spark.addStyleClass("danger");
        Widget line = part(spark, "line");
        // #RRGGBBAA: an opaque stroke and a 20%-alpha wash, in the sheet's own spelling
        Theme theme = theme("""
                spark-widget.danger { --spark-ink: #FF7A80; --spark-area: #FF7A8033; --spark-baseline: off }
                """);
        line.applyThemeStyle(theme.resolve(line));
        assertEquals(0xFFFF7A80, SparkWidget.ink(line.style()));
        assertEquals(0x33FF7A80, SparkWidget.areaInk(line.style()));
        assertFalse(SparkWidget.baseline(line.style()));
    }

    @Test
    void anUnknownInkDegradesToTheFallback() {
        SparkWidget spark = SparkWidget.create();
        spark.addStyleClass("danger");
        Widget line = part(spark, "line");
        line.applyThemeStyle(theme("spark-widget.danger { --spark-ink: nope; --spark-baseline: maybe }").resolve(line));
        assertEquals(0xFFFFFFFF, SparkWidget.ink(line.style()));
        assertTrue(SparkWidget.baseline(line.style()), "an unknown ident keeps the baseline");
    }

    // endregion

    // region selector surface & layout

    @Test
    void theSparkAnswersToItsDocumentedTag() {
        assertEquals("spark-widget", SparkWidget.create().styleTag());
    }

    @Test
    void theFallbackHeightIsTwentyAndTheLineSpansTheBox() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            SparkWidget spark = fixture.add(SparkWidget.create());
            spark.push(0.0);
            spark.push(1.0);
            spark.useStyle(UIStyles.widthOf(100));
            fixture.stabilize();
            assertEquals(100, spark.width(), "the parts never grow the spark");
            assertEquals(20, spark.height(), "the code fallback height");
            assertEquals(new Rect(0, 0, 100, 20), part(spark, "line").bounds(), "the line owns the box");
            assertEquals(new Rect(98, 0, 2, 2), part(spark, "dot").bounds(), "the dot rides the newest sample");
        }
    }

    @Test
    void theSheetsHeightWinsOverTheFallback() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            SparkWidget spark = fixture.add(SparkWidget.create());
            spark.useStyle(UIStyles.widthOf(100));
            fixture.stabilize();
            assertEquals(20, spark.height());

            spark.applyThemeStyle(theme("spark-widget { height: 32px }").resolve(spark));
            fixture.stabilize();
            assertEquals(32, spark.height(), "spark-widget { height: … }");
            assertEquals(32, part(spark, "line").height(), "and the line follows");
        }
    }

    // endregion

    // region fixture

    private static List<String> partNames(Widget owner) {
        List<String> names = new ArrayList<>();
        for (Widget child : ((CompositeWidget<?>) owner).children()) {
            names.add(child.stylePart());
        }
        return names;
    }

    private static Widget part(Widget owner, String name) {
        return ((CompositeWidget<?>) owner).children().stream().filter(child -> name.equals(child.stylePart()))
                .findFirst().orElseThrow(() -> new AssertionError("no ::part(" + name + ") on the widget"));
    }

    private static Theme theme(String css) {
        return new Theme(ResourceLocation.fromNamespaceAndPath("test", "spark-widget"), CssParser.parse(css));
    }

    // endregion
}
