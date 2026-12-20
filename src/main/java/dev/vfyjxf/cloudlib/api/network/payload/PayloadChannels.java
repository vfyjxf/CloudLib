package dev.vfyjxf.cloudlib.api.network.payload;

import dev.vfyjxf.cloudlib.util.Checks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.Nullable;

/**
 * Dist-safe helpers for checking and sending payloads over optional NeoForge network channels.
 *
 * <p>NeoForge rejects sends to connections that did not negotiate a given optional payload id
 * ({@link UnsupportedOperationException}). Callers using optional channels should route sends
 * through these helpers so client-only and optional-server deployments degrade cleanly.
 */
public final class PayloadChannels {

    private PayloadChannels() {
        throw new AssertionError("This class should not be instantiated!");
    }

    /** Returns {@code true} when running on the client and the active server negotiated {@code type}. */
    public static boolean clientHasChannel(CustomPacketPayload.Type<?> type) {
        Checks.checkNotNull(type, "type");
        return FMLEnvironment.dist.isClient() && ClientAccess.hasChannel(type);
    }

    /** Returns {@code true} when running on the client and the active server negotiated {@code channelId}. */
    public static boolean clientHasChannel(ResourceLocation channelId) {
        Checks.checkNotNull(channelId, "channelId");
        return FMLEnvironment.dist.isClient() && ClientAccess.hasChannel(channelId);
    }

    /**
     * Sends {@code payload} to the server if and only if running on the client and the active server
     * connection supports the payload's channel.
     *
     * @return {@code true} if the payload was sent, {@code false} if skipped
     */
    public static boolean sendToServerIfSupported(CustomPacketPayload payload) {
        Checks.checkNotNull(payload, "payload");
        if (!clientHasChannel(payload.type())) {
            return false;
        }
        PacketDistributor.sendToServer(payload);
        return true;
    }

    /** Returns {@code true} when {@code player}'s connection negotiated {@code type}. */
    public static boolean playerHasChannel(@Nullable ServerPlayer player, CustomPacketPayload.Type<?> type) {
        Checks.checkNotNull(type, "type");
        return player != null && player.connection != null && player.connection.hasChannel(type);
    }

    /** Returns {@code true} when {@code player}'s connection negotiated {@code channelId}. */
    public static boolean playerHasChannel(@Nullable ServerPlayer player, ResourceLocation channelId) {
        Checks.checkNotNull(channelId, "channelId");
        return player != null && player.connection != null && player.connection.hasChannel(channelId);
    }

    /**
     * Sends {@code payload} to {@code player} if and only if their client connection supports the
     * payload's channel.
     *
     * @return {@code true} if the payload was sent, {@code false} if skipped
     */
    public static boolean sendToPlayerIfSupported(@Nullable ServerPlayer player, CustomPacketPayload payload) {
        Checks.checkNotNull(payload, "payload");
        if (player == null || !playerHasChannel(player, payload.type())) {
            return false;
        }
        PacketDistributor.sendToPlayer(player, payload);
        return true;
    }

    /** Isolated client-only holder so dedicated servers never load {@link Minecraft} or {@link ClientPacketListener}. */
    private static final class ClientAccess {
        private ClientAccess() {}

        static boolean hasChannel(CustomPacketPayload.Type<?> type) {
            ClientPacketListener connection = Minecraft.getInstance().getConnection();
            return connection != null && connection.hasChannel(type);
        }

        static boolean hasChannel(ResourceLocation channelId) {
            ClientPacketListener connection = Minecraft.getInstance().getConnection();
            return connection != null && connection.hasChannel(channelId);
        }
    }
}
