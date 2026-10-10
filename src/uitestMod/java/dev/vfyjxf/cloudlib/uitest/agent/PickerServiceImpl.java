package dev.vfyjxf.cloudlib.uitest.agent;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.host.ScreenSceneHost;
import dev.vfyjxf.cloudlib.api.ui.debug.DebugOverlay;
import dev.vfyjxf.cloudlib.uitest.api.Scenes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;

/**
 * {@link PickerService} over the per-scene {@link DebugOverlay}: arming it turns every live scene
 * into a hover-highlighting element picker, and the first selection becomes a pick artifact.
 *
 * <p><b>Opening the overlay is part of arming it.</b> {@code setInspectMode(true)} on its own does
 * nothing, because a scene routes pointer input to the overlay only while the overlay is open —
 * {@code Scene.activeDebugOverlay()} returns the overlay only when {@code isOpen()}
 * ({@code Scene.java:993-995}), and both entry points consult it
 * ({@code Scene.java:1330}, {@code Scene.java:1436}). The highlight is a third gate: the hover box
 * is drawn only when {@code highlightEnabled} is set ({@code DebugOverlayImpl.java:233}), which
 * defaults to true ({@code DebugOverlayImpl.java:38}) but is a user toggle in the DevTools window.
 * So arming opens a closed overlay, forces the highlight on, and remembers the previous values, and
 * every disarm path puts them back.
 *
 * <p><b>Single pick.</b> The overlay itself already leaves inspect mode on the click that selects
 * ({@code DebugOverlayImpl.java:299-301}), so the watcher only has to notice. Arming clears each
 * overlay's selection and disarm puts it back, so a selection left over from an earlier DevTools
 * session is neither reported as a pick nor mistaken for the one the user is about to make — any
 * selection made while armed is new, including the same widget again. A selection the watcher sees
 * is written to the pick history, to {@link AgentPaths#picksFile()} and to chat, and then every
 * watched overlay is restored and {@code active} goes back to false until the next {@link #start()}.
 *
 * <p><b>Watched scenes.</b> Only scenes hosted by a screen are watched: the DevTools scene creates
 * its own overlay when its inspected scene is opened ({@code Scene.java:976-982}), and the
 * load-time fallback scene mounts with {@code GlobalSceneHost}, so both would otherwise be armed
 * and picked from. The scene snapshot is taken before any overlay is opened, which also keeps the
 * DevTools scenes that opening just mounted out of the watch list.
 *
 * <p><b>Why the arming ended.</b> {@code status()} always reports a {@code stoppedReason}: {@code null}
 * while armed, {@code "picked"} after a pick, {@code "cancelled"} after {@link #cancel()},
 * {@code "scenes-gone"} when every watched scene unmounted, {@code "arm-failed"} when arming threw,
 * and {@code "disarmed"} when the user left inspect mode without picking — clicking empty space and
 * pressing ESC both drop inspect mode inside the overlay
 * ({@code DebugOverlayImpl.mouseClicked}/{@code keyPressed}), so the watcher has to notice the mode
 * flip rather than wait for a selection that will never come.
 *
 * <p>Every method runs on the Minecraft client thread; {@link #onTick()} is its tick pump.
 */
public final class PickerServiceImpl implements PickerService {

    private static final Logger logger = LoggerFactory.getLogger("cloudlib/agent");

    private static final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    /** Picks kept in the history, and so in {@code picks.json}. */
    private static final int maxHistory = 50;

    /** GUI pixels added around a picked element's crop, matching the capture pipeline's padding. */
    private static final int pickPaddingGui = 8;

    private boolean active;
    private final List<WatchedScene> watched = new ArrayList<>();
    private final List<SkippedScene> skipped = new ArrayList<>();
    private final Deque<JsonObject> history = new ArrayDeque<>();
    private @Nullable JsonObject lastPick;
    private @Nullable String stoppedReason;

    /**
     * The single instance the seams serve, which is the one {@link AgentServices} was handed by
     * {@code ServiceLoader}. The tick watcher goes through here so it always pumps the instance the
     * HTTP surface talks to.
     *
     * @return the shared picker, or {@code null} when no implementation is registered
     */
    public static @Nullable PickerServiceImpl instance() {
        return AgentServices.picker() instanceof PickerServiceImpl picker ? picker : null;
    }

