package dev.vfyjxf.cloudlib.util;

import dev.vfyjxf.cloudlib.api.math.FloatPos;
import dev.vfyjxf.cloudlib.api.math.Pos;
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

import java.util.List;

public final class ScreenUtil {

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
