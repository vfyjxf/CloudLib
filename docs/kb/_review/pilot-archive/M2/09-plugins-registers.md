# Plugins, registers, lifecycle cheatsheet

> When to read: `@PluginMarker` plugins, register windows, lifecycle, `@Mod` entry, block registration.

## Imports

`dev.vfyjxf.cloudlib.api.plugin.{PluginMarker,ModPlugin,CloudLibPlugin,CloudLibClientPlugin,PluginDependency,PluginLookup,AnnotationPluginLookup,SpiPluginLookup,PluginLoader,PluginDispatcher,DispatchQueue,DispatchProgress,ProgressTracker,DependencyGraph,PluginLoadingException}`

`dev.vfyjxf.cloudlib.api.register.ui.{OverlayRegister}` `dev.vfyjxf.cloudlib.api.ui.overlay.{OverlayEntry,OverlayProvider,OverlayContext,OverlayScope,OverlayExclusion}` `dev.vfyjxf.cloudlib.api.ui.base.{Widget}` `dev.vfyjxf.cloudlib.api.util.{Namespace}` `dev.vfyjxf.cloudlib.api.block.{BasicEntityBlock}`

`dev.vfyjxf.cloudlib.api.lifecycle.{LifecycleStates,LifecycleState,LifecycleDriver,LifecycleReceiver,LifecycleSource}`

## Signatures

**api.plugin**
`Namespace ModPlugin.pluginId()`; `default Set<PluginDependency> ModPlugin.dependencies()` — id; default empty
`@PluginMarker` — RUNTIME TYPE; public no-arg ctor (`PluginMarker.java:11-13`)
`PluginDependency(Namespace, Order, Constraint)` — Order{before,after,none}; Constraint{required,optional,optionalRequired} (`PluginDependency.java:5-24`)
`CloudLibPlugin.builtin`/`afterBuiltin` (`CloudLibPlugin.java:10`); `CloudLibClientPlugin.builtin` (`client/builtin`, no provider)/`afterBuiltin`
`default void CloudLibClientPlugin.registerOverlay(OverlayRegister register)` — no-op default
`Collection<T> PluginLookup<T>.findPlugins()`; `default PluginLookup<T> combine(PluginLookup<T>)` — concat only
`AnnotationPluginLookup<T> AnnotationPluginLookup.of(Class<T>[, Class<? extends Annotation>])` — after mod loading
`SpiPluginLookup<T> SpiPluginLookup.of(Class<T>[, ClassLoader])` — ServiceLoader
`MutableList<T> PluginLoader.loadPlugin(Logger, String, PluginLookup<T>)` — scan, validate, sort
`PluginDispatcher<T> PluginLoader.loadAndDispatcher(Logger, String, PluginLookup<T>[, Executor])` — commonPool
`PluginDispatcher<T>.dispatch(Consumer<T>[, DispatchProgress])`; `dispatchSequential(Consumer<T>)`; `dispatchAll(Consumer<T>...[, ProgressTracker])` — level-parallel
`PluginDispatcher<T>.createQueue([Executor])`; `DispatchQueue.enqueue([@Nullable String,] Consumer<T>)`; `execute([ProgressTracker])`; `executeLogged(Logger[, ProgressTracker])` — reusable
`DispatchProgress.begin(int)` / `advance(Namespace, int, int)` / `complete()`; `static empty()` — callback sink
`ProgressTracker.phase([@Nullable String,] float) → DispatchProgress` — weight > 0
`ProgressTracker.withListener(Consumer<ProgressTracker>)`; `float percentage()`; `logTimings(Logger[, @Nullable String])` — concurrent phases
`DependencyGraph.build(Collection<T>)` / `buildFromSorted(Collection<T>)`; `@Nullable T pluginById(Namespace)` — cycles throw; missing null
`MutableList<PluginLoadingException.Failure> PluginLoadingException.failures()` — causes suppressed

**api.lifecycle**
`LifecycleStates.create(String)`; `context(String[, Class<T>])` / `event(...)` — duplicate id throws
`LifecycleDriver.builder(String)`; `Builder.require(LifecycleState<?>)` / `source(LifecycleSource)` / `onLoad(Runnable)` / `build()` — all-required gate
`LifecycleReceiver.context(LifecycleState<T>, @Nullable T, String)` / `event(...)`; `clear(LifecycleState<?>, String)`; `reload(String)` / `loadNow(String)` — require first
`LifecycleSource.bind(LifecycleReceiver)` — SAM source

