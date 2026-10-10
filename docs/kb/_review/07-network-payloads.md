# 验证: 07-network-payloads.md

验证对象：`docs/kb/07-network-payloads.md`（8173 字节）+ `src/samples/java/dev/vfyjxf/cloudlib/samples/NetworkPayloadSamples.java`
方法：逐条打开 `src/main/java/**` 源码核对断言与行号；样例逐方法读语义并**强制重编译**（删 `build/classes/java/samples` + `touch` 样例 + `--no-build-cache`，确认 `compileSamplesJava` 真执行）；跑 kb_check。未采信任何转述，也未采信上一版报告。

## 核对统计

- **出处 27 组**（29 个行号区间/单点，分布在 19 行）：行号漂移 **0**、语义不符 **1**、措辞不精确 **2**、确认 **26**。逐条打开源码的清单：
  `UnaryFlowHandler.java:8-20`、`FlowDecoder.java:9-11`、`ClientboundPayload.java:7-9`、`ClientPayloadInfo.java:15-21/15-25/15-29`、`CloudlibPayloads.java:31-50`、`Expose.java:54-76`、`LayerExpose.java:41-56`、`StandardReversed.java:46-53`、`ExposeTable.java:34-36/34-59/149-152/159-175`、`ExposeFrame.java:35-44/43,76`、`ExposeManagement.java:78-86/78-117`、`ExposeKind.java:40-64`、`ExposeKindRegistry.java:28-35/28-44`、`CloudLib.java:87`、`ExposeChannelBinding.java:20-25`、`ExposeGates.java:19-84`、`ExposeDeliveries.java:24-70/36-46`、`ValueSupplier.java:12-20`、`ServerPayloadInfo.java:23-29`。
  所有区间的起止行与语义逐一核过，无行号漂移、无张冠李戴。
- **API 断言全查**：11 行速查表的签名与契约逐字对源码，全部成立（详见下方“确认要点”）。
- **反引号类型抽查 5 组**（归属 + 存在性）：`ExposeKind`/`ExposeKindRegistry`/`ExposeKinds`→`api/network/expose/subscription`（manifest 归 07+08）；`ExposeFrame`/`ExposeTable`/`ExposeManagement`→`api/network/expose`；`ValueSupplier`→`api/network/expose`（非 `api.data`）；`ClientPayloadInfo`/`ServerPayloadInfo`→`api/network/payload`；`Namespace`→`api/util`（manifest 归 11，此处仅作 FQN 地图使用，与 08 同类跨文件引用一致）。所属包全部正确。
- **必修缺口抽查（item 3）**：StyleVar→`api/ui/style`、PluginDependency 为 record 且 `Order`/`Constraint` 嵌套于其内、`Widget` 是 class、`Rect2i`→`net.minecraft.client.renderer`、仓内 lang 资源无 `%s`、插件 public 无参构造器覆盖 private 约定（`PluginMarker.java:12`/`AnnotationPluginLookup.java:81`）——均与源码相符；**07 全文未提及以上任一名字，不存在与之冲突的表述**。
- **样例 5 个标记**逐个读语义（非仅查存在）：`codecAdapters`、`payloadInfoShape`、`exposeFrameRoundTrip`、`catalogAndBindings`、`customKindDeclared` 均真实存在，且与各自 javadoc 描述、与 KB 顺序一致；**无需改动**（这一版已把 encode/decode 成对相邻，读写游标不再错位）。
- 命令：`./gradlew compileSamplesJava --no-build-cache`（touch 样例强制真编译）→ BUILD SUCCESSFUL；`wc -c docs/kb/07-network-payloads.md` → **8173**（≤8192）；`python3 docs/kb/tools/kb_check.py` → `PASS — 11 topic files, 0 failures, 0 warnings`（本文件 0 FAIL 0 WARN）。

### 确认要点（亲自复核，非转述）