    @Override
    public AgentResult start() {
        stoppedReason = null;
        if (active) {
            restoreAll();
        }
        List<WatchedScene> armed = new ArrayList<>();
        List<SkippedScene> skips = new ArrayList<>();
        try {
            for (Scene scene : liveTargets()) {
                DebugOverlay overlay = scene.debugOverlay();
                if (overlay == null) {
                    skips.add(
                        new SkippedScene(
                            kindOf(scene),
                            scene.root().inspectionTypeName(),
                            System.identityHashCode(scene),
                            "the scene has no debug overlay — debug mode is disabled"
                        )
                    );
                    continue;
                }
                WatchedScene entry = new WatchedScene(
                    scene,
                    overlay,
                    !overlay.isOpen(),
                    overlay.highlightEnabled(),
                    overlay.selected()
                );
                armed.add(entry);
                if (entry.openedByUs) {
                    overlay.open();
                }
                overlay.setHighlightEnabled(true);
                overlay.select(null);
                overlay.setInspectMode(true);
            }
        } catch (RuntimeException e) {
            for (WatchedScene entry : armed) {
                restore(entry);
            }
            watched.clear();
            skipped.clear();
            active = false;
            stoppedReason = "arm-failed";
            logger.warn("[agent] arming the picker failed: {}", e.toString());
            return AgentResult.error(AgentErrors.internal, "arming the picker failed: " + e);
        }
        watched.clear();
        watched.addAll(armed);
        skipped.clear();
        skipped.addAll(skips);
        active = !watched.isEmpty();
        return status();
    }

    @Override
    public AgentResult cancel() {
        restoreAll();
        watched.clear();
        skipped.clear();
        active = false;
        stoppedReason = "cancelled";
        return status();
    }

    @Override
    public AgentResult status() {
        JsonObject data = new JsonObject();
        data.addProperty("active", active);
        data.addProperty("stoppedReason", stoppedReason);
        JsonArray watchedJson = new JsonArray();
        for (WatchedScene entry : watched) {
            watchedJson.add(sceneJson(entry.scene));
        }
        data.add("watchedScenes", watchedJson);
        JsonArray skippedJson = new JsonArray();
        for (SkippedScene entry : skipped) {
            JsonObject json = new JsonObject();
            json.addProperty("kind", entry.kind());
            json.addProperty("rootType", entry.rootType());
            json.addProperty("identityHash", entry.identityHash());
            json.addProperty("reason", entry.reason());
            skippedJson.add(json);
        }
        data.add("skippedScenes", skippedJson);
        data.add("lastPick", lastPick == null ? JsonNull.INSTANCE : lastPick);
        JsonArray historyJson = new JsonArray();
        for (JsonObject entry : history) {
            historyJson.add(entry);
        }
        data.add("history", historyJson);
        return AgentResult.ok(data);
    }

    /**
     * One client tick: turns the first fresh selection in any watched scene into a pick, then
     * disarms. Called by {@code PickerTickWatcher} on the client thread.
     */
    public void onTick() {
        if (!active) {
            return;
        }
        Set<Scene> live = Scene.liveScenes();
        watched.removeIf(entry -> !live.contains(entry.scene) || !entry.scene.root().lifecycle().mounted());
        if (watched.isEmpty()) {
            active = false;
            stoppedReason = "scenes-gone";
            return;
        }
        for (WatchedScene entry : watched) {
            Widget selected = entry.overlay.selected();
            if (selected == null || selected == entry.lastSelected) {
                continue;
            }
            entry.lastSelected = selected;
            publish(pick(entry.scene, selected));
            restoreAll();
            watched.clear();
            active = false;
            stoppedReason = "picked";
            return;
        }
        // A selection-less exit from inspect mode — clicking empty space or pressing ESC — drops
        // the mode inside the overlay without ever selecting, so the watcher ends the arming itself
        // instead of staying active forever.
        for (WatchedScene entry : watched) {
            if (!entry.overlay.inspectMode()) {
                restoreAll();
                watched.clear();
                active = false;
                stoppedReason = "disarmed";
                return;
            }
        }
    }

    /**
     * The pick artifact of {@code widget}: its route (null, and flagged {@code detached}, when the
     * selection is no longer reachable from the scene root), its type, its absolute bounds, a
     * cropped screenshot and the wall clock it was seen at.
     */
    private static JsonObject pick(Scene scene, Widget widget) {
        boolean mounted = widget.lifecycle().mounted();
        String route = mounted ? AgentRoutes.routeOf(scene, widget) : null;
        JsonObject pick = new JsonObject();
        pick.addProperty("schema", 1);
        pick.addProperty("route", route);
        pick.addProperty("detached", route == null);
        pick.addProperty("type", widget.inspectionTypeName());
        pick.add("bounds", mounted ? boundsJson(widget) : JsonNull.INSTANCE);
        pick.addProperty("screenshotPath", screenshotPath(scene, route));
        pick.addProperty("atMs", System.currentTimeMillis());
        return pick;
    }

    /** Records the pick, rewrites {@code picks.json} and tells the user in chat. */
    private void publish(JsonObject pick) {
        lastPick = pick;
        history.addFirst(pick);
        while (history.size() > maxHistory) {
            history.removeLast();
        }
        writePicksFile();
        announce(pick);
    }

    private static JsonObject boundsJson(Widget widget) {
        Rect bounds = widget.absoluteBounds();
        JsonObject json = new JsonObject();
        json.addProperty("x", bounds.x());
        json.addProperty("y", bounds.y());
        json.addProperty("width", bounds.width());
        json.addProperty("height", bounds.height());
        return json;
    }

