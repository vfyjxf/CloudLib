package dev.vfyjxf.cloudlib.api.ui.base;

import dev.vfyjxf.cloudlib.api.ui.base.host.ScreenSceneHost;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.ui.overlay.OverlayApiImpl;
import dev.vfyjxf.cloudlib.ui.overlay.OverlayRuntime;
import dev.vfyjxf.taffy.style.TaffyDimension;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.MustBeInvokedByOverriders;

import java.util.List;

import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.sizeOf;

public abstract class BasicScreen extends Screen {

    protected final WidgetGroup<Widget> mainGroup;
    private final Scene scene;
    private final WidgetGroup<Widget> overlayGroup;
    private List<OverlayRuntime<?>> overlayRuntimes = List.of();
    private UiViewportScale viewportScale = UiViewportScale.identity(1, 1, 1.0);

    /**
     * Note: Register init listener in constructor
     */
    protected BasicScreen() {
        super(Component.empty());
        // region setup main panel
        mainGroup = new WidgetGroup<>();
        {
            mainGroup.setFocusNode(new FocusScopeNode());
        }
        scene = new Scene(mainGroup);
        scene.setRespectExclusions(false);

        // endregion
        // region screen overlay
        overlayGroup = mainGroup.addWidget(new WidgetGroup<>());
        // endregion
    }

    protected WidgetGroup<Widget> mainGroup() {
        return mainGroup;
    }

    protected Scene scene() {
        return scene;
    }

    /**
     * Density policy for this CloudLib screen. Defaults to {@link UiDensityPolicy#adaptive()} so
     * CloudLib UIs render at a comfortable, crisp density independent of Minecraft's {@code guiScale}.
     * Override to return {@link UiDensityPolicy#followVanilla()} or a custom policy when needed.
     */
    private UiDensityPolicy configuredDensityPolicy = UiDensityPolicy.adaptive();

    /**
     * Updates this screen's {@link UiDensityPolicy} and immediately syncs the underlying {@link Scene}.
     */
    public BasicScreen setDensityPolicy(UiDensityPolicy policy) {
        this.configuredDensityPolicy = policy != null ? policy : UiDensityPolicy.followVanilla();
        scene.setDensityPolicy(this.configuredDensityPolicy);
        if (width > 0 && height > 0) {
            syncViewportScale(false);
        }
        return this;
    }

    public UiDensityPolicy densityPolicy() {
        return configuredDensityPolicy;
    }

    /**
     * Returns the current resolved viewport scale between Minecraft's GUI space and this screen's logical UI space.
     */
    public UiViewportScale viewportScale() {
        return viewportScale;
    }

    /**
     * Logical UI width in {@code uiDp} (equals {@link #width} when {@code viewportScale().isIdentity()}).
     */
    public int logicalWidth() {
        return viewportScale.logicalWidth();
    }

    /**
     * Logical UI height in {@code uiDp} (equals {@link #height} when {@code viewportScale().isIdentity()}).
     */
    public int logicalHeight() {
        return viewportScale.logicalHeight();
    }

    protected double toLogicalX(double mcGuiX) {
        return viewportScale.toLogicalX(mcGuiX);
    }

    protected double toLogicalY(double mcGuiY) {
        return viewportScale.toLogicalY(mcGuiY);
    }

    protected double toLogicalDelta(double mcGuiDelta) {
        return viewportScale.toLogicalDelta(mcGuiDelta);
    }

    /**
     * Hook invoked when the resolved {@link UiViewportScale} changes live (e.g. player changes
     * UI scale config or Minecraft's {@code guiScale} while this screen is open).
     */
    protected void onViewportScaleChanged(UiViewportScale previous, UiViewportScale current) {}

    private UiViewportScale resolveCurrentViewportScale() {
        UiDensityPolicy policy = densityPolicy();
        UiDensityPolicy resolved = policy != null ? policy : UiDensityPolicy.followVanilla();
        scene.setDensityPolicy(resolved);
        return UiViewportScale.resolveWindow(resolved, width, height);
    }

    private void syncViewportScale(boolean force) {
        UiViewportScale next = resolveCurrentViewportScale();
        UiViewportScale previous = this.viewportScale;
        if (!force && next.equals(previous)) {
            return;
        }
        this.viewportScale = next;
        mainGroup.useStyle(UIStyle.of(sizeOf(TaffyDimension.percent(1f))));
        scene.setLayoutArea(next.logicalWidth(), next.logicalHeight());
        scene.layout();
        mainGroup.applyLayout();
        if (!force) {
            refreshOverlays();
            onViewportScaleChanged(previous, next);
        }
    }

