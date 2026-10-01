# Capture, export and baselines

> When-to-read: you need a screenshot, an element crop, an in-world surface, a frame sequence, a timeline or a golden/tree baseline — how to queue it, where it lands, and how it is compared.

## Mental model

Screenshots are queued, never taken eagerly: the pipeline holds a queue the pump drains one request per frame, ahead of every phase and step, so an image shows the state its step produced and a later step may assert on the file. A readback is of a GL surface's colour texture, never the swap chain, so focus, occlusion and headlessness do not matter. A run writes PNGs under `screenshots/<scenario>/`, JSONL under `timeline/` and baselines under `golden/`, beside the report, echoing each write to a sink the report reads; that golden directory holds both kinds of baseline, images compared over two independent tolerances and trees diffed as JSON. Nothing here throws into a run — a capture that cannot be taken, cropped or written is logged and dropped.

## Packages & imports

- `dev.vfyjxf.cloudlib.uitest.capture` — implementations: `FrameCapture`, `FrameCapturePipeline`, `SurfaceCapture`, `FrameSequenceCapture`, `LayoutTimeline`, `GoldenImagesImpl`, `ImageDiff`, `TreeSnapshotsImpl`, `CaptureRequest`.
- `dev.vfyjxf.cloudlib.uitest.api` — the seam: `CapturePipeline`, `CaptureSink`, `GoldenImages`, `Timeline`, `TreeSnapshots`, `TreeDiff`; the builder steps that queue them belong to 02.
- `dev.vfyjxf.cloudlib.uitest.engine` — the one construction site: `HarnessFactory` builds `FrameCapturePipeline` and `GoldenImagesImpl` (`HarnessFactory.java:32,37`).

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `FrameCapture.grab()` · `grab(com.mojang.blaze3d.pipeline.RenderTarget)` | grab a frame | `null` without a client or target; a target grab carries the window's GUI scale (`FrameCapture.java:47,63`) |
| `FrameCapture.crop(api.math.Rect boundsGui, float padding)` | copy a GUI rectangle out | framebuffer pixels; `null` when the input misses the frame (`FrameCapture.java:116`) |
| `FrameCapture.isUniform(com.mojang.blaze3d.platform.NativeImage)` · `write(image, java.nio.file.Path)` | flat-colour probe, then the PNG | a 32-step grid, ≤1024 px; `write` creates parents and returns the suspect flag (`FrameCapture.java:135,177`) |
| `CapturePipeline.queueFull / queueElement / queueSurface / queueSequence(String, String, int, …)` | queue one capture | `queueElement` warns and skips a non-widget; a surface supplier resolves at service time (`FrameCapturePipeline.java:64,69,83,88`) |
| `CapturePipeline.serviceOne()` | drain at most one request | once per frame, before the steps (`UITestRunner.java:336`) |
| `CaptureSink.onCapture(String scenario, String kind, String label, int stepIndex, String path, boolean suspect)` | per written file | after a successful write only; the kind is the real one, not the guess (`CaptureSink.java:19`) |
| `SurfaceCapture.grab(Object surface)` · `grab(int colorTextureId, int width, int height)` | read any colour surface or texture | a target or a panel's own surface; an unrendered one yields `null` and is logged (`SurfaceCapture.java:36,61`) |
| `FrameSequenceCapture.frameLabel(String label, int frame)` | name a sequence frame | `<label>_%04d`, no step prefix, so one glob lists the run (`FrameSequenceCapture.java:45`) |
| `LayoutTimeline.record(String name, String blob)` | append one JSONL record | stamps frame index and millis; open, append and close per record, so a dead run keeps its tail (`LayoutTimeline.java:62`) |
| `GoldenImages.compare(String scenario, String label, java.nio.file.Path actualImage, double maxDifferingPercent, double maxMeanSquaredError, boolean updateGolden)` | baseline comparison | a failure string or `null`; records instead of comparing when updating (`GoldenImagesImpl.java:51`) |
| `ImageDiff.withinTolerance()` | do both tolerances hold | independent, pixel share AND mean squared error (`ImageDiff.java:26`) |
| `TreeSnapshots.compare(String scenario, api.ui.base.Scene scene)` | structural baseline | built from inspection info, so no rendering; a missing baseline compares equal (`TreeSnapshotsImpl.java:97`) |
| `TestContext.capturedImage(String label)` | the file a label was written to | throws while nothing is written yet (`TestContext.java:241`) |

