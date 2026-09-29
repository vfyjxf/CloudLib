# 验证: 09-plugins-registers.md

验证对象：`docs/kb/09-plugins-registers.md` + `src/samples/java/dev/vfyjxf/cloudlib/samples/PluginRegisterSamples.java`
验证方式：逐条打开源码复核（不采信转述与历史报告）；`./gradlew compileSamplesJava --rerun`；`python3 docs/kb/tools/kb_check.py`；`wc -c`。
字节：验证前 8124 → 验证后 8192（上限 8192，`kb_check.py` 通过；余量为 0，见遗留风险 5）。

## 核对统计

出处 33 处源码 `file:line`（29 处带文件名 + 4 处裸 `:NN` 沿用同节文件名）＋ 6 个 `<!-- sample:... -->` 标记 ＋ 1 处深度文档（`fw-06-registration-lifecycle.md`，抽查 7 个锚点）＋ 3 处 KB 内链：**修正 13、确认 20**。

**已确认正确的关键断言（抽样）**

| 断言 | 源码核对结果 |
|---|---|
| 同批 pluginId 重复抛 ISE（`PluginLoader.java:30-34`） | `:30-34` `throw new IllegalStateException("Duplicate plugins: " + ...)` ✔ |
| `Order.none`／目标缺失不建边（`:43-45`） | `:43` `order()==none → continue`；`:44-45` `id2Plugin` 查不到 → `continue` ✔ |
| `Order`/`Constraint` 嵌套于 `PluginDependency`（`PluginDependency.java:5-24`） | `:5` record 声明，`:7-9` `enum Order{before,after,none}`，`:11-24` `enum Constraint{required,optional,optionalRequired}` ✔ |
| required 缺失 fatal／optionalRequired 缺失跳过（`:61-84`） | `:61-66` 按 constraint 分组；`:67-78` 非空则**不加入** plugins 列表并记 `warning`；`:80-84` `FailureType.fatal`；`:101-113` `loadPlugin` 先 `logger.warn` 再对 fatal 抛 ISE ✔（→据此修正 L11「stay silent」） |
| `@PluginMarker` 契约：public 无参构造器（`PluginMarker.java:11-13`） | `:11-13` javadoc「must implement a ModPlugin subinterface and have a public no-arg constructor」；`AnnotationPluginLookup.java:75` `clazz.getConstructor().newInstance()`；PMD 目录 A-03 同述「完全不声明构造器=隐式 public 无参=合法」✔ |
| `CloudLibPlugin.builtin` = `ofMod("builtin")`（`CloudLibPlugin.java:10`） | `:10` ✔；`client/builtin` 全仓仅 `CloudLibClientPlugin.java:11` 一处声明、无任何实现 ✔ |
| `AnnotationPluginLookup.of` 须在 mod loading 开始后（`:61-66`） | `:61-66` `ModList.get()==null → IllegalStateException`；类 javadoc `:23-24` 同述 ✔ |
| `combine` 只拼接不去重（`PluginLookup.java:27-35`） | `:29-34` 两次 `addAll`，无去重 ✔ |
| 3 参走 commonPool、4 参用传入 Executor | `PluginLoader.java:121-128`→`PluginDispatcher.create(plugins)`→`ForkJoinPool.commonPool()`（PluginDispatcher `:41-43`）；`PluginLoader.java:133-141`→`create(plugins, executor)`（`:45-50`）✔ |
| dispatch 失败抛 `PluginLoadingException`；`dispatchSequential` 顺序执行 | PluginDispatcher `:69-83`、`:228-230`、`:253-255`；`:109-114` 为普通 for ✔ |
| `pluginById` 未知 id 返 null | `DependencyGraph.java:106-108` `@Nullable T pluginById(...)` ✔（`:102-104` 是 `depth()` → 行号收紧） |
| `PluginLoadingException` 每个 cause 进 suppressed（`:17-19`） | `:14-20` 构造器内 `addSuppressed(failure.cause())` ✔ |
| `LifecycleStates` 同一实例重复 id 抛 IAE | `:39-49`，`:45-47` `ids.add` 失败即抛 ✔ |
| `LifecycleDriver` 未 require 报状态抛 IAE；重复 `require` 抛 IAE | `:180-185`（`required.contains` 失败即抛）；`:208-214`（`!required.add(state)` 即抛）✔ →两者合并且补全引用 |
| context 变值／clear → resetEvents + unload | `:80-86`（`previous != null && !equals` → `resetEvents` + `if (loaded) unload`）；`clear()` `:102-115` 同构 ✔ |
| `OverlayRegister` 标 `@ApiStatus.NonExtendable`、重复 id 抛 IAE | `OverlayRegister.java:7,10`；`ui/overlay/OverlayRegisterImpl.java:19-21` `IllegalArgumentException("Duplicate overlay id")` ✔ |
| `registerOverlay` 空默认 | `CloudLibClientPlugin.java:14` `default void registerOverlay(OverlayRegister register) {}` ✔ |
| 句柄在注册窗口内交给每个插件 | `CloudLibClient.java:68-79`：`:68` `new OverlayRegisterImpl()`，`:70-76` for + 逐插件 `registerOverlay(register)`，`:78-79` `OverlayApiImpl.attach` ✔ |
| `OverlayEntry.screen/global` 形状、`OverlayScope{screen,global}` | `OverlayEntry.java:35`（screen(Namespace,Provider)）与 `:59`（global(Namespace,Provider)），另有 String id 与三参重载；`OverlayScope.java:7` `global, screen`（集合等价，顺序不同）✔ |
| `OverlayProvider.create` @Nullable、null = 不激活 | `OverlayProvider.java:19-20` + javadoc `:7-8,16-17` ✔ |
| `OverlayContext` 记录形状／minecraft 非空／`is(Class)` | `:12` `@Nullable Screen screen, Minecraft minecraft, int, int, double`；`:13-15` `requireNonNull(minecraft)`；`:17-19` `is` ✔ |
| `OverlayExclusion.areas/fixed`、`Rect2i` 属 `net.minecraft.client.renderer` | `:16` `List<Rect2i> areas(T, OverlayContext)`；`:21` `static fixed(int,int,int,int)`；`:4` `import net.minecraft.client.renderer.Rect2i` ✔ |
| `BasicEntityBlock` protected 构造器、BE 经 DeferredHolder、`getMenuProvider` 恒 null | `:26-34` 构造器签名逐字一致；`:45` `entityType.get().create(...)`；`:37-41` 恒 `return null`（注释说明旁观者模式）；`useWithoutItem` `:57-64` 走 `MenuInfo` ✔ |
| 扫描失败模式 | `:69` `getAnnotatedBy` 决定漏标者不进循环（连日志都没有）；`:73` `isAssignableFrom` 未实现接口者静默丢弃；`:80-84` 三类实例化失败只 `logger.error` ✔ |
| Nimbus 注册窗口 apply 后即封闭 | `DispatchRegister.java:31-36` `!open → IllegalStateException`；`:51-52` `apply` 置 `open=false`（文件共 72 行）✔ |
| 每个 `@Mod` 显式声明恰好一个 dist、sealed 基类无 `@Mod` | `CloudLib.java:32` `abstract sealed ... permits CloudLibClient, CloudLibServer`（无 `@Mod`）；`CloudLibClient.java:39` `dist=CLIENT`；`CloudLibServer.java:10` `dist=DEDICATED_SERVER`；全仓 `@Mod` 仅此两处 ✔ |
| lifecycle 零生产调用方 | `src/main` 内除 `api/lifecycle/` 自身外零命中；全仓使用者仅 `src/test/.../LifecycleDriverTest.java` 与本主题 samples ✔ |
| `fw-06-registration-lifecycle.md` FR-01..05/M1..M6 | 7 个 heading 全部存在（`:25,58,86,114,142,173,238`）；FR-M6 与本文 L42 同口径（static final 上重复 id = 类初始化失败）、FR-03 引 `PluginDispatcher.java:16-26` 支持本文 L8 ✔ |
| `api/annotation`、`api/item` 仅有 `package-info` | 两目录各一个 `package-info.java` ✔ |

