package dev.vfyjxf.cloudlib.api.unit;

import dev.vfyjxf.cloudlib.api.unit.exception.NoConversionPathException;
import dev.vfyjxf.cloudlib.api.unit.exception.RuleConflictException;
import dev.vfyjxf.cloudlib.api.unit.preset.EnergyUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.ItemUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.TimeUnit;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnitConverterTest {

    private static final UnitFamily<UnitConverterTest> local = UnitFamily.measure(Namespace.ofMc("local"));
    private static final Unit<UnitConverterTest> localA = Unit.of(local, Namespace.ofMc("local_a"));
    private static final Unit<UnitConverterTest> localB = Unit.of(local, Namespace.ofMc("local_b"));

    @Test
    void convertUsesRuleAndMultiplies() {
        UnitConverter converter = UnitConverter.builder().convert(TimeUnit.second, TimeUnit.tick).by(20).build();

        Quantity<TimeUnit> result = converter.convert(2, TimeUnit.second, TimeUnit.tick);

        assertEquals(Ratio.of(40), result.value());
        assertEquals(TimeUnit.tick, result.unit());
    }

    @Test
    void rulesApplyInReverseAutomatically() {
        UnitConverter converter = UnitConverter.builder().convert(TimeUnit.second, TimeUnit.tick).by(20).build();

        Quantity<TimeUnit> result = converter.convert(40, TimeUnit.tick, TimeUnit.second);

        assertEquals(Ratio.of(2), result.value());
    }

    @Test
    void resolvesMultiHopPaths() {
        UnitConverter converter = UnitConverter.builder().add(TimeUnit.pack()).build();

        assertEquals(Ratio.of(1200), converter.convert(1, TimeUnit.minute, TimeUnit.tick).value());
        assertEquals(Ratio.of(72000), converter.convert(1, TimeUnit.hour, TimeUnit.tick).value());
    }

    @Test
    void sameUnitConvertsToItself() {
        UnitConverter converter = UnitConverter.builder().build();
        assertEquals(Ratio.of(5), converter.convert(5, TimeUnit.tick, TimeUnit.tick).value());
        assertTrue(converter.canConvert(TimeUnit.tick, TimeUnit.tick));
    }

    @Test
    void canConvertReflectsRuleGraph() {
        UnitConverter converter = UnitConverter.builder().add(TimeUnit.pack()).build();

        assertTrue(converter.canConvert(TimeUnit.minute, TimeUnit.tick));
        assertFalse(converter.canConvert(TimeUnit.tick, EnergyUnit.fe));
    }

    @Test
    void missingPathThrowsNamingBothFamilies() {
        UnitConverter converter = UnitConverter.builder().build();

        NoConversionPathException e = assertThrows(
            NoConversionPathException.class,
            () -> converter.convert(1, TimeUnit.tick, EnergyUnit.fe)
        );
        assertTrue(Objects.requireNonNull(e.getMessage()).contains("minecraft:time"));
        assertTrue(Objects.requireNonNull(e.getMessage()).contains("minecraft:energy"));
    }

    @Test
    void nonPositiveRatioIsRejected() {
        UnitConverter.Builder builder = UnitConverter.builder();
        assertThrows(IllegalArgumentException.class, () -> builder.convert(TimeUnit.second, TimeUnit.tick).by(0));
        assertThrows(IllegalArgumentException.class, () -> builder.convert(TimeUnit.second, TimeUnit.tick).by(-1));
    }

    @Test
    void ruleEndpointsMustShareFamily() {
        UnitRule mixed = new UnitRule(
            TimeUnit.second,
            EnergyUnit.fe,
            Ratio.of(20),
            UnitRule.Kind.rule,
            false,
            true,
            null
        );
        UnitConverter.Builder builder = UnitConverter.builder();
        assertThrows(IllegalArgumentException.class, () -> builder.rules(mixed));
    }

    @Test
    void bridgeEndpointsMustBeCrossFamily() {
        UnitRule mixed = new UnitRule(
            TimeUnit.second,
            TimeUnit.tick,
            Ratio.of(20),
            UnitRule.Kind.bridge,
            false,
            true,
            null
        );
        UnitConverter.Builder builder = UnitConverter.builder();
        assertThrows(IllegalArgumentException.class, () -> builder.rules(mixed));
    }

    @Test
    void testLocalFamilyUsesTestClassAsMarker() {
        UnitConverter converter = UnitConverter.builder().convert(localA, localB).by(3).build();

        assertEquals(Ratio.of(6), converter.convert(2, localA, localB).value());
        assertEquals(UnitFamily.Kind.measure, local.kind());
    }

    @Test
    void duplicateRuleConflicts() {
        UnitConverter.Builder builder = UnitConverter.builder().convert(EnergyUnit.eu, EnergyUnit.fe).by(4);
        assertThrows(RuleConflictException.class, () -> builder.convert(EnergyUnit.eu, EnergyUnit.fe).by(4));
    }

    @Test
    void nonFixedRuleCanBeOverridden() {
        UnitConverter converter = UnitConverter.builder().add(EnergyUnit.pack())
                .convert(EnergyUnit.eu, EnergyUnit.fe).by(8).build();

        assertEquals(Ratio.of(8), converter.convert(1, EnergyUnit.eu, EnergyUnit.fe).value());
    }

    @Test
    void fixedRuleCannotBeOverridden() {
        UnitConverter.Builder builder = UnitConverter.builder().add(TimeUnit.pack());
        assertThrows(RuleConflictException.class, () -> builder.convert(TimeUnit.second, TimeUnit.tick).by(10));
        assertThrows(RuleConflictException.class, () -> builder.convert(TimeUnit.tick, TimeUnit.second).by(1, 10));
    }

    @Test
    void exactRatioSurvivesConversion() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack()).build();

        Quantity<ItemUnit> result = converter.convert(1, ItemUnit.ingot, ItemUnit.block);

        assertEquals(Ratio.of(1, 9), result.value());
    }

    @Test
    void unrelatedFamiliesAreDistinct() {
        UnitFamily<TimeUnit> other = UnitFamily.measure(Namespace.ofMc("time"));
        assertEquals(TimeUnit.family, other);
        assertEquals(TimeUnit.family.hashCode(), other.hashCode());
    }

    @Test
    void approximateRuleIsOneWayByDefaultAndMarksResultsInexact() {
        UnitConverter converter = UnitConverter.builder().convert(EnergyUnit.eu, EnergyUnit.fe).byApproximate(4)
                .build();

        Quantity<EnergyUnit> result = converter.convert(2, EnergyUnit.eu, EnergyUnit.fe);

        assertEquals(Ratio.of(8), result.value());
        assertFalse(result.isExact());
        assertFalse(converter.canConvert(EnergyUnit.fe, EnergyUnit.eu));
        assertThrows(
            NoConversionPathException.class,
            () -> converter.convert(8, EnergyUnit.fe, EnergyUnit.eu)
        );
    }

    @Test
    void bidirectionalApproximateRuleAllowsReverseConversion() {
        UnitConverter converter = UnitConverter.builder().convert(EnergyUnit.eu, EnergyUnit.fe).bidirectional()
                .byApproximate(4).build();

        Quantity<EnergyUnit> forward = converter.convert(2, EnergyUnit.eu, EnergyUnit.fe);
        Quantity<EnergyUnit> backward = converter.convert(8, EnergyUnit.fe, EnergyUnit.eu);

        assertEquals(Ratio.of(8), forward.value());
        assertFalse(forward.isExact());
        assertEquals(Ratio.of(2), backward.value());
        assertFalse(backward.isExact());
    }

    @Test
    void exactChainStaysExact() {
        UnitConverter converter = UnitConverter.builder().add(TimeUnit.pack()).build();

        assertTrue(converter.convert(1, TimeUnit.hour, TimeUnit.tick).isExact());
    }

    @Test
    void baseUnitRegistration() {
        UnitConverter converter = UnitConverter.builder().rules(ItemUnit.rules).baseUnit(ItemUnit.base).build();

        assertEquals(ItemUnit.ingot, converter.baseUnit(ItemUnit.family));

        UnitConverter.Builder builder = UnitConverter.builder().baseUnit(ItemUnit.ingot);
        assertThrows(RuleConflictException.class, () -> builder.baseUnit(ItemUnit.nugget));
        assertThrows(RuleConflictException.class, () -> builder.baseUnit(ItemUnit.ingot));
        assertThrows(IllegalArgumentException.class, () -> UnitConverter.builder().baseUnit(TimeUnit.tick));
    }

    @Test
    void addPackRegistersRulesAndBaseUnit() {
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack()).build();

        assertEquals(Ratio.of(9), converter.convert(1, ItemUnit.ingot, ItemUnit.nugget).value());
        MaterialAmount amount = converter.quantity(9, ItemUnit.nugget).toMaterialAmount(Namespace.ofCommon("iron"));
        assertEquals(Ratio.of(1), amount.value());
        assertEquals(ItemUnit.ingot, amount.baseUnit());
    }

    @Test
    void stepModifiersCombineInEitherOrder() {
        Namespace iron = Namespace.ofCommon("iron");

        UnitConverter a = UnitConverter.builder().convert(EnergyUnit.eu, EnergyUnit.fe).fixed().forMaterial(iron)
                .by(8).build();
        UnitConverter b = UnitConverter.builder().convert(EnergyUnit.eu, EnergyUnit.fe).forMaterial(iron).fixed()
                .by(8).build();

        assertEquals(Ratio.of(8), a.convert(1, EnergyUnit.eu, EnergyUnit.fe, iron).value());
        assertEquals(Ratio.of(8), b.convert(1, EnergyUnit.eu, EnergyUnit.fe, iron).value());

        UnitConverter.Builder builder = UnitConverter.builder().convert(EnergyUnit.eu, EnergyUnit.fe)
                .forMaterial(iron).fixed().by(8);
        assertThrows(
            RuleConflictException.class,
            () -> builder.convert(EnergyUnit.eu, EnergyUnit.fe).forMaterial(iron).by(10)
        );
    }

    @Test
    void fluentMaterialOverrideWinsOverGeneric() {
        Namespace iron = Namespace.ofCommon("iron");
        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack())
                .convert(ItemUnit.ingot, ItemUnit.block).forMaterial(iron).by(1, 4).build();

        assertEquals(Ratio.of(1, 9), converter.convert(1, ItemUnit.ingot, ItemUnit.block).value());
        assertEquals(Ratio.of(1, 4), converter.convert(1, ItemUnit.ingot, ItemUnit.block, iron).value());
    }

    @Test
    void toBuilderDerivesAndOverridesWithoutMutatingOriginal() {
        UnitConverter base = UnitConverter.builder().add(EnergyUnit.pack()).build();
        UnitConverter derived = base.toBuilder().convert(EnergyUnit.eu, EnergyUnit.fe).by(10).build();

        assertEquals(Ratio.of(4), base.convert(1, EnergyUnit.eu, EnergyUnit.fe).value());
        assertEquals(Ratio.of(10), derived.convert(1, EnergyUnit.eu, EnergyUnit.fe).value());
    }
}
