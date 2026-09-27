package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.util.Checks;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The channels one subject declares, in the order it declared them: the server's answer to what a
 * viewer may be told about that subject. A channel the catalog does not hold is answered as unknown
 * rather than refused, which is how "this machine serves no progress data" becomes an explicit
 * statement instead of an absent one.
 */
public final class ExposeCatalog {

    private final List<ExposeChannelBinding<?>> bindings;
    private final Map<Namespace, ExposeChannelBinding<?>> byId;

    private ExposeCatalog(List<ExposeChannelBinding<?>> bindings, Map<Namespace, ExposeChannelBinding<?>> byId) {
        this.bindings = bindings;
        this.byId = byId;
    }

    /**
     * @return a builder collecting the channels a subject declares
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @return the declared channels in declaration order, immutable
     */
    public List<ExposeChannelBinding<?>> bindings() {
        return bindings;
    }

    /**
     * @param id the channel id to look up
     * @return the binding declared for that channel, or null when the catalog holds none
     */
    public @Nullable ExposeChannelBinding<?> get(Namespace id) {
        Checks.checkNotNull(id, "id");
        return byId.get(id);
    }

    /**
     * @return whether the subject declares no channel at all
     */
    public boolean isEmpty() {
        return bindings.isEmpty();
    }

    /**
     * Collects a subject's declarations. One channel is declared once: binding the same channel id
     * twice is a mistake in the host, not a merge.
     */
    public static final class Builder {

        private final Map<Namespace, ExposeChannelBinding<?>> channels = new LinkedHashMap<>();

        private Builder() {}

        /**
         * @param binding the declaration for one channel
         * @return this builder
         * @throws IllegalArgumentException if a channel with that id is already declared
         */
        public Builder bind(ExposeChannelBinding<?> binding) {
            Checks.checkNotNull(binding, "binding");
            Namespace id = binding.channel().id();
            if (channels.putIfAbsent(id, binding) != null) {
                throw new IllegalArgumentException("Channel " + id + " is already declared in this catalog");
            }
            return this;
        }

        /**
         * @return the catalog of everything declared so far
         */
        public ExposeCatalog build() {
            return new ExposeCatalog(List.copyOf(channels.values()), Map.copyOf(channels));
        }
    }
}
