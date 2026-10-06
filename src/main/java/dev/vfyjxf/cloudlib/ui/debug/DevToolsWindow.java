package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.event.EventDispatch;
import dev.vfyjxf.cloudlib.api.event.context.BubbleContext;
import dev.vfyjxf.cloudlib.api.math.Insets;
import dev.vfyjxf.cloudlib.api.math.Pos;
import dev.vfyjxf.cloudlib.api.ui.InputContext;
import dev.vfyjxf.cloudlib.api.ui.base.SceneHost;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.style.StyleContext;
import dev.vfyjxf.cloudlib.api.ui.style.StyleVar;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import dev.vfyjxf.cloudlib.api.ui.texture.VisualTexture;
import dev.vfyjxf.cloudlib.ui.widget.ButtonWidget;
import dev.vfyjxf.cloudlib.ui.widget.SpacerWidget;
import dev.vfyjxf.taffy.geometry.FloatSize;
import dev.vfyjxf.taffy.style.TaffyDimension;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * DevTools window / dock panel root.
 */
final class DevToolsWindow extends WidgetGroup<Widget> {

    /** Edge length of a toolbar button — the design token, aliased for brevity. */
    private static final int toolSize = DebugTheme.toolSize;
    /** Shared horizontal gap between adjacent toolbar buttons. */
    private static final int toolGap = DebugTheme.gapTool;
    /** Accent logo mark that closes the wordmark. */
    private static final int logoSize = 6;
    /** Gap between the wordmark text and its logo mark. */
    private static final int wordmarkGap = DebugTheme.gapTool;
    private static final String wordmarkText = "DevTools";
    /** Below this toolbar width the wordmark steps aside for the tools. */
    private static final int wordmarkMinWidth = 200;
    /** Invisible corner hit box; larger than the visual grip so the grab is forgiving. */
    private static final int handleSize = 7;

    /** Popup dimensions, shared by the menu constructors and their positioning paths. */
    private static final int dockMenuWidth = toolSize + 2 * DebugTheme.padCard;
    private static final int dockMenuHeight = DockMode.values().length * toolSize
            + (DockMode.values().length - 1) * DebugTheme.gapTool
            + 2 * DebugTheme.padCard;
    private static final int valueMenuWidth = 56;
    private static final int scaleMenuHeight = 5 * DebugTheme.rowHeight
            + 4 * DebugTheme.gapTool
            + 2 * DebugTheme.padCard;
    private static final int zoomMenuHeight = DebugOverlayImpl.zoomLevels.length * DebugTheme.rowHeight
            + (DebugOverlayImpl.zoomLevels.length - 1) * DebugTheme.gapTool
            + 2 * DebugTheme.padCard;
    private static final int overflowMenuWidth = toolSize + 2 * DebugTheme.padCard;

    private final DebugOverlayImpl overlay;
    private final SceneHost host;
    private final DockLayout dockLayout;
    private final WindowFrame windowFrame;
    private final DockMenu dockMenu;
    private final ScaleMenu scaleMenu;
    private final OverflowMenu overflowMenu;
    private final ToolBar toolBar;

    private final List<Tool> tools;
    private Tool pick;
    private Tool highlight;
    private Tool dock;
    private Tool zoom;
    private Tool scale;

    private final WidgetTreeView treeView;
    private final WidgetDetailsView detailsView;
    private final Splitter splitter;
    private final List<ResizeCorner> resizeCorners;
    private final DockResizeHandle dockResizeHandle;
    private final ZoomMenu zoomMenu;

    private float treeRatio = 0.45f;
    private boolean draggingWindow;
    private double grabDX;
    private double grabDY;
    private ResizeCorner.@Nullable Corner resizingCorner;
    private boolean splitting;
    private boolean dockResizing;

