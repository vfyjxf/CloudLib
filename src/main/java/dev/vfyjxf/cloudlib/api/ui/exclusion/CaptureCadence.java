package dev.vfyjxf.cloudlib.api.ui.exclusion;

/**
 * Controls how frequently stencil capture runs while an opt-in lease is active on a screen.
 */
public enum CaptureCadence {
    /**
     * Captures immediately in a short burst on screen open, resize, or user interaction,
     * then drops to a low-frequency heartbeat while the screen is idle.
     */
    reactive,

    /**
     * Captures on every rendered screen frame while the lease is active.
     */
    everyFrame,

    /**
     * Captures only when the screen opens, resizes, or a lease calls
     * {@link ScreenExclusionLease#invalidate()}.
     */
    onDemand
}
