package dev.vfyjxf.cloudlib.uitest.agent;

import org.jspecify.annotations.Nullable;

/**
 * The agent debug service behind the v1 HTTP API: scenes, the widget tree, per-element inspection
 * and screenshots, the in-game element picker, and the uitest bridge.
 *
 * <p><b>Threading.</b> Every method is called on the Minecraft client thread only — the
 * implementation reads {@code Scene}, {@code Widget} and client state directly and holds no locks.
 * The transport hops a request onto that thread and enforces its own deadline, so a call here has
 * to stay fast and must never block on another request.
 *
 * <p><b>Scene references.</b> A {@code sceneIndex} is an index into the snapshot of
 * {@link dev.vfyjxf.cloudlib.api.ui.base.Scene#liveScenes()} returned by {@link #scenes()}. That
 * snapshot can age, so a call that no longer finds the scene it expects returns
 * {@link AgentErrors#STALE_SCENE} and the caller re-reads {@link #scenes()}.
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
     * The widget tree of one scene, shaped like a {@code TreeSnapshotsImpl} snapshot, optionally
     * limited in depth and to the subtree under a prefix route.
     *
     * @param sceneIndex index into the {@link #scenes()} snapshot
     * @param maxDepth levels to include, or {@code null} for the whole tree
     * @param routePrefix only the subtree under this route, or {@code null} for the whole tree
     * @return the tree, or {@link AgentErrors#STALE_SCENE} when the index is stale and
     *     {@link AgentErrors#ROUTE_NOT_FOUND} when the prefix names no widget
     */
    AgentResult uiTree(int sceneIndex, @Nullable Integer maxDepth, @Nullable String routePrefix);

    /**
     * A deep dump of one element: route, type, key, inspection categories, geometry, layout, state
     * and the routes of its parent and children.
     *
     * @param sceneIndex index into the {@link #scenes()} snapshot
     * @param route a route within that scene
     * @return the dump, or {@link AgentErrors#STALE_SCENE}/{@link AgentErrors#ROUTE_NOT_FOUND}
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
    AgentResult uiScreenshot(
            @Nullable Integer sceneIndex, @Nullable String route, int pad, @Nullable String format);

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