    DevToolsWindow(DebugOverlayImpl overlay, SceneHost host) {
        this.overlay = overlay;
        this.host = host;
        this.dockLayout = new DockLayout(host.width(), host.height());

        useStyle(UIStyle.of(UIStyles.sizeFull()));
        // The overlay root carries a stylesheet class so a theme can target the
        // inspector — the --devtools-* tokens resolve on this node and inherit
        // to every panel, card and menu below it.
        addStyleClass("devtools");

        treeView = new WidgetTreeView(overlay);
        detailsView = new WidgetDetailsView(overlay);
        splitter = new Splitter();
        dockResizeHandle = new DockResizeHandle();
        resizeCorners = new ArrayList<>();
        for (ResizeCorner.Corner corner : ResizeCorner.Corner.values()) {
            resizeCorners.add(new ResizeCorner(corner));
        }

        UIStyle base = UIStyle.of(UIStyles.sizeOf(toolSize, toolSize), UIStyles.flexShrink(0));
        pick = createPick(base);
        highlight = createHighlight(base);
        Tool refresh = createRefresh(base);
        dock = createDock(base);
        zoom = createZoom(base);
        scale = createScale(base);
        tools = List.of(pick, highlight, refresh, dock, zoom, scale);
        // Semantic grouping: [pick|highlight] [refresh] [dock] [zoom|scale].
        // Tools are laid out flat with a uniform gap, so the head of every group
        // after the first carries the surplus that widens its gap to gapGroup.
        int[] leadGaps = {0, toolGap, DebugTheme.gapGroup, DebugTheme.gapGroup, DebugTheme.gapGroup, toolGap};
        for (int i = 0; i < tools.size(); i++) tools.get(i).setLeadGap(leadGaps[i]);
        overflowMenu = new OverflowMenu(tools);
        toolBar = new ToolBar(tools, overflowMenu);
        windowFrame = new WindowFrame();
        dockMenu = new DockMenu();
        scaleMenu = new ScaleMenu();
        zoomMenu = new ZoomMenu();

        dockMenu.setVisible(false);
        scaleMenu.setVisible(false);
        zoomMenu.setVisible(false);
        overflowMenu.setVisible(false);

        addWidget(windowFrame);
        addWidget(dockMenu);
        addWidget(scaleMenu);
        addWidget(zoomMenu);
        addWidget(overflowMenu);

        onMouseClick(this::onRootMouseClick, true);
        onMouseDragged(this::onRootMouseDragged);
        onMouseReleased(this::onRootMouseReleased);

        syncButtons();
        applyBounds();
    }

    // region api used by overlay

    DockLayout dockLayout() {
        return dockLayout;
    }

    boolean isOverPanel(double mouseX, double mouseY) {
        return windowFrame.isMouseOver(mouseX, mouseY)
                || (dockMenu.visible() && dockMenu.isMouseOver(mouseX, mouseY))
                || (scaleMenu.visible() && scaleMenu.isMouseOver(mouseX, mouseY))
                || (zoomMenu.visible() && zoomMenu.isMouseOver(mouseX, mouseY))
                || (overflowMenu.visible() && overflowMenu.isMouseOver(mouseX, mouseY));
    }

    void setSelected(@Nullable Widget widget) {
        treeView.setSelected(widget);
        detailsView.setTarget(widget);
    }

    void refreshTree() {
        treeView.refresh();
    }

    void syncButtons() {
        for (Tool tool : tools) tool.sync();
    }

    void clampToScreen() {
        dockLayout.setScreenSize(host.width(), host.height());
        applyBounds();
    }

    Insets contentInsets() {
        if (!dockLayout.mode().isDocked()) return Insets.zero;
        float scale = overlay.devToolsScale();
        float w = dockLayout.width() * scale;
        float h = dockLayout.height() * scale;
        return switch (dockLayout.mode()) {
            case dockRight -> new Insets(0, (int) w, 0, 0);
            case dockLeft -> new Insets(0, 0, 0, (int) w);
            case dockTop -> new Insets((int) h, 0, 0, 0);
            case dockBottom -> new Insets(0, 0, (int) h, 0);
            default -> Insets.zero;
        };
    }

    void updateScaleButton() {
        scale.sync();
    }

    // endregion

    // region window layout

    private void setDockMode(DockMode mode) {
        dockLayout.setMode(mode);
        applyBounds();
        overlay.onDockChanged();
        dockMenu.setVisible(false);
    }

    private void applyBounds() {
        dockLayout.setScreenSize(host.width(), host.height());

        float x = dockLayout.x();
        float y = dockLayout.y();
        float w = dockLayout.width();
        float h = dockLayout.height();

        windowFrame.useStyle(
            UIStyle.of(
                UIStyles.positionAbsolute(),
                UIStyles.insetLeft(x),
                UIStyles.insetTop(y),
                UIStyles.sizeOf(w, h),
                UIStyles.flexColumn(),
                UIStyles.padding(DebugTheme.padWindow)
            )
        );

        treeView.useStyle(
            UIStyle.of(
                UIStyles.widthOf(TaffyDimension.percent(1f)),
                UIStyles.heightOf(TaffyDimension.percent(treeRatio)),
                UIStyles.minHeight(0),
                UIStyles.flexShrink(0),
                UIStyles.flexColumn()
            )
        );

        detailsView.useStyle(
            UIStyle.of(
                UIStyles.widthOf(TaffyDimension.percent(1f)),
                UIStyles.flexGrow(1),
                UIStyles.minHeight(0),
                UIStyles.flexColumn()
            )
        );

        for (ResizeCorner corner : resizeCorners) {
            corner.setVisible(dockLayout.mode() == DockMode.floating);
        }
        dockResizeHandle.setVisible(dockLayout.mode().isDocked());
        dockResizeHandle.useStyle(dockResizeHandle.handleStyle());

        syncButtons();
    }

    private static DevIcons.Icon modeIcon(DockMode mode) {
        return switch (mode) {
            case floating -> DevIcons.Icon.dockFloat;
            case dockRight -> DevIcons.Icon.dockRight;
            case dockLeft -> DevIcons.Icon.dockLeft;
            case dockTop -> DevIcons.Icon.dockTop;
            case dockBottom -> DevIcons.Icon.dockBottom;
        };
    }

