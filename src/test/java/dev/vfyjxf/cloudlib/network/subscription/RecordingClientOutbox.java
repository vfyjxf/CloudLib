package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.network.payload.ServerboundPayload;

import java.util.ArrayList;
import java.util.List;

/**
 * A client outbox that keeps the requests and releases the client runtime sent, instead of putting
 * them on a connection, so a test can read what would have gone to the server and hand it to the
 * server runtime itself. It counts packets absolutely, so a test that starts counting from a fresh
 * mark never loses one.
 */
final class RecordingClientOutbox implements ExposeClientOutbox {

    private final List<ServerboundPayload> sent = new ArrayList<>();
    private int mark;

    @Override
    public void send(ServerboundPayload payload) {
        sent.add(payload);
    }

    List<ServerboundPayload> sent() {
        return List.copyOf(sent);
    }

    int mark() {
        return mark;
    }

    void clear() {
        mark = sent.size();
    }

    <T extends ServerboundPayload> List<T> sent(Class<T> type) {
        List<T> payloads = new ArrayList<>();
        for (int index = mark; index < sent.size(); index++) {
            ServerboundPayload payload = sent.get(index);
            if (type.isInstance(payload)) payloads.add(type.cast(payload));
        }
        return List.copyOf(payloads);
    }
}
