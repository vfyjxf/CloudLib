package dev.vfyjxf.cloudlib.api.ui.exclusion;

import dev.vfyjxf.cloudlib.api.math.Pos;
import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.SceneContext;
import dev.vfyjxf.cloudlib.api.ui.base.UiViewportScale;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.host.ScreenSceneHost;
import dev.vfyjxf.cloudlib.api.ui.effect.Effect;
import dev.vfyjxf.cloudlib.api.ui.event.WidgetEvent;
import net.minecraft.client.gui.screens.Screen;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Widget-scoped opt-in {@link Effect} that enables stencil-based screen exclusion sensing only
 * while the target widget is mounted.
 * <p>
 * When applied:
 * <ul>
 *   <li>Marks the target widget {@link StencilParticipation#ignore} (unless configured otherwise)
 *       so its own rendered pixels never pollute detected obstacles.</li>
 *   <li>Acquires a {@link ScreenExclusionLease} on mount and automatically closes it via
 *       {@code handle.onCleanup(...)} on unmount/destroy.</li>
 *   <li>Optionally marks the widget dirty in the layout tree and invokes a callback whenever the
 *       stabilized exclusion snapshot version changes.</li>
 * </ul>
 */
public final class ScreenExclusionEffect implements Effect {

    private final ScreenExclusionQuery query;
    private final Consumer<ScreenOccupancySnapshot> onUpdate;
    private final boolean ignoreSelfStencil;
    private final boolean markLayoutDirtyOnUpdate;

    private @Nullable Widget targetWidget;
    private @Nullable Scene mountedScene;
    private @Nullable ScreenExclusionLease activeLease;
    private @Nullable ScreenOccupancySnapshot latestSnapshot;

    public static ScreenExclusionEffect of(ScreenExclusionQuery query, Consumer<ScreenOccupancySnapshot> onUpdate) {
        return new ScreenExclusionEffect(query, onUpdate, true, true);
    }

    public static ScreenExclusionEffect of(Consumer<ScreenOccupancySnapshot> onUpdate) {
        return of(ScreenExclusionQuery.defaults(), onUpdate);
    }

    public static ScreenExclusionEffect of(ScreenExclusionQuery query) {
        return new ScreenExclusionEffect(query, ignored -> {}, true, true);
    }

    private ScreenExclusionEffect(
        ScreenExclusionQuery query,
        Consumer<ScreenOccupancySnapshot> onUpdate,
        boolean ignoreSelfStencil,
        boolean markLayoutDirtyOnUpdate
    ) {
        this.query = Objects.requireNonNull(query, "query");
        this.onUpdate = Objects.requireNonNull(onUpdate, "onUpdate");
        this.ignoreSelfStencil = ignoreSelfStencil;
        this.markLayoutDirtyOnUpdate = markLayoutDirtyOnUpdate;
    }

    public ScreenExclusionEffect ignoreSelfStencil(boolean ignore) {
        return new ScreenExclusionEffect(query, onUpdate, ignore, markLayoutDirtyOnUpdate);
    }

    public ScreenExclusionEffect markLayoutDirtyOnUpdate(boolean markDirty) {
        return new ScreenExclusionEffect(query, onUpdate, ignoreSelfStencil, markDirty);
    }

    public Optional<ScreenOccupancySnapshot> latest() {
        if (latestSnapshot != null) {
            return Optional.of(latestSnapshot);
        }
        ScreenExclusionLease lease = activeLease;
        return lease == null ? Optional.empty() : lease.latest();
    }

    /**
     * Returns the latest sensed exclusion rectangles converted into the mounted scene's logical
     * coordinate space ({@code uiDp}), optionally subtracting this widget's own bounds when
     * {@link ScreenExclusionQuery#subtractSelfBounds()} is enabled.
     */
    public List<Rect> latestRectsInSceneSpace() {
        ScreenOccupancySnapshot snapshot = latest().orElse(null);
        Scene scene = mountedScene;
        if (snapshot == null || snapshot.isEmpty()) {
            return List.of();
        }
        UiViewportScale scale = scene != null ? scene.viewportScale() : null;
        List<Rect> rects = scale != null ? snapshot.rectsInScale(scale) : snapshot.rects();
        Widget widget = targetWidget;
        if (query.subtractSelfBounds() && widget != null && widget.width() > 0 && widget.height() > 0) {
            Pos pos = widget.absolutePos();
            Rect selfRect = new Rect(pos.x(), pos.y(), widget.width(), widget.height());
            ScreenOccupancySnapshot temp = new ScreenOccupancySnapshot(
                snapshot.version(),
                snapshot.source(),
                snapshot.screenWidth(),
                snapshot.screenHeight(),
                snapshot.cellSize(),
                snapshot.baselineLevel(),
                snapshot.bitmap(),
                rects,
                snapshot.regionOfInterest()
            );
            return temp.without(selfRect);
        }
        return rects;
    }

    public void invalidate() {
        ScreenExclusionLease lease = activeLease;
        if (lease != null) {
            lease.invalidate();
        }
    }

    @Override
    public void apply(Widget widget) {
        Objects.requireNonNull(widget, "widget");
        this.targetWidget = widget;
        if (ignoreSelfStencil) {
            widget.setStencilParticipation(StencilParticipation.ignore);
        }
        widget.onEvent(WidgetEvent.onMount, (scene, context, handle) -> {
            Screen hostScreen = resolveHostScreen(context);
            ScreenExclusionQuery scopedQuery = hostScreen != null
                    ? query.toBuilder().screenFilter(s -> s == hostScreen && query.matches(s)).build()
                    : query;
            this.mountedScene = scene;
            ScreenExclusionLease lease = ScreenRegionSensor.instance().acquire(scopedQuery, snapshot -> {
                this.latestSnapshot = snapshot;
                if (widget.shouldRender()) {
                    if (markLayoutDirtyOnUpdate && widget.lifecycle().mounted()) {
                        scene.layoutTree().markDirty(widget.nodeId());
                    }
                    onUpdate.accept(snapshot);
                }
            });
            this.activeLease = lease;
            handle.onCleanup(() -> {
                lease.close();
                if (this.activeLease == lease) {
                    this.activeLease = null;
                }
                if (this.mountedScene == scene) {
                    this.mountedScene = null;
                }
                this.latestSnapshot = null;
            });
        });
    }

    private static @Nullable Screen resolveHostScreen(SceneContext context) {
        if (context.host() instanceof ScreenSceneHost screenHost) {
            return screenHost.screen();
        }
        try {
            return context.currentScreen();
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
