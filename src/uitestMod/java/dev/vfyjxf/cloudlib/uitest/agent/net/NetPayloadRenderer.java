package dev.vfyjxf.cloudlib.uitest.agent.net;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Writer;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.InetAddress;
import java.net.URI;
import java.net.URL;
import java.util.Calendar;
import java.util.Collection;
import java.util.Currency;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Renders one tapped payload into the {@code body} an event carries.
 *
 * <p><b>What it renders, and what it must never do.</b> The body is Gson's reflective rendering of
 * the payload record — the same data the payload was built from, not the result of running it — and
 * it is never produced by calling anything on the payload beyond reading its components. The tap
 * runs before the payload's own handler, on the network thread that delivered it, so the payload
 * must be left exactly as it was found; a renderer that invoked behaviour would observe a different
 * game than the one the handler saw.
 *
 * <p><b>Bounded work, and why that matters more than completeness.</b> Payloads hold live game
 * objects — a container snapshot holds item stacks, which hold components, which hold codecs — so an
 * unbounded reflective walk would be slow, could recurse into surprising places, and would produce
 * more JSON than anyone wants to read. The rendering is therefore written into a
 * {@link BudgetedWriter} that throws once {@value #maxBodyChars} characters have been emitted: Gson
 * streams into it, so the abort bounds the work as well as the output, and the characters written
 * before the abort are what the event carries. A payload twice that size costs the same as one
 * exactly that size.
 *
 * <p><b>Why a factory for the JDK's own types.</b> Java 17 and later do not open {@code java.util}
 * to reflection, so Gson's reflective walk into an {@code Optional} — and a container snapshot's
 * item stacks do carry one — throws instead of rendering the field. Left alone that would turn the
 * most interesting payloads into a null body, so {@link JdkSummaryFactory} claims exactly the types
 * Gson cannot enter and renders them small: an {@code Optional} as its contents (or {@code null}),
 * any other such value as its class name and its own {@code toString}. Gson's own adapters win
 * wherever it has one — {@link #gsonPlatformTypes} lists the platform classes it renders better than
 * a summary could — and a class whose fields this JVM does let us reach is never claimed, so
 * Minecraft and mod types are still rendered field by field.
 *
 * <p><b>The failure answer.</b> A rendering that fails after all of that — a cycle without the
 * budget running out first, a value whose {@code toString} throws — yields {@link JsonNull}, so the
 * event still records that the payload was seen and that the decode was attempted. Only a tap that
 * asked for no decoding carries no {@code body} member at all.
 *
 * <p><b>The byte-array adapter.</b> A {@code byte[]} field is rendered as {@code {"bytes": n}}
 * rather than as an array of numbers: a payload that ships a blob would otherwise fill the whole
 * budget with one field and say nothing about the rest of it.
 */
public final class NetPayloadRenderer {

    /** The most body characters one event carries; the rendering is cut here. */
    public static final int maxBodyChars = 2048;

    private static final Logger logger = LoggerFactory.getLogger("cloudlib/agent");

    /**
     * The platform classes Gson already renders, and which this renderer must therefore not take
     * over: a summary would be a worse answer than the one Gson's own adapter produces. Everything
     * else in the JDK — {@code Optional} above all — is fair game for
     * {@link JdkSummaryFactory}, because Gson has no adapter for it and its fields are closed.
     */
    private static final List<Class<?>> gsonPlatformTypes = List.of(
        UUID.class,
        URI.class,
        URL.class,
        Date.class,
        Calendar.class,
        Locale.class,
        Currency.class,
        InetAddress.class,
        AtomicBoolean.class
    );

    /** Per class: whether this JVM lets reflection into its instance fields at all. */
    private static final Map<Class<?>, Boolean> reflectionBlocked = new ConcurrentHashMap<>();

    private static final Gson gson = new GsonBuilder().serializeNulls()
            .registerTypeAdapter(byte[].class, (JsonSerializer<byte[]>) (source, type, context) -> {
                JsonObject summary = new JsonObject();
                summary.addProperty("bytes", source.length);
                return summary;
            }).registerTypeAdapterFactory(new JdkSummaryFactory()).create();

    private NetPayloadRenderer() {}

    /**
     * The body for one payload: a JSON string of its rendering, truncated at {@link #maxBodyChars},
     * or {@link JsonNull} when it could not be rendered at all.
     *
     * @param payload the payload instance a tap just observed, or {@code null}
     */
    public static JsonElement render(@Nullable Object payload) {
        if (payload == null) {
            return JsonNull.INSTANCE;
        }
        BudgetedWriter writer = new BudgetedWriter(maxBodyChars);
        try {
            gson.toJson(payload, payload.getClass(), new JsonWriter(writer));
        } catch (RuntimeException | StackOverflowError failure) {
            if (!writer.isTruncated()) {
                logger.debug("[agent] a payload body could not be rendered: {}", failure.toString());
                return JsonNull.INSTANCE;
            }
        }
        return new JsonPrimitive(writer.text());
    }

    /**
     * The sink the rendering is written into: it accumulates at most its budget and then throws, so
     * Gson's walk stops at the moment the budget is spent rather than after the whole payload has
     * been visited.
     */
    private static final class BudgetedWriter extends Writer {

        private static final String truncatedMessage = "the payload body budget is spent";

        private final StringBuilder out = new StringBuilder();

        private final int budget;

        private boolean truncated;

        BudgetedWriter(int budget) {
            this.budget = budget;
        }

        @Override
        public void write(char[] buffer, int offset, int length) throws IOException {
            int room = budget - out.length();
            if (room <= 0) {
                throw truncatedFailure();
            }
            int take = Math.min(length, room);
            out.append(buffer, offset, offset + take);
            if (take < length) {
                throw truncatedFailure();
            }
        }

        @Override
        public void write(int character) throws IOException {
            write(new char[]{(char) character}, 0, 1);
        }

        @Override
        public void flush() {
            // nothing is buffered outside this writer
        }

        @Override
        public void close() {
            // nothing to release
        }

        boolean isTruncated() {
            return truncated;
        }

        String text() {
            return out.toString();
        }

        private IOException truncatedFailure() {
            truncated = true;
            return new IOException(truncatedMessage);
        }
    }

    /**
     * Renders the JDK values Gson cannot reflect into, instead of letting them throw the whole body
     * away.
     *
     * <p>Gson picks user factories before its own platform and reflective ones, so this factory must
     * be narrow: it claims a type only when {@link #reflectionIsBlocked} finds an instance field this
     * JVM will not open — the case that makes Gson's own walk fail — and never when the type is one
     * {@link #gsonPlatformTypes} names, is a collection, a map, a number, a string, an enum, an array
     * or a JSON element. A claimed value renders as {@code Optional}'s contents, or as
     * {@code {"type": <class>, "value": <toString>}} for everything else in that situation.
     */
    private static final class JdkSummaryFactory implements TypeAdapterFactory {

        @Override
        public <T> @Nullable TypeAdapter<T> create(Gson context, TypeToken<T> type) {
            Class<?> raw = type.getRawType();
            boolean isOptional = raw == Optional.class;
            if (!isOptional && (handledByGson(raw) || !reflectionIsBlocked(raw))) {
                return null;
            }
            return new TypeAdapter<>() {

                @Override
                public void write(JsonWriter out, T value) throws IOException {
                    if (value == null) {
                        out.nullValue();
                        return;
                    }
                    if (isOptional) {
                        Object contents = ((Optional<?>) value).orElse(null);
                        if (contents == null) {
                            out.nullValue();
                            return;
                        }
                        context.toJson(contents, contents.getClass(), out);
                        return;
                    }
                    out.beginObject();
                    out.name("type").value(raw.getName());
                    out.name("value").value(String.valueOf(value));
                    out.endObject();
                }

                @Override
                public T read(JsonReader in) {
                    throw new UnsupportedOperationException("the payload renderer is write-only");
                }
            };
        }

        /** Whether Gson's own adapter chain already covers {@code raw}, so this factory must not. */
        private static boolean handledByGson(Class<?> raw) {
            if (raw.isPrimitive()
                    || raw.isEnum()
                    || raw.isArray()
                    || CharSequence.class.isAssignableFrom(raw)
                    || Number.class.isAssignableFrom(raw)
                    || raw == Boolean.class
                    || raw == Character.class
                    || raw == Class.class
                    || Collection.class.isAssignableFrom(raw)
                    || Map.class.isAssignableFrom(raw)
                    || JsonElement.class.isAssignableFrom(raw)) {
                return true;
            }
            for (Class<?> platform : gsonPlatformTypes) {
                if (platform.isAssignableFrom(raw)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Whether any of {@code type}'s instance fields refuses this JVM's reflection, which is
         * exactly the condition under which Gson's reflective walk throws — so the same fact that
         * decides this factory is the one Gson uses. The answer is cached per class, and probing a
         * field grants it access when it can, which is what Gson would do anyway.
         */
        private static boolean reflectionIsBlocked(Class<?> type) {
            return reflectionBlocked.computeIfAbsent(type, NetPayloadRenderer::probeReflection);
        }
    }

    /**
     * Whether {@code type} or any of its superclasses has an instance field this JVM will not make
     * accessible. Types with no such field are not blocked: there is nothing for the reflective walk
     * to fail on. The walk goes up the hierarchy because Gson's does — a subclass declares no field
     * of its own and still inherits the closed one.
     */
    private static boolean probeReflection(Class<?> type) {
        for (Class<?> owner = type; owner != null && owner != Object.class; owner = owner.getSuperclass()) {
            for (Field field : owner.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && !field.trySetAccessible()) {
                    return true;
                }
            }
        }
        return false;
    }
}
