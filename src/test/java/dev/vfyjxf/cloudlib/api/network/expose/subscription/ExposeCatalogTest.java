package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.network.UnaryFlowHandler;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The catalog a subject declares, the registry the kinds are declared into, and the decision an
 * offer carries.
 */
class ExposeCatalogTest {

    @Test
    void catalogKeepsTheDeclarationOrderAndLooksAChannelUpById() {
        ExposeChannelBinding<BlockPos> first = binding("first");
        ExposeChannelBinding<BlockPos> second = binding("second");
        ExposeCatalog catalog = ExposeCatalog.builder().bind(first).bind(second).build();

        assertEquals(List.of(first, second), catalog.bindings());
        assertSame(second, catalog.get(Namespace.of("cloudlib", "second")));
        assertNull(catalog.get(Namespace.of("cloudlib", "absent")));
        assertFalse(catalog.isEmpty());
        assertTrue(ExposeCatalog.builder().build().isEmpty());
    }

    @Test
    void catalogRefusesTwoDeclarationsOfOneChannel() {
        ExposeCatalog.Builder builder = ExposeCatalog.builder().bind(binding("first"));

        assertThrows(IllegalArgumentException.class, () -> builder.bind(binding("first")));
    }

    @Test
    void kindRegistryHandsBackTheDeclaredKind() {
        ExposeKind<BlockPos> kind = kind("registered");

        assertSame(kind, ExposeKindRegistry.register(kind));
        assertSame(kind, ExposeKindRegistry.get(kind.id()));
        assertNull(ExposeKindRegistry.get(Namespace.of("cloudlib", "never-declared")));
    }

    @Test
    void kindRegistryRefusesTwoKindsWithTheSameId() {
        ExposeKindRegistry.register(kind("twice"));

        assertThrows(IllegalArgumentException.class, () -> ExposeKindRegistry.register(kind("twice")));
    }

    @Test
    void offerCarriesAnIndexOnlyForAGrantedChannel() {
        ExposeOffer granted = ExposeOffer.granted(Namespace.of("nimbus", "progress"), 2);

        assertEquals(2, granted.index());
        assertEquals(ExposeOffer.Decision.granted, granted.decision());
        assertEquals(-1, ExposeOffer.refused(granted.id()).index());
        assertEquals(ExposeOffer.Decision.refused, ExposeOffer.refused(granted.id()).decision());
        assertEquals(-1, ExposeOffer.unknown(granted.id()).index());
        assertEquals(ExposeOffer.Decision.unknown, ExposeOffer.unknown(granted.id()).decision());
    }

    private static ExposeKind<BlockPos> kind(String path) {
        return ExposeKind.of(
            Namespace.of("cloudlib", path),
            UnaryFlowHandler.codecOf(BlockPos.STREAM_CODEC),
            (viewer, locator) -> null,
            ExposeGates.always()
        );
    }

    private static ExposeChannelBinding<BlockPos> binding(String path) {
        return new ExposeChannelBinding<>(
            ExposeChannel.of(Namespace.of("cloudlib", path), UnaryFlowHandler.codecOf(BlockPos.STREAM_CODEC)),
            () -> null,
            ExposeGates.always(),
            ExposeDeliveries.onRequest()
        );
    }
}
