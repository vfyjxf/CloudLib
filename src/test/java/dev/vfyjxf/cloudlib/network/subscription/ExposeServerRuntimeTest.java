package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeDeliveries;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeGates;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKind;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeOffer;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.payload.ExposeOfferPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRevokePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeValuesPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The request path of the server runtime: what one request is answered with, how a viewer's table
 * stays its own while it shares the host's value with other viewers, and how a record goes away
 * again.
 */
@ExtendWith(EphemeralTestServerProvider.class)
class ExposeServerRuntimeTest {

    @Test
    void twoViewersOverOneSharedValueEachReceiveTheirOwnDelta(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        RuntimeTestSupport.Value<Integer> value = new RuntimeTestSupport.Value<>(1);
        ExposeKind<Integer> kind = scene.kind(7);
        scene.host(
            kind,
            7,
            RuntimeTestSupport.binding(progress, value, ExposeGates.always(), ExposeDeliveries.onRequest())
        );
        ServerPlayer alice = scene.viewer();
        ServerPlayer bob = scene.viewer();
        SubscriptionClient clientA = scene.client(alice);
        SubscriptionClient clientB = scene.client(bob);

        clientA.request(kind, 7, List.of(progress.id()));
        clientB.request(kind, 7, List.of(progress.id()));
        assertEquals(1, clientA.value(kind.id(), progress.id()));
        assertEquals(1, clientB.value(kind.id(), progress.id()));

        scene.outbox.clear();
        value.set(2);
        scene.runtime.tick(scene.level);
        clientA.pump();
        clientB.pump();

        assertEquals(2, clientA.value(kind.id(), progress.id()));
        assertEquals(2, clientB.value(kind.id(), progress.id()));
    }

    @Test
    void oneRequestAnswersGrantedRefusedAndUnknown(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> open = scene.channel("open");
        ExposeChannel<Integer> closed = scene.channel("closed");
        Namespace missing = Namespace.of("cloudlib-test", "missing");
        ExposeKind<Integer> kind = scene.kind(1);
        scene.host(
            kind,
            1,
            RuntimeTestSupport.binding(
                open,
                new RuntimeTestSupport.Value<>(5),
                ExposeGates.always(),
                ExposeDeliveries.onRequest()
            ),
            RuntimeTestSupport.binding(
                closed,
                new RuntimeTestSupport.Value<>(6),
                ExposeGates.never(),
                ExposeDeliveries.onRequest()
            )
        );
        ServerPlayer alice = scene.viewer();
        SubscriptionClient client = scene.client(alice);

        client.request(kind, 1, List.of(open.id(), closed.id(), missing));

        ExposeOfferPayload offer = scene.outbox.lastOffer(alice);
        assertEquals(
            List.of(ExposeOffer.granted(open.id(), 0), ExposeOffer.refused(closed.id()), ExposeOffer.unknown(missing)),
            offer.offers()
        );
        assertEquals(1, client.generation(kind.id()));
        assertEquals(5, client.value(kind.id(), open.id()));
        assertTrue(client.holds(kind.id(), open.id()));
        assertFalse(client.holds(kind.id(), closed.id()));
        assertFalse(client.holds(kind.id(), missing));
    }

    @Test
    void theGrantedIndexIsTheIdTheValuesFrameCarries(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> refused = scene.channel("refused");
        ExposeChannel<Integer> granted = scene.channel("granted");
        ExposeKind<Integer> kind = scene.kind(2);
        scene.host(
            kind,
            2,
            RuntimeTestSupport.binding(
                refused,
                new RuntimeTestSupport.Value<>(1),
                ExposeGates.never(),
                ExposeDeliveries.onRequest()
            ),
            RuntimeTestSupport.binding(
                granted,
                new RuntimeTestSupport.Value<>(9),
                ExposeGates.always(),
                ExposeDeliveries.onRequest()
            )
        );
        ServerPlayer alice = scene.viewer();
        SubscriptionClient client = scene.client(alice);

        client.request(kind, 2, List.of(refused.id(), granted.id()));

        assertEquals(0, scene.outbox.lastOffer(alice).offers().get(1).index());
        assertEquals(0, client.index(kind.id(), granted.id()));
        assertEquals(9, client.value(kind.id(), granted.id()));
    }

