# Review — 12-agent-jvm-eval.md

Created: 2026-10-10 (author: main agent, branch `agent-tools`) alongside the advanced-debugging
layer — conditional and logging breakpoints, exception breakpoints, and the two-tier `/debug/eval`
expression evaluator (interpreter over JDI mirrors, javac snippet injection for lambdas).

## Counts

| Measure | Value |
| --- | --- |
| `File.java:line` references | 18 |
| distinct source files cited | 11 |
| `scenario:<name>` tokens | 1 (`cloudlib.agentDebugAdvanced`) |
| sections | title + When-to-read + 6 parts, same layout as 09/11 |
| API table columns | 3 (`Signature` / `Purpose` / `Contract`) |
| bytes at review | 6798 (limit 8192) |
| CJK characters | 0 |

## Anchor evidence

Every line reference sed-verified against `src/uitestMod/java/dev/vfyjxf/cloudlib/uitest/agent/` on
2026-10-10: `EvalEngine.java:47,69` (evaluate entry, lambda detection), `EvalSnippetCompiler.java:71,100`
(eval entry, snippet-class cache), `FrameBindings.java:78` (bind), `InMemoryCompiler.java:109`
(classpath assembly javadoc), `TypeSignatures.java:18` (toSource), `BreakpointGate.java:56,86`
(decide, isFalse), `HeldThreads.java:32` (pick), `ClassGlob.java:32` (jdiPattern),
`DebugProbes.java:210` (addException), `DebugSession.java:278,316,490,644` (eval, heldThread,
ExceptionEvent branch, exceptionExtra), `AgentHttpServer.java:346,372,382,389,394` (the five routes).
`EvalOutcome.java` is named without a line — the record's shape is the fact, not a member.

## Judgment calls

- The tier boundary is stated as semantics, not mechanics: tier 1 ignores Java access control (JDI
  mirrors), tier 2 obeys bytecode access rules (real javac output in a foreign runtime package) —
  that asymmetry is the single fact a caller most often gets wrong, so it anchors the mental model
  and one pitfall each.
- The lambda claim ("works where IDE evaluators fumble") is substantiated inside the topic by the
  invokedynamic/bootstrap sentence plus the `TypeSignatures` generic-signature pitfall, not left as
  marketing in the when-to-read line.
- Classpath assembly (`InMemoryCompiler.java:109`) names all three sources including the `union:`
  URL detail because that is the failure mode a real-game run would hit first; the scenario is
  expected to prove it end-to-end.
- `kb_check.py` result is recorded in the `_index.md` addendum for this batch (the topic cites
  `scenario:cloudlib.agentDebugAdvanced`, which only resolves once the scenario lands).


## Addendum 2026-10-11 — compiler-tier parameter passing corrected

Real-client evidence (scenario `cloudlib.agentDebugAdvanced`, step 16) showed the pitfall line
overstating what the snippet signature carries: the JDWP backend refuses `invokeMethod` on a class
defined by a custom loader whenever a reference parameter type is not loaded in the target VM — it
reports `ClassNotLoadedException` even for `java.util.List`. The generated signature now declares
every *reference* parameter as `java.lang.Object` (renamed `__ref_<name>`) and the method body opens
by casting it back to the declared type; primitives keep their declared types. The line was
rewritten to say that, and to keep the original fact (the local keeps its generic signature, so
lambda parameter inference is unaffected) explicit. Verified by
`./gradlew runClientTests -PclTest=cloudlib.agentDebugAdvanced`: 42/42 checks, tier `compiler`,
`value: 2`. `kb_check.py`: PASS, 0 failures, 1 pre-existing warning (`INVOKE_SINGLE_THREADED`).
Also found and fixed in the same run: the tier returned `{class: java.lang.Long, id: N}` for the
lambda's count, because the snippet method's `Object` return boxes every scalar and `ValueRenderer`
reports a boxed object by identity. The tier now reads the wrapper's `value` field (a field read,
no invocation) before rendering, so `/debug/eval` reports the value rather than the box. The topic's
tier-1/tier-2 pitfall line records that contract.

## Addendum 2026-10-11 — exception filtering is two-layer; anchors re-synced

**What.** The exception pitfall (`12-agent-jvm-eval.md:48`) said only "Exception probes arm immediately
(name-pattern filters need no loaded class)" — half the rule, and the misleading half. It now states
both layers: an *exact* class name that is already loaded becomes the VM's own
`createExceptionRequest(refType, …)` filter — subclasses included, `vmFiltered` set
(`DebugProbes.java:553,564`) — while a wildcard, or an exact name not yet loaded, leaves the request
unfiltered in the VM and is matched on the *thrown* exception's type name at the event through
`ClassGlob.matches` (`DebugSession.java:516`, `ClassGlob.java:50`). The bullet also records why a JDI
`addClassFilter` cannot do this job — it restricts the throw *location's* class, not the exception type
— and keeps the old facts with better anchors: arming needs no prepared class,
`SUSPEND_EVENT_THREAD` only (`DebugProbes.java:565`), `caught` from `catchLocation() != null`
(`DebugSession.java:753`). Re-anchored in the same pass: `DebugSession.java:278,316` → `299,337` (the
eval row pointed at `resume` and a `frame()` catch clause), `EvalSnippetCompiler.java:100` → `184`
(tier-2 row; `:100` is inside `compile`, the snippet-class cache is `snippetClass`) and `:100` → `62`
(the 64-snippet bound pitfall), `FrameBindings.java:78` → `83` (`:78` is the `BindException` ctor, not
`bind`) and → `157,199` in the access-rules pitfall (the two refusals that bullet names),
`InMemoryCompiler.java:109` → `130` (`assembleClasspath`, not the previous method's closing brace).
Line 43's `INVOKE_SINGLE_THREADED` lost its backticks, matching the sibling topic's style for JDI
constants (`09:51` writes `SUSPEND_EVENT_THREAD` bare).

**Why.** A caller could not predict from the old sentence whether a probe on `NullPointerException`
fires on a subclass, or whether a not-yet-loaded name still matches. The layers differ in exactly that
observable behaviour: VM-side filtering is by the exception *type* and includes subtypes, while
event-side filtering matches the thrown type's *name* with `ClassGlob`'s leading/trailing-`*` rules.
Read from the fixed sources: `arm(ExceptionProbe)` resolves `vm.classesByName` only when the glob
carries no `*`, sets `vmFiltered = exact != null`, and passes the reference type to
`createExceptionRequest`; `DebugSession.handle`'s ExceptionEvent branch asks
`probes.exceptionNameFilter` for the still-unfiltered glob and drops a non-match before `capture`, so a
filtered-out throw never costs a hit. This topic's anchors had drifted with the same-day
`DebugProbes`/`DebugSession`/`EvalSnippetCompiler` edits, which is why the unrelated stale anchors were
re-checked here too.

**Budget.** 7388 → 7880 bytes (limit 8192): the rewritten pitfall +491, `FrameBindings.java:157,199`
+4, `EvalSnippetCompiler.java:62` −1, unbackticked constant −2. The topic's own anchor count is
unchanged apart from those swaps. Gates: `python3 docs/kb-uitest/tools/kb_check.py` → `PASS — 12 topic
files, 0 failures, 0 warnings` (the pre-existing `INVOKE_SINGLE_THREADED` warning was cleared by the
backtick change, not by editing the checker).
