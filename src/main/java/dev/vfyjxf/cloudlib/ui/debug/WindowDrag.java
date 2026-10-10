package dev.vfyjxf.cloudlib.ui.debug;

/**
 * Starts a window drag. The chrome owns the drag state; the toolbar — which also sits
 * on the chrome's border and is therefore a natural grab handle — only asks for a drag
 * to begin, so neither side reaches into the other's fields.
 */
@FunctionalInterface
interface WindowDrag {

    void beginWindowDrag(double mouseX, double mouseY);
}
