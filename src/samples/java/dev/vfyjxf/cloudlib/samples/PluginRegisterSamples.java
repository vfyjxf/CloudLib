package dev.vfyjxf.cloudlib.samples;

import dev.vfyjxf.cloudlib.api.lifecycle.LifecycleDriver;
import dev.vfyjxf.cloudlib.api.lifecycle.LifecycleState;
import dev.vfyjxf.cloudlib.api.lifecycle.LifecycleStates;
import dev.vfyjxf.cloudlib.api.plugin.AnnotationPluginLookup;
import dev.vfyjxf.cloudlib.api.plugin.CloudLibClientPlugin;
import dev.vfyjxf.cloudlib.api.plugin.CloudLibPlugin;
import dev.vfyjxf.cloudlib.api.plugin.PluginDependency;
import dev.vfyjxf.cloudlib.api.plugin.PluginDependency.Constraint;
import dev.vfyjxf.cloudlib.api.plugin.PluginDependency.Order;
import dev.vfyjxf.cloudlib.api.plugin.PluginDispatcher;
import dev.vfyjxf.cloudlib.api.plugin.PluginLoader;
import dev.vfyjxf.cloudlib.api.plugin.PluginMarker;
import dev.vfyjxf.cloudlib.api.plugin.ProgressTracker;
import dev.vfyjxf.cloudlib.api.register.ui.OverlayRegister;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.overlay.OverlayEntry;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import org.eclipse.collections.api.list.ImmutableList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;

/**
 * Samples for {@code docs/kb/09-plugins-registers.md}: the plugin declaration shape, the
 * scan/validate/dispatch pipeline, register windows and the lifecycle driver.
 */
public final class PluginRegisterSamples {

    private static final Logger logger = LoggerFactory.getLogger("CloudLib Samples");

    private PluginRegisterSamples() {}

    // region plugin declaration

    /**
     * 09-plugins-registers: a plugin needs @PluginMarker, a ModPlugin subinterface and a public
     * no-arg constructor; a nested one must additionally be static.
     */
    @PluginMarker
    public static final class ExampleClientPlugin implements CloudLibClientPlugin {

        @Override
        public Namespace pluginId() {
            return Namespace.of("example", "main");
        }

        @Override
        public Set<PluginDependency> dependencies() {
            // cloudlib:builtin is the one builtin id this library actually provides.
            return Set.of(new PluginDependency(CloudLibPlugin.builtin, Order.after, Constraint.required));
        }

        @Override
        public void registerOverlay(OverlayRegister register) {
            registerOverlayInWindow(register);
        }
    }

    /** 09-plugins-registers: returns the annotated class the annotation scan will instantiate. */
    public static CloudLibClientPlugin declareAnnotatedPlugin() {
        return new ExampleClientPlugin();
    }

    // endregion

    // region loading and dispatch

    /** 09-plugins-registers: annotation scan, duplicate/missing-dependency validation, topological sort. */
    public static ImmutableList<CloudLibClientPlugin> loadPluginsInDependencyOrder() {
        return PluginLoader.loadPlugin(logger, "Example Plugins", AnnotationPluginLookup.of(CloudLibClientPlugin.class))
                .toImmutable();
    }

    /** 09-plugins-registers: load and dispatch on a caller-owned executor; the queue batches independent events. */
    public static void dispatchPluginsInParallel() {
        PluginDispatcher<CloudLibClientPlugin> dispatcher = PluginLoader.loadAndDispatcher(
            logger,
            "Example Plugins",
            AnnotationPluginLookup.of(CloudLibClientPlugin.class),
            Runnable::run
        );
        ProgressTracker tracker = new ProgressTracker();
        dispatcher.dispatch(CloudLibClientPlugin::pluginId, tracker.phase("plugin-ids"));
        dispatcher.createQueue().enqueue("dependencies", plugin -> plugin.dependencies()).execute(tracker);
        tracker.logTimings(logger, "Example Plugins");
    }

    /** 09-plugins-registers: weighted phases feed an overall percentage the loading screen can poll. */
    public static float trackLoadProgress(PluginDispatcher<CloudLibClientPlugin> dispatcher) {
        ProgressTracker tracker = new ProgressTracker().withListener(t -> {});
        dispatcher.dispatch(CloudLibClientPlugin::pluginId, tracker.phase(1f));
        return tracker.percentage();
    }

    // endregion

    // region lifecycle

    /** 09-plugins-registers: the driver loads only after every required context and event is reported. */
    public static LifecycleDriver driveLifecycle(Runnable onLoad) {
        LifecycleStates states = LifecycleStates.create("example");
        LifecycleState<String> level = states.context("level", String.class);
        LifecycleState<Void> recipes = states.event("recipes");
        return LifecycleDriver.builder("example-data").require(level).require(recipes)
                .source(receiver -> receiver.context(level, "overworld", "levelChanged")).onLoad(onLoad).build();
    }

    // endregion

    // region register window

    /** 09-plugins-registers: register synchronously inside the window; never keep the handle past it. */
    public static void registerOverlayInWindow(OverlayRegister register) {
        register.register(OverlayEntry.<Widget>global(Namespace.of("example", "panel"), context -> null));
    }

    // endregion
}
