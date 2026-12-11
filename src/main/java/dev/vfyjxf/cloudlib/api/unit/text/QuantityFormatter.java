package dev.vfyjxf.cloudlib.api.unit.text;

import dev.vfyjxf.cloudlib.api.unit.MaterialAmount;
import dev.vfyjxf.cloudlib.api.unit.Quantity;
import dev.vfyjxf.cloudlib.api.unit.Ratio;
import dev.vfyjxf.cloudlib.api.unit.Unit;
import dev.vfyjxf.cloudlib.api.unit.UnitConverter;
import dev.vfyjxf.cloudlib.api.unit.UnitValue;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.util.Checks;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Renders quantities and pure {@link UnitValue}s as human-readable text.
 * All output is exact unless {@link #formatDecimal} is used explicitly.
 * Unit display names are rendered verbatim from {@link UnitNames} without
 * automatic English plural suffixing.
 */
@NullMarked
public final class QuantityFormatter {

    public static final String APPROX_PREFIX = "\u2248";

    private final UnitConverter converter;
    private final UnitNames names;
    private final Map<Unit<?>, String> shortNames;

    public QuantityFormatter(UnitConverter converter, UnitNames names) {
        this(converter, names, Map.of());
    }

    private QuantityFormatter(UnitConverter converter, UnitNames names, Map<Unit<?>, String> shortNames) {
        Checks.checkNotNull(converter, "converter");
        Checks.checkNotNull(names, "names");
        this.converter = converter;
        this.names = names;
        this.shortNames = shortNames;
    }

    /**
     * Returns a copy of this formatter with an additional short name used by {@link #formatDecomposed}.
     */
    public QuantityFormatter withShortName(Unit<?> unit, String shortName) {
        Checks.checkNotNull(unit, "unit");
        Checks.checkNotNull(shortName, "shortName");
        Map<Unit<?>, String> copy = new HashMap<>(shortNames);
        copy.put(unit, shortName);
        return new QuantityFormatter(converter, names, Map.copyOf(copy));
    }

    /**
     * {@code 20 tick}, {@code 1 block}, {@code 1/9 block}; inexact values get an
     * {@code ≈} prefix: {@code ≈20 tick}.
     */
    public String format(Quantity<?> quantity) {
        Checks.checkNotNull(quantity, "quantity");
        return format(quantity.toValue());
    }

    public String format(UnitValue<?> amount) {
        Checks.checkNotNull(amount, "amount");
        Ratio value = amount.value();
        String name = names.name(amount.unit());
        return withApproxMarker(value, renderBody(value, name));
    }

    /**
     * Renders a material amount with its material-qualified name: {@code 2 iron ingot}.
     */
    public String format(MaterialAmount amount) {
        Checks.checkNotNull(amount, "amount");
        Ratio value = amount.value();
        String name = names.name(amount.baseUnit(), amount.material());
        return withApproxMarker(value, renderBody(value, name));
    }

    private static String withApproxMarker(Ratio value, String body) {
        return value.isExact() ? body : APPROX_PREFIX + body;
    }

    private static String renderBody(Ratio value, String name) {
        if (value.isIntegral()) {
            return value.numerator() + " " + name;
        }
        return value + " " + name;
    }

    /**
     * Approximate decimal rendering: {@code ≈0.111 block}. Integral values render exactly.
     */
    public String formatDecimal(Quantity<?> quantity, int precision) {
        Checks.checkNotNull(quantity, "quantity");
        return formatDecimal(quantity.toValue(), precision);
    }

    public String formatDecimal(UnitValue<?> amount, int precision) {
        Checks.checkNotNull(amount, "amount");
        Checks.checkArgument(precision > 0, "precision must be positive: %s", precision);
        Ratio value = amount.value();
        if (value.isIntegral()) return format(amount);
        String name = names.name(amount.unit());
        BigDecimal decimal = new BigDecimal(value.numerator())
                .divide(new BigDecimal(value.denominator()), new MathContext(precision, RoundingMode.HALF_UP));
        return APPROX_PREFIX + decimal.stripTrailingZeros().toPlainString() + " " + name;
    }

    /**
     * Exact greedy mixed-unit breakdown along a descending chain:
     * {@code 5000 second} with {@code (hour, minute, second)} -> {@code [1 hour, 23 minute, 20 second]}.
     * Zero-amount elements are skipped. The chain is compile-time checked to be same-family.
     */
    @SafeVarargs
    public final <F> List<Quantity<F>> decompose(Quantity<F> quantity, Unit<F>... chain) {
        return decompose(quantity, null, chain);
    }

    @SafeVarargs
    public final <F> List<Quantity<F>> decompose(
        Quantity<F> quantity,
        @Nullable Namespace material,
        Unit<F>... chain
    ) {
        Checks.checkNotNull(quantity, "quantity");
        return decompose(quantity.toValue(), material, chain);
    }

    @SafeVarargs
    public final <F> List<Quantity<F>> decompose(
        UnitValue<F> amount,
        @Nullable Namespace material,
        Unit<F>... chain
    ) {
        Checks.checkNotNull(amount, "amount");
        Checks.checkNotNull(chain, "chain");
        Checks.checkArgument(chain.length > 0, "chain can't be empty");
        List<Quantity<F>> result = new ArrayList<>();
        Ratio remaining = amount.value();
        Unit<F> remainingUnit = amount.unit();
        for (int i = 0; i < chain.length; i++) {
            Unit<F> target = Checks.checkNotNull(chain[i], "chain element");
            Ratio converted = converter.convertValue(remaining, remainingUnit, target, material).value();
            if (i == chain.length - 1) {
                if (!converted.isZero()) {
                    result.add(Quantity.of(converted, target, converter));
                }
            } else {
                long whole = converted.floor();
                if (whole != 0) {
                    result.add(Quantity.of(Ratio.of(whole), target, converter));
                    Ratio used = converter.convertValue(Ratio.of(whole), target, remainingUnit, material).value();
                    remaining = remaining.subtract(used);
                }
            }
        }
        if (result.isEmpty()) {
            result.add(Quantity.of(Ratio.zero, chain[chain.length - 1], converter));
        }
        return List.copyOf(result);
    }

    /**
     * Short-form decomposed rendering: {@code "1h 23m 20s"}.
     */
    @SafeVarargs
    public final <F> String formatDecomposed(Quantity<F> quantity, Unit<F>... chain) {
        return formatDecomposed(quantity, null, chain);
    }

    @SafeVarargs
    public final <F> String formatDecomposed(
        Quantity<F> quantity,
        @Nullable Namespace material,
        Unit<F>... chain
    ) {
        Checks.checkNotNull(quantity, "quantity");
        return formatDecomposed(quantity.toValue(), material, chain);
    }

    @SafeVarargs
    public final <F> String formatDecomposed(
        UnitValue<F> amount,
        @Nullable Namespace material,
        Unit<F>... chain
    ) {
        return decompose(amount, material, chain).stream()
                .map(element -> valueText(element.value()) + shortName(element.unit()))
                .collect(Collectors.joining(" "));
    }

    /**
     * The exact ratio between two units: {@code ratioText(ingot, block)} -> {@code "1:9"}.
     */
    public String ratioText(Unit<?> a, Unit<?> b) {
        return ratioText(a, b, null);
    }

    public String ratioText(Unit<?> a, Unit<?> b, @Nullable Namespace material) {
        return converter.convertValue(Ratio.one, a, b, material).value().describe();
    }

    public String shortName(Unit<?> unit) {
        String registered = shortNames.get(unit);
        if (registered != null) return registered;
        String name = names.name(unit);
        return name.isEmpty() ? unit.id().path() : name.substring(0, 1);
    }

    private static String valueText(Ratio value) {
        if (value.isIntegral()) return value.numerator().toString();
        return value.toString();
    }
}
