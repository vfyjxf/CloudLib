package dev.vfyjxf.cloudlib.uitest.scenarios;

import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.ui.widget.ColumnWidget;
import dev.vfyjxf.cloudlib.ui.widget.LabelWidget;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import dev.vfyjxf.cloudlib.uitest.api.Selectors;
import dev.vfyjxf.cloudlib.uitest.api.ServerContext;
import dev.vfyjxf.cloudlib.uitest.api.StepKind;
import dev.vfyjxf.taffy.style.TaffyDimension;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;

import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.alignItemsFlexStart;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.flexShrink;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.padding;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.sizeOf;

/**
 * The world-mutation surface: every {@code ServerContext} mutator runs once, and the client is then
 * asserted to have seen the result through its own level.
 *
 * <p>The distinction that matters here is between "the server did it" and "the client has it". A
 * server-side assertion would only restate the call; every check below reads the client's own
 * {@code mc.level}, {@code mc.player} and {@code mc.level.getDayTime()}, so it can only pass once a
 * packet has arrived and the client has applied it. That is why most of them are waits.
 *
 * <p>The block entity is a sign rather than a chest: a sign's update tag carries its text, so
 * mutating the block entity server-side and reading the line back on the client proves the
 * {@code withBlockEntity} handshake reached the wire, not just the server thread.
 *
 * <p>The screen exists only so that {@code waitForText} has a rendered label to wait on: it holds
 * one label whose text the scenario flips once the world assertions are done.
 */
@ClientScenario(
    name = "cloudlib.serverWorld",
    group = "suite",
    tags = {"suite"},
    hideGui = true,
    timeoutMs = 30_000,
    scenarioTimeoutMs = 120_000
)
public final class ServerWorldScenario {

    /** The pad's corners, in the air of the fixed superflat world. */
    private static final int padMin = -2;

    private static final int padMax = 2;

    private static final int padY = 4;

    /** The sign's position, on top of the pad. */
    private static final BlockPos signPos = new BlockPos(1, padY + 1, 1);

    /** The block that is placed and then cleared again. */
    private static final BlockPos clearedPos = new BlockPos(0, padY + 1, 0);

    /** The line written into the sign. */
    private static final String signLine = "uitest";

    /** Where the player is sent, and how they are aimed. */
    private static final double playerX = 0.5;

    private static final double playerY = padY + 1;

    private static final double playerZ = 0.5;

    private static final float playerYaw = 90f;

    private static final float playerPitch = 10f;

    /** The text the status label starts with and the text it is flipped to. */
    private static final String pendingText = "pending";

    private static final String readyText = "world: synced";

    private static final String labelKey = "cloudlib.uitest.serverStatus";

    public void define(ScenarioBuilder build) {
        LabelWidget[] status = new LabelWidget[1];
        String[] serverPose = new String[1];
        build.guiScale(2).log("serverWorld: every ServerContext mutator, asserted from the client's own level")
                .openScreen(() -> new StatusScreen(status)).awaitScreen(StatusScreen.class)
                .checkExists(Selectors.byKey(labelKey))
                .checkEquals("the status label starts pending", pendingText, () -> status[0].text().getString())

                .serverTicks(5).awaitClientChunk(0, 0)

                .fill(padMin, padY, padMin, padMax, padY, padMax, Blocks.STONE.defaultBlockState())
                .setBlock(signPos.getX(), signPos.getY(), signPos.getZ(), Blocks.OAK_SIGN.defaultBlockState())
                .withBlockEntity(signPos.getX(), signPos.getY(), signPos.getZ(), blockEntity -> {
                    if (blockEntity instanceof SignBlockEntity sign) {
                        SignText front = sign.getFrontText().setMessage(0, Component.literal(signLine));
                        sign.setText(front, true);
                    }
                })

                .setBlock(
                    clearedPos.getX(),
                    clearedPos.getY(),
                    clearedPos.getZ(),
                    Blocks.GOLD_BLOCK.defaultBlockState()
                )
                .clearArea(
                    clearedPos.getX(),
                    clearedPos.getY(),
                    clearedPos.getZ(),
                    clearedPos.getX(),
                    clearedPos.getY(),
                    clearedPos.getZ()
                )

                .teleportPlayer(playerX, playerY, playerZ).yawPitch(playerYaw, playerPitch)
                .giveItem(ResourceLocation.withDefaultNamespace("diamond"), 3).runCommand("time set midnight")

                .waitUntil("the client sees the stone pad", () -> blockIs(padMin, padY, padMin, Blocks.STONE))
                .check("the client's level holds the filled pad", () -> blockIs(padMax, padY, padMax, Blocks.STONE))

                .waitUntil(
                    "the cleared block is air on the client",
                    () -> blockIs(clearedPos.getX(), clearedPos.getY(), clearedPos.getZ(), Blocks.AIR)
                )

                .awaitClientBlockEntity(signPos.getX(), signPos.getY(), signPos.getZ())
                .check(
                    "the client has the sign block entity",
                    () -> Minecraft.getInstance().level.getBlockEntity(signPos) instanceof SignBlockEntity
                ).waitUntil("the sign's line reached the client", ServerWorldScenario::clientSignLineMatches)
                .check("the sign's line survived the trip", ServerWorldScenario::clientSignLineMatches)

                .waitMs(500)
                .step(
                    StepKind.log,
                    "read the server player pose",
                    context -> context.serverOrThrow().run(context, "server player pose", () -> {
                        var player = context.serverOrThrow().localPlayer();
                        serverPose[0] = player == null
                                ? "null"
                                : player.getX() + "," + player.getY() + "," + player.getZ() + " rot " + player.getYRot()
                                        + "/" + player.getXRot();
                    })
                ).action("log the server player pose", context -> context.log("server player at " + serverPose[0]))
                .step(
                    StepKind.waitUntilServer,
                    "waitUntilServer the server's player is at the teleport target",
                    context -> context.serverOrThrow().poll(
                        context,
                        "the server's player is at the teleport target",
                        () -> serverPlayerAtTarget(context.serverOrThrow())
                    )
                ).action("log the client player pose", context -> {
                    var player = Minecraft.getInstance().player;
                    context.log(
                        player == null
                                ? "client player is null"
                                : "client player at " + player.getX() + "," + player.getY() + "," + player.getZ()
                                        + " rot " + player.getYRot() + "/" + player.getXRot()
                    );
                }).waitUntil("the client's player follows the teleport", ServerWorldScenario::clientPlayerNearTarget)
                .check("the client's player position", ServerWorldScenario::clientPlayerNearTarget)
                .waitUntil("the client's player is aimed", ServerWorldScenario::playerAimed)
                .check("the client's player rotation", ServerWorldScenario::playerAimed)

                .waitUntil("the diamonds reached the client", ServerWorldScenario::clientHasDiamonds)
                .check("the client's inventory holds the given item", ServerWorldScenario::clientHasDiamonds)

                .waitUntil("the client's clock is midnight", ServerWorldScenario::clientClockIsMidnight)
                .check("the client's day time follows the server command", ServerWorldScenario::clientClockIsMidnight)

                .action("flip the status label", context -> status[0].setText(readyText))
                .waitForText(Selectors.byKey(labelKey), readyText).screenshot("serverWorld")
                .checkCaptured("serverWorld").teardown(() -> Minecraft.getInstance().setScreen(null));
    }

