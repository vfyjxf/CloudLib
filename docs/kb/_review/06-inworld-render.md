# 验证: 06-inworld-render.md（v3 复验）

验证对象：`docs/kb/06-inworld-render.md` + `src/samples/java/dev/vfyjxf/cloudlib/samples/InworldRenderSamples.java`
仓库根：`/Users/vfyjxf/ProjectDir/CloudMods-Inworld/CloudLib-InworldUI`
方法：46 处 `file:line` 逐处 `Read` 原文件核对（不信生成者转述）；表格 12 行的签名/参数顺序/泛型/可空性/前提/抛出逐字对照实现与 javadoc；6 个样例方法按**方法体语义**核对（不只存在性）；反引号真类型抽查归属与存在性；跨文件查重复；`kb_check.py` + `./gradlew compileSamplesJava --rerun-tasks` 强制重编。

最终状态：`8151 bytes`（≤8192，余 41）；`kb_check.py` 全库 `PASS — 11 topic files, 0 failures, 0 warnings`；强制重编 `BUILD SUCCESSFUL`（7 tasks executed）。

## 核对统计（46 处出处：语义-行号修正 5、无据断言删除 1、确认 40）

| 结果 | 数 | 明细 |
|---|---|---|
| 行号/锚点修正 | 5 | 见修复 2–6（1 处漂移 6 行、3 处锚点指向不支撑该断言的邻行、1 处指向实现体而非断言句） |
| 无据断言删除 | 1 | 见修复 1 |
| 确认无误 | 40 | 其余行号该行语义与断言（签名/可空性/前提/抛出/数值）一致 |
| 编造类 / 编造引用 | 0 | 12 行表格引用类型全部存在于 `src/`，且所属包在 `_manifest.yaml` 划归 06 |
| 样例 | 6 | 6 个 `<!-- sample -->` 方法体逐行读过，与 KB 一句话描述一致；仅编译通过不算数 |
| 反引号类型抽查 | 6 | `Projection`(inworld)、`QuadBasis`/`QuadOrientation`(render)、`SourceCursor`/`BlockOriginCursor`/`EntityOriginCursor`(trace.cursor)、`ScreenEdge`(inworld)、`FloatPos`(math)、`LayoutSpace`/`FreeRectIndex`(space)：无张冠李戴 |

按出处逐条要点：
- 签名逐参相符：`Projection.capture(w2v,v2c,camPos,w,h)`（:79-87）、`DepthOrder.farToNear(items,distance,sequence,previousOrder,tieEps)`（:61-67）、`GuideLineAnimation.advance(present,lenPx,geometryId,hovered,dt)`（:255）、`OcclusionProbe.visibility(eye,center,uAxis,vAxis,wPx,hPx)`（:34）、`OffscreenProjector.Result(onScreen,behind,dirX,dirY,angle,screenPos,edgePoint,edge)`（:48-57）、`Supersampling.desired(double,int,int)`（:120）——全部逐字相符。
- 可空性：`worldToScreen`/`worldToScreenDepth` `@Nullable`（:202,:215）；`QuadBasis.hit` `@Nullable`（:431）；`OffscreenProjector.Result.edge` `@Nullable ScreenEdge`（:56）；`TraceSource.position` `@Nullable`（:26-27）；`TraceContext.with(Key,@Nullable T)`（:71）。
- 抛出/前提：`insetMargin<0 → IAE`（:83-84）；`kind==null → IAE` 与 duration 钳 500（:126,:134-135）；`ExclusionProvider` 抛即整帧失败（InworldExclusions :55-56）；`List.sort` 比较器违约（DepthOrder :26-28）。
- 数值断言：上限 8（Supersampling :41）、稳定 10 帧（SupersampleController :29）、五点等权 1/5=0.2（OcclusionProbe :34-43）、struts 取 max 不求和（LayoutSpace :60-64,:106-109）、`clip.w <= 1e-6` 判空（Projection :50,:204,:217）、MaxRects 迭代序确定性（FreeRectIndex :17-20）——均实。
- 行 67 的 `fixed from v2` 四条 provenance 复验为真：`WorldUiPanel.java:91`（always-dirty）、`FreeRectIndex.java:17`（MaxRects）、`SupersampleController.java:29`（10 帧）、`GuideLineAnimation.java:299`（settle）。

## 修复清单

