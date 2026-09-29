# Verification: 12-lang-keygen.md (A-source-truth, M1 / ≤8192-byte budget)

Verification target: `docs/kb/12-lang-keygen.md` + companion sample
`src/samples/java/dev/vfyjxf/cloudlib/samples/LangKeygenSamples.java` + the routing row in `docs/kb/_index.md`.
Method (this round, independently re-done — the writer's summary is not trusted):
every factual claim and every `File.java:line` anchor opened against the source; extension defaults vs
`CloudLangPlugin.java`; the `<modId>.`-prefix filter vs `LangKeysClassWriter.java:36-43` + its test; `$field`
strictness vs `LangMerger.java:204-211` + `LangMergerTest`; merge precedence hand-written→datagen and "later root
wins"; task auto-wiring (main source-set `srcDir`, `processResources.from`); the Nimbus consumer block; the
end-to-end recipe; the generated-class anatomy vs `build/generated/sources/langKeys/dev/vfyjxf/cloudlib/data/lang/CloudLang.java`;
the sample class for semantic soundness (not just compilation); backticked type names checked for existence.
Final state: `8165 bytes` (≤8192, **27 B headroom**); `python3 docs/kb/tools/kb_check.py`
**PASS — 12 topic files, 0 failures, 0 warnings**; `./gradlew compileSamplesJava --rerun` **1 executed, BUILD
SUCCESSFUL**; `./gradlew -p cloudlang-plugin test --rerun` **2 executed, BUILD SUCCESSFUL**.

## Verification counts

| Item | Count | Verdict |
|---|---|---|
| `File.java:line` anchors (incl. in-cell `:37-40`) | 29 | 28 exact, 1 tightened (`LangMerger.java:200-211` → `:204-211`) |
| build-file anchors (`settings.gradle`, `build.gradle`, consumer) | 4 | all exact |
| API quick-reference rows | 10 | signature/contract traced to implementation + tests, 0 fabricated |
| pitfall bullets | 8 | all traced; 1 carried a **wrong consequence** (fixed) |
| sample markers / methods | 3 | class + method real, semantics sound |
| fabricated types / calls / anchors | 0 | — |

## Anchor-by-anchor evidence (actual landing content)

| Anchor | Landing | Verdict |
|---|---|---|
| `CloudLangPlugin.java:32-42` | 8 convention defaults: `LangKeys`:32, `upper_snake`:33, `javax.annotation.processing.Generated`:34, entry class:35, `en_us`:36, `<group>.lang` pkg:37-40, `src/main/lang`:41, `build/generated/datagen/lang`:42 | exact |
| `CloudLangPlugin.java:37-40` (in-cell `:37-40`) | `packageName` provider | exact |
| `CloudLangPlugin.java:45,58` | `task.getModId().set(extension.getModId())` on both tasks (both lines) | exact |
| `CloudLangPlugin.java:52,59` | `getSourceDirectories().from(sourceDirectory, generatedSourceDirectory)` — hand-written first, datagen second | exact |
| `CloudLangPlugin.java:42` | `generatedSourceDirectory` convention = `build/generated/datagen/lang` | exact |
| `CloudLangPlugin.java:64-72` | `main.getJava().srcDir(generateLangKeys.flatMap(...))` (:68) + `processResources.from(generateLangResources)` (:69-71) | exact |
| `LangKeysClassWriter.java:36-43` | `prefix = modId + "."` (:36); `continue` for non-prefixed keys (:39-41) | exact |
| `LangKeysClassWriter.java:60-72,88-124` | javadoc "Do not edit" (:61), `@Generated("cloudLang gradle plugin")` (:66), `public final class` (:68), private ctor (:69); nested `public static final class` (:119) + `public static final LangEntry` with text javadoc (:112-115) | exact |
| `LangKeysClassWriter.java:61` | generated header line | exact |
| `LangKeysClassWriter.java:95-108` | explicit-name `isValidFieldName` throw (:96-99) + duplicate-name throw (:104-108) | exact |
| `LangKeysClassWriter.java:36` (added anchor) | the constant-prefix expression | exact |
| `LangNameStyle.java:27-36,43-74,80-95` | lenient `parse` + throw (:27-36); `fieldName` (:43-74); `className` PascalCase (:80-95) | exact |
| `LangNameStyle.java:101-114` | `isValidFieldName` | exact |
| `GenerateLangKeysTask.java:66-96,107-118` | `generate()`: merge → default-locale content → warn (:70-73) → write (:91) → `clean()` (:86-88, def :107-118) | exact |
| `GenerateLangKeysTask.java:86-88,107-118` | outputRoot / clean call / classFile + `clean()` body | exact |
| `GenerateLangKeysTask.java:67-73` | `defaultLocale` content + `getOrDefault` + conditional warn | exact |
| `GenerateLangResourcesTask.java:49-65` | `generate()`: merge, clean, `assets/<modId>/lang/<locale>.json` per locale | exact |
| `GenerateLangResourcesTask.java:56` | `outputRoot.resolve("assets/" + getModId() + "/lang/" + locale + ".json")` | exact |
| `LangJsonWriter.java:22-40` | chunked json, `#` header + `#<chunk>` separators naming source files, cross-chunk duplicate throw | exact |
| `LangJsonWriter.java:24` | "Do not edit" header key | exact |
| `LangJsonWriter.java:31-35` | `seen.add` guard + `IllegalStateException` | exact |
| `LangMerger.java:116-135,155-165` | roots iterated in order; same-chunk late `put` + warning | exact |
| `LangMerger.java:126-128,171-223` | yaml outside a locale dir ignored (:126-128); `flatten`/`flattenInto`: nested→dotted, annotated leaf, sequences dropped | exact |
| `LangMerger.java:204-211` (tightened) | strictness branch: non-scalar / `size != 2` → warn, **no `put`** — the entire entry is dropped | exact |
| `LangFile.java:26,34-58` | `name()` (:26) + 5 `add` overloads: `String`/`LangEntry`/`ItemLike`/`EntityType<?>`/`MobEffect` storing `key()` or `getDescriptionId()` | exact |
| `DistributedLangProvider.java:51-71,74-96` | `protected` ctor (:51), `addTranslations` (:57), `file` (:62), `add` (:69); `run()` lazy `addTranslations` (:74-78) + `resolveSibling("lang")` (:79) | exact |
| `DistributedLangProvider.java:79` | `Path localeRoot = ...resolveSibling("lang").resolve(locale)` | exact |
| `settings.gradle:10,20` | `includeBuild 'cloudlang-plugin'` (plugin resolution) + again (dependency substitution) | exact |
| `build.gradle:16-21` | `cloudLang { modId='cloudlib'; packageName='dev.vfyjxf.cloudlib.data.lang'; className='CloudLang'; constantNameStyle='camel' }` | exact |
| `build.gradle:75-79` | data run `--output build/generated/datagen/resources/` | exact |
| `../NimbusProjection/build.gradle:14-19` | `cloudLang { modId='nimbus'; packageName='dev.vfyjxf.nimbus.data.lang'; className='NimbusLang'; constantNameStyle='camel' }` | exact |
| `CloudLibClient.java:100-103` | `gatherData(GatherDataEvent)` → `event.getGenerator().addProvider(..., CloudLibLangProvider::new)`; registered as a mod-bus listener at :53 | exact |

Non-anchor claims re-checked: the 5-sentence mental model; the package/type list (every listed type exists at the
stated package — `LangEntry/LangFile/DistributedLangProvider/CloudLibLangProvider`, `PackOutput/DataProvider/CachedOutput`,
`ItemLike/Blocks/EntityType/MobEffect`, `GatherDataEvent`, and the 8 plugin classes); the generated-shape row against
the on-disk `CloudLang.java` (nested `Keys`/`Ui`, camel constants, `LangEntry.of(...)`, text javadoc); the on-disk
`assets/cloudlib/lang/en_us.json` (reserved `#` keys name the source yamls, `block.cloudlib.*` ids present as
json-only). Sample sanity: `generatedConstants` returns existing constants; `ModLangProvider` uses the `ItemLike`
and `EntityType` overloads; `entryIntoFile` puts a `LangEntry` in the **key** slot and a plain `String` key beside
it — no `.key()`/`.string()` raw exit anywhere, so `LangKeyAsLiteralTextRule` has nothing to fire on.

Cross-check credit: the parallel read-only auditor (B) independently reached the same blocker on the annotated-leaf
claim and spot-checked the extension defaults, prefix filter, merge precedence, auto-wiring, anatomy, datagen
recipe and Nimbus block; all of those were re-opened here and confirmed.

## Fixes applied (all in `docs/kb/12-lang-keygen.md` only)

1. **BLOCKER — false behavioral consequence** (line 62, `LangMerger.java`):
   - before: *"…is skipped with a warning unless it is exactly `value` plus `$field`, so the constant silently keeps its derived name (`LangMerger.java:200-211`)."*
   - after: *"…anything but exactly `value` plus `$field` drops the whole entry with a warning: no text in the json, no constant (`LangMerger.java:204-211`)."*
   - proof: `LangMerger.java:204-211` — both the non-scalar branch and the `size != 2` branch `warnings.accept(...)` and never reach `entries.put`; `LangMergerTest.java:66-78` (`"b", {value, $field, extra}`) asserts `entries()` **and** `fieldNames()` empty with 3 warnings. There is no fallback to a derived name — the key vanishes from the json too.
2. **nit #12 — visibility** (line 36): appended `(all \`protected\`)` to the `DistributedLangProvider` signature cell (`:51,57,62,69`).
3. **nit #13 — prefix anchor** (line 63): the "constant prefix" claim now carries `LangKeysClassWriter.java:36` alongside the task-wiring anchors (`CloudLangPlugin.java:45,58`).
4. **nit #11 — warning condition** (lines 30 and 60): now "warns (when any locale exists)…" / "…with a warning when any locale exists", matching `GenerateLangKeysTask.java:70` (`!locales.isEmpty() && !locales.containsKey(defaultLocale)`).
5. **nit #14 — recipe self-consistency** (line 46): the skeleton's second call is now `add("nimbus.keys.inspect", "Inspect")`, so the key it writes actually produces the `NimbusLang.Keys.inspect` named on line 50 (that constant exists in the consumer's generated class, `NimbusProjection/build/generated/sources/langKeys/.../NimbusLang.java:448`).
6. **own finding — mislabelled test key** (line 59): "the block key" → "the item key"; the writer test's non-prefixed entry is `item.cloudlib.test_block` (`LangKeysClassWriterTest.java:24,38-40`), not a `block.` id.
7. **own finding — anchor precision** (line 62): `LangMerger.java:200-211` → `:204-211`, the branch that actually decides the drop.

Byte accounting: 8073 → 8165 (+92), 27 B under the 8192 cap.

## Residual risks / limitations

1. **27 B headroom.** Any further fact must be paid for by an equal deletion.
2. **Inline skeleton imports.** The ≤12-line skeleton uses `Items.DIAMOND` without `import net.minecraft.world.item.Items;`. It is a skeleton (as the M1 template intends), and the import would cost ~39 B of the remaining budget; left as illustrative.
3. **`getDescriptionId()` generalisation** (line 35, report-only). "object overloads store `getDescriptionId()`" is exact for the `ItemLike`/`EntityType`/`MobEffect` overloads; the `LangEntry` overload in the same sentence stores `entry.key()`. The clause's examples (items/blocks/entities/effects) are the correct ones, so the claim reads true, but a strictly literal reader could over-generalise.
4. **`entryClass` default value omitted** (line 28, report-only). The defaults list names "the entry class" without its value; `CloudLangPlugin.java:35` sets `dev.vfyjxf.cloudlib.data.lang.LangEntry`. Vague, not wrong.
5. **"Texts never live in Java" vs text javadoc** (lines 7 / 37, report-only). The generated class body holds no text, but each constant's javadoc quotes the default-locale text (verified in `CloudLang.java`). No behavioral contradiction; noted so the two lines are not read as such.
6. **No `zh_cn` tree in this repo.** The "`$field` under `zh_cn/` is inert" claim (line 60) is verified from `GenerateLangKeysTask.java:67-73` (class content comes from the default locale only) plus the sibling `NimbusProjection/src/main/lang/zh_cn/keys.yaml`, which does carry `$field` directives; there is no local `zh_cn` to diff.
7. **`generateLangResources` also wipes its output** (`GenerateLangResourcesTask.java:53`) but line 57 attributes the wipe to the class generator only. Not wrong (the point there is "edit the yaml"), just not exhaustive.

## Verdict

**Trustworthy — 1 false behavioral claim (blocker) plus 5 nits fixed; no fabricated anchor, type or call.**
All 33 anchors were opened against source (0 drift after one precision tightening); the 10 quick-reference rows and 8
pitfall bullets trace to implementation or tests; the sample class is semantically sound as well as compiling; and
the three gates are green (`8165 B ≤ 8192`, `kb_check.py` 0 failures / 0 warnings, `compileSamplesJava` and the
`cloudlang-plugin` test suite both BUILD SUCCESSFUL).

## Addendum 2026-09-29 (V4) — post-rewrite audit of `12-lang-keygen.md` (English)

Audited the from-scratch rewrite against `/tmp/kb-rewrite/original/12-lang-keygen.md`,
`/tmp/kb-rewrite/facts-12.md` and `cloudlang-plugin/**` + `src/main/java/**`. File went
8145 B → **8155 B** (≤8192).

### Mechanical parity (old → new)

- Sample markers: **3/3** byte-identical, exactly once. (They are written as trailing `//`
  comments inside the fenced skeleton — unusual but `kb_check`'s regex finds all three.)
- Anchors: old **406 line refs** → **0 missing** in new.
- See-also/link targets: `05-text-lang.md`, `CloudLibClient.java:100-103`, `build.gradle:16-21`,
  `../NimbusProjection/build.gradle:14-19`, `cloudlang-plugin/src/test/.../lang/` — all present.
- The `settings.gradle:10,20` anchor re-checks **correct** against the repo-root `settings.gradle`
  (both lines are `includeBuild 'cloudlang-plugin'`). A first pass mis-resolved it to
  `cloudlang-plugin/settings.gradle` (13 lines) — different file, not a drift.

### Fact-contract coverage

65 `## facts`/`## extra` bullets checked. All represented. One **weakened clause reinstated**: the
fact "the annotated leaf `{value, $field}` pins the constant name" had been reduced to just
`$field`; source `LangMerger.java:204-211` requires exactly the two keys (`child.size() != 2`
→ dropped with a warning). Contracts bullet now reads "exactly `value` + `$field`, else dropped
with a warning".

### Style recomposition

8-word-shingle overlap old→new = **4.8 %** (was 7.4 % before the recompositions below); tables
dropped = 3.4 %. Three sentences still shared >12 consecutive words with old and were rewritten:

1. API-table `DistributedLangProvider` Contract cell — 18 shared words
   (`addTranslations runs lazily once per run file name creates name yaml on first use add targets
   main yaml`) → "`addTranslations()` fires once per `run`, lazily; `file(name)` makes
   `<name>.yaml` on demand; `add` writes `main.yaml`".
2. Contracts "Datagen yaml reaches the plugin…" — 15 words → "Point the data run's `--output` at
   `build/generated/datagen/resources/**`, or the plugin never sees the yaml: providers write into
   the sibling `lang` dir `generatedSourceDirectory` defaults to".
3. Contracts "Never declare a plugin task by hand…" — 13 words → "Wire nothing by hand: the
   source-set and `processResources` hooks already declare the task dependencies, so `build` alone
   refreshes class and jar resources".

After the rewrite the longest shared run is **Mental model 7** words and **Contracts & pitfalls 10**
words; no line shares >12 words. The remaining 13-word whole-file run is the config signature
`` | `cloudLang { modId; … }` `` — a signature, excluded.

### Source-truth spot check (anchors opened)

`settings.gradle:10,20`; `CloudLangPlugin.java:32-42,37-40,45,58,64-72`; `GenerateLangKeysTask.java:
66,67-73,86-88,107-118`; `GenerateLangResourcesTask.java:49-65,56`; `LangNameStyle.java:27-36,
43-74,80-95`; `LangKeysClassWriter.java:20` (`GENERATOR_ID = "cloudLang gradle plugin"`), `:36`
(`prefix = modId + "."`), `:60-72,95-108`; `LangJsonWriter.java:22-40`; `LangMerger.java:126-128,
171-223,204-211`; `LangFile.java:26,34-58`; `DistributedLangProvider.java:51-71,74-96,79`
(`resolveSibling("lang").resolve(locale)`); `CloudLibClient.java:100-103`; `build.gradle:16-21,
75-79`. Alias list, default `generatedSourceDirectory = build/generated/datagen/lang`, jar entry
`assets/cloudlib/lang/en_us.json` and the `--output` route all confirmed in source.

### Fixes applied

4 edits, +10 B net: the three recompositions above plus the `{value, $field}` reinstatement.

### Reported, not edited

1. `getDescriptionId()` generalisation and the omitted `entryClass` default value are carried over
   from the previous report — vague, not false.
2. The markers-inside-the-fence placement (see above) is the only deviation from the other files'
   convention; mechanically sound, left as authored.

### Verdict

**rewrite-faithful** — markers 3/3, anchors 406/406, links intact, no dropped fact, all three
prose near-copies recomposed and the annotated-leaf shape reinstated. Gates:
`python3 docs/kb/tools/kb_check.py` → `PASS — 15 topic files, 0 failures, 0 warnings`;
`wc -c` → 8155 ≤ 8192; `./gradlew compileSamplesJava --rerun` → `BUILD SUCCESSFUL` (1 executed).
