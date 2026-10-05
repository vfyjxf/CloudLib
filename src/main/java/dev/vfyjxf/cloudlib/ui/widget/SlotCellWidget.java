package dev.vfyjxf.cloudlib.ui.widget;

import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.canvas.CountLook;
import dev.vfyjxf.cloudlib.api.ui.canvas.CountStyle;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.style.StyleVar;
import dev.vfyjxf.cloudlib.api.ui.style.Styles;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.texture.VisualTexture;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.function.Supplier;

/**
 * One container slot: the vanilla-looking bevelled cell
 * ({@code generic_54.png}-matched) with the item icon and its count / durability
 * decorations on top; an empty cell draws the sheet's bed only — none at all
 * under a sheet that declares {@code background: empty}.
 * <p>
 * The cell is a part in the structural sense — its owner positions it, taffy
 * never does — but it is addressed by the {@code .slot} class rather than by
 * {@code ::part(name)}: a repeated cell has a role, not a name. It carries the
 * class the base sheet paints ({@code --slot} / {@code --slot-dark}), so a
 * theme restyles the bed: a themed background wins, a sheet that declares
 * {@code background: empty} draws nothing (the chrome is the sheet's to own),
 * and only a sheet that declares no slot background at all falls back to the
 * vanilla bevel. It stays hit-testable so {@code .slot:hover} works.
 * <p>
 * Two switches let an owner shed that framing and pick the icon path:
 * <ul>
 *   <li>{@link #slotBacked(boolean)} — off drops the {@code .slot} class, so no
 *       bed, no hover wash, only the icon on the panel behind it. The cell keeps
 *       its 18×18 stride and its decorations, so a bare icon line still lines up
 *       with a slot-backed one;</li>
 *   <li>{@link #iconMode(IconRenderMode)} — {@code flat} blits the atlas sprite,
 *       {@code model} forwards the vanilla item renderer so blocks and shaped
 *       items keep their 3D model.</li>
 * </ul>
 * Shared by {@link SlotGridWidget} (row-major cells of a grid) and
 * {@link IconRowWidget} (one row of icons) — both place cells by hand, so both
 * get the same bed, hover wash, icon path and decorations from here.
 */
class SlotCellWidget extends WidgetPart {

    /** The class every slot-backed cell carries — the {@code .slot} selector of the base sheet. */
    static final String slotClass = "slot";

    /** {@code hover-overlay} — the wash the oreui sheets lay over a hovered slot. */
    static final String propHoverOverlay = "hover-overlay";

    /** The vanilla slot cell — 18×18 container cells, pixel-matched. */
    static final int cell = 18;

    /** The icon's inset inside the cell — the 16×16 sprite centred in the 18×18 stride. */
    static final int iconInset = 1;

    // region count badge tokens

    /** {@code --count-style} — the badge look: {@code d1}..{@code d6}; unset or unknown means vanilla. */
    static final StyleVar<String> countStyleVar = StyleVar.ident("--count-style");

    /** {@code --count-ink} — the label ink; vanilla white by default. */
    static final StyleVar<Integer> countInkVar = StyleVar.color("--count-ink");

    /** {@code --count-plate} — the plate colour; a neutral deep surface by default. */
    static final StyleVar<Integer> countPlateVar = StyleVar.color("--count-plate");

    /** {@code --count-shadow} — d1's 1px shadow; vanilla's dark outline by default. */
    static final StyleVar<Integer> countShadowVar = StyleVar.color("--count-shadow");

    // endregion

    private ItemStack stack = ItemStack.EMPTY;
    private boolean slotBacked = true;
    private IconRenderMode iconMode = IconRenderMode.flat;
    private @Nullable Runnable geometryListener;

    SlotCellWidget(Widget owner, Supplier<Rect> bounds, boolean interactive) {
        super(owner, null, bounds, null);
        addStyleClass(slotClass);
        setInteractive(interactive);
    }

    ItemStack stack() {
        return stack;
    }

    void setStack(ItemStack stack) {
        this.stack = stack;
    }

    // region count badge

    /**
     * The badge look this cell's style selects, or null when the theme
     * declares no {@code --count-style} (or an unknown one) — the null path
     * is the byte-identical vanilla decoration.
     */
    @Nullable
    CountLook countLook() {
        return CountLook.byIdent(style().var(countStyleVar));
    }

    /** The cell height the current look wants — 23 under d3, the stock 18 otherwise. */
    int preferredHeight() {
        CountLook look = countLook();
        return look != null ? look.cellHeight() : cell;
    }

