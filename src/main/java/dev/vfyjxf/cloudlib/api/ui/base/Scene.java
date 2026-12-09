package dev.vfyjxf.cloudlib.api.ui.base;

import dev.vfyjxf.cloudlib.api.event.EventDefinition;
import dev.vfyjxf.cloudlib.api.event.EventDispatch;
import dev.vfyjxf.cloudlib.api.event.context.BubbleContext;
import dev.vfyjxf.cloudlib.api.math.FloatPos;
import dev.vfyjxf.cloudlib.api.math.Insets;
import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.performer.PerformerContainer;
import dev.vfyjxf.cloudlib.api.ui.InputContext;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetTree.TraversalControl;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.debug.DebugOverlay;
import dev.vfyjxf.cloudlib.api.ui.event.InputEvents;
import dev.vfyjxf.cloudlib.api.ui.event.WidgetEvent;
import dev.vfyjxf.cloudlib.api.ui.inworld.space.ExclusionContext;
import dev.vfyjxf.cloudlib.api.ui.inworld.space.InworldExclusions;
import dev.vfyjxf.cloudlib.api.ui.inworld.space.LayoutSpace;
import dev.vfyjxf.cloudlib.api.ui.style.StyleEvents;
import dev.vfyjxf.cloudlib.api.ui.style.Theme;
import dev.vfyjxf.cloudlib.api.ui.style.Themes;
import dev.vfyjxf.cloudlib.api.ui.tooltip.PinnedTooltipController;
import dev.vfyjxf.cloudlib.api.ui.tooltip.Tooltip;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import dev.vfyjxf.cloudlib.api.util.MutableLists;
import dev.vfyjxf.cloudlib.debug.DebugConfig;
import dev.vfyjxf.cloudlib.debug.Debugs;
import dev.vfyjxf.cloudlib.internal.ui.style.Cascade;
import dev.vfyjxf.cloudlib.ui.KeyMappings;
import dev.vfyjxf.cloudlib.ui.debug.DebugOverlayImpl;
import dev.vfyjxf.cloudlib.ui.drag.DraggableManager;
import dev.vfyjxf.cloudlib.util.Checks;
import dev.vfyjxf.cloudlib.util.ScreenUtil;
import dev.vfyjxf.taffy.geometry.TaffySize;
import dev.vfyjxf.taffy.style.AvailableSpace;
import dev.vfyjxf.taffy.tree.TaffyTree;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.resources.ResourceLocation;
import org.eclipse.collections.api.list.MutableList;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * UI instance in specific context
 */
public final class Scene {

    public Scene(WidgetGroup<? extends Widget> root) {
        this.root = root;
        this.draggableManager = new DraggableManager(root);
        // Ensure root has a FocusScopeNode as the root focus scope
        FocusNode focusNode = root.focusNode;
        if (focusNode instanceof FocusScopeNode scope) {
            this.rootScope = scope;
        } else {
            FocusScopeNode createdScope = new FocusScopeNode();
            root.setFocusNode(createdScope);
            this.rootScope = createdScope;
        }
    }

    // region tree
    private final WidgetGroup<? extends Widget> root;
    final TaffyTree tree = new TaffyTree();
    private final PathCache pathCache = new PathCache();

    public WidgetGroup<? extends Widget> root() {
        return root;
    }

    private @Nullable UiDensityPolicy densityPolicy;

    /**
     * Sets the per-scene {@link UiDensityPolicy} governing density-independent rendering.
     * Passing {@code null} resets to the host's default policy.
     */
    public Scene setDensityPolicy(@Nullable UiDensityPolicy policy) {
        this.densityPolicy = policy;
        return this;
    }

    /**
     * Returns this scene's active {@link UiDensityPolicy}, falling back to the mounted host's policy
     * or {@link UiDensityPolicy#followVanilla()} when unmounted.
     */
    public UiDensityPolicy densityPolicy() {
        if (densityPolicy != null) {
            return densityPolicy;
        }
        if (context != null) {
            return context.host().densityPolicy();
        }
        return UiDensityPolicy.followVanilla();
    }

    /**
     * Returns the current {@link UiViewportScale} for this scene (from the active {@link UiScaleScope},
     * the mounted {@link SceneHost}, or an identity fallback).
     */
    public UiViewportScale viewportScale() {
        UiViewportScale scoped = UiScaleScope.current();
        if (scoped != null) {
            return scoped;
        }
        if (context != null) {
            return context.host().viewportScale();
        }
        return UiViewportScale.identity(Math.max(1, root.width()), Math.max(1, root.height()), 1.0);
    }
    // endregion

    // region scheduler task

    private final Deque<Runnable> deferredTasks = new ArrayDeque<>();
    private MutableList<Runnable> postLayoutTasks = MutableLists.empty();
    private MutableList<Runnable> postRenderTasks = MutableLists.empty();
    private final MutableList<RecurringTask> perRenderTasks = MutableLists.empty();
    private final Deque<Runnable> nextTickTasks = new ConcurrentLinkedDeque<>();
    private final MutableList<TimedTask> timedTasks = MutableLists.empty();

    /**
     * Creates a cancellation flag and passes the cancel action to the given disposer.
     *
     * @return a supplier that returns {@code true} while the task is active
     */
    private static BooleanSupplier bindDisposer(Consumer<Runnable> disposer) {
        boolean[] active = {true};
        disposer.accept(() -> active[0] = false);
        return () -> active[0];
    }

    private record RecurringTask(Runnable callback, BooleanSupplier active) {
        void runIfActive() {
            if (active.getAsBoolean()) callback.run();
        }

        boolean isCancelled() {
            return !active.getAsBoolean();
        }
    }

    private static final class TimedTask {
        final Runnable callback;
        final BooleanSupplier active;
        final int intervalTicks; // 0 = one-shot, >0 = repeating
        int remainingTicks;

        TimedTask(Runnable callback, BooleanSupplier active, int delayTicks, int intervalTicks) {
            this.callback = callback;
            this.active = active;
            this.remainingTicks = delayTicks;
            this.intervalTicks = intervalTicks;
        }

        boolean isCancelled() {
            return !active.getAsBoolean();
        }
    }

    // region One-shot callbacks

    /**
     * Runs a callback <b>once</b> after the current (or next) frame
     * has finished rendering.
     *
     * <p>The callback executes after all layers are rendered and before widget cleanup,
     * guaranteeing that every widget has its final layout and visual state.</p>
     *
     * <h4>Typical use cases</h4>
     * <ul>
     *   <li>Measuring a widget's computed size/position after first layout</li>
     *   <li>Scrolling to a specific widget once it is visible</li>
     *   <li>Triggering an entrance animation after the first paint</li>
     * </ul>
     *
     * @param task the action to execute
     */
    public void postRender(Runnable task) {
        postRenderTasks.add(task);
    }

    /**
     * Runs a callback <b>once</b> after the current (or next) frame
     * has finished rendering, with a cancel action passed to {@code disposer}.
     *
     * @param task     the action to execute
     * @param disposer receives a {@link Runnable} that cancels this task when invoked;
     *                 typically {@code handle::onCleanup}
     */
    public void postRender(Runnable task, Consumer<Runnable> disposer) {
        var active = bindDisposer(disposer);
        postRenderTasks.add(() -> {
            if (active.getAsBoolean()) task.run();
        });
    }

    /**
     * Runs a callback <b>once</b> after the next layout pass completes
     * (i.e., after widget tree rebuild and Taffy layout finishes).
     *
     * <p>At this point every widget has valid layout information but the frame
     * has not been rendered yet. This is ideal for reading computed positions
     * and sizes without waiting for a full render.</p>
     *
     * <h4>Typical use cases</h4>
     * <ul>
     *   <li>Reading a widget's absolute position after dynamic content changes</li>
     *   <li>Adjusting overlay positions based on the target widget's layout</li>
     *   <li>Validating layout constraints are met (e.g., no overflow)</li>
     * </ul>
     *
     * @param task the action to execute
     */
    public void postLayout(Runnable task) {
        postLayoutTasks.add(task);
    }

    /**
     * Runs a callback <b>once</b> after the next layout pass completes,
     * with a cancel action passed to {@code disposer}.
     *
     * @param task     the action to execute
     * @param disposer receives a {@link Runnable} that cancels this task when invoked
     */
    public void postLayout(Runnable task, Consumer<Runnable> disposer) {
        var active = bindDisposer(disposer);
        postLayoutTasks.add(() -> {
            if (active.getAsBoolean()) task.run();
        });
    }

    /**
     * Defers a task to run at the <b>beginning</b> of the next render frame,
     * before layout and rendering.
     *
     * <p>Deferred tasks are executed in FIFO order and are useful for batching
     * state mutations so that only a single layout/render pass is triggered.
     * Tasks deferred during execution are drained in the same batch
     * (be careful not to create infinite loops).</p>
     *
     * <h4>Typical use cases</h4>
     * <ul>
     *   <li>Batching multiple state changes into a single layout pass</li>
     *   <li>Deferring work that must happen before the next paint</li>
     *   <li>Ensuring a piece of code runs after the current event handler completes
     *       but before the frame is built</li>
     * </ul>
     *
     * @param task the action to execute
     */
    public void defer(Runnable task) {
        deferredTasks.addLast(task);
    }