    private static boolean blockIs(int x, int y, int z, Block block) {
        var level = Minecraft.getInstance().level;
        return level != null && level.getBlockState(new BlockPos(x, y, z)).is(block);
    }

    private static boolean clientSignLineMatches() {
        var level = Minecraft.getInstance().level;
        if (level == null || !(level.getBlockEntity(signPos) instanceof SignBlockEntity sign)) {
            return false;
        }
        return signLine.equals(sign.getFrontText().getMessage(0, false).getString());
    }

    /**
     * The server's own view of the teleport, read on the server thread.
     *
     * <p>The tolerance is half a block rather than a hair: the client settles the position it was
     * sent and reports that settled value back, and the server adopts it, so the agreed position
     * can differ from the requested one by a fraction of a block. What the assertion has to rule
     * out is the player still standing at the world spawn sixty blocks below.
     */
    private static boolean serverPlayerAtTarget(ServerContext server) {
        var player = server.localPlayer();
        if (player == null) return false;
        return near(player.getX(), player.getY(), player.getZ())
                && Math.abs(player.getYRot() - playerYaw) < 1f
                && Math.abs(player.getXRot() - playerPitch) < 1f;
    }

    /** Whether the client's player followed the teleport, to the same tolerance. */
    private static boolean clientPlayerNearTarget() {
        var player = Minecraft.getInstance().player;
        if (player == null) return false;
        return near(player.getX(), player.getY(), player.getZ());
    }

    private static boolean near(double x, double y, double z) {
        return Math.abs(x - playerX) < 0.5 && Math.abs(y - playerY) < 0.5 && Math.abs(z - playerZ) < 0.5;
    }

    private static boolean playerAimed() {
        var player = Minecraft.getInstance().player;
        if (player == null) return false;
        return Math.abs(player.getYRot() - playerYaw) < 1f && Math.abs(player.getXRot() - playerPitch) < 1f;
    }

    private static boolean clientHasDiamonds() {
        var player = Minecraft.getInstance().player;
        if (player == null) return false;
        return player.getInventory().contains(stack -> !stack.isEmpty() && stack.is(Items.DIAMOND));
    }

    private static boolean clientClockIsMidnight() {
        var level = Minecraft.getInstance().level;
        return level != null && level.getDayTime() % 24_000L == 18_000L;
    }

    /** One column holding the status label the scenario flips. */
    static final class StatusScreen extends BasicScreen {

        StatusScreen(LabelWidget[] status) {
            ColumnWidget column = ColumnWidget.create(8);
            column.useStyle(UIStyle.of(alignItemsFlexStart(), padding(8), sizeOf(TaffyDimension.percent(1f))));
            LabelWidget label = LabelWidget.of(pendingText).setShadow(false);
            label.setKey(labelKey);
            label.useStyle(UIStyle.of(sizeOf(200, 20), flexShrink(0)));
            status[0] = label;
            column.addWidget(label);
            mainGroup().addWidget(column);
        }

        /**
         * Keeps the integrated server ticking while this screen is up.
         *
         * <p>{@code Screen.isPauseScreen()} defaults to true, and vanilla pauses a single-player
         * server whenever the open screen says so. This scenario asserts on the server's own tick
         * count through {@code serverTicks}, so a pausing screen would freeze exactly the thing
         * under test.
         */
        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }
}
