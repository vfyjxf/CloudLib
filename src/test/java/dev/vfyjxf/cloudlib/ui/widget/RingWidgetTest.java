package dev.vfyjxf.cloudlib.ui.widget;

import dev.vfyjxf.cloudlib.api.css.CssParser;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.style.Theme;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RingWidget: the segment geometry (angles and the lit fraction), the thickness
 * and sweep clamps, the {@code --ring-track}/{@code --ring-fill} colour contract
 * and the square fallback size.
 */
class RingWidgetTest {

    // region geometry

    @Test
    void theFirstSegmentCentresOnTheStartOfTheSweep() {
        // 96 segments over 360°: the first centre is half a step past the start
        assertEquals(-88.125, RingWidget.segmentAngle(0, 96, -90, 360), 1e-9);
        assertEquals(268.125, RingWidget.segmentAngle(95, 96, -90, 360), 1e-9);
        // a 180° sweep from 3 o'clock spreads the same count over half the circle
        assertEquals(0.9375, RingWidget.segmentAngle(0, 96, 0, 180), 1e-9);
        assertEquals(179.0625, RingWidget.segmentAngle(95, 96, 0, 180), 1e-9);
    }

    @Test
    void aSegmentLightsWhenItsCentreIsInsideTheFraction() {
        assertEquals(48, litOf(0.5, 96), "half the ring, split on the midpoint");
        assertEquals(0, litOf(0.0, 96));
        assertEquals(96, litOf(1.0, 96));
        assertTrue(RingWidget.segmentLit(47, 96, 0.5), "segment 47 sits just before the halfway mark");
        assertFalse(RingWidget.segmentLit(48, 96, 0.5), "segment 48 sits just past it");
        assertFalse(RingWidget.segmentLit(0, 96, 0.0), "a zero fraction lights nothing");
        assertTrue(RingWidget.segmentLit(95, 96, 1.0));
    }

    @Test
    void theFractionIsClampedAndOutOfRangeSegmentsAreDark() {
        assertEquals(96, litOf(4.0, 96), "an overrun is the whole ring");
        assertEquals(0, litOf(-1.0, 96));
        assertFalse(RingWidget.segmentLit(-1, 96, 1.0));
        assertFalse(RingWidget.segmentLit(96, 96, 1.0));
        assertFalse(RingWidget.segmentLit(0, 0, 1.0), "a ring of no segments has nothing to light");
    }

    private static int litOf(double fraction, int segments) {
        int lit = 0;
        for (int i = 0; i < segments; i++) {
            if (RingWidget.segmentLit(i, segments, fraction)) {
                lit++;
            }
        }
        return lit;
    }

    // endregion

    // region configuration

    @Test
    void theThicknessIsClampedToABandThatStillReadsAsARing() {
        RingWidget ring = RingWidget.of(0.5);
        assertEquals(4, ring.thickness());
        ring.setThickness(3);
        assertEquals(3, ring.thickness());
        ring.setThickness(0);
        assertEquals(2, ring.thickness(), "below 2px the band vanishes");
        ring.setThickness(9);
        assertEquals(6, ring.thickness(), "past 6px the hole closes");
    }

    @Test
    void theSweepDefaultsToAFullTurnFromTwelveOClock() {
        RingWidget ring = RingWidget.of(0.5);
        assertEquals(-90, ring.sweepStartDegrees());
        assertEquals(360, ring.sweepExtentDegrees());

        ring.setSweep(0, 180);
        assertEquals(0, ring.sweepStartDegrees());
        assertEquals(180, ring.sweepExtentDegrees());
        ring.setSweep(-90, -5);
        assertEquals(0, ring.sweepExtentDegrees(), "a negative extent draws nothing rather than unwinding");
        ring.setSweep(-90, 400);
        assertEquals(360, ring.sweepExtentDegrees(), "past a full turn is still a full turn");
    }

    @Test
    void theFractionIsClampedAndLive() {
        double[] fraction = {0.25};
        RingWidget ring = RingWidget.of(() -> fraction[0]);
        assertEquals(0.25, ring.fraction());
        fraction[0] = 4.0;
        assertEquals(1.0, ring.fraction());
        assertEquals(1.0, RingWidget.of(4.0).fraction());
        assertEquals(0.0, RingWidget.of(-1.0).fraction());
    }

    // endregion

    // region colours

    @Test
    void theCodeColoursAreAchromaticFallbacks() {
        RingWidget ring = RingWidget.of(0.5);
        assertEquals(0x1FFFFFFF, RingWidget.trackInk(ring.style()), "white 12% by default");
        assertEquals(0xFFFFFFFF, RingWidget.fillInk(ring.style()), "white by default");
    }

    @Test
    void aSemanticClassMapsTheFillThroughTheBarToken() {
        RingWidget ring = RingWidget.of(0.5);
        ring.addStyleClass("ok");
        Theme theme = theme("""
                :root { --bar-ok: #2FA96B }
                ring-widget.ok { --ring-fill: var(--bar-ok) }
                """);
        ring.applyThemeStyle(theme.resolve(ring));
        assertEquals(0xFF2FA96B, RingWidget.fillInk(ring.style()));
        assertEquals(0x1FFFFFFF, RingWidget.trackInk(ring.style()), "the track is untouched");
    }

    @Test
    void anUnknownColourDegradesToTheFallback() {
        RingWidget ring = RingWidget.of(0.5);
        ring.addStyleClass("ok");
        ring.applyThemeStyle(theme("ring-widget.ok { --ring-fill: notacolor; --ring-track: alsobad }").resolve(ring));
        assertEquals(0xFFFFFFFF, RingWidget.fillInk(ring.style()), "an unknown ident is the neutral fill");
        assertEquals(0x1FFFFFFF, RingWidget.trackInk(ring.style()), "and the achromatic track");
    }

    // endregion

    // region selector surface & size

    @Test
    void theRingAnswersToItsDocumentedTag() {
        assertEquals("ring-widget", RingWidget.of(0.5).styleTag());
    }

    @Test
    void theFallbackSizeIsSquareAndTheSheetOwnsIt() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            WidgetGroup<Widget> holder = new WidgetGroup<>();
            holder.useStyle(UIStyle.of(UIStyles.flexColumn(), UIStyles.alignItemsFlexStart()));
            fixture.add(holder);
            RingWidget ring = holder.addWidget(RingWidget.of(0.5));
            fixture.stabilize();
            assertEquals(24, ring.width(), "the code fallback side");
            assertEquals(24, ring.height());
        }

        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            WidgetGroup<Widget> holder = new WidgetGroup<>();
            holder.useStyle(UIStyle.of(UIStyles.flexColumn(), UIStyles.alignItemsFlexStart()));
            fixture.add(holder);
            RingWidget ring = holder.addWidget(RingWidget.of(0.5));
            fixture.stabilize();
            ring.applyThemeStyle(theme("ring-widget { width: 40px; height: 40px }").resolve(ring));
            fixture.stabilize();
            assertEquals(40, ring.width(), "the sheet beats the fallback");
            assertEquals(40, ring.height());
        }
    }

    private static Theme theme(String css) {
        return new Theme(ResourceLocation.fromNamespaceAndPath("test", "ring-widget"), CssParser.parse(css));
    }

    // endregion
}
