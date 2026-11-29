package dev.vfyjxf.cloudlib.api.ui.overlay;

import dev.vfyjxf.cloudlib.api.ui.base.UiViewportScale;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeUpdateListener;
import net.minecraft.client.renderer.Rect2i;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Resolves the primary GUI frame bounds of active Minecraft or modded {@link Screen}s without mixins,
 * and computes conflict-free outer-edge attachment placements for floating tabs, handles, or sidebars.
 *
 * <p>Out of the box this recognizes {@link AbstractContainerScreen} (including vanilla Recipe Book width when
 * open via {@link RecipeUpdateListener} and Creative Inventory tab chrome), and supports external screen
 * providers (such as JEI's {@code IGuiProperties}) via {@link #registerProvider(Provider)}.
 */
public final class ScreenBoundsResolver {

    /**
     * Vanilla Recipe Book panel width (147px) plus gap (4px) to the left of the container GUI.
     */
    public static final int vanillaRecipeBookLeftSpan = 151;
    /**
     * Creative Inventory top/bottom tab strip height (28px).
     */
    public static final int creativeTabStripHeight = 28;

    private static final CopyOnWriteArrayList<Provider> providers = new CopyOnWriteArrayList<>();

    private ScreenBoundsResolver() {}

    public enum Edge {
        left, right, top, bottom;

        public Edge opposite() {
            return switch (this) {
                case left -> right;
                case right -> left;
                case top -> bottom;
                case bottom -> top;
            };
        }
    }

    /**
     * Resolved attachment rectangle and final edge (after optional auto-flip on collision/overflow).
     */
    public record AttachedPlacement(Rect2i bounds, Edge edge) {}

    /**
     * SPI allowing integrations (e.g. JEI, REI, EMI, or custom modded screens) to report the primary
     * GUI bounds of screens that do not extend {@link AbstractContainerScreen}.
     */
    @FunctionalInterface
    public interface Provider {
        Optional<Rect2i> resolveVanillaBounds(Screen screen);
    }

    public static void registerProvider(Provider provider) {
        Objects.requireNonNull(provider, "provider");
        providers.addIfAbsent(provider);
    }

    public static void unregisterProvider(Provider provider) {
        providers.remove(provider);
    }

    /**
     * Resolves the active screen's primary GUI rectangle in Minecraft's vanilla GUI coordinate space.
     */
    public static Optional<Rect2i> resolveVanilla(@Nullable Screen screen) {
        if (screen == null) {
            return Optional.empty();
        }
        if (screen instanceof AbstractContainerScreen<?> container) {
            int left = container.getGuiLeft();
            int top = container.getGuiTop();
            int width = container.getXSize();
            int height = container.getYSize();
            if (width > 0 && height > 0) {
                if (screen instanceof RecipeUpdateListener listener) {
                    try {
                        if (listener.getRecipeBookComponent().isVisible()) {
                            int extraLeft = Math.min(left, vanillaRecipeBookLeftSpan);
                            left -= extraLeft;
                            width += extraLeft;
                        }
                    } catch (RuntimeException ignored) {
                        // Ignore uninitialized recipe book in synthetic/headless screens.
                    }
                }
                return Optional.of(new Rect2i(left, top, width, height));
            }
        }
        for (Provider provider : providers) {
            try {
                Optional<Rect2i> resolved = provider.resolveVanillaBounds(screen);
                if (resolved.isPresent() && isValid(resolved.get())) {
                    return resolved;
                }
            } catch (RuntimeException | LinkageError ignored) {
                // Keep resolver resilient against optional mod provider errors.
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves the active screen's primary GUI rectangle converted into a {@link UiViewportScale}'s logical space.
     */
    public static Optional<Rect2i> resolveLogical(@Nullable Screen screen, UiViewportScale scale) {
        Objects.requireNonNull(scale, "scale");
        return resolveVanilla(screen).map(rect -> toLogical(rect, scale));
    }

    /**
     * Converts a vanilla GUI-space rectangle into the given {@link UiViewportScale}'s logical coordinate space.
     */
    public static Rect2i toLogical(Rect2i vanillaRect, UiViewportScale scale) {
        Objects.requireNonNull(vanillaRect, "vanillaRect");
        Objects.requireNonNull(scale, "scale");
        if (scale.isIdentity()) {
            return vanillaRect;
        }
        int x0 = (int) Math.floor(scale.toLogicalX(vanillaRect.getX()));
        int y0 = (int) Math.floor(scale.toLogicalY(vanillaRect.getY()));
        int x1 = (int) Math.ceil(scale.toLogicalX(vanillaRect.getX() + vanillaRect.getWidth()));
        int y1 = (int) Math.ceil(scale.toLogicalY(vanillaRect.getY() + vanillaRect.getHeight()));
        return new Rect2i(x0, y0, Math.max(1, x1 - x0), Math.max(1, y1 - y0));
    }

    /**
     * Returns whether the given screen has creative-mode vertical tab strips above/below the main panel.
     */
    public static boolean hasCreativeTabStrips(@Nullable Screen screen) {
        return screen instanceof CreativeModeInventoryScreen;
    }

    /**
     * Attaches a widget of size {@code (width, height)} flush to an outer edge of {@code guiBounds},
     * automatically flipping to {@code preferredEdge.opposite()} if the preferred edge would clip off-screen
     * or collide with any exclusion rectangle.
     *
     * @param guiBounds       primary GUI frame bounds in the target coordinate space
     * @param preferredEdge   desired outer edge ({@link Edge#left}, {@link Edge#right}, etc.)
     * @param width           attached widget width
     * @param height          attached widget height
     * @param anchorRatio     normalized position along the edge ({@code 0.0} = start, {@code 1.0} = end)
     * @param edgeMargin      inset from the corners of {@code guiBounds} along the edge axis
     * @param overlapPx       optional 1px overlap so the attached tab border merges seamlessly with the GUI border
     * @param viewportWidth   available viewport width
     * @param viewportHeight  available viewport height
     * @param exclusions      optional exclusion areas to avoid colliding with
     */
    public static AttachedPlacement attachToEdge(
        Rect2i guiBounds,
        Edge preferredEdge,
        int width,
        int height,
        float anchorRatio,
        int edgeMargin,
        int overlapPx,
        int viewportWidth,
        int viewportHeight,
        List<Rect2i> exclusions
    ) {
        Objects.requireNonNull(guiBounds, "guiBounds");
        Objects.requireNonNull(preferredEdge, "preferredEdge");
        int safeW = Math.max(1, width);
        int safeH = Math.max(1, height);
        float clampedRatio = Math.max(0f, Math.min(1f, Float.isFinite(anchorRatio) ? anchorRatio : 0.25f));
        List<Rect2i> safeExclusions = exclusions == null ? List.of() : exclusions;

        Rect2i primary = placeOnEdge(
            guiBounds,
            preferredEdge,
            safeW,
            safeH,
            clampedRatio,
            edgeMargin,
            overlapPx,
            viewportWidth,
            viewportHeight
        );
        if (fitsCleanly(primary, viewportWidth, viewportHeight, safeExclusions)) {
            return new AttachedPlacement(primary, preferredEdge);
        }

        Edge fallbackEdge = preferredEdge.opposite();
        Rect2i secondary = placeOnEdge(
            guiBounds,
            fallbackEdge,
            safeW,
            safeH,
            clampedRatio,
            edgeMargin,
            overlapPx,
            viewportWidth,
            viewportHeight
        );
        if (fitsCleanly(secondary, viewportWidth, viewportHeight, safeExclusions)) {
            return new AttachedPlacement(secondary, fallbackEdge);
        }

        // Neither side is completely clear; prefer whichever side stays inside the viewport.
        boolean primaryInViewport = insideViewport(primary, viewportWidth, viewportHeight);
        boolean secondaryInViewport = insideViewport(secondary, viewportWidth, viewportHeight);
        if (!primaryInViewport && secondaryInViewport) {
            return new AttachedPlacement(secondary, fallbackEdge);
        }
        return new AttachedPlacement(clampToViewport(primary, viewportWidth, viewportHeight), preferredEdge);
    }

    private static Rect2i placeOnEdge(
        Rect2i gui,
        Edge edge,
        int width,
        int height,
        float anchorRatio,
        int edgeMargin,
        int overlapPx,
        int viewportWidth,
        int viewportHeight
    ) {
        int margin = Math.max(0, edgeMargin);
        int overlap = Math.max(0, overlapPx);
        return switch (edge) {
            case left -> {
                int x = gui.getX() - width + overlap;
                int y = interpolateAlongAxis(gui.getY(), gui.getHeight(), height, anchorRatio, margin, viewportHeight);
                yield new Rect2i(x, y, width, height);
            }
            case right -> {
                int x = gui.getX() + gui.getWidth() - overlap;
                int y = interpolateAlongAxis(gui.getY(), gui.getHeight(), height, anchorRatio, margin, viewportHeight);
                yield new Rect2i(x, y, width, height);
            }
            case top -> {
                int x = interpolateAlongAxis(gui.getX(), gui.getWidth(), width, anchorRatio, margin, viewportWidth);
                int y = gui.getY() - height + overlap;
                yield new Rect2i(x, y, width, height);
            }
            case bottom -> {
                int x = interpolateAlongAxis(gui.getX(), gui.getWidth(), width, anchorRatio, margin, viewportWidth);
                int y = gui.getY() + gui.getHeight() - overlap;
                yield new Rect2i(x, y, width, height);
            }
        };
    }

    private static int interpolateAlongAxis(
        int guiStart,
        int guiSpan,
        int widgetSpan,
        float anchorRatio,
        int margin,
        int viewportSpan
    ) {
        int minPos = guiStart + margin;
        int maxPos = guiStart + guiSpan - widgetSpan - margin;
        int pos;
        if (maxPos <= minPos) {
            pos = guiStart + (guiSpan - widgetSpan) / 2;
        } else {
            pos = Math.round(minPos + (maxPos - minPos) * anchorRatio);
        }
        int maxViewport = Math.max(2, viewportSpan - widgetSpan - 2);
        return Math.max(2, Math.min(pos, maxViewport));
    }

    private static boolean fitsCleanly(Rect2i rect, int viewportWidth, int viewportHeight, List<Rect2i> exclusions) {
        if (!insideViewport(rect, viewportWidth, viewportHeight)) {
            return false;
        }
        for (Rect2i ex : exclusions) {
            if (ex != null && intersects(rect, ex)) {
                return false;
            }
        }
        return true;
    }

    private static boolean insideViewport(Rect2i rect, int viewportWidth, int viewportHeight) {
        return rect.getX() >= 0
                && rect.getY() >= 0
                && rect.getX() + rect.getWidth() <= viewportWidth
                && rect.getY() + rect.getHeight() <= viewportHeight;
    }

    private static Rect2i clampToViewport(Rect2i rect, int viewportWidth, int viewportHeight) {
        int maxX = Math.max(0, viewportWidth - rect.getWidth());
        int maxY = Math.max(0, viewportHeight - rect.getHeight());
        return new Rect2i(
            Math.max(0, Math.min(rect.getX(), maxX)),
            Math.max(0, Math.min(rect.getY(), maxY)),
            rect.getWidth(),
            rect.getHeight()
        );
    }

    public static boolean intersects(Rect2i a, Rect2i b) {
        return a.getX() < b.getX() + b.getWidth()
                && a.getX() + a.getWidth() > b.getX()
                && a.getY() < b.getY() + b.getHeight()
                && a.getY() + a.getHeight() > b.getY();
    }

    private static boolean isValid(@Nullable Rect2i rect) {
        return rect != null && rect.getWidth() > 0 && rect.getHeight() > 0;
    }
}