**反引号类型归属抽查（5+，按 `_manifest.yaml` 口径）**

`PluginMarker`／`PluginDependency(Order/Constraint)`／`PluginLoader` → `api.plugin`（manifest→09）✔；`OverlayRegister` → `api.register.ui`（→09）✔；`LifecycleStates` → `api.lifecycle`（→09）✔；`BasicEntityBlock` → `api.block`（→09）✔。
`Widget` → `api.ui.base`（→01，**class 非 interface**，`Widget.java:75`）在本文件只作泛型上界与引用 ✔；`OverlayEntry/Provider/Context/Scope/Exclusion` → `api.ui.overlay`（manifest→11），本文只作为注册窗口的入参类型出现、细节不展开，`See also` 指向 `11-canvas-misc.md` ✔。

## 修复清单

1. **L11 断言与源码不符（「stay silent」）**
   `optionalRequired` 缺失并非静默：`PluginLoader.java:70-77` 记 `LoadingFailure(warning)`，`:101-107` 由 `loadPlugin` `logger.warn("... is skipped because ...")`。
   改为「…is fatal; the rest are warnings at most.」（去掉了「静默」这一与源码相左的说法；`optional` 缺失确实无任何记录，「at most」可覆盖）。

2. **L42 断言会被读成相反事实**
   原文「building on a `static final` fails」可被读成「禁止把 `LifecycleStates` 放 `static final`」，而 `LifecycleDriverTest.java:14-17` 正是这么用且工作正常；框架文档 FR-M6 的原意是「同一 static 初始化器内重复 id → `ExceptionInInitializerError`（类初始化失败）而不是一条日志」。
   改为「duplicate id in one instance throws; on a `static final` it fails class init」。

