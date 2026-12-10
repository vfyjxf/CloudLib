package dev.vfyjxf.cloudlib.uitest.scenarios;

import dev.vfyjxf.cloudlib.api.math.Pos;
import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.exclusion.CaptureCadence;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenExclusionLease;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenExclusionQuery;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenOccupancySnapshot;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenRegionSensor;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * End-to-end GL verification of the stencil screen region sensor (shared-color proxy FBO +
 * early-stencil resolve + conservative max-reduction + 3-slot PBO/glFenceSync/glMapBufferRange).
 * <p>
 * Verifies:
 * <ol>
 *   <li>Zero activation until a lease is acquired (opt-in contract).</li>
 *   <li>Vanilla {@code renderTransparentBackground} is paused so empty background stays free.</li>
 *   <li>L-shaped panels + separate side panel are detected accurately without inflating concave empty space.</li>
 *   <li>An un-gated custom fullscreen dimmer automatically lifts baseline to 1 while still detecting UI above it.</li>
 *   <li>Zero GL errors, {@code GL_PIXEL_PACK_BUFFER_BINDING == 0} restored, and screenshot capture stays intact.</li>
 * </ol>
 */
@ClientScenario(
    name = "cloudlib.screenStencilExclusion",
    group = "suite",
    tags = {"suite"},
    hideGui = true,
    timeoutMs = 30_000,
    scenarioTimeoutMs = 90_000
)
public final class ScreenStencilExclusionScenario {

    private static final class StencilProbeScreen extends Screen {
        final AtomicBoolean drawCustomFullscreenDim = new AtomicBoolean(false);

        StencilProbeScreen() {
            super(Component.empty());
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            if (drawCustomFullscreenDim.get()) {
                // Deliberately bypass Screen#renderTransparentBackground to test GL_INCR baseline subtraction.
                graphics.fill(0, 0, this.width, this.height, 0x40101018);
            } else {
                this.renderTransparentBackground(graphics);
            }
            // Left panel: [40, 120) x [60, 180)
            graphics.fill(40, 60, 120, 180, 0xFF2B4C7E);
            // Center L-shaped panel: main [180, 320) x [50, 150) + top-right tab [320, 360) x [50, 98)
            graphics.fill(180, 50, 320, 150, 0xFF3A7D44);
            graphics.fill(320, 50, 360, 98, 0xFF5FA85E);
        }
    }

