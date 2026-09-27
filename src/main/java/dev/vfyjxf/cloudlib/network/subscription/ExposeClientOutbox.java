package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.network.payload.ServerboundPayload;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.ApiStatus;

/**
 * The seam the client runtime sends its requests and releases through. The engine uses the packet
 * distributor; a test installs a recorder and hands what it caught to the server runtime, which is
 * how the client half of the handshake is exercised without a connection.
 */
@ApiStatus.Internal
@FunctionalInterface
public interface ExposeClientOutbox {

    /**
     * @param payload the payload to send to the server
     */
    void send(ServerboundPayload payload);

    /**
     * @return the outbox the engine sends through, a direct send to the server
     */
    static ExposeClientOutbox viaPacketDistributor() {
        return payload -> PacketDistributor.sendToServer(payload);
    }
}
