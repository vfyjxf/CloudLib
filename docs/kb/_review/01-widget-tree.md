# 验证: docs/kb/01-widget-tree.md

验证对象：`docs/kb/01-widget-tree.md`（8186 B，限 8192）+ `src/samples/java/dev/vfyjxf/cloudlib/samples/WidgetTreeSamples.java`
验证方式：21 处出处逐条打开源码核对（`Widget.java`/`Scene.java`/`Lifecycle.java`/`SceneHandle.java`/`CompositeWidget.java`/`WidgetGroup.java`/`Blueprint.java`/`WidgetTree.java`/`StyleContext.java`/`StateSlot.java`/`ScopedReceiver.java`/`Reconciler.java`/`DelegateWidget.java`/`WidgetWindow.java`/`WidgetEvent.java`/`InputEvent.java`/`Blueprints.java`+各 Blueprint 类/`FloatingEffect.java`/`FloatingPositioning.java`/`FloatingPlacement.java`/`AutoPlacementMiddleware.java`/`UIEffects.java`/`Widgets.java`/`EventChannelImpl.java`），不采信生成者转述。
复核命令：`python3 docs/kb/tools/kb_check.py`、`./gradlew compileSamplesJava --rerun-tasks`。
纪律：断言与源码冲突时以源码为准；改动最小 diff，字节不得超 8192。

## 核对统计

**出处 21 处**（13 处 `File.java:NN` + 8 处承接上文的裸 `:NN`）：**修正 1、确认 20、编造 0**。
非出处类修正 1 处（表格契约句与源码口径不符）。文件 8189 → 8186 字节。

| 结果 | 数量 | 明细 |
|---|---|---|
| 出处修正 | 1 | `Scene.java:812` → `SceneHandle.java:57`（见修复清单 1） |
| 语义修正（断言与源码不符） | 1 | 表格 `StateSlot` 行契约（清单 2） |
| 确认正确 | 20 | 行号存在且该行语义即断言所指，含 `Widget.java:75,302,389,403,434,436,450,452,462,471,1385,1730`、`Scene.java:523,820-838,1710,1121`、`Widgets.java:36`、`FloatingEffect.java:143-147`、`Lifecycle.java:4`、`Widget.java:306-331` |
| 表格行 / 契约条 / 样例标记 | 18 / 14 / 5 | 逐条对源码；API 行签名（参数类型与顺序、泛型、`@Nullable`、返回型）全部逐字核对，0 处冲突 |
| 反引号类型抽查 | 6 | 归属与 manifest 一致、源码真实存在（下表） |
| 编造类检查 | 0 | `kb_check.py` 反引号大写类型 0 WARN（全部命中 `src/main/java` 声明） |

**反引号类型抽查（6 个）**

| 类型 | 实测归属 | manifest 归属 01？ | 真实存在 |
|---|---|---|---|
| `Widget` | `api.ui.base` | ✔ | `public class Widget`（非 interface，`:75`；`DelegateWidget`/`WidgetGroup`/`CompositeWidget` 亦为 class） |
| `Scene` / `StateSlot` | `api.ui.base` | ✔ | ✔（`Scene` 为 `final class`） |
| `FloatingEffect` | `api.ui.floating` | ✔ | ✔（`implements Effect`） |
| `DragProvider` | `api.ui.drag` | ✔ | ✔（`public interface DragProvider`） |
| `WidgetWindow` | `api.ui.window` | ✔ | ✔（空接口，与"Empty shells"一致） |
| `Widgets` | `api.ui` | ✔（manifest `:28`） | ✔（`Widgets.grid()` 在 `:36` 抛 UOE） |

> 旧报告称 `Widgets` 归属 11 —— 现 manifest `dev.vfyjxf.cloudlib.api.ui: 01-widget-tree.md`，归属 01 正确，无需改。

**样例语义（5 个标记方法全部实存，kb_check 解析通过，且语义对题）**

