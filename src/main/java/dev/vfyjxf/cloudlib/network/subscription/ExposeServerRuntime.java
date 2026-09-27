package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.data.snapshot.Snapshot;
import dev.vfyjxf.cloudlib.api.network.expose.Expose;
import dev.vfyjxf.cloudlib.api.network.expose.ExposeCommon;
import dev.vfyjxf.cloudlib.api.network.expose.ExposeFrame;
import dev.vfyjxf.cloudlib.api.network.expose.ExposeTable;
import dev.vfyjxf.cloudlib.api.network.expose.LayerExpose;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeChannelBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeHost;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKind;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKindRegistry;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeLayerBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeOffer;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeServer;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSubject;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeView;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeViewers;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.payload.ExposeOfferPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeReleasePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRequestPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRevokePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeValuesPayload;
import dev.vfyjxf.cloudlib.util.Checks;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The server's bookkeeping for the subscriptions it serves: which host answers for which subject,
 * what each viewer was granted, the table its frames are written from, and the generation that table
 * belongs to. A viewer's granted channels live in a table derived from the host's sources, so two
 * viewers of one host each compute their own delta from the same value and neither flush consumes
 * the other's change.
 */
@ApiStatus.Internal
public final class ExposeServerRuntime implements ExposeServer {

    private static final ExposeServerRuntime engine = new ExposeServerRuntime();
    private static final int noRequestId = 0;
    private static final int noGeneration = 0;

    private final Map<SubjectKey, HostEntry> hosts = new LinkedHashMap<>();
    private final ExposeOutbox outbox;

    public ExposeServerRuntime() {
        this(ExposeOutbox.viaPacketDistributor());
    }

    public ExposeServerRuntime(ExposeOutbox outbox) {
        this.outbox = Checks.checkNotNull(outbox, "outbox");
    }

    /**
     * @return the runtime the engine drives
     */
    public static ExposeServerRuntime instance() {
        return engine;
    }

    /**
     * Forgets every subject and viewer, which a server that stopped has no use for.
     */
    public static void reset() {
        engine.hosts.clear();
    }

    /**
     * @return the outbox this runtime sends through
     */
    public ExposeOutbox outbox() {
        return outbox;
    }

    /**
     * Declares a host for the server-initiative path. Its channels can then be pushed to the players
     * in its level without any of them asking, and it is closed when the host is gone.
     *
     * @param host the host to serve
     */
    public void serve(ExposeLocatedHost host) {
        Checks.checkNotNull(host, "host");
        ExposeSubject<?> subject = host.subject();
        SubjectKey key = SubjectKey.of(subject);
        @Nullable
        HostEntry replaced = hosts.get(key);
        if (replaced != null) drop(replaced, ExposeRevokePayload.Reason.replaced);
        byte[] locator = encode(subject, host.level().registryAccess());
        hosts.put(key, open(key, subject, host, locator, new Site(host.level(), host.anchor()), true));
    }

    /**
     * Serves one tick of a level: registers the viewers a host may be pushed to, takes away the
     * channels whose gate stopped holding, and sends each player at most one packet of the values
     * that are due.
     *
     * @param level the level whose hosts and viewers to serve
     */
    public void tick(ServerLevel level) {
        Checks.checkNotNull(level, "level");
        long tick = level.getGameTime();
        Map<ServerPlayer, List<ExposeValuesPayload.Entry>> pending = new LinkedHashMap<>();
        List<HostEntry> gone = new ArrayList<>();
        for (HostEntry entry : List.copyOf(hosts.values())) {
            if (entry.level != level) continue;
            if (!entry.host.alive()) {
                gone.add(entry);
                continue;
            }
            if (entry.explicit) registerEager(entry, level);
            for (ViewerEntry viewer : List.copyOf(entry.viewers.values())) {
                ExposeView view = view(entry, viewer.player);
                revokeFailedGates(entry, viewer, view);
                collect(entry, viewer, view, tick, pending);
            }
        }
        for (HostEntry entry : gone) drop(entry, ExposeRevokePayload.Reason.unloaded);
        for (Map.Entry<ServerPlayer, List<ExposeValuesPayload.Entry>> batch : pending.entrySet()) {
            outbox.send(batch.getKey(), new ExposeValuesPayload(batch.getValue()));
        }
    }

