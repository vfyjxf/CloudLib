# Plugins, register windows, and the lifecycle driver

> When-to-read: adding a `@PluginMarker` plugin or `@Mod` entry, weighing load order and dispatch concurrency, using a register window, wiring lifecycle states, or registering blocks and items.

## Mental model

A plugin is a `@PluginMarker` class implementing a `ModPlugin` subinterface: a lookup finds instances, `PluginLoader` validates and sorts by dependency, `PluginDispatcher` walks the levels. Only declared edges create order: same-level plugins are unrelated. A register window is a deadline, not a registry; lifecycle is opt-in, its load action gated on reported context and event states.

## Packages & imports

One `import` per name; never shorten paths.

- `dev.vfyjxf.cloudlib.api.plugin`: PluginMarker ModPlugin CloudLibPlugin CloudLibClientPlugin PluginDependency PluginLookup AnnotationPluginLookup SpiPluginLookup PluginLoader PluginDispatcher DispatchQueue DispatchProgress ProgressTracker DependencyGraph PluginLoadingException
- `dev.vfyjxf.cloudlib.api.register.ui`: OverlayRegister
- `dev.vfyjxf.cloudlib.api.ui.overlay`: OverlayEntry OverlayProvider OverlayContext OverlayScope OverlayExclusion
- `dev.vfyjxf.cloudlib.api.ui.base`: Widget
- `dev.vfyjxf.cloudlib.api.util`: Namespace
- `dev.vfyjxf.cloudlib.api.lifecycle`: LifecycleStates LifecycleState LifecycleDriver LifecycleReceiver LifecycleSource
- `dev.vfyjxf.cloudlib.api.block`: BasicEntityBlock

## API quick reference

Signature | Purpose | Contract
---|---|---
`PluginMarker` | opt-in | `PluginMarker.java:11-13`: RUNTIME, TYPE; public, non-abstract, public no-arg ctor, `static` if nested.
`Namespace ModPlugin.pluginId()` / `Set<PluginDependency> ModPlugin.dependencies()` | id | duplicate id in a batch -> IllegalStateException (`PluginLoader.java:30-34`); deps default empty.
`PluginDependency(Namespace, Order, Constraint)` | edge | `PluginDependency.java:5-24`: nested `Order{before,after,none}`, `Constraint{required,optional,optionalRequired}`; `none`/absent target -> no edge (`PluginLoader.java:43-45`).
`AnnotationPluginLookup.of(Class<T>[, Class<? extends Annotation>])` | scan | `AnnotationPluginLookup.java:61-66`: needs mod loading started; failures only logged (`AnnotationPluginLookup.java:69,73,80-84`).
`PluginLookup.combine(PluginLookup<T>)` | merge | `PluginLookup.java:27-35`: concatenates, no dedupe; usual partner `SpiPluginLookup`.
`PluginLoader.loadPlugin(Logger, String, PluginLookup<T>) -> MutableList<T>` | load | validated final state.
`PluginLoader.loadAndDispatcher(Logger, String, PluginLookup<T>[, Executor])` | setup | 3 args -> common pool; a 4th names your executor.
`PluginDispatcher.dispatch(Consumer<T>[, DispatchProgress])` / `dispatchSequential(Consumer<T>)` | run | `PluginDispatcher.java:16-26`: levels sequential, members concurrent, failures -> `PluginLoadingException`; sequential variant plain (`PluginDispatcher.java:69-114`).
`PluginDispatcher.createQueue() -> DispatchQueue<T>` / `DispatchQueue.enqueue([String,] Consumer<T>)` / `execute([ProgressTracker])` | queue | reusable; each `execute` replays the contents.
`ProgressTracker.phase([String,] float) -> DispatchProgress` / `withListener` / `percentage()` / `logTimings(Logger[, String])` | progress | weight > 0; phases concurrent; `percentage()` 0..100.
`DependencyGraph.build(Collection<T>)` / `buildFromSorted` / `pluginById(Namespace)` | levels | `DependencyGraph.java:106-108`: `build` throws CyclePresentException; unknown id -> null.
`PluginLoadingException.failures()` | fails | `PluginLoadingException.java:17-19`: causes also suppressed.
`CloudLibPlugin.builtin` / `afterBuiltin` | builtin | `CloudLibPlugin.java:10`: `ofMod("builtin")` = `cloudlib:builtin`; `cloudlib:client/builtin` has no provider (`CloudLibClientPlugin.java:11`).
`CloudLibClientPlugin.registerOverlay(OverlayRegister)` / `OverlayRegister.register(OverlayEntry<T>)` | hook | `CloudLibClientPlugin.java:14` empty by default, called from the client entry (`CloudLibClient.java:50-52`); `@ApiStatus.NonExtendable`; duplicate id -> IllegalArgumentException (`OverlayRegisterImpl.java:19-21`).
`OverlayEntry.screen(...)` / `global(...)` / `List<Rect2i> OverlayExclusion<T>.areas(T, OverlayContext)` / `fixed(int,int,int,int)` | slots | `OverlayEntry.java:35,59`: one shape, Namespace or String id, optional `OverlayExclusion<T>`, `OverlayScope{screen,global}`; `OverlayExclusion.java:16,21`: GUI-scaled `net.minecraft.client.renderer.Rect2i`.
`OverlayProvider.create(OverlayContext)` / `OverlayContext(Screen, Minecraft, int, int, double)` / `is(Class)` | state | `OverlayProvider.java:19-20`: null -> inactive; `OverlayContext.java:12,14-17`: screen nullable, minecraft not.
`BasicEntityBlock(<DeferredHolder>, @Nullable MenuInfo<?,?>, Properties)` | block | entity from the holder; `BasicEntityBlock.java:37-41` never yields a menu provider, so spectators get none.
`LifecycleStates.create(String)` / `context(String[, Class<T>])` / `event(...)` / `LifecycleDriver.builder(String)` / `Builder.require/source/onLoad/build` / `LifecycleReceiver.context(LifecycleState<T>, @Nullable T, String)` / `event` / `clear` / `reload` / `loadNow` | states | `LifecycleDriver.java:180-185,208-214`: doubled `require` or unrequired state throws; `LifecycleDriver.java:80-86,102-115`: context change/clear unloads, resets events.

