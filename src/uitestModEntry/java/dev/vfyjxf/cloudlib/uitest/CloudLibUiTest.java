package dev.vfyjxf.cloudlib.uitest;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;

/**
 * The dev-only UI test harness, packaged as a mod of its own.
 *
 * <p>Nothing but the harness runs loads it: the harness runs list it in their loaded mods, every
 * other run and production do not, and {@code cloudlib}'s jar carries neither its classes nor its
 * mixins. That is what keeps the instrumentation out of a normal dev client and out of the shipped
 * artifact while still letting a booted client register {@code /cloudlib uitest} and apply the
 * input-capture mixins.
 *
 * <p>It lives in the mod's entry source set rather than with the engine: FML rejects a mod file that
 * contains a {@code @Mod} class whose id the file's {@code neoforge.mods.toml} does not declare, and
 * the unit tests run inside a mod that merges the engine with {@code cloudlib} — so the engine must
 * be free of this class.
 *
 * <p>The command is registered on the game bus only on the client: {@code mpServer} loads this mod
 * too, because the engine runners live there, but a dedicated server has no client command surface.
 *
 * @see UiTestConstants#modId
 * @see CloudLibUiTestCommands
 */
@Mod(UiTestConstants.modId)
public final class CloudLibUiTest {

    public CloudLibUiTest(Dist dist) {
        if (dist.isClient()) {
            NeoForge.EVENT_BUS.addListener(CloudLibUiTestCommands::register);
            NeoForge.EVENT_BUS.addListener(CloudLibAgentCommands::register);
        }
    }
}
