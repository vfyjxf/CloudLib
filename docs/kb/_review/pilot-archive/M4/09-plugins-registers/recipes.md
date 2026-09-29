# 09-plugins-registers — recipes

> When to read: writing a plugin class or wiring overlay/lifecycle hooks.

## Declare a plugin class

Scenario: one ordering edge.

```java
@PluginMarker
public static final class ExampleClientPlugin implements CloudLibClientPlugin {
    @Override public Namespace pluginId() { return Namespace.of("example", "main"); }

    @Override public Set<PluginDependency> dependencies() {
        return Set.of(new PluginDependency(CloudLibPlugin.builtin, Order.after, Constraint.required));
    }

    @Override public void registerOverlay(OverlayRegister register) { registerOverlayInWindow(register); }
}
```

<!-- sample:PluginRegisterSamples#declareAnnotatedPlugin -->

Contract: public, non-abstract, public no-arg ctor, nested `static` (`PluginMarker.java:11-13`).
Contract: `Order{before,after,none}` / `Constraint{required,optional,optionalRequired}` (`PluginDependency.java:5-24`).
Contract: `CloudLibPlugin.builtin` = `ofMod("builtin")` (`CloudLibPlugin.java:10`); the client id has no provider (`CloudLibClientPlugin.java:11`), `registerOverlay` is empty (`:14`), the client entry loads plugins (`CloudLibClient.java:50-52`).

## Load plugins in dependency order

Scenario: call after mod loading starts.

```java
public static ImmutableList<CloudLibClientPlugin> loadPluginsInDependencyOrder() {
    return PluginLoader.loadPlugin(logger, "Example Plugins", AnnotationPluginLookup.of(CloudLibClientPlugin.class))
            .toImmutable();
}
```

Contract: never mutate the returned list; `combine` only concatenates (`PluginLookup.java:27-35`).

## Dispatch events in parallel, batch the rest

Scenario: same-level runs concurrent.

```java
PluginDispatcher<CloudLibClientPlugin> dispatcher = PluginLoader.loadAndDispatcher(
    logger, "Example Plugins", AnnotationPluginLookup.of(CloudLibClientPlugin.class), Runnable::run);
ProgressTracker tracker = new ProgressTracker();
dispatcher.dispatch(CloudLibClientPlugin::pluginId, tracker.phase("plugin-ids"));
dispatcher.createQueue().enqueue("dependencies", plugin -> plugin.dependencies()).execute(tracker);
tracker.logTimings(logger, "Example Plugins");
```

<!-- sample:PluginRegisterSamples#dispatchPluginsInParallel -->

Contract: levels serial, same-level concurrent (`PluginDispatcher.java:16-26`); `dispatchSequential` when unsafe (`:69-114`); failures are `PluginLoadingException`, causes suppressed (`PluginLoadingException.java:17-19`).

## Track weighted load progress

Scenario: phases feed a percentage.

```java
ProgressTracker tracker = new ProgressTracker().withListener(t -> {});
dispatcher.dispatch(CloudLibClientPlugin::pluginId, tracker.phase(1f));
return tracker.percentage();
```

Contract: must keep every phase weight above 0.

## Drive a lifecycle load

Scenario: loads when required states report.

```java
LifecycleStates states = LifecycleStates.create("example");
LifecycleState<String> level = states.context("level", String.class);
LifecycleState<Void> recipes = states.event("recipes");
return LifecycleDriver.builder("example-data").require(level).require(recipes)
        .source(receiver -> receiver.context(level, "overworld", "levelChanged")).onLoad(onLoad).build();
```

Contract: must `require` before reporting; a changed or cleared context unloads and resets events (`LifecycleDriver.java:180-185,80-86,102-115`).

## Register an overlay in the window

Scenario: the handle dies with the callback.

```java
public static void registerOverlayInWindow(OverlayRegister register) {
    register.register(OverlayEntry.<Widget>global(Namespace.of("example", "panel"), context -> null));
}
```

<!-- sample:PluginRegisterSamples#registerOverlayInWindow -->

Contract: never store or capture the `register` handle, or hand it to an executor (`DispatchRegister.java:31-52`, `CloudLibClient.java:68-79`).
Contract: `screen`/`global` take `Namespace`/`String` ids (`OverlayEntry.java:35,59`); null provider result = inactive (`OverlayProvider.java:19-20`); `OverlayContext.screen` nullable (`OverlayContext.java:12,17`); `fixed` = static (`OverlayExclusion.java:16,21`).
