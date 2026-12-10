package dev.vfyjxf.cloudlib.mixin.exclusion;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.vfyjxf.cloudlib.internal.ui.exclusion.gl.StencilCaptureBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps the shared-color stencil proxy FBO bound if a third-party screen widget switches to an
 * offscreen FBO and returns by calling {@code Minecraft.getInstance().getMainRenderTarget().bindWrite(...)},
 * and detaches any borrowed color texture before {@link RenderTarget#destroyBuffers()} deletes it.
 */
@Mixin(RenderTarget.class)
public abstract class RenderTargetStencilMixin {

    @Inject(method = "_bindWrite", at = @At("TAIL"))
    private void cloudlibKeepStencilProxyBound(boolean setViewport, CallbackInfo ci) {
        StencilCaptureBridge.onMainTargetBindWrite((RenderTarget) (Object) this, setViewport);
    }

    @Inject(method = "destroyBuffers", at = @At("HEAD"))
    private void cloudlibDetachStencilOnDestroy(CallbackInfo ci) {
        StencilCaptureBridge.onRenderTargetDestroy((RenderTarget) (Object) this);
    }
}
