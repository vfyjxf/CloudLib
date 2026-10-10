package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannelRegistry;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannelSpec;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeLayerChannel;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeSubscription;
import dev.vfyjxf.cloudlib.api.data.handle.Handle;
import dev.vfyjxf.cloudlib.api.data.handle.ReadOnlyHandle;
import dev.vfyjxf.cloudlib.api.data.handle.Subscription;
import dev.vfyjxf.cloudlib.api.data.snapshot.Snapshot;
import dev.vfyjxf.cloudlib.api.event.SimpleEvent;
import dev.vfyjxf.cloudlib.api.network.expose.Expose;
import dev.vfyjxf.cloudlib.api.network.expose.ExposeFrame;
import dev.vfyjxf.cloudlib.api.network.expose.ExposeTable;
import dev.vfyjxf.cloudlib.api.network.expose.LayerExpose;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeOffer;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSession;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeState;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSubject;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.payload.ExposeOfferPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeReleasePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRequestPayload;
import dev.vfyjxf.cloudlib.util.Checks;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * One client session: the generation it holds, the channels it wants, the mirror table those channels
 * are read into, and the index each granted channel sits at. The index comes from the offer and is
 * never assumed: a channel keeps the index it was granted at, so a granted set after a revoke is
 * sparse and a frame names its entries by those indexes rather than by arrival order.
 */
final class RuntimeExposeSession implements ExposeSession {

    static final int noRequestId = 0;

    private static final int firstRequestId = 1;
    private static final long maxRetryTicks = 20;
    private static final int maxRetryShift = 5;

    private final ExposeClientRuntime runtime;
    private final ExposeSubject<?> subject;
    private final Map<Namespace, ExposeChannelSpec> channels = new LinkedHashMap<>();
    private final Map<Namespace, Handle<?>> handles = new LinkedHashMap<>();
    private final Map<Namespace, Integer> indexes = new LinkedHashMap<>();
    private final Set<Namespace> direct = new LinkedHashSet<>();
    private final Set<Namespace> wanted = new LinkedHashSet<>();
    private final Set<Namespace> asked = new LinkedHashSet<>();
    private final List<SessionSubscription> subscriptions = new ArrayList<>();
    private final SimpleEvent<Consumer<List<ExposeOffer>>> offerEvent = SimpleEvent.create();
    private final SimpleEvent<Runnable> valuesEvent = SimpleEvent.create();
    private ExposeTable mirror = new ExposeTable();
    private ExposeState state = ExposeState.idle;
    private int generation;
    private int requestId = noRequestId;
    private int retryAttempt;
    private long retryAtTick;
    private boolean retryPending;
    private boolean subscribed;
    private boolean released;
    private byte @Nullable [] locator;

    RuntimeExposeSession(ExposeClientRuntime runtime, ExposeSubject<?> subject) {
        this.runtime = runtime;
        this.subject = subject;
    }

    @Override
    public ExposeSubject<?> subject() {
        return subject;
    }

    @Override
    public ExposeState state() {
        return state;
    }

    @Override
    public void request(Collection<? extends ExposeChannelSpec> requested) {
        Checks.checkNotNull(requested, "requested");
        Set<Namespace> next = new LinkedHashSet<>();
        for (ExposeChannelSpec channel : requested) {
            Checks.checkNotNull(channel, "channel");
            channels.put(channel.id(), channel);
            next.add(channel.id());
        }
        direct.clear();
        direct.addAll(next);
        refreshWanted();
        ask();
    }

    @Override
    public <T> @Nullable T value(ExposeChannel<T> channel) {
        Checks.checkNotNull(channel, "channel");
        @Nullable
        Handle<?> handle = handles.get(channel.id());
        if (handle == null) return null;
        Handle<T> resolved = resolve(handle);
        return resolved.get();
    }

    @Override
    public <T, E> @Nullable E value(ExposeLayerChannel<T, E> channel) {
        Checks.checkNotNull(channel, "channel");
        @Nullable
        Handle<?> handle = handles.get(channel.id());
        if (handle == null) return null;
        Handle<E> resolved = resolve(handle);
        return resolved.get();
    }

    @Override
    public Subscription onOffer(Consumer<List<ExposeOffer>> listener) {
        Checks.checkNotNull(listener, "listener");
        offerEvent.register(listener);
        return () -> offerEvent.unregister(listener);
    }

