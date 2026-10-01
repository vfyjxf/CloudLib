package dev.vfyjxf.cloudlib.uitest.api;

import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.Collection;

/**
 * Everything a run needs that is not a scenario: what to select, where to write, and the budgets the
 * scenarios inherit.
 *
 * <p>Read from system properties rather than program arguments, because Minecraft's own argument
 * parser rejects arguments it does not know. {@link #requested()} is the single switch that decides
 * whether the harness does anything at all: without {@code -Dcloudlib.uitest.run} the frame pump
 * returns immediately and an ordinary client run is untouched.
 */
public record RunConfig(
    String selection,
    String exclude,
    Path outDir,
    int guiScale,
    int windowWidth,
    int windowHeight,
    InputMode inputMode,
    int watchdogSeconds,
    boolean keepOpen,
    boolean headless,
    int scenarioTimeoutMs,
    int defaultSettleMs,
    int defaultTimeoutMs,
    boolean captureOnFailure,
    boolean updateGolden,
    ErrorPolicy errorPolicy
) {

    /** The prefix every harness system property carries. */
    public static final String prefix = "cloudlib.uitest.";

    /** The prefix the multi-process harness's own properties carry. */
    public static final String mpPrefix = "cloudlib.mptest.";

    /**
     * One client or the dedicated server of a multi-process run.
     *
     * <p>These arrive as system properties rather than through the hub, because they are what the
     * process needs in order to reach the hub at all. The run's <em>content</em> — the selection and
     * the game port — arrives later, over the control channel, so there is exactly one source of
     * truth for it.
     *
     * @param role    {@code server}, or the client's role label ({@code A}, {@code B}, …)
     * @param outDir  where this process writes its own {@code report.json}; the merge reads it
     * @param hubHost the control hub's host, always localhost in practice
     * @param hubPort the control hub's port
     * @param headless whether a client should hide its window
     */
    public record MultiProcess(String role, Path outDir, String hubHost, int hubPort, boolean headless) {}

    /** Whether a multi-process run was requested. */
    public static boolean multiProcessRequested() {
        return System.getProperty(mpPrefix + "role") != null;
    }

    /**
     * The multi-process configuration, or {@code null} when this is not one of its processes.
     *
     * @throws IllegalArgumentException when a role was given without a usable hub address
     */
    public static @Nullable MultiProcess multiProcess() {
        String role = System.getProperty(mpPrefix + "role");
        if (role == null) {
            return null;
        }
        String out = System.getProperty(mpPrefix + "out");
        if (out == null || out.isBlank()) {
            throw new IllegalArgumentException("a multi-process run needs -D" + mpPrefix + "out");
        }
        String hub = System.getProperty(mpPrefix + "hub");
        if (hub == null) {
            throw new IllegalArgumentException("a multi-process run needs -D" + mpPrefix + "hub=host:port");
        }
        int separator = hub.lastIndexOf(':');
        if (separator <= 0) {
            throw new IllegalArgumentException("bad hub address '" + hub + "': it must be host:port");
        }
        return new MultiProcess(
            role.trim(),
            Path.of(out.trim()),
            hub.substring(0, separator),
            Integer.parseInt(hub.substring(separator + 1).trim()),
            Boolean.parseBoolean(System.getProperty(prefix + "headless", "false"))
        );
    }

    /** The configuration a multi-process process runs with. */
    public static RunConfig forMultiProcess(MultiProcess multiProcess) {
        return new RunConfig(
            "all",
            "",
            multiProcess.outDir(),
            2,
            0,
            0,
            InputMode.synthetic,
            90,
            false,
            multiProcess.headless(),
            300_000,
            60,
            5_000,
            true,
            false,
            ErrorPolicy.abortScenario
        );
    }

    /** Whether a harness run was requested, in either of its two shapes. */
    public static boolean requested() {
        return System.getProperty(prefix + "run") != null || multiProcessRequested();
    }

    /** Reads the whole configuration from system properties. */
    public static RunConfig fromSystemProperties() {
        Path outDir = Path.of(stringProperty("out", "cloudlib-uitest"));
        return new RunConfig(
            stringProperty("run", "all"),
            stringProperty("exclude", ""),
            outDir,
            intProperty("guiScale", 2),
            intProperty("windowWidth", 0),
            intProperty("windowHeight", 0),
            InputMode.fromString(stringProperty("inputMode", "SYNTHETIC")),
            intProperty("watchdogSec", 90),
            Boolean.parseBoolean(stringProperty("keepOpen", "false")),
            Boolean.parseBoolean(stringProperty("headless", "false")),
            intProperty("scenarioTimeoutMs", 120_000),
            intProperty("settleMs", 60),
            intProperty("timeoutMs", 5_000),
            !"false".equalsIgnoreCase(stringProperty("captureOnFailure", "true")),
            Boolean.parseBoolean(stringProperty("updateGolden", "false")),
            ErrorPolicy.fromString(stringProperty("errorPolicy", "ABORT_SCENARIO"))
        );
    }

    /**
     * The configuration the in-game {@code /cloudlib uitest run} entry point uses.
     *
     * <p>Keep-open is the point of an interactive run: it runs against the world the player already
     * has loaded, never creates one, leaves the window and the HUD alone, and hands the client back
     * to the player when the queue is done instead of stopping it.
     */
    public static RunConfig interactive(String selection) {
        return new RunConfig(
            selection,
            "",
            Path.of("build", "cloudlib-uitest"),
            2,
            0,
            0,
            InputMode.synthetic,
            90,
            true,
            false,
            120_000,
            60,
            5_000,
            true,
            false,
            ErrorPolicy.abortScenario
        );
    }

    /** The golden-image and tree-baseline directory, next to the report. */
    public Path goldenDir() {
        return outDir.resolve("golden");
    }

    /** The selection, parsed. */
    public ScenarioSelection selectionMatcher() {
        return ScenarioSelection.parse(selection, exclude);
    }

    /** The window size, or {@code 0,0} when the runner should size the window itself. */
    public int windowWidthOrDefault() {
        return windowWidth > 0 ? windowWidth : 1280;
    }

    /** The window height, or the default when none was given. */
    public int windowHeightOrDefault() {
        return windowHeight > 0 ? windowHeight : 720;
    }

    /** Whether a scenario would be selected. */
    public boolean selects(String name, Collection<String> tags, String group, Class<?> type) {
        return selectionMatcher().matches(name, tags, group, type);
    }

    private static String stringProperty(String name, String fallback) {
        String value = System.getProperty(prefix + name);
        return value == null ? fallback : value;
    }

    private static int intProperty(String name, int fallback) {
        String value = System.getProperty(prefix + name);
        if (value == null || value.isBlank()) return fallback;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("bad harness property " + prefix + name + "='" + value + "'", e);
        }
    }
}
