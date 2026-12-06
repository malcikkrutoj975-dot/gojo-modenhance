package com.example.gojo;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3f;

/** Помощники: фигуры из частиц, звук, тряска камеры, вспышки, титры. */
public final class Fx {
    private Fx() {}

    public static final Vec3d UP = new Vec3d(0, 1, 0);

    public static DustParticleEffect dust(float r, float g, float b, float size) {
        return new DustParticleEffect(new Vector3f(r, g, b), size);
    }

    public static void sound(ServerWorld w, Vec3d p, SoundEvent s, float vol, float pitch) {
        w.playSound(null, p.x, p.y, p.z, s, SoundCategory.PLAYERS, vol, pitch);
    }

    /** Облако частиц в точке. */
    public static void burst(ServerWorld w, ParticleEffect e, Vec3d p, int count, double spread, double speed) {
        w.spawnParticles(e, p.x, p.y, p.z, count, spread, spread, spread, speed);
    }

    /** Случайная точка на поверхности сферы. */
    public static Vec3d randomPoint(ServerWorld w, Vec3d c, double r) {
        double u = w.random.nextDouble() * 2 - 1;
        double th = w.random.nextDouble() * Math.PI * 2;
        double s = Math.sqrt(1 - u * u);
        return c.add(r * s * Math.cos(th), r * u, r * s * Math.sin(th));
    }

    /** Оболочка сферы. */
    public static void sphere(ServerWorld w, ParticleEffect e, Vec3d c, double r, int n) {
        for (int i = 0; i < n; i++) {
            Vec3d p = randomPoint(w, c, r);
            w.spawnParticles(e, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
    }

    /** Заполненный шар (звёзды внутри домена). */
    public static void volume(ServerWorld w, ParticleEffect e, Vec3d c, double r, int n) {
        for (int i = 0; i < n; i++) {
            Vec3d p = randomPoint(w, c, r * Math.cbrt(w.random.nextDouble()));
            w.spawnParticles(e, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
    }

    private static Vec3d[] basis(Vec3d normal) {
        Vec3d n = normal.normalize();
        Vec3d helper = Math.abs(n.y) < 0.99 ? new Vec3d(0, 1, 0) : new Vec3d(1, 0, 0);
        Vec3d u = n.crossProduct(helper).normalize();
        Vec3d v = n.crossProduct(u).normalize();
        return new Vec3d[]{u, v};
    }

    /** Кольцо, перпендикулярное normal. phase вращает кольцо. */
    public static void ring(ServerWorld w, ParticleEffect e, Vec3d c, double r, int n, Vec3d normal, double phase) {
        Vec3d[] b = basis(normal);
        for (int i = 0; i < n; i++) {
            double a = phase + Math.PI * 2 * i / n;
            Vec3d p = c.add(b[0].multiply(Math.cos(a) * r)).add(b[1].multiply(Math.sin(a) * r));
            w.spawnParticles(e, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
    }

    /** Спираль вокруг отрезка от from по направлению dir. */
    public static void helix(ServerWorld w, ParticleEffect e, Vec3d from, Vec3d dir, double length,
                             double turns, double r, int n, double phase) {
        Vec3d d = dir.normalize();
        Vec3d[] b = basis(d);
        for (int i = 0; i < n; i++) {
            double t = (double) i / n;
            double a = phase + t * turns * Math.PI * 2;
            Vec3d p = from.add(d.multiply(length * t))
                    .add(b[0].multiply(Math.cos(a) * r))
                    .add(b[1].multiply(Math.sin(a) * r));
            w.spawnParticles(e, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
    }

    /** Линия частиц между двумя точками. */
    public static void line(ServerWorld w, ParticleEffect e, Vec3d a, Vec3d b, double step) {
        Vec3d d = b.subtract(a);
        double len = d.length();
        if (len < 1.0E-4) return;
        Vec3d n = d.multiply(1.0 / len);
        for (double t = 0; t <= len; t += step) {
            Vec3d p = a.add(n.multiply(t));
            w.spawnParticles(e, p.x, p.y, p.z, 1, 0.05, 0.05, 0.05, 0);
        }
    }

    // ---- экранные эффекты (обрабатывает клиент) ----

    public static void shake(ServerWorld w, Vec3d p, double radius, int ticks, float power) {
        for (ServerPlayerEntity pl : w.getPlayers()) {
            if (pl.squaredDistanceTo(p) <= radius * radius) {
                ServerPlayNetworking.send(pl, new FxPayload(FxPayload.SHAKE, ticks, power, 0));
            }
        }
    }

    public static void flash(ServerWorld w, Vec3d p, double radius, int rgb, int ticks) {
        for (ServerPlayerEntity pl : w.getPlayers()) {
            if (pl.squaredDistanceTo(p) <= radius * radius) {
                ServerPlayNetworking.send(pl, new FxPayload(FxPayload.FLASH, ticks, 0f, rgb));
            }
        }
    }

    public static void flashPlayer(ServerPlayerEntity pl, int rgb, int ticks) {
        ServerPlayNetworking.send(pl, new FxPayload(FxPayload.FLASH, ticks, 0f, rgb));
    }

    public static void shakePlayer(ServerPlayerEntity pl, int ticks, float power) {
        ServerPlayNetworking.send(pl, new FxPayload(FxPayload.SHAKE, ticks, power, 0));
    }

    /** Большой титр по центру экрана, как название техники в аниме. */
    public static void title(ServerPlayerEntity p, String title, String sub) {
        p.networkHandler.sendPacket(new TitleFadeS2CPacket(5, 30, 10));
        p.networkHandler.sendPacket(new SubtitleS2CPacket(Text.literal(sub)));
        p.networkHandler.sendPacket(new TitleS2CPacket(Text.literal(title)));
    }
}
