package dev.vfyjxf.cloudlib.network.payload;

import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeOffer;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The wire format of the five handshake payloads: every field of every payload survives a round
 * trip, since the locator travels as bytes only the sending side's kind can read back.
 */
class ExposePayloadsTest {

    private static final Namespace blockKind = Namespace.of("cloudlib", "block");
    private static final byte[] locator = {4, 0, 0, 1, 16, 64};

    @BeforeAll
    static void bootItems() {
        Bootstrap.bootStrap();
    }

    private static RegistryFriendlyByteBuf buffer() {
        return new RegistryFriendlyByteBuf(
            new FriendlyByteBuf(Unpooled.buffer()),
            RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)
        );
    }

    @Test
    void requestRoundTripsTheKindTheLocatorAndTheWantedIds() {
        List<Namespace> wanted = List.of(Namespace.of("nimbus", "progress"), Namespace.of("nimbus", "stores"));
        ExposeRequestPayload original = new ExposeRequestPayload(blockKind, locator, 7, wanted);
        RegistryFriendlyByteBuf buf = buffer();
        ExposeRequestPayload.info.streamCodec().encode(buf, original);
        ExposeRequestPayload decoded = ExposeRequestPayload.info.streamCodec().decode(buf);

        assertEquals(blockKind, decoded.kindId());
        assertArrayEquals(locator, decoded.locator());
        assertEquals(7, decoded.requestId());
        assertEquals(wanted, decoded.wanted());
    }

    @Test
    void offerRoundTripsEveryDecision() {
        List<ExposeOffer> offers = List.of(
            ExposeOffer.granted(Namespace.of("nimbus", "progress"), 0),
            ExposeOffer.refused(Namespace.of("nimbus", "stores")),
            ExposeOffer.unknown(Namespace.of("nimbus", "identity"))
        );
        ExposeOfferPayload original = new ExposeOfferPayload(blockKind, locator, 7, 3, offers);
        RegistryFriendlyByteBuf buf = buffer();
        ExposeOfferPayload.info.streamCodec().encode(buf, original);
        ExposeOfferPayload decoded = ExposeOfferPayload.info.streamCodec().decode(buf);

        assertEquals(blockKind, decoded.kindId());
        assertArrayEquals(locator, decoded.locator());
        assertEquals(7, decoded.requestId());
        assertEquals(3, decoded.generation());
        assertEquals(offers, decoded.offers());
    }

    @Test
    void valuesRoundTripTheEntriesAndTheirFrames() {
        ExposeValuesPayload original = new ExposeValuesPayload(
            List.of(
                new ExposeValuesPayload.Entry(blockKind, locator, 3, new byte[]{1, 2, 3}),
                new ExposeValuesPayload.Entry(Namespace.of("cloudlib", "entity"), new byte[]{9}, 4, new byte[]{})
            )
        );
        RegistryFriendlyByteBuf buf = buffer();
        ExposeValuesPayload.info.streamCodec().encode(buf, original);
        ExposeValuesPayload decoded = ExposeValuesPayload.info.streamCodec().decode(buf);

        assertEquals(2, decoded.entries().size());
        ExposeValuesPayload.Entry first = decoded.entries().get(0);
        assertEquals(blockKind, first.kindId());
        assertArrayEquals(locator, first.locator());
        assertEquals(3, first.generation());
        assertArrayEquals(new byte[]{1, 2, 3}, first.frame());
        ExposeValuesPayload.Entry second = decoded.entries().get(1);
        assertEquals(Namespace.of("cloudlib", "entity"), second.kindId());
        assertEquals(4, second.generation());
        assertArrayEquals(new byte[]{}, second.frame());
    }

    @Test
    void revokeRoundTripsTheIdsAndTheReason() {
        List<Namespace> ids = List.of(Namespace.of("nimbus", "progress"));
        ExposeRevokePayload original = new ExposeRevokePayload(
            blockKind,
            locator,
            3,
            ids,
            ExposeRevokePayload.Reason.unloaded
        );
        RegistryFriendlyByteBuf buf = buffer();
        ExposeRevokePayload.info.streamCodec().encode(buf, original);
        ExposeRevokePayload decoded = ExposeRevokePayload.info.streamCodec().decode(buf);

        assertEquals(blockKind, decoded.kindId());
        assertArrayEquals(locator, decoded.locator());
        assertEquals(3, decoded.generation());
        assertEquals(ids, decoded.ids());
        assertEquals(ExposeRevokePayload.Reason.unloaded, decoded.reason());
    }

    @Test
    void revokeRoundTripsEveryReason() {
        for (ExposeRevokePayload.Reason reason : ExposeRevokePayload.Reason.values()) {
            ExposeRevokePayload original = new ExposeRevokePayload(blockKind, locator, 1, List.of(), reason);
            RegistryFriendlyByteBuf buf = buffer();
            ExposeRevokePayload.info.streamCodec().encode(buf, original);
            ExposeRevokePayload decoded = ExposeRevokePayload.info.streamCodec().decode(buf);
            assertEquals(reason, decoded.reason());
            assertTrue(decoded.ids().isEmpty());
        }
    }

    @Test
    void releaseRoundTripsTheKindAndTheLocator() {
        ExposeReleasePayload original = new ExposeReleasePayload(blockKind, locator);
        RegistryFriendlyByteBuf buf = buffer();
        ExposeReleasePayload.info.streamCodec().encode(buf, original);
        ExposeReleasePayload decoded = ExposeReleasePayload.info.streamCodec().decode(buf);

        assertEquals(blockKind, decoded.kindId());
        assertArrayEquals(locator, decoded.locator());
    }
}
