# Verification: docs/kb-uitest/07-integration.md

Verification scope: `07-integration.md` (8114 B → **8162 B**, gate 8192) plus the files it anchors into.
Method: every `File.java:line` anchor opened against source (not taken from the writer's prose); every
signature/contract claim read at its own anchor; every `scenario:<name>` token matched against the
`@ClientScenario`/`@MpScenario` declarations under the four harness roots; cross-links resolved on disk;
CJK scanned. No earlier report existed for this file; this file *is* the first record.

Sources read in full for this pass: `UiTestConstants.java`, `ScenarioRegistry.java`, `CloudLibUiTest.java`,
`CloudLibUiTestCommands.java`, `MPServerBootstrap.java`, `UiTestOverlayPlugin.java`, `RunConfig.java`,
`ReportWriter.java`, `FrameCapturePipeline.java`, `MpTestOrchestrator.java`, `UiTestSupport.java`,
`EmbodiedSupport.java`, `PresentedContentScenario.java`, `RenderExportScenario.java`,
`build.gradle` (both repos), `gradle/cloudlib-uitest.gradle` (both repos), `gradle/cloudlib-mptest.gradle`,
`.github/workflows/client-tests.yml` (both repos).

## Counts

| Item | Count | Detail |
| --- | --- | --- |
| Anchored citations (`path:line` tokens) | 28 | 66 individual line numbers |
| Continuation anchors (bare `` `:NN` ``) | 5 | 7 further line numbers (`151`, `351,329`, `198,218`, `280`, `387`) |
| Line numbers verified in range + on-construct | 73 | 0 out of range, 0 unresolved files |
| **Fixes applied** | **6** | 2 anchor-digit, 2 contract wording, 2 anchors/paths repointed (log 1–6) |
| Writer claims contradicted by source | 2 | both fixed in place (log 3, 4); 1 further claim reported, not funded |
| `scenario:` tokens | 6 | all 6 resolve to registered declarations |
| Sections | 7 | fixed order; API header is exactly Signature / Purpose / Contract |
| Size | 8162 B | was 8114 B; 30 B headroom left |
| CJK characters | 0 | 7/7 set files clean |
| Max 8-word-shingle overlap with a peer | 2.0 % | `02-scenario-dsl.md` (gate 15 %) |

## Anchor evidence

Verified construct at the cited line (representative rows; the full 73 were opened):

| Anchor | Line really is | Verdict |
| --- | --- | --- |
| `UiTestConstants.java:13` / `:6` | `modId = "cloudlibuitest"` / "It sits in the engine source set … frame pump … entry class" | `:6` after fix 1 |
| `ScenarioRegistry.java:89,114,126,97,68,70` | `scan()` / `names()` / `getAnnotation(...)` / `putIfAbsent` (first wins) / `define(...)` / `getDeclaredConstructor().newInstance()` | ✔ |
| `CloudLibUiTest.java:27,30` | `@Mod(UiTestConstants.modId)` / `public CloudLibUiTest(Dist dist)` | ✔ |
| `MPServerBootstrap.java:25,30` | `@Mod(..., dist = DEDICATED_SERVER)` / `if (config == null \|\| !MpMessages.serverRole.equals(config.role()))` | `:30` after fix 2 |
| `CloudLibUiTestCommands.java:34,39,45,51` | production guard / `literal("list")` / `literal("run")` / `runInteractive(selection)` | ✔ |
| `UiTestOverlayPlugin.java:59,61,42,45,48,51` | `registerOverlay` / `is(ChatScreen.class)` guard / id / key / 40 / 20 | ✔ |
| `RunConfig.java:117,37,40` + `:151` | `requested()` / `prefix` / `mpPrefix` / `interactive(String)` | ✔ |
| `ReportWriter.java:25,28,31` | `report.json` / `report.txt` / `junit.xml` | ✔ |
| `FrameCapturePipeline.java:38` | `screenshotsDirectory = "screenshots"` | ✔ |
| `MpTestOrchestrator.java:150` | `Path roleDir(String role)` (`server` else `client<role>`) | ✔ |
| `UiTestSupport.java:317,55,61` | `placeMachine` / `padY = 4` / `machine = (0, padY+1, -2)` | ✔ |
| `UiTestSupport.java:351,329` | `awaitFacePanel` / `awaitMachinePanels` (tag panel) | ✔ |
| `UiTestSupport.java:198,218` | `aimAt(builder, key)` / `serverOrThrow().yawPitch(...)` | ✔ |
| `UiTestSupport.java:284,270,255` | `contentLines` / `contentShowsText` / `contentText` | ✔ |
| `EmbodiedSupport.java:82,103,41` | `track(...)` / `getEyePosition(partialTick)` / `aimTolerance = 1.5F` | ✔ |
| `gradle/cloudlib-uitest.gradle:245,257,263,269,280` | `verifyHarnessIsolation` / `dev/vfyjxf/cloudlib/uitest/` / `contains('uitest')` / missing-mixins branch / `check` wiring | ✔ |
| `gradle/cloudlib-uitest.gradle:212`, `gradle/cloudlib-mptest.gradle:146` | `task.finalizedBy clUiTestVerify` / `finalizedBy clMpTestVerify` | ✔ |
| `gradle/cloudlib-uitest.gradle:160,162,39` | report path / missing-report throw / REAL+headless guard | ✔ |
| `../NimbusProjection/build.gradle:214,327,343,366,373,387` | `devCompileOnly …cloudlib-uitest` / harness-run loop / plain-run loop / `verifyJarPurity` / `demo/`+`dev/` class test / `build` wiring | ✔ |
| `../NimbusProjection/gradle/cloudlib-uitest.gradle:84,99,228,231` | staging closure / stale-jar delete / `runClientTests` hook / no-`-PclTest` log | ✔ |
| `../NimbusProjection/.github/workflows/client-tests.yml:58,79,150` | sibling checkout / mavenLocal publish / PARKED gametests comment | `:150` after fix 5 |
| `.github/workflows/client-tests.yml:36,69,70` | `workflow_dispatch:` / run step / `xvfb-run … -PclTestExclude=cloudlib.goldenImage` | ✔ |

Scenario tokens (all six registered; two checked by hand against the declaration): `nimbus.presenterContent`
(`PresenterContentScenario.java:30`), `nimbus.panelFromSource` (`PanelFromSourceScenario.java:32`),
`nimbus.chatCommand` (`ChatCommandScenario.java:28`), `cloudlib.commandSurface`, `cloudlib.mpSmoke`,
`nimbus.syncedPanel` (`MpSyncedPanelScenario.java:37`, `@MpScenario`).

## Fixes (all in place, byte-funded)

1. **anchor digit** `UiTestConstants.java:13,4` → `13,6`. The cell's claim is the *placement*
   (engine set, frame pump, entry-set direction); line 4 is only the class-identity sentence — the
   rationale starts at line 6.
2. **anchor digit** `MPServerBootstrap.java:25,29` → `25,30`. Line 29 is the `RunConfig.multiProcess()`
   read; the "inert unless role=server" guard the claim names is line 30.
3. **claim wording** "both scripts reject it at configuration time" → "the solo harness script in each
   repo rejects it at configuration time". *Contradicted:* `gradle/cloudlib-mptest.gradle` contains no
   input-mode guard at all (its only headless handling is :43, :56, :142), so "both [uitest+mptest]
   scripts" is false. The true reading — the two `cloudlib-uitest.gradle` copies — is now stated, and the
   Nimbus copy's evidence is `../NimbusProjection/gradle/cloudlib-uitest.gradle:48` (recorded here rather
   than in the file: the second path anchor costs 53 B and the file is near budget).
