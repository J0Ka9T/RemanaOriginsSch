package net.schwarz.remanaoriginssch.neoforge.logic;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.fx.HitStop;
import net.schwarz.remanaoriginssch.neoforge.power.PhiangFanPower;

/**
 * Phiang Fan Panratri (เพียงฝัน พันราตรี), the Karavek bird's healer. Mana 200. Numbers assume the server's 100 HP.
 * Numbers the character sheet left blank were chosen here (marked *).
 * <ul>
 *   <li>Passive 1: every skill cast: high leap, Slow Falling and Speed II for 4 s*.</li>
 *   <li>Passive 2: when a Skill 2 target is attacked, target and caster heal 4 and get Speed II 3 s*.</li>
 *   <li>Skill 1, lullaby (R, 70* mana, CD 30 s): foes within 20 are rooted 3.5 s, Slowness III and Weakness II 10 s.</li>
 *   <li>Skill 2, feathers (V, 50* mana, CD 40 s): looked-at friend/player within 16*, else self: heal 20, shield
 *       (Absorption II*), feathers 10 s*; each blow on the target deals 5 to the attacker (once per 0.5 s*).</li>
 *   <li>Skill 3, shriek (C, 60* mana, CD 30 s): foes within 8*: 10 damage, stun 5 s, Darkness 10 s.</li>
 *   <li>Ultimate, Karavek form (X, 100* mana, CD 3 min*): the sheet's "memory returned" condition is dropped.
 *       Flight on a 6 s* stamina tank refilled every 10 s, right-click ranged strike (8*) while airborne. Press
 *       again to end. Both presses lift foes within 30 for 8 s, then slam them for 10. No fall damage in form.</li>
 * </ul>
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID)
public final class PhiangFan {
    public static final ResourceLocation MANA = Team.id("fan_mana"), STAMINA = Team.id("fan_stamina"),
            LULLABY = Team.id("fan_lullaby"), FEATHER = Team.id("fan_feather"), SHRIEK = Team.id("fan_shriek"),
            KARAVEK = Team.id("fan_karavek");

    private static final int MANA_REGEN = 4;                       // per second
    private static final int LEAP_TICKS = 80, HASTE_TICKS = 60;
    private static final int LULL_CD = 600, LULL_COST = 70, LULL_STUN = 70, LULL_DEBUFF = 200;
    private static final double LULL_RANGE = 20;
    private static final int FEATHER_CD = 800, FEATHER_COST = 50, FEATHER_TICKS = 200, FEATHER_GAP = 10;
    private static final double FEATHER_RANGE = 16;
    private static final float HEAL = 20, FEATHER_DMG = 5, ECHO_HEAL = 4;
    private static final int SHRIEK_CD = 600, SHRIEK_COST = 60, SHRIEK_STUN = 100, SHRIEK_DARK = 200;
    private static final double SHRIEK_RANGE = 8;
    private static final float SHRIEK_DMG = 10;
    private static final int ULT_CD = 3600, ULT_COST = 100, STAMINA_MAX = 120, REFILL = 200, SHOT_CD = 12;
    private static final double LIFT_RANGE = 30, SHOT_RANGE = 40;
    private static final float SLAM_DMG = 10, SHOT_DMG = 8;
    private static final int RISE_TICKS = 20, HANG_END = 160, SLAM_TIMEOUT = 60;

    private static final ResourceLocation FLIGHT_ID = Team.id("fan_flight"), LIFT_ID = Team.id("fan_lift");

    private static final class State {
        boolean form, softFall; // softFall: form ended, no fall damage until landed
        long refillAt, shotAt;
    }

    private static final class Feathers {
        UUID owner;
        long until, nextProc;
    }

    private static final class Lift {
        ServerPlayer caster;
        long start;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final Map<LivingEntity, Feathers> FEATHERS = new WeakHashMap<>();
    private static final Map<LivingEntity, Lift> LIFTS = new HashMap<>();
    private static final Map<LivingEntity, Long> CHARMED = new WeakHashMap<>();
    private static boolean retaliating;

    private PhiangFan() {}

    public static boolean has(Player p) {
        return PhiangFanPower.has(p);
    }

    private static State st(Player p) {
        return STATES.computeIfAbsent(p.getUUID(), u -> new State());
    }

    private static boolean ready(ServerPlayer p, ResourceLocation skill, int cost, int cd) {
        if (!has(p) || Kla.cooldown(p, skill) > 0 || !Team.spend(p, MANA, cost)) return false;
        Kla.setCooldown(p, skill, cd);
        return true;
    }

    private static void particles(ServerLevel lv, ParticleOptions t, Vec3 at, int n, double spread, double speed) {
        if (Fx.EXTRA_VFX) lv.sendParticles(t, at.x, at.y, at.z, n, spread, spread, spread, speed);
    }

    private static void ring(ServerLevel lv, Vec3 c, double r, ParticleOptions t, int n) {
        for (int i = 0; Fx.EXTRA_VFX && i < n; i++) {
            double a = i * Math.PI * 2 / n;
            lv.sendParticles(t, c.x + Math.cos(a) * r, c.y + 0.1, c.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
        }
    }

    private static void push(LivingEntity e, Vec3 v) {
        e.setDeltaMovement(v);
        e.hurtMarked = true; // also sends the velocity to a player's own client
    }

    // ------------------------------------------------------------------ passive 1
    private static void leap(ServerPlayer p) {
        Team.give(p, MobEffects.SLOW_FALLING, LEAP_TICKS, 0);
        Team.give(p, MobEffects.MOVEMENT_SPEED, LEAP_TICKS, 1);
        if (!p.getAbilities().flying) push(p, new Vec3(p.getDeltaMovement().x, 0.95, p.getDeltaMovement().z));
    }

    // ------------------------------------------------------------------ skill 1: lullaby
    public static void lullaby(ServerPlayer p) {
        if (!ready(p, LULLABY, LULL_COST, LULL_CD)) return;
        ServerLevel lv = p.serverLevel();
        Vec3 c = p.position();
        for (LivingEntity t : Team.foes(p, c, LULL_RANGE)) {
            Team.root(t, LULL_STUN);
            Team.give(t, "born_in_chaos_v1:stun", LULL_STUN, 0);
            Team.give(t, MobEffects.MOVEMENT_SLOWDOWN, LULL_DEBUFF, 2);
            Team.give(t, MobEffects.WEAKNESS, LULL_DEBUFF, 1);
            CHARMED.put(t, lv.getGameTime() + LULL_STUN);
        }
        float[] hum = {0.89f, 1.0f, 1.19f, 1.06f, 0.89f, 0.79f, 0.89f, 1.0f};
        for (int i = 0; i < hum.length; i++) {
            float pitch = hum[i];
            HitStop.later(lv, i * 8 + 1, () -> Team.sound(lv, p.position(), SoundEvents.NOTE_BLOCK_FLUTE, 2f, pitch));
        }
        for (int k = 1; k <= 4; k++) ring(lv, c, LULL_RANGE * k / 4, ParticleTypes.NOTE, 10 * k);
        leap(p);
    }

    // ------------------------------------------------------------------ skill 2: feathers
    public static void feather(ServerPlayer p) {
        if (!ready(p, FEATHER, FEATHER_COST, FEATHER_CD)) return;
        ServerLevel lv = p.serverLevel();
        // teamless players count as foes elsewhere, but a healer must be able to pick them
        LivingEntity t = Team.look(p, FEATHER_RANGE).filter(e -> e instanceof Player || Team.friend(p, e)).orElse(p);
        t.heal(HEAL);
        Team.give(t, MobEffects.ABSORPTION, FEATHER_TICKS, 1);
        Feathers f = new Feathers();
        f.owner = p.getUUID();
        f.until = lv.getGameTime() + FEATHER_TICKS;
        FEATHERS.put(t, f);
        ring(lv, t.position(), 1.4, ParticleTypes.HAPPY_VILLAGER, 28);
        particles(lv, ParticleTypes.HEART, t.position().add(0, t.getBbHeight() + 0.3, 0), 5, 0.4, 0);
        Team.sound(lv, t.position(), SoundEvents.AMETHYST_BLOCK_CHIME, 1.5f, 1.2f);
        Team.sound(lv, t.position(), SoundEvents.PARROT_FLY, 1f, 1.3f);
        leap(p);
    }

    // ------------------------------------------------------------------ skill 3: shriek
    public static void shriek(ServerPlayer p) {
        if (!ready(p, SHRIEK, SHRIEK_COST, SHRIEK_CD)) return;
        ServerLevel lv = p.serverLevel();
        Vec3 c = p.position();
        for (LivingEntity t : Team.foes(p, c, SHRIEK_RANGE)) {
            t.hurt(p.damageSources().indirectMagic(p, p), SHRIEK_DMG);
            Team.root(t, SHRIEK_STUN);
            Team.give(t, "born_in_chaos_v1:stun", SHRIEK_STUN, 0);
            Team.give(t, MobEffects.DARKNESS, SHRIEK_DARK, 0);
        }
        particles(lv, ParticleTypes.SONIC_BOOM, c.add(0, 1.2, 0), 1, 0, 0);
        for (int k = 1; k <= 3; k++) ring(lv, c, SHRIEK_RANGE * k / 3, ParticleTypes.CLOUD, 20 * k);
        Team.sound(lv, c, SoundEvents.PARROT_IMITATE_GHAST, 2f, 1.6f);
        Team.sound(lv, c, SoundEvents.GLASS_BREAK, 1.5f, 1.4f);
        leap(p);
    }

    // ------------------------------------------------------------------ ultimate: karavek form
    public static void karavek(ServerPlayer p) {
        if (!has(p)) return;
        State s = st(p);
        if (s.form) {
            endForm(p, s);
            lift(p);
            leap(p);
            return;
        }
        if (!ready(p, KARAVEK, ULT_COST, ULT_CD)) return;
        leap(p);
        s.form = true;
        s.refillAt = p.level().getGameTime() + REFILL;
        Team.setRes(p, STAMINA, STAMINA_MAX);
        flight(p, true);
        lift(p);
        Team.sound(p.serverLevel(), p.position(), SoundEvents.BEACON_ACTIVATE, 1.5f, 1.4f);
        p.displayClientMessage(Component.translatable("msg.remanaoriginssch.fan_ult"), true);
    }

    private static void flight(ServerPlayer p, boolean on) {
        Team.modifier(p, NeoForgeMod.CREATIVE_FLIGHT, FLIGHT_ID, on ? 1 : 0, AttributeModifier.Operation.ADD_VALUE);
    }

    private static void endForm(ServerPlayer p, State s) {
        s.form = false;
        s.softFall = true;
        flight(p, false); // NeoForge drops abilities.flying on the next player tick
        p.fallDistance = 0;
        Team.give(p, MobEffects.SLOW_FALLING, LEAP_TICKS, 0);
    }

    private static void lift(ServerPlayer p) {
        ServerLevel lv = p.serverLevel();
        for (LivingEntity t : Team.foes(p, p.position(), LIFT_RANGE)) {
            Lift l = new Lift();
            l.caster = p;
            l.start = lv.getGameTime();
            LIFTS.put(t, l);
            // zero gravity also keeps the server from kicking a hanging player for "flying"
            Team.modifier(t, Attributes.GRAVITY, LIFT_ID, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        }
        for (int k = 1; k <= 3; k++) ring(lv, p.position(), LIFT_RANGE * k / 3, ParticleTypes.END_ROD, 24 * k);
        Team.sound(lv, p.position(), SoundEvents.ELDER_GUARDIAN_CURSE, 0.8f, 1.6f);
    }

    /** Right-click in the air while in Karavek form (sent by the client, validated here). */
    public static void shot(ServerPlayer p) {
        if (!has(p) || !p.isAlive() || p.isSpectator()) return;
        State s = STATES.get(p.getUUID());
        long now = p.level().getGameTime();
        if (s == null || !s.form || p.onGround() || now < s.shotAt) return;
        s.shotAt = now + SHOT_CD;
        ServerLevel lv = p.serverLevel();
        Vec3 eye = p.getEyePosition();
        var hit = Team.look(p, SHOT_RANGE);
        Vec3 end = hit.map(t -> t.position().add(0, t.getBbHeight() * 0.5, 0))
                .orElseGet(() -> p.pick(SHOT_RANGE, 1f, false).getLocation());
        int n = (int) (eye.distanceTo(end) * 2);
        for (int i = 2; i <= n; i++) particles(lv, ParticleTypes.END_ROD, eye.lerp(end, i / (double) n), 1, 0.03, 0);
        hit.filter(t -> !Team.friend(p, t)).ifPresent(t -> {
            t.hurt(p.damageSources().indirectMagic(p, p), SHOT_DMG);
            particles(lv, ParticleTypes.SWEEP_ATTACK, end, 3, 0.4, 0);
        });
        Team.sound(lv, p.position(), SoundEvents.BREEZE_SHOOT, 1f, 1.4f);
    }

    // ------------------------------------------------------------------ ticking
    @SubscribeEvent
    public static void playerTick(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        State s = STATES.get(p.getUUID());
        if (s != null && s.softFall && (p.onGround() || p.isInWater())) s.softFall = false;
        if (!has(p)) {
            if (s != null && s.form) endForm(p, s);
            return;
        }
        if (p.tickCount % 20 == 0) Team.setRes(p, MANA, Team.res(p, MANA) + MANA_REGEN);
        if (s == null || !s.form) return;
        ServerLevel lv = p.serverLevel();
        long now = lv.getGameTime();
        if (now >= s.refillAt) {
            s.refillAt = now + REFILL;
            Team.setRes(p, STAMINA, STAMINA_MAX);
            flight(p, true);
        }
        if (p.getAbilities().flying) {
            int left = Team.res(p, STAMINA) - 1;
            Team.setRes(p, STAMINA, left);
            if (left <= 0) {
                flight(p, false);
                p.displayClientMessage(Component.translatable("msg.remanaoriginssch.fan_tired"), true);
            }
        }
        if (p.tickCount % 3 == 0) wings(p, lv);
    }

    // shortcut: particle wings and ribbon bow; replace with a render layer when a wing model exists
    private static void wings(ServerPlayer p, ServerLevel lv) {
        double yaw = Math.toRadians(p.yBodyRot);
        Vec3 back = new Vec3(Math.sin(yaw), 0, -Math.cos(yaw)), side = new Vec3(Math.cos(yaw), 0, Math.sin(yaw));
        Vec3 root = p.position().add(back.scale(0.45)).add(0, 1.25, 0);
        for (int dir = -1; dir <= 1; dir += 2) {
            for (int i = 1; i <= 6; i++) {
                double u = i / 6.0;
                Vec3 at = root.add(side.scale(dir * u * 1.6)).add(0, Math.sin(u * Math.PI) * 0.7, 0);
                particles(lv, ParticleTypes.END_ROD, at, 1, 0, 0);
            }
            particles(lv, ParticleTypes.SOUL_FIRE_FLAME, root.add(side.scale(dir * 0.25)), 1, 0.05, 0);
        }
    }

    @SubscribeEvent
    public static void serverTick(ServerTickEvent.Post e) {
        for (var it = CHARMED.entrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            LivingEntity t = en.getKey();
            if (!t.isAlive() || !(t.level() instanceof ServerLevel lv) || lv.getGameTime() >= en.getValue()) {
                it.remove();
                continue;
            }
            if (!Fx.EXTRA_VFX || lv.getGameTime() % 3 != 0) continue;
            double a = lv.getGameTime() * 0.25;
            for (int i = 0; i < 3; i++) {
                double b = a + i * Math.PI * 2 / 3;
                // count 0: the x offset is the note's colour
                lv.sendParticles(ParticleTypes.NOTE, t.getX() + Math.cos(b) * 0.9, t.getY() + t.getBbHeight() * 0.7,
                        t.getZ() + Math.sin(b) * 0.9, 0, i / 3.0, 0, 0, 1);
            }
        }
        for (var it = FEATHERS.entrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            LivingEntity t = en.getKey();
            if (!t.isAlive() || !(t.level() instanceof ServerLevel lv) || lv.getGameTime() >= en.getValue().until) {
                it.remove();
                continue;
            }
            if (lv.getGameTime() % 4 != 0) continue;
            double a = lv.getGameTime() * 0.2;
            particles(lv, new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(Items.FEATHER)),
                    t.position().add(Math.cos(a), t.getBbHeight() * 0.8, Math.sin(a)), 1, 0, 0);
        }
        tickLifts();
    }

    private static void tickLifts() {
        for (Iterator<Map.Entry<LivingEntity, Lift>> it = LIFTS.entrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            LivingEntity t = en.getKey();
            Lift l = en.getValue();
            if (!t.isAlive() || t.isRemoved()) {
                gravityBack(t);
                it.remove();
                continue;
            }
            long age = t.level().getGameTime() - l.start;
            t.fallDistance = 0;
            if (age < HANG_END) {
                push(t, new Vec3(0, age < RISE_TICKS ? 0.22 : 0, 0));
            } else if (age == HANG_END || (!t.onGround() && !t.isInWater() && age < HANG_END + SLAM_TIMEOUT)) {
                gravityBack(t);
                push(t, new Vec3(0, -1.8, 0));
            } else {
                gravityBack(t);
                it.remove(); // removed first so the slam itself is a normal blow
                t.hurt(l.caster.damageSources().indirectMagic(l.caster, l.caster), SLAM_DMG);
                if (t.level() instanceof ServerLevel lv) {
                    particles(lv, ParticleTypes.EXPLOSION, t.position(), 1, 0, 0);
                    Team.sound(lv, t.position(), SoundEvents.GENERIC_EXPLODE, 0.8f, 1.2f);
                }
            }
        }
    }

    private static void gravityBack(LivingEntity t) {
        Team.modifier(t, Attributes.GRAVITY, LIFT_ID, 0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    }

    // ------------------------------------------------------------------ passive 2 + feather retaliation
    @SubscribeEvent
    public static void onDamage(LivingIncomingDamageEvent e) {
        LivingEntity v = e.getEntity();
        if (retaliating || !(v.level() instanceof ServerLevel lv) || e.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        Feathers f = FEATHERS.get(v);
        long now = lv.getGameTime();
        if (f == null || now >= f.until || now < f.nextProc) return;
        Entity src = e.getSource().getEntity();
        if (!(src instanceof LivingEntity attacker) || attacker == v || attacker.getUUID().equals(f.owner)
                || Team.friend(v, attacker)) return;
        f.nextProc = now + FEATHER_GAP;
        ServerPlayer owner = lv.getServer().getPlayerList().getPlayer(f.owner);
        retaliating = true;
        try {
            attacker.hurt(owner != null ? v.damageSources().indirectMagic(owner, owner) : v.damageSources().magic(), FEATHER_DMG);
        } finally {
            retaliating = false;
        }
        echo(v);
        if (owner != null && owner != v && owner.isAlive()) echo(owner);
        particles(lv, ParticleTypes.CRIT, attacker.position().add(0, 1, 0), 10, 0.3, 0.2);
    }

    private static void echo(LivingEntity e) {
        e.heal(ECHO_HEAL);
        Team.give(e, MobEffects.MOVEMENT_SPEED, HASTE_TICKS, 1);
    }

    /** No fall damage while lifted (the slam is the damage), in Karavek form, or until landing after it. */
    @SubscribeEvent
    public static void onFall(LivingFallEvent e) {
        State s = STATES.get(e.getEntity().getUUID());
        if (LIFTS.containsKey(e.getEntity()) || (s != null && (s.form || s.softFall))) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) {
            State s = STATES.get(p.getUUID());
            if (s != null && s.form) endForm(p, s);
        }
        FEATHERS.remove(e.getEntity());
    }
}
