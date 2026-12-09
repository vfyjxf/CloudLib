package dev.vfyjxf.cloudlib.api.ui.tooltip;

import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import org.jspecify.annotations.Nullable;

/**
 * Optional extension of {@link ClientTooltipComponent} for tooltip components that support
 * pointer interaction (wheel scrolling, clicking, sub-item hover, and nested secondary tooltips)
 * when pinned via Shift inside a CloudLib {@link dev.vfyjxf.cloudlib.api.ui.base.Scene}.
 *
 * <p>When rendered outside a CloudLib scene (e.g. vanilla screens or JEI overlays), the component
 * gracefully degrades to a standard non-interactive {@link ClientTooltipComponent}.
 */
public interface InteractiveTooltipComponent extends ClientTooltipComponent {

    /**
     * Returns {@code true} if this component currently exposes interactive or scrollable behavior
     * and should trigger the Shift-pin hint / pinning workflow.
     */
    default boolean isInteractive() {
        return true;
    }

    /**
     * Handles a mouse wheel scroll event while the tooltip is pinned and the pointer is inside this
     * component's bounds. Coordinates are relative to this component's top-left corner.
     *
     * @return {@code true} if the scroll event was consumed
     */
    default boolean onScroll(double localX, double localY, double scrollX, double scrollY) {
        return false;
    }

    /**
     * Handles a mouse click while the tooltip is pinned and the pointer is inside this component's
     * bounds. Coordinates are relative to this component's top-left corner.
     *
     * @return {@code true} if the click event was consumed
     */
    default boolean onClick(double localX, double localY, int button) {
        return false;
    }

    /**
     * Called when the pointer moves inside this component while the tooltip is pinned.
     */
    default void onHover(double localX, double localY) {}

    /**
     * Called when the pointer leaves this component or the tooltip is unpinned.
     */
    default void onHoverExit() {}

    /**
     * Returns an optional secondary tooltip for the sub-element currently under
     * {@code (localX, localY)} (for example, an item cell inside a scrollable candidate grid).
     */
    default @Nullable Tooltip nestedTooltip(double localX, double localY) {
        return null;
    }

    /**
     * Returns {@code true} if consuming a click should automatically dismiss the pinned tooltip
     * (e.g. after navigating to a recipe or opening another view).
     */
    default boolean dismissesOnClick() {
        return false;
    }
}
