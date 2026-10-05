package dev.vfyjxf.cloudlib.uitest;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.vfyjxf.cloudlib.uitest.agent.AgentResult;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServers;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServices;
import dev.vfyjxf.cloudlib.uitest.agent.AgentToolsBootstrap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/**
 * {@code /cloudlib agent ...}, the in-game switchboard of the agent debug tooling.
 *
 * <p>{@code server start|stop|status} drives the transport by hand and is the fallback when the
 * client was not launched with {@code -Dcloudlib.agent.server=true}; {@code pick} arms the element
 * picker, the in-game half of the "point at this element" flow, and points at the status endpoint
 * the selection appears on.
 *
 * <p>The literal {@code cloudlib} root is registered here as well as by the main mod and by
 * {@link CloudLibUiTestCommands}; Brigadier merges same-named roots by adding a second one's
 * children to the first, so the client ends up with one {@code /cloudlib} carrying {@code reload},
 * {@code uitest} and {@code agent} whichever listener runs first.
 *
 * <p>Every command runs on the client thread already, which is the thread the agent services
 * require, so the command path calls them directly rather than through {@code AgentToolService}.
 */
public final class CloudLibAgentCommands {

    private CloudLibAgentCommands() {}

    public static void register(RegisterClientCommandsEvent event) {
        if (FMLEnvironment.production) return;
        event.getDispatcher().register(agent());
    }

    private static LiteralArgumentBuilder<CommandSourceStack> agent() {
        return literal("cloudlib").then(
            literal("agent").then(
                literal("server").then(
                    literal("start").executes(ctx -> startServer(ctx.getSource(), AgentToolsBootstrap.requestedPort()))
                            .then(
                                argument("port", IntegerArgumentType.integer(0, 65535)).executes(
                                    ctx -> startServer(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "port"))
                                )
                            )
                ).then(literal("stop").executes(ctx -> {
                    AgentServers.stop();
                    feedback(ctx.getSource(), AgentServers.status().describe());
                    return 1;
                })).then(literal("status").executes(ctx -> {
                    feedback(ctx.getSource(), AgentServers.status().describe());
                    return 1;
                }))
            ).then(literal("pick").executes(ctx -> {
                send(ctx.getSource(), AgentServices.tools().pickerStart(), pickHint());
                return 1;
            }).then(literal("cancel").executes(ctx -> {
                send(ctx.getSource(), AgentServices.tools().pickerCancel(), "picker cancelled");
                return 1;
            })))
        );
    }

    private static int startServer(CommandSourceStack source, int port) {
        try {
            AgentServers.start(port);
            feedback(source, AgentServers.status().describe());
        } catch (RuntimeException e) {
            feedback(source, "agent server could not start: " + e.getMessage());
        }
        return 1;
    }

    private static String pickHint() {
        int port = AgentServers.isRunning() ? AgentServers.port() : AgentToolsBootstrap.requestedPort();
        return "picker armed — GET http://127.0.0.1:" + port + "/picker/status to read the selection";
    }

    private static void send(CommandSourceStack source, AgentResult result, String onSuccess) {
        if (result.ok()) {
            feedback(source, onSuccess);
        } else {
            feedback(source, "agent " + result.errorCode() + ": " + result.errorMessage());
        }
    }

    private static void feedback(CommandSourceStack source, String message) {
        source.sendSystemMessage(Component.literal("[agent] " + message));
    }
}
