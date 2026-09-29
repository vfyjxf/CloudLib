# Data sync: cells, snapshots, events, exposes, performers

> When-to-read: one value crossing client and server — a handle, snapshot, expose channel or serialized field — or the event system and performers.

## Mental model

A `Handle` settles change at write time through a `CheckStrategy` and raises a dirty flag for tick observers; a `Snapshot` judges at read time instead, calling an in-place mutation `illegal`. An expose pairs a named channel — identifier plus codec — with a value from a local `Computed` supplier or a handshake `Served` binding, both landing in one `ReadOnlyHandle`. Events live as one `EventDefinition` behind an `EventChannel`, performers merge a scenario's variants, and serializers cross a disk boundary.

## Packages & imports

`dev.vfyjxf.cloudlib.` elided.

- api.data: CheckStrategy,DataContainer,DataKey
- api.data.expose: ExposeChannel,ExposeChannelRegistry,ExposeChannelSpec,ExposeScope,ExposeScopes,ExposeSource,ExposeSubscriptionSeam
- api.data.handle: DiffHandle,Handle,ReadOnlyHandle
- api.data.serialize: Serialize,SerializerManagement
- api.data.snapshot: Snapshot
- api.event: Event,EventChannel,EventContexts,EventDefinition,EventHandler,EventPriority,Events,LifetimeControl,SimpleEvent
- api.event.context: CancelableContext,CommonContext,IntentContext,InterruptibleContext
- api.network: UnaryFlowHandler
- api.network.expose: Expose,ValueSupplier
- api.network.expose.subscription: ExposeBinding,ExposeCatalog,ExposeDeliveries,ExposeDelivery,ExposeGate,ExposeGates,ExposeKind,ExposeKinds,ExposeServer,ExposeSession,ExposeSubject
- api.performer: CompositeScenario,MergeablePerformer,PerformerContainer
- api.util: Namespace

Import order: third-party, then `dev.vfyjxf.cloudlib`, then `java.*`.

## API quick reference

`[...]` optional; IAE/ISE = IllegalArgument/IllegalStateException.

|Signature|Purpose|Contract|
|---|---|---|
|`Handle.of(@Nullable T[, CheckStrategy<T>])`; `set/apply/load(T)`; `dirty()`|cell|`Handle.java:24-44`, `Handle.java:41`|
|`CheckStrategy.matches(@Nullable T, @Nullable T)`|change|`CheckStrategy.java:24-73,78,101`|
|`DiffHandle.of(T[, CheckStrategy<T>])`|diff|`DiffHandle.java:21,38`|
|`Snapshot.readonlyOf(T)`; `immutableRefOf(T, Predicate<T>)`; `mutableRefOf(CheckStrategy<T>)`|read-time|`Snapshot.java:44,48,59,105`|
|`DataContainer.get/find/require(DataKey<T>)`|data|`DataContainer.java:86,105,117`|
|`Events.define(Class<T>, Function<List<T>, ? extends T>)`|event definition|`Events.java:67`|
|`Event.register(T[, int])`; `registerManaged(T, int\|BooleanSupplier\|Object)`|registration|`Event.java:45,55`, `Events.java:171`, `Events.java:177,203`|
|`EventDefinition.register/unregister/isRegistered(T)`; `invoker()`; `Event.clearListeners()`|def ops|`EventDefinition.java:31,39,46,54` (all delegate to `defaultEvent()`)|
|`EventChannel.create(EventHandler<T>)`; `get(EventDefinition<E>)`; `EventHandler.listeners(def)`; `ofCommon`…`ofBubble(def)`|handler|`EventChannel.java:72`, `EventChannelImpl.java:32,36`, `EventHandler.java:22`|
|`SimpleEvent.create()`; `LifetimeControl`|plain event|`SimpleEvent.java:16`, `Events.java:264,279`, `LifetimeControl.java:7`|
|`EventContexts.createIntent(channel)`; `CommonContext.cancel()`; `CancelableContext.cancel()`; `InterruptibleContext`|contexts|`EventContexts.java:39`, `IntentContext.java:14`, `CommonContext.java:31`, `InterruptibleContext.java:19`|
|`ExposeChannel.of(Namespace, UnaryFlowHandler<T>)`; `id()`; `codec()`|id plus codec|`ExposeChannel.java:21,29`|
|`ExposeScopes.open(S, Map<ExposeChannelSpec, ExposeSource<?>>, ExposeSubscriptionSeam<S>)`; `handle(ExposeChannel<T>)`; `revision()`; `close()`|scope|`ResolvedExposeScope.java:48,67,107`|
|`ExposeSource.Computed(ValueSupplier<T>)`; `Served(ExposeBinding<T>)`|origins|`ExposeSource.java:20,30`|
|`ExposeGates.within/loaded/permission`; `ExposeDeliveries.onRequest/eager/once/every/constant`|delivery|`ExposeGates.java:34,48,56`, `ExposeDeliveries.java:24,43,61`|
|`ExposeCatalog.Builder.bind(ExposeBinding<?>)`; `get(Namespace)`; `ExposeSession.request(Collection<? extends ExposeChannelSpec>)`; `release()`; `ExposeServer.grant(ExposeSubject<?>, ServerPlayer)`; `revoke/refresh/close`|session|`ExposeCatalog.java:45,72`, `ExposeSession.java:80,114`, `ExposeServer.java:36`|
|`ExposeKinds.block/entity/menu`; `ExposeSubject.of(ExposeKind<S>, S)`|kinds|`ExposeKinds.java:48,57,62`|
|`PerformerContainer.get(Scenario<T>)`; `add(CompositeScenario<T>, T, int)`; `addWeak(…, T, Object)`; `CompositeScenario(Namespace, Class<T>, Function<SequencedCollection<T>, T>)`; `MergeablePerformer.performer()`|performers|`PerformerContainer.java:13,20`, `MergeablePerformer.java:80`|
|`Serialize.create(String, Handle<T>, Codec<T>)`; `create(String, Supplier<@Nullable T>, Consumer<T>, Codec<T>)`; `SerializerManagement.register(Serialize<T>)`|Serializers|`Serialize.java:27,32`, `SerializerManagement.java:21,34`|

