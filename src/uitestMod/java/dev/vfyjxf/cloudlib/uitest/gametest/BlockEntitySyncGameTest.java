package dev.vfyjxf.cloudlib.uitest.gametest;

import dev.vfyjxf.cloudlib.Constants;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeHost;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKinds;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeServer;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSubject;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.test.TestRegistry;
import dev.vfyjxf.cloudlib.test.sync.SyncedTestBlockEntity;
import dev.vfyjxf.cloudlib.uitest.UiTestConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The library's block-entity sync, driven end to end on the game-test server: a real block entity
 * stands in the level, a real viewer is granted its channels through the engine the server itself
 * ticks, and a change made server-side has to arrive as a value whose codec wrote it.
 *
 * <p>Nothing here is simulated. The engine is the one CloudLib installs, the level tick that flushes
 * it is the server's own, and the frames are read back through the channels' codecs, so a pass says
 * the whole path — host catalog, gates, index assignment, frame format — held on a dedicated server
 * with no client in the process. The bootstrap shape of the same sync is checked next to it: the
 * update tag the vanilla chunk path carries is written by one block entity and read back into
 * another, which is the codec round trip a viewer that never subscribed still receives.
 */
@GameTestHolder(UiTestConstants.modId)
public final class BlockEntitySyncGameTest {

    /** Where in the empty structure the block is placed. */
    private static final BlockPos at = new BlockPos(1, 1, 1);

    /** The value the server sets, and the label that travels with it. */
    private static final int sentCount = 7;

    private static final String sentLabel = "gametest";

    private static final Namespace countId = Namespace.of(Constants.namespace, "count");

    private static final Namespace labelId = Namespace.of(Constants.namespace, "label");

    private BlockEntitySyncGameTest() {}

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSyncedBlockEntityServesItsChangedStateToAViewer(GameTestHelper helper) {
        helper.setBlock(at, TestRegistry.testSyncedBlock.get());
        SyncedTestBlockEntity blockEntity = helper.getBlockEntity(at);
        BlockPos absolute = helper.absolutePos(at);
        // the block's own ticker counts up once a second while it is active; the test measures what
        // the server wrote, so it takes that out of the way first
        blockEntity.active().set(false);

        // the plainest server-side invariant first: the placed entity is a subscription host, and
        // the standard block kind resolves the position it stands on to that host while it is alive
        TestViewer viewer = TestViewer.join(helper);
        viewer.standOn(absolute);
        ExposeSubject<BlockPos> subject = ExposeSubject.of(ExposeKinds.block(), absolute);
        ExposeHost host = ExposeKinds.block().resolver().resolve(viewer.player(), absolute);
        if (host == null) {
            helper.fail("the block kind resolved no host for the synced test block at " + absolute);
            return;
        }
        if (!host.alive()) {
            helper.fail("the placed synced test block reported a host that is not alive");
            return;
        }
        if (!host.subject().equals(subject)) {
            helper.fail("the host serves " + host.subject() + " instead of " + subject);
            return;
        }

        // what the host declares is what the block entity registered through useSynced: one channel
        // per schema field, in the library's namespace
        Map<Namespace, ExposeChannel<?>> codecs = new LinkedHashMap<>();
        for (ExposeBinding<?> binding : host.catalog().bindings()) {
            if (binding.channel() instanceof ExposeChannel<?> plain) codecs.put(plain.id(), plain);
        }
        if (!codecs.containsKey(countId) || !codecs.containsKey(labelId)) {
            helper.fail("the placed block entity declares " + codecs.keySet() + ", not " + countId + " and " + labelId);
            return;
        }

        // a viewer asks for the whole subject the way the server's own initiative does, and is served
        ExposeServer server = ExposeServer.instance();
        server.grant(subject, viewer.player());
        if (!server.watched(subject, viewer.player())) {
            helper.fail("granting " + subject + " left the viewer unserved");
            return;
        }

        TestViewer.ClientTable served = viewer.openTable(codecs);
        if (served == null) {
            helper.fail("the server served the subject without ever offering its channels");
            return;
        }
        Integer servedCount = countOf(served.value(countId));
        Integer heldCount = blockEntity.count().get();
        if (servedCount == null || !servedCount.equals(heldCount)) {
            helper.fail("the viewer was served count " + servedCount + " while the block holds " + heldCount);
            return;
        }

        // the tick the change has to cross: the batcher records the changed handle, the level's own
        // tick flushes it, and the subscription layer writes the delta to this viewer
        int framesBefore = viewer.values().size();
        blockEntity.count().set(sentCount);
        blockEntity.label().set(sentLabel);

        helper.runAfterDelay(5, () -> {
            if (viewer.values().size() <= framesBefore) {
                helper.fail(
                    "no value frame followed a server-side change to the synced block entity - "
                            + "changed handle, batcher, or the tick that flushes them did not hold"
                );
                return;
            }
            TestViewer.ClientTable updated = viewer.openTable(codecs);
            if (updated == null) {
                helper.fail("the viewer's channels went away between frames");
                return;
            }
            Integer count = countOf(updated.value(countId));
            if (count == null || count != sentCount) {
                helper.fail("the delta frame carried count " + count + " instead of " + sentCount);
                return;
            }
            if (!sentLabel.equals(updated.value(labelId))) {
                helper.fail("the delta frame carried label " + updated.value(labelId) + " instead of " + sentLabel);
                return;
            }
            checkUpdateTagRoundTrip(helper, blockEntity, absolute);
        });
    }

    /**
     * The other shape of the same sync: the state one block entity writes into the update tag has to
     * read back into a second block entity of the same type through the same codecs.
     */
    private static void checkUpdateTagRoundTrip(
        GameTestHelper helper,
        SyncedTestBlockEntity source,
        BlockPos absolute
    ) {
        CompoundTag tag = new CompoundTag();
        source.sync().writeUpdateData(tag, helper.getLevel().registryAccess());
        SyncedTestBlockEntity restored = new SyncedTestBlockEntity(absolute, source.getBlockState());
        if (!restored.sync().readUpdateData(tag, helper.getLevel().registryAccess())) {
            helper.fail("the block entity's synced state did not survive the update tag it wrote");
            return;
        }
        Integer count = restored.count().get();
        if (count == null || count != sentCount) {
            helper.fail("the update tag carried count " + count + " instead of " + sentCount);
            return;
        }
        if (!sentLabel.equals(restored.label().get())) {
            helper.fail("the update tag carried label " + restored.label().get() + " instead of " + sentLabel);
            return;
        }
        List<?> items = restored.items().get();
        if (items == null || !items.isEmpty()) {
            helper.fail("the update tag carried items " + items + " instead of the empty list the block holds");
            return;
        }
        if (!Boolean.FALSE.equals(restored.active().get())) {
            helper.fail("the update tag carried active " + restored.active().get() + " instead of false");
            return;
        }
        helper.succeed();
    }

    /**
     * @param value a value read back from a frame
     * @return that value as an integer, or null when it is anything else
     */
    private static @Nullable Integer countOf(@Nullable Object value) {
        return value instanceof Integer number ? number : null;
    }
}
