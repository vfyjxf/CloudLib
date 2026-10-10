package dev.vfyjxf.cloudlib.uitest.agent.eval;

import org.jspecify.annotations.Nullable;

import java.util.Optional;

/**
 * What the snippet compiler needs to know about the frame an expression runs against, abstracted
 * so the binding logic is testable without a live VM. The production implementation is
 * {@link JdiEvalFrame} over a JDI {@code StackFrame}; tests substitute a fake.
 *
 * <p>Values are opaque to the compiler core ({@code V}): production passes JDI {@code Value}s
 * straight through to {@code invokeMethod}; tests pass plain objects and invoke by reflection.
 */
interface EvalFrame<V> {

    /** A nameable value the snippet captures as a parameter: a local, an argument, or this. */
    record Binding<V>(String typeText, @Nullable V value) {}

    /**
     * A field of the receiver's class. {@code isInaccessible} means unreachable from snippet
     * bytecode — anything not {@code public}, since a snippet lives in another package and does
     * not extend the class. Inaccessible fields are pre-captured by value through the frame.
     */
    record FieldInfo<V>(String typeText, boolean isStatic, boolean isInaccessible, @Nullable V snapshot) {}

    /**
     * A method of the receiver's class; only its accessibility matters to the rewriter.
     * {@code hasAccessibleOverload} means at least one overload is {@code public}.
     */
    record MethodInfo(boolean isStatic, boolean hasAccessibleOverload) {}

    /** The visible local or argument named {@code name}, with its declared type text. */
    Optional<Binding<V>> local(String name);

    /** The receiver, when the frame has one (an instance method). */
    Optional<Binding<V>> receiver();

    /** The field of the receiver's class named {@code name}, whatever its access flags. */
    Optional<FieldInfo<V>> field(String name);

    /** The method of the receiver's class named {@code name}. */
    Optional<MethodInfo> method(String name);

    /** The fully-qualified binary name of the class declaring the frame's method. */
    String thisTypeName();

    /** The package the frame's class lives in; empty for the unnamed package. */
    String packageName();

    /** The class loader snippets must be defined into — the one that sees the frame's class. */
    ClassLoader classLoader();
}
