package dev.vfyjxf.cloudlib.api.ui.canvas;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import dev.vfyjxf.cloudlib.api.math.FloatPos;
import dev.vfyjxf.cloudlib.api.math.Pos;
import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.base.UiScaleScope;
import dev.vfyjxf.cloudlib.api.ui.base.Viewport;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.inworld.anim.GuideLineSdf;
import dev.vfyjxf.cloudlib.api.ui.inworld.render.RenderStats;
import dev.vfyjxf.cloudlib.api.ui.texture.BatchableTexture;
import dev.vfyjxf.cloudlib.api.ui.texture.SizedTexture;
import dev.vfyjxf.cloudlib.api.ui.texture.VisualTexture;
import dev.vfyjxf.cloudlib.util.ScreenUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.opengl.GL11;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/**
 * Rendering canvas with transform, clip and automatic batch rendering.
 */
@SuppressWarnings({"unused", "UnusedReturnValue"})
public final class SceneCanvas {

    public static SceneCanvas create(GuiGraphics graphics) {
        return new SceneCanvas(graphics);
    }

    private final GuiGraphics graphics;
    private final GuiGraphics forwardedGraphics;
    /**
     * The forwarded channel's own batch source — see {@link ForwardedBufferSource} for why a fade
     * cannot drain through the canvas's source.
     */
    private final ForwardedBufferSource forwardedSource;
    private final ClipStack clipStack = new ClipStack();
    private boolean forwardedActive = false;
    private boolean forwardedLayered = false;
    private boolean forwardedClipApplied = false;
    private boolean graphicsBufferDirty = false;
    private boolean depthBufferDirty = true;

    // Render transform stack (render-only effects)
    private final Deque<Matrix4f> transformStack = new ArrayDeque<>();
    private Matrix4f currentTransform = new Matrix4f();

    private final Vector4f transformTemp = new Vector4f();
    private final Vector4f batchTransformTemp = new Vector4f();

    private int currentColor = 0xFFFFFFFF;

    private float zOffset = 0f;

    /**
     * When true, flushes keep the depth buffer untouched and leave the depth
     * test enabled. Required when this canvas renders in world space (inside a
     * {@code RenderLevelStageEvent}), where the default GUI layering behaviour —
     * clearing the depth buffer and disabling the depth test — would destroy
     * the level's depth information.
     */
    private boolean preserveDepth = false;

    /**
     * The supersample factor of the render target this canvas draws into —
     * {@code 1} for the main GUI framebuffer, {@code ss} while an offscreen
     * surface rasterizes at {@code ss} texels per logical pixel. SDF shader
     * smoothing follows the target's actual texel density (see
     * {@link #getSmoothing}) so antialiased edges stay calibrated to one
     * target texel instead of the window's GUI scale.
     */
    private float targetSupersample = 1f;

    /**
     * Whether this canvas draws into an offscreen surface — set by
     * {@link #targetSupersample(float)}, the offscreen path's declaration.
     * The two target kinds carry different densities: the main GUI
     * framebuffer rasterizes at {@code guiScale} pixels per logical pixel,
     * an offscreen surface at its own {@code ss} texels per logical pixel,
     * with the window's guiScale irrelevant inside the FBO.
     */
    private boolean offscreenTarget;

    private final BatchState batchState = new BatchState();

    private SceneCanvas(GuiGraphics graphics) {
        this.graphics = graphics;
        this.forwardedSource = ForwardedBufferSource.shared();
        this.forwardedGraphics = new GuiGraphics(Minecraft.getInstance(), forwardedSource);
    }

    /**
     * Switches this canvas into depth-preserving mode for in-world rendering.
     * Canvas quads are then depth-tested against the world and occluded
     * correctly by terrain, at the cost of zOffset layering no longer
     * overriding world depth.
     */
    public SceneCanvas preserveDepth() {
        this.preserveDepth = true;
        return this;
    }

    /**
     * Declares the supersample factor of the offscreen render target this
     * canvas draws into — {@code ss} texels per logical pixel. SDF smoothing
     * then follows the surface's own texel density; the window's guiScale
     * never enters the FBO. A canvas that never calls this draws into the
     * main GUI framebuffer and keeps the {@code 1/guiScale} smoothing.
     */
    public SceneCanvas targetSupersample(float supersample) {
        this.targetSupersample = Math.max(1f, supersample);
        this.offscreenTarget = true;
        return this;
    }

    // region batch

    private static final class BatchState {
        /**
         * Stores a textured quad with pre-transformed vertex positions.
         * Vertices are stored in order: bottom-left, bottom-right, top-right, top-left.
         */
        private record TexturedQuad(
            float x0,
            float y0,
            float x1,
            float y1,
            float x2,
            float y2,
            float x3,
            float y3,
            float u0,
            float v0,
            float u1,
            float v1,
            int color
        ) {}

        /**
         * Stores a colored quad with pre-transformed vertex positions
         * and per-vertex colours (for gradients, lines, etc.).
         * Vertices are stored in order: bottom-left, bottom-right, top-right, top-left.
         */
        private record ColoredQuad(
            float x0,
            float y0,
            float x1,
            float y1,
            float x2,
            float y2,
            float x3,
            float y3,
            int c0,
            int c1,
            int c2,
            int c3
        ) {
            /**
             * Uniform-colour convenience.
             */
            ColoredQuad(float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3, int color) {
                this(x0, y0, x1, y1, x2, y2, x3, y3, color, color, color, color);
            }
        }

        // ── Command-based batch ────────────────────────────────────────
        // Quads are stored in submission order, grouped into consecutive
        // runs of the same type.  At flush time each run becomes one GPU
        // draw call, but we never force an intermediate flush when
        // switching between colored ↔ textured quads.

        /**
         * Marker interface for submission-ordered draw commands.
         */
        private interface BatchCommand {}

        private static final class TexturedBatch implements BatchCommand {
            final ResourceLocation texture;
            final List<TexturedQuad> quads = new ArrayList<>();

            TexturedBatch(ResourceLocation texture) {
                this.texture = texture;
            }
        }

        private static final class ColoredBatch implements BatchCommand {
            final List<ColoredQuad> quads = new ArrayList<>();
        }

        final List<BatchCommand> commands = new ArrayList<>();

        void addTextured(
            ResourceLocation texture,
            float x0,
            float y0,
            float x1,
            float y1,
            float x2,
            float y2,
            float x3,
            float y3,
            float u0,
            float v0,
            float u1,
            float v1,
            int color
        ) {
            var quad = new TexturedQuad(x0, y0, x1, y1, x2, y2, x3, y3, u0, v0, u1, v1, color);
            if (!commands.isEmpty()) {
                var last = commands.get(commands.size() - 1);
                if (last instanceof TexturedBatch tb && tb.texture.equals(texture)) {
                    tb.quads.add(quad);
                    return;
                }
            }
            var batch = new TexturedBatch(texture);
            batch.quads.add(quad);
            commands.add(batch);
        }

        void addColored(float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3, int color) {
            addColoredQuad(new ColoredQuad(x0, y0, x1, y1, x2, y2, x3, y3, color));
        }

        void addColoredGradient(
            float x0,
            float y0,
            float x1,
            float y1,
            float x2,
            float y2,
            float x3,
            float y3,
            int c0,
            int c1,
            int c2,
            int c3
        ) {
            addColoredQuad(new ColoredQuad(x0, y0, x1, y1, x2, y2, x3, y3, c0, c1, c2, c3));
        }

        private void addColoredQuad(ColoredQuad quad) {
            if (!commands.isEmpty()) {
                var last = commands.get(commands.size() - 1);
                if (last instanceof ColoredBatch cb) {
                    cb.quads.add(quad);
                    return;
                }
            }
            var batch = new ColoredBatch();
            batch.quads.add(quad);
            commands.add(batch);
        }

        boolean isEmpty() {
            return commands.isEmpty();
        }

        void clear() {
            commands.clear();
        }
    }

    private final BatchableTexture.VertexEmitter batchEmitter = new BatchableTexture.VertexEmitter() {
        @Override
        public void textured(
            ResourceLocation texture,
            float x,
            float y,
            float width,
            float height,
            float u0,
            float v0,
            float u1,
            float v1,
            int color
        ) {
            if (width <= 0 || height <= 0) {
                return;
            }
            Matrix4f transform = currentTransform;
            float blX;
            float blY;
            float brX;
            float brY;
            float trX;
            float trY;
            float tlX;
            float tlY;
            if (isPure2dScaleTranslate(transform)) {
                float sx = transform.m00();
                float sy = transform.m11();
                float tx = transform.m30();
                float ty = transform.m31();
                float x0 = x * sx + tx;
                float x1 = (x + width) * sx + tx;
                float y0 = y * sy + ty;
                float y1 = (y + height) * sy + ty;
                blX = x0;
                blY = y1;
                brX = x1;
                brY = y1;
                trX = x1;
                trY = y0;
                tlX = x0;
                tlY = y0;
            } else {
                transform.transform(batchTransformTemp.set(x, y + height, 0, 1));
                blX = batchTransformTemp.x;
                blY = batchTransformTemp.y;
                transform.transform(batchTransformTemp.set(x + width, y + height, 0, 1));
                brX = batchTransformTemp.x;
                brY = batchTransformTemp.y;
                transform.transform(batchTransformTemp.set(x + width, y, 0, 1));
                trX = batchTransformTemp.x;
                trY = batchTransformTemp.y;
                transform.transform(batchTransformTemp.set(x, y, 0, 1));
                tlX = batchTransformTemp.x;
                tlY = batchTransformTemp.y;
            }
            if (quadOutsideClip(blX, blY, brX, brY, trX, trY, tlX, tlY)) {
                return;
            }
            batchState.addTextured(texture, blX, blY, brX, brY, trX, trY, tlX, tlY, u0, v0, u1, v1, color);
        }

        @Override
        public void colored(float x, float y, float width, float height, int color) {
            if (width <= 0 || height <= 0) {
                return;
            }
            Matrix4f transform = currentTransform;
            float blX;
            float blY;
            float brX;
            float brY;
            float trX;
            float trY;
            float tlX;
            float tlY;
            if (isPure2dScaleTranslate(transform)) {
                float sx = transform.m00();
                float sy = transform.m11();
                float tx = transform.m30();
                float ty = transform.m31();
                float x0 = x * sx + tx;
                float x1 = (x + width) * sx + tx;
                float y0 = y * sy + ty;
                float y1 = (y + height) * sy + ty;
                blX = x0;
                blY = y1;
                brX = x1;
                brY = y1;
                trX = x1;
                trY = y0;
                tlX = x0;
                tlY = y0;
            } else {
                transform.transform(batchTransformTemp.set(x, y + height, 0, 1));
                blX = batchTransformTemp.x;
                blY = batchTransformTemp.y;
                transform.transform(batchTransformTemp.set(x + width, y + height, 0, 1));
                brX = batchTransformTemp.x;
                brY = batchTransformTemp.y;
                transform.transform(batchTransformTemp.set(x + width, y, 0, 1));
                trX = batchTransformTemp.x;
                trY = batchTransformTemp.y;
                transform.transform(batchTransformTemp.set(x, y, 0, 1));
                tlX = batchTransformTemp.x;
                tlY = batchTransformTemp.y;
            }
            if (quadOutsideClip(blX, blY, brX, brY, trX, trY, tlX, tlY)) {
                return;
            }
            batchState.addColored(blX, blY, brX, brY, trX, trY, tlX, tlY, color);
        }
    };

