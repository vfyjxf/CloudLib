package dev.vfyjxf.cloudlib.api.unit;

import dev.vfyjxf.cloudlib.api.unit.exception.NoConversionPathException;
import dev.vfyjxf.cloudlib.api.unit.preset.FluidUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.ItemUnit;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaterialAmountTest {

    private static final Namespace iron = Namespace.ofCommon("iron");
    private static final Namespace copper = Namespace.ofCommon("copper");

    private static final UnitFamily<MaterialAmountTest> gasFamily = UnitFamily.matter(Namespace.ofMc("gas"));
    private static final Unit<MaterialAmountTest> gasUnit = Unit.of(gasFamily, Namespace.ofMc("gas_unit"));

    private UnitConverter converter() {
        return UnitConverter.builder().add(ItemUnit.pack()).add(FluidUnit.pack()).baseUnit(gasUnit)
                .convert(ItemUnit.ingot, FluidUnit.millibucket).forMaterial(iron).by(144)
                .convert(ItemUnit.ingot, gasUnit).forMaterial(iron).by(2).build();
    }

    @Test
    void sameFamilyNormalizesToBaseUnit() {
        MaterialAmount amount = converter().materialAmount(9, ItemUnit.nugget, iron);

        assertEquals(ItemUnit.ingot, amount.baseUnit());
        assertEquals(Ratio.of(1), amount.value());
        assertEquals(iron, amount.material());
    }

    @Test
    void crossFamilyEquivalenceIsThreeWay() {
        UnitConverter converter = converter();
        MaterialAmount ingot = converter.quantity(1, ItemUnit.ingot).toMaterialAmount(iron);
        MaterialAmount molten = converter.quantity(144, FluidUnit.millibucket).toMaterialAmount(iron);
        MaterialAmount gas = converter.quantity(2, gasUnit).toMaterialAmount(iron);

        assertTrue(ingot.equivalentTo(molten));
        assertTrue(molten.equivalentTo(gas));
        assertTrue(ingot.equivalentTo(gas));

        assertFalse(ingot.equivalentTo(converter.materialAmount(1, gasUnit, iron)));
    }

    @Test
    void crossFamilyAddSubtractAndCompare() {
        UnitConverter converter = converter();
        MaterialAmount ingot = converter.materialAmount(1, ItemUnit.ingot, iron);
        MaterialAmount molten = converter.materialAmount(144, FluidUnit.millibucket, iron);
        MaterialAmount halfIngotGas = converter.materialAmount(1, gasUnit, iron);

        MaterialAmount sum = ingot.add(molten);
        assertEquals(Ratio.of(2), sum.value());
        assertEquals(ItemUnit.ingot, sum.baseUnit());

        MaterialAmount diff = sum.subtract(halfIngotGas);
        assertEquals(Ratio.of(3, 2), diff.value());

        assertEquals(0, ingot.compareTo(molten));
        assertTrue(ingot.compareTo(halfIngotGas) > 0);
        assertTrue(halfIngotGas.compareTo(molten) < 0);
    }

    @Test
    void differentMaterialsAreNeverEquivalent() {
        UnitConverter converter = converter();
        MaterialAmount ironAmount = converter.materialAmount(1, ItemUnit.ingot, iron);
        MaterialAmount copperAmount = converter.materialAmount(1, ItemUnit.ingot, copper);

        assertFalse(ironAmount.equivalentTo(copperAmount));
        assertThrows(IllegalArgumentException.class, () -> ironAmount.add(copperAmount));
        assertThrows(IllegalArgumentException.class, () -> ironAmount.compareTo(copperAmount));
    }

    @Test
    void missingBridgeThrows() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack()).baseUnit(gasUnit).build();
        MaterialAmount ingot = converter.materialAmount(1, ItemUnit.ingot, iron);
        MaterialAmount gas = converter.materialAmount(2, gasUnit, iron);

        assertThrows(NoConversionPathException.class, () -> ingot.equivalentTo(gas));
    }

    @Test
    void missingBaseUnitThrowsNamingFamily() {
        UnitConverter converter = UnitConverter.builder().rules(FluidUnit.rules).build();

        IllegalStateException e = assertThrows(
            IllegalStateException.class,
            () -> converter.quantity(1, FluidUnit.millibucket).toMaterialAmount(iron)
        );
        assertTrue(Objects.requireNonNull(e.getMessage()).contains("minecraft:fluid"));
    }

    @Test
    void toTargetActsAsConversionHub() {
        UnitConverter converter = converter();
        MaterialAmount amount = converter.quantity(2, ItemUnit.ingot).toMaterialAmount(iron);

        assertEquals(Ratio.of(18), amount.to(ItemUnit.nugget).value());
        assertEquals(Ratio.of(288), amount.to(FluidUnit.millibucket).value());
        assertEquals(Ratio.of(4), amount.to(gasUnit).value());
        assertEquals(UnitValue.of(288, FluidUnit.millibucket), amount.toValue(FluidUnit.millibucket));
    }

    @Test
    void materialSpecificOverrideAppliesDuringNormalization() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack())
                .convert(ItemUnit.ingot, ItemUnit.block).forMaterial(iron).by(1, 4).build();

        assertEquals(Ratio.of(4), converter.materialAmount(1, ItemUnit.block, iron).value());
        assertEquals(Ratio.of(9), converter.materialAmount(1, ItemUnit.block, copper).value());
    }

    @Test
    void inexactnessPropagatesIntoMaterialAmount() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack()).add(FluidUnit.pack())
                .convert(ItemUnit.ingot, FluidUnit.millibucket).forMaterial(iron).bidirectional().byApproximate(144)
                .build();

        MaterialAmount molten = converter.materialAmount(144, FluidUnit.millibucket, iron);
        assertTrue(molten.isExact());

        MaterialAmount back = converter.materialAmount(
            converter.convert(144, FluidUnit.millibucket, ItemUnit.ingot, iron).value(),
            ItemUnit.ingot,
            iron
        );
        assertFalse(back.isExact());
    }
}
