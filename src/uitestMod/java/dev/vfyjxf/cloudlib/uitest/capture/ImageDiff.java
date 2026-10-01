package dev.vfyjxf.cloudlib.uitest.capture;

/**
 * The measured difference between two images.
 *
 * <p>Tolerance is two-sided on purpose: a maximum share of differing pixels catches a large but
 * faint change, a maximum mean squared error catches a small but sharp one.
 *
 * @param pixels              how many pixels were compared
 * @param differingPixels     how many of them differ in at least one channel
 * @param differingPercent    {@code differingPixels} as a percentage of {@code pixels}
 * @param meanSquaredError    mean of the squared per-channel differences, over channels
 * @param maxDifferingPercent the allowed {@code differingPercent}
 * @param maxMeanSquaredError the allowed {@code meanSquaredError}
 */
public record ImageDiff(
    long pixels,
    long differingPixels,
    double differingPercent,
    double meanSquaredError,
    double maxDifferingPercent,
    double maxMeanSquaredError
) {

    /** Whether both tolerances hold. */
    public boolean withinTolerance() {
        return differingPercent <= maxDifferingPercent && meanSquaredError <= maxMeanSquaredError;
    }

    /** A one-line description sized for a step log entry. */
    public String describe() {
        return String.format(
            "pixels=%d differing=%d (%.3f%%, allowed %.3f%%) mse=%.4f (allowed %.4f)",
            pixels,
            differingPixels,
            differingPercent,
            maxDifferingPercent,
            meanSquaredError,
            maxMeanSquaredError
        );
    }
}