    // endregion

    // region input

    private void beginWindowDrag(double mouseX, double mouseY) {
        draggingWindow = true;
        grabDX = mouseX - dockLayout.x();
        grabDY = mouseY - dockLayout.y();
    }

    private void endDrag() {
        draggingWindow = false;
        resizingCorner = null;
        splitting = false;
        dockResizing = false;
        dockLayout.endResize();
    }

    private EventDispatch onRootMouseClick(InputContext input, int clickCount, BubbleContext context) {
        double mx = input.mouseX(), my = input.mouseY();
        if (isOverOpenMenu(mx, my)) return EventDispatch.pass;
        if (toolBar.isOverMenuToggler(mx, my)) return EventDispatch.pass;
        closeAllMenus();
        return EventDispatch.pass;
    }

    private boolean isOverOpenMenu(double mx, double my) {
        return (dockMenu.visible() && dockMenu.isMouseOver(mx, my))
                || (scaleMenu.visible() && scaleMenu.isMouseOver(mx, my))
                || (zoomMenu.visible() && zoomMenu.isMouseOver(mx, my))
                || (overflowMenu.visible() && overflowMenu.isMouseOver(mx, my));
    }

    private void closeAllMenus() {
        dockMenu.setVisible(false);
        scaleMenu.setVisible(false);
        zoomMenu.setVisible(false);
        toolBar.closeOverflow();
    }

    private EventDispatch onRootMouseDragged(InputContext input, double dragX, double dragY, BubbleContext context) {
        double mx = input.mouseX(), my = input.mouseY();

        if (draggingWindow && dockLayout.mode() == DockMode.floating) {
            float nx = (float) (mx - grabDX);
            float ny = (float) (my - grabDY);
            dockLayout.setWindowBounds(nx, ny, dockLayout.width(), dockLayout.height());
            applyBounds();
            context.consume();
            return EventDispatch.consumed;
        }

        ResizeCorner.@Nullable Corner corner = resizingCorner;
        if (corner != null && dockLayout.mode() == DockMode.floating) {
            float left = dockLayout.x();
            float top = dockLayout.y();
            float right = left + dockLayout.width();
            float bottom = top + dockLayout.height();
            float screenW = host.width();
            float screenH = host.height();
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
            applyBounds();
            detailsView.refresh();
            context.consume();
            return EventDispatch.consumed;
        }

        if (splitting) {
            float total = treeView.height() + detailsView.height() + DebugTheme.splitterHeight;
            if (total > 0) {
                float ratio = (float) (my - treeView.absolutePos().y()) / total;
                treeRatio = Math.max(0.15f, Math.min(0.85f, ratio));
                treeView.useStyle(
                    UIStyle.of(
                        UIStyles.widthOf(TaffyDimension.percent(1f)),
                        UIStyles.heightOf(TaffyDimension.percent(treeRatio)),
                        UIStyles.minHeight(0),
                        UIStyles.flexShrink(0),
                        UIStyles.flexColumn()
                    )
                );
            }
            context.consume();
            return EventDispatch.consumed;
        }

        if (dockResizing) {
            dockLayout.updateResize(mx, my);
            applyBounds();
            overlay.onDockChanged();
            context.consume();
            return EventDispatch.consumed;
        }

        return EventDispatch.pass;
    }

    private EventDispatch onRootMouseReleased(InputContext input, BubbleContext context) {
        endDrag();
        return EventDispatch.pass;
    }

    // endregion

    // region tools

    private Tool createPick(UIStyle base) {
        return new Tool(
            "pick",
            DevIcons.Icon.picker,
            () -> overlay.setInspectMode(!overlay.inspectMode()),
            () -> overlay.inspectMode(),
            base,
            () -> {
                ((IconButton) pick.main).sync();
                ((IconButton) pick.overflow).sync();
            }
        );
    }

    private Tool createHighlight(UIStyle base) {
        return new Tool(
            "highlight",
            DevIcons.Icon.highlight,
            () -> overlay.setHighlightEnabled(!overlay.highlightEnabled()),
            () -> overlay.highlightEnabled(),
            base,
            () -> {
                ((IconButton) highlight.main).sync();
                ((IconButton) highlight.overflow).sync();
            }
        );
    }

    private Tool createRefresh(UIStyle base) {
        return new Tool("refresh", DevIcons.Icon.refresh, () -> {
            treeView.refresh();
            detailsView.refresh();
        }, null, base, null);
    }

    private Tool createDock(UIStyle base) {
        return new Tool("dock", DevIcons.Icon.dockFloat, this::toggleDockMenu, () -> dockMenu.visible(), base, () -> {
            DevIcons.Icon icon = modeIcon(dockLayout.mode());
            ((IconButton) dock.main).setIcon(icon);
            ((IconButton) dock.overflow).setIcon(icon);
            ((IconButton) dock.main).sync();
            ((IconButton) dock.overflow).sync();
        });
    }

