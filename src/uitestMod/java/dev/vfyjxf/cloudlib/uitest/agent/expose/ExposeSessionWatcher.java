package dev.vfyjxf.cloudlib.uitest.agent.expose;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannelRegistry;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannelSpec;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeLayerChannel;
import dev.vfyjxf.cloudlib.api.data.handle.Subscription;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSession;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.subscription.ExposeClientRuntime;
import dev.vfyjxf.cloudlib.network.subscription.ExposeClientRuntime.ExposeSessionInfo;
import dev.vfyjxf.cloudlib.uitest.UiTestConstants;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The expose namespace's session discoverer and value sampler: once per client tick it reads the
 * client runtime's session snapshot, subscribes to the sessions it has not seen yet, retires the ones
 * that are gone, and samples every granted channel so that a value which really moved lands in the
 * {@link ExposeValueRing}.
 *
 * <p><b>Why a tick pump rather than a listener on the runtime.</b> The client runtime has no "a
 * session appeared" event and no way to hand out its sessions, so discovery is a poll of the
 * read-only {@link ExposeClientRuntime#sessionInfos()} snapshot the library exposes for exactly this
 * purpose. One poll per tick is enough: a session's state moves when a frame is applied or an ask
 * goes out, and both are already spaced by the network tick.
 *
 * <p><b>Why a subscription as well as the poll.</b> {@code onValues} fires on the client thread the
 * moment a values frame has been applied, so a value that changed and changed back between two ticks
 * still leaves two honest history entries instead of one lost flap. The callback samples against the
 * most recent snapshot — the one the tick took — so a channel granted since that snapshot keeps its
 * baseline to the next tick, where the fresh snapshot picks it up, and a change it records carries the
 * last tick the pump published, which is the honest stamp for a moment no tick had reached yet.
 *
 * <p><b>What a change means.</b> A sample is compared with {@link Objects#equals} against the
 * previous sample of that channel, so a value mutated in place fires nothing — the same caveat the
 * debugger's tick trackers carry — and a channel that is revoked and granted again starts a fresh
 * baseline rather than reporting the gap as a change.
 *
 * <p>This class belongs to the dev-only agent surface: it exists while the {@code cloudlibuitest} mod
 * is loaded, and its tick pump rides {@link ClientTickEvent.Post} so every read of a session or a
 * value happens on the client thread, the only thread those objects may be touched on.
 */
@EventBusSubscriber(modid = UiTestConstants.modId, value = Dist.CLIENT)
public final class ExposeSessionWatcher {

    private static final Logger logger = LoggerFactory.getLogger("cloudlib/agent");

    private static final ExposeSessionWatcher instance = new ExposeSessionWatcher();

    private final Supplier<List<ExposeSessionInfo>> snapshots;

    private final ExposeValueRing ring = new ExposeValueRing();

    private final Map<ExposeSession, Tracked> tracked = new LinkedHashMap<>();

    private long tick = -1L;

    /**
     * The process-wide watcher, which reads the client runtime the engine drives. The tick pump goes
     * through here so it always samples the sessions the HTTP surface reports.
     */
    public static ExposeSessionWatcher instance() {
        return instance;
    }

    /** The watcher over the live client runtime; a test hands in its own snapshot supplier instead. */
    ExposeSessionWatcher() {
        this(() -> ExposeClientRuntime.instance().sessionInfos());
    }

    ExposeSessionWatcher(Supplier<List<ExposeSessionInfo>> snapshots) {
        this.snapshots = snapshots;
    }

    /**
     * The tick pump: one client tick, on the client thread. Reads the session snapshot, subscribes to
     * what is new, samples every granted channel and drops what has gone.
     */
    @SubscribeEvent
    @SuppressWarnings("PMD.UnusedFormalParameter") // the bus signature requires the event parameter
    public static void onClientTick(ClientTickEvent.Post event) {
        instance().onTick(currentTick());
    }

    /** One pump tick, taking the clock the change entries are stamped with. */
    public void onTick(long tick) {
        this.tick = tick;
        List<ExposeSessionInfo> infos;
        try {
            infos = List.copyOf(snapshots.get());
        } catch (RuntimeException e) {
            // A failing snapshot must not break the client tick for the whole mod: the next tick
            // polls again, and everything already tracked keeps its history.
            logger.warn("[agent] the expose session snapshot failed: {}", e.toString());
            return;
        }
        Set<ExposeSession> live = new LinkedHashSet<>();
        for (ExposeSessionInfo info : infos) {
            live.add(info.session());
            @Nullable
            Tracked known = tracked.get(info.session());
            Tracked entry = known != null ? known : subscribe(info.session());
            entry.info = info;
            sample(info, entry);
        }
        Iterator<Map.Entry<ExposeSession, Tracked>> entries = tracked.entrySet().iterator();
        while (entries.hasNext()) {
            Map.Entry<ExposeSession, Tracked> entry = entries.next();
            if (!live.contains(entry.getKey())) {
                entry.getValue().unsubscribe();
                entries.remove();
            }
        }
    }

    /**
     * The {@code /expose/sessions} payload: every session the client holds right now, read live so a
     * caller sees the values as they stand rather than as the last tick sampled them.
     */
    public JsonObject sessionsData() {
        return sessionsData(snapshots.get());
    }

    /**
     * The {@code /expose/values} payload: the change history above the caller's cursor, optionally
     * narrowed to one kind.
     */
    public JsonObject valuesData(@Nullable String kindId, long afterSeq, int limit) {
        return ring.page(kindId, afterSeq, limit);
    }

    /** How many sessions are currently tracked; a test reads it to pin the subscription lifecycle. */
    int trackedCount() {
        return tracked.size();
    }

    /**
     * Renders one session snapshot: per session its identity, where it stands, what it asks for and
     * holds, and — for every granted channel the client can still read — the value it carries now.
     *
     * <p>A channel the client cannot read contributes an explicit JSON null rather than being left
     * out, so the member list is a stable shape a caller can compare across polls.
     */
    static JsonObject sessionsData(List<ExposeSessionInfo> infos) {
        JsonArray sessions = new JsonArray();
        for (ExposeSessionInfo info : infos) {
            JsonObject session = new JsonObject();
            session.addProperty("kindId", info.kindId().toString());
            session.addProperty("locator", info.locator());
            session.addProperty("state", info.state());
            session.addProperty("generation", info.generation());
            session.add("wanted", names(info.wanted()));
            session.add("granted", names(info.granted()));
            JsonObject values = new JsonObject();
            for (Namespace channel : info.granted()) {
                values.add(channel.toString(), ExposeValueRing.jsonValue(readValue(info.session(), channel)));
            }
            session.add("values", values);
            sessions.add(session);
        }
        JsonObject data = new JsonObject();
        data.add("sessions", sessions);
        return data;
    }

    /** Subscribes to one newly seen session and starts tracking it. */
    private Tracked subscribe(ExposeSession session) {
        Tracked entry = new Tracked();
        entry.values = session.onValues(() -> sampleTracked(entry));
        tracked.put(session, entry);
        return entry;
    }

    /** Samples one session, recording a change entry for every channel whose value really moved. */
    private void sample(ExposeSessionInfo info, Tracked entry) {
        String kindId = info.kindId().toString();
        entry.samples.keySet().retainAll(info.granted());
        for (Namespace channel : info.granted()) {
            @Nullable
            Object value = readValue(info.session(), channel);
            @Nullable
            Sample previous = entry.samples.get(channel);
            if (previous != null && !Objects.equals(previous.value(), value)) {
                ring.record(tick, kindId, info.locator(), channel.toString(), previous.value(), value);
            }
            entry.samples.put(channel, new Sample(value));
        }
    }

    /** The {@code onValues} half of the pump: a frame was applied, so look at the session again. */
    private void sampleTracked(Tracked entry) {
        @Nullable
        ExposeSessionInfo info = entry.info;
        if (info != null) {
            sample(info, entry);
        }
    }

    /**
     * What one granted channel carries, or {@code null} when nothing can read it: a channel the
     * session merely asked for has no handle yet, and a channel no declaration registered — one that
     * only ever travelled as a binding — has no codec to read it with.
     */
    private static @Nullable Object readValue(ExposeSession session, Namespace channel) {
        @Nullable
        ExposeChannelSpec spec = ExposeChannelRegistry.get(channel);
        if (spec == null) {
            return null;
        }
        return switch (spec) {
            case ExposeChannel<?> plain -> session.value(plain);
            case ExposeLayerChannel<?, ?> layer -> session.value(layer);
        };
    }

    private static JsonArray names(List<Namespace> ids) {
        JsonArray names = new JsonArray();
        for (Namespace id : ids) {
            names.add(id.toString());
        }
        return names;
    }

    /** The client tick the pump stamps its entries with; {@code -1} while no level is loaded. */
    private static long currentTick() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft == null || minecraft.level == null ? -1L : minecraft.level.getGameTime();
    }

    /** One observed session: its info as of the last snapshot, and the last sample of each channel. */
    private static final class Tracked {

        private final Map<Namespace, Sample> samples = new LinkedHashMap<>();

        private volatile @Nullable ExposeSessionInfo info;

        private volatile @Nullable Subscription values;

        private void unsubscribe() {
            @Nullable
            Subscription subscription = values;
            if (subscription != null) {
                subscription.unsubscribe();
                values = null;
            }
        }
    }

    /** One sampled value; {@code null} is itself a sample, not an absence of one. */
    private record Sample(@Nullable Object value) {}
}