    @Test
    void aGateThatStopsHoldingRevokesAndStopsSending(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        RuntimeTestSupport.Value<Integer> value = new RuntimeTestSupport.Value<>(3);
        AtomicBoolean held = new AtomicBoolean(true);
        ExposeKind<Integer> kind = scene.kind(3);
        scene.host(
            kind,
            3,
            RuntimeTestSupport.binding(progress, value, (view, viewer) -> held.get(), ExposeDeliveries.onRequest())
        );
        ServerPlayer alice = scene.viewer();
        SubscriptionClient client = scene.client(alice);
        client.request(kind, 3, List.of(progress.id()));
        scene.outbox.clear();

        held.set(false);
        scene.runtime.tick(scene.level);
        client.pump();

        List<ExposeRevokePayload> revokes = scene.outbox.revokes(alice);
        assertEquals(1, revokes.size());
        assertEquals(List.of(progress.id()), revokes.get(0).ids());
        assertEquals(ExposeRevokePayload.Reason.gateFailed, revokes.get(0).reason());
        assertEquals(2, revokes.get(0).generation());
        assertEquals(List.of(progress.id()), client.revoked(kind.id()));
        assertFalse(client.holds(kind.id(), progress.id()));

        value.set(4);
        scene.outbox.clear();
        scene.runtime.tick(scene.level);
        assertTrue(scene.outbox.payloads(alice).isEmpty());
    }

    @Test
    void aHostThatIsNoLongerAliveDropsItsRecords(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        ExposeKind<Integer> kind = scene.kind(4);
        RuntimeTestSupport.Host host = scene.host(
            kind,
            4,
            RuntimeTestSupport.binding(
                progress,
                new RuntimeTestSupport.Value<>(1),
                ExposeGates.always(),
                ExposeDeliveries.onRequest()
            )
        );
        ServerPlayer alice = scene.viewer();
        SubscriptionClient client = scene.client(alice);
        client.request(kind, 4, List.of(progress.id()));
        scene.outbox.clear();

        host.kill();
        scene.runtime.tick(scene.level);
        client.pump();

        List<ExposeRevokePayload> revokes = scene.outbox.revokes(alice);
        assertEquals(1, revokes.size());
        assertEquals(ExposeRevokePayload.Reason.unloaded, revokes.get(0).reason());
        assertFalse(scene.runtime.watched(host.subject(), alice));

        scene.outbox.clear();
        scene.runtime.tick(scene.level);
        assertTrue(scene.outbox.payloads(alice).isEmpty());

        client.request(kind, 4, List.of(progress.id()));
        assertEquals(List.of(ExposeOffer.unknown(progress.id())), scene.outbox.lastOffer(alice).offers());
        assertEquals(0, scene.outbox.lastOffer(alice).generation());
    }

    @Test
    void refreshMovesTheGenerationSoAStaleFrameIsDiscardedAndTheViewerAsksAgain(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        ExposeKind<Integer> kind = scene.kind(5);
        RuntimeTestSupport.Host host = scene.host(
            kind,
            5,
            RuntimeTestSupport.binding(
                progress,
                new RuntimeTestSupport.Value<>(6),
                ExposeGates.always(),
                ExposeDeliveries.onRequest()
            )
        );
        ServerPlayer alice = scene.viewer();
        SubscriptionClient client = scene.client(alice);
        client.request(kind, 5, List.of(progress.id()));
        assertEquals(1, client.generation(kind.id()));
        scene.outbox.clear();

        scene.runtime.refresh(host.subject());
        client.pump();

        assertEquals(1, scene.outbox.payloads(alice, ExposeValuesPayload.class).size());
        assertEquals(2, scene.outbox.lastValues(alice).entries().get(0).generation());
        assertEquals(1, client.discarded());
        assertEquals(1, client.generation(kind.id()));
        assertEquals(6, client.value(kind.id(), progress.id()));

        client.request(kind, 5, List.of(progress.id()));

        assertEquals(2, client.generation(kind.id()));
        assertEquals(6, client.value(kind.id(), progress.id()));
    }

