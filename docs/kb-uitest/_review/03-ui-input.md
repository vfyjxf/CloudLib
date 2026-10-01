# Verification: docs/kb-uitest/03-ui-input.md

Subject: `docs/kb-uitest/03-ui-input.md` (8144 B, limit 8192 — unchanged by this audit).
Method: every `File.java:line` anchor opened against source, including the three library files the
gesture contracts depend on (`Scene.java`, `DraggableManager.java` under `src/main/java`). Seam
lifecycle, gesture expansions and each mixin's injection point read in full.
Commands: `python3 docs/kb-uitest/tools/kb_check.py`; byte counts via `stat -f%z`.
Discipline: source wins over prose; no change made where the only issue was stylistic.

## Counts

**41 anchors, 16 distinct source files** — corrected 0, confirmed 41, fabricated 0.
Non-anchor fixes 0. 8144 bytes before and after.

| Result | Count | Detail |
| --- | --- | --- |
| Anchor line wrong | 0 | every anchor lands on the construct the row names |
| Anchor out of range | 0 | deepest anchor `ScenarioBuilder.java:1329` in range |
| Signature/contract claim contradicted | 0 | 15 table rows and 9 pitfall bullets match source |
| One-fact-one-home | 0 | no fact shared with a sibling topic (see boundary note) |
| Scenario tokens | 4 | all registered (spot-checked, below) |
| CJK / link / size / section shape | 0 / 0 / ok / ok | clean |

## Anchor evidence

| Anchor | Lands on | Claim verified |
| --- | --- | --- |
| `InputDriver.java:7-11` | class javadoc | dispatch at the live Screen, never at a widget tree; hover comes from the move callback |
| `InputDriver.java:19-22,25,28` | `parked = -10_000f`, `install()`, `uninstall()` | 0,0 would hover the corner; `usesVirtualCursor()` and `installed()` also present |
| `SyntheticInputDriver.java:19-25` | aiming javadoc | a stationary synthetic pointer hovers nothing |
| `SyntheticInputDriver.java:63-79` | `uninstall()` | exception-safe, unconditional; clears CursorState/KeyState/RawInputGate, re-parks |
| `SyntheticInputDriver.java:96-99` | `usesVirtualCursor()` → true | synthetic uses a virtual cursor |
| `SyntheticInputDriver.java:101-105,183-188` | `placeCursor`, `refreshHover` | stores the pointer, re-fires `screen.mouseMoved` |
| `SyntheticInputDriver.java:122-151` | `moveTo`/`mouseDown`/`mouseUp`/`dragTo`/`scroll` | place first, then the Screen callback, GUI space |
| `SyntheticInputDriver.java:153-163,190-201` | `keyDown`/`keyUp`, `heldModifiers`, `effectiveScanCode` | missing scan code → `Keys.scanCodeOf`; held modifiers OR-ed in |
| `SyntheticInputDriver.java:165-168` | `charTyped` | cast to `char`, delivered to the focused scene |
| `SyntheticInputDriver.java:203-227` | `dropMouseGrabWithoutWarping` | leftover grab dropped without warping; guarded accessor cast warns instead of throwing |
| `RealInputDriver.java:16-18` | class javadoc | needs a focused window; rejected with headless |
| `RealInputDriver.java:21-24` | `usesVirtualCursor()` → false | real drives the OS cursor |
| `RealInputDriver.java:26-37` | `placeCursor`, `warpOsCursor` | `glfwSetCursorPos` via `CursorState.toPhysicalX/Y` |
| `CursorState.java:43-55` | `setSource`, `clearSource(Source owner)` | each clear only clears its own owner |
| `CursorState.java:78-87` | `toPhysicalX`, `toPhysicalY` | converts through the Window's scale |
| `KeyState.java:8-18` | class javadoc | modifier statics query GLFW against the live keyboard |
| `KeyState.java:35-44` | `setSource`, `clearSource` | owner-safe clear |
| `RawInputGate.java:18` | close-button note | the window close button is unaffected |
| `RawInputGate.java:20-33` | synthetic-bypass javadoc | depth counter, `finally`-balanced |
| `RawInputGate.java:44-66` | `block`, `unblock`, `blocksNow` | unblock only by the owner; blocked with no synthetic call in flight |
| `RawInputGate.java:74-91` | `runSynthetic`, `callSynthetic` | depth-raised, always lowered |
| `Keys.java:23-26` | `scanCodeOf` | `0` when the key has no scan code |
| `Keys.java:32-34` | `isPrintable` | `>= 32` except `127` |
| `Keys.java:41-49` | `modifierMaskOf` | the four GLFW modifier bits, else `0` |
| `InputMode.java:12-14` | `real` javadoc | moves the real OS cursor, needs a focused visible window |
| `InputMode.java:18-20` | `fromString` | only `real`, case-insensitive, else synthetic |
| `ScenarioBuilder.java:347-357` | `click`, `rightClick` | hover/press/release, target re-resolved per frame |
| `ScenarioBuilder.java:359-365` | `shiftClick` | keyDown(LEFT_SHIFT) → click → keyUp |
| `ScenarioBuilder.java:65,371-379` | `doubleClickGapMs = 30`, `doubleClick` | 30 ms settle between the two clicks |
| `ScenarioBuilder.java:380-398` | `clickAt` | three steps: hover, press, release |
| `ScenarioBuilder.java:410-420` | `drag`, `dragTo` | gesture delegation |
| `ScenarioBuilder.java:497-504` | `typeInto` | focus → ctrl+A → backspace → type |
| `ScenarioBuilder.java:1234-1260` | `clickGesture`, `hoverBody`, `pressBody`, `releaseBody` | each leg re-resolves bounds |
| `ScenarioBuilder.java:1266-1329` | `dragGesture`…`dragRect` | eight frames; both rects travel in scenario state |
| `ScenarioBuilder.java:1301-1311` | `dispatchDrag` | deltas computed from the stored last point |
| `Scene.java:1157-1158` | `doubleClickThreshold = 500`, `doubleClickRadius = 5` | 500 ms / 5 px |
| `DraggableManager.java:24,58,68` | `minDragDistance = 3 * 3`, `onRender`, distance test | drag starts in the root render hook at ≥3 px |
| `ScreenModifierMixin.java:10-27` | class javadoc | only the three primitives are touched |
| `ScreenModifierMixin.java:39-44` | `hasShiftDown()Z` injection | shift resolves through `KeyState` |
| `MouseHandlerMixin.java:59-64` | `grabMouse()` injection | cancelled while a source is installed or an embodiment is live |
| `MouseHandlerMixin.java:66-85` | `onMove`/`onPress`/`onScroll` injections | gate cancels at HEAD |
| `KeyboardHandlerMixin.java:31-50` | `keyPress`/`charTyped` injections | gate cancels at HEAD |
| `UITestRunner.java:842,850` | `driver.uninstall()`, `still installed=` log | uninstall reached on the exit path |
| `WidgetClickScenario.java:55-59` | re-hover-before-assertTree comment | `scenario:cloudlib.widgetClick` re-hovers for the hovered baseline |

