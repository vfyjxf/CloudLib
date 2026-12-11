package dev.vfyjxf.cloudlib.api.unit.preset;

import dev.vfyjxf.cloudlib.api.unit.Ratio;
import dev.vfyjxf.cloudlib.api.unit.UnitConverter;
import dev.vfyjxf.cloudlib.api.unit.UnitPack;
import dev.vfyjxf.cloudlib.api.unit.UnitRule;
import org.eclipse.collections.api.factory.Lists;
import org.eclipse.collections.api.list.ImmutableList;
import org.jspecify.annotations.NullMarked;

import java.util.List;

/**
 * Tinkers' Construct 3 smeltery conventions (1.18+): anchor bridges 1 ingot = 90 mB
 * and 1 gem = 100 mB. Derived forms (nugget 10 mB, block 810 mB) flow automatically
 * through {@link ItemUnit}'s intra-family rules so per-material overrides remain conserved.
 *
 * <p>Conflicts with {@link GtUnit} by design via the fixed {@code ingot <-> millibucket} bridge.
 */
@NullMarked
public final class TicUnit {

    public static final ImmutableList<UnitRule> rules = Lists.immutable.of(
        UnitRule.fixedBridge(ItemUnit.ingot, FluidUnit.millibucket, Ratio.of(90)),
        UnitRule.fixedBridge(ItemUnit.gem, FluidUnit.millibucket, Ratio.of(100))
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

    private TicUnit() {}
}
