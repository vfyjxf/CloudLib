# Verification: docs/kb-uitest/02-scenario-dsl.md

Subject: `docs/kb-uitest/02-scenario-dsl.md` (8152 B after fixes, limit 8192).
Method: every `File.java:line` anchor opened against source; every named method grepped for by
signature, not assumed from the row text.
Commands: `python3 docs/kb-uitest/tools/kb_check.py`; byte counts via `stat -f%z`.
Discipline: source wins over prose; minimal byte-funded diffs.

## Counts

**32 anchors, 13 distinct source files** — corrected 0, confirmed 32, fabricated 0.
Non-anchor fixes 2 (both one-fact-one-home). 8144 → 8152 bytes.

| Result | Count | Detail |
| --- | --- | --- |
| Anchor line wrong | 0 | each row's anchor lands on the construct the row names |
| Anchor out of range | 0 | `ScenarioBuilder.java` is 1300+ lines; deepest anchor `:1178` in range |
| Signature/contract claim contradicted | 0 | 18 table rows and 7 pitfall bullets match source |
| Method-name presence | 0 missing | all 30+ listed builder/selector/context methods grep-resolved |
| One-fact-one-home fix | 2 | capture-frame rule and status rank (Fixes 1–2) |
| Scenario tokens | 9 | all registered (spot-checked, below) |

## Anchor evidence

| Anchor | Lands on | Claim verified |
| --- | --- | --- |
| `ClientScenario.java:39` | `hideGui` javadoc close | default `false` (`:40`), because the in-world layer is inert under a hidden HUD |
| `ScenarioRegistry.java:126` | `type.getAnnotation(ClientScenario.class)` | annotation read reflectively |
| `ScenarioRegistry.java:68,89,97` | `Entry.define(ScenarioBuilder)`, `scan()`, `putIfAbsent` | public no-arg ctor + `public void define(ScenarioBuilder)`; sorted, first wins |
| `ScenarioBuilder.java:46` | repeat-counters-in-closure javadoc | counters live in the body's closure |
| `ScenarioBuilder.java:51,53` | `teardownIndexBase = 1_000`, `serverTeardownIndexBase = 2_000` | indices exact |
| `ScenarioBuilder.java:92,151,156` | `teardownSteps` javadoc, `teardown`, `teardownServer` | run after an abort |
| `ScenarioBuilder.java:108,114,120,126` | `guiScale`, `hideGui`, `settleMs`, `timeoutMs` | 0 = scenario default; pins beat the run's |
| `ScenarioBuilder.java:132,143,174,187` | `group`, `repeat`, `log`, `action` | nested groups join `/` (`:1231`); action is one frame |
| `ScenarioBuilder.java:168` | `step(StepKind, String, StepBody)` | the escape hatch for MP segments |
| `ScenarioBuilder.java:197-302` | world/server steps | `setBlock`…`awaitClientBlockEntity` all present, submit-once semantics |
| `ScenarioBuilder.java:316,322,332` | `openScreen`, `awaitScreen`, `closeScreen` | `setScreen` mounts the scene |
| `ScenarioBuilder.java:342-438` | hover…blur gestures | target re-resolved each frame via `clickable` |
| `ScenarioBuilder.java:441,455,475,498` | `key`, `keyDown`, `type`, `typeInto` | `\n`/`\t` → enter/tab; typeInto = focus, ctrl+A, backspace, type |
| `ScenarioBuilder.java:517-738` | embodied steps + `embody()` | real handler path, release teardown at `:748` |
| `ScenarioBuilder.java:741,748` | `embody` javadoc + body | a hold registers its own release teardown |
| `ScenarioBuilder.java:773-849` | `frames`…`waitForText` | holds repeat until satisfied |
| `ScenarioBuilder.java:856,868,874,890,904` | `check`×2, `checkEquals`, `checkStatePresent`, `checkEqualsState` | detail read on the step's frame; recorded, not thrown |
| `ScenarioBuilder.java:914-1006` | `checkExists`…`checkScreen` | all 9 assertion helpers exist with the stated names |
| `ScenarioBuilder.java:1015,1028,1054,1079` | `checkCaptured`, `assertTree`, `updateTreeGolden`, `goldenImage` | one write per frame; update-golden records |
| `ScenarioBuilder.java:1104-1178` | `screenshot`…`timelineFrames` | `screenshotSurface`, `screenshotSequence`, `checkCapturedSequence` all present |
| `TestContext.java:164,175,180,190` | `driver()`, `playerInput()`, `pipeline()`, `serverOrThrow()` | throw accessors fail when there is no world |
| `TestContext.java:252,262,276` | `state()`, `screenOrThrow()`, `sceneOrThrow()` | state hands values on |
| `TestContext.java:286,294,310,322` | `single`, zero-size guard, off-screen guard, hit-test guard | each throws |
| `TestContext.java:307` | `clickable(WidgetSelector)` | resolves, off-screen-checks, hit-tests |
| `TestContext.java:332,337,343` | `repeat()`, `repeat(String)`, `log(String)` | repeat re-runs next frame |
| `TestContext.java:222` | `writtenCapture` javadoc | pipeline services one queued request per frame |
| `Scenes.java:27,42,57` | `sceneOf`, `sceneOrThrow`, `overlaySceneOf` | overlay only for a non-BasicScreen |
| `Selectors.java:30-88` | `all`…`pathOf` | path = `Type#index` joined `.` |
| `ServerContext.java:73,86,185` | `run`, `poll`, `submitOnce` | submit once, repeat until done |
| `TreeSnapshots.java:15` / `TreeDiff.java:12` | `serialize(Scene)` / `TreeDiff` record | snapshot needs no rendering |
| `ErrorPolicy.java:11-21` | the three constants + `fromString` | abortScenario → teardown; unknown → abortScenario |
| `Status.java:52,56` / `Session.java:29,38,45` | `worst`, `rank`, tier constants | rank order; Session owns the restart tier |
| `UITestRunner.java:982,1017` | repeat budget, ErrorPolicy dispatch | the wait budget and the failing-step policy |

