package dev.vfyjxf.cloudlib.uitest.agent;

/**
 * A self-registering route namespace of the agent HTTP surface. Each namespace (net, expose,
 * snapshot, …) ships one implementation, lists it in
 * {@code META-INF/services/dev.vfyjxf.cloudlib.uitest.agent.AgentRoutesProvider}, and registers
 * its routes inside {@link #registerRoutes()} through the public {@code route}/{@code routeDirect}
 * of {@link AgentHttpServer} — so a namespace lands without editing the server's own file.
 *
 * <p>Providers are discovered after the built-in namespaces have registered, so a provider
 * route that collides with a built-in fails fast on the duplicate key instead of shadowing it.
 * A provider that throws is logged and skipped; the rest of the surface still comes up.
 */
@FunctionalInterface
public interface AgentRoutesProvider {

    /** Registers this namespace's routes; called once from {@link AgentHttpServer}'s static init. */
    void registerRoutes();
}
