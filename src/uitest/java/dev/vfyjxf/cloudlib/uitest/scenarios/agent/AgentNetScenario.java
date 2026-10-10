package dev.vfyjxf.cloudlib.uitest.scenarios.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vfyjxf.cloudlib.ui.sync.ContainerContents;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServerState;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServers;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

/**
 * The {@code /net} payload-traffic probe end to end, against real CloudLib traffic in a live world:
 * a scope taps {@code cloudlib:*} with decoding on, a chest is placed beside the player, and the
 * client's own container read path — {@link ContainerContents#watch} — is pumped until the server
 * has answered, which puts a genuine {@code ContainerQueryPayload} out and a
 * {@code ContainerContentsPayload} back through the payload seam. The tap's events are then read
 * back over HTTP: the clientbound one is asserted to carry the payload's decoded body, and a second
 * scope is shown to be unable to see the first's events, remove its tap, or read it with a stale
 * token.
 *
 * <p><b>Why the pump is a client-thread step and the requests are not.</b> Every {@code /net} route
 * is a direct route the HTTP handler thread answers out of this namespace's own guarded structures —
 * {@code /debug}'s thread red line, applied to a namespace that reads even less of the client — so
 * the whole conversation runs on one background daemon thread. The one thing that must happen on the
 * client thread is the traffic itself: {@link ContainerContents#watch} sends a query and caches the
 * reply, so the {@code waitUntil} below both drives the round trip and asserts the answer arrived
 * client-side. Nothing in that step waits on the HTTP thread, and nothing in the HTTP thread waits
 * on the client, which is what makes the two halves run at once.
 *
 * <p><b>Why the container is real and not a stand-in.</b> The payload observed is the library's own
 * container channel — a clientbound snapshot of a chest's slots — requested by the library's own
 * read path and answered by the library's own server handler, so the scenario pins the probe against
 * a payload that a player's UI would really cause. The chest is placed on a stone pad and the player
 * teleported onto it because the query is refused beyond sixteen blocks; the container block need
 * not exist client-side, which is why only the server-side block entity is filled.
 *
 * <p><b>What the isolation half pins.</b> Scope B taps the same type as scope A, and each scope's
 * page is asserted to contain its own event and none of the other's — the design's "two scopes that
 * tap one type each get a record". Scope E taps nothing and stays empty however much traffic flows,
 * which is the observable half of the feed switching itself off. B's attempt to remove A's tap by id
 * answers {@code NOT_FOUND} and leaves A's tap listed, a listing with A's token under B's scope
 * answers {@code NOT_FOUND}, and closing A takes its taps and counters with it: A's own reads answer
 * {@code NOT_FOUND} and the unscoped listing is empty. The cursor is pinned too — a page taken with
 * {@code after} set to the container event's sequence carries only strictly newer events.
 */
@ClientScenario(
    name = "cloudlib.agentNet",
    group = "agenttools",
    tags = {"agenttools"},
    requiresWorld = true,
    hideGui = true,
    timeoutMs = 60_000,
    scenarioTimeoutMs = 180_000
)
public final class AgentNetScenario {

    /** How long the worker polls for the tapped payload before giving up. */
    private static final long eventDeadlineMs = 30_000L;

    /** How often the worker re-reads a page while it waits. */
    private static final long pollIntervalMs = 50L;

    /** The pad the player stands on, and the chest's position beside it. */
    private static final int padMin = -2;

    private static final int padMax = 2;

    private static final int padY = 4;

    private static final BlockPos chestPos = new BlockPos(padMax, padY + 1, padMax);

    /** Where the player is sent: beside the chest, well inside the query's sixteen-block reach. */
    private static final double playerX = 0.5;

    private static final double playerY = padY + 1;

    private static final double playerZ = 0.5;

    /** The two stacks the chest holds; the snapshot's body is asserted to carry them. */
    private static final int chestDiamonds = 5;

    private static final int chestApples = 3;

    /** The path suffix of the payload the scenario taps and asserts: the container contents reply. */
    private static final String contentsSuffix = ":container_contents";

