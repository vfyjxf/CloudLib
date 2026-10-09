package dev.vfyjxf.cloudlib.uitest.agent;

import dev.vfyjxf.cloudlib.uitest.UiTestConstants;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Auto-starts the agent debug server from a JVM property, without a player typing a command.
 *
 * <p>NeoForge 21.1 has no {@code ClientStartedEvent}; {@link FMLClientSetupEvent}, delivered on the
 * mod event bus for the {@code cloudlibuitest} mod, is the client-side lifecycle point closest to it
 * and fires before the game loop. The transport does not touch Minecraft to bind, so starting here
 * is safe even though {@code Minecraft.getInstance()} may still be null; requests received that
 * early answer {@link AgentErrors#notRunning} and start working once the client is up.
 *
 * <p>Only a client with {@code -Dcloudlib.agent.server=true} starts anything. The port comes from
 * {@code -Dcloudlib.agent.port} (default 8790, {@code 0} for an OS-chosen one). A bind failure is
 * logged and swallowed: a debug server must never keep the game from booting.
 */
@EventBusSubscriber(modid = UiTestConstants.modId, value = Dist.CLIENT)
public final class AgentToolsBootstrap {

    /** The JVM property that asks the client to start the agent server at boot. */
    public static final String startProperty = "cloudlib.agent.server";

    /** The JVM property that pins the agent server's port. */
    public static final String portProperty = "cloudlib.agent.port";

    /** The port used when {@link #portProperty} is unset or unreadable. */
    public static final int defaultPort = 8790;

    private static final Logger log = LoggerFactory.getLogger("cloudlib-agent");

    private AgentToolsBootstrap() {}

    @SubscribeEvent
    @SuppressWarnings("PMD.UnusedFormalParameter") // the bus signature requires the event parameter
    public static void onClientSetup(FMLClientSetupEvent event) {
        if (FMLEnvironment.production) return;
        if (!Boolean.getBoolean(startProperty)) return;
        try {
            AgentServers.start(requestedPort());
        } catch (RuntimeException e) {
            log.error("cloudlib-agent could not start on 127.0.0.1:{}", requestedPort(), e);
        }
    }

    /**
     * Stops the transport as the game closes, so the port is released and the discovery file does
     * not outlive its process. NeoForge 21.1 has no {@code ClientStoppingEvent};
     * {@link GameShuttingDownEvent} fires on the physical client with the GL context still up.
     */
    @SubscribeEvent
    @SuppressWarnings("PMD.UnusedFormalParameter") // the bus signature requires the event parameter
    public static void onGameShuttingDown(GameShuttingDownEvent event) {
        if (AgentServers.isRunning()) {
            AgentServers.stop();
        }
    }

    /** The port the properties ask for, falling back to {@link #defaultPort}. */
    public static int requestedPort() {
        String raw = System.getProperty(portProperty);
        if (raw == null || raw.isBlank()) {
            return defaultPort;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            log.warn("cloudlib-agent ignoring an unreadable port '{}', using {}", raw, defaultPort);
            return defaultPort;
        }
    }
}