4. **claim wording** "the templates are `workflow_dispatch` only, use Xvfb for real GL, and exclude the
   golden scenario" → "both templates are `workflow_dispatch` only and use Xvfb for real GL; only CloudLib's
   excludes the golden scenario". *Contradicted:* Nimbus's workflow runs
   `runClientTests -PclTest=all` with **no** `-PclTestExclude` (`client-tests.yml:86`); only CloudLib's
   line 70 excludes `cloudlib.goldenImage`.
5. **anchor repointed** `../NimbusProjection/.github/workflows/client-tests.yml:172` → `:150`. Line 172 is
   the parked step's `- name:`; the statement the claim makes ("Nimbus declares none") is the comment at
   line 150.
6. **path repointed** See also, consumer scenarios `` `../NimbusProjection/src/dev/java/dev/vfyjxf/nimbus/dev/uitest/` ``
   → `` `../../../NimbusProjection/src/dev/java/…` ``. The old form was root-relative in a line whose two
   sibling paths (`../../docs/kb/_index.md`, `../../../NimbusProjection/docs/kb/_index.md`) are
   document-relative, so it resolved to nothing from either base as written next to them; 03 states the same
   directory with `../../../`. Only 07's item 6 was changed (03 was already right).

## Reported, not fixed

- `build.gradle:80` is cited for all three of `runClientTests`/`runMpTest`/`runGameTestServer`, but it
  declares only `gameTestServer`; the other two are declared at `gradle/cloudlib-uitest.gradle:120` and
  `gradle/cloudlib-mptest.gradle:128`. The ownership claim is true; the citation covers one of three.
  Funding the extra anchors costs ~73 B against 36 B of headroom, so it was left for a dedicated pass.
