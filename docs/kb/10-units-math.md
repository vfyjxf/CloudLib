# Units and math

> When-to-read: the units system (families, rules, bridges, packs, formatting) or the `api.math` geometry types.

## Mental model

`Ratio` is the base primitive: an exact rational of two `java.math.BigInteger`s, kept reduced with a positive denominator. A `Unit` belongs to a `UnitFamily`, its phantom parameter F binding them at compile time so families meet only via an explicit bridge. `UnitConverter` is immutable, resolving conversions as a memoized BFS shortest path over the rule graph; each `Quantity` it returns carries value + unit + converter. Matter normalizes separately into a `MaterialAmount` in the family's base unit; `api.math` is unit-free: double-precision projection geometry (`FloatRect`, `FloatPos`) beside whole-pixel types (`Rect`, `Pos`, `Size`).

## Packages & imports

Prefix: `dev.vfyjxf.cloudlib.`

- `api.math` — FloatPos, FloatRect, Insets, MutablePos, Pos, Rect, Size
- `api.unit` — Ratio, Unit, UnitFamily, UnitConverter, UnitPack, UnitRule, Quantity, MaterialAmount, DiscreteResult; Builder/RuleStep nest in UnitConverter
- `api.unit.exception` — InexactResultException, NoConversionPathException, RuleConflictException, all extending UnitConversionException
- `api.unit.text` — QuantityFormatter, UnitNames, UnitComponents
- `api.unit.units` — TimeUnits, EnergyUnits, ItemUnits, FluidUnits, TicUnits, GtUnits
- `api.util` — Namespace
- external — org.jspecify.annotations.Nullable

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `Ratio.of(long)` / of(long, long) / ofDecimal(double) / approximate(double) / parse(String) | build | denominator 0 or non-finite → IllegalArgumentException; `ofDecimal(0.1)` = 1/10; `approximate` drops the exact flag; `parse`: `9:1`, `1/9`, `20` `Ratio.java:29,36,71` |
| `isExact()` / isIntegral() / floor() / toLongExact() / describe() | inspect | the exact flag ANDs through arithmetic; non-integral `toLongExact()` → `InexactResultException`; `describe()` → `9:1` `Ratio.java:44,16,211,236` |
| `Unit.of(UnitFamily<F>, Namespace)` / UnitFamily.measure(Namespace) / UnitFamily.matter(Namespace) | units | `toString()` is the id; family equality is id + kind only `Unit.java:25`, `UnitFamily.java:74` |
| `Quantity.to(Unit<F>[, @Nullable Namespace])` / `<T> Quantity.toCross(Unit<T>)` / Quantity.add(Quantity<F>) / subtract(Quantity<F>) / multiply(Ratio) | convert | `to` stays in-family, `toCross` needs a bridge; add/subtract auto-convert the operand `Quantity.java:69,80,91` |
| `Quantity.toDiscrete(Unit<F>[, @Nullable Namespace])` / value() / toMaterialAmount(Namespace) / format() | split, read | `DiscreteResult<F>(long, Quantity<F>, boolean)`, `exact` only with zero remainder; `toMaterialAmount` needs a registered base unit `Quantity.java:138` |
| `UnitConverter.builder()` + `Builder.add(UnitPack)` / rules(UnitRule...) / baseUnit(Unit<F>) / build() | assemble | immutable; `add(pack)` applies rules then base unit `UnitConverter.java:217` |
| `Builder.convert(Unit<F>, Unit<T>)` → `.by(Ratio)` / byApproximate(double) / fixed() / forMaterial(Namespace) | rules | target is argument 2, no `.to(...)`; same family → rule, else bridge; `by*` returns `Builder` `UnitConverter.java:208,308` |
| `quantity(Ratio, Unit<F>)` / `Quantity.of(Ratio, Unit<F>, UnitConverter)` / convert(Ratio, Unit<F>, Unit<T>) / resolveRatio(Unit<?>, Unit<?>[, @Nullable Namespace]) / canConvert(Unit<?>, Unit<?>) | values | `resolveRatio` = 1 from → ratio to; no path → `canConvert` false `UnitConverter.java:79,83,99,154,139` |
| `baseUnit(UnitFamily<?>)` / `UnitPack.rulesAsList()` | lookups | `@Nullable Unit<?>`; unmodifiable List view `UnitConverter.java:130`, `UnitPack.java:42` |
| `MaterialAmount.to(Unit<F>)` / equivalentTo(MaterialAmount) / value() / baseUnit() | matter | equivalent only if material matches and values agree post-conversion; ctor package-private `MaterialAmount.java:59,21` |
| `TimeUnits.pack()` / `EnergyUnits.pack()` | time, energy | 1 s = 20 tick, all fixed; 1 eu = 4 fe, non-fixed and overridable `TimeUnits.java:30`, `EnergyUnits.java:28` |
| `ItemUnits.pack()` / `FluidUnits.pack()` | item, fluid | base ingot / millibucket via `pack()` `ItemUnits.java:47,66`; `FluidUnits.java:31,46` |
| `TicUnits.pack()` / `GtUnits.pack()` | conventions | rules only, no base; TiC ingot 90 mB all fixed; GT ingot 144 mB, `liter` = 1 mB, plate/rod/gear = 1, 1/2, 4 ingot non-fixed `TicUnits.java:25`; `GtUnits.java:32,37,60` |
| `UnitNames.defaults()` / builder().name(Unit<?>, String) / name(Namespace, Unit<?>, String) / name(Unit<?>[, @Nullable Namespace]) | names | defaults from the id path; builder adds material-qualified names `UnitNames.java:21,59` |
| `new QuantityFormatter(UnitConverter, UnitNames)` + `format(Quantity<?>)` / decompose / formatDecomposed(Quantity<F>, Unit<F>...) / ratioText(Unit<?>, Unit<?>) | text | converter + names required; inexact gets `≈`; `decompose` greedy descending, zeros skipped; `ratioText` → `1:9` `QuantityFormatter.java:33,78,60,110,152` |
| `UnitComponents.langKey(Unit<?>)` / new UnitComponents(QuantityFormatter) / format(Quantity<?>) / decompose(...) | MC | key `unit.minecraft.tick`; game-side only `UnitComponents.java:24,16` |
| `Rect.contains(int, int)` / intersection(Rect) / move(Pos) / Size.contains(double, double) | int geometry | `Rect.contains` closed, `Size.contains` half-open; disjoint `intersection` zero-area `Rect.java:52,88`; `Size.java:7` |
| `FloatRect.around(FloatPos, double, double)` / clampInto(FloatRect) / inset(double) / toRect() | double geometry | new values returned, never mutated; `toRect()` rounds `FloatRect.java:108,117` |
| `Insets.symmetric(int, int)` / uniform(int) | offsets | `symmetric(vertical, horizontal)`; field order `(top, right, bottom, left)` `Insets.java:30` |

