package dev.vfyjxf.cloudlib.uitest.mp;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a class that defines one multi-process scenario: an ordered list of segments a dedicated
 * server and N clients run in lockstep.
 *
 * <p>Like {@link dev.vfyjxf.cloudlib.uitest.api.ClientScenario} it is found by an annotation scan
 * across every loaded mod, so a downstream mod ships MP scenarios without registering anything.
 *
 * <p>The annotated class must have a public no-argument constructor and two public methods:
 * {@code void configure(MpScenarioOptions)}, which declares the roles the scenario needs, and
 * {@code void define(MpScenarioBuilder)}, which declares its segments. Both run <b>in every
 * process</b> — the dedicated server included — and must therefore be deterministic: every process
 * has to build the same segments in the same order, because a barrier is identified by
 * {@code (scenario name, segment index, role)} alone.
 *
 * <p>That is also why a scenario class has to stay loadable and linkable on the dedicated dist; see
 * {@code MpScenarioBuilder} for the rule and {@code MpScenarioDistLoadingTest} for the gate that
 * enforces it.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface MpScenario {

    /** Unique name, used by the selection grammar and in the report. */
    String name();

    /** Free-form tags, matched by the {@code tag:} selection term. */
    String[] tags() default {};

    /** Optional grouping label, matched by the {@code group:} selection term. */
    String group() default "";
}
