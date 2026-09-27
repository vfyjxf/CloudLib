package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * The subject as one viewer sees it, which is what a gate and a delivery inspect: the viewer, the
 * level the subject lives in and the point a distance to it is measured from.
 * <p>
 * The subject's own vocabulary joins this view in the subscription slice; what a gate or a delivery
 * needs to decide with today is here.
 */
public interface ExposeView {

    /**
     * @return the player this view belongs to
     */
    ServerPlayer viewer();

    /**
     * @return the level the subject lives in
     */
    ServerLevel level();

    /**
     * @return the point of the subject a distance is measured from
     */
    Vec3 anchor();
}
