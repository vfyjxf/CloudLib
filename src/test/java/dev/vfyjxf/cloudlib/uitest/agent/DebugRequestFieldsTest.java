package dev.vfyjxf.cloudlib.uitest.agent;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The long-valued request field the {@code /debug/eval} route reads, which the integer reader beside
 * it cannot serve: a JDI thread id is a {@code long}, and truncating one would aim the evaluation at
 * some other thread's frame. Everything else about the route's parsing is the shared reader set
 * already in use across the agent surface.
 */
class DebugRequestFieldsTest {

    private static JsonObject body(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    /** The field as a primitive, failing the test rather than returning when it is absent. */
    private static long threadId(String json) {
        return Objects.requireNonNull(AgentHttpServer.optionalLongField(body(json), "threadId"));
    }

    @Test
    void anAbsentOrNullFieldReadsAsNull() {
        assertNull(AgentHttpServer.optionalLongField(body("{}"), "threadId"));
        assertNull(AgentHttpServer.optionalLongField(body("{\"threadId\":null}"), "threadId"));
    }

    @Test
    void aNumberReadsAsItsFullLongValue() {
        assertEquals(42L, threadId("{\"threadId\":42}"));

        long beyondInt = 4_294_967_297L;
        assertEquals(beyondInt, threadId("{\"threadId\":" + beyondInt + "}"));
    }

    @Test
    void aNonNumberIsARequestLevelFailure() {
        assertThrows(
            AgentHttpServer.BadRequest.class,
            () -> AgentHttpServer.optionalLongField(body("{\"threadId\":\"7\"}"), "threadId")
        );
    }
}
