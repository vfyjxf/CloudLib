package dev.vfyjxf.cloudlib.uitest.agent;

/**
 * The error codes an {@link AgentToolService} reports through {@link AgentResult#errorCode()}.
 *
 * <p>They are wire values: the HTTP layer and the MCP adapter copy them verbatim into their
 * envelopes, so a caller can branch on a code without parsing the message.
 */
public final class AgentErrors {

    /** The request was malformed, or a required parameter was missing. */
    public static final String BAD_REQUEST = "BAD_REQUEST";

    /** The scene reference no longer matches the live-scene snapshot it was read from. */
    public static final String STALE_SCENE = "STALE_SCENE";

    /** The route did not resolve to a widget in the scene. */
    public static final String ROUTE_NOT_FOUND = "ROUTE_NOT_FOUND";

    /** The requested resource (server, uitest run, picker) is not running. */
    public static final String NOT_RUNNING = "NOT_RUNNING";

    /** The work outlived its deadline on the client thread. */
    public static final String TIMEOUT = "TIMEOUT";

    /** Anything unexpected; the message carries the failure's own text. */
    public static final String INTERNAL = "INTERNAL";

    private AgentErrors() {}
}
