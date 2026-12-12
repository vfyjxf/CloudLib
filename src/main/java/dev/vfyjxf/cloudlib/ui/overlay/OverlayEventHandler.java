package dev.vfyjxf.cloudlib.ui.overlay;

import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.base.FocusScopeNode;
import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.SceneContext;
import dev.vfyjxf.cloudlib.api.ui.base.SceneHost;
import dev.vfyjxf.cloudlib.api.ui.base.UiDensityPolicy;
import dev.vfyjxf.cloudlib.api.ui.base.UiScaleScope;
import dev.vfyjxf.cloudlib.api.ui.base.UiViewportScale;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.overlay.OverlayContext;
import dev.vfyjxf.cloudlib.api.ui.overlay.OverlayEntry;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.internal.ui.exclusion.gl.StencilCaptureBridge;
import dev.vfyjxf.taffy.style.TaffyDimension;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;

import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.sizeOf;

/**
 * Manages overlay lifecycle for non-{@link BasicScreen} screens.
 * <p>
 * {@code BasicScreen} handles its own overlays directly via {@link OverlayManager}.
 * This handler creates a standalone {@link Scene} for vanilla/non-CloudLib screens
 * and forwards NeoForge client events to it. Overlays that opt into an independent
 * {@link UiDensityPolicy} run in a dedicated scaled scene isolated via {@link UiScaleScope},
 * while vanilla-aligned overlays (such as container slot overlays) stay in the unscaled scene.
 */
public final class OverlayEventHandler {

    private final OverlayManager manager;
    private @Nullable Screen lastScreen;
    private @Nullable Scene globalScene;
    private @Nullable WidgetGroup<Widget> globalRoot;
    private List<OverlayRuntime<?>> globalRuntimes = List.of();
    private @Nullable Scene scaledScene;
    private @Nullable WidgetGroup<Widget> scaledRoot;
    private List<OverlayRuntime<?>> scaledRuntimes = List.of();
    private @Nullable UiDensityPolicy scaledPolicy;
    private UiViewportScale scaledViewport = UiViewportScale.identity(1, 1, 1.0);
    private int lastWidth = -1;
    private int lastHeight = -1;

    public OverlayEventHandler(OverlayManager manager) {
        this.manager = manager;
    }

    public @Nullable Scene activeOverlayScene() {
        return globalScene;
    }

    public @Nullable Scene activeScaledOverlayScene() {
        return scaledScene;
    }

    public void refreshCurrentScreen() {
        Screen current = Minecraft.getInstance().screen;
        if (current != lastScreen) {
            handleScreenChange(current);
        } else if (current != null && (globalScene != null || scaledScene != null) && sizeChanged(current)) {
            refreshGlobal(current);
        }
    }

    @SubscribeEvent
    private void onClientTick(ClientTickEvent.Post event) {
        Screen current = Minecraft.getInstance().screen;
        if (current != lastScreen) {
            handleScreenChange(current);
        } else if (current != null && (globalScene != null || scaledScene != null) && sizeChanged(current)) {
            refreshGlobal(current);
        }
        if (globalScene != null) {
            globalScene.tick();
        }
        if (scaledScene != null) {
            try (var ignored = UiScaleScope.push(scaledViewport)) {
                scaledScene.tick();
            }
        }
    }

    private void handleScreenChange(@Nullable Screen screen) {
        clearGlobal();
        lastScreen = screen;
        if (screen != null && !(screen instanceof BasicScreen)) {
            setupGlobal(screen);
        }
    }

    private void setupGlobal(Screen screen) {
        OverlayContext context = manager.createContext(screen);
        Scene[] sceneRef = new Scene[1];
        WidgetGroup<Widget>[] rootRef = new WidgetGroup[1];
        var runtimes = manager.attachOverlaysLazily(
            screen,
            context,
            () -> {
                WidgetGroup<Widget> root = new WidgetGroup<>();
                root.setFocusNode(new FocusScopeNode());
                root.useStyle(UIStyle.of(sizeOf(TaffyDimension.percent(1f))));

                Scene scene = new Scene(root);
                scene.setRespectExclusions(false);
                scene.init();
                scene.mount(SceneContext.create(SceneHost.of(screen)));
                scene.setLayoutArea(screen.width, screen.height);
                sceneRef[0] = scene;
                rootRef[0] = root;
                return root;
            },
            entry -> entry.densityPolicy().followsVanilla()
        );
        if (!runtimes.isEmpty() && sceneRef[0] != null && rootRef[0] != null) {
            sceneRef[0].stabilize();
            sceneRef[0].layout();
            rootRef[0].applyLayout();
            globalScene = sceneRef[0];
            globalRoot = rootRef[0];
            globalRuntimes = runtimes;
        }

        setupScaledGlobal(screen);
        rememberSize(screen);
    }

