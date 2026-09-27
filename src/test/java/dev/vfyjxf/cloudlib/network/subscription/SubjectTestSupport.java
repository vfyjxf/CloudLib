package dev.vfyjxf.cloudlib.network.subscription;

import com.mojang.serialization.Codec;
import dev.vfyjxf.cloudlib.api.data.CheckStrategy;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannelRegistry;
import dev.vfyjxf.cloudlib.api.data.handle.Handle;
import dev.vfyjxf.cloudlib.api.data.snapshot.Snapshot;
import dev.vfyjxf.cloudlib.api.network.UnaryFlowHandler;
import dev.vfyjxf.cloudlib.api.network.expose.Expose;
import dev.vfyjxf.cloudlib.api.network.expose.ExposeFrame;
import dev.vfyjxf.cloudlib.api.network.expose.ExposeTable;
import dev.vfyjxf.cloudlib.api.network.expose.UnaryReversed;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeCatalog;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeChannelBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeDeliveries;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeGates;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeHost;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeHostSupplier;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKind;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKinds;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSubject;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.SubscriptionTestSupport;
import dev.vfyjxf.cloudlib.api.ui.sync.menu.BasicMenu;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.blockentity.BasicSyncedBlockEntity;
import dev.vfyjxf.cloudlib.blockentity.BlockEntitySync;
import dev.vfyjxf.cloudlib.blockentity.Schema;
import dev.vfyjxf.cloudlib.blockentity.SyncedBlockEntity;
import dev.vfyjxf.cloudlib.network.payload.ExposeRequestPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeValuesPayload;
import dev.vfyjxf.cloudlib.util.Checks;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The subjects the standard kinds are resolved against: a block entity that composes a
 * {@code BlockEntitySync}, an entity, a menu that hands out a host of its own, a {@code BasicMenu}
 * that declares its channels the way the menus of this library do, and the request and frame plumbing
 * a viewer needs to ask for one.
 */
final class SubjectTestSupport {

    private static final AtomicInteger names = new AtomicInteger();
    private static final AtomicInteger spots = new AtomicInteger();

    private SubjectTestSupport() {}

    /**
     * @param level the level to stand the subject in
     * @return a point of its own, so tests sharing the server's level never stand a subject on each
     *         other's; the point is near the shared spawn, whose chunk the test server keeps loaded
     */
    static BlockPos ownSpot(ServerLevel level) {
        return level.getSharedSpawnPos().above().offset(2 + spots.getAndAdd(2), 0, 0);
    }

    /**
     * @param server the server whose thread reads and writes the world
     * @param level  the level to stand the block in
     * @param pos    where to stand it
     * @param block  the block state to stand there
     */
    static void placeBlock(MinecraftServer server, ServerLevel level, BlockPos pos, BlockState block) {
        SubscriptionTestSupport.onServerThread(server, () -> level.setBlockAndUpdate(pos, block));
    }

    /**
     * Places a block entity carrying one synced counter at {@code pos}.
     *
     * @param server the server whose thread reads and writes the world
     * @param level  the level to place it in
     * @param pos    where to place it
     * @return the placed block entity
     */
    static BlockMachine placeBlockMachine(MinecraftServer server, ServerLevel level, BlockPos pos) {
        BlockMachine[] placed = new BlockMachine[1];
        SubscriptionTestSupport.onServerThread(server, () -> {
            level.setBlockAndUpdate(pos, Blocks.CHEST.defaultBlockState());
            BlockMachine machine = new BlockMachine(pos, level.getBlockState(pos));
            level.setBlockEntity(machine);
            placed[0] = machine;
        });
        return Checks.checkNotNull(placed[0], "placed machine");
    }

    /**
     * @param server the server whose thread reads and writes the world
     * @param level  the level to stand the entity in
     * @param entity the entity to stand there
     * @return the entity's id, once the level knows it
     */
    static int spawn(MinecraftServer server, ServerLevel level, HostEntity entity) {
        boolean[] added = new boolean[1];
        SubscriptionTestSupport.onServerThread(server, () -> added[0] = level.addFreshEntity(entity));
        Checks.checkArgument(added[0], "the test server refused the entity");
        return entity.getId();
    }

    /**
     * @param viewer      the viewer whose open menu is the subject
     * @param client      the client runtime that menu subscribes through
     * @param containerId the container id the server resolves the menu by
     * @return a menu registered as that viewer's open one, with its channels declared
     */
    static SyncedMenu openMenu(ServerPlayer viewer, ExposeClientRuntime client, int containerId) {
        SyncedMenu menu = new SyncedMenu(containerId, new Inventory(viewer), client);
        viewer.containerMenu = menu;
        return menu;
    }

