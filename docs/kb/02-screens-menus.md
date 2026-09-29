# Screens and synced menus

> When-to-read: subclassing `BasicScreen`/`BasicMenuScreen`, or registering a synced menu (`sync/menu`).

## Mental model

`BasicScreen`/`BasicMenuScreen` hand an MC screen to a CloudLib `Scene`: init, mount, layout, render and every input callback are proxied by the base, so a subclass constructor only composes a tree on `mainGroup()`. Otherwise, drive a bare `Scene` by hand: init → mount → setLayoutArea → layout. `BasicMenu` hosts its containerId's exposes — each declared `Expose` becomes a `menu`-subject channel named after it in this library's namespace — and `BasicMenuScreen` asks via `requestFromServer()` each tick, so values land only once the server answers with an offer. `MenuInfo` binds a menu type to its screen at registration time.

## Packages & imports

Root `dev.vfyjxf.cloudlib.Constants`; library paths below live under `dev.vfyjxf.cloudlib.`

- Scene: `api.ui.base.{BasicScreen, Scene, SceneContext, SceneHost, Widget, WidgetGroup, FocusScopeNode}`; `Widget` is a class, not an interface
- Hosts: `api.ui.base.host.{ScreenSceneHost, GlobalSceneHost}`
- Synced UI: `api.ui.sync.BasicMenuScreen`, `api.ui.sync.menu.{BasicMenu, MenuInfo, MenuFactory, ScreenFactory, ServerMenuFactory, MenuProviderType}`
- Network/data: `api.network.{UnaryFlowHandler, FlowHandler}`, `api.network.expose.{Expose, ReversedOnly, UnaryReversed}`, `api.data.snapshot.Snapshot`
- Minecraft (`net.minecraft.`): `client.gui.screens.Screen`, `world.inventory.MenuType`, `world.entity.player.{Inventory, Player}`, `network.codec.ByteBufCodecs`, `resources.ResourceLocation`, `world.level.block.entity.BlockEntity`
- NeoForge/annotations: `net.neoforged.fml.common.EventBusSubscriber`, `org.jetbrains.annotations.MustBeInvokedByOverriders`, `org.jspecify.annotations.Nullable`
- Both screen bases are client-only.

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `protected BasicScreen()` / `protected WidgetGroup<Widget> mainGroup()` / `protected Scene scene()` | base, tree, scene | ctor builds `mainGroup` + a separate overlay group; `mainGroup()` holds the `FocusScopeNode`, takes children, gets `applyLayout`; `scene()` = stabilize/layout (`base/BasicScreen.java:28-62`) |
| `@MustBeInvokedByOverriders protected void init()` | screen callback | an override must call `super.init()`; `onClose` runs `scene.destroy()` |
| `BasicMenuScreen(T menu, Inventory playerInventory)`, `T extends BasicMenu<?>` | container screen + scene | `player` readable; `TODO:Rework` (`sync/BasicMenuScreen.java:29-62`) |
| `protected void containerTick()` / `public void render(GuiGraphics, int, int, float)` | tick, draw | tick: `scene.tick()` while mounted, then `menu.requestFromServer()` / `sendReveredDataToServer()`; render: transparent, then `scene.render()`; `renderBg` empty |
| `static SceneHost of(Screen screen)` / `static SceneContext create(SceneHost host)` / `record ScreenSceneHost(Screen)` / `GlobalSceneHost` | hosts, context | `of` yields a `ScreenSceneHost`; font/width/height read live; `GlobalSceneHost` for no screen; `currentScreen()`/`typedScreen(Class)` `@Nullable` |
| `Scene.init()` / `mount(SceneContext)` | manual lifecycle | init → mount → setLayoutArea → layout (`base/Scene.java:689,721`) |
| `protected BasicMenu(MenuType<?> menuType, int containerId, P holder, Inventory inventory)` / `public void requestFromServer()` / `public void releaseFromServer()` | menu, ask/drop | expose host via `host()`; `@Nullable ExposeChannel<?> channel(String)`; repeat ask no-ops, no expose asks nothing; release = screen gone, menu open |
| `protected <T> Expose<T> expose(String name, Snapshot<T>, Function<P,T>, UnaryFlowHandler<T>)` / `protected <S,R> ReversedOnly<S,R> reversedOnly(String, FlowHandler<S,R>)` / `protected <T> UnaryReversed<T> unaryReversed(String, UnaryFlowHandler<T>)` | declare channels | declared at construction, one per channel; `Handle`/codec overloads exist; reversed pair rides `network.payload.MenuDataReversedPacket` |
| `static <M extends BasicMenu<?>, A, S extends Screen & MenuAccess<M>> MenuInfo<M,A> create(ResourceLocation, MenuFactory<M,A>, Supplier<ScreenFactory<M,S>>, A... typeCatch)` / `ServerMenuFactory<M,A,BlockEntity> MenuInfo.fromBlock(BlockEntity blockEntity)` / `<P> void MenuInfo.openMenu(Player player, ServerMenuFactory<M,A,P> infoProvider)` | register, open | only `create` registers the `net.minecraft.world.inventory.MenuType`; `fromBlock` defaults `resetOnClose=true`; `openMenu` writes provider id then provider |
| `M MenuFactory.createWithInit(MenuType<M>, int id, Inventory playerInv, A accessor)` / `S ScreenFactory.createScreen(M menu, Inventory inventory)` | both ends | the only path calling `menu.init()`; the screen side is `@FunctionalInterface` |
| `M ServerMenuFactory.createMenu(int containerId, Inventory inventory, Player player)` / `static ResourceLocation MenuProviderType.createId(String id)` | provider plumbing | the MenuProvider impl; `emptyName` → the `net.minecraft.world.Nameable` custom/display name; ids on `Constants.namespace`, `findAccessor` `@Nullable` |

