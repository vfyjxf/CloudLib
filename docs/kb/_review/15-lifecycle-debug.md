# Verification: 15-lifecycle-debug.md (A-source-truth, M1 / ≤8192-byte budget)

Verification target: `docs/kb/15-lifecycle-debug.md` (new this session) + companion sample
`src/samples/java/dev/vfyjxf/cloudlib/samples/LifecycleDebugSamples.java` + the routing row in
`docs/kb/_index.md` + the lifecycle/debug packages it documents (`api.ui.base`, `api.ui.debug`,
`api.event`, `api.performer`, `ui`, `ui.debug`, `debug`).
Method (this round, independently re-done — the writer's summary is not trusted): every cited source
line was opened at the anchor itself and at its neighbours (`Scene.java` 200-360/500-530/700-900/
955-1000/1085-1101/1540-1575, `Widget.java` 95-105/230-470/838-855/1025-1095/1355-1445/1755-1833,
`SceneHandle.java` all 142, `DebugOverlay.java` all 85, `DebugOverlayImpl.java` 1-417,
`DevToolsWindow.java` 1-110, `WidgetTreeView.java` 130-158, `WidgetDetailsView.java` 100-237,
`HighlightRenderer.java` all 114, `DebugConfig.java` all 45, `KeyMappings.java` all 33,
`MergeablePerformer.java` all 160, `PerformerContainer.java` all 104, `Event.java` all 107,
`EventHandler.java` all 78, `EventChannel.java`, `InspectionInfoCollector.java` all 104,
`InspectionProperty.java` all 42, `BasicScreen.java` 40-100, `CompositeWidget.java` 100-165,
`WidgetGroup.java`); the whole teardown chain and the whole debug chain were re-derived from source;
the 7 symptom rows were traced one by one; the 5 sample methods were checked for semantics (not just
compilation); the routing row was diffed against the file's `> When-to-read:` line; the
"no leak detector" claim was grepped for before being endorsed.

Final state: `8186 bytes` (≤8192, **6 B headroom**); `python3 docs/kb/tools/kb_check.py`
**PASS — 15 topic files, 0 failures, 0 warnings**; `./gradlew compileSamplesJava` **BUILD SUCCESSFUL**
(re-verified: `LifecycleDebugSamples.class` rebuilt after the sample fix, `15:03:02` vs source `15:02:50`).

## Verification counts

| Item | Count | Verdict |
|---|---|---|
| `File.java:line` anchors (occurrences / distinct `file:range` pairs) | 41 / 40 | 40 of 40 in range, 0 out of range, 0 fabricated (one pair — `Scene.java:1552-1561` — is cited twice, from the table and from the symptom table) |
| individual line numbers inside those anchors | 100 | all 100 ≤ the file's line count |
| API quick-reference rows | 13 | signature + contract traced to source, 0 fabricated |
| pitfall bullets | 4 | 1 over-claimed universal (fixed), 1 wrong path (fixed), 2 exact |
| symptom rows | 7 | all 7 trace to verified behaviour; 1 cause and 1 advice are weak (reported, not rewritten) |
| sample markers / methods | 4 / 5 | 4/4 markers resolve; `guardedAccess` is unreferenced (no marker anywhere) |
| sample semantic defects | 1 | `meterInspection` had a dead branch from `toString().isEmpty()` (fixed) |
| cross-file 8-gram overlap (13 neighbours) | 0.0000% vs 12 files, 0.12% (1 shingle) vs 08 | the single shared shingle is the boilerplate `API quick reference optional IAE ISE IllegalArgument StateException` line, not a fact — no restatement |
| CJK / non-ASCII prose | 0 CJK | (only `→`, `≤`, `—`, `⇒` punctuation) |
| fabricated types / calls / anchors | 0 | the one fabricated-looking call (`EventHandler.registerManaged`) was a wrong owner, fixed below |

## Anchor-by-anchor evidence (actual landing content)

| Anchor | Landing | Verdict |
|---|---|---|
| `Scene.java:724-730` | `WidgetTree.walkBreadthFirst(root,true,-1,…)`, IAE `"Widget: … is not initialized!"` on :725-727, `widget.mount(this, context, handleOf(widget))` :728 | exact — top-down, aborts the walk |
| `Scene.java:773-792` | `unmountWidget`: `createdWidgets.remove` :775, mounted guard :778-780, `walkBottomUp` :783, `w.unmount()` :788, `destroyingWidgets.add(w)` :789 | exact — bottom-up, queues each visited widget |
| `Scene.java:812-816` | `globalHandle.cleanup()` :812, `for (Widget w : destroyingWidgets) w.destroy()` :813-815, `clear()` :816 | exact — global handle after the walk, before any `destroy()` |
| `Widget.java:425` | `scene.cleanupHandle(this);` inside `unmount()`, one line before `listeners(WidgetEvent.onUnmount).onUnmount()` :426 | exact |
| `Widget.java:430-443` | package-private `destroy()`; `"Widget is not unmounted!"` :432-434; parent/key/scene/context/nodeId nulled :435-439; onDestroy dispatch :440; `events().clearAllListeners()` :441; `lifecycle = Lifecycle.destroyed` :442 | exact |
| `Scene.java:737-762,865-872` | `reuse` :737-750 with the commented-out `destroyingWidgets.remove` guard :741-743 and `// TODO:complete the reuse flow` :744; `remountWidget` :752-762; `destroyRetainedWidgets` :865-872, called only from `Scene.destroy()` :817 | exact (grep: `destroyRetainedWidgets` has exactly one call site) |
| `SceneHandle.java:56-58,68-90,114-130` | `scene()` returns `scene.globalHandle` :57; `onCleanup` ISE `"Cannot register cleanup on an already cleaned handle"` :69-71, `push` :72; `attach` = attach + `onCleanup(detacher)` :87-89; `cleanup()` idempotent :115-117, LIFO `pop` with per-action `catch (Exception e)` + log :121-129 | exact, except `Exception` (not `Throwable`) is caught — reported below |
| `Widget.java:449-455` | `onTick` registers then `setTickable(true)` :453; the field's only other assignment site is the public `setTickable(boolean)` :850-852 | exact after the fix |
| `Scene.java:522-527` | `tick()` = `flushStyleDirty()` :518, `runTickTasks()` :519, `walkBreadthFirst(root,true,-1,…)` ticking `widget.tickable()` widgets :522-527 | exact |
| `Scene.java:226,305-322,342-359` | `defer(Runnable)` :226-228; `delay` 2-arg :305-308 and disposable 3-arg :318-322 (both `Checks.checkArgument(delayTicks > 0)`); `interval` 3-arg :342-344 delegating to the 4-arg :354-359 | exact — `interval(initialDelay, intervalTicks, …)`, first int = **initial delay** (see limitations) |
| `Widget.java:247,441` | `eventChannel = EventChannel.create(this)` :247; `events().clearAllListeners()` :441 | anchors land on the channel field and the clear; the row's "strong" half is unanchored (reported) |
| `Event.java:79-88` | javadoc "the listener will be removed when the reference is collected by the GC" + `T registerManaged(T listener, Object reference)` :88 | exact; the same overload exists as `EventChannel.registerManaged(EventDefinition<E>,E,Object)` (EventChannel.java:68) — the row's owner was wrong (fixed) |
| `PerformerContainer.java:54-65` | `addWeak(CompositeScenario<T>,T,Object)` :54-56 → 4-arg :59-66 (three `checkNotNull`s, `computeIfAbsent`, `putWeak(reference, performer, priority)`) | exact; `addWeakPerformer` itself is the real `Backstage.addWeakPerformer(CompositeScenario<T>,T,Object)` :40-45 |
| `MergeablePerformer.java:61-69,142-158` | `putWeak(key, performer, priority)`: `checkArgument(!Objects.equals(key, performer), "key and performer cannot be the same object!")` :64, `WeakReferencePerformerEntry<>(key, performer, priority)` :65; entry class :142-150; `performer()` returns null once `key.get() == null` :152-158 | exact |
| `Widget.java:1773-1782,1810-1822` | `@MustBeInvokedByOverriders collectInspectionInfo` :1773-1778 (basic/layout), :1786-1808 (state/visual/tooltip); style re-tag loop `new InspectionProperty(…, "style-" + prop.category())` :1810-1817; `inspectionTypeName()` :1820-1822 | exact |
| `InspectionInfoCollector.java:20-28,34-81,87-101` | `create()` :20, `from(Widget)` :24; `add(name,value[,category])` :34/:38, `addFormatted` :45, `addWithDefault` :54/:58, `addProperty` :77; `getAll` :87, `getByCategory` :91, `getCategories` :95, `isEmpty` :99 | exact |
| `InspectionProperty.java:9-24` | `record InspectionProperty(String name, String value, @Nullable String defaultValue, String category)` :9; six category constants :11-16; `isNonDefault()` = `defaultValue == null \|\| !defaultValue.equals(value)` :21-24 | exact |
| `DebugOverlay.java:19-84` | interface javadoc "not part of the inspected scene … separate scene … never participates in the inspected scene's layout, hit testing, event bubbling or ticking" :11-14; isOpen/open/close/toggle/inspectMode/setInspectMode/select/selected/highlightEnabled/setHighlightEnabled/contentInsets :24-84 | exact; `open()`/`toggle()` are **not** listed in the row (they stay in [11]) |
| `ui/debug/DebugOverlayImpl.java:107-109` | `select(@Nullable Widget)`: `if (widget != null && widget.scene() != inspected) widget = null;` :108 | exact for a mounted foreign widget; an *unmounted* argument throws from `Widget.scene()` instead of being dropped (reported) |
| `ui/KeyMappings.java:21-32` | `openDevTools` = F12, `KeyConflictContext.GUI`, `KeyModifier.NONE`, category `CloudLang.Keys.debug` :21-28; `register(RegisterKeyMappingsEvent)` registers `openDevTools` only :30-32 | exact; `refreshUI` = ALT+R :13-20 has no other reference anywhere in `src/` (grep) |
| `Scene.java:1552-1561` | `keyPressed` builds the `InputContext`, `keyInput.pressed(KeyMappings.openDevTools)` :1555 → `debugOverlay().toggle()` :1556-1559 | exact — the only poll site |
| `ui/debug/DevToolsWindow.java:29,74-92` | `final class DevToolsWindow extends WidgetGroup<Widget>` :29; `treeView`/`detailsView` :74-75; tool row `UIStyles.sizeOf(buttonSize, buttonSize)` + `flexShrink(0)` :83-92 | exact |
| `WidgetTreeView.java:146-156` | `tick()`: `if (++tickCounter >= 20)`, recount `countWidgets(overlay.inspected().root())`, `refresh()` only when the count changed :147-155 | exact |
| `WidgetDetailsView.java:119-189,229-237` | `scheduleRebuild()` (guard + `scene().defer`) :119-126, `rebuild()` :128-190 with the name filter :143-144 and the category grouping/skipping :172-189, plus the 20-tick refresh `tick()` :229-237 | exact after the retarget below; every clause of the cell now lands inside the range |
| `ui/debug/HighlightRenderer.java:29-65` | `render(hover, selected)` :29-36; `drawWidget` guard `!widget.lifecycle().mounted() \|\| widget.scene() != inspected` :39; `inspected.layoutTree().getLayout(widget.nodeId())` :57 with `catch (RuntimeException)` fallback :63-64; margin/border/padding/content fills :75-84 | exact |
| `Widget.java:425-426` + `SceneHandle.java:69-71` | `cleanupHandle` runs before the onUnmount dispatch; re-registering on a cleaned handle throws ISE | exact |
| `base/BasicScreen.java:64-75` | `onClose()` :65-69 with `scene.destroy()` :68; `removed()` :72-75 does **not** destroy | exact after the path fix |
| `Scene.java:794-818` | `destroy()`: `liveScenes.remove` :795, themeReload unregister :796, overlay `dispose()` :797-804, unmount walk when still mounted :805-811, `globalHandle.cleanup()` :812, destroys :813-815, `destroyRetainedWidgets()` :817 — no clearing of `timedTasks`/`deferredTasks`/`nextTickTasks`/`perRenderTasks` | exact |
| `debug/DebugConfig.java:11-16` + `Scene.java:976-981` | `enableDebug()` = `!FMLEnvironment.production && enableDebug.get()` :13; `debugOverlay()` returns null when false :977, lazily creates the impl :978-980 | exact — the dev gate is double (env + config default) |
| `Widget.java:297-325,333-335,439,1375` | IAE `"Widget is not mounted!"` in `scene()` :298, `context()` :303, `path()` :323; `nodeId()` = `Checks.checkNotNull(nodeId, "Widget is not mounted or destroyed!")` :334; `nodeId = null` :439; `layout()` IAE `"… is not mounted or has no applied layout!"` :1375 | exact |
| `CompositeWidget.java:147-157` + `Scene.java:1100` | `remove(int)` fires onChildRemoved/onRemove, removes from `children` and calls `scene.unmountWidget(widget)` **immediately** :154-157; `cleanWidgets()` is the last statement of `render()` :1100 | exact |
| `Scene.java:724` | mount walk starts at `root` | exact — a never-added widget is never visited |
| `ui/debug/DebugOverlayImpl.java:258-264` | `tick()` nulls `selected` when `selected.scene() != inspected \|\| !selected.lifecycle().mounted()`, same for `hoverTarget` | exact |

## Non-anchor claims re-checked

- **mount/detach order** — `Scene.mount` :721-735 (walkBreadthFirst → `liveScenes.add` → themeReload
  register → `refreshTheme()`); `unmountWidget` :773-792. `rebuildRequired()` :820-856 re-mounts
  `createdWidgets` (init pass :824-830, mount pass :831-838) and `remountWidgets` :840-847; both
  `stabilize()` :881-885 and `render()` :1077-1079 call it after `drainDeferred()`, which is exactly
  what the mental model's "flushes … inside `stabilize()`/`render()`" claims.
- **"you never mount or destroy a widget yourself"** — `Widget.init/mount/unmount/destroy` are all
  package-private (:361, :371, :399, :430), so the only public paths are the `Scene` drive plus
  `addWidget`/`remove` — true, and it does not contradict `Scene.mount(SceneContext)` being public.
- **retained widgets die only in `Scene.destroy()`** — `retainedWidgets` (:662) is added in `reuse`
  (:747), removed in `remountWidget` (:758), and drained only by `destroyRetainedWidgets()` (:865-872),
  whose only call site is :817. `cleanWidgets()` (:858-863) drains `destroyingWidgets`, a different set.
- **tick flag** — `tickable` is written in exactly two places: the field init `false` (:101) and the
  public `setTickable(boolean)` (:850-852). Nothing in the framework resets it, so "no teardown clears
  it" is the accurate form of the original "nothing clears the flag" (which the row's own listed
  setter disproves).