- `lifecycleListeners`：`onInit/onMount/onUnmount/onDestroy` 四个监听器真实存在；`scene.layoutTree().markDirty(nodeId())` 在 onMount 内合法（`Widget.java:389` 建节点早于 `:402` 派发）；`handle.onCleanup` 在 `:436` 于 onUnmount 派发前执行（LIFO 见 `SceneHandle.cleanup:120-129`）。
- `visiblePaths`：`findFirst(Widget,boolean,int,Predicate)`、`pathToRoot`、`walkBreadthFirst(Widget,boolean,int,Visitor)`、`TraversalControl.skipChildren/proceed` 全部实存，`Widget::visible` 匹配 `visible()`。
- `blueprintColumn`：`Column(int,Runnable)`/`Row`/`Label`/`Button`/`Divider` 均在 `Blueprints` 实存；`ScopedReceiver.buildChildren`（ThreadLocal）确为 Runnable 内收集子节点的机制。
- `focusAndClickGroup`：`setFocusNode`/`setClickGroup`/`onClickOutside(InterruptibleContext)`/`FocusNode.requestFocus` 实存。
- `floatingPopup`：`FloatingEffect.create(Widget,FloatingPlacement,FloatingMiddleware...)` 与 `offset/flip/shift` 实存，样例注释"每 layout pass 驱动位置"与 `apply:147 onLayout(resolveLayout)` 一致。

**密度**：心智模型 3 句（≤5）；内联样例 9 行（≤12）；无空话行；never 优先（14 条契约中 12 条为 never/must 负例）；跨文件 8-gram 查重 0 FAIL。

## 修复清单

1. **第 67 行 `（Scene.java:812）` → `（SceneHandle.java:57）`**（+5 B）
   断言是"`handle.scene()` = scene-global"，出处应落在定义处 `SceneHandle.java:57 return scene.globalHandle;`。原 `Scene.java:812` 是 `globalHandle.cleanup();`——只证明"场景销毁时全局句柄被清理"，不证明 `scene()` 的返回值，属语义不符的错锚（不是漂移）。
2. **第 42 行契约 `inside a StateContext only; slots keyed by call order` → `useState needs StateContext; call-order slots`**（−7 B）
   源码：`useState` 无 context 抛 ISE（`StateSlot.java:26-30`），但 `useMemo` 无 context 直接计算（`:45-48`）、`useEffect` 无 context 静默 no-op（`:56-59`）。原句把三者一并说成"只能在 StateContext 内"，与后两者契约相反。改后只声明 `useState` 的前置条件（第 77 行的 never 条目本已把 ISE 归给 `useState`，现两处一致）。

## 遗留风险

1. **`api.ui.drag` 有归属、无正文**（未改，超最小 diff 范围）。manifest 把该包判给 01、`> When-to-read` 也承诺 "dragging"，但正文只有第 17 行的包名清单与第 69 行"`setDraggable` 抛 UOE"；`DragProvider`/`DragConsumer`/`DraggableElement`/`DragContext`（均真实存在，拖拽本体在 `DraggableManager`）无任何表格行或契约条。补一行约需 100+ B，而文件尾声只剩 6 B 预算，需先删已验证事实，判为净损失，未做。
2. **内联样例不可独立编译**：第 56/57/58 行的 `root`、`context` 是上下文变量（注释指向 02 的 SceneHost）；同文件 5 个样例标记指向的方法才是可编译体（`compileSamplesJava` 绿）。若要求闭卷可编译需补约 45 B 声明，预算不允许，保留。
3. **`Effect`/`UIEffects` 跨文件**：二类属 `api.ui.effect`（manifest 归 04），01 因 `useEffect(Effect...)` 与 floating 行引用它们。属"邻居类型的指针式使用"，建议 04 保有定义、01 不再展开（现状已是一句话）。
4. **换层危险的成立条件比字面窄**：`renderOrderChildren():183-222` 只在存在非 content 层子级或非零 zIndex 时才有缓存可陈旧，故"a frame may skip or double-draw"是条件性后果。首半句（`setSceneLayer` 从不调 `markChildrenOrderDirty`，唯一调用点在 zIndex 变更监听器 `Widget.java:264-276`）严格为真，措辞已含 hedge，未改。
5. **两处 ≤3 行的容差内锚点**：`(`:306-331`)` 末端是 `path()` 声明（门禁调用在 332）；`(`:434`)` 是 `context = null`（`scene = null` 在 433，派发在 437）。均在容差内且语义正确，未改。
6. **`SceneHandle.onCleanup` 无生产调用方**：`pmd-evidence/framework-rules/fw-01-widget-lifecycle.md` 基线记其生产调用点为 0（仅 javadoc 提及）。KB 把它作为推荐用法不算事实错误，属"文档先行"，读者勿以为库内已有先例。
7. **`Reconciler` 为零调用方死代码**：第 74 行"只此一个物化入口（`Reconciler` 包私有）"成立；但全库 grep 除自身外无 `Reconciler`/`createWidget` 调用方，Blueprint 通路目前未被生产代码消费——断言未错，读法上别把它当活跃机制。