    /**
     * Runs a callback <b>once</b> at the start of the next game tick.
     *
     * <p>In Minecraft, ticks run at a fixed 20 Hz rate. This is useful for
     * deferring mutations that should not happen during the current event
     * dispatch (e.g., avoiding re-entrant modifications).</p>
     *
     * <h4>Typical use cases</h4>
     * <ul>
     *   <li>Deferring a widget tree mutation triggered by an event handler</li>
     *   <li>Ensuring an action runs outside the current input handling stack</li>
     *   <li>Coordinating with game-tick–bound logic (recipes, inventories)</li>
     * </ul>
     *
     * @param task the action to execute
     */
    public void nextTick(Runnable task) {
        nextTickTasks.addLast(task);
    }

    /**
     * Runs a callback <b>once</b> at the start of the next game tick,
     * with a cancel action passed to {@code disposer}.
     *
     * @param task     the action to execute
     * @param disposer receives a {@link Runnable} that cancels this task when invoked
     */
    public void nextTick(Runnable task, Consumer<Runnable> disposer) {
        var active = bindDisposer(disposer);
        nextTickTasks.addLast(() -> {
            if (active.getAsBoolean()) task.run();
        });
    }

    // endregion

    // region Persistent (recurring) callbacks

    /**
     * Registers a callback that runs <b>every frame</b> after rendering,
     * until canceled via the cancel action passed to {@code disposer}.
     *
     * <h4>Typical use cases</h4>
     * <ul>
     *   <li>Driving animations that need per-frame updates</li>
     *   <li>Continuous layout monitoring (e.g., sticky headers)</li>
     *   <li>Debug overlays that update every frame</li>
     * </ul>
     *
     * @param task     the action to execute each frame
     * @param disposer receives a {@link Runnable} that stops this recurring task
     *                 when invoked; typically {@code handle::onCleanup}
     */
    public void everyRender(Runnable task, Consumer<Runnable> disposer) {
        var active = bindDisposer(disposer);
        perRenderTasks.add(new RecurringTask(task, active));
    }

    // endregion

    // region Delayed & periodic tasks

    /**
     * Runs a one-shot callback after a specified number of game ticks.
     *
     * <h4>Typical use cases</h4>
     * <ul>
     *   <li>Delayed tooltip display (e.g., show after hovering 20 ticks)</li>
     *   <li>Auto-dismiss notifications after a timeout</li>
     *   <li>Debouncing rapid inputs (cancel &amp; reschedule on each keystroke)</li>
     * </ul>
     *
     * @param delayTicks number of ticks to wait before execution (1 tick ≈ 50ms)
     * @param task       the action to execute
     */
    public void delay(int delayTicks, Runnable task) {
        Checks.checkArgument(delayTicks > 0, "delayTicks must be > 0");
        timedTasks.add(new TimedTask(task, () -> true, delayTicks, 0));
    }

    /**
     * Runs a one-shot callback after a specified number of game ticks,
     * with a cancel action passed to {@code disposer}.
     *
     * @param delayTicks number of ticks to wait before execution (1 tick ≈ 50ms)
     * @param task       the action to execute
     * @param disposer   receives a {@link Runnable} that cancels this task when invoked
     */
    public void delay(int delayTicks, Runnable task, Consumer<Runnable> disposer) {
        Checks.checkArgument(delayTicks > 0, "delayTicks must be > 0");
        var active = bindDisposer(disposer);
        timedTasks.add(new TimedTask(task, active, delayTicks, 0));
    }

    /**
     * Runs a repeating callback every {@code intervalTicks} game ticks.
     *
     * <p>The first invocation happens after {@code intervalTicks} ticks.
     * Use {@link #interval(int, int, Runnable, Consumer)} for a custom initial delay.</p>
     *
     * <h4>Typical use cases</h4>
     * <ul>
     *   <li>Polling server data at a fixed rate</li>
     *   <li>Periodic progress bar updates</li>
     *   <li>Blinking cursor / flashing indicator</li>
     * </ul>
     *
     * @param intervalTicks ticks between each invocation
     * @param task          the action to execute
     * @param disposer      receives a {@link Runnable} that stops this repeating task;
     *                      typically {@code handle::onCleanup}
     */
    public void interval(int intervalTicks, Runnable task, Consumer<Runnable> disposer) {
        interval(intervalTicks, intervalTicks, task, disposer);
    }

    /**
     * Runs a repeating callback with a custom initial delay.
     *
     * @param initialDelay  ticks before the first invocation
     * @param intervalTicks ticks between subsequent invocations
     * @param task          the action to execute
     * @param disposer      receives a {@link Runnable} that stops this repeating task
     */
    public void interval(int initialDelay, int intervalTicks, Runnable task, Consumer<Runnable> disposer) {
        Checks.checkArgument(initialDelay > 0, "initialDelay must be > 0");
        Checks.checkArgument(intervalTicks > 0, "intervalTicks must be > 0");
        var active = bindDisposer(disposer);
        timedTasks.add(new TimedTask(task, active, initialDelay, intervalTicks));
    }

    // endregion

    // region Internal execution hooks

    /**
     * Drains all deferred tasks. Called at the start of each frame before layout.
     */
    private void drainDeferred() {
        int safetyLimit = 1000;
        while (!deferredTasks.isEmpty() && safetyLimit-- > 0) {
            Runnable task = deferredTasks.pollFirst();
            if (task != null) task.run();
        }
    }

    /**
     * Executes and clears one-shot post-layout tasks.
     */
    private void runPostLayout() {
        if (postLayoutTasks.isEmpty()) return;
        MutableList<Runnable> batch = postLayoutTasks;
        postLayoutTasks = MutableLists.empty();
        batch.forEach(Runnable::run);
    }

    /**
     * Executes one-shot and persistent post-render tasks.
     */
    private void runPostRender() {
        // One-shot
        if (!postRenderTasks.isEmpty()) {
            MutableList<Runnable> batch = postRenderTasks;
            postRenderTasks = MutableLists.empty();
            batch.forEach(Runnable::run);
        }
        // Persistent — prune cancelled entries
        if (!perRenderTasks.isEmpty()) {
            perRenderTasks.removeIf(RecurringTask::isCancelled);
            perRenderTasks.forEach(RecurringTask::runIfActive);
        }
    }

    /**
     * Processes tick-based scheduling: next-tick tasks, delayed tasks,
     * and interval tasks.
     */
    private void runTickTasks() {
        // Next-tick one-shots
        while (!nextTickTasks.isEmpty()) {
            Runnable task = nextTickTasks.pollFirst();
            if (task != null) task.run();
        }
        // Delayed & interval tasks
        if (!timedTasks.isEmpty()) {
            timedTasks.removeIf(TimedTask::isCancelled);
            for (int i = timedTasks.size() - 1; i >= 0; i--) {
                TimedTask task = timedTasks.get(i);
                if (--task.remainingTicks <= 0) {
                    if (task.active.getAsBoolean()) {
                        task.callback.run();
                    }
                    if (task.intervalTicks > 0 && task.active.getAsBoolean()) {
                        task.remainingTicks = task.intervalTicks;
                    } else {
                        timedTasks.remove(i);
                    }
                }
            }
        }
    }

    // endregion

    // endregion

    // region activity

    // region style flush

    /**
     * Widgets whose selector-visible surface changed since the last flush.
     */
    private final Set<Widget> styleDirty = new LinkedHashSet<>();

    /**
     * Per-scene theme override — when set, this scene resolves against it
     * instead of the global stack (the global stack is the recommended
     * default, not an obligation).
     */
    @Nullable
    private ResourceLocation themeOverride;

    /**
     * Pins this scene to a theme (null → follow the global stack). The id is
     * resolved lazily — themes register on resource load, which may postdate
     * scene construction.
     */
    public void setTheme(@Nullable ResourceLocation themeId) {
        this.themeOverride = themeId;
        refreshTheme();
    }

    /**
     * The theme this scene resolves against — the override, else the top of
     * the global stack, else null.
     */
    public @Nullable Theme theme() {
        if (themeOverride != null) {
            var t = Themes.get(themeOverride);
            if (t != null) return t;
        }
        return Themes.active();
    }

    /** Re-resolves the whole tree against {@link #theme()}. */
    public void refreshTheme() {
        var theme = theme();
        if (theme != null && root.lifecycle.mounted()) {
            theme.applyTree(root);
        }
    }

    /**
     * Queues a widget for theme re-resolution at the next {@link #tick()} —
     * the batched path behind {@link Widget#markStyleDirty()}.
     */
    public void markStyleDirty(Widget widget) {
        styleDirty.add(widget);
    }

