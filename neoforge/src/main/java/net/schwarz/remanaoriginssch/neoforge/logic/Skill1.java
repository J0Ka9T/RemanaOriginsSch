package net.schwarz.remanaoriginssch.neoforge.logic;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.schwarz.remanaoriginssch.neoforge.data.IronFlowData;
import net.schwarz.remanaoriginssch.neoforge.fx.Forms;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import net.minecraft.world.InteractionHand;
import net.schwarz.remanaoriginssch.neoforge.data.ModAttachments;
import net.schwarz.remanaoriginssch.neoforge.power.IronFlowPower;

/** Skill 1: 4-step combo (fist / sword / scythe / mace). Server side only. */
public final class Skill1 {
    private static final int MANA_PER_STEP = 10;
    private static final int COMBO_WINDOW = 60;   // 3s
    private static final int COOLDOWN = 200;      // 10s after step 4
    private static final float[] DAMAGE = {4f, 6f, 8f, 14f};

    private Skill1() {}

    public static void perform(ServerPlayer p) {
        if (!IronFlowPower.has(p)) return;
        IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
        long now = p.level().getGameTime();

        if (now < d.endlagUntil || Kla.cooldown(p, Kla.COMBO) > 0) return;
        if (now > d.comboExpire) d.combo = 0;
        if (!Kla.spendMana(p, MANA_PER_STEP)) return;

        int step = d.combo + 1;
        switch (step) {
            case 1 -> fist(p);
            case 2 -> sword(p);
            case 3 -> scythe(p);
            default -> mace(p);
        }
        // the held Lek Lai itself reshapes into this step's weapon (pulled into an empty hand first);
        // without one, the liquid form is shown in the hand instead
        net.schwarz.remanaoriginssch.neoforge.item.LekLaiWeapon.shiftTo(p, step - 1);
        if (p.getMainHandItem().getItem() instanceof net.schwarz.remanaoriginssch.neoforge.item.LekLaiWeapon) Forms.set(p, Forms.NONE, 0);
        else Forms.set(p, step, step == 4 ? 25 : COMBO_WINDOW + 5);
        p.swing(InteractionHand.MAIN_HAND, true);

        if (step == 4) {
            d.combo = 0;
            if (d.ultPhase < 2) Kla.setCooldown(p, Kla.COMBO, COOLDOWN); // Phase II: loops with no cooldown
        } else {
            d.combo = step;
            d.comboExpire = now + COMBO_WINDOW;
        }
    }

    /** I: dash up to 5 blocks at the target in front and punch. No target = short dash, no damage. */
    private static void fist(ServerPlayer p) {
        ServerLevel lv = p.serverLevel();
        Vec3 look = p.getLookAngle().multiply(1, 0, 1).normalize();
        LivingEntity target = inFront(p, 5, 0.6).stream()
                .min((a, b) -> Double.compare(a.distanceToSqr(p), b.distanceToSqr(p))).orElse(null);
        double speed = target == null ? 1.2 : Math.min(2.0, 0.4 + p.distanceTo(target) * 0.35);
        Vec3 from = p.position().add(0, 1.0, 0);
        p.setDeltaMovement(look.x * speed, 0.1, look.z * speed);
        p.hurtMarked = true;

        Fx.trail(lv, from, from.add(look.scale(speed * 3)));
        Fx.sound(lv, p.position(), SoundEvents.PLAYER_ATTACK_STRONG, 1f, 0.8f);
        if (target != null) {
            hit(p, target, DAMAGE[0]);
            Vec3 at = target.position().add(0, target.getBbHeight() * 0.6, 0);
            Fx.impact(lv, at, look, 1.1f);
            Fx.flash(lv, at, 0.7f);
            Fx.ring(lv, target.position(), 2.6f, 8);
            target.setDeltaMovement(target.getDeltaMovement().add(look.x * 0.6, 0.15, look.z * 0.6));
            target.hurtMarked = true;
            net.schwarz.remanaoriginssch.neoforge.fx.HitStop.freeze(target, 1);
            FxNet.shake(lv, at, 6, 0.18f, 18f);
            Fx.sound(lv, at, SoundEvents.IRON_GOLEM_ATTACK, 0.9f, 1.2f);
        }
    }

    /** II: frontal sweep, 3 blocks, multi-target. */
    private static void sword(ServerPlayer p) {
        ServerLevel lv = p.serverLevel();
        Vec3 look = p.getLookAngle().multiply(1, 0, 1).normalize();
        Vec3 o = p.position().add(0, 1.0, 0);
        Fx.slash(lv, o, look, 3.4f, 1.15f, 22f);
        net.schwarz.remanaoriginssch.neoforge.fx.HitStop.later(lv, 3, () -> {
            Fx.slash(lv, o, look, 3.2f, 1.1f, -24f);
            Fx.sound(lv, o, SoundEvents.PLAYER_ATTACK_SWEEP, 1f, 1.15f);
        });
        Fx.splash(lv, o.add(look.scale(2.4)), 0.45f); // droplets flung off the end of the arc
        FxNet.shake(lv, o, 6, 0.12f, 20f);
        Fx.sound(lv, p.position(), SoundEvents.PLAYER_ATTACK_SWEEP, 1f, 0.9f);
        for (LivingEntity t : inFront(p, 3.6, 0.2)) {
            hit(p, t, DAMAGE[1]);
            Fx.impact(lv, t.position().add(0, t.getBbHeight() * 0.6, 0), look, 1f);
            net.schwarz.remanaoriginssch.neoforge.fx.HitStop.freeze(t, 1);
        }
    }

