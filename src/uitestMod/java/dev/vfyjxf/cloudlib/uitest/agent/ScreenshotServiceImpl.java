package dev.vfyjxf.cloudlib.uitest.agent;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.uitest.capture.FrameCapture;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;

/**
 * {@link ScreenshotService} over the harness's own frame capture: one download of the render
 * target's colour texture serves the whole frame and every element crop, and the crop reuses
 * {@link FrameCapture#crop} — the same GUI-to-framebuffer mapping the capture pipeline uses, so a
 * crop of an element is pixel-identical to the one a scenario records.
 *
 * <p>The element crop is the only part that needs a scene, and its {@code sceneIndex} is read from a
 * snapshot of {@link Scene#liveScenes()} taken at call time. That snapshot is this class's own: it
 * deliberately does not reuse any other service's scene list, so a screenshot costs nothing beyond
 * the frame readback. It does mean the index has to be read against the same enumeration rule the
 * {@code /scenes} surface publishes.
 *
 * <p>Writes {@code shot_<millis>[_<route slug>].png} under {@link AgentPaths#shotsDir()}, where every
 * character of the route outside {@code [A-Za-z0-9._-]} became {@code _}. With {@code format=base64}
 * the file is still written; its bytes are added to the payload as well.
 */
public final class ScreenshotServiceImpl implements ScreenshotService {

    /** The format assumed when the caller leaves it out. */
    private static final String defaultFormat = "path";

    /** Longest route slug kept in a file name, so a deep route cannot exhaust the name limit. */
    private static final int maxRouteSlugLength = 80;

    @Override
    public AgentResult screenshot(
        @Nullable Integer sceneIndex,
        @Nullable String route,
        int pad,
        @Nullable String format
    ) {
        String requestedFormat = format == null || format.isBlank() ? defaultFormat : format;
        if (!"path".equals(requestedFormat) && !"base64".equals(requestedFormat)) {
            return AgentResult.error(AgentErrors.badRequest, "unknown format '" + format + "' — use path or base64");
        }
        Widget widget = null;
        if (route != null && !route.isBlank()) {
            if (sceneIndex == null) {
                return AgentResult.error(AgentErrors.badRequest, "a route needs the scene it resolves in");
            }
            Scene scene = sceneAt(sceneIndex);
            if (scene == null) {
                return AgentResult
                        .error(AgentErrors.staleScene, "scene " + sceneIndex + " is not in the live-scene snapshot");
            }
            widget = AgentRoutes.resolve(scene, route);
            if (widget == null) {
                return AgentResult
                        .error(AgentErrors.routeNotFound, "no widget at route '" + route + "' in scene " + sceneIndex);
            }
            if (!widget.lifecycle().mounted()) {
                return AgentResult.error(AgentErrors.routeNotFound, "the widget at route '" + route + "' is gone");
            }
        }
        try (FrameCapture frame = FrameCapture.grab()) {
            if (frame == null) {
                return AgentResult.error(AgentErrors.notRunning, "no render target — there is no frame to capture");
            }
            if (widget == null) {
                return written(frame.image(), null, requestedFormat);
            }
            try (NativeImage cropped = frame.crop(widget.absoluteBounds(), Math.max(0, pad))) {
                if (cropped == null) {
                    return AgentResult
                            .error(AgentErrors.badRequest, "the element at '" + route + "' is entirely off screen");
                }
                return written(cropped, route, requestedFormat);
            }
        } catch (RuntimeException e) {
            return AgentResult.error(AgentErrors.internal, "the frame could not be captured: " + e);
        }
    }

    /**
     * Writes {@code image} as the call's artifact and describes it.
     *
     * @param route the route the image was cropped to, or {@code null} for a whole-frame capture
     */
    private static AgentResult written(NativeImage image, @Nullable String route, String format) {
        Path path = shotPath(route);
        try {
            FrameCapture.write(image, path);
        } catch (IOException e) {
            return AgentResult.error(AgentErrors.internal, "could not write " + path + ": " + e);
        }
        JsonObject data = new JsonObject();
        data.addProperty("path", path.toAbsolutePath().toString());
        data.addProperty("width", image.getWidth());
        data.addProperty("height", image.getHeight());
        if ("base64".equals(format)) {
            try {
                data.addProperty("base64", Base64.getEncoder().encodeToString(Files.readAllBytes(path)));
            } catch (IOException e) {
                return AgentResult.error(AgentErrors.internal, "could not read back " + path + ": " + e);
            }
        }
        return AgentResult.ok(data);
    }

    /**
     * The scene at {@code index} in a snapshot of {@link Scene#liveScenes()} taken now, or
     * {@code null} when the index is out of range.
     */
    private static @Nullable Scene sceneAt(int index) {
        List<Scene> scenes = List.copyOf(Scene.liveScenes());
        return index >= 0 && index < scenes.size() ? scenes.get(index) : null;
    }

    private static Path shotPath(@Nullable String route) {
        Path dir = AgentPaths.shotsDir();
        String base = "shot_" + System.currentTimeMillis() + (route == null ? "" : routeSlug(route));
        Path candidate = dir.resolve(base + ".png");
        for (int n = 1; Files.exists(candidate); n++) {
            candidate = dir.resolve(base + "_" + n + ".png");
        }
        return candidate;
    }

    /**
     * The {@code _route} fragment of a shot's file name: every run of characters outside
     * {@code [A-Za-z0-9._-]} becomes one {@code _}, and leading/trailing underscores are dropped, so
     * {@code /panel/inner} reads {@code _panel_inner}.
     */
    static String routeSlug(String route) {
        String cleaned = route.replaceAll("[^A-Za-z0-9._-]+", "_").replaceAll("^_+|_+$", "");
        if (cleaned.isEmpty()) {
            return "";
        }
        if (cleaned.length() > maxRouteSlugLength) {
            cleaned = cleaned.substring(0, maxRouteSlugLength);
        }
        return "_" + cleaned;
    }
}