- Cross-file one-fact overlaps touching the other six topics (reported, not cross-edited while peer
  validators hold those files): `RunConfig.requested()` semantics appear in 01 and 07;
  `ScenarioRegistry.scan()` "sorted, first wins" appears in 01, 02 and 07; the `EmbodiedSupport.track`
  interpolation rationale appears in 04 and 07. Each occurrence is a single clause carrying that file's
  own local claim, and no pair exceeds 2 % shingle overlap — so these are notes for the set owner, not
  mechanical failures.
- Minimal-example annotations are abbreviated subsets of the real ones (`tags = {"nimbus"}` vs the real
  `{"nimbus", "content"}` + `timeoutMs`/`scenarioTimeoutMs`). Checked against 01's and 05's examples: all
  three writers abbreviate the same way, so this is the set's skeleton convention, not drift.

## Verdict

**trustworthy** — 73/73 anchor lines are in range and land on the construct the claim names, all 6 scenario
tokens are registered, the seven sections and the table header are exact, no CJK, 8162 B, and
`python3 docs/kb-uitest/tools/kb_check.py` reports PASS 7 files 0/0 after the six fixes above.

## Addendum 2026-10-01 — Nimbus split its scenarios, so the harness run composition changed

Nimbus's scenarios split into two mods. The demo-free ones (`nimbus.exitAnimation`, `nimbus.lodTiers`,
`nimbus.yieldOverlap`, `nimbus.tunings`) left `src/dev` for a new `uitest` source set — package
`dev.vfyjxf.nimbus.uitest`, mod `nimbusuitest`; the demo-driven ones stayed in `src/dev`
(`dev.vfyjxf.nimbus.dev.uitest`, the `nimbusdev` mod), which no harness run loads any more.
`content/perf` and `content/admin` also left the engine for `src/dev`.

Facts updated in 07: the mental model's scenario sentence; the Packages bullet (a second package
line, `dev.vfyjxf.nimbus.uitest`, noted as outside this checker's roots, which still scan
`../NimbusProjection/src/dev/java` alone); pitfall 2 (`devCompileOnly`/`uitestCompileOnly`,
`verifyRunIsolation` now pinning `nimbus,nimbusuitest`, anchors `:240-241`, `:327,375`); pitfall 3
(the jar-purity prefix list, anchors `:397,401`, `:422`); the See-also consumer paths.

Budget: the new facts took the file to 8613 B, so the minimal example lost its
`.action(... contentLines ...)` line and its screenshot step (both probes stay in the quick-reference
rows) and four prose clauses were compressed — 8076 B, `kb_check.py` PASS 7 files, 0 failures,
0 warnings. Root coverage was deliberately left alone; see the `_index` addendum.

## Addendum 2026-10-09 — the agent debug run joins the gradle-surfaces row

The repo gained a further dev-only harness run, `agentClient` (`runAgentClient`), and 07's
quick-reference `gradle surfaces` row now carries it: a plain client into `runs/agent`, port from
`-PclAgentPort`, which loads the dev-only harness mod like the other harness runs. That is the same
row's "how a run starts" claim, so no new section and no new row was needed. Anchors opened against
`build.gradle`: `:103` is the `agentClient {` declaration, `:105` its `runs/agent` gameDirectory,
`:107` the `cloudlib.agent.port` property fed by `-PclAgentPort`; `:153` is the `harnessRuns` set
(`clientTests`, `mpServer`, `mpClientA`, `mpClientB`, `gameTestServer`, `agentClient`) and `:157`
the `loadedMods` wiring that adds `cloudlibuitest` for any run in it. The HTTP endpoints, picker and
MCP adapter stay owned by 08-agent-debug-tools.md and are not restated here.

Budget: the addition cost 125 B over 8076 B — exactly the 8192 cap — so three fact-preserving
tightenings funded it: the row's `verifyUiTest`/`verifyMpTest` claim lost "are fail-closed
finalizers reading" for "fail closed on" (same claim, `report.json` anchor intact), and pitfalls 1
and 3 lost a leading "and" before their closing `check`/`build` clause (now `;`). Result 8184 B,
8 B headroom; `kb_check.py` PASS 8 topic files, 0 failures, 0 warnings.

Still open from the first pass: `build.gradle:80` is cited for all three of
`runClientTests`/`runMpTest`/`runGameTestServer` but declares only `gameTestServer`; this change
adds precise anchors for `agentClient` alone, so that under-citation remains unfunded.
The README's new "Agent debug tools" section is outside this KB set and is not covered here.
