# Plugins, registers and lifecycle cookbook

> When-to-read: writing a `@PluginMarker` plugin, wiring the scan/dispatch pipeline, or registering overlays/lifecycle.

## Declare a plugin the scan can instantiate

`PluginLoader` validates and sorts what the scan instantiates; `PluginDispatcher` runs the levels.

```java
@PluginMarker
public final class ExampleClientPlugin implements CloudLibClientPlugin {
    public Namespace pluginId() {
        return Namespace.of("example", "main");
    }
    public Set<PluginDependency> dependencies() {
        // cloudlib:builtin: the only builtin id provided.
        return Set.of(new PluginDependency(CloudLibPlugin.builtin, Order.after, Constraint.required));
    }
}
```

Signature: `Set<PluginDependency> ModPlugin.dependencies()` defaults empty; `PluginDependency(Namespace, Order, Constraint)`, `Order{before, after, none}`, `Constraint{required, optional, optionalRequired}` (`:5-24`); `CloudLibPlugin.builtin` = `ofMod("builtin")` (`:10`).

Packages: `dev.vfyjxf.cloudlib.api.plugin`; `dev.vfyjxf.cloudlib.api.util` (`Namespace`, not `api`); `dev.vfyjxf.cloudlib.api.register.ui`; `dev.vfyjxf.cloudlib.api.ui.overlay`; `dev.vfyjxf.cloudlib.api.ui.base`; `dev.vfyjxf.cloudlib.api.lifecycle`; never `dev.vfyjxf.cloudlib.plugin`.

Contract: never annotate a non-public, abstract or non-`static` nested class; never omit `@PluginMarker` (`RUNTIME`/`TYPE`) or a `ModPlugin` subinterface -- the scan only logs and it vanishes (`:73,80-84`). must declare exactly one `dist` per `@Mod` class; the sealed base has none (`CloudLib.java:32`, `CloudLibClient.java:39`, `CloudLibServer.java:10`).

## Scan, validate and sort before anything runs

One call rejects duplicate ids, drops plugins with an absent `required` target, returns the rest.

```java
public static ImmutableList<CloudLibClientPlugin> loadPluginsInDependencyOrder() {
    PluginLookup<CloudLibClientPlugin> lookup = AnnotationPluginLookup.of(CloudLibClientPlugin.class)
            .combine(SpiPluginLookup.of(CloudLibClientPlugin.class));
    return PluginLoader.loadPlugin(logger, "Example Plugins", lookup).toImmutable();
}
```

<!-- sample:PluginRegisterSamples#loadPluginsInDependencyOrder -->

Signature: `AnnotationPluginLookup.of(Class<T>[, Class<? extends Annotation>])`, needs mod loading (`:61-66`); `DependencyGraph.build(Collection<T>)`/`buildFromSorted`, `@Nullable T pluginById(Namespace)` returns null if unknown (`:102-108`); `PluginLoadingException.failures()` gives `MutableList<Failure>`, `Failure(Namespace, Throwable cause)`, causes also suppressed (`:17-19`).

Contract: never expect the scan to throw -- duplicate ids throw `IllegalStateException` (`PluginLoader.java:30-34`); an absent `required` target is fatal, an absent `optionalRequired` target skips the plugin, else it warns; `Order.none` or an absent target builds no edge (`:43-45`); `combine` concatenates without dedup (`:27-35`).

never edit the returned list: it is the post-validation state, so appending bypasses the required closure. `CloudLibClientPlugin.builtin`/`afterBuiltin` (`client/builtin`) is unprovided and fatal (`CloudLibClientPlugin.java:11-12`) -- must point your own `PluginDependency` at `CloudLibPlugin.builtin`.

## Dispatch plugin events level by level

`loadAndDispatcher` takes an optional executor: `Runnable::run` here, `commonPool()` for 3 args, a dedicated one as 4th.

```java
PluginDispatcher<CloudLibClientPlugin> dispatcher = PluginLoader.loadAndDispatcher(
        logger, "Example Plugins", AnnotationPluginLookup.of(CloudLibClientPlugin.class));
ProgressTracker tracker = new ProgressTracker().withListener(t -> {});
dispatcher.dispatch(CloudLibClientPlugin::pluginId, tracker.phase("ids", 1f));
dispatcher.createQueue()
        .enqueue("dependencies", plugin -> plugin.dependencies())
        .execute(tracker);
```

