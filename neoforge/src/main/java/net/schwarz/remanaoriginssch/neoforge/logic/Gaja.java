package net.schwarz.remanaoriginssch.neoforge.logic;

import com.iafenvoy.origins.attachment.OriginDataHolder;
import com.iafenvoy.origins.data.power.HasCooldownPower;
import com.iafenvoy.origins.data.power.component.builtin.CooldownComponent;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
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
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.power.GajaPower;
import net.schwarz.remanaoriginssch.neoforge.power.IronSkillPower;

/**
 * Gaja (กาจา), Ajala Kunchonphon's arkom: the gatekeeper's law of Ganesha. Hammer tank, no mana.
 * The brief leaves every number as "X"; the chosen values are the constants below.
 * <ul>
 *   <li>Passive, Panchayatana: each friendly player within 32 (max 4, re-counted every 10 s) gives +10% defence and -2 s skill cooldowns.</li>
 *   <li>Passive, Ekadanta: friends within 32 take less damage: +10% defence, +20% while Gaja is under half HP.</li>
 *   <li>Skill 1, Ankusha (R): a straight thrust to 14 blocks. Foe: pulled in, 3 damage, stunned 2 s, slowed 50% 5 s,
 *       and the gate is open for a full Dvarabandha for 2 s. Friend: pulled in, both get Regeneration II 5 s.
 *       Nothing: Gaja lunges forward; press again within 1.5 s to hop back.</li>
 *   <li>Skill 2 (V), first press Mahapad: lift the foot 2 s (a warning ring everyone sees), then slam: 10 damage in 6,
 *       stun 2 s, strip every buff, and for 10 s foes cannot cross into the trodden ground.
 *       Second press Vighnahara: a pulse that clears every harmful effect from friends within 10.</li>
 *   <li>Skill 3, Dvarabandha (C): hammer down in front, 7 damage and a short knockback. Within 2 s of an Ankusha pull:
 *       13 damage, Blindness 5 s, and the foe is hurled toward your nearest friend.</li>
 *   <li>Ultimate, Prathameshvara (X): 20 s. Gaja plants the hammer: +250% defence, +20 max HP, immovable, no knockback, no stun.
 *       A golden threshold of 8 blocks: foes cannot enter, projectiles cannot touch friends inside, and every blow on a
 *       friend inside lands on Gaja instead. Friends within 16 have every skill cooldown but ultimates reset.
 *       Press again to end it. If it runs out with Gaja standing, the barrier shatters: 12 damage to foes within 10.</li>
 * </ul>
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID)
public final class Gaja {
    public static final ResourceLocation ANKUSHA = Team.id("gj_ankusha"), MAHAPAD = Team.id("gj_mahapad"),
            DVARA = Team.id("gj_dvara"), PRATHAMA = Team.id("gj_prathama");

    // passives
    private static final double TEAM_RANGE = 32;
    private static final int PASSIVE_REFRESH = 200, CDR_PER_ALLY_TICKS = 40, MIN_CD = 20;
    private static final int MAX_ALLIES = 4;
    private static final float DEF_PER_ALLY = 0.10f, EKADANTA_HIGH = 0.10f, EKADANTA_LOW = 0.20f;
    // skill 1
    private static final int ANKUSHA_CD = 160, STUN = 40, SLOW = 100, COMBO_WINDOW = 40, BACKSTEP_WINDOW = 30;
    private static final double ANKUSHA_RANGE = 14;
    // skill 2
    private static final int MAHAPAD_CD = 400, WINDUP = 40, GATE_TICKS = 200, FOLLOW_WINDOW = 200;
    private static final double MAHAPAD_RADIUS = 6, VIGHNA_RADIUS = 10;
    // skill 3
    private static final int DVARA_CD = 160;
    // ultimate
    private static final int ULT_CD = 6000, ULT_TICKS = 400;
    private static final float ULT_DEF = 2.5f, ULT_HP = 20f;
    private static final double BARRIER = 8, RESET_RANGE = 16, SHATTER = 10;

    private static final ResourceLocation ULT_HP_ID = Team.id("gj_ult_hp"), ULT_KB_ID = Team.id("gj_ult_kb"),
            SLOW_ID = Team.id("gj_slow");

    private static final class State {
        long dashUntil;
        int allies;
        long alliesAt;
        LivingEntity pulled;
        long pulledUntil;
        long windupAt;            // Mahapad slam time (0 = none)
        Vec3 windupPos;
        long gateUntil;
        Vec3 gatePos;
        long followUntil;         // Vighnahara may follow until
        long ultUntil;
        Vec3 ultPos;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static boolean redirecting;

    private Gaja() {}

    public static boolean has(Player p) {
        return GajaPower.has(p);
    }

    private static State st(Player p) {
        return STATES.computeIfAbsent(p.getUUID(), u -> new State());
    }

    private static boolean ult(Player p) {
        State s = STATES.get(p.getUUID());
        return s != null && s.ultUntil > p.level().getGameTime();
    }

    /** True while {@code e} is a Gaja planted in Prathameshvara. */
    public static boolean planted(LivingEntity e) {
        return e instanceof Player p && has(p) && ult(p);
    }

    /** Panchayatana ally count, re-counted every 10 seconds. */
    private static int allies(ServerPlayer p) {
        State s = st(p);
        long now = p.level().getGameTime();
        if (now >= s.alliesAt) {
            s.allies = Math.min(MAX_ALLIES, Team.friendPlayers(p, TEAM_RANGE).size());
            s.alliesAt = now + PASSIVE_REFRESH;
        }
        return s.allies;
    }

    /** Panchayatana cooldown reduction. */
    private static void cooldown(ServerPlayer p, ResourceLocation skill, int ticks) {
        Kla.setCooldown(p, skill, Math.max(MIN_CD, ticks - CDR_PER_ALLY_TICKS * allies(p)));
    }

    private static void particles(ServerLevel lv, net.minecraft.core.particles.ParticleOptions t, Vec3 at, int n, double spread, double speed) {
        if (Fx.EXTRA_VFX) lv.sendParticles(t, at.x, at.y, at.z, n, spread, spread, spread, speed);
    }

    private static void ring(ServerLevel lv, Vec3 c, double r, net.minecraft.core.particles.ParticleOptions t, int n) {
        for (int i = 0; Fx.EXTRA_VFX && i < n; i++) {
            double a = i * Math.PI * 2 / n;
            lv.sendParticles(t, c.x + Math.cos(a) * r, c.y + 0.1, c.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
        }
    }

    private static void stun(LivingEntity t, int ticks) {
        Team.root(t, ticks);
        Team.give(t, "born_in_chaos_v1:stun", ticks, 0);
    }

    private static void slow(LivingEntity t, int ticks) {
        Team.give(t, MobEffects.MOVEMENT_SLOWDOWN, ticks, 2); // slowness III = -45%, the closest vanilla step to 50%
    }

    /** Pull {@code t} to just in front of {@code p}. */
    private static void pullTo(ServerPlayer p, LivingEntity t) {
        Vec3 dest = p.position().add(p.getViewVector(1f).multiply(1, 0, 1).normalize().scale(1.6));
        Vec3 d = dest.subtract(t.position());
        double len = d.length();
        if (len < 0.5) return;
        t.setDeltaMovement(d.scale(Math.min(1.0, 0.32 + len * 0.055)).add(0, 0.25, 0));
        t.hurtMarked = true;
        if (t instanceof ServerPlayer sp) sp.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(sp));
    }

    // ------------------------------------------------------------------ skill 1: ankusha
    public static void ankusha(ServerPlayer p) {
        if (!has(p)) return;
        State s = st(p);
        ServerLevel lv = p.serverLevel();
        long now = lv.getGameTime();
        if (s.dashUntil > now && !ult(p)) { // the hop back
            s.dashUntil = 0;
            Vec3 back = p.getViewVector(1f).multiply(1, 0, 1).normalize().scale(-1.3);
            p.setDeltaMovement(back.x, 0.35, back.z);
            p.hurtMarked = true;
            Team.sound(lv, p.position(), SoundEvents.PLAYER_ATTACK_SWEEP, 0.8f, 0.7f);
            return;
        }
        if (Kla.cooldown(p, ANKUSHA) > 0) return;
        var target = Team.look(p, ANKUSHA_RANGE);
        Vec3 eye = p.getEyePosition();
        if (target.isPresent()) {
            LivingEntity t = target.get();
            cooldown(p, ANKUSHA, ANKUSHA_CD);
            Vec3 at = t.position().add(0, t.getBbHeight() * 0.5, 0);
            for (int i = 0; i <= 14; i++) particles(lv, ParticleTypes.CRIT, eye.lerp(at, i / 14.0), 1, 0.02, 0);
            pullTo(p, t);
            if (Team.friend(p, t)) {
                Team.give(t, MobEffects.REGENERATION, 100, 1);
                Team.give(p, MobEffects.REGENERATION, 100, 1);
                Team.sound(lv, t.position(), SoundEvents.AMETHYST_BLOCK_CHIME, 1f, 1f);
            } else {
                t.hurt(p.damageSources().playerAttack(p), 3f);
                stun(t, STUN);
                slow(t, STUN + SLOW);
                s.pulled = t;
                s.pulledUntil = now + COMBO_WINDOW;
                Team.sound(lv, t.position(), SoundEvents.CHAIN_HIT, 1.2f, 0.8f);
            }
            return;
        }
        if (ult(p)) return; // planted: only the pull works
        cooldown(p, ANKUSHA, ANKUSHA_CD);
        Vec3 fwd = p.getViewVector(1f).multiply(1, 0, 1).normalize().scale(1.5);
        p.setDeltaMovement(fwd.x, 0.2, fwd.z);
        p.hurtMarked = true;
        s.dashUntil = now + BACKSTEP_WINDOW;
        Team.sound(lv, p.position(), SoundEvents.PLAYER_ATTACK_KNOCKBACK, 1f, 0.6f);
    }

    // ------------------------------------------------------------------ skill 2: mahapad / vighnahara
    public static void mahapad(ServerPlayer p) {
        if (!has(p)) return;
        State s = st(p);
        ServerLevel lv = p.serverLevel();
        long now = lv.getGameTime();
        if (s.followUntil > now) { // second press: vighnahara
            s.followUntil = 0;
            cooldown(p, MAHAPAD, MAHAPAD_CD);
            for (LivingEntity f : Team.friends(p, p.position(), VIGHNA_RADIUS)) {
                Team.cleanse(f);
                particles(lv, ParticleTypes.WAX_ON, f.position().add(0, 1, 0), 10, 0.4, 0.05);
            }
            for (int k = 1; k <= 3; k++) ring(lv, p.position(), VIGHNA_RADIUS * k / 3, ParticleTypes.WAX_ON, 24 * k);
            Team.sound(lv, p.position(), SoundEvents.BEACON_POWER_SELECT, 1.2f, 1.2f);
            return;
        }
        if (Kla.cooldown(p, MAHAPAD) > 0 || s.windupAt > now) return;
        s.windupAt = now + WINDUP;
        s.windupPos = p.position();
        Kla.setCooldown(p, MAHAPAD, WINDUP + FOLLOW_WINDOW); // locked until the slam; the follow-up press is handled above
        if (!ult(p)) Team.hold(p, WINDUP);
        Team.sound(lv, p.position(), SoundEvents.RAVAGER_ROAR, 0.8f, 1.4f);
    }

    private static void slam(ServerPlayer p, State s, ServerLevel lv, long now) {
        Vec3 c = s.windupPos;
        s.windupAt = 0;
        for (LivingEntity t : Team.foes(p, c, MAHAPAD_RADIUS)) {
            t.hurt(p.damageSources().playerAttack(p), 10f);
            stun(t, STUN);
            Team.strip(t);
        }
        s.gatePos = c;
        s.gateUntil = now + GATE_TICKS;
        s.followUntil = now + FOLLOW_WINDOW;
        Kla.setCooldown(p, MAHAPAD, 0);
        particles(lv, ParticleTypes.EXPLOSION, c, 3, 1.5, 0);
        for (int k = 1; k <= 3; k++) ring(lv, c, MAHAPAD_RADIUS * k / 3, ParticleTypes.CLOUD, 16 * k);
        Team.sound(lv, c, SoundEvents.ANVIL_LAND, 1.5f, 0.5f);
        Team.sound(lv, c, SoundEvents.GENERIC_EXPLODE, 1f, 0.7f);
    }

    // ------------------------------------------------------------------ skill 3: dvarabandha
    public static void dvara(ServerPlayer p) {
        if (!has(p) || Kla.cooldown(p, DVARA) > 0) return;
        cooldown(p, DVARA, DVARA_CD);
        State s = st(p);
        ServerLevel lv = p.serverLevel();
        long now = lv.getGameTime();
        Vec3 fwd = p.getViewVector(1f).multiply(1, 0, 1).normalize();
        Vec3 c = p.position().add(fwd.scale(2));
        boolean full = s.pulled != null && s.pulled.isAlive() && s.pulledUntil > now;
        LivingEntity ally = null;
        if (full) ally = Team.friendPlayers(p, 16).stream().min((a, b) -> Double.compare(a.distanceToSqr(p), b.distanceToSqr(p))).orElse(null);
        for (LivingEntity t : Team.foes(p, c, 3.0)) {
            boolean marked = full && t == s.pulled;
            t.hurt(p.damageSources().playerAttack(p), marked ? 13f : 7f);
            if (marked) {
                Team.give(t, MobEffects.BLINDNESS, 100, 0);
                Team.unroot(t);
                Vec3 to = ally != null ? ally.position().subtract(t.position()).multiply(1, 0, 1).normalize() : fwd;
                t.setDeltaMovement(to.x * 1.4, 0.45, to.z * 1.4);
                t.hurtMarked = true;
            } else {
                t.knockback(0.6, p.getX() - t.getX(), p.getZ() - t.getZ());
            }
        }
        if (full) s.pulled = null;
        particles(lv, ParticleTypes.EXPLOSION, c, 1, 0.2, 0);
        ring(lv, c, 2.5, ParticleTypes.CRIT, 20);
        Team.sound(lv, c, SoundEvents.MACE_SMASH_GROUND_HEAVY, 1.2f, full ? 0.7f : 0.9f);
    }

    // ------------------------------------------------------------------ ultimate: prathameshvara
    public static void prathama(ServerPlayer p) {
        if (!has(p)) return;
        State s = st(p);
        ServerLevel lv = p.serverLevel();
        long now = lv.getGameTime();
        if (s.ultUntil > now) { // cancel by hand
            endUlt(p, s, false);
            return;
        }
        if (Kla.cooldown(p, PRATHAMA) > 0) return;
        Kla.setCooldown(p, PRATHAMA, ULT_CD);
        s.ultUntil = now + ULT_TICKS;
        s.ultPos = p.position();
        s.dashUntil = 0;
        Team.modifier(p, Attributes.MAX_HEALTH, ULT_HP_ID, ULT_HP, AttributeModifier.Operation.ADD_VALUE);
        Team.modifier(p, Attributes.KNOCKBACK_RESISTANCE, ULT_KB_ID, 1, AttributeModifier.Operation.ADD_VALUE);
        p.heal(ULT_HP);
        Team.hold(p, ULT_TICKS);
        for (ServerPlayer f : Team.friendPlayers(p, RESET_RANGE)) resetCooldowns(f);
        resetCooldowns(p);
        ring(lv, s.ultPos, BARRIER, ParticleTypes.WAX_ON, 64);
        Team.sound(lv, p.position(), SoundEvents.BEACON_ACTIVATE, 1.5f, 0.6f);
        Team.sound(lv, p.position(), SoundEvents.ANVIL_PLACE, 1.2f, 0.5f);
        p.displayClientMessage(Component.translatable("msg.remanaoriginssch.gj_ult"), true);
    }

    /** Every cooldown power of {@code f} back to ready, except ultimates and this ultimate. */
    private static void resetCooldowns(ServerPlayer f) {
        OriginDataHolder h = OriginDataHolder.get(f);
        h.streamActivePowers(HasCooldownPower.class).forEach(pw -> {
            if (pw instanceof IronSkillPower isp && (isp.getKey().key().contains("ultimate") || isp.getSkill().equals("gj_prathama"))) return;
            h.getComponentFor(pw, CooldownComponent.class).ifPresent(c -> c.setValue(0));
        });
    }

    private static void endUlt(ServerPlayer p, State s, boolean shatter) {
        s.ultUntil = 0;
        Team.modifier(p, Attributes.MAX_HEALTH, ULT_HP_ID, 0, AttributeModifier.Operation.ADD_VALUE);
        Team.modifier(p, Attributes.KNOCKBACK_RESISTANCE, ULT_KB_ID, 0, AttributeModifier.Operation.ADD_VALUE);
        if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
        Team.unroot(p);
        if (!shatter || !p.isAlive()) return;
        ServerLevel lv = p.serverLevel();
        Vec3 c = s.ultPos;
        for (LivingEntity t : Team.foes(p, c, SHATTER)) {
            t.hurt(p.damageSources().playerAttack(p), 12f);
            t.knockback(1.0, c.x - t.getX(), c.z - t.getZ());
        }
        particles(lv, ParticleTypes.ITEM_SNOWBALL, c.add(0, 1.5, 0), 80, 3, 0.4);
        particles(lv, ParticleTypes.EXPLOSION_EMITTER, c, 1, 0, 0);
        Team.sound(lv, c, SoundEvents.GLASS_BREAK, 2f, 0.6f);
        Team.sound(lv, c, SoundEvents.GENERIC_EXPLODE, 1.2f, 0.9f);
    }

    // ------------------------------------------------------------------ zones
    /** Push foes out of a circle so they cannot cross it. */
    private static void holdLine(ServerPlayer p, ServerLevel lv, Vec3 c, double r) {
        for (LivingEntity t : Team.foes(p, c, r + 0.6)) {
            if (Team.rooted(t)) continue; // stunned foes stay where they fell until the stun ends
            Vec3 out = t.position().subtract(c).multiply(1, 0, 1);
            if (out.lengthSqr() < 1e-4) out = new Vec3(1, 0, 0);
            out = out.normalize();
            t.setDeltaMovement(out.x * 0.6, Math.max(0.1, t.getDeltaMovement().y), out.z * 0.6);
            t.hurtMarked = true;
        }
    }

    @SubscribeEvent
    public static void playerTick(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        State s = STATES.get(p.getUUID());
        if (s == null) return;
        if (!has(p)) {
            if (s.ultUntil > 0) endUlt(p, s, false);
            return;
        }
        ServerLevel lv = p.serverLevel();
        long now = lv.getGameTime();
        if (s.windupAt > 0) {
            if (now >= s.windupAt) slam(p, s, lv, now);
            else if (now % 4 == 0) ring(lv, s.windupPos, MAHAPAD_RADIUS, ParticleTypes.FLAME, 36);
        }
        if (s.followUntil > 0 && now >= s.followUntil) { // vighnahara not used: the full cooldown starts now
            s.followUntil = 0;
            cooldown(p, MAHAPAD, MAHAPAD_CD);
        }
        if (s.gateUntil > now) {
            holdLine(p, lv, s.gatePos, MAHAPAD_RADIUS);
            if (now % 10 == 0) ring(lv, s.gatePos, MAHAPAD_RADIUS, ParticleTypes.WAX_ON, 32);
        }
        if (s.ultUntil > 0) {
            if (now >= s.ultUntil) endUlt(p, s, true);
            else {
                Team.hold(p, 10);
                holdLine(p, lv, s.ultPos, BARRIER);
                if (now % 8 == 0) ring(lv, s.ultPos, BARRIER, ParticleTypes.WAX_ON, 48);
            }
        }
    }

    /** Gaja standing guard over {@code victim} (barrier), if any. */
    private static ServerPlayer guardian(LivingEntity victim) {
        if (!(victim.level() instanceof ServerLevel lv)) return null;
        long now = lv.getGameTime();
        for (ServerPlayer g : lv.players()) {
            State s = STATES.get(g.getUUID());
            if (g != victim && s != null && s.ultUntil > now && g.isAlive() && Team.friend(g, victim)
                    && victim.position().distanceToSqr(s.ultPos) <= BARRIER * BARRIER) return g;
        }
        return null;
    }

    /** Defence bonus (as a fraction) for {@code victim}: Gaja's own passive + ult, or Ekadanta from a nearby Gaja. */
    private static float defence(LivingEntity victim) {
        float def = 0f;
        if (victim instanceof ServerPlayer p && has(p)) {
            def += DEF_PER_ALLY * allies(p);
            if (ult(p)) def += ULT_DEF;
        }
        if (victim.level() instanceof ServerLevel lv) {
            float eka = 0f;
            for (ServerPlayer g : lv.players()) {
                if (g == victim || !g.isAlive() || !has(g) || !Team.friend(g, victim) || g.distanceToSqr(victim) > TEAM_RANGE * TEAM_RANGE) continue;
                eka = Math.max(eka, g.getHealth() < g.getMaxHealth() * 0.5f ? EKADANTA_LOW : EKADANTA_HIGH);
            }
            def += eka;
        }
        return def;
    }

    @SubscribeEvent
    public static void onDamage(LivingIncomingDamageEvent e) {
        LivingEntity v = e.getEntity();
        if (v.level().isClientSide) return;
        boolean bypass = e.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY);
        if (!redirecting && !bypass) {
            ServerPlayer g = guardian(v);
            if (g != null) { // the barrier takes the blow, Gaja's body pays for it
                e.setCanceled(true);
                redirecting = true;
                try {
                    g.hurt(g.damageSources().generic(), e.getAmount());
                } finally {
                    redirecting = false;
                }
                return;
            }
        }
        if (bypass) return;
        float def = defence(v);
        if (def > 0) e.setAmount(e.getAmount() / (1f + def));
    }

    /** Planted: stun effects (this mod's and the born_in_chaos one) do not take. */
    @SubscribeEvent
    public static void onEffect(net.neoforged.neoforge.event.entity.living.MobEffectEvent.Applicable e) {
        if (e.getEntity() instanceof ServerPlayer p && has(p) && ult(p)
                && "born_in_chaos_v1:stun".equals(String.valueOf(net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.getKey(e.getEffectInstance().getEffect().value())))) {
            e.setResult(net.neoforged.neoforge.event.entity.living.MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
        }
    }

    @SubscribeEvent
    public static void onProjectile(ProjectileImpactEvent e) {
        if (!(e.getRayTraceResult() instanceof EntityHitResult hit) || !(hit.getEntity() instanceof LivingEntity v)) return;
        if (v.level().isClientSide) return;
        Entity owner = e.getProjectile().getOwner();
        ServerPlayer g = v instanceof ServerPlayer sp && has(sp) && ult(sp) ? null : guardian(v);
        if (g == null || (owner != null && Team.friend(g, owner))) return;
        e.setCanceled(true);
        e.getProjectile().discard();
        if (v.level() instanceof ServerLevel lv) particles(lv, ParticleTypes.WAX_ON, hit.getLocation(), 6, 0.2, 0.05);
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) {
            State s = STATES.get(p.getUUID());
            if (s != null && s.ultUntil > 0) endUlt(p, s, false);
            if (s != null) {
                s.gateUntil = 0;
                s.windupAt = 0;
            }
        }
    }
}
