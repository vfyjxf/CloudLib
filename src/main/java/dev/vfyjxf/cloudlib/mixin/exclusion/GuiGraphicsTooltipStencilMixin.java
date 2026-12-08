package dev.vfyjxf.cloudlib.mixin.exclusion;

import dev.vfyjxf.cloudlib.internal.ui.exclusion.gl.StencilCaptureBridge;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Pauses stencil recording during hover tooltip rendering unless an active opt-in query explicitly
 * enabled {@code includeTooltips}.
 */
@Mixin(GuiGraphics.class)
public abstract class GuiGraphicsTooltipStencilMixin {

    @Inject(method = "renderTooltipInternal", at = @At("HEAD"))
    private void cloudlibPauseTooltip(
        Font font,
        List<ClientTooltipComponent> components,
        int mouseX,
        int mouseY,
        ClientTooltipPositioner tooltipPositioner,
        CallbackInfo ci
    ) {
        StencilCaptureBridge.pauseIfExcludingTooltips((GuiGraphics) (Object) this);
    }

    @Inject(method = "renderTooltipInternal", at = @At("RETURN"))
    private void cloudlibResumeTooltip(
        Font font,
        List<ClientTooltipComponent> components,
        int mouseX,
        int mouseY,
        ClientTooltipPositioner tooltipPositioner,
        CallbackInfo ci
    ) {
        StencilCaptureBridge.resumeIfExcludingTooltips((GuiGraphics) (Object) this);
    }
}
