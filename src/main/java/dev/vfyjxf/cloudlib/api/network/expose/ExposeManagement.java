package dev.vfyjxf.cloudlib.api.network.expose;

import dev.vfyjxf.cloudlib.util.Checks;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.jspecify.annotations.Nullable;

/**
 * manages the expose data for the client and server
 * <p>
 * A thin facade over {@link ExposeTable} (the entries and their snapshots) and {@link ExposeFrame}
 * (the wire verbs) for a host that sends to one destination at a time. Reach for those two directly
 * when the same values have to reach several destinations or to be sent on demand.
 */
public final class ExposeManagement {

    /**
     * What a flush sends downstream.
     */
    public enum SyncStrategy {
        /**
         * Send every expose, whatever its change state
         */
        full,
        /**
         * Send only the entries that changed since their snapshots were recorded
         */
        changed
    }

    private final ExposeTable table = new ExposeTable();
    private final ExposeFrame frame = new ExposeFrame(table);

    public void updateSnapshotState() {
        table.updateSnapshotState();
    }

    public void forceUpdateSnapshotState() {
        table.forceUpdateSnapshotState();
    }

    public boolean hasExpose() {
        return table.hasExpose();
    }

    public short nextId() {
        return table.nextId();
    }

    public <T extends ExposeCommon> T registerExpose(T expose) {
        Checks.checkNotNull(expose, "expose");
        return table.registerExpose(expose);
    }

    public <T extends ReversedOnly<?, ?>> T registerReversed(T reversed) {
        Checks.checkNotNull(reversed, "reversed");
        return table.registerReversed(reversed);
    }

    public ExposeCommon getExpose(short id) {
        @Nullable
        ExposeCommon expose = table.get(id);
        if (expose == null) throw new IllegalArgumentException("No expose found with id: " + id);
        return expose;
    }

    public boolean anyToClient() {
        return table.anyToClient();
    }

    public boolean anyToServer() {
        return table.anyToServer();
    }

    public void writeAllToClient(RegistryFriendlyByteBuf byteBuf) {
        frame.writeFull(byteBuf, true);
    }

    /**
     * Write the full state of every expose without clearing any dirty flags. Intended for the
     * vanilla BlockEntity bootstrap path ({@code getUpdateTag}/{@code getUpdatePacket}), which may
     * run on the server mid-tick and must not consume an in-flight change that the live per-tick
     * flush still needs to send.
     */
    public void writeAllToClient(RegistryFriendlyByteBuf byteBuf, boolean clearDirty) {
        frame.writeFull(byteBuf, clearDirty);
    }

    public void writeChangesToClient(RegistryFriendlyByteBuf byteBuf) {
        frame.writeChanges(byteBuf);
    }

    public void writeToClient(RegistryFriendlyByteBuf byteBuf, SyncStrategy strategy) {
        writeToClient(byteBuf, strategy, true);
    }

    /**
     * @param clearDirty only meaningful for {@link SyncStrategy#full}; the changed path always clears
     *                  because every value it writes has been consumed
     */
    public void writeToClient(RegistryFriendlyByteBuf byteBuf, SyncStrategy strategy, boolean clearDirty) {
        switch (strategy) {
            case full -> frame.writeFull(byteBuf, clearDirty);
            case changed -> frame.writeChanges(byteBuf);
        }
    }

    public void receiveFromServer(RegistryFriendlyByteBuf byteBuf) {
        frame.read(byteBuf);
    }

    public void writeToServer(RegistryFriendlyByteBuf byteBuf) {
        frame.writeReversed(byteBuf);
    }

    public void receiveFromClient(RegistryFriendlyByteBuf byteBuf) {
        frame.readReversed(byteBuf);
    }
}
