package net.minecraft.resources;

/** Test fixture: a domain type whose toString is stable and part of its contract. */
public final class ResourceLocation {

    private final String namespace;
    private final String path;

    public ResourceLocation(String namespace, String path) {
        this.namespace = namespace;
        this.path = path;
    }

    public static ResourceLocation parse(String value) {
        int separator = value.indexOf(':');
        return separator < 0
                ? new ResourceLocation("minecraft", value)
                : new ResourceLocation(value.substring(0, separator), value.substring(separator + 1));
    }

    @Override
    public String toString() {
        return namespace + ":" + path;
    }
}