    private Tool createZoom(UIStyle base) {
        return new Tool("zoom", overlay::currentZoomLabel, this::toggleZoomMenu, base, () -> {
            ((TextIconButton) zoom.main).sync();
            ((TextIconButton) zoom.overflow).sync();
        });
    }

    private Tool createScale(UIStyle base) {
        return new Tool("scale", overlay::currentGuiScaleLabel, this::toggleScaleMenu, base, () -> {
            ((TextIconButton) scale.main).sync();
            ((TextIconButton) scale.overflow).sync();
        });
    }

    private void toggleDockMenu() {
        boolean willOpen = !dockMenu.visible();
        closeAllMenus();
        if (willOpen) {
            Pos p = dock.main.absolutePos();
            dockMenu.useStyle(
                UIStyle.of(
                    UIStyles.positionAbsolute(),
                    UIStyles.insetLeft(clampMenuX(p.x(), dockMenuWidth)),
                    UIStyles.insetTop(clampMenuY(p.y() + toolSize, dockMenuHeight)),
                    UIStyles.sizeOf(dockMenuWidth, dockMenuHeight),
                    UIStyles.flexColumn(),
                    UIStyles.alignItemsCenter(),
                    UIStyles.padding(DebugTheme.padCard),
                    UIStyles.rowGap(DebugTheme.gapTool)
                )
            );
            dockMenu.setVisible(true);
        }
    }

    private void toggleScaleMenu() {
        boolean willOpen = !scaleMenu.visible();
        closeAllMenus();
        if (willOpen) {
            Pos p = scale.main.absolutePos();
            scaleMenu.useStyle(
                UIStyle.of(
                    UIStyles.positionAbsolute(),
                    UIStyles.insetLeft(clampMenuX(p.x(), valueMenuWidth)),
                    UIStyles.insetTop(clampMenuY(p.y() + toolSize, scaleMenuHeight)),
                    UIStyles.sizeOf(valueMenuWidth, scaleMenuHeight),
                    UIStyles.flexColumn(),
                    UIStyles.padding(DebugTheme.padCard),
                    UIStyles.rowGap(DebugTheme.gapTool)
                )
            );
            scaleMenu.setVisible(true);
        }
    }

    private void toggleZoomMenu() {
        boolean willOpen = !zoomMenu.visible();
        closeAllMenus();
        if (willOpen) {
            Pos p = zoom.main.absolutePos();
            zoomMenu.useStyle(
                UIStyle.of(
                    UIStyles.positionAbsolute(),
                    UIStyles.insetLeft(clampMenuX(p.x(), valueMenuWidth)),
                    UIStyles.insetTop(clampMenuY(p.y() + toolSize, zoomMenuHeight)),
                    UIStyles.sizeOf(valueMenuWidth, zoomMenuHeight),
                    UIStyles.flexColumn(),
                    UIStyles.padding(DebugTheme.padCard),
                    UIStyles.rowGap(DebugTheme.gapTool)
                )
            );
            zoomMenu.setVisible(true);
        }
    }

    /**
     * Clamps a popup's left edge so the whole popup stays within the window frame,
     * never hanging off the panel's left or right border.
     */
    private int clampMenuX(int desiredX, int menuWidth) {
        int min = (int) dockLayout.x();
        int max = (int) (dockLayout.x() + dockLayout.width()) - menuWidth;
        return Math.max(min, Math.min(desiredX, Math.max(min, max)));
    }

    /**
     * Clamps a popup's top edge so the whole popup stays within the window frame,
     * never hanging off the panel's top or bottom border.
     */
    private int clampMenuY(int desiredY, int menuHeight) {
        int min = (int) dockLayout.y();
        int max = (int) (dockLayout.y() + dockLayout.height()) - menuHeight;
        return Math.max(min, Math.min(desiredY, Math.max(min, max)));
    }

    // endregion

    // region inner widgets

    /**
     * Reads a {@link DebugTheme} colour token through its lens. Every colour lens
     * carries its own fallback, so a property the theme does not declare still
     * paints; the null check only unbinds the nullable result of
     * {@code style().var(lens)}.
     */
    private static int ink(StyleContext style, StyleVar<Integer> lens) {
        Integer value = style.var(lens);
        return value == null ? 0 : value;
    }

    /**
     * Reads a {@link DebugTheme} material token through its lens. A texture lens has
     * no fallback: {@code null} means the theme declares no such surface, and the
     * draw site paints its own fallback rather than guessing one.
     */
    private static @Nullable VisualTexture inkTex(StyleContext style, StyleVar<VisualTexture> lens) {
        return style.var(lens);
    }

