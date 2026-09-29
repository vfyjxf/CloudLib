# 验证: 08-data-sync-events.md

验证对象：`docs/kb/08-data-sync-events.md` + `src/samples/java/dev/vfyjxf/cloudlib/samples/DataSyncSamples.java`。
方法：全部 `file:line` 逐个打开源码对读（行号 + 语义 + 引文）；表格每行签名（参数类型/顺序/泛型/可空性/返回型）与契约、8 条 never/must bullet、样例 6 个方法逐条对源码；样例与 KB 断言互校。

## 核对统计

- 出处：**24 个引用行 / 28 处 `file:line` / 23 个源文件**，全部亲手打开核对，无编造类、无不存在的方法、无行号漂移 >3。
- 表格：20 行 API 签名逐字对源码（含泛型 `T extends DiffObservable<D>`、`Collection<? extends ExposeChannelSpec>`、@Nullable 位置、record 组件 accessor）。
- 反引号类型抽查 5 个（归属按 `_manifest.yaml` 口径、真实存在）：
  `CheckStrategy`(api.data) / `DiffObservable`(api.data.snapshot) / `MutablePerformer`(api.performer) / `ExposeSubscriptionSeam`(api.data.expose) / `HandleSnapshot`(`Snapshot.HandleSnapshot`, `@ApiStatus.Internal`) —— 全部存在且包归属正确（api.data*、api.performer 均归 08）。
- 包清单 32 个类型全部真实存在；`api.network`/`api.util` 属 07/11 但为本文 API 的签名组成，保留。
- 样例 6 个标记方法全部存在，语义与 KB 描述一致：`handleWriteModes`（apply+set 两次 fire、`dirty()`=true、load 静默）、`readonlySnapshotAfterInPlaceMutation`（同实例就地改 → hash 变 → `illegal`，对 `Readonly.currentState`）、`computedChannelValue`、`eventListenerRegistration`、`compositePerformerMerge`、`serializeThroughHandle`（`Serialize.create(name, Handle, codec)` 内部走 `handle::load`）。
- 心智模型 4 句（≤5）✓；packages 块无废行；契约以 never 优先 ✓。
- 复核命令：
  - `./gradlew compileSamplesJava --rerun-tasks` → **BUILD SUCCESSFUL**（11 tasks executed，样例真编译）
  - `python3 docs/kb/tools/kb_check.py` → 本文件 **0 FAIL 0 WARN**；全局当前 1 FAIL（见 R8）
  - `wc -c` → 8187 → **8174 字节**（≤8192）

## 修复清单（3 处修正 + 1 处字节整理）

1. **断言不精确 → 改断言**（`DataContainer` 行，:37）。原文 "`require` throws ISE if absent"：`require` → `get` → `key.defaultValue(owner)` 会回落默认值，故**有默认值的 key 不会抛**。源码 `DataContainer.java:117-123` + javadoc "if the key is not present and has no default"、`DataKey.java:46-48,102-104`。改为 "if absent **and no default**"（引用行号 86,105,117 不变，三处语义均对）。
2. **引用行语义不符 → 改行号**（`PerformerContainer` 行，:51）。断言只讲 `add` 冲突抛异常，但 `:36` 是 `get(Scenario<T>)` 内部的 IAE lambda，与断言无关；`add` 的抛出点是 `PerformerContainer.java:20`。`:13,36` → **`:13,20`**。
3. **引用位置错挂 → 移位**（`ExposeChannel` 行，:44）。原 "identity=id+codec, no source; registered to enter an offer (`ExposeChannel.java:21,29`)"：`ExposeChannel.java` 只证明 record 是 id+codec、无 source，**不含**"注册才能进 offer"（该事实在 `ExposeChannelRegistry` javadoc + `RuntimeExposeSession.channelOf` → 查不到 `return false` 静默跳过）。把引用移到其支撑的分句后，字节不变。
4. **字节预算整理**（:84 溯源注释）。删去 `(v2:65=and())`/`(v2:27=1-arg)` 两个已失效的旧值，保留已修正位置 `loaded()=ExposeGates.java:48; 2-arg DiffHandle.of=:21`（−28 字节），为第 1 项腾出空间并留余量。

