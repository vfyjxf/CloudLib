package dev.vfyjxf.cloudlib.uitest.agent;

/**
 * The in-game element picker behind {@link AgentToolService#pickerStart()},
 * {@link AgentToolService#pickerCancel()} and {@link AgentToolService#pickerStatus()}. It arms the
 * DevTools inspect mode on the live scenes and turns the next selection into a pick artifact.
 * Implementations register through {@code META-INF/services} and are discovered by
 * {@link AgentServices#picker()}; they run on the Minecraft client thread only.
 */
public interface PickerService {

    /** Arms the picker on every live scene; scenes without a debug overlay are reported skipped. */
    AgentResult start();

    /** Disarms the picker everywhere, keeping the pick history. */
    AgentResult cancel();

    /**
     * Whether the picker is armed, the watched/skipped scenes, and the pick history. The
     * {@code stoppedReason} says why an inactive picker stopped — {@code "picked"},
     * {@code "cancelled"}, {@code "scenes-gone"}, {@code "arm-failed"} or {@code "disarmed"} — and
     * is {@code null} while armed.
     */
    AgentResult status();
}
