package dev.vfyjxf.cloudlib.uitest.agent;

import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

/**
 * The outcome of one {@link AgentToolService} call: the payload a successful call produced, or the
 * code and message of a failure.
 *
 * <p>Exactly one side is present. The HTTP layer copies {@link #data()} into its envelope's
 * {@code data} member on success and {@link #errorCode()}/{@link #errorMessage()} into
 * {@code error} on failure, so a service method never throws for an expected failure.
 */
public final class AgentResult {

    private final @Nullable JsonObject data;
    private final @Nullable String errorCode;
    private final @Nullable String errorMessage;

    private AgentResult(@Nullable JsonObject data, @Nullable String errorCode, @Nullable String errorMessage) {
        this.data = data;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
    }

    /** A successful call carrying {@code data}. */
    public static AgentResult ok(JsonObject data) {
        return new AgentResult(data, null, null);
    }

    /** A failed call carrying one of {@link AgentErrors} and a human-readable message. */
    public static AgentResult error(String code, String message) {
        return new AgentResult(null, code, message);
    }

    /** Whether the call succeeded; when false, {@link #errorCode()} is set. */
    public boolean ok() {
        return errorCode == null;
    }

    /** The payload of a successful call, or {@code null} for a failure. */
    public @Nullable JsonObject data() {
        return data;
    }

    /** The failure code, one of {@link AgentErrors}, or {@code null} on success. */
    public @Nullable String errorCode() {
        return errorCode;
    }

    /** The failure message, or {@code null} on success. */
    public @Nullable String errorMessage() {
        return errorMessage;
    }
}
