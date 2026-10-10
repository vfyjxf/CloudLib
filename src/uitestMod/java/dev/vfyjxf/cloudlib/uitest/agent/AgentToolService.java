package dev.vfyjxf.cloudlib.uitest.agent;

import org.jspecify.annotations.Nullable;

/**
 * The agent debug service behind the v1 HTTP API: scenes, the widget tree, per-element inspection
 * and screenshots, the in-game element picker, the uitest bridge, JVM diagnostics (threads,
 * memory, frame health) and world data (blocks, entities, the player).
 *
 * <p><b>Threading.</b> Every method is called on the Minecraft client thread only — the
 * implementation reads {@code Scene}, {@code Widget} and client state directly and holds no locks.
 * The transport hops a request onto that thread and enforces its own deadline, so a call here has
 * to stay fast and must never block on another request.
 *
 * <p><b>Scene references.</b> A {@code sceneIndex} is an index into the snapshot of
 * {@link dev.vfyjxf.cloudlib.api.ui.base.Scene#liveScenes()} returned by {@link #scenes()}. That
 * snapshot can age, so a call that no longer finds the scene it expects returns
 * {@link AgentErrors#staleScene} and the caller re-reads {@link #scenes()}.
 *
 * <p><b>Routes.</b> A {@code route} uses the syntax of
 * {@link dev.vfyjxf.cloudlib.uitest.capture.TreeSnapshotsImpl}: the root is {@code ""}, a child
 * appends its key when it has one and its {@code Type#index} otherwise, {@code /} joins
 * root-to-leaf, and a colliding sibling repeats as {@code ~n}. {@link AgentRoutes} is the single
 * parser.
 */
public interface AgentToolService {

    /** Liveness and identity of the host: game state, current screen, fps, uptime and bound port. */
    AgentResult health();

    /** The live scenes as {@code [{index, kind, screenClass, rootType, widgetCount}]}. */
    AgentResult scenes();

    /**
     * The JVM's threads: counts, deadlock detection, and one entry per live thread with its state;
     * {@code includeStacks} attaches each thread's stack trace.
     */
    AgentResult jvmThreads(boolean includeStacks);

    /** The JVM's memory: heap and non-heap usage, memory pools, GC counters and loaded classes. */
    AgentResult jvmMemory();

    /** Frame-level health of the client: fps, pause state, game state and the current screen. */
    AgentResult jvmPerf();

    /**
     * The block at one position of the loaded level: its registry id, its block-state properties
     * and, when present, the block entity's type.
     *
     * @return the block, or {@link AgentErrors#notRunning} when no level is loaded
     */
    AgentResult worldBlock(int x, int y, int z);

    /**
     * The loaded entities around the player, nearest first.
     *
     * @param radius the search radius in blocks, or {@code null} for the default
     * @return the roster, or {@link AgentErrors#notRunning} when no level is loaded
     */
    AgentResult worldEntities(@Nullable Double radius);

    /**
     * One loaded entity by its network id, with position, rotation and, for living entities,
     * health.
     *
     * @return the entity, or {@link AgentErrors#notFound} when no loaded entity has that id
     */
    AgentResult worldEntity(int networkId);

    /**
     * The client player: name, position, rotation, health, food, game mode, experience level and
     * both hands.
     *
     * @return the player, or {@link AgentErrors#notRunning} when no level is loaded
     */
    AgentResult worldPlayer();

    /**
     * The widget tree of one scene, shaped like a {@code TreeSnapshotsImpl} snapshot, optionally
     * limited in depth and to the subtree under a prefix route.
     *
     * @param sceneIndex index into the {@link #scenes()} snapshot
     * @param maxDepth levels to include, or {@code null} for the whole tree
     * @param routePrefix only the subtree under this route, or {@code null} for the whole tree
     * @return the tree, or {@link AgentErrors#staleScene} when the index is stale and
     *     {@link AgentErrors#routeNotFound} when the prefix names no widget
     */
    default AgentResult uiTree(int sceneIndex, @Nullable Integer maxDepth, @Nullable String routePrefix) {
        return uiTree(sceneIndex, maxDepth, routePrefix, false);
    }

    /**
     * {@link #uiTree(int, Integer, String)} with a token-budget switch: {@code slim} drops every
     * {@code style-*} category from every node, which is the bulk of a tree's size, while routes,
     * types, keys and the remaining categories keep the harness snapshot's shape.
     */
    AgentResult uiTree(int sceneIndex, @Nullable Integer maxDepth, @Nullable String routePrefix, boolean slim);

    /**
     * A deep dump of one element: route, type, key, inspection categories, geometry, layout, state
     * and the routes of its parent and children.
     *
     * @param sceneIndex index into the {@link #scenes()} snapshot
     * @param route a route within that scene
     * @return the dump, or {@link AgentErrors#staleScene}/{@link AgentErrors#routeNotFound}
     */
    AgentResult uiInspect(int sceneIndex, String route);

    /**
     * A PNG screenshot of the whole frame, or of one element's bounds when a route is given.
     *
     * @param sceneIndex index into the {@link #scenes()} snapshot, or {@code null} for the current
     *     frame
     * @param route an element route to crop to, or {@code null} for the full frame
     * @param pad pixels added around an element crop
     * @param format {@code "path"} to write under the agent output directory, {@code "base64"} to
     *     inline the bytes, or {@code null} for the default {@code "path"}
     * @return the screenshot's path or bytes with its size, or a route/scene error
     */
    AgentResult uiScreenshot(@Nullable Integer sceneIndex, @Nullable String route, int pad, @Nullable String format);

    /**
     * An annotated export of one scene: a PNG of the frame with a numbered box around every
     * eligible widget, plus a manifest mapping each number to its route, type, text, bounds (GUI
     * and pixel), state flags and parent route — one vision call's worth of grounding for picking
     * an element out of the picture.
     *
     * @param sceneIndex index into the {@link #scenes()} snapshot
     * @param all {@code true} to annotate every effectively visible widget; {@code false}
     *     annotates only the effectively interactive ones
     * @param maxMarks the most marks to draw, or {@code null} for the default
     * @param format {@code "path"} (default) or {@code "base64"}, as {@link #uiScreenshot}
     * @return the manifest, or {@link AgentErrors#staleScene}/{@link AgentErrors#notRunning}
     */
    AgentResult uiExport(int sceneIndex, boolean all, @Nullable Integer maxMarks, @Nullable String format);

    /** Arms the in-game picker: every live scene highlights on hover and the next click selects. */
    AgentResult pickerStart();

    /** Disarms the picker, discarding any in-flight selection. */
    AgentResult pickerCancel();

    /** Whether the picker is armed, which scenes it watches or skipped, and the pick history. */
    AgentResult pickerStatus();

    /**
     * Runs a uitest selection through the same path as the in-game {@code /cloudlib uitest run}
     * command.
     *
     * @param selection a scenario selection string as the in-game command accepts it
     * @return the run's launch confirmation or result text
     */
    AgentResult uitestRun(String selection);

    /** The most recent uitest report's totals, per-scenario statuses and file path. */
    AgentResult uitestReport();
}