**确认无误的要点（抽样）**：`:24-44` 覆盖 `Handle.of`×2 与 set/apply/load；`CheckStrategy.java:24-73,78,101`（neverEqual/identity/array/hashcode/equals/primitive/observable/preset）；`Snapshot.java:44,48,59,105`（readonlyOf 就地改→illegal；immutableRefOf 换引用才 illegal）；`Event.java:45` = `register(listener, EventPriority.normal)`、`EventPriority.java:10` normal=10；`Events.java:171` + `ListenerEntry.compareTo`（反转参数，降序）→ highest-first；`Events.java:203` `l.listener == listener` → 按 `==` 匹配；`Events.java:177` registerManaged(int) 生成 wrapper；`ResolvedExposeScope.java:48/67/107` 分别对 Served 订阅/revision/IAE；`ExposeKinds.java:48,57,62` = block/entity `loaded+within(64)`、menu `always`；`MergeablePerformer.java:80` merger 返回 null 抛；`SerializerManagement.java:21,34` 重名抛 + 无值跳过。样例类无需改动（未编辑）。

## 遗留风险

- **R1（跨文件，未改）** 07/08 语义重复：`ExposeCatalog`/`ExposeKinds`/`ExposeGates`/`ExposeDeliveries`/`once()` 的语义句在 07 也各有一句。07 自身已在 `07-network-payloads.md:11` 声明 "subscription types → [08]"，故 08 为主、07 为次；**修 07 超出本文件授权**。
- **R2（已验真、欠引用）** `CommonContext` 行后半 "latter only cancelled" 经 `CancelableContext.java:27-29` 验证成立，但该行只引用 `CommonContext.java:31`。补引用需 +28 字节，当前 8174/8192 无空间，故保留为"事实已验、引用欠一句"。
- **R3（已验真、欠引用）** never bullet（:78）中 "must be pure" 由 `ValueSupplier.java:13`（`@Contract(pure = true)` "Must be pure"）与 `ReadOnlyHandle.java:20` 支撑，bullet 只引用 `Snapshot.java:184`（该行支撑前半句）。
- **R4（省略非错）** `MergeablePerformer.performer()` 在"完全无 performer"时另抛 ISE（`:32`）；`CompositeScenario` 空集时 `merger.apply(空)` 可能返回空合并体而非抛，KB 只写 merger 返回 null（`:80`）。
- **R5（省略非错）** 修复 2 之后 `PerformerContainer.get(Scenario<T>)` 缺值时抛 IAE（`:33-37`）在文中已无引用，KB 契约列只声明 add 冲突一处，属有意收敛。
- **R6** 样例为 compile-only（类 javadoc 明示），fire 次数/dirty/illegal 均静态可推导，仓库无运行器，未做运行期断言。
- **R7** 08 的 imports 列出 `api.util.Namespace`、`api.network.UnaryFlowHandler`，而 manifest 把这两个包归 11/07；kb_check 只要求包有归属（满足），且二者是本文 API 签名本身的组成（`ExposeChannel.of(Namespace, …)`），保留不改。
- **R8（他文件）** 全局 kb_check 现报 1 FAIL：`01-widget-tree.md` 8194 字节超限（本人两次运行之间由并发 agent 改动产生），与 08 无关；08 自身 0 FAIL 0 WARN。

## 必修缺口抽查（跨文件，逐条验真，未改动他文件）

| 声称已修 | 结论 | 证据 |
|---|---|---|
| StyleVar FQN = api.ui.style.StyleVar | ✅ 真 | `src/main/java/dev/vfyjxf/cloudlib/api/ui/style/StyleVar.java`；`04:16`；manifest `api.ui.style → 04` |
| Order/Constraint 嵌套于 PluginDependency | ✅ 真 | `api/plugin/PluginDependency.java:5,7,11`（record 组件 + 两个嵌套 enum） |
| Widget 是 class 非 interface | ✅ 真 | `api/ui/base/Widget.java:75` `public class Widget implements …`；`04:13` 与 manifest(`api.ui.base→01/02`) 一致 |
| 插件 public 无参构造器覆盖 private 约定 | ✅ 真 | `PluginMarker` javadoc "have a public no-arg constructor"；同包工具类走 `private Xxx() {}`（如 `PluginLoader.java:182`）。注：`09:32` 引用的 `PluginMarker.java:11-13` 只覆盖注解声明，构造要求在同一 javadoc `:9-10`（09 侧小瑕疵） |
| Rect2i 属 net.minecraft.client.renderer | ✅ 真 | `ui/overlay/OverlayManager.java:10` 等 import 均为 `net.minecraft.client.renderer.Rect2i`；`09:48`、`11:24` |
| 仓内 lang 键无 `%s` | ✅ 真 | `src/main/lang/en_us/{blocks,keys,ui}.yaml`，`grep -rn '%s'` 无命中；`05:41` |

