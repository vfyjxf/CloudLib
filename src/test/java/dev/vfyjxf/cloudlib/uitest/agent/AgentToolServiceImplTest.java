package dev.vfyjxf.cloudlib.uitest.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.SceneContext;
import dev.vfyjxf.cloudlib.api.ui.base.SceneHost;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import dev.vfyjxf.cloudlib.uitest.capture.TreeSnapshotsImpl;
import net.minecraft.client.gui.Font;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The service core, driven off-screen with an injected scene list and a null client: the unfiltered
 * tree has to be the harness snapshot itself, the filtered walk has to stay shaped like it, inspect
 * has to report geometry/layout/relations, and a scene index that no longer names its snapshot slot
 * has to be rejected rather than guessed.
 */
class AgentToolServiceImplTest {

    private static final int screenW = 320;
    private static final int screenH = 180;

    @Test
    void scenesListsTheSnapshotWithStableIndicesAndVersion() {
        Fixture fixture = fixture();
        AgentToolServiceImpl service = service(fixture.scene);

        JsonObject data = ok(service.scenes());
        assertTrue(data.get("liveScenesVersion").getAsLong() >= 1);
        JsonArray scenes = data.getAsJsonArray("scenes");
        assertEquals(1, scenes.size());

        JsonObject entry = scenes.get(0).getAsJsonObject();
        assertEquals(0, entry.get("index").getAsInt());
        assertEquals("screen", entry.get("kind").getAsString());
        assertTrue(entry.get("screenClass").isJsonNull(), "the headless test host is not a screen host");
        assertEquals("WidgetGroup", entry.get("rootType").getAsString());
        assertEquals(5, entry.get("widgetCount").getAsInt());

        long version = data.get("liveScenesVersion").getAsLong();
        assertEquals(
            version,
            ok(service.scenes()).get("liveScenesVersion").getAsLong(),
            "an unchanged list keeps its version"
        );
    }

    @Test
    void theUnfilteredTreeIsTheHarnessSnapshotItself() {
        Fixture fixture = fixture();
        AgentToolServiceImpl service = service(fixture.scene);
        ok(service.scenes());

        JsonObject data = ok(service.uiTree(0, null, null));
        assertEquals(TreeSnapshotsImpl.schema, data.get("schema").getAsInt());
        assertEquals(0, data.get("scene").getAsInt());
        assertEquals("WidgetGroup", data.get("rootType").getAsString());
        assertEquals(5, data.get("widgetCount").getAsInt());
        assertEquals(5, data.get("nodeCount").getAsInt());
        assertTrue(data.get("maxDepth").isJsonNull());
        assertTrue(data.get("routePrefix").isJsonNull());

        JsonObject expected = JsonParser
                .parseString(new TreeSnapshotsImpl(Path.of("build", "uitest-test-golden")).serialize(fixture.scene))
                .getAsJsonObject().getAsJsonObject("root");
        assertEquals(expected, data.getAsJsonObject("root"));
    }

    @Test
    void theDepthLimitedWalkKeepsTheSnapshotShape() {
        Fixture fixture = fixture();
        AgentToolServiceImpl service = service(fixture.scene);
        ok(service.scenes());

        JsonObject fromSerializer = ok(service.uiTree(0, null, null)).getAsJsonObject("root");
        JsonObject fromWalk = ok(service.uiTree(0, Integer.MAX_VALUE, null)).getAsJsonObject("root");
        assertEquals(fromSerializer, fromWalk, "the walker has to produce the serializer's nodes exactly");

        JsonObject oneLevel = ok(service.uiTree(0, 1, null)).getAsJsonObject("root");
        assertEquals("WidgetGroup", oneLevel.get("type").getAsString());
        JsonArray children = oneLevel.getAsJsonArray("children");
        assertEquals(3, children.size());
        assertEquals("/alpha", children.get(0).getAsJsonObject().get("route").getAsString());
        assertEquals("/Widget#1", children.get(1).getAsJsonObject().get("route").getAsString());
        assertEquals("/panel", children.get(2).getAsJsonObject().get("route").getAsString());
        assertFalse(children.get(2).getAsJsonObject().has("children"), "a cut-off composite omits children");

        JsonObject zeroLevel = ok(service.uiTree(0, 0, null)).getAsJsonObject("root");
        assertFalse(zeroLevel.has("children"));
        assertEquals(1, ok(service.uiTree(0, 0, null)).get("nodeCount").getAsInt());
    }

