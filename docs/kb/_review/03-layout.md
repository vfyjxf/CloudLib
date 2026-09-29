# 验证: 03-layout.md

对象：`docs/kb/03-layout.md` + `src/samples/java/dev/vfyjxf/cloudlib/samples/LayoutSamples.java`
方式：逐条 `file:line` 打开源码核对（javadoc + 实现逐字读）；样例在真实 JVM 中用探针跑（6 个方法全部实测 + 打印真实返回值）；taffy/LayoutHandler 语义用真 taffy `Layout` + 真 `LayoutScope` 探针实测。KB 文件为英文 M1 格式，本轮只改该文件（样例类无需改动）。

## 核对统计

- 出处（`file:line`）：正文 24 处（含 `:418` 缩写延续引用），逐条打开源码核对：**修正 5 处**（2 处断言与源码相反、3 处引用错行/挂错断言）、**确认 19 处**。
- API 表 19 行签名逐字核（参数类型/顺序/泛型/`@Nullable`/返回型）：19/19 与源码一致（`LayoutHandler` 4 个静态工厂 + `then`、`LayoutScope` 5 方法、`ElementSpec` 6 组 with/custom、`ZoneFacet/ZoneCandidates`、`DegradeFacet/VariantLadder`、`AvoidanceFacet/SpaceFacet`、`GroupFacet/InworldGroup`、`FacetRules.validate`、`StageCatalogs` 3 注册 + 3 内建名、`PipelineAssembler/AssembledElement`、`InworldLayouter` 3 回调、`InworldCoordinator` 3 方法 + `FrameInput.of(int,int,double,double,Rect...)`、`LayoutEnvironment/AnchorFrame`、`GroupLayoutEngine`、`SwitchGate.Config.of(double,int,double,int)`/`PixelStabilizer.accept`、`CoordinationResult/ElementState/InworldVariant(7 分量)`、`AlgorithmProfile.Params.of(15 scalars)`/`Clusterer.Config.of`/`OrbitRing(int,int,int,int)`）。
- 契约 5 条、`FacetRules` 11 条规则编号、心智模型 3 句（≤5 句上限）：全部对源码逐条核。
- 样例 6 个方法：存在性（`declaredMethods` 反射 + `compileSamplesJava`）+ 运行语义（真跑，见下）全部一致。
- `kb_check.py`：**0 FAIL 0 WARN**（11 topic files）；字节 **8184/8192**。
- `./gradlew compileSamplesJava --rerun-tasks`：**BUILD SUCCESSFUL**（7 tasks executed）。

## 修复清单

断言与源码相反（必修）
1. 第 24 行「cross-family re-anchor **swaps** spaces first」——`ElementSpec.withAnchor`（`:196`）把 `spaces` 原样透传，不做任何换层；探针实测
   `ElementSpec.from(InworldProfile.nameplate,"x").withAnchor(AnchorFacet.cameraTracked(0.5,0.5))` →
   `IllegalArgumentException: the worldAnchored layer needs a world anchor: cameraTracked (rule 2)`。
   改为「cross-family re-anchor: swap `spaces` first (else rule 2)」——即换层是调用方的**必要**前置（探针：先 `withSpaces(screenPanel)` 再 `withAnchor(cameraTracked)` 已过 rule 2）。
2. 第 65 行同一错误断言（「swaps spaces before anchor (intermediates legal)」）——「中间态合法」恰恰靠调用方先换 `spaces` 才能达成，不是 `withAnchor` 行为。改为「re-anchor across families: `spaces` before `anchor` (else rule 2)」（`docs/inworld-type-catalog-mapping.md:11-12` 的调用方口径一致）。

