# Widget tree: one primitive

> When-to-read: custom widgets, child composition, mount/unmount lifecycle, listeners, focus, dragging.

## Mental model

`Widget` is a concrete class with no abstract members — listeners are the only extension point (`Widget.java:75`). It alone carries rendering, input, its taffy layout leaf, data and performers, while a `Scene` pairs the widget tree with a parallel taffy tree: identity in one, geometry in the other. Widgets run `created → initialized → mounted → unmounted → destroyed` (`Lifecycle.java:4`), and scene/context/path/layout answer only while mounted.

## Packages & imports

- `dev.vfyjxf.cloudlib.api.ui.base`: Widget CompositeWidget WidgetGroup Scene SceneContext SceneHandle Lifecycle SceneLayer FocusNode WidgetTree WidgetPath
- `dev.vfyjxf.cloudlib.api.ui.event`: WidgetEvent InputEvent InputEvents
- `dev.vfyjxf.cloudlib.api.ui.effect`: Effect UIEffects
- `dev.vfyjxf.cloudlib.api.ui.floating`: FloatingEffect FloatingPlacement FloatingMiddlewares FloatingMiddleware
- `dev.vfyjxf.cloudlib.api.ui.drag`: DragProvider DragConsumer DraggableElement DragContext
- `dev.vfyjxf.cloudlib.api.event`: EventDefinition EventDispatch
- `dev.vfyjxf.cloudlib.api.event.context`: BubbleContext InterruptibleContext
- `WidgetEvent.OnMount`, `WidgetTree.TraversalControl`: no import
- `net.minecraft.client.gui.GuiGraphics`, `org.jspecify.annotations.Nullable`
- `nodeId()` returns taffy's `dev.vfyjxf.taffy.tree.NodeId`; take it with `var`

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `Widget` (`Widget.java:75`) / `renderInternal(SceneCanvas,int,int,float)` / `lifecycle()` (`Widget.java:293`) | primitive | concrete, no abstract methods; extend with listeners; `renderInternal` draws; lowercase lifecycle constants |
| `scene()` / `context()` / `path()` / `layout()` (`Widget.java:297-325`) | accessors | IAE unmounted; `layout()` also before the layout pass (`Widget.java:1372`) |
| `NodeId nodeId()` | node | made by `mount()` pre-dispatch, valid in `onMount` (`Widget.java:380`); only `destroy()` clears (`Widget.java:439`) |
| `onInit/onMount/onUnmount/onDestroy(WidgetEvent.On*)` / `SceneHandle.onCleanup(Runnable)` (`SceneHandle.java:68`) | lifecycle | `onMount(Scene,SceneContext,SceneHandle)`, `onUnmount()` no args; cleanup LIFO, before `onUnmount` (`Widget.java:425`, `SceneHandle.java:120`), never on `Widget`; `SceneHandle.scene()` outlives it |
| `onTick(WidgetEvent.OnTick)` / `setTickable(boolean)` / `tick()` | tick | a tick listener implies tickable (`Widget.java:453`) |
| `onEvent(EventDefinition<T>,T)` / `when(E,E)` / `onMouseClicked(...)` | events | input listener `(InputContext,BubbleContext) -> EventDispatch`; `destroy()` clears all listeners, `onTick`/`onMount` included (`Widget.java:441`) |
| `DragProvider.scenario` / `DragConsumer.scenario` | drag endpoints | provider: `w.addWeakPerformer(DragProvider.scenario, DragProvider.fromWidget(w), w)` while mounted, `fromWidget` = `parent()!=null && isMouseOver(input)` (`DragProvider.java:42`); consumer: `consume(el,ctx)` once at release, `true` = handled (`DragConsumer.java:104`) |
| `DraggableElement.draggable(Widget)` / `getStart` / `getCurrent` / `relativePos(w)` / `draggingBounds()` | payload, geometry | `value()` = widget, `originalBounds()` upfront (`SimpleDraggableElement.java:22`); start/current = GUI-scaled OS `FloatPos` in scene space; `relativePos(w)` local, `draggingBounds()` the dragged rect; typed `getContent`/`setContent`; `addAcceptableArea` no-op (`DragContextImpl.java:35`) |
| `InputContext` (`InputContext.java:13`) / `onEvent(InputEvents.onMouseMoved, (x,y,ctx) -> …)` | pointer | `(key,mouseX,mouseY,modifiers,action)` scene space; `mouseRelative(w)` local coords, `isLeftClick()`; no `onMouseMoved` helper; hit-test target only, no capture/bubble (`InputEvents.java:70`) |
| `setVisible/setActive/setInteractive(boolean)` | flags | inactive = hit-testable, not dispatched; non-interactive = subtree skipped |
| `useStyle(UIStyle)` / `setFocusNode(@Nullable FocusNode)` / `setClickGroup(@Nullable Object)` | style, focus | one `FocusNode` per widget; group members fire `onClickOutside(...)`; 04 |
| `CompositeWidget<T>` / `WidgetGroup<T extends Widget>` / `Widget.mount/unmount/destroy` | tree | `new WidgetGroup<>()`; `<W extends T> W addWidget(W)`; `children(): MutableList<T>`; mount/unmount/destroy package-private — use `addWidget`/`remove` |
| `new Scene(WidgetGroup<? extends Widget>)` with `init()`/`mount(SceneContext)`/`layout()`/`stabilize()`/`tick()`; `Scene.delay` / `Scene.interval` | scene drive | ctor installs root `FocusScopeNode`; delay/interval count ticks; `0` rejected (02) |
| `WidgetTree.findFirst(Widget,boolean,int,Predicate<? super Widget>)` / `walkBreadthFirst(Widget,boolean,int,Visitor)` | walk | `maxDepth -1` = unlimited; `Visitor.visit(Widget,int)` returns `TraversalControl{proceed,skipChildren,terminate}` |
| `FloatingEffect.create(Widget,FloatingPlacement,FloatingMiddleware...)` / `UIEffects.floating(...)` / `FloatingMiddlewares.offset(int[,int])` / `flip()` / `shift(int)` / `autoPlacement()` | floating | recomputed each layout pass (`FloatingEffect.java:143-147`); default `FloatingPlacement.bottom`; middleware order = argument order |

