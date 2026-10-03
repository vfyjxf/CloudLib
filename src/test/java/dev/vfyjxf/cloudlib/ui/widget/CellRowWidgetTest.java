package dev.vfyjxf.cloudlib.ui.widget;

import dev.vfyjxf.cloudlib.api.css.CssParser;
import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.base.CompositeWidget;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.style.Theme;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CellRowWidget: the pure cell geometry (tiling, remainder, chamfer bands), the
 * lit-count rounding, the per-cell {@code lit}/{@code dim} and zone classes, the
 * {@code --cell-gap}/{@code --cell-chamfer} knobs and the mounted layout.
 */
class CellRowWidgetTest {

    // region geometry

    @Test
    void cellsTileTheRowExactlyWithNoDrift() {
        for (int width = 1; width <= 64; width++) {
            for (int cells : List.of(1, 3, 7, 10)) {
                for (int gap : List.of(0, 2, 4)) {
                    int end = 0;
                    for (int i = 0; i < cells; i++) {
                        Rect rect = CellRowWidget.cellBounds(width, 9, cells, i, gap);
                        String where = "cell " + i + " of " + cells + " at width " + width + " gap " + gap;
                        assertTrue(rect.x() >= end, where + " overlaps the one before it");
                        assertTrue(rect.right() <= width, where + " leaves the row");
                        assertTrue(rect.width() >= 0, where + " has a negative width");
                        end = rect.right();
                    }
                    assertEquals(width, end, "the cells and gaps fill the row at width " + width);
                }
            }
        }
    }

    @Test
    void theDivisionRemainderGoesToTheLeadingCells() {
        // 11 px over three cells: two 4s, then a 3 — the leftover never lands as a trailing sliver
        assertEquals(new Rect(0, 0, 4, 6), CellRowWidget.cellBounds(11, 6, 3, 0, 0));
        assertEquals(new Rect(4, 0, 4, 6), CellRowWidget.cellBounds(11, 6, 3, 1, 0));
        assertEquals(new Rect(8, 0, 3, 6), CellRowWidget.cellBounds(11, 6, 3, 2, 0));
        // 10 px, two 2px gaps: three 2px cells at 0, 4, 8
        assertEquals(new Rect(0, 0, 2, 6), CellRowWidget.cellBounds(10, 6, 3, 0, 2));
        assertEquals(new Rect(4, 0, 2, 6), CellRowWidget.cellBounds(10, 6, 3, 1, 2));
        assertEquals(new Rect(8, 0, 2, 6), CellRowWidget.cellBounds(10, 6, 3, 2, 2));
    }

    @Test
    void aNarrowRowTrimsTheGapInsteadOfOverrunning() {
        // 3px and a 4px gap: the gap clamps to 1px, so the row still ends on its right edge
        assertEquals(new Rect(0, 0, 1, 4), CellRowWidget.cellBounds(3, 4, 3, 0, 4));
        assertEquals(3, CellRowWidget.cellBounds(3, 4, 3, 2, 4).right());
        for (int i = 0; i < 3; i++) {
            assertTrue(CellRowWidget.cellBounds(3, 4, 3, i, 4).width() >= 0);
        }
    }

    @Test
    void anOutOfRangeCellOrACollapsedRowReadsAsEmpty() {
        assertEquals(new Rect(0, 0, 0, 9), CellRowWidget.cellBounds(10, 9, 3, -1, 2));
        assertEquals(new Rect(0, 0, 0, 9), CellRowWidget.cellBounds(10, 9, 3, 3, 2));
        assertEquals(new Rect(0, 0, 0, 9), CellRowWidget.cellBounds(0, 9, 3, 0, 2));
        assertEquals(new Rect(0, 0, 2, 0), CellRowWidget.cellBounds(10, -4, 3, 0, 2), "a negative height is no height");
    }

