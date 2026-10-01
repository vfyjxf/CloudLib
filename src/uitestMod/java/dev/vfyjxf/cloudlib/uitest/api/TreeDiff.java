package dev.vfyjxf.cloudlib.uitest.api;

import java.util.List;

/**
 * How a live widget tree differs from a recorded baseline.
 *
 * @param missing node paths the baseline has and the live tree does not
 * @param extra   node paths the live tree has and the baseline does not
 * @param changed property differences on nodes present in both, as {@code path property old -> new}
 */
public record TreeDiff(List<String> missing, List<String> extra, List<String> changed) {

    /** A diff that reports no difference. */
    public static TreeDiff empty() {
        return new TreeDiff(List.of(), List.of(), List.of());
    }

    /** Whether the two trees agree. */
    public boolean matches() {
        return missing.isEmpty() && extra.isEmpty() && changed.isEmpty();
    }

    /** Whether anything differs at all. */
    public boolean differs() {
        return !matches();
    }

    /** A one-line summary sized for a step log entry. */
    public String describe() {
        if (matches()) return "tree matches";
        return "tree differs: " + missing.size() + " missing, " + extra.size() + " extra, " + changed.size()
                + " changed";
    }
}
