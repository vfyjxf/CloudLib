package dev.vfyjxf.cloudlib.uitest.scenarios;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.jspecify.annotations.Nullable;

/**
 * The fixture the three session proofs share: two marker blocks and the client level one run saw.
 *
 * <p>The proofs are separate scenarios in separate runs of the same process, so what they hand each
 * other has to outlive a scenario — and a scenario instance does not, since the registry builds one
 * per definition. Static fields do, which is exactly the property a session proof is about: the block
 * is in the save, the level reference is in the process, and each proof says which of the two
 * survives the boundary it crosses.
 */
final class SessionFixtures {

    /** Placed by the shared proof, and expected to outlive every session boundary. */
    static final BlockPos sharedMarker = new BlockPos(6, 5, 6);

    /** Placed by the reenter proof, so the fresh proof has a block from the previous world to miss. */
    static final BlockPos reenterMarker = new BlockPos(7, 5, 6);

    /** The block the markers are made of. */
    static final Block markerBlock = Blocks.GOLD_BLOCK;

    /** The client level the shared proof ran in; null until that proof has run. */
    static @Nullable ClientLevel levelSeenByShared;

    private SessionFixtures() {}
}
