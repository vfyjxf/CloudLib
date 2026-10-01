package dev.vfyjxf.cloudlib.uitest.input;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The GUI/physical pointer conversion the {@code MouseHandler} mixin and the real-input driver
 * both depend on. These are the two directions of vanilla's own scaling, so a mistake here shows
 * up as a synthetic click landing at the wrong place.
 */
class CursorStateConversionTest {

    @AfterEach
    void clearTheSeam() {
        CursorState.clearSource(installed);
        CursorState.clearSource(other);
    }

    private final CursorState.Source installed = source(10f, 20f);

    private final CursorState.Source other = source(30f, 40f);

    @Test
    void guiToPhysicalScalesByTheWindowSize() {
        assertEquals(300.0, CursorState.guiToPhysical(100.0, 1920, 640), 1.0e-9);
        assertEquals(200.0, CursorState.guiToPhysical(400.0, 800, 1600), 1.0e-9);
        assertEquals(0.0, CursorState.guiToPhysical(0.0, 1920, 640), 1.0e-9);
    }

    @Test
    void physicalToGuiIsTheExactInverse() {
        assertEquals(100.0, CursorState.physicalToGui(300.0, 1920, 640), 1.0e-9);
        assertEquals(400.0, CursorState.physicalToGui(200.0, 800, 1600), 1.0e-9);
    }

    @Test
    void theTwoDirectionsRoundTripAtEveryScale() {
        int[][] scales = {{1920, 640}, {1280, 854}, {2560, 1280}, {1920, 1920}, {800, 1600}};
        for (int[] scale : scales) {
            for (double gui = 0.0; gui <= scale[1]; gui += 7.5) {
                double physical = CursorState.guiToPhysical(gui, scale[0], scale[1]);
                assertEquals(
                    gui,
                    CursorState.physicalToGui(physical, scale[0], scale[1]),
                    1.0e-9,
                    "round trip at " + scale[0] + "x" + scale[1]
                );
            }
        }
    }

    @Test
    void degenerateExtentsNeverDivideByZero() {
        assertEquals(0.0, CursorState.guiToPhysical(10.0, 0, 0), 1.0e-9);
        assertEquals(10.0, CursorState.physicalToGui(10.0, 0, 0), 1.0e-9);
        assertEquals(0.0, CursorState.guiToPhysical(10.0, 0, 5), 1.0e-9);
    }

    @Test
    void anEmptySeamReportsNoCursorAtAll() {
        CursorState.clearSource(installed);
        assertFalse(CursorState.isInstalled());
        assertEquals(0f, CursorState.cursorX());
        assertEquals(0f, CursorState.cursorY());
    }

    @Test
    void anotherOwnerCannotClearTheInstalledSource() {
        CursorState.setSource(installed);
        CursorState.clearSource(other);
        assertTrue(CursorState.isInstalled());
        assertEquals(10f, CursorState.cursorX());
        assertEquals(20f, CursorState.cursorY());

        CursorState.clearSource(installed);
        assertFalse(CursorState.isInstalled());
    }

    private static CursorState.Source source(float x, float y) {
        return new CursorState.Source() {
            @Override
            public float cursorX() {
                return x;
            }

            @Override
            public float cursorY() {
                return y;
            }
        };
    }
}