    /**
     * @param player  the requesting player
     * @param payload the request
     */
    public void onRequest(ServerPlayer player, ExposeRequestPayload payload) {
        Checks.checkNotNull(player, "player");
        Checks.checkNotNull(payload, "payload");
        @Nullable
        ExposeKind<?> kind = ExposeKindRegistry.get(payload.kindId());
        if (kind == null) {
            outbox.send(
                player,
                new ExposeOfferPayload(
                    payload.kindId(),
                    payload.locator(),
                    payload.requestId(),
                    noGeneration,
                    unknownOffers(payload.wanted())
                )
            );
            return;
        }
        resolve(kind, player, payload.locator(), payload.requestId(), payload.wanted());
    }

    /**
     * @param player  the releasing player
     * @param payload the release
     */
    public void onRelease(ServerPlayer player, ExposeReleasePayload payload) {
        Checks.checkNotNull(player, "player");
        Checks.checkNotNull(payload, "payload");
        @Nullable
        ExposeKind<?> kind = ExposeKindRegistry.get(payload.kindId());
        if (kind != null) release(kind, player, payload.locator());
    }

    /**
     * @param player the player who left
     */
    public void onLogout(ServerPlayer player) {
        Checks.checkNotNull(player, "player");
        for (HostEntry entry : List.copyOf(hosts.values())) {
            if (entry.viewers.remove(player.getUUID()) != null) prune(entry);
        }
    }

    /**
     * @param player the player who changed dimension
     */
    public void onDimensionChange(ServerPlayer player) {
        Checks.checkNotNull(player, "player");
        for (HostEntry entry : List.copyOf(hosts.values())) {
            @Nullable
            ViewerEntry viewer = entry.viewers.get(player.getUUID());
            if (viewer == null) continue;
            revokeAll(entry, viewer, ExposeRevokePayload.Reason.unloaded);
            entry.viewers.remove(player.getUUID());
            prune(entry);
        }
    }

    @Override
    public void grant(ExposeSubject<?> subject, ServerPlayer viewer) {
        grantSubject(subject, viewer);
    }

    @Override
    public void revoke(ExposeSubject<?> subject, ServerPlayer viewer, Set<Namespace> ids) {
        Checks.checkNotNull(subject, "subject");
        Checks.checkNotNull(viewer, "viewer");
        Checks.checkNotNull(ids, "ids");
        @Nullable
        HostEntry entry = hosts.get(SubjectKey.of(subject));
        if (entry == null) return;
        @Nullable
        ViewerEntry viewerEntry = entry.viewers.get(viewer.getUUID());
        if (viewerEntry == null) return;
        revoke(entry, viewerEntry, List.copyOf(ids), ExposeRevokePayload.Reason.gateFailed);
    }

    @Override
    public void refresh(ExposeSubject<?> subject) {
        Checks.checkNotNull(subject, "subject");
        @Nullable
        HostEntry entry = hosts.get(SubjectKey.of(subject));
        if (entry == null) return;
        for (ViewerEntry viewer : List.copyOf(entry.viewers.values())) {
            viewer.generation++;
            sendFull(entry, viewer);
        }
    }

    @Override
    public boolean watched(ExposeSubject<?> subject, ServerPlayer viewer) {
        Checks.checkNotNull(subject, "subject");
        Checks.checkNotNull(viewer, "viewer");
        @Nullable
        HostEntry entry = hosts.get(SubjectKey.of(subject));
        if (entry == null) return false;
        @Nullable
        ViewerEntry viewerEntry = entry.viewers.get(viewer.getUUID());
        return viewerEntry != null && !viewerEntry.granted.isEmpty();
    }