    public void define(ScenarioBuilder build) {
        StencilProbeScreen[] screenRef = new StencilProbeScreen[1];
        ScreenExclusionLease[] leaseRef = new ScreenExclusionLease[1];

        build.guiScale(2)
                .log("screenStencilExclusion: verifying opt-in GL stencil proxy FBO + PBO fence readback")
                .openScreen(() -> {
                    StencilProbeScreen s = new StencilProbeScreen();
                    screenRef[0] = s;
                    return s;
                })
                .awaitScreen(StencilProbeScreen.class)
                .check("sensor is inert before any opt-in lease is acquired", () -> {
                    ScreenRegionSensor sensor = ScreenRegionSensor.instance();
                    return !sensor.isActiveFor(screenRef[0]) && sensor.latest(screenRef[0]).isEmpty();
                })
                .action("acquire opt-in stencil lease", ctx -> {
                    ScreenExclusionQuery query = ScreenExclusionQuery.builder()
                            .screenFilter(s -> s == screenRef[0])
                            .cellSize(8)
                            .cadence(CaptureCadence.everyFrame)
                            .includeKnownBounds(false)
                            .releaseHysteresisFrames(0)
                            .build();
                    leaseRef[0] = ScreenRegionSensor.instance().acquire(query);
                })
                .waitUntil("GPU PBO+fence readback produces stencil snapshot", () -> {
                    ScreenOccupancySnapshot snap = leaseRef[0].latest().orElse(null);
                    return snap != null
                            && snap.hasStencilData()
                            && snap.baselineLevel() == 0
                            && !snap.isEmpty();
                })
                .check("left panel and L-shaped panel are occupied while background and concave notch stay free", () -> {
                    ScreenOccupancySnapshot snap = leaseRef[0].latest().orElse(null);
                    if (snap == null) {
                        return false;
                    }
                    boolean leftOccupied = snap.bitmap().isOccupied(new Pos(80, 120));
                    boolean centerOccupied = snap.bitmap().isOccupied(new Pos(250, 100));
                    boolean tabOccupied = snap.bitmap().isOccupied(new Pos(340, 74));
                    boolean cornerFree = !snap.bitmap().isOccupied(new Pos(8, 8));
                    boolean gapFree = !snap.bitmap().isOccupied(new Pos(150, 120));
                    boolean concaveNotchFree = !snap.bitmap().isOccupied(new Pos(340, 130));
                    boolean noRectCoversNotch = snap.rects().stream()
                            .noneMatch(r -> r.intersects(new Rect(328, 112, 24, 24)));
                    return leftOccupied
                            && centerOccupied
                            && tabOccupied
                            && cornerFree
                            && gapFree
                            && concaveNotchFree
                            && noRectCoversNotch;
                })
                .check("GL state is clean and PBO binding is restored to 0", () -> {
                    int pboBinding = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
                    int glErr = GL11.glGetError();
                    var diag = ScreenRegionSensor.instance().diagnostics();
                    return pboBinding == 0 && glErr == GL11.GL_NO_ERROR && diag.readbacksCompleted() > 0;
                })
                .screenshot("screenStencilExclusion").checkCaptured("screenStencilExclusion")
                .action("change guiScale and trigger Minecraft#resizeDisplay while sensor is active", ctx -> {
                    Minecraft mc = Minecraft.getInstance();
                    mc.options.guiScale().set(1);
                    mc.resizeDisplay();
                    leaseRef[0].invalidate();
                })
                .waitUntil("stencil snapshot re-synchronizes after guiScale resizeDisplay", () -> {
                    ScreenOccupancySnapshot snap = leaseRef[0].latest().orElse(null);
                    Screen current = screenRef[0];
                    return snap != null
                            && snap.hasStencilData()
                            && snap.screenWidth() == current.width
                            && snap.screenHeight() == current.height
                            && snap.bitmap().isOccupied(new Pos(80, 120))
                            && !snap.bitmap().isOccupied(new Pos(8, 8));
                })
                .check("mainRenderTarget still receives live panel pixels after guiScale resizeDisplay", () -> {
                    Minecraft mc = Minecraft.getInstance();
                    var mainTarget = mc.getMainRenderTarget();
                    double scale = mc.getWindow().getGuiScale();
                    int px = (int) Math.round(80.0 * scale);
                    int py = mainTarget.height - 1 - (int) Math.round(120.0 * scale);
                    int prevReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
                    ByteBuffer pixel = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder());
                    try {
                        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, mainTarget.frameBufferId);
                        GL11.glReadPixels(px, py, 1, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixel);
                    } finally {
                        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);
                    }
                    int r = pixel.get(0) & 0xFF;
                    int g = pixel.get(1) & 0xFF;
                    int b = pixel.get(2) & 0xFF;
                    // Left panel color is 0xFF2B4C7E (R=43, G=76, B=126).
                    return Math.abs(r - 0x2B) <= 4
                            && Math.abs(g - 0x4C) <= 4
                            && Math.abs(b - 0x7E) <= 4
                            && GL11.glGetError() == GL11.GL_NO_ERROR;
                })
                .action("restore guiScale to 2", ctx -> {
                    Minecraft mc = Minecraft.getInstance();
                    mc.options.guiScale().set(2);
                    mc.resizeDisplay();
                    leaseRef[0].invalidate();
                })
                .waitUntil("stencil snapshot re-synchronizes after restoring guiScale to 2", () -> {
                    ScreenOccupancySnapshot snap = leaseRef[0].latest().orElse(null);
                    Screen current = screenRef[0];
                    return snap != null
                            && snap.hasStencilData()
                            && snap.screenWidth() == current.width
                            && snap.screenHeight() == current.height
                            && snap.bitmap().isOccupied(new Pos(80, 120));
                })
                .action("enable custom un-gated fullscreen dimmer", ctx -> {
                    screenRef[0].drawCustomFullscreenDim.set(true);
                    leaseRef[0].invalidate();
                })
                .waitUntil("baseline lifts to 1 and panels remain isolated from custom fullscreen dimmer", () -> {
                    ScreenOccupancySnapshot snap = leaseRef[0].latest().orElse(null);
                    return snap != null
                            && snap.hasStencilData()
                            && snap.baselineLevel() == 1
                            && snap.bitmap().isOccupied(new Pos(80, 120))
                            && snap.bitmap().isOccupied(new Pos(340, 74))
                            && !snap.bitmap().isOccupied(new Pos(8, 8))
                            && !snap.bitmap().isOccupied(new Pos(340, 130));
                })
                .action("release opt-in lease", ctx -> {
                    if (leaseRef[0] != null) {
                        leaseRef[0].close();
                        leaseRef[0] = null;
                    }
                })
                .check("sensor deactivates cleanly once last lease closes", () -> {
                    ScreenRegionSensor sensor = ScreenRegionSensor.instance();
                    return !sensor.isActiveFor(screenRef[0]) && sensor.latest(screenRef[0]).isEmpty();
                })
                .closeScreen()
                .teardown(() -> {
                    if (leaseRef[0] != null) {
                        leaseRef[0].close();
                        leaseRef[0] = null;
                    }
                    Minecraft.getInstance().setScreen(null);
                });
    }
}
