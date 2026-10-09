package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.event.EventDispatch;
import dev.vfyjxf.cloudlib.api.event.context.BubbleContext;
import dev.vfyjxf.cloudlib.api.math.Insets;
import dev.vfyjxf.cloudlib.api.math.Pos;
import dev.vfyjxf.cloudlib.api.ui.InputContext;
import dev.vfyjxf.cloudlib.api.ui.base.SceneHost;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import dev.vfyjxf.taffy.style.TaffyDimension;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * DevTools window / dock panel root.
 * <p>
 * The window owns the layout and the tools; the chrome it floats on and the
 * toolbar that sits in it are their own clusters, wired together here. The
 * textures the panels paint come from the theme, read at draw time through
 * {@link DebugTheme}; no stylesheet rule targets this tree.
 */
final class DevToolsWindow extends WidgetGroup<Widget> implements DevToolsChrome.Host {

    /** Edge length of a toolbar button — the design token, aliased for brevity. */
    private static final int toolSize = DebugTheme.toolSize;
    /** Shared horizontal gap between adjacent toolbar buttons. */
    private static final int toolGap = DebugTheme.gapTool;

    private final DebugOverlayImpl overlay;
    private final SceneHost host;
    private final DockLayout dockLayout;
    private final DevToolsChrome chrome;
    private final DockMenu dockMenu;
    private final ScaleMenu scaleMenu;
    private final ZoomMenu zoomMenu;
    private final OverflowMenu overflowMenu;
    private final ToolBar toolBar;
    /** The popups, in hit-test order: an open one swallows clicks meant for the panel below. */
    private final List<Widget> popups;

    private final List<Tool> tools;
    private Tool pick;
    private Tool highlight;
    private Tool dock;
    private Tool zoom;
    private Tool scale;

    private final WidgetTreeView treeView;
    private final WidgetDetailsView detailsView;

    private float treeRatio = 0.45f;

    DevToolsWindow(DebugOverlayImpl overlay, SceneHost host) {
        this.overlay = overlay;
        this.host = host;
        this.dockLayout = new DockLayout(host.width(), host.height());

        useStyle(UIStyle.of(UIStyles.sizeFull()));

        treeView = new WidgetTreeView(overlay);
        detailsView = new WidgetDetailsView(overlay);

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
        overflowMenu = new OverflowMenu(tools, dockLayout);
        toolBar = new ToolBar(
            tools,
            overflowMenu,
            dockLayout,
            this::beginWindowDrag,
            this::closeAllMenus,
            overlay::close
        );
        dockMenu = new DockMenu(this::setDockMode);
        scaleMenu = new ScaleMenu(this::setGuiScale);
        zoomMenu = new ZoomMenu(this::setDevToolsZoom);
        chrome = new DevToolsChrome(this, dockLayout, toolBar, treeView, detailsView);

        popups = List.of(dockMenu, scaleMenu, zoomMenu, overflowMenu);

        dockMenu.setVisible(false);
        scaleMenu.setVisible(false);
        zoomMenu.setVisible(false);
        overflowMenu.setVisible(false);

        addWidget(chrome.frame());
        addWidget(dockMenu);
        addWidget(scaleMenu);
        addWidget(zoomMenu);
        addWidget(overflowMenu);

        onMouseClick(this::onRootMouseClick, true);
        onMouseDragged(chrome::onMouseDragged);
        onMouseReleased(chrome::onMouseReleased);

        syncButtons();
        applyBounds();
    }

    // region api used by overlay

    @Override
    public DockLayout dockLayout() {
        return dockLayout;
    }

    @Override
    public SceneHost sceneHost() {
        return host;
    }

    @Override
    public void applyBounds() {
        dockLayout.setScreenSize(host.width(), host.height());

        float x = dockLayout.x();
        float y = dockLayout.y();
        float w = dockLayout.width();
        float h = dockLayout.height();

        chrome.frame().useStyle(
            UIStyle.of(
                UIStyles.positionAbsolute(),
                UIStyles.insetLeft(x),
                UIStyles.insetTop(y),
                UIStyles.sizeOf(w, h),
                UIStyles.flexColumn(),
                UIStyles.padding(DebugTheme.padWindow)
            )
        );

        applyTreeStyle();

        detailsView.useStyle(
            UIStyle.of(
                UIStyles.widthOf(TaffyDimension.percent(1f)),
                UIStyles.flexGrow(1),
                UIStyles.minHeight(0),
                UIStyles.flexColumn()
            )
        );

        chrome.syncHandles();
        syncButtons();
    }

