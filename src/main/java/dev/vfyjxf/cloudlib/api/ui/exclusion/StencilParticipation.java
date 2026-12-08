package dev.vfyjxf.cloudlib.api.ui.exclusion;

/**
 * Controls how a CloudLib {@link dev.vfyjxf.cloudlib.api.ui.base.Widget} interacts with active
 * stencil-based screen region capture.
 */
public enum StencilParticipation {
    /**
     * Inherits the enclosing widget or scene capture state.
     */
    inherit,

    /**
     * Pauses stencil recording while rendering this widget and its subtree so its own pixels
     * do not pollute detected exclusion areas (prevents self-occlusion).
     */
    ignore,

    /**
     * Explicitly forces stencil recording active while rendering this widget so other opted-in
     * components treat it as an occupied obstacle.
     */
    contribute
}
