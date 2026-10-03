package dev.vfyjxf.cloudlib.ui.widget;

import dev.vfyjxf.cloudlib.api.css.CssParser;
import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.base.CompositeWidget;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.style.Styles;
import dev.vfyjxf.cloudlib.api.ui.style.Theme;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import dev.vfyjxf.cloudlib.api.ui.style.key.StyleValue;
import dev.vfyjxf.cloudlib.api.ui.texture.BorderTexture;
import dev.vfyjxf.cloudlib.api.ui.texture.ColorTexture;
import dev.vfyjxf.cloudlib.api.ui.texture.VisualTexture;
import net.minecraft.resources.ResourceLocation;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * InfoBarWidget: the pure segment/mark geometry, the per-segment style classes
 * and the {@code ::part(track|fill|mark)} surface, the mounted layout including
 * the supplier-driven segment that stays live without a relayout, and the
 * theme-over-code height and textures.
 */
class InfoBarWidgetTest {

    // region geometry

    @Test
    void aSegmentRunsFromTheEndOfThePreviousOne() {
        assertEquals(new Rect(0, 0, 50, 10), InfoBarWidget.segmentBounds(100, 10, 0.0, 0.5));
        assertEquals(new Rect(50, 0, 25, 10), InfoBarWidget.segmentBounds(100, 10, 0.5, 0.25));
        // a stack that overruns the bar is clipped at the right edge
        assertEquals(new Rect(80, 0, 20, 10), InfoBarWidget.segmentBounds(100, 10, 0.8, 0.5));
        assertEquals(new Rect(100, 0, 0, 10), InfoBarWidget.segmentBounds(100, 10, 1.0, 0.5));
    }

    @Test
    void segmentsTileTheBarWithNoSeamAndNoOverlap() {
        List<Double> fractions = List.of(0.3, 0.2, 0.5);
        for (int width = 1; width <= 40; width++) {
            int end = 0;
            for (int i = 0; i < fractions.size(); i++) {
                Rect rect = InfoBarWidget.nthSegmentBounds(width, 4, fractions, i);
                assertEquals(end, rect.x(), "segment " + i + " starts where the last one ended, at width " + width);
                end = rect.right();
            }
            assertEquals(width, end, "the three segments tile the whole bar at width " + width);
        }
    }

    @Test
    void segmentsAccumulateTheirOffsets() {
        List<Double> fractions = List.of(0.5, 0.25, 0.25);
        assertEquals(new Rect(0, 0, 50, 8), InfoBarWidget.nthSegmentBounds(100, 8, fractions, 0));
        assertEquals(new Rect(50, 0, 25, 8), InfoBarWidget.nthSegmentBounds(100, 8, fractions, 1));
        assertEquals(new Rect(75, 0, 25, 8), InfoBarWidget.nthSegmentBounds(100, 8, fractions, 2));
        // out of range reads as an empty slice instead of throwing
        assertEquals(new Rect(100, 0, 0, 8), InfoBarWidget.nthSegmentBounds(100, 8, fractions, 3));
    }

    @Test
    void fractionsOutsideTheUnitRangeClamp() {
        assertEquals(0, InfoBarWidget.pixelAt(100, -1.0));
        assertEquals(100, InfoBarWidget.pixelAt(100, 4.0));
        assertEquals(96, InfoBarWidget.pixelAt(100, 0.96));
        assertEquals(0, InfoBarWidget.pixelAt(-10, 0.5), "a collapsed bar has no offsets");
        assertEquals(0.0, new InfoBarWidget.Segment(() -> -1.0, null).value());
        assertEquals(1.0, new InfoBarWidget.Segment(() -> 4.0, null).value());
    }

    @Test
    void aMarkIsAVerticalSlotCentredOnItsPosition() {
        assertEquals(new Rect(25, 0, 1, 10), InfoBarWidget.markBounds(100, 10, 0.25, 1));
        assertEquals(new Rect(24, 0, 2, 10), InfoBarWidget.markBounds(100, 10, 0.25, 2));
        // the ends stay inside the bar
        assertEquals(new Rect(0, 0, 1, 10), InfoBarWidget.markBounds(100, 10, 0.0, 1));
        assertEquals(new Rect(99, 0, 1, 10), InfoBarWidget.markBounds(100, 10, 1.0, 1));
        assertEquals(new Rect(0, 0, 0, 10), InfoBarWidget.markBounds(0, 10, 0.5, 1));
    }

    @Test
    void theContentBandIsTheBarInsideItsFrame() {
        assertEquals(new Rect(1, 1, 98, 8), InfoBarWidget.contentBounds(100, 10, 1));
        assertEquals(new Rect(2, 2, 96, 4), InfoBarWidget.contentBounds(100, 8, 2));
        assertEquals(new Rect(0, 0, 100, 10), InfoBarWidget.contentBounds(100, 10, 0), "no frame, no inset");
        // a bar too small to hold its own frame keeps a channel rather than a negative box
        assertEquals(new Rect(1, 1, 1, 0), InfoBarWidget.contentBounds(3, 2, 1));
        assertEquals(new Rect(0, 0, 1, 1), InfoBarWidget.contentBounds(1, 1, 1));
    }

    @Test
    void aSegmentIsLaidOutInsideTheBandAtItsFractionOfTheBand() {
        Rect content = InfoBarWidget.contentBounds(100, 10, 1);
        assertEquals(new Rect(1, 1, 49, 8), InfoBarWidget.segmentBounds(content, 0.0, 0.5, 0), "half of the 98px band");
        assertEquals(new Rect(50, 1, 24, 8), InfoBarWidget.segmentBounds(content, 0.5, 0.25, 0));
        // a full segment stops at the band's trailing edge, never at the bar's
        assertEquals(new Rect(1, 1, 98, 8), InfoBarWidget.segmentBounds(content, 0.0, 1.0, 0));
    }

    @Test
    void aSegmentsLeadGapIsTrimmedOffItsLeadingEdgeAlone() {
        Rect content = InfoBarWidget.contentBounds(100, 10, 1);
        // [49, 73) with the hairline in front of it: the segment keeps its trailing edge, so the stack
        // still ends exactly where the band does
        assertEquals(new Rect(51, 1, 23, 8), InfoBarWidget.segmentBounds(content, 0.5, 0.25, 1));
        // a segment narrower than its own hairline collapses instead of inverting
        assertEquals(new Rect(1, 1, 0, 8), InfoBarWidget.segmentBounds(content, 0.0, 0.01, 1));
    }

    @Test
    void theStackKeepsTilingTheBandWithTheHairlineTakenOut() {
        List<Double> fractions = List.of(0.3, 0.2, 0.5);
        for (int width = 4; width <= 64; width += 3) {
            Rect content = InfoBarWidget.contentBounds(width, 7, 1);
            int end = content.x();
            for (int i = 0; i < fractions.size(); i++) {
                Rect rect = InfoBarWidget.nthSegmentBounds(content, fractions, i, 1);
                String where = "segment " + i + " at width " + width;
                assertEquals(content.height(), rect.height(), where);
                assertTrue(rect.x() >= end, where + " overlaps the one before it");
                assertTrue(rect.x() - end <= 1, where + " leaves more than the hairline between them");
                if (rect.width() > 0 && i > 0) {
                    assertEquals(end + 1, rect.x(), where + " has room, so it takes its whole hairline");
                }
                assertTrue(rect.right() <= content.right(), where + " leaves the band");
                end = rect.right();
            }
            assertEquals(content.right(), end, "the three segments tile the band at width " + width);
        }
    }

    @Test
    void aMarkSitsInsideTheBandToo() {
        Rect content = InfoBarWidget.contentBounds(100, 10, 1);
        // the same quarter of the *band*, not of the bar: 24 px along a 98 px channel
        assertEquals(new Rect(25, 1, 1, 8), InfoBarWidget.markBounds(content, 0.25, 1));
        assertEquals(new Rect(1, 1, 1, 8), InfoBarWidget.markBounds(content, 0.0, 1), "the ends stay inside");
        assertEquals(new Rect(98, 1, 1, 8), InfoBarWidget.markBounds(content, 1.0, 1));
        assertEquals(
            new Rect(1, 1, 0, 0),
            InfoBarWidget.markBounds(InfoBarWidget.contentBounds(2, 2, 1), 0.5, 1),
            "a collapsed band has no slot to draw in"
        );
    }

    @Test
    void aVerticalSegmentStacksFromTheBottomUp() {
        var vertical = InfoBarWidget.Orientation.vertical;
        var start = InfoBarWidget.FillSide.start;
        var end = InfoBarWidget.FillSide.end;
        Rect content = InfoBarWidget.contentBounds(10, 100, 0);
        assertEquals(new Rect(0, 50, 10, 50), InfoBarWidget.segmentBounds(content, 0.0, 0.5, 0, 0, vertical, start));
        assertEquals(new Rect(0, 25, 10, 25), InfoBarWidget.segmentBounds(content, 0.5, 0.25, 0, 0, vertical, start));
        // a full vertical segment reaches the band's top edge
        assertEquals(new Rect(0, 0, 10, 100), InfoBarWidget.segmentBounds(content, 0.0, 1.0, 0, 0, vertical, start));
        // an end-side stack grows down from the top instead
        assertEquals(new Rect(0, 0, 10, 50), InfoBarWidget.segmentBounds(content, 0.0, 0.5, 0, 0, vertical, end));
        assertEquals(new Rect(0, 50, 10, 25), InfoBarWidget.segmentBounds(content, 0.5, 0.25, 0, 0, vertical, end));
    }

    @Test
    void verticalSegmentsTileTheBandWithNoSeam() {
        var vertical = InfoBarWidget.Orientation.vertical;
        var start = InfoBarWidget.FillSide.start;
        List<Double> fractions = List.of(0.3, 0.2, 0.5);
        for (int height = 4; height <= 64; height += 3) {
            Rect content = InfoBarWidget.contentBounds(8, height, 1);
            int edge = content.bottom();
            for (int i = 0; i < fractions.size(); i++) {
                Rect rect = InfoBarWidget.nthSegmentBounds(content, fractions, i, 1, 0, vertical, start);
                String where = "segment " + i + " at height " + height;
                assertEquals(content.width(), rect.width(), where);
                assertTrue(rect.bottom() <= edge, where + " overlaps the one below it");
                assertTrue(edge - rect.bottom() <= 1, where + " leaves more than the hairline between them");
                assertTrue(rect.y() >= content.y(), where + " leaves the band");
                edge = rect.y();
            }
            assertEquals(content.y(), edge, "the three segments tile the band at height " + height);
        }
    }

    @Test
    void fillSideEndMirrorsTheStack() {
        var horizontal = InfoBarWidget.Orientation.horizontal;
        var end = InfoBarWidget.FillSide.end;
        Rect content = InfoBarWidget.contentBounds(100, 10, 0);
        assertEquals(new Rect(50, 0, 50, 10), InfoBarWidget.segmentBounds(content, 0.0, 0.5, 0, 0, horizontal, end));
        assertEquals(new Rect(25, 0, 25, 10), InfoBarWidget.segmentBounds(content, 0.5, 0.25, 0, 0, horizontal, end));
        // a full fill still spans the band, whichever end it grows from
        assertEquals(new Rect(0, 0, 100, 10), InfoBarWidget.segmentBounds(content, 0.0, 1.0, 0, 0, horizontal, end));
        // the inter-segment hairline now comes off the origin (right) edge
        assertEquals(new Rect(25, 0, 24, 10), InfoBarWidget.segmentBounds(content, 0.5, 0.25, 1, 0, horizontal, end));
    }

    @Test
    void aMarkFollowsTheAxisAndSide() {
        var horizontal = InfoBarWidget.Orientation.horizontal;
        var vertical = InfoBarWidget.Orientation.vertical;
        var start = InfoBarWidget.FillSide.start;
        var end = InfoBarWidget.FillSide.end;
        Rect wide = InfoBarWidget.contentBounds(100, 10, 1);
        assertEquals(new Rect(25, 1, 1, 8), InfoBarWidget.markBounds(wide, 0.25, 1, horizontal, start));
        assertEquals(new Rect(74, 1, 1, 8), InfoBarWidget.markBounds(wide, 0.25, 1, horizontal, end));
        Rect tall = InfoBarWidget.contentBounds(10, 100, 1);
        assertEquals(new Rect(1, 74, 8, 1), InfoBarWidget.markBounds(tall, 0.25, 1, vertical, start));
        assertEquals(new Rect(1, 25, 8, 1), InfoBarWidget.markBounds(tall, 0.25, 1, vertical, end));
        // the ends stay inside the band on the vertical axis too
        assertEquals(new Rect(1, 1, 8, 1), InfoBarWidget.markBounds(tall, 1.0, 1, vertical, start));
        assertEquals(new Rect(1, 98, 8, 1), InfoBarWidget.markBounds(tall, 0.0, 1, vertical, start));
        assertEquals(
            new Rect(0, 0, 0, 0),
            InfoBarWidget.markBounds(InfoBarWidget.contentBounds(0, 0, 0), 0.5, 1, vertical, start)
        );
    }

