package com.example.gojo;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Клиент -> сервер: "использовать способность номер action". */
public record AbilityPayload(int action) implements CustomPayload {
    public static final CustomPayload.Id<AbilityPayload> ID =
            new CustomPayload.Id<>(Identifier.of("gojo", "ability"));

    public static final PacketCodec<RegistryByteBuf, AbilityPayload> CODEC =
            PacketCodec.tuple(PacketCodecs.INTEGER, AbilityPayload::action, AbilityPayload::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
