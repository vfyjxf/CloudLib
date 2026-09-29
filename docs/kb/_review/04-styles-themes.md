# 验证: 04-styles-themes.md（M1 英文版重核）

验证对象：`docs/kb/04-styles-themes.md` + `src/samples/java/dev/vfyjxf/cloudlib/samples/StyleThemeSamples.java`
方式：逐条打开 `File.java:line` 核对行号与语义；表格每行签名（参数类型/顺序/泛型/`@Nullable`/返回型）与契约逐字对源码；样例按语义核对（非仅编译）；周边缺口（StyleVar FQN、Widget 是 class）实查。
基线状态：`8177 bytes`、`kb_check` 0 FAIL 0 WARN（旧报告记的 6125 bytes 是 v3 中文版，与当前英文 M1 文件不对应，本轮全部重核）。
最终状态：`8179 bytes`（≤8192，余 13 字节）；`kb_check.py` 全库 **PASS — 11 topic files, 0 failures, 0 warnings**；`./gradlew compileSamplesJava --rerun-tasks` **BUILD SUCCESSFUL**（7 tasks executed，真编译）；改动文件仅 `04-styles-themes.md` 与本报告（样例类未改）。

## 核对统计

引用实例 **40 处** = 32 处 `File.java:line`（其中 3 处在文末 `<!-- fixed from v2 -->` 注释内）+ 8 处 `:nnn` 续引；**27 个不同 file:line 目标 + 8 个续引目标全部打开源码核对**。

| 类别 | 数 | 说明 |
|---|---|---|
| 确认无误 | 33 | 行号与语义逐字一致（含 5 处区间端点精确切在方法体/区域内） |
| 内容修复 | 4 | 1 处契约措辞与源码不符、1 处行区间起点漂 13 行、1 处交叉引用指向不存在的内容、1 处补入已核实契约（覆盖缺口） |
| 预算压缩 | 1 | `IllegalArgumentException`→`IAE`（字数换字节，语义不变） |
| 样例语义 | 6 | 6 个 sample 标记方法真实存在（`customPropertyLens` 带参 `Widget`），注释与源码行为一致，无需改 |
| 反引号类型抽查 | 12 | `StyleVar`/`StyleContext`/`Shadow`/`ScrollbarStyleData`/`EdgeRect`/`UIEffects`/`Widget`/`Theme`/`Themes`/`BuiltinKeys`/`Specificity`/`NineSliceTexture` 归属与存在性全部正确 |

### 逐条核对明细（关键确认项）

