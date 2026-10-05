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
