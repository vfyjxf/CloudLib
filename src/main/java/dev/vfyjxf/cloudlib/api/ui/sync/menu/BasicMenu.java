package dev.vfyjxf.cloudlib.api.ui.sync.menu;

import dev.vfyjxf.cloudlib.Constants;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeSubscription;
import dev.vfyjxf.cloudlib.api.data.handle.DiffHandle;
import dev.vfyjxf.cloudlib.api.data.handle.Handle;
import dev.vfyjxf.cloudlib.api.data.snapshot.DiffObservable;
import dev.vfyjxf.cloudlib.api.data.snapshot.Snapshot;
import dev.vfyjxf.cloudlib.api.event.EventChannel;
import dev.vfyjxf.cloudlib.api.event.EventHandler;
import dev.vfyjxf.cloudlib.api.network.FlowDecoder;
import dev.vfyjxf.cloudlib.api.network.FlowEncoder;
import dev.vfyjxf.cloudlib.api.network.FlowHandler;
import dev.vfyjxf.cloudlib.api.network.UnaryFlowHandler;
import dev.vfyjxf.cloudlib.api.network.expose.DiffLayerExpose;
import dev.vfyjxf.cloudlib.api.network.expose.DiffReverseLayerExpose;
import dev.vfyjxf.cloudlib.api.network.expose.Expose;
import dev.vfyjxf.cloudlib.api.network.expose.ExposeManagement;
import dev.vfyjxf.cloudlib.api.network.expose.LayerExpose;
import dev.vfyjxf.cloudlib.api.network.expose.ReversedOnly;
import dev.vfyjxf.cloudlib.api.network.expose.UnaryReversed;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeCatalog;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeChannelBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeDeliveries;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeDelivery;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeGate;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeGates;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeHost;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeHostSupplier;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKinds;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSubject;
import dev.vfyjxf.cloudlib.api.network.payload.ClientboundPayload;
import dev.vfyjxf.cloudlib.api.network.payload.ServerboundPayload;
import dev.vfyjxf.cloudlib.api.ui.event.MenuEvent;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.CloudlibPayloads;
import dev.vfyjxf.cloudlib.network.payload.MenuDataReversedPacket;
import dev.vfyjxf.cloudlib.network.subscription.ExposeClientRuntime;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * AN extension version of {@link AbstractContainerMenu} ,
 * which provider more convenient way to manage menu and its screen binding.
 * <p>
 * <b>submodules :</b>
 * <ul>
 *     <li> {@link Expose} - a structural way to define what data should be synchronized and how client send data to server.</li>
 * </ul>
 * <p>
 * The menu is also the subscription host of its own container id: every plain expose it registers is
 * one channel of the {@code menu} subject, named after that expose in this library's namespace, so a
 * screen derives the ids its menu declares without the server having to send them. A menu is a single
 * viewer's subject — the viewer is always {@link #player} — with no place in the world, so its
 * channels are held to no gate and sent once that viewer asks for them. Opening a menu therefore
 * pushes nothing: a value reaches the client because the screen asked, and a menu the viewer closed
 * takes its channels away. The client half is {@link #requestFromServer()}, driven once per tick by
 * {@code BasicMenuScreen#containerTick}; the client-to-server direction is untouched and still travels
 * through {@code MenuDataReversedPacket}.
 * <p>
 * The layer and difference exposes a menu registers are not host channels, since a channel carries
 * one value with one codec and a layer expose carries two shapes: they stay entries of
 * {@link #exposeManagement} that nothing of this library sends any more.
 *
 * @param <P> the data provider type
 * @see MenuInfo
 * @see Expose
 * @see LayerExpose
 * @see ReversedOnly
 */
public abstract class BasicMenu<P> extends AbstractContainerMenu
        implements
            EventHandler<MenuEvent>,
            ExposeHostSupplier {

    private static final ExposeGate hostGate = ExposeGates.always();
    private static final ExposeDelivery hostDelivery = ExposeDeliveries.onRequest();

    protected final Level level;
    protected final Player player;
    protected final Inventory playerInventory;
    protected final P provider;
    protected final EventChannel<MenuEvent> eventChannel = EventChannel.create(this);
    protected final ExposeManagement exposeManagement = new ExposeManagement();

    private final Map<String, Relay<?>> relays = new LinkedHashMap<>();
    private final ExposeHost host = new Host();
    private @Nullable ExposeCatalog catalog;
    private @Nullable ExposeSubscription subscription;

    protected BasicMenu(MenuType<?> menuType, int containerId, P holder, Inventory inventory) {
        super(menuType, containerId);
        this.provider = holder;
        this.playerInventory = inventory;
        this.player = inventory.player;
        this.level = player.level();
    }

    // region subscription host

    @Override
    public final ExposeHost host() {
        return host;
    }

    /**
     * @param name the name an expose was registered under
     * @return the channel that expose is served as, or null when nothing carries that name
     */
    public @Nullable ExposeChannel<?> channel(String name) {
        @Nullable
        Relay<?> relay = relays.get(name);
        return relay == null ? null : relay.channel();
    }

    /**
     * Asks the server for this menu's channels. The client half of the handshake: the request names
     * every channel the menu declares, the offer that answers it fixes each granted channel's index,
     * and the values then arrive in the expose that registered that channel. Asking twice sends
     * nothing the second time, and nothing is served before the first ask. Called by the screen on
     * each tick; a menu with no expose at all asks for nothing.
     */
    public void requestFromServer() {
        if (subscription != null || relays.isEmpty()) return;
        ExposeSubscription opened = clientRuntime().subscribe(subject(), bindings());
        subscription = opened;
        for (Relay<?> relay : relays.values()) relay.attach(opened);
    }

    /**
     * Gives this menu's subscription up: the server stops sending its channels to this client and
     * forgets the record. A menu the player closed releases on its own; this is for a screen that
     * tears itself down while the menu is still open.
     */
    public void releaseFromServer() {
        @Nullable
        ExposeSubscription opened = subscription;
        if (opened == null) return;
        subscription = null;
        opened.close();
    }

    /**
     * @return the client runtime this menu's subscription is opened through, the engine's unless a
     *         test drives a runtime of its own
     */
    protected ExposeClientRuntime clientRuntime() {
        return ExposeClientRuntime.instance();
    }

    private <T> void serve(String name, Expose<T> expose, UnaryFlowHandler<T> codec) {
        ExposeChannel<T> channel = ExposeChannel.of(Namespace.of(Constants.namespace, name), codec);
        ExposeChannelBinding<T> binding = new ExposeChannelBinding<>(channel, expose::current, hostGate, hostDelivery);
        relays.put(name, new Relay<>(channel, expose, binding));
        catalog = null;
    }

    private List<ExposeChannelBinding<?>> bindings() {
        List<ExposeChannelBinding<?>> declared = new ArrayList<>(relays.size());
        for (Relay<?> relay : relays.values()) declared.add(relay.binding());
        return List.copyOf(declared);
    }

    private static <T> UnaryFlowHandler<T> bridge(FlowEncoder<T> encoder, FlowDecoder<T> decoder) {
        return new UnaryFlowHandler<>() {
            @Override
            public void encode(RegistryFriendlyByteBuf buffer, T value) {
                encoder.encode(buffer, value);
            }

            @Override
            public T decode(RegistryFriendlyByteBuf buffer) {
                return decoder.decode(buffer);
            }
        };
    }

    private ExposeSubject<?> subject() {
        return ExposeSubject.of(ExposeKinds.menu(), containerId);
    }

    // endregion

    // region structure

    public void init() {
        exposeManagement.forceUpdateSnapshotState();
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        releaseFromServer();
    }

    // endregion

    // region utils

    protected RegistryAccess registryAccess() {
        return player.level().registryAccess();
    }

    // endregion

    // region expose factories

    // region basic expose

    protected <T> Expose<T> expose(
        String name,
        Snapshot<T> snapshot,
        Function<P, T> valueSupplier,
        FlowEncoder<T> encoder,
        FlowDecoder<T> decoder
    ) {
        Expose<T> expose = exposeManagement.registerExpose(
            Expose.create(
                name,
                exposeManagement.nextId(),
                snapshot,
                () -> valueSupplier.apply(provider),
                encoder,
                decoder
            )
        );
        serve(name, expose, bridge(encoder, decoder));
        return expose;
    }

    protected <T> Expose<T> expose(
        String name,
        Snapshot<T> snapshot,
        Function<P, T> valueSupplier,
        UnaryFlowHandler<T> exposeCodec
    ) {
        Expose<T> expose = exposeManagement.registerExpose(
            Expose.create(name, exposeManagement.nextId(), snapshot, () -> valueSupplier.apply(provider), exposeCodec)
        );
        serve(name, expose, exposeCodec);
        return expose;
    }

    // region handle expose

    protected <T> Expose<T> expose(String name, Handle<T> handle, UnaryFlowHandler<T> exposeCodec) {
        Expose<T> expose = exposeManagement
                .registerExpose(Expose.create(name, exposeManagement.nextId(), handle, exposeCodec));
        serve(name, expose, exposeCodec);
        return expose;
    }

    protected <T> Expose<T> expose(String name, Handle<T> handle, FlowEncoder<T> encoder, FlowDecoder<T> decoder) {
        Expose<T> expose = exposeManagement
                .registerExpose(Expose.create(name, exposeManagement.nextId(), handle, encoder, decoder));
        serve(name, expose, bridge(encoder, decoder));
        return expose;
    }

    // endregion

    protected <T, E> LayerExpose<E> layerExpose(
        String name,
        Snapshot<T> snapshot,
        Function<P, T> valueSupplier,
        FlowEncoder<T> encoder,
        FlowDecoder<E> decoder
    ) {
        return exposeManagement.registerExpose(
            LayerExpose.create(
                name,
                exposeManagement.nextId(),
                snapshot,
                () -> valueSupplier.apply(provider),
                encoder,
                decoder
            )
        );
    }

    protected <T, E> LayerExpose<E> layerExpose(
        String name,
        Snapshot<T> snapshot,
        Function<P, T> valueSupplier,
        FlowHandler<T, E> codec
    ) {
        return exposeManagement.registerExpose(
            LayerExpose.create(name, exposeManagement.nextId(), snapshot, () -> valueSupplier.apply(provider), codec)
        );
    }

    protected <T, E> LayerExpose<E> layerExpose(String name, Handle<T> handle, FlowHandler<T, E> codec) {
        return exposeManagement.registerExpose(LayerExpose.create(name, exposeManagement.nextId(), handle, codec));
    }

    // region reversed expose

    protected <S, R> ReversedOnly<S, R> reversedOnly(
        String name,
        FlowEncoder<S> reversedEncoder,
        FlowDecoder<R> reversedDecoder
    ) {
        return exposeManagement.registerReversed(
            ReversedOnly.create(name, exposeManagement.nextId(), reversedEncoder, reversedDecoder)
        );
    }

    protected <S, R> ReversedOnly<S, R> reversedOnly(String name, FlowHandler<S, R> reverseCodec) {
        return exposeManagement.registerReversed(ReversedOnly.create(name, exposeManagement.nextId(), reverseCodec));
    }

    protected <T> UnaryReversed<T> unaryReversed(String name, FlowEncoder<T> encoder, FlowDecoder<T> decoder) {
        return exposeManagement
                .registerReversed(UnaryReversed.create(name, exposeManagement.nextId(), encoder, decoder));
    }

    protected <T> UnaryReversed<T> unaryReversed(String name, FlowHandler<T, T> codec) {
        return exposeManagement.registerReversed(UnaryReversed.create(name, exposeManagement.nextId(), codec));
    }

    protected <T> UnaryReversed<T> unaryReversed(String name, UnaryFlowHandler<T> codec) {
        return exposeManagement.registerReversed(UnaryReversed.create(name, exposeManagement.nextId(), codec));
    }
    // endregion

    // endregion

    // region difference expose

    protected <T extends DiffObservable<D>, E, D> DiffLayerExpose<E, D> diffLayerExpose(
        String name,
        Snapshot<T> snapshot,
        Function<P, T> valueSupplier,
        FlowEncoder<T> encoder,
        FlowDecoder<E> decoder,
        FlowEncoder<D> diffEncoder,
        FlowDecoder<D> diffDecoder
    ) {
        return exposeManagement.registerExpose(
            DiffLayerExpose.create(
                name,
                exposeManagement.nextId(),
                snapshot,
                () -> valueSupplier.apply(provider),
                encoder,
                decoder,
                diffEncoder,
                diffDecoder
            )
        );
    }

    protected <T extends DiffObservable<D>, E, D> DiffLayerExpose<E, D> diffLayerExpose(
        String name,
        Snapshot<T> snapshot,
        Function<P, T> valueSupplier,
        FlowHandler<T, E> codec,
        FlowEncoder<D> diffEncoder,
        FlowDecoder<D> diffDecoder
    ) {
        return exposeManagement.registerExpose(
            DiffLayerExpose.create(
                name,
                exposeManagement.nextId(),
                snapshot,
                () -> valueSupplier.apply(provider),
                codec,
                diffEncoder,
                diffDecoder
            )
        );
    }

    protected <T extends DiffObservable<D>, E, D> DiffLayerExpose<E, D> diffLayerExpose(
        String name,
        Snapshot<T> snapshot,
        Function<P, T> valueSupplier,
        FlowEncoder<T> encoder,
        FlowDecoder<E> decoder,
        UnaryFlowHandler<D> diffCodec
    ) {
        return exposeManagement.registerExpose(
            DiffLayerExpose.create(
                name,
                exposeManagement.nextId(),
                snapshot,
                () -> valueSupplier.apply(provider),
                encoder,
                decoder,
                diffCodec
            )
        );
    }

    protected <T extends DiffObservable<D>, E, D> DiffLayerExpose<E, D> diffLayerExpose(
        String name,
        Snapshot<T> snapshot,
        Function<P, T> valueSupplier,
        FlowHandler<T, E> codec,
        UnaryFlowHandler<D> diffCodec
    ) {
        return exposeManagement.registerExpose(
            DiffLayerExpose.create(
                name,
                exposeManagement.nextId(),
                snapshot,
                () -> valueSupplier.apply(provider),
                codec,
                diffCodec
            )
        );
    }

    protected <T extends DiffObservable<D>, E, D, S, R> DiffReverseLayerExpose<E, D, S, R> diffReverseLayerExpose(
        String name,
        Snapshot<T> snapshot,
        Function<P, T> valueSupplier,
        FlowEncoder<T> encoder,
        FlowDecoder<E> decoder,
        FlowEncoder<D> diffEncoder,
        FlowDecoder<D> diffDecoder,
        FlowEncoder<S> reverseEncoder,
        FlowDecoder<R> reverseDecoder
    ) {
        return exposeManagement.registerExpose(
            DiffReverseLayerExpose.create(
                name,
                exposeManagement.nextId(),
                snapshot,
                () -> valueSupplier.apply(provider),
                encoder,
                decoder,
                diffEncoder,
                diffDecoder,
                reverseEncoder,
                reverseDecoder
            )
        );
    }

    protected <T extends DiffObservable<D>, E, D, S, R> DiffReverseLayerExpose<E, D, S, R> diffReverseLayerExpose(
        String name,
        Snapshot<T> snapshot,
        Function<P, T> valueSupplier,
        FlowHandler<T, E> codec,
        FlowEncoder<D> diffEncoder,
        FlowDecoder<D> diffDecoder,
        FlowEncoder<S> reverseEncoder,
        FlowDecoder<R> reverseDecoder
    ) {
        return exposeManagement.registerExpose(
            DiffReverseLayerExpose.create(
                name,
                exposeManagement.nextId(),
                snapshot,
                () -> valueSupplier.apply(provider),
                codec,
                codec,
                diffEncoder,
                diffDecoder,
                reverseEncoder,
                reverseDecoder
            )
        );
    }

    protected <T extends DiffObservable<D>, E, D, S, R> DiffReverseLayerExpose<E, D, S, R> diffReverseLayerExpose(
        String name,
        Snapshot<T> snapshot,
        Function<P, T> valueSupplier,
        FlowEncoder<T> encoder,
        FlowDecoder<E> decoder,
        UnaryFlowHandler<D> diffCodec,
        FlowEncoder<S> reverseEncoder,
        FlowDecoder<R> reverseDecoder
    ) {
        return exposeManagement.registerExpose(
            DiffReverseLayerExpose.create(
                name,
                exposeManagement.nextId(),
                snapshot,
                () -> valueSupplier.apply(provider),
                encoder,
                decoder,
                diffCodec,
                diffCodec,
                reverseEncoder,
                reverseDecoder
            )
        );
    }

    protected <T extends DiffObservable<D>, E, D, S, R> DiffReverseLayerExpose<E, D, S, R> diffReverseLayerExpose(
        String name,
        Snapshot<T> snapshot,
        Function<P, T> valueSupplier,
        FlowEncoder<T> encoder,
        FlowDecoder<E> decoder,
        FlowEncoder<D> diffEncoder,
        FlowDecoder<D> diffDecoder,
        FlowHandler<S, R> reverseCodec
    ) {
        return exposeManagement.registerExpose(
            DiffReverseLayerExpose.create(
                name,
                exposeManagement.nextId(),
                snapshot,
                () -> valueSupplier.apply(provider),
                encoder,
                decoder,
                diffEncoder,
                diffDecoder,
                reverseCodec,
                reverseCodec
            )
        );
    }

    protected <T extends DiffObservable<D>, E, D, S, R> DiffReverseLayerExpose<E, D, S, R> diffReverseLayerExpose(
        String name,
        Snapshot<T> snapshot,
        Function<P, T> valueSupplier,
        FlowHandler<T, E> codec,
        UnaryFlowHandler<D> diffCodec,
        FlowHandler<S, R> reverseCodec
    ) {
        return exposeManagement.registerExpose(
            DiffReverseLayerExpose.create(
                name,
                exposeManagement.nextId(),
                snapshot,
                () -> valueSupplier.apply(provider),
                codec,
                codec,
                diffCodec,
                diffCodec,
                reverseCodec,
                reverseCodec
            )
        );
    }

    // region handle diff expose

    protected <T extends DiffObservable<D>, E, D> DiffLayerExpose<E, D> diffLayerExpose(
        String name,
        DiffHandle<T, D> handle,
        FlowHandler<T, E> codec,
        UnaryFlowHandler<D> diffCodec
    ) {
        return exposeManagement
                .registerExpose(DiffLayerExpose.create(name, exposeManagement.nextId(), handle, codec, diffCodec));
    }

    // endregion

    // endregion

    // endregion

    // region network & sync

    protected final void sendPayloadToClient(ClientboundPayload payload) {
        if (player instanceof ServerPlayer serverPlayer) {
            serverPlayer.connection.send(payload);
        } else {
            CloudlibPayloads.log.warn("Tried to send payload to client, but player is not a server player.");
        }
    }

    protected final void sendPayloadToServer(ServerboundPayload payload) {
        if (level.isClientSide) {
            PacketDistributor.sendToServer(payload);
        } else {
            CloudlibPayloads.log.warn("Tried to send payload to server, but player is not a client player.");
        }
    }

    @ApiStatus.Internal
    public void receiveFromServer(RegistryFriendlyByteBuf byteBuf) {
        exposeManagement.receiveFromServer(byteBuf);
    }

    @ApiStatus.Internal
    public void receiveFromClient(RegistryFriendlyByteBuf byteBuf) {
        exposeManagement.receiveFromClient(byteBuf);
    }

    @ApiStatus.Internal
    public void sendReveredDataToServer() {
        if (exposeManagement.anyToServer()) {
            sendPayloadToServer(
                new MenuDataReversedPacket(containerId, exposeManagement::writeToServer, registryAccess())
            );
        }
    }

    // endregion

    /**
     * Not implemented.
     * TODO: 支持更多类型的quick move
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return false;
    }

    @Override
    public EventChannel<MenuEvent> events() {
        return eventChannel;
    }

    /**
     * One expose as the host serves it: the channel derived from the name it was registered under, the
     * expose itself, and the declaration the server's catalog carries.
     */
    private record Relay<T>(ExposeChannel<T> channel, Expose<T> expose, ExposeChannelBinding<T> binding) {

        void attach(ExposeSubscription subscription) {
            subscription.handle(channel).onChange(expose::receive);
        }
    }

    private final class Host implements ExposeHost {

        @Override
        public ExposeSubject<?> subject() {
            return BasicMenu.this.subject();
        }

        @Override
        public ExposeCatalog catalog() {
            @Nullable
            ExposeCatalog cached = catalog;
            if (cached != null) return cached;
            ExposeCatalog.Builder builder = ExposeCatalog.builder();
            for (Relay<?> relay : relays.values()) builder.bind(relay.binding());
            ExposeCatalog built = builder.build();
            catalog = built;
            return built;
        }

        @Override
        public boolean alive() {
            return player.containerMenu == BasicMenu.this;
        }
    }
}
