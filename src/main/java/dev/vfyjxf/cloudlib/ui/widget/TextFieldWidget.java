package dev.vfyjxf.cloudlib.ui.widget;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vfyjxf.cloudlib.api.event.EventDispatch;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionInfoCollector;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionProperty;
import dev.vfyjxf.cloudlib.api.ui.texture.ColorTexture;
import dev.vfyjxf.cloudlib.api.ui.texture.VisualTexture;
import dev.vfyjxf.cloudlib.ui.Textures;
import dev.vfyjxf.taffy.geometry.FloatSize;
import net.minecraft.client.gui.Font;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.function.Consumer;

/**
 * Single-line text input with cursor.
 */
public class TextFieldWidget extends Widget {

    // region state

    private String text = "";
    private String placeholder = "";
    private int maxLength = 256;
    private int cursorPos = 0;
    private int selectionStart = -1;
    private boolean editable = true;
    private long cursorBlinkTime = 0;

    // endregion

    // region colors

    private int textColor = 0xFF3F3F3F;
    private int placeholderColor = 0xFF8B8B8B;
    private int cursorColor = 0xFF3F3F3F;

    // endregion

    // region textures

    /** {@code cursor-color} — the caret ink a theme may declare. */
    static final String propCursorColor = "cursor-color";

    private VisualTexture backgroundTexture = Textures.inset;
    private VisualTexture borderTexture = new ColorTexture(0x00000000);

    // endregion

    // region callbacks

    private @Nullable Consumer<String> onTextChanged;
    private @Nullable Consumer<String> onEnterPressed;

    // endregion

    // region factory

    public static TextFieldWidget create() {
        return new TextFieldWidget();
    }

    public static TextFieldWidget create(String text) {
        return new TextFieldWidget().setText(text);
    }

    private TextFieldWidget() {
        setFocusable(true);
        // tick() drives the cursor blink.
        setTickable(true);

        onMount((scene, context, handle) -> {
            scene.layoutTree().setMeasureFunc(nodeId(), (style, availableSpace) -> {
                var font = context.font();
                if (font == null) {
                    return new FloatSize(Math.max(text.length(), placeholder.length()) * 6 + 8, 15);
                }
                int textWidth = Math.max(font.width(text), font.width(placeholder));
                return new FloatSize(textWidth + 8, font.lineHeight + 6);
            });
        });

        setupInputHandlers();
    }

    // endregion

    // region input

    private void setupInputHandlers() {
        onMouseClick((input, clickCount, context) -> {
            if (!editable) return EventDispatch.pass;
            var font = context().font();
            // input coords are scene-space — convert to local for the caret hit test
            int clickX = (int) sceneToLocal(input.mouseX(), input.mouseY()).x() - 4;
            int pos = 0;
            int width = 0;
            for (int i = 0; i < text.length(); i++) {
                int charWidth = font.width(String.valueOf(text.charAt(i)));
                if (width + charWidth / 2 > clickX) break;
                width += charWidth;
                pos++;
            }
            cursorPos = pos;
            selectionStart = -1;
            return EventDispatch.consumed;
        });

        onKeyPressed((input, context) -> {
            if (!editable || !focused()) return EventDispatch.pass;
            int keyCode = input.key().getValue();

            if (keyCode == InputConstants.KEY_BACKSPACE && cursorPos > 0) {
                text = text.substring(0, cursorPos - 1) + text.substring(cursorPos);
                cursorPos--;
                notifyTextChanged();
            } else if (keyCode == InputConstants.KEY_DELETE && cursorPos < text.length()) {
                text = text.substring(0, cursorPos) + text.substring(cursorPos + 1);
                notifyTextChanged();
            } else if (keyCode == InputConstants.KEY_LEFT && cursorPos > 0) {
                cursorPos--;
            } else if (keyCode == InputConstants.KEY_RIGHT && cursorPos < text.length()) {
                cursorPos++;
            } else if (keyCode == InputConstants.KEY_HOME) {
                cursorPos = 0;
            } else if (keyCode == InputConstants.KEY_END) {
                cursorPos = text.length();
            } else if (isEnter(keyCode) && onEnterPressed != null) {
                onEnterPressed.accept(text);
            }
            return EventDispatch.consumed;
        });

        onCharTyped((codePoint, modifiers, context) -> {
            if (!editable || !focused()) return EventDispatch.pass;
            if (Character.isISOControl(codePoint)) return EventDispatch.pass;

            if (text.length() < maxLength) {
                text = text.substring(0, cursorPos) + codePoint + text.substring(cursorPos);
                cursorPos++;
                notifyTextChanged();
            }
            return EventDispatch.consumed;
        });
    }

    private void notifyTextChanged() {
        if (onTextChanged != null) {
            onTextChanged.accept(text);
        }
    }

    /** Enter, on the main block or the numpad. */
    private static boolean isEnter(int keyCode) {
        return keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER;
    }

    // endregion

    // region configuration

    public String text() {
        return text;
    }

    public TextFieldWidget setText(String text) {
        this.text = text;
        this.cursorPos = Math.min(cursorPos, this.text.length());
        return this;
    }

