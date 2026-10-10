# Agent JVM evaluation and advanced breakpoints

> When-to-read: conditional, logging or exception breakpoints, or evaluating an expression against a parked frame (`/debug/eval`) — including why lambdas work here when IDE evaluators fumble them.

## Mental model

Everything in this topic hangs off one fact: a breakpoint hit parks the hitting thread, and while it is parked the debugger can *compute* with the frame. Conditions and log templates reuse the hit's suspension for free; `/debug/eval` requires an explicitly held thread and keeps it held. Expression evaluation is two-tier: the **interpreter** walks the parsed AST against JDI mirrors (field reads and method invocations ignore Java access control — private members work), and the **compiler** wraps the expression in a generated class compiled by the JDK's own `javac`, so lambdas and method references run as real bytecode with a real invokedynamic bootstrap. A logging breakpoint never holds; a false condition records nothing; a broken condition fails open and says so on the event.

## Packages & imports

- `dev.vfyjxf.cloudlib.uitest.agent.eval` — the evaluator: `EvalEngine` (tier selection), `EvalOutcome`, `EvalInterpreter` (tier 1), `EvalSnippetCompiler`/`FrameBindings`/`EvalFrame`/`JdiEvalFrame`/`InMemoryCompiler`/`TypeSignatures`/`EvalClassLoader` (tier 2), `LogTemplate`.
- `dev.vfyjxf.cloudlib.uitest.agent.debug` — the breakpoint side: `ClassGlob`, `BreakpointGate`, `HeldThreads`, plus `DebugProbes`/`DebugSession` extensions (09-agent-jvm-debugger.md owns the rest of the package).

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `POST /debug/breakpoint {..., "condition"?, "log"?, "logHit"?}` | conditional / logging breakpoint | condition false → the hit vanishes; condition error → recorded with `conditionError`; `log` renders `{expr}` holes into `message` and never holds; echoes on create/list (`AgentHttpServer.java:346`, `BreakpointGate.java:56`) |
| `POST /debug/exception {"className":G, "caught"?, "uncaught"?, "hold"?}` | exception breakpoint | glob `com.foo.*` or bare substring (`*Foo*`); defaults caught=false, uncaught=true; answers `{id, className, caught, uncaught, hold, state}` (`AgentHttpServer.java:372`, `ClassGlob.java:32`, `DebugProbes.java:210`) |
| `POST /debug/exception/remove {"id":N}` · `GET /debug/exceptions` | lifecycle | same scope rules as breakpoints (`AgentHttpServer.java:382,389`) |
| `POST /debug/eval {"expression":E, "threadId"?, "frame"?, "allowInvoke"?, "compile"?}` | evaluate against a parked frame | needs a *held* thread (default: the caller's scope's most recent park); answers `{value, error, tier, threadId, frame}`; the thread stays held (`AgentHttpServer.java:394`, `DebugSession.java:299,337`, `HeldThreads.java:32`) |
| `EvalEngine.evaluate(frame, thread, source, allowInvoke, compile)` | tier selection | parses once; lambda or method reference (or `compile`) → tier 2, else tier 1 (`EvalEngine.java:47,69`) |
| `EvalOutcome(value, error, tier)` | the result record | an evaluation failure is data, not an HTTP error; `display()` degrades to `<eval error: ...>` for templates (`EvalOutcome.java`) |
| Tier 1 — `EvalInterpreter.eval(...)` | AST over JDI mirrors | literals, arithmetic/comparison/logic, ternary, casts, instanceof, array index/length, field chains (private included), method calls gated by `allowInvoke` |
| Tier 2 — `EvalSnippetCompiler.eval(...)` | javac snippet + JDI invoke | `FrameBindings.bind` rewrites free names to parameters; compiled class cached per expression+frame-class (`EvalSnippetCompiler.java:71,184`, `FrameBindings.java:83`) |

## Minimal example

