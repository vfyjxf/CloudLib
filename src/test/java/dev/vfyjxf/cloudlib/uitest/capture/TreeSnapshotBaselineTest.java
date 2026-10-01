package dev.vfyjxf.cloudlib.uitest.capture;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Where a baseline lives and how it round-trips: the golden directory is written atomically and
 * read back in preference to any compiled resource, and a scenario name never leaks a path
 * separator into a file name.
 */
class TreeSnapshotBaselineTest {

    private static final String document = "{\"schema\":1,\"root\":{\"type\":\"WidgetGroup\",\"route\":\"\"}}";

    @Test
    void aWrittenBaselineReadsBackVerbatim(@TempDir Path goldenDir) {
        TreeSnapshotsImpl snapshots = new TreeSnapshotsImpl(goldenDir);
        snapshots.writeGolden("demo scenario", document);
        assertEquals(document, snapshots.readBaseline("demo scenario"));
        assertTrue(Files.isRegularFile(snapshots.goldenFile("demo scenario")));
    }

    @Test
    void writingCreatesTheGoldenDirectoryAndLeavesNoTemporaryFile(@TempDir Path goldenDir) throws Exception {
        Path nested = goldenDir.resolve("deeper");
        TreeSnapshotsImpl snapshots = new TreeSnapshotsImpl(nested);
        snapshots.writeGolden("demo", document);
        assertTrue(Files.isDirectory(nested));
        try (var entries = Files.list(nested)) {
            assertEquals(1, entries.count(), "the atomic write must not leave a .tmp behind");
        }
    }

    @Test
    void aScenarioWithNoBaselineReadsNull(@TempDir Path goldenDir) {
        assertNull(new TreeSnapshotsImpl(goldenDir).readBaseline("nothing recorded"));
    }

    @Test
    void aBaselineNameIsFilesystemSafe(@TempDir Path goldenDir) {
        TreeSnapshotsImpl snapshots = new TreeSnapshotsImpl(goldenDir);
        assertEquals(goldenDir.resolve("a_b.tree.json"), snapshots.goldenFile("a/b"));
        assertEquals(goldenDir.resolve("keep.dots_and-dashes.tree.json"), snapshots.goldenFile("keep.dots_and-dashes"));
    }

    @Test
    void aRewrittenBaselineReplacesThePreviousOne(@TempDir Path goldenDir) {
        TreeSnapshotsImpl snapshots = new TreeSnapshotsImpl(goldenDir);
        snapshots.writeGolden("demo", document);
        String replacement = "{\"schema\":1,\"root\":{\"type\":\"OtherWidget\",\"route\":\"\"}}";
        snapshots.writeGolden("demo", replacement);
        assertEquals(replacement, snapshots.readBaseline("demo"));
    }

    @Test
    void sanitizeCollapsesAnythingFilesystemHostile() {
        assertEquals("WidgetGroup_0", FrameCapturePipeline.sanitize("WidgetGroup#0"));
        assertEquals("a_b", FrameCapturePipeline.sanitize("a  b"));
        assertEquals("panel", FrameCapturePipeline.sanitize("panel"));
        assertFalse(FrameCapturePipeline.sanitize("a/b").contains("/"));
    }
}
