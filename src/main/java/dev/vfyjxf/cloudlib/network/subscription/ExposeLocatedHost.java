package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeHost;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.ApiStatus;

/**
 * A host that can say where it is, which the runtime needs to build the {@code ExposeView} a gate and
 * a delivery inspect, and to find the players a host may be pushed to. A host that does not answer
 * this is served only to the viewers that ask for it, and is seen from where they stand.
 */
@ApiStatus.Internal
public interface ExposeLocatedHost extends ExposeHost {

    /**
     * @return the level the subject lives in
     */
    ServerLevel level();

    /**
     * @return the point of the subject a distance is measured from
     */
    Vec3 anchor();
}
