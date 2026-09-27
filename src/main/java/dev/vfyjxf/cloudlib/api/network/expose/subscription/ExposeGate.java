package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import net.minecraft.server.level.ServerPlayer;

/**
 * Decides whether a value may be sent to a given viewer at all.
 * <p>
 * A gate is the server's per-channel answer to "may this player know this". It is consulted on every
 * send rather than only at request time, so a gate that stops holding takes the channel away from
 * that viewer instead of letting the stream continue.
 */
@FunctionalInterface
public interface ExposeGate {

    /**
     * @param view   the subject as the viewer sees it
     * @param viewer the player a value would be sent to
     * @return whether that value may be sent
     */
    boolean allows(ExposeView view, ServerPlayer viewer);
}