    /**
     * Paints a button chip's face: nothing at rest, a low-alpha accent wash under the
     * pointer, and — while toggled — a stronger accent wash ringed by a 1px accent
     * stroke. The accent is read through its lens and washed rather than filled
     * opaque, so the light panel stays visible through every state.
     */
    private static void paintChipFace(
        StyleContext style,
        SceneCanvas canvas,
        int width,
        int height,
        boolean hovered,
        boolean toggled
    ) {
        int accent = ink(style, DebugTheme.accentVar);
        if (toggled) {
            canvas.fill(0, 0, width, height, DebugTheme.wash(accent, 0x40));
            canvas.strokeRect(0, 0, width, height, accent, 1);
        } else if (hovered) {
            canvas.fill(0, 0, width, height, DebugTheme.wash(accent, 0x24));
        }
    }

    /**
     * Vector-icon tool button: a transparent chip that takes an accent wash while
     * hovered and a ringed accent wash while toggled, and tints its {@link DevIcons}
     * glyph to stay legible on either — {@code textDimVar} at rest, {@code textVar}
     * under the pointer and while toggled, {@code closeHoverVar} for the window's
     * destructive close button.
     */
    private final class IconButton extends Widget {

        private DevIcons.Icon icon;
        private final @Nullable BooleanSupplier toggled;
        private boolean toggledState;
        private boolean destructive;

        IconButton(DevIcons.Icon icon, Runnable action, @Nullable BooleanSupplier toggled) {
            this.icon = icon;
            this.toggled = toggled;
            onMouseClick((input, clickCount, context) -> {
                action.run();
                context.consume();
                return EventDispatch.consumed;
            });
        }

        void setIcon(DevIcons.Icon icon) {
            this.icon = icon;
        }

        void setToggled(boolean toggled) {
            this.toggledState = toggled;
        }

        void sync() {
            if (toggled != null) setToggled(toggled.getAsBoolean());
        }

        /** Marks the button as the window's destructive action (close). */
        void setDestructive() {
            this.destructive = true;
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            int w = width();
            int h = height();
            boolean hovered = isMouseOver(mouseX, mouseY);
            paintChipFace(style(), canvas, w, h, hovered, toggledState);
            int color = toggledState
                    ? ink(style(), DebugTheme.textVar)
                    : hovered
                            ? ink(style(), destructive ? DebugTheme.closeHoverVar : DebugTheme.textVar)
                            : ink(style(), DebugTheme.textDimVar);
            int iconOffset = (w - DebugTheme.devIconSize) / 2;
            int iconY = (h - DebugTheme.devIconSize) / 2;
            DevIcons.draw(icon, canvas, iconOffset, iconY, DebugTheme.devIconSize, color);
        }
    }

    /**
     * Small text button (used for the zoom and gui-scale values).
     */
    private final class TextIconButton extends Widget {

        private final Supplier<String> labelSupplier;
        private String label;

        TextIconButton(Runnable action, Supplier<String> labelSupplier) {
            this.labelSupplier = labelSupplier;
            sync();
            onMouseClick((input, clickCount, context) -> {
                action.run();
                context.consume();
                return EventDispatch.consumed;
            });
        }

        void sync() {
            this.label = labelSupplier.get();
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            int w = width();
            int h = height();
            boolean hovered = isMouseOver(mouseX, mouseY);
            paintChipFace(style(), canvas, w, h, hovered, false);
            var font = context().font();
            int tw = font.width(label);
            int tx = (w - tw) / 2;
            int ty = DebugTheme.textY(h, font.lineHeight);
            canvas.drawString(label, tx, ty, ink(style(), DebugTheme.textVar), false);
        }
    }

    private final class Tool {

        final String id;
        final Widget main;
        final Widget overflow;
        final UIStyle baseStyle;
        final @Nullable Runnable update;
        boolean mainHidden;
        /** Left margin that widens this button's gap to the previous one, forming groups. */
        int leadGap;

        Tool(
            String id,
            DevIcons.Icon icon,
            Runnable action,
            @Nullable BooleanSupplier toggled,
            UIStyle baseStyle,
            @Nullable Runnable update
        ) {
            this.id = id;
            this.baseStyle = baseStyle;
            this.update = update;
            this.main = new IconButton(icon, action, toggled);
            this.overflow = new IconButton(icon, action, toggled);
            main.useStyle(baseStyle);
            setOverflowVisible(false);
        }

        Tool(String id, Supplier<String> label, Runnable action, UIStyle baseStyle, @Nullable Runnable update) {
            this.id = id;
            this.baseStyle = baseStyle;
            this.update = update;
            this.main = new TextIconButton(action, label);
            this.overflow = new TextIconButton(action, label);
            main.useStyle(baseStyle);
            setOverflowVisible(false);
        }

        void setLeadGap(int leadGap) {
            this.leadGap = leadGap;
            main.useStyle(mainStyle());
        }

