package dev.vfyjxf.cloudlib.uitest.agent;

import org.jspecify.annotations.Nullable;

import java.util.ServiceLoader;

/**
 * Lookup of the agent tooling's pluggable implementations. Every seam is discovered through
 * {@link ServiceLoader} from {@code META-INF/services} entries contributed under
 * {@code src/uitestMod/resources} — present in the cloudlibuitest dev mod, invisible to unit
 * tests, which construct implementations directly. A seam with no registered implementation
 * answers every call with {@link AgentErrors#internal}, so the HTTP surface stays complete while
 * pieces are still landing.
 *
 * <p><b>The scope registry is not a seam.</b> {@link #scopes()} is one concrete {@link AgentScopes}
 * built here rather than loaded, because scopes are shared infrastructure every namespace needs
 * whether or not its own implementation is registered. It is declared before the seams on purpose:
 * a seam's constructor may register a reap listener on it (the debug service does), and that
 * constructor can run inside this class's own static initialisation, so the registry has to exist
 * first.
 */
public final class AgentServices {

    private static final String notRegistered = "no implementation registered — the cloudlibuitest dev mod is not loaded";

    private static final AgentScopes scopes = new AgentScopes();

    private static final AgentToolService tools = loadFirst(AgentToolService.class, new UnavailableTools());
    private static final ScreenshotService screenshots = loadFirst(
        ScreenshotService.class,
        new UnavailableScreenshots()
    );
    private static final PickerService picker = loadFirst(PickerService.class, new UnavailablePicker());
    private static final UitestService uitest = loadFirst(UitestService.class, new UnavailableUitest());
    private static final DebugService debug = loadFirst(DebugService.class, new UnavailableDebug());

    private AgentServices() {}

    /** The agent tool service serving the HTTP surface. */
    public static AgentToolService tools() {
        return tools;
    }

    /** The screenshot seam. */
    public static ScreenshotService screenshots() {
        return screenshots;
    }

    /** The picker seam. */
    public static PickerService picker() {
        return picker;
    }

    /** The uitest bridge seam. */
    public static UitestService uitest() {
        return uitest;
    }

    /** The in-process JVM debugger seam. */
    public static DebugService debug() {
        return debug;
    }

    /**
     * The scope registry every agent namespace isolates its resources with. One instance per
     * process; a namespace subscribes its cleanup through {@link AgentScopes#addReapListener}.
     */
    public static AgentScopes scopes() {
        return scopes;
    }

    private static <T> T loadFirst(Class<T> type, T fallback) {
        return ServiceLoader.load(type, AgentServices.class.getClassLoader()).findFirst().orElse(fallback);
    }

    private static final class UnavailableTools implements AgentToolService {
        @Override
        public AgentResult health() {
            return unavailable();
        }

        @Override
        public AgentResult scenes() {
            return unavailable();
        }

        @Override
        public AgentResult jvmThreads(boolean includeStacks) {
            return unavailable();
        }

        @Override
        public AgentResult jvmMemory() {
            return unavailable();
        }

        @Override
        public AgentResult jvmPerf() {
            return unavailable();
        }

        @Override
        public AgentResult worldBlock(int x, int y, int z) {
            return unavailable();
        }

        @Override
        public AgentResult worldEntities(@Nullable Double radius) {
            return unavailable();
        }

        @Override
        public AgentResult worldEntity(int networkId) {
            return unavailable();
        }

        @Override
        public AgentResult worldPlayer() {
            return unavailable();
        }

        @Override
        public AgentResult uiTree(
            int sceneIndex,
            @Nullable Integer maxDepth,
            @Nullable String routePrefix,
            boolean slim
        ) {
            return unavailable();
        }

        @Override
        public AgentResult uiInspect(int sceneIndex, String route) {
            return unavailable();
        }

        @Override
        public AgentResult uiScreenshot(
            @Nullable Integer sceneIndex,
            @Nullable String route,
            int pad,
            @Nullable String format
        ) {
            return unavailable();
        }

        @Override
        public AgentResult pickerStart() {
            return unavailable();
        }

        @Override
        public AgentResult uiExport(int sceneIndex, boolean all, @Nullable Integer maxMarks, @Nullable String format) {
            return unavailable();
        }

        @Override
        public AgentResult pickerCancel() {
            return unavailable();
        }

        @Override
        public AgentResult pickerStatus() {
            return unavailable();
        }

