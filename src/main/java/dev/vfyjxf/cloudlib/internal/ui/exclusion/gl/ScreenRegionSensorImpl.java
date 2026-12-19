package dev.vfyjxf.cloudlib.internal.ui.exclusion.gl;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.exclusion.CaptureCadence;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenExclusionLease;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenExclusionQuery;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenOccupancySnapshot;
import dev.vfyjxf.cloudlib.api.ui.exclusion.ScreenRegionSensor;
import dev.vfyjxf.cloudlib.api.ui.exclusion.StencilParticipation;
import dev.vfyjxf.cloudlib.api.ui.inworld.space.OccupancyBitmap;
import dev.vfyjxf.cloudlib.api.ui.overlay.ScreenBoundsResolver;
import dev.vfyjxf.cloudlib.internal.ui.exclusion.cpu.OccupancyGridDecoder;
import dev.vfyjxf.cloudlib.internal.ui.exclusion.cpu.OccupancyStabilizer;
import dev.vfyjxf.cloudlib.internal.ui.exclusion.cpu.ScreenExclusionLeaseRegistry;
import dev.vfyjxf.cloudlib.internal.ui.exclusion.cpu.SweepLineRectDecomposer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.jspecify.annotations.Nullable;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Runtime implementation of {@link ScreenRegionSensor} using a unified OpenGL 3.2 Core pipeline:
 * shared-color proxy FBO ({@code GL_DEPTH24_STENCIL8}) -> saturating {@code GL_INCR} tagging ->
 * early-stencil resolve + conservative 2-stage max-reduction -> 3-slot async PBO +
 * {@code glFenceSync} + {@code glMapBufferRange} readback.
 */
public final class ScreenRegionSensorImpl implements ScreenRegionSensor {

    private static final Logger logger = LoggerFactory.getLogger("CloudLib Screen Region Sensor");
    private static final ScreenRegionSensorImpl singleton = new ScreenRegionSensorImpl();

    /** Burst frames captured immediately after screen change, resize, or explicit invalidation. */
    private static final int interactionBurstFrames = 2;
    /** Minimum interval between user-input triggered reactive captures to prevent typing/click storms. */
    private static final long inputPulseCooldownNanos = 120_000_000L;
    /** Idle heartbeat interval in frames for {@link CaptureCadence#reactive}. */
    private static final int reactiveHeartbeatInterval = 45;
    /** Reclaim offscreen GL targets after 60 seconds with no active leases. */
    private static final long idleReclaimNanos = 60_000_000_000L;

    private final ScreenStencilShaders shaders = new ScreenStencilShaders();
    private final ScreenStencilTarget target = new ScreenStencilTarget();
    private final PboFenceReadbackRing pboRing = new PboFenceReadbackRing();
    private final OccupancyStabilizer stabilizer = new OccupancyStabilizer();
    private final ScreenExclusionLeaseRegistry registry;

    private @Nullable Screen trackedScreen;
    private int trackedScreenWidth = -1;
    private int trackedScreenHeight = -1;
    private int trackedFbWidth = -1;
    private int trackedFbHeight = -1;
    private int trackedCellSize = -1;
    private @Nullable ScreenOccupancySnapshot latestSnapshot;
    private ScreenExclusionLeaseRegistry.EffectiveConfig activeConfig = ScreenExclusionLeaseRegistry.EffectiveConfig.inactive;

    private int burstRemaining;
    private int framesSinceLastCapture;
    private long lastActiveNanos;
    private long lastInputPulseNanos;

    // Per-frame GL capture state (render thread only)
    private int drawDepth;
    private boolean frameCapturing;
    private int pauseDepth;
    private int forceContributeDepth;
    private int prevDrawFbo;
    private int prevReadFbo;
    private int activeCaptureGuiW;
    private int activeCaptureGuiH;
    private int activeCaptureCellSize;
    private boolean glCapabilitiesChecked;
    private boolean glSupported;