        /**
         * The toolbar lays its buttons out flat with a uniform gap, so the head
         * of a semantic group carries the surplus as a left margin. The display
         * value is always written explicitly: {@code useStyle} accumulates, so a
         * style that merely omits {@code display} can never undo an earlier
         * {@code display:none}.
         */
        private UIStyle mainStyle() {
            UIStyle styled = leadGap > 0 ? baseStyle.with(UIStyles.marginLeft(leadGap)) : baseStyle;
            return styled.with(mainHidden ? UIStyles.displayNone() : UIStyles.displayFlex());
        }

        /** The overflow copy always sits flush: its column is padded by the popup. */
        void setOverflowVisible(boolean visible) {
            overflow.useStyle(
                baseStyle.with(UIStyles.marginLeft(0f)).with(visible ? UIStyles.displayFlex() : UIStyles.displayNone())
            );
            overflow.setVisible(visible);
        }

        void show() {
            if (!mainHidden) return;
            mainHidden = false;
            main.useStyle(mainStyle());
            main.setVisible(true);
        }

        void hide() {
            if (mainHidden) return;
            mainHidden = true;
            main.useStyle(mainStyle());
            main.setVisible(false);
        }

        void sync() {
            if (update != null) update.run();
        }
    }

    /**
     * Toolbar with browser-like overflow: if space is tight, extra tools are
     * hidden behind a "..." button.
     */
    private final class ToolBar extends WidgetGroup<Widget> {

        private final List<Tool> tools;
        private final OverflowMenu overflowMenu;
        private final Wordmark wordmark;
        private final IconButton moreButton;
        private final IconButton closeButton;
        private final UIStyle moreBase;
        private final UIStyle closeBase;
        private List<Tool> hidden = new ArrayList<>();

        ToolBar(List<Tool> tools, OverflowMenu overflowMenu) {
            this.tools = tools;
            this.overflowMenu = overflowMenu;

            // The window body already carries padWindow, so the bar itself adds
            // no horizontal padding: the wordmark and the close button sit on the
            // same left/right edge as the tree and details views below.
            useStyle(
                UIStyle.of(
                    UIStyles.widthOf(TaffyDimension.percent(1f)),
                    UIStyles.heightOf(DebugTheme.toolbarHeight),
                    UIStyles.flexShrink(0),
                    UIStyles.flexRow(),
                    UIStyles.alignItemsCenter()
                )
            );
            setTickable(true);

            wordmark = new Wordmark();
            addWidget(wordmark);
            for (Tool tool : tools) {
                addWidget(tool.main);
            }

            // "close" sits flush against the right edge (the flex spacer above
            // separates it from the tools); "more" keeps one tool gap so it does
            // not touch the last visible tool when the spacer collapses.
            moreBase = UIStyle
                    .of(UIStyles.sizeOf(toolSize, toolSize), UIStyles.flexShrink(0), UIStyles.marginLeft(toolGap));
            closeBase = UIStyle.of(UIStyles.sizeOf(toolSize, toolSize), UIStyles.flexShrink(0));

            moreButton = new IconButton(DevIcons.Icon.more, this::toggleOverflow, null);
            moreButton.useStyle(moreBase.with(UIStyles.displayNone()));
            moreButton.setVisible(false);
            closeButton = new IconButton(DevIcons.Icon.close, overlay::close, null);
            closeButton.setDestructive();
            closeButton.useStyle(closeBase);

            addWidget(SpacerWidget.create());
            addWidget(moreButton);
            addWidget(closeButton);

            onMouseClicked((input, context) -> {
                double mx = input.mouseX(), my = input.mouseY();
                if (dockLayout.mode() != DockMode.floating) return EventDispatch.pass;
                if (isOverAnyButton(mx, my)) return EventDispatch.pass;
                beginWindowDrag(mx, my);
                context.consume();
                return EventDispatch.consumed;
            });
        }

        boolean isOverMenuToggler(double mx, double my) {
            if (moreButton.isMouseOver(mx, my)) return true;
            for (Tool t : tools) {
                if (("dock".equals(t.id) || "scale".equals(t.id) || "zoom".equals(t.id))
                        && !t.mainHidden
                        && t.main.isMouseOver(mx, my)) {
                    return true;
                }
            }
            return false;
        }

        void closeOverflow() {
            overflowMenu.setVisible(false);
            moreButton.setToggled(false);
        }

        void toggleOverflow() {
            boolean willOpen = !overflowMenu.visible();
            DevToolsWindow.this.closeAllMenus();
            if (willOpen) {
                overflowMenu.setTools(hidden);
                overflowMenu.setPosition(moreButton.absolutePos());
                overflowMenu.setVisible(true);
                moreButton.setToggled(true);
            }
        }

        @Override
        public void tick() {
            super.tick();
            if (width() <= 0) return;

            wordmark.setShown(width() >= wordmarkMinWidth);

            int available = Math.max(0, width() - leadingWidth());
            boolean overflow = fitCount(available, false) < tools.size();
            int visibleCount = overflow ? Math.min(fitCount(available, true), tools.size()) : tools.size();

            List<Tool> newHidden = new ArrayList<>();
            for (int i = 0; i < tools.size(); i++) {
                Tool t = tools.get(i);
                if (i < visibleCount) {
                    t.show();
                } else {
                    t.hide();
                    newHidden.add(t);
                }
            }

            hidden = newHidden;
            moreButton.useStyle(moreBase.with(overflow ? UIStyles.displayFlex() : UIStyles.displayNone()));
            moreButton.setVisible(overflow);
            moreButton.setToggled(overflowMenu.visible());
            overflowMenu.setTools(hidden);
        }

