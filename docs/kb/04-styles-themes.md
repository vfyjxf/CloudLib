# Style keys, themes and css custom properties

> When-to-read: you touch `Styles` / `useStyle` / `StyleKey`, load theme css, or add a `--*` custom property or an effect.

## Mental model

Resolution replays three ordered segments (`Widget.java:1262`) — `defaultStyle` (`Widget.java:1137`), the theme's matched rules, then code writes — and the last to speak owns the key, so a `set` survives a refresh while a write straight into the style context is erased. The vocabulary is closed: only `BuiltinKeys` may construct a `StyleKey`, so anything past the builtins is a css custom property (`--name`) read through a `StyleVar` lens, unregistered on both sides. A theme is a parsed stylesheet, and each widget resolves its `UIStyle` by matching tag, id, class, attribute, part and state on its selector surface.

## Packages & imports

All under `dev.vfyjxf.cloudlib.`; anchors are `api/`-relative and `:NNN` continues the last file.

- `api.ui.style.{Styles,UIStyle,UIStyles,StyleVar,StyleContext,VisualContext,Theme,Themes,StyleEvents,Edge,EdgeRect,Shadow,ScrollbarStyleData}` (note: `StyleVar` is here, not `…style.key`)
- `api.ui.style.key.{BuiltinKeys,StyleKey,StyleEntry,StyleValue,StyleValues,VarBinding}`
- `api.css.{CssParser,Stylesheet,CssError,ComponentValue,Tokens,Specificity,PseudoClass,Declaration}`
- `api.ui.texture.{VisualTexture,NineSliceTexture,BuiltInTextures}`
- `api.ui.effect.UIEffects` and `api.ui.base.Widget`
- MC: `net.minecraft.resources.ResourceLocation`

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `Styles.byId(String)`, `Styles.shorthand(String): Shorthand`, `Styles.all()`, `Styles.names()` | lookup | kebab-case ids, aliases normalized first, `null` when unknown; a facade over `BuiltinKeys` (`Styles.java:19`, `BuiltinKeys.java:75,80,85,90`) |
| `UIStyle.of(StyleEntry...)`, `UIStyle.merge(UIStyle)` | bundling | immutable; duplicate key, later entry wins (`UIStyle.java:75,144`) |
| `UIStyles.padding/margin/border/gap/inset/sizeOf(float)`, `zIndex(int)`, `opacity(float)`, `shadow(float, float, float, int)` | factories | box forms expand per-edge and feed `useStyle` directly; single-value forms wrap `Styles.<key>.of(...)` (`UIStyles.java:163,507,551`) |
| `UIStyles.var(String, String)`, `var(String, Tokens)`, `var(StyleVar<T>, T)`, `StyleVar.texture(String)`, `orElse(T)`, `withWriter(Function<T, String>)` | custom props | binding yields a `VarBinding`; a writer-less lens is read-only, `write` throws `java.lang.IllegalStateException` (`UIStyles.java:1305`, `StyleVar.java:101,174,179`) |
| `Widget.useStyle(UIStyle)`, `useStyle(StyleEntry...)`, `set(StyleKey<T>, T)`, `setVar(StyleVar<T>, T)`, `style()`, then `StyleContext.get(StyleKey<T>)`, `var(StyleVar<T>)`, `addChangeListener(StyleKey<T>, StyleChangeListener<T>)` | write and read | writes append as they apply, no dedupe; inline vars outrank theme vars and survive refreshes; reads fall back to the key's initial value or the lens's `orElse` (`Widget.java:1033,1046,1077,1107,1112,1029`; `StyleContext.java:104,171,212`) |
| `new Theme(ResourceLocation, Stylesheet[, Theme.Meta])`, `Theme.compose(List<Theme>)`, `resolve(Widget[, Consumer<String>])`, `applyTree(Widget[, Consumer<String>])` | build and resolve | a one-layer stack returns that layer; `Theme.Meta` fields are optional; no `Theme.of` (`Theme.java:48,77,108,127`) |
| `Themes.register(Theme)`, `setActive(ResourceLocation)`, `setActive(List<ResourceLocation>)`, `active()`, `activeIds()`, `refreshTree(Widget)`, `reload()` | active stack | no `register(id, theme)` overload — the id comes from `theme.id()`; activation fires `StyleEvents.themeReload` (`Themes.java:38,64,76,89,125`, `StyleEvents.java:17`) |
| `CssParser.parse(String)`, `parse(String, List<CssError>)`, `parseValueList(String)`, `parseSelectorList(String)` | parsing | errors collect in `CssError`, never thrown; failure yields an empty or partial `Stylesheet`, never `null` (`CssParser.java:27,32,38,47`) |
| `NineSliceTexture.of(ResourceLocation, int, int, int)`, `withWrap(NineSliceTexture.Wrap)`, `BuiltInTextures.get(@Nullable String)`, `Styles.background`, `Styles.baseBackground` and siblings | textures | wrap defaults to `Wrap.repeat`; unknown ids give `null`; `background` writes through `VisualContext.setBackground(...)`; css spells a texture `nine-slice("<path>", <border>)` or `built-in(<ns:NAME>)`; the surface keys are `StyleKey<VisualTexture>` too (`NineSliceTexture.java:77,138,822`, `BuiltInTextures.java:454`, `BuiltinKeys.java:662,831`) |
| `EdgeRect.all(T)`, `symmetric(T, T)`, `with(Edge, @Nullable T)`, `Shadow.of(float, float, float, int)`, `ScrollbarStyleData.empty()`, `applyTo(ScrollState)`, `Specificity(int, int, int)` | value types | an `EdgeRect` edge may be `null`; `applyTo` writes only set fields; specificity compares lexicographically (`EdgeRect.java:61,74,252`, `Shadow.java:11`, `ScrollbarStyleData.java:34`, `Specificity.java:22`) |
| `UIEffects.compose(Effect...)`, `autoFocus()`, `scrollable(ScrollState)`, `verticalScroll()`, `horizontalScroll()`, `floating(...)` | effects | an effect is not idempotent — applying it again re-runs its work (`UIEffects.java:30`) |

