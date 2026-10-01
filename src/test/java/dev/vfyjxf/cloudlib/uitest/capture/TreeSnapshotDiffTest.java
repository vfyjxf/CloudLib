package dev.vfyjxf.cloudlib.uitest.capture;

import dev.vfyjxf.cloudlib.uitest.api.TreeDiff;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The tree-baseline diff, exercised on hand-written documents so the codec never has to agree with
 * itself: every case states the JSON a real snapshot would produce and the difference it has to
 * report.
 */
class TreeSnapshotDiffTest {

    private static final String panel = "{\"type\":\"PanelWidget\",\"key\":\"panel\",\"route\":\"/panel\","
            + "\"categories\":{\"state\":{\"visible\":\"true\",\"hovered\":\"false\"}}}";

    private static final String widget = "{\"type\":\"Widget\",\"key\":null,\"route\":\"/Widget#1\","
            + "\"categories\":{\"state\":{\"visible\":\"true\"}}}";

    private static final String baseline = tree(panel + "," + widget);

    private static String tree(String children) {
        return "{\"schema\":1,\"root\":{\"type\":\"WidgetGroup\",\"key\":null,\"route\":\"\","
                + "\"categories\":{\"layout\":{\"size\":\"(200, 100)\"}},\"children\":[" + children + "]}}";
    }

    @Test
    void anIdenticalTreeMatches() {
        assertTrue(TreeSnapshotsImpl.diff(baseline, baseline).matches());
    }

    @Test
    void aChangedPropertyIsReportedWithItsRouteAndOldAndNewValue() {
        String live = baseline.replace("\"hovered\":\"false\"", "\"hovered\":\"true\"");
        TreeDiff diff = TreeSnapshotsImpl.diff(baseline, live);
        assertFalse(diff.matches());
        assertTrue(diff.missing().isEmpty());
        assertTrue(diff.extra().isEmpty());
        assertEquals(List.of("/panel state.hovered false -> true"), diff.changed());
    }

    @Test
    void aRemovedNodeIsReportedAsMissing() {
        TreeDiff diff = TreeSnapshotsImpl.diff(baseline, tree(panel));
        assertEquals(List.of("/Widget#1"), diff.missing());
        assertTrue(diff.extra().isEmpty());
        assertTrue(diff.changed().isEmpty());
        assertTrue(diff.describe().contains("1 missing"), diff.describe());
    }

    @Test
    void anAddedNodeIsReportedAsExtra() {
        String button = "{\"type\":\"ButtonWidget\",\"key\":\"go\",\"route\":\"/go\","
                + "\"categories\":{\"state\":{\"visible\":\"true\"}}}";
        TreeDiff diff = TreeSnapshotsImpl.diff(baseline, tree(panel + "," + widget + "," + button));
        assertEquals(List.of("/go"), diff.extra());
        assertTrue(diff.missing().isEmpty());
        assertTrue(diff.changed().isEmpty());
    }

    @Test
    void aPropertyThatOnlyTheLiveTreeHasIsReportedAsAPair() {
        String live = baseline.replace("\"hovered\":\"false\"", "\"hovered\":\"false\",\"focused\":\"true\"");
        TreeDiff diff = TreeSnapshotsImpl.diff(baseline, live);
        assertEquals(List.of("/panel state.focused null -> true"), diff.changed());
    }

    @Test
    void aNestedNodeIsIdentifiedByItsWholeRoute() {
        String child = "{\"type\":\"LabelWidget\",\"key\":null,\"route\":\"/panel/LabelWidget#0\","
                + "\"categories\":{\"state\":{\"visible\":\"true\"}}}";
        String nestedPanel = "{\"type\":\"PanelWidget\",\"key\":\"panel\",\"route\":\"/panel\","
                + "\"categories\":{\"state\":{\"visible\":\"true\",\"hovered\":\"false\"}},\"children\":[" + child
                + "]}";
        TreeDiff diff = TreeSnapshotsImpl.diff(tree(panel), tree(nestedPanel));
        assertEquals(List.of("/panel/LabelWidget#0"), diff.extra());
        assertTrue(diff.changed().isEmpty(), diff.changed().toString());
    }

    @Test
    void anEmptyDiffDescribesItself() {
        assertTrue(TreeDiff.empty().matches());
        assertEquals("tree matches", TreeDiff.empty().describe());
    }
}
