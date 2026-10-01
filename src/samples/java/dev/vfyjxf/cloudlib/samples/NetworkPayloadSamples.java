package dev.vfyjxf.cloudlib.samples;

import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannelRegistry;
import dev.vfyjxf.cloudlib.api.data.handle.Handle;
import dev.vfyjxf.cloudlib.api.network.FlowDecoder;
import dev.vfyjxf.cloudlib.api.network.FlowEncoder;
import dev.vfyjxf.cloudlib.api.network.FlowHandler;
import dev.vfyjxf.cloudlib.api.network.UnaryFlowHandler;
import dev.vfyjxf.cloudlib.api.network.expose.Expose;
import dev.vfyjxf.cloudlib.api.network.expose.ExposeFrame;
import dev.vfyjxf.cloudlib.api.network.expose.ExposeTable;
import dev.vfyjxf.cloudlib.api.network.expose.UnaryReversed;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeCatalog;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeChannelBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeDeliveries;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeGate;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeGates;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeHost;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeHostSupplier;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKind;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKindRegistry;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKinds;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSubject;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeViewers;
import dev.vfyjxf.cloudlib.api.network.payload.ClientPayloadInfo;
import dev.vfyjxf.cloudlib.api.network.payload.ClientboundPayload;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Knowledge-base samples for 07-network-payloads.md: the codec adapters, the payload registration
 * shape and the expose frame's wire verbs.
 */
public final class NetworkPayloadSamples {

    private static final double reach = 16.0;

    private NetworkPayloadSamples() {}

    // region codec

    /**
     * 07-network-payloads: codec adapters — one codec reused both ways, or the two halves promoted
     * from FriendlyByteBuf codecs and bridged into one asymmetric handler.
     */
    public static void codecAdapters(RegistryFriendlyByteBuf buffer) {
        UnaryFlowHandler<Integer> unary = UnaryFlowHandler.codecOf(ByteBufCodecs.VAR_INT);
        FlowEncoder<Integer> encoder = FlowEncoder.of(ByteBufCodecs.VAR_INT);
        FlowDecoder<Integer> decoder = FlowDecoder.of(ByteBufCodecs.VAR_INT);
        FlowHandler<Integer, String> layer = new FlowHandler<>() {
            @Override
            public void encode(RegistryFriendlyByteBuf target, Integer value) {
                encoder.encode(target, value);
            }

            @Override
            public String decode(RegistryFriendlyByteBuf target) {
                return Integer.toString(decoder.decode(target));
            }
        };
        unary.encode(buffer, 1);
        buffer.writeVarInt(unary.decode(buffer));
        layer.encode(buffer, 2);
        buffer.writeUtf(layer.decode(buffer));
    }

    // endregion

    // region payload

    /**
     * 07-network-payloads: the payload shape — a record whose public static final info is the single
     * source of its id, codec and handler, and whose type method hands that id back.
     */
    public static ClientPayloadInfo<PingPayload> payloadInfoShape() {
        return PingPayload.info;
    }

    /** A minimal clientbound payload: shape only, no business logic in handle. */
    public record PingPayload(int nonce) implements ClientboundPayload {

        public static final StreamCodec<RegistryFriendlyByteBuf, PingPayload> streamCodec = StreamCodec
                .ofMember(PingPayload::encode, PingPayload::decode);

        public static final ClientPayloadInfo<PingPayload> info = ClientPayloadInfo
                .create(streamCodec, ResourceLocation.fromNamespaceAndPath("examplemod", "ping"));

        private void encode(RegistryFriendlyByteBuf buffer) {
            buffer.writeVarInt(nonce);
        }

        private static PingPayload decode(RegistryFriendlyByteBuf buffer) {
            return new PingPayload(buffer.readVarInt());
        }

        @Override
        public CustomPacketPayload.Type<PingPayload> type() {
            return info.type();
        }