        @Override
        public AgentResult uitestRun(String selection) {
            return unavailable();
        }

        @Override
        public AgentResult uitestReport() {
            return unavailable();
        }
    }

    private static final class UnavailableScreenshots implements ScreenshotService {
        @Override
        public AgentResult screenshot(
            @Nullable Integer sceneIndex,
            @Nullable String route,
            int pad,
            @Nullable String format
        ) {
            return unavailable();
        }
    }

    private static final class UnavailablePicker implements PickerService {
        @Override
        public AgentResult start() {
            return unavailable();
        }

        @Override
        public AgentResult cancel() {
            return unavailable();
        }

        @Override
        public AgentResult status() {
            return unavailable();
        }
    }

    private static final class UnavailableUitest implements UitestService {
        @Override
        public AgentResult run(String selection) {
            return unavailable();
        }

        @Override
        public AgentResult report() {
            return unavailable();
        }
    }

    private static final class UnavailableDebug implements DebugService {
        @Override
        public AgentResult openScope(@Nullable String name, @Nullable Integer ttlSeconds) {
            return unavailable();
        }

        @Override
        public AgentResult closeScope(int scope, @Nullable String token) {
            return unavailable();
        }

        @Override
        public AgentResult scopes() {
            return unavailable();
        }

        @Override
        public AgentResult attach(@Nullable Integer scope, @Nullable String token) {
            return unavailable();
        }

        @Override
        public AgentResult detach(@Nullable Integer scope, @Nullable String token) {
            return unavailable();
        }

        @Override
        public AgentResult status(@Nullable Integer scope, @Nullable String token) {
            return unavailable();
        }

        @Override
        public AgentResult addBreakpoint(
            @Nullable Integer scope,
            @Nullable String token,
            String className,
            @Nullable Integer line,
            @Nullable String method,
            boolean hold,
            @Nullable String condition,
            @Nullable String log,
            boolean logHit
        ) {
            return unavailable();
        }

        @Override
        public AgentResult removeBreakpoint(@Nullable Integer scope, @Nullable String token, int id) {
            return unavailable();
        }

        @Override
        public AgentResult breakpoints(@Nullable Integer scope, @Nullable String token) {
            return unavailable();
        }

        @Override
        public AgentResult addException(
            @Nullable Integer scope,
            @Nullable String token,
            String className,
            boolean caught,
            boolean uncaught,
            boolean hold
        ) {
            return unavailable();
        }

        @Override
        public AgentResult removeException(@Nullable Integer scope, @Nullable String token, int id) {
            return unavailable();
        }

        @Override
        public AgentResult exceptions(@Nullable Integer scope, @Nullable String token) {
            return unavailable();
        }

        @Override
        public AgentResult addWatchpoint(
            @Nullable Integer scope,
            @Nullable String token,
            String className,
            String field,
            boolean access,
            boolean modify
        ) {
            return unavailable();
        }

        @Override
        public AgentResult removeWatchpoint(@Nullable Integer scope, @Nullable String token, int id) {
            return unavailable();
        }

        @Override
        public AgentResult watchpoints(@Nullable Integer scope, @Nullable String token) {
            return unavailable();
        }

        @Override
        public AgentResult events(long after, int limit, @Nullable Integer scope, @Nullable String token) {
            return unavailable();
        }

        @Override
        public AgentResult frames(long eventSeq, @Nullable Integer scope, @Nullable String token) {
            return unavailable();
        }

        @Override
        public AgentResult resume(@Nullable Integer scope, @Nullable String token) {
            return unavailable();
        }

        @Override
        public AgentResult evaluate(
            @Nullable Integer scope,
            @Nullable String token,
            String expression,
            @Nullable Long threadId,
            int frame,
            boolean allowInvoke,
            boolean compile
        ) {
            return unavailable();
        }

        @Override
        public AgentResult addTrack(
            @Nullable Integer scope,
            @Nullable String token,
            String name,
            String root,
            String path,
            boolean fieldOnly
        ) {
            return unavailable();
        }

        @Override
        public AgentResult removeTrack(@Nullable Integer scope, @Nullable String token, String name) {
            return unavailable();
        }

        @Override
        public AgentResult tracks(@Nullable Integer scope, @Nullable String token) {
            return unavailable();
        }
    }

    private static AgentResult unavailable() {
        return AgentResult.error(AgentErrors.internal, notRegistered);
    }
}
