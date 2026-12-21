package dev.vfyjxf.cloudlib.mixin.uitest;

import com.mojang.blaze3d.platform.Window;
import dev.vfyjxf.cloudlib.uitest.engine.HeadlessWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Creates the GLFW window hidden and unfocused in headless UI-test runs so no window flashes or
 * steals OS focus while preserving a real OpenGL context for rendering and framebuffer capture.
 */
@Mixin(Window.class)
@SuppressWarnings({"PMD.UnusedPrivateMethod", "PMD.UnusedFormalParameter"})
public abstract class WindowHeadlessMixin {

    @Inject(
        method = "<init>",
        at = @At(
            value = "INVOKE",
            target = "Lnet/neoforged/fml/loading/ImmediateWindowHandler;setupMinecraftWindow(Ljava/util/function/IntSupplier;Ljava/util/function/IntSupplier;Ljava/util/function/Supplier;Ljava/util/function/LongSupplier;)J",
            remap = false
        )
    )
    private void cloudlibApplyHeadlessWindowHints(CallbackInfo ci) {
        HeadlessWindow.applyGlfwWindowHints();
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void cloudlibEnsureWindowHidden(CallbackInfo ci) {
        HeadlessWindow.hideWindow(((Window) (Object) this).getWindow());
    }
}