    public void define(ScenarioBuilder build) {
        WireProbe probe = new WireProbe();
        build.guiScale(2).log("agentNet: tap cloudlib traffic, decode it, and isolate two scopes")
                .action("start the agent server on an OS-chosen port", context -> probe.startServer())
                .check(
                    "the agent server is running",
                    AgentServers::isRunning,
                    () -> "running=" + AgentServers.isRunning()
                ).check("the server published a bound port", () -> probe.port > 0, () -> "port=" + probe.port)

                .serverTicks(5).awaitClientChunk(0, 0)

                .fill(padMin, padY, padMin, padMax, padY, padMax, Blocks.STONE.defaultBlockState())
                .setBlock(chestPos.getX(), chestPos.getY(), chestPos.getZ(), Blocks.CHEST.defaultBlockState())
                .withBlockEntity(chestPos.getX(), chestPos.getY(), chestPos.getZ(), blockEntity -> {
                    if (blockEntity instanceof ChestBlockEntity chest) {
                        chest.setItem(0, new ItemStack(Items.DIAMOND, chestDiamonds));
                        chest.setItem(1, new ItemStack(Items.APPLE, chestApples));
                    }
                }).teleportPlayer(playerX, playerY, playerZ)

                .action("open the scopes and taps, then poll for the traffic", context -> probe.startNet())
                .waitUntil("the taps are registered before any traffic is pumped", probe::tapsReady)
                .waitUntil("the client's container read produced a snapshot", AgentNetScenario::pumpContainerRead)
                .waitUntil("the net conversation finished", () -> {
                    // keep the read pumping while the worker polls: the library re-queries on a
                    // throttle, so a frame that is not pumped is a query that is never sent
                    pumpContainerRead();
                    return probe.netReady();
                })

                .check(
                    "POST /net/tap answers the tap's id, patterns and decode flag",
                    () -> tapShape(probe.tapA),
                    () -> describe(probe.tapA)
                )
                .check(
                    "GET /net/taps lists exactly the scope's own tap",
                    () -> tapsShape(probe.tapsA, probe.tapAId, 1),
                    () -> describe(probe.tapsA)
                )
                .check(
                    "the tapped clientbound container payload reached the ring under scope A",
                    () -> containerEventShape(probe),
                    () -> describe(probe.aPackets)
                )
                .check(
                    "the decoded event carries the payload's own fields in its body",
                    () -> bodyShape(probe.containerEvent),
                    () -> describe(probe.aPackets)
                )
                .check(
                    "a page taken after the event's sequence carries only newer events",
                    () -> cursorShape(probe),
                    () -> describe(probe.afterPage)
                )
                .check(
                    "scope B, which tapped the same type, sees its own event and never A's",
                    () -> bPageShape(probe),
                    () -> describe(probe.bPackets)
                )
                .check(
                    "a scope that tapped nothing sees no event at all",
                    () -> emptyPage(probe.ePackets),
                    () -> describe(probe.ePackets)
                )
                .check(
                    "the unscoped poll sees no scoped event",
                    () -> emptyPage(probe.defaultPackets),
                    () -> describe(probe.defaultPackets)
                )
                .check(
                    "GET /net/stats counts the payloads the scope's tap matched",
                    () -> statsShape(probe),
                    () -> describe(probe.statsA)
                )
                .check(
                    "scope B cannot remove scope A's tap by id: NOT_FOUND",
                    () -> envelopeError(probe.removeByB, 200, "NOT_FOUND"),
                    () -> describe(probe.removeByB)
                )
                .check(
                    "the refused removal left scope A's tap in place",
                    () -> tapsShape(probe.tapsAfterRefusal, probe.tapAId, 1),
                    () -> describe(probe.tapsAfterRefusal)
                )
                .check(
                    "a listing under scope B with scope A's token is NOT_FOUND",
                    () -> envelopeError(probe.badToken, 200, "NOT_FOUND"),
                    () -> describe(probe.badToken)
                )
                .check(
                    "closing the scope takes its taps with it: NOT_FOUND",
                    () -> envelopeError(probe.tapsAAfterClose, 200, "NOT_FOUND"),
                    () -> describe(probe.tapsAAfterClose)
                )
                .check(
                    "the closed scope's stats read as NOT_FOUND too",
                    () -> envelopeError(probe.statsAAfterClose, 200, "NOT_FOUND"),
                    () -> describe(probe.statsAAfterClose)
                )
                .check(
                    "GET /net/taps lists no tap after the scope closed",
                    () -> tapsShape(probe.tapsDefault, -1, 0),
                    () -> describe(probe.tapsDefault)
                )
                .check(
                    "the recorded traffic is visible to no other scope",
                    () -> emptyPage(probe.ePacketsAfterClose),
                    () -> describe(probe.ePacketsAfterClose)
                )
                .check(
                    "the net conversation reported no failure",
                    () -> probe.netFailure == null,
                    () -> String.valueOf(probe.netFailure)
                ).teardown(() -> {
                    probe.shutdown();
                    AgentServers.stop();
                    Minecraft.getInstance().setScreen(null);
                });
    }

