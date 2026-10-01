package dev.vfyjxf.cloudlib.samples;

import com.mojang.serialization.Codec;
import dev.vfyjxf.cloudlib.api.data.CheckStrategy;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannelSpec;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeScope;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeScopes;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeSource;
import dev.vfyjxf.cloudlib.api.data.handle.Handle;
import dev.vfyjxf.cloudlib.api.data.handle.Subscription;
import dev.vfyjxf.cloudlib.api.data.serialize.Serialize;
import dev.vfyjxf.cloudlib.api.data.serialize.SerializerManagement;
import dev.vfyjxf.cloudlib.api.data.snapshot.Snapshot;
import dev.vfyjxf.cloudlib.api.event.Event;
import dev.vfyjxf.cloudlib.api.event.EventChannel;
import dev.vfyjxf.cloudlib.api.event.EventContexts;
import dev.vfyjxf.cloudlib.api.event.EventDefinition;
import dev.vfyjxf.cloudlib.api.event.EventHandler;
import dev.vfyjxf.cloudlib.api.event.EventPriority;
import dev.vfyjxf.cloudlib.api.event.Events;
import dev.vfyjxf.cloudlib.api.event.SimpleEvent;
import dev.vfyjxf.cloudlib.api.event.context.IntentContext;
import dev.vfyjxf.cloudlib.api.network.UnaryFlowHandler;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKinds;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSession;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSubject;
import dev.vfyjxf.cloudlib.api.performer.CompositeScenario;
import dev.vfyjxf.cloudlib.api.performer.PerformerContainer;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Samples for docs/kb/08-data-sync-events.md: the handle/snapshot change contract, the event channel,
 * the expose scope that resolves channels into handles, performers and the serialize registry.
 * Compile-only — nothing here runs in the game or against a live client.
 */
public final class DataSyncSamples {

    /** An event's listener type, one method wide because a definition needs a functional interface. */
    @FunctionalInterface
    public interface ProgressListener {
        void onProgress(int value);
    }

    /** A capability one object lends another; a performer type may have several methods. */
    public interface DragHandler {
        String describe();
    }

    // region definitions — built once as fields, never per call

    /** A channel is an id plus its codec; the id is what an offer names, so it is never rebuilt. */
    private static final ExposeChannel<Integer> progress = ExposeChannel
            .of(Namespace.of("cloudlib", "samples/progress"), UnaryFlowHandler.codecOf(ByteBufCodecs.VAR_INT));

    /**
     * A definition built inside a method would be a second, unrelated event: register and invoker would
     * never meet. Field initialization is the only place {@link Events#define} belongs.
     */
    private static final EventDefinition<ProgressListener> onProgress = Events.define(
        ProgressListener.class,
        listeners -> value -> listeners.forEach(listener -> listener.onProgress(value))
    );

    /** Several performers become one through the scenario's merger, in the order the container sorts. */
    private static final CompositeScenario<DragHandler> dragScenario = new CompositeScenario<>(
        Namespace.of("cloudlib", "samples/drag"),
        DragHandler.class,
        performers -> () -> performers.stream().map(DragHandler::describe).collect(Collectors.joining("+"))
    );

    // endregion

    private DataSyncSamples() {}

    /** What the three write modes left behind: fire count and the dirty flag, so both are readable. */
    public record WriteModes(int fired, boolean dirty) {}

    /**
     * 08-data-sync-events: the three write modes of a {@link Handle} — {@code set} stores, marks dirty and
     * fires; {@code apply} fires without dirty, since it carries a received value; {@code load} is silent.
     * Only {@code set} leaves the handle dirty, and both facts are returned rather than described.
     */
    public static WriteModes handleWriteModes() {
        Handle<Integer> handle = Handle.of(0, CheckStrategy.primitive());
        AtomicInteger fired = new AtomicInteger();
        Subscription subscription = handle.onChange(value -> fired.incrementAndGet());
        handle.apply(1);
        handle.set(2);
        handle.load(3);
        boolean dirty = handle.dirty();
        handle.clearDirty();
        subscription.unsubscribe();
        return new WriteModes(fired.get(), dirty);
    }

