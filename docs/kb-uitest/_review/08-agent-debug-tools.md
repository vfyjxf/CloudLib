# Review — 08-agent-debug-tools.md

Audit pass: 2026-10-05 (validator: WP7b documentation subagent, branch `agent-tools`). Every
`File.java:line` anchor opened against the implementation under `src/uitestMod/java/…/agent/`,
`src/uitestModEntry/` and `build.gradle`; every field name in the HTTP table read back from the
service that writes it; `python3 docs/kb-uitest/tools/kb_check.py` run to a verdict.

## Counts

| Measure | Value |
| --- | --- |
| `File.java:line` references | 25 |
| individual cited lines | 67 |
| distinct source files cited | 12 |
| `scenario:<name>` tokens | 3 (`cloudlib.agentService` / `cloudlib.agentHttp` / `cloudlib.agentPicker`) |
| sections (When-to-read + 7 parts) | 8, correct order |
| API table columns | 3 (`Signature` / `Purpose` / `Contract`) |
| bytes at review | 8169 (limit 8192) |
| CJK characters | 0 |

## Anchor evidence

All 67 cited lines are in range and land on the construct their claim names. Spot checks:

- `AgentToolServiceImpl.java:92,107,120,173` → `health`, `scenes`, `uiTree`, `uiInspect`; `:114`
  writes `liveScenesVersion`, `:283` is `sceneJson`, the per-scene row builder. The response shapes
  in the table (`data{…}`) were read off those methods, not the plan.
- `AgentToolServiceImpl.java:331,337` → `nodeJson` and its depth gate: a composite at
  `depth == maxDepth` gets no `children` member, matching the "omits `children`" contract.
- `AgentToolServiceImpl.java:394,414,444` → `geometryJson`, `layoutJson`, `stateJson`, the three
  members whose field names the inspect row reproduces.
- `PickerServiceImpl.java:93,153,70` → `start`, `status`, `maxHistory = 50`; `:121-122` is the
  `openedByUs` guard and `overlay.open()`, the basis for "arming opens a closed overlay" and for the
  DevTools-panel clause; `:319` is `liveTargets`, which filters on a screen host; `:196` is the
  selection comparison; `:346` is `restoreAll`.
- `ScreenshotServiceImpl.java:41,47,94,119` → `screenshot`, the `path`/`base64` default, `written`
  (path/width/height and the `base64` field), and the call-time live-scene snapshot.
- `AgentHttpServer.java:146,208,260,137` → `dispatch`, the 404 fall-through, `respond` (the envelope)
  and the `BadRequest` → 400 catch; `:221,56,40` are `hop`, the 10 s timeout constant and the
  thread-red-line javadoc; `:348,331` are the `%XX`-only decode javadoc and `parseQuery`.
- `AgentErrors.java:12,15,18,21,24,27` → the six wire codes, read in declaration order.
- `AgentPaths.java:21,25,30,35` → the `cloudlib.agent.out` base, `shots`, `agent-server.json`,
  `picks.json`; `build.gradle:105` is `gameDirectory = project.file('runs/agent')`, which makes the
  published discovery path `runs/agent/build/cloudlib-agent/agent-server.json`.
- `UitestServiceImpl.java:95,100,111` → `reportDir`, the `RunConfig.interactive` fallback and
  `summarizeReport`; `RunConfig.java:155` is `Path.of("build", "cloudlib-uitest")`.
- `AgentRoutes.java:16,33,62,116` → the grammar javadoc, `routeOf`, `resolve`, `childSegment`
  (`~n` collision suffix).

## Deliberate shape

- **Scenario coverage.** The three `@ClientScenario`s of group `agenttools` landed while this audit
  ran (`src/uitest/java/…/scenarios/agent/`); the topic cites all three — `cloudlib.agentService`
  (in-process service calls), `cloudlib.agentHttp` (a background thread over an ephemeral port) and
  `cloudlib.agentPicker` (hover, click, read the pick) — and each name was read off its annotation.