    @Override
    public Subscription onValues(Runnable listener) {
        Checks.checkNotNull(listener, "listener");
        valuesEvent.register(listener);
        return () -> valuesEvent.unregister(listener);
    }

    <T> ReadOnlyHandle<T> handle(ExposeChannel<T> channel) {
        Checks.checkNotNull(channel, "channel");
        if (!channels.containsKey(channel.id())) {
            throw new IllegalArgumentException("Channel " + channel.id() + " is not part of this session");
        }
        return handleOf(channel);
    }

    <T, E> ReadOnlyHandle<E> handle(ExposeLayerChannel<T, E> channel) {
        Checks.checkNotNull(channel, "channel");
        if (!channels.containsKey(channel.id())) {
            throw new IllegalArgumentException("Channel " + channel.id() + " is not part of this session");
        }
        return handleOf(channel);
    }

    /**
     * The ids this session currently asks the server for, in ask order. Read-only, and a copy: the
     * caller is {@link ExposeClientRuntime#sessionInfos()}, the agent debug surface's snapshot.
     */
    List<Namespace> wantedIds() {
        return List.copyOf(wanted);
    }

    /**
     * The ids this session currently holds a granted index for, in grant order. The ids a revoke took
     * away are absent, so this is what a reader may still expect a value for.
     */
    List<Namespace> grantedIds() {
        return List.copyOf(indexes.keySet());
    }

    /** The generation this session's mirror was built under. */
    int generation() {
        return generation;
    }

    @Override
    public void release() {
        if (released) return;
        released = true;
        if (subscribed) runtime.deliver(new ExposeReleasePayload(subject.kind().id(), locator()));
        runtime.forget(subject);
    }

    ExposeSubscription open(List<ExposeBinding<?>> bindings) {
        List<ExposeChannelSpec> requested = new ArrayList<>(bindings.size());
        for (ExposeBinding<?> binding : bindings) {
            ExposeChannelSpec channel = binding.channel();
            channels.put(channel.id(), channel);
            requested.add(channel);
        }
        SessionSubscription subscription = new SessionSubscription(this, List.copyOf(requested));
        subscriptions.add(subscription);
        refreshWanted();
        ask();
        return subscription;
    }

    void onOffer(ExposeOfferPayload payload) {
        int answer = payload.requestId();
        if (answer != noRequestId && answer != requestId) return;
        if (answer == noRequestId) subscribed = true;
        retryPending = false;
        generation = payload.generation();
        mirror = new ExposeTable();
        indexes.clear();
        boolean served = false;
        boolean understood = false;
        for (ExposeOffer offer : payload.offers()) {
            if (offer.decision() == ExposeOffer.Decision.unknown) continue;
            understood = true;
            if (offer.decision() == ExposeOffer.Decision.granted && serve(offer.id(), offer.index())) served = true;
        }
        state = served ? ExposeState.served : ExposeState.refused;
        offerEvent.invoke(listener -> listener.accept(payload.offers()));
        if (understood) {
            retryAttempt = 0;
        } else {
            scheduleRetry();
        }
    }

