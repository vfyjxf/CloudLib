# Review — 09-agent-jvm-debugger.md

Audit pass: 2026-10-10 (validator: main agent, branch `agent-tools`). Every `File.java:line`
anchor grepped against the implementation under `src/uitestMod/java/…/agent/` after the
`cloudlib.debug.jdwpPort` rename landed; the route semantics read off `DebugService`'s javadoc and
`DebugSession`/`DebugProbes`, not the plan.

## Counts

| Measure | Value |
| --- | --- |
| `File.java:line` references | 21 |
| distinct source files cited | 9 |
| `scenario:<name>` tokens | 1 (`cloudlib.agentDebug`) |
| sections (When-to-read + 7 parts) | 8, correct order |
| API table columns | 3 (`Signature` / `Purpose` / `Contract`) |
| bytes at review | 6986 (limit 8192) |
| CJK characters | 0 |

## Anchor evidence

- `DebugServiceImpl.java:45,48,76,103,115,133,182` → the `cloudlib.debug.jdwpPort` property (post-
  rename), `launchGuidance` (the `Agent_OnAttach` absence), `attach`, the `LinkageError` → INTERNAL
  guard, `detach`, `status`, `frames`.
- `DebugProbes.java:54,57,60,82,106,143,167,271,321` → the three probe states, both add/remove
  pairs, `SUSPEND_EVENT_THREAD` on hit requests, `SUSPEND_NONE` on the class-prepare request.
- `DebugSession.java:72,173,256,277,320,387,401` → `maxFrames`, `resume`, the hold gate on event-set
  release, watchpoint re-arm, `capture`, the `AbsentInformationException` locals guard,
  `watchpointExtra`.
- `DebugEventLog.java:40,43,96,130` → capacity 500, page clamp, the cursor `page`, `clear` keeping
  the sequence.
- `TickTracker.java:60,83,119,169,202` → registration-time evaluation, remove, the equals-against-
  held-previous comparison, the four roots, field-beats-getter path steps.
- `AgentHttpServer.java:274,315` → `registerDebug`, the one hopped route (`/debug/track`).
- `AgentServices.java:26,51` → the seam registration and accessor.
- `cloudlib-uitest.gradle:136,138,139` / `build.gradle:112,114,115` → the `--add-modules`,
  `-agentlib:jdwp` and `cloudlib.debug.jdwpPort` wiring in both runs.

## Deliberate shape

- **No envelope restatement.** The table opens by delegating envelope/error-code/transport facts to
  08; the debug topic owns only the `/debug` namespace and the launch wiring.
- **Deviation record.** Two of the implementer's spec deviations are load-bearing and are documented
  as contracts: JDWP can only start with the JVM (this JDK's libjdwp has no `Agent_OnAttach`), and
  the debug routes run on the handler thread because a hop deadlocks `/debug/resume` against a held
  client thread.
- **Correction folded in.** The tracker's "mutable value seen as a change" claim was wrong (a same-
  reference mutation compares equal to itself); both the source javadoc and this topic state the
  real rule.

## Verdict

**trustworthy** — anchors verified post-rename, wire shapes read off the writers, 6986/8192 bytes,
0 CJK; `kb_check.py` verdict recorded in the 08 addendum covering the same change.

## Addendum 2026-10-10 — fieldOnly trackers and deltaMs

- **What changed.** `/debug/track` gained `fieldOnly` (default false): the path walk stops at
  declared fields and refuses the getter fallback, so a tracked read can never run debuggee code;
  registration of a getter-only path under `fieldOnly` is the same ok:false BAD_REQUEST as any
  unresolvable path. A tracker's change events after its first now carry `deltaMs`, the wall-clock
  milliseconds since that tracker's previous change — wall clock, not game ticks, because a
  no-world run freezes the game-time stamp and a tick delta would read zero forever.
- **Anchors re-verified.** `TickTracker.java` shifted under the edit: add 73, remove 96, onTick
  132, resolve 189, step 223, the `deltaMs` write at 152, the `fieldOnly` descriptor member at 166.
  The topic's track row, the in-place-mutation bullet and the screen-root bullet were re-anchored.
- **Coverage.** `cloudlib.agentDebug` grew from 18 to 22 checks: the `fieldOnly:true` registration
  on a field path, the getter-only path refused under `fieldOnly` and accepted without it, the
  first change carrying no `deltaMs`, the second carrying a positive one. Group `agenttools` 8/8
  scenarios, 107/107 checks; the MCP mock suite 54 tests.
- **Budget.** 7434/8192 bytes; `kb_check.py` PASS 10 files, 0 failures, 0 warnings (topic 10, the
  playbook, landed in the same change).

## Addendum 2026-10-10 — scopes: caller isolation, refcounted attach, TTL harvest

- **What changed.** Every `/debug` route takes an optional `scope`/`token` pair; `POST
  /debug/scope` opens a named scope (token shown exactly once), `POST /debug/scope/close` wipes
  its probes, trackers and attach hold, `GET /debug/scopes` is the tokenless aggregate view.
  Probe/tracker/event ownership is recorded and filtered per scope; foreign resources and bad
  tokens answer NOT_FOUND. Attach became a per-scope refcount over the one JDI session — the last
  detach disposes it, a later attach re-attaches the same port. Scope TTL (default 600s, 0 =
  never, ≤3600) is refreshed by any scoped call and harvested on the client tick.
- **Re-attach, measured not assumed.** A first draft of this change carried the claim "a JDWP
  listener serves one attach, ever" — inherited from a javadoc line, never measured. A pure-JDK
  experiment (jbr-21, dispose then re-attach the same listener) disproved it, and the scenario's
  final phase now pins the contract: after the last holder detaches, scope F attaches afresh, arms
  a method breakpoint, takes the hit with locals, and closes. `DebugSession`'s wrong javadoc was
  corrected in the same change.
- **Anchors re-verified.** The scope pass shifted every `/debug` anchor; all table rows and
  bullets were re-grepped (`DebugServiceImpl` attach 148 / detach 194 / status 225 / frames 320 /
  harvest 386,419; `DebugProbes` add 89 / states 60,63,66 / remove 122 / watch 175,199 / suspend
  353,403; `DebugSession` resume 205,216 / re-arm 351 / frames 418 / locals 430; `DebugEventLog`
  capacity 46 / page 107 / event 133; `TickTracker` add 78 / remove 102 / onTick 168 / deltaMs 189
  / resolve 225 / step 259). The launch-wiring anchor gained its `gradle/` prefix
  (`gradle/cloudlib-uitest.gradle:136,138,139`).
- **Latent defect caught.** The re-attach phase's port assertion (8791, outside the Integer cache)
  exposed 24 boxed-identity comparisons (`intMember(...) == Integer.valueOf(n)`) in the scenario;
  all now go through a value-comparing helper.
- **Coverage.** `cloudlib.agentDebugScopes` 30 → 38 checks (incl. the re-attach phase); group
  `agenttools` 9/9 scenarios, 145/145 checks; `./gradlew check` exit 0.
- **Budget.** 8183/8192 bytes; `kb_check.py` PASS, 0 failures, 0 warnings.
