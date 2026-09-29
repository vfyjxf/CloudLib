# 验证: docs/kb/10-units-math.md

验证对象：`docs/kb/10-units-math.md` + `src/samples/java/dev/vfyjxf/cloudlib/samples/UnitsMathSamples.java`
验证方式（本轮独立复做，不采信上轮结论）：
- 逐一 Read 全部被引源码文件全文：`api/unit/{Ratio,Unit,UnitFamily,UnitConverter,UnitPack,UnitRule,Quantity,MaterialAmount,DiscreteResult}.java`、`api/unit/units/*`（6 个包类）、`api/unit/text/*`（3 个）、`api/unit/exception/*`（4 个）、`api/math/*`（7 个）。
- 对表格每行签名逐字比对参数类型/顺序/泛型/`@Nullable`/返回型；对契约栏逐句比对实现行。
- 用仓内既有单测（`src/test/java/dev/vfyjxf/cloudlib/api/unit/`，11 个类）做运行期反证。
- 纪律：KB 与源码冲突以源码为准，最小 diff，保持 M1 七节结构与英文。

## 核对统计（出处 68 处 / 62 个唯一 `file:line`：修正 2、确认 66、语义反驳 0）

| 结果 | 数量 | 明细 |
|---|---|---|
| 出处行号修正 | 2 | 见修复清单（均净 0 字节） |
| 断言被源码推翻 | 0 | 无一条事实断言与源码相反 |
| 确认正确 | 62 | 62 个唯一 `file:line` 全部落到真实且语义相符的源码行 |

- 出处计数口径：`file:line` 出现的行号总计 **68 次**（含 `Quantity.java:69,80` 重复引用、`Ratio.java:16/29/211`、`UnitComponents.java:16` 各重复 1 次），去重后 **62 个唯一 (文件,行号)**，覆盖 **20 个源文件**。
- 被引类型名 21 个（Ratio/Unit/UnitFamily/UnitConverter/UnitPack/UnitRule/Quantity/MaterialAmount/DiscreteResult/QuantityFormatter/UnitNames/UnitComponents/TimeUnits/EnergyUnits/ItemUnits/FluidUnits/TicUnits/GtUnits/Rect/Size/FloatRect/Insets/FloatPos/Pos/MutablePos/Namespace）+ 嵌套 `Builder`/`RuleStep`：全部在 `src/` 内存在，无编造类、无张冠李戴（`Builder`/`RuleStep` 确为 `UnitConverter.java:196/272` 的嵌套类型）。

## 修复清单（本轮，逐条）

1. **L56 出处行号修正**（字节 0）
   `（Ratio.java:58）` → `（Ratio.java:57）`
   理由：断言为「NaN/Infinity 传给 `ofDecimal`/`approximate` → IAE」。IAE 的抛出点是 `Ratio.java:57`（`if (!Double.isFinite(value)) throw new IllegalArgumentException`）；原引 58 是 `BigDecimal.valueOf(value)`，对 NaN 抛的是 `NumberFormatException`，不支撑 IAE 断言。
2. **L33 出处行号修正**（字节 0）
   `（QuantityFormatter.java:33,75,60,110,152）` → `（QuantityFormatter.java:33,78,60,110,152）`
   理由：75 是该类第二个 `format`（`format(MaterialAmount)`）的右花括号，行内无语义。该行契约栏「inexact gets `≈` prefix」的实现行是 L78（`return value.isExact() ? body : "≈" + body;`）；其余 4 个出处（33 构造器、60 `format(Quantity<?>)`、110 `decompose`、152 `ratioText`）复核无误，保持不动。

### 复验上轮声称的修复（全部为真，未再改）

