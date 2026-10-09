package dev.vfyjxf.cloudlib.uitest.agent.debug;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The named-scope registry of the debug surface: the isolation a caller opens with
 * {@code POST /debug/scope} and hands back on every later call through its token.
 *
 * <p><b>Why scopes exist.</b> The debugger is one JVM-wide resource — one probe registry, one
 * tracker map, one event ring — and several callers (a main agent, its subagents) may share the one
 * dev client. Without scopes a {@code detach} by one of them disposes the session everyone else is
 * using and a {@code remove} can delete another's probe, and a crashed caller leaves its probes and
 * trackers behind forever. A scope is the cheap handle that fixes all three: registration records
 * which scope owns the resource, list and remove compare that owner, and a scope that stops being
 * touched expires (see {@link #expireAll()}).
 *
 * <p><b>The default scope.</b> Scope {@value #defaultScope} is implicit and always open: every call
 * that names no scope uses it, it has no token, and it never expires. It exists so the existing
 * unscoped {@code /debug/*} conversation keeps working byte for byte; a scope created here always
 * has an id of at least 1 and appears in {@link #list()}, while the default scope does not.
 *
 * <p><b>The token.</b> A scope's token is a fresh UUID string, returned exactly once by the open.
 * Every later call that carries the scope must carry the token, and a missing or mismatched token
 * is answered as if the scope did not exist — {@code NOT_FOUND}, never a distinct "forbidden" code.
 * A caller that only knows a scope id therefore cannot touch that scope's resources.
 *
 * <p><b>Locking.</b> The registry has its own lock, separate from the probe and tracker locks. The
 * HTTP handler threads validate, open and close under it; the client-tick harvester removes expired
 * scopes under it and then deletes their resources with the lock already released, so a harvest can
 * never be taken while the probe registry's own lock is held. No call here nests a probe or tracker
 * lock, which is what keeps the two lock families deadlock-free.
 */
public final class DebugScopes {

    /** The implicit scope every unscoped call uses; it has no token and never expires. */
    static final int defaultScope = 0;

    /** The TTL a scope gets when the caller names none. */
    static final int defaultTtlSeconds = 600;

    /** The longest TTL a caller can ask for; anything larger is clamped down to it. */
    static final int maxTtlSeconds = 3600;

    private final Map<Integer, DebugScope> scopes = new LinkedHashMap<>();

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
    public DebugScope open(@Nullable String name, @Nullable Integer ttlSeconds) {
        int seconds = ttlSeconds == null ? defaultTtlSeconds : Math.clamp(ttlSeconds, 0, maxTtlSeconds);
        synchronized (lock) {
            int id = nextId++;
            long now = System.currentTimeMillis();
            String resolved = name == null || name.isBlank() ? "scope-" + id : name;
            DebugScope scope = new DebugScope(id, resolved, UUID.randomUUID().toString(), now, now, seconds * 1000L);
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
            DebugScope known = scopes.get(scope);
            if (known == null || token == null || !known.token().equals(token)) {
                return false;
            }
            scopes.put(scope, known.seenNow());
            return true;
        }
    }

    /**
     * Closes one named scope, returning the handle that was removed. The token is checked the same
     * way {@link #validate} checks it; the default scope can never be closed.
     *
     * @return the closed scope, or {@code null} for an unknown scope or a bad token
     */
    public @Nullable DebugScope close(int scope, @Nullable String token) {
        if (scope == defaultScope) {
            return null;
        }
        synchronized (lock) {
            DebugScope known = scopes.get(scope);
            if (known == null || token == null || !known.token().equals(token)) {
                return null;
            }
            scopes.remove(scope);
            return known;
        }
    }

    /**
     * Removes and returns every scope whose TTL has elapsed since its last call. The entries are
     * removed here, under the registry lock, but their resources are left to the caller: closing a
     * cancelled scope deletes probes and trackers, which take locks of their own, and holding this
     * one while doing that would invert the handler thread's lock order.
     */
    public List<DebugScope> expireAll() {
        long now = System.currentTimeMillis();
        List<DebugScope> expired = new ArrayList<>();
        synchronized (lock) {
            Iterator<Map.Entry<Integer, DebugScope>> entries = scopes.entrySet().iterator();
            while (entries.hasNext()) {
                DebugScope scope = entries.next().getValue();
                if (scope.ttlMs() > 0L && now - scope.lastSeenAtMs() > scope.ttlMs()) {
                    expired.add(scope);
                    entries.remove();
                }
            }
        }
        return expired;
    }

    /** Every open named scope, oldest first. The default scope is not listed. */
    public List<DebugScope> list() {
        synchronized (lock) {
            return List.copyOf(scopes.values());
        }
    }

    /** One named scope and its liveness stamps; the token is never rendered by the HTTP surface. */
    public record DebugScope(int id, String name, String token, long createdAtMs, long lastSeenAtMs, long ttlMs) {

        /** This scope with its last-seen stamp moved to now. */
        DebugScope seenNow() {
            return new DebugScope(id, name, token, createdAtMs, System.currentTimeMillis(), ttlMs);
        }
    }
}