## 结论

**可信**。24 个引用行 / 28 处 file:line 全部亲验；3 处引用/断言缺陷已按源码最小修正（含 1 处实为"有默认值不抛"的方向性精确化），样例 6 方法语义与 KB 一致且无需改动；`--rerun-tasks` 编译绿、本文件 0 FAIL 0 WARN、8174 字节。未闭合项均为"已验真但欠引用"（R2/R3，受 8192 字节上限约束）或有意收敛的省略（R4/R5），唯一真正待他人处理的是 07 侧重复句（R1）与 01 的并发超限（R8）。


---

## Addendum 2026-09-29 — V07-08 independent re-verification (English, second pass)

Scope (this round): `docs/kb/08-data-sync-events.md` + `src/samples/java/dev/vfyjxf/cloudlib/samples/DataSyncSamples.java`.
Method: the new **api.event row** (line 41) re-opened claim-by-claim against `src/main/java`; **all 34 distinct
`File.java:line` anchor groups of the file (35 tokens) re-resolved line-by-line** and read for semantics;
`DataSyncSamples#eventChannelAndContexts` read for meaning (not only compilation); the facts the writer swapped out
of 07/08 located at their claimed surviving homes. Writer summary and older report not trusted. File left
**byte-identical** — no edit was needed (8190 B, 2 B headroom).

### New claims verified — line 41 (event channel / contexts)

| Claim | Landing (current source) | Verdict |
|---|---|---|
| `EventChannel.create(EventHandler<T>)` | `EventChannel.java:18` `static <T> EventChannel<T> create(EventHandler<T> handler)` | exact |
| `get(def): Event` is lazy-once | `EventChannelImpl.get` :32; `listeners.getIfAbsentPut(definition, definition::create)` :36 — one `Event` per definition, built on first ask (`EventChannelImpl.java:32,36`) | exact |
| `unregister(def)` clears **all** listeners | `EventChannel.java:72` `unregister(def)` → body :73 `get(definition).clearListeners()` (distinct from the 2-arg `EventHandler.unregister(def, listener)` at :67) | exact |
| `ofCommon`/`ofBubble` empty-context fast path | `EventHandler.java:22` `events().get(definition).isEmpty() ? EventContexts.emptyCommon : events().common()`; `ofBubble` :46 uses `emptyBubble` | true (anchor cites only :22; see residual 1) |
| `SimpleEvent` matches `equals`, no priority | `Events.java:264` `if (isRegistered(listener))` → :279 `listeners.contains(listener)` on a `FastList` (equals), no priority field; `SimpleEventImpl` :246 (`Events.java:264,279`) | exact |
| `EventContexts.createIntent` → `IntentContext` (source only) | `EventContexts.java:39` returns `new IntentContext(source)`; `IntentContext` :6-16 exposes only `source()` (`IntentContext.java:14`) | exact |
| `InterruptibleContext` is never `cancelled` | `InterruptibleContext.java:19` `cancelled()` hard-returns `false`; only `interrupted` is stateful | exact |
| empty `LifetimeControl` | `LifetimeControl.java:7` `public interface LifetimeControl {}` (no members) | exact |
| "`events()` of a `Widget`/`BasicMenu` is one" | `Widget` `implements … EventHandler<WidgetEvent>` :75, one `eventChannel = EventChannel.create(this)` :247, `events()` :285; `BasicMenu` one channel :95, `events()` :357 | true |

