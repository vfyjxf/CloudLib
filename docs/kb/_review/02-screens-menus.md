# 验证: 02-screens-menus.md（第二轮，覆盖旧报告）

验证对象：`docs/kb/02-screens-menus.md` + `src/samples/java/dev/vfyjxf/cloudlib/samples/ScreenMenuSamples.java`
方法：14 处 `file:line` 全部亲手打开源码逐行核对（`BasicScreen`/`Scene`/`BasicMenuScreen`/`BasicMenu`/`MenuInfo`/`MenuFactory`/`ScreenFactory`/`ServerMenuFactory`/`MenuProviderType`/`SceneHost`/`SceneContext`/`ScreenSceneHost`/`GlobalSceneHost`/`Widget`/`WidgetGroup`）；表格 20 行签名（参数类型/顺序/泛型/`@Nullable`/返回型）逐字对源码；3 处 `fw-0X` 规则号在 `pmd-evidence/framework-rules/` 内验真；6 个 sample 标记按语义（非仅编译）核对；另抽 3 个真实子类（`TestSectionScreen`、`NimbusConfigScreen`、`TestBlockEntityScreen`）反证心智模型。
最终状态：`8188 bytes`（≤8192）；`python3 docs/kb/tools/kb_check.py` → PASS，0 FAIL 0 WARN；`./gradlew compileSamplesJava --rerun-tasks` → BUILD SUCCESSFUL。

## 核对统计

| 项 | 数 | 结果 |
|---|---|---|
| `file:line` 出处 | 14 处（覆盖 18 个行号/区间） | 14/14 行号与语义一致，**0 处漂移超容差** |
| 外部规则号 | 3（fw-01 FR-01、fw-06 FR-05、fw-06 FR-M4） | 3/3 真实存在且与断言相关 |
| API 表行 | 20 行 | 19 行签名+契约与源码逐字相符，**1 行契约修正** |
| 样例标记 | 6 个 | 6/6 类与方法真实存在、语义对题、编译通过 |
| 必修缺口（本文件相关） | 1（`Widget` 是 class 非 interface） | 1/1 验真（`Widget.java:75 public class Widget implements Renderable,…`） |
| 反引号类型抽查 | 8 个 | `BasicScreen`/`Scene`/`SceneHost`/`ScreenSceneHost`/`SceneContext`/`MenuInfo`/`ServerMenuFactory`/`MenuProviderType`/`ReversedOnly`/`UnaryReversed`：归属与 `_manifest.yaml` 口径一致、全部真实存在 |
| 密度 | 心智模型 5 句；契约 11 条（7 条 never/must 负例优先） | 合规，无占位/废话行 |

出处清单（全部复核）：`base/BasicScreen.java:28-62`、`:53`、`:53-62`、`:39`；`base/Scene.java:689,721`、`:881`；`sync/BasicMenuScreen.java:29-62`；`sync/menu/BasicMenu.java:64-71`、`:73-76`、`:135-139`、`:346-354`；`sync/menu/MenuInfo.java:34,168`、`:43-47,97`；`sync/menu/ServerMenuFactory.java:34-39`。