    /**
     * Re-resolves every dirty widget's theme segment. Whole-tree refreshes
     * ({@code Themes.refreshTree}) bypass this queue and use a shared
     * cascade context instead.
     */
    public void flushStyleDirty() {
        if (styleDirty.isEmpty()) {
            return;
        }
        var theme = theme();
        if (theme == null) {
            styleDirty.clear();
            return;
        }
        var ctx = new Cascade.ResolveContext(theme);
        for (Widget widget : styleDirty) {
            widget.applyThemeStyle(theme.resolveShared(widget, ctx));
        }
        styleDirty.clear();
    }

    // endregion

    public void tick() {
        if (!root.lifecycle.mounted()) {
            throw new IllegalStateException("Widget is not mounted!");
        }
        flushStyleDirty();
        runTickTasks();
        // Non-recursive tick: collect and tick all tickable widgets in the tree
        // so that a child can be tickable without requiring its parent to also be tickable.
        WidgetTree.walkBreadthFirst(root, true, -1, (widget, depth) -> {
            if (widget.tickable()) {
                widget.tick();
            }
            return WidgetTree.TraversalControl.proceed;
        });
        context().tick();
        tickDebug();
    }

    // endregion

    // region layout

    private float width = Float.NaN;
    private float height = Float.NaN;
    private Insets debugInsets = Insets.zero;
    private Insets exclusionInsets = Insets.zero;
    private boolean respectExclusions = true;

    public TaffyTree layoutTree() {
        return tree;
    }

    /**
     * Sets the scene's layout area and re-derives the exclusion-aware root
     * area: the registered {@link InworldExclusions exclusion areas} are
     * sampled against {@code width × height} and every edge one of them hugs
     * is pushed inward (the {@link LayoutSpace} strut deduction), so the root
     * — and everything laid out inside it — stays clear of e.g. the vanilla
     * HUD. Interior exclusion rects that hug no edge cannot shrink a single
     * root rectangle; those are the floating pipeline's job. When an exclusion
     * change moves an edge, the tree is marked dirty so the next stabilize
     * pass relayouts.
     */
    public void setLayoutArea(float width, float height) {
        this.width = width;
        this.height = height;
        Insets next = collectExclusionInsets();
        if (!next.equals(exclusionInsets)) {
            exclusionInsets = next;
            updateRootLayoutHandler();
            if (root.lifecycle.mounted()) {
                tree.markDirty(root.nodeId());
            }
        }
    }

    /**
     * Reserves space around the edges of the scene for the debug panel.
     * The root widget will be offset and sized to the remaining content area.
     */
    public void setDebugInsets(Insets insets) {
        this.debugInsets = insets;
        updateRootLayoutHandler();
    }

    public Insets debugInsets() {
        return debugInsets;
    }

    /** Controls whether {@link InworldExclusions} shrink and offset the scene root (default {@code true}). */
    public void setRespectExclusions(boolean respectExclusions) {
        if (this.respectExclusions == respectExclusions) {
            return;
        }
        this.respectExclusions = respectExclusions;
        Insets next = collectExclusionInsets();
        if (!next.equals(exclusionInsets)) {
            exclusionInsets = next;
            updateRootLayoutHandler();
            if (root.lifecycle.mounted()) {
                tree.markDirty(root.nodeId());
            }
        }
    }

    public boolean respectExclusions() {
        return respectExclusions;
    }

    /** The edge insets the exclusion areas currently claim (strut deduction). */
    public Insets exclusionInsets() {
        return exclusionInsets;
    }

    private Insets collectExclusionInsets() {
        if (!respectExclusions || Float.isNaN(width) || Float.isNaN(height) || width <= 0 || height <= 0) {
            return Insets.zero;
        }
        int screenW = Math.round(width);
        int screenH = Math.round(height);
        List<Rect> exclusions = InworldExclusions.collect(new ExclusionContext(screenW, screenH, 0f));
        if (exclusions.isEmpty()) {
            return Insets.zero;
        }
        return LayoutSpace.of(screenW, screenH).withStruts(exclusions).strutInsets();
    }

    private Insets effectiveInsets() {
        if (debugInsets == Insets.zero) {
            return exclusionInsets;
        }
        if (exclusionInsets == Insets.zero) {
            return debugInsets;
        }
        return new Insets(
            Math.max(debugInsets.top(), exclusionInsets.top()),
            Math.max(debugInsets.right(), exclusionInsets.right()),
            Math.max(debugInsets.bottom(), exclusionInsets.bottom()),
            Math.max(debugInsets.left(), exclusionInsets.left())
        );
    }

    private void updateRootLayoutHandler() {
        Insets insets = effectiveInsets();
        if (insets == Insets.zero) {
            root.onLayout(null);
            return;
        }
        root.onLayout(
            (widget, scope) -> scope.useTaffy()
                    .setSize(
                        Math.max(0, width - insets.left() - insets.right()),
                        Math.max(0, height - insets.top() - insets.bottom())
                    ).offset(insets.left(), insets.top())
        );
    }

    /**
     * Computes the layout of the scene's widget tree.
     *
     * @throws IllegalStateException when the scene is not mounted
     */
    public void layout() {
        if (!root.lifecycle.mounted()) {
            throw new IllegalStateException("Scene is not mounted!");
        }
        float effW = width;
        float effH = height;
        Insets insets = effectiveInsets();
        if (insets != Insets.zero) {
            effW = Math.max(0, width - insets.left() - insets.right());
            effH = Math.max(0, height - insets.top() - insets.bottom());
        }
        tree.computeLayout(
            root.nodeId(),
            new TaffySize<>(
                Float.isNaN(effW) ? AvailableSpace.MAX_CONTENT : AvailableSpace.definite(effW),
                Float.isNaN(effH) ? AvailableSpace.MAX_CONTENT : AvailableSpace.definite(effH)
            )
        );
    }

    // endregion

    // region lifecycle management

    private final ObjectSet<Widget> createdWidgets = new ObjectLinkedOpenHashSet<>();
    private final ObjectSet<Widget> remountWidgets = new ObjectLinkedOpenHashSet<>();
    private final ObjectSet<Widget> destroyingWidgets = new ObjectLinkedOpenHashSet<>();
    private final ObjectSet<Widget> retainedWidgets = new ObjectLinkedOpenHashSet<>();
    private @Nullable SceneContext context;

    // region scene handle

    final SceneHandle globalHandle = SceneHandle.create(this);
    private final Object2ObjectOpenHashMap<Widget, SceneHandle> widgetHandles = new Object2ObjectOpenHashMap<>();

    SceneHandle handleOf(@Nullable Widget widget) {
        return widgetHandles.computeIfAbsent(widget, k -> SceneHandle.create(this));
    }

    void cleanupHandle(Widget widget) {
        SceneHandle handle = widgetHandles.remove(widget);
        if (handle != null) {
            handle.cleanup();
        }
    }
    // endregion

    void addCreatedWidget(Widget widget) {
        if (widget.lifecycle != Lifecycle.created) {
            throw new IllegalArgumentException("Impossible!!! Widget: " + widget + " is not created!");
        }
        createdWidgets.add(widget);
    }

    public void init() {
        if (!root.lifecycle.initialized()) {
            WidgetTree.walkBreadthFirst(root, true, -1, (widget, depth) -> {
                if (!widget.lifecycle.initialized()) {
                    widget.init();
                }
                return TraversalControl.proceed;
            });
        } else {
            for (Widget createdWidget : createdWidgets) {
                if (!createdWidget.lifecycle.initialized()) {
                    createdWidget.init();
                }
            }
            createdWidgets.clear();
            WidgetTree.walkBreadthFirst(root, true, -1, (widget, depth) -> {
                if (!widget.lifecycle.initialized()) {
                    widget.init();
                }
                return TraversalControl.proceed;
            });
        }
    }

    /**
     * Live scenes — every mounted scene registers here so global refresh
     * passes (theme reload) can re-resolve every active widget tree.
     */
    private static final Set<Scene> liveScenes = Collections.newSetFromMap(new WeakHashMap<>());

    /** All currently-mounted scenes, for theme refresh iteration. */
    public static Set<Scene> liveScenes() {
        return Collections.unmodifiableSet(liveScenes);
    }

    /**
     * The scene's subscription to {@link StyleEvents#themeReload}
     * — a reloaded theme stack re-resolves this whole tree (theme override
     * honored inside {@link #refreshTheme}).
     */
    private final StyleEvents.OnThemeReload themeReloadListener = this::refreshTheme;

    public void mount(SceneContext context) {
        this.context = context;
        setLayoutArea(context.width(), context.height());
        WidgetTree.walkBreadthFirst(root, true, -1, (widget, depth) -> {
            if (!widget.lifecycle.initialized()) {
                throw new IllegalArgumentException("Widget: " + widget + " is not initialized!");
            }
            widget.mount(this, context, handleOf(widget));
            return TraversalControl.proceed;
        });
        liveScenes.add(this);
        StyleEvents.themeReload.register(themeReloadListener);
        // late theme attach: resolve the effective theme once the tree is mounted
        refreshTheme();
    }