    @Override
    public void close(ExposeSubject<?> subject) {
        Checks.checkNotNull(subject, "subject");
        @Nullable
        HostEntry entry = hosts.get(SubjectKey.of(subject));
        if (entry != null) drop(entry, ExposeRevokePayload.Reason.unloaded);
    }

    private <S> void grantSubject(ExposeSubject<S> subject, ServerPlayer viewer) {
        Checks.checkNotNull(subject, "subject");
        Checks.checkNotNull(viewer, "viewer");
        SubjectKey key = SubjectKey.of(subject);
        @Nullable
        HostEntry entry = hosts.get(key);
        if (entry == null) {
            @Nullable
            ExposeHost host = subject.kind().resolver().resolve(viewer, subject.locator());
            if (host == null || !host.alive()) return;
            entry = open(key, subject, host, encode(subject, viewer.registryAccess()), siteOf(host, viewer), false);
            hosts.put(key, entry);
        }
        ask(entry, viewer, noRequestId, catalogIds(entry));
    }

    private void resolve(
        ExposeKind<?> kind,
        ServerPlayer player,
        byte[] locator,
        int requestId,
        List<Namespace> wanted
    ) {
        resolveTyped(kind, player, locator, requestId, wanted);
    }

    private <S> void resolveTyped(
        ExposeKind<S> kind,
        ServerPlayer player,
        byte[] locator,
        int requestId,
        List<Namespace> wanted
    ) {
        S value = decode(kind, locator, player);
        ExposeSubject<S> subject = ExposeSubject.of(kind, value);
        SubjectKey key = SubjectKey.of(subject);
        @Nullable
        ExposeHost host = kind.resolver().resolve(player, value);
        if (host == null) {
            forgetViewer(key, player);
            unknown(player, kind, locator, requestId, wanted);
            return;
        }
        if (!host.alive()) {
            @Nullable
            HostEntry dead = hosts.get(key);
            if (dead != null) drop(dead, ExposeRevokePayload.Reason.unloaded);
            unknown(player, kind, locator, requestId, wanted);
            return;
        }
        @Nullable
        HostEntry entry = hosts.get(key);
        if (entry == null) {
            entry = open(key, subject, host, locator, siteOf(host, player), false);
            hosts.put(key, entry);
        }
        ask(entry, player, requestId, distinct(wanted));
    }

    private void release(ExposeKind<?> kind, ServerPlayer player, byte[] locator) {
        releaseTyped(kind, player, locator);
    }

    private <S> void releaseTyped(ExposeKind<S> kind, ServerPlayer player, byte[] locator) {
        SubjectKey key = SubjectKey.of(ExposeSubject.of(kind, decode(kind, locator, player)));
        @Nullable
        HostEntry entry = hosts.get(key);
        if (entry == null) return;
        entry.viewers.remove(player.getUUID());
        prune(entry);
    }

    private void unknown(
        ServerPlayer player,
        ExposeKind<?> kind,
        byte[] locator,
        int requestId,
        List<Namespace> wanted
    ) {
        outbox.send(player, new ExposeOfferPayload(kind.id(), locator, requestId, noGeneration, unknownOffers(wanted)));
    }

    private void ask(HostEntry entry, ServerPlayer player, int requestId, List<Namespace> wanted) {
        ViewerEntry viewer = entry.viewers.computeIfAbsent(player.getUUID(), id -> new ViewerEntry(player));
        Decision decision = decide(entry, viewer, wanted, view(entry, player), player);
        viewer.wanted.clear();
        viewer.wanted.addAll(wanted);
        if (!List.copyOf(viewer.granted.entrySet()).equals(List.copyOf(decision.granted.entrySet()))) {
            viewer.generation++;
            viewer.granted.clear();
            viewer.granted.putAll(decision.granted);
            viewer.table = derive(entry, viewer.granted);
        }
        outbox.send(
            player,
            new ExposeOfferPayload(entry.kindId, entry.locator, requestId, viewer.generation, decision.offers)
        );
        sendFull(entry, viewer);
    }

