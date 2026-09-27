package dev.vfyjxf.cloudlib.api.network.expose.subscription;

/**
 * Decides when the server sends a value it is allowed to send.
 * <p>
 * Sending after the viewer asks and by delta afterwards is the default; a delivery may also send
 * without a request, once only, or on the server's own schedule. The initiative stays with the
 * server.
 */
@FunctionalInterface
public interface ExposeDelivery {

    /**
     * @param view      the subject as the viewer sees it
     * @param requested the viewer has asked for this channel
     * @return whether the server should send now
     */
    boolean due(ExposeView view, boolean requested);
}
