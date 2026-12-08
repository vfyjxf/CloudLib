package dev.vfyjxf.cloudlib.api.ui.exclusion;

import dev.vfyjxf.cloudlib.internal.ui.exclusion.gl.ScreenRegionSensorImpl;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * Opt-in entry point for stencil-based screen region occupancy sensing.
 * <p>
 * Stencil capture incurs zero GPU or CPU overhead until a consumer acquires a
 * {@link ScreenExclusionLease} matching the currently open {@link Screen}.
 */
@ApiStatus.NonExtendable
public interface ScreenRegionSensor {

    static ScreenRegionSensor instance() {
        return ScreenRegionSensorImpl.instance();
    }

    /**
     * Acquires an opt-in sensing lease without a push listener (pull via {@link ScreenExclusionLease#latest()}).
     */
    default ScreenExclusionLease acquire(ScreenExclusionQuery query) {
        return acquire(query, ignored -> {});
    }

    /**
     * Acquires an opt-in sensing lease that invokes {@code onUpdate} whenever the stabilized
     * occupancy snapshot version changes for a matching screen.
     */
    ScreenExclusionLease acquire(ScreenExclusionQuery query, Consumer<ScreenOccupancySnapshot> onUpdate);

    /**
     * Returns the latest full-screen snapshot for {@code screen}, if sensing is active for it.
     * Never implicitly activates capture.
     */
    Optional<ScreenOccupancySnapshot> latest(@Nullable Screen screen);

    /**
     * Returns whether at least one active lease currently matches {@code screen}.
     */
    boolean isActiveFor(@Nullable Screen screen);

    /**
     * Triggers an immediate capture burst on the active screen when at least one lease is active.
     */
    void invalidate();

    /**
     * Executes {@code action} with stencil capture temporarily paused so custom overlays rendered
     * outside CloudLib's {@code Scene} pipeline (such as {@code ScreenEvent.Render.Post} docks)
     * do not stamp their own pixels into sensed exclusion regions.
     */
    void runUnrecorded(@Nullable GuiGraphics graphics, Runnable action);

    /**
     * Diagnostic counters and state for debugging and DevTools inspection.
     */
    Diagnostics diagnostics();

    record Diagnostics(
        int activeLeases,
        boolean capturingSupported,
        long capturesIssued,
        long readbacksCompleted,
        long readbacksDropped,
        int lastGridWidth,
        int lastGridHeight,
        int lastBaselineLevel,
        long lastDecodeMicros,
        long lastSnapshotVersion
    ) {}
}
