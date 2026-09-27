package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.util.Checks;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Where the kinds a subscription may name are declared, keyed by kind id. The standard kinds
 * register here at startup; both halves of the handshake look a request's kind id up in this
 * registry before they touch a locator, and a kind no one registered is what a request or an offer
 * for an unknown subject is answered from.
 */
@ApiStatus.Internal
public final class ExposeKindRegistry {

    private static final Map<Namespace, ExposeKind<?>> kinds = new HashMap<>();

    /**
     * @param kind the kind to declare
     * @param <S>  the locator type of that kind
     * @return the registered kind
     * @throws IllegalArgumentException if another kind is already declared under that id
     */
    public static <S> ExposeKind<S> register(ExposeKind<S> kind) {
        Checks.checkNotNull(kind, "kind");
        if (kinds.containsKey(kind.id())) {
            throw new IllegalArgumentException("Kind with id " + kind.id() + " already exists");
        }
        kinds.put(kind.id(), kind);
        return kind;
    }

    /**
     * @param id the kind id to look up
     * @return the kind declared under {@code id}, or null when none is
     */
    public static @Nullable ExposeKind<?> get(Namespace id) {
        Checks.checkNotNull(id, "id");
        return kinds.get(id);
    }

    private ExposeKindRegistry() {}
}
