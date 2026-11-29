package dev.vfyjxf.cloudlib.api.ui.base;

/**
 * Policy that determines the effective physical pixel density (framebuffer pixels per UI logical pixel)
 * for a CloudLib UI host, independent of Minecraft's global {@code guiScale}.
 * <p>
 * Implementations are pure, Minecraft-independent value types so they can be evaluated in headless tests
 * and carried cleanly across Minecraft versions (1.21.1 {@code PoseStack} and 26.x {@code Matrix3x2fStack}).
 */
public sealed interface UiDensityPolicy {

    int defaultMinLogicalWidth = 480;
    int defaultMinLogicalHeight = 270;
    float defaultMinDensity = 1.0f;
    float defaultMaxDensity = 6.0f;

    /**
     * Resolves the effective physical density (framebuffer pixels per logical UI pixel)
     * for the given framebuffer dimensions and Minecraft's current GUI scale.
     *
     * @param framebufferWidth  physical framebuffer width in pixels
     * @param framebufferHeight physical framebuffer height in pixels
     * @param mcGuiScale        Minecraft's active {@code Window#getGuiScale()}
     * @return effective density, always {@code >= 1.0f}
     */
    float resolveDensity(int framebufferWidth, int framebufferHeight, double mcGuiScale);

    /**
     * Whether this policy follows Minecraft's vanilla GUI scale verbatim (renderScale = 1.0).
     */
    default boolean followsVanilla() {
        return false;
    }

    /**
     * Follows Minecraft's vanilla {@code guiScale} with zero scaling override.
     * Use this for overlays that must align pixel-for-pixel with vanilla container slots.
     */
    static UiDensityPolicy followVanilla() {
        return FollowVanilla.instance;
    }

    /**
     * Picks a crisp integer physical density from framebuffer resolution (1x at <=720p, 2x at 1080p/1440p,
     * 3x at 4K) so UI stays spacious and legible regardless of Minecraft's {@code guiScale}.
     */
    static UiDensityPolicy adaptive() {
        return Adaptive.defaultInstance;
    }

    /**
     * Adaptive density multiplied by a user zoom factor (e.g. {@code 0.75f .. 2.0f}).
     */
    static UiDensityPolicy adaptive(float userScale) {
        return new Adaptive(
            userScale,
            defaultMinDensity,
            defaultMaxDensity,
            defaultMinLogicalWidth,
            defaultMinLogicalHeight
        );
    }

    /**
     * Adaptive density with explicit clamp bounds and minimum logical viewport floor.
     */
    static UiDensityPolicy adaptive(
        float userScale,
        float minDensity,
        float maxDensity,
        int minLogicalWidth,
        int minLogicalHeight
    ) {
        return new Adaptive(userScale, minDensity, maxDensity, minLogicalWidth, minLogicalHeight);
    }

    /**
     * Locks UI rendering to a fixed physical density (framebuffer pixels per logical UI pixel),
     * clamped so the logical viewport never collapses below the minimum usable size.
     */
    static UiDensityPolicy fixed(float targetDensity) {
        return new Fixed(targetDensity, defaultMinLogicalWidth, defaultMinLogicalHeight);
    }

    /**
     * Fixed physical density with custom minimum logical viewport floor.
     */
    static UiDensityPolicy fixed(float targetDensity, int minLogicalWidth, int minLogicalHeight) {
        return new Fixed(targetDensity, minLogicalWidth, minLogicalHeight);
    }

    final class FollowVanilla implements UiDensityPolicy {
        private static final FollowVanilla instance = new FollowVanilla();

        private FollowVanilla() {}

        @Override
        public float resolveDensity(int framebufferWidth, int framebufferHeight, double mcGuiScale) {
            return (float) Math.max(1.0, mcGuiScale);
        }

        @Override
        public boolean followsVanilla() {
            return true;
        }

        @Override
        public String toString() {
            return "UiDensityPolicy.FollowVanilla";
        }
    }