1. **删无据断言**（心智模型）：删去 `pixel center int+0.5`。该细节在 `src/`、`docs/` 全仓 grep（`int+0.5`、`pixel cent*`、`continuous coordinate`）只命中本 KB 自身，无任何源码或文档依据；保留同时被 `Projection.java:26`（ndc→screen 公式，top-left/y-down）与 `FloatPos`（double 坐标 → 连续）支撑的其余部分。
2. **锚点**（表格 off-screen 行）：`on-screen → edge() null (`:48,140`)` → `(:56,60)`。原 `:140` 是 `screenPos = forward > 0 ? worldToScreen(...) : null`，与 edge 是否为空无关；新锚点 `:56`（`@Nullable ScreenEdge edge` 声明）+ `:60`（`Result.onScreen` 工厂传入 null edge）才是该断言的真出处。
3. **锚点**（表格 placement 行）：`QuadBasis.java:24` → `:20,131`。`:24` 是 record 声明，不含 u×v 语义；"u×v 背离观察者"在 `:20`，"退化 → fallbackRight"在 `:131`。
4. **锚点错位**（表格 panel 行）：原 `supersample is a floor; depthTested(false) = x-ray (`WorldUiPanel.java:124`)` 把两个断言挤在一个 cite 上，而 `:124` 只讲 supersample floor，对 x-ray 一字未提。改为 `supersample` is a floor (`:124`); `depthTested(false)` = x-ray (`:81`)（`:81` 是唯一写明 "false → hologram-style x-ray" 处）。
5. **漂移 >3 行**（表格 renderer 行）：`WorldUiRenderer.java:89` → `:89,95`。`:89` 是 `get()` 声明，真正注册 level-stage hook 的是 `:95`（漂移 6）；并置两点同时支撑 "first `get()`" 与 "registers"。
6. **锚点**（表格 avoidance 行）：`InworldExclusions.java:33` → `:13,33`。"providers run every frame" 只出现在类 javadoc `:13`，`:33` 是 `register(ExclusionProvider)` 声明；并置后签名与断言各有其源。

样例类 `InworldRenderSamples.java` **未改动**：6 个方法全部真实存在、签名与 KB 一致、方法体语义对题（`indicatorSide` 处理 onScreen/edge==null 回落 `ScreenEdge.bottom`；`presentationOpacity` 组合 ExitAnimation/PairingPulse/FocusEnvelope 并读 `Sample.brighten()/alpha()`；`resolveTraceOrigin` 用 `BlockOriginCursor.orElse(EntityOriginCursor)` 走 cursor SPI），无需修正，仅做了一次强制重编验证。

## 必修缺口抽查（题面 6 条，逐条验真）

06 文件对下列概念**零提及**（grep `StyleVar|PluginDependency|Rect2i|Widget\b|%s` → 无），故不在本文件修复范围；仍逐条对照源码确认"已修复"为真：

| 缺口 | 源码验真 |
|---|---|
| StyleVar FQN = `api.ui.style` | `src/main/java/dev/vfyjxf/cloudlib/api/ui/style/StyleVar.java` 存在，包名相符 |
| Order/Constraint 嵌套于 PluginDependency | `PluginDependency.java:5,7,11`（record 内嵌 enum，`Order{before,after,none}`、`Constraint{required,optional,optionalRequired}`，:7-24） |
| Widget 是 class 非 interface | `api/ui/base/Widget.java:75` `public class Widget implements …` |
| 插件 public 无参构造器覆盖 private 约定 | `PluginMarker.java:11-12` javadoc "must … have a public no-arg constructor" |
| Rect2i 属 `net.minecraft.client.renderer` | `ui/overlay/OverlayManager.java:10`、`OverlayRuntime.java:7` 的 import 即 vanilla 该路径 |
| 仓内 lang 键无 `%s` | `grep "%s" src/main/lang/` 无命中（en_us/{blocks,keys,ui}.yaml） |

## 遗留风险

1. 多断言行仍只带 1 个 cite（如 `DepthOrder.java:61` 锚方法声明，而 cluster/hysteresis 细节在 `:24-34`；`TraceScene.java:20` 锚类型声明，而 "owner flushes the batch" 在 `:15-16`）。属类型/方法级锚定的粒度问题，断言本身为真；未为省字节强改。
2. `Projection` 判空：KB 写 `clip.w≤1e-6`（跟随实现常量 `behindEpsilon`），而类 javadoc `:27` 写 `clip.w > 0`。这是**源码注释与实现的既有出入**，KB 取了实现；若后续源码统一，需同步。
3. `WorldUiPanel.supersample(int)` setter 只钳 `≥1`（:134），"floor" 语义由自适应管线赋予（`Supersampling :23`、`WorldUiRenderer :336-338`）；`:124` 的 javadoc 明说 floor，断言成立但严格说不是 setter 契约。
4. `ContentVersions.java:41` 锚 "The adapter is stateful…" 段，真正的 "degenerates to a constant" 在 `:43`（漂移 2）；`OffscreenProjector.java:82` 锚构造器，IAE 在 `:83-84`（漂移 2）。均在 ≤3 容差内，未改。
5. `Samples` 里 `mountWorldPanel` 会触发 `WorldUiRenderer.get()` 的静态钩子注册与 Minecraft 依赖，只验证编译期（闭卷/单测不可运行），与 KB 的 "sample 供闭卷抄形状" 定位一致。
6. 验证过程中间态曾出现 `04-styles-themes.md is 8208 bytes (max 8192)` 的 FAIL（同期另一 agent 正在改的邻居文件，不在本次授权范围）；该文件随后收敛，最终全库 `kb_check.py` 为 `PASS — 0 failures, 0 warnings`。因邻居文件为并发编辑，其余量属他方责任。