    /**
     * One frame of the client-thread half: ask the library's own read path for the chest's contents.
     * The first call sends a {@code ContainerQueryPayload}, the server answers with a
     * {@code ContainerContentsPayload}, and the next calls return the cached snapshot — so this is
     * what puts a real CloudLib payload through the seam on both the way out and the way back.
     *
     * <p>The throttle inside {@link ContainerContents#watch} re-queries every eight ticks, which is
     * what makes the round trip self-healing: the player's arrival at the teleport target, the chunk
     * reaching the client and the server's reach check all resolve within a few re-queries, and
     * nothing here has to guess when.
     */
    private static boolean pumpContainerRead() {
        List<ItemStack> snapshot = ContainerContents.watch(chestPos);
        return snapshot != null && !snapshot.isEmpty();
    }

    // region checks

    /** Whether a {@code /net/tap} reply carries a positive id, the patterns and the decode flag. */
    private static boolean tapShape(@Nullable Reply reply) {
        if (!envelopeOk(reply)) {
            return false;
        }
        JsonObject data = data(reply);
        Integer id = intMember(data, "id");
        JsonArray types = arrayMember(data, "types");
        return id != null
                && id > 0
                && types != null
                && types.size() == 1
                && "cloudlib:*".equals(types.get(0).getAsString())
                && boolMember(data, "decode") == Boolean.TRUE;
    }

    /** Whether a {@code /net/taps} reply lists exactly {@code expected} taps, with no owner shown. */
    private static boolean tapsShape(@Nullable Reply reply, int expectedId, int expectedCount) {
        if (!envelopeOk(reply)) {
            return false;
        }
        JsonArray taps = arrayMember(data(reply), "taps");
        if (taps == null || taps.size() != expectedCount) {
            return false;
        }
        if (expectedCount == 0) {
            return true;
        }
        JsonObject only = asObject(taps.get(0));
        return only != null && intMemberIs(only, "id", expectedId) && !only.has("scope");
    }

    /** Whether A's page holds the clientbound container contents event, stamped and owned by A. */
    private static boolean containerEventShape(WireProbe probe) {
        JsonObject event = probe.containerEvent;
        if (event == null) {
            return false;
        }
        return "clientbound".equals(text(event, "direction"))
                && text(event, "type") != null
                && text(event, "type").endsWith(contentsSuffix)
                && intMemberIs(event, "scope", probe.scopeA)
                && intMember(event, "tick") != null;
    }

    /**
     * Whether the container event's decoded body carries the payload's own components: the chest's
     * position and its slot list. The body must be rendered text, not a live object — that is what
     * keeps the tap from handing anything of the payload's out.
     */
    private static boolean bodyShape(@Nullable JsonObject event) {
        if (event == null) {
            return false;
        }
        JsonElement body = event.get("body");
        if (body == null || !body.isJsonPrimitive() || !body.getAsJsonPrimitive().isString()) {
            return false;
        }
        String rendered = body.getAsString();
        return !rendered.isEmpty() && rendered.contains("\"pos\"") && rendered.contains("\"stacks\"");
    }

    /** Whether a page taken after the container event's sequence holds only strictly newer events. */
    private static boolean cursorShape(WireProbe probe) {
        JsonArray events = arrayMember(data(probe.afterPage), "events");
        if (events == null || probe.containerSeq < 0) {
            return false;
        }
        for (JsonElement element : events) {
            JsonObject event = asObject(element);
            if (event == null || !intMemberIs(event, "scope", probe.scopeA)) {
                return false;
            }
            Integer seq = intMember(event, "seq");
            if (seq == null || seq <= probe.containerSeq) {
                return false;
            }
        }
        return true;
    }