        /** Width the wordmark block claims at the left edge, or 0 while it is hidden. */
        private int leadingWidth() {
            if (!wordmark.shown()) return 0;
            return context().font().width(wordmarkText) + wordmarkGap + logoSize;
        }

        /**
         * How many leading tools fit in {@code available} px, given that the close
         * button (and, when shown, "more") is pinned to the right edge.
         */
        private int fitCount(int available, boolean withMore) {
            int remaining = available - toolSize;
            if (withMore) remaining -= toolSize + toolGap;
            int count = 0;
            for (Tool t : tools) {
                int cost = toolSize + t.leadGap;
                if (remaining < cost) break;
                remaining -= cost;
                count++;
            }
            return count;
        }

        private boolean isOverAnyButton(double mx, double my) {
            for (Tool t : tools) {
                if (!t.mainHidden && t.main.isMouseOver(mx, my)) return true;
            }
            return moreButton.isMouseOver(mx, my) || closeButton.isMouseOver(mx, my);
        }
    }

    /**
     * The "DevTools" wordmark followed by the accent logo mark. Self-measuring,
     * and hidden by the toolbar once the bar gets too narrow to spare the room.
     */
    private final class Wordmark extends Widget {

        private final UIStyle visibleStyle;
        private boolean shown = true;

        Wordmark() {
            visibleStyle = UIStyle.of(UIStyles.flexShrink(0), UIStyles.flexGrow(0));
            onMount(
                (scene, context, handle) -> scene.layoutTree().setMeasureFunc(
                    nodeId(),
                    (style, availableSpace) -> new FloatSize(
                        context.font().width(wordmarkText) + wordmarkGap + logoSize,
                        DebugTheme.toolbarHeight
                    )
                )
            );
            useStyle(visibleStyle);
        }

        boolean shown() {
            return shown;
        }

        void setShown(boolean shown) {
            if (this.shown == shown) return;
            this.shown = shown;
            useStyle(visibleStyle.with(shown ? UIStyles.displayFlex() : UIStyles.displayNone()));
            setVisible(shown);
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            var font = context().font();
            canvas.drawString(
                wordmarkText,
                0,
                DebugTheme.textY(DebugTheme.toolbarHeight, font.lineHeight),
                ink(style(), DebugTheme.textVar),
                false
            );
            int dotY = (DebugTheme.toolbarHeight - logoSize) / 2;
            canvas.fill(
                font.width(wordmarkText) + wordmarkGap,
                dotY,
                logoSize,
                logoSize,
                ink(style(), DebugTheme.accentVar)
            );
        }
    }

    /**
     * Overflow menu shown when the title bar is too narrow for all tools.
     */
    private final class OverflowMenu extends WidgetGroup<Widget> {

        private final List<Tool> allTools;
        private Pos pos = Pos.origin;
        private int itemCount;

        OverflowMenu(List<Tool> allTools) {
            addStyleClass("devtools-menu");
            this.allTools = allTools;
            for (Tool t : allTools) addWidget(t.overflow);
            setVisible(false);
        }

        void setTools(List<Tool> hidden) {
            int count = 0;
            for (Tool t : allTools) {
                boolean shown = hidden.contains(t);
                t.setOverflowVisible(shown);
                if (shown) count++;
            }
            itemCount = count;
            if (count == 0) {
                setVisible(false);
                return;
            }
            if (visible()) applyStyle();
        }

        void setPosition(Pos pos) {
            this.pos = pos;
            applyStyle();
        }

        private void applyStyle() {
            int h = itemCount * toolSize + Math.max(0, itemCount - 1) * toolGap + 2 * DebugTheme.padCard;
            useStyle(
                UIStyle.of(
                    UIStyles.positionAbsolute(),
                    UIStyles.insetLeft(clampMenuX(pos.x(), overflowMenuWidth)),
                    UIStyles.insetTop(clampMenuY(pos.y() + toolSize, h)),
                    UIStyles.sizeOf(overflowMenuWidth, h),
                    UIStyles.flexColumn(),
                    UIStyles.padding(DebugTheme.padCard),
                    UIStyles.rowGap(toolGap)
                )
            );
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            paintPopup(style(), canvas, width(), height());
        }
    }

    /**
     * The floating / docked window chrome. The {@code --window} nine-slice carries
     * the body and its own title bar, so the frame paints no band of its own; only
     * the toolbar's lower hairline — and, when the theme declares no window material,
     * a hairline outline in its place — is drawn on top.
     */
    private final class WindowFrame extends WidgetGroup<Widget> {

