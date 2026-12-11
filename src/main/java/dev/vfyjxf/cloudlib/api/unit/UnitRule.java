package dev.vfyjxf.cloudlib.api.unit;

import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.util.Checks;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * A declarative conversion rule, consumable in bulk via
 * {@link UnitConverter.Builder#rules(java.lang.Iterable)}.
 *
 * <p>Exact rules ({@code ratio.isExact()}) are always bidirectional and participate in
 * build-time conservation validation. Approximate/lossy rules ({@code !ratio.isExact()})
 * are one-way by default unless {@code bidirectional} is explicitly enabled.
 */
@NullMarked
public record UnitRule(
    Unit<?> from,
    Unit<?> to,
    Ratio ratio,
    Kind kind,
    boolean fixed,
    boolean bidirectional,
    @Nullable Namespace material
) {

    public enum Kind {
        /**
         * Same-family rule for measure families.
         */
        rule,
        /**
         * Same-family rule for matter families, optionally material specific.
         */
        matter,
        /**
         * Cross-family bridge, optionally material specific.
         */
        bridge
    }

    public static <F> UnitRule rule(Unit<F> from, Unit<F> to, Ratio ratio) {
        return new UnitRule(from, to, ratio, Kind.rule, false, ratio.isExact(), null);
    }

    public static <F> UnitRule fixedRule(Unit<F> from, Unit<F> to, Ratio ratio) {
        return new UnitRule(from, to, ratio, Kind.rule, true, ratio.isExact(), null);
    }

    public static <F> UnitRule matter(Unit<F> from, Unit<F> to, Ratio ratio) {
        return new UnitRule(from, to, ratio, Kind.matter, false, ratio.isExact(), null);
    }

    public static <F> UnitRule matter(Namespace material, Unit<F> from, Unit<F> to, Ratio ratio) {
        return new UnitRule(from, to, ratio, Kind.matter, false, ratio.isExact(), material);
    }

    public static <F, T> UnitRule bridge(Unit<F> from, Unit<T> to, Ratio ratio) {
        return new UnitRule(from, to, ratio, Kind.bridge, false, ratio.isExact(), null);
    }

    public static <F, T> UnitRule bridge(Namespace material, Unit<F> from, Unit<T> to, Ratio ratio) {
        return new UnitRule(from, to, ratio, Kind.bridge, false, ratio.isExact(), material);
    }

    /**
     * A bridge that can never be overridden by a later rule for the same pair;
     * used by convention packs whose ratios must not mix silently.
     */
    public static <F, T> UnitRule fixedBridge(Unit<F> from, Unit<T> to, Ratio ratio) {
        return new UnitRule(from, to, ratio, Kind.bridge, true, ratio.isExact(), null);
    }

    public static <F, T> UnitRule fixedBridge(Namespace material, Unit<F> from, Unit<T> to, Ratio ratio) {
        return new UnitRule(from, to, ratio, Kind.bridge, true, ratio.isExact(), material);
    }

    /**
     * A one-way lossy conversion rule within the same family.
     */
    public static <F> UnitRule lossy(Unit<F> from, Unit<F> to, Ratio ratio) {
        Checks.checkArgument(!ratio.isExact(), "Lossy rule requires an approximate Ratio");
        return new UnitRule(from, to, ratio, from.family().isMatter() ? Kind.matter : Kind.rule, false, false, null);
    }

    /**
     * A one-way lossy bridge across families.
     */
    public static <F, T> UnitRule lossyBridge(Unit<F> from, Unit<T> to, Ratio ratio) {
        Checks.checkArgument(!ratio.isExact(), "Lossy bridge requires an approximate Ratio");
        return new UnitRule(from, to, ratio, Kind.bridge, false, false, null);
    }

    public UnitRule {
        Checks.checkNotNull(from, "from");
        Checks.checkNotNull(to, "to");
        Checks.checkNotNull(ratio, "ratio");
        Checks.checkNotNull(kind, "kind");
        Checks.checkArgument(
            !ratio.isExact() || bidirectional,
            "Exact conversion rules must be bidirectional"
        );
    }
}
