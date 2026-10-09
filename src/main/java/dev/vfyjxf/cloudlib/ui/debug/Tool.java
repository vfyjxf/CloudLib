package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import org.jspecify.annotations.Nullable;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** One toggleable tool: the button in the bar, plus the copy that lives in the overflow popup. */
final class Tool {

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