    private Decision decide(
        HostEntry entry,
        ViewerEntry viewer,
        List<Namespace> wanted,
        ExposeView view,
        ServerPlayer player
    ) {
        Map<Namespace, Integer> previous = viewer.granted;
        int next = 0;
        for (Integer index : previous.values()) {
            next = Math.max(next, index + 1);
        }
        Map<Integer, Namespace> assigned = new TreeMap<>();
        List<ExposeOffer> offers = new ArrayList<>(wanted.size());
        for (Namespace id : wanted) {
            @Nullable
            ExposeBinding<?> binding = entry.host.catalog().get(id);
            if (binding == null) {
                offers.add(ExposeOffer.unknown(id));
                continue;
            }
            if (!binding.gate().allows(view, player)) {
                offers.add(ExposeOffer.refused(id));
                continue;
            }
            @Nullable
            Integer previousIndex = previous.get(id);
            int index = previousIndex == null ? next++ : previousIndex;
            assigned.put(index, id);
            offers.add(ExposeOffer.granted(id, index));
        }
        Map<Namespace, Integer> granted = new LinkedHashMap<>();
        for (Map.Entry<Integer, Namespace> entryOfIndex : assigned.entrySet()) {
            granted.put(entryOfIndex.getValue(), entryOfIndex.getKey());
        }
        return new Decision(List.copyOf(offers), granted);
    }

    private void registerEager(HostEntry entry, ServerLevel level) {
        for (ServerPlayer player : ExposeViewers.sameDimension(level)) {
            if (entry.viewers.containsKey(player.getUUID())) continue;
            ExposeView view = view(entry, player);
            List<Namespace> wanted = new ArrayList<>();
            for (ExposeBinding<?> binding : entry.bindings) {
                if (!binding.gate().allows(view, player)) continue;
                if (!binding.delivery().due(view, false)) continue;
                wanted.add(binding.channel().id());
            }
            if (!wanted.isEmpty()) ask(entry, player, noRequestId, List.copyOf(wanted));
        }
    }

    private void revokeFailedGates(HostEntry entry, ViewerEntry viewer, ExposeView view) {
        List<Namespace> failed = new ArrayList<>();
        for (Namespace id : List.copyOf(viewer.granted.keySet())) {
            @Nullable
            ExposeBinding<?> binding = entry.host.catalog().get(id);
            if (binding == null || !binding.gate().allows(view, viewer.player)) failed.add(id);
        }
        revoke(entry, viewer, failed, ExposeRevokePayload.Reason.gateFailed);
    }

    private void collect(
        HostEntry entry,
        ViewerEntry viewer,
        ExposeView view,
        long tick,
        Map<ServerPlayer, List<ExposeValuesPayload.Entry>> pending
    ) {
        if (viewer.lastSendTick == tick) return;
        ExposeTable due = new ExposeTable();
        for (Map.Entry<Namespace, Integer> granted : viewer.granted.entrySet()) {
            @Nullable
            ExposeCommon pendingValue = viewer.table.get((short) (int) granted.getValue());
            if (pendingValue == null || !pendingValue.changed()) continue;
            @Nullable
            ExposeBinding<?> binding = entry.host.catalog().get(granted.getKey());
            if (binding == null || !binding.delivery().due(view, viewer.wanted.contains(granted.getKey()))) continue;
            due.registerExpose(pendingValue);
        }
        if (!due.hasExpose()) return;
        byte[] frame = writeBytes(buffer -> new ExposeFrame(due).writeChanges(buffer), viewer.player.registryAccess());
        viewer.lastSendTick = tick;
        pending.computeIfAbsent(viewer.player, player -> new ArrayList<>())
                .add(new ExposeValuesPayload.Entry(entry.kindId, entry.locator, viewer.generation, frame));
    }

