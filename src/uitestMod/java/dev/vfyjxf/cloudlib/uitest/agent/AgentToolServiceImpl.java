package dev.vfyjxf.cloudlib.uitest.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.base.CompositeWidget;
import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.SceneHost;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.host.ScreenSceneHost;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionInfoCollector;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionProperty;
import dev.vfyjxf.cloudlib.uitest.api.Scenes;
import dev.vfyjxf.cloudlib.uitest.capture.FrameCapture;
import dev.vfyjxf.cloudlib.uitest.capture.TreeSnapshotsImpl;
import dev.vfyjxf.taffy.geometry.FloatRect;
import dev.vfyjxf.taffy.tree.Layout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.lang.management.ClassLoadingMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * The real {@link AgentToolService}: scenes, tree dumps and element inspection read straight from
 * the live {@link Scene} registry, with the screenshot/picker/uitest halves delegated to their
 * seams in {@link AgentServices}.
 *
 * <p><b>Scene snapshot.</b> {@link #scenes()} takes a snapshot of {@link Scene#liveScenes()} and
 * publishes it, with a version that only moves when the set of live scenes actually changes. A
 * {@code sceneIndex} names a slot in that snapshot, so a caller reads {@code /scenes}, then resolves
 * one index across {@link #uiTree} and {@link #uiInspect} without re-reading the list. A call that
 * finds no such slot — the list shrank, or nothing was ever snapshotted — answers
 * {@link AgentErrors#staleScene} instead of guessing, and so does a slot whose {@link Scene#root()}
 * is no longer the widget it was snapshotted with.
 *
 * <p><b>Tree shape.</b> {@code type}, {@code key}, {@code route}, {@code categories}, and, for a
 * composite, {@code children} — exactly the nodes {@link TreeSnapshotsImpl#serialize(Scene)} writes
 * for the harness baselines. An unfiltered dump is that serializer's document parsed back, so the
 * tree a UI test asserts and the tree an agent reads cannot drift apart; the depth/prefix-limited
 * dump is walked here because the serializer takes no such parameter, and a unit test pins the two
 * shapes equal. A composite cut off by {@code maxDepth} is emitted without a {@code children}
 * member rather than with an empty one, so "no children" and "not expanded" stay distinguishable.
 *
 * <p><b>Routes</b> are absolute scene-root routes ({@link AgentRoutes}) in both the tree and the
 * inspect dump, so a route printed by {@link #uiTree} is directly usable with {@link #uiInspect}.
 *
 * <p><b>Threading.</b> Per the interface, every method runs on the client thread. The two
 * Minecraft reads — the client itself and its current screen — sit behind the {@link #client}
 * supplier, so unit tests drive the whole service without a game.
 */
public final class AgentToolServiceImpl implements AgentToolService {

    /**
     * The harness serializer behind the unfiltered tree dump. Only {@link
     * TreeSnapshotsImpl#serialize(Scene)} is used, which never touches the golden directory — the
     * path here is a placeholder for that unused field.
     */
    private static final TreeSnapshotsImpl treeSnapshots = new TreeSnapshotsImpl(Path.of("."));

    private final Supplier<List<Scene>> liveScenes;
    private final Supplier<@Nullable Minecraft> client;

    private volatile Snapshot snapshot = Snapshot.empty;

    /** The production composition: the live-scene registry and the real client. */
    public AgentToolServiceImpl() {
        this(() -> List.copyOf(Scene.liveScenes()), AgentToolServiceImpl::minecraft);
    }

    /** The unit-test composition: a fixed scene list and a client that is allowed to be null. */
    AgentToolServiceImpl(Supplier<List<Scene>> liveScenes, Supplier<@Nullable Minecraft> client) {
        this.liveScenes = Objects.requireNonNull(liveScenes, "liveScenes");
        this.client = Objects.requireNonNull(client, "client");
    }

    /** The running client, or {@code null} outside a game — the one Minecraft read of the service. */
    private static @Nullable Minecraft minecraft() {
        return Minecraft.getInstance();
    }

    @Override
    public AgentResult health() {
        Minecraft minecraft = client.get();
        JsonObject data = new JsonObject();
        data.addProperty("gameState", gameState(minecraft));
        data.addProperty("currentScreen", currentScreenClass(minecraft));
        data.addProperty("fps", minecraft == null ? 0 : minecraft.getFps());
        long startedAt = AgentServerState.startedAtMs();
        data.addProperty("uptimeMs", startedAt < 0 ? 0L : System.currentTimeMillis() - startedAt);
        JsonObject server = new JsonObject();
        server.addProperty("port", AgentServerState.boundPort());
        data.add("server", server);
        return AgentResult.ok(data);
    }

    @Override
    public AgentResult scenes() {
        Snapshot current = refresh();
        JsonArray scenes = new JsonArray();
        for (int index = 0; index < current.scenes().size(); index++) {
            scenes.add(sceneJson(index, current.scenes().get(index)));
        }
        JsonObject data = new JsonObject();
        data.addProperty("liveScenesVersion", current.version());
        data.add("scenes", scenes);
        return AgentResult.ok(data);
    }

    @Override
    public AgentResult uiTree(int sceneIndex, @Nullable Integer maxDepth, @Nullable String routePrefix, boolean slim) {
        if (maxDepth != null && maxDepth < 0) {
            return AgentResult.error(AgentErrors.badRequest, "maxDepth must not be negative: " + maxDepth);
        }
        Snapshot current = snapshot;
        Scene scene = sceneAt(current, sceneIndex);
        if (scene == null) {
            return AgentResult.error(
                AgentErrors.staleScene,
                "scene " + sceneIndex + " is not in the current liveScenes snapshot; call /scenes again"
            );
        }

        JsonObject root;
        if (maxDepth == null && routePrefix == null) {
            root = JsonParser.parseString(treeSnapshots.serialize(scene)).getAsJsonObject().getAsJsonObject("root");
        } else {
            Widget subtreeRoot;
            if (routePrefix == null) {
                subtreeRoot = scene.root();
            } else {
                Widget resolved = AgentRoutes.resolve(scene, routePrefix);
                if (resolved == null) {
                    return AgentResult.error(AgentErrors.routeNotFound, "no widget at route " + routePrefix);
                }
                subtreeRoot = resolved;
            }
            String subtreeRoute = AgentRoutes.routeOf(scene, subtreeRoot);
            if (subtreeRoute == null) {
                return AgentResult.error(
                    AgentErrors.internal,
                    "widget at route " + routePrefix + " is not reachable from the scene root"
                );
            }
            root = nodeJson(subtreeRoot, subtreeRoute, 0, maxDepth);
        }
        if (slim) {
            stripStyleCategories(root);
        }

        JsonObject data = new JsonObject();
        data.addProperty("schema", TreeSnapshotsImpl.schema);
        data.addProperty("scene", sceneIndex);
        data.addProperty("liveScenesVersion", current.version());
        data.addProperty("kind", kindOf(scene));
        data.addProperty("screenClass", hostedScreenClass(scene));
        data.addProperty("rootType", scene.root().inspectionTypeName());
        data.addProperty("widgetCount", countWidgets(scene.root()));
        data.addProperty("nodeCount", countNodes(root));
        data.addProperty("maxDepth", maxDepth);
        data.addProperty("routePrefix", routePrefix);
        data.addProperty("slim", slim);
        data.add("root", root);
        return AgentResult.ok(data);
    }

    @Override
    public AgentResult uiInspect(int sceneIndex, String route) {
        Snapshot current = snapshot;
        Scene scene = sceneAt(current, sceneIndex);
        if (scene == null) {
            return AgentResult.error(
                AgentErrors.staleScene,
                "scene " + sceneIndex + " is not in the current liveScenes snapshot; call /scenes again"
            );
        }
        Widget widget = AgentRoutes.resolve(scene, route);
        if (widget == null) {
            return AgentResult.error(AgentErrors.routeNotFound, "no widget at route " + route);
        }
        String resolvedRoute = AgentRoutes.routeOf(scene, widget);
        if (resolvedRoute == null) {
            return AgentResult
                    .error(AgentErrors.internal, "route " + route + " resolves to a widget outside the scene");
        }

        JsonObject data = new JsonObject();
        data.addProperty("route", resolvedRoute);
        data.addProperty("type", widget.inspectionTypeName());
        data.addProperty("liveScenesVersion", current.version());
        data.add("key", keyJson(widget.key()));
        data.add("categories", categoriesJson(widget));
        data.add("geometry", geometryJson(widget));
        data.add("layout", layoutJson(scene, widget));
        data.add("state", stateJson(widget));
        Widget parent = widget.parent();
        @Nullable
        String parentRoute = parent == null ? null : AgentRoutes.routeOf(scene, parent);
        data.addProperty("parentRoute", parentRoute);
        data.add("childRoutes", childRoutesJson(scene, widget));
        return AgentResult.ok(data);
    }

    @Override
    public AgentResult uiExport(int sceneIndex, boolean all, @Nullable Integer maxMarks, @Nullable String format) {
        String requestedFormat = format == null || format.isBlank() ? "path" : format;
        if (!"path".equals(requestedFormat) && !"base64".equals(requestedFormat)) {
            return AgentResult.error(AgentErrors.badRequest, "unknown format '" + format + "' — use path or base64");
        }
        if (maxMarks != null && maxMarks < 1) {
            return AgentResult.error(AgentErrors.badRequest, "maxMarks must be positive: " + maxMarks);
        }
        Snapshot current = snapshot;
        Scene scene = sceneAt(current, sceneIndex);
        if (scene == null) {
            return AgentResult.error(
                AgentErrors.staleScene,
                "scene " + sceneIndex + " is not in the current liveScenes snapshot; call /scenes again"
            );
        }
        List<UiExport.Candidate> candidates = UiExport
                .collect(scene, all, maxMarks == null ? UiExport.defaultMaxMarks : maxMarks);
        try (FrameCapture frame = FrameCapture.grab()) {
            if (frame == null) {
                return AgentResult.error(AgentErrors.notRunning, "no render target — there is no frame to capture");
            }
            NativeImage image = frame.image();
            int frameWidth = image.getWidth();
            int frameHeight = image.getHeight();
            double scaleX = (double) frameWidth / Math.max(1, frame.guiWidth());
            double scaleY = (double) frameHeight / Math.max(1, frame.guiHeight());

            JsonArray marks = new JsonArray();
            List<Rect> boxes = new ArrayList<>();
            int omitted = 0;
            for (UiExport.Candidate candidate : candidates) {
                Rect pixelRect = FrameCapture.cropRect(
                    frameWidth,
                    frameHeight,
                    frame.guiWidth(),
                    frame.guiHeight(),
                    candidate.boundsGui(),
                    0
                );
                if (pixelRect == null) {
                    omitted++;
                    continue;
                }
                boxes.add(pixelRect);
                marks.add(markJson(candidate, boxes.size(), pixelRect, clipped(candidate.boundsGui(), frame)));
            }
            if (!boxes.isEmpty()) {
                MarkAnnotator.annotate(nativePixels(image), boxes, (int) Math.round(scaleX));
            }
            Path path = exportPath();
            try {
                FrameCapture.write(image, path);
            } catch (IOException e) {
                return AgentResult.error(AgentErrors.internal, "could not write " + path + ": " + e);
            }

            JsonObject frameJson = new JsonObject();
            frameJson.addProperty("pixelWidth", frameWidth);
            frameJson.addProperty("pixelHeight", frameHeight);
            frameJson.addProperty("guiWidth", frame.guiWidth());
            frameJson.addProperty("guiHeight", frame.guiHeight());
            frameJson.addProperty("scaleX", scaleX);
            frameJson.addProperty("scaleY", scaleY);

            JsonObject imageJson = new JsonObject();
            imageJson.addProperty("path", path.toAbsolutePath().toString());
            imageJson.addProperty("width", frameWidth);
            imageJson.addProperty("height", frameHeight);
            if ("base64".equals(requestedFormat)) {
                try {
                    imageJson.addProperty("base64", Base64.getEncoder().encodeToString(Files.readAllBytes(path)));
                } catch (IOException e) {
                    return AgentResult.error(AgentErrors.internal, "could not read back " + path + ": " + e);
                }
            }

            JsonObject data = new JsonObject();
            data.addProperty("schema", UiExport.schema);
            data.addProperty("scene", sceneIndex);
            data.addProperty("liveScenesVersion", current.version());
            data.addProperty("kind", kindOf(scene));
            data.addProperty("screenClass", hostedScreenClass(scene));
            data.addProperty("filter", all ? "all" : "interactive");
            data.add("frame", frameJson);
            data.add("image", imageJson);
            data.add("marks", marks);
            data.addProperty("markCount", marks.size());
            data.addProperty("omitted", omitted);
            return AgentResult.ok(data);
        } catch (RuntimeException e) {
            return AgentResult.error(AgentErrors.internal, "the frame could not be captured: " + e);
        }
    }

    /** One manifest entry: the badge number {@code n} on the picture and everything it grounds. */
    private static JsonObject markJson(UiExport.Candidate candidate, int n, Rect pixelRect, boolean clipped) {
        JsonObject mark = new JsonObject();
        mark.addProperty("n", n);
        mark.addProperty("route", candidate.route());
        mark.addProperty("type", candidate.type());
        mark.addProperty("key", candidate.key());
        mark.addProperty("text", candidate.text());
        mark.add("boundsGui", boundsJson(candidate.boundsGui()));
        mark.add("boundsPixel", boundsJson(pixelRect));
        mark.addProperty("visible", candidate.visible());
        mark.addProperty("interactive", candidate.interactive());
        mark.addProperty("focused", candidate.focused());
        mark.addProperty("zIndex", candidate.zIndex());
        mark.addProperty("parentRoute", candidate.parentRoute());
        mark.addProperty("clipped", clipped);
        return mark;
    }

    private static JsonObject boundsJson(Rect bounds) {
        JsonObject json = new JsonObject();
        json.addProperty("x", bounds.x());
        json.addProperty("y", bounds.y());
        json.addProperty("width", bounds.width());
        json.addProperty("height", bounds.height());
        return json;
    }

    /** Whether the GUI-space box reaches past the frame, so the drawn box shows only part of it. */
    private static boolean clipped(Rect boundsGui, FrameCapture frame) {
        return boundsGui.x() < 0
                || boundsGui.y() < 0
                || boundsGui.right() > frame.guiWidth()
                || boundsGui.bottom() > frame.guiHeight();
    }

    /** The frame as the annotator's pixel surface, translating ARGB into the image's ABGR packing. */
    private static MarkAnnotator.Pixels nativePixels(NativeImage image) {
        return new MarkAnnotator.Pixels() {
            @Override
            public int width() {
                return image.getWidth();
            }

            @Override
            public int height() {
                return image.getHeight();
            }

            @Override
            public void set(int x, int y, int argb) {
                image.setPixelRGBA(x, y, argbToAbgr(argb));
            }
        };
    }

    /** {@code NativeImage} packs a pixel as ABGR; the annotator speaks logical ARGB. */
    private static int argbToAbgr(int argb) {
        return (argb & 0xFF00FF00) | ((argb & 0xFF) << 16) | ((argb >>> 16) & 0xFF);
    }

    private static Path exportPath() {
        Path dir = AgentPaths.exportsDir();
        String base = "export_" + System.currentTimeMillis();
        Path candidate = dir.resolve(base + ".png");
        for (int n = 1; Files.exists(candidate); n++) {
            candidate = dir.resolve(base + "_" + n + ".png");
        }
        return candidate;
    }

    /** Removes every {@code style-*} category from {@code node} and its descendants, in place. */
    private static void stripStyleCategories(JsonObject node) {
        JsonElement categories = node.get("categories");
        if (categories instanceof JsonObject categoryObject) {
            List<String> styleKeys = new ArrayList<>();
            for (String name : categoryObject.keySet()) {
                if (name.startsWith("style-")) {
                    styleKeys.add(name);
                }
            }
            for (String name : styleKeys) {
                categoryObject.remove(name);
            }
        }
        JsonElement children = node.get("children");
        if (children instanceof JsonArray childArray) {
            for (JsonElement child : childArray) {
                if (child instanceof JsonObject childObject) {
                    stripStyleCategories(childObject);
                }
            }
        }
    }

    @Override
    public AgentResult uiScreenshot(
        @Nullable Integer sceneIndex,
        @Nullable String route,
        int pad,
        @Nullable String format
    ) {
        return AgentServices.screenshots().screenshot(sceneIndex, route, pad, format);
    }

    @Override
    public AgentResult pickerStart() {
        return AgentServices.picker().start();
    }

    @Override
    public AgentResult pickerCancel() {
        return AgentServices.picker().cancel();
    }

    @Override
    public AgentResult pickerStatus() {
        return AgentServices.picker().status();
    }

    @Override
    public AgentResult uitestRun(String selection) {
        return AgentServices.uitest().run(selection);
    }

    @Override
    public AgentResult uitestReport() {
        return AgentServices.uitest().report();
    }

    // region jvm diagnostics

    /**
     * Every live thread with its state, daemon flag and priority, plus the MXBean counts and any
     * deadlocks. {@code Thread.getAllStackTraces()} is the one snapshot that carries both the state
     * and the daemon flag, so it is the source; the client thread is flagged by its well-known name
     * so an agent can spot it without a name filter.
     */
    @Override
    public AgentResult jvmThreads(boolean includeStacks) {
        ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        JsonObject data = new JsonObject();
        data.addProperty("threadCount", threads.getThreadCount());
        data.addProperty("daemonCount", threads.getDaemonThreadCount());
        data.addProperty("peakThreadCount", threads.getPeakThreadCount());
        data.add("deadlockedThreadIds", idArray(threads.findDeadlockedThreads()));
        data.add("monitorDeadlockedThreadIds", idArray(threads.findMonitorDeadlockedThreads()));
        JsonArray list = new JsonArray();
        for (Map.Entry<Thread, StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
            Thread thread = entry.getKey();
            JsonObject json = new JsonObject();
            json.addProperty("id", thread.threadId());
            json.addProperty("name", thread.getName());
            json.addProperty("state", thread.getState().name());
            json.addProperty("daemon", thread.isDaemon());
            json.addProperty("priority", thread.getPriority());
            json.addProperty("clientThread", "Render thread".equals(thread.getName()));
            if (includeStacks) {
                StringBuilder stack = new StringBuilder();
                for (StackTraceElement element : entry.getValue()) {
                    if (stack.length() > 0) {
                        stack.append('\n');
                    }
                    stack.append("  at ").append(element);
                }
                json.addProperty("stackTrace", stack.toString());
            }
            list.add(json);
        }
        data.add("threads", list);
        return AgentResult.ok(data);
    }

    /** Heap and non-heap usage, every memory pool, the GC counters and the class-loading totals. */
    @Override
    public AgentResult jvmMemory() {
        MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
        JsonObject data = new JsonObject();
        data.add("heap", usageJson(memory.getHeapMemoryUsage()));
        data.add("nonHeap", usageJson(memory.getNonHeapMemoryUsage()));
        JsonArray pools = new JsonArray();
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            JsonObject json = new JsonObject();
            json.addProperty("name", pool.getName());
            json.addProperty("type", pool.getType() == MemoryType.HEAP ? "heap" : "non-heap");
            json.add("usage", usageJson(pool.getUsage()));
            pools.add(json);
        }
        data.add("pools", pools);
        JsonArray collectors = new JsonArray();
        for (GarbageCollectorMXBean collector : ManagementFactory.getGarbageCollectorMXBeans()) {
            JsonObject json = new JsonObject();
            json.addProperty("name", collector.getName());
            json.addProperty("collectionCount", collector.getCollectionCount());
            json.addProperty("collectionTimeMs", collector.getCollectionTime());
            collectors.add(json);
        }
        data.add("gc", collectors);
        ClassLoadingMXBean classes = ManagementFactory.getClassLoadingMXBean();
        JsonObject classJson = new JsonObject();
        classJson.addProperty("loadedClassCount", classes.getLoadedClassCount());
        classJson.addProperty("totalLoadedClassCount", classes.getTotalLoadedClassCount());
        classJson.addProperty("unloadedClassCount", classes.getUnloadedClassCount());
        data.add("classes", classJson);
        RuntimeMXBean runtime = ManagementFactory.getRuntimeMXBean();
        data.addProperty("jvmUptimeMs", runtime.getUptime());
        return AgentResult.ok(data);
    }

    /** Frame-level health: fps, pause state, game state, the current screen and the level's tick. */
    @Override
    public AgentResult jvmPerf() {
        Minecraft minecraft = client.get();
        JsonObject data = new JsonObject();
        data.addProperty("fps", minecraft == null ? 0 : minecraft.getFps());
        data.addProperty("paused", minecraft != null && minecraft.isPaused());
        data.addProperty("gameState", gameState(minecraft));
        data.addProperty("currentScreen", currentScreenClass(minecraft));
        data.addProperty(
            "gameTime",
            minecraft == null || minecraft.level == null ? -1L : minecraft.level.getGameTime()
        );
        return AgentResult.ok(data);
    }

    private static JsonArray idArray(long @Nullable [] ids) {
        JsonArray array = new JsonArray();
        if (ids != null) {
            for (long id : ids) {
                array.add(id);
            }
        }
        return array;
    }

    private static JsonObject usageJson(@Nullable MemoryUsage usage) {
        JsonObject json = new JsonObject();
        if (usage != null) {
            json.addProperty("init", usage.getInit());
            json.addProperty("used", usage.getUsed());
            json.addProperty("committed", usage.getCommitted());
            json.addProperty("max", usage.getMax());
        }
        return json;
    }

    // endregion

    // region world data

    /** The farthest a {@code /world/entities} query is allowed to reach. */
    private static final double maxEntityRadius = 256;

    /** The default radius of a {@code /world/entities} query, in blocks. */
    private static final double defaultEntityRadius = 32;

    @Override
    public AgentResult worldBlock(int x, int y, int z) {
        Level level = loadedLevel();
        if (level == null) {
            return noLevel();
        }
        BlockPos pos = new BlockPos(x, y, z);
        BlockState state = level.getBlockState(pos);
        JsonObject data = new JsonObject();
        data.addProperty("x", x);
        data.addProperty("y", y);
        data.addProperty("z", z);
        data.addProperty("block", BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        JsonObject properties = new JsonObject();
        for (Property<?> property : state.getProperties()) {
            properties.addProperty(property.getName(), propertyValue(state, property));
        }
        data.add("properties", properties);
        BlockEntity blockEntity = level.getBlockEntity(pos);
        data.addProperty(
            "blockEntity",
            blockEntity == null ? null : BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(blockEntity.getType()).toString()
        );
        return AgentResult.ok(data);
    }

    @Override
    public AgentResult worldEntities(@Nullable Double radius) {
        if (radius != null && (radius <= 0 || radius > maxEntityRadius)) {
            return AgentResult
                    .error(AgentErrors.badRequest, "radius must be in (0, " + (int) maxEntityRadius + "]: " + radius);
        }
        Level level = loadedLevel();
        Player player = client.get() == null ? null : client.get().player;
        if (level == null || player == null) {
            return noLevel();
        }
        double range = radius == null ? defaultEntityRadius : radius;
        AABB box = player.getBoundingBox().inflate(range);
        List<Entity> found = new ArrayList<>(level.getEntities(player, box));
        found.sort(Comparator.comparingDouble(player::distanceTo));
        JsonArray entities = new JsonArray();
        for (Entity entity : found) {
            entities.add(entityJson(entity, player.distanceTo(entity)));
        }
        JsonObject data = new JsonObject();
        data.add("playerPos", posJson(player.getX(), player.getY(), player.getZ()));
        data.addProperty("radius", range);
        data.addProperty("count", entities.size());
        data.add("entities", entities);
        return AgentResult.ok(data);
    }

    @Override
    public AgentResult worldEntity(int networkId) {
        Level level = loadedLevel();
        if (level == null) {
            return noLevel();
        }
        Entity entity = level.getEntity(networkId);
        if (entity == null) {
            return AgentResult.error(AgentErrors.notFound, "no loaded entity with id " + networkId);
        }
        Player player = client.get() == null ? null : client.get().player;
        JsonObject data = entityJson(entity, player == null ? -1 : player.distanceTo(entity));
        data.addProperty("yaw", entity.getYRot());
        data.addProperty("pitch", entity.getXRot());
        data.addProperty("onGround", entity.onGround());
        JsonElement customName = entity.getCustomName() == null
                ? JsonNull.INSTANCE
                : new JsonPrimitive(entity.getCustomName().getString());
        data.add("customName", customName);
        JsonArray passengers = new JsonArray();
        for (Entity passenger : entity.getPassengers()) {
            passengers.add(passenger.getId());
        }
        data.add("passengers", passengers);
        Entity vehicle = entity.getVehicle();
        data.addProperty("vehicle", vehicle == null ? null : vehicle.getId());
        return AgentResult.ok(data);
    }

    @Override
    public AgentResult worldPlayer() {
        Minecraft minecraft = client.get();
        Player player = minecraft == null ? null : minecraft.player;
        if (player == null || minecraft.level == null) {
            return noLevel();
        }
        JsonObject data = entityJson(player, 0);
        data.addProperty("name", player.getName().getString());
        data.addProperty("yaw", player.getYRot());
        data.addProperty("pitch", player.getXRot());
        data.addProperty("onGround", player.onGround());
        data.addProperty("foodLevel", player.getFoodData().getFoodLevel());
        data.addProperty("saturation", player.getFoodData().getSaturationLevel());
        data.addProperty("xpLevel", player.experienceLevel);
        data.addProperty("gameMode", minecraft.gameMode == null ? null : minecraft.gameMode.getPlayerMode().name());
        data.add("mainHand", itemJson(player.getMainHandItem()));
        data.add("offHand", itemJson(player.getOffhandItem()));
        return AgentResult.ok(data);
    }

    /** One entity as the world endpoints report it; {@code distance} is {@code -1} when unknown. */
    private static JsonObject entityJson(Entity entity, double distance) {
        JsonObject json = new JsonObject();
        json.addProperty("id", entity.getId());
        json.addProperty("uuid", entity.getUUID().toString());
        json.addProperty("type", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
        json.addProperty("name", entity.getName().getString());
        json.add("pos", posJson(entity.getX(), entity.getY(), entity.getZ()));
        json.addProperty("distance", distance);
        if (entity instanceof LivingEntity living) {
            json.addProperty("health", living.getHealth());
            json.addProperty("maxHealth", living.getMaxHealth());
        }
        return json;
    }

    private static JsonObject posJson(double x, double y, double z) {
        JsonObject json = new JsonObject();
        json.addProperty("x", x);
        json.addProperty("y", y);
        json.addProperty("z", z);
        return json;
    }

    /** An item stack as {@code {id, count}}, or JSON null for an empty hand/slot. */
    private static JsonElement itemJson(ItemStack stack) {
        if (stack.isEmpty()) {
            return JsonNull.INSTANCE;
        }
        JsonObject json = new JsonObject();
        json.addProperty("id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        json.addProperty("count", stack.getCount());
        return json;
    }

    /** A block-state property's display value, generics dance included. */
    private static <T extends Comparable<T>> String propertyValue(BlockState state, Property<T> property) {
        return property.getName(state.getValue(property));
    }

    private @Nullable Level loadedLevel() {
        Minecraft minecraft = client.get();
        return minecraft == null ? null : minecraft.level;
    }

    private static AgentResult noLevel() {
        return AgentResult.error(AgentErrors.notRunning, "no level is loaded — enter a world first");
    }

    // endregion

    // region scene snapshot

    private Snapshot refresh() {
        List<Scene> live = List.copyOf(liveScenes.get());
        Snapshot previous = snapshot;
        boolean unchanged = sameScenes(previous.scenes(), live);
        Snapshot current = new Snapshot(unchanged ? previous.version() : previous.version() + 1, live, rootsOf(live));
        snapshot = current;
        return current;
    }

    private static @Nullable Scene sceneAt(Snapshot snapshot, int sceneIndex) {
        List<Scene> scenes = snapshot.scenes();
        if (sceneIndex < 0 || sceneIndex >= scenes.size()) {
            return null;
        }
        Scene scene = scenes.get(sceneIndex);
        return snapshot.roots().get(sceneIndex) == scene.root() ? scene : null;
    }

    private static boolean sameScenes(List<Scene> previous, List<Scene> current) {
        if (previous.size() != current.size()) {
            return false;
        }
        for (int index = 0; index < previous.size(); index++) {
            if (previous.get(index) != current.get(index)) {
                return false;
            }
        }
        return true;
    }

    private static List<Widget> rootsOf(List<Scene> scenes) {
        List<Widget> roots = new ArrayList<>(scenes.size());
        for (Scene scene : scenes) {
            roots.add(scene.root());
        }
        return roots;
    }

    private JsonObject sceneJson(int index, Scene scene) {
        JsonObject json = new JsonObject();
        json.addProperty("index", index);
        json.addProperty("kind", kindOf(scene));
        json.addProperty("screenClass", hostedScreenClass(scene));
        json.addProperty("rootType", scene.root().inspectionTypeName());
        json.addProperty("widgetCount", countWidgets(scene.root()));
        return json;
    }

    /**
     * Whether the scene is the current screen's overlay scene. Deferring to
     * {@link Scenes#overlaySceneOf(Screen)} keeps the classification identical to the one the
     * harness uses to find a scene behind a screen; a null screen simply yields no overlay.
     */
    private String kindOf(Scene scene) {
        Minecraft minecraft = client.get();
        Screen screen = minecraft == null ? null : minecraft.screen;
        return scene == Scenes.overlaySceneOf(screen) ? "overlay" : "screen";
    }

    private static @Nullable String hostedScreenClass(Scene scene) {
        try {
            SceneHost host = scene.context().host();
            if (host instanceof ScreenSceneHost screenHost) {
                return screenHost.screen().getClass().getName();
            }
        } catch (RuntimeException ignored) {
            // not mounted, or hosted by something that is not a screen
        }
        return null;
    }

    private static int countWidgets(Widget widget) {
        int count = 1;
        if (widget instanceof CompositeWidget<?> composite) {
            List<? extends Widget> children = composite.children();
            for (Widget child : children) {
                count += countWidgets(child);
            }
        }
        return count;
    }

    // endregion

    // region tree nodes

    private static JsonObject nodeJson(Widget widget, String route, int depth, @Nullable Integer maxDepth) {
        JsonObject node = new JsonObject();
        node.addProperty("type", widget.inspectionTypeName());
        node.add("key", keyJson(widget.key()));
        node.addProperty("route", route);
        node.add("categories", categoriesJson(widget));
        if (widget instanceof CompositeWidget<?> composite && (maxDepth == null || depth < maxDepth)) {
            List<? extends Widget> children = composite.children();
            JsonArray childArray = new JsonArray();
            Map<String, Integer> occurrences = new LinkedHashMap<>();
            for (int index = 0; index < children.size(); index++) {
                Widget child = children.get(index);
                childArray.add(
                    nodeJson(
                        child,
                        route + "/" + AgentRoutes.childSegment(child, index, occurrences),
                        depth + 1,
                        maxDepth
                    )
                );
            }
            node.add("children", childArray);
        }
        return node;
    }

    private static JsonElement keyJson(@Nullable Object key) {
        return key == null ? JsonNull.INSTANCE : new JsonPrimitive(String.valueOf(key));
    }

    private static JsonObject categoriesJson(Widget widget) {
        InspectionInfoCollector collector = InspectionInfoCollector.from(widget);
        Map<String, JsonObject> byCategory = new LinkedHashMap<>();
        for (InspectionProperty property : collector.getAll()) {
            byCategory.computeIfAbsent(property.category(), category -> new JsonObject())
                    .addProperty(property.name(), property.value());
        }
        JsonObject categories = new JsonObject();
        for (Map.Entry<String, JsonObject> entry : byCategory.entrySet()) {
            categories.add(entry.getKey(), entry.getValue());
        }
        return categories;
    }

    private static int countNodes(JsonObject node) {
        int count = 1;
        JsonElement children = node.get("children");
        if (children instanceof JsonArray childArray) {
            for (JsonElement child : childArray) {
                if (child instanceof JsonObject childObject) {
                    count += countNodes(childObject);
                }
            }
        }
        return count;
    }

    // endregion

    // region inspect details

    private static JsonObject geometryJson(Widget widget) {
        Rect bounds = widget.absoluteBounds();
        JsonObject absolute = new JsonObject();
        absolute.addProperty("x", bounds.x());
        absolute.addProperty("y", bounds.y());
        absolute.addProperty("width", bounds.width());
        absolute.addProperty("height", bounds.height());

        JsonObject geometry = new JsonObject();
        geometry.add("absoluteBounds", absolute);
        geometry.addProperty("visible", widget.visible());
        geometry.addProperty("interactive", widget.interactive());
        return geometry;
    }

    /**
     * The taffy box model of {@code widget}, read exactly the way
     * {@code HighlightRenderer} reads it: the scene's layout tree, the widget's own node id, and
     * the node's margin/border/padding rectangles, falling back to zero when the node is gone.
     */
    private static JsonObject layoutJson(Scene scene, Widget widget) {
        FloatRect margin = FloatRect.ZERO;
        FloatRect border = FloatRect.ZERO;
        FloatRect padding = FloatRect.ZERO;
        try {
            Layout layout = scene.layoutTree().getLayout(widget.nodeId());
            if (layout != null) {
                if (layout.margin() != null) margin = layout.margin();
                if (layout.border() != null) border = layout.border();
                if (layout.padding() != null) padding = layout.padding();
            }
        } catch (RuntimeException ignored) {
            // the widget's layout node is gone — report zeros rather than fail the dump
        }
        JsonObject json = new JsonObject();
        json.add("margin", rectJson(margin));
        json.add("border", rectJson(border));
        json.add("padding", rectJson(padding));
        return json;
    }

    private static JsonObject rectJson(FloatRect rect) {
        JsonObject json = new JsonObject();
        json.addProperty("left", rect.left);
        json.addProperty("top", rect.top);
        json.addProperty("right", rect.right);
        json.addProperty("bottom", rect.bottom);
        return json;
    }

    private static JsonObject stateJson(Widget widget) {
        JsonObject state = new JsonObject();
        state.addProperty("focused", widget.focused());
        state.addProperty("hovered", widget.hovered());
        state.addProperty("focusable", widget.focusable());
        state.addProperty("dragging", widget.dragging());
        return state;
    }

    private static JsonArray childRoutesJson(Scene scene, Widget widget) {
        JsonArray routes = new JsonArray();
        if (widget instanceof CompositeWidget<?> composite) {
            List<? extends Widget> children = composite.children();
            for (Widget child : children) {
                @Nullable
                String route = AgentRoutes.routeOf(scene, child);
                if (route != null) {
                    routes.add(route);
                }
            }
        }
        return routes;
    }

    // endregion

    // region health helpers

    private static String gameState(@Nullable Minecraft minecraft) {
        if (minecraft == null) {
            return "OFFLINE";
        }
        return minecraft.level == null ? "MENU" : "IN_GAME";
    }

    private static @Nullable String currentScreenClass(@Nullable Minecraft minecraft) {
        if (minecraft == null || minecraft.screen == null) {
            return null;
        }
        return minecraft.screen.getClass().getName();
    }

    // endregion

    /** One published {@link Scene#liveScenes()} snapshot and the version later calls resolve against. */
    private record Snapshot(long version, List<Scene> scenes, List<Widget> roots) {

        private static final Snapshot empty = new Snapshot(0, List.of(), List.of());
    }
}
