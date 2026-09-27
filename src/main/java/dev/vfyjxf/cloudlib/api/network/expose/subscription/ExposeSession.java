package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannelSpec;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeLayerChannel;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeSubscriptionSeam;
import dev.vfyjxf.cloudlib.api.data.handle.Subscription;
import dev.vfyjxf.cloudlib.network.subscription.ExposeClientRuntime;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

/**
 * A client's subscription to one subject: what it asked for, where that ask stands, the values that
 * arrived, and the way to give it up.
 * <p>
 * One session belongs to one subject. Asking for channels sends one request; the server answers with
 * an offer that fixes each granted channel's index, and the values that follow land in this session's
 * handles, which is what {@link #value(ExposeChannel)} reads back. A session the server no longer
 * serves is re-asked by the runtime itself, with a growing delay between attempts, so a caller does
 * not have to watch for that.
 * <p>
 * {@link #seam()} is how the data layer reaches a session: a scope hands its served channels to that
 * seam and receives the handles their values arrive in.
 */
@ApiStatus.NonExtendable
public interface ExposeSession {

    /**
     * The session of a subject, created on first ask. A session created this way asks for nothing
     * until {@link #request(Collection)} names the channels it wants.
     *
     * @param subject the subject to subscribe to
     * @param <S>     the locator type of that subject's kind
     * @return the session of that subject
     */
    static <S> ExposeSession session(ExposeSubject<S> subject) {
        return ExposeClientRuntime.instance().session(subject);
    }

    /**
     * @param subject the subject to ask about
     * @param <S>     the locator type of that subject's kind
     * @return the session of that subject, or null when this client holds none
     */
    static <S> @Nullable ExposeSession sessionOrNull(ExposeSubject<S> subject) {
        return ExposeClientRuntime.instance().sessionOrNull(subject);
    }

    /**
     * The seam a scope opens its served half with: the request it carries becomes this subject's
     * session, and the handles that come back are the ones that session mirrors values into.
     *
     * @param <S> the locator type of the subject's kind
     * @return the client's subscription seam
     */
    static <S> ExposeSubscriptionSeam<ExposeSubject<S>> seam() {
        return ExposeClientRuntime.instance()::subscribe;
    }

    /**
     * @return the subject this session is about
     */
    ExposeSubject<?> subject();

    /**
     * @return where this session stands
     */
    ExposeState state();

    /**
     * Asks the server for exactly these channels, replacing what this session asked for before. The
     * same set asked for twice sends nothing the second time.
     *
     * @param channels the channels to ask for, plain or layer alike: an offer names a channel by id
     */
    void request(Collection<? extends ExposeChannelSpec> channels);

    /**
     * @param channel a channel this session asked for or was served
     * @param <T>     the value type of that channel
     * @return the value that arrived for it, or null while none has
     */
    <T> @Nullable T value(ExposeChannel<T> channel);

    /**
     * @param channel a layer channel this session asked for or was served
     * @param <T>     the type the server holds
     * @param <E>     the type the client reads
     * @return the decoded value that arrived for it, or null while none has
     */
    <T, E> @Nullable E value(ExposeLayerChannel<T, E> channel);

    /**
     * @param listener reads every offer the server sends for this subject
     * @return the registration, removed by its {@link Subscription#unsubscribe()}
     */
    Subscription onOffer(Consumer<List<ExposeOffer>> listener);

    /**
     * @param listener runs after every values frame that has been applied to this session's handles
     * @return the registration, removed by its {@link Subscription#unsubscribe()}
     */
    Subscription onValues(Runnable listener);

    /**
     * Gives the subject up: the server stops sending it to this client and forgets the record, and
     * this session holds nothing further. A released session is not reused; asking again means
     * {@link #session(ExposeSubject)}.
     */
    void release();
}