## Minimal example

```java
WidgetGroup<Widget> panel = new WidgetGroup<>();    // empty
panel.onMount((scene, context, handle) -> {         // 3rd arg = handle
    scene.layoutTree().markDirty(panel.nodeId());   // invalidate node
    handle.onCleanup(() -> panel.removeStyleClass("ready")); // cleanup
});
panel.onTick(() -> {});        // onTick() implies tickable
root.addWidget(panel);         // queued; mounts next render()/stabilize()
Scene scene = new Scene(root); // context via SceneHost (02)
scene.init(); scene.mount(context); scene.layout(); scene.stabilize(); scene.tick();
```

<!-- sample:WidgetTreeSamples#lifecycleListeners -->
<!-- sample:WidgetTreeSamples#visiblePaths -->
<!-- sample:WidgetTreeSamples#focusAndClickGroup -->
<!-- sample:WidgetTreeSamples#floatingPopup -->
<!-- sample:WidgetTreeSamples#dragProvider -->
<!-- sample:WidgetTreeSamples#pointerTracking -->

## Contracts & pitfalls

- Never read `scene()`/`context()`/`path()`/`layout()` in a listener: `mount()` flags mounted after `onMount` (`Widget.java:392`), `unmount()` nulls them first (`Widget.java:422`).
- `tick()` overrides need `super.tick()` (`Widget.java:458`); never forget `setTickable(true)` — `Scene.tick()` skips non-tickable widgets (`Scene.java:523`).
- `addWidget` may queue: a mounted parent mounts the child at the next `render()`/`stabilize()` (`Scene.java:820-838`).
- `Widget.setDraggable(boolean)` / `Widgets.grid()` throw (`Widget.java:1717`, `Widgets.java:40`); use a drag provider.
- Never share a `FocusNode`; set the root `FocusScopeNode` before `new Scene(root)`, else the ctor replaces it.
- Never `setSceneLayer` after mount (stale order caches skip or double-draw). Layers `content`/`floating`/`overlay`.
- Never pass `0` to `Scene.delay`/`Scene.interval`; copy `AncestryView` via `toPath()` before the callback ends (`Scene.java:305,342`).
- Never pair `autoPlacement` with `flip`; style via `useStyle`/`set`/`setVar`, never `widget.style()`.
- Dispatch: capture → target → bubble under `active()` (`Scene.java:1710`); mouse-move alone stops at the hit-test target (`Scene.java:1440`).
- No scene pointer accessor: private `Scene` state drives key synthesis (`Scene.java:1635`); the OS cursor is `ScreenUtil.getMousePos()` (GUI units, none in world mode).
- Drag = left click + ~3px (`DraggableManager.java:24`), driven in `render()`; `ui.drag.DraggableManager` is `@ApiStatus.Internal`; `WidgetEvent` drag events (`onWidgetDragStart`, `onDragStart`) are declared but never dispatched.
- Bypassing `Scene.render` obliges `Scene.renderExtraLayers` (`Scene.java:1121`); `DelegateWidget`/`WidgetWindow` are empty shells.

## See also

- [fw-01 rule](../../../pmd-evidence/framework-rules/fw-01-widget-lifecycle.md) · [style guide](../style-system.md)
- [screens](02-screens-menus.md) · [layout](03-layout.md) · [styles](04-styles-themes.md) · [events](08-data-sync-events.md)