    @MustBeInvokedByOverriders
    @Override
    protected void init() {
        detachOverlays();
        this.viewportScale = resolveCurrentViewportScale();
        mainGroup.useStyle(UIStyle.of(sizeOf(TaffyDimension.percent(1f))));
        scene.init();
        scene.mount(SceneContext.create(new ScreenSceneHost(this)));
        scene.setLayoutArea(viewportScale.logicalWidth(), viewportScale.logicalHeight());
        scene.layout();
        mainGroup.applyLayout();
        attachOverlays();
    }

    @Override
    public void onClose() {
        detachOverlays();
        super.onClose();
        scene.destroy();
    }

    @Override
    public void removed() {
        super.removed();
        detachOverlays();
    }

    private void attachOverlays() {
        var api = OverlayApiImpl.instance();
        if (api != null) {
            var manager = api.manager();
            var context = manager.createContext(this);
            overlayRuntimes = manager.attachOverlays(this, context, overlayGroup);
        }
    }

    private void detachOverlays() {
        if (!overlayRuntimes.isEmpty()) {
            var api = OverlayApiImpl.instance();
            if (api != null) {
                api.manager().detachOverlays(overlayRuntimes, overlayGroup);
            }
            overlayRuntimes = List.of();
        }
    }

    @Override
    public void resize(Minecraft minecraft, int width, int height) {
        this.width = width;
        this.height = height;
        this.viewportScale = resolveCurrentViewportScale();
        mainGroup.useStyle(UIStyle.of(sizeOf(TaffyDimension.percent(1f))));
        scene.setLayoutArea(viewportScale.logicalWidth(), viewportScale.logicalHeight());
        scene.layout();
        mainGroup.applyLayout();
        refreshOverlays();
    }

    private void refreshOverlays() {
        var api = OverlayApiImpl.instance();
        if (api == null) {
            return;
        }
        var manager = api.manager();
        overlayRuntimes = manager.refreshOverlays(this, overlayGroup, overlayRuntimes);
        scene.stabilize();
        scene.layout();
        mainGroup.applyLayout();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        syncViewportScale(false);
        UiViewportScale scale = this.viewportScale;
        int logicalMouseX = scale.toLogicalXInt(mouseX);
        int logicalMouseY = scale.toLogicalYInt(mouseY);
        try (var ignored = UiScaleScope.push(scale)) {
            if (scale.isIdentity()) {
                scene.render(graphics, logicalMouseX, logicalMouseY, partialTick);
            } else {
                graphics.pose().pushPose();
                graphics.pose().scale(scale.renderScale(), scale.renderScale(), 1.0f);
                try {
                    scene.render(graphics, logicalMouseX, logicalMouseY, partialTick);
                    graphics.flush();
                } finally {
                    graphics.pose().popPose();
                }
            }
        }
    }

    @Override
    public void tick() {
        syncViewportScale(false);
        try (var ignored = UiScaleScope.push(viewportScale)) {
            scene.tick();
        }
    }

    // region user input proxy

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        UiViewportScale scale = this.viewportScale;
        try (var ignored = UiScaleScope.push(scale)) {
            return scene.mouseClicked(scale.toLogicalX(mouseX), scale.toLogicalY(mouseY), button);
        }
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        UiViewportScale scale = this.viewportScale;
        try (var ignored = UiScaleScope.push(scale)) {
            return scene.mouseReleased(scale.toLogicalX(mouseX), scale.toLogicalY(mouseY), button);
        }
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        UiViewportScale scale = this.viewportScale;
        try (var ignored = UiScaleScope.push(scale)) {
            return scene.mouseDragged(
                scale.toLogicalX(mouseX),
                scale.toLogicalY(mouseY),
                button,
                scale.toLogicalDelta(dragX),
                scale.toLogicalDelta(dragY)
            );
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        UiViewportScale scale = this.viewportScale;
        try (var ignored = UiScaleScope.push(scale)) {
            return scene.mouseScrolled(scale.toLogicalX(mouseX), scale.toLogicalY(mouseY), scrollX, scrollY);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        try (var ignored = UiScaleScope.push(viewportScale)) {
            if (scene.keyPressed(keyCode, scanCode, modifiers)) return true;
        }
        if (Minecraft.getInstance().options.keyInventory.consumeClick() && shouldCloseOnEsc()) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        try (var ignored = UiScaleScope.push(viewportScale)) {
            if (scene.keyReleased(keyCode, scanCode, modifiers)) return true;
        }
        return super.keyReleased(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        try (var ignored = UiScaleScope.push(viewportScale)) {
            return scene.charTyped(codePoint, modifiers);
        }
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        UiViewportScale scale = this.viewportScale;
        try (var ignored = UiScaleScope.push(scale)) {
            scene.mouseMoved(scale.toLogicalX(mouseX), scale.toLogicalY(mouseY));
        }
    }

    // endregion
}
