package dev.vfyjxf.cloudlib.api.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamDecoder;

public interface FlowDecoder<T> extends StreamDecoder<RegistryFriendlyByteBuf, T> {

    static <T> FlowDecoder<T> encoder(FlowDecoder<T> decoder) {
        return decoder;
    }

    static <T> FlowDecoder<T> of(StreamDecoder<? super FriendlyByteBuf, T> decoder) {
        return decoder::decode;
    }

    @Override
    T decode(RegistryFriendlyByteBuf byteBuf);
}