    void onValues(int frameGeneration, byte[] frame, RegistryAccess registries) {
        if (frameGeneration != generation) {
            scheduleRetry();
            return;
        }
        new ExposeFrame(mirror)
                .read(new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(frame), registries, ConnectionType.OTHER));
        valuesEvent.invoke(Runnable::run);
    }

    void onRevoke(int frameGeneration, List<Namespace> ids) {
        generation = frameGeneration;
        boolean dropped = false;
        boolean wantedStill = false;
        for (Namespace id : ids) {
            @Nullable
            Integer index = indexes.remove(id);
            if (index != null) {
                mirror.remove((short) (int) index);
                dropped = true;
            }
            wantedStill |= wanted.contains(id);
        }
        if (dropped) state = ExposeState.revoked;
        if (wantedStill) scheduleRetry();
    }

    void tick(long now) {
        if (released || !retryPending || now < retryAtTick) return;
        retryPending = false;
        send();
    }

    void closeSubscription(SessionSubscription subscription) {
        subscriptions.remove(subscription);
        refreshWanted();
        if (subscriptions.isEmpty() && direct.isEmpty()) release();
    }

    private void ask() {
        if (!wanted.isEmpty() && !wanted.equals(asked)) send();
    }

    private void send() {
        if (wanted.isEmpty()) return;
        asked.clear();
        asked.addAll(wanted);
        requestId = requestId == noRequestId ? firstRequestId : requestId + 1;
        subscribed = true;
        state = ExposeState.requested;
        runtime.deliver(new ExposeRequestPayload(subject.kind().id(), locator(), requestId, List.copyOf(wanted)));
    }

    private void scheduleRetry() {
        if (released || retryPending || wanted.isEmpty()) return;
        retryPending = true;
        retryAtTick = runtime.ticks() + retryDelay();
        retryAttempt++;
    }

    private long retryDelay() {
        return Math.min(1L << Math.min(retryAttempt, maxRetryShift), maxRetryTicks);
    }

    private void refreshWanted() {
        wanted.clear();
        wanted.addAll(direct);
        for (SessionSubscription subscription : subscriptions) {
            wanted.addAll(subscription.ids());
        }
    }

    private boolean serve(Namespace id, int index) {
        @Nullable
        ExposeChannelSpec channel = channelOf(id);
        if (channel == null) return false;
        registerMirror(channel, (short) index);
        indexes.put(id, index);
        return true;
    }

    private @Nullable ExposeChannelSpec channelOf(Namespace id) {
        @Nullable
        ExposeChannelSpec known = channels.get(id);
        return known != null ? known : ExposeChannelRegistry.get(id);
    }

    private void registerMirror(ExposeChannelSpec channel, short index) {
        switch (channel) {
            case ExposeChannel<?> plain -> registerMirror(plain, index);
            case ExposeLayerChannel<?, ?> layer -> registerMirror(layer, index);
        }
    }

    private <T> void registerMirror(ExposeChannel<T> channel, short index) {
        Handle<T> handle = handleOf(channel);
        Expose<T> expose = Expose.create(channel.id().toString(), index, handle, channel.codec());
        expose.whenReceive(handle::apply);
        mirror.registerExpose(expose);
    }

    private <T, E> void registerMirror(ExposeLayerChannel<T, E> channel, short index) {
        Handle<E> handle = handleOf(channel);
        LayerExpose<E> expose = LayerExpose
                .create(channel.id().toString(), index, Snapshot.noneOf(), () -> null, channel.codec());
        expose.whenReceive(handle::apply);
        mirror.registerExpose(expose);
    }

    private <V> Handle<V> handleOf(ExposeChannelSpec channel) {
        @Nullable
        Handle<?> existing = handles.get(channel.id());
        if (existing != null) return resolve(existing);
        Handle<V> created = Handle.of();
        handles.put(channel.id(), created);
        return created;
    }

    private byte[] locator() {
        @Nullable
        byte[] cached = locator;
        if (cached == null) {
            cached = runtime.encode(subject);
            locator = cached;
        }
        return cached;
    }

    @SuppressWarnings("unchecked")
    private static <T> Handle<T> resolve(Handle<?> handle) {
        // A handle is stored under exactly the id of the channel it mirrors, and a channel names the
        // type its reader reads — a plain channel's own value type, a layer channel's decoded form — so
        // the entry read under that id holds that type: the unchecked cast only republishes the
        // invariant the id carries.
        return (Handle<T>) handle;
    }

    /**
     * One open request: the channels it asked for, and the way to give them up.
     */
    private static final class SessionSubscription implements ExposeSubscription {

        private final RuntimeExposeSession session;
        private final Set<Namespace> ids;
        private boolean closed;

        private SessionSubscription(RuntimeExposeSession session, List<ExposeChannelSpec> channels) {
            this.session = session;
            Set<Namespace> requested = new LinkedHashSet<>();
            for (ExposeChannelSpec channel : channels) {
                requested.add(channel.id());
            }
            // the declaration order is kept: the request travels in it, so the server assigns the
            // granted indexes in a stable order and a log or an offer list reads the same every run
            this.ids = Collections.unmodifiableSet(requested);
        }

        Set<Namespace> ids() {
            return ids;
        }

        @Override
        public <T> ReadOnlyHandle<T> handle(ExposeChannel<T> channel) {
            Checks.checkNotNull(channel, "channel");
            if (!ids.contains(channel.id())) {
                throw new IllegalArgumentException("Channel " + channel.id() + " is not part of this request");
            }
            return session.handle(channel);
        }

        @Override
        public <T, E> ReadOnlyHandle<E> handle(ExposeLayerChannel<T, E> channel) {
            Checks.checkNotNull(channel, "channel");
            if (!ids.contains(channel.id())) {
                throw new IllegalArgumentException("Channel " + channel.id() + " is not part of this request");
            }
            return session.handle(channel);
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            session.closeSubscription(this);
        }
    }
}
