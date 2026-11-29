package dev.vfyjxf.cloudlib.api.ui.base;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Rect2i;

import java.util.Objects;

/**
 * Resolved coordinate transform between Minecraft's {@code guiScale} space ({@code mcGuiPx})
 * and a CloudLib scene's density-independent logical space ({@code uiDp}).
 * <p>
 * When rendering, the outer GUI matrix is scaled by {@code renderScale = effectiveDensity / mcGuiScale}.
 * When routing input, Minecraft's {@code mcGuiPx} pointer coordinates and drag deltas are divided by
 * {@code renderScale} to enter {@code uiDp}.
 */
public record UiViewportScale(
    int framebufferWidth,
    int framebufferHeight,
    double mcGuiScale,
    float effectiveDensity,
    float renderScale,
    int logicalWidth,
    int logicalHeight
) {

    private static final float identityEpsilon = 1.0e-4f;

    public UiViewportScale {
        framebufferWidth = Math.max(1, framebufferWidth);
        framebufferHeight = Math.max(1, framebufferHeight);
        mcGuiScale = Math.max(1.0, Double.isFinite(mcGuiScale) ? mcGuiScale : 1.0);
        effectiveDensity = Math.max(1.0f, Float.isFinite(effectiveDensity) ? effectiveDensity : (float) mcGuiScale);
        renderScale = Math.max(1.0e-4f, Float.isFinite(renderScale) ? renderScale : 1.0f);
        logicalWidth = Math.max(1, logicalWidth);
        logicalHeight = Math.max(1, logicalHeight);
    }

    /**
     * Creates an identity scale ({@code renderScale == 1.0f}) matching vanilla GUI coordinates.
     */
    public static UiViewportScale identity(int width, int height, double mcGuiScale) {
        double safeScale = Math.max(1.0, Double.isFinite(mcGuiScale) ? mcGuiScale : 1.0);
        int safeW = Math.max(1, width);
        int safeH = Math.max(1, height);
        int fbW = Math.max(1, (int) Math.round(safeW * safeScale));
        int fbH = Math.max(1, (int) Math.round(safeH * safeScale));
        return new UiViewportScale(fbW, fbH, safeScale, (float) safeScale, 1.0f, safeW, safeH);
    }

    /**
     * Resolves a viewport scale purely from dimensions and policy (headless-test safe).
     */
    public static UiViewportScale resolve(
        UiDensityPolicy policy,
        int framebufferWidth,
        int framebufferHeight,
        double mcGuiScale
    ) {
        Objects.requireNonNull(policy, "policy");
        double safeMcScale = Math.max(1.0, Double.isFinite(mcGuiScale) ? mcGuiScale : 1.0);
        int safeFbW = Math.max(1, framebufferWidth);
        int safeFbH = Math.max(1, framebufferHeight);
        if (policy.followsVanilla()) {
            int guiW = Math.max(1, (int) Math.ceil(safeFbW / safeMcScale));
            int guiH = Math.max(1, (int) Math.ceil(safeFbH / safeMcScale));
            return new UiViewportScale(safeFbW, safeFbH, safeMcScale, (float) safeMcScale, 1.0f, guiW, guiH);
        }
        float effectiveDensity = policy.resolveDensity(safeFbW, safeFbH, safeMcScale);
        float renderScale = (float) (effectiveDensity / safeMcScale);
        int logicalW = Math.max(1, (int) Math.ceil(safeFbW / (double) effectiveDensity));
        int logicalH = Math.max(1, (int) Math.ceil(safeFbH / (double) effectiveDensity));
        return new UiViewportScale(safeFbW, safeFbH, safeMcScale, effectiveDensity, renderScale, logicalW, logicalH);
    }

    /**
     * Resolves the viewport scale against the active Minecraft window, falling back cleanly
     * to {@link #identity} in headless test environments.
     */
    public static UiViewportScale resolveWindow(UiDensityPolicy policy, int fallbackWidth, int fallbackHeight) {
        Objects.requireNonNull(policy, "policy");
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return identity(fallbackWidth, fallbackHeight, 1.0);
        }
        Window window = minecraft.getWindow();
        if (window == null) {
            return identity(fallbackWidth, fallbackHeight, 1.0);
        }
        int fbW = window.getWidth();
        int fbH = window.getHeight();
        double mcScale = window.getGuiScale();
        if (fbW <= 0 || fbH <= 0 || mcScale <= 0.0) {
            return identity(fallbackWidth, fallbackHeight, Math.max(1.0, mcScale));
        }
        if (policy.followsVanilla()) {
            int guiW = fallbackWidth > 0 ? fallbackWidth : window.getGuiScaledWidth();
            int guiH = fallbackHeight > 0 ? fallbackHeight : window.getGuiScaledHeight();
            return new UiViewportScale(fbW, fbH, mcScale, (float) mcScale, 1.0f, guiW, guiH);
        }
        return resolve(policy, fbW, fbH, mcScale);
    }

    public static UiViewportScale resolveWindow(UiDensityPolicy policy) {
        return resolveWindow(policy, 1, 1);
    }

    public boolean isIdentity() {
        return Math.abs(renderScale - 1.0f) < identityEpsilon;
    }

    public double toLogicalX(double mcGuiX) {
        return isIdentity() ? mcGuiX : mcGuiX / renderScale;
    }

    public double toLogicalY(double mcGuiY) {
        return isIdentity() ? mcGuiY : mcGuiY / renderScale;
    }

    public int toLogicalXInt(int mcGuiX) {
        return isIdentity() ? mcGuiX : (int) Math.floor(mcGuiX / (double) renderScale);
    }

    public int toLogicalYInt(int mcGuiY) {
        return isIdentity() ? mcGuiY : (int) Math.floor(mcGuiY / (double) renderScale);
    }

    public double toLogicalDelta(double mcGuiDelta) {
        return isIdentity() ? mcGuiDelta : mcGuiDelta / renderScale;
    }

    public double toMcGuiX(double logicalX) {
        return isIdentity() ? logicalX : logicalX * renderScale;
    }

    public double toMcGuiY(double logicalY) {
        return isIdentity() ? logicalY : logicalY * renderScale;
    }

    /**
     * Converts a rectangle in logical {@code uiDp} space back into vanilla {@code mcGuiPx} space
     * (for example, when reporting overlay exclusion bounds to JEI/EMI).
     */
    public Rect2i toMcGuiRect(Rect2i logicalRect) {
        if (isIdentity()) {
            return logicalRect;
        }
        int x0 = (int) Math.floor(logicalRect.getX() * (double) renderScale);
        int y0 = (int) Math.floor(logicalRect.getY() * (double) renderScale);
        int x1 = (int) Math.ceil((logicalRect.getX() + logicalRect.getWidth()) * (double) renderScale);
        int y1 = (int) Math.ceil((logicalRect.getY() + logicalRect.getHeight()) * (double) renderScale);
        return new Rect2i(x0, y0, Math.max(0, x1 - x0), Math.max(0, y1 - y0));
    }
}
