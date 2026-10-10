package dev.vfyjxf.cloudlib.uitest.agent.debug;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.vfyjxf.cloudlib.uitest.agent.AgentErrors;
import dev.vfyjxf.cloudlib.uitest.agent.AgentResult;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Watches values that only exist while the client runs: one sample per client tick, and an event
 * whenever the sampled value is no longer equal to the one before it.
 *
 * <p><b>Why this is not JDI.</b> A watchpoint in the debugger means an event request on a field,
 * which needs a debug session, stops the thread on every access, and cannot see anything the code
 * never touches. The values an agent actually wants to follow — the player's position, the health
 * of the entity in front of it, the screen that is open — live in objects the client already has,
 * and reading them once a tick is free. So these trackers need no session at all, and they work on
 * the client thread, which is the only thread allowed to read client state.
 *
 * <p><b>Resolution.</b> A tracker is a root ({@code player}, {@code level}, {@code screen} or
 * {@code entity:<networkId>}) plus a dot-separated path walked over it: a field declared anywhere
 * up the type's hierarchy, or a no-argument getter named {@code getX}/{@code isX}/{@code x}. The
 * root is resolved again every tick, so a tracker survives a world change; the path is re-walked
 * each time too, because a field that stops resolving (a screen swapped for another type) must not
 * take the whole tick down. The path is resolved once at registration as well, so a typo is
 * rejected while the caller is still looking at the response rather than silently tracking
 * nothing.
 *
 * <p><b>Field-only trackers.</b> Reaching a value through a getter runs that getter, which may be
 * a lazy initialiser, an allocation or a computation — real side effects the caller did not ask
 * for, once per tick. A tracker registered with {@code fieldOnly} therefore refuses the getter
 * fallback: the path resolves only through declared fields, and a step with no such field fails
 * like any other unresolvable path — rejected at registration, skipped on a tick.
 *
 * <p><b>Value bookkeeping.</b> The comparison is {@link Objects#equals} against the previously
 * sampled object, which is held between ticks so the event can carry the value it changed from. A
 * value rewritten in place — the same object with its fields mutated — compares equal to itself and
 * fires nothing, so track the value (a position, a health) rather than a mutable holder of it. Each
 * change event is stamped by the event log with the wall-clock time it was recorded; a tracker
 * keeps the stamp of its own previous change event, so every change after the first carries
 * {@code deltaMs}, the milliseconds since that previous change. The first change of a tracker has
 * no predecessor to measure against and carries no {@code deltaMs}.
 *
 * <p><b>Scopes.</b> A tracker belongs to the scope that registered it, its samples are stamped with
 * that scope, and its name only has to be unique within it — two callers may both track
 * {@code "hp"} without colliding. Every read and remove here is filtered by the scope on the call,
 * so one caller cannot list or delete another's tracker.
 */
public final class TickTracker {

    private static final String entityPrefix = "entity:";

    private final DebugEventLog events;

    private final Map<TrackerKey, Tracker> trackers = new LinkedHashMap<>();

    TickTracker(DebugEventLog events) {
        this.events = events;
    }

    /**
     * Registers a tracker for {@code scope}, evaluating it once so that an unknown root or an
     * unresolvable path is rejected here.
     *
     * @param fieldOnly {@code true} to resolve the path through declared fields only, so no getter
     *     the path names is ever invoked
     * @return the tracker's descriptor, or {@link AgentErrors#badRequest}
     */
    public AgentResult add(int scope, String name, String root, String path, boolean fieldOnly) {
        if (name.isBlank()) {
            return AgentResult.error(AgentErrors.badRequest, "field 'name' is blank");
        }
        Object sampled;
        try {
            sampled = evaluate(root, path, fieldOnly);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return AgentResult
                    .error(AgentErrors.badRequest, "the tracker root or path does not resolve: " + describe(e));
        }
        synchronized (trackers) {
            TrackerKey key = new TrackerKey(scope, name);
            if (trackers.containsKey(key)) {
                return AgentResult.error(AgentErrors.badRequest, "a tracker named '" + name + "' already exists");
            }
            Tracker tracker = new Tracker(scope, name, root, path, fieldOnly);
            tracker.previous = sampled;
            trackers.put(key, tracker);
            return AgentResult.ok(descriptor(tracker));
        }
    }

    /** Removes one tracker owned by {@code scope}. */
    public AgentResult remove(int scope, String name) {
        synchronized (trackers) {
            if (trackers.remove(new TrackerKey(scope, name)) == null) {
                return AgentResult.error(AgentErrors.notFound, "no tracker named '" + name + "'");
            }
            JsonObject data = new JsonObject();
            data.addProperty("name", name);
            data.addProperty("removed", true);
            return AgentResult.ok(data);
        }
    }

    /** Every tracker owned by {@code scope} with the value it last sampled. */
    public AgentResult tracks(int scope) {
        JsonObject data = new JsonObject();
        data.add("tracks", tracksArray(scope));
        return AgentResult.ok(data);
    }

    /** Every tracker owned by {@code scope} with the value it last sampled. */
    public JsonArray tracksArray(int scope) {
        JsonArray list = new JsonArray();
        synchronized (trackers) {
            for (Tracker tracker : trackers.values()) {
                if (tracker.scope == scope) {
                    list.add(descriptor(tracker));
                }
            }
        }
        return list;
    }

    /** How many trackers {@code scope} owns. */
    public int count(int scope) {
        int count = 0;
        synchronized (trackers) {
            for (Tracker tracker : trackers.values()) {
                if (tracker.scope == scope) {
                    count++;
                }
            }
        }
        return count;
    }

    /** Removes every tracker owned by {@code scope} and returns how many went. */
    public int removeByScope(int scope) {
        synchronized (trackers) {
            int removed = 0;
            var entries = trackers.entrySet().iterator();
            while (entries.hasNext()) {
                if (entries.next().getValue().scope == scope) {
                    entries.remove();
                    removed++;
                }
            }
            return removed;
        }
    }

    /**
     * One client tick: samples every tracker and records the ones whose value moved. A tracker
     * whose root temporarily cannot be resolved — the level is unloading, the screen closed — keeps
     * its last value and is simply skipped, so a tick that cannot read a value never turns into a
     * spurious change event.
     */
    public void onTick() {
        List<Tracker> snapshot;
        synchronized (trackers) {
            snapshot = List.copyOf(trackers.values());
        }
        for (Tracker tracker : snapshot) {
            Object sampled;
            try {
                sampled = evaluate(tracker.root, tracker.path, tracker.fieldOnly);
            } catch (ReflectiveOperationException | RuntimeException e) {
                continue;
            }
            if (Objects.equals(tracker.previous, sampled)) {
                continue;
            }
            JsonObject payload = new JsonObject();
            payload.addProperty("name", tracker.name);
            payload.add("from", ValueRenderer.renderObject(tracker.previous));
            payload.add("to", ValueRenderer.renderObject(sampled));
            long atMs = System.currentTimeMillis();
            if (tracker.lastEventAtMs >= 0L) {
                payload.addProperty("deltaMs", atMs - tracker.lastEventAtMs);
            }
            events.record(DebugEventLog.kindTrack, tracker.scope, payload);
            tracker.lastEventAtMs = atMs;
            tracker.previous = sampled;
        }
    }

    private static JsonObject descriptor(Tracker tracker) {
        JsonObject json = new JsonObject();
        json.addProperty("name", tracker.name);
        json.addProperty("root", tracker.root);
        json.addProperty("path", tracker.path);
        json.addProperty("fieldOnly", tracker.fieldOnly);
        json.add("last", ValueRenderer.renderObject(tracker.previous));
        return json;
    }

    private static @Nullable Object evaluate(String root, String path, boolean fieldOnly)
            throws ReflectiveOperationException {
        Object value = resolve(root);
        if (path.isBlank()) {
            return value;
        }
        for (String step : path.split("\\.")) {
            if (step.isBlank()) {
                throw new NoSuchFieldException("empty step in path '" + path + "'");
            }
            if (value == null) {
                return null;
            }
            value = step(value, step, fieldOnly);
        }
        return value;
    }

    private static @Nullable Object resolve(String root) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            throw new IllegalStateException("the Minecraft client is not running");
        }
        if ("player".equals(root)) {
            return minecraft.player;
        }
        if ("level".equals(root)) {
            return minecraft.level;
        }
        if ("screen".equals(root)) {
            return minecraft.screen;
        }
        if (root.startsWith(entityPrefix)) {
            int networkId;
            try {
                networkId = Integer.parseInt(root.substring(entityPrefix.length()).trim());
            } catch (NumberFormatException e) {
                throw new IllegalStateException("the root '" + root + "' does not name an entity id");
            }
            Level level = minecraft.level;
            return level == null ? null : level.getEntity(networkId);
        }
        throw new IllegalStateException(
            "unknown root '" + root + "': expected player, level, screen or entity:<networkId>"
        );
    }

    /**
     * One path step: the field if any type up the hierarchy declares it, else — unless the tracker
     * asked for fields only — a no-argument getter. Fields win over getters because a getter may
     * compute a value where the field is the state.
     */
    private static @Nullable Object step(Object target, String name, boolean fieldOnly)
            throws ReflectiveOperationException {
        Class<?> type = target.getClass();
        for (Class<?> owner = type; owner != null; owner = owner.getSuperclass()) {
            Field field = declaredField(owner, name);
            if (field != null) {
                field.setAccessible(true);
                return field.get(target);
            }
        }
        if (fieldOnly) {
            throw new NoSuchFieldException(name + " on " + type.getName());
        }
        for (Class<?> owner = type; owner != null; owner = owner.getSuperclass()) {
            for (String candidate : List.of(getter("get", name), getter("is", name), name)) {
                Method method = declaredMethod(owner, candidate);
                if (method != null && method.getParameterCount() == 0 && method.getReturnType() != void.class) {
                    method.setAccessible(true);
                    return method.invoke(target);
                }
            }
        }
        throw new NoSuchFieldException(name + " on " + type.getName());
    }

    private static String getter(String prefix, String name) {
        return name.isEmpty() ? prefix : prefix + Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static @Nullable Field declaredField(Class<?> owner, String name) {
        try {
            return owner.getDeclaredField(name);
        } catch (NoSuchFieldException ignored) {
            return null;
        }
    }

    private static @Nullable Method declaredMethod(Class<?> owner, String name) {
        try {
            return owner.getDeclaredMethod(name);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private static String describe(Exception failure) {
        String message = failure.getMessage();
        return failure.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }

    /** The map key that keeps tracker names unique per scope rather than globally. */
    private record TrackerKey(int scope, String name) {}

    /** One registered tracker: what it watches, how it resolves it, and the value it last saw. */
    private static final class Tracker {

        private final int scope;
        private final String name;
        private final String root;
        private final String path;
        private final boolean fieldOnly;
        private @Nullable Object previous;

        /** When this tracker's last change event was recorded, or {@code -1} for none yet. */
        private long lastEventAtMs = -1L;

        private Tracker(int scope, String name, String root, String path, boolean fieldOnly) {
            this.scope = scope;
            this.name = name;
            this.root = root;
            this.path = path;
            this.fieldOnly = fieldOnly;
        }
    }
}
