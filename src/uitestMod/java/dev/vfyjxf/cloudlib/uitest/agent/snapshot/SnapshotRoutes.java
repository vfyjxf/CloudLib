package dev.vfyjxf.cloudlib.uitest.agent.snapshot;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vfyjxf.cloudlib.uitest.agent.AgentErrors;
import dev.vfyjxf.cloudlib.uitest.agent.AgentHttpServer;
import dev.vfyjxf.cloudlib.uitest.agent.AgentResult;
import dev.vfyjxf.cloudlib.uitest.agent.AgentRoutesProvider;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServices;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

/**
 * The UI-snapshot namespace of the agent HTTP surface: capture a tree, list what was captured,
 * diff two captures, throw one away.
 *
 * <p>The namespace self-registers as an {@link AgentRoutesProvider}, so the server's own file needs
 * no edit; its store lives in the one instance the {@code ServiceLoader} builds, which is what
 * makes it the process-wide store later requests diff against.
 *
 * <p><b>Only the capture hops.</b> {@code POST /ui/snapshot} reads the live scene, so it registers
 * through {@link AgentHttpServer#route} and runs on the client thread — the one thread allowed to
 * walk a {@link dev.vfyjxf.cloudlib.api.ui.base.Scene}. The listing, the diff and the remove touch
 * nothing but the store, so they register through {@link AgentHttpServer#routeDirect} and are
 * answered by the handler thread; the diff above all must never queue behind a client thread an
 * agent may have parked.
 *
 * <p><b>Where the tree comes from.</b> The capture refreshes the scene snapshot and then asks
 * {@link dev.vfyjxf.cloudlib.uitest.agent.AgentToolService#uiTree} for the unfiltered tree, so a
 * snapshot holds exactly the document {@code GET /ui/tree?scene=N} serves — no second serializer
 * to drift from the first. Refreshing first is what lets {@code POST /ui/snapshot} stand alone:
 * without it a capture fired before any {@code /scenes} call would answer {@code STALE_SCENE}
 * about a scene that is in fact live.
 */
public final class SnapshotRoutes implements AgentRoutesProvider {

    private final UiSnapshots snapshots = new UiSnapshots();

    @Override
    public void registerRoutes() {
        AgentHttpServer.route("POST", "/ui/snapshot", (query, body) -> {
            JsonObject request = AgentHttpServer.requireJsonObject(body);
            int scene = AgentHttpServer.requireIntField(request, "scene");
            String name = AgentHttpServer.optionalStringField(request, "name");
            Integer scope = AgentHttpServer.optionalIntField(request, "scope");
            String token = AgentHttpServer.optionalStringField(request, "token");
            Integer owned = snapshots.scopeOrNull(scope, token);
            if (owned == null) {
                return SnapshotRoutes::scopeNotFound;
            }
            return () -> capture(owned, scene, name);
        });
        AgentHttpServer.routeDirect("GET", "/ui/snapshots", (query, body) -> {
            Integer owned = snapshots.scopeOrNull(AgentHttpServer.optionalInt(query, "scope"), query.get("token"));
            if (owned == null) {
                return SnapshotRoutes::scopeNotFound;
            }
            return () -> snapshots.list(owned);
        });
        AgentHttpServer.routeDirect("GET", "/ui/diff", (query, body) -> {
            String a = AgentHttpServer.requireString(query, "a");
            String b = AgentHttpServer.requireString(query, "b");
            Integer scope = AgentHttpServer.optionalInt(query, "scope");
            String token = query.get("token");
            Integer owned = snapshots.scopeOrNull(scope, token);
            if (owned == null) {
                return SnapshotRoutes::scopeNotFound;
            }
            return () -> snapshots.diff(owned, a, b);
        });
        AgentHttpServer.routeDirect("POST", "/ui/snapshot/remove", (query, body) -> {
            JsonObject request = AgentHttpServer.requireJsonObject(body);
            String name = AgentHttpServer.requireStringField(request, "name");
            Integer scope = AgentHttpServer.optionalIntField(request, "scope");
            String token = AgentHttpServer.optionalStringField(request, "token");
            Integer owned = snapshots.scopeOrNull(scope, token);
            if (owned == null) {
                return SnapshotRoutes::scopeNotFound;
            }
            return () -> snapshots.remove(owned, name);
        });
    }

    /**
     * Captures scene {@code scene} for {@code scope}. Runs on the client thread — the registered
     * route hops for it — because it reads the live scene registry and the widget tree.
     */
    private AgentResult capture(int scope, int scene, @Nullable String name) {
        AgentResult refreshed = AgentServices.tools().scenes();
        if (!refreshed.ok()) {
            return refreshed;
        }
        AgentResult tree = AgentServices.tools().uiTree(scene, null, null, false);
        if (!tree.ok()) {
            return tree;
        }
        JsonObject data = tree.data();
        JsonElement root = data == null ? null : data.get("root");
        if (!(root instanceof JsonObject rootNode)) {
            return AgentResult.error(AgentErrors.internal, "the tree dump carried no root node");
        }
        return snapshots.save(scope, name, rootNode, currentTick());
    }

    /**
     * The level's game time, or {@code -1} when no world is loaded — the same stamp the envelope's
     * {@code tick} carries, read here because a snapshot's tick is stored rather than returned.
     */
    private static long currentTick() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft == null || minecraft.level == null ? -1L : minecraft.level.getGameTime();
    }

    private static AgentResult scopeNotFound() {
        return AgentResult.error(AgentErrors.notFound, "no such scope, or the scope token does not match");
    }
}
