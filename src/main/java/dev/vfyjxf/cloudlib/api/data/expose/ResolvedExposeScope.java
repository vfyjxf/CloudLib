package dev.vfyjxf.cloudlib.api.data.expose;

import dev.vfyjxf.cloudlib.api.data.CheckStrategy;
import dev.vfyjxf.cloudlib.api.data.handle.ReadOnlyHandle;
import dev.vfyjxf.cloudlib.api.data.handle.Subscription;
import dev.vfyjxf.cloudlib.api.event.SimpleEvent;
import dev.vfyjxf.cloudlib.api.network.expose.ValueSupplier;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeChannelBinding;
import dev.vfyjxf.cloudlib.util.Checks;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

@ApiStatus.Internal
final class ResolvedExposeScope<S> implements ExposeScope {

    private final Map<ExposeChannel<?>, ReadOnlyHandle<?>> handles = new LinkedHashMap<>();
    private final List<LocalHandle<?>> localHandles = new ArrayList<>();
    private final List<Subscription> listeners = new ArrayList<>();
    private final @Nullable ExposeSubscription subscription;
    private long revision;
    private boolean closed;

    ResolvedExposeScope(S subject, Map<ExposeChannel<?>, ExposeSource<?>> sources, ExposeSubscriptionSeam<S> seam) {
        List<ExposeChannelBinding<?>> served = new ArrayList<>();
        for (Map.Entry<ExposeChannel<?>, ExposeSource<?>> entry : sources.entrySet()) {
            ExposeSource<?> source = entry.getValue();
            if (source instanceof ExposeSource.Computed<?> computed) {
                LocalHandle<?> handle = new LocalHandle<>(computed.supplier());
                localHandles.add(handle);
                bind(entry.getKey(), handle);
            } else if (source instanceof ExposeSource.Served<?> servedSource) {
                served.add(servedSource.binding());
            }
        }
        if (served.isEmpty()) {
            subscription = null;
        } else {
            ExposeSubscription opened = seam.subscribe(subject, served);
            subscription = opened;
            for (ExposeChannelBinding<?> binding : served) {
                bind(binding.channel(), opened.handle(binding.channel()));
            }
        }
    }

    @Override
    public <T> ReadOnlyHandle<T> handle(ExposeChannel<T> channel) {
        @Nullable
        ReadOnlyHandle<?> handle = handles.get(channel);
        if (handle == null) {
            throw new IllegalArgumentException("Channel " + channel.id() + " is not part of this scope");
        }
        return resolve(handle);
    }

    @Override
    public long revision() {
        for (LocalHandle<?> handle : localHandles) {
            handle.poll();
        }
        return revision;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        for (Subscription listener : listeners) {
            listener.unsubscribe();
        }
        listeners.clear();
        localHandles.clear();
        handles.clear();
        @Nullable
        ExposeSubscription open = subscription;
        if (open != null) {
            open.close();
        }
    }

    private void bind(ExposeChannel<?> channel, ReadOnlyHandle<?> handle) {
        handles.put(channel, handle);
        listeners.add(handle.onChange(value -> revision++));
    }

    @SuppressWarnings("unchecked")
    private static <T> ReadOnlyHandle<T> resolve(ReadOnlyHandle<?> handle) {
        // A handle is stored under exactly the channel it was resolved for, and a channel's type
        // argument is its value type, so the entry read under a channel key is a ReadOnlyHandle<T>
        // for that channel's T: the unchecked cast only republishes an invariant the key holds.
        return (ReadOnlyHandle<T>) handle;
    }

    private static final class LocalHandle<T> implements ReadOnlyHandle<T> {

        private final ValueSupplier<T> supplier;
        private final CheckStrategy<T> strategy = CheckStrategy.equals();
        private final SimpleEvent<Consumer<T>> changeEvent = SimpleEvent.create();
        private final SimpleEvent<BiConsumer<@Nullable T, T>> pairChangeEvent = SimpleEvent.create();
        private @Nullable T published;

        LocalHandle(ValueSupplier<T> supplier) {
            this.supplier = supplier;
        }

        @Override
        @Contract(pure = true)
        public @Nullable T get() {
            return supplier.get();
        }

        @Override
        @Contract(pure = true)
        public boolean changed() {
            @Nullable
            T current = supplier.get();
            return current != null && strategy.notMatches(published, current);
        }

        @Override
        public Subscription onChange(Consumer<? super T> listener) {
            Checks.checkNotNull(listener, "listener");
            Consumer<T> adapted = listener::accept;
            changeEvent.register(adapted);
            return () -> changeEvent.unregister(adapted);
        }

        @Override
        public Subscription onChange(BiConsumer<? super @Nullable T, ? super T> listener) {
            Checks.checkNotNull(listener, "listener");
            BiConsumer<@Nullable T, T> adapted = listener::accept;
            pairChangeEvent.register(adapted);
            return () -> pairChangeEvent.unregister(adapted);
        }

        void poll() {
            @Nullable
            T current = supplier.get();
            if (current == null) return;
            if (strategy.matches(published, current)) return;
            @Nullable
            T previous = published;
            published = current;
            changeEvent.invoke(listener -> listener.accept(current));
            pairChangeEvent.invoke(listener -> listener.accept(previous, current));
        }
    }
}
