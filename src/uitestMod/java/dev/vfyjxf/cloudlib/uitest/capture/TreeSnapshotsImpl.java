package dev.vfyjxf.cloudlib.uitest.capture;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.vfyjxf.cloudlib.api.ui.base.CompositeWidget;
import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionInfoCollector;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionProperty;
import dev.vfyjxf.cloudlib.uitest.api.TreeDiff;
import dev.vfyjxf.cloudlib.uitest.api.TreeSnapshots;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Serializes a mounted scene's widget tree through each widget's own
 * {@code collectInspectionInfo} report and diffs it against a recorded baseline.
 *
 * <p>Nothing here renders, so a snapshot costs one tree walk and is comparable across runs — which
 * is what makes it a usable assertion: a scenario asserts a whole structural contract (widget
 * types, keys, layout, state) without a single pixel comparison.
 *
 * <p>Nodes are identified by <em>route</em>: the root is {@code ""} and each child appends its key
 * when it has one, else its type plus its index among its siblings, disambiguated with {@code ~n}
 * when two siblings still collide. Routes are stable under unrelated siblings appearing elsewhere,
 * which keeps a diff readable.
 *
 * <p>Baselines are read from {@code <goldenDir>/<scenario>.tree.json} first and from the compiled
 * {@code uitest/golden/<scenario>.tree.json} resource second. A missing baseline is reported as a
 * warning and compares equal — there is nothing to be wrong about — so a scenario that wants the
 * assertion to bite must commit a baseline.
 */
public final class TreeSnapshotsImpl implements TreeSnapshots {

    /** Classpath directory the committed baselines live in. */
    public static final String resourcesDirectory = "uitest/golden";

    /** File suffix of a tree baseline. */
    public static final String fileSuffix = ".tree.json";

    /** The snapshot format version; a change here makes every stored baseline report a difference. */
    public static final int schema = 1;

    /** Upper bound on the reported property differences, so one broken tree cannot flood a log. */
    private static final int maxChangedEntries = 200;

    private static final Logger logger = LoggerFactory.getLogger("cloudlib/uitest");

    private static final Gson gson = new GsonBuilder().setPrettyPrinting().serializeNulls().create();

    private final Path goldenDir;

    public TreeSnapshotsImpl(Path goldenDir) {
        this.goldenDir = goldenDir;
    }

    public Path goldenDir() {
        return goldenDir;
    }

    /** The file {@link #updateGolden} writes and {@link #compare} prefers. */
    public Path goldenFile(String scenario) {
        return goldenDir.resolve(FrameCapturePipeline.sanitize(scenario) + fileSuffix);
    }

    @Override
    public String serialize(Scene scene) {
        JsonObject document = new JsonObject();
        document.addProperty("schema", schema);
        document.add("root", buildNode(scene.root(), ""));
        return gson.toJson(document);
    }

    @Override
    public TreeDiff compare(String scenario, Scene scene) {
        String baseline = readBaseline(scenario);
        if (baseline == null) {
            logger.warn(
                "[uitest] no tree baseline for scenario {}; run with -Dcloudlib.uitest.updateGolden=true"
                        + " to record one under {}",
                scenario,
                goldenDir
            );
            return TreeDiff.empty();
        }
        try {
            return diff(baseline, serialize(scene));
        } catch (RuntimeException e) {
            return new TreeDiff(List.of(), List.of(), List.of("baseline for " + scenario + " could not be read: " + e));
        }
    }

    @Override
    public void updateGolden(String scenario, Scene scene) {
        writeGolden(scenario, serialize(scene));
    }

