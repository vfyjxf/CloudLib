package dev.vfyjxf.cloudlib.uitest.scenarios.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServerState;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServers;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * The world-data contract of the agent debug server: the four {@code /world/*} endpoints, request by
 * request, against a live integrated world.
 *
 * <p>Every answer is the shared envelope {@code {schema:1, ok, tick, data|error}}. This scenario
 * needs a real world ({@code requiresWorld = true}) and no screen of its own: the block, entity,
 * roster and player reads all come from the client's own loaded level, so a world with a spawned
 * player is the whole fixture. The harness world is a fixed-seed superflat level (see
 * {@code WorldBootstrap}/{@code WorldRules}), which is what makes the two block assertions stable:
 * its top solid layer sits far below y=0, so {@link #highAirY} is guaranteed to be open air.
 *
 * <p>The pinned shape is not just "ok": {@code /world/player} must describe the client player
 * ({@code type == "minecraft:player"}, positive health, a game mode and a numeric position);
 * {@code /world/block} must answer the exact position asked for with a namespaced block id, a
 * {@code properties} object and a {@code blockEntity} member (null when there is none);
 * {@code /world/entities} must answer the default radius of 32 with a well-formed entry per entity;
 * and {@code /world/entity} must resolve the client player by their own network id — the id read
 * back from {@code /world/player} is what is queried, so the two endpoints are pinned to agree.
 *
 * <p><b>The error contract, and where it is enforced.</b> A malformed or missing parameter is
 * rejected by the route before any client state is touched and answers HTTP {@code 400} with
 * {@code BAD_REQUEST}: a {@code /world/block} without a position, a non-integer coordinate, a
 * non-numeric radius, a {@code /world/entity} without an id. A domain failure is different and
 * deliberately so: an entity id that names no loaded entity is a well-formed request whose lookup
 * failed, so it answers HTTP {@code 200} with {@code ok:false} and {@code NOT_FOUND}. A value that
 * parses but is out of range — a radius outside {@code (0, 256]} — is judged by the service, not the
 * route, and answers {@code 200} with {@code BAD_REQUEST}, matching {@code maxDepth} and
 * {@code maxMarks}. The statuses are read from {@link HttpResponse#statusCode()}, so a domain
 * failure that was rendered as a transport error cannot pass.
 *
 * <p><b>Why the requests are not made from a step.</b> Every agent handler hops onto the Minecraft
 * client thread and waits for it, so a client-thread step that blocked on a request to itself would
 * deadlock. All requests are therefore fired from one background daemon thread and the client thread
 * only polls the completed probe from {@code waitUntil} and {@code check} steps.
 */
@ClientScenario(
    name = "cloudlib.agentWorld",
    group = "agenttools",
    tags = {"agenttools"},
    requiresWorld = true,
    hideGui = true,
    timeoutMs = 60_000,
    scenarioTimeoutMs = 180_000
)
public final class AgentWorldScenario {

    /** The highest Y inside the overworld build range: -64 plus the 384-high sea of air above. */
    private static final int highAirY = 319;

    /** The first Y outside the build range, kept only as evidence of what the endpoint reports there. */
    private static final int aboveWorldY = 320;

    /** An entity id no loaded test world is expected to carry. */
    private static final int unknownEntityId = 999_999;

    public void define(ScenarioBuilder build) {
        WorldProbe probe = new WorldProbe();
        build.guiScale(2).log("agentWorld: pin the /world/* block, entity, roster and player contract")
                .action("start the agent server on an OS-chosen port", context -> probe.startServer())
                .check(
                    "the agent server is running",
                    AgentServers::isRunning,
                    () -> "running=" + AgentServers.isRunning()
                ).check("the server published a bound port", () -> probe.port > 0, () -> "port=" + probe.port)

                .action("fire every request from a background thread", context -> probe.fireRequests())
                .waitUntil("the HTTP responses are in", probe::finished)

                .check(
                    "the background thread completed without a transport failure",
                    () -> probe.failure == null,
                    () -> String.valueOf(probe.failure)
                )
                .action(
                    "log the out-of-world block reply",
                    context -> context.log("block at y=" + aboveWorldY + ": " + describe(probe.aboveWorld))
                )

                .check(
                    "GET /world/player answers 200 ok:true describing the client player",
                    () -> playerShape(probe.player),
                    () -> describe(probe.player)
                )
                .check(
                    "GET /world/block under the player answers a namespaced block with properties and blockEntity",
                    () -> blockShape(probe.blockUnderPlayer),
                    () -> describe(probe.blockUnderPlayer)
                )
                .check(
                    "GET /world/block high in the air answers minecraft:air",
                    () -> "minecraft:air".equals(text(data(probe.highAir), "block")),
                    () -> describe(probe.highAir)
                )
                .check(
                    "GET /world/entities answers radius 32 with well-formed entity entries",
                    () -> entitiesShape(probe.entities),
                    () -> describe(probe.entities)
                )
                .check(
                    "GET /world/entity with the player's own network id answers minecraft:player",
                    () -> "minecraft:player".equals(text(data(probe.entityById), "type")),
                    () -> describe(probe.entityById) + " id=" + probe.playerId
                )
                .check(
                    "GET /world/entity with an unknown id answers 200 NOT_FOUND",
                    () -> envelopeError(probe.entityUnknown, 200, "NOT_FOUND"),
                    () -> describe(probe.entityUnknown)
                )

                .check(
                    "GET /world/block without a position answers 400 BAD_REQUEST",
                    () -> envelopeError(probe.blockNoPosition, 400, "BAD_REQUEST"),
                    () -> describe(probe.blockNoPosition)
                )
                .check(
                    "GET /world/block with a non-integer z answers 400 BAD_REQUEST",
                    () -> envelopeError(probe.blockBadZ, 400, "BAD_REQUEST"),
                    () -> describe(probe.blockBadZ)
                )
                .check(
                    "GET /world/entities?radius=0 answers 200 BAD_REQUEST (a service-level value check)",
                    () -> envelopeError(probe.radiusZero, 200, "BAD_REQUEST"),
                    () -> describe(probe.radiusZero)
                )
                .check(
                    "GET /world/entities?radius=9999 answers 200 BAD_REQUEST (a service-level value check)",
                    () -> envelopeError(probe.radiusHuge, 200, "BAD_REQUEST"),
                    () -> describe(probe.radiusHuge)
                )
                .check(
                    "GET /world/entities?radius=abc answers 400 BAD_REQUEST",
                    () -> envelopeError(probe.radiusText, 400, "BAD_REQUEST"),
                    () -> describe(probe.radiusText)
                )
                .check(
                    "GET /world/entities?radius=-5 answers 200 BAD_REQUEST (a service-level value check)",
                    () -> envelopeError(probe.radiusNegative, 200, "BAD_REQUEST"),
                    () -> describe(probe.radiusNegative)
                )
                .check(
                    "GET /world/entity without an id answers 400 BAD_REQUEST",
                    () -> envelopeError(probe.entityNoId, 400, "BAD_REQUEST"),
                    () -> describe(probe.entityNoId)
                )

                .teardown(AgentServers::stop);
    }

    /** Whether the reply is {@code /world/player}'s payload: the client player with a live body. */
    private static boolean playerShape(@Nullable Reply reply) {
        if (!envelopeOk(reply)) {
            return false;
        }
        JsonObject data = data(reply);
        if (data == null || !"minecraft:player".equals(text(data, "type"))) {
            return false;
        }
        if (intMember(data, "id") == null) {
            return false;
        }
        JsonElement health = data.get("health");
        if (health == null
                || !health.isJsonPrimitive()
                || !health.getAsJsonPrimitive().isNumber()
                || health.getAsDouble() <= 0) {
            return false;
        }
        String gameMode = text(data, "gameMode");
        if (gameMode == null || gameMode.isEmpty()) {
            return false;
        }
        JsonElement pos = data.get("pos");
        return pos instanceof JsonObject posObject
                && numeric(posObject, "x")
                && numeric(posObject, "y")
                && numeric(posObject, "z");
    }

    /**
     * Whether the reply is {@code /world/block}'s payload: a namespaced block id, a {@code properties}
     * object and a {@code blockEntity} member (present even when it is null).
     */
    private static boolean blockShape(@Nullable Reply reply) {
        if (!envelopeOk(reply)) {
            return false;
        }
        JsonObject data = data(reply);
        if (data == null) {
            return false;
        }
        String block = text(data, "block");
        if (block == null || !block.contains(":")) {
            return false;
        }
        return data.get("properties") instanceof JsonObject && data.has("blockEntity");
    }

    /**
     * Whether the reply is {@code /world/entities}' payload: the default radius, a count that matches
     * the roster, and one well-formed entry per entity.
     */
    private static boolean entitiesShape(@Nullable Reply reply) {
        if (!envelopeOk(reply)) {
            return false;
        }
        JsonObject data = data(reply);
        if (data == null) {
            return false;
        }
        JsonElement radius = data.get("radius");
        if (radius == null
                || !radius.isJsonPrimitive()
                || !radius.getAsJsonPrimitive().isNumber()
                || radius.getAsDouble() != 32.0) {
            return false;
        }
        if (!(data.get("entities") instanceof JsonArray entities)) {
            return false;
        }
        Integer count = intMember(data, "count");
        if (count == null || count != entities.size()) {
            return false;
        }
        for (JsonElement element : entities) {
            if (!(element instanceof JsonObject entity)) {
                return false;
            }
            if (intMember(entity, "id") == null || text(entity, "uuid") == null || text(entity, "type") == null) {
                return false;
            }
            if (!(entity.get("pos") instanceof JsonObject pos)) {
                return false;
            }
            if (!numeric(pos, "x") || !numeric(pos, "y") || !numeric(pos, "z")) {
                return false;
            }
            if (doubleMember(entity, "distance") == null) {
                return false;
            }
        }
        return true;
    }

    /** Whether the body is the shared envelope with {@code schema:1}, {@code ok:true} and data. */
    private static boolean envelopeOk(@Nullable Reply reply) {
        if (reply == null || reply.status() != 200) {
            return false;
        }
        JsonObject envelope = parse(reply.body());
        if (envelope == null) {
            return false;
        }
        JsonElement schema = envelope.get("schema");
        JsonElement ok = envelope.get("ok");
        JsonElement tick = envelope.get("tick");
        return schema != null
                && schema.isJsonPrimitive()
                && schema.getAsInt() == 1
                && ok != null
                && ok.isJsonPrimitive()
                && ok.getAsBoolean()
                && tick != null
                && tick.isJsonPrimitive()
                && envelope.has("data");
    }

    /**
     * Whether the reply carries the given HTTP status and the shared failure envelope
     * {@code {schema:1, ok:false, tick, error:{code, message}}} with exactly {@code code}.
     */
    private static boolean envelopeError(@Nullable Reply reply, int status, String code) {
        if (reply == null || reply.status() != status) {
            return false;
        }
        JsonObject envelope = parse(reply.body());
        if (envelope == null) {
            return false;
        }
        JsonElement schema = envelope.get("schema");
        JsonElement ok = envelope.get("ok");
        if (schema == null || !schema.isJsonPrimitive() || schema.getAsInt() != 1) {
            return false;
        }
        if (ok == null || !ok.isJsonPrimitive() || ok.getAsBoolean()) {
            return false;
        }
        JsonElement error = envelope.get("error");
        if (!(error instanceof JsonObject errorObject)) {
            return false;
        }
        return code.equals(text(errorObject, "code"));
    }

    private static @Nullable JsonObject parse(@Nullable String body) {
        if (body == null) {
            return null;
        }
        try {
            JsonElement parsed = JsonParser.parseString(body);
            return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static @Nullable JsonObject data(@Nullable Reply reply) {
        JsonObject envelope = reply == null ? null : parse(reply.body());
        JsonElement data = envelope == null ? null : envelope.get("data");
        return data instanceof JsonObject object ? object : null;
    }

    /** A string member of an object, or {@code null} when it is absent, JSON null or not a string. */
    private static @Nullable String text(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) {
            return null;
        }
        return value.getAsString();
    }

    /** An integer member of an object, or {@code null} when it is absent or not a number. */
    private static @Nullable Integer intMember(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            return null;
        }
        return value.getAsInt();
    }

    /** A numeric member of an object, or {@code null} when it is absent or not a number. */
    private static @Nullable Double doubleMember(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            return null;
        }
        return value.getAsDouble();
    }

    /** Whether an object carries a numeric member of that name. */
    private static boolean numeric(@Nullable JsonObject object, String member) {
        return doubleMember(object, member) != null;
    }

    /** The HTTP status and a short rendering of the body, so a failed check says what came back. */
    private static String describe(@Nullable Reply reply) {
        if (reply == null) {
            return "no response";
        }
        String body = reply.body();
        String shown = body == null ? "no body" : (body.length() <= 400 ? body : body.substring(0, 400) + "…");
        return "status=" + reply.status() + " body=" + shown;
    }

    /** One HTTP answer: the status the probe must judge on and the body it must parse. */
    record Reply(int status, String body) {}

    /** The bound port, every response and the player's own network id, handed between the threads. */
    static final class WorldProbe {

        private volatile int port = -1;
        private volatile boolean finished;
        private volatile @Nullable String failure;
        private volatile @Nullable Integer playerId;
        private volatile @Nullable Reply player;
        private volatile @Nullable Reply blockUnderPlayer;
        private volatile @Nullable Reply highAir;
        private volatile @Nullable Reply aboveWorld;
        private volatile @Nullable Reply entities;
        private volatile @Nullable Reply entityById;
        private volatile @Nullable Reply entityUnknown;
        private volatile @Nullable Reply blockNoPosition;
        private volatile @Nullable Reply blockBadZ;
        private volatile @Nullable Reply radiusZero;
        private volatile @Nullable Reply radiusHuge;
        private volatile @Nullable Reply radiusText;
        private volatile @Nullable Reply radiusNegative;
        private volatile @Nullable Reply entityNoId;

        private static final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

        /** Binds the loopback transport and reads the port it landed on. */
        void startServer() {
            port = -1;
            failure = null;
            try {
                AgentServers.start(0);
                port = AgentServerState.boundPort();
            } catch (RuntimeException e) {
                failure = "could not start the agent server: " + e;
            }
        }

        /** Runs the whole request set on a daemon thread, so the client thread stays free to answer it. */
        void fireRequests() {
            finished = false;
            Thread worker = new Thread(this::requestAll, "cloudlib-agent-world");
            worker.setDaemon(true);
            worker.start();
        }

        /** Whether the background thread has run to its end, succeed or fail. */
        boolean finished() {
            return finished;
        }

        private void requestAll() {
            try {
                // The player reply is both an assertion target and the fixture for the two requests
                // that need a position or an id: the block under the player and the player's own
                // entity, queried by the id the player endpoint reported.
                player = get("/world/player");
                JsonObject playerData = data(player);
                playerId = intMember(playerData, "id");
                JsonElement pos = playerData == null ? null : playerData.get("pos");
                if (pos instanceof JsonObject position) {
                    Integer x = floorOf(position, "x");
                    Integer y = floorOf(position, "y");
                    Integer z = floorOf(position, "z");
                    if (x != null && y != null && z != null) {
                        blockUnderPlayer = get("/world/block?x=" + x + "&y=" + (y - 1) + "&z=" + z);
                    }
                }
                if (playerId != null) {
                    entityById = get("/world/entity?id=" + playerId);
                }

                highAir = get("/world/block?x=0&y=" + highAirY + "&z=0");
                aboveWorld = get("/world/block?x=0&y=" + aboveWorldY + "&z=0");
                entities = get("/world/entities");
                entityUnknown = get("/world/entity?id=" + unknownEntityId);

                blockNoPosition = get("/world/block");
                blockBadZ = get("/world/block?x=1&y=2&z=abc");
                radiusZero = get("/world/entities?radius=0");
                radiusHuge = get("/world/entities?radius=9999");
                radiusText = get("/world/entities?radius=abc");
                radiusNegative = get("/world/entities?radius=-5");
                entityNoId = get("/world/entity");
            } catch (Throwable t) {
                failure = "request failed: " + t;
            } finally {
                finished = true;
            }
        }

        /** The floor of a numeric member, which is how a world position becomes a block coordinate. */
        private static @Nullable Integer floorOf(@Nullable JsonObject object, String member) {
            Double value = doubleMember(object, member);
            return value == null ? null : (int) Math.floor(value);
        }

        private Reply get(String path) throws Exception {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .timeout(Duration.ofSeconds(10)).GET().build();
            return send(request);
        }

        private static Reply send(HttpRequest request) throws Exception {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return new Reply(response.statusCode(), response.body());
        }
    }
}
