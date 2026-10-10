package dev.vfyjxf.cloudlib.uitest.agent.net;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The {@code /net} namespace's tap registry: which scope wants to observe which payload types, and
 * with which rendering.
 *
 * <p><b>What a tap is.</b> One tap is one scope's standing request: a list of type patterns and a
 * flag saying whether the matched payloads should be decoded into an event body. It is
 * deliberately not a subscription to the network itself — the one global
 * {@link dev.vfyjxf.cloudlib.api.network.payload.PayloadTaps} callback asks this registry which
 * taps match a payload that just arrived, and records one event per matching tap. That is what
 * makes two scopes that tapped the same type each get their own event, and what makes a payload no
 * tap names cost one lookup and nothing else.
 *
 * <p><b>Patterns.</b> A type pattern is either an exact {@code namespace:path} or a prefix: a
 * pattern ending in {@code *} matches every type whose id starts with the text before the star, so
 * {@code cloudlib:*} names the whole mod and a bare {@code *} names everything on the wire.
 *
 * <p><b>Why the registry has a lock and an idle flag.</b> Taps are added, listed and removed by the
 * HTTP handler threads while the tap callback — which runs on whichever network thread delivered
 * the payload — reads them, so the map is guarded. The {@code idle} flag exists so the callback's
 * hot path is one volatile read and a return: with no tap registered, arriving payloads do no work
 * at all, which is the whole bargain of a probe that is always installed but almost never used.
 *
 * <p><b>Ownership.</b> Every tap records the scope that opened it, and every mutating call compares
 * that owner, so a caller naming another scope's tap is answered as if the id did not exist (the
 * {@code NOT_FOUND} the route layer renders) rather than deleting someone else's subscription.
 */
public final class NetTaps {

    private final Map<Integer, Tap> taps = new LinkedHashMap<>();

    private final Object lock = new Object();

    /** Whether any tap is registered; read without the lock by the payload callback. */
    private volatile boolean idle = true;

    private int nextId = 1;

    /**
     * Registers one tap for {@code scope} and returns it, id included.
     *
     * @param types the type patterns the tap matches, copied into the record
     * @param decode whether matched payloads are rendered into the event body
     */
    public Tap add(int scope, List<String> types, boolean decode) {
        synchronized (lock) {
            Tap tap = new Tap(nextId++, scope, List.copyOf(types), decode);
            taps.put(tap.id(), tap);
            idle = false;
            return tap;
        }
    }

    /**
     * Removes {@code id} when {@code scope} owns it.
     *
     * @return {@code false} for an unknown id or one another scope owns, which the caller renders as
     *     {@code NOT_FOUND}
     */
    public boolean remove(int scope, int id) {
        synchronized (lock) {
            Tap known = taps.get(id);
            if (known == null || known.scope() != scope) {
                return false;
            }
            taps.remove(id);
            idle = taps.isEmpty();
            return true;
        }
    }

    /** Every tap {@code scope} owns, registration order. */
    public List<Tap> list(int scope) {
        synchronized (lock) {
            List<Tap> owned = new ArrayList<>();
            for (Tap tap : taps.values()) {
                if (tap.scope() == scope) {
                    owned.add(tap);
                }
            }
            return owned;
        }
    }

    /**
     * The taps whose patterns match {@code typeId}, in registration order. Called once per arriving
     * payload, so it short-circuits on {@link #isEmpty()} before taking the lock.
     */
    public List<Tap> matching(String typeId) {
        if (idle) {
            return List.of();
        }
        synchronized (lock) {
            List<Tap> matched = new ArrayList<>();
            for (Tap tap : taps.values()) {
                if (tap.matches(typeId)) {
                    matched.add(tap);
                }
            }
            return matched;
        }
    }

    /**
     * Deletes every tap {@code scope} owned, returning how many went. The reap listener calls it
     * when the scope registry reports the scope closed or expired, so an abandoned caller leaves no
     * subscription behind.
     */
    public int removeByScope(int scope) {
        synchronized (lock) {
            int removed = 0;
            var iterator = taps.values().iterator();
            while (iterator.hasNext()) {
                if (iterator.next().scope() == scope) {
                    iterator.remove();
                    removed++;
                }
            }
            if (removed > 0) {
                idle = taps.isEmpty();
            }
            return removed;
        }
    }

    /** Whether no tap is registered, which is what switches the whole feed off. */
    public boolean isEmpty() {
        return idle;
    }

    /**
     * Whether {@code pattern} names {@code typeId}: an exact match, or — for a pattern ending in
     * {@code *} — a prefix match on everything before the star.
     */
    public static boolean matches(String pattern, String typeId) {
        if (pattern.endsWith("*")) {
            return typeId.startsWith(pattern.substring(0, pattern.length() - 1));
        }
        return pattern.equals(typeId);
    }

    /**
     * One registered tap: the scope that owns it, the patterns it matches, and whether its events
     * carry a decoded body. The owner scope is what every mutating call compares and what every
     * event it produces is stamped with.
     */
    public record Tap(int id, int scope, List<String> types, boolean decode) {

        /** Whether any of this tap's patterns names {@code typeId}. */
        public boolean matches(String typeId) {
            for (String pattern : types) {
                if (NetTaps.matches(pattern, typeId)) {
                    return true;
                }
            }
            return false;
        }
    }
}
