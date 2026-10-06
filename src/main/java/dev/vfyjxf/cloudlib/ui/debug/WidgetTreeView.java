package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.event.EventDispatch;
import dev.vfyjxf.cloudlib.api.ui.base.CompositeWidget;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.scroll.ScrollDirection;
import dev.vfyjxf.cloudlib.api.ui.scroll.ScrollState;
import dev.vfyjxf.cloudlib.api.ui.style.StyleContext;
import dev.vfyjxf.cloudlib.api.ui.style.StyleVar;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import dev.vfyjxf.cloudlib.api.ui.texture.VisualTexture;
import dev.vfyjxf.cloudlib.ui.Textures;
import dev.vfyjxf.cloudlib.util.Checks;
import dev.vfyjxf.taffy.style.TaffyDimension;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;

import static dev.vfyjxf.cloudlib.api.ui.effect.UIEffects.scrollable;

/**
 * DevTools "Elements"-style widget tree panel.
 * <p>
 * Rows are rebuilt from the inspected scene's widget tree; expanded state,
 * scroll position and selection survive rebuilds. The view refreshes itself
 * when the inspected tree's structure changes (checked once per second).
 */
final class WidgetTreeView extends WidgetGroup<Widget> {

    /** Hit-box and draw edge of the per-row expand arrow; the sprite is 10x10. */
    private static final int arrowSize = 10;

    private final DebugOverlayImpl overlay;
    private final ScrollState scrollState;
    private final Set<Widget> expanded = new HashSet<>();
    private @Nullable Widget selected;
    private boolean expandInitialized;
    private int tickCounter;
    private int lastKnownCount = -1;
    private boolean refreshQueued;
    private boolean scrollPending;

    WidgetTreeView(DebugOverlayImpl overlay) {
        this.overlay = overlay;
        useStyle(
            UIStyle.of(
                UIStyles.flexColumn(),
                UIStyles.padding(DebugTheme.padWindow, DebugTheme.padWindow, 0, DebugTheme.padWindow)
            )
        );
        scrollState = ScrollState.create(ScrollDirection.vertical).scrollSpeed(14).smooth(true).smoothSpeed(0.4f)
                .scrollbarWidth(7).viewportInset(DebugTheme.padWindow, DebugTheme.padWindow, 0, DebugTheme.padWindow)
                .trackTexture(Textures.scrollTrack).thumbTexture(Textures.scrollbarVertical);
        useEffect(scrollable(scrollState));
        setTickable(true);
    }

    // region public api

    void setSelected(@Nullable Widget widget) {
        this.selected = widget;
        if (widget != null) {
            for (Widget p = widget.parent(); p != null; p = p.parent()) {
                expanded.add(p);
            }
        }
        scrollPending = true;
        scheduleRefresh();
    }

    void refresh() {
        scheduleRefresh();
    }

    // endregion

    // region internals

    /**
     * Structural mutations are deferred to the scene's deferred-task drain point
     * (start of render) so they never happen during tree traversal or event
     * dispatch.
     */
    private void scheduleRefresh() {
        if (refreshQueued || !lifecycle().mounted()) return;
        refreshQueued = true;
        scene().defer(() -> {
            refreshQueued = false;
            rebuildRows();
            if (scrollPending) {
                scrollPending = false;
                scrollToSelected();
            }
        });
    }

    private void rebuildRows() {
        Widget root = overlay.inspected().root();
        if (!expandInitialized) {
            expandInitialized = true;
            expanded.add(root);
        }
        clear();
        buildRows(root, 0);
        lastKnownCount = countWidgets(root);
    }

    private void buildRows(Widget node, int depth) {
        boolean hasChildren = node instanceof CompositeWidget<?> composite && !composite.children().isEmpty();
        addWidget(new TreeRow(node, depth, hasChildren, expanded.contains(node)));
        if (hasChildren && expanded.contains(node)) {
            for (Widget child : ((CompositeWidget<?>) node).children()) {
                buildRows(child, depth + 1);
            }
        }
    }

    private void toggleExpanded(Widget node) {
        if (!expanded.remove(node)) {
            expanded.add(node);
        }
        refresh();
    }

    private void scrollToSelected() {
        if (selected == null) return;
        int index = -1;
        for (int i = 0; i < children().size(); i++) {
            if (children().get(i) instanceof TreeRow row && row.node == selected) {
                index = i;
                break;
            }
        }
        if (index < 0) return;
        float rowTop = index * (float) DebugTheme.rowHeight;
        float viewTop = scrollState.scrollY();
        float viewBottom = viewTop + height();
        if (rowTop < viewTop || rowTop + DebugTheme.rowHeight > viewBottom) {
            scrollState.jumpTo(0, Math.max(0, rowTop - height() / 2f));
        }
    }

    private static int countWidgets(Widget widget) {
        int count = 1;
        if (widget instanceof CompositeWidget<?> composite) {
            for (Widget child : composite.children()) {
                count += countWidgets(child);
            }
        }
        return count;
    }

    /**
     * A theme ink read for the tree chrome. Each {@link DebugTheme} lens carries
     * the inspector palette as its code fallback, so an unset property still
     * paints and a {@code null} here means the registry lost a lens.
     */
    private static int ink(StyleContext style, StyleVar<Integer> lens) {
        return Checks.checkNotNull(style.var(lens), lens.name());
    }