关键逐行复核：
- `BasicScreen:28-62`＝构造器(28-41) + `init()`(53-62：detachOverlays→scene.init→mount(57)→setLayoutArea(58)→layout(59)→applyLayout(60)→attachOverlays)；`onClose`(65-69) 内 `scene.destroy()`(68) ✓
- `Scene:689 public void init()` / `:721 public void mount(SceneContext)`，顺序约束真实：未 initialize 的 widget 在 726 抛 `IllegalArgumentException`，未 mounted 时 `layout()`(637)/`stabilize()` 路径(822) 抛 `IllegalStateException("Scene is not mounted!")` ✓
- `BasicMenuScreen:29-62`＝构造器(29-43，`player` 26 行 protected final) + `init()`(55-62)；`containerTick()`(77-83) 先 `mounted()` 门禁再 `scene.tick()`，后 `requestFromServer()`/`sendReveredDataToServer()`（KB 保留源码拼写 `Revered`，与实现一致）✓；`render` 87-88 透明底+`scene.render`，`renderBg`(92) 空 ✓
- `BasicMenu:103` 构造器四参顺序 `(menuType, containerId, holder, inventory)`；`:114 host()`、`:122 @Nullable channel(String)`、`:136` 重复调用早退、`:147` release 语义（javadoc 142-146「screen 先于 menu 销毁」）、`:164 Namespace.of(Constants.namespace, name)`、`:191 ExposeSubject.of(ExposeKinds.menu(), containerId)`、`:332-338` 反向走 `MenuDataReversedPacket` ✓
- `BasicMenu:346-354`＝`quickMoveStack`→`ItemStack.EMPTY`(348) + `stillValid`→`false`(353) ✓
- `BasicMenu:135-139`：订阅只在首次 `requestFromServer()` 按当前 `relays` 建立、`relay.attach` 只对当时在场的 relay 生效 → 之后声明者永不接线，KB 的「never declare after first request」在语义上成立 ✓
- `MenuInfo:34` 无 dist 的 `@EventBusSubscriber`、`:168` `@EventBusSubscriber(value=Dist.CLIENT)` 嵌套 `ClientListener`（fw-06 FR-M4 的正例即此处）；`:43-47` providerTypes 静态块、`:97` `throw new IllegalStateException("No provider type found for "+typeId)` ✓
- `MenuInfo.fromBlock(BlockEntity)`(69-71)→`fromBlock(be,true)`，`resetOnClose=true` 默认成立；`openMenu`(73-78) 先写 `providerType.id()` 再 `writeProvider` ✓；`ServerMenuFactory.createMenu`(33-41) accessor 为 null 抛 `IllegalStateException`，`getDisplayName`(24-30) 以引用相等 `displayName == emptyName` 取 Nameable 自定义名 ✓；`MenuProviderType.createId`(11-13) 走 `Constants.namespace`、`findAccessor`(19-20) 标 `@Nullable` ✓
- 心智模型反证：库内/Nimbus 的真实子类确实在构造器内组树（`TestSectionScreen:31 buildUI()`、`NimbusConfigScreen:94 buildUI()`），基类代理 init/mount/layout/render/输入，断言与事实一致（非"闭卷臆测的模板"）✓

## 修复清单（1 处）

1. **API 表 `mainGroup()`/`scene()` 行契约列**：`scene()` = stabilize/layout/applyLayout` → `scene()` = stabilize/layout; applyLayout on mainGroup`。
   `Scene` 是 `final class`（`Scene.java:61`）且**没有** `applyLayout()`——该方法在 `Widget`（`Widget.java:1422 public void applyLayout()`），`BasicScreen.render` 之后实际调的是 `mainGroup.applyLayout()`（`BasicScreen.java:60`）、`Scene` 内部亦只调 `root.applyLayout()`（`Scene.java:854`）。原文写法会让闭卷读者写出 `scene().applyLayout()` 编译不过，属"API 断言与源码不符"，按最小 diff 改写（+14 bytes，替换 1 行）。

无其他修改：14 处行号、3 处规则号、其余 19 行签名与全部契约断言本轮均与源码相符，样例类无需改动（6 个方法语义对题，编译通过）。

## 遗留风险（6 条，均未改；其中 1-3 为措辞强化，4-6 为预算/粒度取舍）

1. **`MenuInfo` providerTypes 条的抛出时机与可操作性**：KB 写「must sit in `MenuInfo`'s static-block providerTypes, else create throws `IllegalStateException`」。实际抛出点在 `MenuInfo.java:97`，位于 `IMenuTypeExtension.create(...)` 的 lambda 内，即**客户端造菜单时**才抛，不是 `MenuInfo.create(...)` 调用时；且 `providerTypes` 为包私有 `static final`，库外插件无法自行登记（当前仅 `BlockEntityProviderType` 一项），对外可执行口径应是"用 `fromBlock`/`BlockEntityProviderType`"。行号 97 指向真实抛出点，故按最小 diff 未改（剩余预算 4 bytes）。
2. **`BasicMenu.expose(...)` 行"declare in the constructor"**：源码无 javadoc 强制；由 `serve()` 写入 `relays` + `requestFromServer()` 一次性订阅这一机制推出，成立但属强化表述。
3. **契约"never put overlays in `mainGroup`"**：`BasicScreen` 自己的 overlay 组恰恰是 `mainGroup.addWidget(...)`（`:39`），且 `overlayGroup` 为 private 无 getter，读者照此去 `mainGroup` 外找落点会扑空——真实入口是 `api.ui.overlay`（`OverlayApi`，归属 `11-canvas-misc.md`）；括号内"inworld overlays are another system"与前句并置、指代略松。预算不足未改。
4. **`mainGroup()` 返回型在两基类不同**：`BasicScreen:43` 为 `WidgetGroup<Widget>`，`BasicMenuScreen:45` 为 `CompositeWidget<Widget>`；表格只写 BasicScreen 版本（正确），但同表读者可能外推到 `BasicMenuScreen`。
5. **`fw-01`/`fw-06` 仅有 inline 规则号，See also 未给 `pmd-evidence/framework-rules/fw-0X-*.md` 文件链接**（01/05/07/09 均给了），本文件内无法解析这两个外链；补链需 >4 bytes 预算。
6. **心智模型"init/mount/layout/render 由基类代理"是粗粒度概括**：`BasicMenuScreen.init()` 末步用 `scene.stabilize()`（`:60`）而非 `BasicScreen` 的 `scene.layout()`（`:59`），不影响读者正确使用，但两基类行为并不逐字相同。