    private void setupScaledGlobal(Screen screen) {
        UiDensityPolicy policy = findIndependentOverlayPolicy();
        if (policy == null) {
            return;
        }
        UiViewportScale scale = UiViewportScale.resolveWindow(policy, screen.width, screen.height);
        OverlayContext scaledContext = manager.createContext(screen, scale);

        Scene[] sceneRef = new Scene[1];
        WidgetGroup<Widget>[] rootRef = new WidgetGroup[1];
        List<OverlayRuntime<?>> runtimes;
        try (var ignored = UiScaleScope.push(scale)) {
            runtimes = manager.attachOverlaysLazily(
                screen,
                scaledContext,
                () -> {
                    WidgetGroup<Widget> root = new WidgetGroup<>();
                    root.setFocusNode(new FocusScopeNode());
                    root.useStyle(UIStyle.of(sizeOf(TaffyDimension.percent(1f))));

                    Scene scene = new Scene(root);
                    scene.setRespectExclusions(false);
                    scene.setDensityPolicy(policy);
                    scene.init();
                    scene.mount(SceneContext.create(new ScaledOverlayHost(screen, policy, scale)));
                    scene.setLayoutArea(scale.logicalWidth(), scale.logicalHeight());
                    sceneRef[0] = scene;
                    rootRef[0] = root;
                    return root;
                },
                entry -> !entry.densityPolicy().followsVanilla()
            );
        }
        if (runtimes.isEmpty() || sceneRef[0] == null || rootRef[0] == null) {
            return;
        }
        sceneRef[0].stabilize();
        sceneRef[0].layout();
        rootRef[0].applyLayout();

        scaledPolicy = policy;
        scaledViewport = scale;
        scaledScene = sceneRef[0];
        scaledRoot = rootRef[0];
        scaledRuntimes = runtimes;
    }

    private @Nullable UiDensityPolicy findIndependentOverlayPolicy() {
        for (OverlayEntry<?> entry : manager.entries()) {
            if (!entry.densityPolicy().followsVanilla()) {
                return entry.densityPolicy();
            }
        }
        return null;
    }

    private void clearGlobal() {
        if (globalRoot != null && !globalRuntimes.isEmpty()) {
            manager.detachOverlays(globalRuntimes, globalRoot);
        }
        if (globalScene != null) {
            globalScene.destroy();
        }
        globalScene = null;
        globalRoot = null;
        globalRuntimes = List.of();

        if (scaledRoot != null && !scaledRuntimes.isEmpty()) {
            manager.detachOverlays(scaledRuntimes, scaledRoot);
        }
        if (scaledScene != null) {
            scaledScene.destroy();
        }
        scaledScene = null;
        scaledRoot = null;
        scaledRuntimes = List.of();
        scaledPolicy = null;
        scaledViewport = UiViewportScale.identity(1, 1, 1.0);

        lastWidth = -1;
        lastHeight = -1;
    }

    private boolean sizeChanged(Screen screen) {
        if (screen.width != lastWidth || screen.height != lastHeight) {
            return true;
        }
        UiDensityPolicy livePolicy = findIndependentOverlayPolicy();
        if (!Objects.equals(livePolicy, scaledPolicy)) {
            return true;
        }
        if (livePolicy != null) {
            UiViewportScale next = UiViewportScale.resolveWindow(livePolicy, screen.width, screen.height);
            return !next.equals(scaledViewport);
        }
        return false;
    }

    private void rememberSize(Screen screen) {
        lastWidth = screen.width;
        lastHeight = screen.height;
    }