    /**
     * Reports a resolved look whose cell height differs from the one this
     * cell last reported, so its owner can re-derive its stride. Set by
     * {@link SlotGridWidget} / {@link IconRowWidget} at cell creation.
     */
    void onGeometryChanged(@Nullable Runnable listener) {
        this.geometryListener = listener;
    }

    private CountStyle badgeStyle(CountLook look) {
        return CountStyle.of(look, style().var(countInkVar), style().var(countPlateVar), style().var(countShadowVar));
    }

    @Override
    public void applyThemeStyle(UIStyle resolved) {
        int before = preferredHeight();
        super.applyThemeStyle(resolved);
        if (before != preferredHeight() && geometryListener != null) {
            geometryListener.run();
        }
    }

    // endregion

    // region configuration

    /** Whether the cell paints the slot bed under its icon. */
    boolean slotBacked() {
        return slotBacked;
    }

    /**
     * Turns the {@code .slot} bed and its hover wash on or off. Off is a bare icon
     * cell: the class leaves the selector surface alongside the bed.
     */
    SlotCellWidget slotBacked(boolean backed) {
        if (this.slotBacked != backed) {
            this.slotBacked = backed;
            if (backed) {
                addStyleClass(slotClass);
            } else {
                removeStyleClass(slotClass);
            }
        }
        return this;
    }

    /** How the icon draws — the flat atlas sprite or the vanilla 3D model. */
    IconRenderMode iconMode() {
        return iconMode;
    }

    SlotCellWidget iconMode(IconRenderMode mode) {
        this.iconMode = mode;
        return this;
    }

    // endregion

    // region rendering

    @Override
    protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
        if (slotBacked) {
            if (paintsVanillaBed()) {
                bed(canvas);
            } else {
                VisualTexture themed = style().visualContext().background();
                if (themed != null && !themed.isEmpty()) {
                    canvas.texture(themed, 0, 0, width(), height());
                }
            }
            VisualTexture overlay = hoverOverlay();
            if (overlay != null && !overlay.isEmpty()) {
                canvas.texture(overlay, 0, 0, width(), height());
            }
        }
        if (stack.isEmpty()) {
            return;
        }
        CountLook look = countLook();
        int iconY = look != null ? look.iconInsetY() : iconInset;
        if (iconMode == IconRenderMode.model) {
            canvas.renderItem(stack, iconInset, iconY);
        } else {
            canvas.renderItemIcon(stack, iconInset, iconY);
        }
        if (look == null) {
            canvas.renderItemDecorations(stack, iconInset, iconY);
        } else {
            canvas.renderItemDecorations(stack, iconInset, iconY, null, badgeStyle(look));
        }
    }

    /**
     * Whether the cell paints the vanilla bevel bed — the code fallback for a
     * sheet that declares no slot background (<i>undeclared</i>, not merely
     * empty: a sheet that declares {@code background: empty} owns the cell and
     * draws nothing, so it must not fall back).
     * <p>
     * A declared background always wins: a texture draws itself, {@code empty}
     * draws nothing, and only a genuinely undeclared sheet reaches the bed.
     */
    boolean paintsVanillaBed() {
        VisualTexture themed = style().visualContext().background();
        if (themed != null && !themed.isEmpty()) {
            return false;
        }
        return !style().has(Styles.background);
    }

    /**
     * The wash a theme lays over the slot bed while the pointer is on it —
     * {@code hover-overlay}, the oreui sheets' slot hover. Null when the pointer
     * is elsewhere or the sheet declares none.
     */
    @Nullable
    VisualTexture hoverOverlay() {
        if (!hovered()) {
            return null;
        }
        return style().visualContext().getProperty(propHoverOverlay, VisualTexture.class);
    }

    /**
     * The classic container slot: 8B8B8B face, 373737 top/left inset,
     * FFFFFF bottom/right bevel — five fills, pixel-matched to vanilla on the
     * stock 18×18 cell and stretched over the grown height of a d3 cell.
     * <p>
     * The fallback for a sheet that declares no slot background — a sheet that
     * declares one (a texture or {@code background: empty}) never reaches it.
     */
    private void bed(SceneCanvas canvas) {
        int w = width();
        int h = height();
        canvas.fill(0, 0, w, h, 0xFF8B8B8B);
        canvas.fill(0, 0, w - 1, 1, 0xFF373737);
        canvas.fill(0, 0, 1, h - 1, 0xFF373737);
        canvas.fill(w - 1, 1, 1, h - 1, 0xFFFFFFFF);
        canvas.fill(1, h - 1, w - 1, 1, 0xFFFFFFFF);
    }

    // endregion
}
