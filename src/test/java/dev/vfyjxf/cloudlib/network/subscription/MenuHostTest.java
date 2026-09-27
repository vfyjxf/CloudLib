package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeHost;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKind;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKinds;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeOffer;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSession;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSubject;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeView;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.SubscriptionTestSupport;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.payload.ExposeOfferPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeReleasePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRevokePayload;
import dev.vfyjxf.cloudlib.network.payload.MenuDataReversedPacket;
import dev.vfyjxf.cloudlib.util.Checks;
import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.extensions.ICommonPacketListener;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The menu host end to end: a menu pushes nothing, asks nothing of any viewer, and serves only the
 * viewer that asked — with the full frame on grant, an index the client has to re-map after a revoke,
 * the untouched client-to-server direction, and a subscription the viewer gives up by closing.
 */
@ExtendWith(EphemeralTestServerProvider.class)
class MenuHostTest {

    @Test
    void theMenuServesItsViewerOnlyAfterTheRequestIsAnsweredWithAnOffer(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ServerPlayer alice = scene.viewer();
        SubjectTestSupport.SyncedMenu menu = SubjectTestSupport.openMenu(alice, scene.clientRuntime, 40);
        menu.count(3);
        menu.total(4);

        scene.tick();
        scene.pump(alice);

        assertTrue(scene.outbox.payloads(alice).isEmpty());
        assertTrue(scene.clientOutbox.sent().isEmpty());

        menu.requestFromServer();
        scene.pump(alice);

        // The request names its channels in whatever order the client's wanted set yields, and the
        // protocol promises nothing about that order: an index is the id the values frame will carry,
        // not a position in the request. What the offer must do is answer each channel once, at an
        // index of its own, and the client must read the value that index names back into that channel.
        List<ExposeOffer> offers = scene.outbox.lastOffer(alice).offers();
        assertEquals(
            Set.of(menu.countChannel().id(), menu.totalChannel().id()),
            grantedIds(offers),
            "the offer answers both channels, each granted once"
        );
        assertEquals(
            Set.of(0, 1),
            grantedIndexes(offers),
            "the two channels take distinct indexes from zero, in whatever order the request named them"
        );
        assertEquals(1, scene.outbox.payloads(alice, ExposeOfferPayload.class).size());
        assertEquals(List.of(3), menu.countReceived());
        assertEquals(List.of(4), menu.totalReceived());

        ExposeSession session = scene.session(subject(menu.containerId));
        assertEquals(Integer.valueOf(3), session.value(menu.countChannel()));
        assertEquals(Integer.valueOf(4), session.value(menu.totalChannel()));
    }

    @Test
    void theMenuDeclaresOneChannelPerExposeBehindAnOpenGate(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ServerPlayer alice = scene.viewer();
        SubjectTestSupport.SyncedMenu menu = SubjectTestSupport.openMenu(alice, scene.clientRuntime, 41);
        ExposeHost host = menu.host();
        ExposeBinding<?> binding = Checks
                .checkNotNull(host.catalog().get(menu.countChannel().id()), "the count channel");
        ExposeView view = SubscriptionTestSupport.view(alice, scene.level, alice.position());

        assertEquals(subject(41), host.subject());
        assertEquals(menu.countChannel(), binding.channel());
        assertTrue(binding.gate().allows(view, alice));
        assertFalse(binding.delivery().due(view, false));
        assertTrue(binding.delivery().due(view, true));
        assertTrue(host.alive());

        alice.containerMenu = alice.inventoryMenu;

        assertFalse(host.alive());
    }

    @Test
    void theClientRemapsTheChannelsTheServerRegrantedAtNewIndexes(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ServerPlayer alice = scene.viewer();
        SubjectTestSupport.SyncedMenu menu = SubjectTestSupport.openMenu(alice, scene.clientRuntime, 42);
        ExposeSubject<Integer> subject = subject(42);
        menu.count(1);
        menu.total(2);
        menu.requestFromServer();
        scene.pump(alice);
        assertEquals(List.of(1), menu.countReceived());
        assertEquals(List.of(2), menu.totalReceived());

        List<ExposeOffer> first = scene.outbox.lastOffer(alice).offers();
        int countAt = grantedIndex(first, menu.countChannel().id());
        int totalAt = grantedIndex(first, menu.totalChannel().id());
        assertNotEquals(countAt, totalAt, "the two channels were granted distinct indexes");

        scene.runtime.revoke(subject, alice, Set.of(menu.countChannel().id()));
        scene.pump(alice);
        scene.outbox.clear();
        scene.clientOutbox.clear();

        scene.clientRuntime.tick();
        scene.pump(alice);

        // Whatever order the request named them, a channel the client kept must hold the index it was
        // granted at, and the channel the server took away must come back at one of its own.
        List<ExposeOffer> offers = scene.outbox.lastOffer(alice).offers();
        assertEquals(
            totalAt,
            grantedIndex(offers, menu.totalChannel().id()),
            "a channel keeps the index it was granted at"
        );
        assertNotEquals(
            totalAt,
            grantedIndex(offers, menu.countChannel().id()),
            "the channel the server took away comes back at an index of its own"
        );

        menu.count(5);
        menu.total(6);
        scene.outbox.clear();
        scene.tick();
        scene.pump(alice);

        assertEquals(List.of(1, 5), menu.countReceived());
        assertEquals(List.of(2, 6), menu.totalReceived());
        ExposeSession session = scene.session(subject);
        assertEquals(Integer.valueOf(5), session.value(menu.countChannel()));
        assertEquals(Integer.valueOf(6), session.value(menu.totalChannel()));
    }

