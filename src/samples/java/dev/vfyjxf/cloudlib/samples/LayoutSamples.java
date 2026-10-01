package dev.vfyjxf.cloudlib.samples;

import dev.vfyjxf.cloudlib.Constants;
import dev.vfyjxf.cloudlib.api.math.FloatPos;
import dev.vfyjxf.cloudlib.api.math.FloatRect;
import dev.vfyjxf.cloudlib.api.math.Size;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.inworld.coordinator.CoordinationResult;
import dev.vfyjxf.cloudlib.api.ui.inworld.coordinator.ElementProposal;
import dev.vfyjxf.cloudlib.api.ui.inworld.coordinator.InworldCoordinator;
import dev.vfyjxf.cloudlib.api.ui.inworld.coordinator.InworldPlacement;
import dev.vfyjxf.cloudlib.api.ui.inworld.coordinator.PlacementCandidate;
import dev.vfyjxf.cloudlib.api.ui.inworld.coordinator.SpaceKind;
import dev.vfyjxf.cloudlib.api.ui.inworld.group.ClusterToRepresentative;
import dev.vfyjxf.cloudlib.api.ui.inworld.group.GroupLayoutEngine;
import dev.vfyjxf.cloudlib.api.ui.inworld.group.InworldGroup;
import dev.vfyjxf.cloudlib.api.ui.inworld.layout.AnchorFacet;
import dev.vfyjxf.cloudlib.api.ui.inworld.layout.AnchorFrame;
import dev.vfyjxf.cloudlib.api.ui.inworld.layout.AssembledElement;
import dev.vfyjxf.cloudlib.api.ui.inworld.layout.AvoidanceFacet;
import dev.vfyjxf.cloudlib.api.ui.inworld.layout.DegradeFacet;
import dev.vfyjxf.cloudlib.api.ui.inworld.layout.ElementSpec;
import dev.vfyjxf.cloudlib.api.ui.inworld.layout.InworldLayoutContext;
import dev.vfyjxf.cloudlib.api.ui.inworld.layout.InworldLayouter;
import dev.vfyjxf.cloudlib.api.ui.inworld.layout.InworldProfile;
import dev.vfyjxf.cloudlib.api.ui.inworld.layout.LayoutEnvironment;
import dev.vfyjxf.cloudlib.api.ui.inworld.layout.PipelineAssembler;
import dev.vfyjxf.cloudlib.api.ui.inworld.layout.ZoneFacet;
import dev.vfyjxf.cloudlib.api.ui.inworld.stability.PixelStabilizer;
import dev.vfyjxf.cloudlib.api.ui.inworld.stability.SwitchGate;
import dev.vfyjxf.cloudlib.api.ui.layout.LayoutHandler;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Samples for 03-layout and 14-flex-layout: taffy layout override, flex recipes, inworld element declaration,
 * the assembled pipeline driven for one frame, the custom-layouter escape hatch, group arrangement and the
 * stability primitives.
 */
public final class LayoutSamples {

    private LayoutSamples() {}

    // region taffy layout & flex recipes

    /**
     * 14-flex-layout: a widget takes over its own bounds — the handler composes into one callback and the
     * framework applies whatever the `LayoutScope` holds; an unwritten scope falls back to the taffy result.
     */
    public static Widget overrideWidgetLayout() {
        WidgetGroup<Widget> group = new WidgetGroup<>();
        LayoutHandler handler = LayoutHandler.fixedPos(24.0f, 12.0f)
                .then((widget, scope) -> scope.setSize(120.0f, 24.0f));
        return group.onLayout(handler);
    }

    /**
     * 14-flex-layout: keep the computed bounds and tweak only the position; call useTaffy first, because a
     * later call resets every earlier write.
     */
    public static Widget taffyBaseWithGridSnap(float grid) {
        return new WidgetGroup<Widget>().onLayout((widget, scope) -> {
            scope.useTaffy();
            scope.setPosition(Math.round(scope.x() / grid) * grid, Math.round(scope.y() / grid) * grid);
        });
    }

