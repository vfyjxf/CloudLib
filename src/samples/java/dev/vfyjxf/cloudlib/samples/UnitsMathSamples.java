package dev.vfyjxf.cloudlib.samples;

import dev.vfyjxf.cloudlib.api.math.FloatRect;
import dev.vfyjxf.cloudlib.api.math.Insets;
import dev.vfyjxf.cloudlib.api.math.Pos;
import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.unit.DiscreteResult;
import dev.vfyjxf.cloudlib.api.unit.MaterialAmount;
import dev.vfyjxf.cloudlib.api.unit.Quantity;
import dev.vfyjxf.cloudlib.api.unit.Ratio;
import dev.vfyjxf.cloudlib.api.unit.UnitConverter;
import dev.vfyjxf.cloudlib.api.unit.text.QuantityFormatter;
import dev.vfyjxf.cloudlib.api.unit.text.UnitComponents;
import dev.vfyjxf.cloudlib.api.unit.text.UnitNames;
import dev.vfyjxf.cloudlib.api.unit.units.EnergyUnits;
import dev.vfyjxf.cloudlib.api.unit.units.FluidUnits;
import dev.vfyjxf.cloudlib.api.unit.units.GtUnits;
import dev.vfyjxf.cloudlib.api.unit.units.ItemUnits;
import dev.vfyjxf.cloudlib.api.unit.units.TimeUnits;
import dev.vfyjxf.cloudlib.api.util.Namespace;

import java.util.List;

/**
 * Samples referenced from docs/kb/10-units-math.md: the unit conversion engine and the api.math
 * geometry types.
 */
public final class UnitsMathSamples {

    private static final Namespace iron = Namespace.ofCommon("iron");

    private UnitsMathSamples() {}

    // region unit system

    /** 10-units-math: exact rational values, the approximate-origin flag, and rendered forms. */
    public static String exactRatioArithmetic() {
        Ratio oneToNine = Ratio.of(1, 9);
        Ratio exactTenth = Ratio.ofDecimal(0.1);
        Ratio lossy = Ratio.approximate(0.9);
        long whole = Ratio.parse("20").toLongExact();
        return oneToNine.describe() + " " + exactTenth + " " + lossy.isExact() + " " + whole;
    }

    /** 10-units-math: one converter built from packs, a non-fixed override and a material rule. */
    public static UnitConverter buildConverterWithPacks() {
        return UnitConverter.builder().add(TimeUnits.pack()).add(EnergyUnits.pack()).add(ItemUnits.pack())
                .add(FluidUnits.pack()).add(GtUnits.pack()).convert(EnergyUnits.eu, EnergyUnits.fe).by(8)
                .convert(ItemUnits.ingot, ItemUnits.block).forMaterial(iron).by(1, 9).build();
    }

    /** 10-units-math: same-family conversion, a cross-family bridge and a discrete split;
     * pass the {@link #buildConverterWithPacks} converter, the bridges must exist. */
    public static DiscreteResult<ItemUnits> convertAcrossFamilies(UnitConverter converter) {
        Quantity<FluidUnits> molten = converter.quantity(2, ItemUnits.ingot).toCross(FluidUnits.millibucket);
        Quantity<ItemUnits> nuggets = molten.toCross(ItemUnits.nugget);
        return nuggets.toDiscrete(ItemUnits.block);
    }

    /** 10-units-math: normalize matter to a material-tagged amount and compare across families;
     * pass the {@link #buildConverterWithPacks} converter, the base units must be registered. */
    public static boolean normalizeMaterialAmount(UnitConverter converter) {
        MaterialAmount ingots = converter.quantity(2, ItemUnits.ingot).toMaterialAmount(iron);
        MaterialAmount molten = converter.quantity(288, FluidUnits.millibucket).toMaterialAmount(iron);
        return ingots.equivalentTo(molten) && molten.to(ItemUnits.nugget).value().isIntegral();
    }

    /** 10-units-math: text rendering with custom names, a mixed-unit breakdown and lang keys. */
    public static String formatQuantityText(UnitConverter converter) {
        UnitNames names = UnitNames.builder().name(FluidUnits.millibucket, "mB")
                .name(iron, ItemUnits.ingot, "iron ingot").build();
        QuantityFormatter formatter = new QuantityFormatter(converter, names).withShortName(TimeUnits.minute, "min");
        Quantity<TimeUnits> elapsed = converter.quantity(5000, TimeUnits.second);
        List<Quantity<TimeUnits>> parts = formatter
                .decompose(elapsed, TimeUnits.hour, TimeUnits.minute, TimeUnits.second);
        return formatter.formatDecomposed(elapsed, TimeUnits.hour, TimeUnits.minute, TimeUnits.second) + " "
                + parts.size() + " " + formatter.format(converter.quantity(1, ItemUnits.block)) + " "
                + formatter.formatDecimal(converter.quantity(2, ItemUnits.ingot).to(ItemUnits.block), 3) + " "
                + formatter.ratioText(ItemUnits.ingot, ItemUnits.block) + " " + UnitComponents.langKey(TimeUnits.tick);
    }

    // endregion

    // region api.math geometry

    /** 10-units-math: the FloatRect flow — clamp into bounds, inset, re-center, round to pixels. */
    public static Rect layoutGeometry(FloatRect panel, FloatRect safeArea) {
        FloatRect clamped = panel.clampInto(safeArea).inset(2);
        FloatRect centered = FloatRect.around(clamped.center(), clamped.width(), clamped.height());
        Insets insets = Insets.symmetric(2, 4);
        return centered.toRect().move(new Pos(insets.left(), insets.bottom()));
    }

    // endregion
}
