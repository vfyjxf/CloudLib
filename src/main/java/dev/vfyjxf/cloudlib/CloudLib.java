package dev.vfyjxf.cloudlib;

import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKinds;
import dev.vfyjxf.cloudlib.api.plugin.AnnotationPluginLookup;
import dev.vfyjxf.cloudlib.api.plugin.CloudLibPlugin;
import dev.vfyjxf.cloudlib.api.plugin.PluginLoader;
import dev.vfyjxf.cloudlib.api.ui.style.Styles;
import dev.vfyjxf.cloudlib.blockentity.BlockEntitySyncBatcher;
import dev.vfyjxf.cloudlib.debug.DebugConfig;
import dev.vfyjxf.cloudlib.network.CloudlibPayloads;
import dev.vfyjxf.cloudlib.network.subscription.ExposeServerRuntime;
import dev.vfyjxf.cloudlib.test.TestRegistry;
import dev.vfyjxf.cloudlib.util.Locations;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.event.lifecycle.FMLConstructModEvent;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.eclipse.collections.api.list.ImmutableList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public abstract sealed class CloudLib permits CloudLibClient, CloudLibServer {
    public static final Logger logger = LoggerFactory.getLogger("CloudLib");
    protected final ImmutableList<CloudLibPlugin> plugins;

    // TODO:Move thread unsafe operations to constructModEvent
    public CloudLib(ModContainer container, IEventBus modBus, Dist dist) {
        // region internal init
        plugins = PluginLoader.loadPlugin(logger, "CloudLib Plugin", AnnotationPluginLookup.of(CloudLibPlugin.class))
                .toImmutable();
        // endregion

        // region debug & test init
        if (!FMLEnvironment.production) {
            TestRegistry.register(modBus);
            DebugConfig.register(container);
        }
        // region

        // region fml lifecycle listener
        modBus.addListener(this::constructMod);
        modBus.addListener(this::commonSetup);
        modBus.addListener(this::loadComplete);
        // region

        // region register
        modBus.addListener(CloudlibPayloads::register);
        // endregion

        // region game-bus listeners
        // At each level's tick end, flush the per-dimension block-entity sync batcher: one merged
        // packet per dimension per tick, instead of one packet per block entity.
        NeoForge.EVENT_BUS.addListener((LevelTickEvent.Post event) -> {
            if (!event.getLevel().isClientSide) {
                BlockEntitySyncBatcher.get(event.getLevel()).flush((ServerLevel) event.getLevel());
                ExposeServerRuntime.instance().tick((ServerLevel) event.getLevel());
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) ExposeServerRuntime.instance().onLogout(player);
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                ExposeServerRuntime.instance().onDimensionChange(player);
            }
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> ExposeServerRuntime.reset());
        // endregion
    }

    protected void constructMod(FMLConstructModEvent event) {}

    protected void commonSetup(FMLCommonSetupEvent event) {
        // force the builtin style vocabulary to initialize up front — a broken
        // constant should fail fast rather than on first css parse
        Styles.init();
        ExposeKinds.init();
    }

    protected void loadComplete(FMLLoadCompleteEvent event) {}

    public static ResourceLocation of(String path) {
        return Locations.ofMod(path);
    }
}
