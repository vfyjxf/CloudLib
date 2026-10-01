package dev.vfyjxf.cloudlib.samples;

import dev.vfyjxf.cloudlib.api.math.FloatPos;
import dev.vfyjxf.cloudlib.api.ui.base.FocusNode;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetPath;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetTree;
import dev.vfyjxf.cloudlib.api.ui.drag.DragConsumer;
import dev.vfyjxf.cloudlib.api.ui.drag.DragProvider;
import dev.vfyjxf.cloudlib.api.ui.event.InputEvents;
import dev.vfyjxf.cloudlib.api.ui.floating.FloatingEffect;
import dev.vfyjxf.cloudlib.api.ui.floating.FloatingMiddlewares;
import dev.vfyjxf.cloudlib.api.ui.floating.FloatingPlacement;

import java.util.ArrayList;
import java.util.List;

/**
 * Compile-only usage showcase for {@code docs/kb/01-widget-tree.md}: widgets, lifecycle listeners,
 * tree traversal, focus and the floating pipeline.
 */
public final class WidgetTreeSamples {

    private WidgetTreeSamples() {}

    // region lifecycle

    /**
     * 01-widget-tree: lifecycle listeners must read the mount state from their parameters —
     * {@code scene()}/{@code context()}/{@code path()} are gated until {@code mount()} returns,
     * while {@code nodeId()} is already valid inside {@code onMount}.
     */
    public static WidgetGroup<Widget> lifecycleListeners() {
        WidgetGroup<Widget> panel = new WidgetGroup<>();
        panel.onInit(self -> self.addStyleClass("ready"));
        panel.onMount((scene, context, handle) -> {
            scene.layoutTree().markDirty(panel.nodeId());
            handle.onCleanup(() -> panel.removeStyleClass("ready"));
        });
        panel.onUnmount(() -> panel.removeStyleClass("ready"));
        panel.onDestroy(self -> panel.clear());
        return panel;
    }

    // endregion

    // region traversal

    /**
     * 01-widget-tree: {@code WidgetTree} walks are static and stream-free — return
     * {@code TraversalControl} to prune a subtree, and store paths as {@code WidgetPath},
     * never as the callback-scoped {@code AncestryView}.
     */
    public static List<WidgetPath> visiblePaths(Widget root) {
        List<WidgetPath> paths = new ArrayList<>();
        Widget first = WidgetTree.findFirst(root, false, -1, Widget::visible);
        if (first != null) {
            paths.add(WidgetTree.pathToRoot(first));
        }
        WidgetTree.walkBreadthFirst(root, true, -1, (widget, depth) -> {
            if (!widget.visible()) {
                return WidgetTree.TraversalControl.skipChildren;
            }
            paths.add(WidgetTree.pathToRoot(widget));
            return WidgetTree.TraversalControl.proceed;
        });
        return paths;
    }

    // endregion

    // region focus

    /**
     * 01-widget-tree: one {@code FocusNode} per widget, and a click group closes itself through
     * {@code onClickOutside} when a click lands outside every member.
     */
    public static void focusAndClickGroup(Widget popup, Widget field) {
        FocusNode node = new FocusNode();
        field.setFocusNode(node);
        popup.setClickGroup("demo.popup");
        popup.onClickOutside(context -> popup.setVisible(false));
        if (field.lifecycle().mounted()) {
            node.requestFocus();
        }
    }

    // endregion

    // region floating

    /**
     * 01-widget-tree: {@code FloatingEffect} is an {@code Effect} — it takes the widget out of
     * flow, moves it to the {@code floating} layer and drives its position every layout pass.
     */
    public static void floatingPopup(Widget anchor, Widget popup) {
        popup.useEffect(
            FloatingEffect.create(
                anchor,
                FloatingPlacement.bottom,
                FloatingMiddlewares.offset(8),
                FloatingMiddlewares.flip(),
                FloatingMiddlewares.shift(4)
            )
        );
    }

    // endregion

    // region drag & pointer

    /**
     * 01-widget-tree: a widget becomes a drag source by registering a {@code DragProvider}
     * performer while mounted — {@code Widget.setDraggable} only throws. The drop side registers a
     * {@code DragConsumer} whose predicate is consulted once, at release.
     */
    public static void dragProvider(Widget handle, Widget root, Widget zone) {
        handle.onMount(
            (scene, context, sceneHandle) -> handle
                    .addWeakPerformer(DragProvider.scenario, DragProvider.fromWidget(handle), handle)
        );
        root.onMount(
            (scene, context, sceneHandle) -> root
                    .addPerformer(DragConsumer.scenario, DragConsumer.consumeWidget((element, dragContext) -> {
                        FloatPos current = dragContext.getCurrent();
                        return zone.isMouseOver(current.x(), current.y());
                    }))
        );
    }

    /**
     * 01-widget-tree: mouse-move has no {@code Widget.onMouseMoved} helper — subscribe through
     * {@code onEvent}; the callback gets scene-space coordinates and reaches the hit-test target
     * only, so hovering ancestors are tracked with enter/leave instead.
     */
    public static void pointerTracking(Widget hoverTarget) {
        hoverTarget.onEvent(InputEvents.onMouseMoved, (mouseX, mouseY, context) -> {
            FloatPos local = hoverTarget.sceneToLocal(mouseX, mouseY);
            if (local.x() < 0 || local.y() < 0) {
                context.interrupt();
            }
        });
        hoverTarget.onMouseEnter((mouseX, mouseY, context) -> hoverTarget.addStyleClass("hover"));
        hoverTarget.onMouseLeave((mouseX, mouseY, context) -> hoverTarget.removeStyleClass("hover"));
    }

    // endregion
}