## 结论

**可信**。21 处出处全部亲手回源，20 处行号与语义一致，1 处错锚已改（`Scene.java:812` → `SceneHandle.java:57`），1 处表格契约与源码相反的表述已改（`StateSlot` 的 context 前置条件），0 处编造类型、0 处反引号类型归属错误、0 处签名/泛型/`@Nullable` 出入；5 个样例标记方法语义对题；`python3 docs/kb/tools/kb_check.py` 本文件 0 FAIL 0 WARN、`./gradlew compileSamplesJava --rerun-tasks` BUILD SUCCESSFUL、文件 8186 B ≤ 8192。7 条遗留风险中仅第 1 条（drag 无正文）涉及覆盖缺口，其余为措辞/条件性/跨文件的保留，均不含事实错误。


---

# Addendum — 2026-09-29 (V01 drag/pointer re-verification)

Trigger: this session the writer added the `api.ui.drag` table rows + the mouse-move pitfall and the two
`WidgetTreeSamples` methods (`dragProvider`, `pointerTracking`), and cut five rows to pay for them. The
blueprint DSL was deleted in the same session, which shifted `Widget.java`; no anchor was trusted. Every
claim and all 33 `File.java:NNN` anchors (25 explicit + 8 bare `:nnn` continuations) were re-opened against
current source. The report above is history and was not rewritten.

## Anchors — 33 re-verified, 3 wrong, 30 exact

- Core/lifecycle/style: `Widget.java:75,293,297-325,1372,380,439,425,453,441,392,422,458,1717`,
  `Lifecycle.java:4`, `SceneHandle.java:120`, `Scene.java:523,820-838,305,342,1121`, `Widgets.java:40`,
  `FloatingEffect.java:143-147`, `Scene.java:1710,1440` — each lands on the asserted construct.
- Drag/pointer: `DraggableManager.java:24` (`minDragDistance = 3*3` → a 3 px radius),
  `DragProvider.java:42` (`fromWidget` definition), `DragContextImpl.java:35` (empty `addAcceptableArea`),
  `InputContext.java:13`, `InputEvents.java:70`, `Scene.java:1635` (private `recordPointer`; the private
  fields are `:1177-1180`, both private — the anchor supports "private, no accessor").

| Fixed | Landing before | Landing after | Proof |
|---|---|---|---|
| `SimpleDraggableElement.java:26` | `public void dragStart(...)` | `:22` | the snapshot is `this.originalBounds = widget.absoluteBounds().copy();` at `:22`; `:26` is `dragStart`, unrelated to the "snapshot up front" claim |
| `DragConsumer.java:94` | empty `default void dragStart(...)` | `:104` | `default boolean consume(DraggableElement<?>, DragContext)` is at `:104` (javadoc "true if the widget is consumed" at `:100-103`); `:94` is `dragStart` |
| `SceneHandle.java:57` | `return scene.globalHandle;` (`scene()`) | `:68` | line 64 now claims `onCleanup` lives on the `SceneHandle` (not `Widget`); `onCleanup` is defined at `:68`. `:57` matched the earlier "`handle.scene()` = scene-global" wording, which this session's rewrite dropped |

