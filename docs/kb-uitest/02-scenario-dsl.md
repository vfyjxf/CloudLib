# Scenario DSL and step vocabulary

> When-to-read: you are writing a scenario — the `@ClientScenario` annotation, `ScenarioBuilder`'s steps, the contexts a body gets, selectors, tree baselines, and the status/error enums.

## Mental model

A scenario is one annotated class with `public void define(ScenarioBuilder)`; the annotation carries name, tags, session tier and timing. The builder records `Step` records; an unfinished body calls `TestContext.repeat`. It runs with a `TestContext` and, in a world, a `ServerContext` that submits to the server and holds the clock until it has run. Assertions never throw: they record a `CheckResult` and roll into a scenario status.

## Packages & imports

- `dev.vfyjxf.cloudlib.uitest.api` — the DSL: annotation, builder, steps, contexts, selectors, enums.
- `dev.vfyjxf.cloudlib.uitest` — `ScenarioRegistry`, the scan; `dev.vfyjxf.cloudlib.uitest.mp` — segments expanding through the same builder (06-mp-harness.md).
- `dev.vfyjxf.cloudlib.api.ui.base` / `dev.vfyjxf.cloudlib.api.math` — the widget, scene and Rect types; semantics are the library KB's.

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `@ClientScenario(name, tags, group, requiresWorld, hideGui, guiScale, settleMs, timeoutMs, scenarioTimeoutMs, session)` | metadata | reflectively read (`ScenarioRegistry.java:126`); defaults stay visible |
| `define(ScenarioBuilder)` / `ScenarioRegistry.scan()` / `names()` | entry, discovery | public no-arg ctor + this method; all mods, sorted, first wins (`ScenarioRegistry.java:68,89,97`) |
| `group(String, Runnable)` / `repeat(int, Runnable)` / `log(String)` / `action(String, Consumer<TestContext>)` | structure | nested groups join `/`; action takes a frame (`ScenarioBuilder.java:132,143,198,211`) |
| `teardown(Runnable)` / `teardownServer(Runnable)` / `step(StepKind, String, StepBody)` | cleanup, escape hatch | run after an abort; `teardown` is deferred (plain statements, no builder calls), `teardownServer` is define-time DSL; indices 1000/2000 (`ScenarioBuilder.java:158,180,192,51,53`) |
| `settleMs(int)` / `timeoutMs(int)` / `guiScale(int)` / `hideGui(boolean)` | tuning | 0 = scenario default; pins beat the run's (`ScenarioBuilder.java:120,126,108,114`) |
| `setBlock(int,int,int,BlockState)` `fill(int,int,int,int,int,int,BlockState)` `clearArea(int,int,int,int,int,int)` `withBlockEntity(int,int,int,Consumer<BlockEntity>)` `teleportPlayer(double,double,double)` `yawPitch(float,float)` `giveItem(ResourceLocation,int)` `runCommand(String)` `serverTicks(int)` `awaitClientChunk(int,int)` `awaitClientBlockEntity(int,int,int)` | world steps | builder-side coords, not the `MpServerContext` overload; submit once, repeat until run; block entities land later (`ScenarioBuilder.java:221-326`) |
| `openScreen(Supplier<Screen>)` / `awaitScreen(Class)` / `closeScreen()` | screen stack | `setScreen` mounts the scene (`ScenarioBuilder.java:340,346,356`) |
| `hover` `click` `rightClick` `shiftClick` `doubleClick` `clickAt` `scroll` `drag` `dragTo` `focus` `blur` | pointer gestures | target re-resolved each frame (`ScenarioBuilder.java:366-459`) |
| `key` `keyDown` `keyUp` `type` `typeInto` | keyboard gestures | `\n`/`\t` = enter/tab; `typeInto` = focus, ctrl+A, backspace, type (`ScenarioBuilder.java:465,479,499,522`) |
| `turn` `lookSweep` pressKey/holdKey/releaseKey pressBind/holdBind/releaseBind `hotbarSlot` `typeText` `jump` `sneak` `attack` `useItem` `pickBlock` mouseDown/mouseUp `scrollWorld` `releasePlayerInput` | embodied input | 04-embodiment.md (`ScenarioBuilder.java:541-759`) |
| `frames` `ticks` `waitMs` `waitUntil` `waitUntilServer` `waitForText`; `state()` `log()`; `driver()` `pipeline()` `playerInput()` `serverOrThrow()` `sceneOrThrow()` `screenOrThrow()` | holds and the step's surface | holds repeat until satisfied; state hands values on; throw accessors fail (`ScenarioBuilder.java:796-864`; `TestContext.java:332,337,252,343,164,180,175,190,276,262`) |
| `check(label, BooleanSupplier[, Supplier<String>])` / `checkEquals(label, expected, Supplier)` / `checkExists` `checkNotExists` `checkCount` `checkVisible` `checkFocused` `checkHovered` `checkClass` `checkBounds` `checkScreen` `checkStatePresent` `checkEqualsState` | assertions | detail read on the step's frame; recorded, not thrown (`ScenarioBuilder.java:879,891,897,913,927,937-1019`) |
| `screenshot` `screenshotElement` `screenshotSurface` `screenshotSequence` `checkCaptured` `checkCapturedSequence` `timelineRecord` `timelineFrames`; `assertTree()` `updateTreeGolden()` `goldenImage(label, pct, mse)`; `TreeSnapshots` / `TreeDiff` | captures, baselines | zero-arg tree steps key off the scenario name; update-golden records; snapshot needs no rendering (`ScenarioBuilder.java:1038,1051,1077,1102,1127-1201`; `TreeSnapshots.java:15`; `TreeDiff.java:12`) |
| `Scenes.sceneOf` / `sceneOrThrow` / `overlaySceneOf`; `resolve` / `single` / `clickable(WidgetSelector)` | scene and target | overlay only for a screen that is not a BasicScreen (`Scenes.java:27,42,57`; `TestContext.java:307`) |
| `ServerContext.run(TestContext, String, Runnable)` / `poll(TestContext, String, Supplier)` | server handshake | submit once, repeat until done (`ServerContext.java:73,86,185`) |
| `Selectors.byKey` `byType` `byStyleId` `byPath` `nth` `first` `byInspectionValue` `all` `pathOf` | selectors | a widget's key comes from `Widget.setKey(@Nullable Object)` (`Widget.java:314`; library api [01-widget-tree.md](../../docs/kb/01-widget-tree.md)); resolved at step time; a path is `Type#index` joined `.` (`Selectors.java:30-88`) |
| `ErrorPolicy.abortScenario` / `continueScenario` / `abortRun`; `Status.pass` / `skipped` / `fail` / `error` / `hung`, `worst` | outcomes | `abortScenario` jumps to teardown, `continueScenario` keeps going; rank hung > error > fail > skipped > pass; a failing step obeys it (`ErrorPolicy.java:11-21`; `Status.java:52,56`; `UITestRunner.java:1017`) |

