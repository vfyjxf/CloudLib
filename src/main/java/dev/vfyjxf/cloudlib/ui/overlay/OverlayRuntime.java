package dev.vfyjxf.cloudlib.ui.overlay;

import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenExclusionLease;
import dev.vfyjxf.cloudlib.api.ui.overlay.OverlayContext;
import dev.vfyjxf.cloudlib.api.ui.overlay.OverlayEntry;
import dev.vfyjxf.cloudlib.api.ui.overlay.OverlayExclusion;
import net.minecraft.client.renderer.Rect2i;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Runtime state for an attached overlay.
 * <p>
 * Captures the entry–widget pair so that exclusion areas can be computed
 * in a type-safe way despite generic erasure.
 */
public final class OverlayRuntime<T extends Widget> {

    private final OverlayEntry<T> entry;
    private final T widget;
    private final @Nullable ScreenExclusionLease exclusionLease;

    public OverlayRuntime(OverlayEntry<T> entry, T widget) {
        this(entry, widget, null);
    }

    public OverlayRuntime(OverlayEntry<T> entry, T widget, @Nullable ScreenExclusionLease exclusionLease) {
        this.entry = entry;
        this.widget = widget;
        this.exclusionLease = exclusionLease;
    }

    public OverlayEntry<T> entry() {
        return entry;
    }

    public Widget widget() {
        return widget;
    }

    public @Nullable ScreenExclusionLease exclusionLease() {
        return exclusionLease;
    }

    public void closeExclusionLease() {
        if (exclusionLease != null) {
            exclusionLease.close();
        }
    }

    /**
     * The screen rectangles this overlay currently occupies — only what is
     * really presented this frame. A widget the renderer would skip (hidden
     * or being dragged) contributes nothing, and each reported rectangle is
     * clipped to the context screen, so a panel parked off-screen never
     * leaks its parked coordinates into the output.
     */
    public List<Rect2i> exclusionAreas(OverlayContext context) {
        if (!widget.shouldRender()) {
            return List.of();
        }
        OverlayExclusion<T> exclusion = entry.exclusion();
        if (exclusion == null) {
            return List.of();
        }
        List<Rect2i> areas = exclusion.areas(widget, context);
        if (areas.isEmpty()) {
            return List.of();
        }
        int screenWidth = context.width();
        int screenHeight = context.height();
        List<Rect2i> presented = new ArrayList<>(areas.size());
        for (Rect2i area : areas) {
            int left = Math.max(area.getX(), 0);
            int top = Math.max(area.getY(), 0);
            int right = Math.min(area.getX() + area.getWidth(), screenWidth);
            int bottom = Math.min(area.getY() + area.getHeight(), screenHeight);
            if (right <= left || bottom <= top) {
                continue;
            }
            presented.add(new Rect2i(left, top, right - left, bottom - top));
        }
        return List.copyOf(presented);
    }
}
