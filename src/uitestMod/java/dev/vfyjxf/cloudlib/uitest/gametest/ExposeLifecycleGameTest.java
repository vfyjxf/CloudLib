package dev.vfyjxf.cloudlib.uitest.gametest;

import dev.vfyjxf.cloudlib.Constants;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeHost;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKinds;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeOffer;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeServer;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSubject;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.payload.ExposeOfferPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeReleasePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRequestPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRevokePayload;
import dev.vfyjxf.cloudlib.network.subscription.ExposeServerRuntime;
import dev.vfyjxf.cloudlib.test.TestRegistry;
import dev.vfyjxf.cloudlib.uitest.UiTestConstants;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;

import java.util.List;
import java.util.Set;

/**
 * The server half of the offer/request/release handshake, run against the engine the game-test
 * server drives rather than against a runtime a test built for itself.
 *
 * <p>The viewer brings the bytes a client would: an {@link ExposeRequestPayload} names the kind, the
 * locator that kind wrote and the channels it wants, and goes in through the same {@code onRequest}
 * the payload handler calls. Everything the server answers with is read back off the viewer's
 * embedded connection, so the states a client would see are the test's evidence: an offer that
 * grants, refuses or reports unknown per channel, a full frame under a generation, a revocation that
 * names the channels it took away, and a subject that a close forgot and a new request rebuilt.
 *
 * <p>The gate half of the contract needs ticks, and the game-test server provides them: a grant
 * holds while the viewer stands within the standard reach and stops holding on the tick the viewer
 * walks out of it, which is the difference between a server that decides once and one that decides
 * on every send.
 */
@GameTestHolder(UiTestConstants.modId)
public final class ExposeLifecycleGameTest {

    /** Where in the empty structure the subject block is placed. */
    private static final BlockPos at = new BlockPos(1, 1, 1);

    private static final Namespace countId = Namespace.of(Constants.namespace, "count");

    private static final Namespace labelId = Namespace.of(Constants.namespace, "label");

    private static final Namespace unknownId = Namespace.of(Constants.namespace, "not_a_channel");

    private ExposeLifecycleGameTest() {}

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSubjectIsServedOnRequestAndGivenUpOnRelease(GameTestHelper helper) {
        helper.setBlock(at, TestRegistry.testSyncedBlock.get());
        BlockPos absolute = helper.absolutePos(at);
        TestViewer viewer = TestViewer.join(helper);
        viewer.standOn(absolute);
        ServerPlayer player = viewer.player();
        ExposeSubject<BlockPos> subject = ExposeSubject.of(ExposeKinds.block(), absolute);
        ExposeServer server = ExposeServer.instance();

        if (server.watched(subject, player)) {
            helper.fail("the viewer was already being served " + subject + " before it asked");
            return;
        }

        // the client half's ask, as the payload handler would forward it
        ask(viewer, absolute, List.of(countId, unknownId));
        if (!server.watched(subject, player)) {
            helper.fail("a request for " + subject + " was not served");
            return;
        }
        ExposeOffer granted = viewer.offered(countId);
        ExposeOffer unknown = viewer.offered(unknownId);
        if (granted == null || granted.decision() != ExposeOffer.Decision.granted) {
            helper.fail("the offer answered " + granted + " for the declared channel " + countId);
            return;
        }
        if (unknown == null || unknown.decision() != ExposeOffer.Decision.unknown) {
            helper.fail("the offer answered " + unknown + " for a channel the subject never declared");
            return;
        }

        // the server's own initiative: a refresh moves the session to a new generation and re-sends
        int generation = viewer.lastGeneration();
        server.refresh(subject);
        if (viewer.lastGeneration() <= generation) {
            helper.fail("a refresh left the generation at " + viewer.lastGeneration() + ", was " + generation);
            return;
        }

        // a release forgets the viewer, and asking again is what brings the session back
        ExposeServerRuntime.instance()
                .onRelease(player, new ExposeReleasePayload(subject.kind().id(), locator(absolute, player)));
        if (server.watched(subject, player)) {
            helper.fail("a release left the viewer served " + subject);
            return;
        }
        ask(viewer, absolute, List.of(countId, labelId));
        if (!server.watched(subject, player)) {
            helper.fail("asking again after a release was not served");
            return;
        }

        // a grant covers the whole catalog, and taking one channel back leaves the rest served
        ExposeHost host = ExposeKinds.block().resolver().resolve(player, absolute);
        if (host == null) {
            helper.fail("the subject's host went away between requests");
            return;
        }
        int declared = host.catalog().bindings().size();
        server.grant(subject, player);
        ExposeOfferPayload full = viewer.lastOffer();
        if (full == null || full.offers().size() != declared || !allGranted(full)) {
            helper.fail("the server-initiative grant offered " + full + " for a catalog of " + declared);
            return;
        }
        server.revoke(subject, player, Set.of(countId));
        if (!server.watched(subject, player)) {
            helper.fail("revoking one of several granted channels dropped the viewer entirely");
            return;
        }
        ExposeRevokePayload revoked = viewer.lastRevoke();
        if (revoked == null
                || !revoked.ids().contains(countId)
                || revoked.reason() != ExposeRevokePayload.Reason.gateFailed) {
            helper.fail("the revocation named " + revoked + " instead of " + countId);
            return;
        }

        // closing forgets the subject entirely, and asking for it again starts a fresh session
        server.close(subject);
        if (server.watched(subject, player)) {
            helper.fail("closing " + subject + " left the viewer served");
            return;
        }
        ask(viewer, absolute, List.of(labelId));
        if (!server.watched(subject, player)) {
            helper.fail("a subject closed and then asked for again was never served");
            return;
        }

        // the tick the gate is read on: out of reach, the channel that is left has to go
        viewer.walkAway(1000);
        helper.runAfterDelay(3, () -> {
            if (server.watched(subject, player)) {
                helper.fail("the viewer kept a channel the standard reach no longer allows");
                return;
            }
            ExposeRevokePayload dropped = viewer.lastRevoke();
            if (dropped == null
                    || !dropped.ids().contains(labelId)
                    || dropped.reason() != ExposeRevokePayload.Reason.gateFailed) {
                helper.fail("a gate that stopped holding revoked " + dropped + " instead of " + labelId);
                return;
            }
            helper.succeed();
        });
    }

    /**
     * Sends a request for the named channels the way the client half would: the kind id next to the
     * locator bytes that kind writes.
     */
    private static void ask(TestViewer viewer, BlockPos subject, List<Namespace> wanted) {
        ExposeServerRuntime.instance().onRequest(
            viewer.player(),
            new ExposeRequestPayload(ExposeKinds.block().id(), locator(subject, viewer.player()), 1, wanted)
        );
    }

    private static byte[] locator(BlockPos subject, ServerPlayer viewer) {
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(
            Unpooled.buffer(),
            viewer.registryAccess(),
            ConnectionType.OTHER
        );
        ExposeKinds.block().locatorCodec().encode(buffer, subject);
        byte[] bytes = new byte[buffer.readableBytes()];
        buffer.readBytes(bytes);
        return bytes;
    }

    private static boolean allGranted(ExposeOfferPayload offer) {
        for (ExposeOffer entry : offer.offers()) {
            if (entry.decision() != ExposeOffer.Decision.granted) return false;
        }
        return true;
    }
}
