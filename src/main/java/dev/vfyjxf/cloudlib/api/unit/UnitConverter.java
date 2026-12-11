package dev.vfyjxf.cloudlib.api.unit;

import dev.vfyjxf.cloudlib.api.unit.exception.NoConversionPathException;
import dev.vfyjxf.cloudlib.api.unit.exception.RuleConflictException;
import dev.vfyjxf.cloudlib.api.unit.text.QuantityFormatter;
import dev.vfyjxf.cloudlib.api.unit.text.UnitNames;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.util.Checks;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Immutable, conservation-enforcing unit conversion engine.
 *
 * <p>Exact rules are compiled at {@link Builder#build()} time into two orthogonal layers:
 * <ol>
 *     <li><b>Intra-family potential forest</b>: every connected component within a family
 *     is compiled to exact scales relative to a canonical component root; any conflicting
 *     exact cycle is rejected at build time, and same-family conversions resolve in O(1)
 *     without ever routing through another family.</li>
 *     <li><b>Cross-family anchor bridge graph</b>: cross-family exact bridges reduce to
 *     connections between component roots and are likewise validated for cycle consistency
 *     at build time, guaranteeing path-independent conservation of matter across families.</li>
 * </ol>
 *
 * <p>Approximate (lossy) rules are isolated in a separate fallback layer: they are one-way
 * by default (unless explicitly declared {@link Builder.RuleStep#bidirectional()}), never
 * shadow exact paths, and propagate {@code exact = false}.
 */
@NullMarked
public final class UnitConverter {

    public static Builder builder() {
        return new Builder();
    }

    private record EdgeKey(Unit<?> from, Unit<?> to, @Nullable Namespace material) {}

    private record UnorderedPair(Unit<?> a, Unit<?> b) {
        static UnorderedPair of(Unit<?> u1, Unit<?> u2) {
            return u1.id().toString().compareTo(u2.id().toString()) <= 0
                    ? new UnorderedPair(u1, u2)
                    : new UnorderedPair(u2, u1);
        }
    }

    private record RuleDef(Ratio ratio, boolean fixed, boolean bidirectional) {}

    private record DirectedEdge(Unit<?> to, Ratio ratio) {}

    private record ComponentScale(Unit<?> root, Ratio scaleToRoot) {
        static ComponentScale self(Unit<?> unit) {
            return new ComponentScale(unit, Ratio.one);
        }
    }

    private record CompiledScope(
        Map<Unit<?>, ComponentScale> familyTable,
        Map<Unit<?>, ComponentScale> bridgeTable
    ) {}

    private record MemoKey(Unit<?> from, Unit<?> to, @Nullable Namespace material) {}

    private record SearchNode(Unit<?> unit, Ratio ratio) {}

    private final Map<EdgeKey, RuleDef> exactFamilyRules;
    private final Map<EdgeKey, RuleDef> exactBridges;
    private final Map<EdgeKey, RuleDef> lossyRules;
    private final Map<UnitFamily<?>, Unit<?>> baseUnits;

    private final CompiledScope genericScope;
    private final Map<Namespace, CompiledScope> materialScopes;
    private final Map<MemoKey, Ratio> lossyMemo = new ConcurrentHashMap<>();
    private final QuantityFormatter formatter;

    private UnitConverter(
        Map<EdgeKey, RuleDef> exactFamilyRules,
        Map<EdgeKey, RuleDef> exactBridges,
        Map<EdgeKey, RuleDef> lossyRules,
        Map<UnitFamily<?>, Unit<?>> baseUnits,
        CompiledScope genericScope,
        Map<Namespace, CompiledScope> materialScopes
    ) {
        this.exactFamilyRules = exactFamilyRules;
        this.exactBridges = exactBridges;
        this.lossyRules = lossyRules;
        this.baseUnits = baseUnits;
        this.genericScope = genericScope;
        this.materialScopes = materialScopes;
        this.formatter = new QuantityFormatter(this, UnitNames.defaults());
    }

    /**
     * Returns a mutable {@link Builder} pre-populated with all rules and base units
     * of this converter, allowing downstream plugins or modpacks to derive and override
     * non-fixed conventions cleanly.
     */
    public Builder toBuilder() {
        return new Builder(exactFamilyRules, exactBridges, lossyRules, baseUnits);
    }

    /**
     * The default formatter backed by {@link UnitNames#defaults()}.
     */
    public QuantityFormatter formatter() {
        return formatter;
    }

    public <F> Quantity<F> quantity(long amount, Unit<F> unit) {
        return Quantity.of(Ratio.of(amount), unit, this);
    }

    public <F> Quantity<F> quantity(Ratio value, Unit<F> unit) {
        return Quantity.of(value, unit, this);
    }

    public <F> Quantity<F> quantity(UnitValue<F> value) {
        return Quantity.of(value, this);
    }

    public <F, T> Quantity<T> convert(long amount, Unit<F> from, Unit<T> to) {
        return convert(Ratio.of(amount), from, to, null);
    }

    public <F, T> Quantity<T> convert(long amount, Unit<F> from, Unit<T> to, @Nullable Namespace material) {
        return convert(Ratio.of(amount), from, to, material);
    }

    public <F, T> Quantity<T> convert(Ratio value, Unit<F> from, Unit<T> to) {
        return convert(value, from, to, null);
    }

    public <F, T> Quantity<T> convert(Ratio value, Unit<F> from, Unit<T> to, @Nullable Namespace material) {
        return Quantity.of(convertValue(value, from, to, material), this);
    }

    /**
     * Converts a pure {@link UnitValue} to another unit (same-family or cross-family),
     * returning a pure {@link UnitValue}.
     */
    public <F, T> UnitValue<T> convert(UnitValue<F> value, Unit<T> to) {
        return convert(value, to, null);
    }

    public <F, T> UnitValue<T> convert(UnitValue<F> value, Unit<T> to, @Nullable Namespace material) {
        Checks.checkNotNull(value, "value");
        return convertValue(value.value(), value.unit(), to, material);
    }

    public <F, T> UnitValue<T> convertValue(Ratio value, Unit<F> from, Unit<T> to, @Nullable Namespace material) {
        Checks.checkNotNull(value, "value");
        Checks.checkNotNull(from, "from");
        Checks.checkNotNull(to, "to");
        Ratio ratio = resolveRatio(from, to, material);
        return UnitValue.of(value.multiply(ratio), to);
    }

    /**
     * Splits a pure {@link UnitValue} into whole units of {@code target} plus a remainder
     * expressed in the source unit.
     */
    public <F> DiscreteResult<F> convertDiscrete(UnitValue<F> source, Unit<F> target) {
        return convertDiscrete(source, target, null);
    }

    public <F> DiscreteResult<F> convertDiscrete(
        UnitValue<F> source,
        Unit<F> target,
        @Nullable Namespace material
    ) {
        Checks.checkNotNull(source, "source");
        Checks.checkNotNull(target, "target");
        Ratio converted = resolveRatio(source.unit(), target, material);
        Ratio inTarget = source.value().multiply(converted);
        long amount = inTarget.floor();
        Ratio remainderInTarget = inTarget.subtract(Ratio.of(amount));
        Ratio remainderInSource = remainderInTarget.multiply(resolveRatio(target, source.unit(), material));
        Quantity<F> remainder = Quantity.of(remainderInSource, source.unit(), this);
        return new DiscreteResult<>(amount, remainder, remainderInSource.isZero());
    }

    /**
     * Normalizes an amount of matter into a {@link MaterialAmount}: converts it to the
     * family's registered base unit (material-specific rules apply) and tags it with the material.
     */
    public <F> MaterialAmount materialAmount(long amount, Unit<F> unit, Namespace material) {
        return materialAmount(Ratio.of(amount), unit, material);
    }

    public <F> MaterialAmount materialAmount(UnitValue<F> value, Namespace material) {
        Checks.checkNotNull(value, "value");
        return materialAmount(value.value(), value.unit(), material);
    }

    public <F> MaterialAmount materialAmount(Ratio value, Unit<F> unit, Namespace material) {
        Checks.checkNotNull(value, "value");
        Checks.checkNotNull(unit, "unit");
        Checks.checkNotNull(material, "material");
        Unit<?> base = baseUnits.get(unit.family());
        if (base == null) {
            throw new IllegalStateException("No base unit registered for family " + unit.family().id());
        }
        Ratio baseValue = convertValue(value, unit, base, material).value();
        return new MaterialAmount(material, baseValue, base, this);
    }

    /**
     * The registered base unit of a matter family, or null if none was registered.
     */
    public @Nullable Unit<?> baseUnit(UnitFamily<?> family) {
        Checks.checkNotNull(family, "family");
        return baseUnits.get(family);
    }

    public boolean canConvert(Unit<?> from, Unit<?> to) {
        return canConvert(from, to, null);
    }

    public boolean canConvert(Unit<?> from, Unit<?> to, @Nullable Namespace material) {
        Checks.checkNotNull(from, "from");
        Checks.checkNotNull(to, "to");
        if (from.equals(to)) return true;
        if (resolveExactRatio(from, to, material) != null) return true;
        if (lossyRules.isEmpty()) return false;
        try {
            resolveLossyRatio(from, to, material);
            return true;
        } catch (NoConversionPathException e) {
            return false;
        }
    }

    /**
     * Resolves the ratio such that {@code 1 from = ratio to}.
     * Always prefers the exact conservation layer; falls back to lossy rules only
     * when no exact path exists.
     */
    public Ratio resolveRatio(Unit<?> from, Unit<?> to, @Nullable Namespace material) {
        Checks.checkNotNull(from, "from");
        Checks.checkNotNull(to, "to");
        if (from.equals(to)) return Ratio.one;
        Ratio exact = resolveExactRatio(from, to, material);
        if (exact != null) return exact;
        if (!lossyRules.isEmpty()) {
            return resolveLossyRatio(from, to, material);
        }
        throw new NoConversionPathException(from, to);
    }

    private @Nullable Ratio resolveExactRatio(Unit<?> from, Unit<?> to, @Nullable Namespace material) {
        CompiledScope scope = material != null ? materialScopes.getOrDefault(material, genericScope) : genericScope;
        if (from.family().equals(to.family())) {
            ComponentScale fromScale = scope.familyTable().get(from);
            ComponentScale toScale = scope.familyTable().get(to);
            if (fromScale != null && toScale != null && fromScale.root().equals(toScale.root())) {
                return fromScale.scaleToRoot().divide(toScale.scaleToRoot());
            }
            return null;
        }
        ComponentScale fromComp = scope.familyTable().getOrDefault(from, ComponentScale.self(from));
        ComponentScale toComp = scope.familyTable().getOrDefault(to, ComponentScale.self(to));
        ComponentScale fromBridge = scope.bridgeTable().get(fromComp.root());
        ComponentScale toBridge = scope.bridgeTable().get(toComp.root());
        if (fromBridge != null && toBridge != null && fromBridge.root().equals(toBridge.root())) {
            return fromComp.scaleToRoot()
                    .multiply(fromBridge.scaleToRoot())
                    .divide(toBridge.scaleToRoot().multiply(toComp.scaleToRoot()));
        }
        return null;
    }

    private Ratio resolveLossyRatio(Unit<?> from, Unit<?> to, @Nullable Namespace material) {
        return lossyMemo.computeIfAbsent(new MemoKey(from, to, material), key -> bfsLossy(key.from(), key.to(), key.material()));
    }

    private Ratio bfsLossy(Unit<?> from, Unit<?> to, @Nullable Namespace material) {
        boolean sameFamilyOnly = from.family().equals(to.family());
        Map<Unit<?>, List<DirectedEdge>> adj = buildLossyAdjacency(material, sameFamilyOnly ? from.family() : null);

        Deque<SearchNode> queue = new ArrayDeque<>();
        Set<Unit<?>> visited = new HashSet<>();
        queue.add(new SearchNode(from, Ratio.one));
        visited.add(from);
        while (!queue.isEmpty()) {
            SearchNode current = queue.poll();
            List<DirectedEdge> neighbors = adj.get(current.unit());
            if (neighbors == null) continue;
            for (DirectedEdge edge : neighbors) {
                Ratio nextRatio = current.ratio().multiply(edge.ratio());
                if (edge.to().equals(to)) return nextRatio;
                if (visited.add(edge.to())) {
                    queue.add(new SearchNode(edge.to(), nextRatio));
                }
            }
        }
        throw new NoConversionPathException(from, to);
    }

    private Map<Unit<?>, List<DirectedEdge>> buildLossyAdjacency(
        @Nullable Namespace material,
        @Nullable UnitFamily<?> restrictFamily
    ) {
        Map<Unit<?>, List<DirectedEdge>> adj = new HashMap<>();

        // Exact edges (material overrides generic per unordered pair)
        addEffectiveExactToAdj(exactFamilyRules, material, restrictFamily, adj);
        if (restrictFamily == null) {
            addEffectiveExactToAdj(exactBridges, material, null, adj);
        }

        // Lossy edges: material-specific overrides generic for the same directed pair
        Map<EdgeKey, RuleDef> effectiveLossy = new LinkedHashMap<>();
        for (Map.Entry<EdgeKey, RuleDef> entry : lossyRules.entrySet()) {
            EdgeKey key = entry.getKey();
            if (key.material() != null) continue;
            if (restrictFamily != null && (!key.from().family().equals(restrictFamily) || !key.to().family().equals(restrictFamily))) {
                continue;
            }
            effectiveLossy.put(new EdgeKey(key.from(), key.to(), null), entry.getValue());
        }
        if (material != null) {
            for (Map.Entry<EdgeKey, RuleDef> entry : lossyRules.entrySet()) {
                EdgeKey key = entry.getKey();
                if (!Objects.equals(material, key.material())) continue;
                if (restrictFamily != null && (!key.from().family().equals(restrictFamily) || !key.to().family().equals(restrictFamily))) {
                    continue;
                }
                effectiveLossy.put(new EdgeKey(key.from(), key.to(), null), entry.getValue());
            }
        }
        for (Map.Entry<EdgeKey, RuleDef> entry : effectiveLossy.entrySet()) {
            EdgeKey key = entry.getKey();
            RuleDef def = entry.getValue();
            adj.computeIfAbsent(key.from(), k -> new ArrayList<>()).add(new DirectedEdge(key.to(), def.ratio()));
            if (def.bidirectional()) {
                adj.computeIfAbsent(key.to(), k -> new ArrayList<>()).add(new DirectedEdge(key.from(), def.ratio().inverse()));
            }
        }
        return adj;
    }

    private static void addEffectiveExactToAdj(
        Map<EdgeKey, RuleDef> source,
        @Nullable Namespace material,
        @Nullable UnitFamily<?> restrictFamily,
        Map<Unit<?>, List<DirectedEdge>> adj
    ) {
        Map<UnorderedPair, Map.Entry<EdgeKey, RuleDef>> effective = effectiveExactEdges(source, material);
        for (Map.Entry<EdgeKey, RuleDef> entry : effective.values()) {
            EdgeKey key = entry.getKey();
            if (restrictFamily != null && (!key.from().family().equals(restrictFamily) || !key.to().family().equals(restrictFamily))) {
                continue;
            }
            Ratio ratio = entry.getValue().ratio();
            adj.computeIfAbsent(key.from(), k -> new ArrayList<>()).add(new DirectedEdge(key.to(), ratio));
            adj.computeIfAbsent(key.to(), k -> new ArrayList<>()).add(new DirectedEdge(key.from(), ratio.inverse()));
        }
    }

    private static Map<UnorderedPair, Map.Entry<EdgeKey, RuleDef>> effectiveExactEdges(
        Map<EdgeKey, RuleDef> source,
        @Nullable Namespace material
    ) {
        Map<UnorderedPair, Map.Entry<EdgeKey, RuleDef>> effective = new LinkedHashMap<>();
        for (Map.Entry<EdgeKey, RuleDef> entry : source.entrySet()) {
            if (entry.getKey().material() == null) {
                effective.put(UnorderedPair.of(entry.getKey().from(), entry.getKey().to()), entry);
            }
        }
        if (material != null) {
            for (Map.Entry<EdgeKey, RuleDef> entry : source.entrySet()) {
                if (Objects.equals(material, entry.getKey().material())) {
                    effective.put(UnorderedPair.of(entry.getKey().from(), entry.getKey().to()), entry);
                }
            }
        }
        return effective;
    }

    private static CompiledScope compileScope(
        @Nullable Namespace material,
        Map<EdgeKey, RuleDef> exactFamilyRules,
        Map<EdgeKey, RuleDef> exactBridges,
        Map<UnitFamily<?>, Unit<?>> baseUnits
    ) {
        Map<Unit<?>, ComponentScale> familyTable = compileFamilyTable(material, exactFamilyRules, baseUnits);
        Map<Unit<?>, ComponentScale> bridgeTable = compileBridgeTable(material, exactBridges, familyTable);
        return new CompiledScope(
            Collections.unmodifiableMap(familyTable),
            Collections.unmodifiableMap(bridgeTable)
        );
    }

    private static Map<Unit<?>, ComponentScale> compileFamilyTable(
        @Nullable Namespace material,
        Map<EdgeKey, RuleDef> exactFamilyRules,
        Map<UnitFamily<?>, Unit<?>> baseUnits
    ) {
        Map<UnorderedPair, Map.Entry<EdgeKey, RuleDef>> effective = effectiveExactEdges(exactFamilyRules, material);
        Map<UnitFamily<?>, Map<Unit<?>, List<DirectedEdge>>> byFamily = new LinkedHashMap<>();
        for (Map.Entry<EdgeKey, RuleDef> entry : effective.values()) {
            EdgeKey key = entry.getKey();
            Ratio ratio = entry.getValue().ratio();
            Map<Unit<?>, List<DirectedEdge>> adj = byFamily.computeIfAbsent(key.from().family(), k -> new LinkedHashMap<>());
            adj.computeIfAbsent(key.from(), k -> new ArrayList<>()).add(new DirectedEdge(key.to(), ratio));
            adj.computeIfAbsent(key.to(), k -> new ArrayList<>()).add(new DirectedEdge(key.from(), ratio.inverse()));
        }

        Map<Unit<?>, ComponentScale> table = new LinkedHashMap<>();
        for (Map.Entry<UnitFamily<?>, Map<Unit<?>, List<DirectedEdge>>> famEntry : byFamily.entrySet()) {
            UnitFamily<?> family = famEntry.getKey();
            Map<Unit<?>, List<DirectedEdge>> adj = famEntry.getValue();
            Unit<?> preferredBase = baseUnits.get(family);

            List<Unit<?>> seeds = new ArrayList<>(adj.keySet());
            if (preferredBase != null && adj.containsKey(preferredBase)) {
                seeds.remove(preferredBase);
                seeds.addFirst(preferredBase);
            }

            for (Unit<?> seed : seeds) {
                if (table.containsKey(seed)) continue;
                buildPotentialComponent(
                    seed,
                    adj,
                    table,
                    "family " + family.id() + (material != null ? " (material " + material + ")" : "")
                );
            }
        }
        return table;
    }

    private static Map<Unit<?>, ComponentScale> compileBridgeTable(
        @Nullable Namespace material,
        Map<EdgeKey, RuleDef> exactBridges,
        Map<Unit<?>, ComponentScale> familyTable
    ) {
        // Reduce generic bridges to component-root pairs first
        Map<UnorderedPair, DirectedRootBridge> reduced = new LinkedHashMap<>();
        for (Map.Entry<EdgeKey, RuleDef> entry : exactBridges.entrySet()) {
            if (entry.getKey().material() != null) continue;
            putReducedBridge(entry.getKey(), entry.getValue().ratio(), familyTable, reduced, null);
        }

        // Material-specific bridges override generic bridges on the same component-root pair
        if (material != null) {
            Map<UnorderedPair, DirectedRootBridge> matReduced = new LinkedHashMap<>();
            for (Map.Entry<EdgeKey, RuleDef> entry : exactBridges.entrySet()) {
                if (!Objects.equals(material, entry.getKey().material())) continue;
                putReducedBridge(entry.getKey(), entry.getValue().ratio(), familyTable, matReduced, material);
            }
            reduced.putAll(matReduced);
        }

        Map<Unit<?>, List<DirectedEdge>> adj = new LinkedHashMap<>();
        for (DirectedRootBridge bridge : reduced.values()) {
            adj.computeIfAbsent(bridge.fromRoot(), k -> new ArrayList<>())
                    .add(new DirectedEdge(bridge.toRoot(), bridge.ratio()));
            adj.computeIfAbsent(bridge.toRoot(), k -> new ArrayList<>())
                    .add(new DirectedEdge(bridge.fromRoot(), bridge.ratio().inverse()));
        }

        Map<Unit<?>, ComponentScale> table = new LinkedHashMap<>();
        for (Unit<?> seed : adj.keySet()) {
            if (table.containsKey(seed)) continue;
            buildPotentialComponent(
                seed,
                adj,
                table,
                "cross-family bridges" + (material != null ? " (material " + material + ")" : "")
            );
        }
        return table;
    }

    private record DirectedRootBridge(Unit<?> fromRoot, Unit<?> toRoot, Ratio ratio) {}

    private static void putReducedBridge(
        EdgeKey key,
        Ratio ratio,
        Map<Unit<?>, ComponentScale> familyTable,
        Map<UnorderedPair, DirectedRootBridge> target,
        @Nullable Namespace material
    ) {
        ComponentScale fromComp = familyTable.getOrDefault(key.from(), ComponentScale.self(key.from()));
        ComponentScale toComp = familyTable.getOrDefault(key.to(), ComponentScale.self(key.to()));
        // 1 from = ratio * to  =>  fromScale * fromRoot = ratio * toScale * toRoot
        // => 1 fromRoot = (ratio * toScale / fromScale) * toRoot
        Ratio anchorRatio = ratio.multiply(toComp.scaleToRoot()).divide(fromComp.scaleToRoot());
        UnorderedPair rootPair = UnorderedPair.of(fromComp.root(), toComp.root());
        DirectedRootBridge existing = target.get(rootPair);
        if (existing != null) {
            Ratio expected = existing.fromRoot().equals(fromComp.root())
                    ? existing.ratio()
                    : existing.ratio().inverse();
            if (!expected.equals(anchorRatio)) {
                throw new RuleConflictException(
                    "Conservation violation across " + fromComp.root() + " <-> " + toComp.root()
                            + (material != null ? " (material " + material + ")" : "")
                            + ": conflicting bridge ratios " + expected + " vs " + anchorRatio
                );
            }
            return;
        }
        target.put(rootPair, new DirectedRootBridge(fromComp.root(), toComp.root(), anchorRatio));
    }

    private static void buildPotentialComponent(
        Unit<?> root,
        Map<Unit<?>, List<DirectedEdge>> adj,
        Map<Unit<?>, ComponentScale> table,
        String contextLabel
    ) {
        Deque<Unit<?>> queue = new ArrayDeque<>();
        table.put(root, new ComponentScale(root, Ratio.one));
        queue.add(root);
        while (!queue.isEmpty()) {
            Unit<?> current = queue.poll();
            Ratio currentScale = Objects.requireNonNull(table.get(current)).scaleToRoot();
            List<DirectedEdge> neighbors = adj.get(current);
            if (neighbors == null) continue;
            for (DirectedEdge edge : neighbors) {
                // 1 current = edge.ratio * next  =>  currentScale * root = edge.ratio * nextScale * root
                // => nextScale = currentScale / edge.ratio
                Ratio expectedNextScale = currentScale.divide(edge.ratio());
                ComponentScale existing = table.get(edge.to());
                if (existing == null) {
                    table.put(edge.to(), new ComponentScale(root, expectedNextScale));
                    queue.add(edge.to());
                } else if (!existing.scaleToRoot().equals(expectedNextScale)) {
                    throw new RuleConflictException(
                        "Conservation violation in " + contextLabel + ": cycle through "
                                + current + " -> " + edge.to() + " yields conflicting scale "
                                + expectedNextScale + " vs " + existing.scaleToRoot()
                    );
                }
            }
        }
    }

    public static final class Builder {

        private final Map<EdgeKey, RuleDef> exactFamilyRules;
        private final Map<EdgeKey, RuleDef> exactBridges;
        private final Map<EdgeKey, RuleDef> lossyRules;
        private final Map<UnitFamily<?>, Unit<?>> baseUnits;

        private Builder() {
            this.exactFamilyRules = new LinkedHashMap<>();
            this.exactBridges = new LinkedHashMap<>();
            this.lossyRules = new LinkedHashMap<>();
            this.baseUnits = new LinkedHashMap<>();
        }

        private Builder(
            Map<EdgeKey, RuleDef> exactFamilyRules,
            Map<EdgeKey, RuleDef> exactBridges,
            Map<EdgeKey, RuleDef> lossyRules,
            Map<UnitFamily<?>, Unit<?>> baseUnits
        ) {
            this.exactFamilyRules = new LinkedHashMap<>(exactFamilyRules);
            this.exactBridges = new LinkedHashMap<>(exactBridges);
            this.lossyRules = new LinkedHashMap<>(lossyRules);
            this.baseUnits = new LinkedHashMap<>(baseUnits);
        }

        /**
         * Starts a rule registration: {@code 1 from = ratio to}. At the terminal
         * {@code by*(...)} call the rule is classified: endpoints in the same family
         * become a family rule, endpoints in different families become a bridge.
         */
        public <F, T> RuleStep convert(Unit<F> from, Unit<T> to) {
            Checks.checkNotNull(from, "from");
            Checks.checkNotNull(to, "to");
            return new RuleStep(from, to);
        }

        /**
         * Registers a predefined bundle: all its rules, then its base unit if present.
         */
        public Builder add(UnitPack pack) {
            Checks.checkNotNull(pack, "pack");
            rules(pack.rules());
            if (pack.baseUnit() != null) {
                baseUnit(pack.baseUnit());
            }
            return this;
        }

        public Builder rules(Iterable<UnitRule> rules) {
            Checks.checkNotNull(rules, "rules");
            for (UnitRule rule : rules) {
                apply(rule);
            }
            return this;
        }

        public Builder rules(UnitRule... rules) {
            return rules(List.of(rules));
        }

        /**
         * Registers the base unit of a matter family, used by {@link MaterialAmount}
         * normalization. One per family: duplicate registration throws
         * {@link RuleConflictException}; a unit of a measure family is rejected.
         */
        public <F> Builder baseUnit(Unit<F> matterUnit) {
            Checks.checkNotNull(matterUnit, "matterUnit");
            Checks.checkArgument(
                matterUnit.family().isMatter(),
                "Base unit must belong to a matter family: %s",
                matterUnit.family().id()
            );
            Unit<?> existing = baseUnits.putIfAbsent(matterUnit.family(), matterUnit);
            if (existing != null) {
                throw new RuleConflictException(
                    "Base unit of family " + matterUnit.family().id() + " already registered: " + existing.id()
                );
            }
            return this;
        }

        public UnitConverter build() {
            Map<EdgeKey, RuleDef> exactFamCopy = Collections.unmodifiableMap(new LinkedHashMap<>(exactFamilyRules));
            Map<EdgeKey, RuleDef> exactBridgeCopy = Collections.unmodifiableMap(new LinkedHashMap<>(exactBridges));
            Map<EdgeKey, RuleDef> lossyCopy = Collections.unmodifiableMap(new LinkedHashMap<>(lossyRules));
            Map<UnitFamily<?>, Unit<?>> baseCopy = Collections.unmodifiableMap(new LinkedHashMap<>(baseUnits));

            CompiledScope generic = compileScope(null, exactFamCopy, exactBridgeCopy, baseCopy);

            Set<Namespace> materials = new LinkedHashSet<>();
            for (EdgeKey key : exactFamCopy.keySet()) {
                if (key.material() != null) materials.add(key.material());
            }
            for (EdgeKey key : exactBridgeCopy.keySet()) {
                if (key.material() != null) materials.add(key.material());
            }

            Map<Namespace, CompiledScope> matScopes = new LinkedHashMap<>();
            for (Namespace mat : materials) {
                matScopes.put(mat, compileScope(mat, exactFamCopy, exactBridgeCopy, baseCopy));
            }

            return new UnitConverter(
                exactFamCopy,
                exactBridgeCopy,
                lossyCopy,
                baseCopy,
                generic,
                Collections.unmodifiableMap(matScopes)
            );
        }

        /**
         * The fluent second stage of {@link #convert(Unit, Unit)}. Modifiers
         * ({@link #fixed()}, {@link #forMaterial(Namespace)}, {@link #bidirectional()})
         * return the step and are combinable in any order; the {@code by*(...)} terminals
         * finish the registration and return the builder for chaining.
         */
        public final class RuleStep {

            private final Unit<?> from;
            private final Unit<?> to;
            private boolean fixed;
            private boolean bidirectional;
            private @Nullable Namespace material;

            private RuleStep(Unit<?> from, Unit<?> to) {
                this.from = from;
                this.to = to;
            }

            /**
             * The rule can never be overridden by a later rule for the same pair.
             */
            public RuleStep fixed() {
                this.fixed = true;
                return this;
            }

            /**
             * Marks an approximate/lossy rule as bidirectional (exact rules are always bidirectional).
             */
            public RuleStep bidirectional() {
                this.bidirectional = true;
                return this;
            }

            /**
             * The rule applies only to the given material; wins over the generic rule.
             */
            public RuleStep forMaterial(Namespace material) {
                this.material = Checks.checkNotNull(material, "material");
                return this;
            }

            public Builder by(long ratio) {
                return by(Ratio.of(ratio));
            }

            public Builder by(long numerator, long denominator) {
                return by(Ratio.of(numerator, denominator));
            }

            public Builder by(Ratio ratio) {
                Checks.checkNotNull(ratio, "ratio");
                boolean effectiveBidirectional = ratio.isExact() || bidirectional;
                if (from.family().equals(to.family())) {
                    return putRule(from, to, ratio, fixed, effectiveBidirectional, material);
                }
                return putBridge(from, to, ratio, fixed, effectiveBidirectional, material);
            }

            /**
             * Registers a lossy/approximate rule (one-way by default unless {@link #bidirectional()} is set).
             */
            public Builder byApproximate(double value) {
                return by(Ratio.approximate(value));
            }

            public Builder byApproximate(long numerator, long denominator) {
                return by(Ratio.approximate(numerator, denominator));
            }
        }

        private void apply(UnitRule rule) {
            switch (rule.kind()) {
                case rule, matter -> putRule(
                    rule.from(),
                    rule.to(),
                    rule.ratio(),
                    rule.fixed(),
                    rule.bidirectional(),
                    rule.material()
                );
                case bridge -> putBridge(
                    rule.from(),
                    rule.to(),
                    rule.ratio(),
                    rule.fixed(),
                    rule.bidirectional(),
                    rule.material()
                );
            }
        }

        private Builder putRule(
            Unit<?> from,
            Unit<?> to,
            Ratio ratio,
            boolean fixed,
            boolean bidirectional,
            @Nullable Namespace material
        ) {
            checkPositive(ratio);
            Checks.checkArgument(!from.equals(to), "Rule endpoints must be distinct: %s", from);
            Checks.checkArgument(
                from.family().equals(to.family()),
                "Rule endpoints must be in the same family: %s vs %s",
                from.family().id(),
                to.family().id()
            );
            return putEdge(new EdgeKey(from, to, material), new RuleDef(ratio, fixed, bidirectional), true);
        }

        private Builder putBridge(
            Unit<?> from,
            Unit<?> to,
            Ratio ratio,
            boolean fixed,
            boolean bidirectional,
            @Nullable Namespace material
        ) {
            checkPositive(ratio);
            Checks.checkArgument(
                !from.family().equals(to.family()),
                "Bridge endpoints must be in different families: %s",
                from.family().id()
            );
            return putEdge(new EdgeKey(from, to, material), new RuleDef(ratio, fixed, bidirectional), false);
        }

        private Builder putEdge(EdgeKey key, RuleDef def, boolean sameFamily) {
            Map<EdgeKey, RuleDef> exactMap = sameFamily ? exactFamilyRules : exactBridges;
            Map<EdgeKey, RuleDef> targetMap = def.ratio().isExact() ? exactMap : lossyRules;
            Map<EdgeKey, RuleDef> otherMap = def.ratio().isExact() ? lossyRules : exactMap;

            // Check direct & reverse conflicts in both exact and lossy maps
            checkAndClearExisting(exactMap, key, def, true);
            checkAndClearExisting(lossyRules, key, def, false);

            // If we're switching exact <-> lossy for the same pair, ensure the other map is cleared
            otherMap.remove(key);
            if (def.bidirectional()) {
                otherMap.remove(new EdgeKey(key.to(), key.from(), key.material()));
            }

            targetMap.put(key, def);
            return this;
        }

        private static void checkAndClearExisting(
            Map<EdgeKey, RuleDef> map,
            EdgeKey key,
            RuleDef incoming,
            boolean isExactMap
        ) {
            RuleDef existing = map.get(key);
            if (existing != null) {
                if (existing.fixed()) {
                    throw new RuleConflictException(
                        "Fixed rule " + key.from() + " -> " + key.to() + " can't be overridden"
                    );
                }
                if (existing.ratio().equals(incoming.ratio())
                        && existing.ratio().isExact() == incoming.ratio().isExact()
                        && existing.bidirectional() == incoming.bidirectional()) {
                    throw new RuleConflictException(
                        "Duplicate rule " + key.from() + " -> " + key.to() + " with ratio " + incoming.ratio()
                    );
                }
                map.remove(key);
            }
            EdgeKey reverse = new EdgeKey(key.to(), key.from(), key.material());
            RuleDef existingReverse = map.get(reverse);
            if (existingReverse != null && (isExactMap || existingReverse.bidirectional() || incoming.bidirectional())) {
                if (existingReverse.fixed()) {
                    throw new RuleConflictException(
                        "Fixed rule " + reverse.from() + " -> " + reverse.to() + " can't be overridden"
                    );
                }
                if (existingReverse.ratio().equals(incoming.ratio().inverse())
                        && existingReverse.ratio().isExact() == incoming.ratio().isExact()
                        && existingReverse.bidirectional() == incoming.bidirectional()) {
                    throw new RuleConflictException(
                        "Duplicate rule " + key.from() + " -> " + key.to() + " (already defined in reverse)"
                    );
                }
                map.remove(reverse);
            }
        }

        private static void checkPositive(Ratio ratio) {
            Checks.checkNotNull(ratio, "ratio");
            Checks.checkArgument(ratio.signum() > 0, "Rule ratio must be positive: %s", ratio);
        }
    }
}
