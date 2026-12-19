package dev.vfyjxf.cloudlib.api.ui.tooltip;

import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.util.ScreenUtil;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * Stateful controller managing Shift-pinned interactive tooltips inside a
 * {@link dev.vfyjxf.cloudlib.api.ui.base.Scene}.
 *
 * <p>Lifecycle:
 * <ol>
 *   <li>Pinned when the user holds/presses Shift while hovering a tooltip containing at least one
 *       {@link InteractiveTooltipComponent}.</li>
 *   <li>Once the pointer enters the pinned tooltip bounds, releasing Shift keeps it pinned so the
 *       user can comfortably scroll and click with one hand.</li>
 *   <li>Pointer moves inside the bounds update hovered sub-elements and optional nested tooltips;
 *       scroll and click events are routed to the hit {@link InteractiveTooltipComponent}.</li>
 *   <li>Dismissed by pressing Escape, clicking outside the pinned bounds, or moving outside both
 *       the pinned bounds and the source widget once Shift is released.</li>
 * </ol>
 */
public final class PinnedTooltipController {

    private static final int bridgeMargin = 6;

    private @Nullable Tooltip pinnedTooltip;
    private ScreenUtil.@Nullable TooltipLayout layout;
    private List<ClientTooltipComponent> components = List.of();
    private int[] yOffsets = new int[0];
    private int[] heights = new int[0];
    private int contentX;
    private int contentY;
    private int contentWidth;
    private int contentHeight;
    private Rect outerBounds = new Rect(0, 0, 0, 0);
    private @Nullable Widget sourceWidget;
    private boolean pointerEnteredBounds;
    private int activeHoverIndex = -1;
    private @Nullable Tooltip nestedTooltip;

    public boolean isPinned() {
        return pinnedTooltip != null && !components.isEmpty();
    }

    public @Nullable Tooltip pinnedTooltip() {
        return pinnedTooltip;
    }

    public Rect outerBounds() {
        return outerBounds;
    }

    public @Nullable Tooltip nestedTooltip() {
        return nestedTooltip;
    }

    public void pin(Tooltip tooltip, ScreenUtil.TooltipLayout resolvedLayout, @Nullable Widget sourceWidget) {
        clearHoverState();
        this.pinnedTooltip = tooltip;
        this.layout = resolvedLayout;
        this.components = resolvedLayout.components();
        this.yOffsets = resolvedLayout.componentYOffsets();
        this.heights = resolvedLayout.componentHeights();
        this.contentX = resolvedLayout.x();
        this.contentY = resolvedLayout.y();
        this.contentWidth = resolvedLayout.width();
        this.contentHeight = resolvedLayout.height();
        this.outerBounds = resolvedLayout.outerBounds();
        this.sourceWidget = sourceWidget;
        this.pointerEnteredBounds = false;
        this.nestedTooltip = null;
    }

    /**
     * Headless pinning helper for unit tests without requiring a live Minecraft font/renderer.
     */
    public void pinHeadless(
        Tooltip tooltip,
        List<ClientTooltipComponent> components,
        int contentX,
        int contentY,
        int contentWidth,
        int[] heights,
        @Nullable Widget sourceWidget
    ) {
        clearHoverState();
        this.pinnedTooltip = tooltip;
        this.layout = null;
        this.components = List.copyOf(components);
        this.heights = heights.clone();
        this.yOffsets = new int[heights.length];
        int y = 0;
        for (int i = 0; i < heights.length; i++) {
            this.yOffsets[i] = y;
            y += heights[i] + (i == 0 ? 2 : 0);
        }
        this.contentX = contentX;
        this.contentY = contentY;
        this.contentWidth = contentWidth;
        this.contentHeight = Math.max(0, y - (heights.length == 1 ? 2 : 0));
        this.outerBounds = new Rect(contentX - 4, contentY - 4, contentWidth + 8, this.contentHeight + 8);
        this.sourceWidget = sourceWidget;
        this.pointerEnteredBounds = false;
        this.nestedTooltip = null;
    }

    public void unpin() {
        clearHoverState();
        this.pinnedTooltip = null;
        this.layout = null;
        this.components = List.of();
        this.yOffsets = new int[0];
        this.heights = new int[0];
        this.outerBounds = new Rect(0, 0, 0, 0);
        this.sourceWidget = null;
        this.pointerEnteredBounds = false;
        this.nestedTooltip = null;
    }

    public boolean contains(double mouseX, double mouseY) {
        return isPinned() && outerBounds.contains(mouseX, mouseY);
    }

    /**
     * Handles pointer motion while pinned.
     *
     * @return {@code true} if the pinned tooltip remains active and handled pointer state
     */
    public boolean handleMouseMoved(double mouseX, double mouseY, boolean shiftDown) {
        if (!isPinned()) {
            return false;
        }
        if (outerBounds.contains(mouseX, mouseY)) {
            pointerEnteredBounds = true;
            updateComponentHover(mouseX, mouseY);
            return true;
        }
        clearHoverState();
        if (shiftDown) {
            return true;
        }
        // Keep pinned while moving directly from the source widget toward the tooltip if still near the bridge,
        // or release once the pointer leaves after having entered.
        if (pointerEnteredBounds) {
            unpin();
            return false;
        }
        if (isNearSourceOrBridge(mouseX, mouseY)) {
            return true;
        }
        unpin();
        return false;
    }