3. **L33 裸引用 `:61-84` 会被归到错误文件**
   同格前一处出处是 `PluginDependency.java:5-24`，而该文件只有 37 行，`:61-84` 无从查起（语义实属 `PluginLoader` 的 missing-target 判定）。
   改为 `PluginLoader.java:61-84`（已核对 `:61-84` 确为 required→fatal / optionalRequired→skip）。

4. **L40 行号漂移 4 行**
   `DependencyGraph.java:102-108` 含 `:102-104` 的 `depth()`。断言「unknown id -> null」只对应 `:106-108`。
   改为 `DependencyGraph.java:106-108`。

5. **L43 出处缺失一半**
   断言是「unrequired/duplicate `require` throws」，`LifecycleDriver.java:180-185` 只覆盖「未 require 的状态被上报」；重复 `require` 的抛点在 `:208-214`。
   改为 `LifecycleDriver.java:180-185,208-214`。

6. **L45 两处裸引用（其一指向不存在的行）**
   `empty default (`:14`)` 若按同格 `OverlayRegisterImpl.java` 解，`:14` 是 `entries` 字段；`entry calls each plugin (`:68-79`)` 在 23 行的实现类里根本不存在（实为 `CloudLibClient.java`）。
   改为 `empty default (`CloudLibClientPlugin.java:14`); handed to each plugin (`CloudLibClient.java:68-79`)`（「entry calls」→「handed to」沿用 CloudLibClient 实际动作：把句柄逐个交给插件）。

7. **L47 出处不足以支撑「minecraft non-null」**
   `OverlayContext.java:12` 只显示参数无 `@Nullable`，非空由紧凑构造器 `:14` `requireNonNull(minecraft, "minecraft")` 保证。
   改为 `OverlayContext.java:12,14-17`（`:17` 为 `is(...)`）。

8. **L67 「CloudLib `:68-79`」文件名不可解**
   `CloudLib.java:68-79` 是 tick 尾收尾与登出/维度切换/停服监听器，与「uses & drops 句柄」无关。
   改为 `` `CloudLibClient.java:68-79` ``。

