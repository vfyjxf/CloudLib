package dev.vfyjxf.cloudlib.api.data.expose;

import dev.vfyjxf.cloudlib.api.data.handle.ReadOnlyHandle;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeChannelBinding;
import org.jetbrains.annotations.ApiStatus;

import java.util.List;

/**
 * The served half of a scope, as the data layer needs it: open one request covering exactly the given
 * bindings, and release it when the scope closes.
 * <p>
 * The subscription runtimes live in the subscription layer, so a scope delegates through this seam
 * instead of reaching for a session. An implementation resolves the subject against the client
 * session and hands back, for each binding, the handle that session mirrors the server's values into;
 * those handles must fire {@link ReadOnlyHandle#onChange} when a value arrives, because that is what
 * moves {@link ExposeScope#revision()}.
 *
 * @param <S> the subject type the implementation resolves against
 */
@ApiStatus.Internal
public interface ExposeSubscriptionSeam<S> {

    /**
     * @param subject  the subject the scope attached to
     * @param bindings exactly the served channels of the scope, and no others
     * @return the open subscription, released by {@link ExposeSubscription#close()}
     */
    ExposeSubscription subscribe(S subject, List<ExposeChannelBinding<?>> bindings);
}
