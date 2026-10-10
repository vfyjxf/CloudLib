# Review — 10-agent-debug-playbook.md

Audit pass: 2026-10-10 (validator: main agent, branch `agent-tools`). The playbook owns workflows,
not API: its route and mechanism claims were checked against topics 08/09 and the sources they
anchor; it carries no `File.java:line` anchors of its own by design (a fact has exactly one home —
the layer topics hold them).

## Counts

| Measure | Value |
| --- | --- |
| `File.java:line` references | 0 (delegated to 08/09) |
| `scenario:<name>` tokens | 1 (`cloudlib.agentDebug`) |
| sections (When-to-read + 7 parts) | 8, correct order |
| API table columns | 4 (decision table, not the 3-column signature table — deliberate) |
| bytes at review | 5646 (limit 8192) |
| CJK characters | 0 |

## Deliberate shape

- **Decision table instead of signature table.** The topic's job is choosing a layer, so the
  quick-reference table's columns are question / tool / cost / payoff. Every route it names is
  documented with anchors in 08 or 09; restating their contracts here would violate the one-home
  rule and the duplication budget.
- **Orchestration rules live in Contracts & pitfalls.** The main-agent briefing checklist and the
  subagent read-first rule are operational contracts, pinned there so the fixed section order keeps
  them findable. The workspace `.kimi-code/AGENTS.md` points future sessions at this file.
- **The cost claims were verified against the implementation**, not assumed: suspension policy in
  `DebugProbes` (`SUSPEND_EVENT_THREAD` hits, `SUSPEND_NONE` prepares), the per-hit snapshot in
  `DebugSession.capture`, the ring capacity in `DebugEventLog`, the equals-against-held-previous
  semantics and the field-beats-getter walk in `TickTracker`.

## Verdict

**trustworthy** — all routes named resolve in 08/09's tables, the one scenario token resolves,
0 CJK, 5646/8192 bytes, `kb_check.py` PASS 10 files / 0 failures / 0 warnings at writing.

## Addendum 2026-10-10 — the drill fixture and its first live exercise

- **What changed.** `DebugPracticeScreen` + `DebugPracticeOpener` (package `…agent.debug`) are a
  deliberate-bug fixture: `runAgentClient -PclPractice=true` swaps the menu for a screen whose
  counter text never advances though the design says it should. The opener handles both the title
  screen and the accessibility onboarding a fresh game directory shows first. The See-also list
  names the fixture; the mechanism is deliberately not documented anywhere a debugging subagent
  might read.
- **The drill.** A fresh deepseek subagent was handed the symptom only ("the counter text stays at
  Count: 0") plus this playbook. In 97 seconds it escalated L1→L4 exactly as the topic prescribes:
  tree/export excluded the CloudLib widget layer (a vanilla screen is not a scene), three fieldOnly
  trackers split the mutating field from the frozen ones, a modify-watchpoint proved the displayed
  field had no writer after init while the label writer kept writing the constant, and a method
  breakpoint proved the refresh method ran every tick. Root cause, evidence chain and a (correct,
  unapplied) fix proposal in the report; all probes and trackers removed, session detached.
- **Process findings.** None requiring tool changes. The fixture's class-level javadoc states the
  defect is intentional; the subagent honoured it and flagged the stale comment-per-second wording
  as a secondary observation instead of patching.
- **Budget.** 5890/8192 bytes; `kb_check.py` PASS, 0 failures, 0 warnings.

## Addendum 2026-10-10 — the playbook goes scoped

- **What changed.** The playbook's flows now open a scope first and carry `scope`/`token` on every
  call; the cleanup step closes the scope instead of naked detach; the orchestration contract
  tells the main agent to hand each subagent its own scope. "One JVM, many debuggers" replaces the
  old single-tenant wording: the attach refcount and per-scope event filtering are what make a
  main agent plus subagents safe on one dev client.
- **Why.** Scopes (see the 09 addendum of the same date) turned the debugger from a
  last-one-detaches-wins resource into isolated lanes; a playbook written before scopes would
  teach subagents to stomp on each other's probes.
- **Budget.** 10 stays within its 8192 budget after the rewrite; `kb_check.py` PASS recorded with
  09 above.

## Addendum 2026-10-10 — the dataflow layer joins the escalation

- **What changed.** The mental model's "four observation layers" became five: the dataflow layer
  (net taps, the expose session view and change ring, UI snapshot diff) slots in between static
  shape and sampled values, and the escalation order is now look, trace the flow, sample, watch,
  stop. Three rows joined the question table (did the payload land, is the subscription live and
  what did it receive, did the UI change between two moments), and one pitfall states the rule the
  layer exists for: a "stale UI" question is a dataflow question first, and a JVM layer earns its
  cost only when the value arrived but nothing rendered.
- **Why.** The new namespaces (topic 11, same date) answer the two questions the tracker layer used
  to be abused for — "did the packet reach the client" and "did the UI actually change" — without a
  debug session, so the playbook had to route those questions away from `/debug/*` or subagents
  would keep paying JDI prices for wire-grade answers.
- **Budget.** 10: 6463 → 7460/8192 (`wc -c`). `kb_check.py` PASS, 11 topic files, 0 failures,
  0 warnings.

## Addendum 2026-10-10 — the advanced breakpoints join the escalation

- **What.** Four rows joined the question table immediately after the breakpoint row: a condition
  when a breakpoint fires too often, a logging hit when stopping costs too much, an exception
  breakpoint when the question is "who throws", and `/debug/eval` when a parked frame must answer a
  computed question (with the lambda note). The escalation order itself did not change.
- **Why.** The advanced layer (topic 12) exists so subagents stop re-deriving filters by hand —
  without table rows the playbook would still route "fires too often" to manual resume loops.
- **Budget.** 10: 7460 → 8003/8192 (`wc -c`). `kb_check.py` result recorded in the `_index.md`
  addendum for this batch.