    /**
     * @param path the path of the channel, made unique with a counter
     * @return an integer channel declared in the test namespace
     */
    static ExposeChannel<Integer> channel(String path) {
        return ExposeChannelRegistry.register(
            ExposeChannel.of(
                Namespace.of("cloudlib-test", path + names.incrementAndGet()),
                UnaryFlowHandler.codecOf(RuntimeTestSupport.locatorCodec)
            )
        );
    }

    /**
     * @param viewer  the player the request belongs to
     * @param kind    the kind of subject
     * @param locator the locator of the subject
     * @param wanted  the channels to ask for
     * @param <S>     the locator type
     * @return a request for that subject
     */
    static <S> ExposeRequestPayload request(
        ServerPlayer viewer,
        ExposeKind<S> kind,
        S locator,
        List<Namespace> wanted
    ) {
        return new ExposeRequestPayload(kind.id(), encode(viewer, kind, locator), 1, wanted);
    }

    /**
     * @param scene   the scene whose outbox holds what the runtime sent
     * @param viewer  the player the values were sent to
     * @param channel the channel to read
     * @param index   the index the channel was granted at
     * @return the handle holding the last value that reached the viewer
     */
    static Handle<Integer> readValues(
        RuntimeTestSupport scene,
        ServerPlayer viewer,
        ExposeChannel<Integer> channel,
        int index
    ) {
        Handle<Integer> handle = Handle.of();
        ExposeTable table = new ExposeTable();
        Expose<Integer> expose = Expose.create(channel.id().toString(), (short) index, handle, channel.codec());
        expose.whenReceive(handle::apply);
        table.registerExpose(expose);
        ExposeFrame frame = new ExposeFrame(table);
        for (ExposeValuesPayload.Entry entry : scene.outbox.lastValues(viewer).entries()) {
            frame.read(
                new RegistryFriendlyByteBuf(
                    Unpooled.wrappedBuffer(entry.frame()),
                    viewer.registryAccess(),
                    ConnectionType.OTHER
                )
            );
        }
        return handle;
    }

    /**
     * @param handle the handle to read
     * @return the value it holds, or -1 while it holds none
     */
    static int value(Handle<?> handle) {
        @Nullable
        Object value = handle.get();
        return value instanceof Integer number ? number : -1;
    }

    /**
     * @param channel the channel the test wrote under the integer value type
     * @return that channel, typed as the test wrote it
     */
    @SuppressWarnings("unchecked")
    static ExposeChannel<Integer> asIntChannel(ExposeChannel<?> channel) {
        return (ExposeChannel<Integer>) channel;
    }

    /**
     * @param machine the block entity whose exposes to look through
     * @param name    the name the expose was registered under
     * @return the channel that expose is served as
     */
    static ExposeChannel<Integer> intChannel(BlockMachine machine, String name) {
        return intChannel(machine.sync(), name);
    }

    /**
     * @param sync the delegate whose exposes to look through
     * @param name the name the expose was registered under
     * @return the channel that expose is served as
     */
    static ExposeChannel<Integer> intChannel(BlockEntitySync sync, String name) {
        return asIntChannel(Checks.checkNotNull(sync.channel(name), "channel " + name));
    }

    /**
     * @param level    the level the subject lives in
     * @param subject  the subject the host serves
     * @param anchor   where the subject stands
     * @param bindings the channels it declares
     * @return a host over those channels
     */
    static ExposeHost host(ServerLevel level, ExposeSubject<?> subject, Vec3 anchor, ExposeBinding<?>... bindings) {
        ExposeCatalog.Builder catalog = ExposeCatalog.builder();
        for (ExposeBinding<?> binding : bindings) catalog.bind(binding);
        return new TestHost(subject, catalog.build(), level, anchor);
    }

    private static <S> byte[] encode(ServerPlayer viewer, ExposeKind<S> kind, S locator) {
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(
            Unpooled.buffer(),
            viewer.registryAccess(),
            ConnectionType.OTHER
        );
        kind.locatorCodec().encode(buffer, locator);
        byte[] bytes = new byte[buffer.readableBytes()];
        buffer.readBytes(bytes);
        return bytes;
    }

    /**
     * A chest block entity that composes a {@link BlockEntitySync} and hands its exposes over, as a
     * class that already has a superclass of its own would.
     */
    static final class BlockMachine extends ChestBlockEntity implements SyncedBlockEntity, ExposeHostSupplier {

        private final BlockEntitySync sync = new BlockEntitySync(this);
        private final Handle<Integer> count = Handle.of(0);

        BlockMachine(BlockPos pos, BlockState state) {
            super(pos, state);
            sync.expose("count", count, UnaryFlowHandler.codecOf(ByteBufCodecs.VAR_INT));
        }

        @Override
        public BlockEntitySync sync() {
            return sync;
        }

        @Override
        public ExposeHost host() {
            return sync.host();
        }

        Handle<Integer> count() {
            return count;
        }
    }

