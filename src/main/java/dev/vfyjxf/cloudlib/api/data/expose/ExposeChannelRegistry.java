package dev.vfyjxf.cloudlib.api.data.expose;

import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.util.Checks;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Where the channels a client may be served are declared, keyed by channel id. A frame names its
 * channels by id and nothing else, so a client that has to rebuild a channel it never asked for —
 * the offer of a subject nobody requested, in particular — looks the channel up here to find the
 * codec it reads values with.
 * <p>
 * A channel that is only ever asked for through a binding needs no entry: the binding carries the
 * channel itself. This registry is for the frames that arrive without one.
 */
@ApiStatus.Internal
public final class ExposeChannelRegistry {

    private static final Map<Namespace, ExposeChannelSpec> channels = new HashMap<>();

    /**
     * @param channel the channel to declare
     * @param <C>     the kind of channel, which the caller gets back unchanged
     * @return the registered channel
     * @throws IllegalArgumentException if another channel is already declared under that id
     */
    public static <C extends ExposeChannelSpec> C register(C channel) {
        Checks.checkNotNull(channel, "channel");
        if (channels.containsKey(channel.id())) {
            throw new IllegalArgumentException("Channel with id " + channel.id() + " already exists");
        }
        channels.put(channel.id(), channel);
        return channel;
    }

    /**
     * @param id the channel id to look up
     * @return the channel declared under {@code id}, or null when none is
     */
    public static @Nullable ExposeChannelSpec get(Namespace id) {
        Checks.checkNotNull(id, "id");
        return channels.get(id);
    }

    private ExposeChannelRegistry() {}
}
