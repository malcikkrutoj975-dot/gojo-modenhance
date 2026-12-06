package com.example.gojo;

import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectCategory;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.Identifier;

public class ModEffects {

    public static class InfinityEffect extends StatusEffect {
        public InfinityEffect() {
            super(StatusEffectCategory.BENEFICIAL, 0x66CCFF);
        }
    }

    public static final RegistryEntry<StatusEffect> INFINITY = Registry.registerReference(
            Registries.STATUS_EFFECT,
            Identifier.of("gojo", "infinity"),
            new InfinityEffect());

    public static void register() {
        // вызов нужен, чтобы класс загрузился и эффект зарегистрировался
    }
}
