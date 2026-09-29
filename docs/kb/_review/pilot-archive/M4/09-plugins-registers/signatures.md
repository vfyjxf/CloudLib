# 09-plugins-registers — signatures

Prefix `dev.vfyjxf.cloudlib.<group>.<Name>`.

## Imports

```
api.plugin: PluginMarker ModPlugin CloudLibPlugin CloudLibClientPlugin PluginDependency PluginLookup AnnotationPluginLookup SpiPluginLookup PluginLoader PluginDispatcher DispatchQueue DispatchProgress ProgressTracker DependencyGraph PluginLoadingException
api.register.ui: OverlayRegister
api.ui.overlay: OverlayEntry OverlayProvider OverlayContext OverlayScope OverlayExclusion
api.ui.base: Widget
api.util: Namespace
api.lifecycle: LifecycleStates LifecycleState LifecycleDriver LifecycleReceiver LifecycleSource
api.block: BasicEntityBlock
```

## Signatures

### api.plugin
- `Namespace ModPlugin.pluginId()` / `default Set<PluginDependency> ModPlugin.dependencies()` — id, deps, empty default
- `@PluginMarker` (RUNTIME/TYPE) — public, non-abstract, no-arg ctor, nested `static`
- `PluginDependency(Namespace pluginId, Order order, Constraint constraint)` — `Order{before,after,none}` / `Constraint{required,optional,optionalRequired}`
- `Namespace CloudLibPlugin.builtin` / `PluginDependency CloudLibPlugin.afterBuiltin`; `default void CloudLibClientPlugin.registerOverlay(OverlayRegister register)` — builtin ids
- `static <T extends ModPlugin> AnnotationPluginLookup<T> AnnotationPluginLookup.of(Class<T>[, Class<? extends Annotation>])` — scan
- `Collection<T> PluginLookup<T>.findPlugins()`; `default PluginLookup<T> combine(PluginLookup<T> other)` — merge only
- `static <T extends ModPlugin> MutableList<T> PluginLoader.loadPlugin(Logger, String, PluginLookup<T>)` — scan/validate/sort
- `static <T extends ModPlugin> PluginDispatcher<T> PluginLoader.loadAndDispatcher(Logger, String, PluginLookup<T>[, Executor])` — commonPool default
- `void PluginDispatcher<T>.dispatch(Consumer<T>[, DispatchProgress])` / `dispatchSequential(Consumer<T>)` — no parallelism
- `DispatchQueue<T> PluginDispatcher<T>.createQueue()`; `enqueue([@Nullable String,] Consumer<T>)`; `execute([ProgressTracker])` — repeatable queue
- `DispatchProgress ProgressTracker.phase([@Nullable String name,] float weight)`, `phase(String name)` — weight > 0
- `ProgressTracker withListener(Consumer<ProgressTracker>)`; `float percentage()`; `void logTimings(Logger[, @Nullable String title])` — readout
- `static <T extends ModPlugin> DependencyGraph<T> DependencyGraph.build(Collection<T>)` / `buildFromSorted(Collection<T>)`; `@Nullable T pluginById(Namespace pluginId)` — cycles throw; absent null
- `MutableList<PluginLoadingException.Failure> PluginLoadingException.failures()` — suppressed too

### api.register.ui
- `<T extends Widget> void OverlayRegister.register(OverlayEntry<T> entry)` — duplicate id IAE

### api.ui.overlay
- `static <T extends Widget> OverlayEntry<T> OverlayEntry.screen(Namespace id, OverlayProvider<T>[, @Nullable OverlayExclusion<T>])`, `global(...)` — String-id too
- `@Nullable T OverlayProvider<T>.create(OverlayContext context)` — null = inactive
- `OverlayContext(@Nullable Screen, Minecraft, int, int, double)`; `boolean is(Class<? extends Screen>)` — screen nullable
- `List<Rect2i> OverlayExclusion<T>.areas(T, OverlayContext)`; `static <T extends Widget> fixed(int x, int y, int width, int height)` — static areas

### api.lifecycle
- `static LifecycleStates LifecycleStates.create(String namespace)`; `context(String[, Class<T>])`, `event(...)` — state factory
- `static LifecycleDriver.Builder LifecycleDriver.builder(String)`; `require(LifecycleState<?>)` / `source(LifecycleSource)` / `onLoad(Runnable)` / `build()` — loads when required
- `<T> void LifecycleReceiver.context(LifecycleState<T>, @Nullable T, String)` / `event(...)`; `clear(LifecycleState<?>)`, `reload(String)`, `loadNow(String)` — changed context unloads

### api.block, ui.base, ui.util
- `protected BasicEntityBlock(DeferredHolder<BlockEntityType<?>, BlockEntityType<T>>, @Nullable MenuInfo<?, ?>, Properties)`; `Widget`; `Namespace.of(String root, String path)` — BE holder

<!-- fixed from v2: OverlayExclusion.fixed params w,h -> width,height -->
