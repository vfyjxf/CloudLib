# Item count badge geometry

> When-to-read: you draw or configure the count a slot cell shows — the `SceneCanvas` badge overload, the `ItemCountFormat` label ladder, or the `CountLook` / `CountStyle` values the cell resolves from `--count-style`.

## Mental model

The digits are painted by `SceneCanvas`, but chosen and coloured by the slot cell (`SlotCellWidget.java:103`) reads `--count-style` plus the three inks from its own style context and hands the canvas a `CountStyle` value, so the canvas never consults a theme. A `CountLook` is palette-free geometry — it fixes where the digits sit and how tall the cell must be — while the colours stay on the widget. `ItemCountFormat` owns the label ladder and the two scale rules every look reads. A cell whose `--count-style` is absent or unknown resolves no look and paints the byte-identical vanilla decoration, so stock CloudLib is untouched.

## Packages & imports

- `dev.vfyjxf.cloudlib.api.ui.canvas` — `SceneCanvas`, `CountLook`, `CountStyle`, `ItemCountFormat`.
- `dev.vfyjxf.cloudlib.ui.widget` — the callers that resolve them (SlotCellWidget, SlotGridWidget, IconRowWidget); widgets: [13](13-ready-widgets.md).
- `dev.vfyjxf.cloudlib.api.ui.style` — `StyleVar` when a caller emits the `--count-*` tokens.

## API quick reference

`…` = overloads. Anchors: `SceneCanvas.java`, then the shorter names continue in their own file.

| Signature | Purpose | Contract |
| --- | --- | --- |
| `SceneCanvas.renderItemDecorations(ItemStack, int x, int y, @Nullable String text, @Nullable CountStyle badge)` | themed badge | a null badge delegates to the vanilla overload; the durability bar draws either way (`SceneCanvas.java:2327,1784`) |
| `CountStyle.of(CountLook, @Nullable Integer ink, @Nullable Integer plate, @Nullable Integer shadow)` | value + defaults | a missing ink falls to `defaultInk` white, plate to `0xC010131A`, shadow to `0xFF3C3C3C` (`CountStyle.java:41,22,25,28`) |
| `CountStyle.plateAt(float)` / `recompose(int, float)` | derived alphas | replaces the alpha channel, keeps RGB, clamps `[0,1]`; `chipAlpha` 0.60, `bannerAlpha` 0.92 (`CountStyle.java:56,65,31,34`) |
| `CountLook.byIdent(@Nullable String)` | look lookup | case-insensitive `d1`..`d6`; null or unknown → null (`CountLook.java:50`) |
| `CountLook.cellHeight()` / `growsCell()` / `iconInsetY()` | cell box | `d3` is 23px with the icon inset 0; the other five are 18px, inset 1 (`CountLook.java:63,68,73,35,47`) |
| `CountLook.cellWidth` / `baseCellHeight` / `iconSize` / `iconInset` / `tabHeight` / `smallPlateHeight` / `tabCellHeight` | the shared pixels | 18 / 18 / 16 / 1 / 7 / 6 / 23 (`CountLook.java:32,35,38,41,44,47,50`) |
| `ItemCountFormat.abbreviate(int)` | the label ladder | `<1000` raw, `<1e6` `X.Yk`, else `X.YM`; a trailing `.0` drops; `999_999` crosses to `1M` (`ItemCountFormat.java:35`) |
| `ItemCountFormat.nominalScale(String)` / `glyphs(String)` / `fitScale(int, float, int)` / `glyphHeight(float)` | scale rules | 0.75 up to 3 glyphs else 0.5; fit never exceeds nominal; height is 8×scale, floored at 1 (`ItemCountFormat.java:62,67,76,84,18,21,24`) |

## Minimal example

```java
void drawBadge(SceneCanvas canvas, ItemStack stack) {
    CountStyle themed = CountStyle.of(CountLook.d2, 0xFFF2F5FA, 0xCC10131A, null);
    canvas.renderItemDecorations(stack, 1, 1, null, themed);
}
```

## Contracts & pitfalls

- `SceneCanvas` reads no `StyleVar`; resolution happens on the widget (`SlotCellWidget.java:103,203`). Never add a theme lookup to the canvas.
- The three-arg vanilla overload is untouched and is what a null badge falls through to (`SceneCanvas.java:1784,1810`).
- Only `d3` grows the cell; the row/grid stride re-derives from the cells' `preferredHeight()` (`SlotCellWidget.java:108`; `SlotGridWidget.java:92,140`; `IconRowWidget.java:183`).
- Plates and banners use the existing `roundedRect` SDF (`SceneCanvas.java:997,1004,2421,2441`) — never a new corner raster path.
- A d2/d4 plate pads and grows with its label's rung: 7px tall with 2px horizontal padding at the 0.75 rung, 6px with 1px at the 0.5 rung, and it drops its padding rather than leave the cell (`SceneCanvas.java:2399,2403,2411,2421`).
- The label always comes from `ItemCountFormat`, so a count never picks up a locale grouping separator (`ItemCountFormat.java:35`).

## See also

- [13-ready-widgets.md](13-ready-widgets.md) the slot widgets and the `--count-style` / `--count-ink` / `--count-plate` / `--count-shadow` knobs
- [11-canvas-misc.md](11-canvas-misc.md) the canvas primitives and textures
- [04-styles-themes.md](04-styles-themes.md) `--*` custom properties, `StyleVar`