    @Test
    void theLeadGapTrimsTheAdvancingEdgeAlone() {
        var horizontal = InfoBarWidget.Orientation.horizontal;
        var start = InfoBarWidget.FillSide.start;
        Rect content = InfoBarWidget.contentBounds(100, 10, 1);
        // half of the 98px band, minus 3px of daylight off its far edge
        assertEquals(new Rect(1, 1, 46, 8), InfoBarWidget.segmentBounds(content, 0.0, 0.5, 0, 3, horizontal, start));
        // a fill the gap would empty keeps exactly one pixel
        assertEquals(new Rect(1, 1, 1, 8), InfoBarWidget.segmentBounds(content, 0.0, 0.02, 0, 3, horizontal, start));
        // an empty fill stays empty, and a negative gap is no gap
        assertEquals(new Rect(1, 1, 0, 8), InfoBarWidget.segmentBounds(content, 0.0, 0.0, 0, 3, horizontal, start));
        assertEquals(new Rect(1, 1, 49, 8), InfoBarWidget.segmentBounds(content, 0.0, 0.5, 0, -3, horizontal, start));
        // the near hairline still comes off the origin edge before the daylight
        assertEquals(new Rect(51, 1, 20, 8), InfoBarWidget.segmentBounds(content, 0.5, 0.25, 1, 3, horizontal, start));
    }

    @Test
    void aMinFillOfZeroLeavesTheBaselineAlone() {
        var horizontal = InfoBarWidget.Orientation.horizontal;
        var start = InfoBarWidget.FillSide.start;
        Rect content = InfoBarWidget.contentBounds(100, 10, 1);
        // a 0.4% fill of a 98px band is nought px — and with no floor declared it stays nought
        assertEquals(
            new Rect(1, 1, 0, 8),
            InfoBarWidget.segmentBounds(content, 0.0, 0.004, 0, 0, 0, horizontal, start)
        );
        // the 7-arg form is exactly the 8-arg form with the floor switched off
        assertEquals(
            InfoBarWidget.segmentBounds(content, 0.0, 0.5, 0, 3, 0, horizontal, start),
            InfoBarWidget.segmentBounds(content, 0.0, 0.5, 0, 3, horizontal, start),
            "the overload without a min-fill keeps the old geometry"
        );
        assertEquals(
            InfoBarWidget.nthSegmentBounds(content, List.of(0.3, 0.2), 1, 1, 0, 0, horizontal, start),
            InfoBarWidget.nthSegmentBounds(content, List.of(0.3, 0.2), 1, 1, 0, horizontal, start),
            "and so does the stacked overload"
        );
    }

    @Test
    void aMinFillLiftsATinyFillOffZero() {
        var horizontal = InfoBarWidget.Orientation.horizontal;
        var start = InfoBarWidget.FillSide.start;
        Rect content = InfoBarWidget.contentBounds(100, 10, 1);
        // 8% of a 98px band is 7px already, so only a genuinely sub-pixel reading moves
        assertEquals(
            new Rect(1, 1, 2, 8),
            InfoBarWidget.segmentBounds(content, 0.0, 0.004, 0, 0, 2, horizontal, start)
        );
        assertEquals(
            new Rect(1, 1, 3, 8),
            InfoBarWidget.segmentBounds(content, 0.0, 0.004, 0, 0, 3, horizontal, start)
        );
        // a reading that already has room keeps it
        assertEquals(new Rect(1, 1, 7, 8), InfoBarWidget.segmentBounds(content, 0.0, 0.08, 0, 0, 3, horizontal, start));
        // a floor past the knob's clamp is capped, never unbounded
        assertEquals(
            new Rect(1, 1, 3, 8),
            InfoBarWidget.segmentBounds(content, 0.0, 0.004, 0, 0, 99, horizontal, start)
        );
    }

    @Test
    void aMinFillRestoresWhatTheLeadGapTrimmed() {
        var horizontal = InfoBarWidget.Orientation.horizontal;
        var start = InfoBarWidget.FillSide.start;
        Rect content = InfoBarWidget.contentBounds(100, 10, 1);
        // 5% of the band is 4px; the 3px daylight trims it to the 1px floor the gap itself keeps
        assertEquals(new Rect(1, 1, 1, 8), InfoBarWidget.segmentBounds(content, 0.0, 0.05, 0, 3, 0, horizontal, start));
        // the min-fill is applied *after* the daylight, so it hands the px straight back
        assertEquals(new Rect(1, 1, 2, 8), InfoBarWidget.segmentBounds(content, 0.0, 0.05, 0, 3, 2, horizontal, start));
        // a fill the daylight never touched is untouched by the floor either
        assertEquals(new Rect(1, 1, 46, 8), InfoBarWidget.segmentBounds(content, 0.0, 0.5, 0, 3, 2, horizontal, start));
    }

    @Test
    void aZeroFractionStaysEmptyUnderAMinFill() {
        var horizontal = InfoBarWidget.Orientation.horizontal;
        var start = InfoBarWidget.FillSide.start;
        Rect content = InfoBarWidget.contentBounds(100, 10, 1);
        // the floor is for a fill that exists; a declared zero is no fill at all
        assertEquals(new Rect(1, 1, 0, 8), InfoBarWidget.segmentBounds(content, 0.0, 0.0, 0, 0, 3, horizontal, start));
        assertEquals(new Rect(1, 1, 0, 8), InfoBarWidget.segmentBounds(content, 0.0, -0.5, 0, 0, 3, horizontal, start));
        // and it never resurrects a segment the stack left outside the band
        assertEquals(
            new Rect(1 + 98, 1, 0, 8),
            InfoBarWidget.segmentBounds(content, 1.0, 0.0, 0, 0, 3, horizontal, start)
        );
        // a stack's zero segment stays empty while its neighbours are floored
        List<Double> fractions = List.of(0.5, 0.0, 0.005);
        assertEquals(
            new Rect(1, 1, 49, 8),
            InfoBarWidget.nthSegmentBounds(content, fractions, 0, 0, 0, 2, horizontal, start),
            "a segment with room already keeps its own extent"
        );
        assertEquals(
            new Rect(50, 1, 0, 8),
            InfoBarWidget.nthSegmentBounds(content, fractions, 1, 0, 0, 2, horizontal, start),
            "an exactly-zero fraction paints nothing, floor or no floor"
        );
        assertEquals(
            new Rect(50, 1, 2, 8),
            InfoBarWidget.nthSegmentBounds(content, fractions, 2, 0, 0, 2, horizontal, start),
            "while the tiny one beside it is floored to legibility"
        );
    }

    @Test
    void aMinFillNeverOverrunsTheBandEdge() {
        var horizontal = InfoBarWidget.Orientation.horizontal;
        var start = InfoBarWidget.FillSide.start;
        Rect content = InfoBarWidget.contentBounds(100, 10, 1);
        // the segment starts 1px from the band's far edge: the floor asks 3, the band gives 1
        assertEquals(
            new Rect(98, 1, 1, 8),
            InfoBarWidget.segmentBounds(content, 0.99, 0.5, 0, 0, 3, horizontal, start)
        );
        // 2px of room, the floor still capped by the edge
        assertEquals(
            new Rect(97, 1, 2, 8),
            InfoBarWidget.segmentBounds(content, 0.98, 0.5, 0, 0, 3, horizontal, start)
        );
        // never wider than the band, however large the floor
        for (int floor = 0; floor <= 8; floor++) {
            Rect rect = InfoBarWidget.segmentBounds(content, 0.9, 0.5, 0, 0, floor, horizontal, start);
            assertTrue(rect.right() <= content.right(), "a floor of " + floor + " px leaves the band");
        }
    }

    @Test
    void aMinFillFollowsTheAxisAndSide() {
        var horizontal = InfoBarWidget.Orientation.horizontal;
        var vertical = InfoBarWidget.Orientation.vertical;
        var start = InfoBarWidget.FillSide.start;
        var end = InfoBarWidget.FillSide.end;
        // the floor grows along the fill's own advance axis, from whichever end it starts
        assertEquals(
            new Rect(0, 0, 2, 10),
            InfoBarWidget.segmentBounds(InfoBarWidget.contentBounds(100, 10, 0), 0.0, 0.004, 0, 0, 2, horizontal, start)
        );
        assertEquals(
            new Rect(98, 0, 2, 10),
            InfoBarWidget.segmentBounds(InfoBarWidget.contentBounds(100, 10, 0), 0.0, 0.004, 0, 0, 2, horizontal, end)
        );
        assertEquals(
            new Rect(0, 98, 10, 2),
            InfoBarWidget.segmentBounds(InfoBarWidget.contentBounds(10, 100, 0), 0.0, 0.004, 0, 0, 2, vertical, start),
            "a start-side vertical fill grows up from the bottom"
        );
        assertEquals(
            new Rect(0, 0, 10, 2),
            InfoBarWidget.segmentBounds(InfoBarWidget.contentBounds(10, 100, 0), 0.0, 0.004, 0, 0, 2, vertical, end),
            "and an end-side one grows down from the top"
        );
    }

    @Test
    void ladderTicksHangInsideTheirStrip() {
        // below: the bar keeps its height, the ruler takes the widget's last five px
        assertEquals(new Rect(25, 7, 1, 5), InfoBarWidget.tickBounds(100, 12, 0.25, true, true));
        assertEquals(new Rect(25, 8, 1, 3), InfoBarWidget.tickBounds(100, 12, 0.25, false, true));
        // above: the strip moves to the top edge
        assertEquals(new Rect(25, 0, 1, 5), InfoBarWidget.tickBounds(100, 12, 0.25, true, false));
        assertEquals(new Rect(25, 1, 1, 3), InfoBarWidget.tickBounds(100, 12, 0.25, false, false));
        // the ends clamp inside the bar, and a widget shorter than the ladder has no strip
        assertEquals(new Rect(99, 7, 1, 5), InfoBarWidget.tickBounds(100, 12, 1.0, true, true));
        assertEquals(new Rect(0, 7, 1, 5), InfoBarWidget.tickBounds(100, 12, -1.0, true, true));
        assertEquals(new Rect(0, 0, 0, 0), InfoBarWidget.tickBounds(100, 4, 0.5, true, true));
        assertEquals(new Rect(0, 0, 0, 0), InfoBarWidget.tickBounds(0, 12, 0.5, true, true));
        assertTrue(InfoBarWidget.tickLength(true) > InfoBarWidget.tickLength(false), "a major tick is longer");
    }

    @Test
    void aTickTakesAnExplicitLengthAndStaysInsideTheStrip() {
        // the html tickrail: a 2px minor and a 3px major, both hung from the bar edge
        assertEquals(new Rect(25, 8, 1, 2), InfoBarWidget.tickBounds(100, 12, 0.25, false, true, 2));
        assertEquals(new Rect(25, 7, 1, 3), InfoBarWidget.tickBounds(100, 12, 0.25, true, true, 3));
        // above: the strip's outer edge is the widget top, so a minor starts one row in
        assertEquals(new Rect(25, 1, 1, 2), InfoBarWidget.tickBounds(100, 12, 0.25, false, false, 2));
        assertEquals(new Rect(25, 0, 1, 3), InfoBarWidget.tickBounds(100, 12, 0.25, true, false, 3));
        // a length longer than the strip is reduced to what the strip holds
        assertEquals(new Rect(25, 7, 1, 5), InfoBarWidget.tickBounds(100, 12, 0.25, true, true, 99));
        assertEquals(new Rect(25, 8, 1, 4), InfoBarWidget.tickBounds(100, 12, 0.25, false, true, 99), "1px inset");
        // a non-positive length is floored at one pixel, never a collapsed tick
        assertEquals(new Rect(25, 7, 1, 1), InfoBarWidget.tickBounds(100, 12, 0.25, true, true, 0));
        assertEquals(new Rect(25, 8, 1, 1), InfoBarWidget.tickBounds(100, 12, 0.25, false, true, -3));
        // the strip-less widget still has no tick, explicit length or not
        assertEquals(new Rect(0, 0, 0, 0), InfoBarWidget.tickBounds(100, 4, 0.5, true, true, 3));
        assertEquals(new Rect(0, 0, 0, 0), InfoBarWidget.tickBounds(0, 12, 0.5, true, true, 3));
        // the 5-arg form is exactly the defaults, so the baseline geometry is unchanged
        for (int width = 1; width <= 30; width += 7) {
            for (boolean major : new boolean[]{true, false}) {
                for (boolean below : new boolean[]{true, false}) {
                    assertEquals(
                        InfoBarWidget.tickBounds(width, 12, 0.5, major, below),
                        InfoBarWidget.tickBounds(width, 12, 0.5, major, below, InfoBarWidget.tickLength(major))
                    );
                }
            }
        }
    }