- 心智模型「expose 帧由 payload 承载」成立：`ExposeServerRuntime.java:435,444` 用 `ExposeFrame` 写出 `byte[] frame`，`ExposeValuesPayload.Entry` 就是 `(kindId, locator, generation, frame)`。
- 下行帧有前导 boolean（`ExposeFrame.java:36,50`、`read:73`），上行帧无（`writeReversed:92-102`、`readReversed:110-122`）——「upstream = same minus the boolean」成立。
- `CloudlibPayloads.register` 注册 **11** 个包：6 `playToClient` + 5 `playToServer`（`CloudlibPayloads.java:35-48`），与 KB 一致。
- `ExposeKinds`：block/entity 为 `loaded + within(64)`，menu 为 `always`（`ExposeKinds.java:48,57,62`）；`ExposeKinds.init()` 在 `CloudLib.java:87` 启动调用。
- 「bootstrap full 传 `clearDirty=false`」有真实调用点：`BlockEntitySync.java:213`（`writeAllToClient(buf, false)`）与 `ExposeServerRuntime.java:444`（`writeFull(buffer, false)`）。
- `ExposeTable.nextId()` = `(short) currentId.getAndIncrement()`，计数不回收（`ExposeTable.java:34-36`、`clear()` javadoc）。
- `ExposeDeliveries.once()` 的 `WeakHashMap<ServerPlayer>` 是「每实例、每 viewer」记录，javadoc 明说「only ever call one from the server thread」「make a new delivery for a new channel」（`ExposeDeliveries.java:36-46`）。
- 去重与预算：kb_check 查重（8-gram ≤15%）通过，说明 07 与 08 的订阅语义未再重复展开。

## 修复清单（3 处，最小 diff，净 +3 字节）

1. **语义与源码相反（必修）** — 第 61 行 never「channel/kind/payload products must each reach `ExposeChannelRegistry.register`/…」：`ExposeChannelRegistry` 的 javadoc 明确写「**A channel that is only ever asked for through a binding needs no entry: the binding carries the channel itself. This registry is for the frames that arrive without one.**」（`ExposeChannelRegistry.java:16-18`），即「凡 channel 都必须注册、否则静默丢帧」是过强且与源码相反的断言。改为：`kinds/payloads must reach `ExposeKindRegistry.register`/`registerPlay`, a channel no binding carries `ExposeChannelRegistry.register``——把注册义务限定在源码承认的那一类 channel 上，kind/payload 的义务不变。
2. **事实不精确** — 第 60 行「ids wrap **past** `Short.MIN_VALUE`」：`nextId()` 是 int 计数器强转 short，回绕发生在计数 32768（首值恰为 `Short.MIN_VALUE`，也正是帧终止符，故与 `ExposeFrame.java:43` 相冲突）。`past` 会被读成「越过 Short.MIN_VALUE 才回绕」，与源码不符。改为「wrap **onto** `Short.MIN_VALUE`」（-1 字节，零成本纠偏）。
3. **去掉无据措辞** — 第 31 行「`FlowDecoder.encoder(FlowDecoder<T>)` is an identity **legacy** alias」：源码（`FlowDecoder.java:9-11`）只是恒等转发，无 `@Deprecated`、无任何 legacy 标记（`FlowEncoder.encoder`、`FlowHandler.handler` 同形）。删「legacy」（-7 字节），只保留可核验的 identity。

## 遗留风险

1. **文件已顶到预算上限**：8173/8192，仅 19 字节余量。任何后续事实补充都必须先等量删减，否则 kb_check 直接 FAIL。
2. 「ids wrap onto `Short.MIN_VALUE`」仍未点明它与帧终止符**相撞**才是危害（终止符事实只由同行 `ExposeFrame.java:43` 的引用隐含）。余量允许时建议补「(the frame terminator)」。
3. `ExposeChannelRegistry` 按 manifest 归 08，但被 07 的 never 列表点名；07（帧层角度）与 08（声明层角度）各有一条同义注册约束未合并——只能改 07 一侧，未合并。
4. `ExposeFrame.java:43,76` 中的 43 是终止符**写出**语句，用它论证「id 与终止符相撞」属推断（终止符语义写在类 javadoc `ExposeFrame.java:10-13`），引用的直接性略弱。
5. 第 65 行 `must return a stable instance from ValueSupplier/extractors`：源码 javadoc 说的是 `ValueSupplier`「Must be pure」（`ValueSupplier.java:12-16`），identity 比较的后果写在 `ExposeTable`（`149-152`）——两者合并为一条 must，语义方向正确但来源是两个文件；「extractors」是笼统措辞，未改（受字节预算所限）。
6. 本次**未跑测试套件**（改动只有 docs 且未动源码），只强制跑了 `compileSamplesJava`；上一轮的 `*network.expose*` 测试结论未在本轮复现。

