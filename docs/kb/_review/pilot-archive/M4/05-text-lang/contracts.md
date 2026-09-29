# Text & localization contracts

## Never
- never pass `LangEntry.key()` into a literal slot (`RichText.of(String)`, `Builder.text`, widget `of(String)`, `setPlaceholder`): it paints the bare key (`cloudlib.ui.empty`).
- never hand-type a key (a typo is drawn as the key at `RichTextLayouter.java:214`, no build-time check; args drop when the pattern lacks a placeholder, `:246`).
- never feed `.string()` into a `RichText`/widget slot: it freezes the language.
- never leave `popStyle()` unpaired or decorate with no content: both throw ISE (`RichText.java:281-287`, `:406-409`).
- never call `RichTexts.*` server-side (client font/language, `RichTextManager.java:49-54`).
- never treat `RichText` as a `RichNode`: pass `text.root()` to `RichTexts.layout(...)`.

## Must
- must route user-facing strings via `RichText.of(entry.get())`/`Builder.translatable(entry)`; wrap derived keys back into `LangEntry` (`of`/`suffix`).
- must check `isTextual()` before `toComponent()`: non-textual nodes throw ISE.
- must remember localized args: `RichNode` inlines, `Component` flattens, rest `String.valueOf` (`RichTextLayouter.java:275-279`).
- must let a bound theme slot win, else the literal color, else `0x00000000` (`RichTextStyle.java:91-101`; `of` in-tree, `ofActiveTheme` outside).
- must `invalidate()` a held `RichTextMeasure` after style/language changes; global cache drops on reload (`CloudLibClient.java:97`), width-keyed, read at render time (`RichTextWidget.java:229`).
- must keep `wrap(int)` >= 0 (IAE below); `unbounded` is `Integer.MAX_VALUE`.
- must box replaced elements explicitly: reservation, not break opportunity.
- must keep source CJK-free (comments too): `pmd CjkText` scans U+4E00–U+9FFF.
- must key only at whitelisted sinks (`LangKeyAsLiteralTextRule.java:39-48`): `KeyMapping.<init>`, `OptionSpec.*`, `Component.translatable`, `RichText.Builder.translatable`, `TranslatableNode.<init>`, `LangFile.add`, `Map.get`.
<!-- fixed from v2: whitelist also has `OptionSpec.*`, `TranslatableNode.<init>`; v2 said five. -->
