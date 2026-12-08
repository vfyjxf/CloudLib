package dev.vfyjxf.cloudlib.mixin.exclusion;

import dev.vfyjxf.cloudlib.internal.ui.exclusion.gl.StencilCaptureBridge;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Pauses stencil recording while rendering the cursor-carried floating item stack so transient
 * pointer items do not push away opted-in panels.
 */
@Mixin(AbstractContainerScreen.class)
public abstract class ContainerScreenStencilMixin {

    @Inject(method = "renderFloatingItem", at = @At("HEAD"))
    private void cloudlibPauseFloatingItem(
        GuiGraphics guiGraphics,
        ItemStack stack,
        int x,
        int y,
        @Nullable String text,
        CallbackInfo ci
    ) {
        StencilCaptureBridge.pause(guiGraphics);
    }

    @Inject(method = "renderFloatingItem", at = @At("RETURN"))
    private void cloudlibResumeFloatingItem(
        GuiGraphics guiGraphics,
        ItemStack stack,
        int x,
        int y,
        @Nullable String text,
        CallbackInfo ci
    ) {
        StencilCaptureBridge.resume(guiGraphics);
    }
}
