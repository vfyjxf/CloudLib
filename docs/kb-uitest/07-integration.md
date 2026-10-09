# Integration, build wiring and the consumer side

> When-to-read: wiring the harness into a repo or CI, adding a downstream scenario mod, or asking where artifacts and isolation gates live.

## Mental model

The harness is a dev-only mod of its own, `cloudlibuitest`, built from three CloudLib source sets and never shipped. A run reaches it two ways: CloudLib declares the mod and hangs its source sets off it; a consumer (Nimbus) stages the published `cloudlib-uitest` jar into the run's game-directory `mods/` folder, where FML discovers it. Every script is gated on `-PclTest`/`-PMpTest`, so an ordinary build is untouched; each repo's `check` fails if the instrumentation leaks into the jar, a plain run, or the wrong mod set. Scenarios are annotated classes in a mod the run already loads — CloudLib's in `src/uitest`, Nimbus's demo-free ones in `nimbusuitest`, its demo-driven ones in `nimbusdev` (no harness run loads those) — so a consumer adds one without touching the harness.

## Packages & imports

- `dev.vfyjxf.cloudlib.uitest` — `ScenarioRegistry` (the annotation scan) and `UiTestConstants` (the mod id).
- `dev.vfyjxf.cloudlib.uitest.support` — `UiTestOverlayPlugin`, the harness's one overlay probe.
- `dev.vfyjxf.cloudlib.uitest.api` / `.engine` / `.mp` / `.gametest` — what scenarios and the entry points compile against (docs 02, 06).
- `dev.vfyjxf.nimbus.dev.uitest` — the demo-driven scenarios plus `UiTestSupport` / `EmbodiedSupport` (the `nimbusdev` mod); `dev.vfyjxf.nimbus.uitest` — the demo-free ones (`nimbusuitest`, outside this checker's roots).
- Library-side imports live in `../../docs/kb/_index.md`.

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `UiTestConstants.modId` | the harness mod's id | `"cloudlibuitest"`; the frame pump needs it, so it sits in the engine set the entry set depends on (`UiTestConstants.java:13,6`) |
| `ScenarioRegistry.scan()` / `names()` / `Entry.define(ScenarioBuilder)` | finding and running scenarios | scans each loaded mod and reads the annotation off the loaded class, so defaults survive; sorted, first wins; `define` needs a public no-arg ctor + `public void define(ScenarioBuilder)` (`ScenarioRegistry.java:89,114,126,97,68,70`) |
| `CloudLibUiTest(Dist)` / `MPServerBootstrap()` | the mod's two entry points | the client constructor registers the command only when `dist.isClient()` (`CloudLibUiTest.java:27,30`); the server one is `@Mod(dist = DEDICATED_SERVER)`, inert unless `-Dcloudlib.mptest.role=server` (`MPServerBootstrap.java:25,30`) |
| `CloudLibUiTestCommands.register(...)` | in-game entry point | dev-only guard; `list` prints the registry, `run` takes a greedy selection (`CloudLibUiTestCommands.java:34,39,45,51`) |
| `UiTestOverlayPlugin.registerOverlay(OverlayRegister)` | the one vanilla-screen probe | refuses every screen but chat; id `cloudlibuitest:probe`, key `cloudlib.uitest.overlayProbe`, 40×20 (`UiTestOverlayPlugin.java:59,61,42,45,48,51`) |
| `RunConfig.requested()` / `interactive(String)` | master switch and manual run | true only with `-Dcloudlib.uitest.run` or `-Dcloudlib.mptest.role` (`RunConfig.java:117,37,40`); `interactive` is keep-open and never creates a world (`:151`) |
| `RunConfig.outDir()` layout | where artifacts land | `<outDir>/{report.json,report.txt,junit.xml}` (`ReportWriter.java:25,28,31`), captures in `<outDir>/screenshots/<scenario>/` (`FrameCapturePipeline.java:38`); the MP merge adds `server/` and `client<Role>/` (`MpTestOrchestrator.java:150`) |
| `UiTestSupport.placeMachine` / `awaitFacePanel` / `awaitMachinePanels` / `aimAt` | the consumer scene | pad at y=4, machine two blocks north (`UiTestSupport.java:317,55,61`); face waits on the face panel alone, the machine helper adds the docked tag (`:351,329`); `aimAt(builder,key)` corrects off the live projection and waits for the camera (`:198,218`) |
| `UiTestSupport.contentLines` / `contentShowsText` | presenter output | walks the widget the content factory produced, so a served value must reach the presenter, not just the engine (`UiTestSupport.java:284,270,255`) |
| `EmbodiedSupport.track(TestContext,Vec3)` | per-frame camera correction | mouse-look path via `turnBy`, interpolated eye position, stops inside 1.5° (`EmbodiedSupport.java:82,103,41`) |
| gradle surfaces | how a run starts | CloudLib owns `runClientTests`/`runMpTest`/`runGameTestServer` (`build.gradle:80`) plus the dev-only `runAgentClient` client in `runs/agent` (`-PclAgentPort`; loads the harness mod) (`build.gradle:103,105,107,153,157`); `verifyUiTest`/`verifyMpTest` fail closed on `report.json` (`gradle/cloudlib-uitest.gradle:212`, `gradle/cloudlib-mptest.gradle:146`) |

## Minimal example

```java
@ClientScenario(name = "nimbus.presenterContent", group = "nimbus", tags = {"nimbus"})
public final class PresenterContentScenario {
    public void define(ScenarioBuilder build) {
        UiTestSupport.placeMachine(build);
        UiTestSupport.awaitFacePanel(build);
        build.check("the face renders the served count", () ->
                UiTestSupport.contentShowsText(UiTestSupport.faceKey, "count"));
    }
}
```

Drawn from `scenario:nimbus.presenterContent`, `scenario:nimbus.panelFromSource`, `scenario:cloudlib.commandSurface`, `scenario:nimbus.chatCommand`, and the MP pair `scenario:cloudlib.mpSmoke` / `scenario:nimbus.syncedPanel`.

## Contracts & pitfalls

- Never let a harness class reach the shipped jar: `verifyHarnessIsolation` fails on any `dev/vfyjxf/cloudlib/uitest/` or `mixin/uitest/` entry, a missing `cloudlib.mixins.json`, or any `uitest` mention in it (`gradle/cloudlib-uitest.gradle:245,257,263,269`); `check` depends on that task (`:280`).
- Never put the harness on a consumer's runtime classpath: Nimbus declares it `devCompileOnly`/`uitestCompileOnly` (`../NimbusProjection/build.gradle:240-241`) and stages the jar into `runs/<run>/mods`, deleting stale jars first (`../NimbusProjection/gradle/cloudlib-uitest.gradle:84,99`); `verifyRunIsolation` asserts each harness run loads exactly `nimbus,nimbusuitest` and no plain run stages it (`../NimbusProjection/build.gradle:327,375`).
- Never ship demo/dev classes: `verifyJarPurity` fails the published jar on any `demo/`, `dev/`, `uitest/`, `content/perf/` or `content/admin/` class (`../NimbusProjection/build.gradle:397,401`); `build` depends on it (`:422`).
- A run without its property does nothing: the consumer's `runClientTests` minus `-PclTest` boots the harness mod and runs nothing (`../NimbusProjection/gradle/cloudlib-uitest.gradle:228,231`), and a missing report is itself the failure (`gradle/cloudlib-uitest.gradle:160,162`).
- Never combine `-PclTestHeadless` with `-PclTestInputMode=REAL`: the solo harness script in each repo rejects it at configuration time (`gradle/cloudlib-uitest.gradle:39`).
- Never assume `runGameTestServer` exists downstream: CloudLib declares the run and enables both namespaces (`build.gradle:80,84`); Nimbus declares none (`../NimbusProjection/.github/workflows/client-tests.yml:150`).
- Never forget the consumer CI prerequisites: Nimbus checks CloudLib out as a sibling and publishes the harness to mavenLocal first (`../NimbusProjection/.github/workflows/client-tests.yml:58,79`); both templates are `workflow_dispatch` only and use Xvfb; only CloudLib's excludes the golden scenario (`.github/workflows/client-tests.yml:36,69,70`).

## See also

- Wiring: `gradle/cloudlib-uitest.gradle`, `gradle/cloudlib-mptest.gradle`, `build.gradle`; consumer `../NimbusProjection/gradle/`, `../NimbusProjection/build.gradle`.
- [01-engine-sessions.md](01-engine-sessions.md) runs · [02-scenario-dsl.md](02-scenario-dsl.md) DSL · [03-ui-input.md](03-ui-input.md) input · [04-embodiment.md](04-embodiment.md) embodiment · [05-capture-export.md](05-capture-export.md) captures · [06-mp-harness.md](06-mp-harness.md) MP.
- Library KB `../../docs/kb/_index.md` · Nimbus KB `../../../NimbusProjection/docs/kb/_index.md` · consumer scenarios `../../../NimbusProjection/src/uitest/java/dev/vfyjxf/nimbus/uitest/` (demo-free) and `../../../NimbusProjection/src/dev/java/dev/vfyjxf/nimbus/dev/uitest/` (demo-driven, `nimbusdev`).
