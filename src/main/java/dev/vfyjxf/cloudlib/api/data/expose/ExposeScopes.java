package dev.vfyjxf.cloudlib.api.data.expose;

import java.util.Map;

/**
 * Opens a scope over a subject and the channels a panel asks for, which is what the presentation
 * layer's definition table and its source registrations together hand in.
 */
public final class ExposeScopes {

    /**
     * Resolves a scope's channels by source: the local ones bind straight to their supplier, and the
     * served ones aggregate into one request carrying no channel beyond this map's.
     *
     * @param subject the subject the scope attaches to, passed through to the subscription seam
     * @param sources the channels the scope asks for, each with the source it resolves to
     * @param seam    opens and releases the served half of the scope
     * @param <S>     the subject type
     * @return the open scope, closed by {@link ExposeScope#close()}
     */
    public static <S> ExposeScope open(
        S subject,
        Map<ExposeChannelSpec, ExposeSource<?>> sources,
        ExposeSubscriptionSeam<S> seam
    ) {
        return new ResolvedExposeScope<>(subject, sources, seam);
    }

    private ExposeScopes() {}
}
