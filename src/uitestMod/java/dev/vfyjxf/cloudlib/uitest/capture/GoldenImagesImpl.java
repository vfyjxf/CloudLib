package dev.vfyjxf.cloudlib.uitest.capture;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vfyjxf.cloudlib.uitest.api.GoldenImages;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Golden-image comparison against {@code <goldenDir>/<scenario>/<label>.png}, falling back to the
 * baseline committed under {@code uitest/golden}.
 *
 * <p>A missing baseline is reported as a warning and passes, so a scenario that wants the assertion
 * to bite must commit one — the flag that records them is the same one the tree baselines use. The
 * committed resource is what a clean run compares against, because the run output directory is
 * deleted before every run and a recorded copy could never survive from one run to the next.
 *
 * <p>The pixel comparison itself is pure and counts both tolerances independently: the share of
 * differing pixels and the mean squared error.
 */
public final class GoldenImagesImpl implements GoldenImages {

    /** Classpath directory the committed baselines live in, mirroring {@code TreeSnapshotsImpl}. */
    public static final String resourcesDirectory = "uitest/golden";

    private static final Logger logger = LoggerFactory.getLogger("cloudlib/uitest");

    private final Path goldenDir;

    public GoldenImagesImpl(Path goldenDir) {
        this.goldenDir = goldenDir;
    }

    public Path goldenDir() {
        return goldenDir;
    }

    /** The recorded baseline file for one scenario label. */
    public Path goldenFile(String scenario, String label) {
        return goldenDir.resolve(FrameCapturePipeline.sanitize(scenario))
                .resolve(FrameCapturePipeline.sanitize(label) + ".png");
    }

    @Override
    public @Nullable String compare(
        String scenario,
        String label,
        Path actualImage,
        double maxDifferingPercent,
        double maxMeanSquaredError,
        boolean updateGolden
    ) {
        Path baseline = goldenFile(scenario, label);
        if (updateGolden) {
            return record(scenario, label, actualImage, baseline);
        }
        if (!Files.isRegularFile(baseline)) {
            return compareAgainstResource(scenario, label, actualImage, maxDifferingPercent, maxMeanSquaredError);
        }
        try (NativeImage expected = read(baseline); NativeImage actual = read(actualImage)) {
            return compareImages(expected, actual, maxDifferingPercent, maxMeanSquaredError);
        } catch (IOException | RuntimeException e) {
            return "golden image comparison failed: " + e;
        }
    }

    /**
     * Compares against the baseline committed under {@code uitest/golden}, which is what a clean run
     * reads.
     *
     * @return a failure description, or {@code null} when the resource passed or does not exist
     */
    private @Nullable String compareAgainstResource(
        String scenario,
        String label,
        Path actualImage,
        double maxDifferingPercent,
        double maxMeanSquaredError
    ) {
        String resource = resourcesDirectory + "/" + FrameCapturePipeline.sanitize(scenario) + "/"
                + FrameCapturePipeline.sanitize(label) + ".png";
        try (InputStream stream = GoldenImagesImpl.class.getClassLoader().getResourceAsStream(resource)) {
            if (stream == null) {
                logger.warn(
                    "[uitest] no golden image for {} / {}; run with -Dcloudlib.uitest.updateGolden=true"
                            + " to record one and commit it under {}",
                    scenario,
                    label,
                    resourcesDirectory
                );
                return null;
            }
            logger.info("[uitest] comparing {} / {} against the committed resource {}", scenario, label, resource);
            try (NativeImage expected = NativeImage.read(stream); NativeImage actual = read(actualImage)) {
                return compareImages(expected, actual, maxDifferingPercent, maxMeanSquaredError);
            }
        } catch (IOException | RuntimeException e) {
            return "golden image comparison failed: " + e;
        }
    }

    private static @Nullable String compareImages(
        NativeImage expected,
        NativeImage actual,
        double maxDifferingPercent,
        double maxMeanSquaredError
    ) {
        if (expected.getWidth() != actual.getWidth() || expected.getHeight() != actual.getHeight()) {
            return "golden image size changed: expected " + expected.getWidth() + "x" + expected.getHeight() + ", got "
                    + actual.getWidth() + "x" + actual.getHeight();
        }
        ImageDiff diff = compare(
            pixelsOf(expected),
            pixelsOf(actual),
            actual.getWidth(),
            actual.getHeight(),
            maxDifferingPercent,
            maxMeanSquaredError
        );
        return diff.withinTolerance() ? null : "golden image differs: " + diff.describe();
    }

    /**
     * Compares two row-major pixel arrays.
     *
     * @throws IllegalArgumentException when a pixel array does not cover the given size
     */
    public static ImageDiff compare(
        int[] baseline,
        int[] actual,
        int width,
        int height,
        double maxDifferingPercent,
        double maxMeanSquaredError
    ) {
        long expected = (long) width * height;
        if (width <= 0 || height <= 0 || baseline.length < expected || actual.length < expected) {
            throw new IllegalArgumentException(
                "pixel arrays must cover " + width + "x" + height + ", got " + baseline.length + " and " + actual.length
            );
        }
        long differing = 0;
        double squaredError = 0.0;
        for (int i = 0; i < expected; i++) {
            int left = baseline[i];
            int right = actual[i];
            if (left != right) {
                differing++;
            }
            squaredError += channelSquares(left, right);
        }
        double differingPercent = expected == 0 ? 0.0 : differing * 100.0 / expected;
        double meanSquaredError = expected == 0 ? 0.0 : squaredError / (expected * 3.0);
        return new ImageDiff(
            expected,
            differing,
            differingPercent,
            meanSquaredError,
            maxDifferingPercent,
            maxMeanSquaredError
        );
    }

    /** The sum of the squared differences of the three colour channels. */
    private static double channelSquares(int left, int right) {
        if (left == right) {
            return 0.0;
        }
        int deltaBlue = ((left >> 16) & 0xFF) - ((right >> 16) & 0xFF);
        int deltaGreen = ((left >> 8) & 0xFF) - ((right >> 8) & 0xFF);
        int deltaRed = (left & 0xFF) - (right & 0xFF);
        return (double) deltaBlue * deltaBlue + (double) deltaGreen * deltaGreen + (double) deltaRed * deltaRed;
    }

    private static int[] pixelsOf(NativeImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                pixels[y * width + x] = image.getPixelRGBA(x, y);
            }
        }
        return pixels;
    }

    private static NativeImage read(Path file) throws IOException {
        try (InputStream stream = Files.newInputStream(file)) {
            return NativeImage.read(stream);
        }
    }

    private @Nullable String record(String scenario, String label, Path actualImage, Path baseline) {
        try {
            Path parent = baseline.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.copy(actualImage, baseline, StandardCopyOption.REPLACE_EXISTING);
            logger.info("[uitest] recorded the golden image for {} / {} at {}", scenario, label, baseline);
            return null;
        } catch (IOException e) {
            return "could not record the golden image " + baseline + ": " + e;
        }
    }
}
