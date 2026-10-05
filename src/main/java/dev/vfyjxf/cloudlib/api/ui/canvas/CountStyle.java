package dev.vfyjxf.cloudlib.api.ui.canvas;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * A resolved count badge: the look a slot cell picked and the three inks a
 * theme declared for it. The cell resolves it from its style context and
 * hands it to {@link SceneCanvas#renderItemDecorations}; the canvas itself
 * never sees a style context.
 * <p>
 * Every colour is optional. A missing token falls back to the vanilla
 * white count ({@link #defaultInk}), the stock shadow ({@link #defaultShadow})
 * and a neutral near-opaque deep plate ({@link #defaultPlate}); the derived
 * alphas ({@link #plateAt}, {@link #recompose}) are computed from the plate,
 * never declared as their own tokens.
 */
public record CountStyle(CountLook look, int ink, int plate, int shadow) {

    /** The undeclared {@code --count-ink} — vanilla's bright white count. */
    public static final int defaultInk = 0xFFFFFFFF;

    /** The undeclared {@code --count-plate} — a neutral deep surface at 75% alpha. */
    public static final int defaultPlate = 0xC010131A;

    /** The undeclared {@code --count-shadow} — vanilla's dark outline. */
    public static final int defaultShadow = 0xFF3C3C3C;

    /** The plate alpha the {@code +n} chip re-composes to. */
    public static final float chipAlpha = 0.60f;

    /** The plate alpha the d3 tab and the d5/d6 banners re-compose to. */
    public static final float bannerAlpha = 0.92f;

    public CountStyle {
        Objects.requireNonNull(look, "look");
    }

    /** A badge with the look plus themed inks, each falling back to its vanilla default when null. */
    public static CountStyle of(
        CountLook look,
        @Nullable Integer ink,
        @Nullable Integer plate,
        @Nullable Integer shadow
    ) {
        return new CountStyle(
            look,
            ink != null ? ink : defaultInk,
            plate != null ? plate : defaultPlate,
            shadow != null ? shadow : defaultShadow
        );
    }

    /** The declared plate with its alpha channel replaced by {@code alphaFraction}. */
    public int plateAt(float alphaFraction) {
        return recompose(plate, alphaFraction);
    }

    /**
     * Replaces a colour's alpha channel with {@code alphaFraction}, keeping
     * its RGB — the one derivation the badge looks share. The fraction is
     * clamped to {@code [0, 1]}.
     */
    public static int recompose(int color, float alphaFraction) {
        int alpha = Math.round(Math.clamp(alphaFraction, 0f, 1f) * 255f);
        return (color & 0x00FFFFFF) | (alpha << 24);
    }
}