## Minimal example

```java
final class DemoScreen extends BasicScreen {  // compose only
    DemoScreen() { mainGroup().addWidget(new WidgetGroup<Widget>()); }
}
final class DemoMenu extends BasicMenu<Void> {
    static final MenuInfo<DemoMenu, Void> INFO = MenuInfo.create(
        ResourceLocation.fromNamespaceAndPath(Constants.namespace, "demo_menu"),
        DemoMenu::new, () -> DemoMenuScreen::new);
    private final Expose<Integer> counter = expose("counter", Snapshot.readonlyOf(0),
        holder -> 0, UnaryFlowHandler.codecOf(ByteBufCodecs.VAR_INT));
    DemoMenu(MenuType<DemoMenu> type, int id, Inventory inv, Void holder) { super(type, id, holder, inv); }
}
final class DemoMenuScreen extends BasicMenuScreen<DemoMenu> {}
```

<!-- sample:ScreenMenuSamples#basicScreenOwnsScene -->
<!-- sample:ScreenMenuSamples#manualSceneMount -->
<!-- sample:ScreenMenuSamples#menuDeclaresExpose -->
<!-- sample:ScreenMenuSamples#menuScreenTickSync -->
<!-- sample:ScreenMenuSamples#menuInfoRegistration -->
<!-- sample:ScreenMenuSamples#openMenuForBlock -->

## Contracts & pitfalls

- Never override `init()` without `super.init()`; the screen never mounts. (`base/BasicScreen.java:53-62`, fw-01 FR-01)
- Never call `stabilize()`/`render()` on an unmounted `Scene` — throws "Scene is not mounted". (`base/Scene.java:881`)
- `quickMoveStack`/`stillValid` must be overridden; `BasicMenu` gives `ItemStack.EMPTY`/false. (`sync/menu/BasicMenu.java:346-354`)
- Never declare `expose(...)` after the first `requestFromServer()`: it subscribes once, so later declares lose their channel. (`sync/menu/BasicMenu.java:135-139`)
- `MenuProviderType.createId(...)` must build on `Constants.namespace`; hardcoding lands it elsewhere. (fw-06 FR-05)
- Never put overlays in `mainGroup`; `BasicScreen` keeps a separate overlay group. (`base/BasicScreen.java:39`) Inworld overlays are a separate system.
- Opening a menu pushes nothing; values arrive only once `requestFromServer()` is answered with an offer. (`sync/menu/BasicMenu.java:64-71`)
- `BasicMenu` carries plain channels only: ends of different shape ride one channel of the derived form, else serve the block kind via ExposeProviders. (`sync/menu/BasicMenu.java:73-76`)
- Keep the `@EventBusSubscriber` dist-less and move the client hook into a nested `Dist.CLIENT` listener, as `MenuInfo` does. (`sync/menu/MenuInfo.java:34,168`, fw-06 FR-M4)
- `ServerMenuFactory.createMenu` throws `java.lang.IllegalStateException` without an accessor. (`sync/menu/ServerMenuFactory.java:34-39`)
- A `MenuProviderType` absent from MenuInfo's static-block providerTypes makes create throw an IllegalStateException. (`sync/menu/MenuInfo.java:43-47,97`)

## See also

- `../../../pmd-evidence/framework-rules/fw-01-widget-lifecycle.md`, `../../../pmd-evidence/framework-rules/fw-06-registration-lifecycle.md`
- [Widget tree, mount, focus](01-widget-tree.md)
- [Layout and stabilize](03-layout.md)
- [Reversed payloads](07-network-payloads.md)
- [Expose and snapshot](08-data-sync-events.md)
