package dev.vfyjxf.cloudlib.api.ui.exclusion;

import java.util.Optional;

/**
 * Active opt-in lease for stencil-based screen region sensing.
 * <p>
 * The stencil capture pipeline only activates while at least one lease matching the active
 * {@link net.minecraft.client.gui.screens.Screen} is open. Call {@link #close()} (typically wired
 * to {@link dev.vfyjxf.cloudlib.api.ui.base.SceneHandle#onCleanup}) when the consuming component
 * unmounts or hides.
 */
public interface ScreenExclusionLease extends AutoCloseable {

    ScreenExclusionQuery query();

    boolean isActive();

    /**
     * Marks the current screen's sensed exclusions dirty and requests an immediate capture burst.
     */
    void invalidate();

    /**
     * Returns the latest snapshot scoped to this lease's query (including ROI cropping), if any.
     */
    Optional<ScreenOccupancySnapshot> latest();

    @Override
    void close();
}
