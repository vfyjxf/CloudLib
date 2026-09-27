package dev.vfyjxf.cloudlib.api.network.expose.subscription;

/**
 * A capability a block entity, an entity or a menu composes to hand its host over to the subscription
 * layer: the standard kinds resolve a locator by asking whatever stands at it for this host.
 * <p>
 * One method, so a class that cannot extend a base still composes the delegate it hands out — a
 * block entity keeps its sync, a menu keeps its management, and either exposes it here.
 */
@FunctionalInterface
public interface ExposeHostSupplier {

    /**
     * @return the host this subject serves through
     */
    ExposeHost host();
}