## Minimal example

```java
UnitConverter c = UnitConverter.builder().add(ItemUnits.pack()).add(FluidUnits.pack()).add(GtUnits.pack())
        .convert(ItemUnits.ingot, ItemUnits.block).forMaterial(Namespace.ofCommon("iron")).by(1, 9).build();
DiscreteResult<ItemUnits> split = c.quantity(2, ItemUnits.ingot).toCross(FluidUnits.millibucket)
        .toCross(ItemUnits.nugget).toDiscrete(ItemUnits.block);
String text = new QuantityFormatter(c, UnitNames.defaults()).format(c.quantity(9, ItemUnits.block));
```

<!-- sample:UnitsMathSamples#exactRatioArithmetic -->
<!-- sample:UnitsMathSamples#buildConverterWithPacks -->
<!-- sample:UnitsMathSamples#convertAcrossFamilies -->
<!-- sample:UnitsMathSamples#normalizeMaterialAmount -->
<!-- sample:UnitsMathSamples#formatQuantityText -->
<!-- sample:UnitsMathSamples#layoutGeometry -->

## Contracts & pitfalls

- A zero denominator or non-positive rule ratio → IllegalArgumentException `UnitConverter.java:388`.
- NaN/infinity into `ofDecimal`/`approximate` → IllegalArgumentException `Ratio.java:57`.
- Exactness is provenance: arithmetic ANDs the flags, `equals` ignores them.
- `toLongExact()` on a non-integral value → `InexactResultException`; use `floor()`.
- `Quantity.equals` reads value + unit only: other unit forms unequal, material ignored `Quantity.java:161`.
- Cross families with `toCross`; `to` is same-family only.
- Base unit unregistered before `toMaterialAmount` → IllegalStateException `UnitConverter.java:120`.
- Never override a fixed rule, nor repeat a non-fixed rule at one ratio `UnitConverter.java:353`.
- Never base-unit a measure family, nor a matter family twice `UnitConverter.java:243`.
- Don't mix `TicUnits.pack()` with `GtUnits.pack()`: fixed bridges clash → `RuleConflictException` `TicUnits.java:17`.
- In `GtUnits` only bridges and `liter` are fixed; plate/rod/gear are overridable `GtUnits.java:45-47`.
- Wire `ItemUnits.gem` explicitly, or a block/ingot pairing equates it with ingot `ItemUnits.java:32`.
- `UnitComponents` is game-side only; needs `unit.<root>.<path>` keys `UnitComponents.java:16`.
- Keep per-frame geometry in `FloatRect`; early `toRect()` rounding jitters `FloatRect.java:5`.

## See also

- Deep read: [`unit-api.md`](../unit/unit-api.md)
- Tests: `src/test/.../api/unit/`
- Related topics: [03](03-layout.md), [06](06-inworld-render.md)
