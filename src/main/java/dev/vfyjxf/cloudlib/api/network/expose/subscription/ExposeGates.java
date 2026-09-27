package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import net.minecraft.core.BlockPos;

/**
 * The gates a binding is normally held to, and the combinators that compose them.
 * <p>
 * A gate answers whether a value may be sent to a viewer at all; it is consulted on every send, so a
 * gate that stops holding takes the channel away. Each standard gate reads only what it needs from
 * {@link ExposeView}: {@link #always()} and {@link #never()} read nothing, {@link #permission}
 * reads the viewer alone, {@link #within} reads the viewer and the subject's anchor, and
 * {@link #sameDimension} and {@link #loaded} read the subject's level.
 */
public final class ExposeGates {

    /**
     * @return a gate that lets a declared channel through to any viewer
     */
    public static ExposeGate always() {
        return (view, viewer) -> true;
    }

    /**
     * @return a gate that refuses every viewer
     */
    public static ExposeGate never() {
        return (view, viewer) -> false;
    }

    /**
     * @param blocks the reach in blocks
     * @return a gate that holds while the viewer's eye is at most {@code blocks} from the anchor
     */
    public static ExposeGate within(double blocks) {
        return (view, viewer) -> view.anchor().distanceToSqr(viewer.getEyePosition()) < blocks * blocks;
    }

    /**
     * @return a gate that holds while the viewer stands in the level the subject lives in
     */
    public static ExposeGate sameDimension() {
        return (view, viewer) -> view.level().dimension().equals(viewer.serverLevel().dimension());
    }

    /**
     * @return a gate that holds while the subject's level has the chunk its anchor falls in
     */
    public static ExposeGate loaded() {
        return (view, viewer) -> view.level().isLoaded(BlockPos.containing(view.anchor()));
    }

    /**
     * @param level the permission level a viewer must reach
     * @return a gate that holds while the viewer holds at least that permission level
     */
    public static ExposeGate permission(int level) {
        return (view, viewer) -> viewer.hasPermissions(level);
    }

    /**
     * @param first  a gate
     * @param second another gate
     * @return a gate that holds only while both hold
     */
    public static ExposeGate and(ExposeGate first, ExposeGate second) {
        return (view, viewer) -> first.allows(view, viewer) && second.allows(view, viewer);
    }

    /**
     * @param first  a gate
     * @param second another gate
     * @return a gate that holds while either holds
     */
    public static ExposeGate or(ExposeGate first, ExposeGate second) {
        return (view, viewer) -> first.allows(view, viewer) || second.allows(view, viewer);
    }

    /**
     * @param gate a gate
     * @return a gate that holds exactly while {@code gate} does not
     */
    public static ExposeGate negate(ExposeGate gate) {
        return (view, viewer) -> !gate.allows(view, viewer);
    }

    private ExposeGates() {}
}
