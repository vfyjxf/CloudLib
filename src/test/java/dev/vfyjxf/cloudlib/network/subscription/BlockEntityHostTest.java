package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.data.handle.Handle;
import dev.vfyjxf.cloudlib.api.network.FlowHandler;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeHost;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKinds;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeOffer;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeView;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.SubscriptionTestSupport;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.blockentity.BlockEntitySync;
import dev.vfyjxf.cloudlib.blockentity.BlockEntitySyncBatcher;
import dev.vfyjxf.cloudlib.blockentity.SyncedBlockEntity;
import dev.vfyjxf.cloudlib.util.Checks;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The block-entity host end to end: what a viewer that asked is served, what a viewer that never
 * asked is not, that the per-dimension batcher no longer puts anything on the wire, and that the
 * chunk-load bootstrap still hands the full state without a request.
 */
@ExtendWith(EphemeralTestServerProvider.class)
class BlockEntityHostTest {

    @Test
    void theHostServesTheViewerThatAskedAndFollowsTheValue(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        BlockPos pos = SubjectTestSupport.ownSpot(scene.level);
        SubjectTestSupport.BlockMachine machine = SubjectTestSupport.placeBlockMachine(server, scene.level, pos);
        ExposeChannel<Integer> count = SubjectTestSupport.intChannel(machine, "count");
        ServerPlayer alice = scene.viewer();

        request(server, scene, alice, pos, count.id());

        assertEquals(List.of(ExposeOffer.granted(count.id(), 0)), scene.outbox.lastOffer(alice).offers());
        assertEquals(0, SubjectTestSupport.value(SubjectTestSupport.readValues(scene, alice, count, 0)));

        scene.outbox.clear();
        machine.count().set(5);
        tick(server, scene);

        assertEquals(5, SubjectTestSupport.value(SubjectTestSupport.readValues(scene, alice, count, 0)));
    }

    @Test
    void aViewerThatNeverAskedIsSentNothingNotEvenAfterTheBatcherFlushes(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        BlockPos pos = SubjectTestSupport.ownSpot(scene.level);
        SubjectTestSupport.BlockMachine machine = SubjectTestSupport.placeBlockMachine(server, scene.level, pos);
        ExposeChannel<Integer> count = SubjectTestSupport.intChannel(machine, "count");
        ServerPlayer alice = scene.viewer();
        ServerPlayer bob = scene.viewer();
        scene.join(alice);
        scene.join(bob);
        try {
            request(server, scene, alice, pos, count.id());
            scene.outbox.clear();

            machine.count().set(3);
            assertDoesNotThrow(() -> BlockEntitySyncBatcher.get(scene.level).flush(scene.level));
            tick(server, scene);

            assertTrue(scene.outbox.payloads(bob).isEmpty());
            assertEquals(3, SubjectTestSupport.value(SubjectTestSupport.readValues(scene, alice, count, 0)));
        } finally {
            scene.leave(alice);
            scene.leave(bob);
        }
    }

    @Test
    void theHostDeclaresOneChannelPerExposeBehindTheStandardGate(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        BlockPos pos = SubjectTestSupport.ownSpot(scene.level);
        SubjectTestSupport.BlockMachine machine = SubjectTestSupport.placeBlockMachine(server, scene.level, pos);
        ExposeChannel<Integer> count = SubjectTestSupport.intChannel(machine, "count");
        ServerPlayer alice = scene.viewer();
        ExposeHost host = machine.host();
        ExposeBinding<?> binding = Checks.checkNotNull(host.catalog().get(count.id()), "the count channel");
        ExposeView there = SubscriptionTestSupport.view(alice, scene.level, Vec3.atCenterOf(pos));

        assertEquals(host, machine.sync().host());
        assertEquals(count, binding.channel());
        assertFalse(binding.delivery().due(there, false));
        assertTrue(binding.delivery().due(there, true));
        assertTrue(binding.gate().allows(there, alice));

        ServerPlayer far = scene.viewer();
        far.setPos(Vec3.atCenterOf(pos).add(200.0, 0.0, 0.0));
        assertFalse(binding.gate().allows(SubscriptionTestSupport.view(far, scene.level, Vec3.atCenterOf(pos)), far));
    }

