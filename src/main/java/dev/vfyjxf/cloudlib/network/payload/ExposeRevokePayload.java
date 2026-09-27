package dev.vfyjxf.cloudlib.network.payload;

import dev.vfyjxf.cloudlib.api.network.payload.ClientPayloadInfo;
import dev.vfyjxf.cloudlib.api.network.payload.ClientboundPayload;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.CloudlibPayloads;
import dev.vfyjxf.cloudlib.network.subscription.ExposeClientRuntime;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/**
 * The server taking granted channels away from one viewer within a generation, with the reason that
 * explains why. The client drops those channels and, while it still wants them, asks again.
 */
public record ExposeRevokePayload(Namespace kindId, byte[] locator, int generation, List<Namespace> ids, Reason reason)
        implements
            ClientboundPayload {

    /** A revocation larger than this is malformed rather than thorough. */
    private static final int maxIds = 256;
    private static final StreamCodec<ByteBuf, List<Namespace>> idsCodec = Namespace.streamCodec
            .apply(ByteBufCodecs.list(maxIds));

    public static final ClientPayloadInfo<ExposeRevokePayload> info = CloudlibPayloads.createClientInfo(
        StreamCodec.ofMember(ExposeRevokePayload::write, ExposeRevokePayload::decode),
        "expose_revoke"
    );

    public ExposeRevokePayload {
        ids = List.copyOf(ids);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return info.type();
    }

    private void write(RegistryFriendlyByteBuf buf) {
        Namespace.streamCodec.encode(buf, kindId);
        buf.writeByteArray(locator);
        buf.writeVarInt(generation);
        idsCodec.encode(buf, ids);
        buf.writeEnum(reason);
    }

    private static ExposeRevokePayload decode(RegistryFriendlyByteBuf buf) {
        return new ExposeRevokePayload(
            Namespace.streamCodec.decode(buf),
            buf.readByteArray(),
            buf.readVarInt(),
            idsCodec.decode(buf),
            buf.readEnum(Reason.class)
        );
    }

    @Override
    public void handle(IPayloadContext context, Player player) {
        ExposeClientRuntime.instance().onRevoke(player, this);
    }

    /**
     * Why the server took the channels away.
     */
    public enum Reason {

        /** A gate stopped holding for this viewer. */
        gateFailed,
        /** The subject is no longer loaded for this viewer. */
        unloaded,
        /** The subject was replaced by a new one under the same locator. */
        replaced,
        /** The server is shutting down and stops serving. */
        shutdown
    }
}