    /** A block entity extending the base library class, which hands its own host over. */
    static final class SyncedMachine extends BasicSyncedBlockEntity {

        private final Handle<Integer> count = useSynced(
            Schema.of("count", 0, Codec.INT, UnaryFlowHandler.codecOf(ByteBufCodecs.VAR_INT))
        );

        SyncedMachine(BlockPos pos, BlockState state) {
            super(BlockEntityType.CHEST, pos, state);
        }

        Handle<Integer> count() {
            return count;
        }
    }

    /** An entity that hands its own host over, as a mod's own entity would. */
    static final class HostEntity extends Pig implements ExposeHostSupplier {

        private final ServerLevel serverLevel;
        private final ExposeChannel<Integer> channel;
        private final RuntimeTestSupport.Value<Integer> value;
        private @Nullable ExposeHost host;

        HostEntity(ServerLevel level, ExposeChannel<Integer> channel, RuntimeTestSupport.Value<Integer> value) {
            super(EntityType.PIG, level);
            this.serverLevel = level;
            this.channel = channel;
            this.value = value;
        }

        @Override
        public ExposeHost host() {
            @Nullable
            ExposeHost cached = host;
            if (cached != null) return cached;
            ExposeHost built = SubjectTestSupport.host(
                serverLevel,
                ExposeSubject.of(ExposeKinds.entity(), getId()),
                position(),
                new ExposeChannelBinding<>(channel, value, ExposeGates.always(), ExposeDeliveries.onRequest())
            );
            host = built;
            return built;
        }
    }

    /** A menu that hands its own host over, as a mod's own menu would. */
    static final class HostMenu extends AbstractContainerMenu implements ExposeHostSupplier {

        private final ExposeHost host;

        HostMenu(int containerId, ExposeHost host) {
            super(MenuType.CRAFTING, containerId);
            this.host = host;
        }

        @Override
        public ExposeHost host() {
            return host;
        }

        @Override
        public ItemStack quickMoveStack(Player player, int index) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }
    }

    /**
     * A menu of the library, declaring two downstream channels and one reversed one as a mod's own
     * menu would: the first reads its provider through a {@code Snapshot}, the second is backed by a
     * {@code Handle}, and the reversed one carries a value to the server.
     */
    static final class SyncedMenu extends BasicMenu<SyncedMenu.Source> {

        private final Expose<Integer> count = expose(
            "count",
            Snapshot.mutableRefOf(CheckStrategy.primitive()),
            source -> source.count,
            (buffer, element) -> buffer.writeVarInt(element),
            buffer -> buffer.readVarInt()
        );
        private final Handle<Integer> total = Handle.of(0);
        private final Expose<Integer> totalExpose = expose(
            "total",
            total,
            UnaryFlowHandler.codecOf(ByteBufCodecs.VAR_INT)
        );
        private final UnaryReversed<Integer> selected = unaryReversed(
            "selected",
            UnaryFlowHandler.codecOf(ByteBufCodecs.VAR_INT)
        );
        private final List<Integer> countReceived = new ArrayList<>();
        private final List<Integer> totalReceived = new ArrayList<>();
        private final List<Integer> selections = new ArrayList<>();
        private final ExposeClientRuntime client;

        SyncedMenu(int containerId, Inventory inventory, ExposeClientRuntime client) {
            super(MenuType.CRAFTING, containerId, new Source(), inventory);
            this.client = client;
            count.whenReceive(countReceived::add);
            totalExpose.whenReceive(totalReceived::add);
            selected.whenReceiveFromClient(selections::add);
        }

        @Override
        protected ExposeClientRuntime clientRuntime() {
            return client;
        }

        void count(int value) {
            provider.count = value;
        }

        void total(int value) {
            total.set(value);
        }

        void select(int value) {
            selected.sendToServer(value);
        }

        ExposeChannel<Integer> countChannel() {
            return asIntChannel(Checks.checkNotNull(channel("count"), "the count channel"));
        }

        ExposeChannel<Integer> totalChannel() {
            return asIntChannel(Checks.checkNotNull(channel("total"), "the total channel"));
        }

        List<Integer> countReceived() {
            return List.copyOf(countReceived);
        }

        List<Integer> totalReceived() {
            return List.copyOf(totalReceived);
        }

        List<Integer> selections() {
            return List.copyOf(selections);
        }

        void writeReversed(RegistryFriendlyByteBuf buffer) {
            exposeManagement.writeToServer(buffer);
        }

        /** The provider a menu of this test reads through, as a block entity or another holder would. */
        static final class Source {

            private int count;
        }
    }

    private record TestHost(ExposeSubject<?> subject, ExposeCatalog catalog, ServerLevel level, Vec3 anchor)
            implements
                ExposeLocatedHost {

        @Override
        public boolean alive() {
            return true;
        }
    }
}