- **teardown handle semantics** — LIFO proven by `push` (:72) + `pop` (:122); ISE proven at :69-71;
  error containment proven by `catch (Exception e) { log.error(…); }` (:125-128) — Exception, not
  Throwable (see limitations).
- **"no leak detector exists"** — grepped before endorsing: no `*Leak*`/`*Gc*`/`*Alloc*.java` in `src/`;
  the only `WeakReference` users are real weak-entry/performer/event logic
  (`MergeablePerformer.performer()`, `Events`, `DragContextImpl`), and the only debug tooling is the
  `DebugConfig.enableDebug()`-gated overlay/DevTools/highlight path. Claim endorsed.
- **"F12 or ALT+R does nothing"** — `KeyMappings.register` registers only `openDevTools` (:31) and the
  only poll is `Scene.keyPressed` :1555; `refreshUI` (:13-20, ALT+R) has no reference anywhere in `src/`.
  Both halves of the claim verified (the keybinding object exists, its handler does not).
- **debug chain** — `DebugOverlayImpl.ensureDebugScene()` :387-401 builds its own `Scene` +
  `DebugSceneHost`; `Scene.renderDebug` :1002-1009 renders it as a phase after the inspected scene
  (`render` :1077-1101, after tooltips and drag ghosts); input is pre-filtered while the overlay is open
  (:289-381); `tickDebug()` :1011-1018 contains failures. "one per scene" matches the single
  `debugOverlay` field (:963).
