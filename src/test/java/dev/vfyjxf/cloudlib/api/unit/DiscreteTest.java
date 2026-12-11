package dev.vfyjxf.cloudlib.api.unit;

import dev.vfyjxf.cloudlib.api.unit.exception.InexactResultException;
import dev.vfyjxf.cloudlib.api.unit.preset.ItemUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiscreteTest {

    private final UnitConverter converter = UnitConverter.builder().add(TimeUnit.pack()).add(ItemUnit.pack()).build();

    @Test
    void toDiscreteSplitsIntoWholeUnitsPlusRemainder() {
        DiscreteResult<ItemUnit> result = converter.quantity(10, ItemUnit.ingot).toDiscrete(ItemUnit.block);

        assertEquals(1, result.amount());
        assertEquals(Ratio.of(1), result.remainder().value());
        assertEquals(ItemUnit.ingot, result.remainder().unit());
        assertFalse(result.exact());
    }

    @Test
    void toDiscreteReportsExactConversions() {
        DiscreteResult<ItemUnit> result = converter.quantity(9, ItemUnit.ingot).toDiscrete(ItemUnit.block);

        assertEquals(1, result.amount());
        assertEquals(Ratio.zero, result.remainder().value());
        assertTrue(result.exact());
    }

    @Test
    void toDiscreteHandlesFractionalSources() {
        DiscreteResult<ItemUnit> result = converter.quantity(Ratio.of(1, 2), ItemUnit.ingot)
                .toDiscrete(ItemUnit.nugget);

        assertEquals(4, result.amount());
        assertEquals(Ratio.of(1, 18), result.remainder().value());
        assertEquals(ItemUnit.ingot, result.remainder().unit());
        assertFalse(result.exact());
    }

    @Test
    void toDiscreteHandlesExactZero() {
        DiscreteResult<ItemUnit> result = converter.quantity(0, ItemUnit.ingot).toDiscrete(ItemUnit.block);

        assertEquals(0, result.amount());
        assertTrue(result.exact());
    }

    @Test
    void toLongExactIsStrict() {
        assertEquals(20, converter.quantity(1, TimeUnit.second).to(TimeUnit.tick).toLongExact());
        assertThrows(
            InexactResultException.class,
            () -> converter.quantity(1, ItemUnit.ingot).to(ItemUnit.block).toLongExact()
        );
    }
}
