package dev.vfyjxf.cloudlib.api.network.expose;

import dev.vfyjxf.cloudlib.api.data.handle.Handle;
import dev.vfyjxf.cloudlib.api.data.snapshot.Snapshot;
import dev.vfyjxf.cloudlib.api.network.FlowDecoder;
import dev.vfyjxf.cloudlib.api.network.FlowEncoder;
import dev.vfyjxf.cloudlib.api.network.UnaryFlowHandler;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/**
 * @param <T> the type of the exposed value
 */
public non-sealed interface Expose<T extends @Nullable Object> extends ExposeCommon {

    // region factory

    static <T> Expose<T> create(
        String name,
        short id,
        Snapshot<T> snapshot,
        ValueSupplier<T> valueSupplier,
        UnaryFlowHandler<T> exposeCodec
    ) {
        return new StandardExpose<>(name, id, snapshot, valueSupplier, exposeCodec, exposeCodec);
    }

    static <T> Expose<T> create(
        String name,
        short id,
        Snapshot<T> snapshot,
        ValueSupplier<T> valueSupplier,
        FlowEncoder<T> encoder,
        FlowDecoder<T> decoder
    ) {
        return new StandardExpose<>(name, id, snapshot, valueSupplier, encoder, decoder);
    }

    // endregion

    // region handle factory

    /**
     * Create an Expose backed by a {@link Handle}. The handle's dirty flag drives change detection
     * (via the internal {@code HandleSnapshot} adapter), and {@code handle::get} is the value supplier.
     * This is the push-based replacement for the snapshot/polling entry points above.
     * <p>
     * An empty handle has nothing to expose: {@link #current()} is null and the expose reports no
     * change until a value is stored.
     */
    static <T> Expose<T> create(String name, short id, Handle<T> handle, UnaryFlowHandler<T> exposeCodec) {
        return new StandardExpose<>(
            name,
            id,
            Snapshot.HandleSnapshot.of(handle),
            handle::get,
            exposeCodec,
            exposeCodec
        );
    }

    /**
     * Create an Expose backed by a {@link Handle}. See {@link #create(String, short, Handle, UnaryFlowHandler)}.
     */
    static <T> Expose<T> create(
        String name,
        short id,
        Handle<T> handle,
        FlowEncoder<T> encoder,
        FlowDecoder<T> decoder
    ) {
        return new StandardExpose<>(name, id, Snapshot.HandleSnapshot.of(handle), handle::get, encoder, decoder);
    }

    // endregion

    // region identity and debug info

    /**
     * @return the debug name of this value
     */
    @Override
    String name();

    /**
     * The id of this value,it represents the type of this value in the data stream.
     *
     * @return the id of this value
     */
    @Override
    short id();

    // endregion

    // region snapshot

    /**
     * @return the snapshot of this expose
     */
    @Contract(pure = true)
    Snapshot<T> snapshot();

    /**
     * @return the previous value of this Expose
     * @throws IllegalStateException if the snapshot is {@link Snapshot.None}
     */
    default @Nullable T previous() throws IllegalStateException {
        return snapshot().readValue();
    }

    @Override
    default boolean changed() {
        @Nullable
        T current = current();
        if (current == null) return false;
        var snapshot = snapshot();
        return switch (snapshot.currentState(current)) {
            case unchanged -> false;
            case changed -> true;
            case illegal -> {
                boolean readonly = snapshot instanceof Snapshot.Readonly;
                throw new IllegalStateException(
                    "Illegally modifity a " + (readonly ? "readonly" : "immutable reference") + " snapshot(id:" + id()
                            + " name:" + name() + ")"
                );
            }
        };
    }

    /**
     * @return the current value of this Expose, or null while it holds no value yet
     */
    @Contract(pure = true)
    @Nullable
    T current();

    // endregion

    // region client usage

    /**
     * register a consumer to be called when the value is received from the server.
     *
     * @param consumer the consumer to be called when the value is received
     */
    void whenReceive(Consumer<T> consumer);

    /**
     * Hands a value to this expose's {@link #whenReceive} listeners, exactly as reading a frame entry
     * does. A host a viewer subscribed to is served through the subscription layer, whose frames name
     * its channels by the indexes that viewer was granted rather than by the host's own ids, so the
     * host hands each decoded value in here instead of reading the stream into its own table.
     *
     * @param value the value to hand to this expose's listeners
     */
    @ApiStatus.Internal
    void receive(T value);

    // endregion
}
