package dev.vfyjxf.cloudlib.api.ui.exclusion;

import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.inworld.space.OccupancyBitmap;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Opt-in configuration describing what screen regions a consumer wants sensed via the stencil
 * occupancy pipeline.
 */
public final class ScreenExclusionQuery {

    public static final int defaultCellSize = OccupancyBitmap.defaultCellSize;
    public static final int defaultMinComponentCells = 2;
    public static final int defaultMaxRects = 32;
    public static final int defaultReleaseHysteresisFrames = 4;

    private static final Predicate<Screen> anyScreen = screen -> true;
    private static final ScreenExclusionQuery defaultInstance = builder().build();
    private static final ScreenExclusionQuery containersOnlyInstance = builder()
            .screenFilter(AbstractContainerScreen.class::isInstance)
            .build();

    private final Predicate<Screen> screenFilter;
    private final @Nullable Function<Rect, @Nullable Rect> regionOfInterest;
    private final int cellSize;
    private final CaptureCadence cadence;
    private final boolean includeKnownBounds;
    private final boolean includeTooltips;
    private final boolean subtractSelfBounds;
    private final int minComponentCells;
    private final int maxRects;
    private final int releaseHysteresisFrames;

    private ScreenExclusionQuery(Builder builder) {
        this.screenFilter = builder.screenFilter;
        this.regionOfInterest = builder.regionOfInterest;
        this.cellSize = builder.cellSize;
        this.cadence = builder.cadence;
        this.includeKnownBounds = builder.includeKnownBounds;
        this.includeTooltips = builder.includeTooltips;
        this.subtractSelfBounds = builder.subtractSelfBounds;
        this.minComponentCells = builder.minComponentCells;
        this.maxRects = builder.maxRects;
        this.releaseHysteresisFrames = builder.releaseHysteresisFrames;
    }

    public static ScreenExclusionQuery defaults() {
        return defaultInstance;
    }

    public static ScreenExclusionQuery containersOnly() {
        return containersOnlyInstance;
    }

    public static Builder builder() {
        return new Builder();
    }

    public boolean matches(@Nullable Screen screen) {
        return screen != null && screenFilter.test(screen);
    }

    public Predicate<Screen> screenFilter() {
        return screenFilter;
    }

    public @Nullable Function<Rect, @Nullable Rect> regionOfInterest() {
        return regionOfInterest;
    }

    public @Nullable Rect resolveRegionOfInterest(int screenWidth, int screenHeight) {
        if (regionOfInterest == null || screenWidth <= 0 || screenHeight <= 0) {
            return null;
        }
        Rect viewport = new Rect(0, 0, screenWidth, screenHeight);
        Rect roi = regionOfInterest.apply(viewport);
        if (roi == null) {
            return null;
        }
        Rect clipped = viewport.intersection(roi);
        return clipped.width() > 0 && clipped.height() > 0 ? clipped : null;
    }

    public int cellSize() {
        return cellSize;
    }

    public CaptureCadence cadence() {
        return cadence;
    }

    public boolean includeKnownBounds() {
        return includeKnownBounds;
    }

    public boolean includeTooltips() {
        return includeTooltips;
    }

    public boolean subtractSelfBounds() {
        return subtractSelfBounds;
    }

    public int minComponentCells() {
        return minComponentCells;
    }

    public int maxRects() {
        return maxRects;
    }

    public int releaseHysteresisFrames() {
        return releaseHysteresisFrames;
    }

    public Builder toBuilder() {
        return new Builder()
                .screenFilter(screenFilter)
                .regionOfInterest(regionOfInterest)
                .cellSize(cellSize)
                .cadence(cadence)
                .includeKnownBounds(includeKnownBounds)
                .includeTooltips(includeTooltips)
                .subtractSelfBounds(subtractSelfBounds)
                .minComponentCells(minComponentCells)
                .maxRects(maxRects)
                .releaseHysteresisFrames(releaseHysteresisFrames);
    }

    public static final class Builder {

        private Predicate<Screen> screenFilter = anyScreen;
        private @Nullable Function<Rect, @Nullable Rect> regionOfInterest;
        private int cellSize = defaultCellSize;
        private CaptureCadence cadence = CaptureCadence.reactive;
        private boolean includeKnownBounds = true;
        private boolean includeTooltips;
        private boolean subtractSelfBounds = true;
        private int minComponentCells = defaultMinComponentCells;
        private int maxRects = defaultMaxRects;
        private int releaseHysteresisFrames = defaultReleaseHysteresisFrames;

        private Builder() {}

        public Builder screenFilter(Predicate<Screen> screenFilter) {
            this.screenFilter = Objects.requireNonNull(screenFilter, "screenFilter");
            return this;
        }

        public Builder regionOfInterest(@Nullable Function<Rect, @Nullable Rect> regionOfInterest) {
            this.regionOfInterest = regionOfInterest;
            return this;
        }

        public Builder regionOfInterest(@Nullable Rect fixedRoi) {
            this.regionOfInterest = fixedRoi == null ? null : viewport -> fixedRoi;
            return this;
        }

        public Builder cellSize(int cellSize) {
            if (cellSize < 2 || cellSize > 64) {
                throw new IllegalArgumentException("cellSize must be in [2, 64]: " + cellSize);
            }
            this.cellSize = cellSize;
            return this;
        }

        public Builder cadence(CaptureCadence cadence) {
            this.cadence = Objects.requireNonNull(cadence, "cadence");
            return this;
        }

        public Builder includeKnownBounds(boolean includeKnownBounds) {
            this.includeKnownBounds = includeKnownBounds;
            return this;
        }

        public Builder includeTooltips(boolean includeTooltips) {
            this.includeTooltips = includeTooltips;
            return this;
        }

        public Builder subtractSelfBounds(boolean subtractSelfBounds) {
            this.subtractSelfBounds = subtractSelfBounds;
            return this;
        }

        public Builder minComponentCells(int minComponentCells) {
            if (minComponentCells < 1) {
                throw new IllegalArgumentException("minComponentCells must be >= 1: " + minComponentCells);
            }
            this.minComponentCells = minComponentCells;
            return this;
        }

        public Builder maxRects(int maxRects) {
            if (maxRects < 1) {
                throw new IllegalArgumentException("maxRects must be >= 1: " + maxRects);
            }
            this.maxRects = maxRects;
            return this;
        }

        public Builder releaseHysteresisFrames(int releaseHysteresisFrames) {
            if (releaseHysteresisFrames < 0) {
                throw new IllegalArgumentException("releaseHysteresisFrames must be >= 0: " + releaseHysteresisFrames);
            }
            this.releaseHysteresisFrames = releaseHysteresisFrames;
            return this;
        }

        public ScreenExclusionQuery build() {
            return new ScreenExclusionQuery(this);
        }
    }
}
