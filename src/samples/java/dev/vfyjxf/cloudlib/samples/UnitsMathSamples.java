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
import dev.vfyjxf.cloudlib.api.unit.UnitValue;
import dev.vfyjxf.cloudlib.api.unit.preset.EnergyUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.FluidUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.GtUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.ItemUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.TimeUnit;
import dev.vfyjxf.cloudlib.api.unit.text.QuantityFormatter;
import dev.vfyjxf.cloudlib.api.unit.text.UnitComponents;
import dev.vfyjxf.cloudlib.api.unit.text.UnitNames;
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
        return UnitConverter.builder().add(TimeUnit.pack()).add(EnergyUnit.pack()).add(ItemUnit.pack())
                .add(FluidUnit.pack()).add(GtUnit.pack()).convert(EnergyUnit.eu, EnergyUnit.fe).by(8)
                .convert(ItemUnit.ingot, ItemUnit.block).forMaterial(iron).by(1, 9).build();
    }

    /** 10-units-math: same-family conversion, a cross-family bridge and a discrete split;
     * pass the {@link #buildConverterWithPacks} converter, the bridges must exist. */
    public static DiscreteResult<ItemUnit> convertAcrossFamilies(UnitConverter converter) {
        UnitValue<FluidUnit> molten = converter.convert(UnitValue.of(2, ItemUnit.ingot), FluidUnit.millibucket);
        Quantity<ItemUnit> nuggets = molten.bind(converter).toCross(ItemUnit.nugget);
        return nuggets.toDiscrete(ItemUnit.block);
    }

    /** 10-units-math: normalize matter to a material-tagged amount and compare across families;
     * pass the {@link #buildConverterWithPacks} converter, the base units must be registered. */
    public static boolean normalizeMaterialAmount(UnitConverter converter) {
        MaterialAmount ingots = converter.quantity(2, ItemUnit.ingot).toMaterialAmount(iron);
        MaterialAmount molten = converter.quantity(288, FluidUnit.millibucket).toMaterialAmount(iron);
        return ingots.equivalentTo(molten) && molten.to(ItemUnit.nugget).value().isIntegral();
    }

    /** 10-units-math: text rendering with custom names, a mixed-unit breakdown and lang keys. */
    public static String formatQuantityText(UnitConverter converter) {
        UnitNames names = UnitNames.builder().name(FluidUnit.millibucket, "mB")
                .name(iron, ItemUnit.ingot, "iron ingot").build();
        QuantityFormatter formatter = new QuantityFormatter(converter, names).withShortName(TimeUnit.minute, "min");
        Quantity<TimeUnit> elapsed = converter.quantity(5000, TimeUnit.second);
        List<Quantity<TimeUnit>> parts = formatter
                .decompose(elapsed, TimeUnit.hour, TimeUnit.minute, TimeUnit.second);
        return formatter.formatDecomposed(elapsed, TimeUnit.hour, TimeUnit.minute, TimeUnit.second) + " "
                + parts.size() + " " + formatter.format(converter.quantity(1, ItemUnit.block)) + " "
                + formatter.formatDecimal(converter.quantity(2, ItemUnit.ingot).to(ItemUnit.block), 3) + " "
                + formatter.ratioText(ItemUnit.ingot, ItemUnit.block) + " " + UnitComponents.langKey(TimeUnit.tick);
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