    public void reuse(Widget widget) {
        if (!widget.lifecycle.unmounted()) {
            throw new IllegalArgumentException("Cannot reuse widget: " + widget + " because it is not unmounted!");
        }
        //        if (!destroyingWidgets.remove(widget)) {
        //            throw new IllegalStateException("Widget: " + widget + " is not being destroyed!");
        //        }
        // TODO:complete the reuse flow so the check above can work
        WidgetTree.walkBreadthFirst(widget, true, -1, (w, depth) -> {
            destroyingWidgets.remove(w);
            retainedWidgets.add(w);
            return TraversalControl.proceed;
        });
    }

    void remountWidget(Widget widget) {
        if (!widget.lifecycle.unmounted()) {
            throw new IllegalArgumentException("Cannot add widget: " + widget + " because it is not unmounted!");
        }
        restoreParentLinks(widget);
        WidgetTree.walkBreadthFirst(widget, true, -1, (w, depth) -> {
            retainedWidgets.remove(w);
            return TraversalControl.proceed;
        });
        remountWidgets.add(widget);
    }

    private void restoreParentLinks(Widget widget) {
        if (widget instanceof CompositeWidget<?> composite) {
            for (Widget child : composite.children()) {
                child.parent = composite;
                restoreParentLinks(child);
            }
        }
    }

    void unmountWidget(Widget widget) {
        // Widget was queued for creation but never initialized/mounted — just discard
        if (createdWidgets.remove(widget)) {
            return;
        }
        // Widget was queued for remount before flush — cancel remount and return it to destruction queue
        if (remountWidgets.remove(widget)) {
            WidgetTree.walkBottomUp(widget, true, -1, (w, depth) -> {
                destroyingWidgets.add(w);
                return TraversalControl.proceed;
            });
            return;
        }
        if (!widget.lifecycle.mounted()) {
            throw new IllegalArgumentException("Cannot unmount widget: " + widget + " because it is not mounted!");
        }
        // Clean up focus state if the unmounting widget or its descendants had focus
        handleFocusWidgetUnmount(widget);
        WidgetTree.walkBottomUp(widget, true, -1, (w, depth) -> {
            // a queued-created descendant dies with its subtree here; dropping it from
            // the created set is what keeps the next flush from resurrecting it as an
            // orphan — unmount releases a never-mounted widget without its scene
            createdWidgets.remove(w);
            w.unmount();
            destroyingWidgets.add(w);
            return TraversalControl.proceed;
        });
    }

    public void destroy() {
        liveScenes.remove(this);
        StyleEvents.themeReload.unregister(themeReloadListener);
        if (debugOverlay != null) {
            try {
                debugOverlay.dispose();
            } catch (Throwable t) {
                Debugs.log.error("Debug overlay dispose failed", t);
            }
            debugOverlay = null;
        }
        if (!root.lifecycle.unmounted()) {
            WidgetTree.walkBottomUp(root, true, -1, ((widget, depth) -> {
                widget.unmount();
                destroyingWidgets.add(widget);
                return TraversalControl.proceed;
            }));
        }
        globalHandle.cleanup();
        for (Widget widget : destroyingWidgets) {
            widget.destroy();
        }
        destroyingWidgets.clear();
        destroyRetainedWidgets();
    }

    private void rebuildRequired() {
        if (!root.lifecycle.mounted()) {
            throw new IllegalStateException("Scene is not mounted!");
        }
        if (!createdWidgets.isEmpty()) {
            for (Widget created : createdWidgets) {
                WidgetTree.walkBreadthFirst(created, true, -1, (widget, depth) -> {
                    widget.init();
                    return TraversalControl.proceed;
                });
            }
            for (Widget created : createdWidgets) {
                if (created.lifecycle.mounted()) continue;
                WidgetTree.walkBreadthFirst(created, true, -1, (widget, depth) -> {
                    widget.mount(this, context(), handleOf(widget));
                    return TraversalControl.proceed;
                });
            }
            createdWidgets.clear();
        }
        if (!remountWidgets.isEmpty()) {
            for (Widget widget : remountWidgets) {
                WidgetTree.walkBreadthFirst(widget, true, -1, (w, depth) -> {
                    if (!w.lifecycle.initialized()) {
                        w.init();
                    }
                    if (!w.lifecycle.mounted()) {
                        w.mount(this, context(), handleOf(w));
                    }
                    return TraversalControl.proceed;
                });
            }
            remountWidgets.clear();
        }
        // needsVisit only reflects layout computed in a previous pass; a freshly
        // markDirty'd node has an empty cache instead — check both so dirty
        // marking actually triggers a relayout
        if (tree.needsVisit(root.nodeId()) || tree.isDirty(root.nodeId())) {
            layout();
            root.applyLayout();
        }
    }

    private void cleanWidgets() {
        for (Widget widget : destroyingWidgets) {
            widget.destroy();
        }
        destroyingWidgets.clear();
    }

    private void destroyRetainedWidgets() {
        for (Widget widget : retainedWidgets) {
            if (widget.lifecycle.unmounted()) {
                widget.destroy();
            }
        }
        retainedWidgets.clear();
    }

    /**
     * Applies pending scene mutations without performing a render pass.
     * Useful for automation flows that trigger UI updates and need a stable
     * widget tree immediately afterward.
     *
     * @throws IllegalStateException when the scene is not mounted
     */
    public void stabilize() {
        drainDeferred();
        rebuildRequired();
        runPostLayout();
    }

    // endregion

    // region render

    // region layer management

    private final Map<SceneLayer, MutableList<Widget>> extraLayers = new Object2ObjectLinkedOpenHashMap<>();

    {
        for (SceneLayer layer : SceneLayer.values()) {
            extraLayers.put(layer, MutableLists.empty());
        }
    }

    private MutableList<Widget> layerOf(SceneLayer layer) {
        return Checks.checkNotNull(extraLayers.get(layer), "Widget list of layer ");
    }

    /**
     * Adds a widget to the specified layer.
     * <p>
     * The widget will be rendered in this layer and sorted by zIndex within the layer.
     * Widget must be mounted to this scene.
     *
     * @param layer  the layer to add the widget to
     * @param widget the widget to add
     */
    public void addToLayer(SceneLayer layer, Widget widget) {
        if (widget.scene != this) {
            throw new IllegalArgumentException("Widget must be mounted to this scene");
        }
        removeFromAllLayers(widget);
        var layerWidgets = layerOf(layer);
        if (!layerWidgets.contains(widget)) {
            layerWidgets.add(widget);
            layerWidgets.sortThis(Comparator.comparingInt(Widget::zIndex));
        }
    }

    /**
     * Removes a widget from the specified layer.
     *
     * @param layer  the layer to remove the widget from
     * @param widget the widget to remove
     */
    public void removeFromLayer(SceneLayer layer, Widget widget) {
        layerOf(layer).remove(widget);
    }

    /**
     * Removes a widget from all layers.
     *
     * @param widget the widget to remove
     */
    void removeFromAllLayers(Widget widget) {
        for (var layerWidgets : extraLayers.values()) {
            layerWidgets.remove(widget);
        }
    }

    /**
     * Re-sorts the specified layer by zIndex.
     * Called when a widget's zIndex changes.
     *
     * @param layer the layer to re-sort
     */
    void resortLayer(SceneLayer layer) {
        layerOf(layer).sortThis(Comparator.comparingInt(Widget::zIndex));
    }

    // endregion

    // endregion

    // region debug overlay

    private @Nullable DebugOverlayImpl debugOverlay;

    /**
     * Returns the DevTools-style debug overlay for this scene, lazily created on
     * first access.
     * <p>
     * The overlay is fully isolated from this scene: it owns a separate scene for
     * its UI and renders as a dedicated phase after this scene has finished
     * rendering. It never participates in this scene's layout, hit testing,
     * event bubbling or widget ticking.
     *
     * @return the debug overlay, or {@code null} when debug mode is disabled
     */
    public @Nullable DebugOverlay debugOverlay() {
        if (!DebugConfig.enableDebug()) return null;
        if (debugOverlay == null) {
            debugOverlay = new DebugOverlayImpl(this);
        }
        return debugOverlay;
    }

    /**
     * @return the context this scene is mounted with.
     * @throws IllegalArgumentException when the scene is not mounted
     */
    public SceneContext context() {
        Checks.checkArgument(root.lifecycle.mounted(), "Scene is not mounted!");
        return Checks.checkNotNull(context, "Scene context ");
    }

    private @Nullable DebugOverlayImpl activeDebugOverlay() {
        return debugOverlay != null && debugOverlay.isOpen() ? debugOverlay : null;
    }

