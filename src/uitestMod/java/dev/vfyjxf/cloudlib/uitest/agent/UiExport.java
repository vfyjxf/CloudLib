package dev.vfyjxf.cloudlib.uitest.agent;

import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.base.CompositeWidget;
import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionInfoCollector;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionProperty;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The widget walk behind {@code /ui/export}: which widgets earn a numbered box on the annotated
 * screenshot, and what the manifest says about each.
 *
 * <p>A widget is eligible when it is mounted and effectively visible — its own {@code visible}
 * flag and every ancestor's — plus, unless {@code all} was requested, effectively interactive in
 * the same chained sense. The chain rule mirrors hit testing: a non-interactive or hidden subtree
 * is invisible to the pointer, so numbering its members would send the reader to boxes nothing
 * can click. Candidates are numbered in depth-first tree order, so the badge on the picture and
 * the {@code n} in the manifest always agree. Widgets whose box lands entirely outside the frame
 * are not filtered here — the pixel mapping is what knows the frame — they are dropped at
 * manifest build time and counted as {@code omitted}.
 */
final class UiExport {

    /** The manifest format version. */
    static final int schema = 1;

    /** How many marks an export draws when the caller does not say. */
    static final int defaultMaxMarks = 200;

    private UiExport() {}

    /** One widget selected for annotation, in tree order. */
    record Candidate(
        int n,
        String route,
        String type,
        @Nullable String key,
        @Nullable String text,
        Rect boundsGui,
        boolean visible,
        boolean interactive,
        boolean focused,
        int zIndex,
        @Nullable String parentRoute
    ) {}

    /**
     * The candidates of {@code scene}, numbered from 1 in depth-first order and capped at
     * {@code maxMarks}.
     *
     * @param all {@code true} to annotate every effectively visible widget, {@code false} for only
     *     the effectively interactive ones
     */
    static List<Candidate> collect(Scene scene, boolean all, int maxMarks) {
        List<Candidate> out = new ArrayList<>();
        walk(scene, scene.root(), true, true, all, Math.max(1, maxMarks), out);
        return out;
    }

    private static void walk(
        Scene scene,
        Widget widget,
        boolean ancestorsVisible,
        boolean ancestorsInteractive,
        boolean all,
        int maxMarks,
        List<Candidate> out
    ) {
        boolean effectivelyVisible = ancestorsVisible && widget.visible();
        boolean effectivelyInteractive = ancestorsInteractive && widget.interactive();
        if (out.size() < maxMarks
                && widget.lifecycle().mounted()
                && effectivelyVisible
                && (all || effectivelyInteractive)) {
            Candidate candidate = candidate(scene, widget, out.size() + 1);
            if (candidate != null) {
                out.add(candidate);
            }
        }
        if (widget instanceof CompositeWidget<?> composite) {
            for (Widget child : composite.children()) {
                walk(scene, child, effectivelyVisible, effectivelyInteractive, all, maxMarks, out);
            }
        }
    }

    private static @Nullable Candidate candidate(Scene scene, Widget widget, int n) {
        String route = AgentRoutes.routeOf(scene, widget);
        if (route == null) {
            return null;
        }
        Widget parent = widget.parent();
        @Nullable
        String parentRoute = parent == null ? null : AgentRoutes.routeOf(scene, parent);
        Object key = widget.key();
        return new Candidate(
            n,
            route,
            widget.inspectionTypeName(),
            key == null ? null : String.valueOf(key),
            textOf(widget),
            widget.absoluteBounds(),
            widget.visible(),
            widget.interactive(),
            widget.focused(),
            widget.zIndex(),
            parentRoute
        );
    }

    /**
     * The widget's human-readable text, lifted out of its {@code data} inspection category: the
     * label of a button, the text of a label, the title of a panel. {@code null} when the widget
     * publishes none, which is the common case for plain containers.
     */
    private static @Nullable String textOf(Widget widget) {
        for (InspectionProperty property : InspectionInfoCollector.from(widget)
                .getByCategory(InspectionProperty.categoryData)) {
            String name = property.name();
            if ("text".equals(name) || "label".equals(name) || "title".equals(name)) {
                String value = property.value();
                if (value != null && !value.isEmpty()) {
                    return value;
                }
            }
        }
        return null;
    }
}
