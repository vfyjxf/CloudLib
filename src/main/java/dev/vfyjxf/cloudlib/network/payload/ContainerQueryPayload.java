package dev.vfyjxf.cloudlib.network.payload;

import dev.vfyjxf.cloudlib.api.network.payload.PayloadChannels;
import dev.vfyjxf.cloudlib.api.network.payload.ServerPayloadInfo;
import dev.vfyjxf.cloudlib.api.network.payload.ServerboundPayload;
import dev.vfyjxf.cloudlib.network.CloudlibPayloads;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Client→server request for a container's live contents. Vanilla blocks never
 * replicate their inventory to clients — the client-side block entity has the
 * capability but it is always empty — so widgets ask the server for a
 * snapshot, and the server answers with {@link ContainerContentsPayload}.
 * <p>
 * The reply carries plain display data; reads stay server-authoritative —
 * consumers re-resolve the real handler at commit time.
 */
public record ContainerQueryPayload(BlockPos pos) implements ServerboundPayload {

    /** Reach bound for a query. */
    private static final double reach = 16.0;
    /** Never ship more slots than this — a malformed block shouldn't spam the wire. */
    private static final int maxSlots = 512;

    public static final ServerPayloadInfo<ContainerQueryPayload> info = CloudlibPayloads.createServerInfo(
        StreamCodec.ofMember(ContainerQueryPayload::encode, ContainerQueryPayload::decode),
        "container_query"
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return info.type();
    }

    private void encode(RegistryFriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
    }

    private static ContainerQueryPayload decode(RegistryFriendlyByteBuf buf) {
        return new ContainerQueryPayload(buf.readBlockPos());
    }

    @Override
    public void handle(IPayloadContext context, ServerPlayer player) {
        if (!pos.closerToCenterThan(player.getEyePosition(), reach)) return;
        IItemHandler handler = player.level().getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
        if (handler == null) return;
        int slots = Math.min(handler.getSlots(), maxSlots);
        List<ItemStack> stacks = new ArrayList<>(slots);
        for (int i = 0; i < slots; i++) {
            stacks.add(handler.getStackInSlot(i).copy());
        }
        if (PayloadChannels.playerHasChannel(player, ContainerContentsPayload.info.type())) {
            context.reply(new ContainerContentsPayload(pos, stacks));
        }
    }
}
