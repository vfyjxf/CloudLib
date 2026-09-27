package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import dev.vfyjxf.cloudlib.api.util.Namespace;

/**
 * One channel's answer in an offer: the channel the client asked about, where it sits in the granted
 * order, and whether the server grants it.
 * <p>
 * The index is the channel's position among the granted channels, which is the {@code short} id that
 * channel carries in that viewer's table, so the values frames reuse the id-based format the expose
 * kernel already writes. Only a granted channel has one.
 *
 * @param id       the channel this offer answers for
 * @param index    the channel's position in the granted order, or {@code -1} when it is not granted
 * @param decision whether the server grants the channel
 */
public record ExposeOffer(Namespace id, int index, Decision decision) {

    private static final int noIndex = -1;

    /**
     * @param id    the channel the offer answers for
     * @param index the channel's position in the granted order
     * @return an offer granting that channel
     */
    public static ExposeOffer granted(Namespace id, int index) {
        return new ExposeOffer(id, index, Decision.granted);
    }

    /**
     * @param id the channel the offer answers for
     * @return an offer refusing that channel
     */
    public static ExposeOffer refused(Namespace id) {
        return new ExposeOffer(id, noIndex, Decision.refused);
    }

    /**
     * @param id the channel the offer answers for
     * @return an offer carrying no decision, for a channel the subject doesn't declare
     */
    public static ExposeOffer unknown(Namespace id) {
        return new ExposeOffer(id, noIndex, Decision.unknown);
    }

    /**
     * What the server decided about one asked-for channel.
     */
    public enum Decision {

        /** The channel is served, at the index the offer carries. */
        granted,
        /** The subject declares the channel but the server will not send it to this viewer. */
        refused,
        /** The subject declares no such channel. */
        unknown
    }
}
