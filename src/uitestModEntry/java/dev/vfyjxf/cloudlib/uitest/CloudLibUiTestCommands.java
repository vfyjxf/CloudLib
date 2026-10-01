package dev.vfyjxf.cloudlib.uitest;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.vfyjxf.cloudlib.uitest.engine.UITestRunner;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

import java.util.ArrayList;
import java.util.List;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/**
 * {@code /cloudlib uitest list|run <selection>}, the manual entry point of the harness.
 *
 * <p>It runs scenarios against the world the player already has loaded and leaves the client up
 * afterwards, which is what makes a scenario debuggable by hand.
 *
 * <p>The literal {@code cloudlib} root is registered here as well as by the main mod, and Brigadier
 * merges same-named roots by adding the second one's children to the first, so whichever listener
 * runs first the client ends up with one {@code /cloudlib} carrying both {@code reload} and
 * {@code uitest}.
 */
public final class CloudLibUiTestCommands {

    private CloudLibUiTestCommands() {}

    public static void register(RegisterClientCommandsEvent event) {
        if (FMLEnvironment.production) return;
        event.getDispatcher().register(uiTest());
    }

    private static LiteralArgumentBuilder<CommandSourceStack> uiTest() {
        return literal("cloudlib").then(literal("uitest").then(literal("list").executes(ctx -> {
            List<String> names = ScenarioRegistry.names();
            ctx.getSource()
                    .sendSystemMessage(Component.literal(names.size() + " scenario(s): " + String.join(", ", names)));
            return names.size();
        })).then(
            literal("run").then(
                argument("selection", StringArgumentType.greedyString())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(selections(), builder))
                        .executes(ctx -> {
                            String selection = StringArgumentType.getString(ctx, "selection");
                            ctx.getSource()
                                    .sendSystemMessage(Component.literal(UITestRunner.runInteractive(selection)));
                            return 1;
                        })
            )
        ));
    }

    /** The suggestion list: the {@code all} term plus every registered scenario name. */
    private static List<String> selections() {
        List<String> terms = new ArrayList<>();
        terms.add("all");
        terms.addAll(ScenarioRegistry.names());
        return terms;
    }
}
