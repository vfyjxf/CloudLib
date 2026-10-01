# Screen input: gestures, pointer and key seams

> When-to-read: you are scripting mouse or keyboard gestures at a live screen, or a hover, a modifier or a held key is not registering and you need to know which seam owns it.

## Mental model

Every gesture this harness performs is dispatched at the live Screen object in GUI-scaled space, with faked pointer and key state standing in for the OS device. A driver `install()`s three seams — `CursorState` (what vanilla's pointer getters answer), `KeyState` (what vanilla's static modifier queries answer) and `RawInputGate` (which drops real device events) — and clears them in `uninstall()`. The mixins reading those seams are compiled in and always applied; nothing happens until a source is installed, so a plain dev client is unaffected. A CloudLib screen recomputes hover only inside its move callback, so every dispatch stores the pointer and re-fires the move first. install/uninstall span the whole run and must be exception-safe: a leaked source leaves the user without a working mouse and keyboard.

## Packages & imports

- `dev.vfyjxf.cloudlib.uitest.input` — `SyntheticInputDriver`, `RealInputDriver`, `CursorState`, `KeyState`, `Keys`, `RawInputGate`.
- `dev.vfyjxf.cloudlib.uitest.api` — `InputDriver`, `InputMode`, `PlayerInput`; a step reaches the run's driver through `TestContext.driver()`.
- `dev.vfyjxf.cloudlib.mixin.uitest` — `MouseHandlerMixin`, `KeyboardHandlerMixin`, `ScreenModifierMixin`, `MouseHandlerAccessor`.

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `InputDriver` (`install()` / `uninstall()` / `parked` / `usesVirtualCursor()`) | the seam lifecycle | `parked` = `-10_000f`; 0,0 is the top-left corner and would hover whatever sits there (`InputDriver.java:19-22,25,28`); uninstall is exception-safe and unconditional (`SyntheticInputDriver.java:63-79`); synthetic uses a virtual cursor, real the OS one (`SyntheticInputDriver.java:96-99`; `RealInputDriver.java:21-24`) |
| `placeCursor(float xGui, float yGui)` | store pointer, refresh hover first | synthetic re-fires the move (`SyntheticInputDriver.java:101-105,183-188`); real warps the OS cursor (`RealInputDriver.java:26-37`) |
| `moveTo` / `mouseDown` / `mouseUp` / `scroll` | one dispatch each | place first, then the Screen callback in GUI space (`SyntheticInputDriver.java:122-151`) |
| `dragTo(…, float deltaX, float deltaY)` | move while a button is held | the drag only starts in the root render hook at ≥3px from the press (`ScenarioBuilder.java:1301-1311`; `DraggableManager.java:24,58,68`) |
| `keyDown` / `keyUp` (Screen, int, int, int) | key with scan code and mask | a missing scan code falls back to `Keys.scanCodeOf`; held modifiers are OR-ed in (`SyntheticInputDriver.java:153-163,190-201`) |
| `charTyped(Screen, int codePoint, int modifiers)` | one character | cast to `char`; lands on whatever the scene focused (`SyntheticInputDriver.java:165-168`) |
| `KeyState.setSource` / `clearSource(Source)` | held-key override | each clear only clears its own owner (`KeyState.java:35-44`) |
| `CursorState.setSource` / `clearSource(Source)` | pointer override | GUI space in, `toPhysicalX/Y` out; the conversion reads Window directly to avoid recursing (`CursorState.java:43-55,78-87`) |
| `RawInputGate.block` / `unblock(Object owner)`; `runSynthetic` / `callSynthetic` | stop real input; let one scripted call through | unblock only by the owner; `blocksNow()` = blocked with no synthetic call in flight; the bypass is a `finally`-balanced depth counter (`RawInputGate.java:44-66,74-91`) |
| `Keys.scanCodeOf` / `isPrintable` / `modifierMaskOf` | gesture helpers | scan code `0` when none; printable = ≥32 except 127 (`Keys.java:23-26,32-34,41-49`) |
| `InputMode.fromString(String)` | parse the run's input mode | only `real`, case-insensitive, differs from synthetic (`InputMode.java:18-20`) |
| `click` / `rightClick` / `clickAt` | three steps: hover, press, release | each step re-resolves the target's bounds on its own frame (`ScenarioBuilder.java:347-357,380-398,1234-1260`) |
| `shiftClick(WidgetSelector)` | modifier as a really held key | keyDown(LEFT_SHIFT) → click → keyUp; shift is in no event payload (`ScenarioBuilder.java:359-365`; `ScreenModifierMixin.java:39-44`) |
| `doubleClick(WidgetSelector)` | two clicks inside the game's window | 30ms settle between them; the game's window is 500ms within 5px (`ScenarioBuilder.java:65,371-379`; `Scene.java:1157-1158`) |
| `drag(from, to)` / `dragTo(from, x, y)` | eight steps | move, press, nudge +1px, leave, move, arrive, settle, drop; both rects travel in scenario state (`ScenarioBuilder.java:410-420,1266-1329`) |
| `typeInto(WidgetSelector, String)` | replace a field's value | focus → Ctrl+A → backspace → type, every leg through the seams (`ScenarioBuilder.java:497-504`) |

