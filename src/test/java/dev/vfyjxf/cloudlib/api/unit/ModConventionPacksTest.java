package dev.vfyjxf.cloudlib.api.unit;

import dev.vfyjxf.cloudlib.api.unit.exception.RuleConflictException;
import dev.vfyjxf.cloudlib.api.unit.preset.FluidUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.GtUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.ItemUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.TicUnit;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModConventionPacksTest {

    private static final Namespace iron = Namespace.ofCommon("iron");

    private static UnitConverter ticConverter() {
        return UnitConverter.builder().add(ItemUnit.pack()).add(FluidUnit.pack()).add(TicUnit.pack()).build();
    }

    private static UnitConverter gtConverter() {
        return UnitConverter.builder().add(ItemUnit.pack()).add(FluidUnit.pack()).add(GtUnit.pack()).build();
    }

    @Test
    void ticSmelteryAmounts() {
        UnitConverter converter = ticConverter();

        assertEquals(Ratio.of(90), converter.convert(1, ItemUnit.ingot, FluidUnit.millibucket).value());
        assertEquals(Ratio.of(810), converter.convert(1, ItemUnit.block, FluidUnit.millibucket).value());
        assertEquals(Ratio.of(90), converter.convert(9, ItemUnit.nugget, FluidUnit.millibucket).value());
        assertEquals(Ratio.of(100), converter.convert(1, ItemUnit.gem, FluidUnit.millibucket).value());
    }

    @Test
    void ticReverseConversionIsExact() {
        UnitConverter converter = ticConverter();

        assertEquals(2, converter.convert(180, FluidUnit.millibucket, ItemUnit.ingot).toLongExact());
    }

    @Test
    void gtFluidAmounts() {
        UnitConverter converter = gtConverter();

        assertEquals(Ratio.of(144), converter.convert(1, ItemUnit.ingot, FluidUnit.millibucket).value());
        assertEquals(Ratio.of(1296), converter.convert(1, ItemUnit.block, FluidUnit.millibucket).value());
        assertEquals(Ratio.of(144), converter.convert(1, ItemUnit.dust, FluidUnit.millibucket).value());
        assertEquals(Ratio.of(36), converter.convert(1, ItemUnit.smallDust, FluidUnit.millibucket).value());
        assertEquals(Ratio.of(16), converter.convert(1, ItemUnit.tinyDust, FluidUnit.millibucket).value());
        assertEquals(Ratio.of(72), converter.convert(1, ItemUnit.rod, FluidUnit.millibucket).value());
        assertEquals(Ratio.of(576), converter.convert(1, ItemUnit.gear, FluidUnit.millibucket).value());
        assertEquals(Ratio.of(144), converter.convert(1, ItemUnit.plate, FluidUnit.millibucket).value());
    }

    @Test
    void gtLiterIsOneToOneWithMillibucket() {
        UnitConverter converter = gtConverter();

        assertEquals(Ratio.of(1), converter.convert(1, GtUnit.liter, FluidUnit.millibucket).value());
        assertEquals(Ratio.of(1), converter.convert(1, FluidUnit.millibucket, GtUnit.liter).value());
    }

    @Test
    void gtLiterRuleIsFixed() {
        UnitConverter.Builder builder = UnitConverter.builder().add(GtUnit.pack());

        assertThrows(RuleConflictException.class, () -> builder.convert(GtUnit.liter, FluidUnit.millibucket).by(2));
        assertThrows(RuleConflictException.class, () -> builder.convert(FluidUnit.millibucket, GtUnit.liter).by(2));
    }

    @Test
    void gtItemFormRules() {
        UnitConverter converter = gtConverter();

        assertEquals(4, converter.convert(1, ItemUnit.gear, ItemUnit.ingot).toLongExact());
        assertEquals(1, converter.convert(2, ItemUnit.rod, ItemUnit.ingot).toLongExact());
        assertEquals(1, converter.convert(1, ItemUnit.plate, ItemUnit.ingot).toLongExact());
    }

    @Test
    void dustSubdivisions() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack()).build();

        assertEquals(4, converter.convert(1, ItemUnit.dust, ItemUnit.smallDust).toLongExact());
        assertEquals(9, converter.convert(1, ItemUnit.dust, ItemUnit.tinyDust).toLongExact());
    }

    @Test
    void ticAndGtPacksConflict() {
        assertThrows(
            RuleConflictException.class,
            () -> UnitConverter.builder().add(TicUnit.pack()).add(GtUnit.pack())
        );
        assertThrows(
            RuleConflictException.class,
            () -> UnitConverter.builder().add(GtUnit.pack()).add(TicUnit.pack())
        );
    }

    @Test
    void materialSpecificBridgeCoexistsWithFixedGenericBridge() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack()).add(FluidUnit.pack())
                .add(GtUnit.pack()).convert(ItemUnit.ingot, FluidUnit.millibucket).forMaterial(iron).by(100).build();

        assertEquals(Ratio.of(144), converter.convert(1, ItemUnit.ingot, FluidUnit.millibucket).value());
        assertEquals(Ratio.of(100), converter.convert(1, ItemUnit.ingot, FluidUnit.millibucket, iron).value());
        // Derived forms automatically follow the material-specific anchor bridge
        assertEquals(Ratio.of(900), converter.convert(1, ItemUnit.block, FluidUnit.millibucket, iron).value());
    }

    @Test
    void materialAmountsAreEquivalentAcrossFamiliesWithTic() {
        UnitConverter converter = ticConverter();

        MaterialAmount ingots = converter.quantity(2, ItemUnit.ingot).toMaterialAmount(iron);
        MaterialAmount molten = converter.quantity(180, FluidUnit.millibucket).toMaterialAmount(iron);

        assertTrue(ingots.equivalentTo(molten));
    }

    @Test
    void materialAmountsAreEquivalentAcrossFamiliesWithGt() {
        UnitConverter converter = gtConverter();

        MaterialAmount ingots = converter.quantity(2, ItemUnit.ingot).toMaterialAmount(iron);
        MaterialAmount molten = converter.quantity(288, FluidUnit.millibucket).toMaterialAmount(iron);

        assertTrue(ingots.equivalentTo(molten));
    }
}