- `Widget.java:1275-1296`：即私有 `reapplyStyles()`，顺序 `style.reset()`(1276) → `defaultStyle.apply`(1277) → `themeStyle.apply`(1279) → `for(codeStyles) style.apply`(1281-1283) → `codeVars.forEach(style::setVar)`(1287)。"三段重放、同 key 后写胜、主题在中段"逐字成立 ✓
- `BuiltinKeys.java:52-60`：类 javadoc 原文即"vocabulary is **closed**：{@code StyleKey}'s constructor is package-private"+ 只留 longhand；`StyleKey` 两个构造器（`StyleKey.java:37,58`）确无修饰符 = 包私有 ✓
- `BuiltinKeys.java:662-674`：`background` = `StyleKey<VisualTexture>`，applier `ctx.visualContext().setBackground(v)` ✓；`:74-95` = `byId`(75)/`shorthand`(80)/`all`(85)/`names`(90) 四方法俱全 ✓；`Styles.java:19` = `public final class Styles extends BuiltinKeys` ✓
- `StyleContext.java:188-191`：`setVar` = `vars.put(name, Cascade.substituteVars(value, vars))` = 就地替换 ✓；`:104-231`：`get`(104) 首次未设回落 `key.initialValue()`(114)，`var(StyleVar)`(171) 未设/解析失败回落 `fallback()`(173-177)，`addChangeListener`(212) ✓
- `StyleVar.java:49-194`：名字校验 49-51（IAE）、只读 `write()` 190-192（ISE）、`texture(String): StyleVar<VisualTexture>`(101)、`orElse`(174)、`withWriter`(179) ✓；`VarBinding.java:18-23`：紧凑构造器 18-23，`--` 校验 19-21 ✓
- `Widget.java:1046-1097`：`useStyle(UIStyle)`(1046)/`useStyle(StyleEntry...)`(1059)/`set`(1090) 全为 `codeStyles.add*` 追加、无去重 ✓；`:1150` `defaultStyle` javadoc 明写 applied below theme ✓；`:1042` `style()`；`:1106-1139` `setVar`+`removeVar`，`codeVars` 由 1287 重放 = 跨刷新存活 ✓
- `Theme.java:48-56`（两个构造器，`Meta` 两字段 `@Nullable` 于 :42）、`:108` `resolve(Widget,@Nullable Consumer)`、`:77-140`（`compose` 单层 `return layers.get(0)` 81-83；`applyTree` 共享一个 `Cascade.ResolveContext` 135-140）、`:152` `rootVars` 只收 `:root` ±`--*`、无 `Theme.of` ✓
- `Themes.java:38-136`：`register`(38)、`setActive(ResourceLocation)`(76)、`setActive(List)`(64)、`active()`(89)、`activeIds()`(81)、`refreshTree`(125-130)、`reload`(109)；只改运行时栈不落盘 ✓；`StyleEvents.java:17` `themeReload` 定义行 ✓
- `CssParser.java:27-47`：`parse(String)`(27)/`parse(String,List<CssError>)`(32)/`parseValueList`(38)/`parseSelectorList`(47)，返回型与"errors collected, never thrown / never null"逐字一致 ✓
- `NineSliceTexture.java:77,138,822`：77 与 138 的构造/`of` 默认传 `Wrap.repeat` ✓、822 `withWrap(Wrap)` ✓；`BuiltInTextures.java:454` `get(@Nullable String): @Nullable VisualTexture`、未知名返 null ✓；css `built-in(<ns:NAME>)`（`CssTextures.java:434,606` → registry 键 `ns:NAME`）✓
- `Specificity.java:6-31` 字典序 `compareTo`(21-30) ✓；`EdgeRect.java:61-334`：`all`(61)/`symmetric`(74)/`with`(252)，record 四分量均 `@Nullable`(29) ✓；`Shadow.of(float,float,float,int)`(11) ✓；`ScrollbarStyleData.empty()`(26) ✓
- `UIEffects.java:30-156`：`compose`(30)/`autoFocus`(42)/`scrollable(ScrollState)`(76)/`verticalScroll`(97)/`horizontalScroll`(107)/`floating`(141,156) 全在区间 ✓
- `ThemeEngine.java:50-56`（空 token 声明被 `continue` = var() 不可解析则整条丢弃）、`:103` `warn.accept("unknown property …")` ✓
- **必修缺口抽查（触及本文件的 2 条）**：`StyleVar` 属 `api.ui.style`（`src/main/java/dev/vfyjxf/cloudlib/api/ui/style/StyleVar.java`，非 `style.key`）——文件 L16 明文断言且包清单正确 ✓；`Widget` 是 `public class Widget implements …`（`Widget.java:75`，非 interface），文件只作 FQN 引用、无误述 ✓。其余缺口（PluginDependency.Order/Constraint、plugin 构造器、Rect2i 包、lang 键 %s）不属本文件，未越界。

## 修复清单

1. **L25 契约措辞与源码不符（语义修复）**：`style()` read-only → `style()` read accessor。`Widget.style()`（`Widget.java:1042`）返回的是可变 `StyleContext`（`StyleContext.set/setVar/removeVar/reset` 均为 public），"read-only"是不成立的断言，且与同文件 L54 的 never 规则互相矛盾；改为"读访问器（无 setter）"后与实现一致。
2. **L29 行区间起点漂移 13 行**：`surface keys baseBackground … (:818-858)` → `(:825-858)`。`818` 是 `borderTexture`（`:818-821`），stateful surfaces 区从 `825`（region 注释）起、`baseBackground:831` … `unmarkBackground:855-858`；改后区间与断言对象精确对齐（字节数不变）。
3. **L30 交叉引用指向不存在的内容（断言语义修复）**：删去 `consumers in [11](11-canvas-misc.md)`。实查 `11-canvas-misc.md` 全文：只覆盖 `ScrollState`/`ScrollEffect` 与 `SceneCanvas.shadow(...)`（SDF）、`ShadowTexture`（纹理类型，与样式值 `Shadow` 不是同一类型），**没有任何** `Shadow`/`ScrollbarStyleData`/`EdgeRect` 的条目，该指针会让读者去 11 找不存在的内容；"深读与关联"仍保留 [11] 链接，导航不丢。
4. **L30 补入已核实契约（覆盖缺口）**：新增 `applyTo` merges only set fields (`ScrollbarStyleData.java:34`)。`applyTo`(34-39) 只写非 null / 正数参数（null、-1 = keep existing），这是 `empty()`/-1 语义的关键行为，原行只列签名与 `Specificity`/`EdgeRect` 契约，旧报告遗留风险 #6 因缺字节未决，本轮补上。
5. **L57 预算压缩（措辞）**：`construction throws IllegalArgumentException` → `ctor throws IAE`。与 L7 "`StyleKey`'s ctor"、L24 "IAE/ISE" 用词统一；为第 4 项腾出字节后仍余 13 字节。