引用错行/挂错断言（必修）
3. 第 31 行「`none()` sentinel `InworldProfile:64`」——`:64` 是 `GroupFacet.of(new InworldGroup(Constants.namespace,"nameplates","default"),…)`，只支持「用 `Constants.namespace`」，与哨兵无关。改为 `use Constants.namespace` `InworldProfile:64` + `none()` sentinel `GroupFacet:29`（`GroupFacet.none()` 工厂；其 javadoc 明言该身份「deliberately not `Constants.namespace`」）。
4. 第 38 行「cluster needs world anchor `GroupLayoutEngine:234`」——`:234` 是 `@throws … member ids are duplicated`，不含世界锚点要求；该要求是 `FacetRules` rule 5（`FacetRules:162-169`，`ClusterToRepresentative`/`OrbitAroundAnchor` 需世界锚）。改为把 `:234` 归于「重复 member id IAE」，cluster 子句标注 `(rule 5)`。
5. 第 28 行 `ZoneCost:54` 只是类声明行，而断言点名 `ZoneCost.cost(Rect,Context)`（实为 `ZoneCost:171`）；另「scores **only** last frame's layout」过强（`Context` 同时吃当帧 `placed` 与上一帧 `previous`/`previousLeftOf`/`previousAbove`）。改为「scores against last frame's layout `ZoneCost:171`」。

字节预算内的压缩（无语义损失，为修上述条目腾预算）
6. 第 61 行规则表压缩：`worldOnly own world`→`worldOnly`、`zone anchor not none`→`zone anchor≠none`、`zone entry full/compact`→`zone tier full|compact`、`rigid no worldOnly/zone`→`rigid×worldOnly/zone`（11 条与 `FacetRules` javadoc 清单逐条对应，未删规则）。
7. 第 71 行生成者脚注改为记录本轮修复（v2 内容保留为缩写），并删冗余表述。

## 已亲手复核、确认无误（不改）

- 第 21–22 行 taffy 接管语义 + 陷阱「chained later `useTaffy()` resets prior writes」：真 `Layout(loc 100,200, size 50×20)` + 真 `LayoutScope` 探针——`fixedPos(24,12).then(setSize(120,24))` → `(24,12)+120×24`；`fixedPos(...).then(fixedSize(120,24))` → 位置被 taffy 重置为 `(100,200)`+120×24；`fixed(1,2,3,4)` → 原样 4 值、不读 taffy；`offset(5,6)` → taffy+(5,6)=`(105,206)`；`LayoutScope.create(null).useTaffy()` → `IllegalStateException: No taffy layout available`（`LayoutScope:94` 逐字对上）。
- 第 22 行「unwritten=unresolved→taffy fallback `Widget:1434`」：`:1434` 为 `if (scope.isResolved())`，else 分支 `:1437-1440` 注释即「Handler did not resolve — fall back to taffy」，语义对（代表行）。
- `Widget` 是 **class** 不是 interface：`Widget.java:75` `public class Widget implements Renderable, …`，第 13 行「`base.Widget` (class)」成立（本清单第 3 项必修缺口抽查中属本文件的那一条）。
- 第 13 行包归属逐类验证：所列 `inworld.{algorithm,coordinator,group,layout,stability,zone,space}` + `layout`/`base` 的每个类型均在声明包内、真实存在（反引号类型抽查 5 个：`OrbitRing`→`inworld.algorithm`、`SwitchGate`→`inworld.stability`、`ZoneWeights`→`inworld.zone`、`AnchorFrame`→`inworld.layout` 均归 03；`SpaceMask`/`SpacePolicy`→`inworld.space`，manifest 把该包主题交 06，03 仅在签名与包清单中出现，第 69 行已链接 [06]，kb_check 0 WARN）。
- 第 26 行十个 preset 常量、第 41 行 `Params` 15 分量顺序、第 40 行 `InworldVariant` 7 分量顺序、第 28 行 `Direction` 8 常量、第 29 行 `VariantLadder` 面积非增/`level==index`（`:78-81,85-96`）：逐分量对上。
- 第 32–39 行所有 `file:line`（`FacetRules:215`、`VariantLadder:86`、`StageCatalogs:400`/`:418`、`AssembledElement:318`/`:343`、`InworldCoordinator:164`、`LayoutEnvironment:36`、`SwitchGate:30`、`CoordinationResult:142`、`AlgorithmProfile:37`、`InworldElement:14`、`ElementProposal:49`、`stability/package-info:33`）逐条打开：行号命中、语义一致（部分为块代表行，见遗留风险 3）。
- 第 33 行「mod init, pre-assembly」= `StageCatalogs` 类 javadoc 原话；`requireCandidateStrategy/Avoid/Rank` 未知名 → `IllegalArgumentException`（`:444`）；`:418` built-in 不可反注册。
- 样例 6 方法真跑（探针 JVM，非仅编译）：
  - `declareNameplateSpec` → `id=nimbus:healthbar profile=nameplate anchor=entity spaces=[worldAnchored] rungs=3 zone=true orientation=cameraBillboard worldOnly=false`（与注释「profile preset + 单一 facet 覆盖」一致）；
  - `customLayouterGrant` → `FloatRect{x=342.0, y=142.0, w=140.0, h=100.0}`（三回调都跑到、grant 真返回，非 null）；
  - `assembleAndDriveFrame` → `present=true rect=FloatRect{x=410.0,y=187.0,w=100.0,h=26.0}`；
  - `arrangeClusterGroup` → `clusters=[ClusterView[a,[a,b]], ClusterView[c,[c]]] aggregated=1 hidden=0`（代表 + “+N” 语义成立）；
  - `stabilizeLabel(1.0,100,100)` → `Output[x=99.0, y=100.0]`（dwellFrames=2 连提两次 → 提交切换 → 像素 latch，与描述一致）；
  - `overrideWidgetLayout` → `WidgetGroup@…`（本环境可实例化，未抛异常；其 `LayoutScope` 语义用等价 handler 探针验证 = 24,12 + 120×24）。