## Minimal example

```java
ExposeChannel<Integer> ch = ExposeChannel.of(Namespace.of("cloudlib", "samples/progress"),
        UnaryFlowHandler.codecOf(ByteBufCodecs.VAR_INT)); // <!-- sample:DataSyncSamples#handleWriteModes -->
ExposeSubject<BlockPos> subject = ExposeSubject.of(ExposeKinds.block(), BlockPos.ZERO); // <!-- sample:DataSyncSamples#readonlySnapshotAfterInPlaceMutation -->
ExposeScope scope = ExposeScopes.open(subject, // <!-- sample:DataSyncSamples#computedChannelValue -->
        Map.of(ch, new ExposeSource.Computed<Integer>(() -> 7)),
        ExposeSession.<BlockPos>seam()); // witness <!-- sample:DataSyncSamples#eventListenerRegistration -->
@Nullable Integer v = scope.handle(ch).get(); // <!-- sample:DataSyncSamples#compositePerformerMerge -->
scope.close(); // <!-- sample:DataSyncSamples#serializeThroughHandle -->
widget.events().register(WidgetEvent.onDestroy, w -> cleanup()); // <!-- sample:DataSyncSamples#eventChannelAndContexts -->
```

## Contracts & pitfalls

- Handle compares at write time; set = store+dirty+fire, apply = store+fire, load = silent; empty cells read null; receive via apply.
- Change tests: equals, identity, hashcode, observable, primitive, neverEqual, array, ItemStack/FluidStack presets.
- DiffHandle over DiffObservable<D>: changed() joins dirty and value change, difference() delegates.
- Snapshot holds a strategy, not a copy: readonlyOf mutation illegal, immutableRefOf swapped ref illegal, mutableRefOf mutable; drift throws ISE (`Snapshot.java:184`).
- DataContainer: get falls back to a nullable default, find (Optional) never does, require throws ISE.
- EventDefinition built once, never in a method or lambda; merger mandatory; no one-arg define; no registerManaged.
- Event.register(T) is normal (10); merging is highest-priority-first.
- Only registerManaged's wrapper unregisters itself; listeners match by ==; rebuilt refs never match.
- One Event per definition; a widget or menu keeps one channel; unregister(def) clears it.
- ofCommon…ofBubble: empty-context fast path; SimpleEvent matches by equals, no priority; LifetimeControl empty.
- IntentContext: an @Nullable source only; CommonContext.cancel() also interrupts, CancelableContext.cancel() does not; InterruptibleContext never cancels.
- An expose is a channel with a value; identity has no source; registering enters an offer.
- A scope must close; Computed binds locally, Served over the handshake; a foreign channel throws IAE.
- ExposeSource.get() null until set; gate clears before delivery; onRequest() is default; grants pass gates.
- Block and entity gate on loaded + within(64), menus always; ExposeSubject.of(kind, locator).
- ExposeCatalog binds an id once (duplicate IAE), undeclared null; request replaces the ask; released sessions never reused.
- Performers sort by PerformerPriorities before the merger; null merge and re-add over a non-MutablePerformer throw.
- SerializerManagement rejects duplicate names, skips nulls on save; Serialize is built over handle::load, never set/apply.
- ValueSupplier and ReadOnlyHandle.get() must be pure (`ValueSupplier.java:13`).

## See also

- [Network flow and payloads](07-network-payloads.md)
- [Plugins and registers](09-plugins-registers.md)
- [Widget tree](01-widget-tree.md)