## Minimal example

```java
@ClientScenario(name = "my.panel", group = "suite", tags = {"suite"}, hideGui = true)
public final class MyPanelScenario {
    public void define(ScenarioBuilder build) {
        build.guiScale(2).openScreen(MyScreen::new).awaitScreen(MyScreen.class)
                .checkExists(Selectors.byKey("my.panel")).click(Selectors.byKey("my.panel"))
                .waitUntil("the panel reacted", () -> MyScreen.acted)
                .screenshot("panel").checkCaptured("panel")
                .teardown(() -> Minecraft.getInstance().setScreen(null));
    }
}
```

Drawn from `scenario:cloudlib.widgetClick`, `scenario:cloudlib.serverWorld`, `scenario:cloudlib.gestures`, `scenario:cloudlib.overlayScene`, `scenario:cloudlib.sessionShared`, `scenario:cloudlib.sessionReenter`, `scenario:cloudlib.sessionFresh`, `scenario:nimbus.interaction`, `scenario:nimbus.lookSweep`.

## Contracts & pitfalls

- Never wait with a loop or a sleep: call `repeat`, which re-runs the body next frame; the wait budget times it out (`TestContext.java:337`; `UITestRunner.java:982`).
- A repeating step keeps its counters in the body's closure, not a builder field (`ScenarioBuilder.java:46`).
- A widget step may not resolve: `single`/`clickable` throw on zero-or-many matches, a zero-sized widget, an off-screen rect, or another widget at the hit test (`TestContext.java:286,294,310,322`).
- Never assert on a capture in the frame that queued it; the pipeline's per-frame rule is [05-capture-export.md](05-capture-export.md)'s (`TestContext.java:222`).
- Cleanup belongs in `teardown`/`teardownServer`; `hideGui` defaults false because the in-world layer is inert under a hidden HUD (`ScenarioBuilder.java:158`; `ClientScenario.java:39`).

## See also

- [01-engine-sessions.md](01-engine-sessions.md) sessions and report · [03-ui-input.md](03-ui-input.md) input · [04-embodiment.md](04-embodiment.md) player input · [05-capture-export.md](05-capture-export.md) captures · [06-mp-harness.md](06-mp-harness.md) multi-process · [07-integration.md](07-integration.md) gradle
- Library KB: `../../docs/kb/_index.md` (widget, scene, rich text) and `../../../NimbusProjection/docs/kb/_index.md` (consumer).
