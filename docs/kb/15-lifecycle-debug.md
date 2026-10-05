# Widget lifecycle, scoped teardown and DevTools

> When-to-read: wiring mount/unmount/cleanup discipline, a listener or timer still firing after its widget is gone, or needing to see what the scene thinks its tree holds.

## Mental model

The scene drives every transition; widgets only react. A widget goes created → initialized → mounted → unmounted → destroyed; you never call mount or destroy. Attach/detach work is flushed inside `stabilize()` and at the end of `render()`, so the tree is never mutated mid-walk. Detaching parks a widget — the scene retains and remounts it — while `destroy()` truly ends it.

## Packages & imports

- `api.ui.base` — `Scene`, `SceneHandle`, `SceneContext`, `SceneHost`, `Lifecycle`
- `api.ui.debug` — `DebugOverlay`, `InspectionInfoCollector`, `InspectionProperty`
- `api.performer` — `Backstage`, `PerformerContainer`
- `ui.debug` — `DebugSceneHost.java`, DevTools internals
- `ui` — `ui.KeyMappings`, `ui.CloudLibCommands`
- `debug` — `debug.DebugConfig`

Prefix `dev.vfyjxf.cloudlib.`; signatures: `01-widget-tree.md`. `[x]` optional; IAE/ISE = argument/state exception; `:NNN` = `Scene.java`.

## API quick reference

|Signature|Purpose|Contract|
|---|---|---|
|`Scene.mount(SceneContext)` `Scene.java:724-730`|attach tree|top-down breadth-first; IAE on an uninitialized widget|
|`Scene.unmountWidget(Widget)` `Scene.java:773-792`|detach subtree|bottom-up; queues each visited widget for destruction|
|`Widget.unmount()` `Widget.java:399-425`|teardown|cleans this handle (`Widget.java:425`), then `onUnmount`|
|`Scene.destroy()` `Scene.java:794-818`, `Scene.java:812-816`|end scene|global handle cleans after the walk, before any `destroy()`|
|`Widget.destroy()` `Widget.java:430-443`|release one|package-private; IAE unless unmounted; nulls key/parent/scene/context/nodeId and listeners|
|`Scene.reuse(Widget)`/`Scene.remountWidget(Widget)` `Scene.java:737-762`, `Scene.java:865-872`|park/restore|both need `unmounted`; retained widgets die only in `Scene.destroy()`|
|`SceneHandle.onCleanup(Runnable)`/`attach(T,V,Attacher<T,V>,Detacher<T,V>)`/`scene()` `SceneHandle.java:56-58`, `SceneHandle.java:68-90`, `SceneHandle.java:114-130`|teardown scope|LIFO; a throw is logged, the rest run; ISE once cleaned; `scene()` = global|
|`Widget.onTick(WidgetEvent.OnTick)`/`setTickable(boolean)` `Widget.java:449-455`; `Scene.java:522-527`|ticking|registering implies tickable; no teardown clears it; tick walks mounted widgets only|
|`Scene.delay(int,Runnable[,Consumer<Runnable>])`/`interval(int[,int],Runnable,Consumer<Runnable>)`/`defer(Runnable)` `Scene.java:226`, `Scene.java:305-322`, `Scene.java:342-359`|timing|Consumer overloads are the cancellable ones|
|`Widget.onEvent(EventDefinition<T>,T)`/`when(E,E)` `Widget.java:247`, `Widget.java:441`; `EventChannel.registerManaged(E,E,Object)` `Event.java:79-88`|listeners|plain registration is strong and dies with the channel; the reference overload drops the listener with the reference|
|`Backstage.addWeakPerformer(CompositeScenario<T>,T,Object)` `PerformerContainer.java:54-65`; `MergeablePerformer.java:61-69`, `MergeablePerformer.java:142-158`|weak performer|key == performer ⇒ IAE; a null entry once that key is collected|
|`Widget.collectInspectionInfo(InspectionInfoCollector)`/`inspectionTypeName()` `Widget.java:1773-1782`, `Widget.java:1810-1822`|self-report|override, call super; base covers lifecycle/layout/state/visual; styles re-tagged `style-<category>`|
|`InspectionInfoCollector.create()`/`from(Widget)`/`add(name,value[,category])`/`addWithDefault`/`addFormatted`/`addProperty` `InspectionInfoCollector.java:20-28,34-81,87-101`|collect|plus `getAll`/`getByCategory`/`getCategories`/`isEmpty`; values format at collection (no recursive `toString`); default `basic`|
|`InspectionProperty(String,String,@Nullable String,String)`/`isNonDefault()` `InspectionProperty.java:9-24`|property|a null default ⇒ true; categories `basic`/`layout`/`state`/`visual`/`data`/`vars`|
|`DebugOverlay.isOpen()`/`close()`/`inspectMode()`/`setInspectMode(boolean)`/`select(@Nullable Widget)`/`selected()`/`highlightEnabled()`/`setHighlightEnabled(boolean)`/`contentInsets()` `DebugOverlay.java:19-84`; `ui/debug/DebugOverlayImpl.java:107-109`|inspector|one per scene, own scene + host; outside the inspected layout/events/tick; `select` drops foreign ones|
|`ui.KeyMappings.openDevTools` `ui/KeyMappings.java:21-32`; `Scene.java:1552-1561`|entry|F12, GUI context, category `data.lang.CloudLang.Keys.debug`, mod bus; polled only in `Scene.keyPressed`|
|DevTools window/tree/details `DevToolsWindow.java:30,91`; `WidgetTreeView.java:32,101,167`; `WidgetDetailsView.java:48,156,281`|tooling|chrome/toolbar/menus are square canvas-drawn panels; icons `DevIcons.java:45,60`; colors resolve through `--devtools-*` theme vars (`DebugTheme.java:26`, shipped values in `themes/standard/base.css`, dark code fallbacks); tree rebuilds rows from the inspected tree, re-checks every 20 ticks; details group/name-filter/refresh 1s|
|Highlight renderer `ui/debug/HighlightRenderer.java:29-65`|highlight|box model in screen space from `layoutTree().getLayout(nodeId)`; skips foreign/unmounted widgets|