        @Override
        public void handle(IPayloadContext context, Player player) {
            // Entry checks and delegation live here; the wire contract is that type returns the info's own type.
        }
    }

    // endregion

    // region expose frames

    /**
     * 07-network-payloads: the expose wire verbs — write a full downstream frame, read it into a
     * peer table under the same id, then queue a reversed value and flush it upstream.
     */
    public static Handle<Integer> exposeFrameRoundTrip(RegistryFriendlyByteBuf buffer) {
        UnaryFlowHandler<Integer> codec = UnaryFlowHandler.codecOf(ByteBufCodecs.VAR_INT);

        ExposeTable sender = new ExposeTable();
        sender.registerExpose(Expose.create("hp", sender.nextId(), Handle.of(7), codec));
        ExposeFrame senderFrame = new ExposeFrame(sender);
        senderFrame.writeFull(buffer, true);

        ExposeTable receiver = new ExposeTable();
        Handle<Integer> mirror = Handle.of();
        Expose<Integer> received = receiver.registerExpose(Expose.create("hp", receiver.nextId(), mirror, codec));
        received.whenReceive(mirror::apply);
        new ExposeFrame(receiver).read(buffer);

        UnaryReversed<Integer> action = sender.registerReversed(UnaryReversed.create("action", sender.nextId(), codec));
        action.sendToServer(3);
        senderFrame.writeReversed(buffer);
        return mirror;
    }

    // endregion

    // region subscription declarations

    /**
     * 07-network-payloads: what a server declares for one subject — the channel, the value supplier,
     * the gate a viewer must pass and the delivery that decides when it is sent.
     */
    public static ExposeCatalog catalogAndBindings() {
        ExposeChannel<Integer> progress = ExposeChannelRegistry.register(
            ExposeChannel.of(Namespace.of("examplemod", "progress"), UnaryFlowHandler.codecOf(ByteBufCodecs.VAR_INT))
        );
        ExposeGate nearby = ExposeGates.and(ExposeGates.within(reach), ExposeGates.loaded());
        return ExposeCatalog.builder()
                .bind(new ExposeChannelBinding<>(progress, () -> 7, nearby, ExposeDeliveries.onRequest())).build();
    }

    /**
     * 07-network-payloads: a custom kind — only its id and the locator bytes the kind itself writes
     * travel, the codec stays out of the payloads, the resolver runs server-side, and a kind nobody
     * registered is answered as an unknown subject.
     */
    public static ExposeKind<Integer> customKindDeclared() {
        StreamCodec<RegistryFriendlyByteBuf, Integer> locatorCodec = StreamCodec
                .of((buffer, id) -> buffer.writeVarInt(id), buffer -> buffer.readVarInt());
        return ExposeKindRegistry.register(
            ExposeKind.of(Namespace.of("examplemod", "mob"), locatorCodec, (viewer, id) -> null, ExposeGates.always())
        );
    }

    /**
     * 07-network-payloads: the host a block entity or a menu composes and the candidate viewers a
     * server-initiative send starts from — a kind's resolver asks the locator for the host, and the
     * candidate set is the coarse half of "who may see this" before a gate narrows it.
     */
    public static ExposeHost hostAndViewers(ServerLevel level, BlockPos pos) {
        ExposeHostSupplier supplier = () -> new ExposeHost() {
            private final ExposeCatalog catalog = ExposeCatalog.builder().build();

            @Override
            public ExposeSubject<?> subject() {
                return ExposeSubject.of(ExposeKinds.block(), pos);
            }

            @Override
            public ExposeCatalog catalog() {
                return catalog;
            }

            @Override
            public boolean alive() {
                return true;
            }
        };
        ExposeViewers.sameDimension(level);
        ExposeViewers.trackingChunk(level, new ChunkPos(pos));
        ExposeViewers.within(level, Vec3.atCenterOf(pos), reach);
        return supplier.host();
    }

    // endregion
}