        WindowFrame() {
            // The theme's own selector for the window chrome; the explicit draw below
            // is the primary path and this rule is the double-insured fallback.
            addStyleClass("devtools-window");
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
            VisualTexture window = inkTex(style(), DebugTheme.windowTextureVar);
            if (window != null && !window.isEmpty()) {
                canvas.texture(window, 0, 0, w, h);
            } else {
                canvas.strokeRect(0, 0, w, h, ink(style(), DebugTheme.panelBorderVar), 1);
            }

            int headerH = DebugTheme.padWindow + DebugTheme.toolbarHeight;
            canvas.fill(0, headerH, w, 1, ink(style(), DebugTheme.panelBorderVar));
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
                    ? ink(style(), DebugTheme.accentVar)
                    : ink(style(), DebugTheme.textFaintVar);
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

    private final class DockMenu extends WidgetGroup<Widget> {

        DockMenu() {
            addStyleClass("devtools-menu");
            for (DockMode mode : DockMode.values()) {
                IconButton btn = new IconButton(modeIcon(mode), () -> setDockMode(mode), null);
                btn.useStyle(UIStyle.of(UIStyles.sizeOf(toolSize, toolSize), UIStyles.flexShrink(0)));
                addWidget(btn);
            }
            useStyle(
                UIStyle.of(
                    UIStyles.positionAbsolute(),
                    UIStyles.sizeOf(dockMenuWidth, dockMenuHeight),
                    UIStyles.flexColumn(),
                    UIStyles.alignItemsCenter(),
                    UIStyles.padding(DebugTheme.padCard),
                    UIStyles.rowGap(toolGap)
                )
            );
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            paintPopup(style(), canvas, width(), height());
        }
    }

    private final class ScaleMenu extends WidgetGroup<Widget> {

        ScaleMenu() {
            addStyleClass("devtools-menu");
            String[] labels = {"Auto", "1", "2", "3", "4"};
            int[] values = {0, 1, 2, 3, 4};
            for (int i = 0; i < labels.length; i++) {
                int value = values[i];
                ButtonWidget btn = ButtonWidget.of(labels[i], () -> {
                    overlay.setGuiScale(value);
                    closeAllMenus();
                });
                styleMenuItem(btn);
                addWidget(btn);
            }
            useStyle(
                UIStyle.of(
                    UIStyles.positionAbsolute(),
                    UIStyles.sizeOf(valueMenuWidth, scaleMenuHeight),
                    UIStyles.flexColumn(),
                    UIStyles.padding(DebugTheme.padCard),
                    UIStyles.rowGap(toolGap)
                )
            );
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            paintPopup(style(), canvas, width(), height());
        }
    }

    private final class ZoomMenu extends WidgetGroup<Widget> {

        ZoomMenu() {
            addStyleClass("devtools-menu");
            for (float value : DebugOverlayImpl.zoomLevels) {
                String label = Float.toString(value).replaceAll("\\.0$", "") + "x";
                ButtonWidget btn = ButtonWidget.of(label, () -> {
                    overlay.setDevToolsZoom(value);
                    zoom.sync();
                    closeAllMenus();
                });
                styleMenuItem(btn);
                addWidget(btn);
            }
            useStyle(
                UIStyle.of(
                    UIStyles.positionAbsolute(),
                    UIStyles.sizeOf(valueMenuWidth, zoomMenuHeight),
                    UIStyles.flexColumn(),
                    UIStyles.padding(DebugTheme.padCard),
                    UIStyles.rowGap(toolGap)
                )
            );
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            paintPopup(style(), canvas, width(), height());
        }
    }

    /** A menu row: transparent at rest so the popup card shows through, washed on hover and press. */
    private static void styleMenuItem(ButtonWidget btn) {
        StyleContext style = btn.style();
        btn.setTextColor(ink(style, DebugTheme.textVar));
        btn.setTextShadow(false);
        btn.setColors(
            0x00000000,
            DebugTheme.wash(ink(style, DebugTheme.hoverVar), 0x14),
            DebugTheme.wash(ink(style, DebugTheme.accentSoftVar), 0x26)
        );
        btn.useStyle(
            UIStyle.of(
                UIStyles.widthOf(TaffyDimension.percent(1f)),
                UIStyles.heightOf(DebugTheme.rowHeight),
                UIStyles.flexShrink(0)
            )
        );
    }

    /**
     * Paints a floating popup surface from the flat panel material. With no material
     * declared, leave it transparent and outline it in the theme's rule colour.
     */
    private static void paintPopup(StyleContext style, SceneCanvas canvas, int width, int height) {
        VisualTexture flat = inkTex(style, DebugTheme.flatTextureVar);
        if (flat != null && !flat.isEmpty()) {
            canvas.texture(flat, 0, 0, width, height);
        } else {
            canvas.strokeRect(0, 0, width, height, ink(style, DebugTheme.panelBorderVar), 1);
        }
    }
}