    @Override
    public void tick() {
        super.tick();
        if (++tickCounter >= 20) {
            tickCounter = 0;
            int count = countWidgets(overlay.inspected().root());
            if (count != lastKnownCount) {
                refresh();
            }
        }
    }

    // endregion

    /**
     * A single tree row: indent guides + expand arrow + type name + key + size.
     * Clicking the arrow toggles expansion, clicking the rest selects the node.
     */
    private final class TreeRow extends Widget {

        private final Widget node;
        private final int depth;
        private final boolean hasChildren;
        private final boolean isExpanded;
        private final boolean isSelected;
        private boolean hovered;

        TreeRow(Widget node, int depth, boolean hasChildren, boolean isExpanded) {
            this.node = node;
            this.depth = depth;
            this.hasChildren = hasChildren;
            this.isExpanded = isExpanded;
            this.isSelected = node == selected;
            useStyle(
                UIStyle.of(
                    UIStyles.widthOf(TaffyDimension.percent(1)),
                    UIStyles.heightOf(DebugTheme.rowHeight),
                    UIStyles.flexShrink(0)
                )
            );

            onMouseClicked((input, context) -> {
                double localX = input.mouseRelative(this).x;
                int arrowX = arrowLeft();
                if (hasChildren && localX >= arrowX && localX <= arrowX + arrowSize) {
                    toggleExpanded(node);
                } else {
                    overlay.select(node);
                }
                context.consume();
                return EventDispatch.consumed;
            });
            onMouseEnter((mouseX, mouseY, context) -> {
                hovered = true;
                overlay.setHoverTarget(node);
            });
            onMouseLeave((mouseX, mouseY, context) -> {
                hovered = false;
                overlay.clearHoverTarget(node);
            });
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            int h = height();
            if (isSelected) {
                canvas.fill(0, 0, width(), h, DebugTheme.wash(ink(style(), DebugTheme.accentVar), 0x26));
                canvas.fill(0, 0, 2, h, ink(style(), DebugTheme.accentVar));
            } else if (hovered) {
                canvas.fill(0, 0, width(), h, DebugTheme.wash(ink(style(), DebugTheme.accentVar), 0x14));
            }

            // indent guides, each aligned with the arrow centre of the ancestor row it belongs to
            for (int d = 1; d <= depth; d++) {
                int guideX = d * DebugTheme.rowIndent - DebugTheme.rowIndent / 2;
                canvas.fill(guideX, 0, 1, h, ink(style(), DebugTheme.panelBorderVar));
            }

            var font = Minecraft.getInstance().font;
            int textY = DebugTheme.textY(h, font.lineHeight);
            int x = (depth + 1) * DebugTheme.rowIndent;
            if (hasChildren) {
                int arrowX = arrowLeft();
                int arrowY = (h - arrowSize) / 2;
                int arrowColor = hovered || isSelected
                        ? ink(style(), DebugTheme.accentVar)
                        : ink(style(), DebugTheme.textDimVar);
                VisualTexture arrow = style().var(isExpanded ? DebugTheme.arrowDownVar : DebugTheme.arrowRightVar);
                if (arrow != null && !arrow.isEmpty()) {
                    canvas.color(arrowColor);
                    canvas.texture(arrow, arrowX, arrowY, arrowSize, arrowSize);
                    canvas.resetColor();
                } else {
                    // theme declares no arrow sprite: draw a small solid triangle in its place
                    drawFallbackArrow(canvas, isExpanded, arrowX, arrowY, arrowSize, arrowColor);
                }
            }

            int nameColor = node.visible() ? ink(style(), DebugTheme.textVar) : ink(style(), DebugTheme.textFaintVar);
            String name = node.inspectionTypeName();
            canvas.drawString(name, x, textY, nameColor, false);
            x += font.width(name);

            Object key = node.key();
            if (key != null) {
                canvas.drawString("#" + key, x + 4, textY, ink(style(), DebugTheme.accentVar), false);
            }

            String size = node.width() + "×" + node.height();
            canvas.drawString(
                size,
                width() - 6 - font.width(size),
                textY,
                ink(style(), DebugTheme.textFaintVar),
                false
            );
        }

        /** Left edge of the row's expand arrow, centred in the row's indent column. */
        private int arrowLeft() {
            return depth * DebugTheme.rowIndent + (DebugTheme.rowIndent - arrowSize) / 2;
        }

        /**
         * A solid triangle painted in {@code size}px bands, used only when the theme
         * declares no {@code --icon-arrow-*} sprite: down-pointing while expanded,
         * right-pointing while collapsed, filling the same box the sprite would.
         */
        private static void drawFallbackArrow(SceneCanvas canvas, boolean expanded, int x, int y, int size, int color) {
            int steps = size / 2;
            for (int step = 0; step < steps; step++) {
                int span = size - 2 * step;
                if (expanded) {
                    canvas.fill(x + step, y + step * 2, span, 2, color);
                } else {
                    canvas.fill(x + step * 2, y + step, 2, span, color);
                }
            }
        }
    }
}
