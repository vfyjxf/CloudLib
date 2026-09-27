package dev.vfyjxf.cloudlib.api.data.expose;

import dev.vfyjxf.cloudlib.api.data.handle.Handle;
import dev.vfyjxf.cloudlib.api.data.handle.ReadOnlyHandle;
import dev.vfyjxf.cloudlib.api.network.UnaryFlowHandler;
import dev.vfyjxf.cloudlib.api.network.expose.ValueSupplier;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeChannelBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeDelivery;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeGate;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The data layer's resolver: a scope binds its local channels to their suppliers, aggregates its
 * served channels into one request, and hands back a typed handle per channel.
 */
class ExposeScopeTest {

    private static final Object subject = new Object();

    private static final UnaryFlowHandler<Integer> intCodec = new UnaryFlowHandler<>() {
        @Override
        public void encode(RegistryFriendlyByteBuf byteBuf, Integer value) {
            byteBuf.writeVarInt(value);
        }

        @Override
        public Integer decode(RegistryFriendlyByteBuf byteBuf) {
            return byteBuf.readVarInt();
        }
    };

    private static final UnaryFlowHandler<Label> labelCodec = new UnaryFlowHandler<>() {
        @Override
        public void encode(RegistryFriendlyByteBuf byteBuf, Label value) {
            byteBuf.writeUtf(value.text());
        }

        @Override
        public Label decode(RegistryFriendlyByteBuf byteBuf) {
            return new Label(byteBuf.readUtf());
        }
    };

    private static final ExposeChannel<Integer> counter = ExposeChannel.of(Namespace.of("test", "counter"), intCodec);
    private static final ExposeChannel<Integer> servedCount = ExposeChannel
            .of(Namespace.of("test", "served_count"), intCodec);
    private static final ExposeChannel<Label> label = ExposeChannel.of(Namespace.of("test", "label"), labelCodec);

    private static final ExposeGate allowAll = (view, viewer) -> true;
    private static final ExposeDelivery onRequest = (view, requested) -> requested;

    @Test
    void aComputedHandleReportsTheSuppliersValue() {
        ValueSupplier<Integer> supplier = () -> 7;
        ExposeSource<Integer> computed = new ExposeSource.Computed<>(supplier);

        try (ExposeScope scope = open(Map.of(counter, computed), new RecordingSeam())) {
            ReadOnlyHandle<Integer> handle = scope.handle(counter);

            assertEquals(7, Objects.requireNonNull(handle.get()));
        }
    }

    @Test
    void aLocalOnlyScopeOpensNoServedRequest() {
        ValueSupplier<Integer> supplier = () -> 5;
        ExposeSource<Integer> computed = new ExposeSource.Computed<>(supplier);
        RecordingSeam seam = new RecordingSeam();

        try (ExposeScope scope = open(Map.of(counter, computed), seam)) {
            assertEquals(0, seam.opens, "a local channel costs no traffic");
            assertTrue(seam.requested.isEmpty());
            assertEquals(5, Objects.requireNonNull(scope.handle(counter).get()));
        }
    }

    @Test
    void aMixedSetRequestsOnlyTheServedChannels() {
        ValueSupplier<Integer> supplier = () -> 3;
        RecordingSeam seam = new RecordingSeam();
        Map<ExposeChannel<?>, ExposeSource<?>> sources = new LinkedHashMap<>();
        sources.put(counter, new ExposeSource.Computed<>(supplier));
        sources.put(servedCount, new ExposeSource.Served<>(binding(servedCount)));

        try (ExposeScope scope = open(sources, seam)) {
            assertEquals(1, seam.opens, "the served channels aggregate into a single request");
            assertEquals(List.of(servedCount), seam.requested, "the local channel is not requested");
            assertEquals(3, Objects.requireNonNull(scope.handle(counter).get()));
            assertNull(scope.handle(servedCount).get(), "a handle's value may not have arrived yet");
        }
    }

