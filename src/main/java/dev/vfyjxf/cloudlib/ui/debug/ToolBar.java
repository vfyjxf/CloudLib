package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.event.EventDispatch;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import dev.vfyjxf.cloudlib.ui.widget.SpacerWidget;
import dev.vfyjxf.taffy.style.TaffyDimension;

import java.util.ArrayList;
import java.util.List;

/*
 * The window's toolbar: the "DevTools" wordmark, the tool buttons and the overflow
 * popup that hides the ones the bar is too narrow to fit. The bar sits on the
 * chrome's border, so it starts a window drag through the WindowDrag callback
 * instead of reaching into the drag state; the window root supplies the menus it
 * must close and the action its close button runs.
 */

/**
 * Toolbar with browser-like overflow: if space is tight, extra tools are
 * hidden behind a "..." button.
 */
final class ToolBar extends WidgetGroup<Widget> {

    /** The wordmark's text; the toolbar and the wordmark itself both measure it. */
    static final String wordmarkText = "DevTools";
    /** Gap between the wordmark text and its logo mark. */
    static final int wordmarkGap = DebugTheme.gapTool;
    /** Accent logo mark that closes the wordmark. */
    static final int logoSize = 6;
    /** Below this toolbar width the wordmark steps aside for the tools. */
    private static final int wordmarkMinWidth = 200;

    private final List<Tool> tools;
    private final OverflowMenu overflowMenu;
    private final DockLayout dockLayout;
    private final WindowDrag drag;
    private final Runnable closeAllMenus;
    private final Wordmark wordmark;
    private final IconButton moreButton;
    private final IconButton closeButton;
    private final UIStyle moreBase;
    private final UIStyle closeBase;
    private List<Tool> hidden = new ArrayList<>();

    ToolBar(
        List<Tool> tools,
        OverflowMenu overflowMenu,
        DockLayout dockLayout,
        WindowDrag drag,
        Runnable closeAllMenus,
        Runnable closeWindow
    ) {
        this.tools = tools;
        this.overflowMenu = overflowMenu;
        this.dockLayout = dockLayout;
        this.drag = drag;
        this.closeAllMenus = closeAllMenus;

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
        moreBase = UIStyle.of(
            UIStyles.sizeOf(DebugTheme.toolSize, DebugTheme.toolSize),
            UIStyles.flexShrink(0),
            UIStyles.marginLeft(DebugTheme.gapTool)
        );
        closeBase = UIStyle.of(UIStyles.sizeOf(DebugTheme.toolSize, DebugTheme.toolSize), UIStyles.flexShrink(0));

        moreButton = new IconButton(DevIcons.Icon.more, this::toggleOverflow, null);
        moreButton.useStyle(moreBase.with(UIStyles.displayNone()));
        moreButton.setVisible(false);
        closeButton = new IconButton(DevIcons.Icon.close, closeWindow, null);
        closeButton.setDestructive();
        closeButton.useStyle(closeBase);

        addWidget(SpacerWidget.create());
        addWidget(moreButton);
        addWidget(closeButton);

        onMouseClicked((input, context) -> {
            double mx = input.mouseX(), my = input.mouseY();
            if (dockLayout.mode() != DockMode.floating) return EventDispatch.pass;
            if (isOverAnyButton(mx, my)) return EventDispatch.pass;
            drag.beginWindowDrag(mx, my);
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
        closeAllMenus.run();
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
        int remaining = available - DebugTheme.toolSize;
        if (withMore) remaining -= DebugTheme.toolSize + DebugTheme.gapTool;
        int count = 0;
        for (Tool t : tools) {
            int cost = DebugTheme.toolSize + t.leadGap;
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
