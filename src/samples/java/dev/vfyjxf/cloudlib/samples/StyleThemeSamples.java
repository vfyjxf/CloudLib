package dev.vfyjxf.cloudlib.samples;

import dev.vfyjxf.cloudlib.api.css.CssParser;
import dev.vfyjxf.cloudlib.api.css.Stylesheet;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.effect.UIEffects;
import dev.vfyjxf.cloudlib.api.ui.scroll.ScrollDirection;
import dev.vfyjxf.cloudlib.api.ui.scroll.ScrollState;
import dev.vfyjxf.cloudlib.api.ui.style.Edge;
import dev.vfyjxf.cloudlib.api.ui.style.EdgeRect;
import dev.vfyjxf.cloudlib.api.ui.style.Shadow;
import dev.vfyjxf.cloudlib.api.ui.style.StyleVar;
import dev.vfyjxf.cloudlib.api.ui.style.Styles;
import dev.vfyjxf.cloudlib.api.ui.style.Theme;
import dev.vfyjxf.cloudlib.api.ui.style.Themes;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import dev.vfyjxf.cloudlib.ui.widget.TextWidget;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Samples for {@code docs/kb/04-styles-themes.md} — style composition, custom properties, themes and
 * effects. Every method is referenced from that kb file by a sample marker and must keep compiling.
 */
public final class StyleThemeSamples {

    private StyleThemeSamples() {}

    /** 04-styles-themes: the only write path is useStyle/set — mutating the style context directly stays out of codeStyles. */
    public static Widget codeStyleComposition() {
        Widget card = TextWidget.of("card");

        UIStyle shell = UIStyle.of(UIStyles.padding(6), UIStyles.flexColumn(), UIStyles.rowGap(2));
        UIStyle emphasis = UIStyle.of(UIStyles.padding(8, 4), UIStyles.opacity(0.9f), UIStyles.zIndex(1));
        card.useStyle(shell.merge(emphasis));
        card.useStyle(UIStyles.minWidth(48));
        card.useStyle(UIStyle.builder().add(emphasis).remove(Styles.borderThickness).build());
        card.set(Styles.zIndex, 2);

        return card;
    }

    /** 04-styles-themes: a StyleVar is a typed lens over one `--name` — no registration on either side. */
    public static int customPropertyLens(Widget card) {
        card.useStyle(UIStyles.var(accent, 0xFF35D6D0), UIStyles.var(pad, 4f));
        card.setVar(accent, 0xFF7CD8FF);

        Integer ink = card.style().var(accent);
        Float spacing = card.style().var(pad);
        return ink == null ? 0 : ink + (spacing == null ? 0 : spacing.intValue());
    }

    /** 04-styles-themes: a theme is a parsed stylesheet; compose layers, then resolve per node. */
    public static UIStyle themeFromCssText(Widget node) {
        Stylesheet sheet = CssParser.parse(".panel { padding: 4px; row-gap: 2px; --accent: #FF35D6D0; }");
        Theme selection = new Theme(id("selection"), sheet, new Theme.Meta("Selection", null));
        Theme base = new Theme(id("base"), CssParser.parse(".panel { opacity: 0.95; }"));
        return Theme.compose(List.of(base, selection)).resolve(node);
    }

    /** 04-styles-themes: the active stack is an ordered id list; refreshTree re-resolves a live subtree. */
    public static void activateThemeStack(Widget root) {
        Theme theme = new Theme(id("demo"), CssParser.parse(".panel { opacity: 0.9; }"), null);
        Themes.register(theme);
        Themes.setActive(theme.id());

        Theme active = Themes.active();
        if (active != null) {
            active.applyTree(root);
        }
        Themes.refreshTree(root);
    }

    /** 04-styles-themes: the value types style keys carry, plus per-key change listeners. */
    public static List<Integer> visualValueTypes(Widget card) {
        card.useStyle(UIStyles.shadow(0, 2, 4, 0x80000000));
        card.set(Styles.boxShadow, Shadow.of(0, 2, 4, 0x80000000));
        card.useStyle(UIStyles.scrollbarStyle(null, null, 4, 8));

        EdgeRect<Float> insets = EdgeRect.all(2f).with(Edge.top, 3f);
        Float top = insets.top();
        card.useStyle(UIStyles.padding(top == null ? 2f : top));

        List<Integer> seen = new ArrayList<>();
        card.style().addChangeListener(Styles.zIndex, (oldValue, newValue) -> seen.add(newValue));
        card.set(Styles.zIndex, 3);
        return seen;
    }

    /** 04-styles-themes: compose effects — an effect's apply runs at useEffect time and may write styles, so mount once. */
    public static Widget behaviorEffects(Widget card) {
        ScrollState state = ScrollState.create(ScrollDirection.vertical).smooth(true);
        return card.useEffect(UIEffects.compose(UIEffects.autoFocus(), UIEffects.scrollable(state)));
    }

    private static final StyleVar<Integer> accent = StyleVar.color("--accent");
    private static final StyleVar<Float> pad = StyleVar.number("--pad").orElse(4f);

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("example", path);
    }
}
