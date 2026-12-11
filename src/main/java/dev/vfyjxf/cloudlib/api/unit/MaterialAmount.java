package dev.vfyjxf.cloudlib.api.unit;

import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.util.Checks;
import org.jspecify.annotations.NullMarked;

import java.util.Objects;

/**
 * An amount of a specific material, normalized to the base unit of a matter family.
 * Two amounts of the same material can be compared, added, and subtracted across
 * families and units (1 iron ingot ≡ 144 mB molten iron ≡ 9 iron nuggets), and
 * converted back to any unit as a conversion hub.
 */
@NullMarked
public final class MaterialAmount implements Comparable<MaterialAmount> {

    private final Namespace material;
    private final Ratio value;
    private final Unit<?> baseUnit;
    private final UnitConverter converter;

    MaterialAmount(Namespace material, Ratio value, Unit<?> baseUnit, UnitConverter converter) {
        Checks.checkNotNull(material, "material");
        Checks.checkNotNull(value, "value");
        Checks.checkNotNull(baseUnit, "baseUnit");
        Checks.checkNotNull(converter, "converter");
        this.material = material;
        this.value = value;
        this.baseUnit = baseUnit;
        this.converter = converter;
    }

    /**
     * The material identity (iron ≠ copper).
     */
    public Namespace material() {
        return material;
    }

    /**
     * The exact value counted in the family's base unit.
     */
    public Ratio value() {
        return value;
    }

    public Unit<?> baseUnit() {
        return baseUnit;
    }

    public boolean isExact() {
        return value.isExact();
    }

    /**
     * Whether the other amount expresses the same amount of the same material:
     * materials must be equal and the values must match after converting the other
     * amount into this amount's base unit (bridges included).
     */
    public boolean equivalentTo(MaterialAmount other) {
        Checks.checkNotNull(other, "other");
        if (!material.equals(other.material)) return false;
        if (baseUnit.equals(other.baseUnit)) return value.equals(other.value);
        Ratio converted = converter.convert(other.value, other.baseUnit, baseUnit, material).value();
        return value.equals(converted);
    }

    /**
     * Adds another amount of the same material (converting across families if needed).
     */
    public MaterialAmount add(MaterialAmount other) {
        Checks.checkNotNull(other, "other");
        Checks.checkArgument(
            material.equals(other.material),
            "Cannot add different materials: %s vs %s",
            material,
            other.material
        );
        Ratio otherInBase = baseUnit.equals(other.baseUnit)
                ? other.value
                : converter.convert(other.value, other.baseUnit, baseUnit, material).value();
        return new MaterialAmount(material, value.add(otherInBase), baseUnit, converter);
    }

    /**
     * Subtracts another amount of the same material (converting across families if needed).
     */
    public MaterialAmount subtract(MaterialAmount other) {
        Checks.checkNotNull(other, "other");
        Checks.checkArgument(
            material.equals(other.material),
            "Cannot subtract different materials: %s vs %s",
            material,
            other.material
        );
        Ratio otherInBase = baseUnit.equals(other.baseUnit)
                ? other.value
                : converter.convert(other.value, other.baseUnit, baseUnit, material).value();
        return new MaterialAmount(material, value.subtract(otherInBase), baseUnit, converter);
    }

    @Override
    public int compareTo(MaterialAmount other) {
        Checks.checkNotNull(other, "other");
        Checks.checkArgument(
            material.equals(other.material),
            "Cannot compare different materials: %s vs %s",
            material,
            other.material
        );
        Ratio otherInBase = baseUnit.equals(other.baseUnit)
                ? other.value
                : converter.convert(other.value, other.baseUnit, baseUnit, material).value();
        return value.compareTo(otherInBase);
    }

    /**
     * Converts this amount into any unit as a bound {@link Quantity}; material-specific rules apply.
     */
    public <F> Quantity<F> to(Unit<F> target) {
        Checks.checkNotNull(target, "target");
        return converter.convert(value, baseUnit, target, material);
    }

    /**
     * Converts this amount into any unit as a pure {@link UnitValue}; material-specific rules apply.
     */
    public <F> UnitValue<F> toValue(Unit<F> target) {
        Checks.checkNotNull(target, "target");
        return converter.convertValue(value, baseUnit, target, material);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof MaterialAmount other)) return false;
        return material.equals(other.material) && value.equals(other.value) && baseUnit.equals(other.baseUnit);
    }

    @Override
    public int hashCode() {
        return Objects.hash(material, value, baseUnit);
    }

    @Override
    public String toString() {
        return value + " " + baseUnit.id() + " of " + material;
    }
}
