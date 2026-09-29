# Inworld Layout — Declaring and Driving Panels

> When-to-read: placing, coordinating, grouping or steadying inworld panels; screen-space layout is elsewhere ([14-flex-layout.md](14-flex-layout.md)).

## Mental model

World layout is declarative: a closed `InworldProfile` preset plus seven facets becomes an `ElementSpec`; `PipelineAssembler` makes it an `AssembledElement`, `InworldCoordinator` drives it. Construction re-runs `FacetRules`: an illegal combination fails at the spec, not mid-frame. A committed placement holds only (anchor, offset); `screenRect()` derives it on demand. The dock edge is no zone: `ZoneCandidates.Direction` has eight ways, no edge. Past the facets: an `InworldLayouter` (three callbacks) or a `StageCatalogs` strategy.

## Packages & imports

Under `dev.vfyjxf.cloudlib.api.ui`: `inworld.layout`: ElementSpec, InworldProfile, AnchorFacet, ZoneFacet, DegradeFacet, GroupFacet, FacetRules, PipelineAssembler, AssembledElement, InworldLayouter, LayoutEnvironment, AnchorFrame, StageCatalogs; `inworld.coordinator`: InworldCoordinator, InworldElement, ElementProposal, InworldPlacement, CoordinationResult, InworldVariant, VariantLadder, AvoidanceClass; `inworld.group`: InworldGroup, GroupStrategy, GroupLayoutEngine; `inworld.stability`: SwitchGate, PixelStabilizer; `inworld.zone`: ZoneCost, ZoneCandidates, ZoneWeights; `inworld.algorithm`: AlgorithmProfile, Clusterer, OrbitRing; `inworld.space`: SpaceMask, SpacePolicy. Also `org.jspecify.annotations.Nullable`, `java.util.{List,Map,Optional,Set}`, `Constants.namespace` (root package `dev.vfyjxf.cloudlib`), geometry: [10-units-math.md](10-units-math.md); `[…]` = optional.

## API quick reference

|Signature|Purpose|Contract|
|---|---|---|
|`ElementSpec.from/of(InworldProfile,String[,AnchorFacet])`; `custom(InworldLayouter)`|**declare**|id non-empty; `of` binds the anchor; `custom` replaces stages|
|`with{Orientation,Spaces,Avoidance,Stability,Degrade,Group,Anchor}(Facet)`/`withWorldOnly(boolean)`/`withAvoidanceClass(AvoidanceClass)`/`withZone(@Nullable ZoneFacet)`||a fresh revalidated spec|
|`InworldProfile.{nameplate,facePanel,ground,hologram,follow,orbit,dock,waypoint,transientUi,excentric}`||new combination = new constant; memoized (`InworldProfile:54`)|
|`AnchorFacet.entity(String[,double])`/`blockFace(double,double,double,Normal)`/`position(double,double,double)`/`cameraTracked(double,double)`/`none()`||entity arg is an id; kind fixes `SpaceKind` (`AnchorFacet:14`)|
|`ZoneFacet.of([AttentionField])`/`withWeights(@Nullable ZoneWeights)`|**zone**|null field → screen-center Gaussian; swaps candidates+rank only|
|`ZoneCandidates.generate(FloatPos,Size,Rect,Config)`; `ZoneCost.cost(Rect,Context)`||`Direction.{top,topLeft,topRight,left,right,bottom,bottomLeft,bottomRight}`; scored against the last frame (`ZoneCost:171`)|
|`DegradeFacet.{active,fixed,ghost}(Size...)`/`of(SpacePolicy,boolean,boolean,Size...)`; `VariantLadder.of(List<InworldVariant>[,Map<RejectionReason,Integer>])`; `InworldVariant(int,Size,ContentTier,SpacePolicy,boolean,boolean,double)`|**degrade**|≥1 rung; area never grows; tier never regresses; level = index (`VariantLadder:86`); the coordinator owns the ladder walk|
|`AvoidanceFacet.of(Set<SpaceMask>)`/`none()`; `SpaceFacet(Set<SpaceMask>,SpacePolicy,int)`||layers + exclusions; a ghost joins nothing; ≥1 layer|
|`GroupFacet.of(InworldGroup,GroupStrategy)`/`none()`; `InworldGroup(String,String,String)`; `GroupLayoutEngine.of(InworldGroup,GroupStrategy)`/`arrange(GroupFrame)`|**group**|`none()` = sentinel (`GroupFacet:29`); namespace = `Constants.namespace` (`InworldProfile:64`); duplicate member → IAE (`GroupLayoutEngine:234`)|
|`FacetRules.validate(AnchorFacet,OrientationFacet,SpaceFacet,AvoidanceFacet,GroupFacet,AlgorithmProfile)`||static; throws `IAE("… (rule N)")`|
|`StageCatalogs.registerCandidates(String,CandidateStrategy)`/`registerAvoid`/`registerRank`|**strategies**|mod init, pre-assembly; built-ins `candidatesSingle`/`candidatesZoneGrid`/`rankZoneCost`|
|`PipelineAssembler.create()`/`assemble(ElementSpec)`; `AssembledElement.beginFrame(LayoutEnvironment)`/`observe(CoordinationResult)`|**assemble**|unknown name throws; `beginFrame` first|
|`InworldLayouter.reserve(InworldLayoutContext)`/`propose(InworldLayoutContext)`/`arbitrated(@Nullable InworldPlacement,Feedback)`|**escape hatch**||
|`InworldCoordinator.register(InworldElement)`/`frame(FrameInput)`/`placementOf(String)`|**drive**|repeated id throws (`InworldCoordinator:164`); returns Optional|
|`InworldCoordinator.FrameInput.of(int,int,double,double,Rect...)`; `LayoutEnvironment.of(int,int)`/`withAnchor(AnchorFrame)`/`withPreviousLayout(@Nullable PreviousFrameLayout)`; `AnchorFrame.screen(FloatPos)`||two clock scalars; null snapshot empty (`LayoutEnvironment:36`)|
|`SwitchGate.propose(S,double)`; `Config.of(double,int,double,int)`; `PixelStabilizer.accept(double,double,double)`||commits after `dwellFrames` proposals (`SwitchGate:30`)|
|`CoordinationResult.placementOf(String)`/`ElementState.lodTierOf(ContentTier)`; `InworldPlacement.screenRect()`||grants only; bridge `CoordinationResult:142`|
|`AlgorithmProfile.Params.of(15 scalars)`/`params()`; `Clusterer.Config.of(double,double)`; `OrbitRing(double,double,double,int)`||fifteen in record order (`AlgorithmProfile:37`)|