Scenario tokens cited: `cloudlib.widgetClick`, `cloudlib.serverWorld`, `cloudlib.gestures`,
`cloudlib.overlayScene`, `cloudlib.sessionShared`, `cloudlib.sessionReenter`, `cloudlib.sessionFresh`,
`nimbus.interaction`, `nimbus.lookSweep` — all registered (`WidgetClickScenario`,
`ServerWorldScenario`, `GestureScenario`, `OverlaySceneScenario`, the three session proofs,
`InteractionScenario`, `LookSweepScenario`). Two spot-checked by opening the annotation.

## Fixes

1. **One-fact-one-home: capture in the queuing frame.** The pitfall restated the pipeline's
   per-frame rule, which 05-capture-export.md owns. Replaced the mechanism with a link;
   `TestContext.java:222` kept: `...; the pipeline's per-frame rule is [05-capture-export.md](05-capture-export.md)'s`.
2. **One-fact-one-home: status rank (both directions).** The pitfall line repeated the rank already
   in this file's own outcomes row and in 01. Dropped the clause from the pitfall
   (`ErrorPolicy` obligation and `UITestRunner.java:1017` retained); the rank stays once, in the
   outcomes row, which `_index.md`'s routing names as this file's ("options and status roll-up").
   8144 → 8152 B.

## Verdict

**trustworthy** — 32/32 anchors correct, all listed step/selector/context methods exist with the
stated names and contracts, nine scenario references resolve; two small one-fact-one-home fixes
applied, `kb_check.py` PASS 0/0.

## Addendum 2026-10-01 — probe-driven fixes

Trigger: a closed-book probe (no source access) was asked to write a solo-server scenario body. It failed
on one root cause and flagged a second gap. Both fixed in the subject file; every new signature/anchor
re-opened against source.

