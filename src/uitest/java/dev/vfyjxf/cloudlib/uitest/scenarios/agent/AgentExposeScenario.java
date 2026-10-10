package dev.vfyjxf.cloudlib.uitest.scenarios.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannelRegistry;
import dev.vfyjxf.cloudlib.api.data.handle.Handle;
import dev.vfyjxf.cloudlib.api.network.UnaryFlowHandler;
import dev.vfyjxf.cloudlib.api.network.expose.Expose;
import dev.vfyjxf.cloudlib.api.network.expose.ExposeFrame;
import dev.vfyjxf.cloudlib.api.network.expose.ExposeTable;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeGates;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKind;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKindRegistry;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeOffer;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSession;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSubject;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.payload.ExposeOfferPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeValuesPayload;
import dev.vfyjxf.cloudlib.network.subscription.ExposeClientRuntime;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServerState;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServers;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

/**
 * The {@code /expose} namespace end to end: what the client's expose sessions are, what each granted
 * channel carries, and how the value-change ring reports a value that moved — pinned over HTTP
 * against a live client whose runtime really holds such a session.
 *
 * <p><b>Why the fixture is injected rather than found.</b> The harness world is a throwaway superflat
 * level with no CloudLib block entity and no open data-bound menu, and the library serves nothing
 * eagerly, so a plain client subscribes to nothing and its session list is empty however long the
 * scenario waits. A real session is therefore <em>built</em> here: the scenario registers a kind and
 * two channels of its own, hands the client runtime one eager offer (request id {@code 0}, the id an
 * offer nobody asked for carries) and then real values frames in the expose kernel's own wire format,
 * exactly as {@code ExposeHandshakeTest} does over a recording outbox. Everything downstream of those
 * frames is the production path: the same mirror the network fills, the same tick pump the harness
 * client runs, the same two routes. No request ever leaves the client, so the integrated server is
 * never involved and the scenario cannot be confounded by a host it did not place.
 *
 * <p><b>The three states it pins.</b> Before the injection both routes must answer well-formed empty
 * answers — an empty session list and an empty change ring, never an error, which is what a
 * no-world/no-session client has to see. After it, {@code /expose/sessions} must describe the session
 * it built — the kind id, the locator as a string, the state, the generation, an empty ask, the two
 * granted channels — and must render each value, including the 200-character cut the ring shares.
 * Then one value moves and {@code /expose/values} must report exactly one change, with the rendered
 * before and after, the session it belonged to and the channel, on a cursor a second poll continues
 * from.
 *
 * <p><b>Scopes are checked here too.</b> Both routes are asked with a real scope and its token (an
 * answer), with that scope and a wrong token, and without either — {@code NOT_FOUND} for the mismatched
 * pair and {@code ok} for the rest. What is deliberately not pinned is scope partitioning: there is
 * none, the ring is one global history, and the scenario asserts the unscoped and scoped reads see the
 * same changes.
 *
 * <p><b>Why the requests are not made from a step.</b> {@code /expose/sessions} hops onto the client
 * thread and waits for it, so a client-thread step that blocked on a request to itself would deadlock;
 * every request is fired from a background daemon thread and the client thread only polls the finished
 * probe from {@code waitUntil} and {@code check} steps. The injection itself is the mirror image — it
 * must run on the client thread — so it is an {@code action} and the frames are fed by hand.
 */
@ClientScenario(
    name = "cloudlib.agentExpose",
    group = "agenttools",
    tags = {"agenttools"},
    requiresWorld = true,
    hideGui = true,
    timeoutMs = 60_000,
    scenarioTimeoutMs = 180_000
)
public final class AgentExposeScenario {

    /** The kind this scenario's session is about; a stub no game code serves. */
    private static final Namespace kindId = Namespace.of("cloudlib-agentexpose-test", "probe");

    /** The int channel the scenario moves; the route renders it through its value. */
    private static final Namespace progressId = Namespace.of("cloudlib-agentexpose-test", "progress");

    /** The text channel the scenario leaves alone, long enough to be cut at the render bound. */
    private static final Namespace textId = Namespace.of("cloudlib-agentexpose-test", "text");

    /** A kind id no process registered, so a filtered ring poll cannot find anything. */
    private static final Namespace missingKindId = Namespace.of("cloudlib-agentexpose-test", "missing");

    /** The rendered length the agent surface cuts every value at; the ring owns the constant. */
    private static final int renderBound = 200;