（文末 `<!-- fixed from v2: … -->` 注释三条断言复验仍成立：`Styles.java:19` 继承、`BuiltInTextures.get(@Nullable String)`、`StyleEvents.java:17`；本轮修复不追加进该注释——仅余 13 字节，改由本报告记录。）

## 遗留风险

1. **L31 "Effect is not idempotent — remounting re-applies" 表述不精确**：`Widget.useEffect`（`Widget.java:1371-1376`）无条件 `for (Effect e : effects) e.apply(this)`、无去重，"非幂等"正确，但机制是**每次 `useEffect` 调用立即重跑 `apply`**；"remounting" 只是其中一类表现（如 `autoFocus` 注册的 onMount 回调在重挂载时再触发）。建议在有字节时改为 "every `useEffect` call re-runs `apply`"。样例注释（"runs at useEffect time … mount once"）是对的，未改。
2. **`Shorthand` 未进包清单**：表格 L22 引用 `Shorthand`，类型真实存在于 `api.ui.style.key`（`public`），但 L13 的 `api.ui.style.key.{…}` 未列，闭卷写 import 时需自行推断。需 ~10 字节，余量 13 字节，未改。
3. **`Shadow` 的契约仍为空白**：`Shadow.of` 只有签名（语义：x/y 偏移、blur、argb），行内未写；同时删掉 [11] 指针后，"样式值→渲染消费端"在 KB 内已无指向（11 只有 `ShadowTexture` 与 canvas SDF `shadow`，非同物）。
4. **04 与 11 在 NineSliceTexture/BuiltInTextures 上轻微重复**：04 L29 的 `NineSliceTexture.of/withWrap`、`BuiltInTextures.get(…)` 与 11-canvas-misc.md 的 9-slice 行（含"unknown id → null"、`NineSliceTexture:822`/`BuiltInTextures:454`）同事实两处出现；manifest 把 `api.ui.texture` 归 11。`kb_check` 8-gram 检查 0 WARN（未越 15%），故未动；彻底归位需跨文件协调，超出本 agent 允许范围。
5. **L23 区间是两段并集**：`UIStyles.java:119-986,507-1096` 作为"覆盖区间"可用（`padding:163`…`inset:944-986`；`opacity:507`/`zIndex:511`/`shadow:551`），但 `1096`（`display`）并非本行方法，端点非紧贴；因是包络式引用、且同行另一区间已含目标，未改。

## 结论

**可信**。40 处引用实例逐条打开源码核对，27 个 file:line 目标语义全部成立、无行号漂移 >3 行者；本轮修 4 处内容问题（1 处不成立的 "read-only" 契约、1 处区间起点漂 13 行、1 处指向不存在内容的交叉引用、1 处补入已核实契约），另 1 处为预算压缩；6 个样例方法语义对题且 `compileSamplesJava --rerun-tasks` 真编译通过；`kb_check` 0 FAIL 0 WARN、8179 bytes。遗留 5 条均为密度取舍/跨文件覆盖度，无与源码冲突的断言残留。


## V2 cross-validation addendum (2026-09-29, English)

Scope: parity + fact-contract audit of the 2026-09-29 English M1 rewrite `docs/kb/04-styles-themes.md` against `/tmp/kb-rewrite/original/04-styles-themes.md` (old prose) and `/tmp/kb-rewrite/facts-04.md` (fact contract). Existing Chinese history above is untouched.

