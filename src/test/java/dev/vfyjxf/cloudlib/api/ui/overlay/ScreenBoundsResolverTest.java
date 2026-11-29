package dev.vfyjxf.cloudlib.api.ui.overlay;

import dev.vfyjxf.cloudlib.api.ui.base.UiDensityPolicy;
import dev.vfyjxf.cloudlib.api.ui.base.UiViewportScale;
import net.minecraft.client.renderer.Rect2i;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScreenBoundsResolverTest {

    @Test
    void attachesFlushToLeftEdgeOfContainerGui() {
        Rect2i gui = new Rect2i(200, 100, 176, 166);
        var placed = ScreenBoundsResolver.attachToEdge(
            gui,
            ScreenBoundsResolver.Edge.left,
            26,
            52,
            0.25f,
            8,
            1,
            640,
            360,
            List.of()
        );

        assertEquals(ScreenBoundsResolver.Edge.left, placed.edge());
        assertEquals(200 - 26 + 1, placed.bounds().getX());
        assertTrue(placed.bounds().getY() >= 108);
        assertTrue(placed.bounds().getY() + placed.bounds().getHeight() <= 258);
    }

    @Test
    void flipsToRightEdgeWhenLeftSideCollidesWithExclusion() {
        Rect2i gui = new Rect2i(140, 100, 176, 166);
        Rect2i leftExclusion = new Rect2i(0, 0, 138, 340);
        var placed = ScreenBoundsResolver.attachToEdge(
            gui,
            ScreenBoundsResolver.Edge.left,
            26,
            52,
            0.25f,
            8,
            1,
            640,
            360,
            List.of(leftExclusion)
        );

        assertEquals(ScreenBoundsResolver.Edge.right, placed.edge());
        assertEquals(140 + 176 - 1, placed.bounds().getX());
    }

    @Test
    void convertsVanillaBoundsToLogicalSpaceAccurately() {
        UiViewportScale scale = UiViewportScale.resolve(UiDensityPolicy.adaptive(1.25f), 1920, 1080, 4.0);
        Rect2i vanilla = new Rect2i(152, 52, 176, 166);
        Rect2i logical = ScreenBoundsResolver.toLogical(vanilla, scale);

        assertEquals((int) Math.floor(152 / scale.renderScale()), logical.getX());
        assertEquals((int) Math.floor(52 / scale.renderScale()), logical.getY());
        assertTrue(logical.getWidth() > vanilla.getWidth());
    }
}