- 第 57 行 5 个 `<!-- sample:… -->` 标记全部解析到真实类与方法（kb_check）。
- 密度：心智模型 3 句 ≤5；正文无废话行；契约节 must/never 前置。

## 遗留风险

1. **库内 javadoc 与实现矛盾（未改库）**：`ElementSpec.withAnchor` 的 javadoc 说跨族重锚「swaps the space layers first」，实现（`:196-216`）只调 `cohereOrientation`、`spaces` 原样透传——探针已证不换层就抛 rule 2。KB 按实现写；`docs/inworld-type-catalog-mapping.md:11-12` 的调用方口径与 KB 一致，故 javadoc 才是需修的一方。同类：`LayoutScope:28-29`「the widget manages layout itself」 vs `Widget.applyLayout:1437-1440`「fall back to taffy」（KB 按代码写）。
2. **跨族重锚不是「换完 spaces 就通」**：先换 `spaces` 再换到 `cameraTracked` 仍可能撞 rule 5（`InworldProfile.nameplate` 的组策略是 `ClusterToRepresentative`，探针：`ClusterToRepresentative needs a world anchor (rule 5)`）。KB 第 24/65 行只断言「必要前置 = 先换 spaces」，未承诺充分性。
3. **代表行引用**（非方法精确行，语义经核）：`Widget:1434`（回落在 1437-1440）、`VariantLadder:86`（面积检查抛出点，tier/level 在 `:78-81,91-92`）、`ElementProposal:49`（守卫首行，抛出在 `:50`）、`InworldProfile:54`（enum 声明支持「closed enum」，记忆化实为 `:185-200`）、`AlgorithmProfile:37`、`FacetRules:215`（rule 8 首行）。
4. **字节预算**：8184/8192（余 8 字节）。因此未能补入 `<!-- sample:LayoutSamples#assembleAndDriveFrame -->`（需 +52；方法名仍见第 57 行括注），且第 13 行 `inworld.layout.{}` 未列 `OrientationFacet`/`SpaceFacet`/`AvoidanceFacet`/`ElementFacets`/`StabilityFacet`/`InworldLayoutContext`。后续补足请先删等量内容。
5. **不在本文件范围**：清单第 3 项的其余必修缺口（`StyleVar` FQN=04/05、`Order`/`Constraint` 嵌套=09、插件 public 无参构造器=09、`Rect2i` 归属=09/11、lang 键无 `%s`=05）本轮**未**核对，属对应文件责任。

## 结论

可信。24 处出处全部亲手对源码（含 javadoc 与实现），确认 19 处、修正 5 处；2 条与源码相反的断言（跨族重锚「自动换 spaces」）已按探针实测改正，2 处挂错断言的引用已归位。API 表 19 行签名、11 条规则编号、6 个样例方法（真跑）全部一致；`kb_check.py` 0 FAIL 0 WARN、`compileSamplesJava --rerun-tasks` 绿。保留项是库内 `withAnchor` javadoc 与实现矛盾、若干代表行引用与 8 字节预算，见「遗留风险」1/3/4。


