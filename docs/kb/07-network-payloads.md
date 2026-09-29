# Network payloads and codecs

> When-to-read: adding or registering a packet, adapting a codec into a send/receive pair, or wiring an expose frame. Flow semantics: 08-data-sync-events.md.

## Mental model

A payload is a plain NeoForge packet: a record plus a `*PayloadInfo` constant owning its id, codec and registration. An expose carries values inside a payload: a table of short-id'd entries written as one frame shape: a boolean, then `(short id, value)` pairs, closed by `Short.MIN_VALUE`; upstream frames drop the boolean. Registration is process-wide state: ids are issued once, never recycled. Shorthands: **SCT** = `StreamCodec<? super RegistryFriendlyByteBuf, T>`; **RFB** = `net.minecraft.network.RegistryFriendlyByteBuf`.

## Packages & imports

- `dev.vfyjxf.cloudlib.api.network`: `FlowDecoder, FlowEncoder, FlowHandler, UnaryFlowHandler`
- `dev.vfyjxf.cloudlib.api.network.expose`: `Expose, ExposeFrame, ExposeManagement, ExposeTable, LayerExpose, ReversedExpose, ReversedOnly, UnaryReversed, ValueSupplier`
- `dev.vfyjxf.cloudlib.api.network.expose.subscription`: `ExposeGate, ExposeGates, ExposeDelivery, ExposeDeliveries, ExposeKind, ExposeKindRegistry, ExposeKinds, ExposeChannelBinding, ExposeLayerBinding, ExposeHost, ExposeHostSupplier, ExposeView, ExposeViewers, ExposeOffer, ExposeState`
- `dev.vfyjxf.cloudlib.api.network.payload`: `ClientPayloadInfo, ClientboundPayload, ServerPayloadInfo, ServerboundPayload`
- `dev.vfyjxf.cloudlib.api.util`: `Namespace`
- `net.minecraft`: `network.RegistryFriendlyByteBuf, network.codec.StreamCodec, network.protocol.common.custom.CustomPacketPayload, resources.ResourceLocation, server.level.ServerPlayer, world.entity.player.Player`
- `net.neoforged.neoforge.network`: `event.RegisterPayloadHandlersEvent, handling.IPayloadContext, registration.PayloadRegistrar`

One `import` per name (three-group ImportOrder, rank 1); semantics: 08-data-sync-events.md.

## API quick reference

Registration has one window, the registrar a payload event hands out; the mod's 11 payloads sit at CloudlibPayloads.java:31-50.

| Signature | Purpose | Contract |
| --- | --- | --- |
| `ClientboundPayload.handle(IPayloadContext, Player)` / `ServerboundPayload.handle(IPayloadContext, ServerPlayer)` / `ClientPayloadInfo.create(SCT, ResourceLocation)` + `registerPlay(PayloadRegistrar)` / `ServerPayloadInfo.create(SCT, ResourceLocation)` + `registerPlay(PayloadRegistrar)` | payloads | client player downstream, server player upstream (ClientboundPayload.java:7-9); no handler stored, `playToServer` upstream (ClientPayloadInfo.java:15-29) |
| `UnaryFlowHandler.codecOf(SCT)` / `FlowHandler.codecOf(SCT)` / `FlowDecoder.encoder(...)` / `FlowEncoder.encoder(...)` | codecs | send type = receive type; `encoder` is identity (UnaryFlowHandler.java:8-20, FlowDecoder.java:9-11) |
| `Expose.create(String, short, Handle<T>, UnaryFlowHandler<T>)` / `LayerExpose.create(String, short, Handle<T>, FlowHandler<T, E>)` | expose | dirty-driven; empty handle ships nothing; codec halves may differ; layer writes T, reads E (Expose.java:54-76, LayerExpose.java:41-56) |
| `ReversedOnly.create(String, short, FlowHandler<S, R>)` / `UnaryReversed.create(String, short, FlowHandler<T, T>)` / `ReversedExpose.create(...)` | reversed | one id table; `ReversedExpose` carries both directions on one id |
| `ExposeTable.nextId()`, `registerExpose(T)`, `registerReversed(T)`, `subTable(Iterable<? extends ExposeCommon>[, IntFunction<Short>])` / `ExposeFrame.writeFull(RFB, boolean)`, `writeChanges(RFB)`, `writeReversed(RFB)`, `read(RFB)`, `readReversed(RFB)` / `ExposeManagement.writeToClient(RFB, SyncStrategy[, boolean])` | table | ExposeTable.java:34-59,159-175; full writes skip reversed-only and valueless entries (ExposeFrame.java:35-44); read rejects an unknown id (ExposeFrame.java:70,76); the flush is one-destination, its boolean only `full` (ExposeManagement.java:78-117) |
| `ExposeKind.of(Namespace, StreamCodec<RFB, S>, ExposeKind.Resolver<S>, ExposeGate)` / `ExposeKindRegistry.register(ExposeKind<S>)` / `ExposeKinds.block/entity/menu()` | kinds | four required params, no window; the resolver returns the host or null; built-ins register both sides (ExposeKind.java:40-64, ExposeKindRegistry.java:28-44, CloudLib.java:87) |
| `ExposeChannelBinding(ExposeChannel<T>, ValueSupplier<T>, ExposeGate, ExposeDelivery)` / `ExposeLayerBinding(ExposeLayerChannel<T, E>, ValueSupplier<T>, ExposeGate, ExposeDelivery)` | bindings | type params weld channel to supplier; mismatches do not compile (ExposeChannelBinding.java:20-25) |
| `ExposeGates.always/never/within(double)/sameDimension/loaded/permission(int)/and/or/negate` / `ExposeDeliveries.onRequest/eager/once/every(int)/constant/either` | gates | re-read every send, reading only `ExposeView`; deliveries follow the server clock (ExposeGates.java:19-84, ExposeDeliveries.java:24-70) |
| `ExposeHost.subject()/catalog()/alive()`, `ExposeHostSupplier.host()`, `ExposeView.viewer()/level()/anchor()`, `ExposeViewers.sameDimension/trackingChunk/within` / `ExposeOffer.granted/refused/unknown` / `ExposeState` | hosts | a dead host drops its channels from every viewer; candidate sets are coarse (ExposeHost.java:12-22, ExposeHostSupplier.java:16, ExposeView.java:19-29, ExposeViewers.java:27-58); an offer's `index` is its channel's short id in the viewer's table (ExposeOffer.java:26-42); states `idle`/`requested`/`served`/`refused`/`revoked` (ExposeState.java:8-17) |