9. **L69 裸引用会被归到错误文件并漏一处机制**
   同节上一处出处的文件是 `CloudLibClient.java`，`CloudLibClient.java:69-84` 与扫描错误处理无关；且「漏 `@PluginMarker` 静默消失」由 `:69` `getAnnotatedBy` 决定，原引用未含。
   改为 `AnnotationPluginLookup.java:69,73,80-84`。

10. **L72 裸引用 `:39` 指向错误文件**
    同处前一个出处是 `CloudLib.java:32`，而 `CloudLib.java:39` 是插件加载调用；`dist=CLIENT` 的 `@Mod` 在 `CloudLibClient.java:39`。
    改为 `` `CloudLib.java:32`, `CloudLibClient.java:39`, `CloudLibServer.java:10` ``。

11. **L71 冗余重复（密度）**
    「validated final state」与 L37 表格同格重复；本条独有的信息是「appends 绕过 required-closure 校验」。
    改为「never mutate `PluginLoader.loadPlugin(...)`'s result: appends bypass the required-closure check.」

12. **L15 废话行（密度）**
    原文「Package left, names right; paths never shorten: `Namespace` = `api.util`, plugin interfaces = `api.plugin`.」中，格式说明就写在下方代码块里，且 `api.util Namespace`、`api.plugin` 两例与代码块 L18/L22 完全重复。
    改为「One `import` per name below; paths are never shortened.」（与 07 的同类提示同风格，保留「不做路径简写」这一有用约束）。

13. **（与 1-10 同批的字节账）** 上列 12 项净增 68 字节，由第 12 项（-52）与第 11 项（-23）腾出，终值 8192 = 上限。

**样例类复核（`PluginRegisterSamples.java`，未改动）**

6 个 `<!-- sample:... -->` 标记全部指向真实存在的方法：`declareAnnotatedPlugin` / `loadPluginsInDependencyOrder` / `dispatchPluginsInParallel` / `trackLoadProgress` / `driveLifecycle` / `registerOverlayInWindow`（`kb_check.py` 亦校验通过）。语义逐条对题：
`@PluginMarker` + `public static final class` + 隐式 public 无参构造器（`AnnotationPluginLookup.java:75` 的 `getConstructor().newInstance()` 要求）；`PluginLoader.loadPlugin(logger, String, PluginLookup)` 三参顺序正确；`loadAndDispatcher(..., Runnable::run)` 命中 `:133-141` 四参重载（`Executor` 单抽象方法，`Runnable::run` 合法）；`enqueue(@Nullable String, Consumer)`（`DispatchQueue.java:37`）/`execute(ProgressTracker)`（`:51`）/`logTimings(Logger, String)`（`ProgressTracker.java:140`）签名一致；`LifecycleStates.context(String, Class)`（`:27`）/`event(String)`（`:31`）、`Builder.require/source/onLoad/build` 均存在，`LifecycleSource` 为 `@FunctionalInterface`（`LifecycleSource.java:3-6`）故 lambda 合法；`OverlayEntry.<Widget>global(Namespace, OverlayProvider)` 命中 `OverlayEntry.java:59`，`OverlayProvider` 单抽象方法 `create(OverlayContext)` 故 `context -> null` 合法；样例 `:53` 指向 `CloudLibPlugin.builtin`，属实（`InternalPlugin` 提供），与 L70/L34「client/builtin 才是悬空 id」相互印证。

## 遗留风险