    /** Whether B's page holds B's own event for the tapped type and no event of A's. */
    private static boolean bPageShape(WireProbe probe) {
        JsonArray events = arrayMember(data(probe.bPackets), "events");
        if (events == null || events.isEmpty()) {
            return false;
        }
        boolean sawOwn = false;
        for (JsonElement element : events) {
            JsonObject event = asObject(element);
            if (event == null || intMember(event, "scope") == null) {
                return false;
            }
            if (intMemberIs(event, "scope", probe.scopeA)) {
                return false;
            }
            if (intMemberIs(event, "scope", probe.scopeB)) {
                sawOwn = true;
            }
        }
        return sawOwn;
    }

    /** Whether a page reply is a well-formed page with no events in it. */
    private static boolean emptyPage(@Nullable Reply reply) {
        JsonArray events = arrayMember(data(reply), "events");
        return events != null && events.isEmpty();
    }

    /** Whether A's stats count the container contents payload its tap matched at least once. */
    private static boolean statsShape(WireProbe probe) {
        JsonObject counts = objectMember(data(probe.statsA), "counts");
        if (counts == null) {
            return false;
        }
        for (String type : counts.keySet()) {
            if (type.endsWith(contentsSuffix)) {
                Integer seen = intMember(counts, type);
                return seen != null && seen > 0;
            }
        }
        return false;
    }

    // endregion

    // region parsing

    private static @Nullable JsonObject asObject(@Nullable JsonElement element) {
        return element instanceof JsonObject object ? object : null;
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
        return intMemberIs(envelope, "schema", 1) && boolMember(envelope, "ok") == Boolean.TRUE && envelope.has("data");
    }

    /** Whether the reply carries the given status and the failure envelope with exactly {@code code}. */
    private static boolean envelopeError(@Nullable Reply reply, int status, String code) {
        if (reply == null || reply.status() != status) {
            return false;
        }
        JsonObject envelope = parse(reply.body());
        if (envelope == null || !intMemberIs(envelope, "schema", 1) || boolMember(envelope, "ok") != Boolean.FALSE) {
            return false;
        }
        JsonObject error = objectMember(envelope, "error");
        return error != null && code.equals(text(error, "code"));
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

    private static @Nullable JsonObject objectMember(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        return value instanceof JsonObject nested ? nested : null;
    }

    private static @Nullable JsonArray arrayMember(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        return value instanceof JsonArray array ? array : null;
    }

    private static @Nullable String text(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) {
            return null;
        }
        return value.getAsString();
    }

