package dev.vfyjxf.cloudlib.uitest.capture;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.SceneContext;
import dev.vfyjxf.cloudlib.api.ui.base.SceneHost;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import net.minecraft.client.gui.Font;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The snapshot itself: a small mounted scene walked through {@code collectInspectionInfo}, checked
 * for the route each node is filed under and for the stability two runs of the same tree must have
 * (a snapshot that drifts cannot be a baseline).
 */
class TreeSnapshotSerializeTest {

    private static final int screenW = 320;
    private static final int screenH = 180;

    @Test
    void serializeWalksTheTreeAndFilesEveryNodeUnderItsRoute() {
        Scene scene = scene("alpha");
        String json = new TreeSnapshotsImpl(Path.of("build", "uitest-test-golden")).serialize(scene);

        assertTrue(json.contains("\n"), "the snapshot has to be pretty printed");
        JsonObject document = JsonParser.parseString(json).getAsJsonObject();
        assertEquals(TreeSnapshotsImpl.schema, document.get("schema").getAsInt());

        JsonObject root = document.getAsJsonObject("root");
        assertEquals("", root.get("route").getAsString());
        assertTrue(root.get("key").isJsonNull());
        assertEquals("WidgetGroup", root.get("type").getAsString());

        JsonArray children = root.getAsJsonArray("children");
        assertEquals(2, children.size());

        JsonObject keyed = children.get(0).getAsJsonObject();
        assertEquals("alpha", keyed.get("key").getAsString());
        assertEquals("/alpha", keyed.get("route").getAsString());
        assertEquals("Widget", keyed.get("type").getAsString());

        JsonObject unkeyed = children.get(1).getAsJsonObject();
        assertTrue(unkeyed.get("key").isJsonNull());
        assertEquals("/Widget#1", unkeyed.get("route").getAsString());

        JsonObject categories = unkeyed.getAsJsonObject("categories");
        assertTrue(categories.has("basic"), categories.toString());
        assertTrue(categories.getAsJsonObject("basic").has("lifecycle"));
        assertTrue(categories.has("layout"));
        assertTrue(categories.has("state"));
    }

    @Test
    void twoSnapshotsOfTheSameTreeAreByteIdentical() {
        Scene scene = scene("alpha");
        TreeSnapshotsImpl snapshots = new TreeSnapshotsImpl(Path.of("build", "uitest-test-golden"));
        String first = snapshots.serialize(scene);
        String second = snapshots.serialize(scene);
        assertEquals(first, second, "a snapshot must not depend on anything but the tree");
    }

    @Test
    void aSceneSnapshotDiffedAgainstItselfMatches() {
        Scene scene = scene("alpha");
        TreeSnapshotsImpl snapshots = new TreeSnapshotsImpl(Path.of("build", "uitest-test-golden"));
        String json = snapshots.serialize(scene);
        assertTrue(TreeSnapshotsImpl.diff(json, json).matches());
    }

    @Test
    void theSameTreeUnderADifferentKeyIsReportedAsAStructuralChange() {
        TreeSnapshotsImpl snapshots = new TreeSnapshotsImpl(Path.of("build", "uitest-test-golden"));
        String baseline = snapshots.serialize(scene("alpha"));
        String live = snapshots.serialize(scene("beta"));
        var diff = TreeSnapshotsImpl.diff(baseline, live);
        assertTrue(diff.missing().contains("/alpha"), diff.describe());
        assertTrue(diff.extra().contains("/beta"), diff.describe());
    }

    private static Scene scene(String key) {
        WidgetGroup<Widget> root = new WidgetGroup<>();
        root.useStyle(UIStyles.sizeFull());
        Widget keyed = new Widget();
        keyed.setKey(key);
        root.addWidget(keyed);
        root.addWidget(new Widget());

        Scene scene = new Scene(root);
        scene.init();
        scene.mount(SceneContext.create(testSceneHost()));
        scene.setLayoutArea(screenW, screenH);
        scene.stabilize();
        return scene;
    }

    private static SceneHost testSceneHost() {
        return new SceneHost() {
            @Override
            @SuppressWarnings("NullAway")
            public Font font() {
                return null; // headless — no text measure goes through the host
            }

            @Override
            public int width() {
                return screenW;
            }

            @Override
            public int height() {
                return screenH;
            }
        };
    }
}
