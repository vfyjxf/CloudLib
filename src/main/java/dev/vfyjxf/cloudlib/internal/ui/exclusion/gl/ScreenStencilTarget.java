package dev.vfyjxf.cloudlib.internal.ui.exclusion.gl;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;

/**
 * Manages the scoped offscreen GL objects for stencil-based screen region capture:
 * <ul>
 *   <li>{@code captureFbo}: shares the active target's 2D color texture and attaches a private
 *       {@code GL_DEPTH24_STENCIL8} texture (never mutating Minecraft's {@code MainTarget}).</li>
 *   <li>{@code resolveFbo}: shares the same {@code GL_DEPTH24_STENCIL8} texture and renders an
 *       early-stencil-tested {@code GL_RG8} mask.</li>
 *   <li>{@code midFbo}: 4x4 conservative reduction target ({@code GL_RGBA8}).</li>
 *   <li>{@code gridFbo}: final GUI-scaled top-down occupancy grid target ({@code GL_RGBA8}).</li>
 * </ul>
 */
final class ScreenStencilTarget implements AutoCloseable {

    private static final Logger logger = LoggerFactory.getLogger("CloudLib Stencil Target");

    private int emptyVao;

    private int captureFbo;
    private int resolveFbo;
    private int midFbo;
    private int gridFbo;

    private int depthStencilTex;
    private int resolveMaskTex;
    private int midTex;
    private int gridTex;

    private int attachedColorTexId;
    private int lastValidatedColorTexId;
    private boolean captureDepthAttached;
    private int fbWidth;
    private int fbHeight;
    private int midWidth;
    private int midHeight;
    private int gridWidth;
    private int gridHeight;

