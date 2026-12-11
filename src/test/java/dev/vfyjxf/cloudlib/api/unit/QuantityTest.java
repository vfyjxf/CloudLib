package dev.vfyjxf.cloudlib.api.unit;

import dev.vfyjxf.cloudlib.api.unit.preset.ItemUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class QuantityTest {

    private final UnitConverter converter = UnitConverter.builder().add(TimeUnit.pack()).add(ItemUnit.pack()).build();

    @Test
    void fluentConversionIsExact() {
        Quantity<TimeUnit> ticks = converter.quantity(2, TimeUnit.hour).to(TimeUnit.tick);

        assertEquals(Ratio.of(144000), ticks.value());
        assertEquals(TimeUnit.tick, ticks.unit());
        assertEquals(144000, ticks.toLongExact());
    }

    @Test
    void toKeepsFractionsExact() {
        Quantity<ItemUnit> blocks = converter.quantity(1, ItemUnit.ingot).to(ItemUnit.block);

        assertEquals(Ratio.of(1, 9), blocks.value());
    }

    @Test
    void addConvertsRightHandSideToLeftUnit() {
        Quantity<TimeUnit> sum = converter.quantity(1, TimeUnit.minute).add(converter.quantity(30, TimeUnit.second));

        assertEquals(Ratio.of(3, 2), sum.value());
        assertEquals(TimeUnit.minute, sum.unit());
    }

    @Test
    void subtractConvertsRightHandSideToLeftUnit() {
        Quantity<TimeUnit> difference = converter.quantity(90, TimeUnit.second)
                .subtract(converter.quantity(1, TimeUnit.minute));

        assertEquals(Ratio.of(30), difference.value());
        assertEquals(TimeUnit.second, difference.unit());
    }

    @Test
    void multiplyAndDivideKeepTheUnit() {
        Quantity<TimeUnit> quantity = converter.quantity(2, TimeUnit.tick);

        assertEquals(Ratio.of(6), quantity.multiply(3).value());
        assertEquals(Ratio.of(6), quantity.multiply(Ratio.of(3)).value());
        assertEquals(Ratio.of(1), quantity.divide(2).value());
        assertEquals(Ratio.of(4), quantity.divide(Ratio.of(1, 2)).value());
        assertEquals(TimeUnit.tick, quantity.multiply(3).unit());
    }

    @Test
    void exits() {
        Quantity<ItemUnit> quantity = converter.quantity(Ratio.of(10, 9), ItemUnit.ingot);

        assertEquals(1, quantity.floor());
        assertEquals(10.0 / 9.0, quantity.toDouble(), 1e-9);
    }

    @Test
    void equalityIsStructural() {
        Quantity<TimeUnit> a = converter.quantity(2, TimeUnit.tick);
        Quantity<TimeUnit> b = converter.quantity(2, TimeUnit.tick);
        Quantity<TimeUnit> c = converter.quantity(3, TimeUnit.tick);
        Quantity<TimeUnit> d = converter.quantity(2, TimeUnit.second);

        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c);
        assertNotEquals(a, d);
    }
}
