package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannelSpec;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeLayerChannel;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeScope;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeScopes;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeSource;
import dev.vfyjxf.cloudlib.api.data.handle.ReadOnlyHandle;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeChannelBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeDeliveries;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeGates;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKind;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeLayerBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeOffer;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSession;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeState;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSubject;
import dev.vfyjxf.cloudlib.network.payload.ExposeRequestPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The whole handshake over both runtimes: a request is answered with an offer, the granted channels
 * are mirrored at the indexes the offer gave them, and what the client cannot use — a stale
 * generation, a revoked channel, a subject the server does not serve — is asked for again without
 * turning into a request for every packet that arrives.
 */
@ExtendWith(EphemeralTestServerProvider.class)
class ExposeHandshakeTest {

    @Test
    void theHandshakeCarriesValuesIntoTheScopeAndReleaseStopsThem(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        RuntimeTestSupport.Value<Integer> value = new RuntimeTestSupport.Value<>(5);
        ExposeKind<Integer> kind = scene.kind(20);
        ExposeChannelBinding<Integer> binding = RuntimeTestSupport
                .binding(progress, value, ExposeGates.always(), ExposeDeliveries.onRequest());
        scene.host(kind, 20, binding);
        ServerPlayer alice = scene.viewer();
        ExposeSubject<Integer> subject = ExposeSubject.of(kind, 20);
        ExposeSession session = scene.session(subject);
        AtomicInteger offers = new AtomicInteger();
        AtomicInteger frames = new AtomicInteger();
        session.onOffer(received -> offers.incrementAndGet());
        session.onValues(frames::incrementAndGet);

        ExposeScope scope = ExposeScopes.open(
            subject,
            Map.<ExposeChannelSpec, ExposeSource<?>>of(progress, new ExposeSource.Served<>(binding)),
            scene.clientRuntime::subscribe
        );
        scene.pump(alice);

        ReadOnlyHandle<Integer> handle = scope.handle(progress);
        assertEquals(Integer.valueOf(5), handle.get());
        assertEquals(ExposeState.served, session.state());
        assertEquals(1, offers.get());
        assertTrue(frames.get() >= 1);
        AtomicInteger changes = new AtomicInteger();
        handle.onChange(received -> changes.incrementAndGet());
        long revision = scope.revision();

        value.set(6);
        scene.tick();
        scene.pump(alice);

        assertEquals(Integer.valueOf(6), handle.get());
        assertEquals(1, changes.get());
        assertTrue(scope.revision() > revision);
        assertTrue(frames.get() >= 2);

        scope.close();
        scene.pump(alice);
        assertFalse(scene.runtime.watched(subject, alice));

        scene.outbox.clear();
        value.set(7);
        scene.tick();
        assertTrue(scene.outbox.payloads(alice).isEmpty());
    }