    // Diagnostics
    private long capturesIssued;
    private int lastGridWidth;
    private int lastGridHeight;
    private int lastBaselineLevel;
    private long lastDecodeMicros;

    private ScreenRegionSensorImpl() {
        this.registry = new ScreenExclusionLeaseRegistry(
            this::invalidate,
            () -> trackedScreen,
            () -> latestSnapshot
        );
    }

    public static ScreenRegionSensorImpl instance() {
        return singleton;
    }

    @Override
    public ScreenExclusionLease acquire(ScreenExclusionQuery query, Consumer<ScreenOccupancySnapshot> onUpdate) {
        return registry.acquire(query, onUpdate);
    }

    @Override
    public Optional<ScreenOccupancySnapshot> latest(@Nullable Screen screen) {
        if (screen == null || screen != trackedScreen || !registry.hasActiveLeaseFor(screen)) {
            return Optional.empty();
        }
        return Optional.ofNullable(latestSnapshot);
    }

    @Override
    public boolean isActiveFor(@Nullable Screen screen) {
        return registry.hasActiveLeaseFor(screen);
    }

    @Override
    public void invalidate() {
        burstRemaining = Math.max(burstRemaining, interactionBurstFrames);
    }

    @Override
    public void runUnrecorded(@Nullable GuiGraphics graphics, Runnable action) {
        if (!frameCapturing) {
            action.run();
            return;
        }
        pause(graphics);
        try {
            action.run();
        } finally {
            resume(graphics);
        }
    }

    @Override
    public Diagnostics diagnostics() {
        return new Diagnostics(
            registry.activeCount(),
            !glCapabilitiesChecked || glSupported,
            capturesIssued,
            pboRing.completedCount(),
            pboRing.droppedCount(),
            lastGridWidth,
            lastGridHeight,
            lastBaselineLevel,
            lastDecodeMicros,
            latestSnapshot == null ? 0L : latestSnapshot.version()
        );
    }

