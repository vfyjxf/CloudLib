# Review — 06-mp-harness.md

Audit pass: 2026-10-01 (validator VB). Every `File.java:line` anchor opened against source;
every signature and contract claim re-read at its anchor; scenario tokens checked against the
registry; byte budget, section order, table columns and cross-links re-measured.

## Counts

| Measure | Value |
| --- | --- |
| `File.java:line` references | 34 |
| individual cited lines | 76 |
| distinct source files cited | 19 |
| `scenario:<name>` tokens | 3 |
| sections (When-to-read + 7 parts) | 8, correct order |
| API table columns | 3 (`Signature` / `Purpose` / `Contract`) — 4 pipes on every row |
| bytes at review | 8146 (limit 8192) |
| CJK characters | 0 |

## Anchor evidence

All 76 cited lines are in range. 75/76 landed on the construct their claim names; the one exception
is fixed below. Spot checks:

- `MpScenarioBuilder.java:106,118,135,138,148,170,221` → `sync`, `syncAll`, the `@param valueType`
  "use `Double.class` for anything numeric" javadoc, `fetch`, `fetchOn`, `teardownServer`,
  `requireClient`. Every declared signature matches the KB's parameter list and order.
- `MPClientSession.java:164,169` → `expand` and `if (segment.ownedByClient(role)) {`; the
  owned → steps + `announce` → optional barrier path is `:170-178`, the foreign → barrier path
  `:176-178`. `MPClientSession.java:231` is the barrier `builder.step(StepKind.barrier, …)` whose body
  `context.repeat(...)`s (`:241`), and `:258` opens `syncBody`'s lambda — "never block a step body"
  holds.
- `MpMessages.statusKey` renders `scenario + '#' + segment + '#' + role` (`:99-101`), matching the
  documented `scenario#index#role`; `done/error/aborted` are the three literals at `:80,83,86`, and
  the "different vocabulary from `Status`" note is the javadoc at `:75-79`.
- `MpScenarioRegistry.java:83,103,120` → `scan` (annotation scan), `entries.sort(Comparator.comparing(Entry::name))`,
  `plans(selection)`. "name-sorted, first wins" is `byName.putIfAbsent` + the "keeping the first"
  warning at `:91-99`.
- `ReportMerge.java:37,91,139,147` → the missing-part-is-a-failure javadoc, `if (report == null) {`
  (synthetic error), `if (timedOut) {` (`Status.worst(runStatus, Status.hung)` at `:140`), `write`.
- `MpTestOrchestrator.java:37,64` → the "Exit codes: `0` … `1` … `2`" javadoc and `main`.
- `ScenarioSelection.java:82` → `return name.equals(term);`, so a bare term is an exact scenario name
  and `-PMpTest=smoke` cannot match `tag:smoke`.
- `MpHubClient.java:37,140,172,187,212,217` → the mirror-contents javadoc, `config`, `isBegun`,
  `segmentStatus`, `isRoleDead`, `isRoleFinished`; the "never blocks a game thread" claim is the class
  javadoc at `:31-35`.
- All 3 `scenario:` tokens (`cloudlib.mpSmoke`, `cloudlib.mpSkipProof`, `nimbus.syncedPanel`) are
  registered `@MpScenario` names under the four roots.

## Fixes

1. **`MPServerRunner.java:47` → `MPServerRunner.java:48`** (byte-neutral). The drain contract was
   anchored on the tail of the *other* javadoc bullet — line 47 is "fail at once instead of waiting
   out the scenario's whole budget", which belongs to the ERROR/ABORTED rule (that rule already has
   its own code anchor at `MPServerRunner.java:364`). Line 48 is the drain bullet's first line, "the
   server does **not** stop when its own scenarios are over. It drains: it keeps". Claim text and
   byte count unchanged.

## Reported, not changed

- `MpScenarioBuilder.java:19-27` cites a **line range** rather than a single line. Read as
  intentional: the dist-safety rule is the two-bullet `<ul>` block, and no single line carries both
  the "fine" and "not fine" halves. Left as written rather than degraded to the `:19` opener.
- `TestViewer.java:72,84,103,112,200` — anchor 84 (`NetworkRegistry.configureMockConnection`)
  supports "records payloads pre-encoder" only indirectly; the direct support is the class javadoc at
  `:48-51` ("`PayloadRecorder` sits at the tail of its pipeline, ahead of the protocol encoder") and
  the pipeline insert at `:81`. In range, same method, claim verified against source — left alone.

## Verdict

**trustworthy** — 34/34 anchors in range and on-construct after the one byte-neutral correction,
every signature reproduced verbatim (annotation members, `sync`/`syncAll`/`fetch`/`fetchOn` argument
order included), all 3 scenario tokens registered, seven sections in the fixed order, 3-column table,
8146/8192 bytes, 0 CJK, all cross-links resolve, no claim contradicted by source.

## Addendum 2026-10-02 — the consumer's second MP scenario (P5)

The Nimbus world-content phase added a demo-free MP scenario, `nimbus.world.syncedFurnace`
(`../NimbusProjection/src/uitest/java/dev/vfyjxf/nimbus/uitest/MpWorldSyncedFurnaceScenario.java`, group
`nimbus-world`), beside the existing demo-driven `nimbus.syncedPanel`
(`../NimbusProjection/src/dev/java/dev/vfyjxf/nimbus/dev/uitest/MpSyncedPanelScenario.java`). The packages
bullet named only the `dev.uitest` one, which read as "the consumer has one MP scenario"; it now names both,
marking the demo-driven one and the demo-free one separately, and notes the demo-free package sits outside
this checker's roots.

Byte accounting: 8146 → **8185** (+39), 7 B under the cap. The added fact did not fit the old headroom, so two
verbose clauses were trimmed: the `uitest.mp` bullet's "it may not touch Minecraft, NeoForge or slf4j" →
"it must stay Minecraft-free" (the Minecraft-free control layer is already named in the same clause), the
mental model's "until it converges" → "to convergence", and the dist-safety pitfall's "even in a lambda body
that only a client executes" → "even in a client-only lambda body"; the removed
"`MpScenarioDistLoadingTest` is the gate" tail is carried in full by the next bullet's
`MpScenarioDistLoadingTest.java:59,64,85` anchor.

`python3 docs/kb-uitest/tools/kb_check.py` → PASS, 7 topic files, 0 failures / 0 warnings. The MP scenario's
`@MpScenario(name = "nimbus.world.syncedFurnace", group = "nimbus-world", tags = {"nimbus", "mp", "world"})`
was read off source, not inferred.
