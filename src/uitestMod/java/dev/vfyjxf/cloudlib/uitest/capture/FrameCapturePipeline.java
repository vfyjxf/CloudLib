package dev.vfyjxf.cloudlib.uitest.capture;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.base.CompositeWidget;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetPath;
import dev.vfyjxf.cloudlib.uitest.api.CapturePipeline;
import dev.vfyjxf.cloudlib.uitest.api.CaptureSink;
import dev.vfyjxf.cloudlib.uitest.api.Timeline;
import dev.vfyjxf.cloudlib.uitest.api.TreeSnapshots;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Supplier;

/**
 * The frame-service implementation of {@link CapturePipeline}: a queue drained one request per
 * frame, writing PNGs under {@code <outDir>/screenshots/<scenario>/}.
 *
 * <p>The readback is of the render target's colour texture, so whether the window is focused,
 * occluded or hidden never matters. Nothing here throws out into a run — a capture that cannot be
 * taken, cropped or written is logged and dropped — and every image is held in a
 * try-with-resources statement, so a failed run cannot leak off-heap memory either.
 *
 * <p>Besides the main frame and element crops, the queue carries arbitrary colour surfaces
 * ({@link SurfaceCapture}) and labelled frame sequences ({@link FrameSequenceCapture}), and each
 * scenario gets a {@link LayoutTimeline} written beside the report.
 */
public final class FrameCapturePipeline implements CapturePipeline {

    /** Directory under the run output root that holds every screenshot, one subdirectory per scenario. */
    public static final String screenshotsDirectory = "screenshots";

    private static final Logger logger = LoggerFactory.getLogger("cloudlib/uitest");

    private final Path outDir;
    private final Deque<CaptureRequest> pending = new ArrayDeque<>();
    private final TreeSnapshotsImpl treeSnapshots;
    private final GoldenImagesImpl goldenImages;
    private @Nullable CaptureSink sink;

    /** Uses the default run output directory, {@code build/cloudlib-uitest}. */
    public FrameCapturePipeline() {
        this(Path.of("build", "cloudlib-uitest"));
    }

    public FrameCapturePipeline(Path outDir) {
        this.outDir = outDir;
        this.treeSnapshots = new TreeSnapshotsImpl(outDir.resolve("golden"));
        this.goldenImages = new GoldenImagesImpl(outDir.resolve("golden"));
    }

    public Path outDir() {
        return outDir;
    }

    @Override
    public void queueFull(String scenario, String label, int stepIndex) {
        pending.addLast(new CaptureRequest(CaptureRequest.Kind.full, scenario, label, stepIndex, null, null));
    }

    @Override
    public void queueElement(String scenario, String label, int stepIndex, Object elementRef) {
        if (elementRef instanceof Widget widget) {
            pending.addLast(new CaptureRequest(CaptureRequest.Kind.element, scenario, label, stepIndex, widget, null));
        } else {
            logger.warn(
                "[uitest] element capture {} / {} skipped: {} is not a widget",
                scenario,
                label,
                elementRef.getClass().getName()
            );
        }
    }

    @Override
    public void queueSurface(String scenario, String label, int stepIndex, Supplier<?> surface) {
        pending.addLast(new CaptureRequest(CaptureRequest.Kind.surface, scenario, label, stepIndex, null, surface));
    }

    @Override
    public void queueSequence(String scenario, String label, int frames, int stepIndex) {
        FrameSequenceCapture.enqueue(pending, scenario, label, frames, stepIndex);
    }

    @Override
    public void serviceOne() {
        CaptureRequest request = pending.pollFirst();
        if (request == null) {
            return;
        }
        service(request);
    }

    @Override
    public boolean isEmpty() {
        return pending.isEmpty();
    }

    @Override
    public void setSink(CaptureSink newSink) {
        this.sink = newSink;
    }

    @Override
    public TreeSnapshots treeSnapshots() {
        return treeSnapshots;
    }

    @Override
    public Timeline timeline(String scenario) {
        return new LayoutTimeline(outDir, scenario);
    }

    /** The golden-image comparison that shares this pipeline's golden directory. */
    public GoldenImagesImpl goldenImages() {
        return goldenImages;
    }

    /** How many requests are still queued. */
    public int pendingCount() {
        return pending.size();
    }

