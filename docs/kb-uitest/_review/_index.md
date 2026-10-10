# Verification: docs/kb-uitest/_index.md

Verification scope: `_index.md` itself (6024 B; the 8192 B gate applies to the seven `NN-*.md` topics,
not to this page), the routing table against the live topic files, and the rules/template/gates sections
against the loader's real behaviour in `docs/kb-uitest/tools/kb_check.py`.
Method: every claim in the page was checked against the artifact it describes — the seven topic headers,
the checker source, and the two files the page points outside the set. No earlier report existed; this
file *is* the first record.

## Counts

| Item | Count | Detail |
| --- | --- | --- |
| Routing rows vs target `> When-to-read:` | 7/7 | match in substance (evidence below) |
| Documented rules vs enforced rules | 5/5 | index, coverage, budget, duplication, scenarios |
| Documented constants vs checker constants | 4/4 | 8192 B · 15 % · 8-word shingles · four roots |
| Sibling topic links present | 7/7 | no dead link (`check_index` clean) |
| Cross-set links resolved | 2/2 | `../../docs/kb/_review/format-benchmark.md`, `../../docs/kb/_index.md` |
| `File.java:line` anchors on this page | 0 | none expected — `_index.md` is not a topic file |
| CJK characters | 0 | |
| Fixes applied | 0 | nothing in this file contradicted its sources |

## Routing table vs the files

