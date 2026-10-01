package dev.vfyjxf.cloudlib.uitest.mp;

import dev.vfyjxf.cloudlib.uitest.UiTestConstants;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * The dist gate for multi-process scenarios, run on the game-test server.
 *
 * <p>{@code define} runs in the dedicated-server process too, and instantiating the scenario class
 * is the moment it links. A scenario that references a client-only type somewhere the JVM has to
 * resolve it — a lambda whose erased signature names one, rather than a lambda body that does —
 * therefore has to fail <em>here</em>, with a message naming the scenario, instead of taking
 * {@code runMpTest} down with a {@code NoClassDefFoundError} nobody can attribute to anything.
 *
 * <p>It also checks three structural rules a broken scenario would otherwise discover as a
 * timeout: the segment list is not empty, the scenario declared at least one client role, and every
 * segment it declares names one of them. A segment nobody owns leaves every other process parked on
 * its barrier until the scenario's budget runs out.
 */
@GameTestHolder(UiTestConstants.modId)
public final class MpScenarioDistLoadingTest {

    private MpScenarioDistLoadingTest() {}

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void mpScenariosDefineOnTheDedicatedServer(GameTestHelper helper) {
        List<MpScenarioRegistry.Entry> entries = MpScenarioRegistry.scan();
        if (entries.isEmpty()) {
            helper.fail("no multi-process scenario is registered, so this gate covers nothing");
            return;
        }
        for (MpScenarioRegistry.Entry entry : entries) {
            check(helper, entry);
        }
        helper.succeed();
    }

    private static void check(GameTestHelper helper, MpScenarioRegistry.Entry entry) {
        MpScenarioPlan plan;
        try {
            plan = entry.plan();
        } catch (GameTestAssertException assertion) {
            throw assertion;
        } catch (Throwable thrown) {
            helper.fail(
                "MP scenario '" + entry.name() + "' cannot load or define on a dedicated server - "
                        + "a client-only type leaked into a lambda signature? " + thrown
            );
            return;
        }
        if (plan.segments().isEmpty()) {
            helper.fail("MP scenario '" + entry.name() + "' declared no segments");
            return;
        }
        List<String> clients = plan.clients();
        if (clients.isEmpty()) {
            helper.fail("MP scenario '" + entry.name() + "' declared no client roles");
            return;
        }
        for (MPSegment segment : plan.segments()) {
            checkRole(helper, entry.name(), clients, segment, "segment");
        }
        for (MPSegment segment : plan.teardownSegments()) {
            checkRole(helper, entry.name(), clients, segment, "teardown segment");
        }
    }

    private static void checkRole(
        GameTestHelper helper,
        String scenario,
        List<String> clients,
        MPSegment segment,
        String what
    ) {
        @Nullable
        String role = segment.role();
        if (role != null && !clients.contains(role)) {
            helper.fail(
                "MP scenario '" + scenario + "' has a " + what + " (" + segment.description() + ") naming role '" + role
                        + "', which it never declared as a client " + clients
            );
        }
    }
}
