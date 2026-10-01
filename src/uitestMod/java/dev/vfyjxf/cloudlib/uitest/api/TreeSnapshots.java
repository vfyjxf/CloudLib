package dev.vfyjxf.cloudlib.uitest.api;

import dev.vfyjxf.cloudlib.api.ui.base.Scene;

/**
 * Serializes a mounted scene's widget tree and diffs it against a recorded baseline.
 *
 * <p>The snapshot is built from each widget's own {@code collectInspectionInfo} report, so it needs
 * no rendering and stays comparable across runs. Baselines live under the harness golden directory
 * as {@code <scenario>.tree.json}; updating them is opt-in through the run's update-golden flag.
 */
public interface TreeSnapshots {

    /** The live tree as a stable, pretty-printed JSON document. */
    String serialize(Scene scene);

    /** How the live tree differs from the baseline stored for the scenario. */
    TreeDiff compare(String scenario, Scene scene);

    /** Overwrites the scenario's baseline with the live tree. */
    void updateGolden(String scenario, Scene scene);
}