    private void sendFull(HostEntry entry, ViewerEntry viewer) {
        if (viewer.granted.isEmpty()) return;
        byte[] frame = writeBytes(
            buffer -> new ExposeFrame(viewer.table).writeFull(buffer, false),
            viewer.player.registryAccess()
        );
        outbox.send(
            viewer.player,
            new ExposeValuesPayload(
                List.of(new ExposeValuesPayload.Entry(entry.kindId, entry.locator, viewer.generation, frame))
            )
        );
    }

    private void revokeAll(HostEntry entry, ViewerEntry viewer, ExposeRevokePayload.Reason reason) {
        revoke(entry, viewer, List.copyOf(viewer.granted.keySet()), reason);
    }

    private void revoke(HostEntry entry, ViewerEntry viewer, List<Namespace> ids, ExposeRevokePayload.Reason reason) {
        if (ids.isEmpty()) return;
        List<Namespace> revoked = new ArrayList<>(ids.size());
        for (Namespace id : ids) {
            @Nullable
            Integer index = viewer.granted.remove(id);
            if (index == null) continue;
            viewer.table.remove((short) (int) index);
            revoked.add(id);
        }
        if (revoked.isEmpty()) return;
        viewer.generation++;
        outbox.send(
            viewer.player,
            new ExposeRevokePayload(entry.kindId, entry.locator, viewer.generation, List.copyOf(revoked), reason)
        );
    }

    private void forgetViewer(SubjectKey key, ServerPlayer player) {
        @Nullable
        HostEntry entry = hosts.get(key);
        if (entry == null) return;
        @Nullable
        ViewerEntry viewer = entry.viewers.get(player.getUUID());
        if (viewer == null) return;
        revokeAll(entry, viewer, ExposeRevokePayload.Reason.unloaded);
        entry.viewers.remove(player.getUUID());
        prune(entry);
    }

    private void drop(HostEntry entry, ExposeRevokePayload.Reason reason) {
        hosts.remove(entry.key, entry);
        for (ViewerEntry viewer : List.copyOf(entry.viewers.values())) {
            revokeAll(entry, viewer, reason);
        }
        entry.viewers.clear();
    }

    private void prune(HostEntry entry) {
        if (!entry.explicit && entry.viewers.isEmpty()) hosts.remove(entry.key, entry);
    }

    private static HostEntry open(
        SubjectKey key,
        ExposeSubject<?> subject,
        ExposeHost host,
        byte[] locator,
        Site site,
        boolean explicit
    ) {
        ExposeTable sources = new ExposeTable();
        Map<Namespace, ExposeCommon> sourceByChannel = new LinkedHashMap<>();
        for (ExposeBinding<?> binding : host.catalog().bindings()) {
            sourceByChannel.put(binding.channel().id(), source(sources, sources.nextId(), binding));
        }
        return new HostEntry(
            key,
            subject.kind().id(),
            host,
            locator,
            site.level(),
            site.anchor(),
            host.catalog().bindings(),
            sources,
            sourceByChannel,
            explicit,
            new LinkedHashMap<>()
        );
    }

    private static <T> ExposeCommon source(ExposeTable table, short id, ExposeChannelBinding<T> binding) {
        Expose<T> expose = Expose.create(
            binding.channel().id().toString(),
            id,
            Snapshot.noneOf(),
            binding.value(),
            binding.channel().codec()
        );
        return table.registerExpose(expose);
    }

    private static <T, E> ExposeCommon source(ExposeTable table, short id, ExposeLayerBinding<T, E> binding) {
        LayerExpose<E> expose = LayerExpose.create(
            binding.channel().id().toString(),
            id,
            Snapshot.noneOf(),
            binding.value(),
            binding.channel().codec()
        );
        return table.registerExpose(expose);
    }

    private static ExposeCommon source(ExposeTable table, short id, ExposeBinding<?> binding) {
        return switch (binding) {
            case ExposeChannelBinding<?> plain -> source(table, id, plain);
            case ExposeLayerBinding<?, ?> layer -> source(table, id, layer);
        };
    }

