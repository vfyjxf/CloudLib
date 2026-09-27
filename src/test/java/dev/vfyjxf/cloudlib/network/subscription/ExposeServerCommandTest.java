package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeDeliveries;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeGates;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKind;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeOffer;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.payload.ExposeOfferPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRequestPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRevokePayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The server's command surface: serving a viewer nobody asked for, taking channels back, and closing
 * a subject, each of which has to leave the viewer's record and the stream in the state it says.
 */
@ExtendWith(EphemeralTestServerProvider.class)
class ExposeServerCommandTest {

    @Test
    void grantServesTheGateableChannelsWithoutARequest(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> open = scene.channel("open");
        ExposeChannel<Integer> closed = scene.channel("closed");
        ExposeKind<Integer> kind = scene.kind(21);
        RuntimeTestSupport.Host host = scene.host(
            kind,
            21,
            RuntimeTestSupport.binding(
                open,
                new RuntimeTestSupport.Value<>(7),
                ExposeGates.always(),
                ExposeDeliveries.onRequest()
            ),
            RuntimeTestSupport.binding(
                closed,
                new RuntimeTestSupport.Value<>(8),
                ExposeGates.never(),
                ExposeDeliveries.onRequest()
            )
        );
        ServerPlayer alice = scene.viewer();
        SubscriptionClient client = scene.client(alice);

        scene.runtime.grant(host.subject(), alice);
        client.pump();

        ExposeOfferPayload offer = scene.outbox.lastOffer(alice);
        assertEquals(0, offer.requestId());
        assertEquals(List.of(ExposeOffer.granted(open.id(), 0), ExposeOffer.refused(closed.id())), offer.offers());
        assertEquals(7, client.value(kind.id(), open.id()));
        assertTrue(client.holds(kind.id(), open.id()));
        assertFalse(client.holds(kind.id(), closed.id()));
        assertTrue(scene.runtime.watched(host.subject(), alice));
    }

    @Test
    void revokeTakesTheGrantedChannelsBackAndStopsSending(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        RuntimeTestSupport.Value<Integer> value = new RuntimeTestSupport.Value<>(1);
        ExposeKind<Integer> kind = scene.kind(22);
        RuntimeTestSupport.Host host = scene.host(
            kind,
            22,
            RuntimeTestSupport.binding(progress, value, ExposeGates.always(), ExposeDeliveries.onRequest())
        );
        ServerPlayer alice = scene.viewer();
        SubscriptionClient client = scene.client(alice);
        scene.runtime.grant(host.subject(), alice);
        client.pump();
        scene.outbox.clear();

        scene.runtime.revoke(host.subject(), alice, Set.of(progress.id()));
        client.pump();

        List<ExposeRevokePayload> revokes = scene.outbox.revokes(alice);
        assertEquals(1, revokes.size());
        assertEquals(List.of(progress.id()), revokes.get(0).ids());
        assertEquals(ExposeRevokePayload.Reason.gateFailed, revokes.get(0).reason());
        assertFalse(scene.runtime.watched(host.subject(), alice));
        assertEquals(List.of(progress.id()), client.revoked(kind.id()));

        value.set(2);
        scene.outbox.clear();
        scene.runtime.tick(scene.level);
        assertTrue(scene.outbox.payloads(alice).isEmpty());
    }

    @Test
    void closeStopsServingTheSubjectAndTellsItsViewers(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        ExposeKind<Integer> kind = scene.kind(23);
        RuntimeTestSupport.Host host = scene.host(
            kind,
            23,
            RuntimeTestSupport.binding(
                progress,
                new RuntimeTestSupport.Value<>(1),
                ExposeGates.always(),
                ExposeDeliveries.onRequest()
            )
        );
        ServerPlayer alice = scene.viewer();
        SubscriptionClient client = scene.client(alice);
        client.request(kind, 23, List.of(progress.id()));
        scene.outbox.clear();

        scene.runtime.close(host.subject());
        client.pump();

        assertEquals(1, scene.outbox.revokes(alice).size());
        assertEquals(ExposeRevokePayload.Reason.unloaded, scene.outbox.revokes(alice).get(0).reason());
        assertFalse(scene.runtime.watched(host.subject(), alice));

        scene.outbox.clear();
        scene.runtime.tick(scene.level);
        assertTrue(scene.outbox.payloads(alice).isEmpty());
    }

    @Test
    void aLocatorNoHostAnswersIsAllUnknown(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        ExposeKind<Integer> kind = scene.kind(24);
        scene.host(
            kind,
            24,
            RuntimeTestSupport.binding(
                progress,
                new RuntimeTestSupport.Value<>(1),
                ExposeGates.always(),
                ExposeDeliveries.onRequest()
            )
        );
        ServerPlayer alice = scene.viewer();
        SubscriptionClient client = scene.client(alice);

        client.request(kind, 99, List.of(progress.id()));

        assertEquals(List.of(ExposeOffer.unknown(progress.id())), scene.outbox.lastOffer(alice).offers());
        assertEquals(0, scene.outbox.lastOffer(alice).generation());
        assertFalse(client.holds(kind.id(), progress.id()));
    }

    @Test
    void aRequestForAKindNobodyRegisteredIsAllUnknown(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        ServerPlayer alice = scene.viewer();
        Namespace unknownKind = Namespace.of("cloudlib-test", "unregistered-kind");

        scene.runtime.onRequest(alice, new ExposeRequestPayload(unknownKind, new byte[]{0}, 3, List.of(progress.id())));

        assertEquals(List.of(ExposeOffer.unknown(progress.id())), scene.outbox.lastOffer(alice).offers());
        assertEquals(0, scene.outbox.lastOffer(alice).generation());
    }
}