    /**
     * 08-data-sync-events: a {@link Snapshot} holds a strategy, not a copy — mutating a readonly
     * snapshot's value in place makes its state {@code illegal} rather than {@code changed}.
     */
    public static Snapshot.State readonlySnapshotAfterInPlaceMutation() {
        List<Integer> values = new ArrayList<>(List.of(1));
        Snapshot<List<Integer>> snapshot = Snapshot.readonlyOf(values);
        values.add(2);
        return snapshot.currentState(values);
    }

    /**
     * 08-data-sync-events: a computed channel is worked out on the client and costs no traffic, so the
     * scope resolves it to a plain read-only handle; only served channels open the session seam.
     */
    public static @Nullable Integer computedChannelValue() {
        ExposeSubject<BlockPos> subject = ExposeSubject.of(ExposeKinds.block(), BlockPos.ZERO);
        Map<ExposeChannelSpec, ExposeSource<?>> sources = new LinkedHashMap<>();
        sources.put(progress, new ExposeSource.Computed<Integer>(() -> 7));
        ExposeScope scope = ExposeScopes.open(subject, sources, ExposeSession.<BlockPos>seam());
        try {
            return scope.handle(progress).get();
        } finally {
            scope.close();
        }
    }

    /**
     * 08-data-sync-events: register and unregister the same reference — the event layer recognises a
     * listener by identity, so an inline lambda or a rebuilt reference would unregister nothing.
     */
    public static int eventListenerRegistration() {
        AtomicInteger received = new AtomicInteger();
        ProgressListener listener = value -> received.addAndGet(value);
        Event<ProgressListener> event = onProgress.defaultEvent();
        ProgressListener registered = event.register(listener, EventPriority.high);
        event.invoker().onProgress(5);
        event.unregister(registered);
        return received.get();
    }

    /** What the channel run left behind: what the listener saw and which corners were inert. */
    public record ChannelRun(int received, boolean intentSourced, boolean emptyContextInterrupted) {}

    /**
     * 08-data-sync-events: the channel a handler hands out — one `Event` per definition, the empty
     * context a handler returns while nothing is registered, and the context-free listener list,
     * which matches listeners by `equals` instead of by the `Event` layer's identity.
     */
    public static ChannelRun eventChannelAndContexts() {
        EventHandler<ProgressListener> handler = new EventHandler<>() {
            private final EventChannel<ProgressListener> channel = EventChannel.create(this);

            @Override
            public EventChannel<ProgressListener> events() {
                return channel;
            }
        };
        AtomicInteger received = new AtomicInteger();
        ProgressListener listener = value -> received.addAndGet(value);
        boolean emptyContextInterrupted = handler.ofCommon(onProgress).interrupted();
        handler.register(onProgress, listener);
        handler.listeners(onProgress).onProgress(5);
        SimpleEvent<ProgressListener> simple = SimpleEvent.create();
        simple.register(listener);
        simple.invoke(value -> value.onProgress(1));
        simple.unregister(listener);
        handler.unregister(onProgress, listener);
        IntentContext intent = EventContexts.createIntent(handler.events());
        return new ChannelRun(received.get(), intent.source() != null, emptyContextInterrupted);
    }

    /**
     * 08-data-sync-events: performers of one composite scenario are merged into a single instance; a weak
     * performer is dropped once its reference is collected.
     */
    public static String compositePerformerMerge() {
        PerformerContainer container = new PerformerContainer();
        Object owner = new Object();
        container.add(dragScenario, () -> "primary");
        container.addWeak(dragScenario, () -> "session", owner);
        return container.get(dragScenario).describe();
    }

    /**
     * 08-data-sync-events: serialize through the handle overload so loading from disk stays silent —
     * the four-argument overload with {@code handle::set} would turn a disk read into a local change.
     */
    public static @Nullable Integer serializeThroughHandle(CompoundTag target, HolderLookup.Provider registries) {
        Handle<Integer> handle = Handle.of(0);
        SerializerManagement management = new SerializerManagement();
        management.register(Serialize.create("samples/progress", handle, Codec.INT));
        management.saveAll(target, registries);
        management.loadAll(target, registries);
        return handle.get();
    }
}