    // region NeoForge lifecycle & cadence hooks

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onContainerBackground(ContainerScreenEvent.Render.Background event) {
        rearmIfNeeded();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onContainerForeground(ContainerScreenEvent.Render.Foreground event) {
        rearmIfNeeded();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onScreenRenderPostRearm(ScreenEvent.Render.Post event) {
        rearmIfNeeded();
    }

    @SubscribeEvent
    public void onScreenClosing(ScreenEvent.Closing event) {
        if (event.getScreen() == trackedScreen) {
            resetScreenTracking();
        }
    }

    @SubscribeEvent
    public void onMousePressed(ScreenEvent.MouseButtonPressed.Post event) {
        pulseReactiveBurst(event.getScreen());
    }

    @SubscribeEvent
    public void onMouseReleased(ScreenEvent.MouseButtonReleased.Post event) {
        pulseReactiveBurst(event.getScreen());
    }

    @SubscribeEvent
    public void onMouseScrolled(ScreenEvent.MouseScrolled.Post event) {
        pulseReactiveBurst(event.getScreen());
    }

    @SubscribeEvent
    public void onKeyPressed(ScreenEvent.KeyPressed.Post event) {
        pulseReactiveBurst(event.getScreen());
    }

    @SubscribeEvent
    public void onCharTyped(ScreenEvent.CharacterTyped.Post event) {
        pulseReactiveBurst(event.getScreen());
    }

    @SubscribeEvent
    public void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        releaseGlResourcesAsync();
    }

    public void onResourceReload() {
        releaseGlResourcesAsync();
    }

    private void pulseReactiveBurst(@Nullable Screen screen) {
        if (screen != null && screen == trackedScreen && registry.hasActiveLeaseFor(screen)) {
            long now = System.nanoTime();
            if ((now - lastInputPulseNanos) >= inputPulseCooldownNanos) {
                lastInputPulseNanos = now;
                burstRemaining = Math.max(burstRemaining, interactionBurstFrames);
            }
        }
    }

    // endregion

    // region Frame capture entry points (called from StencilCaptureBridge)

    void beginScreenDraw(Screen screen, GuiGraphics graphics) {
        RenderSystem.assertOnRenderThread();
        drawDepth++;
        if (drawDepth > 1) {
            return;
        }
        // Self-heal in case a prior frame threw mid-screen before endScreenDraw ran.
        if (frameCapturing) {
            abortCaptureState();
        }

        // Always harvest completed PBO fences first (0 ns non-blocking) if we have pending work.
        if (glSupported && trackedScreen == screen) {
            pollReadyReadbacks(screen);
        }

        ScreenExclusionLeaseRegistry.EffectiveConfig config = registry.resolveFor(screen);
        activeConfig = config;
        if (!config.active()) {
            maybeReclaimIdleResources();
            return;
        }

        lastActiveNanos = System.nanoTime();
        Minecraft mc = Minecraft.getInstance();
        int guiW = Math.max(1, screen.width > 0 ? screen.width : mc.getWindow().getGuiScaledWidth());
        int guiH = Math.max(1, screen.height > 0 ? screen.height : mc.getWindow().getGuiScaledHeight());
        int fbW = Math.max(1, mc.getWindow().getWidth());
        int fbH = Math.max(1, mc.getWindow().getHeight());

        boolean contextChanged = screen != trackedScreen
                || guiW != trackedScreenWidth
                || guiH != trackedScreenHeight
                || fbW != trackedFbWidth
                || fbH != trackedFbHeight
                || config.cellSize() != trackedCellSize;

        if (contextChanged) {
            trackedScreen = screen;
            trackedScreenWidth = guiW;
            trackedScreenHeight = guiH;
            trackedFbWidth = fbW;
            trackedFbHeight = fbH;
            trackedCellSize = config.cellSize();
            stabilizer.reset();
            pboRing.discardPending();
            latestSnapshot = null;
            burstRemaining = interactionBurstFrames;
            framesSinceLastCapture = reactiveHeartbeatInterval;
            publishFallbackWarmStart(screen, guiW, guiH, config);
        }

        if (!shouldCaptureThisFrame(config.cadence())) {
            framesSinceLastCapture++;
            return;
        }

        if (!ensureGlReady()) {
            return;
        }

        graphics.flush();
        ColorAttachmentInfo attachment = inspectActiveColorAttachment(mc);
        if (attachment == null) {
            return;
        }

        int gridW = Math.max(1, (guiW + config.cellSize() - 1) / config.cellSize());
        int gridH = Math.max(1, (guiH + config.cellSize() - 1) / config.cellSize());
        if (!target.ensureReady(attachment.colorTexId(), attachment.width(), attachment.height(), gridW, gridH)) {
            return;
        }
        StencilCaptureBridge.setTargetAllocated(true);

        prevDrawFbo = attachment.drawFbo();
        prevReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        activeCaptureGuiW = guiW;
        activeCaptureGuiH = guiH;
        activeCaptureCellSize = config.cellSize();
        pauseDepth = 0;
        forceContributeDepth = 0;

        bindCaptureFboAndClear();
        applyStencilRecordingState(true);

        frameCapturing = true;
        StencilCaptureBridge.setCapturing(true);
        framesSinceLastCapture = 0;
        if (burstRemaining > 0) {
            burstRemaining--;
        }
    }

    void endScreenDraw(Screen screen, GuiGraphics graphics) {
        RenderSystem.assertOnRenderThread();
        if (drawDepth <= 0) {
            return;
        }
        drawDepth--;
        if (drawDepth > 0 || !frameCapturing) {
            return;
        }

        try {
            graphics.flush();
            restoreMainFramebufferAfterCapture();
            runReductionAndEnqueueReadback(activeCaptureGuiW, activeCaptureGuiH, activeCaptureCellSize);
            capturesIssued++;
        } catch (RuntimeException e) {
            logger.warn("Screen stencil capture pass failed; falling back cleanly", e);
        } finally {
            frameCapturing = false;
            pauseDepth = 0;
            forceContributeDepth = 0;
            StencilCaptureBridge.setCapturing(false);
        }

        // Poll once immediately in case fast integrated GPUs finished or previous slot became ready.
        pollReadyReadbacks(screen);
    }

    void pause(@Nullable GuiGraphics graphics) {
        if (!frameCapturing) {
            return;
        }
        boolean wasActive = isEffectivelyRecording();
        pauseDepth++;
        if (wasActive && !isEffectivelyRecording()) {
            if (graphics != null) {
                graphics.flush();
            }
            applyStencilRecordingState(false);
        }
    }

    void resume(@Nullable GuiGraphics graphics) {
        if (!frameCapturing || pauseDepth <= 0) {
            return;
        }
        boolean wasActive = isEffectivelyRecording();
        pauseDepth--;
        if (!wasActive && isEffectivelyRecording()) {
            if (graphics != null) {
                graphics.flush();
            }
            ensureCaptureFboBound();
            applyStencilRecordingState(true);
        }
    }

    void pauseIfExcludingTooltips(@Nullable GuiGraphics graphics) {
        if (frameCapturing && !activeConfig.includeTooltips()) {
            pause(graphics);
        }
    }

    void resumeIfExcludingTooltips(@Nullable GuiGraphics graphics) {
        if (frameCapturing && !activeConfig.includeTooltips()) {
            resume(graphics);
        }
    }

    void pushWidgetParticipation(StencilParticipation participation) {
        if (!frameCapturing || participation == StencilParticipation.inherit) {
            return;
        }
        boolean wasActive = isEffectivelyRecording();
        if (participation == StencilParticipation.ignore) {
            pauseDepth++;
        } else {
            forceContributeDepth++;
        }
        boolean nowActive = isEffectivelyRecording();
        if (wasActive != nowActive) {
            if (nowActive) {
                ensureCaptureFboBound();
            }
            applyStencilRecordingState(nowActive);
        }
    }

    void popWidgetParticipation(StencilParticipation participation) {
        if (!frameCapturing || participation == StencilParticipation.inherit) {
            return;
        }
        boolean wasActive = isEffectivelyRecording();
        if (participation == StencilParticipation.ignore && pauseDepth > 0) {
            pauseDepth--;
        } else if (participation == StencilParticipation.contribute && forceContributeDepth > 0) {
            forceContributeDepth--;
        }
        boolean nowActive = isEffectivelyRecording();
        if (wasActive != nowActive) {
            if (nowActive) {
                ensureCaptureFboBound();
            }
            applyStencilRecordingState(nowActive);
        }
    }

    void onMainTargetBindWrite(RenderTarget boundTarget, boolean setViewport) {
        if (!frameCapturing || !isEffectivelyRecording()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (boundTarget == mc.getMainRenderTarget() && target.captureFbo() != 0) {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target.captureFbo());
            if (setViewport) {
                GlStateManager._viewport(0, 0, target.fbWidth(), target.fbHeight());
            }
            applyStencilRecordingState(true);
        }
    }

    void onRenderTargetDestroy(RenderTarget destroyedTarget) {
        if (!frameCapturing && !target.isAllocated()) {
            return;
        }
        if (!RenderSystem.isOnRenderThread()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        boolean isMain = mc != null && destroyedTarget == mc.getMainRenderTarget();
        int colorId = destroyedTarget.getColorTextureId();
        boolean matchesAttached = colorId > 0 && colorId == target.attachedColorTexId();
        if (frameCapturing && (isMain || matchesAttached)) {
            abortCaptureState();
        }
        if (isMain || matchesAttached) {
            target.detachColorAttachment();
            target.invalidateColorValidation();
        }
    }

    void rearmIfNeeded() {
        if (!frameCapturing || !isEffectivelyRecording()) {
            return;
        }
        ensureCaptureFboBound();
        if (!GL11.glIsEnabled(GL11.GL_STENCIL_TEST)) {
            applyStencilRecordingState(true);
        }
    }

    // endregion

    // region GPU passes & state hygiene

    private boolean isEffectivelyRecording() {
        return forceContributeDepth > 0 || pauseDepth == 0;
    }

    private boolean shouldCaptureThisFrame(CaptureCadence cadence) {
        return switch (cadence) {
            case everyFrame -> true;
            case reactive -> burstRemaining > 0 || framesSinceLastCapture >= reactiveHeartbeatInterval;
            case onDemand -> burstRemaining > 0;
        };
    }

    private boolean ensureGlReady() {
        if (!glCapabilitiesChecked) {
            glCapabilitiesChecked = true;
            try {
                glSupported = GL.getCapabilities().OpenGL32;
            } catch (IllegalStateException ignored) {
                glSupported = false;
            }
        }
        return glSupported && shaders.ensureCompiled();
    }

    private record ColorAttachmentInfo(int drawFbo, int colorTexId, int width, int height) {}

    private @Nullable ColorAttachmentInfo inspectActiveColorAttachment(Minecraft mc) {
        int drawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        if (drawFbo <= 0) {
            return null;
        }
        RenderTarget mainTarget = mc.getMainRenderTarget();
        if (drawFbo == mainTarget.frameBufferId) {
            int colorId = mainTarget.getColorTextureId();
            if (colorId <= 0 || mainTarget.width <= 0 || mainTarget.height <= 0) {
                return null;
            }
            return new ColorAttachmentInfo(drawFbo, colorId, mainTarget.width, mainTarget.height);
        }

        int objType = GL30.glGetFramebufferAttachmentParameteri(
            GL30.GL_DRAW_FRAMEBUFFER,
            GL30.GL_COLOR_ATTACHMENT0,
            GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE
        );
        if (objType != GL11.GL_TEXTURE) {
            return null;
        }
        int colorId = GL30.glGetFramebufferAttachmentParameteri(
            GL30.GL_DRAW_FRAMEBUFFER,
            GL30.GL_COLOR_ATTACHMENT0,
            GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME
        );
        if (colorId <= 0) {
            return null;
        }
        int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, colorId);
            int w = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
            int h = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
            if (w <= 0 || h <= 0) {
                return null;
            }
            return new ColorAttachmentInfo(drawFbo, colorId, w, h);
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
        }
    }