## Claims confirmed against source

- Registration: `Widget implements Backstage`; `addWeakPerformer(CompositeScenario,T,Object)` →
  `performers().addWeak(...)`; `Widget.performers()` returns `scene().performers` (`Widget.java:280`), one
  container per scene — so a provider added on any mounted widget is visible to `DraggableManager`, which is
  built with the scene root (`Scene.java:65`).
- `DragProvider.fromWidget` predicate = `parent() != null && isMouseOver(input)` (`:46`); the row's `:42` is
  its definition site.
- Threshold: drag arms only when squared distance ≥ 9 (`DraggableManager.java:24,67-68`), driven from
  `onRender` (`:58`); registered via `onMouseClicked` requiring `isLeftClick()` (`:42-43`).
- `consume` fires once per release: `endDrag` calls it once (`:97`) then `dragEnd(...,consumed)` (`:98`).
- `getStart`/`getCurrent` = `ScreenUtil.getMousePos()` (`DragContextImpl.java:20,44`); `relativePos`/
  `draggingBounds` recompute from `draggingElement().originalBounds()` (`DragContext.java:36-56`).
- `setDraggable` throws UOE (`Widget.java:1717`); `WidgetEvent`'s drag events (`onWidgetDragStart`,
  `onDragStart`) have no dispatch site anywhere in `src/main/java`.
- Pointer: `Scene.mouseMoved` calls `onMouseMoved` on the hit-test target only, with no capture/bubble
  (`Scene.java:1434-1440`); `Widget` has no `onMouseMoved` helper; the scene pointer is private and never
  exposed (`Scene.java:1177-1180,1635`). `BasicScreen.mouseMoved` → `Scene.mouseMoved`
  (`BasicScreen.java:173`).

Note (report-only): line 72's "(GUI units, none in world mode)" is defensible — `ScreenUtil.getMousePos()`
scales the OS cursor to gui-scaled pixels and falls back to `(0,0)` only when `mouseHandler == null`
(`ScreenUtil.java:32-41`); "world mode" is the pointer-less mode documented at `Scene.java:1642-1647`
(`ScenePointerCaptureTest.java:144`). No change.

## Samples (semantic, not only compiling)

- `WidgetTreeSamples#dragProvider`: `handle.onMount` weakly adds `DragProvider.fromWidget(handle)`; the drop
  side adds `DragConsumer.consumeWidget(BiPredicate<DraggableElement<?>,DragContext>)` on the **root**
  (matching `new DraggableManager(root)`), predicate reads `getCurrent()` and calls
  `isMouseOver(double,double)`. Sound.
- `WidgetTreeSamples#pointerTracking`: `onEvent(InputEvents.onMouseMoved,(x,y,ctx)->…)` with
  `InterruptibleContext.interrupt()`, plus the real `onMouseEnter`/`onMouseLeave` helpers. Sound.

## Cut-content audit

| Cut | Survives? | Evidence |
|---|---|---|
| Scene scheduling row | contract only | unit = tick and "never 0" survive at 01:69; the full `Scene.delay(int,Runnable)`/`interval(int,Runnable,Consumer<Runnable>)` signatures are stated nowhere in the KB now (02 owns the Scene drive row) — **flagged, low value** |
| `useEffect` row | name only | the name survives (11:51) and the effect catalog is 04:31, but the `Widget.useEffect(Effect...)` signature is nowhere — **flagged, low value** |
| `FloatingPlacement` constants | partial | only `.bottom` (the default) survives (01:43); the other 11 enum constants and `Side`/`Alignment` are nowhere — **flagged** |
| floating middleware merge | yes | survives as "arg order = pipeline order" (01:43), matching `FloatingEffect`'s "ordered middleware to apply" (`:81,97`) |
| `theme-system.md` See-also | yes | referenced at 04:68 and 11:76 |

