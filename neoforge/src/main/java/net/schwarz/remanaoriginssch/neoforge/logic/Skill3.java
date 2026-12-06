package net.schwarz.remanaoriginssch.neoforge.logic;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.data.IronFlowData;
import net.schwarz.remanaoriginssch.neoforge.fx.Displays;
import net.schwarz.remanaoriginssch.neoforge.fx.Forms;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;
import net.schwarz.remanaoriginssch.neoforge.data.ModAttachments;
import net.schwarz.remanaoriginssch.neoforge.power.IronFlowPower;

/** Skill 3: forge stored mass into a giant weapon and smash the aimed spot. Power scales with mass tier. */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID)
public final class Skill3 {
    private static final int MANA_COST = 35;
    private static final int COOLDOWN = 400;   // 20s
    private static final int WINDUP = 20;      // 1s forging time
    // per tier: low (25-50%), mid (50-75%), high (75-100%)
    private static final double[] RANGE = {8, 12, 16};
    private static final float[] DAMAGE = {20f, 30f, 40f};
    // ponytail: doc says "use 25-50% by power level" without exact split. Tune here.
    private static final float[] MASS_COST = {25f, 35f, 50f};
    private static final double RADIUS = 4;
    private static final double LIFT = 0.85;   // about 3 blocks up
    private static final Vector3f STAFF_GRIP = new Vector3f(8, 0, 8); // model px held in the fist
    private static final float STAFF_REACH = 31.5f / 16f;            // grip-to-tip length at scale 1

    private Skill3() {}

    public static void perform(ServerPlayer p) {
        if (!IronFlowPower.has(p)) return;
        IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
        long now = p.level().getGameTime();
        if (now < d.endlagUntil || Kla.cooldown(p, Kla.SMASH) > 0 || d.slamAt != 0) return;
        if (!Kla.needMass(p, 25f)) return; // doc: needs at least 25% stored mass
        float mass = Kla.mass(p);
        if (!Kla.spendMana(p, MANA_COST)) return;

        int tier = mass >= 75f ? 2 : mass >= 50f ? 1 : 0;
        boolean p2 = d.ultPhase == 2; // Phase II: half mass cost, +4 range, near-instant forging
        Kla.setMass(p, mass - (p2 ? MASS_COST[tier] / 2 : MASS_COST[tier]));
        Vec3 target = p.pick(RANGE[tier] + (p2 ? 4 : 0), 0f, false).getLocation();
        d.slamX = target.x;
        d.slamY = target.y;
        d.slamZ = target.z;
        d.slamTier = tier;
        d.slamWeak = p2 && mass < 40f; // doc: very low mass in Phase II weakens Skill 3
        d.slamWindup = p2 ? 5 : WINDUP;
        d.slamAt = now + d.slamWindup;
        Kla.setCooldown(p, Kla.SMASH, COOLDOWN);
        Fx.sound(p.serverLevel(), p.position(), SoundEvents.ANVIL_PLACE, 1f, 0.5f);
        Vec3 grip = p.position().add(0, 1.4, 0);
        Vec3 look = p.getLookAngle();
        ItemStack staff = Forms.stack(Forms.STAFF);
        Forms.set(p, Forms.NONE, 0);
        Forms.reshape(p, grip, 18);
        Fx.mark(p.serverLevel(), target, (float) RADIUS, d.slamWindup);
        // build: liquid veins crawl to the mark, the camera leans in
        Fx.pushIn(p.serverLevel(), p.position(), 0.05f, d.slamWindup + 6);
        Fx.veins(p.serverLevel(), p.position(), target, d.slamWindup, false);
        Fx.sound(p.serverLevel(), p.position(), SoundEvents.RESPAWN_ANCHOR_CHARGE, 1f, 0.5f);
        Fx.staff(p.serverLevel(), p, target, d.slamWindup, tier); // the colossal liquid staff (client geometry)
    }

