package dev.vfyjxf.cloudlib.api.network.expose;

import dev.vfyjxf.cloudlib.api.data.CheckStrategy;
import dev.vfyjxf.cloudlib.api.data.snapshot.Snapshot;
import dev.vfyjxf.cloudlib.api.network.FlowDecoder;
import dev.vfyjxf.cloudlib.util.Checks;
import org.eclipse.collections.api.map.primitive.MutableShortObjectMap;
import org.eclipse.collections.impl.map.mutable.primitive.ShortObjectHashMap;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;

/**
 * The id registry and snapshot bookkeeping of an expose stream. The table hands out ids
 * ({@link #nextId()}), registers exposes under them, looks them up by id, reports whether anything is
 * due to either side ({@link #anyToClient()}, {@link #anyToServer()}) and advances their recorded
 * snapshots ({@link #updateSnapshotState()}, {@link #forceUpdateSnapshotState()}). The wire format
 * itself lives in {@link ExposeFrame}, which reads the table through {@link #exposes()}.
 * <p>
 * {@link #subTable(Iterable)} derives a further table over the same values with snapshots of its
 * own, which is how several observers each compute their own delta from one shared value source: a
 * flush of a derived table never consumes another table's change. Use a derived table when the same
 * exposes have to be sent to more than one destination; {@link ExposeManagement} remains the
 * single-destination facade.
 */
public final class ExposeTable {

    private final MutableShortObjectMap<ExposeCommon> exposes = new ShortObjectHashMap<>();
    private final AtomicInteger currentId = new AtomicInteger(0);

    /**
     * @return the next id, counting up from zero and never reusing one
     */
    public short nextId() {
        return (short) currentId.getAndIncrement();
    }

    /**
     * @param expose the expose to register under {@link ExposeCommon#id()}
     * @param <T>    the expose type
     * @return the registered expose
     * @throws IllegalArgumentException if another expose already owns that id
     */
    public <T extends ExposeCommon> T registerExpose(T expose) {
        Checks.checkNotNull(expose, "expose");
        return register(expose, "Expose");
    }

    /**
     * @param reversed the reversed-only channel to register under {@link ExposeCommon#id()}
     * @param <T>      the reversed type
     * @return the registered channel
     * @throws IllegalArgumentException if another expose already owns that id
     */
    public <T extends ReversedOnly<?, ?>> T registerReversed(T reversed) {
        Checks.checkNotNull(reversed, "reversed");
        register((ExposeCommon) reversed, "Reversed");
        return reversed;
    }

    /**
     * @param id the id to look up
     * @return the expose registered under {@code id}, or null when the table holds none
     */
    public @Nullable ExposeCommon get(short id) {
        return exposes.get(id);
    }

    /**
     * @return whether the table holds any expose at all
     */
    public boolean hasExpose() {
        return !exposes.isEmpty();
    }

    /**
     * @return whether a client-bound value is due from this table
     */
    public boolean anyToClient() {
        return exposes.anySatisfy(ExposeCommon::changed);
    }

    /**
     * @return whether a server-bound value is queued in this table
     */
    public boolean anyToServer() {
        return exposes.selectInstancesOf(Reversed.class).anySatisfy(Reversed::hasReversedData);
    }

    /**
     * Records the current value of every entry, marking it as sent.
     */
    public void updateSnapshotState() {
        for (ExposeCommon expose : exposes) {
            expose.updateSnapshot();
        }
    }

    /**
     * Records the current value of every entry without comparing it first, which is how a table is
     * seeded before its first frame.
     */
    public void forceUpdateSnapshotState() {
        for (ExposeCommon expose : exposes) {
            expose.forceUpdateSnapshot();
        }
    }

    /**
     * @param id the entry to drop; an unknown id is ignored
     */
    public void remove(short id) {
        exposes.removeKey(id);
    }

    /**
     * Drops every entry. Ids already handed out by {@link #nextId()} are not recycled.
     */
    public void clear() {
        exposes.clear();
    }

    /**
     * @return the registered exposes, in the order {@link ExposeFrame} writes them
     */
    public Iterable<ExposeCommon> exposes() {
        return exposes;
    }

    /**
     * Derives a table over the given sources, numbering the derived entries 0..n-1 in iteration
     * order. A derived entry shares its source's value and codec but keeps its own snapshot, so it
     * detects changes for its own table only.
     *
     * @param exposes the sources, in the order their derived ids are assigned
     * @return a new table holding one derived entry per source
     */
    public ExposeTable subTable(Iterable<? extends ExposeCommon> exposes) {
        return subTable(exposes, i -> (short) i);
    }

    /**
     * Derives a table over the given sources. The source at index {@code i} becomes the entry with
     * the id {@code idOf.apply(i)}, so the derived ids need not be the positions of the sources in
     * the original table.
     * <p>
     * A derived entry shares its source's value and codec but keeps its own snapshot, so flushing one
     * derived table never consumes another derived table's change or the source's own. The derived
     * snapshot compares by identity, so a source that hands out a fresh instance per read reports a
     * change even when the values are equal. A {@link ReversedOnly} source holds no downstream value
     * and is skipped. A derived table is meant to be written from: its {@link LayerExpose} entries
     * carry no decoder, so reading one back is unsupported.
     *
     * @param exposes the sources, in the order {@code idOf} is applied
     * @param idOf    the derived id for the source at the given index
     * @return a new table holding one derived entry per source
     * @throws IllegalArgumentException if two sources derive the same id
     */
    public ExposeTable subTable(Iterable<? extends ExposeCommon> exposes, IntFunction<Short> idOf) {
        ExposeTable derived = new ExposeTable();
        int index = 0;
        for (ExposeCommon source : exposes) {
            short id = idOf.apply(index++);
            if (source instanceof ReversedOnly<?, ?>) {
                continue;
            } else if (source instanceof Expose<?> expose) {
                derived.registerExpose(fork(expose, id));
            } else if (source instanceof LayerExpose<?> layer) {
                derived.registerExpose(fork(layer, id));
            } else {
                throw new IllegalStateException("Unexpected expose: " + source);
            }
        }
        return derived;
    }

    private <T extends ExposeCommon> T register(T expose, String kind) {
        if (exposes.containsKey(expose.id())) {
            throw new IllegalArgumentException(kind + " with id " + expose.id() + " already exists");
        }
        exposes.put(expose.id(), expose);
        return expose;
    }

    private static <T> Expose<T> fork(Expose<T> source, short id) {
        if (!(source instanceof BasicDownstreamExpose<T> downstream)) {
            throw new IllegalArgumentException("Cannot derive an expose from: " + source);
        }
        return Expose.create(
            source.name(),
            id,
            Snapshot.mutableRefOf(CheckStrategy.identity()),
            source::current,
            downstream.encoder,
            downstream.decoder
        );
    }

    private static <E> LayerExpose<E> fork(LayerExpose<E> source, short id) {
        if (!(source instanceof BasicLayerExpose<E> layer)) {
            throw new IllegalArgumentException("Cannot derive a layer expose from: " + source);
        }
        BasicLayerExpose.LayerSnapshot<Object> snapshot = layer.layerSnapshot();
        return LayerExpose.create(
            source.name(),
            id,
            Snapshot.mutableRefOf(CheckStrategy.identity()),
            snapshot.valueSupplier(),
            snapshot.encoder(),
            unreadableDecoder()
        );
    }

    private static <E> FlowDecoder<E> unreadableDecoder() {
        return byteBuf -> {
            throw new UnsupportedOperationException("A derived layer entry can't be read from a stream");
        };
    }
}
