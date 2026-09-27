package dev.vfyjxf.cloudlib.blockentity;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-dimension accumulator of the block entities that changed this tick. A changed delegate is
 * recorded here by {@link BlockEntitySync}, and the level-tick-end listener
 * ({@code LevelTickEvent.Post}) calls {@link #flush}.
 * <p>
 * The flush consumes what was recorded and sends nothing: the merged packet this used to put on the
 * wire for every player of the dimension is gone, and a viewer is served by the subscription layer,
 * which sends each viewer the channels that viewer asked for. The vanilla bootstrap keeps its own
 * path through {@link BlockEntitySync#writeUpdateData}.
 */
public final class BlockEntitySyncBatcher {

    private static final ConcurrentHashMap<ResourceKey<Level>, BlockEntitySyncBatcher> batchers = new ConcurrentHashMap<>();

    private final Set<BlockEntitySync> dirty = ConcurrentHashMap.newKeySet();

    public static BlockEntitySyncBatcher get(Level level) {
        return batchers.computeIfAbsent(level.dimension(), k -> new BlockEntitySyncBatcher());
    }

    void markDirty(BlockEntitySync sync) {
        dirty.add(sync);
    }

    /**
     * Consumes this dimension's recorded changes: each delegate records the values it holds now, so
     * the next tick records only what changes again.
     *
     * @param level the level whose changes to consume
     */
    public void flush(ServerLevel level) {
        if (dirty.isEmpty()) return;
        for (BlockEntitySync sync : dirty) sync.consumeChanges();
        dirty.clear();
    }
}
