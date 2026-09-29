# Plugins, registers & lifecycle

> When-to-read: you declare a plugin, control plugin load order or dispatch, own a `*Register` window, or drive the lifecycle API.

## Mental model

`AnnotationPluginLookup` scans `@PluginMarker` classes; `PluginLoader` validates and sorts; `PluginDispatcher` runs each level concurrently (`plugin/PluginDispatcher.java:16-26`).
Levels are not order: beating a builtin needs an explicit `PluginDependency`.
A register window is a time limit, not a registry: the `*Register` parameter is valid only inside the callback.
`CloudLibPlugin` loads on both sides; `CloudLibClientPlugin` adds `registerOverlay` and is client-entry only (`CloudLibClient.java:50-52`).
Only a missing `Constraint.required` dependency is fatal; the rest stay silent.

## Packages & imports

Left column = package; each name is a FQN. `Namespace` lives in `api.util`, plugin interfaces in `api.plugin`; paths do not shorten.

```text
dev.vfyjxf.cloudlib.api.plugin PluginMarker ModPlugin CloudLibPlugin CloudLibClientPlugin PluginDependency PluginLookup AnnotationPluginLookup SpiPluginLookup PluginLoader PluginDispatcher DispatchQueue DispatchProgress ProgressTracker DependencyGraph PluginLoadingException
dev.vfyjxf.cloudlib.api.register.ui OverlayRegister
dev.vfyjxf.cloudlib.api.ui.overlay OverlayEntry OverlayProvider OverlayContext OverlayScope OverlayExclusion
dev.vfyjxf.cloudlib.api.ui.base Widget
dev.vfyjxf.cloudlib.api.util Namespace
dev.vfyjxf.cloudlib.api.lifecycle LifecycleStates LifecycleState LifecycleDriver LifecycleReceiver LifecycleSource
dev.vfyjxf.cloudlib.api.block BasicEntityBlock
```

## API quick reference

| Signature | Purpose | Contract |
|---|---|---|
| `Namespace ModPlugin.pluginId()` | id | duplicate in one batch throws ISE (`PluginLoader.java:30-34`) |
| `Set<PluginDependency> ModPlugin.dependencies()` | deps | empty by default; `Order.none`/missing target builds no edge (`PluginLoader.java:43-45`) |
| `@PluginMarker` (RUNTIME/TYPE) | mark | public no-arg ctor + non-abstract + nested `static` (`PluginMarker.java:11-13`) |
| `PluginDependency(Namespace, Order, Constraint)` | order | `Order{before,after,none}` / `Constraint{required,optional,optionalRequired}` (`PluginDependency.java:5-24`); missing `required` fatal, `optionalRequired` skips (`PluginLoader.java:61-84`) |
| `CloudLibPlugin.builtin` / `afterBuiltin` | builtin | `ofMod("builtin")` (`CloudLibPlugin.java:10`); `client/builtin` has no provider (`CloudLibClientPlugin.java:11`) |
| `AnnotationPluginLookup.of(Class<T>[, Class<? extends Annotation>])` | scan | only after mod loading started (`AnnotationPluginLookup.java:61-66`) |
| `PluginLookup<T>.combine(PluginLookup<T>) → PluginLookup<T>` | merge | pairs with `SpiPluginLookup`; concatenates, no dedupe (`PluginLookup.java:27-35`) |
| `PluginLoader.loadPlugin(Logger, String, PluginLookup<T>) → MutableList<T>` / `loadAndDispatcher(Logger, String, PluginLookup<T>[, Executor]) → PluginDispatcher<T>` | load+run | result is the validated final state; do not mutate. 3-arg uses commonPool; dedicated Executor as 4th arg |
| `PluginDispatcher<T>.dispatch(Consumer<T>[, DispatchProgress])` | run | failures become `PluginLoadingException`; `dispatchSequential` is plain sequential (`PluginDispatcher.java:69-114`) |
| `PluginDispatcher.createQueue() → DispatchQueue<T>`; `enqueue([String,] Consumer<T>)` / `execute([ProgressTracker])` / `ProgressTracker.phase([String,] float) → DispatchProgress`; `withListener` / `percentage()` / `logTimings(Logger[, String])` | queue+track | queue reusable across `execute` calls; weight > 0; phases run concurrently |
| `DependencyGraph.build(Collection<T>)` / `buildFromSorted`; `@Nullable T pluginById(Namespace)` | graph | `build` throws CyclePresentException; unknown id → null (`DependencyGraph.java:102-108`) |
| `MutableList<PluginLoadingException.Failure> PluginLoadingException.failures()` | errors | each cause also lands in suppressed (`PluginLoadingException.java:17-19`) |
| `LifecycleStates.create(String)`; `context(String[, Class<T>])` / `event(...)` | states | duplicate id in one instance throws; building on a `static final` fails |
| `LifecycleDriver.builder(String)` + `Builder.require(LifecycleState<?>)` / `source(LifecycleSource)` / `onLoad(Runnable)` / `build()` | driver | unrequired/duplicate `require` throws (`LifecycleDriver.java:180-185`) |
| `LifecycleReceiver.context(LifecycleState<T>, @Nullable T, String)` / `event` / `clear` / `reload` / `loadNow` | report | changed/cleared context unloads and resets events (`LifecycleDriver.java:80-86,102-115`) |
| `<T extends Widget> void OverlayRegister.register(OverlayEntry<T> entry)` / `default void CloudLibClientPlugin.registerOverlay(OverlayRegister register)` | add | `@ApiStatus.NonExtendable`, duplicate id throws IAE (`OverlayRegisterImpl.java:19-21`); empty default, entry calls each plugin (`CloudLibClientPlugin.java:14`, `CloudLibClient.java:68-79`) |
| `OverlayEntry.screen(Namespace, OverlayProvider<T>[, @Nullable OverlayExclusion<T>])` (also String id) | entry | same shape as `global(...)`; `OverlayScope{screen,global}` (`OverlayEntry.java:35,59`) |
| `@Nullable T OverlayProvider<T>.create(OverlayContext context)`; `OverlayContext(@Nullable Screen, Minecraft, int, int, double)`; `is(Class<? extends Screen>)` | create | null keeps the overlay inactive (`OverlayProvider.java:19-20`); screen nullable, minecraft non-null (`OverlayContext.java:12,17`) |
| `List<Rect2i> OverlayExclusion<T>.areas(T, OverlayContext)`; `fixed(int x, int y, int w, int h)` | areas | `fixed` for static regions (`OverlayExclusion.java:16,21`) |
| `BasicEntityBlock(DeferredHolder<BlockEntityType<?>, BlockEntityType<T>>, @Nullable MenuInfo<?,?>, Properties)` | block | BE via DeferredHolder; menu always null |

