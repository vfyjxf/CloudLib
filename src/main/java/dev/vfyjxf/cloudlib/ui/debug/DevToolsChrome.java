package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.event.EventDispatch;
import dev.vfyjxf.cloudlib.api.event.context.BubbleContext;
import dev.vfyjxf.cloudlib.api.ui.InputContext;
import dev.vfyjxf.cloudlib.api.ui.base.SceneHost;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import dev.vfyjxf.cloudlib.api.ui.texture.VisualTexture;
import dev.vfyjxf.taffy.style.TaffyDimension;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The window's chrome and the drag/resize state machine behind it: the frame, the
 * tree/details splitter, the four corner grips, the dock-edge handle, and the
 * mouse-drag logic that moves and resizes the window they belong to.
 * <p>
 * The state machine drives the window through {@link Host} rather than touching its
 * fields, so the chrome and the layout it mutates can each live in one file.
 */
final class DevToolsChrome {

    /**
     * The window operations the drag/resize machine drives; implemented by the window
     * root, which owns the geometry, the two views and the overlay behind them.
     */
    interface Host {

        /** The dock geometry the chrome draws and drags. */
        DockLayout dockLayout();

        /** The screen the window is clamped inside. */
        SceneHost sceneHost();

        /** Re-applies the window bounds after a geometry change. */
        void applyBounds();

        /** Rebuilds the details view after a resize. */
        void refreshDetails();

        /** Moves the tree/details split to {@code mouseY}, in screen space. */
        void dragSplitterTo(double mouseY);

        /** Notifies the overlay after the dock edge was resized. */
        void onDockChanged();
    }

    /** Invisible corner hit box; larger than the visual grip so the grab is forgiving. */
    private static final int handleSize = 7;

    private final Host host;
    private final DockLayout dockLayout;
    private final WindowFrame frame;
    private final List<ResizeCorner> resizeCorners;
    private final DockResizeHandle dockResizeHandle;

    private boolean draggingWindow;
    private double grabDX;
    private double grabDY;
    private ResizeCorner.@Nullable Corner resizingCorner;
    private boolean splitting;
    private boolean dockResizing;

    DevToolsChrome(
        Host host,
        DockLayout dockLayout,
        ToolBar toolBar,
        WidgetTreeView treeView,
        WidgetDetailsView detailsView
    ) {
        this.host = host;
        this.dockLayout = dockLayout;

        Splitter splitter = new Splitter();
        dockResizeHandle = new DockResizeHandle();
        resizeCorners = new ArrayList<>();
        for (ResizeCorner.Corner corner : ResizeCorner.Corner.values()) {
            resizeCorners.add(new ResizeCorner(corner));
        }
        frame = new WindowFrame(toolBar, treeView, splitter, detailsView);
    }

    /** The frame the window root positions and hangs off its own tree. */
    WidgetGroup<Widget> frame() {
        return frame;
    }

    /** Shows only the handles that match the current dock mode and re-applies their style. */
    void syncHandles() {
        DockMode mode = dockLayout.mode();
        for (ResizeCorner corner : resizeCorners) {
            corner.setVisible(mode == DockMode.floating);
        }
        dockResizeHandle.setVisible(mode.isDocked());
        dockResizeHandle.useStyle(dockResizeHandle.handleStyle());
    }

    void beginWindowDrag(double mouseX, double mouseY) {
        draggingWindow = true;
        grabDX = mouseX - dockLayout.x();
        grabDY = mouseY - dockLayout.y();
    }

    void endDrag() {
        draggingWindow = false;
        resizingCorner = null;
        splitting = false;
        dockResizing = false;
        dockLayout.endResize();
    }

