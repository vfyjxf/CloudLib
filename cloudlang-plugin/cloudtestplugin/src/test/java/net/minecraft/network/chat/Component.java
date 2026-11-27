package net.minecraft.network.chat;

/** Test fixture: the parts of the real Component these checks read. */
public class Component {

    private final String text;

    protected Component(String text) {
        this.text = text;
    }

    public static Component literal(String text) {
        return new Component(text);
    }

    public static Component translatable(String key, Object... arguments) {
        return new Component(key);
    }

    public String getString() {
        return text;
    }
}