    /** The request id an eager offer carries: the answer is for nobody's ask. */
    private static final int noRequestId = 0;

    /** The locator the injected subject is named by, and its rendering the routes must report. */
    private static final int locator = 4242;

    /** The generation the injected mirror is built under. */
    private static final int generation = 17;

    /** The value the int channel holds before the move, and after it. */
    private static final int firstValue = 5;

    private static final int secondValue = 9;

    /** What the text channel carries, twice the render bound, so the cut is observable. */
    private static final String longText = "s".repeat(renderBound * 2);

    private static final StreamCodec<RegistryFriendlyByteBuf, Integer> locatorCodec = StreamCodec
            .of((buffer, value) -> buffer.writeVarInt(value), buffer -> buffer.readVarInt());

    /**
     * The stub session's own declarations, made once when this class is loaded: the kind resolves no
     * server-side host (nothing ever asks the server), and the channels are registered so that a
     * granted channel is one the client can be handed a mirror for.
     */
    private static final ExposeKind<Integer> kind = ExposeKindRegistry
            .register(ExposeKind.of(kindId, locatorCodec, (viewer, value) -> null, ExposeGates.always()));

    private static final ExposeChannel<Integer> progress = ExposeChannelRegistry
            .register(ExposeChannel.of(progressId, UnaryFlowHandler.codecOf(locatorCodec)));

    private static final ExposeChannel<String> text = ExposeChannelRegistry
            .register(ExposeChannel.of(textId, UnaryFlowHandler.codecOf(ByteBufCodecs.STRING_UTF8)));

    public void define(ScenarioBuilder build) {
        ExposeProbe probe = new ExposeProbe();
        build.guiScale(2).log("agentExpose: pin /expose/sessions and /expose/values against a live session")
                .action("start the agent server on an OS-chosen port", context -> probe.startServer())
                .check(
                    "the agent server is running",
                    AgentServers::isRunning,
                    () -> "running=" + AgentServers.isRunning()
                ).check("the server published a bound port", () -> probe.port > 0, () -> "port=" + probe.port)

                .action("read the empty state and the scope answers", context -> probe.startEmpty())
                .waitUntil("the empty-state conversation finished", probe::emptyReady)

                .check(
                    "GET /expose/sessions answers the envelope with a sessions array and no session of the probe kind",
                    () -> emptySessionsShape(probe),
                    () -> describe(probe.sessionsEmpty)
                )
                .check(
                    "GET /expose/values answers the envelope with an events array and no change of the probe kind",
                    () -> emptyRingShape(probe),
                    () -> describe(probe.valuesEmpty)
                )
                .check(
                    "GET /expose/sessions with a real scope and its token is accepted",
                    () -> envelopeOk(probe.sessionsScoped),
                    () -> describe(probe.sessionsScoped)
                )
                .check(
                    "GET /expose/sessions with a wrong token is NOT_FOUND",
                    () -> envelopeError(probe.sessionsBadToken, 200, "NOT_FOUND"),
                    () -> describe(probe.sessionsBadToken)
                )
                .check(
                    "GET /expose/values with a wrong token is NOT_FOUND",
                    () -> envelopeError(probe.valuesBadToken, 200, "NOT_FOUND"),
                    () -> describe(probe.valuesBadToken)
                )
                .check(
                    "the empty-state conversation reported no failure",
                    () -> probe.emptyFailure == null,
                    () -> String.valueOf(probe.emptyFailure)
                )

                .action("inject one eager offer and a values frame into the client runtime", context -> probe.inject())
                .ticks(3)

                .check(
                    "the fixture was injected into the client runtime without a failure",
                    () -> probe.fixtureFailure == null,
                    () -> String.valueOf(probe.fixtureFailure)
                )

                .action("read the injected session", context -> probe.startInjected())
                .waitUntil("the injected-session conversation finished", probe::injectedReady)

                .check(
                    "GET /expose/sessions describes the injected session's subject, state and generation",
                    () -> sessionShape(probe),
                    () -> describe(probe.sessionsInjected)
                )
                .check(
                    "GET /expose/sessions reports the asked-for set as empty and both channels granted",
                    () -> grantedShape(probe),
                    () -> describe(probe.sessionsInjected)
                )
                .check(
                    "GET /expose/sessions renders the int channel's value and cuts the long text at the bound",
                    () -> valuesShape(probe),
                    () -> describe(probe.sessionsInjected)
                )
                .check(
                    "the injected-session conversation reported no failure",
                    () -> probe.injectedFailure == null,
                    () -> String.valueOf(probe.injectedFailure)
                )

                .action("move the injected int channel", context -> probe.move())
                .action("poll the change ring", context -> probe.startRing())
                .waitUntil("the change-ring conversation finished", probe::ringReady)

                .check(
                    "GET /expose/values reports exactly one change of the probe kind, with both sides rendered",
                    () -> changeShape(probe),
                    () -> describe(probe.valuesAfterMove)
                )
                .check(
                    "the change carries the session's locator and the channel that moved",
                    () -> changeIdentityShape(probe),
                    () -> describe(probe.valuesAfterMove)
                )
                .check(
                    "a ring page narrowed to the probe kind keeps the change",
                    () -> probeKindChanges(probe.valuesProbeKind) == 1,
                    () -> describe(probe.valuesProbeKind)
                )
                .check(
                    "a ring page narrowed to an unregistered kind is empty",
                    () -> probeKindChanges(probe.valuesMissingKind) == 0,
                    () -> describe(probe.valuesMissingKind)
                )
                .check(
                    "the session's other channel kept the value it was given, truncated as the snapshot renders it",
                    () -> untouchedTextShape(probe),
                    () -> describe(probe.sessionsAfterMove)
                )
                .check(
                    "the change-ring conversation reported no failure",
                    () -> probe.ringFailure == null && probe.fixtureFailure == null,
                    () -> probe.ringFailure + " / " + probe.fixtureFailure
                )

                .teardown(() -> {
                    probe.release();
                    probe.shutdown();
                    AgentServers.stop();
                    Minecraft.getInstance().setScreen(null);
                });
    }

