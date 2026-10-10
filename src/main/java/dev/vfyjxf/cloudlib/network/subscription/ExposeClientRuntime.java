package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.data.expose.ExposeSubscription;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKind;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKindRegistry;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSession;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSubject;
import dev.vfyjxf.cloudlib.api.network.payload.ServerboundPayload;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.payload.ExposeOfferPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRevokePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeValuesPayload;
import dev.vfyjxf.cloudlib.util.Checks;
import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The client's bookkeeping for the subscriptions it holds: which subject each session is about, and
 * the way the three server-bound packets reach that session. A subject nobody asked about still gets
 * a session when the server offers it, because a server may push what it decides to: that mirror is
 * built from the offer alone, with the client's own channel registry supplying the codecs.
 * <p>
 * The runtime also carries the clock the retries spread over. A client that discarded a frame or lost
 * a channel asks again, but never more often than the backoff allows, so a server answering with
 * something unusable cannot pull a request out of the client for every packet it sends.
 */
@ApiStatus.Internal
public final class ExposeClientRuntime {

    private static final ExposeClientRuntime engine = new ExposeClientRuntime();

    private final Map<SubjectKey, RuntimeExposeSession> sessions = new LinkedHashMap<>();
    private final ExposeClientOutbox outbox;
    private final Supplier<RegistryAccess> registries;
    private long ticks;

    public ExposeClientRuntime() {
        this(ExposeClientOutbox.viaPacketDistributor(), ExposeClientRuntime::clientRegistries);
    }

    public ExposeClientRuntime(ExposeClientOutbox outbox, Supplier<RegistryAccess> registries) {
        this.outbox = Checks.checkNotNull(outbox, "outbox");
        this.registries = Checks.checkNotNull(registries, "registries");
    }

    /**
     * @return the runtime the engine drives
     */
    public static ExposeClientRuntime instance() {
        return engine;
    }

    /**
     * Forgets every session, which a client that left the world has no use for.
     */
    public static void reset() {
        engine.sessions.clear();
    }

    /**
     * @return the outbox this runtime sends through
     */
    public ExposeClientOutbox outbox() {
        return outbox;
    }

    /**
     * @param player  the client player
     * @param payload the offer
     */
    public void onOffer(Player player, ExposeOfferPayload payload) {
        Checks.checkNotNull(player, "player");
        Checks.checkNotNull(payload, "payload");
        @Nullable
        ExposeKind<?> kind = ExposeKindRegistry.get(payload.kindId());
        if (kind == null) return;
        onOffer(kind, payload, player.registryAccess());
    }

    /**
     * @param player  the client player
     * @param payload the values, one entry per subject
     */
    public void onValues(Player player, ExposeValuesPayload payload) {
        Checks.checkNotNull(player, "player");
        Checks.checkNotNull(payload, "payload");
        RegistryAccess registries = player.registryAccess();
        for (ExposeValuesPayload.Entry entry : payload.entries()) {
            @Nullable
            ExposeKind<?> kind = ExposeKindRegistry.get(entry.kindId());
            if (kind == null) continue;
            onValues(kind, entry, registries);
        }
    }

    /**
     * @param player  the client player
     * @param payload the revoke
     */
    public void onRevoke(Player player, ExposeRevokePayload payload) {
        Checks.checkNotNull(player, "player");
        Checks.checkNotNull(payload, "payload");
        @Nullable
        ExposeKind<?> kind = ExposeKindRegistry.get(payload.kindId());
        if (kind == null) return;
        onRevoke(kind, payload, player.registryAccess());
    }

    /**
     * Advances the retry clock and asks again for every session whose retry is due. A caller drives
     * this once per client tick.
     */
    public void tick() {
        ticks++;
        for (RuntimeExposeSession session : List.copyOf(sessions.values())) {
            session.tick(ticks);
        }
    }

    /**
     * @param subject the subject to subscribe to
     * @param <S>     the locator type of that subject's kind
     * @return the session of that subject, created when this client holds none
     */
    public <S> ExposeSession session(ExposeSubject<S> subject) {
        Checks.checkNotNull(subject, "subject");
        return sessionFor(subject);
    }

    /**
     * @param subject the subject to ask about
     * @param <S>     the locator type of that subject's kind
     * @return the session of that subject, or null when this client holds none
     */
    public <S> @Nullable ExposeSession sessionOrNull(ExposeSubject<S> subject) {
        Checks.checkNotNull(subject, "subject");
        return sessions.get(SubjectKey.of(subject));
    }

    /**
     * A read-only snapshot of every session this client currently holds, for the agent debug
     * surface's {@code /expose/sessions} route.
     * <p>
     * Observation only: reading it creates, drops and mutates nothing, and each {@link
     * ExposeSessionInfo} is a copy taken at that moment rather than a live view. It is meant for a
     * poller on the client thread and at most once per client tick — a session's state only moves when
     * a frame is applied or an ask goes out, so asking faster learns nothing new and nibbles at the
     * frame budget.
     *
     * @return one snapshot per held session, in the order this client created them
     */
    @ApiStatus.Internal
    public List<ExposeSessionInfo> sessionInfos() {
        List<ExposeSessionInfo> infos = new ArrayList<>(sessions.size());
        for (RuntimeExposeSession session : sessions.values()) {
            ExposeSubject<?> subject = session.subject();
            infos.add(
                new ExposeSessionInfo(
                    session,
                    subject.kind().id(),
                    String.valueOf(subject.locator()),
                    session.state().name(),
                    session.generation(),
                    session.wantedIds(),
                    session.grantedIds()
                )
            );
        }
        return List.copyOf(infos);
    }

