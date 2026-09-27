package dev.vfyjxf.cloudlib.network.payload;

import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeOffer;
import dev.vfyjxf.cloudlib.api.network.payload.ClientPayloadInfo;
import dev.vfyjxf.cloudlib.api.network.payload.ClientboundPayload;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.CloudlibPayloads;
import dev.vfyjxf.cloudlib.network.subscription.ExposeClientRuntime;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * The server's answer to one {@link ExposeRequestPayload}: the generation the answer belongs to and,
 * per channel the client asked about, whether it is granted and at which index. The granted index is
 * the id that channel carries in that viewer's table, so the values that follow reuse the existing
 * id-based frame format.
 */
public record ExposeOfferPayload(
    Namespace kindId,
    byte[] locator,
    int requestId,
    int generation,
    List<ExposeOffer> offers
) implements ClientboundPayload {

    public static final ClientPayloadInfo<ExposeOfferPayload> info = CloudlibPayloads.createClientInfo(
        StreamCodec.ofMember(ExposeOfferPayload::write, ExposeOfferPayload::decode),
        "expose_offer"
    );

    public ExposeOfferPayload {
        offers = List.copyOf(offers);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return info.type();
    }

    private void write(RegistryFriendlyByteBuf buf) {
        Namespace.streamCodec.encode(buf, kindId);
        buf.writeByteArray(locator);
        buf.writeVarInt(requestId);
        buf.writeVarInt(generation);
        buf.writeVarInt(offers.size());
        for (ExposeOffer offer : offers) {
            Namespace.streamCodec.encode(buf, offer.id());
            buf.writeVarInt(offer.index());
            buf.writeEnum(offer.decision());
        }
    }

    private static ExposeOfferPayload decode(RegistryFriendlyByteBuf buf) {
        Namespace kindId = Namespace.streamCodec.decode(buf);
        byte[] locator = buf.readByteArray();
        int requestId = buf.readVarInt();
        int generation = buf.readVarInt();
        int size = buf.readVarInt();
        List<ExposeOffer> offers = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            offers.add(
                new ExposeOffer(
                    Namespace.streamCodec.decode(buf),
                    buf.readVarInt(),
                    buf.readEnum(ExposeOffer.Decision.class)
                )
            );
        }
        return new ExposeOfferPayload(kindId, locator, requestId, generation, offers);
    }

    @Override
    public void handle(IPayloadContext context, Player player) {
        ExposeClientRuntime.instance().onOffer(player, this);
    }
}
