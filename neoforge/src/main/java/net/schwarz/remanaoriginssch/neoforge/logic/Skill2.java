package net.schwarz.remanaoriginssch.neoforge.logic;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.data.IronFlowData;
import net.schwarz.remanaoriginssch.neoforge.fx.Forms;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import net.schwarz.remanaoriginssch.neoforge.data.ModAttachments;
import net.schwarz.remanaoriginssch.neoforge.power.IronFlowPower;

/** Skill 2: counter stance. Hit within the window = reflect. No hit = miss, mana wiped + endlag + punish. */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID)
public final class Skill2 {
    private static final int MANA_COST = 25;
    private static final int WINDOW = 80;          // 4s
    private static final int COOLDOWN = 280;       // 14s
    private static final float COUNTER_DAMAGE = 16f;
    private static final double MELEE_MAX = 5.0;   // beyond this a hit counts as ranged
    // miss punishment
    private static final int MISS_SLOW = 80;       // Slowness I, 4s
    private static final int MISS_SKILL1_LOCK = 60; // 3s
    // doc lists no endlag on a miss (mana wipe, Slowness I 4s, Skill 1 locked 3s only)
    private static final int MISS_ENDLAG = 0;

    private Skill2() {}

    public static void perform(ServerPlayer p) {
        if (!IronFlowPower.has(p)) return;
        IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
        long now = p.level().getGameTime();
        if (now < d.endlagUntil || Kla.cooldown(p, Kla.COUNTER) > 0 || d.counterEnd > now) return;
        if (!Kla.spendMana(p, MANA_COST)) return;
        boolean p2 = d.ultPhase == 2;
        d.counterEnd = now + (p2 ? WINDOW * 2 : WINDOW);
        Kla.setCooldown(p, Kla.COUNTER, p2 ? COOLDOWN * 6 / 14 : COOLDOWN);
        Forms.coat(p);
        Fx.shell(p.serverLevel(), p, (int) (d.counterEnd - now));
        Fx.sound(p.serverLevel(), p.position(), SoundEvents.IRON_GOLEM_REPAIR, 1f, 0.8f);
    }

    @SubscribeEvent
    public static void onIncoming(LivingIncomingDamageEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !IronFlowPower.has(p)) return;
        IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
        long now = p.level().getGameTime();
        if (d.counterEnd == 0 || now >= d.counterEnd) return;

        DamageSource src = e.getSource();
        boolean ranged = src.is(DamageTypeTags.IS_PROJECTILE)
                || (src.getEntity() != null && src.getEntity().distanceTo(p) > MELEE_MAX);
        if (src.getEntity() == null && !ranged) return; // environmental damage is not counterable

        e.setCanceled(true);
        d.counterEnd = 0;
        if (ranged) reflect(p, e, src);
        else meleeCounter(p, d);
    }

    /** Close range: no damage taken, AoE 16 + knockback + Slowness II 3s, reset Skill 1 so the combo can start at once. */
    private static void meleeCounter(ServerPlayer p, IronFlowData d) {
        ServerLevel lv = p.serverLevel();
        Vec3 c = p.position().add(0, 0.2, 0);
        Fx.flash(lv, c.add(0, 1, 0), 1.3f);
        Fx.slash(lv, c.add(0, 1, 0), p.getLookAngle(), (float) MELEE_MAX, (float) Math.PI, 0f);
        Fx.ring(lv, c, (float) MELEE_MAX + 1, 10);
        Fx.impactFrame(lv, c, 0.7f, 1);
        Fx.punch(lv, c, 0.07f);
        Entity attacker = p.getLastHurtByMob();
        Vec3 aim = attacker != null ? attacker.position().subtract(p.position()) : p.getLookAngle();
        Fx.lances(lv, c.add(0, 1.1, 0), aim.multiply(1, 0.3, 1), (float) MELEE_MAX); // spikes burst out of the body
        Fx.lances(lv, c.add(0, 0.9, 0), aim.scale(-1).multiply(1, 0.3, 1), 2.5f);
        Fx.cracks(lv, c, 3.5f, 7, 35);
        Fx.sound(lv, c, SoundEvents.ANVIL_LAND, 1f, 1.2f);
        Fx.sound(lv, c, SoundEvents.SHIELD_BLOCK, 1f, 0.7f);
        Forms.burst(p, c.add(0, 1, 0));
        FxNet.shake(lv, c, 8, 0.4f, 4f);
        for (LivingEntity t : p.level().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(MELEE_MAX),
                x -> x != p && x.isAlive() && !x.isAlliedTo(p))) {
            t.hurt(p.damageSources().playerAttack(p), COUNTER_DAMAGE);
            Vec3 push = t.position().subtract(p.position()).multiply(1, 0, 1).normalize().scale(1.2);
            t.setDeltaMovement(push.x, 0.3, push.z);
            t.hurtMarked = true;
            t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1, false, false, true));
            net.schwarz.remanaoriginssch.neoforge.fx.HitStop.freeze(t, 3);
        }
        Kla.setCooldown(p, Kla.COMBO, 0);
        d.combo = 0;
    }

    /** Long range: no damage taken, bounce projectile back, attacker takes 50% of the original damage. */
    private static void reflect(ServerPlayer p, LivingIncomingDamageEvent e, DamageSource src) {
        ServerLevel lv = p.serverLevel();
        Vec3 chest = p.position().add(0, 1.2, 0);
        Fx.flash(lv, chest, 0.9f);
        Fx.sound(lv, chest, SoundEvents.SHIELD_BLOCK, 1f, 1.1f);
        Fx.sound(lv, chest, SoundEvents.ANVIL_LAND, 0.8f, 1.5f);
        Forms.burst(p, chest);
        FxNet.shake(lv, chest, 4, 0.2f);
        if (src.getEntity() instanceof LivingEntity a && a != p) {
            Fx.chain(lv, p, a); // a tendril snatches the shot and whips it back
        }
        if (src.getDirectEntity() instanceof Projectile proj) {
            proj.setDeltaMovement(proj.getDeltaMovement().scale(-1));
            proj.setOwner(p);
            proj.hurtMarked = true;
        }
        if (src.getEntity() instanceof LivingEntity attacker && attacker != p) {
            attacker.hurt(p.damageSources().playerAttack(p), e.getAmount() * 0.5f);
        }
    }

    /** Window ran out with no hit: miss. */
    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
        if (d.counterEnd == 0) return;
        long now = p.level().getGameTime();
        if (now < d.counterEnd) {
            return;
        }

        Fx.melt(p.serverLevel(), p); // the shell cracks and pours off: the punish reads
        Fx.sound(p.serverLevel(), p.position(), SoundEvents.CHAIN_BREAK, 1f, 0.6f);
        Fx.sound(p.serverLevel(), p.position(), SoundEvents.HONEY_BLOCK_SLIDE, 1f, 0.4f);
        d.counterEnd = 0;
        Kla.setMana(p, 0);
        Kla.lock(p, Kla.COMBO, MISS_SKILL1_LOCK);
        d.endlagUntil = now + MISS_ENDLAG;
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, MISS_SLOW, 0, false, false, true));
        p.displayClientMessage(Component.translatable("msg.remanaoriginssch.counter_missed"), true);
    }

    /** Endlag also blocks plain melee attacks. */
    @SubscribeEvent
    public static void onAttack(AttackEntityEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        if (p.level().getGameTime() < p.getData(ModAttachments.IRON_FLOW).endlagUntil) e.setCanceled(true);
    }
}