    @Test
    void aRoutePrefixLimitsTheTreeToThatSubtree() {
        Fixture fixture = fixture();
        AgentToolServiceImpl service = service(fixture.scene);
        ok(service.scenes());

        JsonObject data = ok(service.uiTree(0, null, "/panel"));
        JsonObject root = data.getAsJsonObject("root");
        assertEquals("/panel", root.get("route").getAsString());
        assertEquals("panel", root.get("key").getAsString());
        JsonArray children = root.getAsJsonArray("children");
        assertEquals(1, children.size());
        assertEquals("/panel/inner", children.get(0).getAsJsonObject().get("route").getAsString());
        assertEquals("/panel", data.get("routePrefix").getAsString());
        assertEquals(2, data.get("nodeCount").getAsInt());
        assertEquals(5, data.get("widgetCount").getAsInt(), "widgetCount stays the scene total");

        assertEquals(AgentErrors.routeNotFound, Objects.requireNonNull(service.uiTree(0, 1, "/nope").errorCode()));
    }

    @Test
    void inspectReportsGeometryLayoutStateAndRelations() {
        Fixture fixture = fixture();
        AgentToolServiceImpl service = service(fixture.scene);
        ok(service.scenes());

        JsonObject data = ok(service.uiInspect(0, "/alpha"));
        assertEquals("/alpha", data.get("route").getAsString());
        assertEquals("Widget", data.get("type").getAsString());
        assertEquals("alpha", data.get("key").getAsString());

        JsonObject bounds = data.getAsJsonObject("geometry").getAsJsonObject("absoluteBounds");
        assertTrue(bounds.get("width").getAsInt() > 0, "a laid-out widget has a positive width");
        assertTrue(bounds.get("height").getAsInt() > 0, "a laid-out widget has a positive height");
        assertTrue(bounds.get("x").getAsInt() >= 11, "the left margin pushes the widget right");
        assertTrue(data.getAsJsonObject("geometry").get("visible").getAsBoolean());
        assertTrue(data.getAsJsonObject("geometry").get("interactive").getAsBoolean());

        JsonObject layout = data.getAsJsonObject("layout");
        assertEquals(3.0, layout.getAsJsonObject("margin").get("top").getAsDouble());
        assertEquals(5.0, layout.getAsJsonObject("margin").get("right").getAsDouble());
        assertEquals(7.0, layout.getAsJsonObject("margin").get("bottom").getAsDouble());
        assertEquals(11.0, layout.getAsJsonObject("margin").get("left").getAsDouble());
        assertNotNull(layout.getAsJsonObject("border"));
        assertNotNull(layout.getAsJsonObject("padding"));

        JsonObject state = data.getAsJsonObject("state");
        assertFalse(state.get("focused").getAsBoolean());
        assertFalse(state.get("hovered").getAsBoolean());
        assertFalse(state.get("focusable").getAsBoolean());
        assertFalse(state.get("dragging").getAsBoolean());

        assertEquals("", data.get("parentRoute").getAsString());
        assertEquals(0, data.getAsJsonArray("childRoutes").size());
        assertTrue(data.getAsJsonObject("categories").has("basic"));

        JsonObject root = ok(service.uiInspect(0, ""));
        assertEquals("", root.get("route").getAsString());
        assertEquals("WidgetGroup", root.get("type").getAsString());
        assertTrue(root.get("parentRoute").isJsonNull());
        JsonArray childRoutes = root.getAsJsonArray("childRoutes");
        assertEquals(3, childRoutes.size());
        assertEquals("/alpha", childRoutes.get(0).getAsString());
        assertEquals("/panel", childRoutes.get(2).getAsString());

        JsonObject panel = ok(service.uiInspect(0, "/panel/inner"));
        assertEquals("/panel", panel.get("parentRoute").getAsString());
    }

