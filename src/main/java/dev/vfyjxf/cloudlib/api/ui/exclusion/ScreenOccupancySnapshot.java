package dev.vfyjxf.cloudlib.api.ui.exclusion;

import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.base.UiViewportScale;
import dev.vfyjxf.cloudlib.api.ui.inworld.space.OccupancyBitmap;
import dev.vfyjxf.cloudlib.api.ui.overlay.ScreenBoundsResolver;
import net.minecraft.client.renderer.Rect2i;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Immutable snapshot of screen regions occupied by other UIs in vanilla GUI-scaled coordinates
 * ({@code mcGuiPx}, top-left origin, y down).
 */
public final class ScreenOccupancySnapshot {

    public enum Source {
        empty, fallback, stencilGpu
    }

    private final long version;
    private final Source source;
    private final int screenWidth;
    private final int screenHeight;
    private final int cellSize;
    private final int baselineLevel;
    private final OccupancyBitmap bitmap;
    private final @Nullable Supplier<List<Rect>> rectsSupplier;
    private volatile @Nullable List<Rect> rects;
    private volatile @Nullable List<Rect2i> rect2is;
    private final @Nullable Rect regionOfInterest;

    public ScreenOccupancySnapshot(
        long version,
        Source source,
        int screenWidth,
        int screenHeight,
        int cellSize,
        int baselineLevel,
        OccupancyBitmap bitmap,
        List<Rect> rects,
        @Nullable Rect regionOfInterest
    ) {
        this.version = version;
        this.source = Objects.requireNonNull(source, "source");
        this.screenWidth = Math.max(1, screenWidth);
        this.screenHeight = Math.max(1, screenHeight);
        this.cellSize = Math.max(1, cellSize);
        this.baselineLevel = Math.max(0, baselineLevel);
        this.bitmap = Objects.requireNonNull(bitmap, "bitmap");
        this.rectsSupplier = null;
        this.rects = List.copyOf(rects);
        this.rect2is = null;
        this.regionOfInterest = regionOfInterest;
    }

    public ScreenOccupancySnapshot(
        long version,
        Source source,
        int screenWidth,
        int screenHeight,
        int cellSize,
        int baselineLevel,
        OccupancyBitmap bitmap,
        Supplier<List<Rect>> rectsSupplier,
        @Nullable Rect regionOfInterest
    ) {
        this.version = version;
        this.source = Objects.requireNonNull(source, "source");
        this.screenWidth = Math.max(1, screenWidth);
        this.screenHeight = Math.max(1, screenHeight);
        this.cellSize = Math.max(1, cellSize);
        this.baselineLevel = Math.max(0, baselineLevel);
        this.bitmap = Objects.requireNonNull(bitmap, "bitmap");
        this.rectsSupplier = Objects.requireNonNull(rectsSupplier, "rectsSupplier");
        this.rects = null;
        this.rect2is = null;
        this.regionOfInterest = regionOfInterest;
    }

    public static ScreenOccupancySnapshot empty(int screenWidth, int screenHeight, int cellSize) {
        int safeW = Math.max(1, screenWidth);
        int safeH = Math.max(1, screenHeight);
        int safeCell = Math.max(1, cellSize);
        return new ScreenOccupancySnapshot(
            0L,
            Source.empty,
            safeW,
            safeH,
            safeCell,
            0,
            new OccupancyBitmap(safeW, safeH, safeCell),
            List.of(),
            null
        );
    }

    public long version() {
        return version;
    }

    public Source source() {
        return source;
    }

    public boolean hasStencilData() {
        return source == Source.stencilGpu;
    }

    public boolean isEmpty() {
        return rects().isEmpty();
    }

    public int screenWidth() {
        return screenWidth;
    }

    public int screenHeight() {
        return screenHeight;
    }

    public int cellSize() {
        return cellSize;
    }

    /**
     * Detected fullscreen backdrop stencil baseline subtracted during decoding
     * ({@code 0} when backgrounds were cleanly gated, {@code >= 1} if a modded screen drew an
     * un-gated fullscreen backdrop).
     */
    public int baselineLevel() {
        return baselineLevel;
    }

    public OccupancyBitmap bitmap() {
        return bitmap;
    }

    /**
     * Occupied rectangles in vanilla {@code mcGuiPx} coordinates.
     */
    public List<Rect> rects() {
        List<Rect> cached = rects;
        if (cached != null) {
            return cached;
        }
        Supplier<List<Rect>> supplier = rectsSupplier;
        List<Rect> resolved = supplier == null ? List.of() : List.copyOf(supplier.get());
        rects = resolved;
        return resolved;
    }