    private static @Nullable Integer intMember(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            return null;
        }
        return value.getAsInt();
    }

    /**
     * Whether an integer member equals {@code expected} by value. Comparing
     * {@code intMember(...) == Integer.valueOf(expected)} would box both sides and compare
     * references, which only holds inside the {@link Integer} cache — a sequence number or a scope
     * id outside it would then compare unequal to itself.
     */
    private static boolean intMemberIs(@Nullable JsonObject object, String member, int expected) {
        Integer actual = intMember(object, member);
        return actual != null && actual == expected;
    }

    private static @Nullable Boolean boolMember(@Nullable JsonObject object, String member) {
        JsonElement value = object == null ? null : object.get(member);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            return null;
        }
        return value.getAsBoolean();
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

    // endregion

    /** One HTTP answer: the status the probe must judge on and the body it must parse. */
    record Reply(int status, String body) {}

    /**
     * The bound port, the scopes and every captured reply, handed between the client thread and the
     * one worker. The worker writes each field once and then its volatile ready flag, so the flag is
     * the whole handshake.
     */
    static final class WireProbe {

        private static final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

        private volatile int port = -1;

        private volatile boolean netReady;

        /**
         * Set once every tap the conversation needs is registered, so the client thread can be made
         * to wait for it before pumping any traffic — a payload that arrives before its tap exists
         * is not an event, and the library's read path only re-queries on a throttle.
         */
        private volatile boolean tapsReady;

        private volatile @Nullable String netFailure;

        private volatile int scopeA = -1;
        private volatile int scopeB = -1;
        private volatile int scopeE = -1;
        private volatile @Nullable String tokenA;
        private volatile @Nullable String tokenB;
        private volatile @Nullable String tokenE;

        private volatile @Nullable Reply openA;
        private volatile @Nullable Reply tapA;
        private volatile int tapAId = -1;

        private volatile @Nullable Reply tapsA;
        private volatile @Nullable Reply tapsAfterRefusal;
        private volatile @Nullable Reply tapsAAfterClose;
        private volatile @Nullable Reply tapsDefault;
        private volatile @Nullable Reply statsA;
        private volatile @Nullable Reply statsAAfterClose;
        private volatile @Nullable Reply badToken;
        private volatile @Nullable Reply removeByB;
        private volatile @Nullable Reply closeA;
        private volatile @Nullable Reply aPackets;
        private volatile @Nullable Reply afterPage;
        private volatile @Nullable Reply bPackets;
        private volatile @Nullable Reply ePackets;
        private volatile @Nullable Reply ePacketsAfterClose;
        private volatile @Nullable Reply defaultPackets;

        private volatile @Nullable JsonObject containerEvent;
        private volatile long containerSeq = -1L;

        /** Binds the loopback transport and reads the port it landed on. */
        void startServer() {
            port = -1;
            try {
                AgentServers.start(0);
                port = AgentServerState.boundPort();
            } catch (RuntimeException e) {
                netFailure = "could not start the agent server: " + e;
            }
        }

        void startNet() {
            netReady = false;
            tapsReady = false;
            netFailure = null;
            Thread worker = new Thread(this::runNet, "cloudlib-agent-net-1");
            worker.setDaemon(true);
            worker.start();
        }

        boolean netReady() {
            return netReady;
        }

        boolean tapsReady() {
            return tapsReady;
        }

        /** Best-effort cleanup for an aborted run: close every scope this scenario opened. */
        void shutdown() {
            if (port <= 0) {
                return;
            }
            closeQuietly(scopeA, tokenA);
            closeQuietly(scopeB, tokenB);
            closeQuietly(scopeE, tokenE);
        }

        /**
         * The whole conversation, in the one order that makes each assertion meaningful: open the
         * scopes and register the taps first, so the container round trip the client thread is
         * pumping lands events for both A and B; then read the pages, refuse the cross-scope
         * removals, close A and take the post-close readings.
         */
        private void runNet() {
            try {
                openA = post("/debug/scope", namedScope("net-A"));
                scopeA = scopeOf(openA);
                tokenA = tokenOf(openA);
                if (scopeA < 0 || tokenA == null) {
                    netFailure = "scope A was not opened: " + describe(openA);
                    return;
                }
                tapA = post("/net/tap", tapBody(scopeA, tokenA, List.of("cloudlib:*"), true));
                tapAId = orMinusOne(intMember(data(tapA), "id"));
                if (tapAId < 0) {
                    netFailure = "scope A's tap was not opened: " + describe(tapA);
                    return;
                }

                Reply openB = post("/debug/scope", namedScope("net-B"));
                scopeB = scopeOf(openB);
                tokenB = tokenOf(openB);
                Reply openE = post("/debug/scope", namedScope("net-E"));
                scopeE = scopeOf(openE);
                tokenE = tokenOf(openE);
                if (scopeB < 0 || tokenB == null || scopeE < 0 || tokenE == null) {
                    netFailure = "scopes B and E were not opened: " + describe(openB) + " / " + describe(openE);
                    return;
                }
                post("/net/tap", tapBody(scopeB, tokenB, List.of("cloudlib:*"), false));
                tapsA = get(scoped("/net/taps", scopeA, tokenA));
                tapsReady = true;

                containerEvent = pollContainerEvent(scopeA, tokenA);
                if (containerEvent == null) {
                    netFailure = "no clientbound container payload reached the ring within " + eventDeadlineMs + " ms";
                    return;
                }
                containerSeq = orMinusOne(intMember(containerEvent, "seq"));

                aPackets = get(scoped("/net/packets?after=0&limit=64", scopeA, tokenA));
                afterPage = get(scoped("/net/packets?after=" + containerSeq + "&limit=64", scopeA, tokenA));
                bPackets = get(scoped("/net/packets?after=0&limit=64", scopeB, tokenB));
                ePackets = get(scoped("/net/packets?after=0&limit=64", scopeE, tokenE));
                defaultPackets = get("/net/packets?after=0&limit=64");
                statsA = get(scoped("/net/stats", scopeA, tokenA));

                removeByB = post("/net/tap/remove", removeBody(scopeB, tokenB, tapAId));
                tapsAfterRefusal = get(scoped("/net/taps", scopeA, tokenA));
                badToken = get(scoped("/net/taps", scopeB, tokenA));

                closeA = post("/debug/scope/close", scopedBody(scopeA, tokenA));
                tapsAAfterClose = get(scoped("/net/taps", scopeA, tokenA));
                statsAAfterClose = get(scoped("/net/stats", scopeA, tokenA));
                tapsDefault = get("/net/taps");
                ePacketsAfterClose = get(scoped("/net/packets?after=0&limit=64", scopeE, tokenE));
            } catch (Throwable t) {
                netFailure = "the net conversation failed: " + t;
            } finally {
                // both flags latch even on a failure, so a client-thread wait never spins out its
                // whole budget on a conversation that has already given up
                tapsReady = true;
                netReady = true;
            }
        }

        /**
         * Polls scope A's own page until the clientbound container payload the client thread is
         * pumping shows up, or the deadline passes. Every page read is kept, so a check that failed
         * can say what the tap actually saw.
         */
        private @Nullable JsonObject pollContainerEvent(int scope, @Nullable String token) throws Exception {
            long deadline = System.currentTimeMillis() + eventDeadlineMs;
            while (System.currentTimeMillis() < deadline) {
                aPackets = get(scoped("/net/packets?after=0&limit=64", scope, token));
                JsonArray events = arrayMember(data(aPackets), "events");
                if (events != null) {
                    for (JsonElement element : events) {
                        JsonObject event = asObject(element);
                        if (event != null
                                && "clientbound".equals(text(event, "direction"))
                                && text(event, "type") != null
                                && text(event, "type").endsWith(contentsSuffix)) {
                            return event;
                        }
                    }
                }
                Thread.sleep(pollIntervalMs);
            }
            return null;
        }

        private void closeQuietly(int scope, @Nullable String token) {
            if (scope <= 0 || token == null) {
                return;
            }
            try {
                post("/debug/scope/close", scopedBody(scope, token));
            } catch (Throwable ignored) {
                // Already reaped or closed; nothing left to release.
            }
        }

        // region request bodies and helpers

        private static JsonObject namedScope(String name) {
            JsonObject body = new JsonObject();
            body.addProperty("name", name);
            return body;
        }

        private static JsonObject tapBody(
            @Nullable Integer scope,
            @Nullable String token,
            List<String> types,
            boolean decode
        ) {
            JsonObject body = scopedBody(scope, token);
            JsonArray patterns = new JsonArray();
            for (String type : types) {
                patterns.add(type);
            }
            body.add("types", patterns);
            body.addProperty("decode", decode);
            return body;
        }

        private static JsonObject removeBody(int scope, String token, int id) {
            JsonObject body = scopedBody(scope, token);
            body.addProperty("id", id);
            return body;
        }

        private static JsonObject scopedBody(@Nullable Integer scope, @Nullable String token) {
            JsonObject body = new JsonObject();
            if (scope != null) {
                body.addProperty("scope", scope);
                body.addProperty("token", token);
            }
            return body;
        }

        private static String scoped(String path, int scope, @Nullable String token) {
            return path + (path.contains("?") ? "&" : "?") + "scope=" + scope + "&token=" + token;
        }

        private static int scopeOf(@Nullable Reply reply) {
            Integer scope = intMember(data(reply), "scope");
            return scope == null ? -1 : scope;
        }

        private static @Nullable String tokenOf(@Nullable Reply reply) {
            return text(data(reply), "token");
        }

        private static int orMinusOne(@Nullable Integer value) {
            return value == null ? -1 : value;
        }

        // endregion

        private Reply get(String path) throws Exception {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .timeout(Duration.ofSeconds(10)).GET().build();
            return send(request);
        }

        private Reply post(String path, JsonObject body) throws Exception {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
            return send(request);
        }

        private static Reply send(HttpRequest request) throws Exception {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return new Reply(response.statusCode(), response.body());
        }
    }
}
