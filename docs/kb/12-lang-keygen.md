# Translation keys: yaml source, generated constants, packed json

> When-to-read: you are adding or renaming a translation key, wiring the cloudLang Gradle plugin into a build, authoring lang datagen, or chasing a key with no constant or a text missing from the shipped json.

## Mental model

A hand-written yaml tree under `src/main/lang/<locale>/` is the one place translation texts live; everything else derives from it. Two Gradle tasks read it: one emits a Java constants class — what code uses instead of raw key strings — the other packs the merge into vanilla `assets/<modId>/lang/<locale>.json` for the jar. Datagen providers write more yaml in that same layout, and datagen roots merge last, so they win conflicts. Constants exist for the default locale only, the json side for every locale. The plugin is a separate included build, re-reads the sources per task, and never lands on the mod classpath.

## Packages & imports

- Root prefix `dev.vfyjxf.cloudlib.`; the generated class lands in `packageName`, default `<group>.lang`.
- `dev.vfyjxf.cloudlib.data.lang` — LangEntry, LangFile, DistributedLangProvider, CloudLibLangProvider.
- `net.minecraft.data` — PackOutput, DataProvider, CachedOutput.
- `net.minecraft.world.level` — ItemLike; plus `world.level.block.Blocks`, `world.entity.EntityType`, `world.effect.MobEffect`.
- `net.neoforged.neoforge.data.event` — GatherDataEvent.
- Plugin logic sits at `cloudlang-plugin/src/main/java/dev/vfyjxf/cloudlib/gradle/lang/`: CloudLangPlugin, CloudLangExtension, GenerateLangKeysTask, GenerateLangResourcesTask, LangKeysClassWriter, LangMerger, LangJsonWriter, LangNameStyle.
- Included as a separate build (`settings.gradle:10,20`); import nothing from it into the mod.

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `cloudLang { modId; packageName; className; constantNameStyle; generatedAnnotation; entryClass; defaultLocale; sourceDirectory; generatedSourceDirectory }` (CloudLangPlugin.java:32-42) | task config | `modId` has no convention and must be set; `packageName` defaults to `<group>.lang` (`lang` if empty) (CloudLangPlugin.java:37-40) |
| extension defaults (CloudLangPlugin.java:32-42) | defaults | className LangKeys; constantNameStyle `upper_snake`; generatedAnnotation `javax.annotation.processing.Generated`; entryClass dev.vfyjxf.cloudlib.data.lang.LangEntry; defaultLocale `en_us`; sourceDirectory `src/main/lang`; generatedSourceDirectory `build/generated/datagen/lang` |
| `generateLangKeys` / `generateLangResources` / `LangJsonWriter.write` (GenerateLangKeysTask.java:66-96,107-118; GenerateLangResourcesTask.java:49-65; LangJsonWriter.java:22-40) | classgen, packing | keys: default locale only, wipes `build/generated/sources/langKeys/` then writes one class, warns with an empty class when it is absent (GenerateLangKeysTask.java:67-73); resources: one `assets/<modId>/lang/<locale>.json` per locale holding the same merged view, `#` separators naming the source yaml, a duplicate key across two files of one locale throws (GenerateLangResourcesTask.java:56; LangJsonWriter.java:31-35) |
| `LangNameStyle.parse` / `fieldName` / `className` (LangNameStyle.java:27-36,43-74,80-95) | style and names | `camel`, `pascal`, `upper_snake` plus aliases `lower_camel`, `camel_case`, `upper_camel`, `pascal_case`, `upper_case`, `screaming_snake`, anything else throws; a segment splits on non-alphanumerics and lower-to-upper transitions, gets a leading `_` if it starts illegally and a trailing `_` on a keyword; nested class names stay PascalCase |
| generated class shape (LangKeysClassWriter.java:60-72,88-124) | generated output | `@Generated("cloudLang gradle plugin")` on a public final class with private ctor; a nested public static final class per yaml level; one public static final LangEntry per leaf, javadoc'd with its default-locale text |
| `LangFile.add(String\|LangEntry\|ItemLike\|EntityType<?>\|MobEffect, String)`, `name()` (LangFile.java:26,34-58) | one datagen domain | chainable, one file per domain; object overloads store `getDescriptionId()`, so game objects stay out of the class (LangFile.java:34-58) |
| `DistributedLangProvider(PackOutput, String modId, String locale)`, `addTranslations()`, `file(String)`, `add(String, String)` (DistributedLangProvider.java:51-71,74-96) | yaml writer | protected API; `addTranslations()` fires once per `run`, lazily; `file(name)` makes `<name>.yaml` on demand; `add` writes `main.yaml`; output root `<PackOutput folder>.resolveSibling("lang")/<locale>/` (DistributedLangProvider.java:79) |
| auto-wiring (CloudLangPlugin.java:64-72) | wiring | `main.getJava().srcDir(...)` makes `compileJava` depend on `generateLangKeys`; `processResources.from(...)` ships the json, so `build` alone puts `assets/cloudlib/lang/en_us.json` in the jar |