    private void service(CaptureRequest request) {
        if (request.kind() == CaptureRequest.Kind.surface) {
            serviceSurface(request);
            return;
        }
        try (FrameCapture frame = FrameCapture.grab()) {
            if (frame == null) {
                logger.warn("[uitest] capture {} / {} skipped: no render target", request.scenario(), request.label());
                return;
            }
            if (request.kind() == CaptureRequest.Kind.element) {
                captureElement(request, frame);
            } else {
                write(request, frame.image(), null);
            }
        } catch (IOException | RuntimeException e) {
            logger.warn("[uitest] capture {} / {} failed: {}", request.scenario(), request.label(), e.toString());
        }
    }

    /**
     * Reads the request's surface and writes it; a surface that cannot be resolved, or that has
     * nothing on it yet, is logged and dropped like every other skipped capture.
     */
    private void serviceSurface(CaptureRequest request) {
        Supplier<?> supplier = request.surface();
        Object surface = supplier == null ? null : supplier.get();
        NativeImage image = null;
        try {
            image = SurfaceCapture.grab(surface);
            if (image == null) {
                logger.warn(
                    "[uitest] surface capture {} / {} skipped: {} has no readable surface",
                    request.scenario(),
                    request.label(),
                    surface == null ? "the supplier yielded nothing" : surface.getClass().getName()
                );
                return;
            }
            write(request, image, null);
        } catch (IOException | RuntimeException e) {
            logger.warn("[uitest] surface capture {} / {} failed: {}", request.scenario(), request.label(), e);
        } finally {
            if (image != null) {
                image.close();
            }
        }
    }

    private void captureElement(CaptureRequest request, FrameCapture frame) throws IOException {
        Widget widget = request.widget();
        if (widget == null || !widget.lifecycle().mounted()) {
            logger.warn(
                "[uitest] capture {} / {} skipped: the element is not mounted",
                request.scenario(),
                request.label()
            );
            return;
        }
        Rect bounds = widget.absoluteBounds();
        try (NativeImage cropped = frame.crop(bounds, FrameCapture.elementPaddingGui)) {
            if (cropped == null) {
                logger.warn(
                    "[uitest] capture {} / {} skipped: the element is entirely off screen",
                    request.scenario(),
                    request.label()
                );
                return;
            }
            write(request, cropped, elementPath(widget));
        }
    }

    private void write(CaptureRequest request, NativeImage image, @Nullable String elementPath) throws IOException {
        String relative = relativePath(request, elementPath);
        boolean suspect = FrameCapture.write(image, outDir.resolve(relative));
        if (suspect) {
            logger.warn("[uitest] capture {} is a single flat colour - wrong framebuffer?", relative);
        }
        CaptureSink currentSink = sink;
        if (currentSink != null) {
            currentSink.onCapture(
                request.scenario(),
                kindOf(request.kind()),
                request.label(),
                request.stepIndex(),
                relative,
                suspect
            );
        }
    }

    /** The report spelling of a capture kind, matching {@link dev.vfyjxf.cloudlib.uitest.api.CaptureRef}. */
    static String kindOf(CaptureRequest.Kind kind) {
        return switch (kind) {
            case element -> "ELEMENT";
            case surface -> "SURFACE";
            case sequence -> "SEQUENCE";
            case full -> "FULL";
        };
    }

    /**
     * {@code <scenario>/<step index zero padded>_<label>[__<element slug>].png}.
     *
     * <p>A sequence frame carries no step prefix: its label already ends in the frame's index, and the
     * whole run has to be listable as one glob.
     */
    private static String relativePath(CaptureRequest request, @Nullable String elementPath) {
        String directory = screenshotsDirectory + "/" + sanitize(request.scenario()) + "/";
        if (request.kind() == CaptureRequest.Kind.sequence) {
            return directory + sanitize(request.label()) + ".png";
        }
        String file = String.format("%02d_%s", request.stepIndex(), sanitize(request.label()));
        if (elementPath != null) {
            file += "__" + sanitize(elementPath);
        }
        return directory + file + ".png";
    }

    /**
     * A stable structural path to a widget: the inspection type name of every node from the root
     * down, with its index among its parent's children. Stable enough to resolve a capture in the
     * report back to the widget that produced it.
     */
    public static String elementPath(Widget widget) {
        StringBuilder builder = new StringBuilder();
        WidgetPath path = widget.path();
        for (int i = 0; i < path.size(); i++) {
            Widget node = path.get(i);
            if (i > 0) {
                builder.append('.');
            }
            builder.append(node.inspectionTypeName());
            CompositeWidget<? extends Widget> parent = node.parent();
            if (parent != null) {
                builder.append('#').append(parent.children().indexOf(node));
            }
        }
        return builder.toString();
    }

    static String sanitize(String raw) {
        return raw.replaceAll("[^A-Za-z0-9._-]+", "_");
    }
}