    EventDispatch onMouseDragged(InputContext input, double dragX, double dragY, BubbleContext context) {
        double mx = input.mouseX(), my = input.mouseY();

        if (draggingWindow && dockLayout.mode() == DockMode.floating) {
            float nx = (float) (mx - grabDX);
            float ny = (float) (my - grabDY);
            dockLayout.setWindowBounds(nx, ny, dockLayout.width(), dockLayout.height());
            host.applyBounds();
            context.consume();
            return EventDispatch.consumed;
        }

        ResizeCorner.@Nullable Corner corner = resizingCorner;
        if (corner != null && dockLayout.mode() == DockMode.floating) {
            float left = dockLayout.x();
            float top = dockLayout.y();
            float right = left + dockLayout.width();
            float bottom = top + dockLayout.height();
            float screenW = host.sceneHost().width();
            float screenH = host.sceneHost().height();
            float newX = left, newY = top, newW = dockLayout.width(), newH = dockLayout.height();

            switch (corner) {
                case topLeft -> {
                    newX = (float) Math.max(0, Math.min(mx, right - DebugTheme.minWidth));
                    newY = (float) Math.max(0, Math.min(my, bottom - DebugTheme.minHeight));
                    newW = right - newX;
                    newH = bottom - newY;
                }
                case topRight -> {
                    newY = (float) Math.max(0, Math.min(my, bottom - DebugTheme.minHeight));
                    newW = (float) Math.max(DebugTheme.minWidth, Math.min(mx, screenW) - left);
                    newH = bottom - newY;
                }
                case bottomLeft -> {
                    newX = (float) Math.max(0, Math.min(mx, right - DebugTheme.minWidth));
                    newW = right - newX;
                    newH = (float) Math.max(DebugTheme.minHeight, Math.min(my, screenH) - top);
                }
                case bottomRight -> {
                    newW = (float) Math.max(DebugTheme.minWidth, Math.min(mx, screenW) - left);
                    newH = (float) Math.max(DebugTheme.minHeight, Math.min(my, screenH) - top);
                }
            }

            dockLayout.setWindowBounds(newX, newY, newW, newH);
            host.applyBounds();
            host.refreshDetails();
            context.consume();
            return EventDispatch.consumed;
        }

        if (splitting) {
            host.dragSplitterTo(my);
            context.consume();
            return EventDispatch.consumed;
        }

        if (dockResizing) {
            dockLayout.updateResize(mx, my);
            host.applyBounds();
            host.onDockChanged();
            context.consume();
            return EventDispatch.consumed;
        }

        return EventDispatch.pass;
    }

    EventDispatch onMouseReleased(InputContext input, BubbleContext context) {
        endDrag();
        return EventDispatch.pass;
    }

    /**
     * The floating / docked window chrome. The {@code --window} nine-slice carries
     * the body and its own title bar, so the frame paints no band of its own; only
     * the toolbar's lower hairline — and, when the theme declares no window material,
     * a hairline outline in its place — is drawn on top.
     */
    private final class WindowFrame extends WidgetGroup<Widget> {

        WindowFrame(ToolBar toolBar, WidgetTreeView treeView, Splitter splitter, WidgetDetailsView detailsView) {
            addWidget(toolBar);

            WidgetGroup<Widget> body = new WidgetGroup<>();
            body.useStyle(
                UIStyle.of(
                    UIStyles.widthOf(TaffyDimension.percent(1f)),
                    UIStyles.flexGrow(1),
                    UIStyles.minHeight(0),
                    UIStyles.flexColumn()
                )
            );
            body.addWidget(treeView);
            body.addWidget(splitter);
            body.addWidget(detailsView);
            addWidget(body);

            for (ResizeCorner corner : resizeCorners) {
                addWidget(corner);
            }
            addWidget(dockResizeHandle);

            // Allow dragging the window from the frame border / padding area
            onMouseClicked((input, context) -> {
                if (dockLayout.mode() != DockMode.floating) return EventDispatch.pass;
                double mx = input.mouseX(), my = input.mouseY();
                // Only start drag if the click is in the border/padding area
                // (not on the toolbar or body which have their own handlers)
                int pad = DebugTheme.padWindow;
                int w = width();
                int h = height();
                boolean inBorder = mx < pad || my < pad || mx > w - pad || my > h - pad;
                if (inBorder && !isOverAnyResizeCorner(mx, my)) {
                    beginWindowDrag(mx, my);
                    context.consume();
                    return EventDispatch.consumed;
                }
                return EventDispatch.pass;
            });
        }

        private boolean isOverAnyResizeCorner(double mx, double my) {
            for (ResizeCorner corner : resizeCorners) {
                if (corner.visible() && corner.isMouseOver(mx, my)) return true;
            }
            return false;
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            int w = width();
            int h = height();

            // The window material carries the body and its title bar. With no
            // material declared, leave the body transparent and outline it.
            VisualTexture window = DebugTheme.inkTex(style(), DebugTheme.windowTextureVar);
            if (window != null && !window.isEmpty()) {
                canvas.texture(window, 0, 0, w, h);
            } else {
                canvas.strokeRect(0, 0, w, h, DebugTheme.ink(style(), DebugTheme.panelBorderVar), 1);
            }

            int headerH = DebugTheme.padWindow + DebugTheme.toolbarHeight;
            canvas.fill(0, headerH, w, 1, DebugTheme.ink(style(), DebugTheme.panelBorderVar));
        }
    }

    private final class Splitter extends Widget {

        private boolean hovered;

