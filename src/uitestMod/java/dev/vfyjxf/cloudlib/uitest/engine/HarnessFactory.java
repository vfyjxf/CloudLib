package dev.vfyjxf.cloudlib.uitest.engine;

import dev.vfyjxf.cloudlib.uitest.api.CapturePipeline;
import dev.vfyjxf.cloudlib.uitest.api.GoldenImages;
import dev.vfyjxf.cloudlib.uitest.api.InputDriver;
import dev.vfyjxf.cloudlib.uitest.api.InputMode;
import dev.vfyjxf.cloudlib.uitest.api.RunConfig;
import dev.vfyjxf.cloudlib.uitest.capture.FrameCapturePipeline;
import dev.vfyjxf.cloudlib.uitest.capture.GoldenImagesImpl;
import dev.vfyjxf.cloudlib.uitest.input.RealInputDriver;
import dev.vfyjxf.cloudlib.uitest.input.SyntheticInputDriver;

/**
 * The one place the engine names the input and capture half of the harness: the driver for an input
 * mode, the capture pipeline for an output directory, and the golden-image comparator for a golden
 * directory.
 *
 * <p>Keeping the names here rather than scattering them through the runner means the two halves are
 * joined at exactly three call sites, and the engine's own contract with them is the pair of
 * interfaces in {@code uitest.api}.
 */
final class HarnessFactory {

    private HarnessFactory() {}

    /** The driver for the run's input mode: a faked pointer, or the real OS cursor. */
    static InputDriver driver(InputMode mode) {
        return mode == InputMode.real ? new RealInputDriver() : new SyntheticInputDriver();
    }

    /** The capture pipeline, writing under the run's output directory. */
    static CapturePipeline pipeline(RunConfig config) {
        return new FrameCapturePipeline(config.outDir());
    }

    /** The golden-image comparator, reading baselines under {@code <outDir>/golden}. */
    static GoldenImages goldenImages(RunConfig config) {
        return new GoldenImagesImpl(config.goldenDir());
    }
}