```bash
BASE=http://127.0.0.1:8790
curl -s -X POST "$BASE/debug/breakpoint" -d '{"className":"com.foo.Hud","method":"render","hold":true,"scope":1,"token":"..."}'
# ...trigger it... the hit parks the render thread
curl -s -X POST "$BASE/debug/eval" -d '{"expression":"entries.stream().filter(e -> e.visible).count()","scope":1,"token":"..."}'
#   → {"value":3, "tier":"compiler"} — the lambda ran as real bytecode
curl -s -X POST "$BASE/debug/resume" -d '{"scope":1,"token":"..."}'
curl -s -X POST "$BASE/debug/exception" -d '{"className":"NullPointerException","scope":1,"token":"..."}'
```

`agenttools`: `agentDebugAdvanced` — scenario:cloudlib.agentDebugAdvanced.

## Contracts & pitfalls

- The interpreter never calls debuggee code unless `allowInvoke` is true; a gated call runs on the hitting thread with INVOKE_SINGLE_THREADED. Field reads are always allowed — they run no code. The compiler tier *always* invokes (the snippet itself is an invocation), so it ignores `allowInvoke`. Its generated method returns `java.lang.Object`, so a boxed scalar result is read out of the wrapper's `value` field before rendering: the caller of `/debug/eval` sees the number, not the box (`EvalSnippetCompiler.java:405`).
- Tier 2 plays by bytecode access rules: private *fields* are pre-captured by value through JDI (they work, but cannot be assigned to), while a method with no public overload is refused with a pointer at tier 1. `super`, anonymous frame classes and static frames using `this` are refused likewise (`FrameBindings.java:157,199`).
- Captured locals keep their generic signatures (`TypeSignatures.toSource`, `TypeSignatures.java:18`). Every *reference* parameter is declared `java.lang.Object` and cast back to the declared type in the snippet's prologue — the JDWP backend refuses a signature naming a reference type the VM has not loaded, a boot type such as `java.util.List` included — while a primitive parameter keeps its declared type. The prologue's local keeps the generic signature javac needs, so lambda parameter inference is unaffected. (`EvalSnippetCompiler.java:39,312`)
- The compiler's classpath is assembled from `legacyClassPath.file`, `java.class.path` and anchor classes' code-source URLs — the merged Minecraft artifact is found through its `union:` URL (`InMemoryCompiler.java:130`). A class the compiler cannot see is a compile diagnostic, quoted verbatim in the error.
- A condition or log hole evaluates while the hitting thread is suspended; a false condition releases it unrecorded. A logging hit never parks — `hold:true` is ignored when `log`/`logHit` is set (`BreakpointGate.java:56,86`).
- Exception probes arm at once — no prepared class — and suspend only the throwing thread (`DebugProbes.java:565`); the hit records `caught` from whether a catch location exists (`DebugSession.java:753`). Filtering is two-layer: an *exact* name already loaded becomes the VM's own exception-type filter — subclasses included, `vmFiltered` set (`DebugProbes.java:553,564`) — while a wildcard or an unloaded name leaves the request unfiltered in the VM and is matched on the *thrown* type's name at the event, before any capture costs a hit (`DebugSession.java:516`, `ClassGlob.java:50`). A JDI `addClassFilter` cannot do that job: it restricts the throw LOCATION's class, not the exception type.
- `/debug/eval` holds no lock you must release beyond the thread itself — forget to resume and the TTL reaper eventually collects the scope, which releases the park (09 owns scope lifecycle).
- The snippet class loader caches one loader per parent and up to 64 compiled expressions; a re-run of the same expression against the same class pays javac zero times (`EvalSnippetCompiler.java:62`).

## See also

- [09-agent-jvm-debugger.md](09-agent-jvm-debugger.md) attach/probes/scopes, the event ring and resume semantics · [10-agent-debug-playbook.md](10-agent-debug-playbook.md) when evaluation beats a tracker · [11-agent-dataflow.md](11-agent-dataflow.md) the cheaper layers to try first.
- MCP tools `cloudlib_debug_eval`, `cloudlib_debug_exception*`, and the breakpoint `condition`/`log`/`logHit` params: `tools/cloudlib-debug-mcp/README.md`.
