package dev.vfyjxf.cloudlib.mixin.uitest;

import com.mojang.blaze3d.platform.GLX;
import dev.vfyjxf.cloudlib.uitest.engine.HeadlessWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.LongSupplier;

/**
 * Suppresses macOS Cocoa menubar activation before {@code glfwInit} during headless UI-test runs.
 */
@Mixin(GLX.class)
@SuppressWarnings({"PMD.UnusedPrivateMethod", "PMD.UnusedFormalParameter"})
public abstract class GlxHeadlessMixin {

    @Inject(
        method = "_initGlfw()Ljava/util/function/LongSupplier;",
        at = @At(
            value = "INVOKE",
            target = "Lorg/lwjgl/glfw/GLFW;glfwInit()Z",
            remap = false
        )
    )
    private static void cloudlibApplyHeadlessGlfwInitHints(CallbackInfoReturnable<LongSupplier> cir) {
        HeadlessWindow.applyGlfwInitHints();
    }
}