    @Test
    void onRequestSendsNothingUntilTheViewerAsks(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        ExposeKind<Integer> kind = scene.kind(6);
        RuntimeTestSupport.Host host = scene.host(
            kind,
            6,
            RuntimeTestSupport.binding(
                progress,
                new RuntimeTestSupport.Value<>(1),
                ExposeGates.always(),
                ExposeDeliveries.onRequest()
            )
        );
        ServerPlayer alice = scene.viewer();
        scene.runtime.serve(host);
        scene.join(alice);
        try {
            scene.runtime.tick(scene.level);
            assertTrue(scene.outbox.payloads(alice).isEmpty());
        } finally {
            scene.leave(alice);
        }
    }

    @Test
    void eagerSendsWithoutWaitingForARequest(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        ExposeKind<Integer> kind = scene.kind(8);
        RuntimeTestSupport.Host host = scene.host(
            kind,
            8,
            RuntimeTestSupport.binding(
                progress,
                new RuntimeTestSupport.Value<>(4),
                ExposeGates.always(),
                ExposeDeliveries.eager()
            )
        );
        ServerPlayer alice = scene.viewer();
        SubscriptionClient client = scene.client(alice);
        scene.runtime.serve(host);
        scene.join(alice);
        try {
            scene.runtime.tick(scene.level);
            client.pump();

            assertEquals(4, client.value(kind.id(), progress.id()));
            assertEquals(0, scene.outbox.lastOffer(alice).requestId());
            assertTrue(scene.runtime.watched(host.subject(), alice));
        } finally {
            scene.leave(alice);
        }
    }

    @Test
    void releaseDropsTheRecordAndStopsSending(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        RuntimeTestSupport.Value<Integer> value = new RuntimeTestSupport.Value<>(1);
        ExposeKind<Integer> kind = scene.kind(9);
        RuntimeTestSupport.Host host = scene.host(
            kind,
            9,
            RuntimeTestSupport.binding(progress, value, ExposeGates.always(), ExposeDeliveries.onRequest())
        );
        ServerPlayer alice = scene.viewer();
        SubscriptionClient client = scene.client(alice);
        client.request(kind, 9, List.of(progress.id()));

        client.release(kind, 9);

        assertFalse(scene.runtime.watched(host.subject(), alice));
        scene.outbox.clear();
        value.set(2);
        scene.runtime.tick(scene.level);
        assertTrue(scene.outbox.payloads(alice).isEmpty());
    }

    @Test
    void logoutDropsTheRecord(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        ExposeKind<Integer> kind = scene.kind(10);
        RuntimeTestSupport.Host host = scene.host(
            kind,
            10,
            RuntimeTestSupport.binding(
                progress,
                new RuntimeTestSupport.Value<>(1),
                ExposeGates.always(),
                ExposeDeliveries.onRequest()
            )
        );
        ServerPlayer alice = scene.viewer();
        scene.client(alice).request(kind, 10, List.of(progress.id()));

        scene.runtime.onLogout(alice);

        assertFalse(scene.runtime.watched(host.subject(), alice));
    }

    @Test
    void aDimensionChangeRevokesWhatTheViewerWasServed(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        ExposeKind<Integer> kind = scene.kind(11);
        RuntimeTestSupport.Host host = scene.host(
            kind,
            11,
            RuntimeTestSupport.binding(
                progress,
                new RuntimeTestSupport.Value<>(1),
                ExposeGates.always(),
                ExposeDeliveries.onRequest()
            )
        );
        ServerPlayer alice = scene.viewer();
        SubscriptionClient client = scene.client(alice);
        client.request(kind, 11, List.of(progress.id()));
        scene.outbox.clear();

        scene.runtime.onDimensionChange(alice);
        client.pump();

        assertEquals(1, scene.outbox.revokes(alice).size());
        assertEquals(ExposeRevokePayload.Reason.unloaded, scene.outbox.revokes(alice).get(0).reason());
        assertFalse(client.holds(kind.id(), progress.id()));
        assertFalse(scene.runtime.watched(host.subject(), alice));
    }
}
