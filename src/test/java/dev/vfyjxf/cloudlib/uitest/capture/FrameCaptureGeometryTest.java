package dev.vfyjxf.cloudlib.uitest.capture;

import dev.vfyjxf.cloudlib.api.math.Rect;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The frame geometry a capture works in: GUI-scaled widget bounds mapped onto framebuffer pixels,
 * and the coarse flat-colour check that flags a readback from the wrong framebuffer. Both are pure
 * so they can be pinned without a client.
 */
class FrameCaptureGeometryTest {

    @Test
    void cropRectScalesGuiBoundsIntoTheFramebuffer() {
        Rect rect = FrameCapture.cropRect(1920, 1080, 960, 540, new Rect(100, 50, 40, 20), 0f);
        assertEquals(new Rect(200, 100, 80, 40), rect);
    }

    @Test
    void cropRectIsTheIdentityWhenTheScalesAgree() {
        Rect rect = FrameCapture.cropRect(640, 480, 640, 480, new Rect(10, 20, 30, 40), 0f);
        assertEquals(new Rect(10, 20, 30, 40), rect);
    }

    @Test
    void cropRectAppliesPaddingAndClampsAtTheFrameEdge() {
        Rect padded = FrameCapture.cropRect(100, 100, 100, 100, new Rect(0, 0, 10, 10), 2f);
        assertEquals(new Rect(0, 0, 12, 12), padded);

        Rect clamped = FrameCapture.cropRect(100, 100, 100, 100, new Rect(95, 95, 10, 10), 2f);
        assertEquals(new Rect(93, 93, 7, 7), clamped);
    }

    @Test
    void cropRectIsNullWhenTheBoundsMissTheFrame() {
        assertNull(FrameCapture.cropRect(100, 100, 100, 100, new Rect(-500, 20, 10, 10), 0f));
        assertNull(FrameCapture.cropRect(100, 100, 100, 100, new Rect(500, 20, 10, 10), 0f));
        assertNull(FrameCapture.cropRect(100, 100, 100, 100, new Rect(20, -500, 10, 10), 0f));
        assertNull(FrameCapture.cropRect(100, 100, 100, 100, new Rect(20, 500, 10, 10), 0f));
    }

    @Test
    void cropRectIsNullForADegenerateRectangle() {
        assertNull(FrameCapture.cropRect(100, 100, 100, 100, new Rect(10, 10, 0, 0), 0f));
        assertNull(FrameCapture.cropRect(100, 100, 100, 100, new Rect(10, 10, 0, 5), 0f));
    }

    @Test
    void cropRectSurvivesAZeroSizedGuiArea() {
        assertNull(FrameCapture.cropRect(100, 100, 0, 0, new Rect(0, 0, 0, 0), 0f));
    }

    @Test
    void uniformSamplingAcceptsAFlatFrame() {
        int[] pixels = new int[16 * 16];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = 0xFF102030;
        }
        assertTrue(FrameCapture.isUniform(pixels, 16, 16));
    }

    @Test
    void uniformSamplingRejectsOneDifferingPixel() {
        int[] pixels = new int[16 * 16];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = 0xFF102030;
        }
        pixels[5 * 16 + 7] = 0xFF102031;
        assertFalse(FrameCapture.isUniform(pixels, 16, 16));
    }

    @Test
    void uniformSamplingIgnoresTinyFramesAndShortArrays() {
        int[] pixels = new int[4];
        assertFalse(FrameCapture.isUniform(pixels, 1, 1));
        assertFalse(FrameCapture.isUniform(new int[3], 16, 16));
    }
}
