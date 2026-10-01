# Review — 04-embodiment.md

Audit pass: 2026-10-01 (validator VB). Every `File.java:line` anchor opened against source;
every signature and contract claim re-read at its anchor; scenario tokens checked against the
registry; byte budget, section order, table columns and cross-links re-measured.

## Counts

| Measure | Value |
| --- | --- |
| `File.java:line` references | 38 |
| individual cited lines | 93 |
| distinct source files cited | 16 |
| `scenario:<name>` tokens | 8 |
| sections (When-to-read + 7 parts) | 8, correct order |
| API table columns | 3 (`Signature` / `Purpose` / `Contract`) — 4 pipes on every row |
| bytes at review | 8094 (limit 8192) |
| CJK characters | 0 |

## Anchor evidence

All 93 cited lines are in range. 93/93 landed on the construct named by their claim, with one
exception fixed below. Spot checks of the load-bearing ones:

- `PlayerInput.java:86` → `void turnBy(float dYaw, float dPitch);`; `WorldPlayerInput.java:246,250,409,424`
  → `turnBy` body, the invert-Y read, the `getCinematicCameraEnabled()` refusal, `clampPitch`. Claim
  "exact inverse from the live sensitivity; invert-Y, pitch clamp; cinematic throws" holds.
- `WorldPlayerInput.java:263,274,302,332` → `sweepDeltaYaw`, `lookSweepFrames`, the `progress >= 1.0F`
  exact-last-write branch, `sweepProgress`. Claim "paced by `clientTick` + partial, last write exact"
  holds (`sweepClock()` at `:344-345` is the pacing source).
- `PlayerEmbodiment.java:54,59,66,71,80,89,96,104` → all five statics plus the `setMouseGrabbed(true)`
  write and both `MouseHandlerAccessor` casts. Claim "only its owner deactivates; `mouseGrabbed`
  written directly" holds.
- `RawInputGate` removed from this file's API table — see *Fixes*.
- `ScenarioBuilder.java:517,541,635,669,748` → `turn`, the two `lookSweep` overloads, `holdBind`,
  `jump`, `embody`. The minimal example's `lookSweep(Supplier<float[]>, int, StepBody)` resolves to
  the overload at `ScenarioBuilder.java:553`, and `StepKind.embodyRelease` exists at `StepKind.java:87`.
- Minimal-example vocabulary checked one call at a time against `ScenarioBuilder`:
  `teleportPlayer:237`, `yawPitch:247`, `action:187`, `turn:517`, `frames:773`, `check:856`,
  `holdBind:635`, `ticks:784`, `releaseBind:642`, `step:168`. `TestContext.check(String, boolean)`
  exists at `TestContext.java:348`.
- All 8 `scenario:` tokens (`cloudlib.embodiedPlayer`, `nimbus.lookSweep`, `nimbus.walkSweep`,
  `nimbus.walkApproach`, `nimbus.viewHeight`, `nimbus.worldClick`, `nimbus.inspectHold`,
  `nimbus.chatCommand`) are registered `@ClientScenario` names under the four roots.

## Fixes

1. **`CameraFrame.java:6,11` → `CameraFrame.java:10,12`** (byte-neutral). Line 6 was a blank javadoc
   continuation (`*`) and neither anchor landed on the named construct. Line 10 carries both halves
   of the claim — "un-interpolated `getYRot()/getXRot()` … a frame's drawn angle is `cameraYaw`" —
   and line 12 declares `rawYaw`. Claim, file and byte count otherwise untouched.
2. **One-fact-one-home with `03-ui-input.md`** (funded, −37 bytes). The `MouseHandlerAccessor` row
   restated the gate's internals that 03 owns: the `RawInputGate.runSynthetic` entry, the
   "depth counter, `finally`-balanced" clause and the `RawInputGate.java:64,74` anchors. Removed all
   three and pointed at 03 instead; the row now reads
   ``an `@Invoker` still runs the injected HEAD cancels, so wrap it in `runSynthetic` (the gate is [03-ui-input.md](03-ui-input.md)'s)``.
   The actionable advice stays in 04, the gate's own rule lives only in 03.

## Reported, not changed

- `ScenarioBuilder.java:511` anchors the `turn` javadoc's summary line rather than the timing
  sentence at `:513`. Read as the originating construct's own doc; left alone.
- `MpScenarioBuilder`-style line ranges do not occur here; every anchor is a single line or a
  comma list of single lines.

## Verdict

**trustworthy** — 38/38 anchors in range and on-construct after the one byte-neutral correction,
every signature and contract claim reproduced by source, all 8 scenario tokens registered, seven
sections in the fixed order, 3-column table, 8094/8192 bytes, 0 CJK, all cross-links resolve,
no contradiction found between a claim and source.
