/**
 * The two-tier expression evaluator behind {@code /debug/eval}, conditional breakpoints and
 * logging breakpoints. Tier 1 interprets the parsed expression against JDI mirrors; tier 2
 * compiles it with the JDK's own compiler so lambdas and method references run as real bytecode.
 * Every class here references JDI types, so the package loads only where the {@code jdk.jdi}
 * module is present — on demand from the debug surface, never from a startup path.
 */
package dev.vfyjxf.cloudlib.uitest.agent.eval;