    /**
     * 14-flex-layout: a fixed-width sidebar next to a growing content column — flexNone pins the sidebar,
     * flex grow 1 lets the content absorb the rest, and the row's gap spaces them without margins.
     */
    public static Widget sidebarAndContentSplit(Widget sidebar, Widget content) {
        WidgetGroup<Widget> row = new WidgetGroup<>();
        row.useStyle(UIStyle.of(UIStyles.flexRow(), UIStyles.sizeFull(), UIStyles.gap(6.0f)));
        sidebar.useStyle(UIStyle.of(UIStyles.flexNone(), UIStyles.widthOf(120.0f)));
        content.useStyle(UIStyle.of(UIStyles.flex(1.0f)));
        row.addWidget(sidebar);
        row.addWidget(content);
        return row;
    }

    /**
     * 14-flex-layout: centering is a container property — the stack fills its parent, then
     * {@code alignItemsCenter} centers the cross axis and {@code justifyCenter} the vertical main axis.
     */
    public static Widget centeredStack(List<Widget> children) {
        WidgetGroup<Widget> stack = new WidgetGroup<>();
        stack.useStyle(
            UIStyle.of(
                UIStyles.flexColumn(),
                UIStyles.sizeFull(),
                UIStyles.alignItemsCenter(),
                UIStyles.justifyCenter(),
                UIStyles.gap(4.0f),
                UIStyles.padding(8.0f)
            )
        );
        for (Widget child : children) {
            stack.addWidget(child);
        }
        return stack;
    }

    /**
     * 14-flex-layout: an out-of-flow badge over a measured child — the absolute badge writes its own inset and
     * size and contributes nothing to the frame, whose size comes from the measured avatar alone.
     */
    public static Widget badgeOverMeasuredChild(Widget avatar, Widget badge) {
        WidgetGroup<Widget> frame = new WidgetGroup<>();
        avatar.useStyle(UIStyle.of(UIStyles.sizeOf(24.0f, 24.0f)));
        badge.useStyle(
            UIStyle.of(
                UIStyles.positionAbsolute(),
                UIStyles.insetTop(-4.0f),
                UIStyles.insetRight(-4.0f),
                UIStyles.sizeOf(10.0f, 10.0f),
                UIStyles.zIndex(1)
            )
        );
        frame.addWidget(avatar);
        frame.addWidget(badge);
        return frame;
    }

    // endregion

    // region declaration

    /**
     * 03-layout: the declarative element — a profile preset with single-facet overrides; every constructor
     * re-validates the combination against `FacetRules`.
     */
    public static ElementSpec declareNameplateSpec() {
        return ElementSpec.from(InworldProfile.nameplate, "nimbus:healthbar")
                .withAnchor(AnchorFacet.entity("target", 1.5)).withAvoidance(AvoidanceFacet.none())
                .withDegrade(DegradeFacet.active(new Size(100, 26), new Size(60, 14), new Size(24, 24)))
                .withZone(ZoneFacet.of());
    }

