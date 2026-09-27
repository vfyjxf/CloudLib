package dev.vfyjxf.cloudlib.api.data.expose;

import dev.vfyjxf.cloudlib.api.data.handle.ReadOnlyHandle;
import org.jetbrains.annotations.ApiStatus;

/**
 * One open served request: the handles its channels' values arrive in, and the way to release it.
 */
@ApiStatus.Internal
public interface ExposeSubscription extends AutoCloseable {

    /**
     * @param channel one of the channels the request was opened with
     * @param <T>     the value type of that channel
     * @return the handle the values of that channel arrive in
     */
    <T> ReadOnlyHandle<T> handle(ExposeChannel<T> channel);

    /**
     * @param channel one of the layer channels the request was opened with
     * @param <T>     the type the server holds
     * @param <E>     the type the client reads
     * @return the handle the decoded values of that channel arrive in
     */
    <T, E> ReadOnlyHandle<E> handle(ExposeLayerChannel<T, E> channel);

    /**
     * Releases the request: the server stops sending these channels to this viewer and forgets the
     * record.
     */
    @Override
    void close();
}
