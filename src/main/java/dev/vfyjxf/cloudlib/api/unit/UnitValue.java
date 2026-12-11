package dev.vfyjxf.cloudlib.api.unit;

import dev.vfyjxf.cloudlib.util.Checks;
import org.jspecify.annotations.NullMarked;

import java.math.BigInteger;

/**
 * A pure, converter-free exact value paired with its {@link Unit}.
 *
 * <p>Use {@code UnitValue} in stateless resolvers, recipe models, caches, and
 * serialized payloads where no specific {@link UnitConverter} should be baked in.
 * Bind to a converter via {@link #bind(UnitConverter)} or pass directly to
 * {@link UnitConverter#convert(UnitValue, Unit)} when performing conversions.
 *
 * @param <F> phantom family marker, see {@link UnitFamily}
 */
@NullMarked
public record UnitValue<F>(Ratio value, Unit<F> unit) {

    public static <F> UnitValue<F> of(long amount, Unit<F> unit) {
        return new UnitValue<>(Ratio.of(amount), unit);
    }

    public static <F> UnitValue<F> of(Ratio value, Unit<F> unit) {
        return new UnitValue<>(value, unit);
    }

    public UnitValue {
        Checks.checkNotNull(value, "value");
        Checks.checkNotNull(unit, "unit");
    }

    public boolean isExact() {
        return value.isExact();
    }

    public boolean isZero() {
        return value.isZero();
    }

    public UnitValue<F> add(UnitValue<F> other) {
        Checks.checkNotNull(other, "other");
        Checks.checkArgument(
            unit.equals(other.unit),
            "Cannot add different units without a converter: %s vs %s",
            unit.id(),
            other.unit.id()
        );
        return new UnitValue<>(value.add(other.value), unit);
    }

    public UnitValue<F> subtract(UnitValue<F> other) {
        Checks.checkNotNull(other, "other");
        Checks.checkArgument(
            unit.equals(other.unit),
            "Cannot subtract different units without a converter: %s vs %s",
            unit.id(),
            other.unit.id()
        );
        return new UnitValue<>(value.subtract(other.value), unit);
    }

    public UnitValue<F> multiply(Ratio factor) {
        return new UnitValue<>(value.multiply(factor), unit);
    }

    public UnitValue<F> multiply(long factor) {
        return new UnitValue<>(value.multiply(factor), unit);
    }

    public UnitValue<F> divide(Ratio divisor) {
        return new UnitValue<>(value.divide(divisor), unit);
    }

    public UnitValue<F> divide(long divisor) {
        return new UnitValue<>(value.divide(divisor), unit);
    }

    public UnitValue<F> negate() {
        return new UnitValue<>(value.negate(), unit);
    }

    public long toLongExact() {
        return value.toLongExact();
    }

    public long floor() {
        return value.floor();
    }

    public BigInteger floorBig() {
        return value.floorBig();
    }

    public double toDouble() {
        return value.toDouble();
    }

    /**
     * Binds this pure value to a {@link UnitConverter} for fluent chained conversions.
     */
    public Quantity<F> bind(UnitConverter converter) {
        return Quantity.of(this, converter);
    }

    @Override
    public String toString() {
        return value + " " + unit.id();
    }
}