    @Test
    void grantRefuseAndUnknownReachTheClientAsServedThenRefused(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> open = scene.channel("open");
        ExposeChannel<Integer> closed = scene.channel("closed");
        ExposeChannel<Integer> missing = scene.channel("missing");
        ExposeKind<Integer> kind = scene.kind(21);
        scene.host(
            kind,
            21,
            RuntimeTestSupport.binding(
                open,
                new RuntimeTestSupport.Value<>(1),
                ExposeGates.always(),
                ExposeDeliveries.onRequest()
            ),
            RuntimeTestSupport.binding(
                closed,
                new RuntimeTestSupport.Value<>(2),
                ExposeGates.never(),
                ExposeDeliveries.onRequest()
            )
        );
        ServerPlayer alice = scene.viewer();
        ExposeSubject<Integer> subject = ExposeSubject.of(kind, 21);
        ExposeSession session = scene.session(subject);

        session.request(List.of(open, closed, missing));
        scene.pump(alice);

        assertEquals(ExposeState.served, session.state());
        assertEquals(Integer.valueOf(1), session.value(open));
        assertNull(session.value(closed));
        assertNull(session.value(missing));
        assertEquals(
            List.of(
                ExposeOffer.granted(open.id(), 0),
                ExposeOffer.refused(closed.id()),
                ExposeOffer.unknown(missing.id())
            ),
            scene.outbox.lastOffer(alice).offers()
        );

        session.request(List.of(closed));
        scene.pump(alice);

        assertEquals(ExposeState.refused, session.state());
        assertEquals(List.of(ExposeOffer.refused(closed.id())), scene.outbox.lastOffer(alice).offers());

        session.request(List.of(missing));
        scene.outbox.clear();
        scene.clientOutbox.clear();
        scene.pump(alice);

        assertEquals(ExposeState.refused, session.state());
        assertTrue(scene.clientOutbox.sent(ExposeRequestPayload.class).isEmpty());

        scene.clientRuntime.tick();
        scene.pump(alice);

        List<ExposeRequestPayload> asked = scene.clientOutbox.sent(ExposeRequestPayload.class);
        assertEquals(1, asked.size());
        assertEquals(List.of(missing.id()), asked.get(0).wanted());

        session.release();
        scene.pump(alice);

        assertNull(scene.clientRuntime.sessionOrNull(subject));
        scene.outbox.clear();
        scene.clientRuntime.tick();
        scene.pump(alice);
        assertTrue(scene.outbox.payloads(alice).isEmpty());
    }

    @Test
    void aStaleGenerationIsDiscardedAndAskedForAgainOncePerRetry(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        RuntimeTestSupport.Value<Integer> value = new RuntimeTestSupport.Value<>(5);
        ExposeKind<Integer> kind = scene.kind(22);
        RuntimeTestSupport.Host host = scene.host(
            kind,
            22,
            RuntimeTestSupport.binding(progress, value, ExposeGates.always(), ExposeDeliveries.onRequest())
        );
        ServerPlayer alice = scene.viewer();
        ExposeSubject<Integer> subject = ExposeSubject.of(kind, 22);
        ExposeSession session = scene.session(subject);
        session.request(List.of(progress));
        scene.pump(alice);
        assertEquals(Integer.valueOf(5), session.value(progress));
        scene.outbox.clear();
        scene.clientOutbox.clear();

        value.set(9);
        scene.runtime.refresh(host.subject());
        scene.runtime.refresh(host.subject());
        scene.pump(alice);

        assertEquals(Integer.valueOf(5), session.value(progress));
        assertTrue(scene.clientOutbox.sent(ExposeRequestPayload.class).isEmpty());

        scene.clientRuntime.tick();
        scene.pump(alice);

        assertEquals(1, scene.clientOutbox.sent(ExposeRequestPayload.class).size());
        assertEquals(Integer.valueOf(9), session.value(progress));
        assertEquals(ExposeState.served, session.state());

        scene.clientRuntime.tick();
        scene.clientRuntime.tick();

        assertEquals(1, scene.clientOutbox.sent(ExposeRequestPayload.class).size());
    }