## 结论

**可信。** 14/14 `file:line` 逐行打开源码核对，行号与语义全部一致（上一轮的 4 处漂移、3 处规则号错误已确认修复）；20 行 API 签名（参数顺序、泛型、`@Nullable`、返回型）与源码逐字相符，未发现编造类型或与源码相反的断言；6 个样例标记的方法真实存在且描述对题，`compileSamplesJava --rerun` 绿；本轮唯一修改是把 `Scene` 不存在的 `applyLayout()` 从 `scene()` 契约列移出（1 处，最小 diff）。剩余 6 条为措辞强化与预算所致的链接/粒度取舍，无事实错误；建议后续按源码口径收紧第 1、3 条措辞（需先腾出字节预算）。

---

## Addendum — 2026-09-29 (V1 rewrite audit)

Scope: the from-scratch prose rewrite of `docs/kb/02-screens-menus.md` audited against the pre-rewrite prose
(`/tmp/kb-rewrite/original/02-screens-menus.md`) and the writer's fact contract (`/tmp/kb-rewrite/facts-02.md`).
`src/main/java/**` is ground truth.

### Mechanical parity (old → new)

- **Sample markers:** 6/6, byte-identical, exactly once each (old one line, new one per line).
- **See-also / link targets:** all four topic links survive (`01`, `03`, `07`, `08`), plus both rule docs
  `fw-01-widget-lifecycle.md` / `fw-06-registration-lifecycle.md`, which here are correctly prefixed
  `../../../pmd-evidence/...` (they resolve outside the module).
- **Anchors:** 13 of the 14 distinct old anchors are byte-identical. The one difference is
  `base/BasicScreen.java:53` (old, from the mental-model sentence) folded into
  `base/BasicScreen.java:53-62` (new, in Contracts). Source check: `:53` opens `init()`, which calls
  `scene.init()`/`mount(…)`/`setLayoutArea`/`layout()` at `:56-59` and `mainGroup.applyLayout()` at `:60` —
  the fact ("overriding `init()` must call `super.init()`; the base mounts and lays out there") survives at the
  corrected range. No fact lost.

### Fact-contract coverage

- `## facts` — every bullet represented: mental model (bridge both bases, compose-only constructor,
  base-proxied init/mount/layout/render/input, hand-built `Scene` order `init → mount → setLayoutArea →
  layout`, `BasicMenu` as expose host with namespaced channel names on the `menu` subject keyed by containerId,
  per-tick ask, offer-gated values, `MenuInfo` registration-time binding); all 20 API rows; all never/must; the
  data-flow and registration facts (menu pushes nothing until answered, plain-channels-only lowering, dist-less
  `@EventBusSubscriber` + `Dist.CLIENT` nested listener, `IllegalStateException` for a missing accessor and for
  an unregistered `MenuProviderType`); the full skeleton; the 6 markers; the links.
- `## extra` — all three rule ids used (fw-01 FR-01, fw-06 FR-05, fw-06 FR-M4), `TODO:Rework`, when-to-read.
- **Missing: none.** The 22 fully-qualified names the fact sheet spells out are carried by the same
  prefix + abbreviation scheme the old file used (`dev.vfyjxf.cloudlib.` root + dotted groups); `kb_check.py`
  resolves every FQN it can see and passes.

### Style recomposition

