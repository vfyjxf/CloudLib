package dev.vfyjxf.cloudlib.uitest.agent.eval;

import com.sun.jdi.AbsentInformationException;
import com.sun.jdi.ClassType;
import com.sun.jdi.Field;
import com.sun.jdi.LocalVariable;
import com.sun.jdi.Method;
import com.sun.jdi.ObjectCollectedException;
import com.sun.jdi.ObjectReference;
import com.sun.jdi.ReferenceType;
import com.sun.jdi.StackFrame;
import com.sun.jdi.Value;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;

/**
 * The production {@link EvalFrame}: a JDI stack frame. Every read is defensive — a frame compiled
 * without a local-variable table simply has no locals, and a value collected mid-read resolves as
 * absent — because a failed lookup degrades one expression, it never breaks the debug session.
 *
 * <p>Parameter type text prefers the generic signature ({@link TypeSignatures}) so javac can infer
 * lambda parameter types; the erased name is the fallback.
 */
final class JdiEvalFrame implements EvalFrame<Value> {

    private final StackFrame frame;
    private final ReferenceType declaringType;

    JdiEvalFrame(StackFrame frame) {
        this.frame = frame;
        this.declaringType = frame.location().declaringType();
    }

    @Override
    public Optional<Binding<Value>> local(String name) {
        try {
            for (LocalVariable variable : frame.visibleVariables()) {
                if (variable.name().equals(name)) {
                    return Optional.of(
                        new Binding<>(
                            typeText(variable.typeName(), variable.genericSignature()),
                            frame.getValue(variable)
                        )
                    );
                }
            }
        } catch (AbsentInformationException | ObjectCollectedException ignored) {
            // No variable table, or the value went away — the name simply does not resolve here.
        }
        return Optional.empty();
    }

    @Override
    public Optional<Binding<Value>> receiver() {
        try {
            ObjectReference receiver = frame.thisObject();
            if (receiver == null) {
                return Optional.empty();
            }
            return Optional.of(new Binding<>(declaringType.name().replace('$', '.'), receiver));
        } catch (ObjectCollectedException e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<FieldInfo<Value>> field(String name) {
        Field direct = declaringType.fieldByName(name);
        if (direct != null) {
            return Optional.of(fieldInfo(direct));
        }
        ReferenceType type = declaringType;
        while (type instanceof ClassType classType) {
            type = classType.superclass();
            if (type == null) {
                return Optional.empty();
            }
            Field field = type.fieldByName(name);
            if (field != null) {
                return Optional.of(fieldInfo(field));
            }
        }
        return Optional.empty();
    }

    private FieldInfo<Value> fieldInfo(Field field) {
        @Nullable
        Value snapshot = null;
        try {
            snapshot = field.isStatic()
                    ? field.declaringType().getValue(field)
                    : frame.thisObject() == null ? null : frame.thisObject().getValue(field);
        } catch (ObjectCollectedException ignored) {
            // A collected receiver yields a null snapshot; the caller only reads it for private fields.
        }
        return new FieldInfo<>(
            typeText(field.typeName(), field.genericSignature()),
            field.isStatic(),
            field.isPrivate(),
            snapshot
        );
    }

    @Override
    public Optional<MethodInfo> method(String name) {
        List<Method> overloads = declaringType.methodsByName(name);
        if (overloads.isEmpty()) {
            return Optional.empty();
        }
        boolean anyStatic = overloads.stream().anyMatch(Method::isStatic);
        boolean anyAccessible = overloads.stream().anyMatch(Method::isPublic);
        return Optional.of(new MethodInfo(anyStatic, anyAccessible));
    }

    @Override
    public String thisTypeName() {
        return declaringType.name();
    }

    @Override
    public String packageName() {
        // Derived from the runtime Class object rather than the binary name, because a nested
        // class's '$' makes the package boundary unrecoverable from the name alone.
        try {
            return Class.forName(declaringType.name(), false, classLoader()).getPackageName();
        } catch (ClassNotFoundException | RuntimeException e) {
            String name = declaringType.name();
            return name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : "";
        }
    }

    @Override
    public ClassLoader classLoader() {
        // JDI mirrors the loader as a ClassLoaderReference — the actual object is unreachable
        // through the API. In a dev runtime the transforming class loader sees every game and mod
        // class (and delegates JDK types upward), and it is the loader this package itself lives
        // in, so snippets defined under it resolve whatever the frame's class resolves.
        return JdiEvalFrame.class.getClassLoader();
    }

    private static String typeText(String erasedName, @Nullable String genericSignature) {
        if (genericSignature != null) {
            Optional<String> generic = TypeSignatures.toSource(genericSignature);
            if (generic.isPresent()) {
                return generic.get();
            }
        }
        return erasedName.replace('$', '.');
    }
}