    /** Forging: mass spirals up over the arm, and a warning ring grows on the target spot. */
    private static void windup(ServerPlayer p, IronFlowData d, long now) {
        ServerLevel lv = p.serverLevel();
        double t = 1.0 - (d.slamAt - now) / (double) d.slamWindup; // 0..1
        Vec3 arm = p.position().add(0, 1.6 + t * 1.2, 0);
        if ((d.slamAt - now) % 7 == 0 && d.slamAt - now > 3) Fx.converge(lv, arm, 1.1f, 9);
    }

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
        long now = p.level().getGameTime();
        if (d.slamDisplay != null && d.slamRetractAt != 0 && now >= d.slamRetractAt) { // shrink back into nothing
            Vec3 dir = new Vec3(d.slamX, d.slamY, d.slamZ).subtract(d.slamDisplay.position());
            Displays.pose(d.slamDisplay, Forms.stack(Forms.STAFF),
                    new Displays.Pose(Displays.pointing(dir), Displays.scale(0.05f, 0.05f), STAFF_GRIP), 6);
            d.slamDisplay = null;
            d.slamRetractAt = 0;
        }
        if (d.slamAt == 0) return;
        if (now < d.slamAt) {
            windup(p, d, now);
            return;
        }
        d.slamAt = 0;

        ServerLevel level = p.serverLevel();
        Vec3 c = new Vec3(d.slamX, d.slamY, d.slamZ);
        for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class,
                new net.minecraft.world.phys.AABB(c, c).inflate(RADIUS),
                x -> x != p && x.isAlive() && !x.isAlliedTo(p) && x.position().distanceToSqr(c) <= RADIUS * RADIUS)) {
            t.hurt(p.damageSources().playerAttack(p), DAMAGE[d.slamTier] * (d.slamWeak ? 0.7f : 1f));
            Vec3 push = t.position().subtract(c).multiply(1, 0, 1).normalize().scale(0.8);
            t.setDeltaMovement(push.x, LIFT, push.z);
            t.hurtMarked = true;
            net.schwarz.remanaoriginssch.neoforge.fx.HitStop.freeze(t, 4);
        }
        int tier = d.slamTier;
        Fx.flash(level, c.add(0, 0.5, 0), 1.6f + 0.6f * tier);
        Fx.ring(level, c, (float) RADIUS + 2 + 2 * tier, 14 + 2 * tier);
        Fx.spikeWave(level, c, (float) RADIUS + tier, 1.8f + 0.6f * tier);
        Fx.cracks(level, c, (float) RADIUS + 2 + tier, 10 + 2 * tier, 50);
        Fx.embers(level, c, null, (float) RADIUS, 20 + 6 * tier, 45);
        Fx.impactFrame(level, c, 0.8f, 1);
        Fx.punch(level, c, 0.08f + 0.02f * tier);
        Fx.sound(level, c, SoundEvents.WARDEN_SONIC_BOOM, 0.6f + 0.2f * tier, 0.55f);
        Fx.soundLater(level, 6, c, SoundEvents.LAVA_POP, 1f, 0.6f);
        // afterglow: the liquid drains back across the ground into Kla
        Vec3 home = p.position();
        net.schwarz.remanaoriginssch.neoforge.fx.HitStop.later(level, 14, () -> Fx.veins(level, home, c, 26, true));
        Fx.sound(level, c, SoundEvents.ANVIL_LAND, 1.5f, 0.5f);
        Fx.sound(level, c, SoundEvents.IRON_GOLEM_DAMAGE, 1.5f, 0.4f);
        Fx.sound(level, c, SoundEvents.PLAYER_ATTACK_KNOCKBACK, 1.5f, 0.5f);
        FxNet.shake(level, c, 18, 0.55f + 0.15f * tier, 3.5f);
        Forms.burst(p, c.add(0, 0.3, 0));
        d.slamRetractAt = now + 8;
    }
}