    public String placeholder() {
        return placeholder;
    }

    public TextFieldWidget setPlaceholder(String placeholder) {
        this.placeholder = placeholder;
        return this;
    }

    public int maxLength() {
        return maxLength;
    }

    public TextFieldWidget setMaxLength(int maxLength) {
        this.maxLength = maxLength;
        return this;
    }

    public boolean editable() {
        return editable;
    }

    public TextFieldWidget setEditable(boolean editable) {
        if (this.editable != editable) {
            this.editable = editable;
            markStyleDirty();
        }
        return this;
    }

    /**
     * A field nobody can type into is the disabled one: {@link #editable()} is
     * part of the selector surface, so a read-only field reports
     * {@code :disabled} rather than claiming to be enabled.
     */
    @Override
    public Set<String> styleStates() {
        Set<String> states = super.styleStates();
        if (!editable) {
            states.remove("enabled");
            states.add("disabled");
        }
        return states;
    }

    public TextFieldWidget onTextChanged(@Nullable Consumer<String> callback) {
        this.onTextChanged = callback;
        return this;
    }

    public TextFieldWidget onEnterPressed(@Nullable Consumer<String> callback) {
        this.onEnterPressed = callback;
        return this;
    }

    public TextFieldWidget setTextColor(int color) {
        this.textColor = color;
        return this;
    }

    public TextFieldWidget setPlaceholderColor(int color) {
        this.placeholderColor = color;
        return this;
    }

    public TextFieldWidget setBackgroundTexture(VisualTexture texture) {
        this.backgroundTexture = texture;
        return this;
    }

    public TextFieldWidget setBorderTexture(VisualTexture texture) {
        this.borderTexture = texture;
        return this;
    }

    // endregion

    // region lifecycle

    @Override
    public void tick() {
        super.tick();
        cursorBlinkTime++;
    }

    // endregion

    // region rendering

    @Override
    protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
        canvas.texture(backgroundTexture, 0, 0, width(), height());

        // Border
        int bw = 1;
        canvas.texture(borderTexture, 0, 0, width(), bw);
        canvas.texture(borderTexture, 0, height() - bw, width(), bw);
        canvas.texture(borderTexture, 0, 0, bw, height());
        canvas.texture(borderTexture, width() - bw, 0, bw, height());

        var font = context().font();
        int padding = 4;
        int innerWidth = Math.max(0, width() - padding * 2);
        int textY = (height() - font.lineHeight) / 2;
        if (innerWidth <= 0 || height() <= 2) {
            return;
        }

        canvas.withClip(padding, 1, innerWidth, height() - 2, () -> {
            if (text.isEmpty() && !placeholder.isEmpty() && !focused()) {
                String shown = font.width(placeholder) <= innerWidth
                        ? placeholder
                        : fitPlaceholder(font, placeholder, innerWidth);
                canvas.text(shown, padding, textY, placeholderColor, false);
                return;
            }
            int safeCursor = Math.max(0, Math.min(cursorPos, text.length()));
            int caretOffset = font.width(text.substring(0, safeCursor));
            int scrollX = Math.max(0, caretOffset - Math.max(0, innerWidth - 2));
            canvas.text(text, padding - scrollX, textY, textColor, false);
            if (focused() && editable && (cursorBlinkTime / 10) % 2 == 0) {
                int cursorX = padding + caretOffset - scrollX;
                canvas.fill(cursorX, textY - 1, 1, font.lineHeight + 2, caretColor());
            }
        });
    }

    private static String fitPlaceholder(Font font, String value, int maxWidth) {
        int ellipsisW = font.width("...");
        if (maxWidth <= ellipsisW) {
            return font.plainSubstrByWidth(value, maxWidth);
        }
        return font.plainSubstrByWidth(value, maxWidth - ellipsisW).stripTrailing() + "...";
    }

    /**
     * The caret's ink — a theme's {@code cursor-color} when it declares one,
     * else the code colour at full alpha.
     */
    int caretColor() {
        Integer themed = style().visualContext().getProperty(propCursorColor, Integer.class);
        return themed != null ? themed : 0xFF000000 | cursorColor;
    }

    // endregion

    // region inspection

    @Override
    public void collectInspectionInfo(InspectionInfoCollector collector) {
        super.collectInspectionInfo(collector);
        collector.addWithDefault(
            "text",
            text.isEmpty() ? "(empty)" : truncate(text, 20),
            "(empty)",
            InspectionProperty.categoryData
        );
        collector.addWithDefault("textLength", text.length(), 0, InspectionProperty.categoryData);
        collector.addWithDefault("cursorPos", cursorPos, 0, InspectionProperty.categoryData);
        collector.addWithDefault("maxLength", maxLength, 256, InspectionProperty.categoryData);
        collector.addWithDefault("editable", editable, true, InspectionProperty.categoryState);
        if (!placeholder.isEmpty()) {
            collector.add("placeholder", placeholder, InspectionProperty.categoryVisual);
        }
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }

    // endregion
}