    /**
     * Occupied rectangles as Minecraft {@link Rect2i} instances in vanilla {@code mcGuiPx} coordinates.
     */
    public List<Rect2i> rect2is() {
        List<Rect2i> cached = rect2is;
        if (cached != null) {
            return cached;
        }
        List<Rect2i> resolved = toRect2is(rects());
        rect2is = resolved;
        return resolved;
    }

    public @Nullable Rect regionOfInterest() {
        return regionOfInterest;
    }

    /**
     * Converts this snapshot's occupied rectangles into a CloudLib scene's logical {@code uiDp} space.
     */
    public List<Rect> rectsInScale(UiViewportScale scale) {
        Objects.requireNonNull(scale, "scale");
        List<Rect> current = rects();
        if (current.isEmpty() || scale.isIdentity()) {
            return current;
        }
        List<Rect> converted = new ArrayList<>(current.size());
        for (Rect rect : current) {
            Rect2i logical = ScreenBoundsResolver.toLogical(
                new Rect2i(rect.x(), rect.y(), rect.width(), rect.height()),
                scale
            );
            converted.add(new Rect(logical.getX(), logical.getY(), logical.getWidth(), logical.getHeight()));
        }
        return List.copyOf(converted);
    }

    /**
     * Converts this snapshot's occupied rectangles as {@link Rect2i} into a scene's logical {@code uiDp} space.
     */
    public List<Rect2i> rect2isInScale(UiViewportScale scale) {
        Objects.requireNonNull(scale, "scale");
        List<Rect2i> current = rect2is();
        if (current.isEmpty() || scale.isIdentity()) {
            return current;
        }
        List<Rect2i> converted = new ArrayList<>(current.size());
        for (Rect2i rect : current) {
            converted.add(ScreenBoundsResolver.toLogical(rect, scale));
        }
        return List.copyOf(converted);
    }

    /**
     * Returns a derived snapshot whose rectangles are clipped to {@code roi} in {@code mcGuiPx}.
     */
    public ScreenOccupancySnapshot cropped(@Nullable Rect roi) {
        List<Rect> current = rects();
        if (roi == null || current.isEmpty()) {
            return this;
        }
        List<Rect> clipped = new ArrayList<>(current.size());
        for (Rect rect : current) {
            Rect inter = rect.intersection(roi);
            if (inter.width() > 0 && inter.height() > 0) {
                clipped.add(inter);
            }
        }
        return new ScreenOccupancySnapshot(
            version,
            source,
            screenWidth,
            screenHeight,
            cellSize,
            baselineLevel,
            bitmap,
            clipped,
            roi
        );
    }

    /**
     * Returns occupied rectangles with {@code excludedRect} carved out (split into non-overlapping
     * leftover strips), useful as defense-in-depth self-subtraction for a consumer widget.
     */
    public List<Rect> without(@Nullable Rect excludedRect) {
        List<Rect> current = rects();
        if (excludedRect == null || excludedRect.width() <= 0 || excludedRect.height() <= 0 || current.isEmpty()) {
            return current;
        }
        List<Rect> result = new ArrayList<>(current.size());
        for (Rect rect : current) {
            if (!rect.intersects(excludedRect)) {
                result.add(rect);
                continue;
            }
            subtractRect(rect, excludedRect, result);
        }
        return List.copyOf(result);
    }

    private static void subtractRect(Rect source, Rect cut, List<Rect> out) {
        Rect inter = source.intersection(cut);
        if (inter.width() <= 0 || inter.height() <= 0) {
            out.add(source);
            return;
        }
        if (inter.y() > source.y()) {
            out.add(new Rect(source.x(), source.y(), source.width(), inter.y() - source.y()));
        }
        if (inter.bottom() < source.bottom()) {
            out.add(new Rect(source.x(), inter.bottom(), source.width(), source.bottom() - inter.bottom()));
        }
        if (inter.x() > source.x()) {
            out.add(new Rect(source.x(), inter.y(), inter.x() - source.x(), inter.height()));
        }
        if (inter.right() < source.right()) {
            out.add(new Rect(inter.right(), inter.y(), source.right() - inter.right(), inter.height()));
        }
    }

    private static List<Rect2i> toRect2is(List<Rect> source) {
        if (source.isEmpty()) {
            return List.of();
        }
        List<Rect2i> list = new ArrayList<>(source.size());
        for (Rect rect : source) {
            list.add(new Rect2i(rect.x(), rect.y(), rect.width(), rect.height()));
        }
        return List.copyOf(list);
    }
}