## Minimal example

```java
@PluginMarker
public final class ExampleClientPlugin implements CloudLibClientPlugin {
    public Namespace pluginId() { return Namespace.of("example", "main"); }
    public Set<PluginDependency> dependencies() {
        return Set.of(new PluginDependency(CloudLibPlugin.builtin, Order.after, Constraint.required));
    }
    public void registerOverlay(OverlayRegister register) { registerOverlayInWindow(register); }
}
```

`<!-- sample:PluginRegisterSamples#declareAnnotatedPlugin -->` `<!-- sample:PluginRegisterSamples#registerOverlayInWindow -->` `<!-- sample:PluginRegisterSamples#loadPluginsInDependencyOrder -->` `<!-- sample:PluginRegisterSamples#dispatchPluginsInParallel -->` `#trackLoadProgress` `#driveLifecycle`

## Contracts & pitfalls

- **never let a `*Register` escape**: no field, field-initializer lambda, or `CompletableFuture.*`/`Executor.*` hand-off; same-file static calls are legal; the window seals after apply (`DispatchRegister.java:31-52`).
- **must declare order dependencies explicitly**: order is per level, not global; last-wins domains collide randomly.
- **never expect scan errors**: non-public class, parameterized-only ctor and non-static inner class only log; a missing `@PluginMarker` or unimplemented interface vanishes (`AnnotationPluginLookup.java:73,80-84`).
- **`CloudLibClientPlugin.afterBuiltin` dangles**: `cloudlib:client/builtin` has no provider, use is fatal (`CloudLibClientPlugin.java:11-12`); order against builtin via an own `PluginDependency` on `CloudLibPlugin.builtin` (`InternalPlugin.java:8-11`).
- **never mutate `PluginLoader.loadPlugin(...)`'s result**: it is the validated final state; appending bypasses the required-closure check.
- **one dist per `@Mod` class; sealed base stays `@Mod`-free**: a missing dist → dedicated server builds the client entry (`CloudLib.java:32`, `CloudLibClient.java:39`, `CloudLibServer.java:10`).
- **lifecycle has zero production callers**: frozen by tests; require a state before `LifecycleReceiver` reports it.
- Blocks `test/sync/TestBlock.java:13`; spectators skip menus (`BasicEntityBlock.java:37-41`).

## See also

- `pmd-evidence/framework-rules/fw-06-registration-lifecycle.md` (FR-01..05, FR-M1/M6); catalog `_framework-catalog.md` A-03/A-05; events/performer `08-data-sync-events.md`; overlay `11-canvas-misc.md`; `Widget` `01-widget-tree.md`.
