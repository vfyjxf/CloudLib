package dev.vfyjxf.cloudlib.mixin.exclusion;

import dev.vfyjxf.cloudlib.internal.ui.exclusion.gl.StencilCaptureBridge;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Pauses stencil recording during full-screen background passes (dimming gradient, blur post-chain,
 * panorama, and menu dirt background) so backdrops do not mark the entire viewport occupied.
 */
@Mixin(Screen.class)
public abstract class ScreenStencilMixin {

    @Inject(method = "renderTransparentBackground", at = @At("HEAD"))
    private void cloudlibPauseTransparentBg(GuiGraphics guiGraphics, CallbackInfo ci) {
        StencilCaptureBridge.pause(guiGraphics);
    }

    @Inject(method = "renderTransparentBackground", at = @At("RETURN"))
    private void cloudlibResumeTransparentBg(GuiGraphics guiGraphics, CallbackInfo ci) {
        StencilCaptureBridge.resume(guiGraphics);
    }

    @Inject(method = "renderBlurredBackground", at = @At("HEAD"))
    private void cloudlibPauseBlurredBg(float partialTick, CallbackInfo ci) {
        StencilCaptureBridge.pause(null);
    }

    @Inject(method = "renderBlurredBackground", at = @At("RETURN"))
    private void cloudlibResumeBlurredBg(float partialTick, CallbackInfo ci) {
        StencilCaptureBridge.resume(null);
    }

    @Inject(method = "renderPanorama", at = @At("HEAD"))
    private void cloudlibPausePanorama(GuiGraphics guiGraphics, float partialTick, CallbackInfo ci) {
        StencilCaptureBridge.pause(guiGraphics);
    }

    @Inject(method = "renderPanorama", at = @At("RETURN"))
    private void cloudlibResumePanorama(GuiGraphics guiGraphics, float partialTick, CallbackInfo ci) {
        StencilCaptureBridge.resume(guiGraphics);
    }

    @Inject(method = "renderMenuBackground(Lnet/minecraft/client/gui/GuiGraphics;IIII)V", at = @At("HEAD"))
    private void cloudlibPauseMenuBg(GuiGraphics guiGraphics, int x, int y, int width, int height, CallbackInfo ci) {
        StencilCaptureBridge.pause(guiGraphics);
    }

    @Inject(method = "renderMenuBackground(Lnet/minecraft/client/gui/GuiGraphics;IIII)V", at = @At("RETURN"))
    private void cloudlibResumeMenuBg(GuiGraphics guiGraphics, int x, int y, int width, int height, CallbackInfo ci) {
        StencilCaptureBridge.resume(guiGraphics);
    }
}