| measure (kb_check `shingles()`, code fences excluded) | old | new | Jaccard | min-containment |
|---|---|---|---|---|
| 8-word shingles, whole file | 903 | 894 | 10.6% | 19.2% |
| 8-word shingles, prose only | 338 | 332 | 3.4% | 6.6% |

Two Contracts bullets were over the 12-word near-copy threshold (15 and 13 shared prose words in a row — each
differing from old by a single hyphen/semicolon) and were recomposed; see fixes. After the fix the longest
shared prose run outside signatures/anchors is **10 words** ("call … on an unmounted … throws Scene is not
mounted"). Mental model is fully re-worded.

### Source-truth spot check (19 anchors opened)

`base/BasicScreen.java:28` (ctor) · `:39` (`overlayGroup = mainGroup.addWidget(new WidgetGroup<>())`) · `:53`
/`:62` (`init()` body; mount at 57, layout at 59) · `base/Scene.java:689` (`init()`) · `:721`
(`mount(SceneContext)`) · `:881` (`stabilize()` — throws "Scene is not mounted!" via `rebuildRequired`) ·
`sync/BasicMenuScreen.java:29`/`:62` (ctor; `protected final Player player` at `:26`; `// TODO:Rework` at
`:22`) · `sync/menu/BasicMenu.java:64-71` (javadoc: subscription host of its own container id, channels sent
once the viewer asks, "Opening a menu therefore pushes nothing") · `:73-76` (plain channels only / derived form
/ `ExposeProviders` for the block kind) · `:135-139` (`requestFromServer` subscribes once from `relays`) ·
`:346-354` (`quickMoveStack` → `ItemStack.EMPTY`, `stillValid` → false) · `MenuInfo.java:34`
(`@EventBusSubscriber(modid = Constants.modId)` — dist-less) · `:168` (`@EventBusSubscriber(value =
Dist.CLIENT, …)`) · `:43-47` (static providerTypes block) · `:97` (`throw new IllegalStateException("No
provider type found for "…)`) · `ServerMenuFactory.java:34-39` (`findAccessor` null → `IllegalStateException`) ·
`MenuProviderType.java:11-13` (`createId` → `ResourceLocation.fromNamespaceAndPath(Constants.namespace, id)`) ·
`:19-20` (`@Nullable findAccessor`) · `network/payload/MenuDataReversedPacket.java:1` (the package the new
prose names — correct).

### Fixes applied (2)

1. **Near-copy recomposed** — Contracts & pitfalls, plain-channels bullet: "`BasicMenu` serves plain channels
   only: differently shaped ends lower to one plain channel of the derived form, or use block-kind
   ExposeProviders." → "`BasicMenu` **carries** plain channels only: **ends of different shape ride one
   channel** of the derived form, **else serve the block kind via** ExposeProviders." (15 → 7-word longest run
   with old.)
2. **Near-copy recomposed** — Contracts & pitfalls, subscriber bullet: "Register a dist-less
   `@EventBusSubscriber`; split the client hook into a `Dist.CLIENT` nested listener like MenuInfo." → "**Keep
   the** `@EventBusSubscriber` **dist-less and move the client hook into a nested** `Dist.CLIENT` **listener,
   as `MenuInfo` does**." (13 → 6-word longest run.)

Net +9 B; byte position 8141 → **8150 / 8192**.

### Reported, not changed (pre-existing, carried over from the old prose)

- The Contracts bullet "Never put overlays in `mainGroup`; `BasicScreen` keeps a separate overlay group" is
  loose: `overlayGroup` is itself `mainGroup.addWidget(new WidgetGroup<>())` (`BasicScreen.java:39`) and has no
  getter, so a reader looking for the real overlay entry point will not find it here — that is
  `api.ui.overlay` (owned by `11-canvas-misc.md`). Unchanged from old; the previous audit already logged it as
  a budget-blocked rewording, and the rewrite neither fixed nor worsened it.
- `mainGroup()` returns `WidgetGroup<Widget>` on `BasicScreen` but `CompositeWidget<Widget>` on
  `BasicMenuScreen`; the table states only the former. Still accurate for the row it sits in.

### Verdict

**rewrite-faithful** — 6/6 markers, 14/14 anchor facts (one folded into a wider range, verified), every
fact-sheet bullet covered with no never/must weakened, 3.4% prose-shingle Jaccard, 19 source anchors verified
true, two over-threshold near-copy bullets recomposed.
