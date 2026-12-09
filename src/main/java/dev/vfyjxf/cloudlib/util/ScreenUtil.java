package dev.vfyjxf.cloudlib.util;

import dev.vfyjxf.cloudlib.api.math.FloatPos;
import dev.vfyjxf.cloudlib.api.math.Pos;
import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.base.UiScaleScope;
import dev.vfyjxf.cloudlib.api.ui.base.UiViewportScale;
import dev.vfyjxf.cloudlib.api.ui.tooltip.Tooltip;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import org.joml.Matrix4f;
import org.joml.Vector2ic;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

import java.util.List;

public final class ScreenUtil {

    private static final int pinnedAccentBorder = 0xCC63BCFC;

    public static double getMouseX() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.mouseHandler == null) return 0;
        MouseHandler mouseHelper = minecraft.mouseHandler;
        var window = minecraft.getWindow();
        double scale = (double) window.getGuiScaledWidth() / (double) window.getScreenWidth();
        double mcGuiX = mouseHelper.xpos() * scale;
        UiViewportScale active = UiScaleScope.current();
        return active != null ? active.toLogicalX(mcGuiX) : mcGuiX;
    }

    public static double getMouseY() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.mouseHandler == null) return 0;
        MouseHandler mouseHelper = minecraft.mouseHandler;
        var window = minecraft.getWindow();
        double scale = (double) window.getGuiScaledHeight() / (double) window.getScreenHeight();
        double mcGuiY = mouseHelper.ypos() * scale;
        UiViewportScale active = UiScaleScope.current();
        return active != null ? active.toLogicalY(mcGuiY) : mcGuiY;
    }

    public static FloatPos getMousePos() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.mouseHandler == null) return new FloatPos(0, 0);
        MouseHandler mouseHelper = minecraft.mouseHandler;
        var window = minecraft.getWindow();
        double scaleX = (double) window.getGuiScaledWidth() / (double) window.getScreenWidth();
        double scaleY = (double) window.getGuiScaledHeight() / (double) window.getScreenHeight();
        double mouseX = mouseHelper.xpos() * scaleX;
        double mouseY = mouseHelper.ypos() * scaleY;
        UiViewportScale active = UiScaleScope.current();
        if (active != null) {
            return new FloatPos(active.toLogicalX(mouseX), active.toLogicalY(mouseY));
        }
        return new FloatPos(mouseX, mouseY);
    }

    public static Pos ofMouse() {
        return new Pos((int) getMouseX(), (int) getMouseY());
    }

    /**
     * Enables a scissor rectangle in the current {@link GuiGraphics#pose()} coordinate space.
     */
    public static void enablePoseScissor(GuiGraphics graphics, int x0, int y0, int x1, int y1) {
        enablePoseScissor(graphics, graphics.pose().last().pose(), x0, y0, x1, y1);
    }

    /**
     * Enables a scissor rectangle on {@code target} after transforming corners by {@code pose}.
     */
    public static void enablePoseScissor(GuiGraphics target, Matrix4f pose, int x0, int y0, int x1, int y1) {
        Vector4f min = pose.transform(new Vector4f(x0, y0, 0f, 1f));
        Vector4f max = pose.transform(new Vector4f(x1, y1, 0f, 1f));
        int left = Math.round(Math.min(min.x(), max.x()));
        int top = Math.round(Math.min(min.y(), max.y()));
        int right = Math.round(Math.max(min.x(), max.x()));
        int bottom = Math.round(Math.max(min.y(), max.y()));
        target.enableScissor(left, top, right, bottom);
    }

    /**
     * Resolved layout geometry for a rendered or Shift-pinned {@link Tooltip}.
     */
    public record TooltipLayout(
        Font font,
        ItemStack stackValue,
        List<ClientTooltipComponent> components,
        int x,
        int y,
        int width,
        int height,
        int[] componentYOffsets,
        int[] componentHeights
    ) {
        public Rect outerBounds() {
            return new Rect(x - 4, y - 4, width + 8, height + 8);
        }
    }

    /**
     * Computes the laid-out position and component metrics of {@code tooltip} within the given
     * logical viewport, without rendering it yet. Used by Shift-pinned interactive tooltips so
     * hit-testing and rendering share exact coordinates.
     */
    public static @Nullable TooltipLayout layoutTooltip(
        Tooltip tooltip,
        int anchorX,
        int anchorY,
        int viewportWidth,
        int viewportHeight
    ) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || tooltip.isEmpty()) {
            return null;
        }
        Font fallbackFont = minecraft.font;
        var tooltipStack = tooltip.stack();
        ItemStack stackValue = ItemStack.EMPTY;
        if (tooltipStack != null) {
            stackValue = tooltipStack.asStack();
            fallbackFont = tooltipStack.resolveFont(fallbackFont);
        }
        int vw = viewportWidth > 0 ? viewportWidth : minecraft.getWindow().getGuiScaledWidth();
        int vh = viewportHeight > 0 ? viewportHeight : minecraft.getWindow().getGuiScaledHeight();

        List<ClientTooltipComponent> components = ClientHooks.gatherTooltipComponentsFromElements(
            stackValue,
            tooltip.toVanilla(),
            anchorX,
            vw,
            vh,
            fallbackFont
        );
        if (components.isEmpty()) {
            return null;
        }
        int width = 0;
        int height = components.size() == 1 ? -2 : 0;
        int[] yOffsets = new int[components.size()];
        int[] heights = new int[components.size()];
        int cursorY = 0;
        for (int i = 0; i < components.size(); i++) {
            ClientTooltipComponent component = components.get(i);
            int cw = component.getWidth(fallbackFont);
            int ch = component.getHeight();
            if (cw > width) {
                width = cw;
            }
            yOffsets[i] = cursorY;
            heights[i] = ch;
            cursorY += ch + (i == 0 ? 2 : 0);
            height += ch;
        }
        Vector2ic pos = DefaultTooltipPositioner.INSTANCE
                .positionTooltip(vw, vh, anchorX, anchorY, width, height);
        return new TooltipLayout(
            fallbackFont,
            stackValue,
            List.copyOf(components),
            pos.x(),
            pos.y(),
            width,
            height,
            yOffsets,
            heights
        );
    }

    /**
     * Renders a pre-computed {@link TooltipLayout} at its frozen coordinates. When {@code pinned}
     * is {@code true}, draws a subtle accent top edge indicating the tooltip is interactive.
     */
    public static void renderTooltipLayout(GuiGraphics graphics, TooltipLayout layout, boolean pinned) {
        Font font = layout.font();
        List<ClientTooltipComponent> components = layout.components();
        if (components.isEmpty()) {
            return;
        }
        int x = layout.x();
        int y = layout.y();
        int tooltipWidth = layout.width();
        int tooltipHeight = layout.height();
        graphics.pose().pushPose();
        try {
            RenderTooltipEvent.Color colorEvent = ClientHooks.onRenderTooltipColor(
                layout.stackValue(),
                graphics,
                x,
                y,
                font,
                components
            );
            int borderStart = pinned ? pinnedAccentBorder : colorEvent.getBorderStart();
            int borderEnd = colorEvent.getBorderEnd();
            graphics.drawManaged(
                () -> TooltipRenderUtil.renderTooltipBackground(
                    graphics,
                    x,
                    y,
                    tooltipWidth,
                    tooltipHeight,
                    400,
                    colorEvent.getBackgroundStart(),
                    colorEvent.getBackgroundEnd(),
                    borderStart,
                    borderEnd
                )
            );
            graphics.pose().translate(0.0F, 0.0F, 400.0F);
            int lineY = y;
            for (int i = 0; i < components.size(); i++) {
                ClientTooltipComponent component = components.get(i);
                component.renderText(font, x, lineY, graphics.pose().last().pose(), graphics.bufferSource());
                lineY += component.getHeight() + (i == 0 ? 2 : 0);
            }
            lineY = y;
            for (int i = 0; i < components.size(); i++) {
                ClientTooltipComponent component = components.get(i);
                component.renderImage(font, x, lineY, graphics);
                lineY += component.getHeight() + (i == 0 ? 2 : 0);
            }
            graphics.flush();
        } finally {
            graphics.pose().popPose();
        }
    }

    /**
     * Renders a secondary tooltip beside a pinned parent tooltip without obscuring it.
     */
    public static void renderNestedTooltip(
        GuiGraphics graphics,
        Tooltip nested,
        Rect parentBounds,
        int mouseX,
        int mouseY,
        int viewportWidth,
        int viewportHeight
    ) {
        TooltipLayout probe = layoutTooltip(nested, mouseX, mouseY, viewportWidth, viewportHeight);
        if (probe == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        int vw = viewportWidth > 0 ? viewportWidth : (mc != null ? mc.getWindow().getGuiScaledWidth() : 320);
        int vh = viewportHeight > 0 ? viewportHeight : (mc != null ? mc.getWindow().getGuiScaledHeight() : 240);
        int rightSpace = vw - (parentBounds.x() + parentBounds.width()) - 8;
        int nx;
        if (rightSpace >= probe.width() + 8) {
            nx = parentBounds.x() + parentBounds.width() + 6;
        } else {
            nx = Math.max(4, parentBounds.x() - probe.width() - 8);
        }
        int ny = Math.max(4, Math.min(vh - probe.height() - 6, mouseY - 4));
        TooltipLayout positioned = new TooltipLayout(
            probe.font(),
            probe.stackValue(),
            probe.components(),
            nx,
            ny,
            probe.width(),
            probe.height(),
            probe.componentYOffsets(),
            probe.componentHeights()
        );
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 120.0F);
        try {
            renderTooltipLayout(graphics, positioned, false);
        } finally {
            graphics.pose().popPose();
        }
    }

    /**
     * Renders a CloudLib {@link Tooltip}. When invoked inside a non-identity {@link UiScaleScope},
     * uses a zero-mixin viewport-aware tooltip pipeline that clamps against the scaled logical
     * viewport and flushes while the scaled {@link GuiGraphics#pose()} is active.
     */
    public static void renderTooltip(GuiGraphics graphics, Tooltip tooltip, int mouseX, int mouseY) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) return;
        Font font = minecraft.font;
        var tooltipStack = tooltip.stack();
        ItemStack stackValue = ItemStack.EMPTY;
        if (tooltipStack != null) {
            stackValue = tooltipStack.asStack();
            font = tooltipStack.resolveFont(font);
        }
        UiViewportScale active = UiScaleScope.current();
        if (active == null || active.isIdentity()) {
            graphics.renderComponentTooltipFromElements(font, tooltip.toVanilla(), mouseX, mouseY, stackValue);
            return;
        }
        renderScaledTooltip(
            graphics,
            font,
            tooltip,
            stackValue,
            mouseX,
            mouseY,
            active.logicalWidth(),
            active.logicalHeight()
        );
    }

    private static void renderScaledTooltip(
        GuiGraphics graphics,
        Font fallbackFont,
        Tooltip tooltip,
        ItemStack stackValue,
        int mouseX,
        int mouseY,
        int viewportWidth,
        int viewportHeight
    ) {
        List<ClientTooltipComponent> components = ClientHooks.gatherTooltipComponentsFromElements(
            stackValue,
            tooltip.toVanilla(),
            mouseX,
            viewportWidth,
            viewportHeight,
            fallbackFont
        );
        if (components.isEmpty()) {
            return;
        }
        ClientTooltipPositioner defaultPositioner = DefaultTooltipPositioner.INSTANCE;
        RenderTooltipEvent.Pre preEvent = ClientHooks.onRenderTooltipPre(
            stackValue,
            graphics,
            mouseX,
            mouseY,
            viewportWidth,
            viewportHeight,
            components,
            fallbackFont,
            defaultPositioner
        );
        if (preEvent.isCanceled()) {
            return;
        }
        Font font = preEvent.getFont();
        int width = 0;
        int height = components.size() == 1 ? -2 : 0;
        for (ClientTooltipComponent component : components) {
            int cw = component.getWidth(font);
            if (cw > width) {
                width = cw;
            }
            height += component.getHeight();
        }
        int tooltipWidth = width;
        int tooltipHeight = height;
        Vector2ic pos = preEvent.getTooltipPositioner()
                .positionTooltip(viewportWidth, viewportHeight, preEvent.getX(), preEvent.getY(), tooltipWidth, tooltipHeight);
        int x = pos.x();
        int y = pos.y();
        graphics.pose().pushPose();
        try {
            RenderTooltipEvent.Color colorEvent = ClientHooks.onRenderTooltipColor(
                stackValue,
                graphics,
                x,
                y,
                font,
                components
            );
            graphics.drawManaged(
                () -> TooltipRenderUtil.renderTooltipBackground(
                    graphics,
                    x,
                    y,
                    tooltipWidth,
                    tooltipHeight,
                    400,
                    colorEvent.getBackgroundStart(),
                    colorEvent.getBackgroundEnd(),
                    colorEvent.getBorderStart(),
                    colorEvent.getBorderEnd()
                )
            );
            graphics.pose().translate(0.0F, 0.0F, 400.0F);
            int lineY = y;
            for (int i = 0; i < components.size(); i++) {
                ClientTooltipComponent component = components.get(i);
                component.renderText(font, x, lineY, graphics.pose().last().pose(), graphics.bufferSource());
                lineY += component.getHeight() + (i == 0 ? 2 : 0);
            }
            lineY = y;
            for (int i = 0; i < components.size(); i++) {
                ClientTooltipComponent component = components.get(i);
                component.renderImage(font, x, lineY, graphics);
                lineY += component.getHeight() + (i == 0 ? 2 : 0);
            }
            graphics.flush();
        } finally {
            graphics.pose().popPose();
        }
    }
}
