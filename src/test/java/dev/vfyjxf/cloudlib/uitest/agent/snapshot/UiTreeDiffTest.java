package dev.vfyjxf.cloudlib.uitest.agent.snapshot;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The structural diff, exercised on hand-written trees so it needs neither a client nor a scene.
 * The trees carry the shape {@code /ui/tree} serves — {@code type}, {@code key}, {@code route} and
 * a {@code categories} object — because that is what {@link UiTreeDiff} is handed at runtime and a
 * test built on a different shape would pin a contract nothing produces.
 *
 * <p>{@code scenario:cloudlib.agentUiSnapshot} pins the same engine end to end over HTTP; this test
 * is the fast half, covering the cases a live screen cannot stage on demand: a node that disappears,
 * a field only one side publishes, and a box rebuilt from a position and a size.
 */
class UiTreeDiffTest {

    @Test
    void anAddedAndARemovedRouteAreReportedOnTheirOwnSides() {
        JsonObject before = tree(node("Root", null, "", node("LabelWidget", "keep", "/keep")));
        JsonObject after = tree(
            node("Root", null, "", node("LabelWidget", "keep", "/keep"), node("ButtonWidget", "go", "/go"))
        );

        JsonObject diff = UiTreeDiff.diff("a", "b", before, after);

        assertEquals(List.of("/go"), strings(diff.getAsJsonArray("added")));
        assertEquals(List.of(), strings(diff.getAsJsonArray("removed")));
        assertEquals(List.of(), strings(diff.getAsJsonArray("changed"), "route"));
        assertEquals("a", diff.get("a").getAsString());
        assertEquals("b", diff.get("b").getAsString());
    }

    @Test
    void nestedNodesAreFlattenedUnderTheirFullRoute() {
        JsonObject before = tree(
            node("Root", null, "", node("ColumnWidget", "col", "/col", node("LabelWidget", "title", "/col/title")))
        );
        JsonObject after = tree(
            node(
                "Root",
                null,
                "",
                node(
                    "ColumnWidget",
                    "col",
                    "/col",
                    node("LabelWidget", "title", "/col/title"),
                    node("LabelWidget", "added", "/col/added")
                )
            )
        );

        JsonObject diff = UiTreeDiff.diff("a", "b", before, after);

        assertEquals(List.of("/col/added"), strings(diff.getAsJsonArray("added")));
        assertEquals(List.of(), strings(diff.getAsJsonArray("removed")));
    }

    @Test
    void aChangedTextIsReportedWithBothValues() {
        JsonObject before = tree(node("Root", null, "", text(node("LabelWidget", "title", "/title"), "before")));
        JsonObject after = tree(node("Root", null, "", text(node("LabelWidget", "title", "/title"), "after")));

        JsonArray changed = UiTreeDiff.diff("a", "b", before, after).getAsJsonArray("changed");

        assertEquals(1, changed.size());
        JsonObject entry = changed.get(0).getAsJsonObject();
        assertEquals("/title", entry.get("route").getAsString());
        assertEquals("text", entry.get("field").getAsString());
        assertEquals("\"before\"", entry.get("from").getAsString());
        assertEquals("\"after\"", entry.get("to").getAsString());
    }

    @Test
    void aBoxRebuiltFromPositionAndSizeReportsAMove() {
        JsonObject before = tree(node("Root", null, "", bounds(node("LabelWidget", null, "/title"), 0, 0, 40, 9)));
        JsonObject after = tree(node("Root", null, "", bounds(node("LabelWidget", null, "/title"), 0, 0, 80, 9)));

        JsonObject diff = UiTreeDiff.diff("a", "b", before, after);

        assertEquals(List.of("bounds"), strings(diff.getAsJsonArray("changed"), "field"));
        JsonObject entry = diff.getAsJsonArray("changed").get(0).getAsJsonObject();
        assertEquals("Size[width=40, height=9]", entry.getAsJsonObject("from").get("size").getAsString());
        assertEquals("Size[width=80, height=9]", entry.getAsJsonObject("to").get("size").getAsString());
    }

    @Test
    void anAbsoluteBoxIsPreferredOverPositionAndSize() {
        JsonObject before = tree(node("Root", null, "", absolute(node("LabelWidget", null, "/title"), 4)));
        JsonObject after = tree(node("Root", null, "", absolute(node("LabelWidget", null, "/title"), 9)));

        JsonObject diff = UiTreeDiff.diff("a", "b", before, after);

        assertEquals(List.of("bounds"), strings(diff.getAsJsonArray("changed"), "field"));
        JsonObject entry = diff.getAsJsonArray("changed").get(0).getAsJsonObject();
        assertEquals("Pos[x=4, y=8]", entry.get("from").getAsString());
        assertEquals("Pos[x=9, y=8]", entry.get("to").getAsString());
    }

    @Test
    void anExplicitNodeMemberWinsOverTheLiftedCategory() {
        JsonObject before = tree(node("Root", null, "", hidden(node("LabelWidget", null, "/title"), false)));
        JsonObject after = tree(node("Root", null, "", hidden(node("LabelWidget", null, "/title"), true)));

        JsonObject diff = UiTreeDiff.diff("a", "b", before, after);

        assertEquals(List.of("visible"), strings(diff.getAsJsonArray("changed"), "field"));
        assertTrue(diff.getAsJsonArray("changed").get(0).getAsJsonObject().get("to").getAsBoolean());
    }

