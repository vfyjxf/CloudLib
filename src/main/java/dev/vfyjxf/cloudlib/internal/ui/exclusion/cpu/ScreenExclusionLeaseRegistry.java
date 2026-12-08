package dev.vfyjxf.cloudlib.internal.ui.exclusion.cpu;

import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.exclusion.CaptureCadence;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenExclusionLease;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenExclusionQuery;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenOccupancySnapshot;
import net.minecraft.client.gui.screens.Screen;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Pure-Java registry of active opt-in {@link ScreenExclusionLease} instances.
 * Aggregates query requirements (minimum cell size, highest-frequency cadence, tooltip inclusion,
 * known-bounds inclusion, hysteresis) across all leases matching a screen.
 */
public final class ScreenExclusionLeaseRegistry {

    public record EffectiveConfig(
        boolean active,
        int cellSize,
        CaptureCadence cadence,
        boolean includeKnownBounds,
        boolean includeTooltips,
        int minComponentCells,
        int maxRects,
        int releaseHysteresisFrames
    ) {
        public static final EffectiveConfig inactive = new EffectiveConfig(
            false,
            ScreenExclusionQuery.defaultCellSize,
            CaptureCadence.onDemand,
            false,
            false,
            ScreenExclusionQuery.defaultMinComponentCells,
            ScreenExclusionQuery.defaultMaxRects,
            ScreenExclusionQuery.defaultReleaseHysteresisFrames
        );
    }

    private final CopyOnWriteArrayList<LeaseEntry> entries = new CopyOnWriteArrayList<>();
    private final Runnable onInvalidate;
    private final Supplier<@Nullable Screen> currentScreenSupplier;
    private final Supplier<@Nullable ScreenOccupancySnapshot> currentSnapshotSupplier;

    public ScreenExclusionLeaseRegistry(
        Runnable onInvalidate,
        Supplier<@Nullable Screen> currentScreenSupplier,
        Supplier<@Nullable ScreenOccupancySnapshot> currentSnapshotSupplier
    ) {
        this.onInvalidate = Objects.requireNonNull(onInvalidate, "onInvalidate");
        this.currentScreenSupplier = Objects.requireNonNull(currentScreenSupplier, "currentScreenSupplier");
        this.currentSnapshotSupplier = Objects.requireNonNull(currentSnapshotSupplier, "currentSnapshotSupplier");
    }

    public ScreenExclusionLease acquire(ScreenExclusionQuery query, Consumer<ScreenOccupancySnapshot> onUpdate) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(onUpdate, "onUpdate");
        LeaseEntry entry = new LeaseEntry(query, onUpdate);
        entries.add(entry);
        onInvalidate.run();
        return entry;
    }

    public int activeCount() {
        return entries.size();
    }

    public boolean hasActiveLeaseFor(@Nullable Screen screen) {
        if (screen == null || entries.isEmpty()) {
            return false;
        }
        for (LeaseEntry entry : entries) {
            if (entry.isActive() && entry.query.matches(screen)) {
                return true;
            }
        }
        return false;
    }

    public EffectiveConfig resolveFor(@Nullable Screen screen) {
        if (screen == null || entries.isEmpty()) {
            return EffectiveConfig.inactive;
        }
        boolean any = false;
        int cellSize = Integer.MAX_VALUE;
        CaptureCadence cadence = CaptureCadence.onDemand;
        boolean includeKnown = false;
        boolean includeTooltips = false;
        int minComp = Integer.MAX_VALUE;
        int maxRects = 0;
        int hysteresis = Integer.MAX_VALUE;

        for (LeaseEntry entry : entries) {
            if (!entry.isActive()) {
                continue;
            }
            ScreenExclusionQuery q = entry.query;
            if (!q.matches(screen)) {
                continue;
            }
            any = true;
            cellSize = Math.min(cellSize, q.cellSize());
            cadence = strongerCadence(cadence, q.cadence());
            includeKnown |= q.includeKnownBounds();
            includeTooltips |= q.includeTooltips();
            minComp = Math.min(minComp, q.minComponentCells());
            maxRects = Math.max(maxRects, q.maxRects());
            hysteresis = Math.min(hysteresis, q.releaseHysteresisFrames());
        }

        if (!any) {
            return EffectiveConfig.inactive;
        }
        return new EffectiveConfig(
            true,
            Math.max(2, cellSize),
            cadence,
            includeKnown,
            includeTooltips,
            Math.max(1, minComp),
            Math.max(1, maxRects),
            Math.max(0, hysteresis)
        );
    }

    public void notifyUpdate(@Nullable Screen screen, ScreenOccupancySnapshot snapshot) {
        if (screen == null || entries.isEmpty()) {
            return;
        }
        for (LeaseEntry entry : entries) {
            if (!entry.isActive() || !entry.query.matches(screen)) {
                continue;
            }
            ScreenOccupancySnapshot scoped = scopeSnapshot(entry.query, snapshot);
            entry.onUpdate.accept(scoped);
        }
    }

    private static ScreenOccupancySnapshot scopeSnapshot(
        ScreenExclusionQuery query,
        ScreenOccupancySnapshot fullSnapshot
    ) {
        Rect roi = query.resolveRegionOfInterest(fullSnapshot.screenWidth(), fullSnapshot.screenHeight());
        return roi == null ? fullSnapshot : fullSnapshot.cropped(roi);
    }

    private static CaptureCadence strongerCadence(CaptureCadence a, CaptureCadence b) {
        if (a == CaptureCadence.everyFrame || b == CaptureCadence.everyFrame) {
            return CaptureCadence.everyFrame;
        }
        if (a == CaptureCadence.reactive || b == CaptureCadence.reactive) {
            return CaptureCadence.reactive;
        }
        return CaptureCadence.onDemand;
    }

    private final class LeaseEntry implements ScreenExclusionLease {

        private final ScreenExclusionQuery query;
        private final Consumer<ScreenOccupancySnapshot> onUpdate;
        private final AtomicBoolean active = new AtomicBoolean(true);

        private LeaseEntry(ScreenExclusionQuery query, Consumer<ScreenOccupancySnapshot> onUpdate) {
            this.query = query;
            this.onUpdate = onUpdate;
        }

        @Override
        public ScreenExclusionQuery query() {
            return query;
        }

        @Override
        public boolean isActive() {
            return active.get();
        }

        @Override
        public void invalidate() {
            if (active.get()) {
                onInvalidate.run();
            }
        }

        @Override
        public Optional<ScreenOccupancySnapshot> latest() {
            if (!active.get()) {
                return Optional.empty();
            }
            Screen screen = currentScreenSupplier.get();
            if (screen == null || !query.matches(screen)) {
                return Optional.empty();
            }
            ScreenOccupancySnapshot snapshot = currentSnapshotSupplier.get();
            if (snapshot == null) {
                return Optional.empty();
            }
            return Optional.of(scopeSnapshot(query, snapshot));
        }

        @Override
        public void close() {
            if (active.compareAndSet(true, false)) {
                entries.remove(this);
            }
        }
    }
}