    private static ExposeTable derive(HostEntry entry, Map<Namespace, Integer> granted) {
        List<ExposeCommon> sources = new ArrayList<>(granted.size());
        short[] ids = new short[granted.size()];
        int position = 0;
        for (Map.Entry<Namespace, Integer> assignment : granted.entrySet()) {
            @Nullable
            ExposeCommon source = entry.sourceByChannel.get(assignment.getKey());
            if (source == null) continue;
            sources.add(source);
            ids[position] = (short) (int) assignment.getValue();
            position++;
        }
        return entry.sources.subTable(sources, index -> ids[index]);
    }

    private static List<Namespace> catalogIds(HostEntry entry) {
        List<Namespace> ids = new ArrayList<>(entry.bindings.size());
        for (ExposeBinding<?> binding : entry.bindings) {
            ids.add(binding.channel().id());
        }
        return List.copyOf(ids);
    }

    private static List<Namespace> distinct(List<Namespace> wanted) {
        return List.copyOf(new LinkedHashSet<>(wanted));
    }

    private static List<ExposeOffer> unknownOffers(List<Namespace> wanted) {
        List<ExposeOffer> offers = new ArrayList<>();
        for (Namespace id : distinct(wanted)) {
            offers.add(ExposeOffer.unknown(id));
        }
        return List.copyOf(offers);
    }

    private static ExposeView view(HostEntry entry, ServerPlayer player) {
        return new ServerView(player, entry.level, entry.anchor);
    }

    private static Site siteOf(ExposeHost host, ServerPlayer viewer) {
        if (host instanceof ExposeLocatedHost located) return new Site(located.level(), located.anchor());
        return new Site(viewer.serverLevel(), viewer.position());
    }

    private static <S> byte[] encode(ExposeSubject<S> subject, RegistryAccess registries) {
        return writeBytes(buffer -> subject.kind().locatorCodec().encode(buffer, subject.locator()), registries);
    }

    private static <S> S decode(ExposeKind<S> kind, byte[] locator, ServerPlayer player) {
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(
            Unpooled.wrappedBuffer(locator),
            player.registryAccess(),
            ConnectionType.OTHER
        );
        return kind.locatorCodec().decode(buffer);
    }

    private static byte[] writeBytes(Consumer<RegistryFriendlyByteBuf> writer, RegistryAccess registries) {
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(
            Unpooled.buffer(),
            registries,
            ConnectionType.OTHER
        );
        writer.accept(buffer);
        byte[] bytes = new byte[buffer.readableBytes()];
        buffer.readBytes(bytes);
        return bytes;
    }

    private record SubjectKey(Namespace kind, Object locator) {

        static SubjectKey of(ExposeSubject<?> subject) {
            return new SubjectKey(subject.kind().id(), subject.locator());
        }
    }

    private record Site(ServerLevel level, Vec3 anchor) {}

    private record Decision(List<ExposeOffer> offers, Map<Namespace, Integer> granted) {}

    private record ServerView(ServerPlayer viewer, ServerLevel level, Vec3 anchor) implements ExposeView {}

    private record HostEntry(
        SubjectKey key,
        Namespace kindId,
        ExposeHost host,
        byte[] locator,
        ServerLevel level,
        Vec3 anchor,
        List<ExposeBinding<?>> bindings,
        ExposeTable sources,
        Map<Namespace, ExposeCommon> sourceByChannel,
        boolean explicit,
        Map<UUID, ViewerEntry> viewers
    ) {}

    private static final class ViewerEntry {
        private final ServerPlayer player;
        private final Set<Namespace> wanted = new LinkedHashSet<>();
        private final Map<Namespace, Integer> granted = new LinkedHashMap<>();
        private ExposeTable table = new ExposeTable();
        private int generation;
        private long lastSendTick = Long.MIN_VALUE;

        private ViewerEntry(ServerPlayer player) {
            this.player = player;
        }
    }
}
