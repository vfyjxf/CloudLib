package dev.vfyjxf.cloudlib.network.payload;

import dev.vfyjxf.cloudlib.api.network.payload.ServerPayloadInfo;
import dev.vfyjxf.cloudlib.api.network.payload.ServerboundPayload;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.CloudlibPayloads;
import dev.vfyjxf.cloudlib.network.subscription.ExposeServerRuntime;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * A client giving up on a subject. The server stops sending and forgets the record at once, which is
 * the counterpart of a scope closing.
 */
public record ExposeReleasePayload(Namespace kindId, byte[] locator) implements ServerboundPayload {

    public static final ServerPayloadInfo<ExposeReleasePayload> info = CloudlibPayloads.createServerInfo(
        StreamCodec.ofMember(ExposeReleasePayload::encode, ExposeReleasePayload::decode),
        "expose_release"
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return info.type();
    }

    private void encode(RegistryFriendlyByteBuf buf) {
        Namespace.streamCodec.encode(buf, kindId);
        buf.writeByteArray(locator);
    }

    private static ExposeReleasePayload decode(RegistryFriendlyByteBuf buf) {
        return new ExposeReleasePayload(Namespace.streamCodec.decode(buf), buf.readByteArray());
    }

    @Override
    public void handle(IPayloadContext context, ServerPlayer player) {
        ExposeServerRuntime.instance().onRelease(player, this);
    }
}