    record Adaptive(
        float userScale,
        float minDensity,
        float maxDensity,
        int minLogicalWidth,
        int minLogicalHeight
    ) implements UiDensityPolicy {

        private static final Adaptive defaultInstance = new Adaptive(
            1.0f,
            defaultMinDensity,
            defaultMaxDensity,
            defaultMinLogicalWidth,
            defaultMinLogicalHeight
        );

        public Adaptive {
            userScale = sanitizePositive(userScale, 1.0f);
            minDensity = Math.max(1.0f, sanitizePositive(minDensity, defaultMinDensity));
            maxDensity = Math.max(minDensity, sanitizePositive(maxDensity, defaultMaxDensity));
            minLogicalWidth = Math.max(1, minLogicalWidth);
            minLogicalHeight = Math.max(1, minLogicalHeight);
        }

        @Override
        public float resolveDensity(int framebufferWidth, int framebufferHeight, double mcGuiScale) {
            if (framebufferWidth <= 0 || framebufferHeight <= 0) {
                return (float) Math.max(1.0, mcGuiScale);
            }
            float baseDensity = baseDensityForFramebuffer(framebufferWidth, framebufferHeight);
            float desired = baseDensity * userScale;
            return clampToViewportFloor(desired, minDensity, maxDensity, framebufferWidth, framebufferHeight, minLogicalWidth, minLogicalHeight);
        }

        /**
         * Crisp integer base density tiers tuned for standard desktop resolutions:
         * <ul>
         *   <li>{@code < 900px} (480p / 720p): 1x</li>
         *   <li>{@code 900..1599px} (900p / 1080p / 1440p): 2x</li>
         *   <li>{@code 1600..2399px} (4K 2160p): 3x</li>
         *   <li>{@code >= 2400px} (5K+): {@code round(height / 720f)}</li>
         * </ul>
         */
        static float baseDensityForFramebuffer(int framebufferWidth, int framebufferHeight) {
            if (framebufferHeight < 900) {
                return 1.0f;
            }
            if (framebufferHeight < 1550 && framebufferWidth < 2800) {
                return 2.0f;
            }
            if (framebufferHeight < 2400) {
                return 3.0f;
            }
            return Math.max(3.0f, Math.round(framebufferHeight / 720.0f));
        }
    }

    record Fixed(
        float targetDensity,
        int minLogicalWidth,
        int minLogicalHeight
    ) implements UiDensityPolicy {

        public Fixed {
            targetDensity = Math.max(1.0f, sanitizePositive(targetDensity, 2.0f));
            minLogicalWidth = Math.max(1, minLogicalWidth);
            minLogicalHeight = Math.max(1, minLogicalHeight);
        }

        @Override
        public float resolveDensity(int framebufferWidth, int framebufferHeight, double mcGuiScale) {
            if (framebufferWidth <= 0 || framebufferHeight <= 0) {
                return targetDensity;
            }
            return clampToViewportFloor(
                targetDensity,
                defaultMinDensity,
                defaultMaxDensity,
                framebufferWidth,
                framebufferHeight,
                minLogicalWidth,
                minLogicalHeight
            );
        }
    }

    private static float sanitizePositive(float value, float fallback) {
        if (!Float.isFinite(value) || value <= 0f) {
            return fallback;
        }
        return value;
    }

    private static float clampToViewportFloor(
        float desired,
        float minDensity,
        float maxDensity,
        int framebufferWidth,
        int framebufferHeight,
        int minLogicalWidth,
        int minLogicalHeight
    ) {
        float clamped = Math.max(minDensity, Math.min(maxDensity, desired));
        float maxByWidth = framebufferWidth / (float) minLogicalWidth;
        float maxByHeight = framebufferHeight / (float) minLogicalHeight;
        float viewportCap = Math.min(maxByWidth, maxByHeight);
        if (viewportCap >= minDensity) {
            clamped = Math.min(clamped, viewportCap);
        } else {
            clamped = minDensity;
        }
        // Snap within epsilon to clean integer when close to avoid sub-pixel shimmer on bitmap fonts.
        float nearestInt = Math.round(clamped);
        if (nearestInt >= minDensity && Math.abs(clamped - nearestInt) <= 0.04f) {
            return nearestInt;
        }
        return Math.max(1.0f, clamped);
    }
}