---

## 追加说明（2026-09-29，范围变更补记；上文为历史记录，不改写）

本轮把 `docs/kb/03-layout.md` 收窄为**纯 inworld 主题**：原属本文的屏幕空间 taffy/`LayoutHandler`/`LayoutScope` 内容（含 `overrideWidgetLayout` 样例标记）已迁出到新文件 `docs/kb/14-flex-layout.md`。上文审计写于迁移之前，因此下列条目对**当前** 03 文件已失效（保留原文以存史）：

- 「校对统计」把 `LayoutHandler` 4 个静态工厂 + `then`、`LayoutScope` 5 方法计入了 03 的 API 表；这两行已不在 03——现表 19 行全部为 inworld 类型（`ElementSpec`/`InworldProfile`/`AnchorFacet`/`ZoneFacet`/`DegradeFacet`/`VariantLadder`/`AvoidanceFacet`/`SpaceFacet`/`GroupFacet`/`FacetRules`/`StageCatalogs`/`PipelineAssembler`/`InworldLayouter`/`InworldCoordinator`/`LayoutEnvironment`/`GroupLayoutEngine`/`SwitchGate`/`CoordinationResult`/`AlgorithmProfile`）。
- 「已亲手复核」开头「第 21–22 行 taffy 接管语义 + 陷阱『chained later useTaffy() resets prior writes』」、`LayoutScope.create(null).useTaffy()` ISE、`Widget:1434`（回落实为 1437-1440）——这些**行号与引用对应的是旧 03 正文**，现无此内容。
- 「已亲手复核」第 13 行「`base.Widget` (class)」：现 03 的包清单已无 `base.Widget`；该类现由 14 的包清单列出（`dev.vfyjxf.cloudlib.api.ui.base … Widget`），`Widget` 的树/生命周期由 [01] 主题负责。
- 「已亲手复核」的样例第 6 个方法 `overrideWidgetLayout`：其 `<!-- sample:LayoutSamples#overrideWidgetLayout -->` 标记已从 03 移到 14（14 第 52 行）。03 现存 **4** 个标记（`declareNameplateSpec`/`customLayouterGrant`/`arrangeClusterGroup`/`stabilizeLabel`，第 55 行）。
- 「遗留风险 4」的「8184/8192、余 8 字节、未能补入 `assembleAndDriveFrame`」为**旧值**：当前 03 为 **7522 字节（余 670）**，`assembleAndDriveFrame` 标记仍未标注（方法名仅见第 55 行括注）。

**迁移核对——无事实无家可归**（被移出的 `LayoutHandler`/`LayoutScope` 事实逐条在 14 中重新落位）：

| 旧 03 事实（上文所记） | 14 中的落点 |
|---|---|
| `LayoutHandler.fixed`/`fixedPos`/`fixedSize`/`offset` + `then` | 14 API 表第 33 行（`Widget.java:1381-1394`；`LayoutHandler.java:40-107`） |
| `LayoutScope.{create,taffyLayout,useTaffy,isResolved,setBounds,setPosition,setSize,offset,x,y,width,height,pos,size}`、`set*` 置 resolved | 14 API 表第 34 行（`LayoutScope.java:68-216`） |
| 「later `useTaffy()` resets every earlier write」陷阱 | 14 契约第 58 行（陷阱 3） |
| `useTaffy()` 无 taffy 布局抛 ISE | 14 契约第 59 行（陷阱 4，`LayoutScope.java:94-96`） |
| unwritten=unresolved → 回落 taffy | 14 心智模型与第 59 行（`Widget.java:1421-1428`） |

**当前 03 内部一致性**：When-to-read（第 3 行）与 See-also（第 67 行）均以链接指向 [14]；心智模型、包清单、API 表、样例、契约全部为纯 inworld；`grep LayoutHandler|LayoutScope|useTaffy|taffy|UIStyles|useStyle|Widget` 仅命中这两条 [14] 链接，无残留正文引用。

