package com.example.gojo;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Сервер -> клиент: сколько энергии и какие режимы включены (для HUD). */
public record EnergyPayload(float energy, boolean infinity, boolean sixEyes) implements CustomPayload {
    public static final CustomPayload.Id<EnergyPayload> ID =
            new CustomPayload.Id<>(Identifier.of("gojo", "energy"));

    public static final PacketCodec<RegistryByteBuf, EnergyPayload> CODEC =
            PacketCodec.tuple(
                    PacketCodecs.FLOAT, EnergyPayload::energy,
                    PacketCodecs.BOOL, EnergyPayload::infinity,
                    PacketCodecs.BOOL, EnergyPayload::sixEyes,
                    EnergyPayload::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