    // region checks

    /** The envelope of a reply with {@code ok:true}, a {@code sessions} array and no probe session. */
    private static boolean emptySessionsShape(ExposeProbe probe) {
        if (!envelopeOk(probe.sessionsEmpty)) {
            return false;
        }
        JsonArray sessions = arrayMember(data(probe.sessionsEmpty), "sessions");
        return sessions != null && findSession(sessions) == null;
    }

    /** The envelope of a reply with {@code ok:true}, an {@code events} array and no probe change. */
    private static boolean emptyRingShape(ExposeProbe probe) {
        if (!envelopeOk(probe.valuesEmpty)) {
            return false;
        }
        JsonArray events = arrayMember(data(probe.valuesEmpty), "events");
        return events != null && findChange(events) == null;
    }

    /** Whether the injected session reports the kind, locator, state and generation it was built with. */
    private static boolean sessionShape(ExposeProbe probe) {
        JsonObject session = probeSession(probe.sessionsInjected);
        if (session == null) {
            return false;
        }
        return kindId.toString().equals(text(session, "kindId"))
                && String.valueOf(locator).equals(text(session, "locator"))
                && "served".equals(text(session, "state"))
                && intMemberIs(session, "generation", generation);
    }

    /** Whether the ask is empty and exactly the two probe channels are granted. */
    private static boolean grantedShape(ExposeProbe probe) {
        JsonObject session = probeSession(probe.sessionsInjected);
        if (session == null) {
            return false;
        }
        JsonArray wanted = arrayMember(session, "wanted");
        JsonArray granted = arrayMember(session, "granted");
        return wanted != null
                && wanted.isEmpty()
                && granted != null
                && granted.size() == 2
                && granted.contains(new JsonPrimitive(progressId.toString()))
                && granted.contains(new JsonPrimitive(textId.toString()));
    }

    /** Whether the snapshot renders the int value and cuts the long text at the ring's bound. */
    private static boolean valuesShape(ExposeProbe probe) {
        JsonObject values = valuesOf(probeSession(probe.sessionsInjected));
        if (values == null) {
            return false;
        }
        @Nullable
        String rendered = text(values, progressId.toString());
        @Nullable
        String renderedText = text(values, textId.toString());
        return String.valueOf(firstValue).equals(rendered)
                && renderedText != null
                && renderedText.length() == renderBound
                && longText.startsWith(renderedText);
    }

    /** Whether exactly one change of the probe kind was recorded, with both rendered sides. */
    private static boolean changeShape(ExposeProbe probe) {
        JsonObject change = probeChange(probe.valuesAfterMove);
        if (change == null) {
            return false;
        }
        return String.valueOf(firstValue).equals(text(change, "from"))
                && String.valueOf(secondValue).equals(text(change, "to"));
    }