    @Test
    void theBootstrapHandsTheFullStateWithoutARequest(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        BlockPos pos = SubjectTestSupport.ownSpot(scene.level);
        SubjectTestSupport.BlockMachine machine = SubjectTestSupport.placeBlockMachine(server, scene.level, pos);
        Handle<Integer> count = machine.count();
        count.set(7);
        CompoundTag tag = new CompoundTag();

        machine.sync().writeUpdateData(tag, scene.level.registryAccess());

        SubjectTestSupport.BlockMachine clientSide = new SubjectTestSupport.BlockMachine(
            pos,
            Blocks.CHEST.defaultBlockState()
        );
        assertTrue(clientSide.sync().readUpdateData(tag, scene.level.registryAccess()));
        assertEquals(7, SubjectTestSupport.value(clientSide.count()));
    }

    @Test
    void theBootstrapCarriesALayerEntryAsTheFormTheClientReads(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        BlockPos pos = SubjectTestSupport.ownSpot(scene.level);
        LayerMachine machine = new LayerMachine(pos, Blocks.CHEST.defaultBlockState());
        machine.text().set("abcd");
        CompoundTag tag = new CompoundTag();

        machine.sync().writeUpdateData(tag, scene.level.registryAccess());

        LayerMachine clientSide = new LayerMachine(pos, Blocks.CHEST.defaultBlockState());
        assertTrue(clientSide.sync().readUpdateData(tag, scene.level.registryAccess()));
        assertEquals(4, clientSide.length(), "the server held a string; the client read its length");
    }

    @Test
    void theSyncedBaseClassHandsItsOwnHostOver() {
        SubjectTestSupport.SyncedMachine machine = new SubjectTestSupport.SyncedMachine(
            BlockPos.ZERO,
            Blocks.CHEST.defaultBlockState()
        );
        ExposeChannel<Integer> count = SubjectTestSupport.intChannel(machine.sync(), "count");
        ExposeBinding<?> binding = Checks.checkNotNull(machine.host().catalog().get(count.id()), "the count channel");

        assertEquals(machine.sync().host(), machine.host());
        assertEquals(count, binding.channel());
    }

    private static void tick(MinecraftServer server, RuntimeTestSupport scene) {
        SubscriptionTestSupport.advanceClock(scene.level, scene.level.getGameTime() + 1);
        SubscriptionTestSupport.onServerThread(server, () -> scene.runtime.tick(scene.level));
    }

    /**
     * A chest machine whose one entry is a layer: the server holds a live string, the client reads its length.
     * The two ends hold different shapes, which is the asymmetry the layer kind carries, and the entry reaches a
     * client through the vanilla update tag alone.
     */
    static final class LayerMachine extends ChestBlockEntity implements SyncedBlockEntity {

        private final BlockEntitySync sync = new BlockEntitySync(this);
        private final Handle<String> text = Handle.of("");
        private int length = -1;

        LayerMachine(BlockPos pos, BlockState state) {
            super(pos, state);
            sync.layerExpose("length", text, new FlowHandler<String, Integer>() {
                @Override
                public void encode(RegistryFriendlyByteBuf buffer, String value) {
                    buffer.writeUtf(value);
                }

                @Override
                public Integer decode(RegistryFriendlyByteBuf buffer) {
                    return buffer.readUtf().length();
                }
            }).whenReceive(received -> length = received);
        }

        @Override
        public BlockEntitySync sync() {
            return sync;
        }

        Handle<String> text() {
            return text;
        }

        int length() {
            return length;
        }
    }

    private static void request(
        MinecraftServer server,
        RuntimeTestSupport scene,
        ServerPlayer viewer,
        BlockPos pos,
        Namespace channel
    ) {
        var payload = SubjectTestSupport.request(viewer, ExposeKinds.block(), pos, List.of(channel));
        SubscriptionTestSupport.onServerThread(server, () -> scene.runtime.onRequest(viewer, payload));
    }
}