    @Test
    void theReversedDirectionStillReachesTheServerThroughItsPacket(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ServerPlayer alice = scene.viewer();
        SubjectTestSupport.SyncedMenu serverSide = SubjectTestSupport.openMenu(alice, scene.clientRuntime, 43);
        SubjectTestSupport.SyncedMenu clientSide = new SubjectTestSupport.SyncedMenu(
            43,
            new Inventory(alice),
            scene.clientRuntime
        );

        clientSide.select(7);
        MenuDataReversedPacket packet = new MenuDataReversedPacket(
            43,
            clientSide::writeReversed,
            scene.level.registryAccess()
        );
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(
            Unpooled.buffer(),
            scene.level.registryAccess(),
            ConnectionType.OTHER
        );
        MenuDataReversedPacket.info.streamCodec().encode(buffer, packet);
        MenuDataReversedPacket wire = MenuDataReversedPacket.info.streamCodec().decode(buffer);
        MenuDataReversedPacket.info.handler().handle(wire, new PayloadContext(alice));

        assertEquals(List.of(7), serverSide.selections());
        assertTrue(clientSide.selections().isEmpty());
    }

    @Test
    void closingTheMenuReleasesTheSubscriptionAndStopsTheValues(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ServerPlayer alice = scene.viewer();
        SubjectTestSupport.SyncedMenu menu = SubjectTestSupport.openMenu(alice, scene.clientRuntime, 44);
        ExposeSubject<Integer> subject = subject(44);
        menu.count(1);
        menu.requestFromServer();
        scene.pump(alice);
        assertTrue(scene.runtime.watched(subject, alice));
        scene.clientOutbox.clear();
        scene.outbox.clear();

        menu.removed(alice);
        scene.pump(alice);

        assertEquals(1, scene.clientOutbox.sent(ExposeReleasePayload.class).size());
        assertFalse(scene.runtime.watched(subject, alice));

        menu.count(9);
        scene.tick();
        scene.pump(alice);

        assertTrue(scene.outbox.payloads(alice).isEmpty());
    }

    @Test
    void aMenuTheServerTookOverTakesItsChannelsAway(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ServerPlayer alice = scene.viewer();
        SubjectTestSupport.SyncedMenu menu = SubjectTestSupport.openMenu(alice, scene.clientRuntime, 45);
        menu.count(1);
        menu.total(2);
        menu.requestFromServer();
        scene.pump(alice);
        scene.outbox.clear();

        alice.containerMenu = alice.inventoryMenu;
        scene.tick();

        assertEquals(
            Set.of(menu.countChannel().id(), menu.totalChannel().id()),
            Set.copyOf(scene.outbox.payloads(alice, ExposeRevokePayload.class).get(0).ids())
        );
        scene.outbox.clear();

        menu.count(9);
        scene.tick();
        scene.pump(alice);

        assertTrue(scene.outbox.payloads(alice).isEmpty());
    }

    private static ExposeSubject<Integer> subject(int containerId) {
        ExposeKind<Integer> menu = ExposeKinds.menu();
        return ExposeSubject.of(menu, containerId);
    }

    /** The ids an offer granted, read as a set: which channel was answered, not where it was named. */
    private static Set<Namespace> grantedIds(List<ExposeOffer> offers) {
        Set<Namespace> ids = new HashSet<>();
        for (ExposeOffer offer : offers) {
            if (offer.decision() == ExposeOffer.Decision.granted) ids.add(offer.id());
        }
        return ids;
    }

    /** The indexes an offer granted, one per granted channel. */
    private static Set<Integer> grantedIndexes(List<ExposeOffer> offers) {
        Set<Integer> indexes = new HashSet<>();
        for (ExposeOffer offer : offers) {
            if (offer.decision() == ExposeOffer.Decision.granted) indexes.add(offer.index());
        }
        return indexes;
    }

    /** The index an offer granted {@code id} at. */
    private static int grantedIndex(List<ExposeOffer> offers, Namespace id) {
        for (ExposeOffer offer : offers) {
            if (offer.decision() == ExposeOffer.Decision.granted && offer.id().equals(id)) return offer.index();
        }
        throw new AssertionError(id + " was not granted");
    }

    /**
     * The payload context a test has no connection for. A menu packet reads the player from it and
     * nothing else, so every other member is one the dispatch here never reaches.
     */
    private record PayloadContext(Player player) implements IPayloadContext {

        @Override
        public ICommonPacketListener listener() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Player player() {
            return player;
        }

        @Override
        public CompletableFuture<Void> enqueueWork(Runnable task) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> CompletableFuture<T> enqueueWork(Supplier<T> task) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PacketFlow flow() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void handle(CustomPacketPayload payload) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void finishCurrentTask(ConfigurationTask.Type type) {
            throw new UnsupportedOperationException();
        }
    }
}
