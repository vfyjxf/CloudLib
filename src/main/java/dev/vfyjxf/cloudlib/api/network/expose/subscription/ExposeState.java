package dev.vfyjxf.cloudlib.api.network.expose.subscription;

/**
 * Where a client-side subscription stands.
 */
public enum ExposeState {

    /** Nothing has been asked for yet. */
    idle,
    /** A request is out and no offer has come back. */
    requested,
    /** The server granted channels and their values are arriving. */
    served,
    /** The server turned the request down; asking again is the client's call. */
    refused,
    /** The server took granted channels away; a wanted channel is asked for again. */
    revoked
}
