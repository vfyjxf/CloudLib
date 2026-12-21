package dev.vfyjxf.cloudlib.uitest.engine;

import dev.vfyjxf.cloudlib.uitest.api.RunConfig;
import org.lwjgl.glfw.GLFW;

/**
 * Early GLFW/window helpers for true headless UI-test runs (window created hidden and unfocused,
 * with macOS Cocoa menubar suppressed before {@code glfwInit}, so no window flashes or steals focus
 * while keeping a real OpenGL context for full 3D/UI rendering and framebuffer captures).
 */
public final class HeadlessWindow {

    private HeadlessWindow() {}

    /** Whether true headless window mode was requested via {@code -Dcloudlib.uitest.headless=true}. */
    public static boolean isHeadless() {
        return Boolean.parseBoolean(System.getProperty(RunConfig.prefix + "headless", "false"));
    }

    /**
     * Suppresses macOS Cocoa menubar activation before {@link GLFW#glfwInit()} so the background
     * headless client does not claim the foreground menubar or steal focus.
     */
    public static void applyGlfwInitHints() {
        if (!isHeadless()) {
            return;
        }
        GLFW.glfwInitHint(GLFW.GLFW_COCOA_MENUBAR, GLFW.GLFW_FALSE);
    }

    /**
     * Configures GLFW window creation hints right before {@code glfwCreateWindow} so the window is
     * created hidden and unfocused from birth.
     */
    public static void applyGlfwWindowHints() {
        if (!isHeadless()) {
            return;
        }
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_FOCUSED, GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_FOCUS_ON_SHOW, GLFW.GLFW_FALSE);
    }

    /** Ensures the created GLFW window handle stays hidden after initialization completes. */
    public static void hideWindow(long handle) {
        if (!isHeadless() || handle == 0L) {
            return;
        }
        GLFW.glfwHideWindow(handle);
    }
}