## Minimal example

```java
@ClientScenario(name = "nimbus.renderExport", group = "inworld", tags = {"nimbus", "inworld", "export"})
public final class RenderExportScenario {
    public void define(ScenarioBuilder build) {
        build.screenshotSurface("pose_frame", () -> Minecraft.getInstance().getMainRenderTarget())
                .screenshotSurface("pose_surface", UiTestSupport::inworldSurface)
                .timelineRecord("pose", () -> UiTestSupport.describeDump(UiTestSupport.faceKey))
                .frames(4).checkCaptured("pose_frame").checkCaptured("pose_surface");
    }
}
```

Drawn from `scenario:nimbus.renderExport` (frame, in-world surface and timeline at one pose), `scenario:cloudlib.goldenImage` (an element crop, then `goldenImage(label, 0.0, 0.0)`), `scenario:nimbus.stability` (`screenshotSequence`, `checkCapturedSequence` and a 40-frame `timelineFrames`) and `scenario:cloudlib.widgetClick` (`assertTree` on a mounted scene).

## Contracts & pitfalls

- Never assert on a capture in the frame that queued it: the pump services one request and returns before the step machine (`UITestRunner.java:336`), so `screenshotSequence` expands to its own wait step (`ScenarioBuilder.java:1150`).
- An element crop is padded by `elementPaddingGui`, so the world behind the widget is inside the image; make the element opaque or full-screen when the baseline must be deterministic (`FrameCapture.java:28`).
- A capture may never take a run down: read, crop and write failures are caught, logged and dropped, each image closed by try-with-resources (`FrameCapturePipeline.java:146,171`).
- A missing baseline passes with a warning — no file under `<outDir>/golden` and no committed classpath resource — and the output directory is wiped before every run, so a baseline that has to bite must be committed under `uitest/golden` (`GoldenImagesImpl.java:30,63`).
- Recording is opt-in and rewrites rather than compares: `-Dcloudlib.uitest.updateGolden=true` reaches a step as `TestContext.updateGolden()`, and `assertTree` then records without also asserting (`RunConfig.java:139`; `ScenarioBuilder.java:1036`).
- A golden baseline is framebuffer-sized — pinned window size times the device-pixel ratio — so another display reports a size change, not a match (`GoldenImageScenario.java:30`; `GoldenImagesImpl.java:114`); CI excludes goldens for that reason (`07-integration.md`).
- A surface not yet rasterized — texture 0, or no size — writes no file and logs the skip, so `checkCaptured` on a surface holds only once the panel has rendered (`SurfaceCapture.java:43`).
- Tree routes are `<Type>#<index>` per node, or the widget key where there is one, disambiguated with `~n`; the change list is capped so one broken tree cannot flood a log (`TreeSnapshotsImpl.java:213`).
- Sequence frames carry no step prefix — label plus `%04d` — so `TestContext.sequenceFrameLabel` must stay in step with the capture side's `frameLabel`, or the ref and the file diverge (`TestContext.java:428`).
- Timeline and baseline writes swallow IO failures by design; a log that cannot be written is warned about, never fatal (`LayoutTimeline.java:80`).

## See also

- [01-engine-sessions.md](01-engine-sessions.md) — the pump that services the queue, and the report the sink feeds.
- [02-scenario-dsl.md](02-scenario-dsl.md) — the builder steps that queue captures, timelines and baselines.
- [07-integration.md](07-integration.md) — where artifacts land per repo, and the CI golden exclusion.
- [03-ui-input.md](03-ui-input.md) · [04-embodiment.md](04-embodiment.md) · [06-mp-harness.md](06-mp-harness.md) — the other halves of a run.
- Library KB `../../docs/kb/_index.md`; Nimbus `../../../NimbusProjection/docs/kb/_index.md` for the panel surface.
