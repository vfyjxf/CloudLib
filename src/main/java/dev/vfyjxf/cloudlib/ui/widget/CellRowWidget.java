package dev.vfyjxf.cloudlib.ui.widget;

import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.base.CompositeWidget;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionInfoCollector;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionProperty;
import dev.vfyjxf.cloudlib.api.ui.style.StyleContext;
import dev.vfyjxf.cloudlib.api.ui.style.StyleVar;
import dev.vfyjxf.cloudlib.api.ui.texture.ColorTexture;
import dev.vfyjxf.cloudlib.api.ui.texture.VisualTexture;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.DoubleSupplier;

/**
 * A row of discrete cells — the pip battery and the LED ladder, not a continuous
 * bar.
 * <p>
 * A continuous reading belongs to {@link InfoBarWidget}; a <em>countable</em> one
 * does not. Ten pips read "three of ten" at a glance where a 30% bar would make
 * the reader do the division, and an LED ladder gives the eye a fixed ladder to
 * count along instead of an edge to chase. The lit count is
 * {@code Math.round(fill * cells)}: the cell grid quantises the reading, so a
 * half-lit cell is impossible and the row never disagrees with itself about what
 * the value is.
 * <p>
 * <b>Every cell is a real part.</b> One {@code ::part(cell)} node per cell, in
 * declaration order, each placed by {@link #cellBounds(int, int, int, int, int)}
 * — floor-based px so the cells tile the row exactly with no drift, with the
 * remainder handed to the leading cells so the last cell still ends on the row's
 * right edge. Each cell carries the class {@code lit} or {@code dim}; a sheet
 * paints them ({@code cell-row .lit::part(cell) { background: … }}). The row
 * itself carries whatever semantic class the caller adds — the shipped sheets
 * know {@code ok}, {@code warn}, {@code danger} and {@code info} — so the same
 * widget is a green battery or a red one by class alone.
 * <p>
 * <b>Zones give an LED ladder its colour bands.</b> {@link #setZones(List)} maps
 * each cell's position along the row to a class: a cell takes the class of the
 * first {@link Zone} whose {@code upTo} is at or above its trailing fraction, and
 * cells past every zone carry none. The standard fuel ladder is two zones —
 * {@code 0.70} and {@code 0.90} — where the cells below 70% take one class, the
 * cells to 90% the next, and the top band falls through to the sheet's bare
 * {@code ::part(cell)} rule. Zones are position only: they colour a cell whether
 * it is lit or dim, exactly as a printed gauge face would.
 * <p>
 * <b>Shape is a sheet knob, not a texture.</b> {@code --cell-chamfer: 0|1|2}
 * cuts the four corners of a cell by composing it from three axis-aligned rects
 * (a narrowed top band, the full-width middle, a narrowed bottom band), so any
 * part texture keeps painting — a chamfer never asks the sheet for a corner
 * sprite. {@code --cell-gap} overrides {@link #setGap(int)} the way every themed
 * metric overrides its code fallback.
 */
public final class CellRowWidget extends CompositeWidget<Widget> {

    // region parts

    /** {@code ::part(cell)} — one node per cell, repeated and told apart by class. */
    static final String partCell = "cell";

    // endregion

    // region cell classes

    /** The class a cell at or below the lit count carries. */
    public static final String classLit = "lit";
    /** The class a cell above the lit count carries. */
    public static final String classDim = "dim";

    // endregion

    // region fallbacks (achromatic by contract)

    private static final int defaultGap = 2;
    private static final int maxGap = 4;
    private static final int defaultChamfer = 0;
    private static final int maxChamfer = 2;

    /** The code-side lit cell — a mid grey, the whole colour decision left to the sheet. */
    private final VisualTexture litTexture = new ColorTexture(0xFF9E9E9E);
    /** The code-side dim cell — a dark well, so an unstyled row still reads as a ladder. */
    private final VisualTexture dimTexture = new ColorTexture(0x40000000);

    // endregion

    // region theme-declared shape

    /** {@code --cell-gap} — the sheet's override of {@link #gap()}, in px. */
    private static final StyleVar<Integer> cellGapVar = StyleVar.integer("--cell-gap");

    /** {@code --cell-chamfer} — the px cut from every cell corner: {@code 0|1|2}. */
    private static final StyleVar<Integer> cellChamferVar = StyleVar.integer("--cell-chamfer");

    // endregion

    // region state

    private final DoubleSupplier fill;
    private final List<CellPart> cells = new ArrayList<>();
    private List<Zone> zones = List.of();
    private int gap = defaultGap;

    // endregion

    // region factories

    /** A row of {@code cells} cells holding {@code fill} of them lit. */
    public static CellRowWidget of(int cells, double fill) {
        return new CellRowWidget(cells, () -> fill);
    }

    /** A row of {@code cells} cells whose fill is re-read every frame. */
    public static CellRowWidget of(int cells, DoubleSupplier fill) {
        return new CellRowWidget(cells, fill);
    }

