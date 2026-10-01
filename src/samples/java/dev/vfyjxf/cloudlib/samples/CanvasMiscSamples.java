package dev.vfyjxf.cloudlib.samples;

import dev.vfyjxf.cloudlib.Constants;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionInfoCollector;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionProperty;
import dev.vfyjxf.cloudlib.api.ui.overlay.OverlayEntry;
import dev.vfyjxf.cloudlib.api.ui.overlay.OverlayExclusion;
import dev.vfyjxf.cloudlib.api.ui.overlay.OverlayProvider;
import dev.vfyjxf.cloudlib.api.ui.scroll.ScrollDirection;
import dev.vfyjxf.cloudlib.api.ui.scroll.ScrollEffect;
import dev.vfyjxf.cloudlib.api.ui.scroll.ScrollState;
import dev.vfyjxf.cloudlib.api.ui.style.VisualContext;
import dev.vfyjxf.cloudlib.api.ui.texture.BuiltInTextures;
import dev.vfyjxf.cloudlib.api.ui.texture.CircleTexture;
import dev.vfyjxf.cloudlib.api.ui.texture.ColorTexture;
import dev.vfyjxf.cloudlib.api.ui.texture.CompositeTexture;
import dev.vfyjxf.cloudlib.api.ui.texture.Easing;
import dev.vfyjxf.cloudlib.api.ui.texture.GradientTexture;
import dev.vfyjxf.cloudlib.api.ui.texture.NineSliceTexture;
import dev.vfyjxf.cloudlib.api.ui.texture.ProgressTexture;
import dev.vfyjxf.cloudlib.api.ui.texture.TintedTexture;
import dev.vfyjxf.cloudlib.api.ui.texture.TweenAnimation;
import dev.vfyjxf.cloudlib.api.ui.texture.VisualTexture;
import dev.vfyjxf.cloudlib.api.ui.tooltip.Tooltip;
import dev.vfyjxf.cloudlib.api.ui.tooltip.TooltipEntry;
import dev.vfyjxf.cloudlib.api.ui.tooltip.TooltipFinder;
import dev.vfyjxf.cloudlib.api.ui.tooltip.TooltipLocator;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Samples for 11-canvas-misc — canvas primitives, textures, scroll, tooltip, overlay and debug.
 */
public final class CanvasMiscSamples {

    private CanvasMiscSamples() {}

    // region samples

    /** 11-canvas-misc: batched primitives, a subtree tint scope and a clip scope on SceneCanvas. */
    public static void canvasPrimitives(GuiGraphics graphics) {
        SceneCanvas canvas = SceneCanvas.create(graphics);
        canvas.fill(0, 0, 120, 40, 0xFF202020)
                .fillGradient(0, 0, 120, 8, 0xFF3A6EA5, 0xFF3A6EA5, 0xFF101820, 0xFF101820)
                .strokeRect(0, 0, 120, 40, 0xFF808080).roundedRect(4, 12, 112, 24, 3f, 0xFF2B2B2B, 1f, 0xFF000000)
                .text("CloudLib", 8, 20, 0xFFFFFFFF, false).line(0, 40, 120, 0, 1f, 0x40FFFFFF);
        canvas.scoped(4, 12, 56, 24, () -> canvas.color(0x80FFFFFF).fill(0, 0, 56, 24, 0xFFFFFFFF).resetColor());
        canvas.flushBatch();
    }

    /** 11-canvas-misc: a nine-slice wrap, a tint modifier and a layered composite texture. */
    public static VisualTexture textureVocabulary() {
        BuiltInTextures.init();
        NineSliceTexture panel = BuiltInTextures.Ore.btnDefault.withWrap(NineSliceTexture.Wrap.stretch);
        TintedTexture hover = TintedTexture.of(panel, 0xC0FFFFFF);
        int composed = VisualTexture.multiply(0xFF3A6EA5, 0xC0FFFFFF);
        return CompositeTexture.builder().add(new ColorTexture(composed)).add(panel).addIf(true, hover).build();
    }

    /** 11-canvas-misc: generator textures — a gradient bar clipped by an eased animation, set as a widget background. */
    public static VisualContext generatedTexture() {
        GradientTexture fill = GradientTexture.vertical(0xFF4CAF50, 0xFF1B5E20, 24);
        TweenAnimation<Float> grow = TweenAnimation.ofFloat(0f, 1f, 0.8f, Easing.QUAD_OUT);
        grow.play();
        ProgressTexture bar = ProgressTexture.horizontal(new ColorTexture(0x80000000), fill, 64, 8, grow);
        VisualContext context = new VisualContext();
        context.setBackground(bar);
        context.setIcon(CircleTexture.ring(0xFFFFFFFF, 1));
        return context;
    }

    /** 11-canvas-misc: a configured ScrollState wrapped in the effect a composite widget mounts. */
    public static ScrollEffect scrollableContent() {
        ScrollState state = ScrollState.create(ScrollDirection.vertical).scrollSpeed(12).smooth(true).smoothSpeed(0.3f)
                .scrollbarWidth(8).minThumbSize(16).thumbTexture(new ColorTexture(0xFFAAAAAA))
                .trackTexture(new ColorTexture(0x80000000));
        state.scrollBy(0, 24);
        return ScrollEffect.of(state);
    }

    /** 11-canvas-misc: a marked tooltip whose section is inserted relative to an existing entry. */
    public static Tooltip tooltipWithSections() {
        Tooltip tooltip = Tooltip.create().add(Component.literal("Iron Pickaxe"), Tooltip.title)
                .add(Component.literal("Damage: +3"), Tooltip.body)
                .add(Component.literal("Hold Shift for more"), Tooltip.footer);
        tooltip.addTransform(extra -> extra.add(Component.literal("Mining level: 2"), Tooltip.extra));
        return tooltip
                .insert(
                    Component.literal("Durability: 120/250"),
                    Tooltip.description,
                    TooltipLocator.after(
                        TooltipFinder.entry(
                            entry -> entry instanceof TooltipEntry.TextEntry(var text)
                                    && text.getString().startsWith("Damage")
                        )
                    ).matchLast().offset(1)
                );
    }

    /** 11-canvas-misc: a screen-scoped overlay entry whose widget the provider creates on demand. */
    public static OverlayEntry<WidgetGroup<Widget>> screenOverlayEntry() {
        Namespace id = Namespace.of(Constants.namespace, "hud/status");
        OverlayProvider<WidgetGroup<Widget>> provider = context -> {
            if (!context.is(Screen.class)) {
                return null;
            }
            return new WidgetGroup<>();
        };
        OverlayExclusion<WidgetGroup<Widget>> exclusion = (widget, context) -> List.of(new Rect2i(0, 0, 80, 24));
        return OverlayEntry.screen(id, provider, exclusion);
    }

    /** 11-canvas-misc: the inspection properties a widget contributes to the debug overlay. */
    public static InspectionInfoCollector debugInspection(Widget widget) {
        InspectionInfoCollector collector = InspectionInfoCollector.from(widget);
        collector.add("type", widget.getClass().getSimpleName(), InspectionProperty.categoryBasic);
        collector.addWithDefault("layers", 1, 0, InspectionProperty.categoryLayout);
        return collector;
    }

    // endregion
}
