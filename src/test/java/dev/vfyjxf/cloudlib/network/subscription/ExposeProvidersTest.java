package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannelSpec;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeLayerChannel;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeScope;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeScopes;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeSource;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeDeliveries;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeGates;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKinds;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeLayerBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeOffer;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSubject;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.SubscriptionTestSupport;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The world-level declarations of the block kind: a provider that answers serves its channel, one
 * that answers nothing keeps the channel out of the catalog, and a declaration that is wrong fails
 * rather than being kept quietly.
 */
@ExtendWith(EphemeralTestServerProvider.class)
class ExposeProvidersTest {

    @BeforeEach
    void forgetDeclarations() {
        ExposeProviders.reset();
    }

    @Test
    void aProviderThatSuppliesNothingKeepsItsChannelOutOfTheCatalog(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        ExposeProviders.register(
            ExposeKinds.block(),
            ExposeProviders.provider(Namespace.of("cloudlib-test", "furnace")).channel(progress)
                    .gate(ExposeGates.always()).supply((level, pos, state, blockEntity) -> null).build()
        );
        BlockPos pos = SubjectTestSupport.ownSpot(scene.level);
        SubjectTestSupport.placeBlock(server, scene.level, pos, Blocks.STONE.defaultBlockState());
        ServerPlayer alice = scene.viewer();

        request(server, scene, alice, pos, progress.id());

        assertEquals(List.of(ExposeOffer.unknown(progress.id())), scene.outbox.lastOffer(alice).offers());
    }

    @Test
    void aProviderThatSuppliesAValueServesIt(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> progress = scene.channel("progress");
        ExposeProviders.register(
            ExposeKinds.block(),
            ExposeProviders.provider(Namespace.of("cloudlib-test", "furnace")).channel(progress)
                    .gate(ExposeGates.always()).supply((level, pos, state, blockEntity) -> 42).build()
        );
        BlockPos pos = SubjectTestSupport.ownSpot(scene.level);
        SubjectTestSupport.placeBlock(server, scene.level, pos, Blocks.FURNACE.defaultBlockState());
        ServerPlayer alice = scene.viewer();

        request(server, scene, alice, pos, progress.id());

        assertEquals(List.of(ExposeOffer.granted(progress.id(), 0)), scene.outbox.lastOffer(alice).offers());
        assertEquals(42, SubjectTestSupport.value(SubjectTestSupport.readValues(scene, alice, progress, 0)));
    }

    @Test
    void aProviderCanDeclareALayerChannelAndServesIt(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeLayerChannel<String, Integer> banner = scene.layerChannel("banner", RuntimeTestSupport.textLengthCodec);
        ExposeProviders.register(
            ExposeKinds.block(),
            ExposeProviders.provider(Namespace.of("cloudlib-test", "layer_furnace")).channel(banner)
                    .gate(ExposeGates.always()).supply((level, pos, state, blockEntity) -> "cloudsmith").build()
        );
        BlockPos pos = SubjectTestSupport.ownSpot(scene.level);
        SubjectTestSupport.placeBlock(server, scene.level, pos, Blocks.FURNACE.defaultBlockState());
        ServerPlayer alice = scene.viewer();
        ExposeSubject<BlockPos> subject = ExposeSubject.of(ExposeKinds.block(), pos);
        ExposeLayerBinding<String, Integer> declaration = RuntimeTestSupport
                .layerBinding(banner, () -> null, ExposeGates.always(), ExposeDeliveries.onRequest());

        ExposeScope scope = ExposeScopes.open(
            subject,
            Map.<ExposeChannelSpec, ExposeSource<?>>of(banner, new ExposeSource.Served<>(declaration)),
            scene.clientRuntime::subscribe
        );
        scene.pump(alice);

        assertEquals(
            Integer.valueOf(10),
            scope.handle(banner).get(),
            "the block's reading arrives in its decoded form"
        );
        scope.close();
    }

    @Test
    void aProviderServesOnlyTheBlocksItsExtractorAnswersFor(MinecraftServer server) {
        RuntimeTestSupport scene = RuntimeTestSupport.of(server);
        ExposeChannel<Integer> contents = scene.channel("contents");
        ExposeProviders.register(
            ExposeKinds.block(),
            ExposeProviders.provider(Namespace.of("cloudlib-test", "chest")).channel(contents)
                    .gate(ExposeGates.always())
                    .supply((level, pos, state, blockEntity) -> state.is(Blocks.CHEST) ? 7 : null).build()
        );
        BlockPos chest = SubjectTestSupport.ownSpot(scene.level);
        BlockPos stone = SubjectTestSupport.ownSpot(scene.level);
        SubjectTestSupport.placeBlock(server, scene.level, chest, Blocks.CHEST.defaultBlockState());
        SubjectTestSupport.placeBlock(server, scene.level, stone, Blocks.STONE.defaultBlockState());
        ServerPlayer alice = scene.viewer();

        request(server, scene, alice, chest, contents.id());
        assertEquals(List.of(ExposeOffer.granted(contents.id(), 0)), scene.outbox.lastOffer(alice).offers());
        assertEquals(7, SubjectTestSupport.value(SubjectTestSupport.readValues(scene, alice, contents, 0)));

        request(server, scene, alice, stone, contents.id());
        assertEquals(List.of(ExposeOffer.unknown(contents.id())), scene.outbox.lastOffer(alice).offers());
    }

    @Test
    void declaringOneProviderIdTwiceIsRejected(MinecraftServer server) {
        Namespace id = Namespace.of("cloudlib-test", "twice");
        ExposeProviders.register(
            ExposeKinds.block(),
            ExposeProviders.provider(id).channel(SubjectTestSupport.channel("first"))
                    .supply((level, pos, state, be) -> 1).build()
        );

        assertThrows(
            IllegalArgumentException.class,
            () -> ExposeProviders.register(
                ExposeKinds.block(),
                ExposeProviders.provider(id).channel(SubjectTestSupport.channel("second"))
                        .supply((level, pos, state, be) -> 2).build()
            )
        );
    }

    @Test
    void aDeclarationWithoutAnExtractorIsRejected(MinecraftServer server) {
        ExposeProviders.Declarations declaration = ExposeProviders
                .provider(Namespace.of("cloudlib-test", "incomplete"));
        ExposeProviders.Builder<Integer> builder = declaration.channel(SubjectTestSupport.channel("incomplete"));

        assertThrows(IllegalStateException.class, builder::build);
    }

    private static void request(
        MinecraftServer server,
        RuntimeTestSupport scene,
        ServerPlayer viewer,
        BlockPos pos,
        Namespace channel
    ) {
        var payload = SubjectTestSupport.request(viewer, ExposeKinds.block(), pos, List.of(channel));
        SubscriptionTestSupport.onServerThread(server, () -> scene.runtime.onRequest(viewer, payload));
    }
}
