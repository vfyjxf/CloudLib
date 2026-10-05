package dev.vfyjxf.cloudlib.uitest.agent;

import org.jspecify.annotations.Nullable;

/**
 * The screenshot half of {@link AgentToolService#uiScreenshot(Integer, String, int, String)}:
 * whole-frame or element-cropped PNGs. Implementations register through
 * {@code META-INF/services} and are discovered by {@link AgentServices#screenshots()}; they run on
 * the Minecraft client thread only.
 */
public interface ScreenshotService {

    /**
     * Captures the frame, cropping to one element's bounds when a route is given.
     *
     * @param sceneIndex the scene the route resolves in, or {@code null} for the whole frame
     * @param route an element route, or {@code null} for the whole frame
     * @param pad pixels added around an element crop
     * @param format {@code "path"} or {@code "base64"}, or {@code null} for {@code "path"}
     */
    AgentResult screenshot(@Nullable Integer sceneIndex, @Nullable String route, int pad, @Nullable String format);
}