    boolean ensureReady(int colorTexId, int fbW, int fbH, int gridW, int gridH) {
        if (colorTexId <= 0 || fbW <= 0 || fbH <= 0 || gridW <= 0 || gridH <= 0) {
            return false;
        }
        int prevDrawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            if (emptyVao == 0) {
                emptyVao = GL30.glGenVertexArrays();
            }
            boolean fbResized = fbW != fbWidth || fbH != fbHeight || depthStencilTex == 0 || resolveMaskTex == 0;
            boolean gridResized = gridW != gridWidth || gridH != gridHeight || gridTex == 0 || gridFbo == 0;

            if (fbResized) {
                recreateFramebufferSizedResources(fbW, fbH);
                captureDepthAttached = false;
                lastValidatedColorTexId = 0;
            }
            if (captureFbo == 0) {
                captureFbo = GL30.glGenFramebuffers();
                captureDepthAttached = false;
                lastValidatedColorTexId = 0;
            }
            // Always attach the live color texture for the duration of this capture pass and detach
            // it when capture ends. Minecraft's RenderTarget#resize (e.g. on guiScale changes) deletes
            // and recreates colorTextureId while often reusing the same GL texture name; caching the
            // attachment across frames would leave captureFbo bound to the orphaned deleted texture.
            boolean needsValidation = !captureDepthAttached || colorTexId != lastValidatedColorTexId;
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, captureFbo);
            GL30.glFramebufferTexture2D(
                GL30.GL_FRAMEBUFFER,
                GL30.GL_COLOR_ATTACHMENT0,
                GL11.GL_TEXTURE_2D,
                colorTexId,
                0
            );
            if (!captureDepthAttached) {
                GL30.glFramebufferTexture2D(
                    GL30.GL_FRAMEBUFFER,
                    GL30.GL_DEPTH_STENCIL_ATTACHMENT,
                    GL11.GL_TEXTURE_2D,
                    depthStencilTex,
                    0
                );
                captureDepthAttached = true;
            }
            if (needsValidation) {
                int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
                if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
                    logger.warn("Screen stencil captureFbo incomplete: status=0x{}", Integer.toHexString(status));
                    GL30.glFramebufferTexture2D(
                        GL30.GL_FRAMEBUFFER,
                        GL30.GL_COLOR_ATTACHMENT0,
                        GL11.GL_TEXTURE_2D,
                        0,
                        0
                    );
                    attachedColorTexId = 0;
                    lastValidatedColorTexId = 0;
                    return false;
                }
                lastValidatedColorTexId = colorTexId;
            }
            attachedColorTexId = colorTexId;
            if (gridResized) {
                recreateGridResources(gridW, gridH);
            }
            return true;
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDrawFbo);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);
        }
    }

    /**
     * Detaches the borrowed external color texture from {@code captureFbo} once capture finishes
     * so {@code captureFbo} never retains a stale/zombie reference across RenderTarget resizes.
     */
    void detachColorAttachment() {
        if (captureFbo == 0 || attachedColorTexId == 0) {
            attachedColorTexId = 0;
            return;
        }
        int prevDrawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        try {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, captureFbo);
            GL30.glFramebufferTexture2D(
                GL30.GL_FRAMEBUFFER,
                GL30.GL_COLOR_ATTACHMENT0,
                GL11.GL_TEXTURE_2D,
                0,
                0
            );
            attachedColorTexId = 0;
        } finally {
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDrawFbo);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);
        }
    }

    void invalidateColorValidation() {
        lastValidatedColorTexId = 0;
    }

    int attachedColorTexId() {
        return attachedColorTexId;
    }

    private void recreateFramebufferSizedResources(int fbW, int fbH) {
        if (depthStencilTex != 0) {
            GL11.glDeleteTextures(depthStencilTex);
        }
        if (resolveMaskTex != 0) {
            GL11.glDeleteTextures(resolveMaskTex);
        }
        if (midTex != 0) {
            GL11.glDeleteTextures(midTex);
        }
        if (resolveFbo == 0) {
            resolveFbo = GL30.glGenFramebuffers();
        }
        if (midFbo == 0) {
            midFbo = GL30.glGenFramebuffers();
        }

        depthStencilTex = createTexture2D(
            GL30.GL_DEPTH24_STENCIL8,
            fbW,
            fbH,
            GL30.GL_DEPTH_STENCIL,
            GL30.GL_UNSIGNED_INT_24_8
        );
        resolveMaskTex = createTexture2D(GL30.GL_RG8, fbW, fbH, GL30.GL_RG, GL11.GL_UNSIGNED_BYTE);

        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, resolveFbo);
        GL30.glFramebufferTexture2D(
            GL30.GL_FRAMEBUFFER,
            GL30.GL_COLOR_ATTACHMENT0,
            GL11.GL_TEXTURE_2D,
            resolveMaskTex,
            0
        );
        GL30.glFramebufferTexture2D(
            GL30.GL_FRAMEBUFFER,
            GL30.GL_DEPTH_STENCIL_ATTACHMENT,
            GL11.GL_TEXTURE_2D,
            depthStencilTex,
            0
        );
        int resolveStatus = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        if (resolveStatus != GL30.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("resolveFbo incomplete: 0x" + Integer.toHexString(resolveStatus));
        }

        midWidth = Math.max(1, (fbW + 3) / 4);
        midHeight = Math.max(1, (fbH + 3) / 4);
        midTex = createTexture2D(GL11.GL_RGBA8, midWidth, midHeight, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE);

        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, midFbo);
        GL30.glFramebufferTexture2D(
            GL30.GL_FRAMEBUFFER,
            GL30.GL_COLOR_ATTACHMENT0,
            GL11.GL_TEXTURE_2D,
            midTex,
            0
        );
        int midStatus = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        if (midStatus != GL30.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("midFbo incomplete: 0x" + Integer.toHexString(midStatus));
        }

        fbWidth = fbW;
        fbHeight = fbH;
    }

    private void recreateGridResources(int gridW, int gridH) {
        if (gridTex != 0) {
            GL11.glDeleteTextures(gridTex);
        }
        if (gridFbo == 0) {
            gridFbo = GL30.glGenFramebuffers();
        }
        gridTex = createTexture2D(GL11.GL_RGBA8, gridW, gridH, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE);

        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, gridFbo);
        GL30.glFramebufferTexture2D(
            GL30.GL_FRAMEBUFFER,
            GL30.GL_COLOR_ATTACHMENT0,
            GL11.GL_TEXTURE_2D,
            gridTex,
            0
        );
        int gridStatus = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        if (gridStatus != GL30.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("gridFbo incomplete: 0x" + Integer.toHexString(gridStatus));
        }

        gridWidth = gridW;
        gridHeight = gridH;
    }

    private static int createTexture2D(int internalFormat, int width, int height, int format, int type) {
        int tex = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, internalFormat, width, height, 0, format, type, (ByteBuffer) null);
        return tex;
    }

    int emptyVao() {
        return emptyVao;
    }

    int captureFbo() {
        return captureFbo;
    }

    int resolveFbo() {
        return resolveFbo;
    }

    int midFbo() {
        return midFbo;
    }

    int gridFbo() {
        return gridFbo;
    }

    int resolveMaskTex() {
        return resolveMaskTex;
    }

    int midTex() {
        return midTex;
    }

    int fbWidth() {
        return fbWidth;
    }

    int fbHeight() {
        return fbHeight;
    }

    int midWidth() {
        return midWidth;
    }

    int midHeight() {
        return midHeight;
    }

    int gridWidth() {
        return gridWidth;
    }

    int gridHeight() {
        return gridHeight;
    }

    boolean isAllocated() {
        return captureFbo != 0 || depthStencilTex != 0 || emptyVao != 0;
    }

    @Override
    public void close() {
        if (captureFbo != 0) {
            GL30.glDeleteFramebuffers(captureFbo);
            captureFbo = 0;
        }
        if (resolveFbo != 0) {
            GL30.glDeleteFramebuffers(resolveFbo);
            resolveFbo = 0;
        }
        if (midFbo != 0) {
            GL30.glDeleteFramebuffers(midFbo);
            midFbo = 0;
        }
        if (gridFbo != 0) {
            GL30.glDeleteFramebuffers(gridFbo);
            gridFbo = 0;
        }
        if (depthStencilTex != 0) {
            GL11.glDeleteTextures(depthStencilTex);
            depthStencilTex = 0;
        }
        if (resolveMaskTex != 0) {
            GL11.glDeleteTextures(resolveMaskTex);
            resolveMaskTex = 0;
        }
        if (midTex != 0) {
            GL11.glDeleteTextures(midTex);
            midTex = 0;
        }
        if (gridTex != 0) {
            GL11.glDeleteTextures(gridTex);
            gridTex = 0;
        }
        if (emptyVao != 0) {
            GL30.glDeleteVertexArrays(emptyVao);
            emptyVao = 0;
        }
        attachedColorTexId = 0;
        lastValidatedColorTexId = 0;
        captureDepthAttached = false;
        fbWidth = 0;
        fbHeight = 0;
        midWidth = 0;
        midHeight = 0;
        gridWidth = 0;
        gridHeight = 0;
    }
}