**门禁（2026-09-29）**：`python3 docs/kb/tools/kb_check.py` **PASS — 15 topic files, 0 failures, 0 warnings**；`./gradlew compileSamplesJava` **BUILD SUCCESSFUL**；03 字节数 **7522 ≤ 8192**。

判定：上文审计对当前 03 的 inworld 事项仍然成立；涉及 taffy/`LayoutHandler`/`LayoutScope`/`overrideWidgetLayout` 的条目按本补记作废，其事实已由 14 承接。

---

## Addendum — 2026-09-29 (V1 rewrite audit)

Scope: the from-scratch prose rewrite of `docs/kb/03-layout.md` audited against the pre-rewrite prose
(`/tmp/kb-rewrite/original/03-layout.md`) and the writer's fact contract (`/tmp/kb-rewrite/facts-03.md`).
`src/main/java/**` is ground truth. This addendum also re-checks the six *new* claims the rewrite introduced
beyond the fact sheet — none is fabricated.

### Mechanical parity (old → new)

- **Sample markers:** 4/4, byte-identical, exactly once each.
- **Version footer:** the `<!-- v2: placementOf→Optional :235; StageCatalogs dup IAE :400/:418. v3: … -->`
  comment is carried byte-identically.
- **See-also / link targets:** every old target present; `docs/inworld-type-catalog-mapping.md` is re-pointed
  to `../inworld-type-catalog-mapping.md`, which is where the file actually lives (the old spelling did not
  resolve from `docs/kb/`). Same target, corrected path.
- **Anchors:** 20/20 distinct old anchors survive; `StageCatalogs:418` and `InworldCoordinator:235` (old only in
  the footer comment / as bare `:235`) are now also stated in the body. Nothing lost, two facts promoted out of
  a comment.

### Fact-contract coverage

- `## facts` — every bullet represented: mental model (declarative chain profile → spec → assembled → driven,
  `FacetRules` re-run at construction, placement holds (anchor, offset) with `screenRect()` derived, dock edge
  is not a zone, the two escape hatches); all 19 API rows; the eleven rules named R1–R11 and all never/must;
  the version notes; the skeleton including the `=declareNameplateSpec+assembleAndDriveFrame` equivalence
  (`assembleAndDriveFrame` exists — `LayoutSamples.java:193`); the 4 markers; the links (plus geometry link to
  `10-units-math.md`).
- `## extra` — 22-class catalog count, "screen-space layout lives in 14", when-to-read.
- **One gap found and fixed:** the degrade bullet "the coordinator owns the walk" had vanished. Restored (see
  fixes); source support is `InworldElement.java:18-19` — "The coordinator owns the ladder walk; an element
  cannot talk it out of a degradation".

### New claims verified against source (no fabrication)

- **R1–R4 expansion** (blockFace orientation needs a face anchor; groundParallel a position or face; the
  billboards a world anchor; screen a tracked/no anchor; the worldAnchored layer needs a world anchor; a ghost
  dodges nothing, is dodged by nothing, ignores exclusions, takes anchored single-candidate placement only) —
  matches `FacetRules.orientationCompatible` (`:106-111`), `rule2` (`:130-136`), `rule3` (`:138-148`),
  `rule4` (`:150-160`).
- **R5–R7** (`OrbitAroundAnchor`/`ClusterToRepresentative` need a world anchor, the latter a cluster-binding
  profile; world-only brings a custom layouter or a world anchor) — `rule5` (`:162-169`), `rule6`
  (`:171-177`), `rule7`/`validateWorldOnly` (`:185-191`).
- **R8–R11** (zone needs screen participation, anchor ≠ `none` and ≠ dock cursor, entry tier `full`/`compact`;
  rigid never world-only and never with a zone) — `rule8` (`:214-223`), `rule9` (`:225-234`), `rule10`
  (`:236-243`), `validateAvoidanceClass` (`:253-270`).
- **"null field → screen-center Gaussian"** — `ZoneFacet.java:22-27, 36-37, 63` (`defaultAttentionSigmaPx`).
- **"≥1 rung"** — `VariantLadder.java:58-59` and `DegradeFacet.java:32` ("a ladder needs at least one rung").
- **"≥1 layer"** — `SpaceFacet.java:26-27` (empty layer set throws).

