package dev.vfyjxf.cloudlib.api.unit;

import dev.vfyjxf.cloudlib.api.unit.exception.NoConversionPathException;
import dev.vfyjxf.cloudlib.api.unit.exception.RuleConflictException;
import dev.vfyjxf.cloudlib.api.unit.preset.FluidUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.ItemUnit;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrossFamilyTest {

    private static final Namespace iron = Namespace.ofCommon("iron");

    @Test
    void bridgeConvertsAcrossFamilies() {
        UnitConverter converter = UnitConverter.builder().convert(ItemUnit.ingot, FluidUnit.millibucket).by(144)
                .build();

        assertEquals(Ratio.of(144), converter.convert(1, ItemUnit.ingot, FluidUnit.millibucket).value());
    }

    @Test
    void bridgeAppliesInReverseAutomatically() {
        UnitConverter converter = UnitConverter.builder().convert(ItemUnit.ingot, FluidUnit.millibucket).by(144)
                .build();

        assertEquals(Ratio.of(1), converter.convert(144, FluidUnit.millibucket, ItemUnit.ingot).value());
    }

    @Test
    void materialSpecificBridgeBeatsGeneric() {
        UnitConverter converter = UnitConverter.builder().convert(ItemUnit.ingot, FluidUnit.millibucket).by(144)
                .convert(ItemUnit.ingot, FluidUnit.millibucket).forMaterial(iron).by(100).build();

        assertEquals(Ratio.of(144), converter.convert(1, ItemUnit.ingot, FluidUnit.millibucket).value());
        assertEquals(Ratio.of(100), converter.convert(1, ItemUnit.ingot, FluidUnit.millibucket, iron).value());
    }

    @Test
    void bridgeChainsWithFamilyRules() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack())
                .convert(ItemUnit.ingot, FluidUnit.millibucket).by(144).build();

        assertEquals(Ratio.of(1296), converter.convert(1, ItemUnit.block, FluidUnit.millibucket).value());
    }

    @Test
    void crossFamilyWithoutBridgeThrows() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack()).add(FluidUnit.pack()).build();

        NoConversionPathException e = assertThrows(
            NoConversionPathException.class,
            () -> converter.convert(1, ItemUnit.ingot, FluidUnit.millibucket)
        );
        assertTrue(Objects.requireNonNull(e.getMessage()).contains("minecraft:item"));
        assertTrue(Objects.requireNonNull(e.getMessage()).contains("minecraft:fluid"));
    }

    @Test
    void crossFamilyConvertAutoClassifiesAsBridge() {
        UnitConverter converter = UnitConverter.builder().convert(ItemUnit.ingot, FluidUnit.millibucket).by(144)
                .build();

        assertEquals(Ratio.of(144), converter.convert(1, ItemUnit.ingot, FluidUnit.millibucket).value());
        assertEquals(Ratio.of(1), converter.convert(144, FluidUnit.millibucket, ItemUnit.ingot).value());
    }

    @Test
    void fixedBridgeCannotBeOverridden() {
        UnitConverter.Builder builder = UnitConverter.builder().convert(ItemUnit.ingot, FluidUnit.millibucket).fixed()
                .by(144);
        assertThrows(
            RuleConflictException.class,
            () -> builder.convert(ItemUnit.ingot, FluidUnit.millibucket).by(100)
        );
        assertThrows(
            RuleConflictException.class,
            () -> builder.convert(FluidUnit.millibucket, ItemUnit.ingot).by(1, 100)
        );
    }

    @Test
    void crossFamilyAddGoesThroughBridge() {
        UnitConverter converter = UnitConverter.builder().convert(ItemUnit.ingot, FluidUnit.millibucket).by(144)
                .build();

        Quantity<ItemUnit> sum = converter.quantity(1, ItemUnit.ingot)
                .add(converter.quantity(144, FluidUnit.millibucket).toCross(ItemUnit.ingot));

        assertEquals(Ratio.of(2), sum.value());
        assertEquals(ItemUnit.ingot, sum.unit());
    }

    @Test
    void toCrossConvertsAcrossFamilies() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack())
                .convert(ItemUnit.ingot, FluidUnit.millibucket).by(144).build();

        Quantity<FluidUnit> millibuckets = converter.quantity(1, ItemUnit.block).toCross(FluidUnit.millibucket);
        assertEquals(Ratio.of(1296), millibuckets.value());

        Quantity<FluidUnit> ironMb = converter.quantity(1, ItemUnit.ingot)
                .toCross(FluidUnit.millibucket, Namespace.ofCommon("iron"));
        assertEquals(Ratio.of(144), ironMb.value());
    }

    @Test
    void toStaysWithinFamily() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack()).build();

        Quantity<ItemUnit> blocks = converter.quantity(9, ItemUnit.ingot).to(ItemUnit.block);
        assertEquals(Ratio.of(1), blocks.value());
    }

    @Test
    void approximateBridgePropagatesInexactness() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack())
                .convert(ItemUnit.ingot, FluidUnit.millibucket).bidirectional().byApproximate(144).build();

        assertFalse(converter.convert(1, ItemUnit.ingot, FluidUnit.millibucket).isExact());
        assertFalse(converter.convert(1, ItemUnit.block, FluidUnit.millibucket).isExact());
        assertFalse(converter.convert(144, FluidUnit.millibucket, ItemUnit.ingot).isExact());
        assertTrue(converter.convert(1, ItemUnit.block, ItemUnit.ingot).isExact());
    }

    @Test
    void pureUnitValueConvertsAcrossFamiliesWithoutBinding() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack()).add(FluidUnit.pack())
                .convert(ItemUnit.ingot, FluidUnit.millibucket).by(144).build();

        UnitValue<ItemUnit> blocks = UnitValue.of(1, ItemUnit.block);
        UnitValue<FluidUnit> molten = converter.convert(blocks, FluidUnit.millibucket);

        assertEquals(Ratio.of(1296), molten.value());
        assertEquals(FluidUnit.millibucket, molten.unit());
        assertTrue(molten.isExact());
    }
}
