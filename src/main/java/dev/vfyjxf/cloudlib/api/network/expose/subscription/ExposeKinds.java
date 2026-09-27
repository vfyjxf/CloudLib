package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import dev.vfyjxf.cloudlib.Constants;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.subscription.ExposeLocatedHost;
import dev.vfyjxf.cloudlib.network.subscription.ExposeProviders;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The kinds every subscription may name without a mod having to declare one: a block, an entity and
 * a menu.
 * <p>
 * A block is resolved in the viewer's own level — the block entity standing there when it composes
 * {@link ExposeHostSupplier}, and otherwise the world-level declarations of {@link ExposeProviders}.
 * An entity is resolved in that level too, and a menu is the viewer's own open one, named by its
 * container id. The host each answers with is seen from where the subject is, so the gates that
 * measure a distance or ask for a loaded chunk read the subject rather than the viewer.
 * <p>
 * The kinds are registered together and both halves of the handshake need them: the engine calls
 * {@link #init()} at startup so a client can read an offer naming any of the three.
 */
public final class ExposeKinds {

    private static final Namespace blockId = Namespace.of(Constants.namespace, "block");
    private static final Namespace entityId = Namespace.of(Constants.namespace, "entity");
    private static final Namespace menuId = Namespace.of(Constants.namespace, "menu");

    private static final StreamCodec<RegistryFriendlyByteBuf, BlockPos> blockLocator = StreamCodec
            .of((buffer, pos) -> buffer.writeBlockPos(pos), buffer -> buffer.readBlockPos());

    private static final StreamCodec<RegistryFriendlyByteBuf, Integer> idLocator = StreamCodec
            .of((buffer, id) -> buffer.writeVarInt(id), buffer -> buffer.readVarInt());

    private static final ExposeKind<BlockPos> block = ExposeKindRegistry.register(
        ExposeKind.of(
            blockId,
            blockLocator,
            ExposeKinds::resolveBlock,
            ExposeGates.and(ExposeGates.loaded(), ExposeGates.within(64))
        )
    );

    private static final ExposeKind<Integer> entity = ExposeKindRegistry.register(
        ExposeKind.of(
            entityId,
            idLocator,
            ExposeKinds::resolveEntity,
            ExposeGates.and(ExposeGates.loaded(), ExposeGates.within(64))
        )
    );

    private static final ExposeKind<Integer> menu = ExposeKindRegistry
            .register(ExposeKind.of(menuId, idLocator, ExposeKinds::resolveMenu, ExposeGates.always()));

    /**
     * Declares the standard kinds. Called once at startup, on both sides, so a handshake can name one.
     */
    public static void init() {}

    /**
     * @return the kind whose locator is the position of a block
     */
    public static ExposeKind<BlockPos> block() {
        return block;
    }

    /**
     * @return the kind whose locator is the id of an entity
     */
    public static ExposeKind<Integer> entity() {
        return entity;
    }

    /**
     * @return the kind whose locator is the container id of a menu
     */
    public static ExposeKind<Integer> menu() {
        return menu;
    }

    private static @Nullable ExposeHost resolveBlock(ServerPlayer viewer, BlockPos locator) {
        ServerLevel level = viewer.serverLevel();
        if (!level.isLoaded(locator)) return null;
        @Nullable
        BlockEntity blockEntity = level.getBlockEntity(locator);
        if (blockEntity instanceof ExposeHostSupplier supplier) {
            return located(supplier.host(), level, Vec3.atCenterOf(locator));
        }
        return ExposeProviders.host(block, level, locator);
    }

    private static @Nullable ExposeHost resolveEntity(ServerPlayer viewer, Integer locator) {
        ServerLevel level = viewer.serverLevel();
        @Nullable
        Entity entity = level.getEntity(locator);
        if (entity instanceof ExposeHostSupplier supplier) {
            return located(supplier.host(), level, entity.position());
        }
        return null;
    }

    private static @Nullable ExposeHost resolveMenu(ServerPlayer viewer, Integer locator) {
        AbstractContainerMenu container = viewer.containerMenu;
        if (container.containerId != locator) return null;
        return container instanceof ExposeHostSupplier supplier ? supplier.host() : null;
    }

    private static ExposeHost located(ExposeHost host, ServerLevel level, Vec3 anchor) {
        return host instanceof ExposeLocatedHost ? host : new LocatedHost(host, level, anchor);
    }

    private record LocatedHost(ExposeHost host, ServerLevel level, Vec3 anchor) implements ExposeLocatedHost {

        @Override
        public ExposeSubject<?> subject() {
            return host.subject();
        }

        @Override
        public ExposeCatalog catalog() {
            return host.catalog();
        }

        @Override
        public boolean alive() {
            return host.alive();
        }
    }

    private ExposeKinds() {}
}