- **Manifest.** `_manifest.yaml` gained `dev.vfyjxf.cloudlib.uitest.agent: 08-agent-debug-tools.md`
  (the service package, which previously had no entry and failed coverage) and
  `dev.vfyjxf.cloudlib.uitest.scenarios.agent: 08-agent-debug-tools.md` (the scenarios), and the
  agent command's package `dev.vfyjxf.cloudlib.uitest` now maps to `07-integration.md,
  08-agent-debug-tools.md`.
- **`_index.md`** gained the routing row; the page states no numeric topic count, so nothing else
  there went stale.

## Verdict

**trustworthy** — 25 anchor groups / 67 cited lines in range and on-construct, all 3 `scenario:`
tokens resolving to the `agenttools` group's annotations, every JSON field name reproduced from the
code that writes it, the four empirically observed facts (working-directory artifacts, the DevTools
panel strip, the `%XX`/`+` decoding, the stale discovery file) each tied to the source line that
explains the mechanism, 3-column table, 8169/8192 bytes, 0 CJK, all cross-links resolve, and
`kb_check.py` reports PASS 8 files, 0 failures, 0 warnings.

## Addendum 2026-10-09 — the annotated export (`/ui/export`) and the slim tree

- **What changed.** The surface gained `GET /ui/export` (a frame PNG with a numbered badge per
  eligible widget plus a manifest grounding each number), a `slim` parameter on `/ui/tree` that
  drops `style-*` categories, and `liveScenesVersion` on `/ui/inspect`. New sources:
  `UiExport` (the eligibility walk: mounted + effectively visible, plus effectively interactive
  unless `all=true`), `MarkAnnotator` (the badge renderer; coincident boxes shift badges right),
  `AgentPaths.exportsDir()`. `AgentToolService` keeps the old 3-arg `uiTree` as a default method.
- **Anchors re-verified.** `AgentToolServiceImpl.java:125,182,219,532,538,595,615,645`,
  `UiExport.java:59`, `MarkAnnotator.java:56`, `AgentPaths.java:20,25,30,35,40` and
  `AgentHttpServer.java:146,218` all resolve on-construct after the edit.
- **Scenario count fixed.** The topic said "three agenttools scenarios"; the group now has five
  (`agentService`, `agentHttp`, `agentPicker`, `agentExport`, `devtoolsSnapshot`) — the stale count
  was a finding of the 2026-10-09 architecture review and is corrected in the topic.
- **Budget.** 8163/8192 bytes after the swap-out edits; `kb_check.py` PASS, 0 failures, 0 warnings.
- **Verification.** `cloudlib.agentExport` passes 10/10 checks over the loopback transport; the
  written PNG was pixel-probed to confirm the accent border, the dark digit ink and the badge
  side-shift on coincident boxes.

## Addendum 2026-10-09 — the jvm namespace, NOT_FOUND, picker `stoppedReason`

- **What changed.** `AgentHttpServer`'s hand-written dispatch switch is now a registered route
  table keyed by `METHOD /path`, filled from namespace blocks (`registerUi/Picker/Uitest/Jvm`);
  parameter parsing still happens on the handler thread (`Route.prepare`), so a bad parameter is a
  400, not the 500 a client-thread throw would render. Unknown routes answer 404 with the new
  `NOT_FOUND` code instead of 404+BAD_REQUEST. Three endpoints landed: `/jvm/threads[?stacks]`,
  `/jvm/memory`, `/jvm/perf` over the MXBeans and `Thread.getAllStackTraces()`. The picker gained
  `stoppedReason` (`picked`/`cancelled`/`scenes-gone`/`arm-failed`/`disarmed`); the tick watcher
  now ends an arming whose overlay left inspect mode without selecting (ESC, click on empty space)
  instead of staying armed forever. `AgentServers.start` clears the published state on restart and
  deletes the discovery file on a failed bind; `AgentToolsBootstrap` stops the transport on
  `GameShuttingDownEvent`. `childSegment` moved to `AgentRoutes` (public) and its copies in
  `TreeSnapshotsImpl` and `AgentToolServiceImpl` were deleted.
- **Anchors re-verified.** Every `File.java:line` in the topic was re-grepped after the edits:
  `AgentToolServiceImpl.java:106,121,128,134,191,228,462,498,534,611,659,665,720,740,770,798`,
  `AgentHttpServer.java:40,57,137,230,236,248,358,380`, `AgentErrors.java:12..30`,
  `PickerServiceImpl.java:78,88,102,132,168,212,228,243,317,349,376`,
  `AgentServers.java:64,97`, `AgentToolsBootstrap.java:36,44,61,68`, `AgentRoutes.java:24,33,62,122`.
- **Coverage.** New scenario `cloudlib.agentHttpErrors` pins the status/code matrix (404 NOT_FOUND,
  400 BAD_REQUEST ×3, 200 STALE_SCENE, 200 ROUTE_NOT_FOUND ×2, the `%XX`/`+` decoding contract on a
  real `err+a` widget key, POST body rejection) plus the three `/jvm/*` happy paths — 19/19 checks.
  `cloudlib.agentPicker` grew the wedge checks: `stoppedReason` `picked` → cleared on re-arm →
  `disarmed` after a selection-less inspect-mode exit.
- **Sharp edge recorded.** `/scenes` is the only call that refreshes the scene snapshot; a
  scene-indexed route fired before it answers STALE_SCENE with "call /scenes again" even on a live
  client. Documented in Contracts & pitfalls.
- **Budget.** 8186/8192 bytes after swap-outs (the `jvm` row and the `stoppedReason`/refresh
  bullets cost ~700 B; recovered by tightening the inspect/export/report rows, the example block
  and the see-also list). `kb_check.py` PASS, 0 failures, 0 warnings.

## Addendum 2026-10-09 — the world namespace and the serializeNulls wire fix

- **What changed.** Four world endpoints landed: `/world/block?x&y&z` (registry id, block-state
  properties, block-entity type), `/world/entities[?radius]` (nearest-first roster around the
  player, default 32, max 256), `/world/entity?id` (rotation, customName, passengers, vehicle,
  health for living), `/world/player` (food, game mode, xp, both hands). The MCP adapter gained the
  matching `cloudlib_world_*` group (18 tools total).
- **Bugs the new scenario caught.** (a) `AgentHttpServer`'s plain `new Gson()` dropped every null
  member (`blockEntity`, `mainHand`, `customName`, `vehicle`) — fixed with `serializeNulls()`, and
  the topic now pins that explicit nulls are part of the wire shape. (b) An out-of-range `radius`
  answered 200+BAD_REQUEST where the malformed `radius=abc` answered 400; resolved as a contract
  decision: a parseable-but-out-of-range value is a service-level 200 BAD_REQUEST (matching
  `maxDepth`/`maxMarks`), and only route-level parse failures are 400. The scenario's javadoc pins
  the distinction.
- **Coverage.** New scenario `cloudlib.agentWorld` (the group's only `requiresWorld=true` member;
  the harness enters its fixed-seed superflat world, top solid layer y=-61) — 15 checks over the
  loopback transport, including the two endpoints pinned to agree via the player's own network id.
  The group is now 7 scenarios / 85 checks, all green.
- **Anchors re-verified.** `AgentToolServiceImpl.java:118,133,140,146,148,203,240,246,474,510,546,
  592,618,645,674,785,833,839,894,914,944,972`; `AgentHttpServer.java:56,140,251,257,269,379,401`.
- **Budget.** 8191/8192 bytes; the world row cost ~330 B, recovered from the mental-model jvm
  sentence, the inspect/uitest-report field lists, the example comments and the merged
  callback-into-server bullet. `kb_check.py` PASS, 0 failures, 0 warnings.

## Addendum 2026-10-10 — the /debug namespace moves to topic 09

- **What changed.** The agent surface gained a third namespace: `/debug/*`, an in-process JDI
  debugger (attach/detach, PENDING→ARMED breakpoints and watchpoints, a 500-event ring with frame
  and locals snapshots, hold/resume) plus per-tick reflection value trackers that need no session.
  The engine lives in the new package `dev.vfyjxf.cloudlib.uitest.agent.debug`; the topic is 09,
  this file keeps the transport, envelope and discovery facts only. The harness runs launch with
  `-agentlib:jdwp` + `--add-modules jdk.attach,jdk.jdi` and hand the port over in
  `-Dcloudlib.debug.jdwpPort` (`-PclDebugPort`, default 8791).
- **This file's edit.** Only the scenario roster line changed: the group gains `agentDebug`
  (eight scenarios), and the "Seven … scenarios:" prefix was swapped for "`agenttools`:" to stay
  inside the byte budget — 8189/8192 after the swap.
- **Manifest and index.** `_manifest.yaml` maps `…agent.debug` to 09 and adds 09 to the `…agent`
  and `…scenarios.agent` rows; `_index.md` gained the 09 routing row.
- **Verification.** The engine was proven by a throwaway `cloudlib.agentDebug` scenario (real
  breakpoint hit on the scenario's own method, locals snapshot naming the argument, detach clean —
  10/10 checks) which was then deleted; a permanent scenario of the same name re-pins the contract
  in the same change that lands this addendum.
