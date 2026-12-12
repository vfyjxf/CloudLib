package dev.vfyjxf.cloudlib.ui.overlay;

import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.base.UiDensityPolicy;
import dev.vfyjxf.cloudlib.api.ui.base.UiViewportScale;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenExclusionLease;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenExclusionQuery;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenRegionSensor;
import dev.vfyjxf.cloudlib.api.ui.overlay.OverlayContext;
import dev.vfyjxf.cloudlib.api.ui.overlay.OverlayEntry;
import dev.vfyjxf.cloudlib.api.ui.overlay.OverlayScope;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Matches overlay entries against screens and manages overlay widget lifecycles.
 */
public final class OverlayManager {

    private static final Logger log = LoggerFactory.getLogger(OverlayManager.class);

    private final Collection<OverlayEntry<?>> entries;
    private final Function<@Nullable Screen, OverlayContext> contextFactory;
    private final List<OverlayRuntime<?>> activeOverlays = new ArrayList<>();

    /**
     * Creates a manager whose contexts are built from the running client.
     *
     * @throws IllegalStateException when a context is requested before the Minecraft client is initialized
     */
    public OverlayManager(Collection<OverlayEntry<?>> entries) {
        this(entries, OverlayManager::buildDefaultContext);
    }

    OverlayManager(Collection<OverlayEntry<?>> entries, Function<@Nullable Screen, OverlayContext> contextFactory) {
        this.entries = Objects.requireNonNull(entries, "entries");
        this.contextFactory = Objects.requireNonNull(contextFactory, "contextFactory");
    }

    public Collection<OverlayEntry<?>> entries() {
        return entries;
    }

    /**
     * Match entries against the given screen/context, create widgets, and add them to the target group.
     *
     * @return attached runtimes — caller should keep these for later {@link #detachOverlays}
     */
    public List<OverlayRuntime<?>> attachOverlays(
        @Nullable Screen screen,
        OverlayContext context,
        WidgetGroup<Widget> group
    ) {
        return attachOverlays(screen, context, group, ignored -> true);
    }

    /**
     * Evaluates matching overlay providers first and only invokes {@code groupSupplier} (creating and
     * mounting a {@link dev.vfyjxf.cloudlib.api.ui.base.Scene}) when at least one overlay actually
     * produces a widget for {@code screen}. Eliminates empty Scene allocations on unrelated screens.
     */
    public List<OverlayRuntime<?>> attachOverlaysLazily(
        @Nullable Screen screen,
        OverlayContext context,
        Supplier<WidgetGroup<Widget>> groupSupplier,
        Predicate<OverlayEntry<?>> filter
    ) {
        Objects.requireNonNull(groupSupplier, "groupSupplier");
        Objects.requireNonNull(filter, "filter");
        record PendingAttach(OverlayEntry<?> entry, Widget widget) {}
        List<PendingAttach> pending = null;
        for (OverlayEntry<?> entry : entries) {
            if ((entry.scope() != OverlayScope.screen && entry.scope() != OverlayScope.global)
                    || !filter.test(entry)) {
                continue;
            }
            try {
                Widget widget = entry.provider().create(context);
                if (widget != null) {
                    if (pending == null) {
                        pending = new ArrayList<>(2);
                    }
                    pending.add(new PendingAttach(entry, widget));
                }
            } catch (Exception e) {
                log.warn(
                    "Failed to create overlay entry: id={}, scope={}, screen={}",
                    entry.id(),
                    entry.scope(),
                    screen == null ? "null" : screen.getClass().getName(),
                    e
                );
            }
        }
        if (pending == null || pending.isEmpty()) {
            return List.of();
        }
        WidgetGroup<Widget> group = groupSupplier.get();
        var attached = new ArrayList<OverlayRuntime<?>>(pending.size());
        for (PendingAttach item : pending) {
            OverlayRuntime<?> runtime = attachPending(item.entry(), item.widget(), context, group);
            attached.add(runtime);
            activeOverlays.add(runtime);
        }
        return List.copyOf(attached);
    }

    @SuppressWarnings("unchecked")
    private <T extends Widget> OverlayRuntime<T> attachPending(
        OverlayEntry<T> entry,
        Widget rawWidget,
        OverlayContext context,
        WidgetGroup<Widget> group
    ) {
        T widget = (T) rawWidget;
        group.addWidget(widget);
        ScreenExclusionLease lease = null;
        ScreenExclusionQuery exclusionQuery = entry.screenExclusionQuery();
        if (exclusionQuery != null) {
            Screen hostScreen = context.screen();
            ScreenExclusionQuery scopedQuery = hostScreen != null
                    ? exclusionQuery.toBuilder().screenFilter(s -> s == hostScreen && exclusionQuery.matches(s)).build()
                    : exclusionQuery;
            lease = ScreenRegionSensor.instance().acquire(scopedQuery);
        }
        return new OverlayRuntime<>(entry, widget, lease);
    }

    public List<OverlayRuntime<?>> attachOverlays(
        @Nullable Screen screen,
        OverlayContext context,
        WidgetGroup<Widget> group,
        Predicate<OverlayEntry<?>> filter
    ) {
        Objects.requireNonNull(filter, "filter");
        var attached = new ArrayList<OverlayRuntime<?>>();
        for (OverlayEntry<?> entry : entries) {
            if (!filter.test(entry)) {
                continue;
            }
            try {
                var runtime = tryAttach(entry, context, group);
                if (runtime != null) {
                    attached.add(runtime);
                    activeOverlays.add(runtime);
                }
            } catch (Exception e) {
                log.warn(
                    "Failed to attach overlay entry: id={}, scope={}, screen={}",
                    entry.id(),
                    entry.scope(),
                    screen == null ? "null" : screen.getClass().getName(),
                    e
                );
            }
        }
        return List.copyOf(attached);
    }