    @Test
    void anUnknownRouteIsReportedAsNotFound() {
        Fixture fixture = fixture();
        AgentToolServiceImpl service = service(fixture.scene);
        ok(service.scenes());

        assertEquals(AgentErrors.routeNotFound, Objects.requireNonNull(service.uiInspect(0, "/missing").errorCode()));
        assertEquals(
            AgentErrors.routeNotFound,
            Objects.requireNonNull(service.uiInspect(0, "/alpha/deep").errorCode())
        );
    }

    @Test
    void aSceneIndexOutsideTheSnapshotIsStale() {
        Fixture fixture = fixture();
        AgentToolServiceImpl service = service(fixture.scene);

        assertEquals(AgentErrors.staleScene, Objects.requireNonNull(service.uiTree(0, null, null).errorCode()));
        assertEquals(AgentErrors.staleScene, Objects.requireNonNull(service.uiInspect(0, "").errorCode()));

        ok(service.scenes());
        assertEquals(AgentErrors.staleScene, Objects.requireNonNull(service.uiTree(7, null, null).errorCode()));
        assertEquals(AgentErrors.staleScene, Objects.requireNonNull(service.uiInspect(-1, "").errorCode()));
    }

    @Test
    void aChangedSceneListMovesTheVersionOn() {
        Fixture first = fixture();
        Fixture second = fixture();
        AtomicReference<List<Scene>> live = new AtomicReference<>(List.of(first.scene));
        AgentToolServiceImpl service = new AgentToolServiceImpl(live::get, () -> null);

        long version = ok(service.scenes()).get("liveScenesVersion").getAsLong();
        ok(service.uiTree(0, null, null));

        live.set(List.of(second.scene));
        ok(service.scenes());
        assertEquals(AgentErrors.staleScene, Objects.requireNonNull(service.uiTree(1, null, null).errorCode()));
        assertTrue(version >= 1);
    }

    @Test
    void aNegativeDepthIsRejected() {
        Fixture fixture = fixture();
        AgentToolServiceImpl service = service(fixture.scene);
        ok(service.scenes());
        assertEquals(AgentErrors.badRequest, Objects.requireNonNull(service.uiTree(0, -1, null).errorCode()));
    }

    @Test
    void theSlimTreeDropsStyleCategoriesOnly() {
        Fixture fixture = fixture();
        AgentToolServiceImpl service = service(fixture.scene);
        ok(service.scenes());

        JsonObject full = ok(service.uiTree(0, null, null)).getAsJsonObject("root");
        assertTrue(hasStyleCategory(full), "the fixture's styled widgets produce style-* categories");

        JsonObject data = ok(service.uiTree(0, null, null, true));
        assertTrue(data.get("slim").getAsBoolean());
        JsonObject slim = data.getAsJsonObject("root");
        assertFalse(hasStyleCategory(slim), "no style-* category survives a slim dump");
        assertEquals(
            data.get("nodeCount").getAsInt(),
            ok(service.uiTree(0, null, null)).get("nodeCount").getAsInt(),
            "slimming never drops nodes"
        );
        assertEquals(full.get("route"), slim.get("route"));
        assertEquals(full.get("type"), slim.get("type"));
    }

    @Test
    void inspectCarriesTheSnapshotVersion() {
        Fixture fixture = fixture();
        AgentToolServiceImpl service = service(fixture.scene);
        long version = ok(service.scenes()).get("liveScenesVersion").getAsLong();
        assertEquals(version, ok(service.uiInspect(0, "/alpha")).get("liveScenesVersion").getAsLong());
    }