## Minimal example

```java
var panel = ui.widget.TextWidget.of("panel").addStyleClass("panel");
panel.useStyle(UIStyles.padding(4f), UIStyles.zIndex(10));
panel.set(Styles.background, NineSliceTexture
    .of(ResourceLocation.fromNamespaceAndPath("ns", "gui/panel.png"), 8, 8, 3)
    .withWrap(NineSliceTexture.Wrap.stretch));

var sheet = CssParser.parse(".panel{padding:4px;background:nine-slice(\"ns:gui/panel.png\",3)}");
var id = ResourceLocation.fromNamespaceAndPath("demo", "panel");
Themes.register(new Theme(id, sheet));
Themes.setActive(id);
Themes.refreshTree(panel);
```

<!-- sample:StyleThemeSamples#codeStyleComposition -->
<!-- sample:StyleThemeSamples#customPropertyLens -->
<!-- sample:StyleThemeSamples#themeFromCssText -->
<!-- sample:StyleThemeSamples#activateThemeStack -->
<!-- sample:StyleThemeSamples#visualValueTypes -->
<!-- sample:StyleThemeSamples#behaviorEffects -->

## Contracts & pitfalls

- Never write `widget.style().set(...)`, `style.apply(...)` or `visualContext().setZIndex(...)` — each bypasses `codeStyles`, raises no dirty flag, and dies on refresh; read styles back through `style().get(key)` / `style().var(lens)`.
- Never call `useStyle` / `set` from a tick, render, `apply*` or `update*` repeat path — segments only append (`Widget.java:1046`).
- Property names must start with `--`, else `StyleVar` / `VarBinding` construction throws `java.lang.IllegalArgumentException`; never construct a `StyleKey` yourself — package-private constructor, every key a `BuiltinKeys` constant (`StyleVar.java:50`, `VarBinding.java:18`, `StyleKey.java:37`).
- Never invent `--background`; the slot is `Styles.background`.
- Build `new Theme(id, sheet)` first: `Themes.register` takes a `Theme` alone.
- After `setActive(...)`, re-resolve mounted roots via `Themes.refreshTree(root)`; activation is a stack swap, never persisted (`Themes.java:125`).
- `--*` are token streams substituted where `setVar` runs, not where they are read (`StyleContext.java:188`).
- An unresolvable `var()` poisons its declaration, which is dropped; unknown property names warn and drop (`ThemeEngine.java:54,103`).
- Only `:root`-scoped `--*` reach `Theme.rootVars()` (`Theme.java:152`).
- Class matching is case-sensitive, tag matching is not: `styleTag()` strips a trailing `Widget` and kebab-cases the rest (`internal/ui/style/SelectorMatcher.java:176`, `Widget.java:1293`).
- Add classes with `addStyleClass(String)` (`Widget.java:1157`); never re-occupy builtin states (`hovered`, `active`, `enabled`, `disabled`, `focused`) via `addStyleState` (`Widget.java:1200,1328`).
- Whole-tree resolution must share one cascade: `Theme.applyTree` does, `Theme.resolve` per node does not (`Theme.java:127`).

## See also

- [Style deep dive](../style-system.md)
- [Theme deep dive](../theme-system.md)
- [Widget tree and scenes](01-widget-tree.md)
- [Layout engine](03-layout.md)
- [Text and language](05-text-lang.md)
- [Canvas and misc APIs](11-canvas-misc.md)