    private void refreshGlobal(Screen screen) {
        if (globalScene != null && globalRoot != null) {
            var root = globalScene.root();
            root.useStyle(UIStyle.of(sizeOf(TaffyDimension.percent(1f))));
            globalScene.setLayoutArea(screen.width, screen.height);
            globalScene.stabilize();
            globalScene.layout();
            root.applyLayout();
            OverlayContext context = manager.createContext(screen);
            globalRuntimes = manager.refreshOverlays(
                screen,
                context,
                globalRoot,
                globalRuntimes,
                entry -> entry.densityPolicy().followsVanilla()
            );
            globalScene.stabilize();
            globalScene.layout();
            root.applyLayout();
        }

        UiDensityPolicy livePolicy = findIndependentOverlayPolicy();
        if (livePolicy == null) {
            if (scaledRoot != null && !scaledRuntimes.isEmpty()) {
                manager.detachOverlays(scaledRuntimes, scaledRoot);
            }
            if (scaledScene != null) {
                scaledScene.destroy();
            }
            scaledScene = null;
            scaledRoot = null;
            scaledRuntimes = List.of();
            scaledPolicy = null;
            scaledViewport = UiViewportScale.identity(1, 1, 1.0);
        } else if (scaledScene == null || scaledRoot == null) {
            setupScaledGlobal(screen);
        } else {
            scaledPolicy = livePolicy;
            UiViewportScale next = UiViewportScale.resolveWindow(livePolicy, screen.width, screen.height);
            scaledViewport = next;
            scaledScene.setDensityPolicy(livePolicy);
            var sRoot = scaledScene.root();
            sRoot.useStyle(UIStyle.of(sizeOf(TaffyDimension.percent(1f))));
            scaledScene.setLayoutArea(next.logicalWidth(), next.logicalHeight());
            scaledScene.stabilize();
            scaledScene.layout();
            sRoot.applyLayout();
            OverlayContext scaledContext = manager.createContext(screen, next);
            try (var ignored = UiScaleScope.push(next)) {
                scaledRuntimes = manager.refreshOverlays(
                    screen,
                    scaledContext,
                    scaledRoot,
                    scaledRuntimes,
                    entry -> !entry.densityPolicy().followsVanilla()
                );
            }
            scaledScene.stabilize();
            scaledScene.layout();
            sRoot.applyLayout();
        }
        rememberSize(screen);
    }

    @SubscribeEvent
    private void onScreenRender(ScreenEvent.Render.Post event) {
        if (event.getScreen() != lastScreen || (globalScene == null && scaledScene == null)) {
            return;
        }
        if (event.getScreen().width != lastWidth || event.getScreen().height != lastHeight) {
            if (globalScene != null) {
                globalScene.setLayoutArea(event.getScreen().width, event.getScreen().height);
            }
            rememberSize(event.getScreen());
        }
        GuiGraphics graphics = event.getGuiGraphics();
        StencilCaptureBridge.pause(graphics);
        try {
            if (globalScene != null) {
                var root = globalScene.root();
                globalScene.stabilize();
                globalScene.layout();
                root.applyLayout();
                globalScene.mouseMoved(event.getMouseX(), event.getMouseY());
                globalScene.render(graphics, event.getMouseX(), event.getMouseY(), event.getPartialTick());
            }
            if (scaledScene != null && scaledPolicy != null) {
                renderScaledScene(event.getScreen(), graphics, event.getMouseX(), event.getMouseY(), event.getPartialTick());
            }
        } finally {
            StencilCaptureBridge.resume(graphics);
        }
    }

    private void renderScaledScene(Screen screen, GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (scaledScene == null || scaledPolicy == null) {
            return;
        }
        UiViewportScale next = UiViewportScale.resolveWindow(scaledPolicy, screen.width, screen.height);
        if (!next.equals(scaledViewport)) {
            scaledViewport = next;
            scaledScene.setLayoutArea(next.logicalWidth(), next.logicalHeight());
        }
        int logicalMouseX = scaledViewport.toLogicalXInt(mouseX);
        int logicalMouseY = scaledViewport.toLogicalYInt(mouseY);
        try (var ignored = UiScaleScope.push(scaledViewport)) {
            scaledScene.stabilize();
            scaledScene.layout();
            scaledScene.root().applyLayout();
            scaledScene.mouseMoved(logicalMouseX, logicalMouseY);
            if (scaledViewport.isIdentity()) {
                scaledScene.render(graphics, logicalMouseX, logicalMouseY, partialTick);
            } else {
                graphics.pose().pushPose();
                graphics.pose().scale(scaledViewport.renderScale(), scaledViewport.renderScale(), 1.0f);
                try {
                    scaledScene.render(graphics, logicalMouseX, logicalMouseY, partialTick);
                    graphics.flush();
                } finally {
                    graphics.pose().popPose();
                }
            }
        }
    }