    private static boolean isPure2dScaleTranslate(Matrix4f m) {
        return m.m01() == 0f && m.m10() == 0f && m.m02() == 0f && m.m12() == 0f && m.m20() == 0f && m.m21() == 0f && m.m33() == 1f;
    }

    private boolean quadOutsideClip(float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3) {
        Rect clip = clipStack.current();
        if (clip == null) {
            return false;
        }
        float minX = Math.min(Math.min(x0, x1), Math.min(x2, x3));
        float maxX = Math.max(Math.max(x0, x1), Math.max(x2, x3));
        float minY = Math.min(Math.min(y0, y1), Math.min(y2, y3));
        float maxY = Math.max(Math.max(y0, y1), Math.max(y2, y3));
        return maxX <= clip.x() || minX >= clip.right() || maxY <= clip.y() || minY >= clip.bottom();
    }

    public BatchableTexture.VertexEmitter emitter() {
        return batchEmitter;
    }

    /**
     * Flushes all pending batch operations and submits them to the GPU.
     * <p>
     * Iterates over the submission-ordered command list, emitting one draw call
     * per consecutive run of same-type quads.  This avoids the previous
     * flush-on-type-switch overhead while preserving correct painter's-algorithm
     * draw order.
     */
    public void flushBatch() {
        flushForwardedDraw();
        flushCanvasBatch();
    }

    private void flushCanvasBatch() {
        if (batchState.isEmpty()) {
            if (graphicsBufferDirty) {
                graphics.flush();
                graphicsBufferDirty = false;
                RenderStats.textBatchFlushed();
            }
            return;
        }

        // Flush MC's internal text/sprite buffer first so pending vanilla
        // vertices keep their painter order relative to the canvas batch.
        if (graphicsBufferDirty) {
            graphics.flush();
            graphicsBufferDirty = false;
            RenderStats.textBatchFlushed();
        }

        // Canvas quads are 2D painter-order UI. They must not write depth, otherwise
        // later layered item renders can be hidden while their decoration text remains visible.
        // In world-space mode the depth buffer belongs to the level — keep it.
        // Save and restore the test state: a canvas flushed mid world-render
        // (e.g. an FBO panel) must not leak disabled depth testing into the
        // passes that follow — they would x-ray straight through the level.
        boolean prevDepthTest = GL11.glGetBoolean(GL11.GL_DEPTH_TEST);
        if (!preserveDepth) {
            if (depthBufferDirty) {
                RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
                depthBufferDirty = false;
            }
            RenderSystem.disableDepthTest();
        } else {
            RenderSystem.enableDepthTest();
        }

        applyScissor();
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, zOffset);
        Matrix4f matrix = graphics.pose().last().pose();