All 34 anchor groups resolve on-range and on-member (full re-read this round, incl. `Handle.java:24-44`,
`CheckStrategy.java:24-73,78,101`, `DiffHandle.java:21,38`, `DataContainer.java:86,105,117`,
`Snapshot.java:44,48,59,105,184`, `Events.java:67,171,177,203,264,279`, `Event.java:45,55`,
`EventDefinition.java:31,39,46,54`, `EventChannel.java:72`, `EventChannelImpl.java:32,36`, `EventHandler.java:22`,
`EventContexts.java:39`, `IntentContext.java:14`, `InterruptibleContext.java:19`, `LifetimeControl.java:7`,
`CommonContext.java:31`, `ExposeChannel.java:21,29`, `ResolvedExposeScope.java:48,67,107`,
`ExposeSource.java:20,30`, `ExposeGates.java:34,48,56`, `ExposeDeliveries.java:24,43,61`,
`ExposeCatalog.java:45,72`, `ExposeSession.java:80,114`, `ExposeServer.java:36`, `ExposeKinds.java:48,57,62`,
`PerformerContainer.java:13,20`, `MergeablePerformer.java:80`, `Serialize.java:27,32`,
`SerializerManagement.java:21,34`). 0 drift, 0 off-member landings.

Notable re-confirmations: `Events.java:171` `listeners.sort(ListenerEntry::compareTo)` with the reversed
`Comparator` = highest priority first; `ResolvedExposeScope` :48 `seam.subscribe` is reached only from the
`ExposeSource.Served` branch (Computed binds locally at :37-40), :107 is the foreign-channel IAE; `ExposeKinds`
:48/:57 = block/entity `loaded+within(64)`, :62 = menu `always`.

### Sample — `DataSyncSamples#eventChannelAndContexts` (lines 158-179)

Semantically sound end to end: the anonymous `EventHandler` owns the single channel it returns from `events()`;
`handler.ofCommon(onProgress)` is evaluated **before** any listener is registered, so it takes the empty-context
fast path and `CommonContext.interrupted()` is `false` — which is what the returned flag name asserts; then
`register` + `listeners(onProgress).onProgress(5)` drive the merged invoker (listener adds 5);
`SimpleEvent.create/register/invoke/unregister` exercises the no-priority/equals path (adds 1); the final
`EventContexts.createIntent(handler.events()).source() != null` is `true` because the channel is passed, matching
`ChannelRun(int, boolean, boolean)` at :151. The two-arg `handler.unregister(onProgress, listener)` is the correct
counterpart to `register` (the one-arg channel form is a different operation).

### Swap audit (same six facts as the 07 addendum)

Facts removed from **08** — `Expose.create` row, literal-short-id pitfall, offer-in-`ExposeChannel.of` pitfall,
`ExposeDeliveries.once` pitfall — all four were located in `07-network-payloads.md` at lines 33 / 59 / 40+43 / 61
respectively, each still carrying its anchor (`Expose.java:54-76`; `ExposeTable.java:34-36`+`ExposeFrame.java:43,76`;
`ExposeOffer.java:26-42`+`ExposeChannel.java:21,29`; `ExposeDeliveries.java:36-46`). Facts removed from **07** —
handler-to-create pitfall → survives as 07:31 ("codec first, then id; no handler") and 08:41
(`EventChannel.create(EventHandler<T>)`); "empty-package note" → **not locatable in either file**, flagged (residual 2).

### Residual risks

1. The row's anchors are representative, not per-clause: `ofBubble` (`EventHandler.java:46`) and the
   `SimpleEvent.create()` factory (`SimpleEvent.java:16`) are named in the cell but uncited; both are true.
2. **Possible homeless fact** inherited from the 07 swap: the deleted "empty-package note". No empty-package /
   empty-registry sentence exists in 07 or 08 now; the closest candidate semantics (`ExposeCatalog` answers an
   undeclared channel as *unknown*, not *refused*) survives only via `ExposeOffer.unknown` at 07:40.
3. Cross-file duplication left standing: 08:45 lists `ExposeGates`/`ExposeDeliveries` factories that 07:39 also
   lists; tolerated by the 8-gram gate (<15%), and 08 is the declared owner of the semantics.