    /**
     * Renders the debug overlay as a fully isolated phase after all scene content
     * (including tooltips and drag ghosts). Failures are contained so debug
     * tooling can never corrupt the scene's rendering state.
     */
    private void renderDebug(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (debugOverlay == null || !debugOverlay.isOpen()) return;
        try {
            debugOverlay.render(graphics, mouseX, mouseY, partialTick);
        } catch (Throwable t) {
            Debugs.log.error("Debug overlay render failed", t);
        }
    }

    private void tickDebug() {
        if (debugOverlay == null) return;
        try {
            debugOverlay.tick();
        } catch (Throwable t) {
            Debugs.log.error("Debug overlay tick failed", t);
        }
    }

    // endregion

    // region tooltip

    private Tooltip hoverTooltip = new Tooltip();
    private @Nullable Widget hoverTooltipOwner;
    private final PinnedTooltipController pinnedTooltip = new PinnedTooltipController();
    private boolean hoverRefreshQueued = false;
    private double queuedHoverMouseX = 0.0;
    private double queuedHoverMouseY = 0.0;

    public void setHoverTooltip(Tooltip tooltip) {
        this.hoverTooltip = Checks.checkNotNull(tooltip, "tooltip");
    }

    public boolean isTooltipPinned() {
        return pinnedTooltip.isPinned();
    }

    public void clearPinnedTooltip() {
        pinnedTooltip.unpin();
    }

    public void requestHoverRefresh(double mouseX, double mouseY) {
        queuedHoverMouseX = mouseX;
        queuedHoverMouseY = mouseY;
        if (hoverRefreshQueued) {
            return;
        }
        hoverRefreshQueued = true;
        defer(() -> {
            hoverRefreshQueued = false;
            if (!root.lifecycle.mounted()) {
                return;
            }
            mouseMoved(queuedHoverMouseX, queuedHoverMouseY);
        });
    }

    private void refreshHoverTooltip(double mouseX, double mouseY) {
        if (pinnedTooltip.isPinned()) {
            return;
        }
        Tooltip resolved = resolveHoverTooltip(mouseX, mouseY);
        setHoverTooltip(resolved != null ? resolved : Tooltip.create());
    }

    private @Nullable Tooltip resolveHoverTooltip(double mouseX, double mouseY) {
        hoverTooltipOwner = null;
        WidgetPath path = lastHoveredPath;
        if (path == null) {
            return null;
        }
        for (int i = path.size() - 1; i >= 0; i--) {
            Widget widget = path.get(i);
            if (!isMountedInThisScene(widget)) {
                continue;
            }
            FloatPos local = widget.sceneToLocal(mouseX, mouseY);
            Tooltip tooltip = widget.hoverTooltip((int) local.x, (int) local.y);
            if (tooltip != null && tooltip.notEmpty()) {
                hoverTooltipOwner = widget;
                return tooltip;
            }
        }
        return null;
    }

    private boolean tryPinHoverTooltip(int anchorX, int anchorY) {
        if (pinnedTooltip.isPinned() || hoverTooltip.isEmpty() || !hoverTooltip.hasInteractiveContent()) {
            return false;
        }
        UiViewportScale scale = viewportScale();
        ScreenUtil.TooltipLayout layout = ScreenUtil.layoutTooltip(
            hoverTooltip,
            anchorX,
            anchorY,
            scale.logicalWidth(),
            scale.logicalHeight()
        );
        if (layout == null) {
            return false;
        }
        pinnedTooltip.pin(hoverTooltip, layout, hoverTooltipOwner);
        return true;
    }

    private static boolean isShiftDownSafe() {
        try {
            return Screen.hasShiftDown();
        } catch (RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    private record TooltipInstance(Tooltip tooltip, ClientTooltipPositioner positioner) {}

    // endregion

    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        drainDeferred();
        rebuildRequired();
        runPostLayout();
        SceneCanvas canvas = SceneCanvas.create(graphics);
        {
            // Root widget: apply its full viewport transform (includes layout position)
            canvas.pushViewport(root.viewport());
            FloatPos localMouse = root.viewport().parentToLocal(mouseX, mouseY);
            root.render(canvas, (int) localMouse.x, (int) localMouse.y, partialTick);
            canvas.popViewport();
        }
        renderExtraLayers(canvas, mouseX, mouseY, partialTick);

        canvas.flushBatch();

        if (pinnedTooltip.isPinned()) {
            UiViewportScale scale = viewportScale();
            pinnedTooltip.render(graphics, mouseX, mouseY, scale.logicalWidth(), scale.logicalHeight());
        } else if (hoverTooltip.notEmpty()) {
            if (hoverTooltip.hasInteractiveContent()) {
                if (isShiftDownSafe() && tryPinHoverTooltip(mouseX, mouseY)) {
                    UiViewportScale scale = viewportScale();
                    pinnedTooltip.render(graphics, mouseX, mouseY, scale.logicalWidth(), scale.logicalHeight());
                } else {
                    Tooltip withHint = hoverTooltip.copy().add(
                        Component.translatable("cloudlib.tooltip.pin_hint").withStyle(ChatFormatting.DARK_GRAY),
                        Tooltip.footer
                    );
                    ScreenUtil.renderTooltip(graphics, withHint, mouseX, mouseY);
                }
            } else {
                ScreenUtil.renderTooltip(graphics, hoverTooltip, mouseX, mouseY);
            }
        }

        draggableManager.renderDragging(graphics, mouseX, mouseY, partialTick);
        renderDebug(graphics, mouseX, mouseY, partialTick);
        runPostRender();
        cleanWidgets();
    }

    /**
     * Renders the scene's extra-layer widgets (floating, overlay) with the
     * same semantics {@link #render} uses: widgets laid out in
     * {@link CoordinateSpace#scene} render against the raw scene transform —
     * only their own viewport is pushed, so root-level translations (exclusion
     * strut insets, debug insets) never enter their position — while
     * parent-relative layer widgets render through their full ancestor
     * viewport chain.
     * <p>
     * Custom render paths that bypass {@link #render} (e.g. an in-world UI
     * layer compositing the scene onto its own canvas) must render layer
     * widgets through this method to keep scene-space positioning intact.
     *
     * @param canvas      the canvas to render onto
     * @param mouseX      the mouse x in scene space
     * @param mouseY      the mouse y in scene space
     * @param partialTick the partial tick
     */
    public void renderExtraLayers(SceneCanvas canvas, int mouseX, int mouseY, float partialTick) {
        for (SceneLayer layer : SceneLayer.extraLayers) {
            var layerWidgets = layerOf(layer);
            for (int i = 0; i < layerWidgets.size(); i++) {
                Widget widget = layerWidgets.get(i);
                if (!isMountedInThisScene(widget) || !widget.shouldRender()) continue;

                if (widget.coordinateSpace == CoordinateSpace.scene) {
                    // Scene-positioned: layout is in scene space,
                    // only push the widget's own viewport.
                    canvas.pushViewport(widget.viewport());
                    FloatPos localMouse = widget.viewport().parentToLocal(mouseX, mouseY);
                    widget.render(canvas, (int) localMouse.x, (int) localMouse.y, partialTick);
                    canvas.popViewport();
                } else {
                    // Parent-relative: push the full ancestor viewport chain
                    // so the widget renders at the correct position.
                    WidgetPath path = widget.path();
                    int pathSize = path.size();
                    for (int p = 0; p < pathSize; p++) {
                        canvas.pushViewport(path.get(p).viewport());
                    }
                    FloatPos localMouse = widget.sceneToLocal(mouseX, mouseY);
                    widget.render(canvas, (int) localMouse.x, (int) localMouse.y, partialTick);
                    for (int p = 0; p < pathSize; p++) {
                        canvas.popViewport();
                    }
                }
            }
        }
    }

    // endregion

    // region user input

    private static final int doubleClickThreshold = 500; // 500ms
    private static final int doubleClickRadius = 5; // 5px

    private final DraggableManager draggableManager;
    private @Nullable Widget currentClickWidget;

    private @Nullable Widget lastClickedWidget;
    private int lastClickButton;
    private int clickCount;
    private long lastClickTime;
    private @Nullable WidgetPath lastHoveredPath;

    private @Nullable FloatPos lastClickPos;

    /**
     * The synthetic pointer: the most recent position any pointer-input
     * entry saw, in scene coordinates. Keyboard input reads it instead of
     * polling the OS mouse — a scene driven through synthesized input
     * (world-mode crosshair pointing) has no OS mouse position at all.
     */
    private boolean pointerSeen;

    private double pointerX;
    private double pointerY;

    // region click region

    /**
     * Registry of click-region groups.
     * Key: the group identifier passed to {@link Widget#setClickGroup(Object)}.
     * Value: all currently-mounted widgets that share that group key.
     */
    private final Map<Object, MutableList<Widget>> clickGroups = new Object2ObjectOpenHashMap<>();

    /**
     * Registers a widget with a click-region group.
     * Called from {@link Widget#setClickGroup(Object)} and {@link Widget#mount}.
     */
    void registerClickGroup(Widget widget, Object groupKey) {
        clickGroups.computeIfAbsent(groupKey, k -> MutableLists.of()).add(widget);
    }

    /**
     * Removes a widget from a click-region group.
     * Called from {@link Widget#setClickGroup(Object)} and {@link Widget#unmount}.
     */
    void unregisterClickGroup(Widget widget, Object groupKey) {
        var list = clickGroups.get(groupKey);
        if (list != null) {
            list.remove(widget);
            if (list.isEmpty()) {
                clickGroups.remove(groupKey);
            }
        }
    }

    /**
     * After a mouse click is dispatched normally, checks every click-region group.
     * If the click target (or any of its ancestors) is not a member of a group,
     * fires {@link WidgetEvent#onClickOutside} on all members of that group.
     */
    private void dispatchClickOutside(Widget target) {
        if (clickGroups.isEmpty() || !target.lifecycle.mounted()) return;
        for (var entry : clickGroups.entrySet()) {
            MutableList<Widget> members = entry.getValue();
            boolean inside = false;
            for (int i = 0; i < members.size(); i++) {
                Widget member = members.get(i);
                if (member == target || (member.lifecycle.mounted() && target.path().isAncestor(member))) {
                    inside = true;
                    break;
                }
            }
            if (!inside) {
                // Snapshot to protect against concurrent modification
                // (an onClickOutside handler might change click groups)
                var snapshot = MutableLists.ofAll(members);
                for (int i = 0; i < snapshot.size(); i++) {
                    Widget member = snapshot.get(i);
                    if (member.lifecycle.mounted()) {
                        member.listeners(WidgetEvent.onClickOutside).onClickOutside(member.interruptible());
                    }
                }
            }
        }
    }

    // endregion

    // region focus

    private final FocusScopeNode rootScope;
    private @Nullable FocusNode primaryFocus;

    /**
     * @return the root focus scope for this scene.
     */
    public FocusScopeNode rootScope() {
        return rootScope;
    }

    /**
     * @return the current primary focus node, or null if nothing is focused.
     */
    public @Nullable FocusNode primaryFocus() {
        return primaryFocus;
    }

    /**
     * @return the widget that currently holds primary focus, or null.
     */
    public @Nullable Widget focusingWidget() {
        return primaryFocus != null ? primaryFocus.owner : null;
    }

    /**
     * Requests primary focus for the given node.
     */
    public void requestFocus(FocusNode node) {
        if (node.owner == null || !node.owner.lifecycle.mounted()) return;
        if (!node.canRequestFocus) return;
        doFocus(node);
    }

    /**
     * Convenience: requests focus for the widget's focus node.
     */
    public void requestFocus(Widget widget) {
        if (widget.lifecycle.mounted() && widget.focusNode != null) {
            requestFocus(widget.focusNode);
        }
    }

    /**
     * Removes focus from the given node.
     * If the node is the primary focus or an ancestor of it, focus is cleared.
     */
    public void unfocus(FocusNode node) {
        if (primaryFocus == null) return;
        if (primaryFocus == node || node.hasFocus) {
            doClearFocus();
        }
    }

    /**
     * Convenience: removes focus from the widget's focus node.
     */
    public void requestUnfocus(Widget widget) {
        if (widget.focusNode != null) {
            unfocus(widget.focusNode);
        }
    }

    /**
     * Clears all focus in this scene.
     */
    public void clearFocus() {
        if (primaryFocus != null) doClearFocus();
    }

    // endregion

    /**
     * Called when a mouse button is clicked within the GUI element.
     * <p>
     *
     * @param mouseX the X coordinate of the mouse.
     * @param mouseY the Y coordinate of the mouse.
     * @param button the button that was clicked.
     * @return {@code true} if the event is consumed, {@code false} otherwise.
     */
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        recordPointer(mouseX, mouseY);
        var overlay = activeDebugOverlay();
        if (overlay != null && overlay.mouseClicked(mouseX, mouseY, button)) return true;
        if (pinnedTooltip.isPinned()) {
            boolean handled = pinnedTooltip.handleMouseClicked(mouseX, mouseY, button);
            if (!pinnedTooltip.isPinned()) {
                refreshHoverTooltip(mouseX, mouseY);
            }
            if (handled) return true;
        }
        Widget target = hitTest(mouseX, mouseY);
        if (target != null) {
            Widget focusable = findFocusable(target, mouseX, mouseY);
            if (focusable != null && focusable.focusNode != null) {
                requestFocus(focusable.focusNode);
            }
            var input = InputContext.fromMouse(mouseX, mouseY, button);
            var bubble = target.bubble();
            currentClickWidget = target;
            lastClickButton = button;
            boolean result = handleBubbleEvent(
                target,
                bubble,
                InputEvents.onMouseClicked,
                (listener) -> listener.onClicked(input, bubble)
            );
            refreshHoverTooltip(mouseX, mouseY);
            return result;
        }
        return false;
    }

