package dev.vfyjxf.cloudlib.internal.ui.exclusion.cpu;

import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.base.UiDensityPolicy;
import dev.vfyjxf.cloudlib.api.ui.base.UiViewportScale;
import dev.vfyjxf.cloudlib.api.ui.exclusion.CaptureCadence;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenExclusionLease;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenExclusionQuery;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenOccupancySnapshot;
import dev.vfyjxf.cloudlib.api.ui.inworld.space.OccupancyBitmap;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScreenExclusionLeaseRegistryTest {

    private static final class DummyScreen extends Screen {
        DummyScreen() {
            super(Component.empty());
        }
    }

    private static final class OtherScreen extends Screen {
        OtherScreen() {
            super(Component.empty());
        }
    }

    @Test
    void activatesOnlyWhenMatchingLeaseIsOpenAndDeactivatesOnClose() {
        AtomicInteger invalidations = new AtomicInteger();
        AtomicReference<Screen> currentScreen = new AtomicReference<>();
        AtomicReference<ScreenOccupancySnapshot> currentSnapshot = new AtomicReference<>();
        ScreenExclusionLeaseRegistry registry = new ScreenExclusionLeaseRegistry(
            invalidations::incrementAndGet,
            currentScreen::get,
            currentSnapshot::get
        );

        DummyScreen dummy = new DummyScreen();
        OtherScreen other = new OtherScreen();
        currentScreen.set(dummy);

        assertFalse(registry.hasActiveLeaseFor(dummy));
        assertFalse(registry.resolveFor(dummy).active());

        ScreenExclusionQuery query = ScreenExclusionQuery.builder()
                .screenFilter(DummyScreen.class::isInstance)
                .cellSize(4)
                .cadence(CaptureCadence.everyFrame)
                .includeTooltips(true)
                .build();

        try (ScreenExclusionLease lease = registry.acquire(query, ignored -> {})) {
            assertTrue(lease.isActive());
            assertTrue(registry.hasActiveLeaseFor(dummy));
            assertFalse(registry.hasActiveLeaseFor(other));

            var cfg = registry.resolveFor(dummy);
            assertTrue(cfg.active());
            assertEquals(4, cfg.cellSize());
            assertEquals(CaptureCadence.everyFrame, cfg.cadence());
            assertTrue(cfg.includeTooltips());
            assertEquals(1, invalidations.get());
        }

        assertFalse(registry.hasActiveLeaseFor(dummy));
        assertFalse(registry.resolveFor(dummy).active());
        assertEquals(0, registry.activeCount());
    }

    @Test
    void dispatchesRoiCroppedSnapshotsAndSupportsSelfSubtractionAndScaleConversion() {
        AtomicReference<Screen> currentScreen = new AtomicReference<>();
        AtomicReference<ScreenOccupancySnapshot> currentSnapshot = new AtomicReference<>();
        ScreenExclusionLeaseRegistry registry = new ScreenExclusionLeaseRegistry(
            () -> {},
            currentScreen::get,
            currentSnapshot::get
        );

        DummyScreen dummy = new DummyScreen();
        currentScreen.set(dummy);

        List<ScreenOccupancySnapshot> received = new ArrayList<>();
        ScreenExclusionQuery leftStripOnly = ScreenExclusionQuery.builder()
                .regionOfInterest(new Rect(0, 0, 100, 200))
                .build();

        try (ScreenExclusionLease lease = registry.acquire(leftStripOnly, received::add)) {
            OccupancyBitmap bitmap = new OccupancyBitmap(400, 200, 8);
            Rect leftObstacle = new Rect(20, 40, 60, 80);
            Rect rightObstacle = new Rect(260, 40, 80, 80);
            bitmap.mark(leftObstacle);
            bitmap.mark(rightObstacle);

            ScreenOccupancySnapshot full = new ScreenOccupancySnapshot(
                5L,
                ScreenOccupancySnapshot.Source.stencilGpu,
                400,
                200,
                8,
                0,
                bitmap,
                List.of(leftObstacle, rightObstacle),
                null
            );
            currentSnapshot.set(full);
            registry.notifyUpdate(dummy, full);

            assertEquals(1, received.size());
            assertEquals(List.of(leftObstacle), received.get(0).rects());
            assertEquals(List.of(leftObstacle), lease.latest().orElseThrow().rects());

            // Verify self-subtraction carves out overlapping region cleanly
            List<Rect> afterSubtract = full.without(new Rect(20, 40, 60, 40));
            assertEquals(2, afterSubtract.size());
            assertEquals(new Rect(20, 80, 60, 40), afterSubtract.get(0));
            assertEquals(rightObstacle, afterSubtract.get(1));

            // Verify UiViewportScale conversion into logical uiDp space
            UiViewportScale halfRenderScale = UiViewportScale
                    .resolve(UiDensityPolicy.fixed(2.0f), 1600, 800, 4.0);
            List<Rect> scaled = received.get(0).rectsInScale(halfRenderScale);
            assertEquals(List.of(new Rect(40, 80, 120, 160)), scaled);
        }
    }
}
