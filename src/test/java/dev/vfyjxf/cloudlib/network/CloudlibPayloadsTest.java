package dev.vfyjxf.cloudlib.network;

import dev.vfyjxf.cloudlib.api.network.payload.PayloadChannels;
import dev.vfyjxf.cloudlib.network.payload.BlockEntityReversedPacket;
import dev.vfyjxf.cloudlib.network.payload.ContainerContentsPayload;
import dev.vfyjxf.cloudlib.network.payload.ContainerQueryPayload;
import dev.vfyjxf.cloudlib.network.payload.EntityContainerContentsPayload;
import dev.vfyjxf.cloudlib.network.payload.EntityContainerQueryPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeOfferPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeReleasePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRequestPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRevokePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeValuesPayload;
import dev.vfyjxf.cloudlib.network.payload.MenuDataReversedPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadHandler;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CloudlibPayloadsTest {

    @Test
    void allCloudlibPayloadsRegisterAsOptional() {
        RecordingRegistrar registrar = new RecordingRegistrar("cloudlib");
        RegisterPayloadHandlersEvent event = new RegisterPayloadHandlersEvent() {
            @Override
            public PayloadRegistrar registrar(String version) {
                return registrar;
            }
        };

        CloudlibPayloads.register(event);

        Set<ResourceLocation> expected = Set.of(
            ContainerContentsPayload.info.type().id(),
            EntityContainerContentsPayload.info.type().id(),
            ExposeOfferPayload.info.type().id(),
            ExposeValuesPayload.info.type().id(),
            ExposeRevokePayload.info.type().id(),
            MenuDataReversedPacket.info.type().id(),
            BlockEntityReversedPacket.info.type().id(),
            ContainerQueryPayload.info.type().id(),
            EntityContainerQueryPayload.info.type().id(),
            ExposeRequestPayload.info.type().id(),
            ExposeReleasePayload.info.type().id()
        );
        assertEquals(expected, registrar.registeredOptional.keySet());
        for (Map.Entry<ResourceLocation, Boolean> entry : registrar.registeredOptional.entrySet()) {
            assertTrue(entry.getValue(), "CloudLib payload must be registered optional: " + entry.getKey());
        }
    }

    @Test
    void payloadChannelsGracefullySkipWhenPlayerOrConnectionAbsent() {
        assertFalse(PayloadChannels.playerHasChannel(null, ExposeOfferPayload.info.type()));
        assertFalse(PayloadChannels.playerHasChannel(null, ExposeOfferPayload.info.type().id()));
        assertFalse(
            PayloadChannels.sendToPlayerIfSupported(
                null,
                new ContainerContentsPayload(BlockPos.ZERO, List.of())
            )
        );
    }

    private static final class RecordingRegistrar extends PayloadRegistrar {
        private final Map<ResourceLocation, Boolean> registeredOptional = new LinkedHashMap<>();
        private boolean markedOptional;

        RecordingRegistrar(String version) {
            super(version);
        }

        @Override
        public PayloadRegistrar optional() {
            this.markedOptional = true;
            return this;
        }

        @Override
        public <T extends CustomPacketPayload> PayloadRegistrar playToClient(
            CustomPacketPayload.Type<T> type,
            StreamCodec<? super RegistryFriendlyByteBuf, T> reader,
            IPayloadHandler<T> handler
        ) {
            registeredOptional.put(type.id(), markedOptional);
            return this;
        }

        @Override
        public <T extends CustomPacketPayload> PayloadRegistrar playToServer(
            CustomPacketPayload.Type<T> type,
            StreamCodec<? super RegistryFriendlyByteBuf, T> reader,
            IPayloadHandler<T> handler
        ) {
            registeredOptional.put(type.id(), markedOptional);
            return this;
        }

        @Override
        public <T extends CustomPacketPayload> PayloadRegistrar playBidirectional(
            CustomPacketPayload.Type<T> type,
            StreamCodec<? super RegistryFriendlyByteBuf, T> reader,
            IPayloadHandler<T> handler
        ) {
            registeredOptional.put(type.id(), markedOptional);
            return this;
        }
    }
}
