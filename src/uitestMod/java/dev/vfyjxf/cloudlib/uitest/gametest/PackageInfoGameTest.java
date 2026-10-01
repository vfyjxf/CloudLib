package dev.vfyjxf.cloudlib.uitest.gametest;

import dev.vfyjxf.cloudlib.Constants;
import dev.vfyjxf.cloudlib.uitest.UiTestConstants;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Optional;

/**
 * The cheap guard that the harness mod itself loaded on the dedicated dist.
 *
 * <p>Every other game test here speaks for the library; this one speaks for the mod that carries
 * them. It resolves the harness by its id and then loads one class out of each of the three source
 * sets the mod is built from — the engine, the scenarios and the game tests — so a mods.toml that
 * stopped naming a tree, a folder that dropped out of the mod, or a name that only exists in the
 * compiled sources of another run fails here, in one line, instead of surfacing as a test that
 * silently never ran.
 *
 * <p>Loading is deliberately as weak as it can be: no class is initialised, so a client-only type
 * inside a method body is still fine — the point is that the class file is there and links.
 */
@GameTestHolder(UiTestConstants.modId)
public final class PackageInfoGameTest {

    /** One class per source set of the harness mod: the engine, the scenarios, and these tests. */
    private static final List<String> harnessClasses = List.of(
        "dev.vfyjxf.cloudlib.uitest.mp.MpScenarioRegistry",
        "dev.vfyjxf.cloudlib.uitest.scenarios.BootSmokeScenario",
        "dev.vfyjxf.cloudlib.uitest.gametest.PackageInfoGameTest"
    );

    private PackageInfoGameTest() {}

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theHarnessModAndItsClassTreesLoad(GameTestHelper helper) {
        Optional<? extends ModContainer> harness = ModList.get().getModContainerById(UiTestConstants.modId);
        if (harness.isEmpty()) {
            helper.fail("the harness mod " + UiTestConstants.modId + " is not loaded on this dist");
            return;
        }
        if (!UiTestConstants.modId.equals(harness.get().getModId())) {
            helper.fail("the harness mod resolved as " + harness.get().getModId());
            return;
        }
        if (ModList.get().getModContainerById(Constants.modId).isEmpty()) {
            helper.fail("the library mod " + Constants.modId + " is not loaded next to the harness");
            return;
        }
        for (String name : harnessClasses) {
            if (!loads(name)) {
                helper.fail("the harness class " + name + " does not load on the dedicated dist");
                return;
            }
        }
        helper.succeed();
    }

    private static boolean loads(String name) {
        try {
            Class.forName(name, false, PackageInfoGameTest.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError missing) {
            return false;
        }
    }
}