    /** Writes {@code json} as the scenario's baseline, replacing any previous one. */
    public void writeGolden(String scenario, String json) {
        Path file = goldenFile(scenario);
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, json, StandardCharsets.UTF_8);
            moveInto(temporary, file);
        } catch (IOException e) {
            logger.warn("[uitest] could not write the tree baseline {}: {}", file, e.toString());
        }
    }

    /** The stored baseline text, or {@code null} when the scenario has none. */
    public @Nullable String readBaseline(String scenario) {
        Path file = goldenFile(scenario);
        try {
            if (Files.isRegularFile(file)) {
                return Files.readString(file, StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            logger.warn("[uitest] could not read the tree baseline {}: {}", file, e.toString());
        }
        String resource = resourcesDirectory + "/" + FrameCapturePipeline.sanitize(scenario) + fileSuffix;
        try (InputStream stream = TreeSnapshotsImpl.class.getClassLoader().getResourceAsStream(resource)) {
            if (stream == null) {
                return null;
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            logger.warn("[uitest] could not read the tree baseline resource {}: {}", resource, e.toString());
            return null;
        }
    }

    /** Diffs two serialized trees. */
    public static TreeDiff diff(String baselineJson, String currentJson) {
        JsonObject baselineDocument = JsonParser.parseString(baselineJson).getAsJsonObject();
        JsonObject currentDocument = JsonParser.parseString(currentJson).getAsJsonObject();
        Map<String, JsonObject> baseline = flatten(baselineDocument);
        Map<String, JsonObject> current = flatten(currentDocument);
        List<String> missing = new ArrayList<>();
        List<String> extra = new ArrayList<>();
        List<String> changed = new ArrayList<>();
        for (String route : baseline.keySet()) {
            if (!current.containsKey(route)) {
                missing.add(route);
            }
        }
        for (String route : current.keySet()) {
            if (!baseline.containsKey(route)) {
                extra.add(route);
            }
        }
        for (Map.Entry<String, JsonObject> entry : baseline.entrySet()) {
            JsonObject live = current.get(entry.getKey());
            if (live != null) {
                compareProperties(entry.getKey(), entry.getValue(), live, changed);
            }
        }
        if (changed.size() > maxChangedEntries) {
            changed.subList(maxChangedEntries, changed.size()).clear();
            changed.add("... more property differences were dropped");
        }
        return new TreeDiff(missing, extra, changed);
    }

    // region serialization

    private static JsonObject buildNode(Widget widget, String route) {
        JsonObject node = new JsonObject();
        node.addProperty("type", widget.inspectionTypeName());
        node.add("key", keyJson(widget.key()));
        node.addProperty("route", route);
        node.add("categories", categoriesJson(widget));
        if (widget instanceof CompositeWidget<?> composite) {
            List<? extends Widget> children = composite.children();
            JsonArray childArray = new JsonArray();
            Map<String, Integer> occurrences = new LinkedHashMap<>();
            for (int index = 0; index < children.size(); index++) {
                Widget child = children.get(index);
                childArray.add(buildNode(child, route + "/" + childSegment(child, index, occurrences)));
            }
            node.add("children", childArray);
        }
        return node;
    }

    private static String childSegment(Widget child, int index, Map<String, Integer> occurrences) {
        Object key = child.key();
        String base = key != null ? String.valueOf(key) : child.inspectionTypeName() + "#" + index;
        Integer seen = occurrences.merge(base, 1, Integer::sum);
        return seen == 1 ? base : base + "~" + (seen - 1);
    }

    private static JsonElement keyJson(@Nullable Object key) {
        return key == null ? JsonNull.INSTANCE : new JsonPrimitive(String.valueOf(key));
    }

    private static JsonObject categoriesJson(Widget widget) {
        InspectionInfoCollector collector = InspectionInfoCollector.from(widget);
        Map<String, JsonObject> byCategory = new LinkedHashMap<>();
        for (InspectionProperty property : collector.getAll()) {
            byCategory.computeIfAbsent(property.category(), category -> new JsonObject())
                    .addProperty(property.name(), property.value());
        }
        JsonObject categories = new JsonObject();
        for (Map.Entry<String, JsonObject> entry : byCategory.entrySet()) {
            categories.add(entry.getKey(), entry.getValue());
        }
        return categories;
    }

    // endregion

    // region diffing

    /** Flattens a document's node tree into route to node, children excluded. */
    private static Map<String, JsonObject> flatten(JsonObject document) {
        Map<String, JsonObject> nodes = new LinkedHashMap<>();
        JsonElement root = document.get("root");
        if (root instanceof JsonObject rootObject) {
            flattenInto(rootObject, nodes);
        }
        return nodes;
    }

    private static void flattenInto(JsonObject node, Map<String, JsonObject> nodes) {
        String route = stringOr(node, "route", "");
        JsonObject shallow = new JsonObject();
        shallow.addProperty("type", stringOr(node, "type", ""));
        shallow.add("key", node.get("key") == null ? JsonNull.INSTANCE : node.get("key"));
        shallow.add("categories", objectOr(node, "categories"));
        nodes.put(route, shallow);
        JsonElement children = node.get("children");
        if (children instanceof JsonArray childArray) {
            for (JsonElement child : childArray) {
                if (child instanceof JsonObject childObject) {
                    flattenInto(childObject, nodes);
                }
            }
        }
    }

    private static void compareProperties(String route, JsonObject baseline, JsonObject current, List<String> changed) {
        JsonObject baselineCategories = objectOr(baseline, "categories");
        JsonObject currentCategories = objectOr(current, "categories");
        for (String category : union(baselineCategories.keySet(), currentCategories.keySet())) {
            JsonObject baselineProperties = objectOr(baselineCategories, category);
            JsonObject currentProperties = objectOr(currentCategories, category);
            for (String name : union(baselineProperties.keySet(), currentProperties.keySet())) {
                String before = valueOr(baselineProperties, name);
                String after = valueOr(currentProperties, name);
                if (!Objects.equals(before, after)) {
                    changed.add(route + " " + category + "." + name + " " + before + " -> " + after);
                }
            }
        }
    }

    private static Set<String> union(Set<String> left, Set<String> right) {
        Set<String> union = new TreeSet<>(left);
        union.addAll(right);
        return union;
    }

    private static JsonObject objectOr(JsonObject parent, String member) {
        JsonElement value = parent.get(member);
        return value instanceof JsonObject object ? object : new JsonObject();
    }

    private static String stringOr(JsonObject parent, String member, String fallback) {
        JsonElement value = parent.get(member);
        return value instanceof JsonPrimitive primitive ? primitive.getAsString() : fallback;
    }

    private static String valueOr(JsonObject parent, String member) {
        JsonElement value = parent.get(member);
        return value == null || value.isJsonNull() ? "null" : value.getAsString();
    }

    // endregion

    private static void moveInto(Path temporary, Path target) throws IOException {
        try {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
