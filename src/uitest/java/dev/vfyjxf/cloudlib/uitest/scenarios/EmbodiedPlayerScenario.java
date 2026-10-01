package dev.vfyjxf.cloudlib.uitest.scenarios;

import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;

import java.util.Locale;

/**
 * The embodied player surface, end to end: the camera turns through the real mouse-look path, a WASD
 * hold walks the player, and a hotbar keybind selects a slot — all of it with no screen open and no
 * teleport doing the work.
 *
 * <p>The three assertions are the three claims the harness has to earn:
 *
 * <ul>
 *   <li><b>the turn is exact</b> — {@code turnBy} is the inverse of vanilla's own
 *       {@code turnPlayer} + {@code Entity.turn} scaling, so the rotation must move by the requested
 *       delta, not merely in the requested direction. The tolerance is float rounding, not slack.</li>
 *   <li><b>the walk is real</b> — holding {@code key.forward} for twenty ticks has to move the player
 *       along the yaw the camera holds, which can only happen if the bind really was down on the
 *       client's own ticks. A teleport would move the player but not along the yaw.</li>
 *   <li><b>the keyboard is real</b> — the hotbar bind is pressed through
 *       {@code KeyboardHandler.keyPress}, so {@code inventory.selected} follows the digit press.</li>
 * </ul>
 *
 * <p>The scene is the same air pad every CloudLib world scenario uses, so the walk starts on solid
 * ground in a world with nothing to collide with.
 */
@ClientScenario(
    name = "cloudlib.embodiedPlayer",
    group = "player",
    tags = {"suite", "player"},
    timeoutMs = 30_000,
    scenarioTimeoutMs = 120_000
)
public final class EmbodiedPlayerScenario {

    /** The pad's corners, in the air of the fixed superflat world. */
    private static final int padMin = -4;

    private static final int padMax = 4;

    private static final int padY = 4;

    /** Where the player stands, and the pose the scenario starts from. */
    private static final double playerX = 0.5;

    private static final double playerY = padY + 1;

    private static final double playerZ = 0.5;

    private static final float startYaw = 90.0F;

    private static final float startPitch = 0.0F;

    /** What the one scripted turn asks for, and the hotbar slot the keybind selects. */
    private static final float turnYaw = 15.0F;

    private static final float turnPitch = -7.5F;

    private static final int hotbarTarget = 3;

    /** How long the walk holds the forward bind, and how far it must have gone. */
    private static final int walkTicks = 20;

    private static final double walkMinimum = 0.5;

    /** Float rounding in {@code Entity.turn}, plus the two conversions the delta passes through. */
    private static final float turnTolerance = 0.05F;