    @Test
    void stateAndStyleFieldsTheTreePublishesAreCompared() {
        JsonObject before = tree(node("Root", null, "", state(node("LabelWidget", null, "/title"), false, 0)));
        JsonObject after = tree(node("Root", null, "", state(node("LabelWidget", null, "/title"), true, 3)));

        JsonObject diff = UiTreeDiff.diff("a", "b", before, after);

        assertEquals(List.of("interactive", "focused", "zIndex"), strings(diff.getAsJsonArray("changed"), "field"));
    }

    @Test
    void aFieldOnlyOneSidePublishesIsAChangeFromNothing() {
        JsonObject before = tree(node("Root", null, "", node("LabelWidget", "title", "/title")));
        JsonObject after = tree(node("Root", null, "", text(node("LabelWidget", "title", "/title"), "hello")));

        JsonObject diff = UiTreeDiff.diff("a", "b", before, after);

        assertEquals(List.of("text"), strings(diff.getAsJsonArray("changed"), "field"));
        JsonObject entry = diff.getAsJsonArray("changed").get(0).getAsJsonObject();
        assertTrue(entry.get("from").isJsonNull());
        assertEquals("\"hello\"", entry.get("to").getAsString());
    }

    @Test
    void aFieldNeitherSidePublishesIsNotCompared() {
        JsonObject before = tree(node("Root", null, "", node("ColumnWidget", null, "/col")));
        JsonObject after = tree(node("Root", null, "", node("ColumnWidget", null, "/col")));

        JsonObject diff = UiTreeDiff.diff("a", "b", before, after);

        assertEquals(0, diff.getAsJsonArray("changed").size());
    }

    @Test
    void aNodeWithoutARouteFallsBackToItsPosition() {
        JsonObject before = tree(positional("Root", positionalChild()));
        JsonObject after = tree(positional("Root"));

        JsonObject diff = UiTreeDiff.diff("a", "b", before, after);

        assertEquals(List.of("/0"), strings(diff.getAsJsonArray("removed")));
    }

    // region tree builders

    private static JsonObject tree(JsonObject root) {
        return root;
    }

    private static JsonObject node(String type, @Nullable String key, String route, JsonObject... children) {
        JsonObject node = new JsonObject();
        node.addProperty("type", type);
        node.add("key", key == null ? JsonNull.INSTANCE : new JsonPrimitive(key));
        node.addProperty("route", route);
        node.add("categories", new JsonObject());
        JsonArray array = new JsonArray();
        for (JsonObject child : children) {
            array.add(child);
        }
        node.add("children", array);
        return node;
    }

    /** The same node without the members a hand-written tree may omit, so the fallback is used. */
    private static JsonObject positional(String type, JsonObject... children) {
        JsonObject node = new JsonObject();
        node.addProperty("type", type);
        JsonArray array = new JsonArray();
        for (JsonObject child : children) {
            array.add(child);
        }
        node.add("children", array);
        return node;
    }

    private static JsonObject positionalChild() {
        JsonObject node = new JsonObject();
        node.addProperty("type", "LabelWidget");
        return node;
    }

    /**
     * The node's {@code data.text}, in the form the tree really publishes it: the inspection
     * collector quotes a {@code String}, so a label reading {@code before} is filed as
     * {@code "before"} — quotes included.
     */
    private static JsonObject text(JsonObject node, String value) {
        return category(node, "data", "text", new JsonPrimitive("\"" + value + "\""));
    }

    /** A {@code visible} member on the node itself, which wins over the lifted state category. */
    private static JsonObject hidden(JsonObject node, boolean visible) {
        node.addProperty("visible", visible);
        return node;
    }

    /** The layout category of a widget whose position and size were formatted, as the tree writes it. */
    private static JsonObject bounds(JsonObject node, int x, int y, int width, int height) {
        category(node, "layout", "position", new JsonPrimitive("Pos[x=" + x + ", y=" + y + "]"));
        return category(node, "layout", "size", new JsonPrimitive("Size[width=" + width + ", height=" + height + "]"));
    }

    /** The same, plus the absolute box the collector adds when it differs from the position. */
    private static JsonObject absolute(JsonObject node, int x) {
        bounds(node, 0, 0, 10, 10);
        return category(node, "layout", "absolute", new JsonPrimitive("Pos[x=" + x + ", y=8]"));
    }

    /** The state and visual properties the tree publishes, all of them formatted strings. */
    private static JsonObject state(JsonObject node, boolean interactive, int zIndex) {
        category(node, "state", "interactive", new JsonPrimitive(Boolean.toString(interactive)));
        category(node, "state", "focused", new JsonPrimitive(Boolean.toString(interactive)));
        return category(node, "visual", "zIndex", new JsonPrimitive(Integer.toString(zIndex)));
    }

    private static JsonObject category(JsonObject node, String category, String name, JsonElement value) {
        JsonObject categories = node.getAsJsonObject("categories");
        JsonObject group = categories.has(category) ? categories.getAsJsonObject(category) : new JsonObject();
        group.add(name, value);
        categories.add(category, group);
        return node;
    }

    private static List<String> strings(JsonArray array) {
        return array.asList().stream().map(JsonElement::getAsString).toList();
    }

    private static List<String> strings(JsonArray array, String member) {
        return array.asList().stream().map(element -> element.getAsJsonObject().get(member).getAsString()).toList();
    }

    // endregion
}