    public boolean handleMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!isPinned() || !outerBounds.contains(mouseX, mouseY)) {
            return false;
        }
        pointerEnteredBounds = true;
        int idx = findComponentIndex(mouseY);
        if (idx >= 0 && components.get(idx) instanceof InteractiveTooltipComponent interactive) {
            double localX = mouseX - contentX;
            double localY = mouseY - (contentY + yOffsets[idx]);
            if (interactive.onScroll(localX, localY, scrollX, scrollY)) {
                interactive.onHover(localX, localY);
                nestedTooltip = interactive.nestedTooltip(localX, localY);
                return true;
            }
        }
        // Even if the hovered line is a non-scrollable header, forward scroll to the first interactive component
        // inside the pinned tooltip so scrolling anywhere inside the card feels natural.
        for (int i = 0; i < components.size(); i++) {
            if (components.get(i) instanceof InteractiveTooltipComponent interactive && interactive.isInteractive()) {
                double localX = mouseX - contentX;
                double localY = mouseY - (contentY + yOffsets[i]);
                if (interactive.onScroll(localX, localY, scrollX, scrollY)) {
                    return true;
                }
            }
        }
        return true;
    }

    public boolean handleMouseClicked(double mouseX, double mouseY, int button) {
        if (!isPinned()) {
            return false;
        }
        if (!outerBounds.contains(mouseX, mouseY)) {
            unpin();
            return true;
        }
        pointerEnteredBounds = true;
        int idx = findComponentIndex(mouseY);
        if (idx >= 0 && components.get(idx) instanceof InteractiveTooltipComponent interactive) {
            double localX = mouseX - contentX;
            double localY = mouseY - (contentY + yOffsets[idx]);
            boolean consumed = interactive.onClick(localX, localY, button);
            if (consumed && interactive.dismissesOnClick()) {
                unpin();
            }
            return true;
        }
        return true;
    }

    public boolean handleKeyPressed(int keyCode) {
        if (!isPinned()) {
            return false;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            unpin();
            return true;
        }
        return false;
    }

    public void render(GuiGraphics graphics, int mouseX, int mouseY, int viewportWidth, int viewportHeight) {
        if (!isPinned() || layout == null) {
            return;
        }
        ScreenUtil.renderTooltipLayout(graphics, layout, true);
        if (nestedTooltip != null && nestedTooltip.notEmpty()) {
            ScreenUtil.renderNestedTooltip(graphics, nestedTooltip, outerBounds, mouseX, mouseY, viewportWidth, viewportHeight);
        }
    }

    private void updateComponentHover(double mouseX, double mouseY) {
        int idx = findComponentIndex(mouseY);
        if (idx != activeHoverIndex) {
            if (activeHoverIndex >= 0
                    && activeHoverIndex < components.size()
                    && components.get(activeHoverIndex) instanceof InteractiveTooltipComponent prev) {
                prev.onHoverExit();
            }
            activeHoverIndex = idx;
        }
        if (idx >= 0 && components.get(idx) instanceof InteractiveTooltipComponent interactive) {
            double localX = mouseX - contentX;
            double localY = mouseY - (contentY + yOffsets[idx]);
            interactive.onHover(localX, localY);
            nestedTooltip = interactive.nestedTooltip(localX, localY);
        } else {
            nestedTooltip = null;
        }
    }

    private void clearHoverState() {
        if (activeHoverIndex >= 0
                && activeHoverIndex < components.size()
                && components.get(activeHoverIndex) instanceof InteractiveTooltipComponent prev) {
            prev.onHoverExit();
        }
        activeHoverIndex = -1;
        nestedTooltip = null;
    }

    private int findComponentIndex(double mouseY) {
        double relY = mouseY - contentY;
        if (relY < 0 || relY > contentHeight) {
            return -1;
        }
        for (int i = 0; i < components.size(); i++) {
            int top = yOffsets[i];
            int bottom = top + heights[i];
            if (relY >= top && relY < bottom) {
                return i;
            }
        }
        return -1;
    }

    private boolean isNearSourceOrBridge(double mouseX, double mouseY) {
        if (sourceWidget != null && sourceWidget.lifecycle().mounted()) {
            var pos = sourceWidget.localToScene(0, 0);
            double sx = pos.x;
            double sy = pos.y;
            double sw = sourceWidget.width();
            double sh = sourceWidget.height();
            double minX = Math.min(sx, outerBounds.x()) - bridgeMargin;
            double minY = Math.min(sy, outerBounds.y()) - bridgeMargin;
            double maxX = Math.max(sx + sw, outerBounds.x() + outerBounds.width()) + bridgeMargin;
            double maxY = Math.max(sy + sh, outerBounds.y() + outerBounds.height()) + bridgeMargin;
            return mouseX >= minX && mouseX <= maxX && mouseY >= minY && mouseY <= maxY;
        }
        return false;
    }
}
