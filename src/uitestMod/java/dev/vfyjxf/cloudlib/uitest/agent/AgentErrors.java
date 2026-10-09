package dev.vfyjxf.cloudlib.uitest.agent;

/**
 * The error codes an {@link AgentToolService} reports through {@link AgentResult#errorCode()}.
 *
 * <p>They are wire values: the HTTP layer and the MCP adapter copy them verbatim into their
 * envelopes, so a caller can branch on a code without parsing the message.
 */
public final class AgentErrors {

    /** The request was malformed, or a required parameter was missing. */
    public static final String badRequest = "BAD_REQUEST";

    /** No route matches the requested method and path, or the named entity is not loaded. */
    public static final String notFound = "NOT_FOUND";

    /** The scene reference no longer matches the live-scene snapshot it was read from. */
    public static final String staleScene = "STALE_SCENE";

    /** The route did not resolve to a widget in the scene. */
    public static final String routeNotFound = "ROUTE_NOT_FOUND";

    /** The requested resource (server, uitest run, picker) is not running. */
    public static final String notRunning = "NOT_RUNNING";

    /** The work outlived its deadline on the client thread. */
    public static final String timeout = "TIMEOUT";

    /** Anything unexpected; the message carries the failure's own text. */
    public static final String internal = "INTERNAL";

    private AgentErrors() {}
}
