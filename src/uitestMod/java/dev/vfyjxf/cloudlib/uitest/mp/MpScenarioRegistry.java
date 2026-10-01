package dev.vfyjxf.cloudlib.uitest.mp;

import dev.vfyjxf.cloudlib.uitest.api.ScenarioSelection;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.ModFileScanData;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.Type;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every {@link MpScenario} the loaded mods declare, found the same way
 * {@link dev.vfyjxf.cloudlib.uitest.ScenarioRegistry} finds the solo ones: by scanning the class
 * files and reading the annotation back from the loaded class.
 *
 * <p>The two registries are separate because the two kinds of scenario are not interchangeable. A
 * solo scenario is a client-side script with an integrated server; an MP scenario is a segment list
 * every process in the run has to build identically. Mixing them would mean a multi-process client
 * quietly trying to create a world of its own.
 *
 * <p>The scenario list is sorted by name, which is what lets two processes that never talk about
 * ordering — the dedicated server and each client — agree on the order they walk it in.
 */
public final class MpScenarioRegistry {

    private static final Logger log = LoggerFactory.getLogger("cloudlib-uitest");

    private MpScenarioRegistry() {}

    /**
     * One registered scenario.
     *
     * @param name  the unique name the selection grammar matches
     * @param group the annotation's group label, empty when unset
     * @param tags  the annotation's tags
     * @param type  the annotated class
     */
    public record Entry(String name, String group, List<String> tags, Class<?> type) {

        /**
         * Runs the scenario's own {@code configure} and {@code define}.
         *
         * <p>This is the moment the class links — which on the dedicated server is where a
         * client-only type in a lambda signature explodes, before a single segment runs.
         */
        public MpScenarioPlan plan() {
            Object instance;
            try {
                instance = type.getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("MP scenario " + name + " needs a public no-argument constructor", e);
            }
            MpScenarioOptions options = new MpScenarioOptions();
            MpScenarioBuilder builder = new MpScenarioBuilder(options);
            try {
                type.getMethod("configure", MpScenarioOptions.class).invoke(instance, options);
                type.getMethod("define", MpScenarioBuilder.class).invoke(instance, builder);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                throw new IllegalStateException(
                    "MP scenario " + name + " threw while declaring its segments",
                    cause == null ? e : cause
                );
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(
                    "MP scenario " + name + " needs public void configure(MpScenarioOptions) and "
                            + "public void define(MpScenarioBuilder)",
                    e
                );
            }
            return new MpScenarioPlan(name, group, tags, options, builder.segments(), builder.teardownSegments());
        }
    }

    /** Scans every loaded mod for {@link MpScenario}-annotated classes, sorted and deduplicated. */
    public static List<Entry> scan() {
        Type annotationType = Type.getType(MpScenario.class);
        Map<String, Entry> byName = new LinkedHashMap<>();
        for (ModFileScanData scanData : ModList.get().getAllScanData()) {
            for (ModFileScanData.AnnotationData annotation : scanData.getAnnotations()) {
                if (!annotation.annotationType().equals(annotationType)) continue;
                Entry entry = read(annotation.memberName());
                if (entry == null) continue;
                Entry previous = byName.putIfAbsent(entry.name(), entry);
                if (previous != null) {
                    log.warn(
                        "MP scenario name '{}' is declared by both {} and {}; keeping the first",
                        entry.name(),
                        previous.type().getName(),
                        entry.type().getName()
                    );
                }
            }
        }
        List<Entry> entries = new ArrayList<>(byName.values());
        entries.sort(Comparator.comparing(Entry::name));
        return entries;
    }

    /** The registered MP scenario names, sorted. */
    public static List<String> names() {
        return scan().stream().map(Entry::name).toList();
    }

    /** The registered scenarios the selection matches, in the order every process walks them. */
    public static List<Entry> select(String selection) {
        ScenarioSelection matcher = ScenarioSelection.parse(selection, "");
        return scan().stream().filter(entry -> matcher.matches(entry.name(), entry.tags(), entry.group(), entry.type()))
                .toList();
    }

    /** The selected scenarios, compiled. A scenario that cannot compile fails the whole run. */
    public static List<MpScenarioPlan> plans(String selection) {
        List<MpScenarioPlan> plans = new ArrayList<>();
        for (Entry entry : select(selection)) {
            plans.add(entry.plan());
        }
        return plans;
    }

    private static @Nullable Entry read(String className) {
        Class<?> type;
        try {
            type = load(className);
        } catch (ClassNotFoundException e) {
            log.warn("annotated MP scenario class {} is not on the classpath any more", className, e);
            return null;
        }
        MpScenario annotation = type.getAnnotation(MpScenario.class);
        if (annotation == null) return null;
        return new Entry(annotation.name(), annotation.group(), List.of(annotation.tags()), type);
    }

    private static Class<?> load(String className) throws ClassNotFoundException {
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        if (context != null) {
            try {
                return Class.forName(className, false, context);
            } catch (ClassNotFoundException ignored) {
                // fall through to the harness's own loader, which is the mod's loader in dev runs
            }
        }
        return Class.forName(className, false, MpScenarioRegistry.class.getClassLoader());
    }
}
