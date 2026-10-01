# Multi-process test harness

> When-to-read: you are writing or debugging a multi-process scenario — a dedicated server plus N clients walking one segment list in lockstep — or reading a merged MP report.

## Mental model

A run is one Gradle child per process (a dedicated server, then one client per role) plus a bare-JVM orchestrator hosting a `Hub`. Every process scans the same `@MpScenario` classes, calls `configure` and `define`, and walks the identical ordered segment list — which is why `define` must be deterministic and must run on the dedicated dist too. A segment is owned by exactly one kind of process; everybody else parks on a barrier keyed `(scenario, segment index, reporter role)`, polling the hub's mirror frame by frame, never a blocking wait. Cross-process reads are two-frame probe round trips: `sync` compares canonical Gson JSON to convergence, `fetch` stores the answer in the client's scratch state. Each process writes its own `report.json`; `ReportMerge` unions them, stamping the owning role on every step.

## Packages & imports

- `dev.vfyjxf.cloudlib.uitest.mp` — scenario API *and* the Minecraft-free control layer (`MpMessages`, `MpHubClient`, `Hub`, `MpTestOrchestrator`, `ReportMerge`, `ChildBuilds`); the orchestrator loads the latter, so it must stay Minecraft-free.
- `dev.vfyjxf.cloudlib.uitest.api` — the solo DSL a client block reuses (`ScenarioBuilder`, `TestContext`, `Status`, `RunConfig`).
- `dev.vfyjxf.cloudlib.uitest.gametest` — server-side game tests plus `TestViewer`.
- `dev.vfyjxf.nimbus.dev.uitest` — the consumer's demo-driven MP scenario; `dev.vfyjxf.nimbus.uitest` — the demo-free one (`../NimbusProjection/src/uitest/java`, outside the roots).

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `@MpScenario(name, tags = {}, group = "")` | marks a scenario class | public no-arg ctor + public `configure(MpScenarioOptions)`/`define(MpScenarioBuilder)`; both run in every process, deterministic (`MpScenario.java:15,28`) |
| `MpScenarioOptions.clients(String...)`, `scenarioTimeoutMs(int)` | roles + budget | mutable, `clients` replaces; default 300_000 ms, and the barrier budget too (`MpScenarioOptions.java:17,24,45`) |
| `server(String, Consumer<MpServerContext>)` | one server segment | runs once, on the server thread (`MpScenarioBuilder.java:53`) |
| `serverWaitUntil(String[, int timeoutMs], Predicate<MpServerContext>)` | server polls a condition | re-checked every tick; 30_000 ms default (`MpScenarioBuilder.java:64`; `MPServerRunner.java:60`) |
| `client(String role, Consumer<ScenarioBuilder>)`, `client(role, description, block)`, `allClients(...)` | client segments | an unknown role throws at define (`MpScenarioBuilder.java:74,81,88,221`) |
| `sync(description, role, Function<MpServerContext,Object>, Supplier<Object>)`, `syncAll(...)` | convergence compare | canonical Gson **string** equality, retried to budget (`MpScenarioBuilder.java:106,118`) |
| `fetch(stateKey, description, Class<?> valueType, getter)`, `fetchOn(role?, ...)` | store the server's value in client state | use `Double.class` for anything numeric (`MpScenarioBuilder.java:135,138,148`) |
| `teardownServer/teardownClient/teardownAllClients` | cleanup | runs aborted-or-not; its own failure never changes the verdict (`MpScenarioBuilder.java:170`; `MPServerRunner.java:390`) |
| `MpServerContext.server()/overworld()/players()/player(role)/setBlock/scratch()/check*/log` | server body handle | `player(role)` throws when that username is absent (`MpServerContext.java:48,67,78,83,88`) |
| `MpScenarioRegistry.scan()/names()/plans(selection)` | registry | annotation scan, name-sorted, first wins (`MpScenarioRegistry.java:83,103,120`) |
| `MPClientSession.expand(plan, builder)` | segment list → solo steps | owned → steps + announce [+ barrier]; foreign → barrier (`MPClientSession.java:164,169`) |
| `MpHubClient.segmentStatus(scenario, index, role)`, `isRoleDead/Finished/isBegun/config` | progress mirror | polled per frame; never blocks (`MpHubClient.java:37,140,172,187,212,217`) |
| `MpMessages.statusKey(scenario, index, role)`, `toJson/value/fromJson` | barrier key, canonical JSON | key is `scenario#index#role` (`MpMessages.java:99,115,120`) |
| `MpMessages.done/error/aborted` | segment vocabulary | not `Status`: done, thrown, or never reached (`MpMessages.java:75,80,83,86`) |
| `MpRoles.usernameFor(role)` | profile name | ClTest + role, e.g. ClTestA (`MpRoles.java:16,21`) |
| `ReportMerge.merge(selection, parts, timedOut)`, `write(report, outDir)` | the judged report | missing part → synthetic error; timeout → at least HUNG (`ReportMerge.java:84,139,147`) |
| `TestViewer.join(helper)/standOn/walkAway/openTable` | mock server player | netty EmbeddedChannel, records payloads pre-encoder (`TestViewer.java:72,84,103,112,200`) |
| `MpTestOrchestrator.main` | run entry point | exit 0 PASS, 1 failed/unstartable, 2 server never ready (`MpTestOrchestrator.java:37,64`) |