        Splitter() {
            useStyle(
                UIStyle.of(
                    UIStyles.widthOf(TaffyDimension.percent(1f)),
                    UIStyles.heightOf(DebugTheme.splitterHeight),
                    UIStyles.flexShrink(0)
                )
            );
            onMouseClicked((input, context) -> {
                splitting = true;
                context.consume();
                return EventDispatch.consumed;
            });
            onMouseEnter((mouseX, mouseY, context) -> {
                hovered = true;
                CursorHelper.set(CursorHelper.vresize);
            });
            onMouseLeave((mouseX, mouseY, context) -> {
                hovered = false;
                CursorHelper.reset();
            });
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            int w = width();
            int h = height();
            int grip = DebugTheme.splitterGrip;
            int gripX = (w - grip) / 2;
            int gripY = (h - grip) / 2;
            int color = hovered || splitting
                    ? DebugTheme.ink(style(), DebugTheme.accentVar)
                    : DebugTheme.ink(style(), DebugTheme.textFaintVar);
            DevIcons.draw(DevIcons.Icon.grip, canvas, gripX, gripY, grip, color);
        }
    }

    private final class ResizeCorner extends Widget {

        enum Corner {
            topLeft, topRight, bottomLeft, bottomRight
        }

        private final Corner corner;

        ResizeCorner(Corner corner) {
            this.corner = corner;
            useStyle(cornerStyle());
            onMouseClicked((input, context) -> {
                resizingCorner = corner;
                context.consume();
                return EventDispatch.consumed;
            });
            onMouseEnter((mouseX, mouseY, context) -> CursorHelper.set(switch (corner) {
                case topLeft, bottomRight -> CursorHelper.nwse;
                case topRight, bottomLeft -> CursorHelper.nesw;
            }));
            onMouseLeave((mouseX, mouseY, context) -> CursorHelper.reset());
        }

        private UIStyle cornerStyle() {
            return switch (corner) {
                case topLeft -> UIStyle.of(
                    UIStyles.positionAbsolute(),
                    UIStyles.insetTop(0),
                    UIStyles.insetLeft(0),
                    UIStyles.sizeOf(handleSize, handleSize)
                );
                case topRight -> UIStyle.of(
                    UIStyles.positionAbsolute(),
                    UIStyles.insetTop(0),
                    UIStyles.insetRight(0),
                    UIStyles.sizeOf(handleSize, handleSize)
                );
                case bottomLeft -> UIStyle.of(
                    UIStyles.positionAbsolute(),
                    UIStyles.insetBottom(0),
                    UIStyles.insetLeft(0),
                    UIStyles.sizeOf(handleSize, handleSize)
                );
                case bottomRight -> UIStyle.of(
                    UIStyles.positionAbsolute(),
                    UIStyles.insetBottom(0),
                    UIStyles.insetRight(0),
                    UIStyles.sizeOf(handleSize, handleSize)
                );
            };
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            // resize corner is invisible; hit testing still handles the drag
        }
    }

    private final class DockResizeHandle extends Widget {

        DockResizeHandle() {
            onMouseClicked((input, context) -> {
                dockResizing = true;
                dockLayout.startResize(input.mouseX(), input.mouseY());
                context.consume();
                return EventDispatch.consumed;
            });
            onMouseEnter((mouseX, mouseY, context) -> CursorHelper.set(switch (dockLayout.mode()) {
                case dockLeft, dockRight -> CursorHelper.hresize;
                case dockTop, dockBottom -> CursorHelper.vresize;
                default -> CursorHelper.arrow;
            }));
            onMouseLeave((mouseX, mouseY, context) -> CursorHelper.reset());
        }

        private UIStyle handleStyle() {
            return switch (dockLayout.mode()) {
                case dockRight -> UIStyle.of(
                    UIStyles.positionAbsolute(),
                    UIStyles.insetLeft(0),
                    UIStyles.insetTop(0),
                    UIStyles.insetBottom(0),
                    UIStyles.widthOf(4),
                    UIStyles.heightOf(TaffyDimension.percent(1f))
                );
                case dockLeft -> UIStyle.of(
                    UIStyles.positionAbsolute(),
                    UIStyles.insetRight(0),
                    UIStyles.insetTop(0),
                    UIStyles.insetBottom(0),
                    UIStyles.widthOf(4),
                    UIStyles.heightOf(TaffyDimension.percent(1f))
                );
                case dockBottom -> UIStyle.of(
                    UIStyles.positionAbsolute(),
                    UIStyles.insetLeft(0),
                    UIStyles.insetRight(0),
                    UIStyles.insetTop(0),
                    UIStyles.widthOf(TaffyDimension.percent(1f)),
                    UIStyles.heightOf(4)
                );
                case dockTop -> UIStyle.of(
                    UIStyles.positionAbsolute(),
                    UIStyles.insetLeft(0),
                    UIStyles.insetRight(0),
                    UIStyles.insetBottom(0),
                    UIStyles.widthOf(TaffyDimension.percent(1f)),
                    UIStyles.heightOf(4)
                );
                default -> UIStyle.of(UIStyles.positionAbsolute(), UIStyles.sizeOf(0, 0));
            };
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            // dock resize handle is invisible; it only provides the hit area
        }
    }
}
