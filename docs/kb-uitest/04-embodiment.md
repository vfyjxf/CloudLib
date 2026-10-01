# Embodied player input

> When-to-read: you need scripted in-world input — camera turns and tick-paced sweeps, WASD/jump/sneak holds, hotbar keys, crosshair clicks — driven through vanilla's own mouse and keyboard bodies with no screen open.

## Mental model

In the world there is no screen to dispatch at, so an embodied gesture is written into the exact state vanilla turns with: the accumulated pointer deltas, the key mapping a bind is read from, or `MouseHandler.onPress`. An embodiment is one owner (`PlayerEmbodiment`) that answers window focus true, writes `mouseGrabbed` directly, and raises `RawInputGate`; `runSynthetic` is the only way scripted calls pass it. Turning is deferred one frame: `turnBy` writes a delta the next frame's pump consumes, while `lookSweep` spreads an absolute pose over game ticks and writes the clock's interpolated share every rendered frame. Holds outlive the step that starts them and are dropped by `releaseAll`; every reading is of what the engine drew or reported — never a mirror.

## Packages & imports

- `dev.vfyjxf.cloudlib.uitest.api` — `PlayerInput`, `CameraFrame`; `dev.vfyjxf.cloudlib.uitest.input` — `PlayerEmbodiment`, `PositionCorrections`, `RawInputGate` (drivers are [03-ui-input.md](03-ui-input.md)).
- `dev.vfyjxf.cloudlib.mixin.uitest` — `MouseHandlerAccessor`, `KeyboardHandlerAccessor`, `MinecraftMixin`, `InputConstantsMixin`, `ClientPacketListenerMixin`.
- `net.minecraft.client.Options` / `net.minecraft.client.KeyMapping` — the bind lookup a gesture takes.

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `PlayerInput.turnBy(float dYaw, float dPitch)` | turn by a delta | exact inverse from the live sensitivity; invert-Y, pitch clamp; cinematic throws (`PlayerInput.java:86`; `WorldPlayerInput.java:246,250,409,424`) |
| `PlayerInput.lookSweep(float, float, int durationTicks)` / `lookSweepFrames` | pan to a pose | paced by `clientTick` + partial, last write exact; the frames overload reads one frame as one tick (`PlayerInput.java:104,116`; `WorldPlayerInput.java:263,274,302,332`) |
| `PlayerInput.pressKey(int[, int])`, `holdKey`, `releaseKey`, `isHeld(int)`, `hotbarSlot(int)`, `typeText(String)` | keys, hotbar, text | real `keyPress`/`charTyped`; holds persist across ticks; slot outside `0..8` throws (`PlayerInput.java:45,72,75`; `WorldPlayerInput.java:103,182,200,210`) |
| `PlayerInput.pressBind(Function<Options, KeyMapping>)`, `holdBind`, `releaseBind` | press/hold a bind's key | resolved live from the client's options; unbound warns, holds `setDown` (`PlayerInput.java:63,66,69`; `WorldPlayerInput.java:124,130,146,161`) |
| `PlayerInput.attack()`, `useItem()`, `pickBlock()`, `mouseDown(int)`, `mouseUp(int)`, `scroll(double)` | crosshair clicks, wheel | real `onPress`/`onScroll`; mod routing sees them before startAttack/startUseItem (`PlayerInput.java:165,168,171,174,180`; `WorldPlayerInput.java:434,452,468`) |
| `PlayerInput.pumpTick()`, `pumpFrame()`, `cameraTrace()`, `sweeping()`, `cancelSweep()`, `positionCorrections()`, `releaseAll()`, `active()` | clock, trace, teardown | runner ticks once, frames before steps; the trace holds the drawn angle; `releaseAll` zeroes deltas and restores `smoothCamera` (`PlayerInput.java:124,137,147,156,183,186`; `UITestRunner.java:302,319`; `WorldPlayerInput.java:477,494,522`) |
| `PlayerEmbodiment.activate/deactivate(Object)`, `isLive()`, `isOwnedBy(Object)`, `takeLook()`, `releaseLook()` | ownership seam | only its owner deactivates; `mouseGrabbed` written directly, never `grabMouse` (`PlayerEmbodiment.java:54,59,66,71,80,89,96,104`) |
| `MouseHandlerAccessor` Dx/Dy + invokers, `KeyboardHandlerAccessor.invokeCharTyped` | writes into vanilla's handlers | an `@Invoker` still runs the injected HEAD cancels, so wrap it in `runSynthetic` (the gate is [03-ui-input.md](03-ui-input.md)'s) (`MouseHandlerAccessor.java:33,40,49`; `KeyboardHandlerAccessor.java:15,22`) |
| `MinecraftMixin` (`isWindowActive`, `setScreen`), `InputConstantsMixin` (`isKeyDown`), `ClientPacketListenerMixin` (`handleMovePlayer`) | focus, held keys, correction count | focus true while live; a screen drops the look; held-key routing needs `KeyState` (`MinecraftMixin.java:38,45`; `InputConstantsMixin.java:33`; `ClientPacketListenerMixin.java:23`) |
| `TestContext.playerInput()` / `InputDriver.playerInput()`; `ScenarioBuilder.turn/lookSweep/holdBind/jump` | reach it / DSL | no world → the driver refuses; vocabulary is [02-scenario-dsl.md](02-scenario-dsl.md) (`TestContext.java:175`; `InputDriver.java:80`; `ScenarioBuilder.java:517,541,635,669,748`) |