## Minimal example

```java
// <!-- sample:LangKeygenSamples#generatedConstants -->
// cloudLang { modId = 'nimbus'; packageName = 'dev.vfyjxf.nimbus.data.lang'; className = 'NimbusLang' }
// then runData --output build/generated/datagen/resources -> NimbusLang.Keys.inspect exists
public final class NimbusLangProvider extends DistributedLangProvider { // <!-- sample:LangKeygenSamples#ModLangProvider -->
    NimbusLangProvider(PackOutput output) { super(output, "nimbus", "en_us"); }

    @Override protected void addTranslations() { // <!-- sample:LangKeygenSamples#entryIntoFile -->
        file("keys").add(Items.DIAMOND, "Diamond"); // writes lang/en_us/keys.yaml
        add("nimbus.keys.inspect", "Inspect");      // writes lang/en_us/main.yaml
    }
}
```

## Contracts & pitfalls

- Only `<modId>.`-prefixed keys become constants; the rest — notably description ids like `block.<modId>.x` and `item.<modId>.x` — is json-only (LangKeysClassWriter.java:36-43).
- Never hand-edit the generated class or the packed json — the keys task wipes its output dir and both carry a "Do not edit" header (GenerateLangKeysTask.java:86-88,107-118; LangKeysClassWriter.java:61; LangJsonWriter.java:24).
- Wire nothing by hand: the source-set and `processResources` hooks already declare the task dependencies, so `build` alone refreshes class and jar resources (CloudLangPlugin.java:64-72).
- Must set `modId`: it is both the constant prefix and the json asset namespace (LangKeysClassWriter.java:36; CloudLangPlugin.java:45,58; GenerateLangResourcesTask.java:56).
- Never leave the default locale out: the class comes from it alone, and a `$field` under e.g. `zh_cn/` is inert (GenerateLangKeysTask.java:67-73).
- Must keep `$field` — the pinned constant name for its key — a legal non-keyword identifier, unique in scope; never add a third key to an annotated leaf (exactly `value` + `$field`, else dropped with a warning), a bad `$field` throws, and two keys deriving one constant name throw (LangKeysClassWriter.java:95-108; LangNameStyle.java:101-114; LangMerger.java:204-211).
- Merge order matters: hand-written roots scan first, datagen second (CloudLangPlugin.java:52,59); a later root overwrites a same-chunk key with a warning, a duplicate across two files of one locale throws at json write (LangMerger.java:116-135,155-165; LangJsonWriter.java:31-35).
- In yaml, nested maps flatten to the same dotted keys as the flat form; sequences are dropped and yaml outside a locale dir ignored, each with a warning (LangMerger.java:126-128,171-223).
- Point the data run's `--output` at `build/generated/datagen/resources/**`, or the plugin never sees the yaml: providers write into the sibling `lang` dir `generatedSourceDirectory` defaults to (build.gradle:75-79; DistributedLangProvider.java:79; CloudLangPlugin.java:42).

## See also

- [05](05-text-lang.md) — key discipline (never a key in a literal text slot, never `.string()` in a text slot) and the rich-text API.
- `CloudLibClient.java:100-103` — registering the provider through a GatherDataEvent listener.
- `build.gradle:16-21` — this repo's cloudLang config.
- `../NimbusProjection/build.gradle:14-19` — the same block on the consumer side.
- `cloudlang-plugin/src/test/java/dev/vfyjxf/cloudlib/gradle/lang/` — plugin sources and tests.
