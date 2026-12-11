package dev.vfyjxf.cloudlib.api.unit;

import dev.vfyjxf.cloudlib.api.unit.preset.EnergyUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.FluidUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.ItemUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.TimeUnit;
import dev.vfyjxf.cloudlib.api.unit.text.QuantityFormatter;
import dev.vfyjxf.cloudlib.api.unit.text.UnitNames;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FormatterTest {

    private static final Namespace iron = Namespace.ofCommon("iron");

    private final UnitConverter converter = UnitConverter.builder().add(TimeUnit.pack()).add(ItemUnit.pack()).build();

    @Test
    void defaultNamesDeriveFromUnitId() {
        UnitNames names = UnitNames.defaults();

        assertEquals("tick", names.name(TimeUnit.tick));
        assertEquals("millibucket", names.name(FluidUnit.millibucket));
    }

    @Test
    void customAndMaterialQualifiedNames() {
        UnitNames names = UnitNames.builder().name(ItemUnit.dust, "pulverized dust")
                .name(iron, ItemUnit.ingot, "iron ingot").build();

        assertEquals("pulverized dust", names.name(ItemUnit.dust));
        assertEquals("iron ingot", names.name(ItemUnit.ingot, iron));
        assertEquals("ingot", names.name(ItemUnit.ingot));
        assertEquals("ingot", names.name(ItemUnit.ingot, Namespace.ofCommon("copper")));
    }

    @Test
    void formatRendersVerbatimUnitNamesWithoutPluralSuffix() {
        QuantityFormatter formatter = converter.formatter();

        assertEquals("20 tick", formatter.format(converter.quantity(20, TimeUnit.tick)));
        assertEquals("1 tick", formatter.format(converter.quantity(1, TimeUnit.tick)));
        assertEquals("1 block", formatter.format(converter.quantity(1, ItemUnit.block)));
        assertEquals("20 tick", converter.quantity(1, TimeUnit.second).to(TimeUnit.tick).format());
        assertEquals("20 tick", formatter.format(UnitValue.of(20, TimeUnit.tick)));
    }

    @Test
    void formatNonIntegralValuesAsFraction() {
        QuantityFormatter formatter = converter.formatter();

        assertEquals("1/9 block", formatter.format(converter.quantity(1, ItemUnit.ingot).to(ItemUnit.block)));
    }

    @Test
    void formatDecimalUsesApproximationMarker() {
        QuantityFormatter formatter = converter.formatter();

        assertEquals(
            "≈0.111 block",
            formatter.formatDecimal(converter.quantity(1, ItemUnit.ingot).to(ItemUnit.block), 3)
        );
        assertEquals("1 block", formatter.formatDecimal(converter.quantity(9, ItemUnit.ingot).to(ItemUnit.block), 3));
    }

    @Test
    void decomposeBreaksDownAlongChain() {
        QuantityFormatter formatter = converter.formatter();

        List<Quantity<TimeUnit>> parts = formatter.decompose(
            converter.quantity(5000, TimeUnit.second),
            TimeUnit.hour,
            TimeUnit.minute,
            TimeUnit.second
        );

        assertEquals(3, parts.size());
        assertEquals(Quantity.of(Ratio.of(1), TimeUnit.hour, converter), parts.get(0));
        assertEquals(Quantity.of(Ratio.of(23), TimeUnit.minute, converter), parts.get(1));
        assertEquals(Quantity.of(Ratio.of(20), TimeUnit.second, converter), parts.get(2));
    }

    @Test
    void decomposeSkipsZeroElements() {
        QuantityFormatter formatter = converter.formatter();

        List<Quantity<TimeUnit>> parts = formatter.decompose(
            converter.quantity(60, TimeUnit.second),
            TimeUnit.hour,
            TimeUnit.minute,
            TimeUnit.second
        );

        assertEquals(1, parts.size());
        assertEquals(Quantity.of(Ratio.of(1), TimeUnit.minute, converter), parts.get(0));
    }

    @Test
    void formatDecomposedUsesShortNames() {
        QuantityFormatter formatter = converter.formatter();

        assertEquals(
            "1h 23m 20s",
            formatter.formatDecomposed(
                converter.quantity(5000, TimeUnit.second),
                TimeUnit.hour,
                TimeUnit.minute,
                TimeUnit.second
            )
        );
    }

    @Test
    void ratioTextDescribesExactRatio() {
        QuantityFormatter formatter = converter.formatter();

        assertEquals("1:9", formatter.ratioText(ItemUnit.ingot, ItemUnit.block));
        assertEquals("20:1", formatter.ratioText(TimeUnit.second, TimeUnit.tick));
        assertEquals("1:20", formatter.ratioText(TimeUnit.tick, TimeUnit.second));
    }

    @Test
    void formatPrefixesInexactValuesWithApproxMarker() {
        UnitConverter lossy = UnitConverter.builder().convert(EnergyUnit.eu, EnergyUnit.fe).byApproximate(3.5)
                .build();
        QuantityFormatter formatter = lossy.formatter();

        assertEquals("≈7 fe", formatter.format(lossy.convert(2, EnergyUnit.eu, EnergyUnit.fe)));
        assertEquals(
            "≈1/9 block",
            converter.formatter().format(Quantity.of(Ratio.approximate(1, 9), ItemUnit.block, converter))
        );
        assertEquals("20 tick", converter.formatter().format(converter.quantity(20, TimeUnit.tick)));
    }

    @Test
    void formatMaterialAmountUsesMaterialQualifiedName() {
        UnitConverter withBase = UnitConverter.builder().add(ItemUnit.pack()).build();
        UnitNames names = UnitNames.builder().name(iron, ItemUnit.ingot, "iron ingot").build();
        QuantityFormatter formatter = new QuantityFormatter(withBase, names);

        MaterialAmount amount = withBase.materialAmount(18, ItemUnit.nugget, iron);
        assertEquals("2 iron ingot", formatter.format(amount));
        assertEquals("2 ingot", withBase.formatter().format(amount));
    }
}