**api.register.ui + api.ui.overlay + api.block**
`<T extends Widget> void OverlayRegister.register(OverlayEntry<T> entry)` — duplicate id throws
`OverlayEntry<T>(Namespace id, OverlayScope scope, OverlayProvider<T> provider, @Nullable OverlayExclusion<T> exclusion)` — record
`OverlayEntry.screen(Namespace, OverlayProvider<T>[, @Nullable OverlayExclusion<T>])` / `global(...)` — String overloads; `OverlayScope{screen,global}`
`@Nullable T OverlayProvider<T>.create(OverlayContext)` — null = inactive
`OverlayContext(@Nullable Screen, Minecraft, int, int, double)`; `is(Class<? extends Screen>)` — minecraft non-null
`List<Rect2i> OverlayExclusion<T>.areas(T, OverlayContext)`; `fixed(int x, int y, int w, int h)` — static area
`BasicEntityBlock(DeferredHolder<BlockEntityType<?>, BlockEntityType<T>>, @Nullable MenuInfo<?, ?>, Properties)` — menu null

## Recipes

<!-- sample:PluginRegisterSamples#declareAnnotatedPlugin -->

```java
@PluginMarker
public final class ExampleClientPlugin implements CloudLibClientPlugin {
    @Override public Namespace pluginId() { return Namespace.of("example", "main"); }
    @Override public Set<PluginDependency> dependencies() {
        return Set.of(new PluginDependency(CloudLibPlugin.builtin, Order.after, Constraint.required));
    }
    @Override public void registerOverlay(OverlayRegister register) {  // window closes on return
        register.register(OverlayEntry.<Widget>global(Namespace.of("example", "panel"), ctx -> null));
    }
}
```

<!-- sample:PluginRegisterSamples#dispatchPluginsInParallel -->

```java
var lookup = AnnotationPluginLookup.of(CloudLibClientPlugin.class);
PluginLoader.loadPlugin(logger, "Example Plugins", lookup).toImmutable();
PluginDispatcher<CloudLibClientPlugin> dispatcher =
        PluginLoader.loadAndDispatcher(logger, "Example Plugins", lookup, Runnable::run);
ProgressTracker tracker = new ProgressTracker().withListener(t -> {});
dispatcher.dispatch(CloudLibClientPlugin::pluginId, tracker.phase("plugin-ids"));
dispatcher.createQueue().enqueue("dependencies", CloudLibClientPlugin::dependencies).execute(tracker);
tracker.logTimings(logger, "Example Plugins");   // weighted per-phase ms
```

<!-- sample:PluginRegisterSamples#driveLifecycle -->

```java
LifecycleStates states = LifecycleStates.create("example");
LifecycleState<String> level = states.context("level", String.class);
LifecycleState<Void> recipes = states.event("recipes");
LifecycleDriver driver = LifecycleDriver.builder("example-data").require(level).require(recipes)
        .source(receiver -> receiver.context(level, "overworld", "levelChanged"))
        .onLoad(() -> {}).build();
driver.receiver().event(recipes, "recipes-reloaded");   // require first, then report
```

## Never

- Never let an `*Register` escape its window: field, lambda, `Executor` (`DispatchRegister.java:31-52`; `CloudLibClient.java:68-79`).
- Never rely on layer order: same-level plugins run concurrently (`PluginDispatcher.java:16-26`); declare `PluginDependency`.
- Never mutate the `MutableList` returned by `PluginLoader.loadPlugin(...)`; it is the validated result.
- Never expect the annotation scan to report a bad plugin; bad shape logs only (`AnnotationPluginLookup.java:73,80-84`).
- Never call annotation lookup before mod loading (`ModList.get()` null) (`AnnotationPluginLookup.java:61-66`).
- Never use `CloudLibClientPlugin.afterBuiltin`: `client/builtin` has no provider (`CloudLibClientPlugin.java:11-12`); use `CloudLibPlugin.builtin` (`InternalPlugin.java:8-11`).
- Never expect a missing dependency to crash unless `Constraint.required`; `optionalRequired` skips, `optional` continues (`PluginLoader.java:43-45,61-84`).
- Never use `PluginLookup.combine(...)` to deduplicate; it only concatenates (`PluginLookup.java:27-35`).
- Never repeat a plugin id in one batch or an overlay id in one register (`PluginLoader.java:30-34`; `OverlayRegisterImpl.java:19-21`).
- Never give an `@Mod` class other than one dist or `@Mod` the sealed base (`CloudLib.java:32`, `CloudLibClient.java:39`, `CloudLibServer.java:10`).
- Never report a state the driver did not `require`, nor require one twice (`LifecycleDriver.java:180-185`).
- Never reuse a state id in one `LifecycleStates`, nor build states on a `static final` holder (`LifecycleStates.java:44-47`).
- Never keep a context after it changes value or is cleared: unload plus event drop (`LifecycleDriver.java:80-86,102-115`); no production caller.
- Never expect the block menu in spectator mode (`BasicEntityBlock.java:37-41`; `test/sync/TestBlock.java:13`).
- Never lose the contract source: `pmd-evidence/framework-rules/fw-06-registration-lifecycle.md`.