### Style recomposition

| measure (kb_check `shingles()`, code fences excluded) | old | new | Jaccard | min-containment |
|---|---|---|---|---|
| 8-word shingles, whole file | 767 | 851 | 10.4% | 19.8% |
| 8-word shingles, prose only | 213 | 366 | 1.0% | 2.8% |

Prose overlap is the lowest of the three audited files: the rewrite expanded Contracts & pitfalls from 5
bullets into a rule catalogue plus a never/must list, keeping only isolated technical phrases. Longest shared
prose run outside signatures/anchors: **9 words** ("register strategies post assembly or under a taken name") —
below the 12-word flag line.

### Source-truth spot check (30 anchors opened)

`ElementSpec.java:196` (`withAnchor`; its javadoc at `:190-194` states the same "swaps the space layers first"
rule the KB asserts) · `FacetRules.java:215` (rule-8 first line; all eleven rules read in full) ·
`InworldProfile.java:54` (closed enum) · `:64` (`new InworldGroup(Constants.namespace, "nameplates", …)`) ·
`AnchorFacet.java:14` (kind decides `SpaceKind`) · `ZoneCost.java:171` (`cost(Rect, Context)`) ·
`VariantLadder.java:86` (requested-area growth throws; level = index at `:78-82`; tier regression at `:92`) ·
`GroupFacet.java:29` (`none()` sentinel) · `StageCatalogs.java:400` (duplicate name) · `:418` (built-in
un-unregisterable) · `AssembledElement.java:343` (`beginFrame` first) · `:318` (`reserve` must not return
null) · `InworldCoordinator.java:164` (`register`, duplicate id) · `:235` (`Optional<InworldPlacement>
placementOf`) · `:149` (`withDefaults`) · `LayoutEnvironment.java:36` (zone inputs resolve empty, never fail) ·
`GroupLayoutEngine.java:234` (duplicate member ids) · `SwitchGate.java:30` (`dwellFrames` consecutive
proposals) · `CoordinationResult.java:142` (`lodTierOf` bridge) · `AlgorithmProfile.java:37` (closed entry) ·
`InworldElement.java:14` (+`:18` coordinator owns the ladder walk) · `ElementProposal.java:49` (retracted ⇒ no
candidates) · `stability/package-info.java:33` (never a wall clock; explicit dt/time) · `ZoneCandidates.java:42`
(`Direction` has exactly the eight named values — no edge) · `InworldPlacement.java:53` (`screenRect()` derives
on demand) · `InworldGroup.java:19` (`record InworldGroup(String namespace, String kind, String
discriminator)`) · `DegradeFacet`/`SpaceFacet`/`ZoneFacet` as listed above.

### Fixes applied (1)

1. **Restored a dropped fact** — API quick reference, degrade row, contract cell: `… level = index
   (`VariantLadder:86`)` → `… level = index (`VariantLadder:86`)**; the coordinator owns the ladder walk**`.
   (+39 B.)

### Reported, not changed

- **Empty Purpose cells:** 10 of 19 API rows leave the Purpose column blank (`||`), where the old file labelled
  every row (`override`, `presets`, `anchor`, `zone`, `avoid`, `rules`, `env`, `stable`, `result`, `algo`). The
  column header is correct and no fact is lost, but the grid no longer scans row-by-row. Filling the ten short
  labels costs ~54 B against 15 B of remaining slack; deferred as a deliberate budget trade, not an oversight.
- **`ElementSpec.withAnchor` javadoc vs implementation** (pre-existing, from the earlier audit): the javadoc at
  `:190-194` says cross-family re-anchoring "swaps the space layers first" while the body `:196-216` only
  coheres orientation and passes `spaces` through — so the caller must swap `spaces` first. The KB states the
  caller-side requirement, which the rule-2 probe confirms; the library javadoc is the side that needs fixing.
- Byte position: 8139 → **8177 / 8192**.

### Verdict

**rewrite-faithful** — 4/4 markers and 20/20 anchor facts preserved (two promoted from the footer comment),
every fact-sheet bullet covered after restoring one, all six new source claims verified true, 1.0%
prose-shingle Jaccard, longest shared prose run 9 words, 30 source anchors verified true.