- `Ratio.java:29,36,71`（L19）：29 即 `of(long,long)` 的 denominator==0 抛 IAE 行；36 `ofDecimal`；71 `parse`（认 `9:1`/`1/9`/`20`，javadoc L69 + 实现 L71-94）。
- `GtUnits.java:37`（L31）：`fixedBridge(ItemUnits.ingot, FluidUnits.millibucket, Ratio.of(144))`，支撑「GT = 144 mB」；32 为 `liter` 声明，60 为 `pack()`。
- `Rect.java:88`（L35）：`int w = Math.max(0, x2 - x1)`，支撑「不相交时零面积」；52 支撑 `contains` 闭区间。
- 样例 javadoc 前置条件（L53、L61）：「pass the {@link #buildConverterWithPacks} converter, the bridges must exist / the base units must be registered」确已写入，且两处措辞不含圆括号，kb_check 的 6 个方法识别全部命中（脚本实测 `resolved: [True ×6]`）。

### 已确认要点（源码级，选摘）

- `Ratio`：`ofDecimal(0.1)` 经 `BigDecimal.valueOf` 恰为 1/10（L56-66）；`exact` 在 multiply/divide/add/subtract 四处 `exact && other.exact` AND 传播（L158/172/191/201），javadoc L14-16 明确「flag 不参与相等」；`create` 恒约分、分母取正、零值分母为 1（L96-114）→ 心智模型「always reduced, denominator positive」成立；`toLongExact` 非整数抛 `InexactResultException`（L212），溢出同类（L216）；`describe()` = `num:den`（L236-238）。
- `UnitFamily`/`Unit`：`measure`/`matter` 工厂（L39/43）；相等只比 `id`+`kind`（L74-78）；`Unit` 为 record，`toString()` = `id.toString()`，而 `Namespace.toString()` = `root:path` → 断言「`toString()` = id」成立（`Unit.java:25-27`）。
- `UnitConverter`：`Builder.add(pack)` 先 `rules(pack.rules())` 再 `baseUnit(pack.baseUnit())`（L217-224）；`convert` 的第二实参即目标单位，`RuleStep` 只有 `fixed/forMaterial/by/byApproximate`，无 `.to(...)`（L208-322）；`by(Ratio)` 按同族/跨族分流（L310-313）且返回 `Builder`；`put` 对 fixed 覆盖、同向同比例、反向同比例均抛 `RuleConflictException`（L353-385）；`checkPositive` 要求 `signum() > 0`（L388-391）；`baseUnit` 标 `@Nullable`（L130）；无 base unit 的 `materialAmount` 抛 `IllegalStateException`（L119-122）；`resolveRatio` 语义「1 from = ratio to」（L152-158）；`canConvert` 先 `from.equals(to)` 再捕 `NoConversionPathException` 返回 false（L139-148）。
- 包常量：`TimeUnits` second→tick 20 全 `fixedRule`（L30-34）；`EnergyUnits` eu→fe 4 为可覆盖 `UnitRule.rule`（L28）；`ItemUnits.base = ingot`（L47）、`FluidUnits.base = millibucket`（L31），均由 `pack()` 注册（L66/L46）；`ItemUnits.gem` 只定义不配规则，javadoc 明写是为避免 ingot/gem 被传递等同（L32-38）；`GtUnits` 中 liter→mB=1、ingot→mB=144 全 fixedBridge，plate/rod/gear=1、1/2、4 ingot 为**非 fixed** `UnitRule.matter`（L34-48）→ KB L31 与文末修订注释均正确；`TicUnits` ingot→mB=90 全 fixedBridge（L25-30）。
- 文本：`format` 的 `≈` 前缀在 L78；`formatDecimal` 用 `MathContext(precision, HALF_UP)`（L99-101）；`decompose` 逐级 `floor` 贪心、跳过零量、末级为零兜底单个 `Ratio.zero`（L117-136）；`ratioText` 返回 `describe()`（L156-158）；`UnitNames.defaults` 由 `unit.id().path()` 派生（L29-34），builder 的 material 限定名（L59-65）；`UnitComponents.langKey` = `"unit."+root+"."+path(/,_ → .)`，故 `minecraft:tick` → `unit.minecraft.tick`（L24-27），javadoc L16 标「Only load this class game-side」。
- api.math：`Rect.contains(int,int)` 双端闭区间（L52-54）、`intersection` 零面积兜底（L82-90）、`move`（L93-95）；`Size.contains` 半开（L7-9）；`FloatRect` 为 record，`around/clampInto/inset/toRect` 位置正确（L18/108/92/117），`toRect()` 用 `Math.round`（L117-118）；`Insets` 组件序 (top,right,bottom,left)（L13）、`uniform`（L20）、`symmetric(vertical, horizontal)`（L30-32）；`FloatRect` javadoc 明写「int Rect rounding would jitter the per-frame motion solver」（L5-9）。
- 异常体系：`InexactResultException`/`NoConversionPathException`/`RuleConflictException` 三者均 `extends UnitConversionException`，后者 `extends RuntimeException` → L13 括注成立。
- 包归属（`_manifest.yaml` 口径）：`api.math`、`api.unit`、`api.unit.exception`、`api.unit.text`、`api.unit.units` 均归 10-units-math.md；抽查的 `Ratio`/`Quantity`/`MaterialAmount`/`FloatRect`/`Rect`/`Insets`/`QuantityFormatter`/`UnitNames`/`UnitComponents`/`GtUnits`/`UnitConversionException` 全部真实存在。`api.util.Namespace`（manifest 归 11-canvas-misc.md）在本文件仅作 import 提示出现，未展开其事实，不构成归属冲突。
- 必修缺口抽查（清单 6 项：StyleVar FQN、`PluginDependency.Order`、Widget 为 class、插件 public 无参构造器、`Rect2i` 包名、仓内 lang 键无 `%s`）：均属 04/05/09/01/11，本文件不涉及——grep `StyleVar|Widget|Rect2i|PluginDependency` 在 10-units-math.md 命中 0 次，故本主题无对应缺口。
- 样例：6 个标记方法均存在、`public static`、与各自 javadoc/README 描述一致；`resolved: [True ×6]`（kb_check 正则实测）。语义经仓内单测运行期佐证（非仅编译）：`FormatterTest:80-83`（5000 s → 1 hour/23 minute/20 second，即样例 `formatQuantityText` 的 3 段）、`FormatterTest:120`（`ratioText` → `1:9`）、`FormatterTest:131`（`≈7 fes`，≈ 前缀）、`CrossFamilyTest:26`/`ModConventionPacksTest:48,108`（GT ingot = 144 mB）、`ModConventionPacksTest:31`（TiC ingot = 90 mB）、`ModConventionPacksTest:94-98`（TiC + GT 同 converter → `RuleConflictException`）、`DiscreteTest:24,33,51-52`（`exact` 仅当余量为零，含 amount=0 场景）、`MaterialAmountTest:46-48,75-79`（跨族 `equivalentTo` 成立；无 base unit → ISE）。
- 密度：心智模型恰 5 句（= 上限）；表格 19 行无空话行；契约 10 条全部以 never(5)/must(5) 开头，负例优先；kb_check 跨文件 8-gram 去重通过（0 WARN）。

## 遗留风险（7 项，均未改）

1. **字节余量 21**：8171/8192。本轮两处修正均为等长替换（净 0 字节）；任何后续补充须先压缩措辞。
2. **L36「transforms return new values, never mutate」**：`FloatRect.clampInto` 在无需移动时 `return this`（FloatRect.java:111）。`FloatRect` 是不可变 record，返回 `this` 与新实例在调用方不可观测区分，故按值语义该断言成立；属文档级不精确而非可观测语义冲突，未动。
3. **L37 出处不完整**：只引 `Insets.java:30`（`symmetric`），未覆盖同句断言的 record 组件序（L13）与 `uniform`（L20）。引用的行正确，仅为不完整。
4. **L33 签名栏 `formatDecomposed`（L143）无独立出处**：78 支撑 `≈` 前缀、110 支撑 `decompose`；补齐需 +4 字节，受预算限制未加。
5. **L27 引 `UnitConverter.java:139`**（3 参 `canConvert(...,@Nullable Namespace)`），而签名栏写的是 2 参 `canConvert(Unit<?>, Unit<?>)`（源在 L135）。契约断言「无路径 → false」确在 139-148 实现，同名重载且 2 参版仅转发，故未改。
6. **样例前置条件靠 javadoc**：`convertAcrossFamilies`/`normalizeMaterialAmount` 的 converter 由外部传入，误传会抛 `NoConversionPathException`/`IllegalStateException`；签名无法在编译期阻止，仅注释提示。
7. **样例本身无运行期执行证据**：仓内单测佐证的是同语义的库行为，样例类只做编译验证（`compileSamplesJava`）；未新增测试文件（遵循「仓内已有测试体系、不擅自加脚手架」）。

## 结论

**可信（0 条断言被源码推翻；68 处出处全部命中真实源码行，本轮修正 2 处行号漂移，均净 0 字节）**。必修缺口清单中与本主题相关的项为 0；样例 6 个标记全部可解析且语义与描述一致。遗留风险均为引用完整性、措辞宽泛与 21 字节预算余量，不影响闭卷使用。

验证命令与结果：
- `python3 docs/kb/tools/kb_check.py` → 修完两处出处后即 `PASS — 11 topic files, 0 failures, 0 warnings`（本文件 0 FAIL 0 WARN）；写入本报告前后再跑一次，全库唯一 FAIL 变为 `08-data-sync-events.md is 8202 bytes`（并发他文件、非本主题，本文件仍 0 FAIL 0 WARN）。
- `wc -c docs/kb/10-units-math.md` → 8171 ≤ 8192。
- 出处统计脚本：`occurrences: 68 unique: 62 files: 20`。
- `./gradlew compileSamplesJava` → `BUILD SUCCESSFUL`（首次 `UP-TO-DATE`，为取得真实证据追加 `--rerun` 强制重执行：`:compileSamplesJava` 状态为执行、其余 10 个任务 up-to-date，仍 `BUILD SUCCESSFUL`）。
- 内联脚本枚举 `<!-- sample:X#m -->`：6 个全部解析到真实类与方法。

## Addendum 2026-09-29 (V4) — post-rewrite audit of `10-units-math.md` (English)

Audited the from-scratch rewrite against `/tmp/kb-rewrite/original/10-units-math.md`,
`/tmp/kb-rewrite/facts-10.md` and `src/main/java/**`. Scripts used: mechanical parity
(markers/links/anchors), line-scoped longest-common-word-run, prose-only shingle overlap,
fact-token coverage. File went 8144 B → **8179 B** (≤8192).

### Mechanical parity (old → new)

- Sample markers: **6/6** present byte-identical, each exactly once.
- `File.java:NNN` anchors: old had **62 line refs**; **0 missing** in new (regrouped only, e.g.
  `Ratio.java:29,36,71`, `UnitConverter.java:79,83,99,154,139` + `:130`). New adds no anchors.
- See-also/link targets: `../unit/unit-api.md`, `src/test/.../api/unit/`, `03-layout.md`,
  `06-inworld-render.md` — all present.

### Fact-contract coverage

88 `## facts`/`## extra` bullets checked. **1 dropped fact found and reinstated.** The `Insets`
row kept the field order `(top, right, bottom, left)` but had lost the argument order of
`symmetric`; the old file and facts-10 both carry `` `Insets.symmetric(vertical, horizontal)` ``.
Source confirms `Insets.symmetric(int vertical, int horizontal)` (`Insets.java:30`). All other
bullets are represented; the old file's trailing `<!-- fixed from v2 … -->` provenance comment is
gone but its fact survives as the Contracts bullet "only bridges and `liter` are fixed".

### Style recomposition

8-word-shingle overlap old→new = **21.6 %** (kb_check-style, code fences excluded); tables
dropped = **10.7 %**. No prose sentence shares >12 consecutive words with old. Within the
called-out sections: **Mental model max run 8** ("memoized BFS shortest path over the rule
graph"), **Contracts & pitfalls max run 10** (the `FloatRect` bullet, and that run includes its
anchor). Every remaining >12-word run is a signature-column sequence inside the API table
(`QuantityFormatter`, `UnitNames`, `quantity/convert/resolveRatio`, `TimeUnits` rows) — excluded
by the rule.

### Source-truth spot check (anchors opened)

`Ratio.java:29,16`, `UnitConverter.java:388,120,243,353,130`, `Insets.java:30`,
`GtUnits.java:45-47`, `TicUnits.java:17`, `ItemUnits.java:32`, `FloatRect.java:117`,
`Size.java:7`, `Rect.java:52,88`, plus `QuantityFormatter.java:78,110,152`,
`UnitComponents.java:16,24`. All land on the cited member with matching semantics;
`Rect.contains` closed vs `Size.contains` half-open vs zero-area `intersection` all verified in
`Rect.java`/`Size.java`; `FloatRect.toRect()` uses `Math.round`; `ItemUnits.gem` javadoc is the
transitive-equation warning; `Ratio` is BigInteger-backed reduced/positive.

### Fix applied

1. **Reinstated the dropped `symmetric` argument order** (row 43):
   `| offsets | `symmetric(vertical, horizontal)`; field order `(top, right, bottom, left)` …|`
   (+35 B).

### Residual / reported (not edited)

1. **Grouped-anchor imprecision (inherited).** The Flags row cites `Ratio.java:44` (`approximate`)
   for `isExact/isIntegral/floor/toLongExact/describe`, and the Values row cites
   `UnitConverter.java:79` (the `long` overload) for `quantity(Ratio,…)` (`:83`). The group is
   correct, the individual mapping is not stated — same as the prior report, left as-is.
2. **`FloatRect.clampInto` returns `this` when no shift is needed** (`FloatRect.java:111`).
   `FloatRect` is an immutable record, so "new values returned, never mutated" is
   value-semantically true and unobservable — report-only.

### Verdict

**rewrite-faithful** — markers 6/6, anchors 62/62, links intact, 1 dropped fact reinstated,
no prose near-copies, all fact bullets covered. Gates: `python3 docs/kb/tools/kb_check.py` →
`PASS — 15 topic files, 0 failures, 0 warnings`; `wc -c` → 8179 ≤ 8192;
`./gradlew compileSamplesJava --rerun` → `BUILD SUCCESSFUL` (1 executed).
