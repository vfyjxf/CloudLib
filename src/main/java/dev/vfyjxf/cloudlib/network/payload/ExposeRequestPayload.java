package dev.vfyjxf.cloudlib.network.payload;

import dev.vfyjxf.cloudlib.api.network.payload.ServerPayloadInfo;
import dev.vfyjxf.cloudlib.api.network.payload.ServerboundPayload;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.CloudlibPayloads;
import dev.vfyjxf.cloudlib.network.subscription.ExposeServerRuntime;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/**
 * A client asking the server for channels of one subject. The subject travels as its kind id next to
 * the locator bytes that kind wrote, which is what keeps the payloads unaware of every locator type,
 * and the wanted ids are what the server adjudicates one by one.
 */
public record ExposeRequestPayload(Namespace kindId, byte[] locator, int requestId, List<Namespace> wanted)
        implements
            ServerboundPayload {

    /** A request larger than this is malformed rather than ambitious. */
    private static final int maxWanted = 256;
    private static final StreamCodec<ByteBuf, List<Namespace>> wantedCodec = Namespace.streamCodec
            .apply(ByteBufCodecs.list(maxWanted));

    public static final ServerPayloadInfo<ExposeRequestPayload> info = CloudlibPayloads.createServerInfo(
        StreamCodec.ofMember(ExposeRequestPayload::encode, ExposeRequestPayload::decode),
        "expose_request"
    );

    public ExposeRequestPayload {
        wanted = List.copyOf(wanted);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return info.type();
    }

    private void encode(RegistryFriendlyByteBuf buf) {
        Namespace.streamCodec.encode(buf, kindId);
        buf.writeByteArray(locator);
        buf.writeVarInt(requestId);
        wantedCodec.encode(buf, wanted);
    }

    private static ExposeRequestPayload decode(RegistryFriendlyByteBuf buf) {
        return new ExposeRequestPayload(
            Namespace.streamCodec.decode(buf),
            buf.readByteArray(),
            buf.readVarInt(),
            wantedCodec.decode(buf)
        );
    }

    @Override
    public void handle(IPayloadContext context, ServerPlayer player) {
        ExposeServerRuntime.instance().onRequest(player, this);
    }
}
