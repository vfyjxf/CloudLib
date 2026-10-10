package dev.vfyjxf.cloudlib.uitest.agent.expose;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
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
import dev.vfyjxf.cloudlib.api.network.expose.subscription.SubscriptionTestSupport;
import dev.vfyjxf.cloudlib.api.network.payload.ServerboundPayload;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.payload.ExposeOfferPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRequestPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRevokePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeValuesPayload;
import dev.vfyjxf.cloudlib.network.subscription.ExposeClientOutbox;
import dev.vfyjxf.cloudlib.network.subscription.ExposeClientRuntime;
import dev.vfyjxf.cloudlib.network.subscription.ExposeClientRuntime.ExposeSessionInfo;
import dev.vfyjxf.cloudlib.uitest.agent.AgentErrors;
import dev.vfyjxf.cloudlib.uitest.agent.AgentScopes;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServices;
import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The expose namespace's client half, exercised without a Minecraft client: what
 * {@link ExposeClientRuntime#sessionInfos()} reports about a real session, what the tick pump records
 * as a change, and what the two routes answer — including the scope token check.
 *
 * <p>The fixture is a real {@link ExposeClientRuntime} driven by hand-built payloads, the same way
 * {@code ExposeHandshakeTest} drives a real handshake: the runtime's outbox is a recorder, so a
 * request goes nowhere and an offer or a values frame is fed in directly. That keeps the assertions on
 * the runtime's own bookkeeping — the thing the debug surface exists to expose — rather than on a stub
 * the test itself wrote.
 *
 * <p>The one thing deliberately not covered here is the production singleton's tick pump: it reads the
 * process-wide runtime and the client clock, so a {@link ExposeSessionWatcher} is built over this
 * fixture's runtime instead and driven with explicit tick numbers. The scenario
 * {@code cloudlib.agentExpose} pins the same surface end to end over HTTP in a real client.
 */
@ExtendWith(EphemeralTestServerProvider.class)
class ExposeSessionWatcherTest {

    @Test
    void aRuntimeWithNoSessionsSnapshotsEmptyAndBothRoutesAnswerOk(MinecraftServer server) {
        Fixture fixture = new Fixture(server);

        assertTrue(fixture.runtime.sessionInfos().isEmpty());
        assertEquals(
            0,
            ExposeSessionWatcher.sessionsData(fixture.runtime.sessionInfos()).getAsJsonArray("sessions").size()
        );
        assertTrue(ExposeRoutes.sessions(null, null).ok());
        assertTrue(ExposeRoutes.values(null, null, null, 0L, 64).ok());
    }

    @Test
    void anEagerOfferShowsUpAsAServedSessionWithTheLiveHandle(MinecraftServer server) {
        Fixture fixture = new Fixture(server);

        fixture.offer(7, 0, 11, ExposeOffer.granted(fixture.channel.id(), 0));

        List<ExposeSessionInfo> infos = fixture.runtime.sessionInfos();
        assertEquals(1, infos.size());
        ExposeSessionInfo info = infos.get(0);
        assertEquals(fixture.kind.id(), info.kindId());
        assertEquals("7", info.locator());
        assertEquals("served", info.state());
        assertEquals(11, info.generation());
        assertEquals(List.of(), info.wanted(), "an eager offer is nobody's ask");
        assertEquals(List.of(fixture.channel.id()), info.granted());
        assertSame(
            fixture.runtime.sessionOrNull(fixture.subject(7)),
            info.session(),
            "the snapshot hands out the live session so a caller can read its values"
        );
    }

    @Test
    void anAskShowsUpAsWantedAndTheAnswerMovesItToServed(MinecraftServer server) {
        Fixture fixture = new Fixture(server);
        ExposeSession session = fixture.session(7);

        session.request(List.of(fixture.channel));

        ExposeRequestPayload request = fixture.outbox.onlyOfType(ExposeRequestPayload.class);
        assertEquals(List.of(fixture.channel.id()), request.wanted());
        ExposeSessionInfo asked = fixture.only();
        assertEquals("requested", asked.state());
        assertEquals(List.of(fixture.channel.id()), asked.wanted());
        assertEquals(List.of(), asked.granted(), "nothing is held before the server answers");

        fixture.offer(7, request.requestId(), 4, ExposeOffer.granted(fixture.channel.id(), 0));

        ExposeSessionInfo served = fixture.only();
        assertEquals("served", served.state());
        assertEquals(4, served.generation());
        assertEquals(List.of(fixture.channel.id()), served.granted());
        assertEquals(List.of(fixture.channel.id()), served.wanted(), "the ask stands after it is served");
    }

    @Test
    void aRefusedOfferAndARevokeBothReportEmptyGrantedSets(MinecraftServer server) {
        Fixture fixture = new Fixture(server);

        fixture.offer(7, 0, 3, ExposeOffer.refused(fixture.channel.id()));
        ExposeSessionInfo refused = fixture.info(7);
        assertEquals("refused", refused.state());
        assertEquals(List.of(), refused.granted());
        assertEquals(3, refused.generation());

        fixture.offer(8, 0, 3, ExposeOffer.granted(fixture.channel.id(), 0));
        fixture.runtime.onRevoke(
            fixture.viewer,
            new ExposeRevokePayload(
                fixture.kind.id(),
                fixture.locatorBytes(8),
                4,
                List.of(fixture.channel.id()),
                ExposeRevokePayload.Reason.gateFailed
            )
        );

        ExposeSessionInfo revoked = fixture.info(8);
        assertEquals("revoked", revoked.state());
        assertEquals(List.of(), revoked.granted());
        assertEquals(4, revoked.generation());
    }

    @Test
    void aReleasedSessionLeavesTheSnapshot(MinecraftServer server) {
        Fixture fixture = new Fixture(server);
        ExposeSession session = fixture.session(7);
        fixture.offer(7, 0, 3, ExposeOffer.granted(fixture.channel.id(), 0));
        assertEquals(1, fixture.runtime.sessionInfos().size());

        session.release();

        assertEquals(0, fixture.runtime.sessionInfos().size());
    }

    @Test
    void theSessionsViewReportsTheValueEachGrantedChannelCarriesAndNullWhileNoneHas(MinecraftServer server) {
        Fixture fixture = new Fixture(server);
        fixture.offer(7, 0, 3, ExposeOffer.granted(fixture.channel.id(), 0));

        JsonObject before = fixture.sessions().get(0).getAsJsonObject();
        assertEquals("7", before.get("locator").getAsString());
        assertEquals(List.of(fixture.channel.id().toString()), names(before.getAsJsonArray("granted")));
        assertEquals(List.of(), names(before.getAsJsonArray("wanted")));
        assertTrue(
            before.getAsJsonObject("values").get(fixture.channel.id().toString()).isJsonNull(),
            "a granted channel no frame has filled reads as an explicit null, not as an absent member"
        );

        fixture.send(fixture.channel, 7, 3, 5);

        JsonObject after = fixture.sessions().get(0).getAsJsonObject();
        assertEquals("5", after.getAsJsonObject("values").get(fixture.channel.id().toString()).getAsString());
    }

    @Test
    void aChannelThatOnlyTravelledAsABindingIsGrantedButNotReadable(MinecraftServer server) {
        Fixture fixture = new Fixture(server);
        ExposeChannel<Integer> unregistered = ExposeChannel.of(
            Namespace.of("cloudlib-test", "expose_binding_only" + Fixture.suffix()),
            UnaryFlowHandler.codecOf(Fixture.locatorCodec)
        );
        ExposeSession session = fixture.session(7);

        session.request(List.of(unregistered));
        fixture.offer(
            7,
            fixture.outbox.onlyOfType(ExposeRequestPayload.class).requestId(),
            3,
            ExposeOffer.granted(unregistered.id(), 0)
        );

        ExposeSessionInfo info = fixture.only();
        assertEquals(List.of(unregistered.id()), info.granted());
        assertTrue(
            fixture.sessions().get(0).getAsJsonObject().getAsJsonObject("values").get(unregistered.id().toString())
                    .isJsonNull(),
            "a binding-only channel has no registered declaration to read it with"
        );
    }

    @Test
    void thePumpRecordsAChangeOnceOnlyWhenTheValueReallyMoved(MinecraftServer server) {
        Fixture fixture = new Fixture(server);
        fixture.offer(7, 0, 3, ExposeOffer.granted(fixture.channel.id(), 0));
        fixture.send(fixture.channel, 7, 3, 5);
        ExposeSessionWatcher watcher = new ExposeSessionWatcher(fixture.runtime::sessionInfos);

        watcher.onTick(10L);

        assertEquals(1, watcher.trackedCount());
        assertEquals(
            0,
            events(watcher.valuesData(null, 0L, 64)).size(),
            "the first sample of a channel is its baseline, not a change"
        );

        watcher.onTick(11L);

        assertEquals(0, events(watcher.valuesData(null, 0L, 64)).size(), "an unmoved value records nothing");

        fixture.send(fixture.channel, 7, 3, 9);

        JsonArray events = events(watcher.valuesData(null, 0L, 64));
        assertEquals(1, events.size());
        JsonObject change = events.get(0).getAsJsonObject();
        assertEquals("5", change.get("from").getAsString());
        assertEquals("9", change.get("to").getAsString());
        assertEquals(
            11L,
            change.get("tick").getAsLong(),
            "a frame applied between two ticks carries the last tick the pump published"
        );
        assertEquals(fixture.kind.id().toString(), change.get("kindId").getAsString());
        assertEquals("7", change.get("locator").getAsString());
        assertEquals(fixture.channel.id().toString(), change.get("channel").getAsString());

        assertEquals(1, events(watcher.valuesData(fixture.kind.id().toString(), 0L, 64)).size());
        assertEquals(0, events(watcher.valuesData("missing:kind", 0L, 64)).size());

        watcher.onTick(12L);

        assertEquals(1, events(watcher.valuesData(null, 0L, 64)).size(), "the same value never records twice");
    }

    @Test
    void aValueThatMovesBackBeforeTheNextTickStillLeavesBothChanges(MinecraftServer server) {
        Fixture fixture = new Fixture(server);
        fixture.offer(7, 0, 3, ExposeOffer.granted(fixture.channel.id(), 0));
        fixture.send(fixture.channel, 7, 3, 5);
        ExposeSessionWatcher watcher = new ExposeSessionWatcher(fixture.runtime::sessionInfos);
        watcher.onTick(1L);

        fixture.send(fixture.channel, 7, 3, 9);
        fixture.send(fixture.channel, 7, 3, 5);

        JsonArray events = events(watcher.valuesData(null, 0L, 64));
        assertEquals(2, events.size(), "the onValues callback samples each applied frame, not only each tick");
        assertEquals("5", events.get(0).getAsJsonObject().get("from").getAsString());
        assertEquals("9", events.get(0).getAsJsonObject().get("to").getAsString());
        assertEquals("9", events.get(1).getAsJsonObject().get("from").getAsString());
        assertEquals("5", events.get(1).getAsJsonObject().get("to").getAsString());
    }

    @Test
    void aSessionThatWentAwayStopsBeingSampled(MinecraftServer server) {
        Fixture fixture = new Fixture(server);
        ExposeSession session = fixture.session(7);
        fixture.offer(7, 0, 3, ExposeOffer.granted(fixture.channel.id(), 0));
        fixture.send(fixture.channel, 7, 3, 5);
        ExposeSessionWatcher watcher = new ExposeSessionWatcher(fixture.runtime::sessionInfos);
        watcher.onTick(1L);
        assertEquals(1, watcher.trackedCount());

        session.release();
        watcher.onTick(2L);

        assertEquals(0, watcher.trackedCount(), "a released session is retired, and its subscription with it");

        fixture.send(fixture.channel, 7, 3, 9);

        assertEquals(0, events(watcher.valuesData(null, 0L, 64)).size());
    }

    @Test
    void aRevokedChannelLosesItsBaselineInsteadOfReportingTheGap(MinecraftServer server) {
        Fixture fixture = new Fixture(server);
        fixture.offer(7, 0, 3, ExposeOffer.granted(fixture.channel.id(), 0));
        fixture.send(fixture.channel, 7, 3, 5);
        ExposeSessionWatcher watcher = new ExposeSessionWatcher(fixture.runtime::sessionInfos);
        watcher.onTick(1L);

        fixture.runtime.onRevoke(
            fixture.viewer,
            new ExposeRevokePayload(
                fixture.kind.id(),
                fixture.locatorBytes(7),
                4,
                List.of(fixture.channel.id()),
                ExposeRevokePayload.Reason.unloaded
            )
        );
        watcher.onTick(2L);

        assertEquals(0, events(watcher.valuesData(null, 0L, 64)).size(), "losing a value is not a value change");

        fixture.offer(7, 0, 5, ExposeOffer.granted(fixture.channel.id(), 0));
        fixture.send(fixture.channel, 7, 5, 9);
        watcher.onTick(3L);

        assertEquals(
            0,
            events(watcher.valuesData(null, 0L, 64)).size(),
            "a channel granted again starts a fresh baseline instead of reporting the gap"
        );

        fixture.send(fixture.channel, 7, 5, 12);
        watcher.onTick(4L);

        assertEquals(1, events(watcher.valuesData(null, 0L, 64)).size());
    }

    @Test
    void theSessionsViewTruncatesALongValueToTheRingsBound(MinecraftServer server) {
        Fixture fixture = new Fixture(server);
        String longValue = "s".repeat(ExposeValueRing.maxRenderedChars * 2);
        fixture.offer(7, 0, 3, ExposeOffer.granted(fixture.text.id(), 0));
        fixture.send(fixture.text, 7, 3, longValue);

        JsonObject values = fixture.sessions().get(0).getAsJsonObject().getAsJsonObject("values");

        assertEquals(ExposeValueRing.maxRenderedChars, values.get(fixture.text.id().toString()).getAsString().length());
        assertEquals(
            longValue.substring(0, ExposeValueRing.maxRenderedChars),
            values.get(fixture.text.id().toString()).getAsString()
        );
    }

    @Test
    void aNamedScopeIsCheckedAndAWrongTokenReadsAsNotFound(MinecraftServer server) {
        Fixture fixture = new Fixture(server);
        AgentScopes scopes = AgentServices.scopes();
        AgentScopes.Scope scope = scopes.open("expose-test", null);
        try {
            assertTrue(ExposeRoutes.sessions(scope.id(), scope.token()).ok());
            assertTrue(ExposeRoutes.values(scope.id(), scope.token(), null, 0L, 64).ok());
            assertEquals(AgentErrors.notFound, ExposeRoutes.sessions(scope.id(), "not-the-token").errorCode());
            assertEquals(AgentErrors.notFound, ExposeRoutes.sessions(9_999, scope.token()).errorCode());
            assertEquals(
                AgentErrors.notFound,
                ExposeRoutes.values(scope.id(), "not-the-token", null, 0L, 64).errorCode()
            );
            assertTrue(fixture.runtime.sessionInfos().isEmpty());
        } finally {
            scopes.close(scope.id(), scope.token());
        }
    }

    private static JsonArray events(JsonObject page) {
        JsonArray events = page.getAsJsonArray("events");
        assertTrue(events != null, "the page always carries an events array: " + page);
        return events;
    }

    private static List<String> names(JsonArray ids) {
        List<String> names = new ArrayList<>(ids.size());
        for (int index = 0; index < ids.size(); index++) {
            names.add(ids.get(index).getAsString());
        }
        return names;
    }

    /**
     * One test's world: a real client runtime over a recording outbox, plus a kind, a plain channel
     * and a text channel declared under unique ids, and the payload builders the runtime is fed with.
     */
    private static final class Fixture {

        private static final AtomicInteger names = new AtomicInteger();

        private static final StreamCodec<RegistryFriendlyByteBuf, Integer> locatorCodec = StreamCodec
                .of((buffer, value) -> buffer.writeVarInt(value), buffer -> buffer.readVarInt());

        private final ServerLevel level;
        private final ServerPlayer viewer;
        private final ExposeClientRuntime runtime;
        private final RecordingOutbox outbox = new RecordingOutbox();
        private final ExposeKind<Integer> kind;
        private final ExposeChannel<Integer> channel;
        private final ExposeChannel<String> text;

        private Fixture(MinecraftServer server) {
            level = SubscriptionTestSupport.level(server, Level.OVERWORLD);
            viewer = SubscriptionTestSupport.player(level);
            runtime = new ExposeClientRuntime(outbox, level::registryAccess);
            int suffix = suffix();
            kind = ExposeKindRegistry.register(
                ExposeKind.of(
                    Namespace.of("cloudlib-test", "expose_kind" + suffix),
                    locatorCodec,
                    (player, locator) -> null,
                    ExposeGates.always()
                )
            );
            channel = ExposeChannelRegistry.register(
                ExposeChannel.of(
                    Namespace.of("cloudlib-test", "expose_progress" + suffix),
                    UnaryFlowHandler.codecOf(locatorCodec)
                )
            );
            text = ExposeChannelRegistry.register(
                ExposeChannel.of(
                    Namespace.of("cloudlib-test", "expose_text" + suffix),
                    UnaryFlowHandler.codecOf(ByteBufCodecs.STRING_UTF8)
                )
            );
        }

        static int suffix() {
            return names.incrementAndGet();
        }

        ExposeSubject<Integer> subject(int locator) {
            return ExposeSubject.of(kind, locator);
        }

        ExposeSession session(int locator) {
            return runtime.session(subject(locator));
        }

        /** The one session the runtime holds, asserted to be alone. */
        ExposeSessionInfo only() {
            List<ExposeSessionInfo> infos = runtime.sessionInfos();
            assertEquals(1, infos.size(), "the fixture expects exactly one session: " + infos);
            return infos.get(0);
        }

        /** The session of {@code locator}, asserted to be there. */
        ExposeSessionInfo info(int locator) {
            for (ExposeSessionInfo info : runtime.sessionInfos()) {
                if (String.valueOf(locator).equals(info.locator())) {
                    return info;
                }
            }
            throw new IllegalStateException("no session at locator " + locator + ": " + runtime.sessionInfos());
        }

        JsonArray sessions() {
            return ExposeSessionWatcher.sessionsData(runtime.sessionInfos()).getAsJsonArray("sessions");
        }

        void offer(int locator, int requestId, int generation, ExposeOffer... offers) {
            runtime.onOffer(
                viewer,
                new ExposeOfferPayload(kind.id(), locatorBytes(locator), requestId, generation, List.of(offers))
            );
        }

        void send(ExposeChannel<Integer> target, int locator, int generation, int value) {
            send(target, locator, generation, frame(target, value));
        }

        void send(ExposeChannel<String> target, int locator, int generation, String value) {
            send(target, locator, generation, frame(target, value));
        }

        private void send(ExposeChannel<?> target, int locator, int generation, byte[] frame) {
            runtime.onValues(
                viewer,
                new ExposeValuesPayload(
                    List.of(new ExposeValuesPayload.Entry(kind.id(), locatorBytes(locator), generation, frame))
                )
            );
        }

        byte[] locatorBytes(int locator) {
            RegistryFriendlyByteBuf buffer = buffer();
            kind.locatorCodec().encode(buffer, locator);
            return bytes(buffer);
        }

        private byte[] frame(ExposeChannel<Integer> target, int value) {
            ExposeTable table = new ExposeTable();
            table.registerExpose(Expose.create(target.id().toString(), (short) 0, Handle.of(value), target.codec()));
            return fullFrame(table);
        }

        private byte[] frame(ExposeChannel<String> target, String value) {
            ExposeTable table = new ExposeTable();
            table.registerExpose(Expose.create(target.id().toString(), (short) 0, Handle.of(value), target.codec()));
            return fullFrame(table);
        }

        private byte[] fullFrame(ExposeTable table) {
            RegistryFriendlyByteBuf buffer = buffer();
            new ExposeFrame(table).writeFull(buffer, false);
            return bytes(buffer);
        }

        private RegistryFriendlyByteBuf buffer() {
            return new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess(), ConnectionType.OTHER);
        }

        private static byte[] bytes(RegistryFriendlyByteBuf buffer) {
            byte[] bytes = new byte[buffer.readableBytes()];
            buffer.readBytes(bytes);
            return bytes;
        }
    }

    /** What the runtime sent, so a test can read the request it composed. */
    private static final class RecordingOutbox implements ExposeClientOutbox {

        private final List<ServerboundPayload> sent = new CopyOnWriteArrayList<>();

        @Override
        public void send(ServerboundPayload payload) {
            sent.add(payload);
        }

        <T extends ServerboundPayload> T onlyOfType(Class<T> type) {
            List<T> matches = sent.stream().filter(type::isInstance).map(type::cast).toList();
            assertEquals(1, matches.size(), "expected exactly one " + type.getSimpleName() + " in " + sent);
            return Objects.requireNonNull(matches.get(0));
        }
    }
}