## Minimal example

```java
@MpScenario(name = "demo.lockstep", group = "demo", tags = {"mp"})
public final class DemoLockstep {
    public void configure(MpScenarioOptions o) { o.clients("A", "B").scenarioTimeoutMs(120_000); }
    public void define(MpScenarioBuilder b) {
        b.server("place the marker", c -> c.setBlock(at, Blocks.GOLD_BLOCK.defaultBlockState()))
         .syncAll("both clients see it", c -> c.overworld().getBlockState(at).getBlock(),
                  () -> Minecraft.getInstance().level.getBlockState(at).getBlock())
         .fetch("serverSpawn", "the spawn", String.class, c -> c.overworld().getSharedSpawnPos().toShortString())
         .allClients("read the fetch back", cl -> cl.checkStatePresent("fetched", "serverSpawn"))
         .teardownServer("remove it", c -> c.setBlock(at, Blocks.AIR.defaultBlockState()));
    }
}
```

Drawn from `scenario:cloudlib.mpSmoke`, `scenario:cloudlib.mpSkipProof`, `scenario:nimbus.syncedPanel`.

## Contracts & pitfalls

- Never put a client-only type where the JVM resolves it while `define` runs — a lambda *erased signature* or class literal, even in a client-only lambda body. Only bodies are safe; the dedicated server loads the class to build the list (`MpScenarioBuilder.java:19-27`; `MpSkipProofScenario.java:32`).
- Must declare at least one segment, at least one role, and every role a segment names — `requireClient` throws at define (`MpScenarioBuilder.java:221`), the gate rejects the rest (`MpScenarioDistLoadingTest.java:59,64,85`).
- Must never block a step body: a barrier `context.repeat(...)`s frame by frame and a probe needs two frames (`MPClientSession.java:231,258`).
- Never `sync` a live float — it compares Gson strings; use `fetch`, and `Double.class` for any bare JSON number (`MpScenarioBuilder.java:97,135`).
- A soft check failure does not gate other processes; only a hard failure/throw announces ERROR and ABORTED for the unreached segments (`MPClientSession.java:133`; `MPServerRunner.java:364`).
- The server must drain, not stop: it keeps running until every client reported done or died, or clients fail on "return to in-game GUI during disconnection" (`MPServerRunner.java:48,194`).
- A client matching no scenario still joins and waits — the hub releases `begin` only once every launched role is in the world (`UITestRunner.java:562`; `Hub.java:250`).
- Never let a crashed role hide: a missing per-role `report.json` becomes a synthetic error scenario (`ReportMerge.java:37,91`).
- Child builds: nothing may be *added* to the environment, and GRADLE_USER_HOME must be removed (`ChildBuilds.java:20,70`).
- `-PMpTest=smoke` matches nothing: bare terms are exact scenario names, so use `tag:smoke` (`ScenarioSelection.java:82`).

## See also

- [01-engine-sessions.md](01-engine-sessions.md) frame pump, phases, watchdog · [02-scenario-dsl.md](02-scenario-dsl.md) the solo DSL a client block reuses · [05-capture-export.md](05-capture-export.md) captures and tree snapshots · [07-integration.md](07-integration.md) gradle wiring, `verifyMpTest`, CI, where reports land
- library KB `../../docs/kb/_index.md`; consumer KB `../../../NimbusProjection/docs/kb/_index.md`