    /** III: spin, 5 blocks all around, damage and pull toward the player. */
    private static void scythe(ServerPlayer p) {
        ServerLevel lv = p.serverLevel();
        Vec3 c = p.position().add(0, 0.9, 0);
        double range = p.getData(ModAttachments.IRON_FLOW).ultPhase > 0 ? 8 : 5;
        Fx.slash(lv, c, p.getLookAngle(), (float) range, (float) Math.PI, 0f);
        Fx.slash(lv, c.add(0, 0.5, 0), p.getLookAngle().scale(-1), (float) range * 0.8f, (float) Math.PI, 8f);
        Fx.sound(lv, p.position(), SoundEvents.PLAYER_ATTACK_SWEEP, 1f, 0.6f);
        Fx.sound(lv, p.position(), SoundEvents.CHAIN_BREAK, 1f, 0.7f);
        FxNet.shake(lv, c, 8, 0.15f);
        for (LivingEntity t : around(p, range)) {
            hit(p, t, DAMAGE[2]);
            Fx.impact(lv, t.position().add(0, t.getBbHeight() * 0.6, 0),
                    p.position().subtract(t.position()).multiply(1, 0, 1).normalize(), 0.9f); // reaped toward Kla
            net.schwarz.remanaoriginssch.neoforge.fx.HitStop.freeze(t, 2);
            Fx.chain(lv, p, t); // a tendril of liquid iron hooks it and hauls it in
            Vec3 pull = p.position().subtract(t.position()).multiply(1, 0, 1).normalize().scale(0.9);
            t.setDeltaMovement(pull.x, 0.2, pull.z);
            t.hurtMarked = true;
        }
    }

    /** IV: ground slam, wide AoE, knock back about 4 blocks. */
    private static final int SLAM_WINDUP = 6;

    private static void mace(ServerPlayer p) {
        double range = p.getData(ModAttachments.IRON_FLOW).ultPhase > 0 ? 6 : 4;
        ServerLevel lv = p.serverLevel();
        Vec3 c = p.position().add(p.getLookAngle().multiply(1, 0, 1).normalize().scale(2.5));
        Fx.staff(lv, p, c, SLAM_WINDUP, 0);
        Fx.sound(lv, p.position(), SoundEvents.RESPAWN_ANCHOR_CHARGE, 0.8f, 0.8f);
        Fx.pushIn(lv, p.position(), 0.04f, SLAM_WINDUP);
        net.schwarz.remanaoriginssch.neoforge.fx.HitStop.later(lv, SLAM_WINDUP, () -> {
            if (p.isAlive()) slamLands(p, c, range);
        });
    }

    private static void slamLands(ServerPlayer p, Vec3 c, double range) {
        ServerLevel lv = p.serverLevel();
        Fx.flash(lv, c.add(0, 0.3, 0), 1.4f);
        Fx.ring(lv, c, (float) range + 1.5f, 12);
        Fx.spikeWave(lv, c, (float) range, 1.5f);
        Fx.cracks(lv, c, (float) range + 1, 9, 40);
        Fx.embers(lv, c, null, (float) range * 0.6f, 14, 30);
        Fx.punch(lv, c, 0.06f);
        Fx.sound(lv, c, SoundEvents.ANVIL_LAND, 1f, 0.6f);
        Fx.sound(lv, c, SoundEvents.IRON_GOLEM_DAMAGE, 1f, 0.5f);
        Fx.sound(lv, c, SoundEvents.WARDEN_SONIC_BOOM, 0.35f, 0.7f);
        FxNet.shake(lv, c, 12, 0.55f, 4f);
        for (LivingEntity t : lv.getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(range),
                e -> e != p && e.isAlive() && !e.isAlliedTo(p) && e.distanceToSqr(c) <= range * range)) {
            hit(p, t, DAMAGE[3]);
            Vec3 push = t.position().subtract(c).multiply(1, 0, 1).normalize().scale(1.4);
            t.setDeltaMovement(push.x, 0.35, push.z);
            t.hurtMarked = true;
            net.schwarz.remanaoriginssch.neoforge.fx.HitStop.freeze(t, 3);
        }
    }

    private static void hit(ServerPlayer p, LivingEntity t, float dmg) {
        t.hurt(p.damageSources().playerAttack(p), dmg);
    }

    private static List<LivingEntity> around(ServerPlayer p, double r) {
        return p.level().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(r),
                e -> e != p && e.isAlive() && !e.isAlliedTo(p) && e.distanceToSqr(p) <= r * r);
    }

    private static List<LivingEntity> inFront(ServerPlayer p, double r, double minDot) {
        Vec3 look = p.getLookAngle().multiply(1, 0, 1).normalize();
        AABB box = p.getBoundingBox().inflate(r);
        return p.level().getEntitiesOfClass(LivingEntity.class, box, e -> {
            if (e == p || !e.isAlive() || e.isAlliedTo(p) || e.distanceToSqr(p) > r * r) return false;
            Vec3 to = e.position().subtract(p.position()).multiply(1, 0, 1).normalize();
            return look.dot(to) >= minDot;
        });
    }
}
