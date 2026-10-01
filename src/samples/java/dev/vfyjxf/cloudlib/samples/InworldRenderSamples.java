package dev.vfyjxf.cloudlib.samples;

import dev.vfyjxf.cloudlib.api.math.FloatPos;
import dev.vfyjxf.cloudlib.api.ui.inworld.OcclusionProbe;
import dev.vfyjxf.cloudlib.api.ui.inworld.OffscreenProjector;
import dev.vfyjxf.cloudlib.api.ui.inworld.Projection;
import dev.vfyjxf.cloudlib.api.ui.inworld.ScreenEdge;
import dev.vfyjxf.cloudlib.api.ui.inworld.anim.ExitAnimation;
import dev.vfyjxf.cloudlib.api.ui.inworld.anim.FocusEnvelope;
import dev.vfyjxf.cloudlib.api.ui.inworld.anim.PairingPulse;
import dev.vfyjxf.cloudlib.api.ui.inworld.render.ContentVersions;
import dev.vfyjxf.cloudlib.api.ui.inworld.render.QuadBasis;
import dev.vfyjxf.cloudlib.api.ui.inworld.render.QuadOrientation;
import dev.vfyjxf.cloudlib.api.ui.inworld.render.WorldUiPanel;
import dev.vfyjxf.cloudlib.api.ui.inworld.render.WorldUiRenderer;
import dev.vfyjxf.cloudlib.api.ui.inworld.trace.TraceContext;
import dev.vfyjxf.cloudlib.api.ui.inworld.trace.TraceSource;
import dev.vfyjxf.cloudlib.api.ui.inworld.trace.cursor.BlockOriginCursor;
import dev.vfyjxf.cloudlib.api.ui.inworld.trace.cursor.EntityOriginCursor;
import dev.vfyjxf.cloudlib.api.ui.inworld.trace.cursor.SourceCursor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.Optional;

/**
 * Samples for 06-inworld-render: one small method per kb marker, each showing the caller-side shape of
 * the in-world placement, projection, envelope and trace APIs.
 */
public final class InworldRenderSamples {

    private InworldRenderSamples() {}

    /** 06-inworld-render: capture a frame's world↔screen conversion and read its camera basis. */
    public static Vec3 captureProjection(
        Matrix4f worldToView,
        Matrix4f viewToClip,
        Vec3 cameraPos,
        int screenW,
        int screenH,
        Vec3 world
    ) {
        Projection projection = Projection.capture(worldToView, viewToClip, cameraPos, screenW, screenH);
        FloatPos screen = projection.worldToScreen(world);
        if (screen == null) {
            return projection.crosshairDirection();
        }
        double worldPerPixel = projection.worldPerPixelAtDepth(projection.viewDepth(world));
        return projection.rayDirection(screen.x(), screen.y()).scale(worldPerPixel);
    }

    /** 06-inworld-render: turn an off-screen or behind-camera target into an edge-anchored indicator. */
    public static ScreenEdge indicatorSide(Projection projection, Vec3 target, FloatPos lastDirection) {
        OffscreenProjector.Result result = new OffscreenProjector(24.0).project(projection, target, lastDirection);
        ScreenEdge edge = result.edge();
        if (result.onScreen() || edge == null) {
            return ScreenEdge.bottom;
        }
        return edge;
    }

    /** 06-inworld-render: register a world panel whose quad and surface repaint through the shared pass. */
    public static WorldUiPanel mountWorldPanel(int width, int height) {
        WorldUiPanel panel = new WorldUiPanel(width, height);
        QuadOrientation orientation = new QuadOrientation();
        Vec3 center = new Vec3(0.5, 65.0, 0.5);
        panel.placer(frame -> orientation.yawBillboard(center, frame.cameraPos(), 8.0, width, height));
        panel.painter((canvas, w, h, partialTick) -> {});
        panel.supersample(2);
        panel.contentVersion(ContentVersions.fixed(1L));
        WorldUiRenderer.get().addPanel(panel);
        return panel;
    }

    /** 06-inworld-render: sample world geometry along a panel's sight lines to drive an occlusion fade. */
    public static double occlusionFade(BlockGetter level, Vec3 eye, QuadBasis quad, int width, int height) {
        OcclusionProbe probe = OcclusionProbe.ofLevel(level);
        Vec3 center = quad.center(width, height);
        double visible = probe.visibility(eye, center, quad.u(), quad.v(), width, height);
        return 1.0 - visible;
    }

    /** 06-inworld-render: drive the exit, pairing and focus envelopes from a frame delta. */
    public static float presentationOpacity(boolean present, boolean focused, double dtSeconds) {
        ExitAnimation exit = ExitAnimation.fadeRise(180);
        PairingPulse pulse = new PairingPulse(PairingPulse.Config.ofDefaults());
        FocusEnvelope envelope = new FocusEnvelope(FocusEnvelope.Config.ofDefaults());
        if (!present) {
            pulse.fire();
            envelope.reset();
        }
        pulse.advance(dtSeconds);
        FocusEnvelope.Sample frame = envelope.advance(focused, dtSeconds);
        if (exit.finished(dtSeconds)) {
            return 0f;
        }
        return frame.brighten() + exit.alphaAt(dtSeconds) * frame.alpha();
    }

    /** 06-inworld-render: resolve a trace source's attachment point through the cursor SPI. */
    public static Optional<Vec3> resolveTraceOrigin(
        TraceSource source,
        ClientLevel level,
        float partialTick,
        Vec3 cameraPos,
        Projection projection
    ) {
        TraceContext context = TraceContext.create().with(TraceContext.level, level)
                .with(TraceContext.partialTick, partialTick).with(TraceContext.cameraPos, cameraPos)
                .with(TraceContext.projection, projection);
        SourceCursor cursor = new BlockOriginCursor().orElse(new EntityOriginCursor());
        return cursor.resolve(source, context);
    }
}
