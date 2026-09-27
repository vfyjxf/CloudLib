package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeChannelBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeDeliveries;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeGates;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKind;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKinds;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeOffer;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSubject;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.SubscriptionTestSupport;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.payload.ExposeValuesPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The three standard kinds against a real level: what each one resolves a locator to, and what a
 * locator that names nothing is answered with.
 */
@ExtendWith(EphemeralTestServerProvider.class)
class ExposeKindsTest {

    @BeforeEach
    void forgetDeclarations() {
        ExposeProviders.reset();
    }

    @Test
    void theBlockKindResolvesTheBlockEntityThatHandsItsHostOver(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        BlockPos pos = SubjectTestSupport.ownSpot(scene.level);
        SubjectTestSupport.BlockMachine machine = SubjectTestSupport.placeBlockMachine(server, scene.level, pos);
        ExposeChannel<Integer> count = SubjectTestSupport.intChannel(machine, "count");
        ServerPlayer alice = scene.viewer();

        request(server, scene, alice, ExposeKinds.block(), pos, count.id());

        assertEquals(List.of(ExposeOffer.granted(count.id(), 0)), scene.outbox.lastOffer(alice).offers());
        assertEquals(0, SubjectTestSupport.value(SubjectTestSupport.readValues(scene, alice, count, 0)));
    }

    @Test
    void theEntityKindResolvesTheEntityThatHandsItsHostOver(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> health = scene.channel("health");
        RuntimeTestSupport.Value<Integer> value = new RuntimeTestSupport.Value<>(3);
        SubjectTestSupport.HostEntity entity = new SubjectTestSupport.HostEntity(scene.level, health, value);
        int id = SubjectTestSupport.spawn(server, scene.level, entity);
        ServerPlayer alice = scene.viewer();

        request(server, scene, alice, ExposeKinds.entity(), id, health.id());

        assertEquals(List.of(ExposeOffer.granted(health.id(), 0)), scene.outbox.lastOffer(alice).offers());
        assertEquals(3, SubjectTestSupport.value(SubjectTestSupport.readValues(scene, alice, health, 0)));
    }

    @Test
    void theMenuKindResolvesTheViewersOwnMenu(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> slots = scene.channel("slots");
        RuntimeTestSupport.Value<Integer> value = new RuntimeTestSupport.Value<>(9);
        ServerPlayer alice = scene.viewer();
        alice.containerMenu = new SubjectTestSupport.HostMenu(
            4,
            SubjectTestSupport.host(
                scene.level,
                ExposeSubject.of(ExposeKinds.menu(), 4),
                Vec3.ZERO,
                new ExposeChannelBinding<>(slots, value, ExposeGates.always(), ExposeDeliveries.onRequest())
            )
        );

        scene.runtime.onRequest(alice, SubjectTestSupport.request(alice, ExposeKinds.menu(), 4, List.of(slots.id())));

        assertEquals(List.of(ExposeOffer.granted(slots.id(), 0)), scene.outbox.lastOffer(alice).offers());
        assertEquals(9, SubjectTestSupport.value(SubjectTestSupport.readValues(scene, alice, slots, 0)));
    }

    @Test
    void aLocatorThatNamesNothingIsAnsweredUnknown(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> count = scene.channel("count");
        ServerPlayer alice = scene.viewer();
        BlockPos bare = SubjectTestSupport.ownSpot(scene.level);
        SubjectTestSupport.placeBlock(server, scene.level, bare, Blocks.STONE.defaultBlockState());

        request(server, scene, alice, ExposeKinds.block(), bare, count.id());
        assertEquals(List.of(ExposeOffer.unknown(count.id())), scene.outbox.lastOffer(alice).offers());
        assertEquals(0, scene.outbox.lastOffer(alice).generation());

        request(server, scene, alice, ExposeKinds.entity(), 1_000_000, count.id());
        assertEquals(List.of(ExposeOffer.unknown(count.id())), scene.outbox.lastOffer(alice).offers());

        scene.runtime.onRequest(
            alice,
            SubjectTestSupport.request(alice, ExposeKinds.menu(), 1_000_000, List.of(count.id()))
        );
        assertEquals(List.of(ExposeOffer.unknown(count.id())), scene.outbox.lastOffer(alice).offers());

        assertTrue(scene.outbox.payloads(alice, ExposeValuesPayload.class).isEmpty());
    }

    private static <S> void request(
        MinecraftServer server,
        RuntimeTestSupport scene,
        ServerPlayer viewer,
        ExposeKind<S> kind,
        S locator,
        Namespace channel
    ) {
        var payload = SubjectTestSupport.request(viewer, kind, locator, List.of(channel));
        SubscriptionTestSupport.onServerThread(server, () -> scene.runtime.onRequest(viewer, payload));
    }
}
