package com.example.gojo;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.*;

/** Вся логика способностей Годжо + аниме-эффекты. */
public class GojoManager {

    // ===== НАСТРОЙКИ =====
    public static final float MAX_ENERGY = 1000f;
    /** true = Красный и Фиолетовый разрушают блоки. Поставь false, если жалко мир. */
    public static final boolean BREAK_BLOCKS = true;

    // ===== НОМЕРА СПОСОБНОСТЕЙ (совпадают с клавишами на клиенте) =====
    public static final int INFINITY = 0, SIX_EYES = 1, BLUE = 2, RED = 3,
            PURPLE = 4, DOMAIN = 5, TELEPORT = 6, RCT = 7;

    private static final float[] COST     = {0, 0, 100, 150, 400, 700, 50, 120};
    private static final int[]   COOLDOWN = {0, 0, 40, 60, 200, 1200, 40, 100}; // в тиках

    // ===== ЦВЕТА ЧАСТИЦ =====
    private static final ParticleEffect BLUE_CORE   = Fx.dust(0.80f, 0.97f, 1.00f, 2.0f);
    private static final ParticleEffect BLUE_MID    = Fx.dust(0.20f, 0.55f, 1.00f, 1.6f);
    private static final ParticleEffect BLUE_FINE   = Fx.dust(0.40f, 0.80f, 1.00f, 0.9f);
    private static final ParticleEffect EYE_GLOW    = Fx.dust(0.40f, 0.95f, 1.00f, 0.6f);
    private static final ParticleEffect RED_CORE    = Fx.dust(1.00f, 0.85f, 0.80f, 1.8f);
    private static final ParticleEffect RED_MID     = Fx.dust(1.00f, 0.10f, 0.10f, 2.0f);
    private static final ParticleEffect RED_DARK    = Fx.dust(0.15f, 0.00f, 0.02f, 1.6f);
    private static final ParticleEffect PURPLE_CORE = Fx.dust(0.95f, 0.80f, 1.00f, 2.6f);
    private static final ParticleEffect PURPLE_MID  = Fx.dust(0.60f, 0.15f, 1.00f, 2.0f);
    private static final ParticleEffect VOID_DUST   = Fx.dust(0.35f, 0.05f, 0.70f, 2.0f);
    private static final ParticleEffect STAR_DUST   = Fx.dust(1.00f, 1.00f, 1.00f, 0.6f);
    private static final ParticleEffect GREEN_DUST  = Fx.dust(0.50f, 1.00f, 0.70f, 1.2f);

    private static final Map<UUID, PlayerData> DATA = new HashMap<>();
    private static final List<Task> TASKS = new ArrayList<>();

    private interface Step { boolean tick(int age); } // true = задача закончена

    private static class Task {
        final Step step;
        int age = 0;
        Task(Step step) { this.step = step; }
    }

    private static class PlayerData {
        float energy = MAX_ENERGY;
        boolean sixEyes = false;
        final long[] cooldownUntil = new long[8];
    }

    private static PlayerData data(ServerPlayerEntity p) {
        return DATA.computeIfAbsent(p.getUuid(), k -> new PlayerData());
    }

    private static boolean hasInfinity(LivingEntity e) {
        return e.hasStatusEffect(ModEffects.INFINITY);
    }

    private static void msg(ServerPlayerEntity p, String s) {
        p.sendMessage(Text.literal(s), true);
    }

