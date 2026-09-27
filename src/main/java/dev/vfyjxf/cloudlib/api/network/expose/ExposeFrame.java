package dev.vfyjxf.cloudlib.api.network.expose;

import net.minecraft.network.RegistryFriendlyByteBuf;
import org.jspecify.annotations.Nullable;

/**
 * The wire verbs of an {@link ExposeTable}: it writes the table downstream as a full frame, as the
 * changed entries, or as the changes with field-level differences preferred, and it writes and reads
 * the client-to-server direction. The same class reads a frame back into a table, which is what the
 * receiving side runs against its own table.
 * <p>
 * The format is the one {@link ExposeManagement} speaks: a leading boolean says whether the frame
 * carries every value, each entry is its {@code short} id followed by its value — preceded, on the
 * difference path and only for an entry that can produce a difference, by a boolean saying whether a
 * difference follows — and the frame ends with {@link Short#MIN_VALUE}. Reader and writer have to
 * agree on the ids, since {@link #read} rejects an id its table does not hold.
 */
public final class ExposeFrame {

    private final ExposeTable table;

    /**
     * @param table the table this frame reads from and writes into
     */
    public ExposeFrame(ExposeTable table) {
        this.table = table;
    }

    /**
     * Writes every entry holding a downstream value, whatever its change state, and marks the frame as
     * a full one.
     *
     * @param byteBuf    the buffer to write into
     * @param clearDirty whether the written entries also record their snapshots; a live flush passes
     *                   true so it does not resend them, a bootstrap write passes false and leaves
     *                   in-flight changes to the live flush
     */
    public void writeFull(RegistryFriendlyByteBuf byteBuf, boolean clearDirty) {
        byteBuf.writeBoolean(true);
        for (ExposeCommon expose : table.exposes()) {
            if (expose instanceof ReversedOnly<?, ?> || !expose.hasValue()) continue;
            byteBuf.writeShort(expose.id());
            writeExpose(expose, byteBuf);
            if (clearDirty) expose.updateSnapshot();
        }
        byteBuf.writeShort(Short.MIN_VALUE);
    }

    /**
     * Writes the entries that changed since their snapshots were recorded, each as a whole value.
     */
    public void writeChanges(RegistryFriendlyByteBuf byteBuf) {
        writeChanged(byteBuf, false);
    }

    /**
     * Writes the entries that changed since their snapshots were recorded, sending a field-level
     * difference instead of the whole value wherever the entry can produce one.
     */
    public void writeDifference(RegistryFriendlyByteBuf byteBuf) {
        writeChanged(byteBuf, true);
    }

    /**
     * Reads a downstream frame into this table's entries.
     *
     * @throws IllegalStateException if the frame names an id this table does not hold
     */
    public void read(RegistryFriendlyByteBuf byteBuf) {
        boolean sendAll = byteBuf.readBoolean();
        for (short id = byteBuf.readShort(); id != Short.MIN_VALUE; id = byteBuf.readShort()) {
            ExposeCommon expose = table.get(id);
            if (expose == null) throw new IllegalStateException("No expose found with id: " + id);
            try {
                Transcoder transcoder = (Transcoder) expose;
                if (!sendAll && expose instanceof Differential<?> differential && byteBuf.readBoolean()) {
                    differential.decodeDifference(byteBuf);
                } else {
                    transcoder.readFromServer(byteBuf);
                }
            } catch (Exception e) {
                throw new RuntimeException(
                    "Failed to read expose: (id:" + expose.id() + " name:" + expose.name() + ")",
                    e
                );
            }
        }
    }

    /**
     * Writes every entry holding a queued client-to-server value, consuming the queued value.
     */
    public void writeReversed(RegistryFriendlyByteBuf byteBuf) {
        for (ExposeCommon expose : table.exposes()) {
            if (expose instanceof Reversed<?, ?> reversed) {
                if (reversed.hasReversedData()) {
                    byteBuf.writeShort(expose.id());
                    ((ReversedTranscoder) reversed).writeToServer(byteBuf);
                }
            }
        }
        byteBuf.writeShort(Short.MIN_VALUE);
    }

    /**
     * Reads an upstream frame into this table's reversed entries.
     *
     * @throws IllegalStateException if the frame names an id this table does not hold as a reversed
     *                               channel
     */
    public void readReversed(RegistryFriendlyByteBuf byteBuf) {
        for (short id = byteBuf.readShort(); id != Short.MIN_VALUE; id = byteBuf.readShort()) {
            ExposeCommon expose = table.get(id);
            if (!(expose instanceof ReversedTranscoder transcoder))
                throw new IllegalStateException("No reversed found with id: " + id);

            try {
                transcoder.readFromClient(byteBuf);
            } catch (Exception e) {
                throw new RuntimeException("Failed to read reversed: (id:" + expose.id() + " name:" + expose + ")", e);
            }
        }
    }

    private void writeChanged(RegistryFriendlyByteBuf byteBuf, boolean difference) {
        byteBuf.writeBoolean(false);
        for (ExposeCommon expose : table.exposes()) {
            try {
                if (!expose.changed()) continue;
                byteBuf.writeShort(expose.id());
                if (difference
                        && expose instanceof Transcoder transcoder
                        && expose instanceof Differential<?> differential) {
                    writeDiff(transcoder, differential, byteBuf);
                } else {
                    writeExpose(expose, byteBuf);
                }
                expose.updateSnapshot();
            } catch (Exception e) {
                throw new RuntimeException(
                    "Failed to write expose: (id:" + expose.id() + " name:" + expose.name() + ")",
                    e
                );
            }
        }
        byteBuf.writeShort(Short.MIN_VALUE);
    }

    private static void writeExpose(ExposeCommon exposeCommon, RegistryFriendlyByteBuf byteBuf) {
        switch (exposeCommon) {
            case BasicDownstreamExpose<?> expose -> expose.writeToClient(byteBuf);
            case BasicLayerExpose<?> layerExpose -> layerExpose.writeToClient(byteBuf);
            default -> throw new IllegalStateException("Unexpected expose: " + exposeCommon);
        }
    }

    private static <D> void writeDiff(
        Transcoder transcoder,
        Differential<D> differential,
        RegistryFriendlyByteBuf byteBuf
    ) {
        @Nullable
        D difference = differential.difference().orElse(null);
        if (difference != null) {
            byteBuf.writeBoolean(true);
            differential.encodeDifference(byteBuf, difference);
        } else {
            byteBuf.writeBoolean(false);
            transcoder.writeToClient(byteBuf);
        }
    }
}