    @Test
    void theBaselineRailIsTheStripsOuterRow() {
        // below: the outer boundary is the widget's last row, far from the bar
        assertEquals(new Rect(0, 11, 100, 1), InfoBarWidget.tickBaselineBounds(100, 12, true));
        // above: the strip is at the top, so its outer row is the widget's first
        assertEquals(new Rect(0, 0, 100, 1), InfoBarWidget.tickBaselineBounds(100, 12, false));
        // a 1px-wide widget still gets the full-width rail it can hold
        assertEquals(new Rect(0, 11, 1, 1), InfoBarWidget.tickBaselineBounds(1, 12, true));
        assertEquals(new Rect(0, 0, 1, 1), InfoBarWidget.tickBaselineBounds(1, 12, false));
        // a widget too short for the strip, or with no width, has no ruler to rail
        assertEquals(new Rect(0, 0, 0, 0), InfoBarWidget.tickBaselineBounds(100, 4, true));
        assertEquals(new Rect(0, 0, 0, 0), InfoBarWidget.tickBaselineBounds(0, 12, true));
        // the rail sits at the strip's outer row whatever the tick lengths are
        for (int height = InfoBarWidget.tickLadderHeight; height <= 20; height++) {
            Rect below = InfoBarWidget.tickBaselineBounds(50, height, true);
            assertEquals(height - 1, below.y(), "the rail is the bottom row for below");
            assertEquals(1, below.height());
            assertEquals(0, InfoBarWidget.tickBaselineBounds(50, height, false).y(), "and the top row for above");
        }
    }

    @Test
    void anInsideTickRisesFromTheBandsFloorEdge() {
        Rect band = new Rect(2, 3, 100, 8);
        assertEquals(new Rect(27, 9, 1, 2), InfoBarWidget.insideTickBounds(band, 0.25, 2), "a 2px foot off the floor");
        assertEquals(new Rect(2, 7, 1, 4), InfoBarWidget.insideTickBounds(band, 0.0, 4), "a 4px major, same floor");
        // a full-band graduation shares the band's own rows, and the ends stay inside it
        assertEquals(new Rect(101, 4, 1, 7), InfoBarWidget.insideTickBounds(band, 1.0, 7));
        assertEquals(new Rect(2, 4, 1, 7), InfoBarWidget.insideTickBounds(band, -1.0, 7));
    }

    @Test
    void anInsideTickNeverOutgrowsTheBand() {
        Rect band = new Rect(0, 0, 40, 6);
        // a length past the band's own cross extent is reduced to the band
        assertEquals(new Rect(20, 0, 1, 6), InfoBarWidget.insideTickBounds(band, 0.5, 99));
        // a 1px band keeps its single pixel
        assertEquals(new Rect(0, 0, 1, 1), InfoBarWidget.insideTickBounds(new Rect(0, 0, 9, 1), 0.0, 5));
        // degenerate inputs collapse instead of overflowing
        assertEquals(new Rect(0, 0, 0, 0), InfoBarWidget.insideTickBounds(band, 0.5, 0));
        assertEquals(new Rect(0, 0, 0, 0), InfoBarWidget.insideTickBounds(band, 0.5, -3));
        assertEquals(new Rect(0, 0, 0, 0), InfoBarWidget.insideTickBounds(new Rect(0, 0, 0, 6), 0.5, 2));
        assertEquals(new Rect(0, 0, 0, 0), InfoBarWidget.insideTickBounds(new Rect(0, 0, 40, 0), 0.5, 2));
        for (int width = 0; width <= 30; width += 5) {
            for (int height = 0; height <= 12; height += 3) {
                for (int length = -1; length <= 12; length++) {
                    Rect bandX = new Rect(1, 2, width, height);
                    Rect tick = InfoBarWidget.insideTickBounds(bandX, 0.5, length);
                    if (width == 0 || height == 0 || length <= 0) {
                        assertEquals(new Rect(0, 0, 0, 0), tick, "a collapsed input has no graduation");
                        continue;
                    }
                    assertTrue(tick.x() >= 1 && tick.y() >= 2, "a graduation leaves its band");
                    assertTrue(
                        tick.right() <= 1 + width && tick.bottom() <= 2 + height,
                        "a graduation leaves its band"
                    );
                }
            }
        }
    }

    @Test
    void theInsideLengthsDeriveFromTheBandUnlessDeclared() {
        // undeclared: a quarter / a half of the band's cross extent
        assertEquals(2, InfoBarWidget.insideMinorLength(8, null));
        assertEquals(4, InfoBarWidget.insideMajorLength(8, null));
        assertEquals(5, InfoBarWidget.insideMinorLength(20, null));
        assertEquals(10, InfoBarWidget.insideMajorLength(20, null));
        // a band too short for the derived value still gets a 1px graduation
        assertEquals(1, InfoBarWidget.insideMinorLength(0, null));
        assertEquals(1, InfoBarWidget.insideMajorLength(0, null));
        assertEquals(1, InfoBarWidget.insideMinorLength(1, null));
        assertEquals(1, InfoBarWidget.insideMajorLength(1, null));
        assertEquals(1, InfoBarWidget.insideMinorLength(3, null));
        // declared: the sheet's px, kept inside [1, extent / 2]
        assertEquals(2, InfoBarWidget.insideMinorLength(20, 2));
        assertEquals(2, InfoBarWidget.insideMajorLength(20, 2), "a declared major may be shorter than the derived one");
        assertEquals(10, InfoBarWidget.insideMinorLength(20, 10), "half the band is the ceiling");
        assertEquals(10, InfoBarWidget.insideMajorLength(20, 99), "and a longer one is capped there");
        assertEquals(1, InfoBarWidget.insideMinorLength(20, 0), "a non-positive length is floored at 1px");
        assertEquals(1, InfoBarWidget.insideMajorLength(20, -4));
        // a band shorter than the derived major clamps it to what the band holds
        assertEquals(1, InfoBarWidget.insideMajorLength(3, null));
        assertEquals(2, InfoBarWidget.insideMajorLength(5, null));
        for (int extent = 0; extent <= 40; extent++) {
            int minor = InfoBarWidget.insideMinorLength(extent, null);
            int major = InfoBarWidget.insideMajorLength(extent, null);
            assertTrue(minor >= 1 && minor <= Math.max(1, extent / 2), "a derived minor at extent " + extent);
            assertTrue(major >= 1 && major <= Math.max(1, extent / 2), "a derived major at extent " + extent);
            assertTrue(major >= minor, "the major is never shorter than the minor, at extent " + extent);
        }
    }

    @Test
    void theWallIsAFloorRowThatTheBandGivesUpOnePixelFor() {
        Rect framed = new Rect(1, 1, 98, 8);
        assertEquals(new Rect(1, 8, 98, 1), InfoBarWidget.tickWallBounds(framed), "the channel's floor row");
        assertEquals(new Rect(5, 3, 4, 1), InfoBarWidget.tickWallBounds(new Rect(5, 3, 4, 1)));
        assertEquals(new Rect(0, 0, 0, 0), InfoBarWidget.tickWallBounds(new Rect(0, 0, 0, 8)));
        assertEquals(new Rect(0, 0, 0, 0), InfoBarWidget.tickWallBounds(new Rect(0, 0, 8, 0)));

        // the wall takes a pixel only while an ink is declared and the band can spare it
        assertEquals(1, InfoBarWidget.wallInset(8, 0xFF556677));
        assertEquals(1, InfoBarWidget.wallInset(2, 0x01556677), "any non-zero alpha counts");
        assertEquals(0, InfoBarWidget.wallInset(8, 0x00000000), "the transparent default is no wall");
        assertEquals(0, InfoBarWidget.wallInset(8, 0x00FFFFFF), "so is a declared transparent ink");
        assertEquals(0, InfoBarWidget.wallInset(1, 0xFF556677), "a 1px band keeps its pixel");
        assertEquals(0, InfoBarWidget.wallInset(0, 0xFF556677));

        assertEquals(new Rect(1, 1, 98, 7), InfoBarWidget.floorInsetBounds(framed, 1));
        assertEquals(framed, InfoBarWidget.floorInsetBounds(framed, 0), "no inset leaves the band alone");
        assertEquals(framed, InfoBarWidget.floorInsetBounds(framed, -2));
        assertEquals(new Rect(0, 0, 5, 0), InfoBarWidget.floorInsetBounds(new Rect(0, 0, 5, 1), 1));
    }

    @Test
    void meniscusLinesMarkTheAdvancingEdge() {
        var horizontal = InfoBarWidget.Orientation.horizontal;
        var vertical = InfoBarWidget.Orientation.vertical;
        assertEquals(
            List.of(new Rect(9, 0, 1, 8), new Rect(8, 0, 1, 8)),
            InfoBarWidget.meniscusLines(10, 8, horizontal, InfoBarWidget.FillSide.start)
        );
        assertEquals(
            List.of(new Rect(0, 0, 1, 8), new Rect(1, 0, 1, 8)),
            InfoBarWidget.meniscusLines(10, 8, horizontal, InfoBarWidget.FillSide.end)
        );
        assertEquals(
            List.of(new Rect(0, 0, 10, 1), new Rect(0, 1, 10, 1)),
            InfoBarWidget.meniscusLines(10, 8, vertical, InfoBarWidget.FillSide.start)
        );
        assertEquals(
            List.of(new Rect(0, 7, 10, 1), new Rect(0, 6, 10, 1)),
            InfoBarWidget.meniscusLines(10, 8, vertical, InfoBarWidget.FillSide.end)
        );
        // a one-px fill keeps only the surface line, and a collapsed one keeps nothing
        assertEquals(
            List.of(new Rect(0, 0, 1, 8)),
            InfoBarWidget.meniscusLines(1, 8, horizontal, InfoBarWidget.FillSide.start)
        );
        assertEquals(List.of(), InfoBarWidget.meniscusLines(0, 8, horizontal, InfoBarWidget.FillSide.start));
    }

    @Test
    void unknownIdentsDegradeToTheBaseline() {
        assertSame(InfoBarWidget.Orientation.horizontal, InfoBarWidget.Orientation.of("sideways"));
        assertSame(InfoBarWidget.Orientation.vertical, InfoBarWidget.Orientation.of("VERTICAL"));
        assertSame(InfoBarWidget.FillSide.start, InfoBarWidget.FillSide.of("middle"));
        assertSame(InfoBarWidget.FillSide.end, InfoBarWidget.FillSide.of("End"));
        assertSame(InfoBarWidget.TickLadder.none, InfoBarWidget.TickLadder.of("diagonal"));
        assertSame(InfoBarWidget.TickLadder.below, InfoBarWidget.TickLadder.of("below"));
        assertSame(InfoBarWidget.TickLadder.inside, InfoBarWidget.TickLadder.of("inside"));
        assertSame(
            InfoBarWidget.TickLadder.inside,
            InfoBarWidget.TickLadder.of("INSIDE"),
            "idents are case-insensitive"
        );
        assertSame(InfoBarWidget.FillRule.none, InfoBarWidget.FillRule.of("wavy"));
        assertSame(InfoBarWidget.FillRule.meniscus, InfoBarWidget.FillRule.of("meniscus"));
    }

    // endregion

    // region segments & marks

    @Test
    void aSingleSegmentBarIsTheCommonCase() {
        InfoBarWidget bar = InfoBarWidget.of(0.25);
        assertEquals(0.25, bar.fraction());
        assertEquals(1, parts(bar, "fill").size(), "one segment beside the trough");
        assertNull(bar.segments().getFirst().styleClass(), "a lone segment needs no semantic class");
    }