    private CellRowWidget(int cells, DoubleSupplier fill) {
        this.fill = fill;
        int count = Math.max(1, cells);
        for (int i = 0; i < count; i++) {
            CellPart cell = new CellPart(this);
            this.cells.add(cell);
            addWidget(cell);
        }
        syncCellClasses();
    }

    // endregion

    // region zones

    /**
     * One colour band of a position-labelled row: every cell whose trailing
     * fraction is at or below {@code upTo} takes {@code className}. The list is
     * read in declaration order, so the first match wins; a cell past the last
     * zone carries no zone class.
     */
    public record Zone(double upTo, String className) {

        public Zone {
            upTo = Math.clamp(upTo, 0.0, 1.0);
        }
    }

    /** The bands, in declaration order. */
    public List<Zone> zones() {
        return zones;
    }

    /**
     * Replaces the position bands and re-labels every cell. An empty list clears
     * them — a cell then carries only {@code lit} or {@code dim}.
     */
    public CellRowWidget setZones(List<Zone> zones) {
        this.zones = List.copyOf(zones);
        for (int i = 0; i < cells.size(); i++) {
            cells.get(i).setZoneClass(zoneOf(i));
        }
        return this;
    }

    /** The zone class a cell at {@code index} falls into, or null past every zone. */
    private @Nullable String zoneOf(int index) {
        if (zones.isEmpty()) {
            return null;
        }
        double fraction = cells.isEmpty() ? 0.0 : (index + 1.0) / cells.size();
        for (Zone zone : zones) {
            if (fraction <= zone.upTo()) {
                return zone.className();
            }
        }
        return null;
    }

    // endregion

    // region value

    /** The fill fraction, clamped to {@code [0, 1]}. */
    public double fill() {
        return Math.clamp(fill.getAsDouble(), 0.0, 1.0);
    }

    /** How many cells are lit — {@code Math.round(fill * cells)}, the whole reading. */
    public int litCount() {
        return litCount(cells.size(), fill());
    }

    /** The cells, in declaration order. */
    public int cells() {
        return cells.size();
    }

    /**
     * The lit count for a fraction — one rounding, shared by the widget and the
     * tests, so the drawn ladder and the reported value can never disagree.
     */
    public static int litCount(int cells, double fill) {
        int count = Math.max(0, cells);
        return Math.clamp((int) Math.round(Math.clamp(fill, 0.0, 1.0) * count), 0, count);
    }

    // endregion

    // region metrics

    /** The px between two cells — {@code 2} by default. */
    public int gap() {
        return gap;
    }

    /** Sets the cell hairline; kept inside {@code [0, 4]} px, {@code 0} tiling the row edge to edge. */
    public CellRowWidget setGap(int gap) {
        int clamped = Math.clamp(gap, 0, maxGap);
        if (this.gap != clamped) {
            this.gap = clamped;
            invalidateParts();
        }
        return this;
    }

    /** The gap actually in force — the sheet's {@code --cell-gap} when declared, else the code gap. */
    private int effectiveGap() {
        return gapOf(style(), gap);
    }

    /** A gap read under a sheet: the themed value beats the code fallback, both kept inside {@code [0, 4]}. */
    static int gapOf(StyleContext style, int codeGap) {
        Integer themed = style.var(cellGapVar);
        return Math.clamp(themed != null ? themed : codeGap, 0, maxGap);
    }

    /** A chamfer read under a sheet: {@code 0|1|2} px, an undeclared or unknown value the flat baseline. */
    static int chamferOf(StyleContext style) {
        Integer themed = style.var(cellChamferVar);
        return Math.clamp(themed != null ? themed : defaultChamfer, 0, maxChamfer);
    }

    // endregion

    // region geometry (pure — the headless tests drive these)

    /**
     * The rect of one cell: {@code (width - gap*(cells-1))/cells} the base width,
     * and the division remainder handed to the leading cells so the widths plus
     * the gaps sum to the row exactly — no rounding drift, and the last cell
     * always ends on the row's right edge. {@code gap} is itself clamped so a
     * narrow row collapses to zero-width cells instead of overrunning.
     */
    public static Rect cellBounds(int width, int height, int cells, int index, int gap) {
        int count = Math.max(1, cells);
        int h = Math.max(0, height);
        if (width <= 0 || index < 0 || index >= count) {
            return new Rect(0, 0, 0, h);
        }
        int g = Math.max(0, gap);
        if (count > 1) {
            g = Math.min(g, width / (count - 1));
        }
        int total = Math.max(0, width - g * (count - 1));
        int base = total / count;
        int remainder = total % count;
        int x = 0;
        for (int i = 0; i < index; i++) {
            x += base + (i < remainder ? 1 : 0) + g;
        }
        return new Rect(x, 0, base + (index < remainder ? 1 : 0), h);
    }