    @Test
    void aChamferedCellIsThreeAxisAlignedBands() {
        assertEquals(List.of(new Rect(0, 0, 10, 10)), CellRowWidget.chamferBands(10, 10, 0), "0 is the flat rect");
        assertEquals(
            List.of(new Rect(1, 0, 8, 1), new Rect(0, 1, 10, 8), new Rect(1, 9, 8, 1)),
            CellRowWidget.chamferBands(10, 10, 1)
        );
        // past 2px the cut is capped — a bigger chamfer would eat the cell it is meant to shape
        assertEquals(
            List.of(new Rect(2, 0, 6, 2), new Rect(0, 2, 10, 6), new Rect(2, 8, 6, 2)),
            CellRowWidget.chamferBands(10, 10, 9)
        );
        assertEquals(List.of(), CellRowWidget.chamferBands(0, 10, 1), "a collapsed cell has no bands");
        assertEquals(List.of(new Rect(0, 0, 10, 10)), CellRowWidget.chamferBands(10, 10, -3), "a negative cut is flat");
        // a cell too narrow to survive the cut keeps its whole body rather than vanishing
        assertEquals(List.of(new Rect(0, 0, 2, 2)), CellRowWidget.chamferBands(2, 2, 2));
    }

    @Test
    void theLitCountIsOneRoundedNumber() {
        assertEquals(0, CellRowWidget.litCount(10, 0.0));
        assertEquals(1, CellRowWidget.litCount(10, 0.05), "a half cell rounds up");
        assertEquals(1, CellRowWidget.litCount(10, 0.14));
        assertEquals(2, CellRowWidget.litCount(10, 0.15));
        assertEquals(6, CellRowWidget.litCount(10, 0.62));
        assertEquals(10, CellRowWidget.litCount(10, 1.0));
        assertEquals(10, CellRowWidget.litCount(10, 4.0), "an overrun clamps to the whole row");
        assertEquals(0, CellRowWidget.litCount(10, -1.0));
        assertEquals(0, CellRowWidget.litCount(0, 0.5), "a row of no cells is never lit");
        assertEquals(0, CellRowWidget.litCount(-3, 0.5));
    }

    // endregion

    // region value & metrics

    @Test
    void theFillIsClampedAndTheLitCountFollowsIt() {
        double[] fill = {0.62};
        CellRowWidget row = CellRowWidget.of(10, () -> fill[0]);
        assertEquals(0.62, row.fill());
        assertEquals(6, row.litCount());
        fill[0] = 4.0;
        assertEquals(1.0, row.fill());
        assertEquals(10, row.litCount());
    }

    @Test
    void theGapIsCodeOwnedAndClamped() {
        CellRowWidget row = CellRowWidget.of(4, 0.5);
        assertEquals(2, row.gap(), "the code fallback");
        row.setGap(3);
        assertEquals(3, row.gap());
        row.setGap(-1);
        assertEquals(0, row.gap(), "0 tiles the row edge to edge");
        row.setGap(9);
        assertEquals(4, row.gap(), "past 4px the gaps would outgrow the cells");
    }

    @Test
    void theSheetOverridesTheGapAndTheChamfer() {
        CellRowWidget row = CellRowWidget.of(4, 0.5);
        assertEquals(2, CellRowWidget.gapOf(row.style(), 2), "no sheet, the code gap");
        assertEquals(0, CellRowWidget.chamferOf(row.style()), "no sheet, the flat baseline");

        row.applyThemeStyle(theme("cell-row { --cell-gap: 0; --cell-chamfer: 2 }").resolve(row));
        assertEquals(0, CellRowWidget.gapOf(row.style(), 2));
        assertEquals(2, CellRowWidget.chamferOf(row.style()));

        CellRowWidget oversized = CellRowWidget.of(4, 0.5);
        oversized.applyThemeStyle(theme("cell-row { --cell-gap: 99; --cell-chamfer: 99 }").resolve(oversized));
        assertEquals(4, CellRowWidget.gapOf(oversized.style(), 2), "the sheet's gap stays inside [0, 4]");
        assertEquals(2, CellRowWidget.chamferOf(oversized.style()), "and so does the cut");

        CellRowWidget unknown = CellRowWidget.of(4, 0.5);
        unknown.applyThemeStyle(theme("cell-row { --cell-gap: nope; --cell-chamfer: nope }").resolve(unknown));
        assertEquals(2, CellRowWidget.gapOf(unknown.style(), 2), "an unknown ident degrades to the code gap");
        assertEquals(0, CellRowWidget.chamferOf(unknown.style()), "and the flat baseline");
    }