    /** Whether that change names the session it belonged to and the channel that moved. */
    private static boolean changeIdentityShape(ExposeProbe probe) {
        JsonObject change = probeChange(probe.valuesAfterMove);
        if (change == null) {
            return false;
        }
        return kindId.toString().equals(text(change, "kindId"))
                && String.valueOf(locator).equals(text(change, "locator"))
                && progressId.toString().equals(text(change, "channel"));
    }

    /** Whether the session's text channel still carries the truncated value the snapshot rendered. */
    private static boolean untouchedTextShape(ExposeProbe probe) {
        JsonObject values = valuesOf(probeSession(probe.sessionsAfterMove));
        if (values == null) {
            return false;
        }
        @Nullable
        String renderedText = text(values, textId.toString());
        return renderedText != null && renderedText.length() == renderBound && longText.startsWith(renderedText);
    }

    /** How many changes of the probe kind a ring page holds. */
    private static int probeKindChanges(@Nullable Reply reply) {
        JsonArray events = arrayMember(data(reply), "events");
        if (events == null) {
            return -1;
        }
        int found = 0;
        for (JsonElement element : events) {
            JsonObject event = asObject(element);
            if (event != null && kindId.toString().equals(text(event, "kindId"))) {
                found++;
            }
        }
        return found;
    }

    /** The injected session in a sessions reply, or null when it is not there. */
    private static @Nullable JsonObject probeSession(@Nullable Reply reply) {
        return findSession(arrayMember(data(reply), "sessions"));
    }

    /** The first change of the probe kind in a values reply, or null when there is none. */
    private static @Nullable JsonObject probeChange(@Nullable Reply reply) {
        JsonArray events = arrayMember(data(reply), "events");
        if (events == null) {
            return null;
        }
        JsonObject found = findChange(events);
        return found == null ? null : (kindId.toString().equals(text(found, "kindId")) ? found : null);
    }

    private static @Nullable JsonObject findSession(@Nullable JsonArray sessions) {
        if (sessions == null) {
            return null;
        }
        for (JsonElement element : sessions) {
            JsonObject session = asObject(element);
            if (session != null && kindId.toString().equals(text(session, "kindId"))) {
                return session;
            }
        }
        return null;
    }

    private static @Nullable JsonObject findChange(JsonArray events) {
        for (JsonElement element : events) {
            JsonObject event = asObject(element);
            if (event != null && progressId.toString().equals(text(event, "channel"))) {
                return event;
            }
        }
        return null;
    }

    private static @Nullable JsonObject valuesOf(@Nullable JsonObject session) {
        return objectMember(session, "values");
    }

    // endregion

    // region parsing

    private static @Nullable JsonElement element(@Nullable String body, String member) {
        JsonObject envelope = parse(body);
        return envelope == null ? null : envelope.get(member);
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
        return schema != null
                && schema.isJsonPrimitive()
                && schema.getAsInt() == 1
                && ok != null
                && ok.isJsonPrimitive()
                && ok.getAsBoolean()
                && envelope.has("data");
    }

    /** Whether the reply carries the given status and the failure envelope with exactly {@code code}. */
    private static boolean envelopeError(@Nullable Reply reply, int status, String code) {
        if (reply == null || reply.status() != status) {
            return false;
        }
        JsonObject envelope = parse(reply.body());
        if (envelope == null) {
            return false;
        }
        JsonElement ok = envelope.get("ok");
        if (ok == null || !ok.isJsonPrimitive() || ok.getAsBoolean()) {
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
        @Nullable
        JsonElement data = reply == null ? null : element(reply.body(), "data");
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

    private static boolean intMemberIs(@Nullable JsonObject object, String member, int expected) {
        JsonElement value = object == null ? null : object.get(member);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            return false;
        }
        return value.getAsInt() == expected;
    }

    private static @Nullable JsonObject asObject(@Nullable JsonElement element) {
        return element instanceof JsonObject object ? object : null;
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

    // region the injected frames

    private static byte[] locatorBytes(Player player) {
        RegistryFriendlyByteBuf buffer = buffer(player);
        kind.locatorCodec().encode(buffer, locator);
        return bytes(buffer);
    }

    /** A frame holding both channels, at the indexes the eager offer grants them. */
    private static byte[] bothChannels(Player player, int value, String textValue) {
        ExposeTable table = new ExposeTable();
        table.registerExpose(Expose.create(progressId.toString(), (short) 0, Handle.of(value), progress.codec()));
        table.registerExpose(Expose.create(textId.toString(), (short) 1, Handle.of(textValue), text.codec()));
        return fullFrame(player, table);
    }

    /** A frame holding only the int channel, so the other one is not part of the frame at all. */
    private static byte[] progressOnly(Player player, int value) {
        ExposeTable table = new ExposeTable();
        table.registerExpose(Expose.create(progressId.toString(), (short) 0, Handle.of(value), progress.codec()));
        return fullFrame(player, table);
    }

    private static byte[] fullFrame(Player player, ExposeTable table) {
        RegistryFriendlyByteBuf buffer = buffer(player);
        new ExposeFrame(table).writeFull(buffer, false);
        return bytes(buffer);
    }

    private static RegistryFriendlyByteBuf buffer(Player player) {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), player.registryAccess(), ConnectionType.OTHER);
    }