1. **World-step row carried bare names.** The probe mirrored `MpServerContext.setBlock(BlockPos, BlockState)`
   from `06-mp-harness.md:28` into the solo builder. Row 24 (`02-scenario-dsl.md:24`) now spells all eleven
   builder signatures verbatim (parameter types only, the compaction its neighbouring rows use) and names the
   shape in the contract: builder-side coords, *not the `MpServerContext` overload*. Verified against
   `ScenarioBuilder.java:197,207,217,227,237,247,253,263,273,285,302`; the retained `:197-302` range spans all
   eleven. The MP method it must not be confused with is `MpServerContext.java:83`, `setBlock(BlockPos, BlockState)`.

   Row 24 verbatim:

   ```text
   | `setBlock(int,int,int,BlockState)` `fill(int,int,int,int,int,int,BlockState)` `clearArea(int,int,int,int,int,int)` `withBlockEntity(int,int,int,Consumer<BlockEntity>)` `teleportPlayer(double,double,double)` `yawPitch(float,float)` `giveItem(ResourceLocation,int)` `runCommand(String)` `serverTicks(int)` `awaitClientChunk(int,int)` `awaitClientBlockEntity(int,int,int)` | world steps | builder-side coords, not the `MpServerContext` overload; submit once, repeat until run; block entities land later (`ScenarioBuilder.java:197-302`) |
   ```

2. **Widget-key acquisition was undocumented.** Three examples select with `Selectors.byKey` and nothing said
   how a widget acquires a key. Row 34 (selectors) now reads: *a widget's key comes from
   `Widget.setKey(@Nullable Object)` (`Widget.java:314`; library api [01-widget-tree.md](../../docs/kb/01-widget-tree.md))*.
   The real library signature is `setKey(@Nullable Object)` (not `String`) at `Widget.java:314`, javadoc
   "Intended for test infrastructure"; `Selectors.byKey(Object)` is `Selectors.java:35` and matches on
   `widget.key()` at `Selectors.java:117`; the key is set from a screen's constructor, e.g.
   `WidgetClickScenario.java:69`.

### Byte accounting (8152 → 8080 B; limit 8192; −72 B)

| Δ | Swap | Rationale |
| --- | --- | --- |
| +269 | row 24 signatures | the fix; existing `:197-302` range kept |
| +147 | row 34 setKey clause | the fix |
| −165 | line 7: frame-clock clause + gesture sentence dropped | both 01's frame clock (`01:7`) and 03's gesture expansions (`03:30,33`) |
| −19 | line 28: `real handler path; ` dropped | 04 owns it (embodiment) |
| −21 | line 29: `` `TestContext.repeat` `` dropped | duplicate of the pitfall at `:56` |
| −21 | line 31: `one write per frame; ` dropped | 05 owns it (`05:23`) |
| −34 | line 32: the "; `clickable` throws on a mismatch" clause dropped | duplicate of the pitfall at `:58` |
| −8 | line 35: `Session` restart-tier clause → `a failing step obeys it` | tier owned by `01:28`; keeps the `UITestRunner.java:1017` anchor |
| −220 | pitfalls: two bullets dropped, one trimmed | "holds outlive their step" → `04:56`; failing-step bullet folded into the outcomes row; `which run even after an abort` duplicates row 22 |

No fact was dropped from the set: every removed clause restated a fact owned elsewhere, and both deleted
pitfalls were folded rather than lost. Every `never` survives (3 occurrences, unchanged; there are no `must`
rules in this file). Zero CJK; the only non-ASCII characters remain `·` and `—`. Anchors 32 → 31 spans over
13 distinct files (lost `Session.java:29,38,45`, `ScenarioBuilder.java:92` and `:741,748`; gained
`Widget.java:314`).

Gates: `python3 docs/kb-uitest/tools/kb_check.py` → `PASS — 7 topic files, 0 failures, 0 warnings`;
`stat -f%z docs/kb-uitest/02-scenario-dsl.md` → 8080.

Verdict: unchanged — **trustworthy**.