## Minimal example

```java
ElementSpec spec = ElementSpec.from(InworldProfile.follow, "mod:sidebar")
    .withAnchor(AnchorFacet.entity("target", 1.5))
    .withDegrade(DegradeFacet.active(new Size(140, 100), new Size(60, 28)))
    .withZone(ZoneFacet.of());
AssembledElement el = PipelineAssembler.create().assemble(spec);
InworldCoordinator c = InworldCoordinator.withDefaults();
c.register(el);
el.beginFrame(LayoutEnvironment.of(854, 480).withAnchor(AnchorFrame.screen(new FloatPos(400, 200))));
InworldPlacement got = c.frame(InworldCoordinator.FrameInput.of(854, 480, 0.5, 0.05)).placementOf(spec.id()).orElse(null);
```

Rungs largest first; `FrameInput.of`'s doubles are positional clock scalars; `declareNameplateSpec`/`assembleAndDriveFrame` sample this path.

<!-- sample:LayoutSamples#declareNameplateSpec -->
<!-- sample:LayoutSamples#customLayouterGrant -->
<!-- sample:LayoutSamples#arrangeClusterGroup -->
<!-- sample:LayoutSamples#stabilizeLabel -->

## Contracts & pitfalls

Eleven rules, checked at construction (`FacetRules:215` = 8–10):

- R1–R4 `blockFace` orientation needs a face anchor, `groundParallel` a position or face, the billboards a world anchor, `screen` a tracked/no anchor; the `worldAnchored` layer needs a world anchor; a ghost dodges nothing, is dodged by nothing, ignores exclusions and takes anchored single-candidate placement only.
- R5–R7 `OrbitAroundAnchor`/`ClusterToRepresentative` need a world anchor, the latter a cluster-binding profile; world-only brings a custom layouter or a world anchor.
- R8–R10 a zone needs screen participation (no ghost, no world-only), an anchor neither `none` nor dock-cursor, entering at `full`/`compact`.
- R11 rigid is screen-plane: never world-only, never with a zone.

Never/must:

- Never register strategies post-assembly or under a taken name (`StageCatalogs:400`); built-ins never unregister (`StageCatalogs:418`).
- `propose` must not throw or leave the `ProposeContext.variant()` rung (`InworldElement:14`).
- `retract()` answers a gone anchor, not a rejection; a retracted proposal carries none (`ElementProposal:49`).
- Never drive before `beginFrame` (`AssembledElement:343`); `reserve` never null (`AssembledElement:318`).
- No clock in stability; advance via `nowSeconds`/`dtSeconds` (`stability/package-info:33`).
- Re-anchor `spaces` first, `anchor` second (`ElementSpec:196`); `withAnchor` every frame for world elements.
- `placementOf` is Optional since v2 (`InworldCoordinator:235`).

## See also

- [14-flex-layout.md](14-flex-layout.md)
- [06-inworld-render.md](06-inworld-render.md)
- [01-widget-tree.md](01-widget-tree.md)
- [inworld type catalog mapping](../inworld-type-catalog-mapping.md) — 22 classes.

<!-- v2: placementOf→Optional :235; StageCatalogs dup IAE :400/:418. v3: cross-family re-anchor needs `spaces` first (rule 2). -->
