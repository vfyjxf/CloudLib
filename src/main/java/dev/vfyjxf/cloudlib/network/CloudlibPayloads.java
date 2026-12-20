package dev.vfyjxf.cloudlib.network;

import dev.vfyjxf.cloudlib.Constants;
import dev.vfyjxf.cloudlib.api.network.payload.ClientPayloadInfo;
import dev.vfyjxf.cloudlib.api.network.payload.ClientboundPayload;
import dev.vfyjxf.cloudlib.api.network.payload.PayloadChannels;
import dev.vfyjxf.cloudlib.api.network.payload.ServerPayloadInfo;
import dev.vfyjxf.cloudlib.api.network.payload.ServerboundPayload;
import dev.vfyjxf.cloudlib.network.payload.BlockEntityReversedPacket;
import dev.vfyjxf.cloudlib.network.payload.ContainerContentsPayload;
import dev.vfyjxf.cloudlib.network.payload.ContainerQueryPayload;
import dev.vfyjxf.cloudlib.network.payload.EntityContainerContentsPayload;
import dev.vfyjxf.cloudlib.network.payload.EntityContainerQueryPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeOfferPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeReleasePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRequestPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRevokePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeValuesPayload;
import dev.vfyjxf.cloudlib.network.payload.MenuDataReversedPacket;
import dev.vfyjxf.cloudlib.util.Locations;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class CloudlibPayloads {

    public static final Logger log = LoggerFactory.getLogger("CloudlibNetworkPayloads");

    public static void register(RegisterPayloadHandlersEvent event) {
        // Optional so CloudLib works client-only against servers without CloudLib and optional-server
        // against vanilla/unmodded clients.
        PayloadRegistrar registrar = event.registrar(Constants.modId).optional();
        // region play 2 client
        ContainerContentsPayload.info.registerPlay(registrar);
        EntityContainerContentsPayload.info.registerPlay(registrar);
        ExposeOfferPayload.info.registerPlay(registrar);
        ExposeValuesPayload.info.registerPlay(registrar);
        ExposeRevokePayload.info.registerPlay(registrar);
        // endregion

        // region play 2 server
        MenuDataReversedPacket.info.registerPlay(registrar);
        BlockEntityReversedPacket.info.registerPlay(registrar);
        ContainerQueryPayload.info.registerPlay(registrar);
        EntityContainerQueryPayload.info.registerPlay(registrar);
        ExposeRequestPayload.info.registerPlay(registrar);
        ExposeReleasePayload.info.registerPlay(registrar);
        // endregion
    }

    /** Returns {@code true} on the client when the connected server supports CloudLib channels. */
    public static boolean isServerPresent() {
        return PayloadChannels.clientHasChannel(ExposeRequestPayload.info.type());
    }

    /** Returns {@code true} on the server when {@code player}'s client supports CloudLib channels. */
    public static boolean hasClientSupport(@Nullable ServerPlayer player) {
        return PayloadChannels.playerHasChannel(player, ExposeOfferPayload.info.type());
    }

    public static <T extends ClientboundPayload> ClientPayloadInfo<T> createClientInfo(
        StreamCodec<? super RegistryFriendlyByteBuf, T> streamCodec,
        String path
    ) {
        return ClientPayloadInfo.create(streamCodec, Locations.ofMod(path));
    }

    public static <T extends ServerboundPayload> ServerPayloadInfo<T> createServerInfo(
        StreamCodec<? super RegistryFriendlyByteBuf, T> streamCodec,
        String path
    ) {
        return ServerPayloadInfo.create(streamCodec, Locations.ofMod(path));
    }
}
