# Engine, phases, sessions and the report

> When-to-read: you need to know how a harness run boots and is clocked, how a selection becomes a phase machine plus a restart schedule, and where the verdict lands.

## Mental model

A run is a state machine riding the client's render loop: UITestBootstrap subscribes RenderFrameEvent.Post and, on the first frame where RunConfig.requested() is true, builds a UITestRunner. The frame is the clock — each frame services at most one queued capture and then at most one phase transition or step attempt, behind a re-entrancy guard, because world creation pumps the render loop from inside itself. The phase machine walks from the title screen through one throwaway `cltest_*` superflat world into a scenario queue, then writes the report; restarts are minimised by the three-tier Session schedule. Nothing sleeps or blocks: an unfinished step asks to repeat and is re-called next frame until its budget expires. A daemon watchdog turns a stalled client into a report and a halt rather than a hang.

## Packages & imports

- `dev.vfyjxf.cloudlib.uitest.engine` — UITestBootstrap, UITestRunner, WorldBootstrap, WorldRules, HarnessFactory.
- `dev.vfyjxf.cloudlib.uitest.engine.report` — RunReport, ScenarioReport, StepReport, Totals, Environment, ErrorInfo, ReportWriter, JUnitXmlWriter.
- `dev.vfyjxf.cloudlib.uitest` — ScenarioRegistry, UiTestConstants (`cloudlibuitest`).
- `dev.vfyjxf.cloudlib.uitest.api` — RunConfig, ScenarioSelection, Session, ScenarioOptions, Status, ErrorPolicy; the step DSL is [02-scenario-dsl.md](02-scenario-dsl.md).

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `RunConfig.requested()` | run switch | true only for `-Dcloudlib.uitest.run` or an MP role; otherwise the pump is inert (`RunConfig.java:117`) |
| `RunConfig.fromSystemProperties()` / `interactive(String)` / `forMultiProcess(MultiProcess)` | config | guiScale 2, watchdog 90 s, scenario 120 s, settle 60 ms, step 5 s; interactive is keep-open (`RunConfig.java:122,151,95`) |
| `ScenarioSelection.parse(String include, String exclude)` | selection | terms OR-ed, `exclude` subtracts, an empty include selects nothing (`ScenarioSelection.java:29,44`) |
| `ScenarioSelection.matches(String, Collection<String>, String, Class<?>)` | match | `all`/`*`, `tag:`, `group:`, `regex:`, `mod:`, else the exact name (`ScenarioSelection.java:68`) |
| `ScenarioRegistry.scan()` | discovery | loaded mods' annotations, sorted by name; the first registration of a name wins (`ScenarioRegistry.java:89,97`) |
| `UITestRunner.bootstrap()` / `runInteractive(String)` | start | from system properties, or keep-open against the loaded world; a second live run is refused (`UITestRunner.java:200,233`) |
| `UITestRunner.onFrame()` / `onTick()` | clock | one rendered frame, one game tick; a re-entrant frame is a no-op (`UITestRunner.java:297,318`) |
| `UITestRunner.startWatchdog()` | hang guard | daemon thread; after the budget it writes report.json + hang.txt and halts with 3 (`UITestRunner.java:323,1113`) |
| `Session.{shared,reenter,fresh}` / `fromString(String)` | tier | cheapest first; an unknown spelling falls back to shared (`Session.java:29,38,45,48`) |
| `ScenarioOptions.session()` / `withSession(Session)` | tier carrier | resolved from `@ClientScenario.session()`; default shared (`ScenarioOptions.java:102`; `ScenarioRegistry.java:145`) |
| `WorldBootstrap.worldName(String)` / `deleteStaleWorlds(src, keep)` / `createFreshLevel` / `rejoinLevel` | worlds | prefix `cltest_`, fixed seed, flat + creative + cheats; the sweep keeps this run's own saves (`WorldBootstrap.java:48,85,126,113`) |
| `WorldRules.pin(MinecraftServer)` | determinism | 13 suppressed commands plus a non-player wipe, on the server thread (`WorldRules.java:31,50,63`) |
| `Status.worst(Status, Status)` | roll-up | worse wins; order in [02-scenario-dsl.md](02-scenario-dsl.md) (`Status.java:52`) |
| `ReportWriter.write(RunReport, Path)`; `jsonFile`/`textFile`/`junitFile` | artifacts | report.json, report.txt, junit.xml; temp sibling then atomic move (`ReportWriter.java:40,126`) |
| `RunReport.sessionPlan()` / `sessionPlan(String)` | schedule record | one line, set before the first scenario (`RunReport.java:86,91`) |
| `JUnitXmlWriter.toXml(RunReport)` | CI shape | one testsuite per scenario, one testcase per step (`JUnitXmlWriter.java:22`) |

