# 验证: 05-text-lang.md（交叉验证第二轮，M1 / ≤8192 字节预算）

验证对象：`docs/kb/05-text-lang.md` + `src/samples/java/dev/vfyjxf/cloudlib/samples/TextSamples.java`
方法：KB 内 10 处 `file:line` 全部打开源码逐行核对；17 行 API 表逐行对签名（参数类型/顺序/泛型/`@Nullable`/返回型）与契约；8 条契约逐条回溯实现或 lint 规则；6 个样例方法逐语义核对；反引号类型全量抽验归属（`_manifest.yaml`）与存在性；跑 `kb_check.py` 与 `./gradlew compileSamplesJava --rerun`。
最终状态：`8189 bytes`（≤8192）；`kb_check.py` 11 文件 0 FAIL 0 WARN；`compileSamplesJava --rerun` 1 executed `BUILD SUCCESSFUL`。

## 核对统计

| 项 | 数 | 结论 |
|---|---|---|
| `file:line` 出处 | 10 | 全部打开核对：9 处精确命中（零漂移），1 处覆盖不全（已修） |
| API 表行 | 17 | 签名/顺序/泛型/可空性/返回型逐行对上源码，0 编造、0 反例 |
| 契约条目 | 8 | 逐条对源码与 PMD 规则，全部成立 |
| 样例标记方法 | 6 | 类与方法真实存在，语义与 KB + 自身 javadoc 一致 |
| 反引号单标识符类型 | 13 | 全部在 `api/**` 真实存在；归属抽查 5 处均符合 manifest |
| 编造类型 / 编造调用 | 0 | — |

逐处出处证据（行号 → 该行实际内容）：

| 出处 | 落点实况 | 判定 |
|---|---|---|
| `RichTextLayouter.java:275-279` | `switch (arg)`：`case null`/`case RichNode→flattenInto`/`case Component→flattenComponent`/`default→String.valueOf` | 精确 |
| `ItemNode.java:19-21` | `public ItemNode(ItemStack stack) { this(stack, 16, false); }` | 精确 |
| `RichText.java:281-287` | `popStyle()`：栈空 → `IllegalStateException` | 精确 |
| `RichText.java:406-409` | `decorateLast`：`children.isEmpty()` → ISE（原报告已由「文档为空」改为「无已加节点」） | 精确 |
| `RichTextWidget.java:229` | `return measure.layoutAt(contentWidth());`（渲染期取同一布局） | 精确 |
| `RichTextStyle.java:91-101` | `textColor`：槽解析到值→该值；槽未解析→字面色否则 `0x00000000`；无槽→字面色否则 `fallback` | 精确 |
| `LangKeyAsLiteralTextRule.java:39-48` | `KEY_SINKS` 恰 7 条：KeyMapping ctor / Nimbus `OptionSpec` / `Component.translatable` / `RichText.Builder.translatable`（含 `$Builder`）/ `TranslatableNode` ctor / `LangFile.add` / `Map.get`，与 KB 白名单一致 | 精确 |
| `RichTextLayouter.java:214` | `translations.pattern(node.key()).orElse(node.key())` | 精确 |
| `RichTextManager.java:49-54` | 私有构造：`Minecraft.getInstance().font` + `VanillaTranslationResolver`（客户端绑定） | 精确 |
| `CloudLibClient.java:97` | `registerReloadListener(... -> RichTextManager.invalidate())`（重载时丢弃缓存） | 精确 |

其他逐条复核要点：

