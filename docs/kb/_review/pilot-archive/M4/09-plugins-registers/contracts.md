# 09-plugins-registers — contracts

## Never

- Never let a `*Register` escape its callback: no field, no field-initializer capture, no `CompletableFuture.*`/`Executor.*` (`DispatchRegister.java:31-52`, `CloudLibClient.java:68-79`); same-file statics legal.
- Never extend `OverlayRegister` (`@ApiStatus.NonExtendable`); duplicate overlay id throws IAE (`OverlayRegisterImpl.java:19-21`).
- Never expect the scan to report a bad class: bad shapes are logged only, missing `@PluginMarker` or interface vanishes (`AnnotationPluginLookup.java:73,80-84`).
- Never call `AnnotationPluginLookup.of(...)` before mod loading: `ModList` is null (`AnnotationPluginLookup.java:61-66`).
- Never mutate the `PluginLoader.loadPlugin(...)` result — validated state.
- Never use `CloudLibClientPlugin.afterBuiltin`: its id has no provider, so it is fatal (`CloudLibClientPlugin.java:11-12`).
- Never build `LifecycleStates` in a `static final` field, or reuse one id on an instance.
- Never expect global ordering: capture follows levels, same-level last-wins collisions random.

## Must

- Must declare ordering explicitly to beat a builtin; the client id needs a hand-built `PluginDependency` on `CloudLibPlugin.builtin` (`InternalPlugin.java:8-11`).
- Must require a state before reporting: unrequired states are rejected, a changed/cleared context unloads and resets events, and lifecycle is test-only (`LifecycleDriver.java:180-185,80-86,102-115`).
- Must keep `ProgressTracker` weights above 0; duplicate ids ISE, missing `required` is fatal, missing `optionalRequired` skips, `Order.none`/absent target builds no edge (`PluginLoader.java:30-34,61-84,43-45`).
- Must treat graph cycles as `CyclePresentException`; `pluginById` is null when absent (`DependencyGraph.java:102-108`).
- Must give every `@Mod` class exactly one dist; the sealed base carries no `@Mod` (`CloudLib.java:32`, `CloudLibClient.java:39`, `CloudLibServer.java:10`).
- Must see `test/sync/TestBlock.java:13` for block usage; spectator gets no menu (`BasicEntityBlock.java:37-41`).