    @Test
    void aSupplierSegmentKeepsTheLiveFraction() {
        double[] fraction = {0.1};
        InfoBarWidget bar = InfoBarWidget.of(() -> fraction[0]);
        assertEquals(0.1, bar.fraction());
        fraction[0] = 0.75;
        assertEquals(0.75, bar.fraction(), "re-read per access, never cached");
    }

    @Test
    void segmentsCarryTheirSemanticClassAsARealChildClass() {
        InfoBarWidget bar = InfoBarWidget.segmented(
            InfoBarWidget.Segment.of(0.6, InfoBarWidget.styleOk),
            InfoBarWidget.Segment.of(0.2, InfoBarWidget.styleDanger)
        );
        List<Widget> fills = parts(bar, "fill");
        assertEquals(2, fills.size());
        assertTrue(fills.get(0).styleClasses().contains("ok"));
        assertTrue(fills.get(1).styleClasses().contains("danger"));
        assertEquals("info-bar", fills.get(0).styleTag(), "a fill answers to the bar's tag");
        assertFalse(fills.get(0).interactive(), "parts never take the pointer away from the bar");
    }

    @Test
    void replacingASegmentsClassSwapsItOnTheSamePart() {
        InfoBarWidget bar = InfoBarWidget.segmented(InfoBarWidget.Segment.of(0.5, InfoBarWidget.styleOk));
        Widget fill = parts(bar, "fill").getFirst();
        bar.setSegments(List.of(InfoBarWidget.Segment.of(0.5, InfoBarWidget.styleWarn)));
        assertTrue(bar.children().contains(fill), "the part is reused, not rebuilt");
        assertTrue(fill.styleClasses().contains("warn"));
        assertFalse(fill.styleClasses().contains("ok"), "the old class is gone");
    }

    @Test
    void segmentsAndMarksAreChildrenInDeclarationOrder() {
        InfoBarWidget bar = InfoBarWidget.segmented(
            InfoBarWidget.Segment.of(0.5, InfoBarWidget.styleOk),
            InfoBarWidget.Segment.of(0.5, InfoBarWidget.styleInfo)
        );
        bar.mark(0.25);
        bar.mark(0.75);
        assertEquals(List.of("track", "frame", "fill", "fill", "mark", "mark"), partNames(bar));
        assertEquals(List.of(0.25, 0.75), bar.marks());

        bar.clearMarks();
        assertEquals(List.of("track", "frame", "fill", "fill"), partNames(bar));
        assertEquals(List.of(), bar.marks());
    }

    @Test
    void paintOrderIsByZIndexSoALateSegmentStillPaintsUnderTheMarkers() {
        InfoBarWidget bar = InfoBarWidget.of(0.5);
        bar.mark(0.5);
        bar.addSegment(0.25, InfoBarWidget.styleInfo);

        assertEquals(2, parts(bar, "fill").size());
        assertTrue(part(bar, "track").zIndex() < part(bar, "fill").zIndex(), "the trough paints first");
        assertTrue(
            part(bar, "fill").zIndex() < part(bar, "mark").zIndex(),
            "the marker paints over every segment, however late it was declared"
        );
        assertTrue(
            part(bar, "mark").zIndex() < part(bar, "frame").zIndex(),
            "and the frame paints over everything, so no fill can cover its own outline"
        );
    }

    @Test
    void theFrameMetricsAreTheBarsOwnNumbers() {
        InfoBarWidget bar = InfoBarWidget.of(0.5);
        assertEquals(1, bar.frameThickness(), "one pixel of ring by default");
        assertEquals(1, bar.segmentGap(), "and one pixel between two readings");

        bar.setFrameThickness(2);
        assertEquals(2, bar.frameThickness());
        bar.setFrameThickness(9);
        assertEquals(3, bar.frameThickness(), "past 3px the frame eats the channel it outlines");
        bar.setFrameThickness(0);
        assertEquals(0, bar.frameThickness(), "0 turns the ring off");
        assertNull(textureOf(part(bar, "frame")), "…and takes the code ring away with it");

        bar.setSegmentGap(2);
        assertEquals(2, bar.segmentGap());
        bar.setSegmentGap(-4);
        assertEquals(0, bar.segmentGap(), "0 tiles the stack edge to edge");
        bar.setSegmentGap(9);
        assertEquals(3, bar.segmentGap());
    }

    @Test
    void theFrameIsTheFallbackRingUnderAnySheet() {
        InfoBarWidget bar = InfoBarWidget.of(0.5);
        VisualTexture ring = new ColorTexture(0xFF123456);
        assertTrue(
            bar.frameTexture() instanceof BorderTexture,
            "the code fallback is a real 1px ring, so even an unstyled bar is framed"
        );

        bar.setFrameTexture(ring);
        assertSame(ring, textureOf(part(bar, "frame")));
    }

    @Test
    void theMarkSlotWidthStaysBatchable() {
        InfoBarWidget bar = InfoBarWidget.of(1.0);
        assertEquals(1, bar.markThickness());
        bar.setMarkThickness(2);
        assertEquals(2, bar.markThickness());
        bar.setMarkThickness(9);
        assertEquals(2, bar.markThickness(), "never wider than the 2px slot a bar can afford");
        bar.setMarkThickness(0);
        assertEquals(1, bar.markThickness());
    }

    // endregion

    // region parts & theme

    @Test
    void theBarCarriesTrackFillAndMarkParts() {
        InfoBarWidget bar = InfoBarWidget.of(0.5);
        assertEquals(List.of("track", "frame", "fill"), partNames(bar));
        bar.mark(0.5);
        assertEquals(List.of("track", "frame", "fill", "mark"), partNames(bar));
        for (Widget part : bar.children()) {
            assertEquals("info-bar", part.styleTag(), "a part answers to the bar's tag");
        }
    }

    @Test
    void thePartSelectorsPaintTheParts() {
        InfoBarWidget bar = InfoBarWidget.segmented(InfoBarWidget.Segment.of(0.5, InfoBarWidget.styleOk));
        bar.mark(0.5);
        Theme theme = theme("""
                info-bar::part(track) { background: color(#333333) }
                info-bar::part(frame) { background: border-texture(#111111, 1) }
                info-bar::part(fill)  { background: color(#808080) }
                ::part(mark)          { background: color(#FFFFFF) }
                """);
        assertNotNull(background(theme, part(bar, "track")), "info-bar::part(track)");
        assertNotNull(background(theme, part(bar, "frame")), "info-bar::part(frame)");
        assertNotNull(background(theme, part(bar, "fill")), "the base info-bar::part(fill) form");
        assertNotNull(background(theme, part(bar, "mark")), "the bare ::part(mark) form");
        assertNull(background(theme, bar), "the sheet never paints the host itself");
    }

    @Test
    void aSemanticClassOutranksTheBaseFillRule() {
        InfoBarWidget bar = InfoBarWidget.segmented(
            InfoBarWidget.Segment.of(0.5, InfoBarWidget.styleDanger),
            InfoBarWidget.Segment.of(0.5, InfoBarWidget.styleOk)
        );
        Theme theme = theme("""
                info-bar::part(fill)         { background: color(#808080) }
                info-bar .danger::part(fill) { background: color(#E05252) }
                info-bar .ok::part(fill)     { background: color(#6BCB77) }
                """);
        assertColor(0xFFE05252, background(theme, parts(bar, "fill").get(0)));
        assertColor(0xFF6BCB77, background(theme, parts(bar, "fill").get(1)));
    }

    @Test
    void theSegmentSlotIsTheSegmentsOwnClass() {
        InfoBarWidget bar = InfoBarWidget.segmented(
            InfoBarWidget.Segment.of(0.5, InfoBarWidget.styleOk),
            InfoBarWidget.Segment.of(0.5, InfoBarWidget.styleDanger)
        );
        Theme theme = theme("info-bar .ok::part(fill) { background: color(#6BCB77) }");
        assertNotNull(background(theme, parts(bar, "fill").get(0)), ".ok hits the first segment");
        assertNull(background(theme, parts(bar, "fill").get(1)), "and nothing else");
    }

    @Test
    void theCodeTextureIsTheFallbackOfEveryPart() {
        InfoBarWidget bar = InfoBarWidget.segmented(InfoBarWidget.Segment.of(0.5, InfoBarWidget.styleOk));
        bar.mark(0.5);
        ColorTexture track = new ColorTexture(0xFF010203);
        ColorTexture fill = new ColorTexture(0xFF040506);
        ColorTexture mark = new ColorTexture(0xFF070809);
        ColorTexture frame = new ColorTexture(0xFF0A0B0C);
        bar.setTrackTexture(track);
        bar.setFillTexture(fill);
        bar.setMarkTexture(mark);
        bar.setFrameTexture(frame);

        assertSame(track, textureOf(part(bar, "track")), "a bar with no sheet paints its code textures");
        assertSame(fill, textureOf(part(bar, "fill")));
        assertSame(mark, textureOf(part(bar, "mark")));
        assertSame(frame, textureOf(part(bar, "frame")));

        Theme theme = theme("""
                info-bar::part(track)    { background: color(#111111) }
                info-bar .ok::part(fill) { background: color(#222222) }
                info-bar::part(mark)     { background: color(#333333) }
                info-bar::part(frame)    { background: border-texture(#444444, 1) }
                """);
        for (Widget part : bar.children()) {
            part.applyThemeStyle(theme.resolve(part));
        }
        assertEquals(0xFF111111, colorOf(textureOf(part(bar, "track"))), "the sheet beats the code trough");
        assertEquals(0xFF222222, colorOf(textureOf(part(bar, "fill"))), "and the segment's own class beats it");
        assertEquals(0xFF333333, colorOf(textureOf(part(bar, "mark"))));
        assertTrue(textureOf(part(bar, "frame")) instanceof BorderTexture, "and the sheet's ring beats the code ring");
    }

    // endregion

    // region layout

    @Test
    void theSegmentsLandOnTheirFractions() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            InfoBarWidget bar = fixture.add(
                InfoBarWidget.segmented(
                    InfoBarWidget.Segment.of(0.5, InfoBarWidget.styleOk),
                    InfoBarWidget.Segment.of(0.25, InfoBarWidget.styleDanger)
                )
            );
            bar.useStyle(UIStyles.sizeOf(100, 10));
            bar.mark(0.25);
            fixture.stabilize();

