package dev.vfyjxf.cloudlib.uitest.agent.snapshot;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The structural diff behind {@code GET /ui/diff}: two widget trees of the same shape
 * {@code /ui/tree} serves, flattened by route and compared field by field.
 *
 * <p><b>Why routes, not positions.</b> A node is identified by the {@code route} the tree dump
 * already prints — the root is {@code ""}, a child appends its key (or its {@code Type#index} when
 * it has none) — so a sibling appearing elsewhere in the tree does not rewrite every route below
 * it. That is what makes the answer readable: {@code added} names the routes that were not there
 * before, {@code removed} the ones that went, and {@code changed} speaks about the same widget
 * under the same name on both sides. A node that carries no {@code route} member (a hand-written
 * tree) falls back to its position, {@code parent + "/" + index}.
 *
 * <p><b>Why the compared fields are lifted, not walked raw.</b> The tree serializer writes a node
 * as {@code type}, {@code key}, {@code route} and a {@code categories} object, so the things an
 * agent asks about — the label's text, whether a widget is visible or interactive, the focused
 * flag, the stacking order, the box — are properties of that categories object rather than node
 * members. This class lifts exactly those: {@code text} from {@code categories.data.text} (or
 * {@code label}/{@code title}, the same rule {@code /ui/export} uses to caption a box),
 * {@code visible}/{@code interactive}/{@code focused} from {@code categories.state.*},
 * {@code zIndex} from {@code categories.visual.zIndex}, and {@code bounds} from
 * {@code categories.layout.absolute}, composed from {@code position} and {@code size} when no
 * absolute box was published. A node member of the same name wins over the lifted one, so a tree
 * that states {@code visible} or {@code bounds} directly is compared as written.
 *
 * <p><b>What absence means.</b> A field neither side publishes is not compared, and a field only
 * one side publishes is a change from or to JSON null — "the widget had no text, now it has one"
 * is exactly the kind of movement this endpoint exists to report. This is why the compared field
 * list is a fixed, ordered set rather than a union of whatever keys the two nodes happen to have:
 * a category added by a new widget version would otherwise silently enter the diff.
 */
public final class UiTreeDiff {

    /**
     * The node members the diff compares, in the order changed entries are emitted. Fixing the set
     * keeps the answer stable across widget versions; fixing the order keeps it reproducible.
     */
    private static final List<String> comparedFields = List
            .of("type", "key", "text", "bounds", "visible", "interactive", "focused", "zIndex");

    private UiTreeDiff() {}

    /**
     * Diffs {@code bRoot} against {@code aRoot}.
     *
     * @return {@code {a, b, added, removed, changed}}, where {@code added}/{@code removed} are
     *     route strings and each changed entry is {@code {route, field, from, to}}
     */
    public static JsonObject diff(String aName, String bName, JsonObject aRoot, JsonObject bRoot) {
        Map<String, JsonObject> before = flatten(aRoot);
        Map<String, JsonObject> after = flatten(bRoot);

        JsonArray removed = new JsonArray();
        for (String route : before.keySet()) {
            if (!after.containsKey(route)) {
                removed.add(route);
            }
        }
        JsonArray added = new JsonArray();
        for (String route : after.keySet()) {
            if (!before.containsKey(route)) {
                added.add(route);
            }
        }

        JsonArray changed = new JsonArray();
        for (Map.Entry<String, JsonObject> entry : before.entrySet()) {
            JsonObject live = after.get(entry.getKey());
            if (live != null) {
                compare(entry.getKey(), entry.getValue(), live, changed);
            }
        }

        JsonObject result = new JsonObject();
        result.addProperty("a", aName);
        result.addProperty("b", bName);
        result.add("added", added);
        result.add("removed", removed);
        result.add("changed", changed);
        return result;
    }

    /** The nodes of a tree, keyed by route, in tree order. */
    private static Map<String, JsonObject> flatten(JsonObject root) {
        Map<String, JsonObject> nodes = new LinkedHashMap<>();
        collect(root, "", nodes);
        return nodes;
    }

    private static void collect(JsonObject node, String fallbackRoute, Map<String, JsonObject> nodes) {
        String declared = stringOf(node, "route");
        String route = declared == null ? fallbackRoute : declared;
        nodes.put(route, node);
        JsonElement children = node.get("children");
        if (children instanceof JsonArray array) {
            for (int index = 0; index < array.size(); index++) {
                if (array.get(index) instanceof JsonObject child) {
                    collect(child, route + "/" + index, nodes);
                }
            }
        }
    }

    /** Appends one {@code {route, field, from, to}} entry per field that moved between two nodes. */
    private static void compare(String route, JsonObject before, JsonObject after, JsonArray changed) {
        for (String field : comparedFields) {
            @Nullable
            JsonElement from = valueOf(before, field);
            @Nullable
            JsonElement to = valueOf(after, field);
            if (from == null && to == null) {
                continue;
            }
            if (from != null && to != null && from.equals(to)) {
                continue;
            }
            JsonObject entry = new JsonObject();
            entry.addProperty("route", route);
            entry.addProperty("field", field);
            entry.add("from", from == null ? JsonNull.INSTANCE : from);
            entry.add("to", to == null ? JsonNull.INSTANCE : to);
            changed.add(entry);
        }
    }

    /**
     * The value {@code field} holds on {@code node}: the node's own member when it publishes one,
     * else the property the tree serializer filed under a category, else nothing.
     */
    private static @Nullable JsonElement valueOf(JsonObject node, String field) {
        JsonElement direct = node.get(field);
        if (direct != null && !direct.isJsonNull()) {
            return direct;
        }
        JsonObject categories = objectOf(node, "categories");
        if (categories == null) {
            return null;
        }
        return switch (field) {
            case "text" -> firstOf(objectOf(categories, "data"), "text", "label", "title");
            case "bounds" -> boundsOf(categories);
            case "visible", "interactive", "focused" -> firstOf(objectOf(categories, "state"), field);
            case "zIndex" -> firstOf(objectOf(categories, "visual"), "zIndex");
            default -> null;
        };
    }

    /**
     * The box a node publishes: the absolute rectangle when the layout category carries one, else
     * the position and size it does carry, composed so that a move is still a single change.
     */
    private static @Nullable JsonElement boundsOf(JsonObject categories) {
        JsonObject layout = objectOf(categories, "layout");
        if (layout == null) {
            return null;
        }
        JsonElement absolute = layout.get("absolute");
        if (absolute != null && !absolute.isJsonNull()) {
            return absolute;
        }
        JsonElement position = layout.get("position");
        JsonElement size = layout.get("size");
        if ((position == null || position.isJsonNull()) && (size == null || size.isJsonNull())) {
            return null;
        }
        JsonObject composed = new JsonObject();
        composed.add("position", position == null ? JsonNull.INSTANCE : position);
        composed.add("size", size == null ? JsonNull.INSTANCE : size);
        return composed;
    }

    /** The first of {@code names} {@code parent} publishes with a non-null value. */
    private static @Nullable JsonElement firstOf(@Nullable JsonObject parent, String... names) {
        if (parent == null) {
            return null;
        }
        for (String name : names) {
            JsonElement value = parent.get(name);
            if (value != null && !value.isJsonNull()) {
                return value;
            }
        }
        return null;
    }

    private static @Nullable JsonObject objectOf(JsonObject node, String member) {
        JsonElement value = node.get(member);
        return value instanceof JsonObject object ? object : null;
    }

    private static @Nullable String stringOf(JsonObject node, String member) {
        JsonElement value = node.get(member);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            return null;
        }
        return value.getAsString();
    }
}