    @Override
    public void refreshDetails() {
        detailsView.refresh();
    }

    @Override
    public void dragSplitterTo(double mouseY) {
        float total = treeView.height() + detailsView.height() + DebugTheme.splitterHeight;
        if (total <= 0) return;
        float ratio = (float) (mouseY - treeView.absolutePos().y()) / total;
        treeRatio = Math.max(0.15f, Math.min(0.85f, ratio));
        applyTreeStyle();
    }

    @Override
    public void onDockChanged() {
        overlay.onDockChanged();
    }

    boolean isOverPanel(double mouseX, double mouseY) {
        return chrome.frame().isMouseOver(mouseX, mouseY) || isOverOpenMenu(mouseX, mouseY);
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

    /** Applies the tree's share of the split; the one place its style block lives. */
    private void applyTreeStyle() {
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

    private void setDockMode(DockMode mode) {
        dockLayout.setMode(mode);
        applyBounds();
        overlay.onDockChanged();
        dockMenu.setVisible(false);
    }

    private void setGuiScale(int value) {
        overlay.setGuiScale(value);
        closeAllMenus();
    }

    private void setDevToolsZoom(float value) {
        overlay.setDevToolsZoom(value);
        zoom.sync();
        closeAllMenus();
    }

    // endregion

    // region input

    /** Bridges the toolbar's drag request to the chrome, which owns the drag state. */
    private void beginWindowDrag(double mouseX, double mouseY) {
        chrome.beginWindowDrag(mouseX, mouseY);
    }

    private EventDispatch onRootMouseClick(InputContext input, int clickCount, BubbleContext context) {
        double mx = input.mouseX(), my = input.mouseY();
        if (isOverOpenMenu(mx, my)) return EventDispatch.pass;
        if (toolBar.isOverMenuToggler(mx, my)) return EventDispatch.pass;
        closeAllMenus();
        return EventDispatch.pass;
    }

    /** Whether a visible popup covers the point; {@link #isOverPanel} adds the frame itself. */
    private boolean isOverOpenMenu(double mx, double my) {
        for (Widget popup : popups) {
            if (popup.visible() && popup.isMouseOver(mx, my)) return true;
        }
        return false;
    }

    private void closeAllMenus() {
        dockMenu.setVisible(false);
        scaleMenu.setVisible(false);
        zoomMenu.setVisible(false);
        toolBar.closeOverflow();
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
            DevIcons.Icon icon = DevToolsMenus.modeIcon(dockLayout.mode());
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
            showMenu(dockMenu, dock.main, DevToolsMenus.dockMenuWidth, DevToolsMenus.dockMenuHeight, true);
        }
    }

    private void toggleScaleMenu() {
        boolean willOpen = !scaleMenu.visible();
        closeAllMenus();
        if (willOpen) {
            showMenu(scaleMenu, scale.main, DevToolsMenus.valueMenuWidth, DevToolsMenus.scaleMenuHeight, false);
        }
    }

    private void toggleZoomMenu() {
        boolean willOpen = !zoomMenu.visible();
        closeAllMenus();
        if (willOpen) {
            showMenu(zoomMenu, zoom.main, DevToolsMenus.valueMenuWidth, DevToolsMenus.zoomMenuHeight, false);
        }
    }

    /**
     * Floats {@code menu} under the tool that toggled it, clamped inside the window
     * frame. The dock popup centres its icons; the value popups lay their rows flush.
     */
    private void showMenu(WidgetGroup<Widget> menu, Widget anchor, int width, int height, boolean centered) {
        Pos p = anchor.absolutePos();
        UIStyle style = UIStyle.of(
            UIStyles.positionAbsolute(),
            UIStyles.insetLeft(DevToolsMenus.clampMenuX(dockLayout, p.x(), width)),
            UIStyles.insetTop(DevToolsMenus.clampMenuY(dockLayout, p.y() + toolSize, height)),
            UIStyles.sizeOf(width, height),
            UIStyles.flexColumn(),
            UIStyles.padding(DebugTheme.padCard),
            UIStyles.rowGap(DebugTheme.gapTool)
        );
        menu.useStyle(centered ? style.with(UIStyles.alignItemsCenter()) : style);
        menu.setVisible(true);
    }

    // endregion
}