            assertEquals(100, bar.width(), "the parts never grow the bar");
            assertEquals(10, bar.height());
            assertEquals(new Rect(0, 0, 100, 10), part(bar, "track").bounds(), "the trough is the whole bar");
            assertEquals(new Rect(0, 0, 100, 10), part(bar, "frame").bounds(), "and the ring is drawn over all of it");
            // the fills and the marker live in the 1px-inset band, with the hairline taken off the second
            // segment's leading edge
            assertEquals(new Rect(1, 1, 49, 8), parts(bar, "fill").get(0).bounds());
            assertEquals(new Rect(51, 1, 23, 8), parts(bar, "fill").get(1).bounds());
            assertEquals(new Rect(25, 1, 1, 8), part(bar, "mark").bounds());
        }
    }

    @Test
    void aSupplierMovesASegmentWithNoRelayout() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            double[] absorbed = {0.1};
            InfoBarWidget bar = fixture.add(
                InfoBarWidget.segmented(
                    InfoBarWidget.Segment.of(0.5, InfoBarWidget.styleOk),
                    InfoBarWidget.Segment.of(() -> absorbed[0], InfoBarWidget.styleInfo)
                )
            );
            bar.useStyle(UIStyles.sizeOf(100, 10));
            fixture.stabilize();
            assertEquals(new Rect(51, 1, 8, 8), parts(bar, "fill").get(1).bounds());

            // the supplier moved with no setter call and no layout input at all:
            // the rects are re-read (the render hook's body) before the canvas
            // translates to the parts
            absorbed[0] = 0.4;
            WidgetPart.syncAll(bar);
            assertEquals(new Rect(51, 1, 38, 8), parts(bar, "fill").get(1).bounds());
        }
    }

    @Test
    void aMarkAddedLaterLandsOnTheCurrentWidth() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.5));
            bar.useStyle(UIStyles.sizeOf(100, 10));
            fixture.stabilize();

            bar.mark(0.75);
            fixture.stabilize();
            assertEquals(new Rect(74, 1, 1, 8), part(bar, "mark").bounds());
        }
    }

    @Test
    void theBarDeclaresItsFallbackHeightBelowTheTheme() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.5));
            bar.useStyle(UIStyles.widthOf(100));
            fixture.stabilize();
            assertEquals(7, bar.height(), "the code fallback — 5px of channel inside a 1px frame");

            // a sheet that owns the height wins over the declared fallback: the
            // parts make this a taffy container, so the height has to arrive
            // through the style, never through a measure function
            bar.applyThemeStyle(theme("info-bar { height: 9px }").resolve(bar));
            fixture.stabilize();
            assertEquals(9, bar.height(), "info-bar { height: … }");
            assertEquals(9, part(bar, "track").height(), "and the parts follow the bar");
        }
    }

    @Test
    void theSheetsRowGapIsRealEstateTheBarKeeps() {
        // `info-bar { margin: var(--bar-row-gap) 0 }` is the air the shipped sheets put between a bar and
        // the text line beside it — it has to move the bar, not just read well in the sheet
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            InfoBarWidget first = fixture.add(InfoBarWidget.of(0.5));
            InfoBarWidget second = fixture.add(InfoBarWidget.of(0.5));
            first.useStyle(UIStyles.widthOf(100));
            second.useStyle(UIStyles.widthOf(100));
            fixture.stabilize();
            int beforeX = second.bounds().x();
            int beforeY = second.bounds().y();

            second.applyThemeStyle(theme("info-bar { margin: 3px 0 }").resolve(second));
            fixture.stabilize();
            assertEquals(beforeY + 3, second.bounds().y(), "the vertical gap is real estate the bar owns");
            assertEquals(beforeX, second.bounds().x(), "…and only vertical: the row's columns keep their places");
        }
    }

    // endregion

    // region axis & ladder knobs

    @Test
    void theOrientKnobReorientsTheMountedParts() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 140)) {
            InfoBarWidget bar = fixture.add(
                InfoBarWidget.segmented(
                    InfoBarWidget.Segment.of(0.5, InfoBarWidget.styleOk),
                    InfoBarWidget.Segment.of(0.25, InfoBarWidget.styleDanger)
                )
            );
            bar.useStyle(UIStyles.sizeOf(60, 60));
            bar.mark(0.25);
            fixture.stabilize();
            assertEquals(InfoBarWidget.Orientation.horizontal, bar.effectiveOrientation());
            assertEquals(new Rect(1, 1, 29, 58), parts(bar, "fill").get(0).bounds());
            assertEquals(new Rect(15, 1, 1, 58), part(bar, "mark").bounds());

            bar.applyThemeStyle(theme("info-bar { --bar-orient: vertical }").resolve(bar));
            fixture.stabilize();
            assertEquals(InfoBarWidget.Orientation.vertical, bar.effectiveOrientation());
            // the band is 58px tall now: the first segment grows off the bottom, the marks turn sideways
            assertEquals(new Rect(1, 30, 58, 29), parts(bar, "fill").get(0).bounds());
            assertEquals(new Rect(1, 16, 58, 13), parts(bar, "fill").get(1).bounds());
            assertEquals(new Rect(1, 44, 58, 1), part(bar, "mark").bounds());
        }
    }

    @Test
    void theFillSideKnobMirrorsTheMountedStack() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            InfoBarWidget bar = fixture.add(
                InfoBarWidget.segmented(
                    InfoBarWidget.Segment.of(0.5, InfoBarWidget.styleOk),
                    InfoBarWidget.Segment.of(0.25, InfoBarWidget.styleDanger)
                )
            );
            bar.useStyle(UIStyles.sizeOf(100, 10));
            fixture.stabilize();
            assertEquals(InfoBarWidget.FillSide.start, bar.effectiveFillSide());
            assertEquals(new Rect(1, 1, 49, 8), parts(bar, "fill").get(0).bounds());
            assertEquals(new Rect(51, 1, 23, 8), parts(bar, "fill").get(1).bounds());

            bar.applyThemeStyle(theme("info-bar { --fill-side: end }").resolve(bar));
            fixture.stabilize();
            assertEquals(InfoBarWidget.FillSide.end, bar.effectiveFillSide());
            assertEquals(new Rect(50, 1, 49, 8), parts(bar, "fill").get(0).bounds());
            assertEquals(new Rect(26, 1, 23, 8), parts(bar, "fill").get(1).bounds());
        }
    }

    @Test
    void theLeadGapKnobClampsAndLeavesDaylight() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.5));
            bar.useStyle(UIStyles.sizeOf(100, 10));
            fixture.stabilize();
            assertEquals(0, bar.effectiveLeadGap());
            assertEquals(new Rect(1, 1, 49, 8), part(bar, "fill").bounds());

            bar.applyThemeStyle(theme("info-bar { --lead-gap: 3 }").resolve(bar));
            fixture.stabilize();
            assertEquals(3, bar.effectiveLeadGap());
            assertEquals(new Rect(1, 1, 46, 8), part(bar, "fill").bounds());

            bar.applyThemeStyle(theme("info-bar { --lead-gap: 99 }").resolve(bar));
            fixture.stabilize();
            assertEquals(4, bar.effectiveLeadGap(), "past 4px the daylight eats the fill");
            assertEquals(new Rect(1, 1, 45, 8), part(bar, "fill").bounds());

            bar.applyThemeStyle(theme("info-bar { --lead-gap: -5 }").resolve(bar));
            fixture.stabilize();
            assertEquals(0, bar.effectiveLeadGap());
            assertEquals(new Rect(1, 1, 49, 8), part(bar, "fill").bounds());
        }
    }

    @Test
    void theMinFillKnobFloorsATinyReading() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            // 0.4% of the 98px band is nought px: the state the in-game review found unreadable
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.004));
            bar.useStyle(UIStyles.sizeOf(100, 10));
            fixture.stabilize();
            assertEquals(0, bar.effectiveMinFill(), "the code ships no floor");
            assertEquals(new Rect(1, 1, 0, 8), part(bar, "fill").bounds());

            bar.applyThemeStyle(theme("info-bar { --min-fill: 2 }").resolve(bar));
            fixture.stabilize();
            assertEquals(2, bar.effectiveMinFill());
            assertEquals(new Rect(1, 1, 2, 8), part(bar, "fill").bounds());

            bar.applyThemeStyle(theme("info-bar { --min-fill: 99 }").resolve(bar));
            fixture.stabilize();
            assertEquals(3, bar.effectiveMinFill(), "the floor is capped at 3px");
            assertEquals(new Rect(1, 1, 3, 8), part(bar, "fill").bounds());

            bar.applyThemeStyle(theme("info-bar { --min-fill: -5 }").resolve(bar));
            fixture.stabilize();
            assertEquals(0, bar.effectiveMinFill());
            assertEquals(new Rect(1, 1, 0, 8), part(bar, "fill").bounds(), "no floor, no fill");
        }
    }

    @Test
    void theMinFillAndLeadGapKnobsComposeOnAMountedBar() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.05));
            bar.useStyle(UIStyles.sizeOf(100, 10));
            fixture.stabilize();
            assertEquals(new Rect(1, 1, 4, 8), part(bar, "fill").bounds(), "5% of the band is 4px");

            // the daylight trims 3px off and keeps the 1px residual
            bar.applyThemeStyle(theme("info-bar { --lead-gap: 3 }").resolve(bar));
            fixture.stabilize();
            assertEquals(new Rect(1, 1, 1, 8), part(bar, "fill").bounds());

            // the floor then restores the reading, and outranks the daylight rather than the reverse
            bar.applyThemeStyle(theme("info-bar { --lead-gap: 3; --min-fill: 2 }").resolve(bar));
            fixture.stabilize();
            assertEquals(new Rect(1, 1, 2, 8), part(bar, "fill").bounds());
        }
    }

    @Test
    void anUnknownIdentKeepsTheBaselineGeometry() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.5));
            bar.useStyle(UIStyles.sizeOf(100, 10));
            fixture.stabilize();

            bar.applyThemeStyle(theme("""
                    info-bar { --bar-orient: sideways; --fill-side: middle; --tick-ladder: diagonal; --lead-gap: 2 }
                    """).resolve(bar));
            fixture.stabilize();
            assertEquals(InfoBarWidget.Orientation.horizontal, bar.effectiveOrientation());
            assertEquals(InfoBarWidget.FillSide.start, bar.effectiveFillSide());
            assertEquals(InfoBarWidget.TickLadder.none, bar.effectiveLadder());
            assertEquals(10, bar.height(), "an unknown ladder never grows the bar");
            // and the one known knob still applies
            assertEquals(new Rect(1, 1, 47, 8), part(bar, "fill").bounds());
        }
    }

    @Test
    void theTickLadderGrowsTheIntrinsicHeightAndCarvesTheBar() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 80)) {
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.5));
            bar.useStyle(UIStyles.widthOf(100));
            fixture.stabilize();
            assertEquals(7, bar.height(), "no ladder, the code fallback height");
            assertEquals(new Rect(0, 0, 100, 7), part(bar, "track").bounds());

            bar.applyThemeStyle(theme("info-bar { --tick-ladder: below }").resolve(bar));
            fixture.stabilize();
            assertEquals(InfoBarWidget.TickLadder.below, bar.effectiveLadder());
            assertEquals(12, bar.height(), "the ruler's 5px strip grows the intrinsic height");
            assertEquals(new Rect(0, 0, 100, 7), part(bar, "track").bounds(), "the ruler sits below the bar");
            assertEquals(new Rect(1, 1, 49, 5), part(bar, "fill").bounds());

            bar.applyThemeStyle(theme("info-bar { --tick-ladder: above }").resolve(bar));
            fixture.stabilize();
            assertEquals(new Rect(0, 5, 100, 7), part(bar, "track").bounds(), "the ruler moves above the bar");
            assertEquals(new Rect(1, 6, 49, 5), part(bar, "fill").bounds());

            bar.applyThemeStyle(theme("info-bar { --tick-ladder: none }").resolve(bar));
            fixture.stabilize();
            assertEquals(7, bar.height(), "turning the ruler off gives the strip back");
        }
    }

    @Test
    void theTickSpacingsAndInksAreThemeDeclared() {
        InfoBarWidget bar = InfoBarWidget.of(0.5);
        assertEquals(5, bar.effectiveTickMinor());
        assertEquals(25, bar.effectiveTickMajor());
        assertEquals(0x29FFFFFF, bar.effectiveTickInk());
        assertEquals(0x61FFFFFF, bar.effectiveTickMajorInk());

        bar.applyThemeStyle(theme("""
                info-bar {
                    --tick-minor: 10;
                    --tick-major: 50;
                    --tick-ink: #22334411;
                    --tick-major-ink: #AABBCC
                }
                """).resolve(bar));
        assertEquals(10, bar.effectiveTickMinor());
        assertEquals(50, bar.effectiveTickMajor());
        assertEquals(0x11223344, bar.effectiveTickInk());
        assertEquals(0xFFAABBCC, bar.effectiveTickMajorInk());

        bar.applyThemeStyle(theme("info-bar { --tick-minor: -3; --tick-major: 999 }").resolve(bar));
        assertEquals(0, bar.effectiveTickMinor(), "a non-positive spacing draws no ruler");
        assertEquals(100, bar.effectiveTickMajor());
    }

    @Test
    void theTickLengthsAndBaselineInkAreThemeDeclared() {
        InfoBarWidget bar = InfoBarWidget.of(0.5);
        assertEquals(3, bar.effectiveTickLengthMinor(), "the shipped minor length");
        assertEquals(5, bar.effectiveTickLengthMajor(), "the shipped major length spans the strip");
        assertEquals(0x00000000, bar.effectiveTickBaselineInk(), "no rail unless the sheet asks for one");

        bar.applyThemeStyle(theme("""
                info-bar {
                    --tick-length-minor: 2;
                    --tick-length-major: 4;
                    --tick-baseline-ink: #778899AA
                }
                """).resolve(bar));
        assertEquals(2, bar.effectiveTickLengthMinor());
        assertEquals(4, bar.effectiveTickLengthMajor());
        assertEquals(0xAA778899, bar.effectiveTickBaselineInk(), "the css hex is RRGGBBAA");

        bar.applyThemeStyle(theme("""
                info-bar { --tick-length-minor: 0; --tick-length-major: 99; --tick-baseline-ink: #11223300 }
                """).resolve(bar));
        assertEquals(1, bar.effectiveTickLengthMinor(), "a non-positive length is floored at 1px");
        assertEquals(InfoBarWidget.tickLadderHeight, bar.effectiveTickLengthMajor(), "a length is capped at the strip");
        assertEquals(0x00112233, bar.effectiveTickBaselineInk(), "a fully transparent rail paints nothing");

        bar.applyThemeStyle(theme("info-bar { --tick-length-minor: -3; --tick-length-major: -1 }").resolve(bar));
        assertEquals(1, bar.effectiveTickLengthMinor(), "a negative length still leaves a 1px tick");
        assertEquals(1, bar.effectiveTickLengthMajor());
    }

    @Test
    void theShippedLadderGeometryIsUnchangedByTheNewKnobs() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 80)) {
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.5));
            bar.useStyle(UIStyles.widthOf(100));
            fixture.stabilize();
            assertEquals(7, bar.height(), "no ladder, the code fallback height");

            bar.applyThemeStyle(theme("info-bar { --tick-ladder: below }").resolve(bar));
            fixture.stabilize();
            assertEquals(12, bar.height(), "the ruler's strip still grows the intrinsic height by 5px");
            assertEquals(3, bar.effectiveTickLengthMinor());
            assertEquals(5, bar.effectiveTickLengthMajor());
            assertEquals(
                new Rect(25, 7, 1, 5),
                InfoBarWidget.tickBounds(100, 12, 0.25, true, true, bar.effectiveTickLengthMajor())
            );
            assertEquals(
                new Rect(25, 8, 1, 3),
                InfoBarWidget.tickBounds(100, 12, 0.25, false, true, bar.effectiveTickLengthMinor())
            );
            assertEquals(new Rect(0, 11, 100, 1), InfoBarWidget.tickBaselineBounds(100, 12, true));
        }
    }

    @Test
    void aVerticalBarFallsBackToAWidthAndIgnoresTheLadder() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 80)) {
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.5));
            fixture.stabilize();
            assertEquals(7, bar.height(), "the horizontal fallback is a height");
            assertEquals(InfoBarWidget.TickLadder.none, bar.effectiveLadder());

            bar.applyThemeStyle(theme("info-bar { --bar-orient: vertical; --tick-ladder: below }").resolve(bar));
            fixture.stabilize();
            assertEquals(InfoBarWidget.Orientation.vertical, bar.effectiveOrientation());
            assertEquals(7, bar.width(), "the vertical fallback swaps to a width");
            assertEquals(InfoBarWidget.TickLadder.none, bar.effectiveLadder(), "a vertical bar ignores the ruler");
        }
    }

    @Test
    void theInsideLadderReservesNoStripAndInsetsTheBandForItsWall() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 80)) {
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.5));
            bar.useStyle(UIStyles.sizeOf(100, 20));
            fixture.stabilize();
            assertEquals(new Rect(0, 0, 100, 20), part(bar, "track").bounds());
            assertEquals(new Rect(1, 1, 49, 18), part(bar, "fill").bounds());

            // the ladder ignores a transparent rail: no wall, so the band is untouched
            bar.applyThemeStyle(theme("info-bar { --tick-ladder: inside }").resolve(bar));
            fixture.stabilize();
            assertEquals(InfoBarWidget.TickLadder.inside, bar.effectiveLadder());
            assertEquals(20, bar.height(), "an inside ruler grows the intrinsic height by nothing");
            assertEquals(new Rect(0, 0, 100, 20), part(bar, "track").bounds(), "the channel is the whole bar");
            assertEquals(new Rect(1, 1, 49, 18), part(bar, "fill").bounds(), "a transparent rail is no wall");

            // an opaque rail is the channel's 1px bottom wall: the band stops above it
            bar.applyThemeStyle(theme("""
                    info-bar { --tick-ladder: inside; --tick-baseline-ink: #66778899 }
                    """).resolve(bar));
            fixture.stabilize();
            assertEquals(new Rect(1, 1, 49, 17), part(bar, "fill").bounds(), "the band gives the wall its row");
            // the wall is the floor row of the frame-inset box, spanning its full width
            assertEquals(new Rect(1, 18, 98, 1), InfoBarWidget.tickWallBounds(new Rect(1, 1, 98, 18)));
        }
    }

    @Test
    void theInsideLadderDerivesItsLengthsFromTheBandAndHonoursDeclarations() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 80)) {
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.5));
            bar.useStyle(UIStyles.sizeOf(100, 20));
            fixture.stabilize();
            bar.applyThemeStyle(theme("info-bar { --tick-ladder: inside }").resolve(bar));
            fixture.stabilize();
            // the band is 18px of channel, so the derived lengths are a quarter and a half of it
            assertEquals(18, part(bar, "fill").bounds().height(), "no wall: the full channel height");
            assertEquals(4, bar.effectiveInsideTickLengthMinor(18), "a quarter of the band");
            assertEquals(9, bar.effectiveInsideTickLengthMajor(18), "half the band");

            bar.applyThemeStyle(theme("""
                    info-bar { --tick-ladder: inside; --tick-length-minor: 2; --tick-length-major: 5 }
                    """).resolve(bar));
            fixture.stabilize();
            assertEquals(2, bar.effectiveInsideTickLengthMinor(18), "a declared minor replaces the derivation");
            assertEquals(5, bar.effectiveInsideTickLengthMajor(18), "a declared major too");

            // declared values past the band's half are capped, and 0 is floored at 1
            bar.applyThemeStyle(theme("""
                    info-bar { --tick-ladder: inside; --tick-length-minor: 0; --tick-length-major: 99 }
                    """).resolve(bar));
            fixture.stabilize();
            assertEquals(1, bar.effectiveInsideTickLengthMinor(18));
            assertEquals(9, bar.effectiveInsideTickLengthMajor(18), "half the band is the ceiling");
        }
    }

    @Test
    void theInsideWallComposesWithAFrameAndATinyBand() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 80)) {
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.5));
            bar.useStyle(UIStyles.sizeOf(100, 20));
            fixture.stabilize();
            // a 2px ring and the wall both inset the band, from different edges
            bar.applyThemeStyle(theme("""
                    info-bar { --tick-ladder: inside; --tick-baseline-ink: #66778899; --frame-thickness: 2 }
                    """).resolve(bar));
            fixture.stabilize();
            assertEquals(new Rect(2, 2, 48, 15), part(bar, "fill").bounds(), "2px ring, then the wall row");
            assertEquals(1, InfoBarWidget.wallInset(20, 0xFF667788), "the wall is one row of that box");

            // a 1px channel keeps its pixel instead of handing it to the wall
            InfoBarWidget thin = fixture.add(InfoBarWidget.of(0.5));
            thin.useStyle(UIStyles.sizeOf(100, 3));
            fixture.stabilize();
            thin.applyThemeStyle(theme("""
                    info-bar { --tick-ladder: inside; --tick-baseline-ink: #FFFFFFFF; --frame-thickness: 1 }
                    """).resolve(thin));
            fixture.stabilize();
            assertEquals(0, InfoBarWidget.wallInset(1, 0xFFFFFFFF));
            assertEquals(new Rect(1, 1, 49, 1), part(thin, "fill").bounds(), "the last pixel is the fill's");
        }
    }

    @Test
    void aVerticalBarIgnoresTheInsideLadderToo() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 120)) {
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.5));
            bar.useStyle(UIStyles.sizeOf(20, 60));
            fixture.stabilize();
            bar.applyThemeStyle(theme("""
                    info-bar { --bar-orient: vertical; --tick-ladder: inside; --tick-baseline-ink: #FFFFFFFF }
                    """).resolve(bar));
            fixture.stabilize();
            assertEquals(InfoBarWidget.Orientation.vertical, bar.effectiveOrientation());
            assertEquals(InfoBarWidget.TickLadder.none, bar.effectiveLadder(), "a vertical bar ignores inside");
            // the wall never reaches a vertical bar: the band is only the ring's inset, so a half
            // fill still spans the full 58px channel height from the bottom up
            assertEquals(new Rect(1, 30, 18, 29), part(bar, "fill").bounds());
        }
    }

    // endregion

    // region character chrome

    @Test
    void theChromeKnobsResolveToAchromaticDefaults() {
        InfoBarWidget bar = InfoBarWidget.of(0.5);
        assertSame(InfoBarWidget.FillEdge.square, bar.effectiveFillEdge());
        assertSame(InfoBarWidget.TrackEdge.square, bar.effectiveTrackEdge());
        assertEquals(0, bar.effectiveEdgeCut(), "0 means the cross-extent chooses the cut");
        assertEquals(0, bar.effectiveTrackCaps(), "no cartridge by default");
        assertEquals(0xCCFFFFFF, bar.effectiveCapInk(), "white at 80%");
        assertSame(InfoBarWidget.OnOff.off, bar.effectiveCornerBrackets());
        assertEquals(0x99FFFFFF, bar.effectiveBracketInk(), "white at 60%");
        assertEquals(6, bar.effectiveBracketSize());
        assertSame(InfoBarWidget.OnOff.off, bar.effectiveRivets());
        assertEquals(0xA6FFFFFF, bar.effectiveRivetInk(), "white at 65%");

        bar.applyThemeStyle(theme("""
                info-bar {
                    --fill-edge: chevron; --track-edge: chamfer; --edge-cut: 3;
                    --track-caps: 4; --cap-ink: #11223344;
                    --corner-brackets: on; --bracket-ink: #55667788; --bracket-size: 8;
                    --rivets: on; --rivet-ink: #99AABBCC
                }
                """).resolve(bar));
        assertSame(InfoBarWidget.FillEdge.chevron, bar.effectiveFillEdge());
        assertSame(InfoBarWidget.TrackEdge.chamfer, bar.effectiveTrackEdge());
        assertEquals(3, bar.effectiveEdgeCut());
        assertEquals(4, bar.effectiveTrackCaps());
        assertEquals(0x44112233, bar.effectiveCapInk(), "the css hex is RRGGBBAA");
        assertSame(InfoBarWidget.OnOff.on, bar.effectiveCornerBrackets());
        assertEquals(0x88556677, bar.effectiveBracketInk());
        assertEquals(8, bar.effectiveBracketSize());
        assertEquals(2, bar.effectiveBracketArm(), "the shipped arm weight");
        assertSame(InfoBarWidget.OnOff.on, bar.effectiveRivets());
        assertEquals(0xCC99AABB, bar.effectiveRivetInk());
    }

    @Test
    void theBracketArmKnobResolvesInsideItsRange() {
        InfoBarWidget bar = InfoBarWidget.of(0.5);
        assertEquals(2, bar.effectiveBracketArm(), "2px by default");

        bar.applyThemeStyle(theme("info-bar { --bracket-arm: 1 }").resolve(bar));
        assertEquals(1, bar.effectiveBracketArm(), "the reviewed thinner stroke");

        bar.applyThemeStyle(theme("info-bar { --bracket-arm: 0 }").resolve(bar));
        assertEquals(1, bar.effectiveBracketArm(), "floored at 1px");
        bar.applyThemeStyle(theme("info-bar { --bracket-arm: -3 }").resolve(bar));
        assertEquals(1, bar.effectiveBracketArm());
        bar.applyThemeStyle(theme("info-bar { --bracket-arm: 3 }").resolve(bar));
        assertEquals(2, bar.effectiveBracketArm(), "and capped at the shipped 2px");
        bar.applyThemeStyle(theme("info-bar { --bracket-arm: 99 }").resolve(bar));
        assertEquals(2, bar.effectiveBracketArm());
    }

    @Test
    void chromeIdentsAndSizesClampToTheirBaselines() {
        InfoBarWidget bar = InfoBarWidget.of(0.5);
        bar.applyThemeStyle(theme("""
                info-bar {
                    --fill-edge: wavy; --track-edge: dotted; --edge-cut: 99;
                    --track-caps: -4; --corner-brackets: maybe; --bracket-size: 99; --rivets: sometimes
                }
                """).resolve(bar));
        assertSame(InfoBarWidget.FillEdge.square, bar.effectiveFillEdge(), "an unknown ident is the baseline");
        assertSame(InfoBarWidget.TrackEdge.square, bar.effectiveTrackEdge());
        assertEquals(6, bar.effectiveEdgeCut(), "the cut is capped at 6px");
        assertEquals(0, bar.effectiveTrackCaps(), "a negative cap count is none");
        assertSame(InfoBarWidget.OnOff.off, bar.effectiveCornerBrackets());
        assertEquals(10, bar.effectiveBracketSize(), "an arm is capped at 10px");
        assertSame(InfoBarWidget.OnOff.off, bar.effectiveRivets());

        bar.applyThemeStyle(theme("info-bar { --bracket-size: 1 }").resolve(bar));
        assertEquals(4, bar.effectiveBracketSize(), "and floored at 4px");

        assertSame(InfoBarWidget.FillEdge.square, InfoBarWidget.FillEdge.of("banded"));
        assertSame(InfoBarWidget.FillEdge.chevron, InfoBarWidget.FillEdge.of("CHEVRON"));
        assertSame(InfoBarWidget.TrackEdge.square, InfoBarWidget.TrackEdge.of("capsule"));
        assertSame(InfoBarWidget.TrackEdge.chamfer, InfoBarWidget.TrackEdge.of("Chamfer"));
        assertSame(InfoBarWidget.OnOff.off, InfoBarWidget.OnOff.of("maybe"));
        assertSame(InfoBarWidget.OnOff.on, InfoBarWidget.OnOff.of("ON"));
    }

    @Test
    void theEdgeCutPicksTheAutoSizeAndHonoursAPin() {
        assertEquals(4, InfoBarWidget.edgeCut(20, 0), "a wide bar's auto cut is 4px");
        assertEquals(4, InfoBarWidget.edgeCut(12, 0));
        assertEquals(3, InfoBarWidget.edgeCut(11, 0), "a thin bar's auto cut is 3px");
        assertEquals(3, InfoBarWidget.edgeCut(0, 0));
        assertEquals(3, InfoBarWidget.edgeCut(20, 3), "a declared cut pins the size");
        assertEquals(6, InfoBarWidget.edgeCut(20, 99), "and is capped at 6px");
        assertEquals(4, InfoBarWidget.edgeCut(20, -2), "a non-positive request is the auto size again");
    }

    @Test
    void theChevronHeadIsThirtyFivePercentClamped() {
        assertEquals(20, InfoBarWidget.chevronCut(100, 20), "35% of 100 is capped by the band's 20px");
        assertEquals(35, InfoBarWidget.chevronCut(100, 40));
        assertEquals(3, InfoBarWidget.chevronCut(10, 6), "a short head keeps the 3px floor");
        assertEquals(3, InfoBarWidget.chevronCut(4, 20));
        assertEquals(2, InfoBarWidget.chevronCut(100, 2), "and never exceeds the band's cross-extent");
        assertEquals(0, InfoBarWidget.chevronCut(0, 8), "a collapsed fill has no head");
        assertEquals(0, InfoBarWidget.chevronCut(10, 0));
    }

    @Test
    void aChamferLeadEdgeIsAShaftAndATip() {
        var horizontal = InfoBarWidget.Orientation.horizontal;
        var start = InfoBarWidget.FillSide.start;
        assertEquals(
            List.of(
                new InfoBarWidget.Quad(0, 0, 16, 0, 16, 10, 0, 10),
                new InfoBarWidget.Quad(16, 0, 20, 5, 16, 10, 16, 10)
            ),
            InfoBarWidget.chamferLeadQuads(20, 10, 4, horizontal, start)
        );
        assertEquals(
            List.of(new InfoBarWidget.Quad(0, 0, 7, 0, 7, 6, 0, 6), new InfoBarWidget.Quad(7, 0, 10, 3, 7, 6, 7, 6)),
            InfoBarWidget.chamferLeadQuads(10, 6, 0, horizontal, start),
            "an undeclared cut falls back to the cross-extent's auto size"
        );
        assertEquals(
            List.of(
                new InfoBarWidget.Quad(0, 0, 80, 0, 80, 20, 0, 20),
                new InfoBarWidget.Quad(80, 0, 100, 10, 80, 20, 80, 20)
            ),
            InfoBarWidget.chevronLeadQuads(100, 20, horizontal, start)
        );
    }

    @Test
    void degenerateLeadEdgesNeverInvert() {
        var horizontal = InfoBarWidget.Orientation.horizontal;
        var start = InfoBarWidget.FillSide.start;
        // a 1px fill has no room for a cut: it stays the plain square
        assertEquals(
            List.of(new InfoBarWidget.Quad(0, 0, 1, 0, 1, 8, 0, 8)),
            InfoBarWidget.chamferLeadQuads(1, 8, 4, horizontal, start)
        );
        // a 1px chevron keeps a 1px head: the base collapses to a point but never goes negative
        assertEquals(
            List.of(new InfoBarWidget.Quad(0, 0, 1, 4, 0, 8, 0, 8)),
            InfoBarWidget.chevronLeadQuads(1, 8, horizontal, start)
        );
        assertTrue(InfoBarWidget.chamferLeadQuads(0, 8, 4, horizontal, start).isEmpty());
        assertTrue(InfoBarWidget.chevronLeadQuads(0, 8, horizontal, start).isEmpty());
        // a fill thinner than its cut keeps the cut inside its own extent
        assertEquals(
            List.of(new InfoBarWidget.Quad(0, 0, 3, 0, 3, 2, 0, 2), new InfoBarWidget.Quad(3, 0, 6, 1, 3, 2, 3, 2)),
            InfoBarWidget.chamferLeadQuads(6, 2, 6, horizontal, start)
        );
        for (int width = 0; width <= 20; width++) {
            for (int height = 0; height <= 12; height++) {
                for (int cut = 0; cut <= 6; cut++) {
                    for (InfoBarWidget.Quad quad : InfoBarWidget
                            .chamferLeadQuads(width, height, cut, horizontal, start)) {
                        assertInside(quad, width, height);
                    }
                }
                for (InfoBarWidget.Quad quad : InfoBarWidget.chevronLeadQuads(width, height, horizontal, start)) {
                    assertInside(quad, width, height);
                }
            }
        }
    }

    @Test
    void theLeadEdgeFollowsTheAxisAndMirrorsWithTheSide() {
        var horizontal = InfoBarWidget.Orientation.horizontal;
        var vertical = InfoBarWidget.Orientation.vertical;
        var start = InfoBarWidget.FillSide.start;
        var end = InfoBarWidget.FillSide.end;
        assertEquals(
            List.of(
                new InfoBarWidget.Quad(20, 0, 4, 0, 4, 10, 20, 10),
                new InfoBarWidget.Quad(4, 0, 0, 5, 4, 10, 4, 10)
            ),
            InfoBarWidget.chamferLeadQuads(20, 10, 4, horizontal, end),
            "the cut moves to the mirrored advancing edge"
        );
        assertEquals(
            List.of(
                new InfoBarWidget.Quad(0, 20, 0, 4, 10, 4, 10, 20),
                new InfoBarWidget.Quad(0, 4, 5, 0, 10, 4, 10, 4)
            ),
            InfoBarWidget.chamferLeadQuads(10, 20, 4, vertical, start),
            "a vertical fill cuts across its width and advances upward"
        );
        assertEquals(
            List.of(
                new InfoBarWidget.Quad(0, 0, 0, 16, 10, 16, 10, 0),
                new InfoBarWidget.Quad(0, 16, 5, 20, 10, 16, 10, 16)
            ),
            InfoBarWidget.chamferLeadQuads(10, 20, 4, vertical, end),
            "and an end-side one advances downward"
        );
        assertEquals(
            List.of(
                new InfoBarWidget.Quad(0, 0, 0, 13, 10, 13, 10, 0),
                new InfoBarWidget.Quad(0, 13, 5, 20, 10, 13, 10, 13)
            ),
            InfoBarWidget.chevronLeadQuads(10, 20, vertical, end),
            "the chevron mirrors the same way, its head the 35% arrowhead"
        );
    }

    @Test
    void aTrackIsChamferedAtBothEnds() {
        var horizontal = InfoBarWidget.Orientation.horizontal;
        assertEquals(
            List.of(
                new InfoBarWidget.Quad(0, 4, 20, 4, 20, 6, 0, 6),
                new InfoBarWidget.Quad(4, 0, 16, 0, 16, 10, 4, 10),
                new InfoBarWidget.Quad(4, 0, 0, 4, 4, 4, 4, 4),
                new InfoBarWidget.Quad(16, 0, 20, 4, 16, 4, 16, 4),
                new InfoBarWidget.Quad(4, 10, 0, 6, 4, 6, 4, 6),
                new InfoBarWidget.Quad(16, 10, 20, 6, 16, 6, 16, 6)
            ),
            InfoBarWidget.chamferBothQuads(20, 10, 4, horizontal)
        );
        assertTrue(InfoBarWidget.chamferBothQuads(0, 10, 4, horizontal).isEmpty());
        // a track too thin for a cut is the plain rect
        assertEquals(
            List.of(new InfoBarWidget.Quad(0, 0, 20, 0, 20, 1, 0, 1)),
            InfoBarWidget.chamferBothQuads(20, 1, 0, horizontal)
        );
        // a cut at half the shorter side leaves the diamond the four triangles close
        List<InfoBarWidget.Quad> diamond = InfoBarWidget.chamferBothQuads(10, 10, 6, horizontal);
        assertEquals(4, diamond.size());
        for (InfoBarWidget.Quad quad : diamond) {
            assertInside(quad, 10, 10);
        }
    }

    @Test
    void theCapsSitAtBothEndsAndInsetTheBand() {
        var horizontal = InfoBarWidget.Orientation.horizontal;
        var vertical = InfoBarWidget.Orientation.vertical;
        assertEquals(
            List.of(new Rect(0, 0, 4, 8), new Rect(16, 0, 4, 8)),
            InfoBarWidget.capRects(20, 8, 4, horizontal)
        );
        assertEquals(
            List.of(new Rect(0, 0, 8, 4), new Rect(0, 16, 8, 4)),
            InfoBarWidget.capRects(8, 20, 4, vertical),
            "a vertical bar's caps sit top and bottom"
        );
        assertTrue(InfoBarWidget.capRects(20, 8, 0, horizontal).isEmpty());
        assertTrue(InfoBarWidget.capRects(0, 8, 4, horizontal).isEmpty());
        assertEquals(
            List.of(new Rect(0, 0, 10, 8), new Rect(0, 0, 10, 8)),
            InfoBarWidget.capRects(10, 8, 99, horizontal),
            "a cap wider than the axis is clipped to the bar"
        );

        assertEquals(4, InfoBarWidget.trackCap(20, 4), "a bar at least 12px across takes the 4px cap");
        assertEquals(4, InfoBarWidget.trackCap(12, 4));
        assertEquals(3, InfoBarWidget.trackCap(8, 4), "a thinner bar's auto cap is 3px");
        assertEquals(2, InfoBarWidget.trackCap(20, 2), "a smaller knob value is honoured");
        assertEquals(0, InfoBarWidget.trackCap(20, 0), "the default is no caps");
        assertEquals(4, InfoBarWidget.trackCap(20, 99), "the knob's own read is capped at 6, then by the auto");
        assertEquals(0, InfoBarWidget.trackCap(20, -1));

        assertEquals(6, InfoBarWidget.capInset(20, 6));
        assertEquals(3, InfoBarWidget.capInset(10, 6), "a 10px band gives up 3px caps");
        assertEquals(1, InfoBarWidget.capInset(5, 6), "and a 5px band only one");
        assertEquals(0, InfoBarWidget.capInset(4, 6), "below that the caps would eat the band");
        assertEquals(new Rect(5, 0, 10, 8), InfoBarWidget.capInsetBounds(new Rect(0, 0, 20, 8), 4, horizontal));
        assertEquals(new Rect(0, 5, 8, 10), InfoBarWidget.capInsetBounds(new Rect(0, 0, 8, 20), 4, vertical));
        assertEquals(
            new Rect(1, 0, 20, 8),
            InfoBarWidget.capInsetBounds(new Rect(1, 0, 20, 8), 0, horizontal),
            "no caps leave the band alone"
        );
    }

    @Test
    void theBracketArmsAreFourCornerLs() {
        List<Rect> arms = InfoBarWidget.bracketRects(20, 8, 6);
        assertEquals(8, arms.size(), "two arms at each of four corners");
        assertEquals(
            List.of(
                new Rect(0, 0, 6, 2),
                new Rect(0, 0, 2, 6),
                new Rect(14, 0, 6, 2),
                new Rect(18, 0, 2, 6),
                new Rect(0, 6, 6, 2),
                new Rect(0, 2, 2, 6),
                new Rect(14, 6, 6, 2),
                new Rect(18, 2, 2, 6)
            ),
            arms
        );
        for (Rect arm : arms) {
            assertTrue(arm.x() >= 0 && arm.y() >= 0, "an arm stays inside an 8px-tall bar");
            assertTrue(arm.right() <= 20 && arm.bottom() <= 8, "an arm stays inside an 8px-tall bar");
        }
        assertTrue(InfoBarWidget.bracketRects(0, 8, 6).isEmpty());
        assertEquals(
            new Rect(0, 0, 4, 2),
            InfoBarWidget.bracketRects(20, 8, 1).getFirst(),
            "the arm is floored at 4px"
        );
        assertEquals(new Rect(0, 0, 8, 2), InfoBarWidget.bracketRects(20, 8, 99).getFirst(), "and capped at 10px");
        List<Rect> tiny = InfoBarWidget.bracketRects(4, 3, 6);
        assertEquals(8, tiny.size(), "a small bar still gets four L pieces");
        for (Rect arm : tiny) {
            assertTrue(arm.right() <= 4 && arm.bottom() <= 3);
        }
    }

    @Test
    void theBracketArmKnobThinsTheLsTwoStrokes() {
        // the shipped 3-arg form is exactly the default arm of 2, so the baseline is unchanged
        assertEquals(InfoBarWidget.bracketRects(20, 8, 6), InfoBarWidget.bracketRects(20, 8, 6, 2));
        List<Rect> thin = InfoBarWidget.bracketRects(20, 8, 6, 1);
        assertEquals(8, thin.size(), "still two strokes per corner");
        assertEquals(
            List.of(
                new Rect(0, 0, 6, 1),
                new Rect(0, 0, 1, 6),
                new Rect(14, 0, 6, 1),
                new Rect(19, 0, 1, 6),
                new Rect(0, 7, 6, 1),
                new Rect(0, 2, 1, 6),
                new Rect(14, 7, 6, 1),
                new Rect(19, 2, 1, 6)
            ),
            thin
        );
        // out-of-range arms clamp: 0 and negatives to 1px, 3 and up to the shipped 2
        assertEquals(thin, InfoBarWidget.bracketRects(20, 8, 6, 0));
        assertEquals(thin, InfoBarWidget.bracketRects(20, 8, 6, -5));
        assertEquals(InfoBarWidget.bracketRects(20, 8, 6), InfoBarWidget.bracketRects(20, 8, 6, 3));
        assertEquals(InfoBarWidget.bracketRects(20, 8, 6), InfoBarWidget.bracketRects(20, 8, 6, 99));
        // a stroke is clipped to the bar, so a 1px-tall bar keeps four real pieces
        List<Rect> flat = InfoBarWidget.bracketRects(20, 1, 6, 2);
        assertEquals(8, flat.size());
        for (Rect arm : flat) {
            assertTrue(arm.right() <= 20 && arm.bottom() <= 1, "a stroke leaves a 1px bar");
        }
        assertTrue(InfoBarWidget.bracketRects(0, 8, 6, 1).isEmpty());
        assertTrue(InfoBarWidget.bracketRects(20, 0, 6, 1).isEmpty());
    }

    @Test
    void theRivetsAreFourTwoPixelSquaresInsetTwoPixels() {
        assertEquals(
            List.of(new Rect(3, 3, 2, 2), new Rect(95, 3, 2, 2), new Rect(3, 5, 2, 2), new Rect(95, 5, 2, 2)),
            InfoBarWidget.rivetRects(new Rect(1, 1, 98, 8))
        );
        assertTrue(InfoBarWidget.rivetRects(new Rect(0, 0, 1, 8)).isEmpty());
        List<Rect> tight = InfoBarWidget.rivetRects(new Rect(0, 0, 4, 4));
        assertEquals(4, tight.size());
        for (Rect rivet : tight) {
            assertTrue(rivet.right() <= 4 && rivet.bottom() <= 4, "a rivet never leaves the band");
        }
    }

    @Test
    void aNonColorBackgroundDegradesTheShapedEdges() {
        ColorTexture color = new ColorTexture(0xFF112233);
        BorderTexture ring = BorderTexture.of(0xFF000000, 1);
        assertSame(
            InfoBarWidget.FillEdge.chamfer,
            InfoBarWidget.resolveFillEdge(InfoBarWidget.FillEdge.chamfer, color)
        );
        assertSame(
            InfoBarWidget.FillEdge.chevron,
            InfoBarWidget.resolveFillEdge(InfoBarWidget.FillEdge.chevron, color)
        );
        assertSame(
            InfoBarWidget.FillEdge.square,
            InfoBarWidget.resolveFillEdge(InfoBarWidget.FillEdge.chevron, ring),
            "a nine-slice or any other texture degrades to the square fill"
        );
        assertSame(InfoBarWidget.FillEdge.square, InfoBarWidget.resolveFillEdge(InfoBarWidget.FillEdge.chamfer, null));
        assertSame(
            InfoBarWidget.FillEdge.square,
            InfoBarWidget.resolveFillEdge(InfoBarWidget.FillEdge.square, color),
            "the baseline never becomes a shape"
        );
        assertSame(
            InfoBarWidget.TrackEdge.chamfer,
            InfoBarWidget.resolveTrackEdge(InfoBarWidget.TrackEdge.chamfer, color)
        );
        assertSame(
            InfoBarWidget.TrackEdge.square,
            InfoBarWidget.resolveTrackEdge(InfoBarWidget.TrackEdge.chamfer, ring)
        );
        assertSame(
            InfoBarWidget.TrackEdge.square,
            InfoBarWidget.resolveTrackEdge(InfoBarWidget.TrackEdge.square, color)
        );
    }

    @Test
    void theResolvedPartTextureDrivesTheDegradation() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.5));
            bar.useStyle(UIStyles.sizeOf(100, 10));
            fixture.stabilize();

            Theme colored = theme("""
                    info-bar { --fill-edge: chevron; --track-edge: chamfer }
                    info-bar::part(fill)  { background: color(#11223344) }
                    info-bar::part(track) { background: color(#55667788) }
                    """);
            applyTree(bar, colored);
            assertSame(
                InfoBarWidget.FillEdge.chevron,
                InfoBarWidget.resolveFillEdge(bar.effectiveFillEdge(), textureOf(part(bar, "fill")))
            );
            assertSame(
                InfoBarWidget.TrackEdge.chamfer,
                InfoBarWidget.resolveTrackEdge(bar.effectiveTrackEdge(), textureOf(part(bar, "track")))
            );

            Theme textured = theme("""
                    info-bar { --fill-edge: chevron; --track-edge: chamfer }
                    info-bar::part(fill)  { background: border-texture(#11223344, 1) }
                    info-bar::part(track) { background: border-texture(#55667788, 1) }
                    """);
            applyTree(bar, textured);
            assertTrue(textureOf(part(bar, "fill")) instanceof BorderTexture);
            assertSame(
                InfoBarWidget.FillEdge.square,
                InfoBarWidget.resolveFillEdge(bar.effectiveFillEdge(), textureOf(part(bar, "fill")))
            );
            assertSame(
                InfoBarWidget.TrackEdge.square,
                InfoBarWidget.resolveTrackEdge(bar.effectiveTrackEdge(), textureOf(part(bar, "track")))
            );
        }
    }

    @Test
    void theCapsInsetTheContentBandOnAMountedBar() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.5));
            bar.useStyle(UIStyles.sizeOf(100, 10));
            fixture.stabilize();
            assertEquals(new Rect(1, 1, 49, 8), part(bar, "fill").bounds());

            // a 10px-tall bar's auto cap is 3px, so the knob's declared 4 is reduced to 3
            bar.applyThemeStyle(theme("info-bar { --track-caps: 4 }").resolve(bar));
            fixture.stabilize();
            assertEquals(4, bar.effectiveTrackCaps(), "the knob's own read keeps the declared count");
            assertEquals(new Rect(0, 0, 100, 10), part(bar, "track").bounds(), "the trough keeps the bar");
            assertEquals(new Rect(5, 1, 45, 8), part(bar, "fill").bounds(), "1px frame + 3px cap + 1px daylight");
        }
    }

    @Test
    void theCapsClampToKeepAChannelOnATinyBar() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.5));
            bar.useStyle(UIStyles.sizeOf(6, 10));
            fixture.stabilize();
            bar.applyThemeStyle(theme("info-bar { --track-caps: 4 }").resolve(bar));
            fixture.stabilize();
            assertEquals(0, InfoBarWidget.capInset(4, 3), "a 4px band cannot give up a cap");
            assertEquals(new Rect(1, 1, 2, 8), part(bar, "fill").bounds(), "the whole channel stays");
        }
    }

    @Test
    void theCapsFollowTheVerticalAxis() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 160)) {
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.5));
            bar.useStyle(UIStyles.sizeOf(20, 100));
            fixture.stabilize();
            bar.applyThemeStyle(theme("info-bar { --bar-orient: vertical; --track-caps: 4 }").resolve(bar));
            fixture.stabilize();
            assertEquals(new Rect(0, 0, 20, 100), part(bar, "track").bounds());
            // 1px frame + 4px cap + 1px daylight comes off the top and the bottom
            assertEquals(new Rect(1, 50, 18, 44), part(bar, "fill").bounds());
            assertEquals(
                List.of(new Rect(0, 0, 20, 4), new Rect(0, 96, 20, 4)),
                InfoBarWidget.capRects(20, 100, 4, InfoBarWidget.Orientation.vertical)
            );
        }
    }

    @Test
    void theBracketsInsetTheChannelOnAMountedBar() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            InfoBarWidget bar = fixture.add(InfoBarWidget.of(0.5));
            bar.useStyle(UIStyles.sizeOf(100, 20));
            fixture.stabilize();
            assertEquals(new Rect(0, 0, 100, 20), part(bar, "track").bounds());

            bar.applyThemeStyle(theme("info-bar { --corner-brackets: on; --frame-thickness: 0 }").resolve(bar));
            fixture.stabilize();
            assertSame(InfoBarWidget.OnOff.on, bar.effectiveCornerBrackets());
            assertEquals(
                new Rect(2, 2, 96, 16),
                part(bar, "track").bounds(),
                "the channel insets 2px for the brackets"
            );
            assertEquals(new Rect(2, 2, 48, 16), part(bar, "fill").bounds());
        }
    }

    // endregion

    // region fixture

    /** Applies one theme to a compound and every one of its parts — the mounted resolution path. */
    private static void applyTree(Widget owner, Theme theme) {
        owner.applyThemeStyle(theme.resolve(owner));
        for (Widget child : ((CompositeWidget<?>) owner).children()) {
            child.applyThemeStyle(theme.resolve(child));
        }
    }

    private static void assertInside(InfoBarWidget.Quad quad, int width, int height) {
        for (float x : new float[]{quad.x0(), quad.x1(), quad.x2(), quad.x3()}) {
            assertTrue(x >= -1e-6 && x <= width + 1e-6, "quad x " + x + " leaves 0.." + width);
        }
        for (float y : new float[]{quad.y0(), quad.y1(), quad.y2(), quad.y3()}) {
            assertTrue(y >= -1e-6 && y <= height + 1e-6, "quad y " + y + " leaves 0.." + height);
        }
    }

    private static List<String> partNames(Widget owner) {
        return ((CompositeWidget<?>) owner).children().stream().map(Widget::stylePart).toList();
    }

    private static List<Widget> parts(Widget owner, String name) {
        List<Widget> out = new ArrayList<>();
        for (Widget child : ((CompositeWidget<?>) owner).children()) {
            if (name.equals(child.stylePart())) {
                out.add(child);
            }
        }
        return out;
    }

    private static Widget part(Widget owner, String name) {
        return parts(owner, name).stream().findFirst()
                .orElseThrow(() -> new AssertionError("no ::part(" + name + ") on the widget"));
    }

    /** The texture a part paints — themed when the sheet painted it, the code texture otherwise. */
    private static @Nullable VisualTexture textureOf(Widget part) {
        return ((WidgetPart) part).texture();
    }

    private static int colorOf(@Nullable VisualTexture texture) {
        assertTrue(texture instanceof ColorTexture, "expected a color texture, got " + texture);
        return ((ColorTexture) Objects.requireNonNull(texture)).color();
    }

    private static Theme theme(String css) {
        return new Theme(ResourceLocation.fromNamespaceAndPath("test", "info-bar"), CssParser.parse(css));
    }

    /** The winning {@code background} declaration for a node, or null when no rule painted it. */
    private static @Nullable StyleValue<?> background(Theme theme, Widget node) {
        var key = Styles.byId("background");
        return key == null ? null : theme.resolve(node).get(key);
    }

    private static void assertColor(int expected, @Nullable StyleValue<?> value) {
        assertNotNull(value, "expected a resolved background");
        assertTrue(value.value() instanceof ColorTexture, "expected a color texture, got " + value.value());
        assertEquals(expected, ((ColorTexture) value.value()).color());
    }

    // endregion
}
