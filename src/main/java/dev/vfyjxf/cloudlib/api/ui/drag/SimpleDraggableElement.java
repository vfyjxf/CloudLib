package dev.vfyjxf.cloudlib.api.ui.drag;

import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.InputContext;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.util.Checks;
import net.minecraft.client.gui.GuiGraphics;

/**
 * The element {@link DraggableElement#draggable(Widget)} hands out for a plain widget: it drags by
 * toggling the widget's own dragging flag and remembers the bounds the widget had when the drag
 * began, so a consumer can restore them. Moving the widget is the widget's business, not this
 * element's.
 */
class SimpleDraggableElement implements DraggableElement<Widget> {

    protected final Widget widget;
    private final Rect originalBounds;

    SimpleDraggableElement(Widget widget) {
        this.widget = Checks.checkNotNull(widget, "widget");
        this.originalBounds = widget.absoluteBounds().copy();
    }

    @Override
    public void dragStart(InputContext input, DragContext context) {
        widget.setDragging(true);
    }

    @Override
    public void dragEnd(InputContext input, DragContext context, double deltaX, double deltaY, boolean consumed) {
        widget.setDragging(false);
    }

    @Override
    public Widget value() {
        return widget;
    }

    @Override
    public Rect originalBounds() {
        return originalBounds;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks) {
        widget.render(graphics, mouseX, mouseY, partialTicks);
    }
}