| Row | Target `When-to-read:` | Verdict |
| --- | --- | --- |
| 01 engine / phases / sessions / report / selection grammar | "how a harness run boots and is clocked, how a selection becomes a phase machine plus a restart schedule, and where the verdict lands" | match |
| 02 scenario DSL, selectors, tree snapshots, options, status | "writing a scenario — `@ClientScenario`, `ScenarioBuilder`'s steps, the contexts, selectors, tree baselines, the status/error enums" | match |
| 03 synthetic input, hover refresh, seams + mixins | "scripting mouse or keyboard gestures at a live screen … which seam owns it" | match |
| 04 embodiment: real presses, sweeps, held keys, rubber-band | "scripted in-world input — camera turns and tick-paced sweeps, WASD/jump/sneak holds, hotbar keys, crosshair clicks" | match |
| 05 captures: readback, crops, sequences, SUSPECT, baselines | "a screenshot, an element crop, an in-world surface, a frame sequence, a timeline or a golden/tree baseline" | match |
| 06 MP: segments, barriers, sync/fetch, hub, merge, dist rule, gametests | "writing or debugging a multi-process scenario — a dedicated server plus N clients in lockstep — or a merged MP report" | match (row adds the gametests, which the file's Packages section also carries) |
| 07 integration: identity, gradle, isolation, CI, consumer helpers | "wiring the harness into a repo or CI, adding a downstream scenario mod, or where artifacts and isolation gates live" | match |

## Gates section vs the checker

Every claim in `## Quality gates` was walked line by line through `tools/kb_check.py`:

| Page claim | Checker reality | Verdict |
| --- | --- | --- |
| "five rules" | `check_index`, `check_coverage`, `check_budget`, `check_duplication`, `check_scenarios` | ✔ |
| index completeness: unlinked topic fails, dead link fails | `LINK_RE` over `_index.md`; both directions fail | ✔ |
| manifest coverage over the four roots, named files must exist | `declared_packages()` over `CLOUDLIB_ROOTS + NIMBUS_ROOT`; `manifest[package] <= topic_files` fails otherwise | ✔ |
| CloudLib FQN under a CloudLib set, Nimbus FQN under `src/dev/java` | `resolves()` — `dev.vfyjxf.nimbus.*` only under `NIMBUS_ROOT`, others under any `CLOUDLIB_ROOTS` entry | ✔ |
| "no topic file exceeds 8192 bytes" | `MAX_BYTES = 8192`, `size > MAX_BYTES` fails | ✔ |
| "no pair shares more than 15 % of its 8-word shingles" | `MAX_OVERLAP = 0.15`, `SHINGLE_WORDS = 8`, overlap = intersection / min(size), fails when `>` | ✔ |
| unknown `scenario:` name **fails** | `SCENARIO_TOKEN_RE` vs the `@ClientScenario` / `@MpScenario` `name=` values under the roots | ✔ |
| unknown backticked type **warns** | `[A-Z][A-Za-z0-9_]*` backticks warn when not declared under the roots (`warn`, not `fail`) | ✔ |
| "there are no `<!-- sample: -->` markers in this set" | grep: 0 occurrences in all 8 files | ✔ |
| Gradle gates are documented in `07-integration.md` | `runClientTests`/`runMpTest`/`runGameTestServer` (row `build.gradle:80,84` + task rows) and `verifyHarnessIsolation` (pitfall 1) are all present there | ✔ |

The `## Per-file template` table matches the seven files as built: each carries one H1, then
`> When-to-read:` → `Mental model` → `Packages & imports` → `API quick reference`
(`Signature` / `Purpose` / `Contract`, exact) → `Minimal example` → `Contracts & pitfalls` → `See also`,
in that order, in all seven. The stated 8192 B ceiling and the "link across, never restate" rule are the
ones the checker measures.

## Library-KB boundary

Stated twice — in the intro ("Library API facts belong to the LIBRARY KB … this set documents the harness
and links across rather than restating") and in `## Library KB` ("This set owns the harness surface alone:
`dev.vfyjxf.cloudlib.uitest.*`, the `dev.vfyjxf.cloudlib.mixin.uitest` seams, and the consumer scenarios
under `dev.vfyjxf.nimbus.dev.uitest`"). Honoured by this page's own target, `07-integration.md`, which
routes library imports to `../../docs/kb/_index.md` and states no library contract.

Reported, not fixed (a peer-owned file): `03-ui-input.md` carries two library-API facts as inline anchors —
the double-click window (`Scene.java:1157-1158`) and the drag threshold (`DraggableManager.java:24,58,68`)
— which are `dev.vfyjxf.cloudlib.api.ui.*` facts owned by the library KB. Both are cited to justify the
harness step's own contract, so they are citations rather than restatement; flagged for the 03 owner.

## Verdict

**trustworthy** — the routing triggers match all seven files in substance, the rules/template/gates text
describes exactly what `tools/kb_check.py` does (verified function by function and constant by constant),
the boundary rule is stated and honoured on this page, all links resolve, no CJK, and the checker reports
PASS 7 files 0/0 with this page unchanged.

## Addendum 2026-10-01 — the Library KB paragraph gained Nimbus's second scenario mod

Nimbus moved its demo-free harness scenarios out of `src/dev` into its own `src/uitest` source set
(package `dev.vfyjxf.nimbus.uitest`, mod `nimbusuitest`), and the harness runs now load that mod
instead of `nimbusdev`. The "This set owns the harness surface alone" sentence therefore names both
packages and states plainly that this checker's roots do not cover the new one — `ROOTS` still scans
`../NimbusProjection/src/dev/java`, and extending it would be a tool change with its own
`_manifest.yaml` and scenario-token consequences (the four moved scenario names would then have to
resolve). Left as a recorded gap rather than a silent one.

## Addendum 2026-10-02 — the scenario-roots rule gained Nimbus's demo-free root

The rules bullet said runnable scenarios live "under the harness roots — `src/uitest/java` in CloudLib and
`src/dev/java` in Nimbus", which stopped being the whole truth once Nimbus's demo-free scenarios moved to its
own `src/uitest/java` source set (`dev.vfyjxf.nimbus.uitest`, mod `nimbusuitest`). The bullet now names both
Nimbus roots and their roles: `src/uitest/java` (demo-free) and `src/dev/java` (demo-driven).

The rest of the page needed no change:

- The manifest-coverage bullet names the checker's own four roots, which are unchanged — extending `ROOTS` to
  `../NimbusProjection/src/uitest/java` remains a tool change with its own `_manifest.yaml` and scenario-token
  consequences (see the previous addendum).
- No Nimbus scenario group is enumerated anywhere on this page or in the topic files, so the new `nimbus-world`
  client group and its MP scenario make nothing here stale. They cannot be cited as `scenario:` tokens either:
  the demo-free names sit outside the checker's roots, so a citation would fail its scenario-validity rule
  rather than document anything.

Byte accounting: 6171 → **6216** (+45). `python3 docs/kb-uitest/tools/kb_check.py` → PASS, 7 topic files,
0 failures / 0 warnings.


## Addendum 2026-10-05 — the routing table gained an eighth row

The agent debug tooling (HTTP service, in-game picker, MCP adapter) landed as its own topic,
`08-agent-debug-tools.md`, so this page's routing table now carries eight rows and the checker's
density/duplication/scenario rules run over eight topic files instead of seven. The page text needed
no other change: it states no display formula, no per-file count in prose, and its "Quality gates"
constants (8192 B, 15 %, 8-word shingles, four roots) are untouched. `_manifest.yaml` gained the
`dev.vfyjxf.cloudlib.uitest.agent` and `dev.vfyjxf.cloudlib.uitest.scenarios.agent` entries the new
packages require and now maps `dev.vfyjxf.cloudlib.uitest` to both `07-integration.md` and
`08-agent-debug-tools.md`, because `CloudLibAgentCommands` belongs to the agent surface.

Byte accounting: 8233 → **9281** (+1048). `python3 docs/kb-uitest/tools/kb_check.py` → PASS, 8 topic
files, 0 failures / 0 warnings. The new topic reports its own audit in `_review/08-agent-debug-tools.md`.

## Addendum 2026-10-10 — the eleventh topic

The routing table gained one row — "Agent dataflow observation: the `/net` payload taps, the
`/expose` session introspection and change ring, `/ui/snapshot` + `/ui/diff`, and the
`AgentRoutesProvider` route SPI" — pointing at the new `11-agent-dataflow.md`. `_manifest.yaml`
gained the three namespace packages (`dev.vfyjxf.cloudlib.uitest.agent.net`, `.expose`, `.snapshot`,
all mapped to 11) plus one assignment comment; existing entries are unchanged. No rule, gate or
format statement moved. `kb_check.py` → PASS, 11 topic files, 0 failures, 0 warnings.

## Addendum 2026-10-10 — the twelfth topic

The routing table gained one row — "Agent JVM evaluation and advanced breakpoints: conditional and
logging breakpoints, exception breakpoints, and the two-tier `/debug/eval` evaluator" — pointing at
the new `12-agent-jvm-eval.md`. `_manifest.yaml` gained the `agent.eval` package mapping (→ 12) and
extended `agent.debug` to `09,12`; existing entries are unchanged. 09 gained a See-also pointer by
byte swap (its own addendum has the accounting); 10 gained four question-table rows. `kb_check.py`
result is recorded below once the `cloudlib.agentDebugAdvanced` scenario lands (12 cites it).
