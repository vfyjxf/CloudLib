package dev.vfyjxf.cloudlib.api.ui.base;

import net.minecraft.client.gui.GuiGraphics;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Thread-local scope tracking the active {@link UiViewportScale} while a CloudLib
 * screen, overlay, HUD layer, or tooltip is rendering or processing input.
 * <p>
 * Outside an active scope, vanilla screens and third-party mods see completely
 * unmodified Minecraft GUI coordinates and dimensions.
 */
public final class UiScaleScope {

    private static final ThreadLocal<Deque<UiViewportScale>> stack = ThreadLocal.withInitial(ArrayDeque::new);

    private UiScaleScope() {}

    /**
     * Pushes a viewport scale onto the current thread's scope stack.
     * Always pair with try-with-resources so the scope is popped even on exception.
     */
    public static Token push(UiViewportScale scale) {
        Objects.requireNonNull(scale, "scale");
        Deque<UiViewportScale> deque = stack.get();
        deque.push(scale);
        return new Token(deque, scale);
    }

    /**
     * Returns the currently active {@link UiViewportScale}, or {@code null} when outside any CloudLib scope.
     */
    public static @Nullable UiViewportScale current() {
        Deque<UiViewportScale> deque = stack.get();
        return deque.isEmpty() ? null : deque.peek();
    }

    public static boolean isActive() {
        return current() != null;
    }

    /**
     * Returns the active effective density, or {@code fallback} if no scope is active.
     */
    public static float currentEffectiveDensity(float fallback) {
        UiViewportScale scale = current();
        return scale != null ? scale.effectiveDensity() : fallback;
    }

    /**
     * Returns the active outer render scale ({@code effectiveDensity / mcGuiScale}), or {@code 1.0f} if none.
     */
    public static float currentRenderScale() {
        UiViewportScale scale = current();
        return scale != null ? scale.renderScale() : 1.0f;
    }

    /**
     * Convenience helper for rendering a standalone CloudLib HUD layer or custom overlay under
     * an independent {@link UiDensityPolicy} without affecting surrounding vanilla HUD layers.
     */
    public static UiViewportScale renderScaled(
        GuiGraphics graphics,
        UiDensityPolicy policy,
        Consumer<UiViewportScale> drawAction
    ) {
        Objects.requireNonNull(graphics, "graphics");
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(drawAction, "drawAction");
        UiViewportScale scale = UiViewportScale.resolveWindow(policy);
        try (Token ignored = push(scale)) {
            if (scale.isIdentity()) {
                drawAction.accept(scale);
            } else {
                graphics.pose().pushPose();
                graphics.pose().scale(scale.renderScale(), scale.renderScale(), 1.0f);
                try {
                    drawAction.accept(scale);
                } finally {
                    graphics.pose().popPose();
                }
            }
        }
        return scale;
    }

    public static final class Token implements AutoCloseable {
        private final Deque<UiViewportScale> deque;
        private final UiViewportScale expected;
        private boolean closed;

        private Token(Deque<UiViewportScale> deque, UiViewportScale expected) {
            this.deque = deque;
            this.expected = expected;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            if (!deque.isEmpty() && deque.peek() == expected) {
                deque.pop();
            } else {
                deque.removeFirstOccurrence(expected);
            }
        }
    }
}
