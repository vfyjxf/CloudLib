package dev.vfyjxf.cloudlib.network.payload;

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
 * Merged value updates for one player, sent at most once per tick by the server runtime. Each entry
 * carries the subject it belongs to, the generation it was written under, and a frame in the expose
 * kernel's own format, whose ids are the granted indexes of that viewer's offer.
 */
public record ExposeValuesPayload(List<Entry> entries) implements ClientboundPayload {

    public record Entry(Namespace kindId, byte[] locator, int generation, byte[] frame) {}

    public static final ClientPayloadInfo<ExposeValuesPayload> info = CloudlibPayloads.createClientInfo(
        StreamCodec.ofMember(ExposeValuesPayload::write, ExposeValuesPayload::decode),
        "expose_values"
    );

    public ExposeValuesPayload {
        entries = List.copyOf(entries);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return info.type();
    }

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(entries.size());
        for (Entry entry : entries) {
            Namespace.streamCodec.encode(buf, entry.kindId());
            buf.writeByteArray(entry.locator());
            buf.writeVarInt(entry.generation());
            buf.writeByteArray(entry.frame());
        }
    }

    private static ExposeValuesPayload decode(RegistryFriendlyByteBuf buf) {
        int size = buf.readVarInt();
        List<Entry> entries = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            entries.add(
                new Entry(Namespace.streamCodec.decode(buf), buf.readByteArray(), buf.readVarInt(), buf.readByteArray())
            );
        }
        return new ExposeValuesPayload(entries);
    }

    @Override
    public void handle(IPayloadContext context, Player player) {
        ExposeClientRuntime.instance().onValues(player, this);
    }
}
