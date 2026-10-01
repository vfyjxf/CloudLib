package dev.vfyjxf.cloudlib.uitest.scenarios;

import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import dev.vfyjxf.cloudlib.uitest.api.Scenes;
import dev.vfyjxf.cloudlib.uitest.api.Selectors;
import dev.vfyjxf.cloudlib.uitest.support.UiTestOverlayPlugin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;

/**
 * The overlay scene: CloudLib keeps a standalone {@code Scene} for every screen that is not a
 * {@code BasicScreen}, and this is the only scenario that opens one.
 *
 * <p>It differs from every other screen scenario in one fact that the assertions turn on: the
 * overlay scene is not driven by the screen's own input. Nothing forwards {@code mouseMoved} to it
 * — the only hover refresh is the one {@code OverlayEventHandler} performs from
 * {@code ScreenEvent.Render.Post}, once per frame with the event's mouse coordinates. So a
 * {@code checkHovered} that passes here cannot have been satisfied by any driver-side hover call,
 * and therefore proves the per-frame hook really ran.
 *
 * <p>The probe widget comes from the harness mod's own client plugin, which registers an overlay
 * entry for {@code ChatScreen} and nothing else. Without it the overlay scene would be an empty
 * tree and there would be nothing to hover.
 *
 * <p>The last group asserts the other half of the overlay contract: when the screen goes away the
 * scene is destroyed, not leaked, which is what {@code OverlayEventHandler.clearGlobal} is for.
 */
@ClientScenario(
    name = "cloudlib.overlayScene",
    group = "suite",
    tags = {"suite"},
    hideGui = true,
    timeoutMs = 30_000,
    scenarioTimeoutMs = 90_000
)
public final class OverlaySceneScenario {

    private static final String probeKey = UiTestOverlayPlugin.widgetKey;

    public void define(ScenarioBuilder build) {
        Scene[] overlay = new Scene[1];
        build.guiScale(2).log("overlayScene: the global overlay scene behind a vanilla screen, hovered per frame")
                .openScreen(() -> new ChatScreen("")).awaitScreen(ChatScreen.class)
                .check("the open screen is a vanilla one", () -> {
                    var screen = Minecraft.getInstance().screen;
                    return screen instanceof ChatScreen && !(screen instanceof BasicScreen);
                })

                .waitUntil("the overlay scene is created", () -> {
                    Scene scene = Scenes.overlaySceneOf(Minecraft.getInstance().screen);
                    overlay[0] = scene;
                    return scene != null;
                })
                .check(
                    "the overlay scene is the scene of the open screen",
                    () -> overlay[0] == Scenes.sceneOf(Minecraft.getInstance().screen)
                ).check("the overlay scene is mounted", () -> overlay[0].root().lifecycle().mounted())
                .checkExists(Selectors.byKey(probeKey)).checkCount(Selectors.byKey(probeKey), 1)
                .check("the probe widget was created at its declared width", () -> {
                    Scene scene = Scenes.sceneOf(Minecraft.getInstance().screen);
                    return scene != null
                            && Selectors.byKey(probeKey).find(scene).stream()
                                    .anyMatch(widget -> widget.width() == UiTestOverlayPlugin.widgetWidth);
                })

                .hover(Selectors.byKey(probeKey)).checkHovered(Selectors.byKey(probeKey))
                .log("the overlay widget is hovered, so the per-frame hook ran")

                .screenshot("overlayScene").checkCaptured("overlayScene")

                .closeScreen()
                .waitUntil(
                    "the overlay scene is destroyed with the screen",
                    () -> overlay[0] != null && !overlay[0].root().lifecycle().mounted()
                ).check("the overlay root is destroyed", () -> overlay[0].root().lifecycle().destroyed())
                .check("the destroyed overlay scene left the live set", () -> !Scene.liveScenes().contains(overlay[0]))
                .check(
                    "the overlay scene is no longer reported for the screen",
                    () -> Scenes.sceneOf(Minecraft.getInstance().screen) != overlay[0]
                ).teardown(() -> Minecraft.getInstance().setScreen(null));
    }
}
