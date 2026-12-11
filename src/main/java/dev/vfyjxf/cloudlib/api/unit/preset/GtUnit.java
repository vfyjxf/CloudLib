package dev.vfyjxf.cloudlib.api.unit.preset;

import dev.vfyjxf.cloudlib.api.unit.Ratio;
import dev.vfyjxf.cloudlib.api.unit.Unit;
import dev.vfyjxf.cloudlib.api.unit.UnitConverter;
import dev.vfyjxf.cloudlib.api.unit.UnitPack;
import dev.vfyjxf.cloudlib.api.unit.UnitRule;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import org.eclipse.collections.api.factory.Lists;
import org.eclipse.collections.api.list.ImmutableList;
import org.jspecify.annotations.NullMarked;

import java.util.List;

/**
 * GregTech conventions (GTCEu / GT Modern): fluid amounts in liters, exactly
 * 1 L = 1 mB; item forms: plate = 1 ingot, rod = 1/2 ingot, gear = 4 ingots;
 * anchor bridges: 1 ingot = 144 mB, 1 dust = 144 mB.
 *
 * <p>Derived forms (block 1296 mB, nugget 16 mB, small dust 36 mB, tiny dust 16 mB,
 * plate 144 mB, rod 72 mB, gear 576 mB) flow automatically through intra-family
 * definitions without redundant cross-family bridges, preserving conservation of matter
 * even under per-material overrides such as 4-ingot blocks.
 *
 * <p>Conflicts with {@link TicUnit} by design via the fixed {@code ingot <-> millibucket} bridge.
 */
@NullMarked
public final class GtUnit {

    /**
     * GregTech's fluid display unit; exactly 1 liter = 1 millibucket.
     */
    public static final Unit<FluidUnit> liter = Unit.of(FluidUnit.family, Namespace.ofMc("liter"));

    public static final ImmutableList<UnitRule> rules = Lists.immutable.of(
        UnitRule.fixedRule(liter, FluidUnit.millibucket, Ratio.of(1)),
        UnitRule.fixedBridge(ItemUnit.ingot, FluidUnit.millibucket, Ratio.of(144)),
        UnitRule.fixedBridge(ItemUnit.dust, FluidUnit.millibucket, Ratio.of(144)),
        UnitRule.matter(ItemUnit.plate, ItemUnit.ingot, Ratio.of(1)),
        UnitRule.matter(ItemUnit.rod, ItemUnit.ingot, Ratio.of(1, 2)),
        UnitRule.matter(ItemUnit.gear, ItemUnit.ingot, Ratio.of(4))
    );

    /**
     * Unmodifiable {@link List} view of {@link #rules}, for consumers working with
     * plain Java collections.
     */
    public static final List<UnitRule> rulesAsList = rules.castToList();

    /**
     * The predefined bundle for {@link UnitConverter.Builder#add}: rules only,
     * convention packs carry no base unit.
     */
    public static UnitPack pack() {
        return UnitPack.of(rules);
    }

    private GtUnit() {}
}