    // ===== ВХОД ОТ КЛИЕНТА =====
    public static void use(ServerPlayerEntity p, int action) {
        if (action < 0 || action > 7 || !p.isAlive()) return;
        PlayerData d = data(p);
        ServerWorld w = p.getServerWorld();

        if (action == INFINITY) { toggleInfinity(p, w, d); return; }
        if (action == SIX_EYES) { toggleSixEyes(p, w, d); return; }

        long now = w.getTime();
        if (now < d.cooldownUntil[action]) {
            msg(p, "Перезарядка: " + ((d.cooldownUntil[action] - now + 19) / 20) + " с");
            return;
        }
        if (d.energy < COST[action]) {
            msg(p, "Недостаточно проклятой энергии");
            return;
        }

        boolean ok = switch (action) {
            case BLUE -> castBlue(p, w);
            case RED -> castRed(p, w);
            case PURPLE -> castPurple(p, w);
            case DOMAIN -> castDomain(p, w);
            case TELEPORT -> castTeleport(p, w);
            case RCT -> castRct(p, w);
            default -> false;
        };

        if (ok) {
            d.energy -= COST[action];
            d.cooldownUntil[action] = now + COOLDOWN[action];
        }
    }

    // ===== ТИК СЕРВЕРА =====
    public static void tick(MinecraftServer server) {
        Iterator<Task> it = TASKS.iterator();
        while (it.hasNext()) {
            Task t = it.next();
            boolean done;
            try {
                done = t.step.tick(t.age++);
            } catch (Exception ex) {
                ex.printStackTrace();
                done = true;
            }
            if (done) it.remove();
        }

        int ticks = server.getTicks();
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            if (!p.isAlive()) continue;
            PlayerData d = data(p);
            ServerWorld w = p.getServerWorld();
            boolean inf = hasInfinity(p);

            // Шесть глаз: энергия восстанавливается быстрее, Бесконечность почти бесплатна
            d.energy += d.sixEyes ? 2.5f : 1.0f;
            if (inf) d.energy -= 1.5f;
            d.energy = Math.max(0f, Math.min(MAX_ENERGY, d.energy));

            if (inf && d.energy <= 0f) {
                p.removeStatusEffect(ModEffects.INFINITY);
                inf = false;
                msg(p, "Энергия закончилась: Бесконечность выключена");
            }
            if (inf) {
                pushAway(p, w);
                // мерцающая аура Бесконечности
                if (ticks % 3 == 0) {
                    Fx.sphere(w, BLUE_FINE, p.getPos().add(0, 1, 0), 1.7, d.sixEyes ? 5 : 3);
                }
            }
            if (d.sixEyes) {
                if (ticks % 2 == 0) eyeGlow(p, w);
                if (ticks % 20 == 0) sixEyesPulse(p, w);
            }

            if (ticks % 4 == 0) {
                ServerPlayNetworking.send(p, new EnergyPayload(d.energy, inf, d.sixEyes));
            }
        }
    }

    // ===== БЕСКОНЕЧНОСТЬ =====
    private static void toggleInfinity(ServerPlayerEntity p, ServerWorld w, PlayerData d) {
        Vec3d c = p.getPos().add(0, 1, 0);
        if (hasInfinity(p)) {
            p.removeStatusEffect(ModEffects.INFINITY);
            Fx.sound(w, c, SoundEvents.BLOCK_BEACON_DEACTIVATE, 1.0f, 1.8f);
            Fx.sphere(w, BLUE_FINE, c, 1.8, 20);
            msg(p, "Бесконечность выключена");
        } else if (d.energy >= 20f) {
            p.addStatusEffect(new StatusEffectInstance(
                    ModEffects.INFINITY, StatusEffectInstance.INFINITE, 0, false, false, true));
            Fx.sound(w, c, SoundEvents.BLOCK_BEACON_ACTIVATE, 1.5f, 1.9f);
            Fx.ring(w, BLUE_CORE, c, 1.8, 30, Fx.UP, 0);
            Fx.sphere(w, BLUE_FINE, c, 1.8, 40);
            Fx.burst(w, ParticleTypes.END_ROD, c, 15, 0.8, 0.05);
            Fx.flashPlayer(p, 0x66CCFF, 6);
            msg(p, "Бесконечность включена");
        } else {
            msg(p, "Недостаточно проклятой энергии");
        }
    }

    /** Отталкивает снаряды и врагов, которые приближаются слишком близко (с рябью на барьере). */
    private static void pushAway(ServerPlayerEntity p, ServerWorld w) {
        for (Entity e : w.getOtherEntities(p, p.getBoundingBox().expand(3.0))) {
            Vec3d away = e.getPos().subtract(p.getPos());
            Vec3d flat = new Vec3d(away.x, 0, away.z);
            if (flat.lengthSquared() < 1.0E-4) continue;
            flat = flat.normalize();

            boolean pushed = false;
            if (e instanceof ProjectileEntity) {
                e.setVelocity(flat.multiply(0.5).add(0, 0.05, 0));
                e.velocityModified = true;
                pushed = true;
            } else if (e instanceof LivingEntity le && !hasInfinity(le) && e.distanceTo(p) < 2.2f) {
                e.addVelocity(flat.x * 0.25, 0.05, flat.z * 0.25);
                e.velocityModified = true;
                pushed = true;
            }

            if (pushed && w.getTime() % 4 == 0) {
                Vec3d contact = p.getPos().add(0, 1, 0).add(flat.multiply(1.9));
                Fx.ring(w, BLUE_CORE, contact, 0.8, 14, flat, 0);
                Fx.burst(w, ParticleTypes.END_ROD, contact, 4, 0.3, 0.05);
                Fx.sound(w, contact, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, 0.5f, 1.6f);
            }
        }
    }

    // ===== ШЕСТЬ ГЛАЗ =====
    private static void toggleSixEyes(ServerPlayerEntity p, ServerWorld w, PlayerData d) {
        d.sixEyes = !d.sixEyes;
        Vec3d c = p.getPos().add(0, 1, 0);
        if (d.sixEyes) {
            Fx.sound(w, c, SoundEvents.BLOCK_BEACON_ACTIVATE, 1.5f, 2.0f);
            Fx.sphere(w, BLUE_FINE, c, 2.2, 60);
            Fx.burst(w, ParticleTypes.END_ROD, c, 25, 1.0, 0.1);
            Fx.flashPlayer(p, 0x99DDFF, 10);
            msg(p, "Шесть глаз: активны");
        } else {
            p.removeStatusEffect(StatusEffects.NIGHT_VISION);
            Fx.sound(w, c, SoundEvents.BLOCK_BEACON_DEACTIVATE, 1.0f, 2.0f);
            msg(p, "Шесть глаз: выключены");
        }
    }

    private static void eyeGlow(ServerPlayerEntity p, ServerWorld w) {
        Vec3d look = p.getRotationVec(1f);
        Vec3d right = look.crossProduct(Fx.UP).normalize();
        Vec3d eyes = p.getEyePos().add(look.multiply(0.3));
        Fx.burst(w, EYE_GLOW, eyes.add(right.multiply(0.13)), 1, 0, 0);
        Fx.burst(w, EYE_GLOW, eyes.subtract(right.multiply(0.13)), 1, 0, 0);
    }

    private static void sixEyesPulse(ServerPlayerEntity p, ServerWorld w) {
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.NIGHT_VISION, 600, 0, false, false));
        for (HostileEntity mob : w.getEntitiesByClass(HostileEntity.class, p.getBoundingBox().expand(32), x -> true)) {
            mob.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 60, 0, false, false));
        }
    }

    // ===== ЛАЗУРЬ «АО» (синий) — притягивает =====
    private static boolean castBlue(ServerPlayerEntity p, ServerWorld w) {
        HitResult hit = p.raycast(8, 1f, false);
        Vec3d center = hit.getPos().add(0, 0.3, 0);

        msg(p, "Лазурь «Ао»");
        Fx.sound(w, center, SoundEvents.BLOCK_BEACON_POWER_SELECT, 1.5f, 1.6f);
        Fx.shake(w, center, 25, 20, 0.6f);

        TASKS.add(new Task(age -> {
            // сияющее ядро и оболочка
            Fx.burst(w, BLUE_CORE, center, 6, 0.15, 0);
            Fx.sphere(w, BLUE_MID, center, 0.9, 10);

            // три вращающихся кольца, как гироскоп
            for (int k = 0; k < 3; k++) {
                Vec3d n = new Vec3d(Math.cos(age * 0.1 + k * 2.1), Math.sin(age * 0.07 + k),
                        Math.sin(age * 0.1 + k * 2.1));
                Fx.ring(w, BLUE_FINE, center, 1.5 + 0.35 * k, 16, n, age * 0.35 * (k + 1));
            }

            // потоки частиц, засасываемые внутрь
            for (int i = 0; i < 6; i++) {
                Vec3d from = Fx.randomPoint(w, center, 6.5);
                Vec3d v = center.subtract(from).normalize().multiply(0.35);
                w.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, from.x, from.y, from.z, 0, v.x, v.y, v.z, 1.0);
            }
            if (age % 20 == 0) {
                Fx.sound(w, center, SoundEvents.BLOCK_BEACON_AMBIENT, 1.0f, 1.8f);
            }

            // физика притяжения
            for (Entity e : w.getOtherEntities(p, new Box(center, center).expand(7))) {
                if (!(e instanceof LivingEntity) && !(e instanceof ItemEntity)) continue;
                if (e instanceof LivingEntity le0 && hasInfinity(le0)) continue;

                Vec3d pull = center.subtract(e.getPos());
                double dist = pull.length();
                if (dist < 0.5) continue;

                e.setVelocity(e.getVelocity().multiply(0.6).add(pull.normalize().multiply(0.35)));
                e.velocityModified = true;
                e.fallDistance = 0;

                if (age % 10 == 0 && dist < 2.5 && e instanceof LivingEntity le) {
                    le.damage(w.getDamageSources().playerAttack(p), 4f);
                    Fx.burst(w, ParticleTypes.ELECTRIC_SPARK, e.getPos().add(0, 1, 0), 8, 0.4, 0.3);
                }
            }

            if (age >= 80) { // схлопывание
                Fx.burst(w, BLUE_CORE, center, 40, 1.5, 0.3);
                Fx.sphere(w, BLUE_MID, center, 2.0, 40);
                Fx.sound(w, center, SoundEvents.BLOCK_BEACON_DEACTIVATE, 1.5f, 1.4f);
                return true;
            }
            return false;
        }));
        return true;
    }

    // ===== КРАСНЫЙ «АКУ» — замах, полёт, взрыв =====
    private static boolean castRed(ServerPlayerEntity p, ServerWorld w) {
        Vec3d[] pos = { p.getEyePos().add(p.getRotationVec(1f).multiply(1.5)) };
        Vec3d[] dir = { p.getRotationVec(1f) };

        msg(p, "Красный «Аку»");
        Fx.sound(w, pos[0], SoundEvents.ENTITY_ILLUSIONER_CAST_SPELL, 1.5f, 0.6f);

        TASKS.add(new Task(age -> {
            if (!p.isAlive() || p.isRemoved()) return true;

            // Замах: красная сфера собирается перед игроком
            if (age < 10) {
                Vec3d d = p.getRotationVec(1f);
                Vec3d c = p.getEyePos().add(d.multiply(1.5));
                double size = 0.2 + age * 0.06;
                Fx.sphere(w, RED_MID, c, size, 8);
                Fx.burst(w, RED_DARK, c, 4, size * 0.5, 0);
                Fx.ring(w, RED_MID, c, 0.8 + (10 - age) * 0.15, 12, d, age * 0.8);
                if (age == 9) {
                    dir[0] = d;
                    pos[0] = c;
                }
                return false;
            }

            // Полёт снаряда
            for (int i = 0; i < 2; i++) {
                Vec3d next = pos[0].add(dir[0].multiply(0.75));
                BlockPos bp = BlockPos.ofFloored(next);
                boolean hitBlock = !w.getBlockState(bp).getCollisionShape(w, bp).isEmpty();
                boolean hitEntity = !w.getOtherEntities(p, new Box(next, next).expand(1.0),
                        x -> x instanceof LivingEntity).isEmpty();
                pos[0] = next;

                Fx.burst(w, RED_CORE, next, 3, 0.1, 0);
                Fx.sphere(w, RED_MID, next, 0.6, 6);
                Fx.burst(w, RED_DARK, next, 4, 0.5, 0);
                Fx.ring(w, RED_MID, next, 1.0, 10, dir[0], age * 0.9);
                w.spawnParticles(ParticleTypes.FLAME, next.x, next.y, next.z, 3, 0.3, 0.3, 0.3, 0.02);

                if (hitBlock || hitEntity || age > 70) {
                    redBlast(p, w, next);
                    return true;
                }
            }
            return false;
        }));
        return true;
    }

    private static void redBlast(ServerPlayerEntity p, ServerWorld w, Vec3d c) {
        // Иммунитет кастера к собственному взрыву
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 10, 4, false, false, false));

        Fx.burst(w, ParticleTypes.FLASH, c, 1, 0, 0);
        w.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, c.x, c.y, c.z, 1, 0, 0, 0, 0);
        Fx.sphere(w, RED_MID, c, 3.0, 80);
        Fx.sound(w, c, SoundEvents.ENTITY_DRAGON_FIREBALL_EXPLODE, 3.0f, 0.7f);
        Fx.sound(w, c, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, 2.0f, 0.8f);
        Fx.shake(w, c, 40, 16, 2.5f);
        Fx.flash(w, c, 14, 0xFF2020, 8);

        w.createExplosion(null, c.x, c.y, c.z, 3.0f,
                BREAK_BLOCKS ? World.ExplosionSourceType.TNT : World.ExplosionSourceType.NONE);

        // Расходящиеся ударные волны и столб
        Vec3d base = c.add(0, 0.2, 0);
        TASKS.add(new Task(t -> {
            double r = 1 + t * 0.9;
            int n = (int) (r * 8);
            Fx.ring(w, RED_MID, base, r, n, Fx.UP, 0);
            Fx.ring(w, RED_DARK, base, r * 0.85, n, Fx.UP, 0.3);
            if (t < 6) {
                for (int y = 0; y < 8; y++) {
                    Fx.burst(w, RED_MID, c.add(0, y * 0.9, 0), 3, 0.5, 0);
                }
            }
            return t >= 10;
        }));

        for (Entity e : w.getOtherEntities(p, new Box(c, c).expand(6))) {
            if (!(e instanceof LivingEntity le)) continue;
            Vec3d away = e.getPos().subtract(c);
            away = new Vec3d(away.x, 0, away.z);
            away = away.lengthSquared() < 1.0E-4 ? new Vec3d(0, 0, 0) : away.normalize();
            le.damage(w.getDamageSources().playerAttack(p), 14f);
            le.setVelocity(away.x * 2.0, 0.6, away.z * 2.0);
            le.velocityModified = true;
        }
    }

    // ===== ФИОЛЕТОВЫЙ «МУРАСАКИ» — синий и красный сходятся, затем луч =====
    private static boolean castPurple(ServerPlayerEntity p, ServerWorld w) {
        final int CHARGE = 50;
        Vec3d[] origin = new Vec3d[1];
        Vec3d[] dir = new Vec3d[1];
        Set<Entity> already = new HashSet<>();

        Fx.title(p, "Секретная техника", "Фиолетовый «Мурасаки»");
        Fx.sound(w, p.getPos(), SoundEvents.BLOCK_BEACON_ACTIVATE, 2.0f, 0.5f);

        TASKS.add(new Task(age -> {
            if (!p.isAlive() || p.isRemoved()) return true;

            // ---- Фаза 1: заряд ----
            if (age < CHARGE) {
                Vec3d look = p.getRotationVec(1f);
                Vec3d base = p.getEyePos().add(look.multiply(3.0));
                Vec3d right = look.crossProduct(Fx.UP).normalize();
                Vec3d upv = right.crossProduct(look).normalize();

                double progress = age / (double) CHARGE;
                double rad = 2.0 * (1 - progress);
                double phi = age * 0.25 + age * age * 0.01;

                Vec3d off = right.multiply(Math.cos(phi) * rad).add(upv.multiply(Math.sin(phi) * rad));
                Vec3d offTrail = right.multiply(Math.cos(phi - 0.5) * rad).add(upv.multiply(Math.sin(phi - 0.5) * rad));
                Vec3d blue = base.add(off);
                Vec3d red = base.subtract(off);

                Fx.burst(w, BLUE_CORE, blue, 4, 0.12, 0);
                Fx.sphere(w, BLUE_MID, blue, 0.45, 6);
                Fx.burst(w, BLUE_FINE, base.add(offTrail), 3, 0.1, 0);

                Fx.burst(w, RED_CORE, red, 4, 0.12, 0);
                Fx.sphere(w, RED_MID, red, 0.45, 6);
                Fx.burst(w, RED_DARK, base.subtract(offTrail), 3, 0.1, 0);

                Fx.burst(w, ParticleTypes.ELECTRIC_SPARK, base, 4, 0.6 + progress, 0.3);

                // Фиолетовая сфера растёт в конце заряда
                if (age >= CHARGE - 12) {
                    double grow = 0.4 + (age - (CHARGE - 12)) * 0.07;
                    Fx.sphere(w, PURPLE_MID, base, grow, 14);
                    Fx.burst(w, PURPLE_CORE, base, 4, 0.2, 0);
                }

                // Пульсирующее кольцо на земле
                Fx.ring(w, VOID_DUST, p.getPos().add(0, 0.1, 0), 2.5 + Math.sin(age * 0.3) * 0.3, 24, Fx.UP, age * 0.2);

                if (age % 10 == 0) Fx.shakePlayer(p, 10, 0.4f + (float) progress);
                if (age == CHARGE - 1) {
                    origin[0] = p.getEyePos();
                    dir[0] = look;
                    Fx.flash(w, p.getPos(), 30, 0xE0B0FF, 10);
                }
                return false;
            }

            // ---- Фаза 2: луч ----
            int step = age - CHARGE;
            if (step == 0) {
                Vec3d muzzle = origin[0].add(dir[0].multiply(2.0));
                Fx.sound(w, muzzle, SoundEvents.ENTITY_WARDEN_SONIC_BOOM, 3.0f, 0.7f);
                Fx.sound(w, muzzle, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, 3.0f, 0.5f);
                Fx.burst(w, ParticleTypes.SONIC_BOOM, muzzle, 1, 0, 0);
                Fx.shake(w, origin[0], 60, 40, 3.0f);
                Fx.flash(w, origin[0], 40, 0xFFFFFF, 12);
            }
            if (step < 20) {
                Fx.sphere(w, PURPLE_MID, origin[0].add(dir[0].multiply(2.5)), 1.2, 10);
            }

            for (int i = 0; i < 3; i++) {
                double dist = 3 + step * 3 + i;
                if (dist > 66) {
                    Vec3d end = origin[0].add(dir[0].multiply(66));
                    Fx.burst(w, ParticleTypes.FLASH, end, 1, 0, 0);
                    Fx.sphere(w, PURPLE_MID, end, 5.0, 80);
                    Fx.sound(w, end, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, 3.0f, 0.6f);
                    return true;
                }

                Vec3d c = origin[0].add(dir[0].multiply(dist));
                Fx.burst(w, PURPLE_CORE, c, 10, 0.5, 0);
                Fx.burst(w, PURPLE_MID, c, 14, 1.6, 0);
                if (i == 0) Fx.ring(w, PURPLE_MID, c, 3.6, 18, dir[0], 0);
                Fx.helix(w, PURPLE_CORE, c, dir[0], 1.0, 0.5, 2.6, 6, step * 0.8 + i * 2);
                Fx.helix(w, BLUE_MID, c, dir[0], 1.0, 0.5, 2.6, 6, step * 0.8 + i * 2 + Math.PI);
                Fx.burst(w, ParticleTypes.ELECTRIC_SPARK, c, 6, 2.5, 0.3);
                Fx.burst(w, ParticleTypes.END_ROD, c, 3, 2.0, 0.05);

                for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, new Box(c, c).expand(4), x -> x != p)) {
                    if (already.add(e)) {
                        e.damage(w.getDamageSources().playerAttack(p), 60f);
                    }
                }
                if (BREAK_BLOCKS) carve(w, c, 3);
            }
            return false;
        }));
        return true;
    }

    private static void carve(ServerWorld w, Vec3d c, int r) {
        BlockPos center = BlockPos.ofFloored(c);
        for (int x = -r; x <= r; x++) {
            for (int y = -r; y <= r; y++) {
                for (int z = -r; z <= r; z++) {
                    if (x * x + y * y + z * z > r * r) continue;
                    BlockPos bp = center.add(x, y, z);
                    BlockState st = w.getBlockState(bp);
                    if (st.isAir() || st.getHardness(w, bp) < 0) continue; // бедрок и т.п. не трогаем
                    w.setBlockState(bp, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
                }
            }
        }
    }

    // ===== БЕСПРЕДЕЛЬНАЯ ПУСТОТА (расширение домена) =====
    private static boolean castDomain(ServerPlayerEntity p, ServerWorld w) {
        Vec3d c = p.getPos().add(0, 1, 0);
        double radius = 14;

        Fx.title(p, "Расширение домена", "Беспредельная пустота");
        Fx.sound(w, c, SoundEvents.BLOCK_END_PORTAL_SPAWN, 3.0f, 0.5f);
        Fx.sound(w, c, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, 3.0f, 0.6f);
        Fx.shake(w, c, 40, 30, 1.2f);
        Fx.flashPlayer(p, 0xFFFFFF, 12);

        TASKS.add(new Task(age -> {
            // Фаза 1: сфера домена расширяется
            if (age < 20) {
                double r = radius * (age + 1) / 20.0;
                Fx.sphere(w, VOID_DUST, c, r, 120);
                Fx.sphere(w, ParticleTypes.END_ROD, c, r, 40);
                Fx.ring(w, STAR_DUST, c.add(0, -0.9, 0), r, Math.max(8, (int) (r * 10)), Fx.UP, 0);
            }

            // Белая вспышка у тех, кого накрыл домен
            if (age == 20) {
                for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, new Box(c, c).expand(radius),
                        x -> x != p && x.squaredDistanceTo(c) <= radius * radius)) {
                    if (e instanceof ServerPlayerEntity pl) Fx.flashPlayer(pl, 0xFFFFFF, 14);
                }
            }

            // Эффекты на жертв
            if (age % 10 == 0) {
                for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, new Box(c, c).expand(radius),
                        x -> x != p && x.squaredDistanceTo(c) <= radius * radius)) {
                    e.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 30, 9, false, false));
                    e.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, 30, 9, false, false));
                    e.addStatusEffect(new StatusEffectInstance(StatusEffects.MINING_FATIGUE, 30, 9, false, false));
                    e.addStatusEffect(new StatusEffectInstance(StatusEffects.BLINDNESS, 30, 0, false, false));
                    // «перегрузка информацией»
                    Fx.burst(w, ParticleTypes.ENCHANTED_HIT, e.getPos().add(0, e.getHeight() / 2, 0), 8, 0.4, 0.2);
                }
            }

            // Фаза 2: звёздная пустота внутри
            if (age >= 20) {
                Fx.volume(w, ParticleTypes.END_ROD, c, radius, 40);
                Fx.volume(w, STAR_DUST, c, radius, 40);
                Fx.sphere(w, VOID_DUST, c, radius, 50);
                Fx.ring(w, PURPLE_MID, c.add(0, -0.9, 0), radius * 0.6, 40, Fx.UP, age * 0.05);
            }

            // Финал
            if (age >= 200) {
                Fx.sound(w, c, SoundEvents.BLOCK_BEACON_DEACTIVATE, 3.0f, 0.6f);
                Fx.sphere(w, STAR_DUST, c, radius, 200);
                Fx.shake(w, c, 40, 12, 1.0f);
                for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, new Box(c, c).expand(radius),
                        x -> x.squaredDistanceTo(c) <= radius * radius)) {
                    if (e instanceof ServerPlayerEntity pl) Fx.flashPlayer(pl, 0xFFFFFF, 10);
                }
                return true;
            }
            return false;
        }));
        return true;
    }

    // ===== ТЕЛЕПОРТ =====
    private static boolean castTeleport(ServerPlayerEntity p, ServerWorld w) {
        Vec3d dir = p.getRotationVec(1f);
        HitResult hit = p.raycast(30, 1f, false);
        double max = hit.getPos().distanceTo(p.getEyePos());

        for (double dist = max; dist >= 1.5; dist -= 0.5) {
            Vec3d off = dir.multiply(dist);
            Box box = p.getBoundingBox().offset(off);
            if (w.isSpaceEmpty(p, box)) {
                Vec3d from = p.getPos().add(0, 1, 0);
                Vec3d to = from.add(off);

                // след: яркая полоса от старой точки к новой
                Fx.line(w, BLUE_CORE, from, to, 0.4);
                Fx.burst(w, ParticleTypes.END_ROD, from, 20, 0.5, 0.2);
                Fx.sphere(w, BLUE_MID, from, 1.2, 30);
                Fx.sound(w, from, SoundEvents.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.6f);

                p.requestTeleport(p.getX() + off.x, p.getY() + off.y, p.getZ() + off.z);
                p.fallDistance = 0;

                Fx.burst(w, ParticleTypes.END_ROD, to, 20, 0.5, 0.2);
                Fx.sphere(w, BLUE_MID, to, 1.2, 30);
                Fx.ring(w, BLUE_CORE, to, 1.5, 20, Fx.UP, 0);
                Fx.sound(w, to, SoundEvents.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.9f);
                Fx.flashPlayer(p, 0xFFFFFF, 5);
                return true;
            }
        }
        msg(p, "Некуда телепортироваться");
        return false;
    }

    // ===== ОБРАТНАЯ ПРОКЛЯТАЯ ТЕХНИКА (лечение) =====
    private static boolean castRct(ServerPlayerEntity p, ServerWorld w) {
        if (p.getHealth() >= p.getMaxHealth()) {
            msg(p, "Здоровье и так полное");
            return false;
        }
        p.heal(10f);
        p.removeStatusEffect(StatusEffects.POISON);
        p.removeStatusEffect(StatusEffects.WITHER);
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 100, 1, false, true));

        Fx.sound(w, p.getPos(), SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, 1.5f, 1.2f);
        Fx.flashPlayer(p, 0x88FFAA, 8);

        // Поднимающаяся зелёная спираль
        TASKS.add(new Task(age -> {
            if (!p.isAlive() || p.isRemoved()) return true;
            Vec3d feet = p.getPos();
            double y = age * 0.1;
            Fx.ring(w, GREEN_DUST, feet.add(0, y, 0), 0.9, 10, Fx.UP, age * 0.6);
            Fx.ring(w, GREEN_DUST, feet.add(0, y, 0), 0.9, 10, Fx.UP, age * 0.6 + Math.PI);
            Fx.burst(w, ParticleTypes.HAPPY_VILLAGER, feet.add(0, y, 0), 2, 0.4, 0);
            return age >= 20;
        }));
        return true;
    }
}
