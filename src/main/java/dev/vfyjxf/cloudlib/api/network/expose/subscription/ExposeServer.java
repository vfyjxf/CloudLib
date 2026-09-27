package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.subscription.ExposeServerRuntime;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.ApiStatus;

import java.util.Set;

/**
 * The server's initiative over the subscriptions it holds, as a command surface: grant channels
 * nobody asked for, take channels back, force every viewer to subscribe again, ask what a viewer is
 * being served.
 * <p>
 * A grant still passes the channel's own {@link ExposeGate}, so this decides what the server offers,
 * never what a gate would have refused. Sending stays the runtime's business: the frame a grant
 * produces goes through the same outbox and the same per-viewer tables the request path uses.
 */
@ApiStatus.NonExtendable
public interface ExposeServer {

    /**
     * @return the server's command surface
     */
    static ExposeServer instance() {
        return ExposeServerRuntime.instance();
    }

    /**
     * Starts serving a viewer the channels of a subject that its gate lets through, without waiting
     * for a request. The viewer is told its indexes and receives a full frame at once.
     *
     * @param subject the subject to serve
     * @param viewer  the player to serve it to
     */
    void grant(ExposeSubject<?> subject, ServerPlayer viewer);

    /**
     * Takes granted channels back from one viewer. The viewer is told which channels went away and
     * the channels stop being sent; asking for them again is the viewer's call, and the gate decides
     * whether that ask is answered.
     *
     * @param subject the subject to take channels from
     * @param viewer  the player to take them from
     * @param ids     the channels to take back
     */
    void revoke(ExposeSubject<?> subject, ServerPlayer viewer, Set<Namespace> ids);

    /**
     * Forces every viewer of a subject to subscribe again by moving that subject to a new generation,
     * and re-sends the full frame under it. A viewer still holding the old generation discards what
     * it receives and asks again, which is how the server invalidates what a viewer already believes.
     *
     * @param subject the subject to move to a new generation
     */
    void refresh(ExposeSubject<?> subject);

    /**
     * @param subject the subject to ask about
     * @param viewer  the player to ask about
     * @return whether that viewer is being served at least one channel of that subject
     */
    boolean watched(ExposeSubject<?> subject, ServerPlayer viewer);

    /**
     * Stops serving a subject and forgets it, telling every viewer which channels it took away. The
     * subject is gone rather than paused: serving it again starts from a request or a grant.
     *
     * @param subject the subject to close
     */
    void close(ExposeSubject<?> subject);
}
