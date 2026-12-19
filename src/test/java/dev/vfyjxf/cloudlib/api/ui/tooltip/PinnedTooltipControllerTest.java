package dev.vfyjxf.cloudlib.api.ui.tooltip;

import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PinnedTooltipControllerTest {

    private static final class StubInteractiveComponent implements InteractiveTooltipComponent {
        int scrollCount;
        double lastScrollY;
        int clickCount;
        int lastClickButton = -1;
        boolean hovered;
        boolean dismissOnClick;
        @Nullable
        Tooltip nested;

        @Override
        public int getHeight() {
            return 40;
        }

        @Override
        public int getWidth(Font font) {
            return 100;
        }

        @Override
        public boolean onScroll(double localX, double localY, double scrollX, double scrollY) {
            scrollCount++;
            lastScrollY = scrollY;
            return true;
        }

        @Override
        public boolean onClick(double localX, double localY, int button) {
            clickCount++;
            lastClickButton = button;
            return true;
        }

        @Override
        public void onHover(double localX, double localY) {
            hovered = true;
        }

        @Override
        public void onHoverExit() {
            hovered = false;
        }

        @Override
        public @Nullable Tooltip nestedTooltip(double localX, double localY) {
            return nested;
        }

        @Override
        public boolean dismissesOnClick() {
            return dismissOnClick;
        }
    }

    @Test
    void pinAllowsPointerEntryScrollHoverAndEscapeDismiss() {
        StubInteractiveComponent interactive = new StubInteractiveComponent();
        interactive.nested = Tooltip.create().add(Component.literal("Nested Item"));
        Tooltip tooltip = Tooltip.create().add(interactive);
        assertTrue(tooltip.hasInteractiveContent());

        PinnedTooltipController controller = new PinnedTooltipController();
        controller.pinHeadless(tooltip, List.of(interactive), 50, 50, 100, new int[]{40}, null);
        assertTrue(controller.isPinned());

        // Move inside bounds without Shift held -> stays pinned and activates hover + nested tooltip
        assertTrue(controller.handleMouseMoved(70, 65, false));
        assertTrue(interactive.hovered);
        assertNotNull(controller.nestedTooltip());

        // Scroll inside bounds -> routed to interactive component
        assertTrue(controller.handleMouseScrolled(70, 65, 0.0, -1.0));
        assertEquals(1, interactive.scrollCount);
        assertEquals(-1.0, interactive.lastScrollY);

        // Escape unpins cleanly and clears hover state
        assertTrue(controller.handleKeyPressed(GLFW.GLFW_KEY_ESCAPE));
        assertFalse(controller.isPinned());
        assertFalse(interactive.hovered);
    }

    @Test
    void clickInsideRoutesAndDismissesWhenRequestedAndOutsideClickUnpins() {
        StubInteractiveComponent interactive = new StubInteractiveComponent();
        interactive.dismissOnClick = true;
        Tooltip tooltip = Tooltip.create().add(interactive);

        PinnedTooltipController controller = new PinnedTooltipController();
        controller.pinHeadless(tooltip, List.of(interactive), 20, 20, 100, new int[]{40}, null);

        assertTrue(controller.handleMouseClicked(40, 35, 0));
        assertEquals(1, interactive.clickCount);
        assertEquals(0, interactive.lastClickButton);
        assertFalse(controller.isPinned());

        // Pin again and click outside bounds -> dismisses without invoking component click
        interactive.dismissOnClick = false;
        controller.pinHeadless(tooltip, List.of(interactive), 20, 20, 100, new int[]{40}, null);
        assertTrue(controller.handleMouseClicked(200, 200, 0));
        assertEquals(1, interactive.clickCount);
        assertFalse(controller.isPinned());
    }
}