    /**
     * The three axis-aligned rects a chamfered cell is composed of — top and
     * bottom narrowed by the cut, the full-width middle between them. Their union
     * is the cell with its four corners cut; a chamfer of {@code 0}, a cell too
     * small to hold one, or a zero-size cell degenerates to the plain single rect
     * the caller paints either way. Axis-aligned rects are the point: the part's
     * own texture is drawn per band, so the chamfer needs no corner artwork and
     * any sheet texture keeps painting.
     */
    public static List<Rect> chamferBands(int width, int height, int chamfer) {
        if (width <= 0 || height <= 0) {
            return List.of();
        }
        int cut = Math.min(Math.clamp(chamfer, 0, maxChamfer), Math.min(width / 2, height / 2));
        if (cut <= 0 || width - 2 * cut <= 0) {
            return List.of(new Rect(0, 0, width, height));
        }
        List<Rect> bands = new ArrayList<>(3);
        bands.add(new Rect(cut, 0, width - 2 * cut, cut));
        int middle = height - 2 * cut;
        if (middle > 0) {
            bands.add(new Rect(0, cut, width, middle));
        }
        bands.add(new Rect(cut, height - cut, width - 2 * cut, cut));
        return bands;
    }

    /** The rect of one cell part — its place in the row under the current gap. */
    private Rect boundsOf(CellPart part) {
        return cellBounds(width(), height(), cells.size(), cells.indexOf(part), effectiveGap());
    }

    // endregion

    // region cell labels

    /**
     * Re-reads the fill and re-labels every cell. Called before the parts render,
     * so a live supplier flips a cell from {@code dim} to {@code lit} on the frame
     * it crosses — a class write only when the label actually changes, so a steady
     * value costs nothing.
     */
    void syncCellClasses() {
        int lit = litCount();
        for (int i = 0; i < cells.size(); i++) {
            cells.get(i).setLit(i < lit);
        }
    }

    // endregion

    // region hooks

    @Override
    public void render(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
        // the supplier moves the lit count every frame with no layout change of
        // our own — relabel the cells, then re-read every part's rect before the
        // canvas translates to them
        syncCellClasses();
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
        collector.add("cells", cells.size(), InspectionProperty.categoryData);
        collector.add("lit", litCount(), InspectionProperty.categoryData);
        collector.addFormatted("fill", String.format("%.1f%%", fill() * 100), null, InspectionProperty.categoryData);
        collector.addWithDefault("zones", zones.size(), 0, InspectionProperty.categoryData);
        collector.addWithDefault("gap", gap, defaultGap, InspectionProperty.categoryLayout);
    }

    // endregion

    // region part

    /**
     * One cell. Every cell shares the {@code cell} part name — they are the same
     * role repeated — and is told apart by its own {@code lit}/{@code dim} and
     * zone classes.
     */
    private static final class CellPart extends WidgetPart {

        private final CellRowWidget owner;
        private boolean lit;
        private @Nullable String zoneClass;

        CellPart(CellRowWidget owner) {
            super(owner, partCell, null, null);
            this.owner = owner;
            addStyleClass(classDim);
        }

        @Override
        protected Rect resolveBounds() {
            return owner.boundsOf(this);
        }

        /**
         * The cell's texture, then the chamfer when the sheet asked for one:
         * three axis-aligned bands instead of one quad, every band carrying the
         * same texture, so the corners are cut without a corner sprite. A chamfer
         * of {@code 0} paints the plain rect.
         */
        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            VisualTexture texture = texture();
            if (texture == null || texture.isEmpty() || width() <= 0 || height() <= 0) {
                return;
            }
            int cut = chamferOf(style());
            if (cut <= 0) {
                canvas.texture(texture, 0, 0, width(), height());
                return;
            }
            for (Rect band : chamferBands(width(), height(), cut)) {
                canvas.texture(texture, band.x(), band.y(), band.width(), band.height());
            }
        }

        /**
         * The theme's background when it paints this cell, else the code lit/dim
         * fallback — the one place the lit state picks a texture, so the sheet's
         * colour always wins and an unstyled row still reads.
         */
        @Override
        protected @Nullable VisualTexture texture() {
            VisualTexture themed = style().visualContext().background();
            if (themed != null && !themed.isEmpty()) {
                return themed;
            }
            return lit ? owner.litTexture : owner.dimTexture;
        }

        /** Swaps {@code lit}/{@code dim} — the class is what the sheet selects the cell by. */
        void setLit(boolean lit) {
            if (this.lit == lit) {
                return;
            }
            this.lit = lit;
            addStyleClass(lit ? classLit : classDim);
            removeStyleClass(lit ? classDim : classLit);
        }

        /** Swaps the position band class — null clears it. */
        void setZoneClass(@Nullable String zoneClass) {
            if (Objects.equals(this.zoneClass, zoneClass)) {
                return;
            }
            if (this.zoneClass != null) {
                removeStyleClass(this.zoneClass);
            }
            this.zoneClass = zoneClass;
            if (zoneClass != null) {
                addStyleClass(zoneClass);
            }
        }
    }

    // endregion
}