    /**
     * One session as the agent debug surface sees it: the live session itself — so a caller can read
     * the values a channel carries through the public {@link ExposeSession} API — plus the few facts
     * that API does not carry, copied out at the moment of the read.
     * <p>
     * Nothing in the engine reads this back: it exists for introspection, and a stale copy can never
     * stand in for the session's own state.
     *
     * @param session    the live session, the thing {@link ExposeSession#value} reads
     * @param kindId     the kind this session's subject belongs to
     * @param locator    that subject's locator as {@code String.valueOf} renders it
     * @param state      the session's state name: idle, requested, served, refused or revoked
     * @param generation the generation the session's mirror was built under
     * @param wanted     the channel ids this session currently asks for
     * @param granted    the channel ids this session currently holds, in the order they were granted
     */
    public record ExposeSessionInfo(
        ExposeSession session,
        Namespace kindId,
        String locator,
        String state,
        int generation,
        List<Namespace> wanted,
        List<Namespace> granted
    ) {

        public ExposeSessionInfo {
            wanted = List.copyOf(wanted);
            granted = List.copyOf(granted);
        }
    }

    /**
     * Opens the served half of a scope: the bindings' channels become what this subject's session
     * asks for, and the handles that come back are that session's mirror handles.
     *
     * @param subject  the subject the scope attached to
     * @param bindings exactly the served channels of the scope, and no others
     * @return the open subscription, released by {@link ExposeSubscription#close()}
     */
    public ExposeSubscription subscribe(ExposeSubject<?> subject, List<ExposeBinding<?>> bindings) {
        Checks.checkNotNull(subject, "subject");
        Checks.checkNotNull(bindings, "bindings");
        return sessionFor(subject).open(bindings);
    }

    void deliver(ServerboundPayload payload) {
        outbox.send(payload);
    }

    void forget(ExposeSubject<?> subject) {
        sessions.remove(SubjectKey.of(subject));
    }

    long ticks() {
        return ticks;
    }

    byte[] encode(ExposeSubject<?> subject) {
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(
            Unpooled.buffer(),
            registries.get(),
            ConnectionType.OTHER
        );
        encodeLocator(subject, buffer);
        byte[] bytes = new byte[buffer.readableBytes()];
        buffer.readBytes(bytes);
        return bytes;
    }

    private <S> void encodeLocator(ExposeSubject<S> subject, RegistryFriendlyByteBuf buffer) {
        subject.kind().locatorCodec().encode(buffer, subject.locator());
    }

    private <S> void onOffer(ExposeKind<S> kind, ExposeOfferPayload payload, RegistryAccess registries) {
        ExposeSubject<S> subject = subjectOf(kind, payload.locator(), registries);
        @Nullable
        RuntimeExposeSession session = sessions.get(SubjectKey.of(subject));
        if (session != null) {
            session.onOffer(payload);
        } else if (payload.requestId() == RuntimeExposeSession.noRequestId) {
            sessionFor(subject).onOffer(payload);
        }
    }

    private <S> void onValues(ExposeKind<S> kind, ExposeValuesPayload.Entry entry, RegistryAccess registries) {
        @Nullable
        RuntimeExposeSession session = sessions.get(SubjectKey.of(subjectOf(kind, entry.locator(), registries)));
        if (session != null) session.onValues(entry.generation(), entry.frame(), registries);
    }

    private <S> void onRevoke(ExposeKind<S> kind, ExposeRevokePayload payload, RegistryAccess registries) {
        @Nullable
        RuntimeExposeSession session = sessions.get(SubjectKey.of(subjectOf(kind, payload.locator(), registries)));
        if (session != null) session.onRevoke(payload.generation(), payload.ids());
    }

    private <S> ExposeSubject<S> subjectOf(ExposeKind<S> kind, byte[] locator, RegistryAccess registries) {
        return ExposeSubject.of(kind, decode(kind, locator, registries));
    }

    private static <S> S decode(ExposeKind<S> kind, byte[] locator, RegistryAccess registries) {
        return kind.locatorCodec().decode(buffer(locator, registries));
    }

    private static RegistryFriendlyByteBuf buffer(byte[] bytes, RegistryAccess registries) {
        return new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(bytes), registries, ConnectionType.OTHER);
    }

    private static RegistryAccess clientRegistries() {
        @Nullable
        ClientLevel level = Minecraft.getInstance().level;
        return level == null ? RegistryAccess.EMPTY : level.registryAccess();
    }

    private <S> RuntimeExposeSession sessionFor(ExposeSubject<S> subject) {
        SubjectKey key = SubjectKey.of(subject);
        @Nullable
        RuntimeExposeSession session = sessions.get(key);
        if (session == null) {
            session = new RuntimeExposeSession(this, subject);
            sessions.put(key, session);
        }
        return session;
    }

    private record SubjectKey(Namespace kind, Object locator) {

        static SubjectKey of(ExposeSubject<?> subject) {
            return new SubjectKey(subject.kind().id(), subject.locator());
        }
    }
}