- 行 13 包清单：`api.text`、`api.text.layout`、`api.text.render` 三包类型逐一在盘上存在（含 `WidgetNode` 在 `api.text`、`VerticalAlign` 在 `api.text`）；`StyleVar` 实为 `api/ui/style/StyleVar.java:41` `public final class StyleVar<T>`（FQN 断言正确）；`Widget` 实为 `api/ui/base/Widget.java:75` `public class Widget`（"a class" 正确）；`CloudLang` 由 `build/generated/sources/langKeys/dev/vfyjxf/cloudlib/data/lang/CloudLang.java` 生成，落点与行 17 描述一致。
- 行 17：`api/text/package-info.java`、`api/text/layout/package-info.java`、`api/text/render/package-info.java` 三处均 `@NullMarked`；`GlyphMeasurer`（:18 `width(String, Style)`、:23 `lineHeight()`）与 `TranslationResolver`（`Optional<String> pattern(String)`）确为接口 SPI。
- 行 25/26/61：`toComponent()` 非文本节点 → `ComponentAdapter.java:76-79` ISE；args 唯一入口 `RichTextLayouter.java:246`（`if (argIndex >= 0)`），无占位符时 args 完全惰性；`translatableFallsBackToKeyAndLiteralPlaceholder`（`RichTextLayouterTest.java:193-215`）断言缺键画键、占位符不满足时字面输出；`translatableSplicesSequentialArgs`（`:160-177`）用 `"Use %s to craft %s"` + `ImageNode` 断言 object fragment 出现（"占位符处内联对象"有单测背书）。
- 行 31：`ClickAction.run(Runnable)`/`of(Consumer<Context>)`、`Context(double,double,int)`；`HoverAction.text(Component)`/`tooltip(Tooltip)` 全部对上（`ClickAction.java:21,45-49`、`HoverAction.java:43-49`）。
- 行 36：`LayoutConstraints.java:13` `unbounded = Integer.MAX_VALUE`；`:24` `maxWidth < 0` → IAE；`wrap(int)`/`unconstrained()`/`withAlignment` 均在。
- 行 37/38/39：`ThemeColorResolver.of(StyleContext)`（`context::var`）/`ofActiveTheme()`（读 `Themes.active()`，含 `null` 短路）/`resolve` 返回 `@Nullable Integer`；`RenderOptions.defaults` + 4 个 `with*` 均 `@Contract("-> new")` 返回新 record；`RichTextRenderer`/`CustomRenderer` 接口签名逐字对上，`RichTextManager.renderer` 为 `private final` 无注入点（"implementable, no injection point" 成立）。
- 行 40/41：`LangEntry` 8 个成员全存在（`of/get/get(args)/component/colored/string/supplier/suffix`），`string()` 即 `component(args).getString()`（eager，"freezes the current language" 成立），`suffix` 拼 `.` + 后缀；`CloudLang.Keys.{debug,generalCategory,openDevtools,rebuildUi}` 与 `CloudLang.Ui.{empty,noContainer,syncing}` 均在生成类中真实存在；`src/main/lang/en_us/{ui,keys,blocks}.yaml` 逐行 grep **无任何 `%s`**（行 41 末句成立）；cloudLang 插件源目录 `src/main/lang/<locale>/**/*.yaml`、输出 `build/generated/sources/langKeys`（`CloudLangPlugin.java:41,54`）与"one file per domain / never edited"一致。
- 行 60：白名单 7 项与 `KEY_SINKS` 完全同集；字面文本槽三点俱实（`TextWidget.of(String):44`、`RichTextWidget.of(String):94`、`TextFieldWidget.setPlaceholder(String):176`）。
- 行 67：`CjkTextRule` 默认 `format = "[\u4e00-\u9fff]"`（:35），按行 `split("\n")` + `matcher.find()`（:51-62），ruleset 未覆写 format → U+4E00–U+9FFF 逐行扫描、em dash/箭头不受限，成立。
- 样例（6 个方法）：`literalDebugText`/`interactiveThemedText`/`localizedInlineImage`/`inlineObjects`/`measureAndHitTest`/`vanillaBridgeAndInk` 全部与方法体语义相符；`StyleVar.color("--warning")` 存在（`StyleVar.java:79`）、`Insets.symmetric(int,int)` 存在（`Insets.java:30`）、`spacer(4)`/`newline()` 存在；`localizedInlineImage` 的 javadoc 已如实写明 `CloudLang.Ui.syncing`（值 `Syncing…`）无占位符故 `ImageNode` 与 `count` 惰性——与源码行为一致。
- 密度：心智模型 4 句（≤5）；表 17 行无空话行；契约 8 条（`never`×4 优先）；六节 + when-to-read 结构齐备。

## 修复清单（本轮 1 处，+8 字节）

1. **出处覆盖不全（语义与行号不匹配）**：行 29 Pen 行末尾只引 `RichTextLayouter.java:178-182`，但该区间只有 `objectAtom` 的 padding 撑盒（`:178-182`），行内另一断言 "verticalAlign = in-line y" 实际在 `:617-623`（`float offsetY = switch (object.style().verticalAlignOr(VerticalAlign.baseline))`，`baseline/bottom/top/middle` 三 case 决定对象盒在行内的 y）。改写为 `RichTextLayouter.java:178-182,617-623`，两条断言各有落点。断言本身经源码验证为真，故只改引用不改断言。

上一轮（v2 时代）记录的 8 条修复在本轮内容中均已生效并复核通过：`onClickLast/onHoverLast` 契约改"无已加节点"（:406-409 为 `children.isEmpty()`）；`RichTextRenderer` 行改"无注入点"（`RichTextManager.renderer` `private final`）；白名单以 `LangKeyAsLiteralTextRule.java:39-48` 收口且 7 项同集；`localizedInlineImage` 的占位符惰性说法已是当前正确版本。

## 遗留风险