## Minimal example

```java
@ClientScenario(name = "cloudlib.sessionReenter", group = "session", tags = {"suite"},
    session = Session.reenter, timeoutMs = 30_000, scenarioTimeoutMs = 90_000)
public final class MyScenario {
    public void define(ScenarioBuilder build) {
        build.serverTicks(5).awaitClientChunk(0, 0)
                .check("the marker survived the rejoin", MyScenario::markerPresent);
    }

    static boolean markerPresent() { return SessionSharedScenario.markerPresent(); }
}
```

The annotation is the engine's whole scenario input — the tier that buys the restart, the budgets, the world requirement. Drawn from the schedule's proofs `scenario:cloudlib.sessionShared`, `scenario:cloudlib.sessionReenter` and `scenario:cloudlib.sessionFresh`, plus `scenario:cloudlib.bootSmoke`, the smallest world-needing run.

## Contracts & pitfalls

- Never expect two things in one frame: the pump rides RenderFrameEvent.Post rather than a screen event, one queued capture is serviced first and returns, and the phase/step machine runs only after the settle expires (`UITestBootstrap.java:54`; `UITestRunner.java:336,340`).
- Never sleep inside a step. An unfinished step calls `TestContext.repeat(String)` and is re-invoked next frame with no settle, erroring once its own `timeoutMs()` else the run's is spent (`UITestRunner.java:982,983`).
- Never stop the client from inside a frame event: finish() registers a shutdown hook that halts with 0 (pass) or 1 (failure), then calls `Minecraft.stop`; keepOpen skips both (`UITestRunner.java:854,860`).
- The rejoin must not use `Minecraft.disconnect` — a screen pauses the integrated server and that wait loop never ends — so the leave clears the screen, disconnects the level, then halts the server (`UITestRunner.java:757`).
- A reenter group is one leave-and-rejoin for the whole block and a fresh group is always one scenario; the schedule batches by tier, cheapest first, and the head group pays no transition because the run's first world already is its session (`UITestRunner.java:436,459,697,404`).
- A fresh world must get its own save, `<runId>_w<N>`, and the stale sweep must keep this run's saves: the world just left is still being flushed (`UITestRunner.java:728`; `WorldBootstrap.java:66`).
- A watchdog halt bypasses the shutdown hook on purpose — the hook would join the stuck threads — writing report.json and hang.txt, then halting with code 3 (`UITestRunner.java:1113`).
- A queued capture lands a frame after its step finished; the runner corrects the published report in place, and a flat-colour readback is flagged suspect (`UITestRunner.java:1160`; `StepReport.java:153`).
- Scenario isolation is the runner's job: it closes the container, clears the screen, then re-pins the scenario's guiScale and hideGui and resizes the display before the first step (`UITestRunner.java:870,878`).
- Phase budgets are hard bounds — 180 s to reach the title screen, 180 s for the world, 60 s to pin rules, 60 s to leave and rejoin — and any expiry is a fatal in the report (`UITestRunner.java:76,78,80,82`).
- Selection terms do not match by substring: `group:` compares the label exactly and `mod:` tests the class name for `.modId.`; an empty include matches nothing and is reported, never silently passed (`ScenarioSelection.java:44,79,80`; `UITestRunner.java:397`).

## See also

- [02-scenario-dsl.md](02-scenario-dsl.md) steps · [03-ui-input.md](03-ui-input.md) drivers · [05-capture-export.md](05-capture-export.md) the pipeline this engine drains · [06-mp-harness.md](06-mp-harness.md) the mp phases · [07-integration.md](07-integration.md) gradle and CI.
- Library API lives at `../../docs/kb/_index.md`; the consumer KB is `../../../NimbusProjection/docs/kb/_index.md`.
