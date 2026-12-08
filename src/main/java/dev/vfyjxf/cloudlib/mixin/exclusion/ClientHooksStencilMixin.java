package dev.vfyjxf.cloudlib.mixin.exclusion;

import dev.vfyjxf.cloudlib.internal.ui.exclusion.gl.StencilCaptureBridge;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.client.ClientHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Wraps the outer NeoForge {@link ClientHooks#drawScreen} call so stencil capture begins before
 * any screen layers render and finishes with GPU reduction + async PBO readback after all
 * {@code ScreenEvent.Render.Post} overlays complete.
 */
@Mixin(value = ClientHooks.class, remap = false)
public final class ClientHooksStencilMixin {

    @Inject(method = "drawScreen", at = @At("HEAD"))
    private static void cloudlibBeginScreenStencil(
        Screen screen,
        GuiGraphics guiGraphics,
        int mouseX,
        int mouseY,
        float partialTick,
        CallbackInfo ci
    ) {
        StencilCaptureBridge.beginScreenDraw(screen, guiGraphics);
    }

    @Inject(method = "drawScreen", at = @At("RETURN"))
    private static void cloudlibEndScreenStencil(
        Screen screen,
        GuiGraphics guiGraphics,
        int mouseX,
        int mouseY,
        float partialTick,
        CallbackInfo ci
    ) {
        StencilCaptureBridge.endScreenDraw(screen, guiGraphics);
    }
}