## Minimal example

```java
public record PingPayload(int nonce) implements ClientboundPayload {
    public static final StreamCodec<RegistryFriendlyByteBuf, PingPayload> streamCodec = StreamCodec.ofMember(PingPayload::encode, PingPayload::decode);
    public static final ClientPayloadInfo<PingPayload> info = ClientPayloadInfo.create(streamCodec, ResourceLocation.fromNamespaceAndPath("examplemod", "ping"));
    private void encode(RegistryFriendlyByteBuf buf) { buf.writeVarInt(nonce); }
    private static PingPayload decode(RegistryFriendlyByteBuf buf) { return new PingPayload(buf.readVarInt()); }
    public CustomPacketPayload.Type<PingPayload> type() { return info.type(); }
    public void handle(IPayloadContext context, Player player) {} // validate
}
```

<!-- sample:NetworkPayloadSamples#codecAdapters -->
<!-- sample:NetworkPayloadSamples#payloadInfoShape -->
<!-- sample:NetworkPayloadSamples#exposeFrameRoundTrip -->
<!-- sample:NetworkPayloadSamples#catalogAndBindings -->
<!-- sample:NetworkPayloadSamples#customKindDeclared -->
<!-- sample:NetworkPayloadSamples#hostAndViewers -->

## Contracts & pitfalls

- Never hand-write an expose id (`ExposeTable.java:34-36`): collisions and mismatched receivers throw, and ids wrap onto `Short.MIN_VALUE`, the frame terminator (`ExposeFrame.java:43,76`).
- Never leave a registration out: omissions are silent (`ExposeKindRegistry.java:28-35`), and a channel no binding carries still needs `ExposeChannelRegistry.register`.
- Never pass `clearDirty=true` on a bootstrap full write (`ExposeManagement.java:78-86`): a mid-tick write swallows a change the flush owes.
- Never share an `ExposeDeliveries.once()` across channels or call it off-thread (`ExposeDeliveries.java:36-46`); its record is per instance and viewer.
- Never mint a channel or kind key in another mod's namespace: these keys are global; duplicates throw.
- Never call `sendToServer(S)` twice in a tick; the second throws (`StandardReversed.java:46-53`).
- Never swap `create`'s arguments: codec first, id second.
- Must give every `ValueSupplier` a stable instance: derived snapshots compare by identity, so a fresh equal ships each tick (`ExposeTable.java:149-152`, `ValueSupplier.java:12-20`).
- Must keep `info` `public static final` with `type()` returning `info.type()`: announced and registered ids share one source (`ClientPayloadInfo.java:15-21`).
- Must validate authority in an upstream payload yourself; its handler only casts the player (`ServerPayloadInfo.java:23-29`).

## See also

- [Flow [08] - handling and subscription](08-data-sync-events.md)
- [Windows [09] - registration windows](09-plugins-registers.md)
- `../../../pmd-evidence/framework-rules/fw-03-network.md`