    /**
     * The picked element's screenshot, through the {@link ScreenshotService} seam so a pick and a
     * manual {@code /ui/screenshot} crop the same way. The scene is located by its index in the
     * live-scene snapshot the other services publish.
     */
    private static @Nullable String screenshotPath(Scene scene, @Nullable String route) {
        if (route == null) {
            return null;
        }
        int index = liveIndex(scene);
        if (index < 0) {
            return null;
        }
        AgentResult result = AgentServices.screenshots().screenshot(index, route, pickPaddingGui, "path");
        if (!result.ok()) {
            logger.warn("[agent] the pick's screenshot failed: {} {}", result.errorCode(), result.errorMessage());
            return null;
        }
        JsonObject data = result.data();
        if (data == null || !data.has("path")) {
            return null;
        }
        JsonElement path = data.get("path");
        return path == null || path.isJsonNull() ? null : path.getAsString();
    }

    private static void announce(JsonObject pick) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return;
        }
        JsonElement route = pick.get("route");
        String shown = route == null || route.isJsonNull() ? "<detached>" : route.getAsString();
        String message = "[agent] picked " + pick.get("type").getAsString() + " route=" + shown
                + " → GET /picker/status";
        minecraft.gui.getChat().addMessage(Component.literal(message));
    }

    /** Rewrites {@code picks.json} through a temporary file, so a reader never sees half a document. */
    private void writePicksFile() {
        JsonObject root = new JsonObject();
        root.addProperty("schema", 1);
        root.add("lastPick", lastPick == null ? JsonNull.INSTANCE : lastPick);
        JsonArray picks = new JsonArray();
        for (JsonObject entry : history) {
            picks.add(entry);
        }
        root.add("history", picks);
        Path file = AgentPaths.picksFile();
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.writeString(temp, gson.toJson(root));
            move(temp, file);
        } catch (IOException e) {
            logger.warn("[agent] could not write {}: {}", file, e.toString());
        }
    }

    private static void move(Path temp, Path file) throws IOException {
        try {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * The screen-hosted live scenes, snapshotted before any overlay is opened. The DevTools scene a
     * previous {@code start()} mounted, and the load-time fallback scene, mount with a host of their
     * own and are skipped here.
     */
    private static List<Scene> liveTargets() {
        List<Scene> targets = new ArrayList<>();
        for (Scene scene : List.copyOf(Scene.liveScenes())) {
            if (!scene.root().lifecycle().mounted()) {
                continue;
            }
            if (scene.context().host() instanceof ScreenSceneHost) {
                targets.add(scene);
            }
        }
        return targets;
    }

    private static int liveIndex(Scene scene) {
        List<Scene> scenes = List.copyOf(Scene.liveScenes());
        for (int index = 0; index < scenes.size(); index++) {
            if (scenes.get(index) == scene) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Puts every watched overlay back the way arming found it, then forgets them. A closed overlay
     * is closed again; one the user had open keeps its open state and its previous highlight flag.
     */
    private void restoreAll() {
        for (WatchedScene entry : watched) {
            restore(entry);
        }
    }

    private static void restore(WatchedScene entry) {
        try {
            entry.overlay.setInspectMode(false);
            entry.overlay.setHighlightEnabled(entry.priorHighlight);
            entry.overlay.select(selectionToRestore(entry.priorSelection));
            if (entry.openedByUs) {
                entry.overlay.close();
            }
        } catch (RuntimeException e) {
            logger.warn("[agent] restoring the debug overlay failed: {}", e.toString());
        }
    }

    /** A selection can only be restored while its widget is still mounted and still in its scene. */
    private static @Nullable Widget selectionToRestore(@Nullable Widget selection) {
        return selection != null && selection.lifecycle().mounted() ? selection : null;
    }

    private static JsonObject sceneJson(Scene scene) {
        JsonObject json = new JsonObject();
        json.addProperty("kind", kindOf(scene));
        json.addProperty("rootType", scene.root().inspectionTypeName());
        json.addProperty("identityHash", System.identityHashCode(scene));
        return json;
    }

    /**
     * Whether the scene is the current screen's overlay scene, matching the rule {@code /scenes}
     * publishes.
     */
    private static String kindOf(Scene scene) {
        Minecraft minecraft = Minecraft.getInstance();
        Screen screen = minecraft == null ? null : minecraft.screen;
        return scene == Scenes.overlaySceneOf(screen) ? "overlay" : "screen";
    }

    /** One armed scene and what arming changed about its overlay. */
    private static final class WatchedScene {

        private final Scene scene;
        private final DebugOverlay overlay;
        private final boolean openedByUs;
        private final boolean priorHighlight;
        private final @Nullable Widget priorSelection;
        private @Nullable Widget lastSelected;

        private WatchedScene(
            Scene scene,
            DebugOverlay overlay,
            boolean openedByUs,
            boolean priorHighlight,
            @Nullable Widget priorSelection
        ) {
            this.scene = scene;
            this.overlay = overlay;
            this.openedByUs = openedByUs;
            this.priorHighlight = priorHighlight;
            this.priorSelection = priorSelection;
        }
    }

    /** A screen-hosted scene arming skipped, with the reason, kept as plain values, not a scene. */
    private record SkippedScene(String kind, String rootType, int identityHash, String reason) {}
}