## Minimal example

```java
@PluginMarker
public final class ExampleClientPlugin implements CloudLibClientPlugin {
    @Override public Namespace pluginId() { return Namespace.of("example", "main"); }
    @Override public void registerOverlay(OverlayRegister register) {
        register.register(OverlayEntry.<Widget>global(Namespace.of("example", "panel"), ctx -> null));
    }
}
```

<!-- sample:PluginRegisterSamples#declareAnnotatedPlugin --> <!-- sample:PluginRegisterSamples#loadPluginsInDependencyOrder --> <!-- sample:PluginRegisterSamples#dispatchPluginsInParallel --> <!-- sample:PluginRegisterSamples#trackLoadProgress --> <!-- sample:PluginRegisterSamples#driveLifecycle --> <!-- sample:PluginRegisterSamples#registerOverlayInWindow -->

## Contracts & pitfalls

- A `*Register` never escapes its callback: no field, no field-initializer lambda, no `CompletableFuture.*`/`Executor.*` hand-off; same-file static calls are legal.
- The window seals on apply (Nimbus `DispatchRegister.java:31-52`; `CloudLibClient.java:68-79` hands it out and drops it).
- Order is never implied: capture order is per level, so a last-wins domain shared by two plugins collides at random; beating the builtin needs your own `PluginDependency` (`PluginDispatcher.java:16-26`).
- Scan mistakes only log: non-public class, parameter-only ctor, non-static inner class, missing `@PluginMarker`, no implemented interface (`AnnotationPluginLookup.java:69,73,80-84`).
- Fatal means `Constraint.required` alone; `optional` warns at most, `optionalRequired` drops that plugin (`PluginLoader.java:61-84`).
- Never append to `PluginLoader.loadPlugin(...)`'s result: the required-closure check ran.
- `CloudLibClientPlugin.afterBuiltin` dangles: nothing provides `cloudlib:client/builtin` (`CloudLibClientPlugin.java:11-12`); use your own `PluginDependency` on `CloudLibPlugin.builtin`, provided by `InternalPlugin.java:8-11`.
- A duplicate state id throws where minted - a class-init failure on a `static final`; require a state before reporting it.
- `CloudLibPlugin` runs on both dists; each `@Mod` class declares one dist, the sealed base none (`CloudLib.java:32`, `CloudLibClient.java:39`, `CloudLibServer.java:10`); with no dist, the dedicated server builds the client entry.
- Lifecycle has no production callers - tests freeze it; block usage: `test/sync/TestBlock.java:13`.
- fixed from v2: Order/Constraint nested in PluginDependency; public no-arg plugin ctor overrides the private-ctor convention; Rect2i vanilla net.minecraft.client.renderer; Widget a class; BasicEntityBlock ctor protected.

## See also

- [Registration & lifecycle rules, FR-01..05/M1/M6](fw-06-registration-lifecycle.md)
- [Data sync & events](08-data-sync-events.md)
- [Canvas & misc](11-canvas-misc.md)
- [Widget tree, `Widget`](01-widget-tree.md)