    @Test
    void aRevokeDropsAChannelAndTheWantedChannelComesBackAtItsOwnIndex(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> first = scene.channel("first");
        ExposeChannel<Integer> second = scene.channel("second");
        RuntimeTestSupport.Value<Integer> firstValue = new RuntimeTestSupport.Value<>(1);
        RuntimeTestSupport.Value<Integer> secondValue = new RuntimeTestSupport.Value<>(2);
        ExposeKind<Integer> kind = scene.kind(23);
        scene.host(
            kind,
            23,
            RuntimeTestSupport.binding(first, firstValue, ExposeGates.always(), ExposeDeliveries.onRequest()),
            RuntimeTestSupport.binding(second, secondValue, ExposeGates.always(), ExposeDeliveries.onRequest())
        );
        ServerPlayer alice = scene.viewer();
        ExposeSubject<Integer> subject = ExposeSubject.of(kind, 23);
        ExposeSession session = scene.session(subject);
        session.request(List.of(first, second));
        scene.pump(alice);
        assertEquals(Integer.valueOf(1), session.value(first));
        assertEquals(Integer.valueOf(2), session.value(second));
        scene.outbox.clear();
        scene.clientOutbox.clear();

        scene.runtime.revoke(subject, alice, Set.of(first.id()));
        scene.pump(alice);

        assertEquals(ExposeState.revoked, session.state());

        secondValue.set(3);
        scene.tick();
        scene.pump(alice);

        assertEquals(Integer.valueOf(3), session.value(second));

        scene.clientRuntime.tick();
        scene.pump(alice);

        assertEquals(1, scene.clientOutbox.sent(ExposeRequestPayload.class).size());
        assertEquals(ExposeState.served, session.state());
        List<ExposeOffer> offers = scene.outbox.lastOffer(alice).offers();
        assertTrue(offers.contains(ExposeOffer.granted(first.id(), 2)));
        assertTrue(offers.contains(ExposeOffer.granted(second.id(), 1)));

        firstValue.set(11);
        secondValue.set(12);
        scene.outbox.clear();
        scene.tick();
        scene.pump(alice);

        assertEquals(Integer.valueOf(11), session.value(first));
        assertEquals(Integer.valueOf(12), session.value(second));
    }

    @Test
    void aServedLayerChannelCarriesTheServersLiveValueInTheClientsForm(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeLayerChannel<String, Integer> banner = scene.layerChannel("banner", RuntimeTestSupport.textLengthCodec);
        RuntimeTestSupport.Value<String> live = new RuntimeTestSupport.Value<>("cloudsmith");
        ExposeKind<Integer> kind = scene.kind(25);
        ExposeLayerBinding<String, Integer> binding = RuntimeTestSupport
                .layerBinding(banner, live, ExposeGates.always(), ExposeDeliveries.onRequest());
        scene.host(kind, 25, binding);
        ServerPlayer alice = scene.viewer();
        ExposeSubject<Integer> subject = ExposeSubject.of(kind, 25);

        ExposeScope scope = ExposeScopes.open(
            subject,
            Map.<ExposeChannelSpec, ExposeSource<?>>of(banner, new ExposeSource.Served<>(binding)),
            scene.clientRuntime::subscribe
        );
        scene.pump(alice);

        ReadOnlyHandle<Integer> handle = scope.handle(banner);
        assertTrue(live.get() instanceof String, "the server holds the object itself");
        assertEquals(Integer.valueOf(10), handle.get(), "the client reads the form the codec derived");
        assertEquals(
            Integer.class,
            Objects.requireNonNull(handle.get()).getClass(),
            "the object the server holds is not what arrived"
        );

        live.set("clouds");
        scene.tick();
        scene.pump(alice);

        assertEquals(Integer.valueOf(6), handle.get(), "the live object reaches the client re-derived");

        scope.close();
    }

    @Test
    void anEagerOfferBuildsAMirrorNobodyAskedFor(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        ExposeKind<Integer> kind = scene.kind(24);
        RuntimeTestSupport.Host host = scene.host(
            kind,
            24,
            RuntimeTestSupport.binding(
                progress,
                new RuntimeTestSupport.Value<>(4),
                ExposeGates.always(),
                ExposeDeliveries.eager()
            )
        );
        ServerPlayer alice = scene.viewer();
        ExposeSubject<Integer> subject = ExposeSubject.of(kind, 24);
        scene.runtime.serve(host);
        scene.join(alice);
        try {
            scene.tick();
            scene.pump(alice);

            ExposeSession session = scene.clientRuntime.sessionOrNull(subject);
            assertNotNull(session);
            assertEquals(ExposeState.served, session.state());
            assertEquals(Integer.valueOf(4), session.value(progress));
            assertEquals(0, scene.outbox.lastOffer(alice).requestId());
            assertTrue(scene.clientOutbox.sent().isEmpty());
        } finally {
            scene.leave(alice);
        }
    }
}