## 结论

**可信（已修正 1 处与源码相反的断言）。** 27 组出处/29 个行号区间零漂移，11 行速查表签名与契约全部对得上源码，5 个样例标记真实且语义与描述一致，必修缺口在 07 中不存在冲突；3 处修复后 `compileSamplesJava` 强制重编译绿、`kb_check` 0 FAIL 0 WARN、8173 字节 < 8192。唯一系统性问题仍是文件已贴到 8KB 上限，后续加事实前必须先腾字节。


---

## Addendum 2026-09-29 — V07-08 independent re-verification (English, second pass)

Scope (this round): `docs/kb/07-network-payloads.md` + `src/samples/java/dev/vfyjxf/cloudlib/samples/NetworkPayloadSamples.java`.
Method: the new **Subscription face** row (line 40) re-opened member-by-member against `src/main/java`; **all 28
distinct `File.java:line` anchor groups of the file (32 tokens) re-resolved line-by-line** with a script that prints
the landing line, then read by eye for semantics; `NetworkPayloadSamples#hostAndViewers` read for meaning (not only
compilation); the six facts the writer swapped out of 07/08 located at their claimed new homes and anchor-checked.
The writer's own summary and the older (Chinese) report were not trusted.

### New claims verified — line 40 (`ExposeHost` … `ExposeState`)