## Minimal example

```java
void define(ScenarioBuilder build) {
    build.guiScale(2)
        .openScreen(ProbeScreen::new).awaitScreen(ProbeScreen.class)
        .checkExists(Selectors.byKey("probe"))
        .hover(Selectors.byKey("probe")).checkHovered(Selectors.byKey("probe"))
        .click(Selectors.byKey("probe")).check("the probe fired", ProbeScreen::fired)
        .shiftClick(Selectors.byKey("probe")).checkEquals("shift was held", 1, ProbeScreen::shiftCount)
        .drag(Selectors.byKey("probe"), Selectors.byKey("zone"))
        .focus(Selectors.byKey("field")).typeInto(Selectors.byKey("field"), "hello")
        .screenshot("after").checkCaptured("after");
}
```

Shape drawn from `scenario:cloudlib.widgetClick`, `scenario:cloudlib.gestures`, `scenario:cloudlib.dragDrop` and `scenario:cloudlib.typeAndCapture`.

## Contracts & pitfalls

- Never dispatch at a widget tree directly: a container screen's click callback is what runs its slot path, and a scene takes hover from the screen's move callback (`InputDriver.java:7-11`).
- Must re-fire the move before any press — a stationary synthetic pointer hovers nothing (`SyntheticInputDriver.java:19-25`); `scenario:cloudlib.widgetClick` re-hovers before `assertTree` for that reason (`WidgetClickScenario.java:55-59`).
- Never carry a modifier in the event mask alone: those statics query GLFW against the live keyboard, which is why `KeyState` and `ScreenModifierMixin` exist (`KeyState.java:8-18`; `ScreenModifierMixin.java:10-27`).
- Never let `install()` throw part-way: the accessor cast is guarded and warns instead, so a missing mixin cannot leave a half-installed driver (`SyntheticInputDriver.java:209-227`); `uninstall()` clears every seam unconditionally (`SyntheticInputDriver.java:63-79`).
- Must reach `uninstall()` on every exit path: the run logs `still installed=` right after (`UITestRunner.java:842,850`).
- `install()` also drops a leftover mouse grab without warping, and `MouseHandlerMixin` cancels the grab call while a source is installed (`SyntheticInputDriver.java:203-227`; `MouseHandlerMixin.java:59-64`).
- Never use `InputMode.real` headless: it moves the user's own OS pointer and needs a focused window (`InputMode.java:12-14`; `RealInputDriver.java:16-18`).
- Never expect the gate to cover the window close button (`RawInputGate.java:18`); a scripted call that must reach the real keyboard bodies has to be nested in `runSynthetic`, because the gate cancels them at HEAD (`RawInputGate.java:20-33`; `KeyboardHandlerMixin.java:31-50`).
- Gating is unconditional while blocked: a stray click or keystroke on a backgrounded window would otherwise land mid-run (`MouseHandlerMixin.java:66-85`).

## See also

- [02-scenario-dsl.md](02-scenario-dsl.md) builder vocabulary · [04-embodiment.md](04-embodiment.md) in-world keys, binds and look · [05-capture-export.md](05-capture-export.md) capture steps · [01-engine-sessions.md](01-engine-sessions.md) when the driver is installed and uninstalled
- Library KB [../../docs/kb/_index.md](../../docs/kb/_index.md) — widget/scene semantics; the double-click window and drag threshold live at `Scene.java:1157` and `DraggableManager.java:24`
- Consumer usage: `../../../NimbusProjection/src/dev/java/dev/vfyjxf/nimbus/dev/uitest/`