    /**
     * 03-layout: the custom-layouter escape hatch — `reserve` fixes the space posture, `propose` builds the
     * round's candidates, `arbitrated` receives the grant from the assembled element's `observe`.
     */
    public static @Nullable FloatRect customLayouterGrant() {
        AtomicReference<FloatRect> granted = new AtomicReference<>();
        InworldLayouter layouter = new InworldLayouter() {

            @Override
            public InworldLayouter.SpaceReservation reserve(InworldLayoutContext context) {
                return InworldLayouter.SpaceReservation.arbitrated(SpaceKind.world);
            }

            @Override
            public ElementProposal propose(InworldLayoutContext context) {
                AnchorFrame frame = context.environment().anchor();
                FloatPos anchor = frame != null ? frame.screen() : new FloatPos(0.0, 0.0);
                Size size = context.variant().requestedSize();
                FloatRect rect = FloatRect.around(anchor, size.width(), size.height()).translate(12.0, -8.0);
                return ElementProposal.of(context.variant(), anchor, PlacementCandidate.screen(rect));
            }

            @Override
            public void arbitrated(@Nullable InworldPlacement placement, InworldLayouter.Feedback feedback) {
                if (placement != null) {
                    granted.set(placement.screenRect());
                }
            }
        };
        ElementSpec spec = ElementSpec.from(InworldProfile.follow, "nimbus:sidebar").custom(layouter);
        AssembledElement element = PipelineAssembler.create().assemble(spec);
        InworldCoordinator coordinator = InworldCoordinator.withDefaults();
        coordinator.register(element);
        element.beginFrame(LayoutEnvironment.of(854, 480).withAnchor(AnchorFrame.screen(new FloatPos(400.0, 200.0))));
        CoordinationResult result = coordinator.frame(InworldCoordinator.FrameInput.of(854, 480, 0.5, 0.05));
        element.observe(result);
        return granted.get();
    }

    // endregion

    // region pipeline and coordinator

    /**
     * 03-layout: one frame of the assembled pipeline — `PipelineAssembler` resolves the spec's named strategies
     * up front, `beginFrame` feeds the environment, and the returned grant set answers what was presented.
     */
    public static Optional<InworldPlacement> assembleAndDriveFrame() {
        ElementSpec spec = ElementSpec.from(InworldProfile.nameplate, "nimbus:healthbar")
                .withAnchor(AnchorFacet.entity("target", 1.5));
        AssembledElement element = PipelineAssembler.create().assemble(spec);
        InworldCoordinator coordinator = InworldCoordinator.withDefaults();
        coordinator.register(element);
        element.beginFrame(LayoutEnvironment.of(854, 480).withAnchor(AnchorFrame.screen(new FloatPos(400.0, 200.0))));
        CoordinationResult result = coordinator.frame(InworldCoordinator.FrameInput.of(854, 480, 0.5, 0.05));
        return Optional.ofNullable(result.placementOf(spec.id()));
    }

    // endregion

    // region group and stability

    /**
     * 03-layout: group arrangement — the engine runs the group's strategy over the members' anchor projections
     * and returns representatives with their aggregated "+N" as visible units.
     */
    public static GroupLayoutEngine.GroupResult arrangeClusterGroup() {
        InworldGroup group = new InworldGroup(Constants.namespace, "nameplates", "target");
        GroupLayoutEngine engine = GroupLayoutEngine.of(group, ClusterToRepresentative.of());
        return engine.arrange(
            new GroupLayoutEngine.GroupFrame(
                400.0,
                200.0,
                List.of(
                    new GroupLayoutEngine.GroupMember("a", 396.0, 198.0, 60.0, 20.0),
                    new GroupLayoutEngine.GroupMember("b", 404.0, 202.0, 60.0, 20.0),
                    new GroupLayoutEngine.GroupMember("c", 520.0, 300.0, 60.0, 20.0)
                ),
                List.of()
            )
        );
    }

    /**
     * 03-layout: the stability primitives are clock-free — time enters as a parameter. A `SwitchGate` holds a
     * contested switch until the metric dwells, and `PixelStabilizer` latches the drawn pixel.
     */
    public static PixelStabilizer.Output stabilizeLabel(double nowSeconds, double x, double y) {
        SwitchGate<String> gate = new SwitchGate<>(SwitchGate.Config.of(16.0, 2, 2.0, 0), "left", 0.0);
        gate.propose("right", 512.0);
        boolean switched = gate.propose("right", 512.0);
        PixelStabilizer stabilizer = new PixelStabilizer();
        return stabilizer.accept(nowSeconds, switched ? x - 1.0 : x, y);
    }

    // endregion
}