    // endregion

    // region cells & classes

    @Test
    void thereIsOneCellPartPerCellAndItIsLitOrDim() {
        CellRowWidget row = CellRowWidget.of(4, 0.5);
        List<Widget> cells = parts(row, "cell");
        assertEquals(4, cells.size());
        for (Widget cell : cells) {
            assertEquals("cell-row", cell.styleTag(), "a cell answers to the row's tag");
            assertFalse(cell.interactive(), "parts never take the pointer away from the row");
        }
        row.syncCellClasses();
        assertEquals(List.of("lit", "lit", "dim", "dim"), litLabels(cells));
    }

    @Test
    void aLiveFillFlipsTheCellLabels() {
        double[] fill = {0.0};
        CellRowWidget row = CellRowWidget.of(4, () -> fill[0]);
        List<Widget> cells = parts(row, "cell");
        row.syncCellClasses();
        assertEquals(List.of("dim", "dim", "dim", "dim"), litLabels(cells));

        fill[0] = 0.5;
        row.syncCellClasses();
        assertEquals(
            List.of("lit", "lit", "dim", "dim"),
            litLabels(cells),
            "no setter, no relayout — just the supplier"
        );
    }

    @Test
    void theWidgetCarriesTheCallersSemanticClassBesideTheCellLabels() {
        CellRowWidget row = CellRowWidget.of(4, 1.0);
        row.addStyleClass("ok");
        assertTrue(row.styleClasses().contains("ok"));
        row.syncCellClasses();
        // the row's class is matched as an ancestor, the cell's own class on the part —
        // which is exactly the selector cell-row.ok .lit::part(cell)
        List<Widget> cells = parts(row, "cell");
        assertFalse(cells.getFirst().styleClasses().contains("ok"), "the semantic class stays on the row");
        assertTrue(cells.getFirst().styleClasses().contains("lit"));
    }

    @Test
    void theSemanticClassPaintsTheCellsThroughTheAncestorSelector() {
        CellRowWidget row = CellRowWidget.of(2, 1.0);
        row.addStyleClass("ok");
        row.syncCellClasses();
        Theme theme = theme("""
                cell-row.ok .lit::part(cell) { background: color(#6BCB77) }
                cell-row.danger .lit::part(cell) { background: color(#E05252) }
                """);
        List<Widget> cells = parts(row, "cell");
        for (Widget cell : cells) {
            cell.applyThemeStyle(theme.resolve(cell));
        }
        assertColor(0xFF6BCB77, textureOf(cells.get(0)), ".ok .lit::part(cell)");
        assertColor(0xFF6BCB77, textureOf(cells.get(1)), ".ok .lit::part(cell)");
    }

    @Test
    void aMissingSemanticClassLeavesTheCodeFallback() {
        CellRowWidget row = CellRowWidget.of(2, 1.0);
        row.addStyleClass("warn");
        row.syncCellClasses();
        Theme theme = theme("cell-row.danger .lit::part(cell) { background: color(#E05252) }");
        Widget cell = parts(row, "cell").getFirst();
        cell.applyThemeStyle(theme.resolve(cell));
        // the .danger rule cannot match a .warn row, so the achromatic code lit texture survives
        assertColor(0xFF9E9E9E, textureOf(cell), "the code lit fallback");
    }

    // endregion

    // region zones

    @Test
    void zonesLabelCellsByTheirPositionAlongTheRow() {
        CellRowWidget row = CellRowWidget.of(10, 1.0);
        row.setZones(List.of(new CellRowWidget.Zone(0.70, "ok"), new CellRowWidget.Zone(0.90, "warn")));
        List<Widget> cells = parts(row, "cell");
        for (int i = 0; i <= 6; i++) {
            assertTrue(cells.get(i).styleClasses().contains("ok"), "cell " + i + " is in the 70% band");
        }
        assertTrue(cells.get(7).styleClasses().contains("warn"), "the 70-90% band");
        assertTrue(cells.get(8).styleClasses().contains("warn"));
        assertFalse(cells.get(9).styleClasses().contains("warn"), "past the last zone the cell carries no band");
        assertTrue(cells.get(9).styleClasses().contains("lit"), "…but it is still lit or dim");
    }

