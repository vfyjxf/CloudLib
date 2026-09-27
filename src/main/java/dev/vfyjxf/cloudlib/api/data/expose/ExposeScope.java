package dev.vfyjxf.cloudlib.api.data.expose;

import dev.vfyjxf.cloudlib.api.data.handle.ReadOnlyHandle;

/**
 * One data intake: the subject a panel attached to plus the channels that panel asked for. It is open
 * while the panel is and closed when the panel is done with it.
 * <p>
 * A channel whose source computes locally binds straight to its supplier and costs no traffic; the
 * channels the server serves are aggregated into a single request, and only the channels this scope
 * asked for are in it.
 */
public interface ExposeScope extends AutoCloseable {

    /**
     * @param channel a channel this scope was opened with
     * @param <T>     the value type of that channel
     * @return the handle this scope resolved for the channel
     * @throws IllegalArgumentException if the scope was not opened with that channel: asking for one
     *                                  it never declared is a programming error, not missing data
     */
    <T> ReadOnlyHandle<T> handle(ExposeChannel<T> channel);

    /**
     * The same answer for a layer channel, whose handle carries what a client reads rather than what
     * the server holds.
     *
     * @param channel a layer channel this scope was opened with
     * @param <T>     the type the server holds
     * @param <E>     the type the client reads
     * @return the handle this scope resolved for the channel
     * @throws IllegalArgumentException if the scope was not opened with that channel
     */
    <T, E> ReadOnlyHandle<E> handle(ExposeLayerChannel<T, E> channel);

    /**
     * The value version of this scope, first advancing its local sources. A local source counts as
     * moved when its supplier now yields a value different from the one it last published, and a
     * supplier that reports no value yet publishes nothing. Any handle of this scope that changes
     * bumps the version, so a caller may use it as a change stamp.
     *
     * @return the current version
     */
    long revision();

    /**
     * Drops every handle and releases the server request this scope opened. Closing twice has no
     * further effect.
     */
    @Override
    void close();
}
