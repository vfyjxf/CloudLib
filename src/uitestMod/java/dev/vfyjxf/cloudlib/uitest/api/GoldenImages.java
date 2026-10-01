package dev.vfyjxf.cloudlib.uitest.api;

import org.jspecify.annotations.Nullable;

import java.nio.file.Path;

/**
 * Golden-image comparison.
 *
 * <p>Tolerance is two-sided on purpose: a maximum share of differing pixels catches a large but
 * faint change, a maximum mean squared error catches a small but sharp one. A missing baseline is
 * the implementation's call; the harness's implementation warns and withholds the failure, and
 * records one when the run is in update-golden mode.
 */
@FunctionalInterface
public interface GoldenImages {

    /**
     * Compares a freshly captured image against the stored baseline for the label.
     *
     * @param maxDifferingPercent share of pixels that may differ, in percent
     * @param maxMeanSquaredError maximum mean squared error over the image
     * @param updateGolden        write the capture out as the new baseline instead of comparing
     * @return a human-readable failure description, or {@code null} when the image is within tolerance
     */
    @Nullable
    String compare(
        String scenario,
        String label,
        Path actualImage,
        double maxDifferingPercent,
        double maxMeanSquaredError,
        boolean updateGolden
    );
}
