package com.example.gojo.client;

import com.example.gojo.AbilityPayload;
import com.example.gojo.EnergyPayload;
import com.example.gojo.FxPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

public class GojoModClient implements ClientModInitializer {

    private static float energy = 1000f;
    private static final float MAX = 1000f;
    private static boolean infinity = false;
    private static boolean sixEyes = false;

    // Тряска камеры
    private static int shakeTicks = 0;
    private static int shakeTotal = 1;
    private static float shakePower = 0f;
    private static float offYaw = 0f;
    private static float offPitch = 0f;

    // Вспышка / затемнение
    private static int overlayKind = 0;   // 1 = вспышка, 2 = затемнение
    private static int overlayTicks = 0;
    private static int overlayTotal = 1;
    private static int overlayRgb = 0xFFFFFF;

    // Порядок = номера способностей в GojoManager:
    // 0 Бесконечность, 1 Шесть глаз, 2 Синий, 3 Красный, 4 Фиолетовый, 5 Домен, 6 Телепорт, 7 RCT
    private static final String[] NAMES = {"infinity", "six_eyes", "blue", "red", "purple", "domain", "teleport", "rct"};
    private static final int[] DEFAULT_KEYS = {
            GLFW.GLFW_KEY_Z, GLFW.GLFW_KEY_N, GLFW.GLFW_KEY_X, GLFW.GLFW_KEY_C,
            GLFW.GLFW_KEY_V, GLFW.GLFW_KEY_B, GLFW.GLFW_KEY_G, GLFW.GLFW_KEY_H
    };

    @Override
    public void onInitializeClient() {
        KeyBinding[] keys = new KeyBinding[NAMES.length];
        for (int i = 0; i < NAMES.length; i++) {
            keys[i] = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                    "key.gojo." + NAMES[i], InputUtil.Type.KEYSYM, DEFAULT_KEYS[i], "category.gojo"));
        }

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            ClientPlayerEntity player = client.player;
            if (player == null) {
                offYaw = 0f;
                offPitch = 0f;
                return;
            }

            for (int i = 0; i < keys.length; i++) {
                while (keys[i].wasPressed()) {
                    ClientPlayNetworking.send(new AbilityPayload(i));
                }
            }

            // Тряска камеры: снимаем прошлое смещение и применяем новое
            if (offYaw != 0f || offPitch != 0f) {
                player.setYaw(player.getYaw() - offYaw);
                player.setPitch(player.getPitch() - offPitch);
                offYaw = 0f;
                offPitch = 0f;
            }
            if (shakeTicks > 0) {
                float k = shakePower * shakeTicks / (float) shakeTotal;
                offYaw = (player.getRandom().nextFloat() - 0.5f) * 2f * k;
                offPitch = (player.getRandom().nextFloat() - 0.5f) * 2f * k;
                player.setYaw(player.getYaw() + offYaw);
                player.setPitch(player.getPitch() + offPitch);
                shakeTicks--;
            }

            if (overlayTicks > 0) overlayTicks--;
        });

        ClientPlayNetworking.registerGlobalReceiver(EnergyPayload.ID, (payload, context) -> {
            energy = payload.energy();
            infinity = payload.infinity();
            sixEyes = payload.sixEyes();
        });

        ClientPlayNetworking.registerGlobalReceiver(FxPayload.ID, (payload, context) -> {
            switch (payload.kind()) {
                case FxPayload.SHAKE -> {
                    shakeTotal = Math.max(1, payload.ticks());
                    shakeTicks = shakeTotal;
                    shakePower = payload.power();
                }
                case FxPayload.FLASH, FxPayload.OVERLAY -> {
                    overlayKind = payload.kind();
                    overlayTotal = Math.max(1, payload.ticks());
                    overlayTicks = overlayTotal;
                    overlayRgb = payload.rgb() & 0xFFFFFF;
                }
                default -> { }
            }
        });

        HudRenderCallback.EVENT.register((ctx, tickCounter) -> {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.player == null) return;

            // Вспышка или затемнение на весь экран
            if (overlayTicks > 0) {
                float alpha;
                if (overlayKind == FxPayload.FLASH) {
                    alpha = 0.9f * overlayTicks / (float) overlayTotal;
                } else {
                    alpha = overlayTicks > 15 ? 0.6f : 0.6f * overlayTicks / 15f;
                }
                if (alpha > 0.01f) {
                    int a = Math.min(255, (int) (alpha * 255));
                    ctx.fill(0, 0, ctx.getScaledWindowWidth(), ctx.getScaledWindowHeight(), (a << 24) | overlayRgb);
                }
            }

            if (mc.options.hudHidden) return;

            int x = 10, y = 10, barW = 100;
            int filled = (int) (barW * Math.max(0f, Math.min(1f, energy / MAX)));
            ctx.fill(x - 1, y - 1, x + barW + 1, y + 7, 0xFF000000);
            ctx.fill(x, y, x + barW, y + 6, 0xFF222244);
            ctx.fill(x, y, x + filled, y + 6, sixEyes ? 0xFF66CCFF : 0xFF8A5CF6);

            ctx.drawTextWithShadow(mc.textRenderer, "Проклятая энергия: " + (int) energy, x, y + 10, 0xFFFFFF);
            if (infinity) ctx.drawTextWithShadow(mc.textRenderer, "Бесконечность", x, y + 22, 0x66CCFF);
            if (sixEyes) ctx.drawTextWithShadow(mc.textRenderer, "Шесть глаз", x, y + 34, 0x66CCFF);
        });
    }
}
