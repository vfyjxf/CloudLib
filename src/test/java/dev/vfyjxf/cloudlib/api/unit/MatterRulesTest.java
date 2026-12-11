package dev.vfyjxf.cloudlib.api.unit;

import dev.vfyjxf.cloudlib.api.unit.exception.RuleConflictException;
import dev.vfyjxf.cloudlib.api.unit.preset.ItemUnit;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MatterRulesTest {

    private static final Namespace iron = Namespace.ofCommon("iron");
    private static final Namespace copper = Namespace.ofCommon("copper");

    @Test
    void defaultMatterRuleAppliesWithoutMaterial() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack()).build();

        assertEquals(Ratio.of(9), converter.convert(1, ItemUnit.ingot, ItemUnit.nugget).value());
    }

    @Test
    void defaultMatterRuleAppliesToUnknownMaterial() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack()).build();

        assertEquals(Ratio.of(9), converter.convert(1, ItemUnit.ingot, ItemUnit.nugget, copper).value());
    }

    @Test
    void materialOverrideBeatsDefault() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack())
                .convert(ItemUnit.ingot, ItemUnit.block).forMaterial(iron).by(1, 4).build();

        assertEquals(Ratio.of(1, 9), converter.convert(1, ItemUnit.ingot, ItemUnit.block).value());
        assertEquals(Ratio.of(1, 4), converter.convert(1, ItemUnit.ingot, ItemUnit.block, iron).value());
    }

    @Test
    void materialOverrideAppliesInReverse() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack())
                .convert(ItemUnit.ingot, ItemUnit.block).forMaterial(iron).by(1, 4).build();

        assertEquals(Ratio.of(4), converter.convert(1, ItemUnit.block, ItemUnit.ingot, iron).value());
    }

    @Test
    void duplicateDefaultMatterRuleConflicts() {
        UnitConverter.Builder builder = UnitConverter.builder().add(ItemUnit.pack());
        assertThrows(RuleConflictException.class, () -> builder.convert(ItemUnit.ingot, ItemUnit.nugget).by(9));
    }

    @Test
    void duplicateMaterialRuleConflicts() {
        UnitConverter.Builder builder = UnitConverter.builder().convert(ItemUnit.ingot, ItemUnit.block)
                .forMaterial(iron).by(1, 4);
        assertThrows(
            RuleConflictException.class,
            () -> builder.convert(ItemUnit.ingot, ItemUnit.block).forMaterial(iron).by(1, 4)
        );
    }

    @Test
    void differentMaterialsDoNotConflict() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack())
                .convert(ItemUnit.ingot, ItemUnit.block).forMaterial(iron).by(1, 4)
                .convert(ItemUnit.ingot, ItemUnit.block).forMaterial(copper).by(1, 9).build();

        assertEquals(Ratio.of(1, 4), converter.convert(1, ItemUnit.ingot, ItemUnit.block, iron).value());
        assertEquals(Ratio.of(1, 9), converter.convert(1, ItemUnit.ingot, ItemUnit.block, copper).value());
    }
}