    @Test
    void aZoneClassIsIndependentOfTheLitState() {
        CellRowWidget row = CellRowWidget.of(10, 0.0);
        row.setZones(List.of(new CellRowWidget.Zone(0.5, "ok")));
        row.syncCellClasses();
        List<Widget> cells = parts(row, "cell");
        assertTrue(cells.get(0).styleClasses().contains("ok"));
        assertTrue(cells.get(0).styleClasses().contains("dim"), "an unlit cell in the band is still banded");

        row.setZones(List.of());
        assertFalse(cells.get(0).styleClasses().contains("ok"), "clearing the zones drops the band");
        assertTrue(cells.get(0).styleClasses().contains("dim"));
    }

    @Test
    void aZoneBoundIsClampedToTheUnitRange() {
        CellRowWidget.Zone zone = new CellRowWidget.Zone(4.0, "ok");
        assertEquals(1.0, zone.upTo());
        assertEquals(0.0, new CellRowWidget.Zone(-2.0, "ok").upTo());
    }

    // endregion

    // region layout

    @Test
    void theCellsLandOnTheRowGeometry() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            CellRowWidget row = fixture.add(CellRowWidget.of(4, 0.5));
            row.useStyle(UIStyles.sizeOf(100, 10));
            fixture.stabilize();

            assertEquals(100, row.width(), "the cells never grow the row");
            assertEquals(new Rect(0, 0, 24, 10), parts(row, "cell").get(0).bounds());
            assertEquals(new Rect(26, 0, 24, 10), parts(row, "cell").get(1).bounds());
            assertEquals(new Rect(52, 0, 23, 10), parts(row, "cell").get(2).bounds());
            assertEquals(new Rect(77, 0, 23, 10), parts(row, "cell").get(3).bounds());
        }
    }

    @Test
    void theSheetsGapMovesTheCells() {
        try (WidgetTestScene fixture = new WidgetTestScene(220, 60)) {
            CellRowWidget row = fixture.add(CellRowWidget.of(4, 0.5));
            row.useStyle(UIStyles.sizeOf(100, 10));
            fixture.stabilize();
            assertEquals(26, parts(row, "cell").get(1).bounds().x());

            row.applyThemeStyle(theme("cell-row { --cell-gap: 0 }").resolve(row));
            // a themed metric moves absolute parts, which taffy does not re-seat on a
            // style change — the render hook's syncAll is the pass that re-reads them
            WidgetPart.syncAll(row);
            assertEquals(25, parts(row, "cell").get(1).bounds().x(), "no gap: the cells tile edge to edge");
            assertEquals(new Rect(25, 0, 25, 10), parts(row, "cell").get(1).bounds());
            assertEquals(0, parts(row, "cell").get(0).bounds().x());
        }
    }

    // endregion

    // region fixture

    private static List<String> litLabels(List<Widget> cells) {
        List<String> labels = new ArrayList<>(cells.size());
        for (Widget cell : cells) {
            labels.add(cell.styleClasses().contains("lit") ? "lit" : "dim");
        }
        return labels;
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

    /** The texture a cell paints — the themed background when the sheet painted it, the code texture otherwise. */
    private static @Nullable VisualTexture textureOf(Widget cell) {
        return ((WidgetPart) cell).texture();
    }

    private static void assertColor(int expected, @Nullable VisualTexture texture, String message) {
        assertTrue(texture instanceof ColorTexture, message + ": expected a color texture, got " + texture);
        assertEquals(expected, ((ColorTexture) Objects.requireNonNull(texture)).color(), message);
    }

    private static Theme theme(String css) {
        return new Theme(ResourceLocation.fromNamespaceAndPath("test", "cell-row"), CssParser.parse(css));
    }

    // endregion
}