    private void bindCaptureFboAndClear() {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target.captureFbo());
        boolean prevScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        boolean prevDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        if (prevScissor) {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
        }
        GL11.glDepthMask(true);
        GL11.glStencilMask(0xFF);
        GL11.glClearDepth(1.0);
        GL11.glClearStencil(0);
        GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_STENCIL_BUFFER_BIT);
        if (!prevDepthMask) {
            GL11.glDepthMask(false);
        }
        if (prevScissor) {
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
        }
    }

    private void ensureCaptureFboBound() {
        int current = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        if (current != target.captureFbo() && target.captureFbo() != 0) {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target.captureFbo());
        }
    }

    private static void applyStencilRecordingState(boolean enabled) {
        if (enabled) {
            GL11.glEnable(GL11.GL_STENCIL_TEST);
            // Call GL11 directly to bypass vanilla GlStateManager._stencilFunc comparison bug.
            GL11.glStencilFunc(GL11.GL_ALWAYS, 0, 0xFF);
            GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_INCR);
            GL11.glStencilMask(0xFF);
        } else {
            GL11.glStencilMask(0x00);
            GL11.glDisable(GL11.GL_STENCIL_TEST);
        }
    }

    private void restoreMainFramebufferAfterCapture() {
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        GL11.glStencilMask(0xFF);
        GL11.glStencilFunc(GL11.GL_ALWAYS, 0, 0xFF);
        GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
        GlStateManager._stencilMask(0xFF);
        GlStateManager._stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
        target.detachColorAttachment();
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, prevDrawFbo);
        if (prevReadFbo != prevDrawFbo) {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);
        }
    }

    private void abortCaptureState() {
        restoreMainFramebufferAfterCapture();
        frameCapturing = false;
        pauseDepth = 0;
        forceContributeDepth = 0;
        StencilCaptureBridge.setCapturing(false);
    }

    private void runReductionAndEnqueueReadback(int guiW, int guiH, int cellSize) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer prevVp = stack.mallocInt(4);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, prevVp);
            ByteBuffer prevColorMask = stack.malloc(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, prevColorMask);
            FloatBuffer prevClearColor = stack.mallocFloat(4);
            GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, prevClearColor);

            int savedDrawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            int savedReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            int savedProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            int savedVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
            int savedActiveTex = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            int savedTex0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);

            boolean savedScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
            boolean savedDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            boolean savedBlend = GL11.glIsEnabled(GL11.GL_BLEND);
            boolean savedCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
            boolean savedStencil = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
            boolean savedDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);

            try {
                GL11.glDisable(GL11.GL_SCISSOR_TEST);
                GL11.glDisable(GL11.GL_DEPTH_TEST);
                GL11.glDisable(GL11.GL_BLEND);
                GL11.glDisable(GL11.GL_CULL_FACE);
                GL11.glDepthMask(false);
                GL30.glBindVertexArray(target.emptyVao());

                // Pass 1: Hardware early-stencil resolve into RG8 (R: stencil >= 1, G: stencil >= 2)
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target.resolveFbo());
                GL11.glViewport(0, 0, target.fbWidth(), target.fbHeight());
                GL11.glColorMask(true, true, true, true);
                GL11.glClearColor(0f, 0f, 0f, 0f);
                GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);

                GL11.glEnable(GL11.GL_STENCIL_TEST);
                GL11.glStencilMask(0x00);
                GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
                GL20.glUseProgram(shaders.resolveProgram());

                // ref <= stencil <=> stencil >= 1
                GL11.glColorMask(true, false, false, false);
                GL11.glStencilFunc(GL11.GL_LEQUAL, 1, 0xFF);
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);

                // ref <= stencil <=> stencil >= 2
                GL11.glColorMask(false, true, false, false);
                GL11.glStencilFunc(GL11.GL_LEQUAL, 2, 0xFF);
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);

                // Pass 2a: Exact 4x4 conservative max/min reduction -> midTex (RGBA8)
                GL11.glDisable(GL11.GL_STENCIL_TEST);
                GL11.glColorMask(true, true, true, true);
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target.midFbo());
                GL11.glViewport(0, 0, target.midWidth(), target.midHeight());
                GL20.glUseProgram(shaders.reduce4xProgram());
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, target.resolveMaskTex());
                GL20.glUniform1i(shaders.reduce4xMaskLoc(), 0);
                GL20.glUniform2i(shaders.reduce4xFbSizeLoc(), target.fbWidth(), target.fbHeight());
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);

                // Pass 2b: Map midTex -> top-down GUI cell gridTex (RGBA8)
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target.gridFbo());
                GL11.glViewport(0, 0, target.gridWidth(), target.gridHeight());
                GL20.glUseProgram(shaders.reduceGridProgram());
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, target.midTex());
                GL20.glUniform1i(shaders.reduceGridMidLoc(), 0);
                GL20.glUniform2i(shaders.reduceGridMidSizeLoc(), target.midWidth(), target.midHeight());
                GL20.glUniform2f(shaders.reduceGridFbSizeLoc(), (float) target.fbWidth(), (float) target.fbHeight());
                GL20.glUniform2f(shaders.reduceGridGuiSizeLoc(), (float) guiW, (float) guiH);
                GL20.glUniform1f(shaders.reduceGridCellSizeLoc(), (float) cellSize);
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);

                // Pass 3: Async PBO glReadPixels + glFenceSync (no stall)
                pboRing.enqueueReadback(
                    target.gridFbo(),
                    target.gridWidth(),
                    target.gridHeight(),
                    guiW,
                    guiH,
                    cellSize
                );
            } finally {
                GL11.glClearColor(
                    prevClearColor.get(0),
                    prevClearColor.get(1),
                    prevClearColor.get(2),
                    prevClearColor.get(3)
                );
                GL11.glColorMask(
                    prevColorMask.get(0) != 0,
                    prevColorMask.get(1) != 0,
                    prevColorMask.get(2) != 0,
                    prevColorMask.get(3) != 0
                );
                GL11.glDepthMask(savedDepthMask);
                if (savedScissor) {
                    GL11.glEnable(GL11.GL_SCISSOR_TEST);
                } else {
                    GL11.glDisable(GL11.GL_SCISSOR_TEST);
                }
                if (savedDepth) {
                    GL11.glEnable(GL11.GL_DEPTH_TEST);
                } else {
                    GL11.glDisable(GL11.GL_DEPTH_TEST);
                }
                if (savedBlend) {
                    GL11.glEnable(GL11.GL_BLEND);
                } else {
                    GL11.glDisable(GL11.GL_BLEND);
                }
                if (savedCull) {
                    GL11.glEnable(GL11.GL_CULL_FACE);
                } else {
                    GL11.glDisable(GL11.GL_CULL_FACE);
                }
                if (savedStencil) {
                    GL11.glEnable(GL11.GL_STENCIL_TEST);
                } else {
                    GL11.glDisable(GL11.GL_STENCIL_TEST);
                }
                GL11.glStencilMask(0xFF);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, savedTex0);
                GL13.glActiveTexture(savedActiveTex);
                GL30.glBindVertexArray(savedVao);
                GL20.glUseProgram(savedProgram);
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, savedDrawFbo);
                GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, savedReadFbo);
                GL11.glViewport(prevVp.get(0), prevVp.get(1), prevVp.get(2), prevVp.get(3));
            }
        }
    }

    // endregion

    // region Async PBO polling & snapshot publishing

    private void pollReadyReadbacks(Screen screen) {
        pboRing.pollLatestReady((rgba, gridW, gridH, screenW, screenH, cellSize) -> {
            if (screen != trackedScreen) {
                return;
            }
            long startNs = System.nanoTime();
            ScreenExclusionLeaseRegistry.EffectiveConfig config = registry.resolveFor(screen);
            if (!config.active()) {
                return;
            }
            OccupancyGridDecoder.DecodedGrid decoded = OccupancyGridDecoder
                    .decodeRgbaGrid(rgba, gridW, gridH, screenW, screenH, cellSize);
            OccupancyBitmap merged = decoded.bitmap();
            if (config.includeKnownBounds()) {
                markKnownBounds(screen, merged);
            }

            OccupancyStabilizer.Result stable = stabilizer
                    .observe(merged, screenW, screenH, config.releaseHysteresisFrames());
            // Keep reactive capture active for the few remaining hysteresis frames so vacated UI
            // (e.g. JEI hiding its bookmark bar behind an opened panel) settles in ~2-4 frames
            // instead of waiting for 45-frame idle heartbeats. Zero cost once steady.
            if (stable.hasPendingRelease() && config.cadence() != CaptureCadence.onDemand) {
                burstRemaining = Math.max(burstRemaining, 1);
            }
            lastGridWidth = gridW;
            lastGridHeight = gridH;
            lastBaselineLevel = decoded.baselineLevel();
            lastDecodeMicros = Math.max(0L, (System.nanoTime() - startNs) / 1000L);

            ScreenOccupancySnapshot prev = latestSnapshot;
            boolean upgradingFromFallback = prev == null || !prev.hasStencilData();
            if (!stable.changed() && !upgradingFromFallback) {
                if (prev != null && prev.baselineLevel() != decoded.baselineLevel()) {
                    latestSnapshot = new ScreenOccupancySnapshot(
                        prev.version(),
                        ScreenOccupancySnapshot.Source.stencilGpu,
                        prev.screenWidth(),
                        prev.screenHeight(),
                        prev.cellSize(),
                        decoded.baselineLevel(),
                        prev.bitmap(),
                        prev::rects,
                        prev.regionOfInterest()
                    );
                }
                return;
            }

            OccupancyBitmap stableBitmap = stable.stabilizedBitmap();
            int minCompCells = config.minComponentCells();
            int maxRects = config.maxRects();
            long nextVersion = latestSnapshot == null
                    ? Math.max(1L, stable.version())
                    : Math.max(latestSnapshot.version() + 1L, stable.version());
            ScreenOccupancySnapshot snapshot = new ScreenOccupancySnapshot(
                nextVersion,
                ScreenOccupancySnapshot.Source.stencilGpu,
                screenW,
                screenH,
                cellSize,
                decoded.baselineLevel(),
                stableBitmap,
                () -> SweepLineRectDecomposer.decompose(stableBitmap, screenW, screenH, minCompCells, maxRects),
                null
            );
            latestSnapshot = snapshot;
            registry.notifyUpdate(screen, snapshot);
        });
    }

    private void publishFallbackWarmStart(
        Screen screen,
        int screenW,
        int screenH,
        ScreenExclusionLeaseRegistry.EffectiveConfig config
    ) {
        if (!config.includeKnownBounds()) {
            return;
        }
        Optional<Rect2i> resolved = ScreenBoundsResolver.resolveVanilla(screen);
        if (resolved.isEmpty()) {
            return;
        }
        Rect2i raw = resolved.get();
        Rect bounds = new Rect(raw.getX(), raw.getY(), raw.getWidth(), raw.getHeight());
        OccupancyBitmap bitmap = new OccupancyBitmap(screenW, screenH, config.cellSize());
        bitmap.mark(bounds);
        ScreenOccupancySnapshot snapshot = new ScreenOccupancySnapshot(
            1L,
            ScreenOccupancySnapshot.Source.fallback,
            screenW,
            screenH,
            config.cellSize(),
            0,
            bitmap,
            List.of(bounds),
            null
        );
        latestSnapshot = snapshot;
        registry.notifyUpdate(screen, snapshot);
    }

    private static void markKnownBounds(Screen screen, OccupancyBitmap bitmap) {
        ScreenBoundsResolver.resolveVanilla(screen).ifPresent(
            r -> bitmap.mark(new Rect(r.getX(), r.getY(), r.getWidth(), r.getHeight()))
        );
    }

    // endregion

    // region Cleanup & idle reclaim

    private void resetScreenTracking() {
        trackedScreen = null;
        trackedScreenWidth = -1;
        trackedScreenHeight = -1;
        trackedFbWidth = -1;
        trackedFbHeight = -1;
        trackedCellSize = -1;
        latestSnapshot = null;
        burstRemaining = 0;
        stabilizer.reset();
        if (RenderSystem.isOnRenderThread()) {
            pboRing.discardPending();
        }
    }

    private void maybeReclaimIdleResources() {
        if (registry.activeCount() > 0 || !target.isAllocated()) {
            return;
        }
        if (lastActiveNanos > 0L && (System.nanoTime() - lastActiveNanos) >= idleReclaimNanos) {
            releaseGlResourcesOnRenderThread();
        }
    }

    private void releaseGlResourcesAsync() {
        resetScreenTracking();
        if (RenderSystem.isOnRenderThread()) {
            releaseGlResourcesOnRenderThread();
        } else {
            RenderSystem.recordRenderCall(this::releaseGlResourcesOnRenderThread);
        }
    }

    private void releaseGlResourcesOnRenderThread() {
        pboRing.close();
        target.close();
        shaders.close();
        StencilCaptureBridge.setTargetAllocated(false);
        lastActiveNanos = 0L;
    }

    // endregion
}
