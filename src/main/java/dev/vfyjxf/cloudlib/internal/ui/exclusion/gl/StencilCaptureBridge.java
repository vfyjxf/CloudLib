package dev.vfyjxf.cloudlib.internal.ui.exclusion.gl;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.exclusion.StencilParticipation;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.jspecify.annotations.Nullable;

/**
 * Low-overhead static bridge between mixins / widget rendering and {@link ScreenRegionSensorImpl}.
 * <p>
 * When no consumer has opted in to screen region sensing, {@link #isCapturing()} returns
 * {@code false} via a single volatile/static boolean read so all mixin and render hooks stay
 * essentially free.
 */
public final class StencilCaptureBridge {

    private static volatile boolean capturing;
    private static volatile boolean targetAllocated;

    private StencilCaptureBridge() {}

    static void setCapturing(boolean active) {
        capturing = active;
    }

    static void setTargetAllocated(boolean allocated) {
        targetAllocated = allocated;
    }

    public static boolean isCapturing() {
        return capturing;
    }

    public static void beginScreenDraw(Screen screen, GuiGraphics graphics) {
        ScreenRegionSensorImpl.instance().beginScreenDraw(screen, graphics);
    }

    public static void endScreenDraw(Screen screen, GuiGraphics graphics) {
        ScreenRegionSensorImpl.instance().endScreenDraw(screen, graphics);
    }

    public static void pause(@Nullable GuiGraphics graphics) {
        if (capturing) {
            ScreenRegionSensorImpl.instance().pause(graphics);
        }
    }

    public static void resume(@Nullable GuiGraphics graphics) {
        if (capturing) {
            ScreenRegionSensorImpl.instance().resume(graphics);
        }
    }

    public static void pauseIfExcludingTooltips(@Nullable GuiGraphics graphics) {
        if (capturing) {
            ScreenRegionSensorImpl.instance().pauseIfExcludingTooltips(graphics);
        }
    }

    public static void resumeIfExcludingTooltips(@Nullable GuiGraphics graphics) {
        if (capturing) {
            ScreenRegionSensorImpl.instance().resumeIfExcludingTooltips(graphics);
        }
    }

    public static boolean enterWidgetParticipation(SceneCanvas canvas, StencilParticipation participation) {
        if (!capturing || participation == StencilParticipation.inherit) {
            return false;
        }
        canvas.flushBatch();
        ScreenRegionSensorImpl.instance().pushWidgetParticipation(participation);
        return true;
    }

    public static void exitWidgetParticipation(SceneCanvas canvas, StencilParticipation participation) {
        canvas.flushBatch();
        ScreenRegionSensorImpl.instance().popWidgetParticipation(participation);
    }

    public static void onMainTargetBindWrite(RenderTarget target, boolean setViewport) {
        if (capturing) {
            ScreenRegionSensorImpl.instance().onMainTargetBindWrite(target, setViewport);
        }
    }

    public static void onRenderTargetDestroy(RenderTarget target) {
        if (capturing || targetAllocated) {
            ScreenRegionSensorImpl.instance().onRenderTargetDestroy(target);
        }
    }

    public static void rearmIfNeeded() {
        if (capturing) {
            ScreenRegionSensorImpl.instance().rearmIfNeeded();
        }
    }
}