## 结论

**可信**。46 处 `file:line` 全部打开源码逐行核对：40 处完全相符，5 处锚点/行号收紧（1 处漂移 6 行、1 处 cite 与断言语义错位），1 处无任何源码/文档依据的细节（`pixel center int+0.5`）删除；无编造类、无编造调用、无与源码相反的断言；6 个样例方法语义对题且 `--rerun-tasks` 强制重编通过；06 文件 8151 字节、`kb_check` 零 FAIL/WARN。遗留 6 条均为引用粒度与邻居文件预算问题，不影响任一断言成立。


## V2 cross-validation addendum (2026-09-29, English)

Scope: parity + fact-contract audit of the 2026-09-29 English M1 rewrite `docs/kb/06-inworld-render.md` against `/tmp/kb-rewrite/original/06-inworld-render.md` (old prose) and `/tmp/kb-rewrite/facts-06.md` (fact contract). Existing Chinese history above is untouched.

**1) Mechanical parity old → new**
- Sample markers: 6/6 (`InworldRenderSamples#captureProjection|indicatorSide|mountWorldPanel|occlusionFade|presentationOpacity|resolveTraceOrigin`), each byte-identical and occurring exactly once.
- See-also/link targets: old listed its targets in prose (`../inworld-type-catalog-mapping.md`, `03-layout`, `11-canvas-misc`, `04-styles-themes`); all four are present as markdown links in the new file (plus none lost).
- Anchors: every old `File.java:line` target (31 distinct tokens, ranges expanded) still appears in new — **zero anchors lost**. New adds 7 tightened anchors: `WorldUiPanel.java:81`, `WorldUiPanel.java:124`, `QuadBasis.java:431`, `SourceCursor.java:27`, `WorldUiRenderer.java:142`, `GuideLineAnimation.java:255`, `OffscreenProjector.java:56,60` — all verified against source.

**2) Fact-contract coverage**: every bullet under `## facts` (mental model, snapshot, world→screen, rays, off-screen, occlusion, placement, panel, renderer, ordering, envelopes, trace, avoidance) and `## extra` is represented, including the four v2 anchor resolutions (`WorldUiPanel.java:91`, `FreeRectIndex.java:17`, `SupersampleController.java:29`, `GuideLineAnimation.java:299`). No never/must is weakened.

**3) Style recomposition**: 8-word shingle overlap old↔new = **25.8%** of min (886 old / 933 new shingles) — the highest of the three, but driven entirely by the shared structural floor (identical package FQNs, table signatures, sample markers, section headers, anchors). The longest shared run inside Mental model / Contracts is 6 words; the only >12-word runs are the sample-marker block and the `Signature | Purpose | Contract` header. Mental model and every Contracts bullet are freshly worded (`Screen space is…` instead of the old `=`-style shorthand; each bullet rephrased). PASS on the prose criterion.

**4) Anchors spot-checked against source** (all true): `Projection.java` 202 (`worldToScreen`) / 215 (`worldToScreenDepth`) / 227 (`inFront`), all `clip.w <= behindEpsilon`; `QuadBasis.java:431` (`hit`); `WorldUiPanel.java` 81 (`depthTested` x-ray) / 124 (supersample floor) / 288 (`close`); `WorldUiRenderer.java` 89/95 (`get()` registers level hook) / 142 (`overlays()`); `SourceCursor.java:27` (`resolve`); `InworldExclusions.java` 13 (per-frame) / 33 (`register`) / 56 (throw fails the frame); `LayoutSpace.java:66` (struts, never a sum); `FreeRectIndex.java:17` (epoch rebuild, never per-frame); `DepthOrder.java:61` (`farToNear`).

**5) Fixes applied (0)**: no defect found — no fix needed.

**6) Mechanics**: seven sections in fixed order; one 6-line inline skeleton; `wc -c` = 8144 B ≤ 8192; zero CJK; `> When-to-read:` matches the 06 routing trigger in the new `_index.md` in substance (inworld rendering, space transforms, animation, trace leaders).

**7) Residuals (reported, not fixed)**: `WorldUiRenderer.java:142` anchors the `overlays()` getter although the prose describes "re-register per frame / pass clears them" (javadoc at `:140`) — pre-existing granularity, assertion true; several multi-claim rows carry a single cite (e.g. `DepthOrder.java:61` for both far→near and tie clustering).

**Verdict: rewrite-faithful** — 0 defects fixed, 0 needed, 0 facts missing.
