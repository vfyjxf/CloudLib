package dev.vfyjxf.cloudlib.uitest.agent;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The named-scope registry of the agent surface: the isolation any namespace opens with a scope call
 * and hands back on every later call through its token.
 *
 * <p><b>Why scopes exist.</b> Every namespace of the agent surface owns JVM-wide state — the
 * debugger has one probe registry, one tracker map and one event ring; a data-flow namespace will
 * own its taps and buffers — and several callers (a main agent, its subagents) share the one dev
 * client. Without scopes a {@code detach} by one of them disposes the session everyone else is using
 * and a {@code remove} can delete another's probe, and a crashed caller leaves its resources behind
 * forever. A scope is the cheap handle that fixes all three: a namespace records which scope owns
 * each resource, list and remove compare that owner, and a scope that stops being touched expires
 * (see {@link #expireAll()}).
 *
 * <p><b>One registry, many namespaces.</b> The registry itself is namespace-blind — it only mints
 * ids, hands out tokens and reaps what goes stale — and each namespace subscribes the cleanup it
 * needs through {@link #addReapListener(ReapListener)}. That keeps scope accounting in one place
 * while the resources stay with the namespace that owns them. The shared instance lives in
 * {@link AgentServices#scopes()}.
 *
 * <p><b>The default scope.</b> Scope {@value #defaultScope} is implicit and always open: every call
 * that names no scope uses it, it has no token, and it never expires. It exists so an existing
 * unscoped conversation keeps working byte for byte; a scope created here always has an id of at
 * least 1 and appears in {@link #list()}, while the default scope does not.
 *
 * <p><b>The token.</b> A scope's token is a fresh UUID string, returned exactly once by the open.
 * Every later call that carries the scope must carry the token, and a missing or mismatched token
 * is answered as if the scope did not exist — {@code NOT_FOUND}, never a distinct "forbidden" code.
 * A caller that only knows a scope id therefore cannot touch that scope's resources.
 *
 * <p><b>Locking and the reap listeners.</b> The registry has its own lock, separate from every
 * namespace's locks. The HTTP handler threads validate, open and close under it; the client-tick
 * harvester removes expired scopes under it. Reap listeners are <em>never</em> called under that
 * lock: {@link #close(int, String)} and {@link #expireAll()} remove the entries first, then fire
 * every listener outside the lock, so a listener may freely take its own namespace's locks — the
 * deadlock the old in-lock cleanup would have invited. A listener that throws is caught and logged
 * so one broken namespace cannot stop the reap for the others. No call here nests a namespace lock,
 * which is what keeps the two lock families deadlock-free.
 */
public final class AgentScopes {

    /** The implicit scope every unscoped call uses; it has no token and never expires. */
    public static final int defaultScope = 0;

    /** The TTL a scope gets when the caller names none. */
    public static final int defaultTtlSeconds = 600;

    /** The longest TTL a caller can ask for; anything larger is clamped down to it. */
    public static final int maxTtlSeconds = 3600;

    private static final Logger logger = LoggerFactory.getLogger("cloudlib/agent");

    private final Map<Integer, Scope> scopes = new LinkedHashMap<>();

    private final List<ReapListener> reapListeners = new ArrayList<>();

    private final Object lock = new Object();

    private int nextId = 1;

    /**
     * Opens a named scope and returns its handle, the only time the token is ever handed out.
     *
     * @param name the scope's display name; {@code null} or blank becomes {@code "scope-<id>"}
     * @param ttlSeconds how long the scope survives without a call, {@code 0} for never, clamped to
     *     {@code [0, }{@value #maxTtlSeconds}{@code ]}; {@code null} means
     *     {@value #defaultTtlSeconds}
     */
    public Scope open(@Nullable String name, @Nullable Integer ttlSeconds) {
        int seconds = ttlSeconds == null ? defaultTtlSeconds : Math.clamp(ttlSeconds, 0, maxTtlSeconds);
        synchronized (lock) {
            int id = nextId++;
            long now = System.currentTimeMillis();
            String resolved = name == null || name.isBlank() ? "scope-" + id : name;
            Scope scope = new Scope(id, resolved, UUID.randomUUID().toString(), now, now, seconds * 1000L);
            scopes.put(id, scope);
            return scope;
        }
    }

    /**
     * Whether a call may act as {@code scope}, and refreshes that scope's last-seen stamp when it
     * may. The default scope and a call that names no scope are always accepted; a named scope is
     * accepted only when it is open and the token matches.
     *
     * @return {@code false} for an unknown scope or a missing/mismatched token, which the caller
     *     renders as {@code NOT_FOUND}
     */
    public boolean validate(@Nullable Integer scope, @Nullable String token) {
        if (scope == null || scope == defaultScope) {
            return true;
        }
        synchronized (lock) {
            Scope known = scopes.get(scope);
            if (known == null || token == null || !known.token().equals(token)) {
                return false;
            }
            scopes.put(scope, known.seenNow());
            return true;
        }
    }

    /**
     * Closes one named scope, returning the handle that was removed and telling every reap listener
     * to delete what the scope still owned. The token is checked the same way {@link #validate}
     * checks it; the default scope can never be closed.
     *
     * <p>The listener callbacks run after the scope has left the registry and outside its lock, so a
     * listener sees the scope as already closed and may take locks of its own.
     *
     * @return the closed scope, or {@code null} for an unknown scope or a bad token
     */
    public @Nullable Scope close(int scope, @Nullable String token) {
        if (scope == defaultScope) {
            return null;
        }
        Scope removed;
        synchronized (lock) {
            Scope known = scopes.get(scope);
            if (known == null || token == null || !known.token().equals(token)) {
                return null;
            }
            scopes.remove(scope);
            removed = known;
        }
        fireReaped(List.of(removed));
        return removed;
    }

    /**
     * Removes and notifies every scope whose TTL has elapsed since its last call. The entries leave
     * the registry here, under the registry lock, but their resources are deleted by the reap
     * listeners, which are called after the lock is released: deleting them takes namespace locks of
     * their own, and holding this one while doing that would invert the handler thread's lock order.
     *
     * @return the scopes that were reaped, oldest first
     */
    public List<Scope> expireAll() {
        long now = System.currentTimeMillis();
        List<Scope> expired = new ArrayList<>();
        synchronized (lock) {
            Iterator<Map.Entry<Integer, Scope>> entries = scopes.entrySet().iterator();
            while (entries.hasNext()) {
                Scope scope = entries.next().getValue();
                if (scope.ttlMs() > 0L && now - scope.lastSeenAtMs() > scope.ttlMs()) {
                    expired.add(scope);
                    entries.remove();
                }
            }
        }
        fireReaped(expired);
        return expired;
    }

    /** Every open named scope, oldest first. The default scope is not listed. */
    public List<Scope> list() {
        synchronized (lock) {
            return List.copyOf(scopes.values());
        }
    }

    /**
     * Subscribes a listener to every scope the registry reaps — by {@link #close(int, String)} or by
     * an expired TTL — so a namespace can delete the resources that scope owned. Listeners fire in
     * registration order, outside the registry lock, and one that throws does not stop the rest.
     */
    public void addReapListener(ReapListener listener) {
        synchronized (lock) {
            reapListeners.add(listener);
        }
    }

    /**
     * Tells every listener which scopes just left the registry. Called with the registry lock
     * released, and neither the registry nor any namespace lock is held while a listener runs.
     */
    private void fireReaped(List<Scope> reaped) {
        if (reaped.isEmpty()) {
            return;
        }
        List<ReapListener> listeners;
        synchronized (lock) {
            if (reapListeners.isEmpty()) {
                return;
            }
            listeners = List.copyOf(reapListeners);
        }
        for (Scope scope : reaped) {
            for (ReapListener listener : listeners) {
                try {
                    listener.onScopeReaped(scope.id());
                } catch (RuntimeException e) {
                    // One namespace must not be able to stop the reap for the others, so a listener
                    // failure is reported and the harvest carries on.
                    logger.warn("[agent] a scope reap listener failed for scope {}: {}", scope.id(), e.toString());
                }
            }
        }
    }

    /** What a namespace does with a scope that just left the registry. */
    @FunctionalInterface
    public interface ReapListener {

        /**
         * Deletes whatever {@code scopeId} still owned. Runs outside the registry lock, so it may
         * take the namespace's own locks; an exception is caught by the registry, not propagated.
         */
        void onScopeReaped(int scopeId);
    }

    /** One named scope and its liveness stamps; the token is never rendered by the HTTP surface. */
    public record Scope(int id, String name, String token, long createdAtMs, long lastSeenAtMs, long ttlMs) {

        /** This scope with its last-seen stamp moved to now. */
        Scope seenNow() {
            return new Scope(id, name, token, createdAtMs, System.currentTimeMillis(), ttlMs);
        }
    }
}
