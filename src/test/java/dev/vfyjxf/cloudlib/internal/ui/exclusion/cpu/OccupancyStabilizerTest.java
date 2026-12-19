package dev.vfyjxf.cloudlib.internal.ui.exclusion.cpu;

import dev.vfyjxf.cloudlib.api.ui.inworld.space.OccupancyBitmap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OccupancyStabilizerTest {

    @Test
    void fastAttackSlowReleasePreventsSingleFrameFlicker() {
        OccupancyStabilizer stabilizer = new OccupancyStabilizer();

        OccupancyBitmap occupied = new OccupancyBitmap(32, 32, 8);
        occupied.setCell(1, 1, true);
        OccupancyBitmap empty = new OccupancyBitmap(32, 32, 8);

        // Frame 1: immediate attack
        var f1 = stabilizer.observe(occupied, 32, 32, 2);
        assertTrue(f1.changed());
        assertFalse(f1.hasPendingRelease());
        assertTrue(f1.stabilizedBitmap().isCellOccupied(1, 1));
        long v1 = f1.version();

        // Frame 2: raw drops, hysteresis holds (remaining 1), version unchanged, release pending
        var f2 = stabilizer.observe(empty, 32, 32, 2);
        assertFalse(f2.changed());
        assertTrue(f2.hasPendingRelease());
        assertEquals(v1, f2.version());
        assertTrue(f2.stabilizedBitmap().isCellOccupied(1, 1));

        // Frame 3: raw drops again, hysteresis holds (remaining 0), version unchanged, still pending final release
        var f3 = stabilizer.observe(empty, 32, 32, 2);
        assertFalse(f3.changed());
        assertTrue(f3.hasPendingRelease());
        assertEquals(v1, f3.version());
        assertTrue(f3.stabilizedBitmap().isCellOccupied(1, 1));

        // Frame 4: hysteresis exhausted -> cell releases, version bumps, no pending release
        var f4 = stabilizer.observe(empty, 32, 32, 2);
        assertTrue(f4.changed());
        assertFalse(f4.hasPendingRelease());
        assertEquals(v1 + 1, f4.version());
        assertFalse(f4.stabilizedBitmap().isCellOccupied(1, 1));
    }

    @Test
    void resetClearsHeldOccupancyImmediately() {
        OccupancyStabilizer stabilizer = new OccupancyStabilizer();

        OccupancyBitmap occupied = new OccupancyBitmap(32, 32, 8);
        occupied.setCell(2, 2, true);
        stabilizer.observe(occupied, 32, 32, 10);

        stabilizer.reset();
        OccupancyBitmap empty = new OccupancyBitmap(32, 32, 8);
        var afterReset = stabilizer.observe(empty, 32, 32, 10);

        assertTrue(afterReset.changed());
        assertFalse(afterReset.stabilizedBitmap().isCellOccupied(2, 2));
    }
}
