# Review — 11-agent-dataflow.md

Created: 2026-10-10 (author: main agent, branch `agent-tools`) alongside the dataflow observation
surface — the `/net` payload taps, the `/expose` session introspection and change ring, and
`/ui/snapshot` + `/ui/diff`, all three registered through the new `AgentRoutesProvider` SPI.

## Counts

| Measure | Value |
| --- | --- |
| `File.java:line` references | 24 |
| distinct source files cited | 14 |
| `scenario:<name>` tokens | 3 (`cloudlib.agentNet`, `cloudlib.agentExpose`, `cloudlib.agentUiSnapshot`) |
| sections (When-to-read + 7 parts) | 8, correct order |
| API table columns | 3 (`Signature` / `Purpose` / `Contract`) |
| bytes at review | 6965 (limit 8192) |
| CJK characters | 0 |

## Anchor evidence

Every route line grepped against `src/uitestMod/java/dev/vfyjxf/cloudlib/uitest/agent/`:
`NetRoutes.java:51,59,66,71,81`, `NetProbe.java:84,108,122,137`, `NetEventLog.java:112,146,161`,
`NetPayloadRenderer.java:79,107`, `ExposeRoutes.java:48,56`, `ExposeSessionWatcher.java:104,138`,
`ExposeValueRing.java:97,123`, `SnapshotRoutes.java:21,40,60`, `UiSnapshots.java:95,114,154,172`,
`UiTreeDiff.java:60`, `AgentScopes.java:55,101`, `AgentRoutesProvider.java:15,18`. The two
production seams — PayloadTaps (api/network/payload, consulted from ClientPayloadInfo.java:25 and
ServerPayloadInfo.java:26) and ExposeClientRuntime.sessionInfos (network/subscription, :167 with the
record at :202) — are library-side and named without backticks so the harness-root type check stays
silent; the library KB owns their facts (`docs/kb/07-network-payloads.md`).

## Judgment calls

- The expose ring's global-vs-scope asymmetry is stated twice (mental model and pitfalls) because it
  is the one semantic that differs from its sibling namespaces — a caller expecting per-scope
  filtering there would misread the evidence.
- The budget-render facts (2048 chars, `byte[]` collapse, JDK summary fallback, throw-to-stop) are
  compressed into one pitfall row; the renderer's javadoc carries the full rationale.
- `kb_check.py` → PASS, 11 topic files, 0 failures, 0 warnings, recorded after the manifest gained
  the `agent.net` / `agent.expose` / `agent.snapshot` entries and the index its eleventh row.