1. **字节余量仅 3 字节（8189/8192）**：任何新增断言必须先删等量文字；行尾 `<!-- fixed from v2: ... -->` 是全库 11 个文件的统一溯源注释格式，故保留未删。
2. **"highlight = fragment bg" 无独立出处**：实现实为 `DefaultRichTextRenderer.renderHighlights`（`src/main/java/dev/vfyjxf/cloudlib/text/DefaultRichTextRenderer.java:59-71`，`canvas.fill(fragment.x/y/width/height, highlight)`）。补该引用约需 40 字节，超预算，本轮未加；断言本身已对源码验证为真。（该文件不在 `api/**`，只能以裸 `文件.java:行` 形式引用，写成反引号单标识符会触发 coverage WARN。）
3. **`LangFile.add` 重载未列全**：实际 5 个重载（`String`/`LangEntry`/`ItemLike`/`EntityType`/`MobEffect`，`LangFile.java:34-58`），KB 只列前三个。所列三个为真且覆盖本主题主场景，未列两个偏实体/效果 datagen；补 `|EntityType` 需 11 字节，受同一预算限制。
4. **`DistributedLangProvider` 成员可见性未标**：`file(String)`/`add(String,String)`/`addTranslations()` 均为 `protected`（`:57,62,69`），是"供子类覆写/调用"的 API；KB 未标 `protected`，闭卷写调用时会写出类外不可见的调用（仅在同包子类场景成立）。
5. **"占位符处内联对象"仍无仓内可运行样例**：三个 lang yaml 均无 `%s`，只能靠 `RichTextLayouterTest.java:160-177` 背书（该测试自带 patterns 环境）。补真样例需改 `src/main/lang/en_us/*.yaml` 并重跑 `generateLangKeys`，超出"只改 KB + 样例类"的范围。
6. **样例 `--warning` 槽全仓无主题绑定**（仅测试用 `--accent`）：样例注释已用 "whenever the active theme binds it" 如实限定，属有意选择，未改。
7. **`Tooltip`/`SceneCanvas` 等入参类型只出现在签名中**，其 API 归属 11-canvas-misc.md，本文件未反向链接 11（不构成事实重复，仅导航略欠）。

## 结论

**可信（1 处出处覆盖错误已修）。** 10/10 出处全部亲手打开核对，行号零漂移；17 行 API 表的类型、参数顺序、泛型、可空性、抛出条件与源码逐字一致，未发现任何编造类型或编造调用；6 个样例标记方法真实且语义相符；`kb_check.py` 0 FAIL 0 WARN（8189 B ≤ 8192），`./gradlew compileSamplesJava --rerun` 绿。遗留风险集中在"预算仅剩 3 字节，故 highlight 出处、`LangFile.add` 另两个重载、`protected` 可见性三处只能留报告不进正文"，均非错误事实。


## V2 cross-validation addendum (2026-09-29, English)

Scope: parity + fact-contract audit of the 2026-09-29 English M1 rewrite `docs/kb/05-text-lang.md` against `/tmp/kb-rewrite/original/05-text-lang.md` (old prose) and `/tmp/kb-rewrite/facts-05.md` (fact contract). Existing Chinese history above is untouched.

**1) Mechanical parity old → new**
- Sample markers: 6/6 (`TextSamples#literalDebugText|interactiveThemedText|localizedInlineImage|inlineObjects|measureAndHitTest|vanillaBridgeAndInk`), each byte-identical and occurring exactly once.
- See-also/link targets: 6/6 (`../text/rich-text-api.md`, `pmd-evidence/framework-rules/fw-05-lang-i18n.md`, `10-units-math.md`, `04-styles-themes.md`, `01-widget-tree.md`, `03-layout.md`).
- Anchors: old carried 10 distinct `File.java:line` targets (two as comma-ranges); all facts survive. The ranges were split into per-target anchors, never dropped: `RichText.java:281-287,406-409` → two anchors; `RichTextLayouter.java:178-182,617-623` → two anchors. Both halves open true.

**2) Fact-contract coverage**: every bullet under `## facts` (mental model, factory, content, item, objects, pen, decor, action, entry, cache, hits, fragment, bounds, ink, render, SPI, keys, datagen) and `## extra` is represented. All four `never` rules and the raw-key whitelist (7 sinks) are intact.

**3) Style recomposition**: 8-word shingle overlap old↔new = **11.2%** of min (900 old / 884 new shingles). Longest shared run inside Mental model / Contracts = 7 words (`RichText is immutable … styles`); no run >12 outside signatures/anchors.

**4) Anchors spot-checked against source** (all true): `RichText.java` 281-287 (`popStyle` ISE) / 406-409 (`decorateLast` ISE); `RichTextLayouter.java` 214 (`orElse(node.key())`) / 246 (`argIndex`) / 275-279 (splice switch) / 617-623 (verticalAlign) / 178-182 (padding grows box); `RichTextStyle.java:91-101`; `ItemNode.java:19-21`; `RichTextWidget.java:229`; `RichTextManager.java:49-54`; `CloudLibClient.java:97`; `cloudlang-plugin/cloudpmd/.../LangKeyAsLiteralTextRule.java:39-48` (KEY_SINKS = 7 entries, matching the listed whitelist).

**5) Fixes applied (1)**
1. Table header `|Signature|Purpose|Contract|` → `| Signature | Purpose | Contract |`, to meet the exact-columns rule and match 04/06 and the `_index.md` template wording. +6 B.

**6) Mechanics**: seven sections in fixed order; one 10-line inline skeleton; `wc -c` = 8141 B ≤ 8192; zero CJK; `> When-to-read:` matches the 05 routing trigger in the new `_index.md` in substance (RichText + translation keys).

**7) Residuals (reported, not fixed, budget trade-offs)**: `highlight = fragment bg` still carries no inline source ref (prior review's known trade-off); `LangFile.add` overload list not exhaustive; `DistributedLangProvider` members are `protected` in source but the KB does not mark visibility.

**Verdict: rewrite-faithful** — 1 small defect fixed, 0 facts missing, no false claim retained.