    @Test
    void exportCollectsChainedEligibilityInTreeOrder() {
        Fixture fixture = fixture();

        List<UiExport.Candidate> all = UiExport.collect(fixture.scene, true, UiExport.defaultMaxMarks);
        assertEquals(5, all.size());
        assertEquals("", all.get(0).route());
        assertEquals("/alpha", all.get(1).route());
        assertEquals("/panel", all.get(3).route());
        assertEquals("/panel/inner", all.get(4).route());
        assertEquals("/panel", all.get(4).parentRoute());
        assertEquals(5, all.get(4).n());

        // the default filter keeps everything here because the whole fixture is interactive
        assertEquals(5, UiExport.collect(fixture.scene, false, UiExport.defaultMaxMarks).size());

        // a hidden widget drops out of both filters, its visible sibling stays
        Widget inner = AgentRoutes.resolve(fixture.scene, "/panel/inner");
        Objects.requireNonNull(inner).setVisible(false);
        assertEquals(4, UiExport.collect(fixture.scene, false, UiExport.defaultMaxMarks).size());
        assertEquals(4, UiExport.collect(fixture.scene, true, UiExport.defaultMaxMarks).size());
        inner.setVisible(true);

        // a non-interactive subtree drops out of the default filter but not of all
        Widget panel = AgentRoutes.resolve(fixture.scene, "/panel");
        Objects.requireNonNull(panel).setInteractive(false);
        List<UiExport.Candidate> interactiveOnly = UiExport.collect(fixture.scene, false, UiExport.defaultMaxMarks);
        assertEquals(3, interactiveOnly.size());
        assertEquals(5, UiExport.collect(fixture.scene, true, UiExport.defaultMaxMarks).size());
        panel.setInteractive(true);

        // the cap wins over eligibility
        assertEquals(2, UiExport.collect(fixture.scene, true, 2).size());
    }

    private static boolean hasStyleCategory(JsonObject node) {
        JsonElement categories = node.get("categories");
        if (categories instanceof JsonObject categoryObject) {
            for (String name : categoryObject.keySet()) {
                if (name.startsWith("style-")) {
                    return true;
                }
            }
        }
        JsonElement children = node.get("children");
        if (children instanceof JsonArray childArray) {
            for (JsonElement child : childArray) {
                if (child instanceof JsonObject childObject && hasStyleCategory(childObject)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    void healthReportsOfflineWithoutAClient() {
        AgentServerState.stopped();
        AgentServerState.running(8790);
        try {
            AgentToolServiceImpl service = new AgentToolServiceImpl(() -> List.of(), () -> null);
            JsonObject data = ok(service.health());
            assertEquals("OFFLINE", data.get("gameState").getAsString());
            assertTrue(data.get("currentScreen").isJsonNull());
            assertEquals(0, data.get("fps").getAsInt());
            assertTrue(data.get("uptimeMs").getAsLong() >= 0);
            assertEquals(8790, data.getAsJsonObject("server").get("port").getAsInt());
        } finally {
            AgentServerState.stopped();
        }
    }

    private static AgentToolServiceImpl service(Scene scene) {
        return new AgentToolServiceImpl(() -> List.of(scene), () -> null);
    }

    private static JsonObject ok(AgentResult result) {
        assertTrue(result.ok(), () -> "expected success but got " + result.errorCode() + ": " + result.errorMessage());
        return Objects.requireNonNull(result.data());
    }

    private static Fixture fixture() {
        WidgetGroup<Widget> root = new WidgetGroup<>();
        root.useStyle(UIStyles.sizeFull());

        Widget alpha = new Widget();
        alpha.setKey("alpha");
        alpha.useStyle(UIStyles.sizeOf(40, 20), UIStyles.margin(3, 5, 7, 11));
        root.addWidget(alpha);

        Widget unkeyed = new Widget();
        root.addWidget(unkeyed);

        WidgetGroup<Widget> panel = new WidgetGroup<>();
        panel.setKey("panel");
        Widget inner = new Widget();
        inner.setKey("inner");
        panel.addWidget(inner);
        root.addWidget(panel);

        Scene scene = new Scene(root);
        scene.init();
        scene.mount(SceneContext.create(testSceneHost()));
        scene.setLayoutArea(screenW, screenH);
        scene.stabilize();

        return new Fixture(scene);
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

    private record Fixture(Scene scene) {}
}