Scenario tokens cited: `cloudlib.widgetClick`, `cloudlib.gestures`, `cloudlib.dragDrop`,
`cloudlib.typeAndCapture` — all registered (`WidgetClickScenario`, `GestureScenario`,
`DragDropScenario`, `TypeAndCaptureScenario`).

## Reported, not fixed

- **Library-KB boundary (soft).** The `drag`/`doubleClick` rows state the library's own thresholds —
  `DraggableManager.java:24` (3 px) and `Scene.java:1157-1158` (500 ms / 5 px). Both are library API
  facts, and the library KB already owns the drag one (`docs/kb/01-widget-tree.md:75`:
  "Drag = left click + ~3px (`DraggableManager.java:24`)"), which `_index.md`'s boundary rule says
  should live "there and only there". Left in place deliberately: the values are load-bearing here
  (they justify `doubleClickGapMs = 30` and the drag's +1 px nudge), the file already links the
  library KB in See also, and every anchor points at library source — but the 04–07/VC verdict should
  decide whether that is a violation worth rewriting.
- **Cosmetic: `unblock` parameter name.** The row spells `unblock(Object owner)`; source is
  `unblock(Object currentOwner)` (`RawInputGate.java:49`; the field is `owner`). Type is correct and
  the set abbreviates signatures throughout, so this was not changed.

## Verdict

**trustworthy** — 41/41 anchors correct, every seam lifecycle, gesture expansion and mixin injection
claim matches source, four scenario references resolve, file byte-identical; one soft library-boundary
observation left for a policy decision, `kb_check.py` PASS 0/0.