- **details/tree cadence** — both views refresh on a 20-tick counter (`WidgetTreeView.java:147-155`,
  `WidgetDetailsView.java:229-237` = one second at 20 Hz) and both defer structural mutation to
  `Scene.defer` (the frame's deferred drain), which is what makes "refreshes once per second" true.
- **highlight box model** — colours are documented in the class javadoc :17-19 (margin orange, border
  yellow, padding green, content blue); the cited range covers the fills and the guards.
- **7 symptom rows** — each traced: (1) IAE/NPE from the mounted-gated accessors + `checkNotNull`
  (2) the destroy-time channel clear + an external holder (3) immediate unmount vs destroy in the render
  tail (4) the walk starts at `root` (5) collector/override-backed property loss (6) `tick()` clearing a
  stale selection (7) not-registered/not-polled. Rows 2 and 5 are discussed under limitations.
- **Samples (5/5 semantic, not just compiling)** — `scopedTeardown`: `onMount((scene, context, handle))`
  is the real `WidgetEvent.OnMount` shape, `scene.interval(20, Runnable, Consumer<Runnable>)` is the
  cancellable overload and `handle::onCleanup` is the documented disposer (`Scene.java:339-341`),
  `panel::clear` is reachable because `WidgetGroup` re-publishes `clear()` publicly
  (`WidgetGroup.java:20-22`); `parkedWidget`: `WidgetGroup.remove(Widget)` is public
  (`WidgetGroup.java:15-17`), `lifecycle().unmounted()` is the real gate `reuse`/`remountWidget` check,
  `addWidget` puts it back through `add`'s `case unmounted -> reuse + remountWidget`
  (`CompositeWidget.java:120-123`); `meterInspection` + `MeterWidget`: override +
  `super.collectInspectionInfo`, real `addWithDefault(name, value, default, category)` overload, real
  `getByCategory`, and `MeterWidget extends Widget` is legal because `Widget` is a public concrete class
  with no abstract methods (`Widget.java:75`); the `addWithDefault` default-collapse comment is backed by
  `valueColor` using `isNonDefault()` (`WidgetDetailsView.java:207-208`); `openDevTools`: null gate then
  `open/setInspectMode/setHighlightEnabled/select(null)`, all real interface methods; `guardedAccess`:
  `lifecycle().mounted()` gate before `scene()` is exactly the discipline the file teaches. The one
  semantic bug found (`meterInspection`'s dead `toString()` branch) is fixed below.
- **`_index.md` routing rows** — the 14 row (line 21) and the 15 row (line 32) both match their files'
  `> When-to-read:` lines in substance (same triggers, same order); the 15 row is
  "Managing widget lifecycle (mount/destroy/listener/cleanup discipline) and debugging widget state —
  DevTools, tree inspector, inspection properties, symptom diagnosis" vs the file's
  "managing widget lifecycle (mount/destroy/listener/cleanup discipline) and debugging widget state —
  DevTools, tree inspector, inspection properties, symptom diagnosis" — substance-identical.
  (The rest of the 14/03 pair — 14's anchors, the 03 narrowing, `_review/14-flex-layout.md`, the
  `_review/03-layout.md` addendum — is the parallel validator's scope and was not touched here.)
- **no restatement of 01 / 11 / 02** — mechanically 0 shared 8-grams with 01, 02 and 11 (and with every
  other neighbour except the boilerplate shingle shared with 08). The file defers lifecycle signatures
  to [01] in its `Packages & imports` preamble, keeps `DebugOverlay.open()`/`toggle()` out of its
  signature row (they stay in [11]), and its BasicScreen pitfall adds the `removed()` contrast that [02]
  does not carry.
- **FQN trap** — the file contains no dotted `dev.vfyjxf.cloudlib.*` FQN at all; every reference is a
  bare type name or a `sub/Path.java` file path inside fences, so the FQN rule cannot fire.

## Fixes applied (all in `docs/kb/15-lifecycle-debug.md` unless noted; 8190 → 8186 bytes, −4 B)

1. **BLOCKER — wrong owner on an API the row names.** Row 7 said
   `` `EventHandler.registerManaged(E,E,Object)` ``. `EventHandler` (EventHandler.java:13-78) has no
   `registerManaged` at all — it owns `register/onEvent/when/unregister/clearListeners`. The
   reference-managed overload is `EventChannel.registerManaged(EventDefinition<E>,E,Object)`
   (EventChannel.java:68 → `Event.java:88`), i.e. what `widget.events().registerManaged(…)` calls. The
   row's `(E,E,Object)` shorthand matches the file's own `when(E,E)` convention, so only the owner type
   was swapped: `EventHandler` → `EventChannel` (**0 B**, both 12 characters; `EventChannel` is a real
   type under `api/`, so kb_check's type warning stays silent).
2. **False universal that the row's own setter disproves.** Row 5 said "registering implies tickable
   and nothing clears the flag". `Widget.setTickable(boolean)` is **public** (:850-852) and is the
   documented way to clear it; what is true is that no teardown path touches it (the field is written at
   :101 and :851 only). Now "registering implies tickable and no teardown clears it" (−2 B).
3. **False fact in the mental model.** "only `destroy()` releases the taffy node, the scene links and
   every listener" — `unmount()` already removes the node from the taffy tree (`tree.removeChild` :415,
   `tree.remove` :417) and nulls scene/context/parent (:422-424); `destroy()` only nulls the `nodeId`
   **field** (:439) and clears the listeners (:441). `HighlightRenderer`'s own comment ("node gone from
   the layout tree", :63-64) corroborates that unmount frees the node. Now "while `destroy()` ends it:
   `nodeId` nulled, listeners cleared" (−21 B). Row 2's enumeration ("nulls key/parent/scene/context/
   nodeId; clears every listener") was already correct and is untouched.
4. **Wrong anchor path.** `host/BasicScreen.java:64-75` → `base/BasicScreen.java:64-75`: the class is
   `dev.vfyjxf.cloudlib.api.ui.base.BasicScreen`; there is no `host` package under `cloudlib`
   (**0 B**).
5. **Over-claimed universal.** Pitfall 4's "the mounted gates and the weak registrations are the only
   constraints" ignores `registerManaged(…, int)` (EventChannel.java:50), `registerManaged(…,
   BooleanSupplier)` (:64) and explicit `unregister`, all of which bound a listener's life. Now "the
   main constraints" (**0 B**), which keeps the sentence's point (there is no leak *detector*).
6. **Misleading bare anchor (file's own convention).** The header declares "bare `:n`=Scene.java", but
   symptom row 1 used a bare `:333-335,439` for `Widget.java` — under the stated rule a reader would
   land on Scene.java:333-335 (interval-task javadoc) and :439 (style-flush region), both unrelated.
   Now `Widget.java:333-335,439` (+11 B). After the fix all 6 remaining bare anchors are Scene.java, so
   the header rule holds everywhere.
7. **Loose anchor covering none of its cell's claims (row 12).** `WidgetDetailsView.java:119-142`
   landed on `scheduleRebuild`/`rebuild`, while the cell's name-filter, category-grouping and
   once-per-second refresh live at :143-144, :172-189 and :229-237. Widened to `119-189,229-237` (+8 B),
   so all three clauses of "details groups by category, name-filters, refreshes once per second" now
   fall inside the citation.
8. **Sample semantic defect** (`src/samples/java/dev/vfyjxf/cloudlib/samples/LifecycleDebugSamples.java`,
   not budgeted): `meterInspection` guarded on
   `collector.getByCategory(InspectionProperty.categoryLayout).toString().isEmpty()` — an empty
   `MutableList` prints `"[]"`, never `""`, so the `"missingLayout"` marker was unreachable code. It now
   tests `collector.getByCategory(InspectionProperty.categoryLayout).isEmpty()`, the real query method
   the file's row 9 lists.

## Residual risks / limitations (report-only, not fixed)

1. **6 B headroom.** Any further fact needs an equal cut.
2. **Symptom row 5 misses the strongest verified cause.** Category `layout` is *always* skipped by the
   grouped list (`if (InspectionProperty.categoryLayout.equals(category)) continue;`,
   `WidgetDetailsView.java:178`) even with a name filter active — a widget that tags its own property
   `layout` will never see it in the details view, and the row's advice ("pass a category") is the wrong
   lever for that case. Adding cause + anchor costs ≈40 B, i.e. more than the file's headroom.
3. **"a throwing action is logged, the rest still run"** (row 4) is true for `Exception` only —
   `SceneHandle.cleanup()` catches `Exception`, not `Throwable` (:125), so an `Error` aborts the rest of
   the LIFO drain.
4. **`interval(int[,int],…)` shorthand hides argument order** (row 6): the 2-int overload is
   `interval(initialDelay, intervalTicks, task, disposer)` (`Scene.java:354-359`), the opposite of the
   interval-first reading the bracket form invites. Naming the params costs bytes; nothing else in the
   KB states the order.
5. **Packages & imports is short two entries** — `api.event EventDefinition` (used by row 7's signature)
   and `EventChannel`/`WidgetEvent`; the preamble's "lifecycle signatures [01]" deferral covers it, and
   [01] carries all three. Adding the group costs ≈37 B, i.e. more than the headroom.
6. **`DebugSceneHost.java` and `CloudLibCommands` are pointers, not importable entries** —
   `DebugSceneHost` is package-private (`ui/debug/DebugSceneHost.java:14`) and neither name appears in
   any of the file's facts. Left as-is (the KB uses file-path entries elsewhere, e.g. 12's gradle-plugin
   path); dropping them would fund item 5 if the writer prefers that trade.
7. **Select vs an unmounted widget.** Row 13's "`select` drops a foreign widget" holds for a mounted
   foreign widget; passing an *unmounted* one throws from `Widget.scene()`
   (`DebugOverlayImpl.java:108` → `Widget.java:298`) instead of being dropped. Deliberately not
   re-worded — "foreign" is the case the cell names, and the throw is the same mounted gate the file
   teaches.
8. **The "plain registration is strong" anchor.** Row 7 cites `Widget.java:247,441` — the channel field
   and the destroy-time clear — so the "strong" (non-weak) half of the claim has no line of its own; the
   corroborating code is `Event.register`/`EventChannel.register` → `Events` (no WeakReference on the
   listener path), which the row does not cite.
9. **11/15 overlap on the isolation fact.** [11]'s row says "own scene, outside the inspected scene's
   layout/events, values formatted at collection"; 15's row says "one per scene, its own scene + host,
   outside the inspected layout/events/tick". Zero shared 8-grams and 15 adds the host, tick and
   selection semantics, so this was kept as deliberate specialisation, not restatement.
10. **02/15 overlap on close.** [02] line 25 states "`onClose` runs `scene.destroy()`"; 15's pitfall adds
    the `removed()` contrast, which [02] does not have. Kept (the "never rely on `removed()`" half is
    unique to 15).
11. **Shared signature token with 01.** 15's row 7 writes `Widget.onEvent(EventDefinition<T>,T)`/
    `when(E,E)` — the same token [01] uses in its events row. The facts differ (lifetime/strength vs
    facade), 0 shared 8-grams, but the signature itself is stated twice in the KB.
12. **`guardedAccess` is unreferenced** — no `<!-- sample:LifecycleDebugSamples#guardedAccess -->`
    marker exists in any KB file. Harmless (the class is a compile-only showcase and kb_check only
    validates markers that exist), but it is the one sample method a reader never sees.
13. **Minimal-example skeleton's `scene` is ambient** (line 49) — unlike 01/13, whose skeletons declare
    their locals. Realistic inside a screen or an event handler, but not self-contained.
14. **Symptom row 2 reads as an effect, not a cause.** "the widget's channel was cleared at destroy —
    another object still holds the lambda" is true (the clear is at :441; the firing half is the external
    holder), but the first clause describes the consequence. Left alone to avoid cosmetic churn.
15. **Mental model carries no anchor** — the five-state chain and the flush claim have no `File.java:line`
    of their own ([01] anchors the same chain at `Lifecycle.java:4`). Roughly half the topic files'
    mental models are anchor-free (03/05/07/08/10/11/12/14/15), so this reads as house style rather than
    a violation; noting it because 15's chain duplicates 01's fact without carrying its own anchor.

## Verdict

**Needs fixes — 2 false statements (a wrong API owner in the quick-reference table and a false "only
destroy releases it" in the mental model), 1 false universal in the tick row, 1 over-claimed universal,
1 wrong anchor path, 1 bare anchor that broke the file's own convention, 1 anchor that missed every
claim in its cell, plus 1 dead branch in the companion sample: all 8 fixed; no fabricated anchor, type or
call remains.**
All 40 distinct anchor pairs (41 occurrences, 100 line references) were opened against source — 0 out of
range, 0 fabricated; the 13 table rows and 4 pitfall bullets trace to implementation; the 7 symptom rows
trace to verified behaviour (row 2's phrasing and row 5's missing cause reported, not rewritten); the 5
sample methods are semantically sound after the `meterInspection` fix; no [01]/[02]/[11] fact is restated
(0 shared 8-grams, one boilerplate shingle shared with 08); and the three gates are green
(`8186 B ≤ 8192`, `kb_check.py` PASS 15 files 0 failures / 0 warnings, `compileSamplesJava`
BUILD SUCCESSFUL).

---

## Addendum — 2026-09-29 — post-rewrite re-validation (V5)

The live file was rewritten from scratch by a different writer working only from a fact sheet. This
addendum re-validates the **new** prose against the ancestor text
(`/tmp/kb-rewrite/original/15-lifecycle-debug.md`), the fact contract (`/tmp/kb-rewrite/facts-15.md`) and
`src/main/java/**`. Everything above is history and describes the pre-rewrite file; it is untouched.

**Mechanical parity (old 8186 B → new 8182 B).** All 4 `<!-- sample:LifecycleDebugSamples#… -->` markers
are present byte-identical exactly once. All **43** `File.java:line` anchor atoms of the old file are
present (the rewrite expanded grouping to 54 atoms; 0 dropped, 0 re-pointed). The 5 See-also targets
survive as filenames — but written in code font rather than as markdown links, unlike the old file and
unlike the other topic files; noted, not fixed (10 B would not be enough for five link pairs).

**Fact contract (`## facts` + `## extra`).** Every bullet is represented — the five-state machine, the
stabilize/render flush, park-vs-destroy, both teardown handles, the notation strip, all 13 table rows,
the 4 pitfall groups and all 7 symptom rows. Two source-truth notes:
1. `facts-15.md:43` attributes the commented-out "is destroyed" guard to `Scene.destroy()`
   (`Scene.java:865-872`). Source shows the commented guard is inside **`reuse(Widget)`** at
   `Scene.java:737-750` (lines 741-744), while `destroyRetainedWidgets()` (`:865-872`) contains no guard.
   The rewrite's clause "the `destroyingWidgets` guard in `reuse(Widget)` is commented out
   (TODO, `Scene.java:737-750`)" is the source-true reading — recorded as a correction, not a defect.
2. `onClose()` is the only caller of `scene.destroy()` (`BasicScreen.java:65-68`), matching the pitfall.
   `KeyMappings` registers only `openDevTools` (F12, GUI context, `CloudLang.Keys.debug`); `refreshUI`
   (ALT+R) is never registered nor polled — matching the last symptom row.

**Style recomposition.** 8-word-shingle overlap old↔new: **13.8 %** min-normalised (7.2 % Jaccard);
prose-only: **9.3 %**. Longest shared prose run = 10 tokens ("fed by the inspected tree plus each
widget's inspection list") — a quoted contract clause. Mental model is 4 sentences and freshly worded;
the symptom table keeps only its row facts and re-words every cell.

**Anchors spot-checked against source (all land exactly).** `Scene.java:226, 522-527, 724-730, 737-750,
762, 773-792, 794-818, 812-816, 865-872, 976-981, 1100, 1552-1561`; `SceneHandle.java:56-58, 68-90,
114-130`; `Widget.java:247, 297-300, 325, 333-335, 399, 425-426, 430-443, 449-455, 1375, 1773-1782,
1810-1822`; `CompositeWidget.java:46-50, 147-157`; `BasicScreen.java:64-75`; `DebugConfig.java:11-16`;
`DebugOverlay.java:19-84`; `DebugOverlayImpl.java:107-109, 258-264`; `KeyMappings.java:16-31`;
`DevToolsWindow.java:29, 74-92`; `WidgetTreeView.java:146-156`; `WidgetDetailsView.java:119-189,
229-237`; `HighlightRenderer.java:29-65`; `PerformerContainer.java:54-65`; `MergeablePerformer.java:61-69,
142-158`; `InspectionInfoCollector.java:20-28, 34-81, 87-101`; `InspectionProperty.java:9-24`.

**Fixes applied (1).**
1. Scheduling row: `` `Scene.delay(...)`/`interval(...)`/`defer(Runnable)` `` restored to the full
   signatures `delay(int,Runnable[,Consumer<Runnable>])` / `interval(int[,int],Runnable,Consumer<Runnable>])`
   / `defer(Runnable)` — the rewrite had elided the parameter types that the verbatim-signature rule and
   `facts-15.md:53` require (`Scene.java:305-322, 342-359`).

**Structural note (reported, not fixed).** 2 of the 7 pitfall bullets (`Never mount or destroy a widget by
hand`, the `debugOverlay()`/DevTools bullet) carry no adjacent source anchor. Within the rewrite set this
is the common pattern (08: 17/19 unanchored), so it is flagged to the coordinator rather than patched;
15's 10 B of headroom would not absorb anchors in any case.

**Verdict: rewrite-faithful.** Parity complete, fact contract fully covered (one fact-sheet clause
corrected toward source), style genuinely recomposed, 1 signature elision fixed. Gate state:
`kb_check.py` PASS — 15 topic files, 0 failures, 0 warnings; `wc -c` 8182 ≤ 8192.

## Addendum — 2026-10-06 — DevTools dark redesign (commits e524a97 + 301e08b)

History above is left as written. This addendum records the anchor/fact realignment after the DevTools
overlay was rebuilt on the v2 dark-theme tokens and the new vector icon set.

**What moved (source side).** `DevToolsWindow.java` was rewritten (324 insertions, 146 deletions): the window chrome
is now `canvas.roundedRect` + shadow + hairline (`DebugTheme.radiusWindow`) instead of the `Textures.frame`
nine-slice; the toolbar is 28 px with a "DevTools" wordmark and six semantically grouped tools
(`[pick|highlight] [refresh] [dock] [zoom|scale]`) plus overflow/close; the Dock/Scale/Zoom/Overflow
popups are rounded cards that clamp inside the window bounds; the splitter draws the `DevIcons.grip`
glyph. `DockLayout` dropped its dead `minimized`/`setMinimized`/`canvasInsets`/`isResizing`/
`hitResizeHandle` members — the panel geometry (floating 260 × 80 %, right edge, dock modes) is
unchanged. `WidgetTreeView` switched the expand arrows to `DevIcons.chevronDown/Right` at 8 px.
`WidgetDetailsView` gained the `SummaryCard`, the `FilterRow` (search glyph + transparent field) and
rounded `Card` groups; its layout contract (deferred rebuild, 20-tick re-check, categoryRank, filter,
layout-category skip) is unchanged. `DevToolsTextures.java` and all twelve
`assets/cloudlib/textures/gui/devtools/*.png` were deleted; `DevIcons.java` (14-grid, 1.5 px stroke,
single tint, 13 of 14 glyphs batchable) is now the only icon source, and `DebugTheme.java` was retuned
to the dark token set (legacy names kept at new values, 10 dead constants removed).

**Anchors corrected (1 row: 4 cited positions retargeted — 2 of them expanded — plus 2 new cites).** Row "DevTools window/tree/details":
`DevToolsWindow.java:29` → `:28` (class) and the constructor block `74-92` → `89-142`;
`WidgetTreeView.java:146-156` (the old `tick`) → `98-107` (rebuildRows) + `154-164` (tick);
`WidgetDetailsView.java:119-189` → `144-214` (scheduleRebuild … rebuild) and `229-237` → `268-277`
(tick); the row now also cites `DevIcons.java:34,60` and `DebugTheme.java:20`. Every new anchor was
opened at the cited line. Facts were rewritten, not dropped: the tree-rebuild / 20-tick / details-filter
contract text is unchanged.

**Fact that did not exist to correct.** The old KB never recorded the 12×12 PNG icons or
`DevToolsTextures` (grepped: no `PNG`, `DevToolsTextures`, `12×12`, `IconButton`, `Splitter` or
`DockLayout` anywhere under `docs/kb/`), so there was no stale "icons are PNGs" sentence to rewrite;
the vector source is stated for the first time in the row above. The `HighlightRenderer.java:29-65`
anchor and its "box model in screen space … skips foreign/unmounted widgets" description were re-read
against the file and are still exact, so that row was left alone.

**Byte budget.** Merging the three repeated `InspectionInfoCollector.java:` prefixes into one anchor
list (`:20-28,34-81,87-101`, same three ranges) freed the room for the longer DevTools row.
`15-lifecycle-debug.md` is 8171 bytes (was 8182); nothing was moved out of the topic.

**Gates.** `python3 docs/kb/tools/kb_check.py` → PASS, 18 topic files, 0 failures, 0 warnings.
`python3 docs/kb-uitest/tools/kb_check.py` → PASS, 8 topic files, 0 failures, 0 warnings (unchanged).

**Not touched (verified still accurate).** `docs/kb-uitest/08-agent-debug-tools.md:53` — the picker's
DevTools-panel strip is still ~260 px wide by 80 % tall at the right edge (`DebugTheme.defaultWidth`,
`DockLayout.initWindowBounds`), its clicks are still swallowed by `window.isOverPanel` in
`DebugOverlayImpl` (lines 294-357), floating mode still returns `Insets.zero` from
`DevToolsWindow.contentInsets()`, and `PickerServiceImpl.java:122` still arms the overlay the same way
(open if closed, highlight on, `setInspectMode(true)`). Geometry and inspect semantics are unchanged,
so that topic was left unmodified per instruction.

## Addendum — 2026-10-06 — DevTools goes square and theme-driven

User feedback on the dark redesign: no standalone palette, no rounded
corners. `DebugTheme` now exposes colors as `StyleVar` lenses
(`--devtools-*`, `StyleVar.color(...).orElse(dark)`), shipped values live
in `themes/standard/base.css` `:root`, and every view reads
`style().var(...)`. All `roundedRect`/`shadow` calls in `ui/debug` are
gone — panels, menus, chips and cards are square `fill` + 1px
`strokeRect`. Row anchors re-verified: window `:30,91`, tree `:32,101,167`,
details `:48,156,281`, `DevIcons :45,60`, `DebugTheme :26`. Runtime
evidence: `group:agenttools` 4/4 PASS on the square UI, zero css-parse
errors in the client log, pixel probes match the css values exactly.

## Addendum — 2026-10-06 — pixel icons and the stock oreui theme

Second user pass: the vector strokes read wrong at 4x zoom and the
custom `--devtools-*` palette was still a private look. DevIcons is now
fourteen hand-drawn 9x9 pixel grids rendered at integer scale only
(one canvas unit per inked cell, never resampled); DebugTheme's lenses
retarget the stock theme vocabulary (`--text/--text-dim/--accent/
--accent-dim/--danger/--rule/--bar-warn/--ok/--bar-info`) plus texture
lenses (`--window/--panel/--panel-flat/--panel-inset/--btn-hover`), the
`--devtools-*` root block is gone, and window/menus/cards/selected rows
paint the theme's own nine-slices (verified live: header and body read
#C6C6C6 from `--window`). Row anchors refreshed; `group:agenttools`
4/4 stays green.

## Addendum — 2026-10-06 — arrows from the theme, dark ink, wash states

Third pass: the hand-drawn chevrons read poorly and light text on the
light `--window` chrome clashed. Tree expand arrows now draw the theme's
own `--icon-arrow-down/right` sprites (10x10, tinted dim/accent, solid
triangle fallback when unset); the picker glyph became a crosshair;
chip/row hover and toggled/selected states derive translucent washes
from `--accent` (`DebugTheme.wash`) instead of borrowing button
textures; text flips to the theme's dark ink (`--text-on-accent`,
`--text-dim-strong`) and cards unify on `--panel-flat`. Anchors:
DevIcons :41,61; DebugTheme :36. `group:agenttools` 4/4 green.

## Addendum — 2026-10-09 — DevTools structural refactor (behavior-preserving)

History above is left as written. This addendum records the anchor realignment
after `ui/debug/DevToolsWindow.java` was split into four files with no change to
what is drawn.

**What moved (source side, all under `src/main/java/dev/vfyjxf/cloudlib/ui/debug/`).**

- `DevToolsWindow.java` 1389 → 395 lines. It is now the window root only: tool
  construction and wiring, the layout/bounds pass, the popup toggles, and the
  root-level click handling. Its `inner widgets` region — previously lines
  ~542-1388 — is gone.
- `DevToolsToolbar.java` (new, 530 lines): `ToolChip` (the shared chip face),
  `IconButton`, `TextIconButton`, `Tool`, `ToolBar`, `Wordmark`, `OverflowMenu`.
- `DevToolsMenus.java` (new, 180 lines): the popup geometry and clamping
  (`dockMenuWidth/Height`, `valueMenuWidth`, `scaleMenuHeight`, `zoomMenuHeight`,
  `modeIcon`, `clampMenuX/Y`, `styleMenuItem`, `paintPopup`) plus `DockMenu`,
  `ScaleMenu`, `ZoomMenu`.
- `DevToolsChrome.java` (new, 437 lines): `WindowFrame`, `Splitter`,
  `ResizeCorner`, `DockResizeHandle` and the drag/resize state machine
  (`draggingWindow`, `grabDX/DY`, `resizingCorner`, `splitting`, `dockResizing`,
  `beginWindowDrag`, `endDrag`, `onMouseDragged`, `onMouseReleased`).

**Seam design.** The drag controller is `DevToolsChrome.Host` — a package-private
interface the window root implements (`dockLayout()`, `sceneHost()`,
`applyBounds()`, `refreshDetails()`, `dragSplitterTo(double)`,
`onDockChanged()`). `ToolBar` starts a drag through the `WindowDrag`
functional interface (`beginWindowDrag(double,double)`) that the root passes in,
so the toolbar never pokes the chrome's fields; the chrome reaches the window
only through `Host`. Verified by grep: no `DevToolsWindow.this.` appears in the
toolbar cluster.

**Folds applied while extracting (all byte-neutral to the render).** The
`treeView` style block copied at the old `:231-239` and `:366-374` is now the
single `DevToolsWindow.applyTreeStyle()`; `isOverPanel` and `isOverOpenMenu`
share one popup list (`popups`, `List.of(dockMenu, scaleMenu, zoomMenu,
overflowMenu)`); the three menu `useStyle` blocks are `DevToolsWindow.showMenu`.

**Ink centralization.** The three divergent copies are gone. `DebugTheme.ink`
(`DebugTheme.java:55`) is now the only colour-lens reader and keeps the
**non-throwing** policy (null → `0`); `DebugTheme.inkTex` (`:66`) is the material
counterpart. `WidgetTreeView` and `WidgetDetailsView` lost their `Checks`-based
locals (both threw on null, which was unreachable because every colour lens
carries `.orElse`) and call `DebugTheme.ink` instead. Grep: exactly one
`int ink(StyleContext` definition remains in the package.

**Inert CSS removed.** `base.css` lost its trailing `/* ---------- devtools
---------- */` block (`.devtools-window`/`-card`/`-menu`, which never applied —
the carriers override `renderInternal` without `super`, and `.devtools-card`
anyway pointed at `--panel` where the code reads `--panel-flat`).
`DevToolsWindow` lost the dead `addStyleClass("devtools")` and the false comment
claiming `--devtools-*` tokens resolve on that node; the four
`addStyleClass("devtools-menu")` and three `addStyleClass("devtools-card")`
calls went with it. Grep: zero `devtools-window|-card|-menu` and zero
`--devtools-` anywhere under `src/`.

**Javadoc correction.** `DebugTheme`'s class javadoc claimed "what is left here
that is DevTools' own is geometry", but `hl*`/`bm*` are fixed overlay palettes,
not geometry. It now reads "geometry and the inspector's own instrument colours"
and names `ink`/`inkTex` as the two shared reads.

**Anchors corrected (row "DevTools window/tree/details").** The cited cluster
moved, so the row was re-pointed at the post-split files:
`DevToolsWindow.java:31,92` → `:26,57` (class, constructor);
`DevToolsToolbar.java:239` (ToolBar), `DevToolsChrome.java:38` (chrome/state
machine) and `DevToolsMenus.java:19` (popups) added;
`WidgetTreeView.java:33,102,168` → `:30,99,156` (class, `rebuildRows`, `tick`);
`WidgetDetailsView.java:48,156,280` → `:47,153,269` (class, `rebuild`, `tick`);
`DebugTheme.java:36` → `:41` (the class moved under the two new helper methods).
`DevIcons.java:41,61` is unchanged. Every new anchor was opened at the cited line.

**The `:48` off-by-one.** The old `WidgetDetailsView.java:48` already pointed one
line above the class declaration — the class was at `:49` pre-refactor and is at
`:47` now (the `Checks` import the ink fold removed shifted it up two more). The
row carries the correct current line.

**Byte budget.** The row grew by 78 B (three new file citations); four same-file
anchor groups were merged into the house comma style used elsewhere in the file
(`Scene.java:794-818,812-816`; `SceneHandle.java:56-58,68-90,114-130`;
`Widget.java:247,441`; `Widget.java:297-325,333-335,439,1375`), none of which
drops a line reference, freeing 114 B. Net −36 B: from exactly 8192 (at the cap)
to **8156 bytes**.

**Gates.** `./gradlew spotlessApply -q` clean; `./gradlew compileJava
compileTestJava -q` BUILD SUCCESSFUL;
`./gradlew runClientTests -PclTest=cloudlib.devtoolsSnapshot` → **PASS**, 1/1
scenarios, 2/2 checks, 2 captures, both `07_devtoolsOpen.png` and
`10_devtoolsSelected.png` written; `python3 docs/kb/tools/kb_check.py` → PASS,
18 topic files, 0 failures, 0 warnings.

**Not touched (deferred, as instructed).** `styleMenuItem`'s construction-time
ink read and `FilterRow`'s cached field colours still resolve before the node is
attached to the themed tree; `DebugTheme`'s other lenses, `DevIcons`, and every
colour/padding/pixel value are unchanged. The screenshots were not diffed against
a pre-refactor copy (that comparison was waived for this run).

## Addendum — 2026-10-09 — one type per file (PMD TypeNameMismatch, 11 types split out)

`./gradlew check` failed on 11 error-level `bestpractices/TypeNameMismatch` hits —
the three cluster files created by the extraction above each carried several
top-level types. The ruleset's documented resolution is splitting, not
suppression, so each type moved into its own file: from `DevToolsChrome.java`
(`WindowDrag`), `DevToolsMenus.java` (`DockMenu`, `ScaleMenu`, `ZoomMenu`) and
`DevToolsToolbar.java` (`ToolChip`, `IconButton`, `TextIconButton`, `Tool`,
`ToolBar`, `Wordmark`, `OverflowMenu`) into `WindowDrag.java`, `DockMenu.java`,
`ScaleMenu.java`, `ZoomMenu.java`, `ToolChip.java`, `IconButton.java`,
`TextIconButton.java`, `Tool.java`, `ToolBar.java`, `Wordmark.java`,
`OverflowMenu.java`; `DevToolsToolbar.java` was deleted (drained). Pure moves, all
package-private, no logic touched. The cluster row now lists all fourteen files as
`ui/debug/{…}.java` with `DevToolsWindow.java:26,57` kept explicit; the `Scene`
timing row's three same-file groups were merged comma-style to fund the wider list.
`15-lifecycle-debug.md` is 8178 → 8164 bytes after the two edits.