**1) Mechanical parity old → new**
- Sample markers: 6/6 (`StyleThemeSamples#codeStyleComposition|customPropertyLens|themeFromCssText|activateThemeStack|visualValueTypes|behaviorEffects`), each byte-identical and occurring exactly once.
- See-also/link targets: 6/6 (`../style-system.md`, `../theme-system.md`, `01-widget-tree.md`, `03-layout.md`, `05-text-lang.md`, `11-canvas-misc.md`).
- Anchors: old carried 27 distinct `File.java:line` tokens (many as ranges). No fact is lost; the rewrite re-anchored ranges to discrete lines and corrected 4 stale spans, each confirmed true against source:
  - `Widget.java:1275-1296` (three-segment replay) → `Widget.java:1262` = `reapplyStyles()`.
  - `Widget.java:1150` (defaultStyle lowest) → `Widget.java:1137` = `defaultStyle(...)`.
  - `Widget.java:1306` (styleTag derivation) → `Widget.java:1293` = `styleTag()` (strips trailing `Widget`, kebab-cases).
  - `Widget.java:1341` (addStyleState) → `Widget.java:1200` = `addStyleState(...)`.
  - `BuiltinKeys.java:52-60` (closed vocabulary) → `StyleKey.java:37` package-private constructor.

**2) Fact-contract coverage**: every bullet under `## facts` (mental model, lookup, compose, custom props, write/read/listen, theme, registry, parse, textures, ast/values, effects) and `## extra` is represented; no never/must is weakened. One signature detail was restored (fix 3).

**3) Style recomposition**: 8-word shingle overlap old↔new = **9.6%** of min (909 old / 976 new shingles). Longest shared run inside Mental model / Contracts = 4 words; the only >12-word runs are the sample-marker block and the `Signature | Purpose | Contract` header (structural floor). Prose is genuinely recomposed.

**4) Anchors spot-checked against source** (all true): `Widget.java` 1262/1137/1157/1293/1200/1328/1033/1029/1046/1077/1107/1112; `StyleKey.java:37`; `BuiltinKeys.java` 75/80/85/90/662/831; `internal/ui/style/SelectorMatcher.java:176` (`equalsIgnoreCase` on tag vs `contains` on class); `Theme.java` 48/77/108/127/152; `StyleContext.java` 104/171/188/212; `StyleVar.java` 50/101/174/179; `VarBinding.java:18`; `Themes.java` 38/64/76/89/125; `StyleEvents.java:17`; `CssParser.java` 27/32/38/47; `Specificity.java:22`; `EdgeRect.java` 61/74/252; `Shadow.java:11`; `ScrollbarStyleData.java:34`; `NineSliceTexture.java` 77/138/822; `BuiltInTextures.java:454`; `UIStyles.java` 163/507/551/1305; `UIStyle.java` 75/144; `UIEffects.java:30`.

**5) Fixes applied (3, byte-neutral except #3)**
1. `Theme.java:64` → `Theme.java:77`: the row lists `Theme.compose`; `:64` is `sheet()`, compose starts at `:77`.
2. `ThemeEngine.java:50` → `ThemeEngine.java:54`: the "poisoned `var()` declaration is dropped" branch is `:54-55`, not `:50`.
3. Restored dropped signature detail `Styles.shorthand(String)` → `Styles.shorthand(String): Shorthand` (old had `: @Nullable Shorthand`; `Shorthand` = `api.ui.style.key.Shorthand`, a real `public interface`, so no coverage WARN). +11 B.

**6) Mechanics**: seven sections in fixed order; table columns exactly `Signature | Purpose | Contract`; one 11-line inline skeleton; `wc -c` = 8160 B ≤ 8192; zero CJK; `> When-to-read:` matches the 04 routing trigger in the new `_index.md` in substance (Styles/useStyle/StyleKey, theme css, `--*` custom property, effects).

**7) Residuals (reported, not fixed)**: `@Nullable` return types on `byId/shorthand` are rendered as the "null when unknown" clause; `Shadow.of` offset/blur/argb semantics still not spelled inline; samples not compiled in this pass (out of scope for this auditor).

**Verdict: rewrite-faithful** — 3 small defects fixed, 0 facts missing, no false claim retained.