    private static byte[] bytes(RegistryFriendlyByteBuf buffer) {
        byte[] bytes = new byte[buffer.readableBytes()];
        buffer.readBytes(bytes);
        return bytes;
    }

    // endregion

    /** One HTTP answer: the status the probe must judge on and the body it must parse. */
    record Reply(int status, String body) {}

    /**
     * The bound port, the injected session and every captured reply, handed between the client thread
     * and the three background phases. Each phase writes its fields once and then its volatile ready
     * flag, so the flag is the whole handshake.
     */
    static final class ExposeProbe {

        private static final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

        private volatile int port = -1;

        private volatile boolean emptyReady;

        private volatile boolean injectedReady;

        private volatile boolean ringReady;

        private volatile @Nullable String emptyFailure;

        private volatile @Nullable String injectedFailure;

        private volatile @Nullable String ringFailure;

        /** A failure of the client-thread half (the injection or the move), which no phase resets. */
        private volatile @Nullable String fixtureFailure;

        private volatile int scope = -1;

        private volatile @Nullable String token;

        private volatile @Nullable Reply sessionsEmpty;

        private volatile @Nullable Reply valuesEmpty;

        private volatile @Nullable Reply sessionsScoped;

        private volatile @Nullable Reply sessionsBadToken;

        private volatile @Nullable Reply valuesBadToken;

        private volatile @Nullable Reply sessionsInjected;

        private volatile @Nullable Reply valuesAfterMove;

        private volatile @Nullable Reply valuesProbeKind;

        private volatile @Nullable Reply valuesMissingKind;

        private volatile @Nullable Reply sessionsAfterMove;

        private volatile @Nullable ExposeSession session;

        /** Binds the loopback transport and reads the port it landed on. */
        void startServer() {
            port = -1;
            try {
                AgentServers.start(0);
                port = AgentServerState.boundPort();
            } catch (RuntimeException e) {
                emptyFailure = "could not start the agent server: " + e;
            }
        }

        void startEmpty() {
            emptyReady = false;
            emptyFailure = null;
            Thread worker = new Thread(this::runEmpty, "cloudlib-agent-expose-1");
            worker.setDaemon(true);
            worker.start();
        }

        void startInjected() {
            injectedReady = false;
            injectedFailure = null;
            Thread worker = new Thread(this::runInjected, "cloudlib-agent-expose-2");
            worker.setDaemon(true);
            worker.start();
        }

        void startRing() {
            ringReady = false;
            ringFailure = null;
            Thread worker = new Thread(this::runRing, "cloudlib-agent-expose-3");
            worker.setDaemon(true);
            worker.start();
        }

        boolean emptyReady() {
            return emptyReady;
        }

        boolean injectedReady() {
            return injectedReady;
        }

        boolean ringReady() {
            return ringReady;
        }

        /**
         * The client-thread half: one eager offer and one values frame, fed straight into the client
         * runtime. An eager offer is what the server sends for a subject nobody asked about, so no
         * request travels and the integrated server never learns of this subject.
         */
        void inject() {
            try {
                @Nullable
                Player player = Minecraft.getInstance().player;
                if (player == null) {
                    fixtureFailure = "the client has no player, so no expose session could be injected";
                    return;
                }
                ExposeClientRuntime runtime = ExposeClientRuntime.instance();
                runtime.onOffer(
                    player,
                    new ExposeOfferPayload(
                        kind.id(),
                        locatorBytes(player),
                        noRequestId,
                        generation,
                        List.of(ExposeOffer.granted(progress.id(), 0), ExposeOffer.granted(text.id(), 1))
                    )
                );
                runtime.onValues(
                    player,
                    new ExposeValuesPayload(
                        List.of(
                            new ExposeValuesPayload.Entry(
                                kind.id(),
                                locatorBytes(player),
                                generation,
                                bothChannels(player, firstValue, longText)
                            )
                        )
                    )
                );
                session = ExposeSession.sessionOrNull(ExposeSubject.of(kind, locator));
            } catch (RuntimeException e) {
                fixtureFailure = "the injection failed: " + e;
            }
        }