    public void define(ScenarioBuilder build) {
        float[] aim = new float[2];
        double[] from = new double[3];
        double[] to = new double[3];

        build.guiScale(2).log(
            "embodiedPlayer: a scripted turn, a held forward bind and a hotbar keybind, all through the real handlers"
        ).serverTicks(5).awaitClientChunk(0, 0)

                .fill(padMin, padY, padMin, padMax, padY, padMax, Blocks.SMOOTH_STONE.defaultBlockState())
                .teleportPlayer(playerX, playerY, playerZ).yawPitch(startYaw, startPitch)
                .waitUntil("the client player stands on the pad", EmbodiedPlayerScenario::onPad)
                .waitUntil("the client camera carries the opening pose", () -> aimed(startYaw, startPitch))
                .check("the client camera carries the opening pose", () -> aimed(startYaw, startPitch))

                // the turn: the delta is inverted through the live sensitivity, so the rotation moves
                // by exactly what was asked for
                .action("record the pose before the turn", context -> recordAim(aim)).turn(turnYaw, turnPitch)
                .waitUntil("the turn lands on the camera", () -> turned(aim, turnYaw, turnPitch))
                .action(
                    "log the pose after the turn",
                    context -> context.log(
                        "turn: yaw " + aim[0] + " -> " + currentYaw() + ", pitch " + aim[1] + " -> " + currentPitch()
                    )
                )
                .check(
                    "the turn moved the yaw by the requested delta",
                    () -> Math.abs(currentYaw() - aim[0] - turnYaw) <= turnTolerance,
                    () -> "yaw delta " + (currentYaw() - aim[0]) + ", expected " + turnYaw
                )
                .check(
                    "the turn moved the pitch by the requested delta",
                    () -> Math.abs(currentPitch() - aim[1] - turnPitch) <= turnTolerance,
                    () -> "pitch delta " + (currentPitch() - aim[1]) + ", expected " + turnPitch
                )
                .check(
                    "the harness took the world's mouse-look",
                    () -> Minecraft.getInstance().mouseHandler.isMouseGrabbed()
                )

                // the walk: a bind held across ticks is the only way this player moves
                .action("record the pose before the walk", context -> recordWalk(from))
                .holdBind(options -> options.keyUp).ticks(walkTicks).releaseBind(options -> options.keyUp)
                .action("record the pose after the walk", context -> recordWalk(to))
                .action(
                    "log the walk",
                    context -> context
                            .log("walk: " + describe(from) + " -> " + describe(to) + " over " + walkTicks + " ticks")
                )
                .check(
                    "holding the forward bind displaced the player",
                    () -> horizontal(from, to) >= walkMinimum,
                    () -> "moved " + round(horizontal(from, to)) + " blocks, wanted at least " + walkMinimum
                )
                .check(
                    "the walk went the way the camera looks",
                    () -> alongYaw(from, to),
                    () -> "displacement " + round(to[0] - from[0]) + "," + round(to[1] - from[1]) + " against yaw "
                            + from[2]
                )

                // the keyboard: the hotbar bind is a real key press
                .hotbarSlot(hotbarTarget)
                .waitUntil("the hotbar keybind selects the slot", () -> selectedSlot() == hotbarTarget)
                .checkEquals("the hotbar keybind selected the slot", hotbarTarget, EmbodiedPlayerScenario::selectedSlot)
                .check("no screen was needed", () -> Minecraft.getInstance().screen == null);

        // the pad goes back: this scenario is a `shared` one, so what it built must not be a fixture
        // any later scenario has to work around
        build.teardownServer(() -> build.clearArea(padMin, padY, padMin, padMax, padY, padMax));
    }

    private static void recordAim(float[] into) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        into[0] = player.getYRot();
        into[1] = player.getXRot();
    }

    /** Records the player's position, with the camera's yaw as the walk's own reference. */
    private static void recordWalk(double[] into) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        into[0] = player.getX();
        into[1] = player.getZ();
        into[2] = player.getYRot();
    }

    private static String describe(double[] pose) {
        return "(" + round(pose[0]) + "," + round(pose[1]) + ") yaw " + pose[2];
    }

    private static String round(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static boolean turned(float[] before, float yaw, float pitch) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return false;
        return Math.abs(player.getYRot() - before[0] - yaw) <= turnTolerance
                && Math.abs(player.getXRot() - before[1] - pitch) <= turnTolerance;
    }

    private static float currentYaw() {
        LocalPlayer player = Minecraft.getInstance().player;
        return player == null ? Float.NaN : player.getYRot();
    }

    private static float currentPitch() {
        LocalPlayer player = Minecraft.getInstance().player;
        return player == null ? Float.NaN : player.getXRot();
    }

    /** The horizontal distance between two recorded poses. */
    private static double horizontal(double[] from, double[] to) {
        double dx = to[0] - from[0];
        double dz = to[1] - from[1];
        return Math.sqrt((dx * dx) + (dz * dz));
    }

    /**
     * Whether the walk went the way the camera looked: {@code key.forward} moves the player along
     * {@code (-sin yaw, cos yaw)}, which is what MC's own yaw convention makes of the bind.
     */
    private static boolean alongYaw(double[] from, double[] to) {
        double dx = to[0] - from[0];
        double dz = to[1] - from[1];
        double length = Math.sqrt((dx * dx) + (dz * dz));
        if (length < 1.0E-4) return false;
        double yaw = Math.toRadians(from[2]);
        double cosine = ((dx / length) * -Math.sin(yaw)) + ((dz / length) * Math.cos(yaw));
        return cosine > Math.cos(Math.toRadians(10.0));
    }

    private static boolean onPad() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return false;
        return Math.abs(player.getX() - playerX) < 0.5
                && Math.abs(player.getZ() - playerZ) < 0.5
                && Math.abs(player.getY() - playerY) < 0.5;
    }

    private static boolean aimed(float yaw, float pitch) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return false;
        return Math.abs(Mth.wrapDegrees(player.getYRot() - yaw)) < 1.0F && Math.abs(player.getXRot() - pitch) < 1.0F;
    }

    private static int selectedSlot() {
        LocalPlayer player = Minecraft.getInstance().player;
        return player == null ? -1 : player.getInventory().selected;
    }
}
