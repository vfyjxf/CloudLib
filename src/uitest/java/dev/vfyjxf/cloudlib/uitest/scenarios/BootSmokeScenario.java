package dev.vfyjxf.cloudlib.uitest.scenarios;

import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import net.minecraft.client.Minecraft;

/**
 * The bring-up scenario: the client booted, the harness created and pinned a world, and a frame of
 * that world reaches the report.
 *
 * <p>It is deliberately the smallest scenario that needs a world, so a failure here says "the run
 * path is broken" and nothing else. The screenshot is also the flat-colour probe: a capture that
 * comes back a single colour means the readback read the wrong framebuffer.
 */
@ClientScenario(
    name = "cloudlib.bootSmoke",
    group = "smoke",
    tags = {"smoke"},
    timeoutMs = 30_000,
    scenarioTimeoutMs = 90_000
)
public final class BootSmokeScenario {

    public void define(ScenarioBuilder build) {
        build.log("bootSmoke: world ready, one assertion, one full-frame capture").serverTicks(5).awaitClientChunk(0, 0)
                .check("the client has a level", () -> Minecraft.getInstance().level != null)
                .check(
                    "the integrated server is running",
                    () -> Minecraft.getInstance().getSingleplayerServer() != null
                ).check("the local player exists", () -> Minecraft.getInstance().player != null).screenshot("world")
                .checkCaptured("world");
    }
}