## Minimal example

```java
public void define(ScenarioBuilder build) {
    float[] before = new float[2];
    build.teleportPlayer(0.5, 5.0, 0.5).yawPitch(90.0F, 0.0F)
        .action("record the opening pose", context -> record(before))
        .turn(15.0F, -7.5F).frames(2)
        .check("the turn moved the yaw by the asked delta", () -> yawDelta(before) <= 0.05F)
        .holdBind(options -> options.keyUp).ticks(20).releaseBind(options -> options.keyUp)
        .check("the walk went the way the camera looks", AimWalk::alongYaw)
        .step(StepKind.embodyRelease, "read the rubber-band counter", context ->
            context.check("no server re-seat", context.playerInput().positionCorrections() == 0))
        .lookSweep(() -> aimAt(target), 40, null);
}
```

Drawn from `scenario:cloudlib.embodiedPlayer`, `scenario:nimbus.lookSweep`, `scenario:nimbus.walkSweep`, `scenario:nimbus.walkApproach`, `scenario:nimbus.viewHeight`, `scenario:nimbus.worldClick`, `scenario:nimbus.inspectHold`, `scenario:nimbus.chatCommand`.

## Contracts & pitfalls

- Never call `grabMouse`/`releaseMouse` to take the look: `takeLook` writes the flag via the accessor, `MouseHandlerMixin` cancels `grabMouse` while live, and the cinematic camera is refused rather than approximated (`PlayerEmbodiment.java:80,85`; `MouseHandlerMixin.java:59,61`; `WorldPlayerInput.java:409,517,522`).
- Never call a turn or click with a screen up: it is an IllegalStateException, not a no-op — a silently ignored gesture passes for the wrong reason (`WorldPlayerInput.java:544,547`).
- Never assert on a turn in the frame that asked for it: the frame pump runs before steps, so the rotation lands next frame (`ScenarioBuilder.java:511`; `UITestRunner.java:302`).
- Must hold binds, not teleport, to prove movement: the player then walks on the client's own ticks along the camera's yaw (`PlayerInput.java:30`; `ScenarioBuilder.java:670`).
- Vanilla releases every key mapping on screen open (`Minecraft.setScreen` → `KeyMapping.releaseAll`), so a bind hold dies with the chat, while a `holdKey` survives: `InputConstantsMixin` answers direct `isKeyDown` polls from `KeyState` — contrast `scenario:nimbus.chatCommand` with `scenario:nimbus.inspectHold` (`WorldPlayerInput.java:51`; `InputConstantsMixin.java:33,35`).
- Must release everything: `releaseAll` is the builder's registered teardown and runs even after an abort, because a leaked hold walks through the next scenario (`ScenarioBuilder.java:748,751`; `WorldPlayerInput.java:477`).
- Never read the engine through anything but its own report: assert smoothness on `CameraFrame.cameraYaw()` (raw rotation is un-interpolated), aim from `getEyePosition(partialTick)` while moving (a raw target steps once per tick — the 20 Hz staircase), and read `positionCorrections()` to separate your stutter from a server re-seat (`CameraFrame.java:10,12`; `EmbodiedSupport.java:82,103`; `PositionCorrections.java:6`; `ClientPacketListenerMixin.java:13`).

## See also

- [01-engine-sessions.md](01-engine-sessions.md) pump · [02-scenario-dsl.md](02-scenario-dsl.md) builder · [03-ui-input.md](03-ui-input.md) screens/drivers · [05-capture-export.md](05-capture-export.md) traces · [06-mp-harness.md](06-mp-harness.md) · [07-integration.md](07-integration.md)
- Library API: [../../docs/kb/_index.md](../../docs/kb/_index.md) · Nimbus helpers: [../../../NimbusProjection/docs/kb/_index.md](../../../NimbusProjection/docs/kb/_index.md)
