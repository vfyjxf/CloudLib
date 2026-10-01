package dev.vfyjxf.cloudlib.api.ui.sync.menu;

import dev.vfyjxf.cloudlib.Constants;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

public interface MenuProviderType<P> {

    static ResourceLocation createId(String id) {
        return ResourceLocation.fromNamespaceAndPath(Constants.namespace, id);
    }

    ResourceLocation id();

    Class<P> typeToken();

    @Nullable
    <T> T findAccessor(P provider, Class<T> accessorType);

    void writeProvider(P provider, RegistryFriendlyByteBuf byteBuf);

    @Nullable
    P readProvider(Player player, RegistryFriendlyByteBuf byteBuf);
}