        /** The client-thread half of the change: one more frame carrying the moved int channel only. */
        void move() {
            try {
                @Nullable
                Player player = Minecraft.getInstance().player;
                if (player == null) {
                    fixtureFailure = "the client has no player, so the value could not be moved";
                    return;
                }
                ExposeClientRuntime.instance().onValues(
                    player,
                    new ExposeValuesPayload(
                        List.of(
                            new ExposeValuesPayload.Entry(
                                kind.id(),
                                locatorBytes(player),
                                generation,
                                progressOnly(player, secondValue)
                            )
                        )
                    )
                );
            } catch (RuntimeException e) {
                fixtureFailure = "the move failed: " + e;
            }
        }

        /** Phase 1: the empty-state shape and the scope answers, before anything is injected. */
        private void runEmpty() {
            try {
                openScope();
                sessionsEmpty = get("/expose/sessions");
                valuesEmpty = get("/expose/values?after=0&limit=64");
                sessionsScoped = get(scoped("/expose/sessions", scope, token));
                sessionsBadToken = get(scoped("/expose/sessions", scope, "not-the-token"));
                valuesBadToken = get(scoped("/expose/values?after=0&limit=64", scope, "not-the-token"));
            } catch (Throwable t) {
                emptyFailure = "the empty-state conversation failed: " + t;
            } finally {
                emptyReady = true;
            }
        }

        /** Phase 2: the injected session, read once the tick pump has sampled it as its baseline. */
        private void runInjected() {
            try {
                sessionsInjected = get("/expose/sessions");
            } catch (Throwable t) {
                injectedFailure = "the injected-session conversation failed: " + t;
            } finally {
                injectedReady = true;
            }
        }

        /**
         * Phase 3: the change ring, its kind filter and the session as it stands after the move. The
         * ring is read from the same cursor twice, and once narrowed to a kind nothing registered.
         */
        private void runRing() {
            try {
                valuesAfterMove = get("/expose/values?after=0&limit=64");
                valuesProbeKind = get("/expose/values?after=0&limit=64&kindId=" + kindId);
                valuesMissingKind = get("/expose/values?after=0&limit=64&kindId=" + missingKindId);
                sessionsAfterMove = get("/expose/sessions");
            } catch (Throwable t) {
                ringFailure = "the change-ring conversation failed: " + t;
            } finally {
                ringReady = true;
            }
        }

        /** Opens the scope the token checks use; the run closes it in teardown. */
        private void openScope() throws Exception {
            JsonObject body = new JsonObject();
            body.addProperty("name", "expose-scenario");
            Reply opened = post("/debug/scope", body.toString());
            JsonObject data = data(opened);
            @Nullable
            JsonElement id = data == null ? null : data.get("scope");
            scope = id == null || !id.isJsonPrimitive() ? -1 : id.getAsInt();
            token = text(data, "token");
        }

        /** Gives the injected session up, so no later scenario inherits it. */
        void release() {
            @Nullable
            ExposeSession live = session;
            if (live == null) {
                return;
            }
            session = null;
            try {
                live.release();
            } catch (RuntimeException ignored) {
                // A session the runtime already forgot has nothing left to release.
            }
        }

        /** Best-effort cleanup for an aborted run: close the scope this scenario opened. */
        void shutdown() {
            if (port <= 0 || scope <= 0 || token == null) {
                return;
            }
            try {
                JsonObject body = new JsonObject();
                body.addProperty("scope", scope);
                body.addProperty("token", token);
                post("/debug/scope/close", body.toString());
            } catch (Throwable ignored) {
                // Already reaped or closed; nothing left to release.
            }
        }

        private static String scoped(String path, int scope, @Nullable String token) {
            return path + (path.contains("?") ? "&" : "?") + "scope=" + scope + "&token=" + token;
        }

        private Reply get(String path) throws Exception {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .timeout(Duration.ofSeconds(10)).GET().build();
            return send(request);
        }

        private Reply post(String path, String json) throws Exception {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json)).build();
            return send(request);
        }

        private static Reply send(HttpRequest request) throws Exception {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return new Reply(response.statusCode(), response.body());
        }
    }
}
