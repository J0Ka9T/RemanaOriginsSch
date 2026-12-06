package net.schwarz.remanaoriginssch.neoforge.logic;

import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.data.IronFlowData;
import net.schwarz.remanaoriginssch.neoforge.fx.Displays;
import net.schwarz.remanaoriginssch.neoforge.fx.Forms;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import org.joml.Vector3f;
import net.schwarz.remanaoriginssch.neoforge.data.ModAttachments;
import net.schwarz.remanaoriginssch.neoforge.power.IronFlowPower;

/**
 * Final Move: Phase II only, needs 30% mass. Gather all mass into one fist (locked, readable, dodgeable), then punch the
 * locked spot. Hit or miss, all mass is spent and the Ultimate ends with the harsh drawback.
 * Cannot be cancelled once started.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID)
public final class FinalMove {
    private static final int MANA_COST = 120;
    private static final float MIN_MASS = 30f;
    private static final double RANGE = 25;
    private static final int GATHER_TICKS = 40;       // 2s, user is slowed and can't use anything else
    private static final double HIT_RADIUS = 2.0;
    private static final double SHOCK_RADIUS = 6.0;
    private static final int WEAKNESS_II_TICKS = 240; // 12s, on top of the Ultimate drawback
    // ponytail: doc says "max 40". Damage scales with mass at cast: 30% -> 26, 100% -> 40.
    private static final float DMG_MIN = 26f, DMG_MAX = 40f;

    private static final Vector3f FIST_CENTER = new Vector3f(8.5f, 3f, 8f);

    private FinalMove() {}

    public static void perform(ServerPlayer p) {
        if (!IronFlowPower.has(p)) return;
        IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
        long now = p.level().getGameTime();
        if (d.fmAt != 0 || now < d.endlagUntil) return;
        if (d.ultPhase != 2) { // doc: Phase II only
            p.displayClientMessage(Component.translatable("msg.remanaoriginssch.fm_phase"), true);
            return;
        }
        if (!Kla.needMass(p, MIN_MASS)) return;
        float mass = Kla.mass(p);
        if (!Kla.spendMana(p, MANA_COST)) return;

        Vec3 look = p.getLookAngle();
        Vec3 eye = p.getEyePosition();
        LivingEntity target = p.level().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(RANGE),
                        e -> e != p && e.isAlive() && !e.isAlliedTo(p) && e.distanceToSqr(p) <= RANGE * RANGE
                                && look.dot(e.getBoundingBox().getCenter().subtract(eye).normalize()) > 0.9).stream()
                .min((a, b) -> Double.compare(a.distanceToSqr(p), b.distanceToSqr(p))).orElse(null);
        Vec3 lock = target != null ? target.getBoundingBox().getCenter() : p.pick(RANGE, 0f, false).getLocation();

        d.fmX = lock.x;
        d.fmY = lock.y;
        d.fmZ = lock.z;
        d.fmDamage = DMG_MIN + (DMG_MAX - DMG_MIN) * Mth.clamp((mass - MIN_MASS) / (100f - MIN_MASS), 0f, 1f);
        d.fmAt = now + GATHER_TICKS;
        d.endlagUntil = d.fmAt; // blocks every other skill and melee attack while gathering
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, GATHER_TICKS + 5, 2, false, false, true));
        Fx.sound(p.serverLevel(), p.position(), SoundEvents.ANVIL_PLACE, 1.5f, 0.4f);
        Vec3 hand = Forms.handPos(p);
        Vec3 dir = lock.subtract(hand);
        Forms.set(p, Forms.NONE, 0);
        Forms.reshape(p, hand, 24);
        Fx.mark(p.serverLevel(), lock.add(0, -0.9, 0), (float) HIT_RADIUS, GATHER_TICKS);
        // BUILD: a thin pillar locks the target, the orbiting weapons fly into the fist
        ServerLevel lv0 = p.serverLevel();
        Fx.pushIn(lv0, p.position(), 0.09f, GATHER_TICKS);
        Fx.sound(lv0, p.position(), SoundEvents.RESPAWN_ANCHOR_CHARGE, 1.5f, 0.4f);
        Fx.soundLater(lv0, 15, p.position(), SoundEvents.RESPAWN_ANCHOR_CHARGE, 1.5f, 0.55f);
        Fx.soundLater(lv0, GATHER_TICKS - 3, p.position(), SoundEvents.WARDEN_HEARTBEAT, 2f, 0.6f); // the breath
        // the four relics re-form in a fan in the air behind Kla, points forward: anchored where they formed (they do not follow),
        // then hurled forward down the line of the punch like lances
        Vec3 fwdH = new Vec3(dir.x, 0, dir.z);
        fwdH = fwdH.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : fwdH.normalize();
        Vec3 back = p.position();
        d.fmRelics.clear();
        for (int i = 0; i < d.orbit.size(); i++) {
            Vec3 at = relicPos(back, fwdH, i);
            d.fmRelics.add(at);
            Displays.move(d.orbit.get(i), Forms.stack(i + 1), at, 10);
            Displays.pose(d.orbit.get(i), Forms.stack(i + 1), new Displays.Pose(Displays.pointing(lock.subtract(at).normalize()),
                    Displays.scale(1.5f, 1.5f), new Vector3f(8, 8, 8)), 10);
        }
        Fx.fist(p.serverLevel(), p, lock, GATHER_TICKS); // the giant liquid fist (client geometry)
    }

    /** Relic {@code i}'s place in the fan round Kla: flanking the shoulders and above, a little ahead (clear of the camera behind). */
    private static Vec3 relicPos(Vec3 base, Vec3 fwd, int i) {
        Vec3 side = new Vec3(-fwd.z, 0, fwd.x);
        double[] off = {-2.4, -1.2, 1.2, 2.4}, up = {1.7, 3.0, 3.0, 1.7};
        return base.add(side.scale(off[i])).add(0, up[i], 0).add(fwd.scale(0.6));
    }

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
        if (d.fmAt == 0) return;
        long now = p.level().getGameTime();
        if (now < d.fmAt) {
            gather(p, d, now);
            return;
        }
        d.fmAt = 0;
        fire(p, d);
    }

    /** Mass streams into the right arm; a ring marks the locked spot so it can be read and dodged. */
    private static void gather(ServerPlayer p, IronFlowData d, long now) {
        ServerLevel lv = p.serverLevel();
        double t = 1.0 - (d.fmAt - now) / (double) GATHER_TICKS;
        boolean breath = d.fmAt - now <= 3; // 3 ticks of stillness before the release
        if (!breath && now % 8 == 0) Fx.converge(lv, Forms.handPos(p), 1.4f, 10);
        if (now % 10 == 0) Fx.sound(lv, p.position(), SoundEvents.IRON_GOLEM_REPAIR, 1f, 0.5f + (float) t);
        if (!breath && now % 6 == 0) Forms.reshape(p, Forms.handPos(p), 5);

    }

    private static void fire(ServerPlayer p, IronFlowData d) {
        ServerLevel lv = p.serverLevel();
        Vec3 c = new Vec3(d.fmX, d.fmY, d.fmZ);
        Vec3 from = p.position().add(0, 1.4, 0);
        Fx.trail(lv, from, c);
        Fx.sound(lv, from, SoundEvents.PLAYER_ATTACK_STRONG, 1.5f, 0.5f);

        List<LivingEntity> hit = lv.getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(HIT_RADIUS),
                x -> x != p && x.isAlive() && !x.isAlliedTo(p) && x.getBoundingBox().getCenter().distanceToSqr(c) <= HIT_RADIUS * HIT_RADIUS);

        if (!hit.isEmpty()) {
            for (LivingEntity t : hit) t.hurt(p.damageSources().playerAttack(p), d.fmDamage);
            for (LivingEntity t : lv.getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(SHOCK_RADIUS),
                    x -> x != p && x.isAlive() && !x.isAlliedTo(p) && !hit.contains(x))) {
                Vec3 push = t.position().subtract(c).multiply(1, 0, 1).normalize().scale(1.6);
                t.setDeltaMovement(push.x, 0.5, push.z);
                t.hurtMarked = true;
            }
            for (LivingEntity t : hit) net.schwarz.remanaoriginssch.neoforge.fx.HitStop.freeze(t, 6);
            Fx.impactFrame(lv, c, 1f, 2);
            Fx.punch(lv, c, 0.22f);
            Fx.sound(lv, c, SoundEvents.WARDEN_SONIC_BOOM, 2f, 0.4f);          // the sub-bass
            Fx.sound(lv, c, SoundEvents.BELL_BLOCK, 3f, 0.5f);            // the brass temple bell
            Fx.soundLater(lv, 3, c, SoundEvents.BELL_RESONATE, 2f, 0.6f);
            Fx.sound(lv, c, SoundEvents.LIGHTNING_BOLT_THUNDER, 2f, 0.5f);         // the air itself cracks
            Fx.soundLater(lv, 6, c, SoundEvents.BELL_BLOCK, 2f, 0.4f);              // the bell answers, lower
            Fx.sound(lv, c, SoundEvents.ANVIL_LAND, 2f, 0.4f);
            Fx.sound(lv, c, SoundEvents.IRON_GOLEM_DAMAGE, 2f, 0.4f);
            Fx.sound(lv, c, SoundEvents.PLAYER_ATTACK_KNOCKBACK, 2f, 0.4f);
            FxNet.shake(lv, c, 28, 1.0f, 2.8f);
            Forms.burst(p, c);
        } else { // dodged: a weak puff and the long recovery is the whole cost
            Fx.splash(lv, c, 0.7f);
            Fx.sound(lv, c, SoundEvents.PLAYER_ATTACK_WEAK, 1f, 0.5f);
            FxNet.shake(lv, from, 6, 0.25f);
        }

        // the four relics are hurled forward with the punch: each a lance down its own line through the locked spot, gone in the distance
        java.util.List<net.schwarz.remanaoriginssch.neoforge.fx.IronDisplay> relics = new java.util.ArrayList<>(d.orbit);
        d.orbit.clear(); // kept out of Ultimate.end's cleanup so they can finish the move
        for (int i = 0; i < relics.size(); i++) {
            Vec3 from0 = i < d.fmRelics.size() ? d.fmRelics.get(i) : p.position().add(0, 2.5, 0);
            Vec3 line = c.subtract(from0).normalize();
            Displays.move(relics.get(i), Forms.stack(i + 1), from0.add(line.scale(from0.distanceTo(c) + 18)), 4);
        }
        net.schwarz.remanaoriginssch.neoforge.fx.HitStop.later(lv, 5, () -> relics.forEach(net.schwarz.remanaoriginssch.neoforge.fx.IronDisplay::discard));

        Kla.setMass(p, 0);
        Ultimate.end(p, true); // harsh Ultimate drawback: Weakness I, Slowness II 10s, Skill 1 lock 20s
        p.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, WEAKNESS_II_TICKS, 1, false, false, true)); // Final Move: Weakness II 12s
    }
}