<!-- sample:PluginRegisterSamples#dispatchPluginsInParallel -->

Signature: `dispatch(Consumer<T>[, DispatchProgress])`, `dispatchSequential(Consumer<T>)` (`:69-114`), `createQueue() -> DispatchQueue<T>`, `execute([ProgressTracker])` reusable, `enqueue(Consumer<T>)`, `percentage()`, `logTimings(Logger[, String])`.

Contract: never assume global order -- same-level plugins run concurrently and a level must finish first, so must order anything that must win with an explicit `PluginDependency`; last-wins domains collide randomly within one level (`plugin/PluginDispatcher.java:16-26`). never take the raw cause, failures arrive wrapped in `PluginLoadingException`; a phase weight must be `> 0`.

## Load and unload when lifecycle state arrives

`onLoad` runs only after every required state has been reported.

```java
LifecycleStates states = LifecycleStates.create("example");
LifecycleState<String> level = states.context("level", String.class);
LifecycleState<Void> recipes = states.event("recipes");
LifecycleDriver driver = LifecycleDriver.builder("example-data")
        .require(level).require(recipes)
        .source(receiver -> receiver.context(level, "overworld", "levelChanged"))
        .onLoad(onLoad).build();
```

<!-- sample:PluginRegisterSamples#driveLifecycle -->

Signature: `LifecycleStates.create(String)` with `context(String[, Class<T>])`/`event(String[, Class<T>])`; `LifecycleReceiver` also declares `event(LifecycleState<T>, @Nullable T, String)`, `clear(LifecycleState<?>, String)`, `reload(String)`, `loadNow(String)`; `LifecycleDriver.builder(String)` with `Builder.require/source/onLoad/build`.

Contract: never keep `LifecycleStates` in a `static final` field; never report, clear or reload a state the driver did not `require` -- a missing or duplicate requirement throws (`:180-185`), as does a duplicate id on one instance; a context change or clear unloads first and wipes reported events (`LifecycleDriver.java:80-86,102-115`). No production caller, tests pin it.

## Register overlays inside the register window

A `*Register` is a deadline, not a registry: the parameter lives only inside the callback.

```java
@Override
public void registerOverlay(OverlayRegister register) {
    register.register(OverlayEntry.<Widget>global(Namespace.of("example", "panel"),
            context -> null));                      // null provider keeps it inactive
    register.register(OverlayEntry.<Widget>screen(Namespace.of("example", "hud"),
            context -> null,
            OverlayExclusion.fixed(0, 0, 20, 20)));
}
```

<!-- sample:PluginRegisterSamples#registerOverlayInWindow -->

Signature: `screen`/`global` also take a String id and optional `exclusion`, `OverlayScope{screen, global}` (`:35,59`); `@Nullable T OverlayProvider<T>.create(OverlayContext)`; `OverlayContext(@Nullable Screen, Minecraft, int, int, double)` with `is(Class<? extends Screen>)` (`:12,17`); `List<Rect2i> OverlayExclusion<T>.areas(T, OverlayContext)` (`:16,21`); `default void CloudLibClientPlugin.registerOverlay(OverlayRegister)` is empty (`:14`) and runs once per plugin (`CloudLibClient.java:68-79`); `CloudLibPlugin` loads both sides, `CloudLibClientPlugin` client only (`CloudLibClient.java:50-52`).

Contract: never let a `*Register` escape the window -- no field, no field-initializer lambda capture, no `CompletableFuture.*`/`Executor.*`; a same-file static call inside the callback is fine; duplicate ids throw `IllegalArgumentException` (`OverlayRegisterImpl.java:19-21`, `DispatchRegister.java:31-52`) and the interface is `@ApiStatus.NonExtendable`. never signal hidden with a blank widget, `null` is the only inactive answer (`:19-20`); `minecraft` is non-null while `screen` may be null.

## Attach a menu-aware block entity block

`BasicEntityBlock` takes the entity type as a registry holder.

Signature: `protected BasicEntityBlock(DeferredHolder<BlockEntityType<?>, BlockEntityType<T>>, @Nullable MenuInfo<?, ?>, Properties)` -- never build the `BlockEntityType` by hand, must pass the `DeferredHolder` (deferred lookup); a working block: `test/sync/TestBlock.java:13`.

Contract: never expect a spectator to open a menu -- that path goes through `getMenuProvider`, which has no byteBuf for custom data (`BasicEntityBlock.java:37-41`).