4. 2 B headroom (8190/8192): the file cannot take any wording fix without an equal cut, which is why no edit was
   made this round.

### Verdict

**Trustworthy — no edit required.** All 34 anchor groups re-resolved on-range and on-member; every claim of the new
api.event row verified against implementation (lazy-once `get`, `unregister(def)` clearing all listeners,
empty-context fast path, `SimpleEvent` equals/no-priority, `IntentContext` source-only, `InterruptibleContext.cancelled()==false`,
empty `LifetimeControl`); the new sample is semantically sound; all four 08→07 swapped facts have verified surviving
copies with anchors; the one 07→08 swap that cannot be matched ("empty-package note") is flagged as a possible
coverage gap. `python3 docs/kb/tools/kb_check.py` → **PASS — 13 topic files, 0 failures, 0 warnings**;
`./gradlew compileSamplesJava` → BUILD SUCCESSFUL.


---

## Addendum 2026-09-29 — V3 independent audit (English, rewrite-parity pass)

Scope: `docs/kb/08-data-sync-events.md` (live rewrite) vs `/tmp/kb-rewrite/original/08-data-sync-events.md`
(pre-rewrite ancestor) vs `/tmp/kb-rewrite/facts-08.md` (writer's fact contract); ground truth `src/main/java/**`.
Method: scripted parity (markers, link targets, `File.java:line` anchors, 8-word-shingle overlap) followed by
per-claim source reads. The writer's summary and the earlier report were not trusted.

### 1. Mechanical parity old -> new

- **Sample markers**: 7/7 present, byte-identical, exactly once each (`DataSyncSamples#handleWriteModes`,
  `readonlySnapshotAfterInPlaceMutation`, `computedChannelValue`, `eventListenerRegistration`,
  `compositePerformerMerge`, `serializeThroughHandle`, `eventChannelAndContexts`). The new file moved them inside
  the inline skeleton as trailing comments; that is a placement change, not a text change.
- **Link targets**: old targets `01-widget-tree.md`, `07-network-payloads.md`, `09-plugins-registers.md` all
  survive.
- **Anchors**: all 34 anchor groups of the old file are present in the new file — 0 missing. The new file adds
  two anchors (`SimpleEvent.java:16`, `ValueSupplier.java:13`); both were opened and confirmed
  (`static <T> SimpleEvent<T> create()`; `* Must be pure`).

### 2. Fact-contract coverage

All `## facts`, `## example` and `## extra` bullets of `facts-08` are represented, with one hole (fixed below).

- `Handle.set/apply/load` semantics, empty-cell null, `CheckStrategy` factories and presets, `DiffHandle`,
  `DataContainer` fallback rules, `Snapshot` states, `Events.define` + merger, `Event` priorities and managed
  registration, `EventChannel`/`EventHandler`/`SimpleEvent`/`LifetimeControl`, the contexts, the expose channel /
  scope / source / gate / delivery / catalog / session / server / kinds stack, performers, and serializers are
  all present with anchors.
- Every `never`/`must` from `## extra` survives, and the `Serialize` `never set/apply` rule survives as
  "Serialize is built over handle::load, never set/apply".

### 2b. Mandated re-verification — `Serialize.create` arity (`src/main/java/dev/vfyjxf/cloudlib/api/data/serialize/Serialize.java`)

`facts-08` flags an atomic-knowledge conflict between a 3-arg `Serialize.create(String, Handle<T>, Codec<T>)` and
a 4-arg `Serialize.create(name, getter, setter, codec)`. **Source says there is no conflict — both overloads
exist.** `Serialize.java:27` is
`static <T> Serialize<T> create(String name, Handle<T> handle, Codec<T> codec)`, which delegates to
`Serialize.java:32` `static <T> Serialize<T> create(String name, Supplier<@Nullable T> getter, Consumer<T>
setter, Codec<T> codec)`. The rewrite records **both** forms truthfully: the quick-reference row lists
`Serialize.create(String, Handle<T>, Codec<T>)` and `create(String, Supplier<@Nullable T>, Consumer<T>,
Codec<T>)` against `Serialize.java:27,32`, and the pitfalls keep "never set/apply". Resolution: the flagged
conflict is a false alarm; the rewrite's treatment is correct and complete.

### 3. Style recomposition

- Full-file 8-word-shingle overlap old vs new: **8.3%** (shared 67 / min 804; 9.1% before this round's edit).
- Prose-only overlap (fences, HTML comments and all table rows stripped): **0.0%** (0 shared shingles).
- No shared run of >=11 words falls in `## Mental model` or `## Contracts & pitfalls`; the longest shared runs
  are 13-16 words that begin inside a table signature and continue into its anchor tokens. Both mandated
  sections are genuinely new prose — the old file's four one-line bold pitfall bullets were re-expanded into 19
  anchored statements. No sentence needed rewriting for near-copy.

### 4. Source-truth spot check (anchors opened and read)

`Handle.java:24-44,41` (set/apply/load javadoc: store+dirty+fire / store+fire / silent),
`CheckStrategy.java:24-73,78,101`, `DiffHandle.java:21,38`, `Snapshot.java:44,48,59,105,184`,
`DataContainer.java:86,105,117` (nullable default / Optional / ISE), `Events.java:67` (merger mandatory),
`Event.java:45,55` + `Events.java:171` (sort) + `177,203` (managed wrapper), `EventDefinition.java:31,39,46,54`
(all default methods delegate to `defaultEvent()`), `EventChannel.java:72` (`unregister(def)` ->
`clearListeners()`), `EventChannelImpl.java:32,36` (`getIfAbsentPut(definition, definition::create)` = one Event
per definition), `EventHandler.java:22` (empty-context fast path), `SimpleEvent.java:16` + `Events.java:264,279`
(equals, no priority), `EventContexts.java:39`, `IntentContext.java:14`, `CommonContext.java:31`,
`InterruptibleContext.java:19`, `LifetimeControl.java:7`, `ExposeChannel.java:21,29`,
`ResolvedExposeScope.java:48,67,107` (foreign channel IAE), `ExposeSource.java:20,30`,
`ExposeGates.java:34,48,56`, `ExposeDeliveries.java:24,43,61`, `ExposeCatalog.java:45,72` (duplicate bind IAE,
unknown id null), `ExposeSession.java:80,114` (request replaces the ask; released sessions not reused),
`ExposeServer.java:36` (grant javadoc: "channels ... that its gate lets through"), `ExposeKinds.java:48,57,62`
(loaded+within(64) / always), `PerformerContainer.java:13,20`, `MergeablePerformer.java:80` (null merger throws;
performers sorted by `PerformerEntry::compareTo`), `Serialize.java:27,32`, `SerializerManagement.java:21,34`,
`ValueSupplier.java:13`. **0 off-member landings, 0 fabricated types.**

### 5. Fixes applied (1)

1. **Restored a dropped fact — "EventDefinition delegates to `defaultEvent()`"** (`facts-08` `## facts`). Added to
   the `EventDefinition` row's contract cell: `` `EventDefinition.java:31,39,46,54` (all delegate to
   `defaultEvent()`) ``. Verified: every default method in `EventDefinition.java` (`invoker` :31, `register` :39,
   `unregister` :46, `isRegistered` :54) forwards to `defaultEvent()`. +35 B; file 8143 -> **8178 B**.

### 6. Residual risks (reported, not edited)

1. `EventDefinition.unregisterAll()` (`:62-65`, clears all listeners) is not named in the new file; the old file
   did not name it either, so this is not a rewrite regression.
2. The new pitfall "gate clears before delivery" is a compressed rendering of the fact-sheet phrase "sends pass
   `ExposeGate` then `ExposeDelivery`"; the ordering is implied, not spelled out.
3. 14 B of headroom remain (8178/8192); further fact additions need an equal deletion.

### Verdict

**rewrite-faithful.** 7/7 markers, all link targets and all 34 old anchor groups survive; the two added anchors
are real; every fact-sheet bullet is represented after one restored clause; the mandated `Serialize.create` arity
re-check shows both overloads are real and the rewrite records both; Mental model and Contracts are wholly new
prose (prose-only overlap 0.0%). `python3 docs/kb/tools/kb_check.py` -> **PASS — 15 topic files, 0 failures, 0
warnings**; `wc -c` -> **8178** <= 8192.
