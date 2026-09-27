package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.network.payload.ClientboundPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.ApiStatus;

/**
 * The seam the subscription runtime sends through. The engine uses the packet distributor; a test
 * installs a recorder and feeds what it caught to the other side, which is how the handshake is
 * exercised without a connection.
 */
@ApiStatus.Internal
@FunctionalInterface
public interface ExposeOutbox {

    /**
     * @param viewer  the player the payload goes to
     * @param payload the payload to send
     */
    void send(ServerPlayer viewer, ClientboundPayload payload);

    /**
     * @return the outbox the engine sends through, a direct send to that one player
     */
    static ExposeOutbox viaPacketDistributor() {
        return (viewer, payload) -> PacketDistributor.sendToPlayer(viewer, payload);
    }
}