## Minimal example

```java
WidgetGroup<Widget> panel = new WidgetGroup<>();
panel.onMount((scene, context, handle) -> {          // handle = teardown scope
    scene.interval(20, panel::tick, handle::onCleanup);
    handle.onCleanup(() -> panel.removeStyleClass("live"));
});
DebugOverlay overlay = scene.debugOverlay();
if (overlay != null) overlay.open();
```

<!-- sample:LifecycleDebugSamples#scopedTeardown -->
<!-- sample:LifecycleDebugSamples#parkedWidget -->
<!-- sample:LifecycleDebugSamples#meterInspection -->
<!-- sample:LifecycleDebugSamples#openDevTools -->

## Contracts & pitfalls

- Never mount or destroy a widget by hand — only the scene walks the tree.
- Never put teardown in `onUnmount` alone: the handle already ran, and registering there throws ISE (`Widget.java:425-426`; `SceneHandle.java:69-71`).
- Never expect `removed()` to release a screen's scene; only `onClose()` reaches `scene.destroy()` (`base/BasicScreen.java:64-75`).
- Never leave a widget captured by a lambda on a long-lived scene without a disposer: `Scene.destroy()` clears neither `timedTasks` nor `deferredTasks` (`Scene.java:794-818`).
- No leak detector exists, and nothing asserts a listener outlived its widget (`debug/DebugConfig.java:11-16`; `Scene.java:976-981`): mounted gates and weak registrations are all you get.
- `debugOverlay()` is null outside a dev client. DevTools is development-only and separate, fed by the inspected tree plus each widget's inspection list — tools read the tree, never instrument it.
- The `destroyingWidgets` guard in `reuse(Widget)` is commented out (TODO, `Scene.java:737-750`); the retained path is not self-checking.

**Symptom → cause → fix**

|Symptom|Cause (verified)|Do instead|
|---|---|---|
|IAE "Widget is not mounted!" / NPE from `nodeId()`|access after unmount or destroy, which alone nulls the node (`Widget.java:297-325`, `Widget.java:1375`; `Widget.java:333-335`, `Widget.java:439`)|read `lifecycle()`; take the NodeId in `onMount`|
|a callback fires after its screen closed|destroy cleared the channel; another object still holds the lambda (`Widget.java:441`; `Scene.java:1100`)|use the reference overload|
|a removed child is still drawn|unmount is immediate, destruction waits for the render tail (`CompositeWidget.java:147-157`; `Scene.java:1100`)|let the frame end|
|a built widget never appears|never added, so no walk reaches it (`Scene.java:724`)|`addWidget` it|
|a property missing in the details view|not on a widget in the inspected tree, or the override dropped the category/`super` (`Widget.java:1773-1782`)|pass a category|
|the selection points at something gone|the overlay clears it on its tick (`ui/debug/DebugOverlayImpl.java:258-264`)|re-select, or `select(null)`|
|F12 or ALT+R does nothing|F12 polled only in `Scene.keyPressed`; `refreshUI` never registered nor polled (`ui/KeyMappings.java:13-32`; `Scene.java:1552-1561`)|open via `debugOverlay()`|

## See also

- `01-widget-tree.md`
- `02-screens-menus.md`
- `11-canvas-misc.md`
- `08-data-sync-events.md`
- `14-flex-layout.md`