## Probe outcome 2026-10-01 — CLOSED-BOOK BASELINE GREEN

Third probe (fresh agent, KB-only reading): first-try compile 0 errors, run 1/1 scenarios 5/5 checks, callback proven via timeline record, zero forced guesses; every call anchored to a KB line. Attempts: 2 errors (world-step signatures, fixed + disambiguated vs the MpServerContext overload) -> 1 error (assertTree() arity, fixed with updateTreeGolden()) -> 0. Residual soft gaps recorded, not chased: timelineRecord shape shown only by example (05:38) while row 02:31 carries the bare name; BasicScreen.mainGroup() child geometry is implicit (worked, unstated in 02/13/14); "world-requiring scenario may default to shared with zero restarts" is derivable from 01 but never stated in 02. Full logs: /tmp/kb-uitest-probe/report{,2,3}.md (session-local).

## Addendum 2026-10-11 — teardown is deferred; every ScenarioBuilder anchor re-synced

**What.** Row 22 (`02-scenario-dsl.md:22`) now carries both cleanup shapes instead of one: `teardown`
is deferred — its body runs at teardown time as plain statements, so a builder call inside it may not
register a step — while `teardownServer` is define-time DSL, because server state only changes through
the world steps' submit-and-repeat handshake. The pitfall at `:60` kept its clause
(`Cleanup belongs in teardown/teardownServer`); only its anchor moved, `:151` → `:158`. The same edit
re-synced every other `ScenarioBuilder.java` reference in the file, since the source change shifted
every line after 150: row 21 `174,187` → `198,211`; row 24 `197-302` → `221-326`; row 25 `316,322,332`
→ `340,346,356`; row 26 `342-438` → `366-459`; row 27 `441,455,475,498` → `465,479,499,522`; row 28
`517-738` → `541-759`; row 29 `773-849` → `796-864`; row 30 `856,868,874,890,904,914-1006` →
`879,891,897,913,927,937-1019`; row 31 `1015,1028,1054,1079,1104-1178` →
`1038,1051,1077,1102,1127-1201`. Each new value was re-grepped: `teardown` 158, `teardownServer` 180,
`step` 192, the index bases 51/53 (unmoved), and per row the declaration of the first and last method
the row names. Rows 19/20/23/32-35 and pitfalls `:56,57,58,59` were re-checked and needed no change.

**Why.** `ScenarioBuilder.teardown(Runnable)` used to hand its body straight to `inList`, i.e. it was
evaluated as DSL at define time; the cleanup never ran and scenarios that passed a lambda silently
registered nothing. It now wraps the body in a deferred step (`addTo`, `ScenarioBuilder.java:1234`) and
asserts the body registered no step, throwing `IllegalStateException` when a builder call appears
inside it. `teardownServer` deliberately keeps the define-time DSL semantics — its body's world steps
*become* the server teardown steps, and plain statements would run on the client thread and touch
nothing — so row 22 must distinguish the two rather than generalise "deferred". The javadoc growth
(+7 at `teardown`) plus the new wrapper (+17 more before `teardownServer`) plus the extra `addTo`
helper (+8) shifted the file by +24 from `teardownServer` through `embody` and +23 after it. Rows
24-31 would otherwise have pointed at blank lines, `return this;`, `// endregion` and two `}`
closers — the row-22 drift the task named was the visible end of a whole-file shift, not an isolated
one.

**Budget.** 8136 → 8180 bytes (limit 8192). Row 22's contract +97; line 7 −53 by dropping
"— how every wait, gesture and handshake is spelled", a restatement of the repeat rule the pitfall at
`:56` owns (the 2026-10-01 pass trimmed the same line for the same reason); the eleven anchor swaps are
byte-neutral. No fact moved out of the file: the only deletions are that one restated clause and no
other text. Verified by `python3 docs/kb-uitest/tools/kb_check.py` → `PASS — 12 topic files, 0
failures, 0 warnings` and `stat -f%z docs/kb-uitest/02-scenario-dsl.md` → 8180.