    private <T extends Widget> @Nullable OverlayRuntime<T> tryAttach(
        OverlayEntry<T> entry,
        OverlayContext context,
        WidgetGroup<Widget> group
    ) {
        if (entry.scope() != OverlayScope.screen && entry.scope() != OverlayScope.global) {
            return null;
        }
        T widget = entry.provider().create(context);
        if (widget == null) {
            return null;
        }
        group.addWidget(widget);
        ScreenExclusionLease lease = null;
        ScreenExclusionQuery exclusionQuery = entry.screenExclusionQuery();
        if (exclusionQuery != null) {
            Screen hostScreen = context.screen();
            ScreenExclusionQuery scopedQuery = hostScreen != null
                    ? exclusionQuery.toBuilder().screenFilter(s -> s == hostScreen && exclusionQuery.matches(s)).build()
                    : exclusionQuery;
            lease = ScreenRegionSensor.instance().acquire(scopedQuery);
        }
        return new OverlayRuntime<>(entry, widget, lease);
    }

    /**
     * Remove previously attached overlays from the group.
     */
    public void detachOverlays(List<OverlayRuntime<?>> runtimes, WidgetGroup<Widget> group) {
        for (OverlayRuntime<?> runtime : runtimes) {
            runtime.closeExclusionLease();
            group.remove(runtime.widget());
        }
        activeOverlays.removeAll(runtimes);
    }

    /**
     * Replace the previously attached overlays with a fresh evaluation against the given context.
     */
    public List<OverlayRuntime<?>> refreshOverlays(
        @Nullable Screen screen,
        OverlayContext context,
        WidgetGroup<Widget> group,
        List<OverlayRuntime<?>> currentRuntimes
    ) {
        return refreshOverlays(screen, context, group, currentRuntimes, ignored -> true);
    }

    public List<OverlayRuntime<?>> refreshOverlays(
        @Nullable Screen screen,
        OverlayContext context,
        WidgetGroup<Widget> group,
        List<OverlayRuntime<?>> currentRuntimes,
        Predicate<OverlayEntry<?>> filter
    ) {
        detachOverlays(currentRuntimes, group);
        return attachOverlays(screen, context, group, filter);
    }

    public List<OverlayRuntime<?>> refreshOverlays(
        @Nullable Screen screen,
        WidgetGroup<Widget> group,
        List<OverlayRuntime<?>> currentRuntimes
    ) {
        return refreshOverlays(screen, createContext(screen), group, currentRuntimes);
    }

    public OverlayContext createContext(@Nullable Screen screen) {
        return contextFactory.apply(screen);
    }

    public OverlayContext createContext(@Nullable Screen screen, UiViewportScale viewportScale) {
        OverlayContext base = contextFactory.apply(screen);
        if (viewportScale.isIdentity()) {
            return base;
        }
        return new OverlayContext(
            base.screen(),
            base.minecraft(),
            viewportScale.logicalWidth(),
            viewportScale.logicalHeight(),
            viewportScale.effectiveDensity()
        );
    }

    /**
     * Builds a context from the running client.
     *
     * @throws IllegalStateException when the Minecraft client is not initialized
     */
    private static OverlayContext buildDefaultContext(@Nullable Screen screen) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            throw new IllegalStateException("Cannot build overlay context: Minecraft client is not initialized");
        }
        if (screen instanceof BasicScreen basicScreen) {
            var scale = basicScreen.viewportScale();
            return new OverlayContext(
                screen,
                minecraft,
                scale.logicalWidth(),
                scale.logicalHeight(),
                scale.effectiveDensity()
            );
        }
        var window = minecraft.getWindow();
        return new OverlayContext(
            screen,
            minecraft,
            window.getGuiScaledWidth(),
            window.getGuiScaledHeight(),
            window.getGuiScale()
        );
    }

    public List<Rect2i> exclusionAreas(@Nullable Screen screen) {
        if (activeOverlays.isEmpty()) {
            return List.of();
        }
        OverlayContext baseContext = contextFactory.apply(screen);
        List<Rect2i> areas = new ArrayList<>();
        for (OverlayRuntime<?> runtime : activeOverlays) {
            if (screen instanceof BasicScreen basicScreen) {
                UiViewportScale scale = basicScreen.viewportScale();
                for (Rect2i area : runtime.exclusionAreas(baseContext)) {
                    areas.add(scale.toMcGuiRect(area));
                }
            } else {
                UiDensityPolicy policy = runtime.entry().densityPolicy();
                if (!policy.followsVanilla()) {
                    UiViewportScale scale = UiViewportScale.resolveWindow(policy, baseContext.width(), baseContext.height());
                    OverlayContext scaledCtx = createContext(screen, scale);
                    for (Rect2i area : runtime.exclusionAreas(scaledCtx)) {
                        areas.add(scale.toMcGuiRect(area));
                    }
                } else {
                    areas.addAll(runtime.exclusionAreas(baseContext));
                }
            }
        }
        return List.copyOf(areas);
    }
}