    @SubscribeEvent
    private void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (scaledScene != null) {
            try (var ignored = UiScaleScope.push(scaledViewport)) {
                if (scaledScene.mouseClicked(
                    scaledViewport.toLogicalX(event.getMouseX()),
                    scaledViewport.toLogicalY(event.getMouseY()),
                    event.getButton()
                )) {
                    event.setCanceled(true);
                    return;
                }
            }
        }
        if (globalScene != null && globalScene.mouseClicked(event.getMouseX(), event.getMouseY(), event.getButton())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    private void onMouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        if (scaledScene != null) {
            try (var ignored = UiScaleScope.push(scaledViewport)) {
                if (scaledScene.mouseReleased(
                    scaledViewport.toLogicalX(event.getMouseX()),
                    scaledViewport.toLogicalY(event.getMouseY()),
                    event.getButton()
                )) {
                    event.setCanceled(true);
                    return;
                }
            }
        }
        if (globalScene != null && globalScene.mouseReleased(event.getMouseX(), event.getMouseY(), event.getButton())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    private void onMouseDragged(ScreenEvent.MouseDragged.Pre event) {
        if (scaledScene != null) {
            try (var ignored = UiScaleScope.push(scaledViewport)) {
                if (scaledScene.mouseDragged(
                    scaledViewport.toLogicalX(event.getMouseX()),
                    scaledViewport.toLogicalY(event.getMouseY()),
                    event.getMouseButton(),
                    scaledViewport.toLogicalDelta(event.getDragX()),
                    scaledViewport.toLogicalDelta(event.getDragY())
                )) {
                    event.setCanceled(true);
                    return;
                }
            }
        }
        if (globalScene != null
                && globalScene.mouseDragged(
                    event.getMouseX(),
                    event.getMouseY(),
                    event.getMouseButton(),
                    event.getDragX(),
                    event.getDragY()
                )) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    private void onMouseScrolled(ScreenEvent.MouseScrolled.Pre event) {
        if (scaledScene != null) {
            try (var ignored = UiScaleScope.push(scaledViewport)) {
                if (scaledScene.mouseScrolled(
                    scaledViewport.toLogicalX(event.getMouseX()),
                    scaledViewport.toLogicalY(event.getMouseY()),
                    event.getScrollDeltaX(),
                    event.getScrollDeltaY()
                )) {
                    event.setCanceled(true);
                    return;
                }
            }
        }
        if (globalScene != null
                && globalScene.mouseScrolled(
                    event.getMouseX(),
                    event.getMouseY(),
                    event.getScrollDeltaX(),
                    event.getScrollDeltaY()
                )) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    private void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (scaledScene != null) {
            try (var ignored = UiScaleScope.push(scaledViewport)) {
                if (scaledScene.keyPressed(event.getKeyCode(), event.getScanCode(), event.getModifiers())) {
                    event.setCanceled(true);
                    return;
                }
            }
        }
        if (globalScene != null
                && globalScene.keyPressed(event.getKeyCode(), event.getScanCode(), event.getModifiers())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    private void onCharTyped(ScreenEvent.CharacterTyped.Pre event) {
        if (scaledScene != null) {
            try (var ignored = UiScaleScope.push(scaledViewport)) {
                if (scaledScene.charTyped(event.getCodePoint(), event.getModifiers())) {
                    event.setCanceled(true);
                    return;
                }
            }
        }
        if (globalScene != null && globalScene.charTyped(event.getCodePoint(), event.getModifiers())) {
            event.setCanceled(true);
        }
    }

    private record ScaledOverlayHost(
        Screen screen,
        UiDensityPolicy densityPolicy,
        UiViewportScale viewportScale
    ) implements SceneHost {
        @Override
        public Font font() {
            return screen.font;
        }

        @Override
        public int width() {
            return viewportScale.logicalWidth();
        }

        @Override
        public int height() {
            return viewportScale.logicalHeight();
        }
    }
}