| Claim | Landing (current source) | Verdict |
|---|---|---|
| `ExposeHost.subject()/catalog()/alive()` | `subject()` :12, `catalog()` :17, `alive()` :22 (`ExposeHost.java:12-22`) | exact |
| `ExposeHostSupplier.host()` | `ExposeHost.host()` :16 (`ExposeHostSupplier.java:16`) | exact |
| `ExposeView.viewer()/level()/anchor()` | :19 / :24 / :29 (`ExposeView.java:19-29`) | exact |
| `ExposeViewers.sameDimension/trackingChunk/within` | :27 / :42 / :58 (`ExposeViewers.java:27-58`) | exact |
| `ExposeOffer.granted/refused/unknown` | :26 / :34 / :42 (`ExposeOffer.java:26-42`) | exact |
| `ExposeState` idle/requested/served/refused/revoked | :8/:11/:13/:15/:17 (`ExposeState.java:8-17`) | exact |
| "a kind's resolver returns the host" | `ExposeKind.Resolver.resolve(ServerPlayer,S): @Nullable ExposeHost` (`ExposeKind.java:54-64`) | true |
| "gates/deliveries read the view" | `ExposeGate.allows(ExposeView,ServerPlayer)` :20; `ExposeDelivery.due(ExposeView,boolean)` :18 | true |
| "an offer's `index` is the channel's short id in the viewer's table" | `ExposeOffer` javadoc :9-11 says exactly this (position among granted channels = the `short` id in that viewer's table) | exact |

All 28 anchor groups in the file resolve on-range and land on the member the cell names (spot list re-read this
round: `UnaryFlowHandler.java:8-20`, `FlowDecoder.java:9-11`, `ClientboundPayload.java:7-9`,
`ClientPayloadInfo.java:15-29`, `CloudlibPayloads.java:31-50`, `Expose.java:54-76`, `LayerExpose.java:41-56`,
`StandardReversed.java:46-53`, `ExposeTable.java:34-36,149-152,159-175`, `ExposeFrame.java:35-44,43,76`,
`ExposeManagement.java:78-117`, `ExposeKind.java:40-64`, `ExposeKindRegistry.java:28-35,28-44`, `CloudLib.java:87`,
`ExposeChannelBinding.java:20-25`, `ExposeGates.java:19-84`, `ExposeDeliveries.java:24-70,36-46`,
`ValueSupplier.java:12-20`, `ServerPayloadInfo.java:23-29`). 0 drift, 0 off-member landings.

### Fix applied

1. **line 60 — over-strong registration duty (regression of the previous round's fix #1).**
   - before: *"…kinds/payloads must reach `ExposeKindRegistry.register`/`registerPlay`, a channel `ExposeChannelRegistry.register`, else frames drop silently."*
   - after: *"…, a channel **no binding carries** `ExposeChannelRegistry.register`, else frames drop silently."*
   - proof: `ExposeChannelRegistry` javadoc :17-18 — *"A channel that is only ever asked for through a binding needs no entry: the binding carries the channel itself. This registry is for the frames that arrive without one."* The blanket form tells a reader to register a binding-carried channel and implies silence if they do not; the qualifier restricts the duty to the frames that arrive without a binding, which is what the source says. +19 B; file 8158 → **8177 B** (15 B headroom).

### Swap audit — every removed fact must still live in the other file

| Removed from | Fact | Claimed home | Surviving copy (verified this round) |
|---|---|---|---|
| 08 | `Expose.create` row | 07 | 07:33 — `Expose.create(String,short,Handle<T>,UnaryFlowHandler<T>)`/`LayerExpose.create(…)`, anchor `Expose.java:54-76`, `LayerExpose.java:41-56` — present |
| 08 | literal-short-id pitfall | 07 | 07:59 — "never hand-write an expose id … ids wrap onto `Short.MIN_VALUE`", anchor `ExposeTable.java:34-36`, `ExposeFrame.java:43,76` — present |
| 08 | offer-in-`ExposeChannel.of` pitfall | 07 | 07:40 — "an offer's `index` is the channel's short id in the viewer's table", anchor `ExposeOffer.java:26-42`; the "register to enter an offer" half still stands at 08:43 with `ExposeChannel.java:21,29` — present |
| 08 | `ExposeDeliveries.once` pitfall | 07 | 07:61 — "never reuse `ExposeDeliveries.once()` or call it off the server thread … the second channel never sends", anchor `ExposeDeliveries.java:36-46` — present |
| 07 | handler-to-create pitfall | 08 | 07:31 "**codec first, then id; no handler**" (`ClientPayloadInfo.java:15-29`) and 08:41 `EventChannel.create(EventHandler<T>)` (`EventChannelImpl.java:32,36`) — both present with anchors |
| 07 | "empty-package note" | 08 | **NOT LOCATED.** No note about an empty package/registry exists in either file now, and without the pre-edit revision I cannot match the removed sentence. Flagged as the one possible homeless fact (see residual 3). |

### Sample — `NetworkPayloadSamples#hostAndViewers` (lines 181-204)

Semantically sound: the lambda builds a fresh anonymous `ExposeHost` whose `subject()` returns
`ExposeSubject.of(ExposeKinds.block(), pos)` (kind fixes the locator type), whose `catalog()` returns a real
`ExposeCatalog.builder().build()`, and whose `alive()` is `true`; the three `ExposeViewers` factories are exercised
with a real `ServerLevel`, a `ChunkPos` and `Vec3.atCenterOf(pos)`; it returns `supplier.host()`. That is the exact
shape the subscription layer consumes (`ExposeHostSupplier` is `@FunctionalInterface`, :10-16). No misuse of an
overload for a different meaning.

### Residual risks

1. **15 B headroom** (8177/8192). Any further fact needs an equal deletion.
2. The row cites the whole file range for multi-method claims (`ExposeHost.java:12-22`, …); fine for a mono-table
   but not line-precise per method.
3. **Possible homeless fact:** the deleted 07 "empty-package note". The nearest surviving semantics I could
   identify — `ExposeCatalog` answering an undeclared channel as **unknown rather than refused**
   (`ExposeCatalog.java:13-17`) — appears in the KB only obliquely through `ExposeOffer.unknown` at 07:40. If the
   removed note carried that sentence, it is now thin; flagged for the writer, not rewritten here (would need
   ~60 B).
4. `EventHandler.java:22` anchors only `ofCommon`; `ofBubble` (the other half of "ofX fast path") sits at :46 and is
   uncited. Claim is true; anchor is representative, not exhaustive.
5. 07 and 08 still each carry a gate/delivery factory sentence (07:39 vs 08:45) — a cross-file duplication the
   8-gram gate tolerates (<15%), left as-is.

### Verdict

**Trustworthy after one fix — 1 over-strong registration claim corrected (line 60, +19 B); no fabricated type,
call or anchor.** All 28 anchor groups re-resolved on-range and on-member; the new Subscription-face row is exact;
the new sample is semantically sound; 5 of the 6 swapped-away facts have a verified surviving copy with its
anchor, 1 ("empty-package note") is unlocatable and flagged. `python3 docs/kb/tools/kb_check.py` → **PASS — 13
topic files, 0 failures, 0 warnings**; `./gradlew compileSamplesJava` → BUILD SUCCESSFUL.


---

## Addendum 2026-09-29 — V3 independent audit (English, rewrite-parity pass)

Scope: `docs/kb/07-network-payloads.md` (live rewrite) vs `/tmp/kb-rewrite/original/07-network-payloads.md`
(pre-rewrite ancestor) vs `/tmp/kb-rewrite/facts-07.md` (writer's fact contract); ground truth `src/main/java/**`.
Method: scripted parity (markers, link targets, `File.java:line` anchors, 8-word-shingle overlap) followed by
per-claim source reads. The writer's summary and the two earlier reports were not trusted.

### 1. Mechanical parity old -> new

- **Sample markers**: 6/6 old markers present, byte-identical, exactly once each (`NetworkPayloadSamples#`
  `codecAdapters`, `payloadInfoShape`, `exposeFrameRoundTrip`, `catalogAndBindings`, `customKindDeclared`,
  `hostAndViewers`); no extras, no duplicates.
- **Link targets**: old targets `08-data-sync-events.md`, `09-plugins-registers.md` and the rule file
  `pmd-evidence/framework-rules/fw-03-network.md` all survive.
- **Anchors**: all 32 `File.java:line` groups of the old file are present in the new file — 0 missing, 0 drift.
  The new file adds none beyond those (its only new anchor is the `ExposeFrame.java:70,76` added below).

### 2. Fact-contract coverage

Every bullet of `facts-07` `## facts`, `## example` and `## extra` is represented in the new file (signature,
anchor or clause), with the two soft spots below. The one genuine hole — the table row's "unknown id throws"
clause — was restored (see fixes).

- All `never`/`must` extras survive as bold rule lines with anchors; the `clearDirty=false` side survives as the
  contrapositive ("Never pass `clearDirty=true` on a bootstrap full write").
- `ExposeKinds.init()` is no longer named literally, but the `CloudLib.java:87` anchor (the `init()` call site) is
  kept, so the fact is reachable. Reported, not changed (byte budget).
- The "unregistered channels drop frames silently" rule keeps the source-accurate qualifier "a channel no binding
  carries", matching `ExposeChannelRegistry` javadoc. Good.

### 3. Style recomposition

- Full-file 8-word-shingle overlap old vs new (fences stripped, kb_check's `shingles()`): **21.7%**
  (shared 166 / min 765). This is a floor driven by the shared mono-table signatures, the anchor tokens and the
  marker line, not by prose.
- Prose-only overlap (fences, HTML comments and all table rows stripped): **5.7%** (18 / 317).
- Longest shared word run anywhere outside a signature/anchor is 11 words, the Packages sentence
  "one import per name (three-group ImportOrder, rank 1)". The `## Mental model` and `## Contracts & pitfalls`
  sections of the new file share no run of >=11 words with the old text; both are freshly worded, not edited
  old sentences. No sentence needed rewriting for near-copy.

### 4. Source-truth spot check (anchors opened and read, not just resolved)

`UnaryFlowHandler.java:8-20` (codecOf -> send/receive type), `FlowDecoder.java:9-11` (identity return),
`ClientboundPayload.java:7-9`, `ClientPayloadInfo.java:15-29` (create order `codec, id`; `handler()` is derived
from `payload.handle(context, context.player())` and a handler is *not stored* — the new "no handler stored" is
more accurate than the old "carries no handler"), `CloudlibPayloads.java:31-50` (6 `playToClient` + 5
`playToServer` = 11), `Expose.java:54-76`, `LayerExpose.java:41-56`, `StandardReversed.java:46-53` (second
`sendToServer` throws), `ExposeTable.java:34-36,149-152,159-175`, `ExposeFrame.java:35-44,43,76`,
`ExposeManagement.java:78-117` (boolean only meaningful for `full`), `ExposeKind.java:40-64`,
`ExposeKindRegistry.java:28-44`, `CloudLib.java:87` (= `ExposeKinds.init();`),
`ExposeGates.java:19-84` + `ExposeGate` javadoc ("consulted on every send") + call sites
`ExposeServerRuntime.java:375,398,411`, `ExposeDeliveries.java:24-70,36-46`, `ExposeHost/Supplier/View/Viewers/`
`Offer/State` members (12/16/19-29/27-58/26-42/8-17), `ServerPayloadInfo.java:23-29` (handler only casts the
`ServerPlayer`), `ValueSupplier.java:12-20` ("Must be pure"). **0 off-member landings, 0 fabricated types.**

### 5. Fixes applied (1)

1. **Restored a dropped contract fact — "unknown id on read throws"** (old table row and `facts-07`). It had been
   absorbed into the pitfall phrase "mismatched receivers throw" and lost its explicit form. Added to the
   `ExposeFrame` row: `; read rejects an unknown id (ExposeFrame.java:70,76)`. Verified against source:
   `ExposeFrame.java:70` is the `@throws IllegalStateException if the frame names an id this table does not
   hold` and `:76` is `if (expose == null) throw new IllegalStateException("No expose found with id: " + id);`
   (the old file's anchor `:35-44` for this clause pointed at `writeFull`, i.e. the rewrite is now anchored
   correctly). +53 B; file 8116 -> **8169 B**.

### 6. Residual risks (reported, not edited)

1. Two `never` rules carry no inline anchor in the new file: "Never mint a channel or kind key in another mod's
   namespace" (old anchored it `ExposeKindRegistry.java:28-35`, which now sits on the adjacent registration
   bullet) and "Never swap `create`'s arguments". Both claims are true, but the index's "every claim carries a
   `File.java:line` anchor" rule is not met for them. 23 B of budget remain, which is not enough for both.
2. The new phrase "the flush is one-destination" (`ExposeManagement`) is editorial and not source-derived
   wording; it is not false but is vague.
3. 07's full-file shingle overlap vs the pre-rewrite text is 21.7%, close to the repo's 15% inter-file gate — not
   a gate violation (that gate is file-vs-file in the live set, and 07 vs 08/09 is well under it), but 07 has
   little headroom for future fact additions.

### Verdict

**rewrite-faithful.** 6/6 markers, all link targets and all 32 anchor groups survive byte-for-byte; every
fact-sheet bullet is represented after one restored clause; the Mental model and Contracts sections are freshly
worded (prose-only overlap 5.7%, longest shared non-signature run 11 words); all source anchors spot-checked land
on the members the cells name. `python3 docs/kb/tools/kb_check.py` -> **PASS — 15 topic files, 0 failures, 0
warnings**; `wc -c` -> **8169** <= 8192.

---

## Addendum 2026-10-10 — PayloadTaps observation seam (data-flow tap groundwork)

**Change.** Added the tap to the API this topic owns:

- `Packages & imports` payload line now names `PayloadTaps`.
- New `API quick reference` row: `PayloadTaps.get()`/`set(PayloadTap)` — one `volatile` field, null in
  production and set only by the harness; the handler reads it once, tests it, and calls it before the payload's
  own `handle` (`PayloadTaps.java:30,35,44`).

**Anchors re-pointed** (the handlers gained the tap call, so their line ranges moved):

- `ClientPayloadInfo.java:15-29` -> `ClientPayloadInfo.java:23-35` (the payload row's handler/registerPlay
  clause; `create` still `15-21`).
- `ServerPayloadInfo.java:23-29` -> `ServerPayloadInfo.java:23-33` (the last contract bullet).

**Byte swap (no fact dropped).** The file was 8178 B against the 8192 cap — 14 B of headroom for a ~190 B row.
Room came from prose-only compression, all facts intact: the mental model ("plain", "inside a payload",
"written as one frame shape:", "process-wide state ... never recycled", the `RFB` shorthand now the bare name
the imports line already fully qualifies), the import note, the registration lead-in, and wording inside the
`ExposeFrame`/`ExposeKind`/`ExposeGates-host` cells and three pitfall bullets. The one list compaction,
`ExposeFrame.writeFull/writeChanges/writeReversed/read/readReversed(RFB…)`, names the same five members.
`wc -c` -> **8177 B** <= 8192, net -1 B.

**Why the tap is documented here and not a new topic.** It is `api/network/payload`'s fifth public type and its
call site is the two `*PayloadInfo.handler()` bodies this topic already owns; the manifest entry
(`dev.vfyjxf.cloudlib.api.network.payload: 07-network-payloads.md`) is unchanged.

**Residual risk.** The row states the zero-cost contract ("null in production and set only by the harness") but
not the "tap runs before `handle` and nothing catches its exception" half; at 15 B of headroom there was no room
for both, and the "before `handle`" ordering is the load-bearing part. The full contract lives in
`PayloadTaps`'s class javadoc.
