package dev.vfyjxf.cloudlib.uitest.api;

import org.jspecify.annotations.Nullable;

/**
 * A screenshot the run produced.
 *
 * @param kind        {@code FULL} or {@code ELEMENT}
 * @param path        the file, relative to the run's output directory, with forward slashes
 * @param elementPath the structural path of the cropped widget, or {@code null} for a full frame
 * @param suspect     whether the image looked like a single flat colour, which usually means the
 *                    wrong framebuffer was read
 */
public record CaptureRef(String kind, String path, @Nullable String elementPath, boolean suspect) {

    /**
     * Whether {@code written} is the file this ref was a guess at.
     *
     * <p>An element capture is written as {@code NN_label__<widget slug>.png} — the slug goes before
     * the extension — and only the capture side knows it, so the guess {@code NN_label.png} has to
     * be matched against the stem, not against the whole name.
     */
    public boolean matches(String written) {
        if (written.equals(path)) {
            return true;
        }
        int extension = path.lastIndexOf('.');
        String stem = extension < 0 ? path : path.substring(0, extension);
        return written.startsWith(stem + "__");
    }

    /** This ref, re-pointed at the file the pipeline really wrote. */
    public CaptureRef relocated(String writtenKind, String writtenPath, boolean writtenSuspect) {
        return new CaptureRef(writtenKind, writtenPath, elementPath, writtenSuspect);
    }
}
