package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.network.payload.ClientboundPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeOfferPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRevokePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeValuesPayload;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/**
 * An outbox that keeps what the runtime sent instead of putting it on a connection, so a test can
 * read the packets the server would have sent to each player. It hands out an absolute index with
 * every packet, so a client reading them never loses one when a test starts counting from a fresh
 * mark.
 */
final class RecordingOutbox implements ExposeOutbox {

    record Sent(ServerPlayer viewer, ClientboundPayload payload) {}

    private final List<Sent> sent = new ArrayList<>();
    private int mark;

    @Override
    public void send(ServerPlayer viewer, ClientboundPayload payload) {
        sent.add(new Sent(viewer, payload));
    }

    List<Sent> sent() {
        return List.copyOf(sent);
    }

    int mark() {
        return mark;
    }

    void clear() {
        mark = sent.size();
    }

    List<ClientboundPayload> payloads(ServerPlayer viewer) {
        List<ClientboundPayload> payloads = new ArrayList<>();
        for (int index = mark; index < sent.size(); index++) {
            Sent entry = sent.get(index);
            if (entry.viewer() == viewer) payloads.add(entry.payload());
        }
        return List.copyOf(payloads);
    }

    <T extends ClientboundPayload> List<T> payloads(ServerPlayer viewer, Class<T> type) {
        List<T> payloads = new ArrayList<>();
        for (ClientboundPayload payload : payloads(viewer)) {
            if (type.isInstance(payload)) payloads.add(type.cast(payload));
        }
        return List.copyOf(payloads);
    }

    ExposeOfferPayload lastOffer(ServerPlayer viewer) {
        List<ExposeOfferPayload> offers = payloads(viewer, ExposeOfferPayload.class);
        if (offers.isEmpty()) throw new IllegalStateException("No offer reached " + viewer.getUUID());
        return offers.get(offers.size() - 1);
    }

    ExposeValuesPayload lastValues(ServerPlayer viewer) {
        List<ExposeValuesPayload> values = payloads(viewer, ExposeValuesPayload.class);
        if (values.isEmpty()) throw new IllegalStateException("No values reached " + viewer.getUUID());
        return values.get(values.size() - 1);
    }

    List<ExposeRevokePayload> revokes(ServerPlayer viewer) {
        return payloads(viewer, ExposeRevokePayload.class);
    }
}