No unique high-value fact was lost; the three flagged items are signatures/enum lists that only the topic
owner (02/04) should carry and were not re-added (budget).

## Gates

`8185 B ≤ 8192` (was 8184; +1 B from `:94`→`:104`); `python3 docs/kb/tools/kb_check.py` **PASS — 13 topic
files, 0 failures, 0 warnings**; `./gradlew compileSamplesJava --rerun-tasks` **BUILD SUCCESSFUL**.

## Verdict

**Trustworthy after fixes — 3 wrong anchors fixed (2 in the new drag row: `SimpleDraggableElement.java:26`→`:22`,
`DragConsumer.java:94`→`:104`; 1 stale from the rewritten cleanup pitfall: `SceneHandle.java:57`→`:68`); all 33
anchors now land on the asserted construct, both new sample methods are semantically sound, and the 5 cuts lose
only signatures/enum lists that are not high-value.**

---

## Addendum — 2026-09-29 (V1 rewrite audit)

Scope: the from-scratch prose rewrite of `docs/kb/01-widget-tree.md` audited against the pre-rewrite prose
(`/tmp/kb-rewrite/original/01-widget-tree.md`) and the writer's fact contract (`/tmp/kb-rewrite/facts-01.md`).
`src/main/java/**` is ground truth. All rows below were produced by script plus hand-checked reads.

### Mechanical parity (old → new)

- **Sample markers:** 6/6, byte-identical, exactly once each. Old carried all six on one line; new puts one per
  line — no marker added, dropped or altered.
- **See-also / link targets:** all six real targets survive (`pmd-evidence/.../fw-01-widget-lifecycle.md`,
  `docs/style-system.md`, and the four `NN-*.md` neighbours). Nothing lost.
- **Anchors:** all 25 distinct old anchors survive. Six that old wrote as bare shorthand (`:297-325`, `:380`,
  `:422`, `:439`, `:441`, `:453`) are now fully qualified (`Widget.java:297-325` etc.); the combined
  `SceneHandle.java:68,120` was split into `SceneHandle.java:68` and `SceneHandle.java:120`. The eight
  new-only anchor strings are all expansions of shorthand or row splits — no new claims smuggled in.

### Fact-contract coverage

- `## facts` — every bullet represented: mental model (concrete class / no abstract members / listeners as the
  only extension point / sole primitive carrying render+input+taffy leaf+data+performer / `created…destroyed`
  order and lowercase constants / accessors only while mounted / `Scene` = widget tree + taffy tree); all API
  rows (Widget, accessors, nodeId, lifecycle+`SceneHandle`, tick, events, drag source/payload/drag-state, input
  record, pointer tracking, hit/dispatch flags, style/focus, containers, scene drive, traversal, floating); all
  never/must bullets; dispatch facts; drag facts; hygiene facts (`DelegateWidget`/`WidgetWindow` empty,
  `mount/unmount/destroy` package-private); every line and comment of the 9-line skeleton; the 6 markers; the 6
  links.
- `## extra` — the 11-name `ui.base` class list verbatim, `Lifecycle` as the holder of the lowercase constants,
  and the file's own when-to-read wording.
- **One gap, now fixed:** the fact "never forget `setTickable(true)`" had been reduced to the neutral clause
  "`Scene.tick()` skips non-tickable widgets" — the rule survived as description but the imperative (and the
  word *never*) was gone from a never/must list. Restored.

### Style recomposition

| measure (kb_check `shingles()`, code fences excluded) | old | new | Jaccard | min-containment |
|---|---|---|---|---|
| 8-word shingles, whole file | 842 | 883 | 5.7% | 11.0% |
| 8-word shingles, prose only (table rows / headings / markers / inline code removed) | 333 | 310 | 2.2% | 4.5% |

Longest shared prose run outside signatures and anchors: **4 words** ("is a concrete class"). The only run over
the 12-word threshold is the mandatory `> When-to-read:` routing line itself. Mental model and Contracts &
pitfalls are freshly worded, not lightly edited old sentences.

