package dev.vfyjxf.cloudlib.api.unit;

import dev.vfyjxf.cloudlib.api.unit.text.QuantityFormatter;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.util.Checks;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.math.BigInteger;
import java.util.Objects;

/**
 * A {@link UnitValue} bound to a {@link UnitConverter} for chained conversions.
 *
 * @param <F> phantom family marker; same-family operations are compile-time enforced
 */
@NullMarked
public final class Quantity<F> {

    public static <F> Quantity<F> of(Ratio value, Unit<F> unit, UnitConverter converter) {
        return new Quantity<>(UnitValue.of(value, unit), converter);
    }

    public static <F> Quantity<F> of(UnitValue<F> amount, UnitConverter converter) {
        return new Quantity<>(amount, converter);
    }

    private final UnitValue<F> amount;
    private final UnitConverter converter;

    private Quantity(UnitValue<F> amount, UnitConverter converter) {
        Checks.checkNotNull(amount, "amount");
        Checks.checkNotNull(converter, "converter");
        this.amount = amount;
        this.converter = converter;
    }

    public UnitValue<F> toValue() {
        return amount;
    }

    public Ratio value() {
        return amount.value();
    }

    public Unit<F> unit() {
        return amount.unit();
    }

    public UnitConverter converter() {
        return converter;
    }

    /**
     * Whether the value has an exact origin: false once any hop of the conversion
     * chain that produced it went through an approximate rule.
     */
    public boolean isExact() {
        return amount.isExact();
    }

    /**
     * Normalizes this quantity into a {@link MaterialAmount}: converts it to the
     * family's registered base unit (material-specific rules apply) and tags it
     * with the material. Throws if the family has no base unit registered.
     */
    public MaterialAmount toMaterialAmount(Namespace material) {
        Checks.checkNotNull(material, "material");
        return converter.materialAmount(amount, material);
    }

    /**
     * Converts to another unit of the same family (strictly intra-family).
     */
    public Quantity<F> to(Unit<F> target) {
        return to(target, null);
    }

    public Quantity<F> to(Unit<F> target, @Nullable Namespace material) {
        return converter.convert(amount.value(), amount.unit(), target, material);
    }

    /**
     * Converts to a unit of another family through registered cross-family bridges.
     */
    public <T> Quantity<T> toCross(Unit<T> target) {
        return toCross(target, null);
    }

    public <T> Quantity<T> toCross(Unit<T> target, @Nullable Namespace material) {
        return converter.convert(amount.value(), amount.unit(), target, material);
    }

    /**
     * Adds another quantity of the same family, auto-converting it to this quantity's unit.
     */
    public Quantity<F> add(Quantity<F> other) {
        return add(other, null);
    }

    public Quantity<F> add(Quantity<F> other, @Nullable Namespace material) {
        Checks.checkNotNull(other, "other");
        Quantity<F> converted = converter.convert(other.value(), other.unit(), unit(), material);
        return new Quantity<>(UnitValue.of(value().add(converted.value()), unit()), converter);
    }

    public Quantity<F> subtract(Quantity<F> other) {
        return subtract(other, null);
    }

    public Quantity<F> subtract(Quantity<F> other, @Nullable Namespace material) {
        Checks.checkNotNull(other, "other");
        Quantity<F> converted = converter.convert(other.value(), other.unit(), unit(), material);
        return new Quantity<>(UnitValue.of(value().subtract(converted.value()), unit()), converter);
    }

    public Quantity<F> multiply(Ratio factor) {
        return new Quantity<>(amount.multiply(factor), converter);
    }

    public Quantity<F> multiply(long factor) {
        return new Quantity<>(amount.multiply(factor), converter);
    }

    public Quantity<F> divide(Ratio divisor) {
        return new Quantity<>(amount.divide(divisor), converter);
    }

    public Quantity<F> divide(long divisor) {
        return new Quantity<>(amount.divide(divisor), converter);
    }

    /**
     * Returns the exact integral value, or throws if not integral.
     */
    public long toLongExact() {
        return amount.toLongExact();
    }

    public long floor() {
        return amount.floor();
    }

    public BigInteger floorBig() {
        return amount.floorBig();
    }

    public double toDouble() {
        return amount.toDouble();
    }

    /**
     * Splits this quantity into whole units of {@code target} plus a remainder
     * expressed in this quantity's unit.
     */
    public DiscreteResult<F> toDiscrete(Unit<F> target) {
        return toDiscrete(target, null);
    }

    public DiscreteResult<F> toDiscrete(Unit<F> target, @Nullable Namespace material) {
        return converter.convertDiscrete(amount, target, material);
    }

    public String format() {
        return converter.formatter().format(this);
    }

    public String format(QuantityFormatter formatter) {
        Checks.checkNotNull(formatter, "formatter");
        return formatter.format(this);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Quantity<?> other)) return false;
        return amount.equals(other.amount);
    }

    @Override
    public int hashCode() {
        return Objects.hash(amount);
    }

    @Override
    public String toString() {
        return amount.toString();
    }
}
