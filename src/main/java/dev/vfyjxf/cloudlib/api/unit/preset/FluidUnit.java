package dev.vfyjxf.cloudlib.api.unit.preset;

import dev.vfyjxf.cloudlib.api.unit.Ratio;
import dev.vfyjxf.cloudlib.api.unit.Unit;
import dev.vfyjxf.cloudlib.api.unit.UnitConverter;
import dev.vfyjxf.cloudlib.api.unit.UnitFamily;
import dev.vfyjxf.cloudlib.api.unit.UnitPack;
import dev.vfyjxf.cloudlib.api.unit.UnitRule;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import org.eclipse.collections.api.factory.Lists;
import org.eclipse.collections.api.list.ImmutableList;
import org.jspecify.annotations.NullMarked;

import java.util.List;

/**
 * Units of fluid matter. This class itself is the family marker type.
 *
 * <p>{@link #bottle} defaults to the vanilla cauldron convention ({@code 1 bucket = 3 bottle},
 * i.e. {@code 1000/3 mB}) as a non-fixed rule so modpacks or mods (e.g. Create's 250 mB bottle)
 * can override {@code bucket -> bottle} cleanly via {@code convert(FluidUnit.bucket, FluidUnit.bottle).by(4)}.
 */
@NullMarked
public final class FluidUnit {

    public static final UnitFamily<FluidUnit> family = UnitFamily.matter(Namespace.ofMc("fluid"));

    public static final Unit<FluidUnit> millibucket = Unit.of(family, Namespace.ofMc("millibucket"));
    public static final Unit<FluidUnit> bucket = Unit.of(family, Namespace.ofMc("bucket"));
    public static final Unit<FluidUnit> bottle = Unit.of(family, Namespace.ofMc("bottle"));
    public static final Unit<FluidUnit> droplet = Unit.of(family, Namespace.ofMc("droplet"));

    /**
     * The conventional base unit of this family, for use with {@code baseUnit(...)}.
     */
    public static final Unit<FluidUnit> base = millibucket;

    public static final ImmutableList<UnitRule> rules = Lists.immutable.of(
        UnitRule.matter(bucket, millibucket, Ratio.of(1000)),
        UnitRule.matter(bucket, bottle, Ratio.of(3))
    );

    /**
     * Unmodifiable {@link List} view of {@link #rules}, for consumers working with
     * plain Java collections.
     */
    public static final List<UnitRule> rulesAsList = rules.castToList();

    /**
     * The predefined bundle for {@link UnitConverter.Builder#add}: rules plus the
     * base unit ({@link #base}).
     */
    public static UnitPack pack() {
        return UnitPack.of(rules, base);
    }

    private FluidUnit() {}
}
