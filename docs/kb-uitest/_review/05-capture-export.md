# Review — 05-capture-export.md

Audit pass: 2026-10-01 (validator VB). Every `File.java:line` anchor opened against source;
every signature and contract claim re-read at its anchor; scenario tokens checked against the
registry; byte budget, section order, table columns and cross-links re-measured.

## Counts

| Measure | Value |
| --- | --- |
| `File.java:line` references | 27 |
| individual cited lines | 36 |
| distinct source files cited | 15 |
| `scenario:<name>` tokens | 4 |
| sections (When-to-read + 7 parts) | 8, correct order |
| API table columns | 3 (`Signature` / `Purpose` / `Contract`) — 4 pipes on every row |
| bytes at review | 8123 (limit 8192) |
| CJK characters | 0 |

## Anchor evidence

All 36 cited lines are in range and on the construct their claim names. Spot checks:

- `GoldenImages.compare(String, String, Path, double, double, boolean)` matches the six-parameter
  declaration at `GoldenImagesImpl.java:51` exactly, including the `@Nullable String` return.
- `CapturePipeline.queueFull / queueElement / queueSurface / queueSequence` at
  `FrameCapturePipeline.java:64,69,83,88`; `queueElement`'s "warns and skips a non-widget" is the
  `logger.warn` branch at `:73-78`, and `queueSurface`'s "supplier resolves at service time" is
  `:156-157`.
- `UITestRunner.java:336` → `if (!pipeline.isEmpty()) {` inside `pump()`, returned before the phase
  switch. "the pump services one request and returns before the step machine" holds.
- `ScenarioBuilder.java:1150` → `frames(frames + 2);`, the wait step `screenshotSequence` declares
  (`:1144-1152`, javadoc at `:1140-1142`).
- `RunConfig.java:139` → `Boolean.parseBoolean(stringProperty("updateGolden", "false"))`, and
  `RunConfig.prefix` is `"cloudlib.uitest."` (`RunConfig.java:37`), so the documented
  `-Dcloudlib.uitest.updateGolden=true` spelling is right.
- "the output directory is wiped before every run" is corroborated twice: `GoldenImagesImpl`'s class
  javadoc (`:22`) and the real Gradle task `cloudlibCleanUiTestReport` deleting `clUiTestOutDir`
  (`gradle/cloudlib-uitest.gradle:148-152`).
- `TestContext.java:241` → `capturedImage`, which throws when `writtenCapture` returns null
  (`:241-248`); `TestContext.java:428` → `sequenceFrameLabel`, the api-side twin of
  `FrameSequenceCapture.frameLabel` (`FrameSequenceCapture.java:45`). "no step prefix" holds on both
  sides.
- All 4 `scenario:` tokens (`nimbus.renderExport`, `cloudlib.goldenImage`, `nimbus.stability`,
  `cloudlib.widgetClick`) are registered under the four roots.

## Fixes

1. **Minimal-example annotation corrected** (funded, +11 bytes). The skeleton claimed
   `@ClientScenario(name = "nimbus.renderExport", group = "inworld", tags = {"nimbus", "export"})`;
   the real annotation at `RenderExportScenario.java:33-39` declares
   `tags = {"nimbus", "inworld", "export"}`. The `inworld` tag was missing, which would send a reader
   working from the tag vocabulary to the wrong selection. Now verbatim for name, group and tags.
2. **`scenario:nimbus.stability` parenthesis made accurate** (funded, −4 bytes). It read
   "(`screenshotSequence`, `checkCapturedSequence` and `timelineFrames` over 40 frames)", but
   `StabilityScenario.java:39` sequences **8** frames while the 40 frames at `:40` are the timeline
   only. Reworded to "(`screenshotSequence`, `checkCapturedSequence` and a 40-frame `timelineFrames`)"
   so the count attaches to the step it belongs to.

## Reported, not changed

- The API table abbreviates two library types as `api.math.Rect` and `api.ui.base.Scene` rather than
  the fully qualified names while giving Minecraft types in full. Read as a deliberate
  disambiguation convention against harness-local names, applied consistently in the row set; left
  as written.
- Cross-file: `02-scenario-dsl.md:59` states this file's own rule ("Never assert on a capture in the
  frame that queued it: the pipeline writes one request per frame"). Captures are 05's home, so 02 is
  the restating side — **not fixed here**, because 02 belongs to another validator's file set. Flagged
  for the parent.

## Verdict

**trustworthy** — 27/27 anchors in range and on-construct, every signature matching source verbatim
(including the 6-parameter `compare`), all 4 scenario tokens registered, seven sections in the fixed
order, 3-column table, 8123/8192 bytes, 0 CJK, all cross-links resolve. One writer claim — the
`screenshotSequence` frame count in the stability parenthesis — was contradicted by source and has
been corrected, together with the mis-tagged example annotation.
