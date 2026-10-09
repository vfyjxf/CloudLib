package dev.vfyjxf.cloudlib.uitest.agent.debug;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.sun.jdi.ArrayReference;
import com.sun.jdi.BooleanValue;
import com.sun.jdi.ByteValue;
import com.sun.jdi.CharValue;
import com.sun.jdi.DoubleValue;
import com.sun.jdi.Field;
import com.sun.jdi.FloatValue;
import com.sun.jdi.IntegerValue;
import com.sun.jdi.LongValue;
import com.sun.jdi.ObjectReference;
import com.sun.jdi.PrimitiveValue;
import com.sun.jdi.ShortValue;
import com.sun.jdi.StringReference;
import com.sun.jdi.Value;
import com.sun.jdi.VoidValue;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Modifier;
import java.util.List;

/**
 * The JSON projection of a debuggee value: primitives as themselves, a {@code String} as its text,
 * an object as {@code {class, id}} with an optional level of fields, an array as
 * {@code {class, length, elements}}.
 *
 * <p><b>Why nothing is ever invoked on the debuggee.</b> The obvious way to render a
 * {@code toString} is {@code ObjectReference.invokeMethod}, which suspends the target thread
 * further, can execute arbitrary user code, and can block the event reader for as long as that code
 * wants — on a thread that is already holding a lock the invoke needs, it never returns. The
 * reader has to stay responsive so it can keep storing hits and so {@link DebugSession#resume()}
 * stays reachable from another thread, so rendering reads fields only, and any value whose meaning
 * lives in a method (a {@code List}'s contents, an {@code Optional}'s payload) is reported by its
 * identity instead. The same caps apply at every level: a wide object graph is summarized rather
 * than walked.
 *
 * <p>The caps are static because this runs on the debugger's own deadline: a field holding a
 * 10-million-entry array must not turn one hit into a megabyte of JSON.
 */
public final class ValueRenderer {

    /** Elements kept from an array. */
    static final int maxArrayElements = 16;

    /** Fields read from one object. */
    static final int maxFields = 16;

    /** Characters kept from a string value. */
    static final int maxStringLength = 4096;

    private ValueRenderer() {}

    /**
     * Renders one debuggee value.
     *
     * @param includeFields whether an object reference is expanded to its own fields, one level
     *     deep; {@code false} reports the reference alone
     */
    public static JsonElement render(@Nullable Value value, boolean includeFields) {
        if (value == null) {
            return JsonNull.INSTANCE;
        }
        if (value instanceof VoidValue) {
            return JsonNull.INSTANCE;
        }
        if (value instanceof PrimitiveValue primitive) {
            return renderPrimitive(primitive);
        }
        if (value instanceof StringReference string) {
            return new JsonPrimitive(truncate(string.value()));
        }
        if (value instanceof ArrayReference array) {
            return renderArray(array);
        }
        if (value instanceof ObjectReference object) {
            return renderReference(object, includeFields);
        }
        return new JsonPrimitive(value.type().name());
    }

    /**
     * Renders a plain Java object the same way, for the values the tick tracker reads by
     * reflection. No JDI is involved, so a tracker never needs a debug session. A structured value
     * — a position vector, say — is expanded to the simple fields it actually holds, one level
     * deep, because a tracker's whole point is that the caller can see what changed.
     */
    public static JsonElement renderObject(@Nullable Object value) {
        return renderPlain(value, true);
    }

    private static JsonElement renderPlain(@Nullable Object value, boolean expand) {
        if (value == null) {
            return JsonNull.INSTANCE;
        }
        if (value instanceof Boolean bool) {
            return new JsonPrimitive(bool);
        }
        if (value instanceof Byte || value instanceof Short || value instanceof Integer) {
            return new JsonPrimitive(((Number) value).intValue());
        }
        if (value instanceof Long longValue) {
            return new JsonPrimitive(longValue);
        }
        if (value instanceof Float || value instanceof Double) {
            return new JsonPrimitive(((Number) value).doubleValue());
        }
        if (value instanceof Character character) {
            return new JsonPrimitive(String.valueOf(character));
        }
        if (value instanceof String string) {
            return new JsonPrimitive(truncate(string));
        }
        if (value instanceof Enum<?> constant) {
            return new JsonPrimitive(constant.name());
        }
        JsonObject json = new JsonObject();
        json.addProperty("class", value.getClass().getName());
        json.addProperty("id", System.identityHashCode(value));
        if (expand) {
            json.add("fields", plainFields(value));
        }
        return json;
    }

    /**
     * The simple fields one plain object holds, capped. A field that cannot be read — a module that
     * denies access, a value that changed type under us — is skipped rather than failing the whole
     * sample.
     */
    private static JsonObject plainFields(Object value) {
        JsonObject fields = new JsonObject();
        int taken = 0;
        for (Class<?> owner = value.getClass(); owner != null && owner != Object.class; owner = owner.getSuperclass()) {
            for (var field : owner.getDeclaredFields()) {
                if (taken >= maxFields) {
                    break;
                }
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    fields.add(field.getName(), renderPlain(field.get(value), false));
                    taken++;
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Not readable; the remaining fields still say what the value held.
                }
            }
        }
        return fields;
    }

    private static JsonElement renderPrimitive(PrimitiveValue value) {
        if (value instanceof BooleanValue bool) {
            return new JsonPrimitive(bool.value());
        }
        if (value instanceof ByteValue || value instanceof ShortValue || value instanceof IntegerValue) {
            return new JsonPrimitive(((PrimitiveValue) value).intValue());
        }
        if (value instanceof LongValue longValue) {
            return new JsonPrimitive(longValue.value());
        }
        if (value instanceof CharValue character) {
            return new JsonPrimitive(String.valueOf(character.value()));
        }
        if (value instanceof FloatValue || value instanceof DoubleValue) {
            return new JsonPrimitive(value.doubleValue());
        }
        return new JsonPrimitive(value.type().name());
    }

    private static JsonObject renderArray(ArrayReference array) {
        JsonObject json = new JsonObject();
        json.addProperty("class", array.referenceType().name());
        json.addProperty("length", array.length());
        JsonArray elements = new JsonArray();
        int shown = Math.min(array.length(), maxArrayElements);
        List<Value> values = array.getValues(0, shown);
        for (Value element : values) {
            elements.add(render(element, false));
        }
        json.add("elements", elements);
        return json;
    }

    private static JsonObject renderReference(ObjectReference reference, boolean includeFields) {
        JsonObject json = new JsonObject();
        json.addProperty("class", reference.referenceType().name());
        json.addProperty("id", reference.uniqueID());
        if (includeFields) {
            json.add("fields", renderFields(reference));
        }
        return json;
    }

    /**
     * The reference's own declared instance fields, capped. Static fields are skipped because an
     * {@code ObjectReference} cannot read them, and synthetic ones because they are compiler
     * scaffolding; a field the collector reclaimed mid-read is reported as absent rather than
     * failing the whole snapshot.
     */
    private static JsonObject renderFields(ObjectReference reference) {
        JsonObject fields = new JsonObject();
        int taken = 0;
        for (Field field : reference.referenceType().fields()) {
            if (taken >= maxFields || field.isStatic() || field.isSynthetic()) {
                continue;
            }
            try {
                fields.add(field.name(), render(reference.getValue(field), false));
                taken++;
            } catch (RuntimeException ignored) {
                // The value went away between the field list and the read; the rest still renders.
            }
        }
        return fields;
    }

    private static String truncate(String value) {
        return value.length() <= maxStringLength ? value : value.substring(0, maxStringLength) + "…";
    }
}
