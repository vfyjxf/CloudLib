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

---

## Addendum 2026-10-10 — AgentScopes promotion, shared registry, reap listeners (data-flow groundwork)

**Change.** The scope registry left the debug namespace and became shared agent infrastructure.

- `DebugScopes` (`uitest.agent.debug`) -> **`AgentScopes`** (`uitest.agent`), public, with its nested
  record renamed `DebugScope` -> `AgentScopes.Scope`. `DebugServiceImpl` no longer owns the registry;
  it reads the process-wide instance from `AgentServices.scopes()` (`AgentServices.java:26,68`).
- **Reap listeners.** `AgentScopes.addReapListener(ReapListener)` with
  `void onScopeReaped(int scopeId)`. `close(int,String)` and `expireAll()` remove the scope under the
  registry lock, then call every listener **after releasing it** — so a listener may take its own
  namespace's locks (the deadlock the in-lock cleanup invited), and a listener that throws is caught
  and logged so one broken namespace cannot stop the reap for the others.
- **The debugger's cleanup is now a listener.** `DebugServiceImpl` registers `this::onScopeReaped` in
  its constructor; that callback deletes the scope's probes, clears its trackers and drops its attach
  hold. `closeScope` still answers the same `{probesRemoved, trackersRemoved, attachReleased}` — the
  counts travel from the listener back to the closing thread through a `ThreadLocal<ReapSummary>`,
  because the listener runs synchronously on that thread and a per-instance field would race two
  handler threads closing two scopes at once. `onClientTick` now just calls `scopes.expireAll()`.
- **Route registration opened (same change).** `AgentHttpServer.Route`/`ServiceCall`/`BadRequest` and
  `route`/`routeDirect` plus the parameter readers (`requireJsonObject`, `require*Field`,
  `optional*Field`, `requireInt`, `optionalInt`, `optionalDouble`, `optionalBool`, `requireLong`,
  `optionalLong`, `requireString`) are `public static` now, so a future `NetRoutes.register()` can add
  a namespace without editing `AgentHttpServer`. The static block carries a comment marking that spot.

**Anchors re-verified** (the registry moved and `DebugServiceImpl` grew). Old -> new:

- `DebugScopes.java:65,105` -> `AgentScopes.java:81,125` (open / close); `:43,85` -> `:55,101`
  (defaultScope / validate); `:46,49,125` -> `:58,61,150,189` (ttl constants / expireAll /
  addReapListener).
- `DebugServiceImpl.java:95,106,125` -> `:125,136,155` (openScope / closeScope / scopes);
  `:148,194,225` -> `:178,224,255` (attach / detach / status); `:320` -> `:350` (frames);
  `:59,62,491` -> `:74,80,522` (launchGuidance / notAttached / missingModules); `:81,194` ->
  `:178,224`; `:386,419` -> `:416,419,445` (+ the reap listener).
- `AgentServices.java:26,51` -> `:60,68` (the seams moved when the shared registry was declared first —
  it must exist before the `ServiceLoader` seams, because a seam constructor registers a listener on it).
- `AgentHttpServer.java:276` -> `:290` (registerDebug) and `:371` -> `:385` (`/debug/track`), both
  pushed down by the public `Route` documentation and the registration-point comment.

**Test coverage.** `DebugScopeIsolationTest` 13 -> 16 tests: the registry rename, plus three new ones
for the listener contract — a listener hears both the close and the TTL harvest; a throwing listener
does not stop the others or the close; and a listener runs with the registry lock released (proved by
blocking inside the callback while another thread reads `list()`). The scope tests that go through
`DebugServiceImpl` now share the process-wide registry, so an `@AfterEach` empties it.

**Budget.** 09: 8183 -> **8169**/8192 (`wc -c`). The 14-byte net drop paid for one new fact — reap
listeners fire outside the lock and catch listener failures — while the same facts moved to tighter
wording ("A probe is PENDING until its class prepares", "the rest of the surface stays up",
"Every route also takes optional `scope`/`token`; omitting both = default scope 0"). `kb_check.py`
PASS, 0 failures, 0 warnings; the removed backticked `DebugScopes` was the only warning (now
`AgentScopes`, declared in the harness root). 08 was left alone: nothing in it became false and it has
3 bytes of headroom.

## Addendum 2026-10-10 — pointer to the twelfth topic, byte swap only

- **What.** The See-also block gained a pointer to `12-agent-jvm-eval.md` (condition/log/exception
  breakpoints, `/debug/eval`); four pitfall bullets and the two existing See-also lines were
  compressed to pay for it. No fact was removed — the compressions only dropped connective phrasing
  ("is released" → "releases", "the sequence" → "it", "held previous sample" → "previous sample",
  "rather than null" kept, connective commas → semicolons/parentheses).
- **Why.** The new breakpoint parameters and the eval surface live in 12; a reader who stops at 09
  would not know conditions, logging hits, exception probes or `/debug/eval` exist. 09 had 23 bytes
  of headroom, so the pointer was funded by compression rather than a rewrite.
- **Budget.** 09: 8169 → 8190/8192 (`wc -c`). `kb_check.py` result recorded in the `_index.md`
  addendum for this batch.
