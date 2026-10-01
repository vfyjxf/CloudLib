package dev.vfyjxf.cloudlib.uitest.api;

import dev.vfyjxf.cloudlib.api.ui.base.CompositeWidget;
import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionInfoCollector;

import java.util.ArrayList;
import java.util.List;

/**
 * The selectors a scenario can use, and the tree walk they are built on.
 *
 * <p>The walk is a depth-first pass over the mounted tree starting at the scene root, so it includes
 * widgets on the floating layer as well as the content tree; hit testing, by contrast, goes through
 * {@code Scene.hitTest}.
 */
public final class Selectors {

    private Selectors() {}

    /** Every widget in the scene, root first, depth first. */
    public static List<Widget> walk(Scene scene) {
        List<Widget> found = new ArrayList<>();
        collect(scene.root(), found);
        return found;
    }

    /** Any widget. */
    public static WidgetSelector all() {
        return new All();
    }

    /** A widget whose key equals the given value. */
    public static WidgetSelector byKey(Object key) {
        return new ByKey(key);
    }

    /** A widget that is an instance of the given type. */
    public static WidgetSelector byType(Class<? extends Widget> type) {
        return new ByType(type);
    }

    /** A widget carrying the given style id. */
    public static WidgetSelector byStyleId(String styleId) {
        return new ByStyleId(styleId);
    }

    /** A widget under the given structural path, as {@link #pathOf(Widget)} spells it. */
    public static WidgetSelector byPath(String path) {
        return new ByPath(path);
    }

    /** The n-th match of another selector, zero-based; matches nothing when it is out of range. */
    public static WidgetSelector nth(WidgetSelector base, int index) {
        return new Nth(base, index);
    }

    /** The first match of another selector. */
    public static WidgetSelector first(WidgetSelector base) {
        return nth(base, 0);
    }

    /** A widget whose inspection report carries a property with exactly the given value. */
    public static WidgetSelector byInspectionValue(String property, String value) {
        return new ByInspection(property, value);
    }

    /**
     * The structural path of a widget: its type name and its index among its parent's children at
     * every level, joined with {@code .}. Stable across runs for the same tree shape, which is what
     * makes it usable in a report and in a golden baseline; it is also the spelling the capture
     * side records next to a screenshot.
     */
    public static String pathOf(Widget widget) {
        List<String> parts = new ArrayList<>();
        Widget current = widget;
        while (true) {
            CompositeWidget<? extends Widget> parent = current.parent();
            String part = current.inspectionTypeName();
            if (parent != null) {
                part = part + "#" + parent.children().indexOf(current);
            }
            parts.add(0, part);
            if (parent == null) break;
            current = parent;
        }
        return String.join(".", parts);
    }

    private static void collect(Widget widget, List<Widget> found) {
        found.add(widget);
        if (widget instanceof CompositeWidget<?> composite) {
            for (Widget child : composite.children()) {
                collect(child, found);
            }
        }
    }

    private record All() implements WidgetSelector {

        @Override
        public List<Widget> find(Scene scene) {
            return walk(scene);
        }

        @Override
        public String describe() {
            return "all";
        }
    }

    private record ByKey(Object key) implements WidgetSelector {

        @Override
        public List<Widget> find(Scene scene) {
            return walk(scene).stream().filter(widget -> key.equals(widget.key())).toList();
        }

        @Override
        public String describe() {
            return "key=" + key;
        }
    }

    private record ByType(Class<? extends Widget> type) implements WidgetSelector {

        @Override
        public List<Widget> find(Scene scene) {
            return walk(scene).stream().filter(type::isInstance).toList();
        }

        @Override
        public String describe() {
            return "type=" + type.getSimpleName();
        }
    }

    private record ByStyleId(String styleId) implements WidgetSelector {

        @Override
        public List<Widget> find(Scene scene) {
            return walk(scene).stream().filter(widget -> styleId.equals(widget.styleId())).toList();
        }

        @Override
        public String describe() {
            return "styleId=" + styleId;
        }
    }

    private record ByPath(String path) implements WidgetSelector {

        @Override
        public List<Widget> find(Scene scene) {
            return walk(scene).stream().filter(widget -> path.equals(pathOf(widget))).toList();
        }

        @Override
        public String describe() {
            return "path=" + path;
        }
    }

    private record Nth(WidgetSelector base, int index) implements WidgetSelector {

        @Override
        public List<Widget> find(Scene scene) {
            List<Widget> matches = base.find(scene);
            return index >= 0 && index < matches.size() ? List.of(matches.get(index)) : List.of();
        }

        @Override
        public String describe() {
            return base.describe() + "[" + index + "]";
        }
    }

    private record ByInspection(String property, String value) implements WidgetSelector {

        @Override
        public List<Widget> find(Scene scene) {
            List<Widget> found = new ArrayList<>();
            for (Widget widget : walk(scene)) {
                for (var inspected : InspectionInfoCollector.from(widget).getAll()) {
                    if (property.equals(inspected.name()) && value.equals(inspected.value())) {
                        found.add(widget);
                        break;
                    }
                }
            }
            return found;
        }

        @Override
        public String describe() {
            return "inspection " + property + "=" + value;
        }
    }
}
