package com.example.gojo;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Сервер -> клиент: эффекты на экране (тряска камеры, вспышки, затемнение). */
public record FxPayload(int kind, int ticks, float power, int rgb) implements CustomPayload {
    public static final int SHAKE = 0;    // тряска камеры (power = сила в градусах)
    public static final int FLASH = 1;    // вспышка цветом rgb, плавно гаснет
    public static final int OVERLAY = 2;  // затемнение/тонировка цветом rgb на ticks тиков

    public static final CustomPayload.Id<FxPayload> ID =
            new CustomPayload.Id<>(Identifier.of("gojo", "fx"));

    public static final PacketCodec<RegistryByteBuf, FxPayload> CODEC =
            PacketCodec.tuple(
                    PacketCodecs.INTEGER, FxPayload::kind,
                    PacketCodecs.INTEGER, FxPayload::ticks,
                    PacketCodecs.FLOAT, FxPayload::power,
                    PacketCodecs.INTEGER, FxPayload::rgb,
                    FxPayload::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
