package dev.vfyjxf.cloudlib.uitest.agent;

import dev.vfyjxf.cloudlib.api.ui.base.CompositeWidget;
import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Formats and parses the widget routes the tree dump and the inspect service speak.
 *
 * <p>The grammar mirrors {@code TreeSnapshotsImpl}: the root is {@code ""}, a child contributes
 * its key when it has one and its {@code Type#index} among its siblings otherwise, {@code /} joins
 * root-to-leaf, and a base that repeats within one sibling list gains a {@code ~n} counter for
 * every occurrence after the first. Both directions are computed from the same segment rule, so a
 * route a widget formats always parses back to that widget.
 */
public final class AgentRoutes {

    private AgentRoutes() {}

    /**
     * The route of {@code widget} within {@code scene}, the root being {@code ""}.
     *
     * @return the route, or {@code null} when the widget is not mounted under that scene's root
     */
    public static @Nullable String routeOf(Scene scene, Widget widget) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(widget, "widget");
        List<String> segments = new ArrayList<>();
        Widget current = widget;
        while (current != scene.root()) {
            CompositeWidget<? extends Widget> parent = current.parent();
            if (parent == null) {
                return null;
            }
            String segment = segmentOf(parent, current);
            if (segment == null) {
                return null;
            }
            segments.add(segment);
            current = parent;
        }
        if (segments.isEmpty()) {
            return "";
        }
        Collections.reverse(segments);
        return "/" + String.join("/", segments);
    }

    /**
     * The widget {@code route} names in {@code scene}.
     *
     * @return the widget, or {@code null} when the route is malformed or names no mounted widget
     */
    public static @Nullable Widget resolve(Scene scene, String route) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(route, "route");
        if (route.isEmpty()) {
            return scene.root();
        }
        if (!route.startsWith("/")) {
            return null;
        }
        Widget current = scene.root();
        for (String segment : route.substring(1).split("/", -1)) {
            if (segment.isEmpty()) {
                return null;
            }
            Widget child = childAt(current, segment);
            if (child == null) {
                return null;
            }
            current = child;
        }
        return current;
    }

    private static @Nullable String segmentOf(Widget parent, Widget child) {
        if (!(parent instanceof CompositeWidget<?> composite)) {
            return null;
        }
        List<? extends Widget> children = composite.children();
        Map<String, Integer> occurrences = new LinkedHashMap<>();
        for (int index = 0; index < children.size(); index++) {
            Widget candidate = children.get(index);
            String segment = childSegment(candidate, index, occurrences);
            if (candidate == child) {
                return segment;
            }
        }
        return null;
    }

    private static @Nullable Widget childAt(Widget parent, String segment) {
        if (!(parent instanceof CompositeWidget<?> composite)) {
            return null;
        }
        List<? extends Widget> children = composite.children();
        Map<String, Integer> occurrences = new LinkedHashMap<>();
        for (int index = 0; index < children.size(); index++) {
            Widget child = children.get(index);
            if (childSegment(child, index, occurrences).equals(segment)) {
                return child;
            }
        }
        return null;
    }

    /**
     * The segment {@code child} contributes under its parent: its key when it has one, its
     * {@code Type#index} among its siblings otherwise, with a {@code ~n} counter for every repeat
     * of the same base within one sibling list. {@code occurrences} carries the per-base counts and
     * is mutated; a fresh sibling list starts with a fresh map.
     */
    public static String childSegment(Widget child, int index, Map<String, Integer> occurrences) {
        Object key = child.key();
        String base = key != null ? String.valueOf(key) : child.inspectionTypeName() + "#" + index;
        Integer seen = occurrences.merge(base, 1, Integer::sum);
        return seen == 1 ? base : base + "~" + (seen - 1);
    }
}
