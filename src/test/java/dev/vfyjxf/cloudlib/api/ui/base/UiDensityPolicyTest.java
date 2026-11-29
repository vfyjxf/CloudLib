package dev.vfyjxf.cloudlib.api.ui.base;

import net.minecraft.client.renderer.Rect2i;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UiDensityPolicyTest {

    @Test
    void adaptiveProducesConsistentCrispIntegerDensitiesAcrossMcGuiScales() {
        // 1080p: stays at 2x (960x540) whether MC guiScale is 1, 2, 3, or 4
        for (int mcScale : new int[]{1, 2, 3, 4}) {
            UiViewportScale scale = UiViewportScale.resolve(UiDensityPolicy.adaptive(), 1920, 1080, mcScale);
            assertEquals(2.0f, scale.effectiveDensity(), 1.0e-5f);
            assertEquals(960, scale.logicalWidth());
            assertEquals(540, scale.logicalHeight());
            assertEquals(2.0f / mcScale, scale.renderScale(), 1.0e-5f);
        }

        // 1440p: 2x -> 1280x720
        UiViewportScale qhd = UiViewportScale.resolve(UiDensityPolicy.adaptive(), 2560, 1440, 4);
        assertEquals(2.0f, qhd.effectiveDensity(), 1.0e-5f);
        assertEquals(1280, qhd.logicalWidth());
        assertEquals(720, qhd.logicalHeight());
        assertEquals(0.5f, qhd.renderScale(), 1.0e-5f);

        // 4K: 3x -> 1280x720
        UiViewportScale uhd = UiViewportScale.resolve(UiDensityPolicy.adaptive(), 3840, 2160, 4);
        assertEquals(3.0f, uhd.effectiveDensity(), 1.0e-5f);
        assertEquals(1280, uhd.logicalWidth());
        assertEquals(720, uhd.logicalHeight());
        assertEquals(0.75f, uhd.renderScale(), 1.0e-5f);

        // 720p: 1x -> 1280x720
        UiViewportScale hd = UiViewportScale.resolve(UiDensityPolicy.adaptive(), 1280, 720, 3);
        assertEquals(1.0f, hd.effectiveDensity(), 1.0e-5f);
        assertEquals(1280, hd.logicalWidth());
        assertEquals(720, hd.logicalHeight());
    }

    @Test
    void followVanillaAlwaysYieldsIdentityScale() {
        UiViewportScale scale = UiViewportScale.resolve(UiDensityPolicy.followVanilla(), 1920, 1080, 3);
        assertTrue(scale.isIdentity());
        assertEquals(1.0f, scale.renderScale(), 1.0e-5f);
        assertEquals(3.0f, scale.effectiveDensity(), 1.0e-5f);
        assertEquals(640, scale.logicalWidth());
        assertEquals(360, scale.logicalHeight());
    }

    @Test
    void fixedPolicyClampsToMinimumLogicalViewport() {
        // 1920x1080 at fixed 6.0 would be 320x180 (< 480x270 floor), so it clamps to 4.0 (480x270)
        UiViewportScale clamped = UiViewportScale.resolve(UiDensityPolicy.fixed(6.0f), 1920, 1080, 4);
        assertEquals(4.0f, clamped.effectiveDensity(), 1.0e-5f);
        assertEquals(480, clamped.logicalWidth());
        assertEquals(270, clamped.logicalHeight());
    }

    @Test
    void coordinateConversionsRoundTripAndMapRects() {
        UiViewportScale scale = UiViewportScale.resolve(UiDensityPolicy.adaptive(), 1920, 1080, 4);
        assertFalse(scale.isIdentity());
        assertEquals(0.5f, scale.renderScale(), 1.0e-5f);
        assertEquals(480.0, scale.toLogicalX(240.0), 1.0e-6);
        assertEquals(270.0, scale.toLogicalY(135.0), 1.0e-6);
        assertEquals(240.0, scale.toMcGuiX(480.0), 1.0e-6);
        assertEquals(135.0, scale.toMcGuiY(270.0), 1.0e-6);

        Rect2i mcRect = scale.toMcGuiRect(new Rect2i(20, 40, 200, 100));
        assertEquals(10, mcRect.getX());
        assertEquals(20, mcRect.getY());
        assertEquals(100, mcRect.getWidth());
        assertEquals(50, mcRect.getHeight());
    }

    @Test
    void scaleScopeSupportsNestingAndCleansUp() {
        assertNull(UiScaleScope.current());
        UiViewportScale outer = UiViewportScale.resolve(UiDensityPolicy.adaptive(), 1920, 1080, 4);
        UiViewportScale inner = UiViewportScale.resolve(UiDensityPolicy.fixed(1.5f), 1920, 1080, 4);
        try (var t1 = UiScaleScope.push(outer)) {
            assertEquals(outer, UiScaleScope.current());
            assertEquals(2.0f, UiScaleScope.currentEffectiveDensity(4.0f), 1.0e-5f);
            try (var t2 = UiScaleScope.push(inner)) {
                assertEquals(inner, UiScaleScope.current());
                assertEquals(1.5f, UiScaleScope.currentEffectiveDensity(4.0f), 1.0e-5f);
            }
            assertEquals(outer, UiScaleScope.current());
        }
        assertNull(UiScaleScope.current());
        assertEquals(4.0f, UiScaleScope.currentEffectiveDensity(4.0f), 1.0e-5f);
    }
}
