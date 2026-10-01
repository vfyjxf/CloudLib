package dev.vfyjxf.cloudlib.samples;

import dev.vfyjxf.cloudlib.Constants;
import dev.vfyjxf.cloudlib.api.data.snapshot.Snapshot;
import dev.vfyjxf.cloudlib.api.network.UnaryFlowHandler;
import dev.vfyjxf.cloudlib.api.network.expose.Expose;
import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.SceneContext;
import dev.vfyjxf.cloudlib.api.ui.base.SceneHost;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.sync.BasicMenuScreen;
import dev.vfyjxf.cloudlib.api.ui.sync.menu.BasicMenu;
import dev.vfyjxf.cloudlib.api.ui.sync.menu.MenuInfo;
import dev.vfyjxf.cloudlib.api.ui.sync.menu.ServerMenuFactory;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Screen and synced-menu showcase for {@code docs/kb/02-screens-menus.md}: every method here is cited
 * from that file by a {@code <!-- sample:ScreenMenuSamples#method -->} marker.
 */
public final class ScreenMenuSamples {

    private ScreenMenuSamples() {}

    /** 02-screens-menus: a BasicScreen subclass only builds the tree — the base class owns the scene lifecycle. */
    public static WidgetGroup<Widget> basicScreenOwnsScene() {
        DemoScreen screen = new DemoScreen();
        screen.tree().addWidget(new WidgetGroup<Widget>());
        return screen.tree();
    }

    /** 02-screens-menus: any MC screen can host a scene when the init/mount/layout order is driven by hand. */
    public static Scene manualSceneMount(Screen host, int width, int height) {
        Scene scene = new Scene(new WidgetGroup<Widget>());
        scene.init();
        scene.mount(SceneContext.create(SceneHost.of(host)));
        scene.setLayoutArea(width, height);
        scene.layout();
        return scene;
    }

    /** 02-screens-menus: a BasicMenu declares its exposes in the constructor; each one becomes a menu channel. */
    public static Expose<Integer> menuDeclaresExpose(DemoMenu menu) {
        return menu.counter();
    }

    /** 02-screens-menus: BasicMenuScreen's container tick is what drives the menu handshake every tick. */
    public static void menuScreenTickSync(DemoMenuScreen screen) {
        screen.tickNow();
    }

    /** 02-screens-menus: MenuInfo.create ties a menu type id to its menu factory and screen factory. */
    public static MenuInfo<DemoMenu, Void> menuInfoRegistration() {
        return DemoMenu.info;
    }

    /** 02-screens-menus: a block-backed menu opens through the ServerMenuFactory MenuInfo builds. */
    public static ServerMenuFactory<DemoMenu, Void, BlockEntity> openMenuForBlock(
        Player player,
        BlockEntity blockEntity
    ) {
        ServerMenuFactory<DemoMenu, Void, BlockEntity> factory = DemoMenu.info.fromBlock(blockEntity);
        DemoMenu.info.openMenu(player, factory);
        return factory;
    }

    /** A screen that only builds its tree; init/mount/layout/render stay with BasicScreen. */
    static final class DemoScreen extends BasicScreen {

        DemoScreen() {
            tree().addWidget(new WidgetGroup<Widget>());
        }

        WidgetGroup<Widget> tree() {
            return mainGroup();
        }
    }

    /** A menu exposing one read-only counter, registered together with the screen that shows it. */
    static final class DemoMenu extends BasicMenu<Void> {

        static final MenuInfo<DemoMenu, Void> info = MenuInfo.create(
            ResourceLocation.fromNamespaceAndPath(Constants.namespace, "sample_menu"),
            DemoMenu::new,
            () -> DemoMenuScreen::new
        );

        private final Expose<Integer> counter = expose(
            "counter",
            Snapshot.readonlyOf(0),
            holder -> 0,
            UnaryFlowHandler.codecOf(ByteBufCodecs.VAR_INT)
        );

        DemoMenu(MenuType<DemoMenu> menuType, int containerId, Inventory playerInventory, Void holder) {
            super(menuType, containerId, holder, playerInventory);
        }

        Expose<Integer> counter() {
            return counter;
        }
    }

    /** A menu screen that exposes the container tick the base class keeps protected. */
    static final class DemoMenuScreen extends BasicMenuScreen<DemoMenu> {

        DemoMenuScreen(DemoMenu menu, Inventory playerInventory) {
            super(menu, playerInventory);
        }

        void tickNow() {
            containerTick();
        }
    }
}
