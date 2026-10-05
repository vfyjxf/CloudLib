package dev.vfyjxf.cloudlib.api.ui.canvas;

/**
 * The item-count label ladder a slot badge draws: raw digits below a
 * thousand, then one decimal into {@code k} and {@code M} with a trailing
 * zero dropped ({@code 2k}, not {@code 2.0k}). Formatting is integer-safe —
 * no {@code String.format}, no locale — so the label is byte-identical on
 * every JVM.
 * <p>
 * The class also carries the two pure scale rules the badge geometry reads:
 * the nominal drop to {@code 0.5} once a label reaches four glyphs, and the
 * fit clamp that shrinks a label further when even that would overrun the
 * box it must stay inside.
 */
public final class ItemCountFormat {

    /** The nominal glyph height at scale 1.0 — the vanilla font's cap height. */
    public static final int baseGlyphHeight = 8;

    /** The scale a label at or under three glyphs draws at. */
    public static final float fullScale = 0.75f;

    /** The scale a label of four or more glyphs draws at. */
    public static final float smallScale = 0.5f;

    private ItemCountFormat() {}

    /**
     * The badge label for a stack count: {@code count < 1000} raw digits,
     * {@code 1000 ≤ count < 1e6} as {@code X.Yk}, {@code ≥ 1e6} as
     * {@code X.YM}. A trailing {@code .0} is dropped, and a value that rounds
     * up across the boundary ({@code 999_999} → {@code 1M}) crosses with it.
     * A negative count reads {@code 0}.
     */
    public static String abbreviate(int count) {
        long value = Math.max(0, count);
        if (value < 1000L) {
            return Long.toString(value);
        }
        if (value < 1_000_000L) {
            long tenths = Math.round(value * 10.0 / 1000.0);
            if (tenths >= 10_000L) {
                // 999_950..999_999 round to 1000.0k — cross to the M rung
                return scaled(value, 1_000_000.0, "M");
            }
            return tenths(tenths, "k");
        }
        return scaled(value, 1_000_000.0, "M");
    }

    private static String scaled(long value, double unit, String suffix) {
        return tenths(Math.round(value * 10.0 / unit), suffix);
    }

    private static String tenths(long tenths, String suffix) {
        long whole = tenths / 10L;
        long fraction = tenths % 10L;
        return fraction == 0L ? whole + suffix : whole + "." + fraction + suffix;
    }

    /** The scale a label draws at before any fit clamp: {@code 0.5} at four or more glyphs. */
    public static float nominalScale(String label) {
        return label.length() >= 4 ? smallScale : fullScale;
    }

    /** How many glyphs — {@code String} length, the ladder's unit. */
    public static int glyphs(String label) {
        return label.length();
    }

    /**
     * The scale that keeps {@code textWidth} inside {@code available} px,
     * never above {@code nominal}. A degenerate width or box returns the
     * nominal scale unchanged.
     */
    public static float fitScale(int textWidth, float nominal, int available) {
        if (textWidth <= 0 || available <= 0) {
            return nominal;
        }
        return Math.min(nominal, available / (float) textWidth);
    }

    /** The rendered glyph height for a scale, at least one px. */
    public static int glyphHeight(float scale) {
        return Math.max(1, Math.round(baseGlyphHeight * scale));
    }
}