### Source-truth spot check (30 anchors opened)

`Widget.java:75` (`public class Widget implements Renderable, EventHandler<WidgetEvent>, DataAttachable,
Backstage` — concrete, no abstract members) · `:293` (`final Lifecycle lifecycle()`) · `:297`/`:325`
(accessor block) · `:380` (`nodeId = scene.tree.newLeaf(...)`, before the onMount dispatch at `:392`) · `:392`
(`listeners(WidgetEvent.onMount).onMount(scene, context, handle)`) · `:422` (`this.scene = null`) · `:425`
(`scene.cleanupHandle(this)`) · `:439` (`this.nodeId = null`) · `:441` (`events().clearAllListeners()`) ·
`:453` (`setTickable(true)` — registering a tick listener sets it) · `:458` (`@MustBeInvokedByOverriders public
void tick()`) · `:1372` (throws IAE when no applied layout) · `:1717` (`setDraggable` still throws) ·
`Lifecycle.java:4` (`created, initialized, mounted, unmounted, destroyed;`) · `SceneHandle.java:68`
(`onCleanup`) · `:120` (`// Execute cleanup actions in LIFO order`) · `Scene.java:305`/`:342`
(`delay`/`interval`) · `:523` (`if (widget.tickable())` inside `Scene.tick`) · `:820-838`
(`rebuildRequired` queue drain) · `:1121` (`renderExtraLayers`) · `:1440` (mouse-move reaches only the
hit-test target) · `:1635` (`recordPointer`, private — no public pointer accessor) · `:1710`
(`handleBubbleEvent`: capture skips inactive, target needs `active()`, bubble skips inactive) ·
`DragProvider.java:42` (`fromWidget`) · `SimpleDraggableElement.java:22` (`originalBounds = …copy()` up front) ·
`DragConsumer.java:104` (`consume` default false) · `DragContextImpl.java:35` (`addAcceptableArea(Rect rect)
{}` — no-op) · `InputContext.java:13` (record `(key, mouseX, mouseY, modifiers, action)`) ·
`InputEvents.java:70` (`onMouseMoved`) · `FloatingEffect.java:143-147` (`apply` → `onLayout`, i.e. recomputed
each layout pass) · `Widgets.java:36/40` (`grid()` throws `UnsupportedOperationException`) ·
`DraggableManager.java:24` (`minDragDistance = 3 * 3`). Also confirmed the drag-event claim:
`WidgetEvent.java:235` (`onWidgetDragStart`) and `:274` (`onDragStart`) are declared and have **no** dispatch
site anywhere else under `api/**`; `DelegateWidget` is `public class DelegateWidget {}` and `WidgetWindow` is
an empty interface; `DraggableManager` is `@ApiStatus.Internal`.

### Fixes applied (1)

1. **Restored a weakened never** — Contracts & pitfalls, tick bullet. From "`tick()` overrides need
   `super.tick()` …; `Scene.tick()` skips non-tickable widgets" to "…; **never forget `setTickable(true)`** —
   `Scene.tick()` skips non-tickable widgets (`Scene.java:523`)." (+37 B.)

### Reported, not changed

- The two non-KB See-also links are written as `pmd-evidence/framework-rules/fw-01-widget-lifecycle.md` and
  `docs/style-system.md`, which do **not** resolve relative to `docs/kb/` (02/03/04/06 use `../`-style paths).
  The wording is inherited from the old file, so it is not a rewrite defect — but it is dead link syntax and
  the set is internally inconsistent. Fixing it costs 9 B and belongs to a set-wide link-convention pass.
- Byte position: 8146 → **8183 / 8192** (9 B left after the fix).

### Verdict

**rewrite-faithful** — 6/6 markers and 25/25 anchors preserved, every fact-sheet bullet covered, prose
genuinely recomposed (2.2% prose-shingle Jaccard, longest non-routing shared run 4 words), 30 source anchors
verified true. One never/must had been weakened and was restored.
