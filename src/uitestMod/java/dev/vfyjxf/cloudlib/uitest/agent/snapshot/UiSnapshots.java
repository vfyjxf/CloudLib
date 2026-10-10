package dev.vfyjxf.cloudlib.uitest.agent.snapshot;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vfyjxf.cloudlib.uitest.agent.AgentErrors;
import dev.vfyjxf.cloudlib.uitest.agent.AgentResult;
import dev.vfyjxf.cloudlib.uitest.agent.AgentScopes;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServices;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The scope-owned store of UI snapshots: the trees {@code POST /ui/snapshot} captures, the listing
 * {@code GET /ui/snapshots} reads, and the two trees {@code GET /ui/diff} compares.
 *
 * <p><b>Why a snapshot is worth a route of its own.</b> An agent that sees a value move — a tracker
 * fired, a field changed — still cannot tell whether the UI it is looking at changed with it,
 * because {@code /ui/tree} answers only about now and nothing keeps the earlier answer around. A
 * snapshot is that earlier answer: a tree captured and named, a second one captured after the
 * action under test, and a diff between them. "The value changed and the UI did not" and "the value
 * never changed at all" then read differently — the first shows a diff that does not mention the
 * widget, the second a diff that is empty.
 *
 * <p><b>Why the trees are the bare tree document.</b> A snapshot holds exactly what
 * {@link dev.vfyjxf.cloudlib.uitest.agent.AgentToolService#uiTree} returns under {@code root}, so
 * the diff compares the same nodes a caller can read live; a store with its own serializer would
 * be a second shape that drifts from the first. Nothing here reads a scene, a widget or the
 * client: the capture happens on the client thread in the route and hands the finished JSON in,
 * which is what lets every read below run on the handler thread.
 *
 * <p><b>Scopes.</b> Every snapshot belongs to the scope that captured it, and every read, diff and
 * remove is filtered by the caller's — a name only has to be unique within its scope, so two
 * callers can both keep a {@code snap-1} without colliding. A call naming a scope without its
 * token, or a name another scope owns, is answered {@code NOT_FOUND} exactly as if it did not
 * exist. The store subscribes a reap listener to the shared {@link AgentScopes} registry in its
 * constructor, so a scope that is closed or whose TTL lapses takes its snapshots with it instead of
 * holding them for the life of the client.
 *
 * <p><b>Naming.</b> A capture may name itself, and the same name replaces the earlier snapshot —
 * re-shooting a view keeps one entry per view rather than a growing pile. A capture that names
 * nothing gets {@code snap-N} with a counter kept per scope, so the names a caller did not choose
 * are the ones it can still predict.
 */
public final class UiSnapshots {

    /** The prefix an auto-named snapshot carries. */
    static final String autoNamePrefix = "snap-";

    private final AgentScopes scopes = AgentServices.scopes();

    private final Object lock = new Object();

    /** Every snapshot of every scope, oldest first; a re-capture moves its name to the end. */
    private final Map<Name, Snapshot> snapshots = new LinkedHashMap<>();

    /** The last {@code snap-N} number handed out per scope. */
    private final Map<Integer, Integer> autoNames = new HashMap<>();

    /**
     * Subscribes this store's cleanup to the shared scope registry. One store is built per process
     * by {@link SnapshotRoutes}, which is why registering here rather than lazily costs nothing; a
     * listener added twice would only repeat work that is already idempotent.
     */
    public UiSnapshots() {
        scopes.addReapListener(this::removeByScope);
    }

    /**
     * Resolves a call's effective scope and checks its token, the same way the debug surface does.
     *
     * @return the effective scope id, or {@code null} when the call must be answered as
     *     {@code NOT_FOUND}
     */
    public @Nullable Integer scopeOrNull(@Nullable Integer scope, @Nullable String token) {
        if (!scopes.validate(scope, token)) {
            return null;
        }
        return scope == null ? AgentScopes.defaultScope : scope;
    }

    /**
     * Stores {@code tree} under {@code requestedName} — or the scope's next auto-name — for
     * {@code scope}, replacing any snapshot already under that name.
     *
     * <p>Runs on whichever thread the caller is on; the tree it is handed is already built, so it
     * may be the handler thread or the client thread that captured it.
     *
     * @return {@code {name, tick, widgets}}
     */
    public AgentResult save(int scope, @Nullable String requestedName, JsonObject tree, long tick) {
        int widgets = countNodes(tree);
        String name;
        synchronized (lock) {
            name = requestedName == null || requestedName.isBlank()
                    ? autoNamePrefix + autoNames.merge(scope, 1, Integer::sum)
                    : requestedName;
            Name key = new Name(scope, name);
            snapshots.remove(key);
            snapshots.put(key, new Snapshot(scope, name, tick, widgets, tree));
        }
        JsonObject data = new JsonObject();
        data.addProperty("name", name);
        data.addProperty("tick", tick);
        data.addProperty("widgets", widgets);
        return AgentResult.ok(data);
    }

    /** Every snapshot {@code scope} owns, oldest first, as {@code {name, tick, widgets}}. */
    public AgentResult list(int scope) {
        JsonArray array = new JsonArray();
        synchronized (lock) {
            for (Snapshot snapshot : snapshots.values()) {
                if (snapshot.scope() != scope) {
                    continue;
                }
                JsonObject entry = new JsonObject();
                entry.addProperty("name", snapshot.name());
                entry.addProperty("tick", snapshot.tick());
                entry.addProperty("widgets", snapshot.widgets());
                array.add(entry);
            }
        }
        JsonObject data = new JsonObject();
        data.add("snapshots", array);
        return AgentResult.ok(data);
    }

    /**
     * Structurally diffs {@code bName} against {@code aName} within {@code scope}. Both must be
     * snapshots this scope owns, and a name it does not own reads as absent.
     */
    public AgentResult diff(int scope, String aName, String bName) {
        Snapshot before;
        Snapshot after;
        synchronized (lock) {
            before = snapshots.get(new Name(scope, aName));
            after = snapshots.get(new Name(scope, bName));
        }
        if (before == null) {
            return missing(aName);
        }
        if (after == null) {
            return missing(bName);
        }
        return AgentResult.ok(UiTreeDiff.diff(aName, bName, before.tree(), after.tree()));
    }

    /** Removes one snapshot of {@code scope}; a missing or foreign name reads as {@code NOT_FOUND}. */
    public AgentResult remove(int scope, String name) {
        synchronized (lock) {
            if (snapshots.remove(new Name(scope, name)) == null) {
                return missing(name);
            }
        }
        JsonObject data = new JsonObject();
        data.addProperty("name", name);
        data.addProperty("removed", true);
        return AgentResult.ok(data);
    }

    /**
     * Removes every snapshot {@code scope} owns and forgets its auto-name counter, so a re-used
     * scope id cannot inherit a stale one.
     *
     * @return how many snapshots went
     */
    public int removeByScope(int scope) {
        synchronized (lock) {
            autoNames.remove(scope);
            int removed = 0;
            Iterator<Map.Entry<Name, Snapshot>> entries = snapshots.entrySet().iterator();
            while (entries.hasNext()) {
                if (entries.next().getValue().scope() == scope) {
                    entries.remove();
                    removed++;
                }
            }
            return removed;
        }
    }

    /** How many snapshots {@code scope} currently owns. */
    public int count(int scope) {
        int count = 0;
        synchronized (lock) {
            for (Snapshot snapshot : snapshots.values()) {
                if (snapshot.scope() == scope) {
                    count++;
                }
            }
        }
        return count;
    }

    private static AgentResult missing(String name) {
        return AgentResult.error(AgentErrors.notFound, "no snapshot named '" + name + "'");
    }

    /** How many nodes the tree holds, which is how many widgets it describes. */
    private static int countNodes(JsonObject node) {
        int count = 1;
        JsonElement children = node.get("children");
        if (children instanceof JsonArray array) {
            for (JsonElement child : array) {
                if (child instanceof JsonObject childNode) {
                    count += countNodes(childNode);
                }
            }
        }
        return count;
    }

    /** The map key that keeps snapshot names unique per scope rather than globally. */
    private record Name(int scope, String name) {}

    /** One captured tree: what it is called, when it was taken, and the nodes it holds. */
    private record Snapshot(int scope, String name, long tick, int widgets, JsonObject tree) {}
}