1. **L8 出处偏窄（保留）**：`PluginDispatcher.java:16-26` 直接支撑「同层并发、层间串行」（levels ≠ order），但「beating a builtin needs an explicit `PluginDependency`」那一半的依据在 `PluginLoader.java:43-50`（只按声明依赖建边）＋ Nimbus `DispatchRegister.java:12-20` 的 javadoc。框架文档 FR-03 对同一句话也只用 `PluginDispatcher.java:16-26` 做锚点，且该半句在本文 L70 另有带源码出处的表述（`CloudLibClientPlugin.java:11-12` + `InternalPlugin.java:8-11`），故未改。
2. **4 处裸 `:NN` 仍沿用「同节最近文件名」约定**（L31 `:43-45`、L38 `:69-114`、L44 `:80-86,102-115`、L70 `:11-12`）。逐条按该约定解析后**都落在正确文件且语义相符**（分别为 PluginLoader / PluginDispatcher / LifecycleDriver / CloudLibClientPlugin）；为守住 8192 上限未再补文件名。若下一轮有余量，建议统一改为全名（最少 `LifecycleDriver.java:80-86,102-115` 一处，因为该行行首签名写的是 `LifecycleReceiver`）。
3. **`driveLifecycle` 样例只演示「闸门」的否定面**：`require(level)`/`require(recipes)` 中只有 `level` 被 source 上报，该 driver 实际永不 load；KB 标签与样例 javadoc 都只声称「所有必需项上报后才 load」（条件式，成立），但照抄者可能误以为会 load。属生成者的语义选择，未改。
4. **`PluginMarker` 契约中的「non-abstract + 嵌套须 static」是推导**（注解 javadoc 只写接口+public 无参构造器）；abstract / 非 static 内部类分别落到 `InstantiationException` / `NoSuchMethodException`（`AnnotationPluginLookup.java:80-84`），与 PMD A-03 的四条件口径一致，属合理外推，未改。
5. **文件正好卡在 8192 字节上限**：任何后续修改都必须先裁字；两处腾字节的来源（L15 精简、L71 去重）已在修复清单 11/12 记录。
6. **`OverlayScope{screen,global}` 与源码声明序 `global, screen` 不同**（集合等价，语义无差），未改。
7. **L79 的 `<!-- fixed from v2: ... -->` 变更日志注释不属于 M1 七节模板**（HTML 注释，渲染不可见）。它是上一轮验证者留下的溯源信息，删掉可腾 237 字节，为尊重既有溯源与「最小 diff」未删。
8. **`OverlayRegister#register` 的「重复 id 抛异常」与 `11-canvas-misc.md` 语义重叠**：11 处是带实现出处的 never 规则，09 处是表格里的接口级契约（异常类型与实现路径此处也给了 `OverlayRegisterImpl.java:19-21`）。粒度不同、非双处展开，按 manifest（`api.register.ui → 09`）保留。
9. **验证期间出现过非本文件的 FAIL**：并发验证 agent 正在编辑的 `08-data-sync-events.md`（8202 字节）与 `04-styles-themes.md`（8208 字节）先后被判超预算；两者收敛期间的一次复跑整体为 `PASS — 11 topic files, 0 failures, 0 warnings`（本文件在每一次运行中都 0 FAIL 0 WARN）。若在收尾瞬间仍见 FAIL，请先看被点名的是哪个文件——不是 09。

## 结论

**可信。** 33 处源码出处（29 处带文件名）逐条开档核对，无一处指向不存在的行、无一处编造类或方法；`PluginLoader` 的 required/optionalRequired 语义、扫描失败模式（漏标者连日志都没有）、`cloudlib:client/builtin` 悬空 id、lifecycle 零生产调用方、Nimbus 窗口密封等高危断言全部与源码一致。本轮修掉 13 处：6 处出处归属（含 2 处指向错误文件的裸引用、2 处指向不存在行的裸引用）、3 处行号/覆盖精度、2 处会把读者带偏的措辞（L11「静默」、L42 可读成「禁用 static final」）、2 处密度（L15 重复代码块内容、L71 重复表格口径）。样例类 6 个标记与描述逐条对题、未改动。

验证命令与结果（2026-09-29）：`./gradlew compileSamplesJava --rerun` → `BUILD SUCCESSFUL`（`:compileSamplesJava` 实跑，`1 executed`）；`python3 docs/kb/tools/kb_check.py` → 本文件在全部运行中 0 FAIL 0 WARN，其中一次整体为 `PASS — 11 topic files, 0 failures, 0 warnings`（另两次的 FAIL 来自并发编辑中的 `08`/`04`，见遗留风险 9）；`wc -c` → 8192 ≤ 8192。