    private static @Nullable Widget findFocusable(Widget widget, double mouseX, double mouseY) {
        if (widget.focusable()) return widget;
        Widget focusable = null;
        CompositeWidget<?> parent = widget.parent();
        while (parent != null && focusable == null) {
            if (parent.focusable() && parent.isMouseOver(mouseX, mouseY)) {
                focusable = parent;
            }
            parent = parent.parent();
        }
        return focusable;
    }

    /**
     * Called when a mouse button is released within the GUI element.
     * <p>
     *
     * @param mouseX the X coordinate of the mouse.
     * @param mouseY the Y coordinate of the mouse.
     * @param button the button that was released.
     * @return {@code true} if the event is consumed, {@code false} otherwise.
     */
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        recordPointer(mouseX, mouseY);
        var overlay = activeDebugOverlay();
        if (overlay != null && overlay.mouseReleased(mouseX, mouseY, button)) return true;
        if (pinnedTooltip.isPinned() && pinnedTooltip.contains(mouseX, mouseY)) {
            return true;
        }
        Widget target = hitTest(mouseX, mouseY);
        if (target != null) {
            InputContext input = InputContext.fromMouse(mouseX, mouseY, button);
            var releaseContext = target.bubble();
            var result = handleBubbleEvent(
                target,
                releaseContext,
                InputEvents.onMouseReleased,
                (listener) -> listener.onReleased(input, releaseContext)
            );

            if (currentClickWidget == target && target.isMouseOver(mouseX, mouseY)) {
                FloatPos clickPos = lastClickPos;
                boolean isContinuousClick = lastClickedWidget == target
                        && lastClickButton == button
                        && System.currentTimeMillis() - lastClickTime <= doubleClickThreshold
                        && clickPos != null
                        && Math.sqrt(Math.pow(mouseX - clickPos.x(), 2) + Math.pow(mouseY - clickPos.y(), 2))
                                <= doubleClickRadius;

                clickCount = isContinuousClick ? clickCount + 1 : 1;

                var clickContext = target.bubble();
                result |= handleBubbleEvent(
                    target,
                    clickContext,
                    InputEvents.onMouseClick,
                    (listener) -> listener.onClick(input, clickCount, clickContext)
                );
                lastClickedWidget = target;
                lastClickPos = new FloatPos(mouseX, mouseY);
                lastClickButton = button;
                lastClickTime = System.currentTimeMillis();
                dispatchClickOutside(target);
            }
            currentClickWidget = null;
            refreshHoverTooltip(mouseX, mouseY);
            return result;
        }
        clickCount = 0;
        lastClickedWidget = null;
        lastClickPos = null;
        lastClickButton = Integer.MIN_VALUE;
        lastClickTime = 0;
        currentClickWidget = null;
        return false;
    }

    /**
     * Called when the mouse is moved within the GUI element.
     *
     * @param mouseX the X coordinate of the mouse.
     * @param mouseY the Y coordinate of the mouse.
     */
    public void mouseMoved(double mouseX, double mouseY) {
        recordPointer(mouseX, mouseY);
        var overlay = activeDebugOverlay();
        if (overlay != null && overlay.mouseMoved(mouseX, mouseY)) return;
        if (pinnedTooltip.isPinned()) {
            if (pinnedTooltip.handleMouseMoved(mouseX, mouseY, isShiftDownSafe())) {
                return;
            }
        }
        Widget target = hitTest(mouseX, mouseY);
        if (target != null) {
            target.listeners(InputEvents.onMouseMoved).onMoved(mouseX, mouseY, target.interruptible());
            if (!isMountedInThisScene(target)) {
                target = null;
            }
        }
        // region mouse enter/leave
        if (target != null) {
            WidgetPath currentPath = target.path();
            if (lastHoveredPath == null) {
                for (int i = 0; i < currentPath.size(); i++) {
                    Widget widget = currentPath.get(i);
                    if (!isMountedInThisScene(widget)) continue;
                    widget.hovered = true;
                    widget.markStyleDirty();
                    widget.listeners(InputEvents.onMouseEnter).onEnter(mouseX, mouseY, widget.interruptible());
                }
            } else {
                WidgetPath previousPath = lastHoveredPath;
                int forkIndex = currentPath.commonAncestorIndex(previousPath);
                for (int i = previousPath.size() - 1; i > forkIndex; i--) {
                    Widget widget = previousPath.get(i);
                    if (!isMountedInThisScene(widget)) continue;
                    widget.hovered = false;
                    widget.markStyleDirty();
                    widget.listeners(InputEvents.onMouseLeave).onLeave(mouseX, mouseY, widget.interruptible());
                }
                for (int i = forkIndex + 1; i < currentPath.size(); i++) {
                    Widget widget = currentPath.get(i);
                    if (!isMountedInThisScene(widget)) continue;
                    widget.hovered = true;
                    widget.markStyleDirty();
                    widget.listeners(InputEvents.onMouseEnter).onEnter(mouseX, mouseY, widget.interruptible());
                }
            }
            lastHoveredPath = isMountedInThisScene(target) ? currentPath : null;
        } else if (lastHoveredPath != null) {
            WidgetPath previousPath = lastHoveredPath;
            for (int i = previousPath.size() - 1; i >= 0; i--) {
                Widget widget = previousPath.get(i);
                if (!isMountedInThisScene(widget)) continue;
                widget.hovered = false;
                widget.markStyleDirty();
                widget.listeners(InputEvents.onMouseLeave).onLeave(mouseX, mouseY, widget.interruptible());
            }
            lastHoveredPath = null;
        }
        // endregion
        refreshHoverTooltip(mouseX, mouseY);
    }

    /**
     * Called when the mouse is dragged within the GUI element.
     * <p>
     *
     * @param mouseX the X coordinate of the mouse.
     * @param mouseY the Y coordinate of the mouse.
     * @param button the button that is being dragged.
     * @param dragX  the X distance of the drag.
     * @param dragY  the Y distance of the drag.
     * @return {@code true} if the event is consumed, {@code false} otherwise.
     */
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        recordPointer(mouseX, mouseY);
        var overlay = activeDebugOverlay();
        if (overlay != null && overlay.mouseDragged(mouseX, mouseY, button, dragX, dragY)) return true;
        // pointer capture: while a press is active, the drag stays with the
        // widget the press hit — no re-hitTest, the same capture rule
        // mouseReleased applies to its click determination. A capture target
        // that unmounted mid-press falls back to the fresh hitTest.
        Widget pressed = currentClickWidget;
        Widget target = pressed != null && pressed.lifecycle.mounted() ? pressed : hitTest(mouseX, mouseY);
        if (target != null) {
            var input = InputContext.fromMouse(mouseX, mouseY, button);
            var bubble = target.bubble();
            return handleBubbleEvent(
                target,
                bubble,
                InputEvents.onMouseDragged,
                (listener) -> listener.onDragged(input, dragX, dragY, bubble)
            );
        }
        return false;
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        recordPointer(mouseX, mouseY);
        var overlay = activeDebugOverlay();
        if (overlay != null && overlay.mouseScrolled(mouseX, mouseY, scrollX, scrollY)) return true;
        if (pinnedTooltip.isPinned() && pinnedTooltip.handleMouseScrolled(mouseX, mouseY, scrollX, scrollY)) {
            return true;
        }
        Widget target = hitTest(mouseX, mouseY);
        if (target != null) {
            var bubble = target.bubble();
            boolean result = handleBubbleEvent(
                target,
                bubble,
                InputEvents.onMouseScrolled,
                (listener) -> listener.onScrolled(mouseX, mouseY, scrollX, scrollY, bubble)
            );
            refreshHoverTooltip(mouseX, mouseY);
            return result;
        }
        return false;
    }

    /**
     * Called when a keyboard key is pressed within the GUI element.
     * <p>
     *
     * @param keyCode   the key code of the pressed key.
     * @param scanCode  the scan code of the pressed key.
     * @param modifiers the keyboard modifiers.
     * @return {@code true} if the event is consumed, {@code false} otherwise.
     */
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        InputContext keyInput = InputContext
                .fromKeyboard(keyCode, scanCode, modifiers, syntheticPointerX(), syntheticPointerY());
        if (keyInput.pressed(KeyMappings.openDevTools)) {
            DebugOverlay overlay = debugOverlay();
            if (overlay != null) {
                overlay.toggle();
                return true;
            }
        }
        var overlay = activeDebugOverlay();
        if (overlay != null && overlay.keyPressed(keyCode, scanCode, modifiers)) return true;
        if (pinnedTooltip.isPinned() && pinnedTooltip.handleKeyPressed(keyCode)) {
            refreshHoverTooltip(syntheticPointerX(), syntheticPointerY());
            return true;
        }
        if ((keyCode == GLFW.GLFW_KEY_LEFT_SHIFT || keyCode == GLFW.GLFW_KEY_RIGHT_SHIFT)
                && !pinnedTooltip.isPinned()
                && hoverTooltip.hasInteractiveContent()) {
            tryPinHoverTooltip((int) Math.round(syntheticPointerX()), (int) Math.round(syntheticPointerY()));
        }
        Widget fw = focusingWidget();
        if (fw == null || !fw.lifecycle.mounted()) return false;
        var localMouse = root.sceneToLocal(syntheticPointerX(), syntheticPointerY());
        double mouseX = localMouse.x;
        double mouseY = localMouse.y;
        var input = InputContext.fromKeyboard(keyCode, scanCode, modifiers, mouseX, mouseY);
        var bubble = fw.bubble();
        return handleBubbleEvent(
            fw,
            bubble,
            InputEvents.onKeyPressed,
            (listener) -> listener.onKeyPressed(input, bubble)
        );
    }

    /**
     * Called when a keyboard key is released within the GUI element.
     * <p>
     *
     * @param keyCode   the key code of the released key.
     * @param scanCode  the scan code of the released key.
     * @param modifiers the keyboard modifiers.
     * @return {@code true} if the event is consumed, {@code false} otherwise.
     */
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        var overlay = activeDebugOverlay();
        if (overlay != null && overlay.keyReleased(keyCode, scanCode, modifiers)) return true;
        Widget fw = focusingWidget();
        if (fw == null || !fw.lifecycle.mounted()) return false;
        var localMouse = root.sceneToLocal(syntheticPointerX(), syntheticPointerY());
        double mouseX = localMouse.x;
        double mouseY = localMouse.y;
        var input = InputContext.fromKeyboard(keyCode, scanCode, modifiers, mouseX, mouseY);
        var bubble = fw.bubble();
        return handleBubbleEvent(
            fw,
            bubble,
            InputEvents.onKeyReleased,
            (listener) -> listener.onKeyReleased(input, bubble)
        );
    }

    /**
     * Called when a character is typed within the GUI element.
     * <p>
     *
     * @param codePoint the code point of the typed character.
     * @param modifiers the keyboard modifiers.
     * @return {@code true} if the event is consumed, {@code false} otherwise.
     */
    public boolean charTyped(char codePoint, int modifiers) {
        var overlay = activeDebugOverlay();
        if (overlay != null && overlay.charTyped(codePoint, modifiers)) return true;
        Widget fw = focusingWidget();
        if (fw != null && fw.lifecycle.mounted()) {
            var bubble = fw.bubble();
            return handleBubbleEvent(
                fw,
                bubble,
                InputEvents.onCharTyped,
                (listener) -> listener.onCharTyped(codePoint, modifiers, bubble)
            );
        }
        return false;
    }

    // endregion

    // region synthetic pointer

    /** Records the latest pointer position for the key-event synthetic pointer. */
    private void recordPointer(double mouseX, double mouseY) {
        pointerSeen = true;
        pointerX = mouseX;
        pointerY = mouseY;
    }

    /**
     * The synthetic pointer x keyboard input resolves against: the last
     * position a pointer entry saw; before any pointer input, the center of
     * the layout area — the rest position a pointer-less world mode points
     * from. (0 when even the layout area is unknown: an unmounted scene
     * cannot dispatch key events anyway.)
     */
    private double syntheticPointerX() {
        if (pointerSeen) return pointerX;
        return Double.isNaN(width) ? 0 : width * 0.5;
    }

    /** The synthetic pointer y — see {@link #syntheticPointerX()}. */
    private double syntheticPointerY() {
        if (pointerSeen) return pointerY;
        return Double.isNaN(height) ? 0 : height * 0.5;
    }

    // endregion

    // region hit test & bubble event

    public @Nullable Widget hitTest(double mouseX, double mouseY) {
        if (!isMountedInThisScene(root)) {
            return null;
        }
        // Extra layers (floating, overlay, …) — highest priority, checked in reverse order
        for (int i = SceneLayer.extraLayers.size() - 1; i >= 0; i--) {
            SceneLayer layer = SceneLayer.extraLayers.get(i);
            if (layer.hitTestMode() == HitTestAction.none) continue;
            var widgets = layerOf(layer);

            for (int j = widgets.size() - 1; j >= 0; j--) {
                Widget layerWidget = widgets.get(j);
                if (!isMountedInThisScene(layerWidget)) continue;
                double hitX, hitY;
                boolean inSceneSpace = layerWidget.coordinateSpace == CoordinateSpace.scene
                        || layerWidget.parent() == null;
                if (inSceneSpace) {
                    hitX = mouseX;
                    hitY = mouseY;
                } else {
                    var parent = layerWidget.parent();
                    if (parent == null || !isMountedInThisScene(parent)) continue;
                    FloatPos local = parent.sceneToLocal(mouseX, mouseY);
                    hitX = local.x + parent.viewport().contentOffsetX();
                    hitY = local.y + parent.viewport().contentOffsetY();
                }

                Widget hit = mountedHit(WidgetTree.hitTest(layerWidget, hitX, hitY));
                if (hit != null) return hit;
            }
        }

        // Content layer (root tree)
        Widget rootHit = mountedHit(WidgetTree.hitTest(root, mouseX, mouseY));
        if (rootHit != null) return rootHit;

        return null;
    }

    private boolean isMountedInThisScene(@Nullable Widget widget) {
        return widget != null && widget.lifecycle.mounted() && widget.scene == this;
    }

    private @Nullable Widget mountedHit(@Nullable Widget widget) {
        return isMountedInThisScene(widget) ? widget : null;
    }

    public static <E extends WidgetEvent> boolean handleBubbleEvent(
        Widget target,
        BubbleContext bubble,
        EventDefinition<E> event,
        Function<E, EventDispatch> listenerInvoke
    ) {
        WidgetPath path = target.path();
        EventDispatch action = EventDispatch.pass;
        // NOTE:target index is path.size() - 1
        // stage 1: capture — skip inactive widgets
        bubble.setPhase(BubbleContext.Phase.capture);
        for (int i = 0; i < path.size() - 1; i++) {
            Widget widget = path.get(i);
            if (widget.inactive()) continue;
            bubble.setCurrent(widget.events());
            action = EventDispatch.max(listenerInvoke.apply(widget.listeners(event)), action);
            if (bubble.consumed() || bubble.cancelled()) return action.handled();
        }
        // stage 2: target — skip if inactive
        if (target.active()) {
            bubble.setPhase(BubbleContext.Phase.target);
            bubble.setCurrent(target.events());
            action = EventDispatch.max(listenerInvoke.apply(target.listeners(event)), action);
            if (bubble.consumed() || bubble.cancelled()) return action.handled();
        }
        // stage 3: bubble — skip inactive widgets
        bubble.setPhase(BubbleContext.Phase.bubble);
        for (int i = path.size() - 2; i >= 0; i--) {
            Widget widget = path.get(i);
            if (widget.inactive()) continue;
            bubble.setCurrent(widget.events());
            action = EventDispatch.max(listenerInvoke.apply(widget.listeners(event)), action);
            if (bubble.consumed() || bubble.cancelled()) return action.handled();
        }
        return action.handled();
    }

    // endregion

    // region internal

    final PerformerContainer performers = new PerformerContainer();

    /**
     * Gets the cached path for a widget in this tree.
     *
     * @param widget the widget to get path for
     * @return the widget's path from leaf to root
     */
    WidgetPath pathOf(Widget widget) {
        return pathCache.get(widget);
    }

    /**
     * Marks all cached paths as stale.
     * <p>
     * Called by container mutations (add/remove/clear/reparent). Paths are rebuilt lazily.
     */
    void invalidatePathCache() {
        pathCache.invalidate();
    }

    // region focus internals

    private void handleFocusWidgetUnmount(Widget widget) {
        if (primaryFocus == null) return;
        FocusNode node = widget.focusNode;
        if (node != null && (primaryFocus == node || node.hasFocus)) {
            doClearFocus();
            return;
        }
        if (primaryFocus.owner != null && primaryFocus.owner.path().isAncestor(widget)) {
            doClearFocus();
        }
    }

    /**
     * Focus transitions follow this event sequence:
     * <ol>
     *     <li>Old focus path: clear {@code hasFocus} on diverging branch</li>
     *     <li>Old focus: {@code hasPrimaryFocus = false}</li>
     *     <li>Old focus: fire {@link WidgetEvent#onFocusOut} (bubbling)</li>
     *     <li>Old focus: fire {@link WidgetEvent#onFocusLost} (local)</li>
     *     <li>New focus path: set {@code hasFocus} on diverging branch</li>
     *     <li>New focus: {@code hasPrimaryFocus = true}</li>
     *     <li>New focus: fire {@link WidgetEvent#onFocusIn} (bubbling)</li>
     *     <li>New focus: fire {@link WidgetEvent#onFocus} (local)</li>
     * </ol>
     */
    private void doFocus(FocusNode node) {
        FocusNode oldFocus = primaryFocus;
        if (oldFocus == node) return;

        Widget newWidget = node.owner;
        if (newWidget == null || !newWidget.lifecycle.mounted()) return;
        WidgetPath newPath = newWidget.path();

        if (oldFocus != null && oldFocus.owner != null && oldFocus.owner.lifecycle.mounted()) {
            Widget oldWidget = oldFocus.owner;
            WidgetPath oldPath = oldWidget.path();
            int forkIndex = newPath.commonAncestorIndex(oldPath);

            for (int i = oldPath.size() - 1; i > forkIndex; i--) {
                FocusNode fn = oldPath.get(i).focusNode;
                if (fn != null) {
                    fn.hasFocus = false;
                    if (fn.owner != null) fn.owner.markStyleDirty();
                }
            }

            oldFocus.hasPrimaryFocus = false;

            var bubble = oldWidget.bubble();
            handleBubbleEvent(
                oldWidget,
                bubble,
                WidgetEvent.onFocusOut,
                (listener) -> listener.onFocusOut(oldWidget, bubble)
            );
            oldWidget.listeners(WidgetEvent.onFocusLost).onFocusLost(oldWidget.interruptible());

            for (int i = forkIndex + 1; i < newPath.size(); i++) {
                FocusNode fn = newPath.get(i).focusNode;
                if (fn != null) {
                    fn.hasFocus = true;
                    if (fn.owner != null) fn.owner.markStyleDirty();
                }
            }
        } else {
            if (oldFocus != null) {
                oldFocus.hasPrimaryFocus = false;
                oldFocus.hasFocus = false;
                if (oldFocus.owner != null) oldFocus.owner.markStyleDirty();
            }
            for (int i = 0; i < newPath.size(); i++) {
                FocusNode fn = newPath.get(i).focusNode;
                if (fn != null) {
                    fn.hasFocus = true;
                    if (fn.owner != null) fn.owner.markStyleDirty();
                }
            }
        }

        primaryFocus = node;
        node.hasPrimaryFocus = true;
        node.hasFocus = true;
        if (node.owner != null) node.owner.markStyleDirty();

        updateScopeFocusedChild(node);

        var bubble = newWidget.bubble();
        handleBubbleEvent(
            newWidget,
            bubble,
            WidgetEvent.onFocusIn,
            (listener) -> listener.onFocusIn(newWidget, bubble)
        );
        newWidget.listeners(WidgetEvent.onFocus).onFocus(newWidget.interruptible());
    }

    private void doClearFocus() {
        if (primaryFocus == null) return;
        FocusNode oldFocus = primaryFocus;
        Widget oldWidget = oldFocus.owner;
        primaryFocus = null;

        if (oldWidget != null && oldWidget.lifecycle.mounted()) {
            WidgetPath oldPath = oldWidget.path();
            for (int i = 0; i < oldPath.size(); i++) {
                FocusNode fn = oldPath.get(i).focusNode;
                if (fn != null) {
                    fn.hasFocus = false;
                    if (fn.owner != null) fn.owner.markStyleDirty();
                }
            }
            oldFocus.hasPrimaryFocus = false;

            var bubble = oldWidget.bubble();
            handleBubbleEvent(
                oldWidget,
                bubble,
                WidgetEvent.onFocusOut,
                (listener) -> listener.onFocusOut(oldWidget, bubble)
            );
            oldWidget.listeners(WidgetEvent.onFocusLost).onFocusLost(oldWidget.interruptible());
        } else {
            oldFocus.hasPrimaryFocus = false;
            oldFocus.hasFocus = false;
            if (oldFocus.owner != null) oldFocus.owner.markStyleDirty();
        }
    }

    private void updateScopeFocusedChild(FocusNode node) {
        FocusScopeNode scope = node.enclosingScope();
        while (scope != null) {
            scope.focusedChild = node;
            scope = scope.enclosingScope();
        }
    }

    // endregion

    // endregion

}
