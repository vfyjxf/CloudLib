package dev.vfyjxf.cloudlib.api.data.expose;

import dev.vfyjxf.cloudlib.api.network.UnaryFlowHandler;
import dev.vfyjxf.cloudlib.api.util.Namespace;

/**
 * A data point that can be asked for. Its type parameter is its value type, and the same {@code T}
 * runs from the declaration to the handle a presenter reads.
 * <p>
 * A channel is a first-class value an author keeps as a constant and passes around, so no lookup can
 * lose the type argument. The engine's wiring may hold a registry of channels; that registry is its
 * internal detail, and a channel itself never depends on one.
 *
 * @param id    the identity of this data point
 * @param codec how a value of this data point travels over the wire
 * @param <T>   the value type
 */
public record ExposeChannel<T>(Namespace id, UnaryFlowHandler<T> codec) {

    /**
     * @param id    the identity of the data point
     * @param codec how a value of the data point travels over the wire
     * @param <T>   the value type
     * @return a channel for {@code id}
     */
    public static <T> ExposeChannel<T> of(Namespace id, UnaryFlowHandler<T> codec) {
        return new ExposeChannel<>(id, codec);
    }
}