---

## Addendum 2026-09-29 — V3 independent audit (English, rewrite-parity pass)

Scope: `docs/kb/09-plugins-registers.md` (live rewrite) vs `/tmp/kb-rewrite/original/09-plugins-registers.md`
(pre-rewrite ancestor) vs `/tmp/kb-rewrite/facts-09.md` (writer's fact contract); ground truth `src/main/java/**`
plus the out-of-tree Nimbus `DispatchRegister` the file cites. Method: scripted parity (markers, link targets,
`File.java:line` anchors, 8-word-shingle overlap) followed by per-claim source reads. The writer's summary and
the earlier (Chinese) report were not trusted.

### 1. Mechanical parity old -> new

- **Sample markers**: 6/6 present, byte-identical, exactly once each (`PluginRegisterSamples#`
  `declareAnnotatedPlugin`, `loadPluginsInDependencyOrder`, `dispatchPluginsInParallel`, `trackLoadProgress`,
  `driveLifecycle`, `registerOverlayInWindow`).
- **Link targets**: the old See-also was plain text, not markdown links, but names all four targets; the new file
  links all four — `fw-06-registration-lifecycle.md`, `08-data-sync-events.md`, `11-canvas-misc.md`,
  `01-widget-tree.md`. Nothing lost.
- **Anchors**: every old anchor token survives (28 -> 32 groups). The four new groups are the **full-name
  expansions of the old bare `:NN` shorthands** that the previous round flagged: `PluginLoader.java:43-45`,
  `PluginDispatcher.java:69-114`, `LifecycleDriver.java:80-86,102-115`, `CloudLibClientPlugin.java:11-12`. Each
  was opened and lands in the file the shorthand implied and on the member the cell names. No drift, no drops.

### 2. Fact-contract coverage

All `## facts`, `## example` and `## extra` bullets of `facts-09` are represented (signature, anchor or clause),
including the verbatim `fixed from v2:` history note the sheet requires. Two soft spots:

- One genuine mismatch (fixed below): the routing trigger says "block/item registration" (and the new
  `_index.md` row says "block and item registration"), but the rewrite's `> When-to-read:` had narrowed it to
  "registering blocks".
- `OverlayExclusion.fixed(...)` lost the old gloss "static regions", but the new contract adds "GUI-scaled",
  which is the source's own wording (`OverlayExclusion.java` javadoc: "Static exclusion area in GUI-scaled
  pixels"), and the `areas`/`fixed` pair is kept with its anchor. Reported, not changed.

### 3. Style recomposition

- Full-file 8-word-shingle overlap old vs new: **7.1%** (shared 58 / min 813).
- Prose-only overlap (fences, HTML comments and all table rows stripped): **1.9%** (6 / 318); the shared
  shingles are the verbatim `fixed from v2:` history note.
- Longest shared runs outside signatures/anchors are (a) the one-line marker sequence and (b) the mandated
  history note; both are verbatim-required, not prose. `## Mental model` and `## Contracts & pitfalls` share no
  run of >=11 words with the old text: the old file's "never/must" bullets were re-expanded into 11 anchored
  statements. No sentence needed rewriting for near-copy.

### 4. Source-truth spot check (anchors opened and read)

`PluginMarker.java:11-13` (ModPlugin subinterface + public no-arg ctor), `PluginLoader.java:30-34` (duplicate id
ISE), `PluginLoader.java:43-45` (`none`/absent target -> no edge), `PluginLoader.java:61-84` (required -> fatal
failure; optionalRequired -> plugin dropped with a warning), `PluginDependency.java:5-24`,
`AnnotationPluginLookup.java:61-66` (mod loading must have started) and `:69,73,80-84` (scan failures logged
only), `PluginLookup.java:27-35` (concatenates, no dedupe), `PluginDispatcher.java:16-26` (levels sequential,
members concurrent) and `:69-114` (`dispatchSequential` at 109-114 is plain sequential),
`PluginDispatcher.java:41-42` (`create(plugins)` -> `ForkJoinPool.commonPool()`, i.e. the 3-arg
`loadAndDispatcher` path), `DispatchQueue.java:14-15` ("Reusable across multiple `execute()` calls") and
`:47-53`, `ProgressTracker.java:38-53,75-83` (`weight > 0` check; `percentage()` documented 0..100),
`DependencyGraph.java:50,73,106-108` (`build` throws `CyclePresentException`; `pluginById` null),
`PluginLoadingException.java:17-19` (causes also suppressed), `CloudLibPlugin.java:10`
(`ofMod("builtin")`), `CloudLibClientPlugin.java:11,14` (`client/builtin`, empty default), `CloudLibClient.java:
50-52,68-79`, `OverlayRegisterImpl.java:19-21` (duplicate id IAE), `OverlayEntry.java:35,59`,
`OverlayExclusion.java:16,21` ("GUI-scaled pixels"), `OverlayProvider.java:19-20` (null -> inactive),
`OverlayContext.java:12,14-17` (screen nullable, minecraft `requireNonNull`), `BasicEntityBlock.java:24-33`
(protected ctor, `DeferredHolder` BE) and `:37-41` (menu provider always null), `LifecycleStates.java:39-49`
(duplicate state id IAE), `LifecycleDriver.java:180-185,208-214` (unrequired / duplicate `require` throw) and
`:80-86,102-115` (context change/clear unloads and resets events), `InternalPlugin.java:8-11`,
`CloudLib.java:32`, `CloudLibClient.java:39`, `CloudLibServer.java:10`, `test/sync/TestBlock.java:13` (real path
`src/main/java/dev/vfyjxf/cloudlib/test/sync/TestBlock.java`), and the out-of-tree Nimbus
`../NimbusProjection/src/main/java/dev/vfyjxf/nimbus/internal/register/DispatchRegister.java:31-52` (capture
throws once `!open`; `apply` closes the window and replays). Lifecycle production callers: `grep` finds
`LifecycleDriver`/`LifecycleStates` only inside `api/lifecycle` itself, so "no production callers" holds.
**0 off-member landings, 0 fabricated types.**

### 5. Fixes applied (1)

1. **Routing-coverage mismatch with the new `_index.md`.** The index row reads "Plugins (@PluginMarker),
   register windows, lifecycle, @Mod entries, **block and item registration**" and `facts-09`'s trigger is
   "block/item registration", but the file's `> When-to-read:` said only "registering blocks". Changed to
   "or registering blocks **and items**" so the file's when-to-read covers the routing trigger in substance (the
   manifest confirms `dev.vfyjxf.cloudlib.api.item` maps to this file). +10 B; file 8145 -> **8155 B**.

### 6. Residual risks (reported, not edited)

1. `api.item` / `api.annotation` contain only `package-info.java`; the file inherits the manifest mapping but has
   no item types to document, so "and items" in the when-to-read is a routing label rather than content.
2. The `fixed(int,int,int,int)` row no longer says "static regions" in words (anchor + "GUI-scaled" survive).
3. `PluginMarker`'s "non-abstract" / "nested `static`" remains a sound inference from the annotation javadoc
   plus `AnnotationPluginLookup`'s reflective `getConstructor().newInstance()`, not an explicit contract in the
   annotation itself.
4. 37 B of headroom remain (8155/8192).

### Verdict

**rewrite-faithful.** 6/6 markers, all four See-also targets and all old anchor tokens survive (the four new
anchor groups are the corrected expansions of old bare shorthands, verified on-member); every fact-sheet bullet
is represented after the one routing-wording fix; Mental model and Contracts are wholly new prose (prose-only
overlap 1.9%, all of it the mandated history note); every source anchor spot-checked lands on the member the
cell names, including the out-of-tree Nimbus one. `python3 docs/kb/tools/kb_check.py` -> **PASS — 15 topic
files, 0 failures, 0 warnings**; `wc -c` -> **8155** <= 8192.
