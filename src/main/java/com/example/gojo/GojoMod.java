package com.example.gojo;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.network.ServerPlayerEntity;

public class GojoMod implements ModInitializer {

    @Override
    public void onInitialize() {
        ModEffects.register();

        // Сетевые пакеты
        PayloadTypeRegistry.playC2S().register(AbilityPayload.ID, AbilityPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(EnergyPayload.ID, EnergyPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(FxPayload.ID, FxPayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(AbilityPayload.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            int action = payload.action();
            context.server().execute(() -> GojoManager.use(player, action));
        });

        // Бесконечность: отмена любого урона (кроме пустоты и /kill)
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (source.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
                return true;
            }
            return !entity.hasStatusEffect(ModEffects.INFINITY);
        });

        ServerTickEvents.END_SERVER_TICK.register(GojoManager::tick);
    }
}