    @Test
    void anUndeclaredChannelIsRejected() {
        ValueSupplier<Integer> supplier = () -> 1;
        ExposeSource<Integer> computed = new ExposeSource.Computed<>(supplier);

        try (ExposeScope scope = open(Map.of(counter, computed), new RecordingSeam())) {
            IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class,
                () -> scope.handle(servedCount)
            );

            assertTrue(Objects.requireNonNull(failure.getMessage()).contains("test:served_count"));
        }
    }

    @Test
    void revisionMovesWhenALocalSourceMovesAndStaysPutOtherwise() {
        AtomicInteger source = new AtomicInteger(1);
        ValueSupplier<Integer> supplier = source::get;
        ExposeSource<Integer> computed = new ExposeSource.Computed<>(supplier);

        try (ExposeScope scope = open(Map.of(counter, computed), new RecordingSeam())) {
            long published = scope.revision();
            assertEquals(published, scope.revision(), "an unchanged source does not move the version");

            source.set(2);
            long moved = scope.revision();
            assertNotEquals(published, moved);

            assertEquals(moved, scope.revision(), "the same value does not move the version again");
        }
    }

    @Test
    void revisionMovesWhenAServedValueArrives() {
        RecordingSeam seam = new RecordingSeam();
        ExposeSource<Integer> served = new ExposeSource.Served<>(binding(servedCount));

        try (ExposeScope scope = open(Map.of(servedCount, served), seam)) {
            ReadOnlyHandle<Integer> handle = scope.handle(servedCount);
            long before = scope.revision();

            seam.receive(servedCount, 42);

            assertEquals(42, Objects.requireNonNull(handle.get()));
            assertNotEquals(before, scope.revision());
        }
    }

    @Test
    void aTypedHandleCarriesTheChannelsValueType() {
        ValueSupplier<Label> supplier = () -> new Label("hello");
        ExposeSource<Label> computed = new ExposeSource.Computed<>(supplier);

        try (ExposeScope scope = open(Map.of(label, computed), new RecordingSeam())) {
            ReadOnlyHandle<Label> handle = scope.handle(label);
            Label value = Objects.requireNonNull(handle.get());

            assertEquals("hello", value.text());
        }
    }

    @Test
    void closingAScopeReleasesTheServedRequest() {
        RecordingSeam seam = new RecordingSeam();
        ExposeSource<Integer> served = new ExposeSource.Served<>(binding(servedCount));

        ExposeScope scope = open(Map.of(servedCount, served), seam);
        scope.close();
        scope.close();

        assertEquals(1, seam.closes, "closing twice releases the request once");
    }

    private static ExposeScope open(
        Map<ExposeChannel<?>, ExposeSource<?>> sources,
        ExposeSubscriptionSeam<Object> seam
    ) {
        return ExposeScopes.open(subject, sources, seam);
    }

    private static ExposeChannelBinding<Integer> binding(ExposeChannel<Integer> channel) {
        ValueSupplier<Integer> value = () -> 0;
        return new ExposeChannelBinding<>(channel, value, allowAll, onRequest);
    }

    private record Label(String text) {}

    /**
     * A subscription seam that records what it was asked for and lets a test push a value into a
     * served handle.
     */
    private static final class RecordingSeam implements ExposeSubscriptionSeam<Object> {

        private final List<ExposeChannel<?>> requested = new ArrayList<>();
        private final Map<ExposeChannel<?>, Handle<?>> handles = new LinkedHashMap<>();
        private int opens;
        private int closes;

        @Override
        public ExposeSubscription subscribe(Object subject, List<ExposeChannelBinding<?>> bindings) {
            opens++;
            for (ExposeChannelBinding<?> binding : bindings) {
                requested.add(binding.channel());
                handles.put(binding.channel(), Handle.of());
            }
            return new OpenedSubscription();
        }

        <T> void receive(ExposeChannel<T> channel, T value) {
            typed(channel).apply(value);
        }

        private <T> Handle<T> typed(ExposeChannel<T> channel) {
            @Nullable
            Handle<?> handle = handles.get(channel);
            if (handle == null) {
                throw new AssertionError("no handle for " + channel.id());
            }
            return cast(handle);
        }

        @SuppressWarnings("unchecked")
        private static <T> Handle<T> cast(Handle<?> handle) {
            return (Handle<T>) handle;
        }

        private final class OpenedSubscription implements ExposeSubscription {

            @Override
            public <T> ReadOnlyHandle<T> handle(ExposeChannel<T> channel) {
                return typed(channel);
            }

            @Override
            public void close() {
                closes++;
            }
        }
    }
}