        for (var cmd : batchState.commands) {
            if (cmd instanceof BatchState.TexturedBatch tb) {
                RenderSystem.setShaderTexture(0, tb.texture);
                RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
                RenderSystem.enableBlend();
                // true src-over on BOTH channels — vanilla defaultBlendFunc
                // uses (ONE, ZERO) alpha which would overwrite the target's
                // coverage; an offscreen UI surface must accumulate it
                RenderSystem.blendFuncSeparate(
                    GlStateManager.SourceFactor.SRC_ALPHA,
                    GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ONE,
                    GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA
                );

                BufferBuilder buffer = Tesselator.getInstance()
                        .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);

                for (var quad : tb.quads) {
                    int c = quad.color;
                    float a = ((c >> 24) & 0xFF) / 255f;
                    float r = ((c >> 16) & 0xFF) / 255f;
                    float g = ((c >> 8) & 0xFF) / 255f;
                    float b = (c & 0xFF) / 255f;

                    buffer.addVertex(matrix, quad.x0, quad.y0, 0).setUv(quad.u0, quad.v1).setColor(r, g, b, a);
                    buffer.addVertex(matrix, quad.x1, quad.y1, 0).setUv(quad.u1, quad.v1).setColor(r, g, b, a);
                    buffer.addVertex(matrix, quad.x2, quad.y2, 0).setUv(quad.u1, quad.v0).setColor(r, g, b, a);
                    buffer.addVertex(matrix, quad.x3, quad.y3, 0).setUv(quad.u0, quad.v0).setColor(r, g, b, a);
                }

                MeshData meshData = buffer.build();
                if (meshData != null) BufferUploader.drawWithShader(meshData);
            } else if (cmd instanceof BatchState.ColoredBatch cb) {
                RenderSystem.setShader(GameRenderer::getPositionColorShader);
                RenderSystem.enableBlend();
                RenderSystem.blendFuncSeparate(
                    GlStateManager.SourceFactor.SRC_ALPHA,
                    GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ONE,
                    GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA
                );

                BufferBuilder buffer = Tesselator.getInstance()
                        .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

                for (var quad : cb.quads) {
                    addColorVertex(buffer, matrix, quad.x0, quad.y0, quad.c0);
                    addColorVertex(buffer, matrix, quad.x1, quad.y1, quad.c1);
                    addColorVertex(buffer, matrix, quad.x2, quad.y2, quad.c2);
                    addColorVertex(buffer, matrix, quad.x3, quad.y3, quad.c3);
                }

                MeshData meshData = buffer.build();
                if (meshData != null) BufferUploader.drawWithShader(meshData);
            }
        }

        graphics.pose().popPose();
        restoreScissor();

        if (prevDepthTest) RenderSystem.enableDepthTest();
        else RenderSystem.disableDepthTest();

        // each same-type run became one draw call above — the frame-cost gauge
        RenderStats.canvasBatchesFlushed(batchState.commands.size());
        batchState.clear();
    }

    /**
     * Adds a single colour vertex to the buffer.
     */
    private static void addColorVertex(BufferBuilder buffer, Matrix4f matrix, float x, float y, int c) {
        float a = ((c >> 24) & 0xFF) / 255f;
        float r = ((c >> 16) & 0xFF) / 255f;
        float g = ((c >> 8) & 0xFF) / 255f;
        float b = (c & 0xFF) / 255f;
        buffer.addVertex(matrix, x, y, 0).setColor(r, g, b, a);
    }

    // endregion

    // region render - drawing API

    /**
     * Shared pass-through graphics for forwarded vanilla / interop rendering.
     * Pose is synchronized to the current canvas transform before returning.
     */
    public GuiGraphics graphics() {
        return beginForwardedDraw(false);
    }

    /**
     * Shared pass-through graphics for layered vanilla / interop rendering.
     * Pose is synchronized to the current canvas transform before returning.
     */
    public GuiGraphics layeredGraphics() {
        return beginForwardedDraw(true);
    }

    // region color

    /**
     * Sets the canvas tint: every subsequent draw multiplies its own color by
     * it — fills, text, gradients, lines, freeform quads and shader shapes
     * alike — until the next {@link #color} or {@link #resetColor}. This is
     * how a subtree-wide fade composes with each widget's own colors: set the
     * tint (scaled alpha, white channels) around the subtree's render.
     * <p>
     * Texture-only primitives ({@link #texture}, {@link #quad},
     * {@link #sprite}) carry no color of their own, so the tint is their
     * color. Forwarded vanilla rendering ({@link #graphics},
     * {@link #renderItem}, …) cannot be tinted. The default (and
     * {@link #resetColor}) white tint draws everything unchanged.
     */
    public SceneCanvas color(int argb) {
        this.currentColor = argb;
        return this;
    }

    public SceneCanvas resetColor() {
        this.currentColor = 0xFFFFFFFF;
        return this;
    }

    public int currentColor() {
        return currentColor;
    }

    /**
     * Multiplies two ARGB colors per channel — the tint arithmetic behind
     * {@link #color(int)}. Public so callers can predict a tinted draw's
     * effective color (paint-level assertions included).
     */
    public static int multiplyColor(int base, int tint) {
        if (tint == 0xFFFFFFFF) return base;
        int a = channel(((base >>> 24) & 0xFF) * ((tint >>> 24) & 0xFF));
        int r = channel(((base >>> 16) & 0xFF) * ((tint >>> 16) & 0xFF));
        int g = channel(((base >>> 8) & 0xFF) * ((tint >>> 8) & 0xFF));
        int b = channel((base & 0xFF) * (tint & 0xFF));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int channel(int product) {
        return (product + 127) / 255;
    }

    /** The passed color multiplied by the current tint. */
    private int tint(int argb) {
        return multiplyColor(argb, currentColor);
    }

    // endregion

    /**
     * Executes a draw call with transform and clip applied.
     */
    public SceneCanvas batch(Runnable drawCall) {
        directDraw(drawCall);
        return this;
    }

    public Matrix4f pose() {
        return graphics.pose().last().pose();
    }

    public Matrix4f combinedPose() {
        Matrix4f combined = new Matrix4f(graphics.pose().last().pose());
        combined.mul(localTransform());
        return combined;
    }

    private Matrix4f localTransform() {
        return new Matrix4f(currentTransform);
    }

    // region texture

    public SceneCanvas texture(VisualTexture texture, int x, int y, int width, int height) {
        if (width <= 0 || height <= 0 || texture.isEmpty()) {
            return this;
        }
        flushForwardedDraw();
        // Check if texture supports batching
        if (texture instanceof BatchableTexture batchable && batchable.supportsBatching()) {
            batchable.emit(batchEmitter, x, y, width, height, currentColor);
        } else {
            directDraw(() -> {
                if (currentColor != 0xFFFFFFFF) {
                    float a = ((currentColor >> 24) & 0xFF) / 255f;
                    float r = ((currentColor >> 16) & 0xFF) / 255f;
                    float g = ((currentColor >> 8) & 0xFF) / 255f;
                    float b = (currentColor & 0xFF) / 255f;
                    RenderSystem.enableBlend();
                    RenderSystem.setShaderColor(r, g, b, a);
                    texture.render(graphics, x, y, width, height);
                    RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                } else {
                    texture.render(graphics, x, y, width, height);
                }
            });
        }
        return this;
    }

    public <T extends SizedTexture> SceneCanvas texture(T texture, int x, int y) {
        return texture(texture, x, y, texture.width(), texture.height());
    }

    public SceneCanvas quad(
        ResourceLocation texture,
        int x,
        int y,
        int width,
        int height,
        float u0,
        float v0,
        float u1,
        float v1
    ) {
        if (width <= 0 || height <= 0) {
            return this;
        }
        flushForwardedDraw();
        batchEmitter.textured(texture, x, y, width, height, u0, v0, u1, v1, currentColor);
        return this;
    }

    public SceneCanvas quad(
        ResourceLocation texture,
        int x,
        int y,
        int width,
        int height,
        int u,
        int v,
        int regionWidth,
        int regionHeight,
        int textureWidth,
        int textureHeight
    ) {
        float u0 = (float) u / textureWidth;
        float v0 = (float) v / textureHeight;
        float u1 = (float) (u + regionWidth) / textureWidth;
        float v1 = (float) (v + regionHeight) / textureHeight;
        return quad(texture, x, y, width, height, u0, v0, u1, v1);
    }

    public SceneCanvas sprite(ResourceLocation spriteLocation, int x, int y, int width, int height) {
        var minecraft = Minecraft.getInstance();
        var guiSprites = minecraft.getGuiSprites();
        var sprite = guiSprites.getSprite(spriteLocation);
        return sprite(sprite, x, y, width, height);
    }

    public SceneCanvas sprite(TextureAtlasSprite sprite, int x, int y, int width, int height) {
        if (width <= 0 || height <= 0) {
            return this;
        }
        flushForwardedDraw();
        batchEmitter.textured(
            sprite.atlasLocation(),
            x,
            y,
            width,
            height,
            sprite.getU0(),
            sprite.getV0(),
            sprite.getU1(),
            sprite.getV1(),
            currentColor
        );
        return this;
    }

    public SceneCanvas blit(
        ResourceLocation texture,
        int x,
        int y,
        int width,
        int height,
        int u,
        int v,
        int regionWidth,
        int regionHeight,
        int textureWidth,
        int textureHeight
    ) {
        return quad(texture, x, y, width, height, u, v, regionWidth, regionHeight, textureWidth, textureHeight);
    }

    public SceneCanvas blit(
        ResourceLocation texture,
        int x,
        int y,
        int u,
        int v,
        int width,
        int height,
        int textureWidth,
        int textureHeight
    ) {
        return quad(texture, x, y, width, height, u, v, width, height, textureWidth, textureHeight);
    }

    public SceneCanvas blitSprite(ResourceLocation spriteLocation, int x, int y, int width, int height) {
        return sprite(spriteLocation, x, y, width, height);
    }

    // endregion

    // region fill & shape

    public SceneCanvas fill(int x, int y, int width, int height, int color) {
        if (width <= 0 || height <= 0) {
            return this;
        }
        flushForwardedDraw();
        batchEmitter.colored(x, y, width, height, tint(color));
        return this;
    }

    public SceneCanvas fill(Rect rect, int color) {
        return fill(rect.x(), rect.y(), rect.width(), rect.height(), color);
    }

    /**
     * Fills a rectangle with a four-corner gradient.  <strong>Batchable</strong>
     * — the quad is placed into the coloured batch with per-vertex colours.
     *
     * @param colorTL top-left color (ARGB)
     * @param colorTR top-right color (ARGB)
     * @param colorBL bottom-left color (ARGB)
     * @param colorBR bottom-right color (ARGB)
     */
    public SceneCanvas fillGradient(
        int x,
        int y,
        int width,
        int height,
        int colorTL,
        int colorTR,
        int colorBL,
        int colorBR
    ) {
        if (width <= 0 || height <= 0) {
            return this;
        }
        flushForwardedDraw();
        Matrix4f transform = currentTransform;
        float blX;
        float blY;
        float brX;
        float brY;
        float trX;
        float trY;
        float tlX;
        float tlY;
        if (isPure2dScaleTranslate(transform)) {
            float sx = transform.m00();
            float sy = transform.m11();
            float tx = transform.m30();
            float ty = transform.m31();
            float x0 = x * sx + tx;
            float x1 = (x + width) * sx + tx;
            float y0 = y * sy + ty;
            float y1 = (y + height) * sy + ty;
            blX = x0;
            blY = y1;
            brX = x1;
            brY = y1;
            trX = x1;
            trY = y0;
            tlX = x0;
            tlY = y0;
        } else {
            transform.transform(batchTransformTemp.set(x, y + height, 0, 1));
            blX = batchTransformTemp.x;
            blY = batchTransformTemp.y;
            transform.transform(batchTransformTemp.set(x + width, y + height, 0, 1));
            brX = batchTransformTemp.x;
            brY = batchTransformTemp.y;
            transform.transform(batchTransformTemp.set(x + width, y, 0, 1));
            trX = batchTransformTemp.x;
            trY = batchTransformTemp.y;
            transform.transform(batchTransformTemp.set(x, y, 0, 1));
            tlX = batchTransformTemp.x;
            tlY = batchTransformTemp.y;
        }
        if (quadOutsideClip(blX, blY, brX, brY, trX, trY, tlX, tlY)) {
            return this;
        }
        batchState.addColoredGradient(
            blX,
            blY,
            brX,
            brY,
            trX,
            trY,
            tlX,
            tlY,
            tint(colorBL),
            tint(colorBR),
            tint(colorTR),
            tint(colorTL)
        );
        return this;
    }

    /**
     * Fills a vertical gradient (top to bottom). Convenience for {@link #fillGradient(int, int, int, int, int, int, int, int)}.
     */
    public SceneCanvas fillGradient(int x, int y, int width, int height, int colorTop, int colorBottom) {
        return fillGradient(x, y, width, height, colorTop, colorTop, colorBottom, colorBottom);
    }

    /**
     * Strokes a rectangle outline with the given thickness.
     */
    public SceneCanvas strokeRect(int x, int y, int width, int height, int color, int thickness) {
        fill(x, y, width, thickness, color); // top
        fill(x, y + height - thickness, width, thickness, color); // bottom
        fill(x, y + thickness, thickness, height - 2 * thickness, color); // left
        fill(x + width - thickness, y + thickness, thickness, height - 2 * thickness, color); // right
        return this;
    }

    public SceneCanvas strokeRect(int x, int y, int width, int height, int color) {
        return strokeRect(x, y, width, height, color, 1);
    }

    public SceneCanvas strokeRect(Rect rect, int color, int thickness) {
        return strokeRect(rect.x(), rect.y(), rect.width(), rect.height(), color, thickness);
    }

    public SceneCanvas strokeRect(Rect rect, int color) {
        return strokeRect(rect, color, 1);
    }

    /**
     * Draws a straight line between two points with the given thickness.
     * <strong>Batchable</strong> — the rotated quad is placed into the coloured
     * batch alongside regular {@link #fill} quads.
     */
    public SceneCanvas line(float x1, float y1, float x2, float y2, float thickness, int color) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1e-6f) return this;
        flushForwardedDraw();
        float nx = -dy / len * thickness * 0.5f;
        float ny = dx / len * thickness * 0.5f;
        Matrix4f transform = currentTransform;
        float v0x;
        float v0y;
        float v1x;
        float v1y;
        float v2x;
        float v2y;
        float v3x;
        float v3y;
        if (isPure2dScaleTranslate(transform)) {
            float sx = transform.m00();
            float sy = transform.m11();
            float tx = transform.m30();
            float ty = transform.m31();
            v0x = (x1 + nx) * sx + tx;
            v0y = (y1 + ny) * sy + ty;
            v1x = (x2 + nx) * sx + tx;
            v1y = (y2 + ny) * sy + ty;
            v2x = (x2 - nx) * sx + tx;
            v2y = (y2 - ny) * sy + ty;
            v3x = (x1 - nx) * sx + tx;
            v3y = (y1 - ny) * sy + ty;
        } else {
            transform.transform(batchTransformTemp.set(x1 + nx, y1 + ny, 0, 1));
            v0x = batchTransformTemp.x;
            v0y = batchTransformTemp.y;
            transform.transform(batchTransformTemp.set(x2 + nx, y2 + ny, 0, 1));
            v1x = batchTransformTemp.x;
            v1y = batchTransformTemp.y;
            transform.transform(batchTransformTemp.set(x2 - nx, y2 - ny, 0, 1));
            v2x = batchTransformTemp.x;
            v2y = batchTransformTemp.y;
            transform.transform(batchTransformTemp.set(x1 - nx, y1 - ny, 0, 1));
            v3x = batchTransformTemp.x;
            v3y = batchTransformTemp.y;
        }
        if (quadOutsideClip(v0x, v0y, v1x, v1y, v2x, v2y, v3x, v3y)) {
            return this;
        }
        batchState.addColored(v0x, v0y, v1x, v1y, v2x, v2y, v3x, v3y, tint(color));
        return this;
    }

    public SceneCanvas line(int x1, int y1, int x2, int y2, int color) {
        return line(x1, y1, x2, y2, 1f, color);
    }

    /**
     * Adds a single four-vertex quad to the colored batch — the
     * freeform primitive behind joined strokes and other non-rectangular
     * geometry. Vertices are given in local space in perimeter order
     * with one ARGB color each. <strong>Batchable</strong> — same path
     * as {@link #line}.
     * <p>
     * Winding is normalized to front-facing: face culling is ambient GL
     * state the canvas never touches, so a reversed perimeter would
     * silently vanish under an enabled cull face. Either perimeter
     * direction is accepted.
     */
    public SceneCanvas coloredQuad(
        float x0,
        float y0,
        float x1,
        float y1,
        float x2,
        float y2,
        float x3,
        float y3,
        int c0,
        int c1,
        int c2,
        int c3
    ) {
        flushForwardedDraw();
        Matrix4f transform = currentTransform;
        float v0x;
        float v0y;
        float v1x;
        float v1y;
        float v2x;
        float v2y;
        float v3x;
        float v3y;
        if (isPure2dScaleTranslate(transform)) {
            float sx = transform.m00();
            float sy = transform.m11();
            float tx = transform.m30();
            float ty = transform.m31();
            v0x = x0 * sx + tx;
            v0y = y0 * sy + ty;
            v1x = x1 * sx + tx;
            v1y = y1 * sy + ty;
            v2x = x2 * sx + tx;
            v2y = y2 * sy + ty;
            v3x = x3 * sx + tx;
            v3y = y3 * sy + ty;
        } else {
            transform.transform(batchTransformTemp.set(x0, y0, 0, 1));
            v0x = batchTransformTemp.x;
            v0y = batchTransformTemp.y;
            transform.transform(batchTransformTemp.set(x1, y1, 0, 1));
            v1x = batchTransformTemp.x;
            v1y = batchTransformTemp.y;
            transform.transform(batchTransformTemp.set(x2, y2, 0, 1));
            v2x = batchTransformTemp.x;
            v2y = batchTransformTemp.y;
            transform.transform(batchTransformTemp.set(x3, y3, 0, 1));
            v3x = batchTransformTemp.x;
            v3y = batchTransformTemp.y;
        }
        if (quadOutsideClip(v0x, v0y, v1x, v1y, v2x, v2y, v3x, v3y)) {
            return this;
        }
        // negative shoelace = visually CCW = GL front face — a reversed
        // perimeter is flipped back, keeping each color on its vertex
        float shoelace = v0x * v1y
                - v1x * v0y
                + v1x * v2y
                - v2x * v1y
                + v2x * v3y
                - v3x * v2y
                + v3x * v0y
                - v0x * v3y;
        if (shoelace > 0) {
            batchState.addColoredGradient(
                v0x,
                v0y,
                v3x,
                v3y,
                v2x,
                v2y,
                v1x,
                v1y,
                tint(c0),
                tint(c3),
                tint(c2),
                tint(c1)
            );
        } else {
            batchState.addColoredGradient(
                v0x,
                v0y,
                v1x,
                v1y,
                v2x,
                v2y,
                v3x,
                v3y,
                tint(c0),
                tint(c1),
                tint(c2),
                tint(c3)
            );
        }
        return this;
    }

    // region shader shapes

    /**
     * Emits a single quad with UV [0,1] mapping for shader-based drawing.
     * Uses {@link DefaultVertexFormat#POSITION_TEX} – all colour / shape
     * parameters are passed through uniforms, not vertex attributes.
     */
    private void drawShaderQuad(float x, float y, float width, float height) {
        RenderSystem.enableBlend();
        // true src-over on BOTH channels, same as the quad batch: a core
        // ShaderInstance never parses the json's "blend" block (that belongs
        // to post-effect shaders), so without an explicit func these quads
        // blend by whatever state the surrounding pass happened to leave
        RenderSystem.blendFuncSeparate(
            GlStateManager.SourceFactor.SRC_ALPHA,
            GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE,
            GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA
        );
        BufferBuilder buffer = Tesselator.getInstance()
                .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        Matrix4f matrix = graphics.pose().last().pose();
        buffer.addVertex(matrix, x, y + height, 0).setUv(0, 1);
        buffer.addVertex(matrix, x + width, y + height, 0).setUv(1, 1);
        buffer.addVertex(matrix, x + width, y, 0).setUv(1, 0);
        buffer.addVertex(matrix, x, y, 0).setUv(0, 0);
        MeshData meshData = buffer.build();
        if (meshData != null) BufferUploader.drawWithShader(meshData);
    }

    /**
     * Returns the AA smoothing width in logical pixels for the target this
     * canvas draws into — one target texel expressed in logical units. The
     * two target kinds differ in what a texel is: the main GUI framebuffer
     * rasterizes at {@code guiScale} framebuffer pixels per logical pixel
     * ({@code 1/guiScale}), an offscreen surface at its own
     * {@code targetSupersample} texels per logical pixel with the window's
     * guiScale irrelevant inside the FBO ({@code 1/ss}) — SDF sizes are
     * logical pixels, so the half-width must match the density actually
     * being rasterized, never a product of the two.
     */
    private float getSmoothing() {
        if (offscreenTarget) {
            return offscreenSmoothing(targetSupersample);
        }
        float fallbackScale = (float) Minecraft.getInstance().getWindow().getGuiScale();
        return smoothing(UiScaleScope.currentEffectiveDensity(fallbackScale));
    }

    /** The main-GUI-target smoothing: {@code 1/guiScale} logical px — one framebuffer pixel. */
    static float smoothing(float guiScale) {
        return 1.0f / Math.max(1f, guiScale);
    }

    /** The offscreen-surface smoothing: {@code 1/ss} logical px — one surface texel. */
    static float offscreenSmoothing(float targetSupersample) {
        return 1.0f / Math.max(1f, targetSupersample);
    }

    /**
     * The named uniform of {@code shader}. A name the shader's json does not
     * declare is a broken draw, so it fails here naming the uniform instead of
     * silently setting nothing.
     */
    private static Uniform uniform(ShaderInstance shader, String name) {
        Uniform uniform = shader.getUniform(name);
        if (uniform == null) {
            throw new IllegalStateException("Shader uniform not found: " + name);
        }
        return uniform;
    }

    /**
     * Decomposes an ARGB colour int and sets a vec4 uniform (r, g, b, a).
     */
    private static void setColorUniform(ShaderInstance shader, String name, int argb) {
        uniform(shader, name).set(
            ((argb >> 16) & 0xFF) / 255f,
            ((argb >> 8) & 0xFF) / 255f,
            (argb & 0xFF) / 255f,
            ((argb >> 24) & 0xFF) / 255f
        );
    }

    // region rounded rectangle

    /**
     * Draws a filled rounded rectangle with uniform corner radius.
     */
    public SceneCanvas roundedRect(int x, int y, int width, int height, float radius, int color) {
        return roundedRect(x, y, width, height, radius, radius, radius, radius, color, 0, 0);
    }

    /**
     * Draws a filled rounded rectangle with per-corner radii.
     */
    public SceneCanvas roundedRect(
        int x,
        int y,
        int width,
        int height,
        float radiusTL,
        float radiusTR,
        float radiusBR,
        float radiusBL,
        int color
    ) {
        return roundedRect(x, y, width, height, radiusTL, radiusTR, radiusBR, radiusBL, color, 0, 0);
    }

    /**
     * Draws a rounded rectangle with optional border (uniform radius).
     *
     * @param fillColor   interior fill colour (ARGB; alpha 0 for border-only)
     * @param borderWidth border thickness in pixels (0 = no border)
     * @param borderColor border colour (ARGB)
     */
    public SceneCanvas roundedRect(
        int x,
        int y,
        int width,
        int height,
        float radius,
        int fillColor,
        float borderWidth,
        int borderColor
    ) {
        return roundedRect(x, y, width, height, radius, radius, radius, radius, fillColor, borderWidth, borderColor);
    }

    /**
     * Draws a rounded rectangle with per-corner radii, optional border,
     * and optional texture clipping. All other rounded-rect overloads
     * delegate here. Not batchable.
     */
    public SceneCanvas roundedRect(
        int x,
        int y,
        int width,
        int height,
        float radiusTL,
        float radiusTR,
        float radiusBR,
        float radiusBL,
        int fillColor,
        float borderWidth,
        int borderColor
    ) {
        return roundedRectTextured(
            x,
            y,
            width,
            height,
            radiusTL,
            radiusTR,
            radiusBR,
            radiusBL,
            fillColor,
            borderWidth,
            borderColor,
            null
        );
    }

    /**
     * Draws a rounded rectangle with a texture bound to Sampler0.
     * The texture is clipped by the SDF shape and modulated by FillColor.
     *
     * @param texture texture to bind (or {@code null} for colour-only)
     */
    public SceneCanvas roundedRectTextured(
        int x,
        int y,
        int width,
        int height,
        float radius,
        int fillColor,
        float borderWidth,
        int borderColor,
        @Nullable ResourceLocation texture
    ) {
        return roundedRectTextured(
            x,
            y,
            width,
            height,
            radius,
            radius,
            radius,
            radius,
            fillColor,
            borderWidth,
            borderColor,
            texture
        );
    }

    /**
     * Most general rounded-rect overload with texture support.
     */
    public SceneCanvas roundedRectTextured(
        int x,
        int y,
        int width,
        int height,
        float radiusTL,
        float radiusTR,
        float radiusBR,
        float radiusBL,
        int fillColor,
        float borderWidth,
        int borderColor,
        @Nullable ResourceLocation texture
    ) {
        ShaderInstance shader = CloudShaders.roundedRect();
        if (shader == null) return this;

        directDraw(() -> {
            RenderSystem.setShader(() -> shader);
            setColorUniform(shader, "FillColor", tint(fillColor));
            uniform(shader, "Size").set((float) width, (float) height);
            uniform(shader, "Radii").set(radiusBR, radiusTR, radiusBL, radiusTL);
            uniform(shader, "BorderWidth").set(borderWidth);
            setColorUniform(shader, "BorderColor", tint(borderColor));
            uniform(shader, "Smoothing").set(getSmoothing());
            if (texture != null) {
                uniform(shader, "HasTexture").set(1);
                RenderSystem.setShaderTexture(0, texture);
            } else {
                uniform(shader, "HasTexture").set(0);
            }
            drawShaderQuad(x, y, width, height);
        });
        return this;
    }

    // endregion

    // region circle / ellipse

    /**
     * Draws a filled circle.
     */
    public SceneCanvas circle(float centerX, float centerY, float radius, int color) {
        return ellipse(centerX - radius, centerY - radius, radius * 2, radius * 2, color, 0, 0);
    }

    /**
     * Draws a circle with optional border.
     */
    public SceneCanvas circle(
        float centerX,
        float centerY,
        float radius,
        int fillColor,
        float borderWidth,
        int borderColor
    ) {
        return ellipse(centerX - radius, centerY - radius, radius * 2, radius * 2, fillColor, borderWidth, borderColor);
    }

    /**
     * Draws a filled ellipse fitting the given bounding box.
     */
    public SceneCanvas ellipse(float x, float y, float width, float height, int color) {
        return ellipse(x, y, width, height, color, 0, 0);
    }

    /**
     * Draws an ellipse with optional border and optional texture.
     */
    public SceneCanvas ellipse(
        float x,
        float y,
        float width,
        float height,
        int fillColor,
        float borderWidth,
        int borderColor
    ) {
        return ellipseTextured(x, y, width, height, fillColor, borderWidth, borderColor, null);
    }

    /**
     * Draws an ellipse with a texture bound to Sampler0.
     */
    public SceneCanvas ellipseTextured(
        float x,
        float y,
        float width,
        float height,
        int fillColor,
        float borderWidth,
        int borderColor,
        @Nullable ResourceLocation texture
    ) {
        ShaderInstance shader = CloudShaders.circle();
        if (shader == null) return this;

        directDraw(() -> {
            RenderSystem.setShader(() -> shader);
            setColorUniform(shader, "FillColor", tint(fillColor));
            uniform(shader, "Size").set(width, height);
            uniform(shader, "BorderWidth").set(borderWidth);
            setColorUniform(shader, "BorderColor", tint(borderColor));
            uniform(shader, "Smoothing").set(getSmoothing());
            if (texture != null) {
                uniform(shader, "HasTexture").set(1);
                RenderSystem.setShaderTexture(0, texture);
            } else {
                uniform(shader, "HasTexture").set(0);
            }
            drawShaderQuad(x, y, width, height);
        });
        return this;
    }

    // endregion

    // region bezier curves

    /**
     * Draws a quadratic Bézier curve with uniform colour. Not batchable.
     *
     * @param x0        start X
     * @param y0        start Y
     * @param cx        control point X
     * @param cy        control point Y
     * @param x1        end X
     * @param y1        end Y
     * @param lineWidth line thickness in pixels
     * @param color     stroke colour (ARGB)
     */
    public SceneCanvas bezierQuadratic(
        float x0,
        float y0,
        float cx,
        float cy,
        float x1,
        float y1,
        float lineWidth,
        int color
    ) {
        return bezierInternal(0, x0, y0, cx, cy, x1, y1, x1, y1, lineWidth, color, color, 0, 0);
    }

    /**
     * Draws a cubic Bézier curve with uniform colour. Not batchable.
     * <p>
     * For splines with gradient and glow, prefer
     * {@link #bezierCubic(float, float, float, float, float, float, float, float, float, int, int, float, int)}.
     */
    public SceneCanvas bezierCubic(
        float x0,
        float y0,
        float cx0,
        float cy0,
        float cx1,
        float cy1,
        float x1,
        float y1,
        float lineWidth,
        int color
    ) {
        return bezierInternal(1, x0, y0, cx0, cy0, cx1, cy1, x1, y1, lineWidth, color, color, 0, 0);
    }

    /**
     * Draws a cubic Bézier curve with start→end colour gradient and
     * an optional outer glow – useful for node-graph style connection
     * wires. Not batchable.
     *
     * @param lineWidth  line thickness in pixels
     * @param colorStart start colour (ARGB)
     * @param colorEnd   end colour (ARGB)
     * @param glowWidth  glow radius in pixels (0 = off)
     * @param glowColor  glow colour (ARGB)
     */
    public SceneCanvas bezierCubic(
        float x0,
        float y0,
        float cx0,
        float cy0,
        float cx1,
        float cy1,
        float x1,
        float y1,
        float lineWidth,
        int colorStart,
        int colorEnd,
        float glowWidth,
        int glowColor
    ) {
        return bezierInternal(
            1,
            x0,
            y0,
            cx0,
            cy0,
            cx1,
            cy1,
            x1,
            y1,
            lineWidth,
            colorStart,
            colorEnd,
            glowWidth,
            glowColor
        );
    }

    /**
     * Draws a horizontal spline between two points with automatic
     * tangent computation. Useful for node-graph connection wires.
     */
    public SceneCanvas horizontalSpline(
        float x0,
        float y0,
        float x1,
        float y1,
        float lineWidth,
        int colorStart,
        int colorEnd,
        float glowWidth,
        int glowColor
    ) {
        float dx = Math.abs(x1 - x0);
        float tangent = Math.max(dx * 0.5f, 30f);
        return bezierCubic(
            x0,
            y0,
            x0 + tangent,
            y0,
            x1 - tangent,
            y1,
            x1,
            y1,
            lineWidth,
            colorStart,
            colorEnd,
            glowWidth,
            glowColor
        );
    }

    /**
     * Internal: submits a Bézier shader quad for either quadratic or cubic
     * curves.  Computes the bounding box from control points, remaps them
     * into quad-local pixel coordinates, and sets all uniforms.
     */
    private SceneCanvas bezierInternal(
        int curveType,
        float ax,
        float ay,
        float bx,
        float by,
        float cx,
        float cy,
        float dx,
        float dy,
        float lineWidth,
        int colorStart,
        int colorEnd,
        float glowWidth,
        int glowColor
    ) {
        ShaderInstance shader = CloudShaders.bezierCurve();
        if (shader == null) return this;

        float pad = lineWidth + glowWidth + 4f;
        float minX = Math.min(Math.min(ax, bx), Math.min(cx, dx)) - pad;
        float minY = Math.min(Math.min(ay, by), Math.min(cy, dy)) - pad;
        float maxX = Math.max(Math.max(ax, bx), Math.max(cx, dx)) + pad;
        float maxY = Math.max(Math.max(ay, by), Math.max(cy, dy)) + pad;
        float qw = maxX - minX;
        float qh = maxY - minY;

        directDraw(() -> {
            RenderSystem.setShader(() -> shader);
            uniform(shader, "Size").set(qw, qh);
            uniform(shader, "P0").set(ax - minX, ay - minY);
            uniform(shader, "P1").set(bx - minX, by - minY);
            uniform(shader, "P2").set(cx - minX, cy - minY);
            uniform(shader, "P3").set(dx - minX, dy - minY);
            uniform(shader, "CurveType").set(curveType);
            uniform(shader, "LineWidth").set(lineWidth * 0.5f);
            uniform(shader, "Smoothing").set(getSmoothing());
            setColorUniform(shader, "ColorStart", tint(colorStart));
            setColorUniform(shader, "ColorEnd", tint(colorEnd));
            uniform(shader, "GlowWidth").set(glowWidth);
            setColorUniform(shader, "GlowColor", tint(glowColor));
            drawShaderQuad(minX, minY, qw, qh);
        });
        return this;
    }

    // endregion

    // region guide lines

    /**
     * Draws one guide-line stroke: the polyline is uploaded whole (at most
     * {@link GuideLineStyle#maxPoints} samples, decimated by arc length beyond
     * that) and one quad covers its bounding box, so the dash, the gradient,
     * the AA edges, the end markers and the entry reveal all resolve per
     * fragment — the dash's phase is an uniform-only change for the next
     * frame's draw. Not batchable: it goes through its own shader and bypasses
     * the vertex batch, which is what keeps it out of any HUD batching layer.
     * <p>
     * Points are ordered from the panel end to the world end: arc fraction 0
     * (the port tick, the reveal's start) is the first sample, the target-end
     * marker sits on the last.
     *
     * @param points the polyline in screen px, panel end first
     * @param style the resolved stroke look, or null for an unresolved one — nothing is drawn then
     */
    public SceneCanvas guideLine(List<FloatPos> points, @Nullable GuideLineStyle style) {
        ShaderInstance shader = CloudShaders.guideLineHud();
        if (shader == null || points.size() < 2 || style == null) return this;
        List<FloatPos> samples = points.size() > GuideLineStyle.maxPoints
                ? GuideLineSdf.resample(points, GuideLineStyle.maxPoints)
                : points;

        float margin = Math.max(style.lineWidth() * 0.5f + style.edgeWidth(), style.markerSize()) + 2f;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (FloatPos p : samples) {
            if (!Double.isFinite(p.x()) || !Double.isFinite(p.y())) return this;
            minX = (float) Math.min(minX, p.x());
            minY = (float) Math.min(minY, p.y());
            maxX = (float) Math.max(maxX, p.x());
            maxY = (float) Math.max(maxY, p.y());
        }
        minX -= margin;
        minY -= margin;
        float qx = minX;
        float qy = minY;
        float qw = maxX + margin - qx;
        float qh = maxY + margin - qy;

        float[] uniformPoints = new float[GuideLineStyle.maxPoints * 2];
        for (int i = 0; i < samples.size(); i++) {
            uniformPoints[i * 2] = (float) (samples.get(i).x() - qx);
            uniformPoints[i * 2 + 1] = (float) (samples.get(i).y() - qy);
        }
        int count = samples.size();

        directDraw(() -> {
            RenderSystem.setShader(() -> shader);
            uniform(shader, "Size").set(qw, qh);
            uniform(shader, "Points").set(uniformPoints);
            uniform(shader, "PointCount").set(count);
            uniform(shader, "Marker").set(style.marker().ordinal());
            uniform(shader, "MarkerSize").set(style.markerSize());
            uniform(shader, "PortTick").set(style.portTick());
            uniform(shader, "Smoothing").set(getSmoothing());
            GuideLineUniforms.applyStyle(shader, style);
            drawShaderQuad(qx, qy, qw, qh);
        });
        return this;
    }

    // endregion

    // region drop shadow

    /**
     * Draws a soft drop shadow behind a rounded rectangle (uniform radius).
     * Not batchable.
     *
     * @param spread      shadow expansion in pixels
     * @param softness    blur distance in pixels
     * @param shadowColor shadow colour (ARGB)
     */
    public SceneCanvas shadow(
        int x,
        int y,
        int width,
        int height,
        float radius,
        float spread,
        float softness,
        int shadowColor
    ) {
        return shadow(x, y, width, height, radius, radius, radius, radius, spread, softness, shadowColor);
    }

    /**
     * Draws a soft drop shadow with per-corner radii.
     */
    public SceneCanvas shadow(
        int x,
        int y,
        int width,
        int height,
        float radiusTL,
        float radiusTR,
        float radiusBR,
        float radiusBL,
        float spread,
        float softness,
        int shadowColor
    ) {
        ShaderInstance shader = CloudShaders.shadow();
        if (shader == null) return this;

        float totalSpread = spread + softness;
        float qx = x - totalSpread;
        float qy = y - totalSpread;
        float qw = width + totalSpread * 2;
        float qh = height + totalSpread * 2;

        directDraw(() -> {
            RenderSystem.setShader(() -> shader);
            setColorUniform(shader, "FillColor", tint(shadowColor));
            uniform(shader, "Size").set(qw, qh);
            uniform(shader, "Radii").set(radiusBR, radiusTR, radiusBL, radiusTL);
            uniform(shader, "ShadowSpread").set(totalSpread);
            uniform(shader, "ShadowSoftness").set(softness);
            drawShaderQuad(qx, qy, qw, qh);
        });
        return this;
    }

    // endregion drop shadow

    // endregion shader shapes

    // endregion fill & shape

    // region text

    /**
     * Minecraft's font renderer promotes a text color whose alpha byte is
     * below 4 to <em>fully opaque</em> ({@code Font.adjustColor}:
     * {@code (color & 0xFC000000) == 0 → color | 0xFF000000}) — a legacy of
     * the signed-alpha era. A subtree fade's tail (exit animations, occlusion
     * fades) passes through exactly that band, and the guard turns the last
     * one-to-three near-invisible frames of <em>text</em> into a bright flash
     * while every other primitive keeps fading. A draw that faint (≤ 3/255
     * opacity) is indistinguishable from nothing — skip it instead of letting
     * the guard flash it.
     */
    private static final int textAlphaFloor = 4;

    /** Whether a text color falls into Minecraft's opaque-promotion band (alpha byte < 4). */
    static boolean belowTextAlphaFloor(int argb) {
        return ((argb >>> 24) & 0xFF) < textAlphaFloor;
    }

    public SceneCanvas drawString(String text, int x, int y, int color) {
        return drawString(text, x, y, color, false);
    }

    public SceneCanvas drawString(String text, int x, int y, int color, boolean dropShadow) {
        int tinted = tint(color);
        if (belowTextAlphaFloor(tinted)) return this;
        textDraw(() -> graphics.drawString(font(), text, x, y, tinted, dropShadow));
        return this;
    }

    public SceneCanvas drawString(Component text, int x, int y, int color) {
        return drawString(text, x, y, color, false);
    }

    public SceneCanvas drawString(Component text, int x, int y, int color, boolean dropShadow) {
        int tinted = tint(color);
        if (belowTextAlphaFloor(tinted)) return this;
        textDraw(() -> graphics.drawString(font(), text, x, y, tinted, dropShadow));
        return this;
    }

    public SceneCanvas drawString(FormattedCharSequence text, int x, int y, int color) {
        return drawString(text, x, y, color, false);
    }

    public SceneCanvas drawString(FormattedCharSequence text, int x, int y, int color, boolean dropShadow) {
        int tinted = tint(color);
        if (belowTextAlphaFloor(tinted)) return this;
        textDraw(() -> graphics.drawString(font(), text, x, y, tinted, dropShadow));
        return this;
    }

    public SceneCanvas drawCenteredString(String text, int x, int y, int color) {
        int textWidth = font().width(text);
        return drawString(text, x - textWidth / 2, y, color);
    }

    public SceneCanvas drawCenteredString(Component text, int x, int y, int color) {
        int textWidth = font().width(text);
        return drawString(text, x - textWidth / 2, y, color);
    }

    public SceneCanvas text(String text, int x, int y, int color, boolean dropShadow) {
        return drawString(text, x, y, color, dropShadow);
    }

    public SceneCanvas text(String text, int x, int y, int color) {
        return drawString(text, x, y, color, false);
    }

    public SceneCanvas text(Component text, int x, int y, int color, boolean dropShadow) {
        return drawString(text, x, y, color, dropShadow);
    }

    public SceneCanvas text(Component text, int x, int y, int color) {
        return drawString(text, x, y, color, false);
    }

    public SceneCanvas text(FormattedCharSequence text, int x, int y, int color, boolean dropShadow) {
        return drawString(text, x, y, color, dropShadow);
    }

    public SceneCanvas text(FormattedCharSequence text, int x, int y, int color) {
        return drawString(text, x, y, color, false);
    }

    public SceneCanvas textBatch(Consumer<TextBatch> draw) {
        flushForwardedDraw();
        if (!batchState.isEmpty()) {
            flushCanvasBatch();
        }
        applyScissor();
        graphics.pose().pushPose();
        graphics.pose().mulPose(localTransform());
        graphics.pose().translate(0, 0, zOffset);
        try {
            draw.accept(new TextBatch(graphics, font(), () -> currentColor));
        } finally {
            graphics.pose().popPose();
            graphics.flush();
            graphicsBufferDirty = false;
            restoreScissor();
        }
        return this;
    }

    public static final class TextBatch {
        private final GuiGraphics graphics;
        private final Font font;
        private final IntSupplier tint;

        private TextBatch(GuiGraphics graphics, Font font, IntSupplier tint) {
            this.graphics = graphics;
            this.font = font;
            this.tint = tint;
        }

        public void drawString(@Nullable String text, int x, int y, int color, boolean dropShadow) {
            if (text == null || text.isEmpty()) {
                return;
            }
            int tinted = multiplyColor(color, tint.getAsInt());
            if (belowTextAlphaFloor(tinted)) return; // Font.adjustColor would render it opaque
            font.drawInBatch(
                text,
                x,
                y,
                tinted,
                dropShadow,
                graphics.pose().last().pose(),
                graphics.bufferSource(),
                Font.DisplayMode.NORMAL,
                0,
                15728880
            );
        }

        public void drawStringClipped(String text, int x, int y, int maxWidth, int color, boolean dropShadow) {
            String clipped = clipText(text, maxWidth);
            if (!clipped.isEmpty()) {
                drawString(clipped, x, y, color, dropShadow);
            }
        }

        public void drawString(@Nullable Component text, int x, int y, int color, boolean dropShadow) {
            if (text == null) {
                return;
            }
            drawString(text.getVisualOrderText(), x, y, color, dropShadow);
        }

        public void drawString(@Nullable FormattedCharSequence text, int x, int y, int color, boolean dropShadow) {
            if (text == null) {
                return;
            }
            int tinted = multiplyColor(color, tint.getAsInt());
            if (belowTextAlphaFloor(tinted)) return; // Font.adjustColor would render it opaque
            font.drawInBatch(
                text,
                x,
                y,
                tinted,
                dropShadow,
                graphics.pose().last().pose(),
                graphics.bufferSource(),
                Font.DisplayMode.NORMAL,
                0,
                15728880
            );
        }

        private String clipText(@Nullable String text, int maxWidth) {
            if (text == null || text.isEmpty() || maxWidth <= 0) {
                return "";
            }
            if (font.width(text) <= maxWidth) {
                return text;
            }
            int ellipsisWidth = font.width("...");
            if (maxWidth <= ellipsisWidth) {
                return "";
            }
            return font.plainSubstrByWidth(text, maxWidth - ellipsisWidth).stripTrailing() + "...";
        }
    }

    // endregion

    // region item

    private static final float zIncrement = 1f;

    /**
     * Draws an item stack's true 3D model — the path that renders a block as its
     * GUI-isometric icon.
     * <p>
     * A block model is lit by whatever ambient the shader lights carry, not by
     * anything this draw sets: vanilla {@code GuiGraphics.renderItem} only swaps
     * the flat-item lights in and back out around 2D models, and a flat item's
     * billboard path is the one that cares. The canvas's ambient is the gui
     * 3D-item lighting — every surface installs it ({@code UiSurface}), as does
     * the vanilla GUI pass — so install it here rather than trusting the pass the
     * canvas happens to be painting in: an icon drawn into a canvas opened inside
     * the level would otherwise be shaded by the sun.
     * <p>
     * The forwarded segment closes with the draw: the icon's tint is the subtree
     * tint the canvas held at this call, and leaving the segment open would let a
     * later, differently tinted draw drain under it.
     */
    public SceneCanvas renderItem(ItemStack stack, int x, int y) {
        RenderStats.itemRendered();
        Lighting.setupFor3DItems();
        try {
            layeredGraphics().renderItem(stack, x, y);
        } finally {
            flushForwardedDraw();
            Lighting.setupFor3DItems();
        }
        return this;
    }

    /**
     * The item's flat atlas sprite — for render targets the 3D item path
     * can't reach: {@code entityTranslucent} rendertypes rebind the level's
     * translucent/entity FBO under {@code useShaderTransparency}, so
     * {@link #renderItem} would escape an offscreen pass entirely. The
     * sprite blit uses the gui rendertype and stays in whatever buffer the
     * caller bound.
     */
    public SceneCanvas renderItemIcon(ItemStack stack, int x, int y) {
        if (stack.isEmpty()) return this;
        RenderStats.itemRendered();
        var model = Minecraft.getInstance().getItemRenderer().getItemModelShaper().getItemModel(stack);
        TextureAtlasSprite sprite = model.getParticleIcon(ModelData.EMPTY);
        // the canvas's own textured batch — unlike the forwarded GuiGraphics
        // blit this is proven to rasterize inside offscreen panel targets
        sprite(sprite, x, y, 16, 16);
        return this;
    }

    /**
     * Item decorations (count text + durability bar) drawn through the canvas's
     * own batch — same reasoning as {@link #renderItemIcon}: the forwarded
     * GuiGraphics path does not rasterize inside offscreen panel targets.
     */
    public SceneCanvas renderItemDecorations(ItemStack stack, int x, int y, @Nullable String text) {
        if (stack.isEmpty()) return this;
        if (stack.isBarVisible()) {
            int w = stack.getBarWidth();
            int c = stack.getBarColor();
            fill(x + 2, y + 13, 13, 2, 0xFF000000);
            fill(x + 2, y + 13, w, 1, 0xFF000000 | c);
        }
        String label = text;
        if (label == null && stack.getCount() != 1) label = String.valueOf(stack.getCount());
        if (label != null) {
            int tx = x + 17 - font().width(label);
            int ty = y + 9;
            // match vanilla GuiGraphics.renderItemDecorations: the count sits
            // on a z-layer above item models (z≈150), so it survives the
            // rendertype.text depth test against their written depth
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, 200);
            // vanilla count is bright white with a dark outline
            text(label, tx + 1, ty + 1, 0xFF3C3C3C);
            text(label, tx, ty, 0xFFFFFFFF);
            graphics.pose().popPose();
        }
        return this;
    }

    public SceneCanvas renderItemDecorations(ItemStack stack, int x, int y) {
        return renderItemDecorations(stack, x, y, null);
    }

    // endregion

    // region layered

    /**
     * Renders content that changes z-level (items, tooltips, etc.).
     * Clears depth buffer afterward and increments z-offset.
     */
    public SceneCanvas renderLayered(Consumer<GuiGraphics> draw) {
        draw.accept(layeredGraphics());
        flushForwardedDraw();
        return this;
    }

    // endregion

    /**
     * Executes a custom draw operation with transform and clip applied.
     */
    public SceneCanvas render(Consumer<GuiGraphics> draw) {
        draw.accept(graphics());
        flushForwardedDraw();
        return this;
    }

    // region scoped

    public SceneCanvas withTransform(Runnable action) {
        pushTransform();
        try {
            action.run();
        } finally {
            popTransform();
        }
        return this;
    }

    public SceneCanvas withClip(int x, int y, int width, int height, Runnable action) {
        pushClip(x, y, width, height);
        try {
            action.run();
        } finally {
            popClip();
        }
        return this;
    }

    public SceneCanvas withClip(Rect clip, Runnable action) {
        return withClip(clip.x(), clip.y(), clip.width(), clip.height(), action);
    }

    public SceneCanvas translated(int x, int y, Runnable action) {
        pushTransform();
        try {
            translate(x, y);
            action.run();
        } finally {
            popTransform();
        }
        return this;
    }

    /**
     * Executes an action with translation and clipping. Flushes batch at scope exit.
     */
    public SceneCanvas scoped(int x, int y, int width, int height, Runnable action) {
        pushTransform();
        pushClip(x, y, width, height);
        try {
            translate(x, y);
            action.run();
        } finally {
            flushBatch(); // Ensure batch is flushed at scope exit
            popClip();
            popTransform();
        }
        return this;
    }

    // endregion

    // endregion render

    // region internal helpers

    public Font font() {
        return Minecraft.getInstance().font;
    }

    private void applyScissor() {
        Rect clip = clipStack.current();
        if (clip != null) {
            ScreenUtil.enablePoseScissor(graphics, clip.x(), clip.y(), clip.right(), clip.bottom());
        }
    }

    private void restoreScissor() {
        if (clipStack.hasClip()) {
            graphics.disableScissor();
            graphicsBufferDirty = false;
        }
    }

    /**
     * Flush → scissor → push pose with local transform + z-offset → action → pop.
     */
    private void directDraw(Runnable action) {
        flushBatch();
        applyScissor();
        graphics.pose().pushPose();
        graphics.pose().mulPose(currentTransform);
        graphics.pose().translate(0, 0, zOffset);
        action.run();
        graphicsBufferDirty = true;
        depthBufferDirty = true;
        graphics.pose().popPose();
        restoreScissor();
    }

    /**
     * Lightweight draw path for text: only flushes the batch when there are
     * pending quads.  Consecutive {@code drawString} calls with no intervening
     * geometry therefore skip the expensive batch flush entirely.
     * <p>
     * Scissor is still applied around the text draw — MC's
     * {@code graphics.disableScissor()} internally calls {@code graphics.flush()}
     * which submits the buffered text vertices while the GL scissor is still
     * active, ensuring correct clipping.
     */
    private void textDraw(Runnable action) {
        flushForwardedDraw();
        if (!batchState.isEmpty()) {
            flushCanvasBatch();
        }
        applyScissor();
        graphics.pose().pushPose();
        graphics.pose().mulPose(currentTransform);
        graphics.pose().translate(0, 0, zOffset);
        action.run();
        graphicsBufferDirty = true;
        depthBufferDirty = true;
        graphics.pose().popPose();
        restoreScissor();
    }

    private GuiGraphics beginForwardedDraw(boolean layered) {
        flushForwardedDraw();
        flushCanvasBatch();
        if (layered && !preserveDepth && depthBufferDirty) {
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            depthBufferDirty = false;
        }
        syncForwardedGraphicsPose();
        forwardedClipApplied = applyForwardedScissor();
        // the subtree tint the batched paths multiply into every quad; a forwarded draw cannot be tinted
        // per-vertex, so the shader color carries it: the rgb as the tint's own channels and the alpha as the
        // tint's alpha — which is what makes a 3D block icon or a preview fade with the panel instead of
        // popping out opaque. The alpha alone is the fade; a tint whose rgb were pre-multiplied by it would
        // darken the model instead of fading it (see ForwardedBufferSource)
        int tint = currentColor;
        float[] channels = forwardedShaderColor(tint);
        forwardedSource.fade(channels[3], layered && !preserveDepth);
        RenderSystem.setShaderColor(channels[0], channels[1], channels[2], channels[3]);
        depthBufferDirty = true;
        forwardedLayered = layered;
        forwardedActive = true;
        return forwardedGraphics;
    }

    /**
     * The tint a forwarded segment hands the shader color, as its four channels: the tint's own rgb
     * and its alpha, never the rgb pre-multiplied by that alpha. The alpha is the fade — the shader
     * composes it into the fragment, which is what makes a 3D block icon or a preview fade with the
     * panel instead of popping out opaque — while scaling the rgb by it as well would darken the
     * geometry toward black over the same envelope instead of letting the backdrop through.
     */
    static float[] forwardedShaderColor(int argb) {
        return new float[]{(argb >>> 16 & 0xFF) / 255f, (argb >>> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f,
                (argb >>> 24) / 255f};
    }

    private void flushForwardedDraw() {
        if (!forwardedActive) {
            return;
        }
        forwardedActive = false;
        boolean layered = forwardedLayered;
        forwardedLayered = false;
        try {
            drainForwardedDraw();
        } finally {
            if (forwardedClipApplied) {
                forwardedGraphics.disableScissor();
            }
            forwardedClipApplied = false;
            // the tint never outlives its segment: everything drawn after this flush is untinted again
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            forwardedSource.fade(1f, false);
        }
        if (layered) {
            if (!preserveDepth) {
                RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
                depthBufferDirty = false;
            }
            zOffset += zIncrement;
        }
    }

    /**
     * Drains the forwarded channel's own source under the segment's fade. An empty segment touches
     * no GL state at all — vanilla code inside a forwarded draw flushes on its own
     * ({@code GuiGraphics.renderItem}, the inventory-entity draw) and a segment that drew nothing
     * leaves nothing to drain, so the depth toggle vanilla's {@code flush} performs would be a
     * state change for no pixels.
     */
    private void drainForwardedDraw() {
        if (forwardedSource.isEmpty()) {
            return;
        }
        RenderSystem.disableDepthTest();
        try {
            forwardedSource.endBatch();
        } finally {
            RenderSystem.enableDepthTest();
        }
    }

    private void syncForwardedGraphicsPose() {
        PoseStack pose = new PoseStack();
        PoseStack.Pose source = graphics.pose().last();
        PoseStack.Pose target = pose.last();
        target.pose().set(source.pose());
        target.normal().set(source.normal());
        pose.mulPose(localTransform());
        pose.translate(0, 0, zOffset);
        forwardedGraphics.pose = pose;
    }

    private boolean applyForwardedScissor() {
        Rect clip = clipStack.current();
        if (clip == null) {
            return false;
        }
        ScreenUtil.enablePoseScissor(
            forwardedGraphics,
            graphics.pose().last().pose(),
            clip.x(),
            clip.y(),
            clip.right(),
            clip.bottom()
        );
        return true;
    }

    // endregion
    // region transform

    public SceneCanvas pushTransform() {
        flushForwardedDraw();
        transformStack.push(new Matrix4f(currentTransform));
        return this;
    }

    public SceneCanvas popTransform() {
        flushForwardedDraw();
        if (transformStack.isEmpty()) {
            throw new IllegalStateException("Transform stack underflow");
        }
        currentTransform = transformStack.pop();
        return this;
    }

    public SceneCanvas translate(Pos pos) {
        return translate(pos.x(), pos.y());
    }

    public SceneCanvas translate(float x, float y) {
        flushForwardedDraw();
        currentTransform.translate(x, y, 0);
        return this;
    }

    public SceneCanvas translate(int x, int y) {
        return translate((float) x, (float) y);
    }

    public SceneCanvas scale(float scale) {
        flushForwardedDraw();
        currentTransform.scale(scale, scale, 1);
        return this;
    }

    public SceneCanvas scale(float scaleX, float scaleY) {
        flushForwardedDraw();
        currentTransform.scale(scaleX, scaleY, 1);
        return this;
    }

    public SceneCanvas rotate(float radians) {
        flushForwardedDraw();
        currentTransform.rotateZ(radians);
        return this;
    }

    public SceneCanvas rotateDegrees(float degrees) {
        return rotate((float) Math.toRadians(degrees));
    }

    public SceneCanvas resetTransform() {
        flushForwardedDraw();
        currentTransform.identity();
        return this;
    }

    public Matrix4f currentTransform() {
        return new Matrix4f(currentTransform);
    }

    public Matrix4f combinedTransform() {
        return localTransform();
    }

    public float[] transformPoint(int x, int y) {
        return transformPoint((float) x, (float) y);
    }

    public float[] transformPoint(float x, float y) {
        transformTemp.set(x, y, 0, 1);
        currentTransform.transform(transformTemp);
        float px = transformTemp.x;
        float py = transformTemp.y;
        Matrix4f matrix = graphics.pose().last().pose();
        transformTemp.set(px, py, 0, 1);
        matrix.transform(transformTemp);
        return new float[]{transformTemp.x, transformTemp.y};
    }

    public float[] transformPointLocal(float x, float y) {
        transformTemp.set(x, y, 0, 1);
        currentTransform.transform(transformTemp);
        return new float[]{transformTemp.x, transformTemp.y};
    }

    // endregion

    // region widget rendering

    /**
     * Renders a list of widgets with proper viewport-aware transform handling.
     * <p>
     * Each widget's full viewport forward matrix (including layout position and all
     * user transforms) is applied via the canvas transform stack. The mouse coordinates
     * are transformed through the viewport's inverse matrix so that each widget
     * receives coordinates in its own local space.
     *
     * @param widgets      the widgets to render
     * @param mouseX       relative mouse X (relative to parent)
     * @param mouseY       relative mouse Y (relative to parent)
     * @param partialTicks partial ticks
     * @param <T>          widget type
     */
    public <T extends Widget> void renderWidgets(List<T> widgets, int mouseX, int mouseY, float partialTicks) {
        //noinspection ForLoopReplaceableByForEach
        for (int i = 0; i < widgets.size(); i++) {
            T widget = widgets.get(i);
            if (!widget.shouldRender()) continue;
            if (hasClip() && isClipped(widgetSceneBounds(widget))) continue;
            Viewport vp = widget.viewport();
            pushViewport(vp);
            var local = vp.parentToLocal(mouseX, mouseY);
            widget.render(this, (int) local.x, (int) local.y, partialTicks);
            popViewport();
        }
    }

    private static Rect widgetSceneBounds(Widget widget) {
        FloatPos tl = widget.localToScene(0, 0);
        FloatPos tr = widget.localToScene(widget.width(), 0);
        FloatPos bl = widget.localToScene(0, widget.height());
        FloatPos br = widget.localToScene(widget.width(), widget.height());
        double minX = Math.min(Math.min(tl.x, tr.x), Math.min(bl.x, br.x));
        double minY = Math.min(Math.min(tl.y, tr.y), Math.min(bl.y, br.y));
        double maxX = Math.max(Math.max(tl.x, tr.x), Math.max(bl.x, br.x));
        double maxY = Math.max(Math.max(tl.y, tr.y), Math.max(bl.y, br.y));
        return new Rect(
            (int) Math.floor(minX),
            (int) Math.floor(minY),
            (int) Math.ceil(maxX - minX),
            (int) Math.ceil(maxY - minY)
        );
    }

    /**
     * Alias for {@link #renderWidgets(List, int, int, float)}.
     */
    public <T extends Widget> void renderChildren(List<T> widgets, int mouseX, int mouseY, float partialTicks) {
        renderWidgets(widgets, mouseX, mouseY, partialTicks);
    }

    // endregion

    // region viewport

    /**
     * Pushes the given viewport's forward matrix onto the canvas transform stack.
     *
     * @param viewport the viewport whose transform to apply
     */
    public SceneCanvas pushViewport(Viewport viewport) {
        pushTransform();
        currentTransform.mul(viewport.toMatrix4f());
        return this;
    }

    /**
     * Pushes only the <em>view</em> portion of the viewport (user transforms, indices 1…n,
     * excludes layout position). Use this when the layout translation is already applied
     * by other means and you only want scroll/zoom/rotation.
     *
     * @param viewport the viewport whose view matrix to apply
     */
    public SceneCanvas pushViewMatrix(Viewport viewport) {
        pushTransform();
        currentTransform.mul(viewport.viewMatrix4f());
        return this;
    }

    /**
     * Pops the viewport transform. This is simply an alias for {@link #popTransform()}
     * for readability.
     */
    public SceneCanvas popViewport() {
        return popTransform();
    }

    // endregion

    // region clipping

    /**
     * Pushes a clip region given in the current local (transformed) space.
     * The clip stack stores scene-space rects — the region is converted with
     * the current transform, so callers always pass local coordinates.
     */
    public SceneCanvas pushClip(int x, int y, int width, int height) {
        // Flush pending text + batch under the current clip before changing it
        flushBatch();
        clipStack.push(localRectToScene(x, y, width, height));
        return this;
    }

    public SceneCanvas pushClip(Rect rect) {
        return pushClip(rect.x(), rect.y(), rect.width(), rect.height());
    }

    /**
     * Converts a rect from the current local space to scene space (AABB of
     * the transformed corners).
     */
    private Rect localRectToScene(int x, int y, int width, int height) {
        Vector3f tl = currentTransform.transformPosition(x, y, 0, new Vector3f());
        Vector3f br = currentTransform.transformPosition(x + width, y + height, 0, new Vector3f());
        int left = (int) Math.floor(Math.min(tl.x, br.x));
        int top = (int) Math.floor(Math.min(tl.y, br.y));
        int right = (int) Math.ceil(Math.max(tl.x, br.x));
        int bottom = (int) Math.ceil(Math.max(tl.y, br.y));
        return new Rect(left, top, right - left, bottom - top);
    }

    public SceneCanvas popClip() {
        // Flush pending text + batch under the current clip before restoring
        flushBatch();
        clipStack.pop();
        return this;
    }

    public @Nullable Rect currentClip() {
        return clipStack.current();
    }

    public boolean isClipped(int x, int y, int width, int height) {
        return clipStack.isClipped(x, y, width, height);
    }

    public boolean isClipped(Rect bounds) {
        return clipStack.isClipped(bounds);
    }

    public boolean hasClip() {
        return clipStack.hasClip();
    }

    public int clipDepth() {
        return clipStack.depth();
    }

    public void enableScissor() {
        applyScissor();
    }

    public void disableScissor() {
        restoreScissor();
    }

    // endregion

    // region item count badge

    /**
     * Themed item decorations: the same count/durability layer as
     * {@link #renderItemDecorations(ItemStack, int, int, String)}, with the
     * count drawn in a look and inks a slot cell resolved from its style
     * context. A null badge is byte-identical to the vanilla path, and every
     * look keeps its label inside the 18px cell except d3, whose tab the cell
     * grows to 23px for.
     */
    public SceneCanvas renderItemDecorations(
        ItemStack stack,
        int x,
        int y,
        @Nullable String text,
        @Nullable CountStyle badge
    ) {
        if (badge == null) {
            return renderItemDecorations(stack, x, y, text);
        }
        if (stack.isEmpty()) {
            return this;
        }
        if (stack.isBarVisible()) {
            int w = stack.getBarWidth();
            int c = stack.getBarColor();
            fill(x + 2, y + 13, 13, 2, 0xFF000000);
            fill(x + 2, y + 13, w, 1, 0xFF000000 | c);
        }
        String label = text;
        if (label == null && stack.getCount() != 1) {
            label = ItemCountFormat.abbreviate(stack.getCount());
        }
        if (label == null || label.isEmpty()) {
            return this;
        }
        // the count sits on a z-layer above item models (z≈150), exactly as
        // the vanilla path does, so it survives the rendertype.text depth test
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 200);
        try {
            paintCountBadge(label, x, y, badge);
        } finally {
            graphics.pose().popPose();
        }
        return this;
    }

    private void paintCountBadge(String label, int x, int y, CountStyle badge) {
        int textWidth = font().width(label);
        switch (badge.look()) {
            case d1 -> paintVanillaPlus(label, textWidth, x, y, badge);
            case d2 -> paintPlate(label, textWidth, x, y, badge, false);
            case d3 -> paintTab(label, textWidth, x, y, badge);
            case d4 -> paintPlate(label, textWidth, x, y, badge, true);
            case d5 -> paintBanner(label, textWidth, x, y, badge, true);
            case d6 -> paintBanner(label, textWidth, x, y, badge, false);
        }
    }

    /** d1 — vanilla's corner, themed ink and 1px shadow, no plate. */
    private void paintVanillaPlus(String label, int textWidth, int x, int y, CountStyle badge) {
        CountLook look = badge.look();
        int cellLeft = x - CountLook.iconInset;
        int cellBottom = y - look.iconInsetY() + look.cellHeight();
        float scale = ItemCountFormat.fitScale(textWidth, ItemCountFormat.nominalScale(label), CountLook.cellWidth);
        int glyphsWidth = Math.round(textWidth * scale);
        int textX = cellLeft + CountLook.cellWidth - glyphsWidth;
        int textY = cellBottom - ItemCountFormat.glyphHeight(scale);
        pushTransform();
        translate(textX, textY);
        scale(scale);
        text(label, 1, 1, badge.shadow());
        text(label, 0, 0, badge.ink());
        popTransform();
    }

    /** d2 / d4 — the rounded plate behind the count, bottom-right or top-left. */
    private void paintPlate(String label, int textWidth, int x, int y, CountStyle badge, boolean topLeft) {
        CountLook look = badge.look();
        int cellLeft = x - CountLook.iconInset;
        int cellTop = y - look.iconInsetY();
        int available = CountLook.cellWidth - 2 * CountLook.iconInset;
        float nominal = ItemCountFormat.nominalScale(label);
        // the plate pads to its own rung: 2px on the ≤3-glyph rung, 1px on the four-glyph one
        boolean upperRung = nominal > 0.6f;
        int padding = upperRung ? 2 : 1;
        if (textWidth * nominal > available - 2 * padding) {
            // the padding is the first thing to go; the label must stay inside
            padding = 0;
        }
        float scale = ItemCountFormat.fitScale(textWidth, nominal, available);
        int plateWidth = Math.min(available, Math.round(textWidth * scale) + 2 * padding);
        // the plate height follows the ladder, not the fit: 7px on the ≤3-glyph rung, 6px below
        int plateHeight = upperRung ? CountLook.tabHeight : CountLook.smallPlateHeight;
        int plateX;
        int plateY;
        if (topLeft) {
            plateX = cellLeft + CountLook.iconInset;
            plateY = cellTop + CountLook.iconInset;
        } else {
            plateX = cellLeft + CountLook.cellWidth - CountLook.iconInset - plateWidth;
            plateY = cellTop + look.cellHeight() - CountLook.iconInset - plateHeight;
        }
        roundedRect(plateX, plateY, plateWidth, plateHeight, 2f, badge.plate());
        paintCenteredText(
            label,
            textWidth,
            scale,
            plateX + padding,
            plateY,
            plateWidth - 2 * padding,
            plateHeight,
            badge.ink()
        );
    }

    /** d3 — the full-width tab under the icon, in the cell's grown height. */
    private void paintTab(String label, int textWidth, int x, int y, CountStyle badge) {
        CountLook look = badge.look();
        int cellLeft = x - CountLook.iconInset;
        int cellTop = y - look.iconInsetY();
        int tabY = cellTop + look.cellHeight() - CountLook.tabHeight;
        // the tab is structure, not overlay: square corners, unlike the rounded plate
        roundedRect(
            cellLeft,
            tabY,
            CountLook.cellWidth,
            CountLook.tabHeight,
            0f,
            badge.plateAt(CountStyle.bannerAlpha)
        );
        paintCenteredText(
            label,
            textWidth,
            bannerScale(label, textWidth),
            cellLeft,
            tabY,
            CountLook.cellWidth,
            CountLook.tabHeight,
            badge.ink()
        );
    }

    /** d5 / d6 — the full-width 7px strip flush to the cell's top or bottom edge. */
    private void paintBanner(String label, int textWidth, int x, int y, CountStyle badge, boolean top) {
        CountLook look = badge.look();
        int cellLeft = x - CountLook.iconInset;
        int cellTop = y - look.iconInsetY();
        int bannerY = top ? cellTop : cellTop + look.cellHeight() - CountLook.tabHeight;
        int plate = badge.plateAt(CountStyle.bannerAlpha);
        if (top) {
            roundedRect(cellLeft, bannerY, CountLook.cellWidth, CountLook.tabHeight, 0f, 0f, 2f, 2f, plate);
        } else {
            roundedRect(cellLeft, bannerY, CountLook.cellWidth, CountLook.tabHeight, 2f, 2f, 0f, 0f, plate);
        }
        paintCenteredText(
            label,
            textWidth,
            bannerScale(label, textWidth),
            cellLeft,
            bannerY,
            CountLook.cellWidth,
            CountLook.tabHeight,
            badge.ink()
        );
    }

    /** A tab or banner's label scale — the plates' own 0.75/0.5 ladder, clamped down if it would overrun the strip. */
    private static float bannerScale(String label, int textWidth) {
        return ItemCountFormat.fitScale(textWidth, ItemCountFormat.nominalScale(label), CountLook.cellWidth - 2);
    }

    /** Draws a scaled label centred inside a box. */
    private void paintCenteredText(
        String label,
        int textWidth,
        float scale,
        int boxX,
        int boxY,
        int boxWidth,
        int boxHeight,
        int ink
    ) {
        int glyphsWidth = Math.round(textWidth * scale);
        int glyphsHeight = ItemCountFormat.glyphHeight(scale);
        int textX = boxX + Math.max(0, (boxWidth - glyphsWidth) / 2);
        int textY = boxY + Math.max(0, (boxHeight - glyphsHeight) / 2);
        pushTransform();
        translate(textX, textY);
        scale(scale);
        text(label, 0, 0, ink);
        popTransform();
    }

    // endregion
}
