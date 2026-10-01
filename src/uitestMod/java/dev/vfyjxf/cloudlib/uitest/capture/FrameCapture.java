package dev.vfyjxf.cloudlib.uitest.capture;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Window;
import dev.vfyjxf.cloudlib.api.math.Rect;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * One downloaded frame, plus the pixel helpers the capture pipeline works in.
 *
 * <p>The readback is of the render target's <em>colour texture</em>, never the swap chain, so
 * whether the window is focused, occluded or even shown does not matter — which is what makes
 * background and headless runs capture correctly. One download serves the full frame, every
 * element crop and the whole-frame pixel sampling of a run.
 *
 * <p>The framebuffer is bottom-up and PNG is top-down, hence the {@link NativeImage#flipY()} after
 * the download.
 */
public final class FrameCapture implements AutoCloseable {

    /** How far an element crop extends past the widget bounds, in GUI units. */
    public static final float elementPaddingGui = 2f;

    /** Steps per axis when sampling a frame for the flat-colour check, so at most 1024 pixels. */
    private static final int uniformSampleSteps = 32;

    private final NativeImage image;
    private final int guiWidth;
    private final int guiHeight;

    private FrameCapture(NativeImage image, int guiWidth, int guiHeight) {
        this.image = image;
        this.guiWidth = guiWidth;
        this.guiHeight = guiHeight;
    }

    /**
     * Downloads the main render target. Returns {@code null} when there is no client to read from,
     * so a capture can never break a run that is already shutting down.
     */
    public static @Nullable FrameCapture grab() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return null;
        }
        RenderTarget target = minecraft.getMainRenderTarget();
        if (target == null) {
            return null;
        }
        return grab(target);
    }

    /**
     * Downloads an arbitrary render target, carrying the window's GUI scale so crops of it map back
     * to the coordinates a scenario works in.
     */
    public static @Nullable FrameCapture grab(RenderTarget target) {
        NativeImage image = SurfaceCapture.grab(target);
        if (image == null) {
            return null;
        }
        Window window = Minecraft.getInstance().getWindow();
        return new FrameCapture(image, window.getGuiScaledWidth(), window.getGuiScaledHeight());
    }

    public NativeImage image() {
        return image;
    }

    public int guiWidth() {
        return guiWidth;
    }

    public int guiHeight() {
        return guiHeight;
    }

    /**
     * Maps a GUI-scaled rectangle to framebuffer pixels, with {@code padding} added on every side
     * and the result clamped to the frame.
     *
     * @return the pixel rectangle, or {@code null} when the input does not intersect the frame at
     *         all (the element is entirely off screen)
     */
    public static @Nullable Rect cropRect(
        int frameWidth,
        int frameHeight,
        int guiWidth,
        int guiHeight,
        Rect boundsGui,
        float padding
    ) {
        double scaleX = (double) frameWidth / Math.max(1, guiWidth);
        double scaleY = (double) frameHeight / Math.max(1, guiHeight);
        double left = (boundsGui.x() - padding) * scaleX;
        double top = (boundsGui.y() - padding) * scaleY;
        double right = (boundsGui.right() + padding) * scaleX;
        double bottom = (boundsGui.bottom() + padding) * scaleY;
        int x0 = (int) Math.max(0.0, Math.floor(left));
        int y0 = (int) Math.max(0.0, Math.floor(top));
        int x1 = (int) Math.min(frameWidth, Math.ceil(right));
        int y1 = (int) Math.min(frameHeight, Math.ceil(bottom));
        if (x1 <= x0 || y1 <= y0) {
            return null;
        }
        return new Rect(x0, y0, x1 - x0, y1 - y0);
    }

    /** Copies the pixels of {@code boundsGui} out of this frame. */
    public @Nullable NativeImage crop(Rect boundsGui, float padding) {
        Rect rect = cropRect(image.getWidth(), image.getHeight(), guiWidth, guiHeight, boundsGui, padding);
        if (rect == null) {
            return null;
        }
        NativeImage cropped = new NativeImage(rect.width(), rect.height(), false);
        for (int y = 0; y < rect.height(); y++) {
            for (int x = 0; x < rect.width(); x++) {
                cropped.setPixelRGBA(x, y, image.getPixelRGBA(rect.x() + x, rect.y() + y));
            }
        }
        return cropped;
    }

    /**
     * Whether every sampled pixel equals the top-left one, which usually means the readback came
     * from a framebuffer that was never drawn to. Sampling a coarse grid keeps this affordable on
     * the render thread — a 4K frame is eight million pixels.
     */
    public static boolean isUniform(NativeImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        if (width < 2 || height < 2) {
            return false;
        }
        int stepX = Math.max(1, width / uniformSampleSteps);
        int stepY = Math.max(1, height / uniformSampleSteps);
        int reference = image.getPixelRGBA(0, 0);
        for (int y = 0; y < height; y += stepY) {
            for (int x = 0; x < width; x += stepX) {
                if (image.getPixelRGBA(x, y) != reference) {
                    return false;
                }
            }
        }
        return true;
    }

    /** The pixel half of {@link #isUniform(NativeImage)}, in row-major ARGB order. */
    public static boolean isUniform(int[] pixels, int width, int height) {
        if (width < 2 || height < 2 || pixels.length < width * height) {
            return false;
        }
        int stepX = Math.max(1, width / uniformSampleSteps);
        int stepY = Math.max(1, height / uniformSampleSteps);
        int reference = pixels[0];
        for (int y = 0; y < height; y += stepY) {
            for (int x = 0; x < width; x += stepX) {
                if (pixels[y * width + x] != reference) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Writes {@code image} to {@code path}, creating the parent directory.
     *
     * @return the {@link #isUniform(NativeImage)} verdict, surfaced as the capture's suspect flag
     */
    public static boolean write(NativeImage image, Path path) throws IOException {
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        image.writeToFile(path);
        return isUniform(image);
    }

    /**
     * Releases the downloaded image. A frame is used in a try-with-resources statement, so a close
     * that throws is caught by the same {@code catch} the capture itself uses — a screenshot may
     * never take a run down with it.
     */
    @Override
    public void close() {
        image.close();
    }
}
