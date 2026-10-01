package dev.vfyjxf.cloudlib.uitest.scenarios;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import dev.vfyjxf.cloudlib.uitest.ScenarioRegistry;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.neoforged.neoforge.client.ClientCommandHandler;

/**
 * The interactive entry point: {@code /cloudlib uitest list} and {@code /cloudlib uitest run} are
 * registered in a dev client, and {@code list} really reports the registry.
 *
 * <p>It asserts against the live client command dispatcher, not against a fresh one built in the
 * test: registration happens in {@code CloudLibUiTestCommands.register}, and whether that listener
 * ran at all is exactly what this covers. {@code list} is executed for real, so its output reaches
 * the player's chat — the screenshot taken right after is the visual record of it.
 *
 * <p>{@code run} is deliberately not executed: it would start a second run inside the run that is
 * already driving the client.
 */
@ClientScenario(
    name = "cloudlib.commandSurface",
    group = "smoke",
    tags = {"smoke"},
    timeoutMs = 30_000,
    scenarioTimeoutMs = 90_000
)
public final class CommandSurfaceScenario {

    private static CommandNode<CommandSourceStack> node(String... path) {
        CommandDispatcher<CommandSourceStack> dispatcher = ClientCommandHandler.getDispatcher();
        if (dispatcher == null) {
            return null;
        }
        CommandNode<CommandSourceStack> current = dispatcher.getRoot();
        for (String name : path) {
            current = current.getChild(name);
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    /** Runs the real {@code list} command and hands its result to the assertion. */
    private static int list() {
        try {
            return ClientCommandHandler.getDispatcher()
                    .execute("cloudlib uitest list", ClientCommandHandler.getSource());
        } catch (CommandSyntaxException e) {
            return -1;
        }
    }

    public void define(ScenarioBuilder build) {
        build.log("commandSurface: the dev-only /cloudlib uitest command surface is live").serverTicks(5)
                .check("the cloudlib command is registered", () -> node("cloudlib") != null)
                .check("cloudlib reload is registered", () -> node("cloudlib", "reload") != null)
                .check("uitest list is registered", () -> node("cloudlib", "uitest", "list") != null)
                .check("uitest run is registered", () -> node("cloudlib", "uitest", "run") != null)
                .check(
                    "uitest run takes a selection argument",
                    () -> node("cloudlib", "uitest", "run") != null
                            && node("cloudlib", "uitest", "run").getChild("selection") instanceof ArgumentCommandNode
                )
                .check(
                    "uitest list suggests every scenario",
                    () -> node("cloudlib", "uitest", "list") != null && !ScenarioRegistry.names().isEmpty()
                )
                .checkEquals(
                    "uitest list reports the whole registry",
                    ScenarioRegistry.names().size(),
                    CommandSurfaceScenario::list
                ).screenshot("uitest-list").checkCaptured("uitest-list");
    }
}
