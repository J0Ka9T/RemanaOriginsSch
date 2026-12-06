package net.schwarz.remanaoriginssch.neoforge.logic;

import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.data.IronFlowData;
import net.schwarz.remanaoriginssch.neoforge.fx.Displays;
import net.schwarz.remanaoriginssch.neoforge.fx.Forms;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import net.schwarz.remanaoriginssch.neoforge.fx.IronDisplay;
import net.schwarz.remanaoriginssch.neoforge.data.ModAttachments;
import net.schwarz.remanaoriginssch.neoforge.power.IronFlowPower;

/**
 * Ultimate: iron body. Phase I (30s) buffs + bigger Skill 1 AoE, Phase II (30s) loops Skill 1 and
 * speeds up Skills 2 and 3 (those hooks live in Skill1/2/3 and read {@code ultPhase}).
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID)
public final class Ultimate {
    private static final int MANA_COST = 80;
    private static final int PHASE_TICKS = 600;    // 30s each
    private static final int COOLDOWN = 2400;      // 120s from activation

    // drawbacks after the ultimate ends
    private static final int DRAWBACK_TICKS = 200;       // 10s
    private static final int SKILL1_LOCK = 300;          // 15s
    private static final int SKILL1_LOCK_FINAL = 400;    // 20s, after Final Move

    private static final ResourceLocation KB_ID = id("ult_knockback_resist");
    private static final ResourceLocation AS_ID = id("ult_attack_speed");

    private Ultimate() {}

    private static ResourceLocation id(String s) {
        return ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, s);
    }

    public static void perform(ServerPlayer p) {
        if (!IronFlowPower.has(p)) return;
        IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
        long now = p.level().getGameTime();
        if (d.ultPhase != 0 || Kla.cooldown(p, Kla.IRON_BODY) > 0 || now < d.endlagUntil) return;
        if (!Kla.needMass(p, 50f)) return; // doc: needs at least 50% stored mass
        if (!Kla.spendMana(p, MANA_COST)) return;
        d.ultPhase = 1;
        d.ultEnd = now + PHASE_TICKS;
        Kla.setCooldown(p, Kla.IRON_BODY, COOLDOWN);

        ServerLevel lv = p.serverLevel();
        Vec3 c = p.position();
        // BUILD (24 ticks): a pillar of liquid iron erupts around Kla,
        // the four weapons form inside it one by one (orbit reveal below)
        d.ultStart = now;
        Fx.pushIn(lv, c, 0.07f, 26);
        Fx.pillar(lv, c, 1.7f, 4.8f, 26);
        Fx.sound(lv, c, SoundEvents.RESPAWN_ANCHOR_CHARGE, 1.5f, 0.45f);
        Fx.sound(lv, c, SoundEvents.HONEY_BLOCK_SLIDE, 1.5f, 0.35f);
        Fx.soundLater(lv, 10, c, SoundEvents.CONDUIT_ACTIVATE, 1.2f, 0.5f);
        p.displayClientMessage(Component.translatable("msg.remanaoriginssch.ult_phase1"), true);
        // BREATH -> RELEASE: the pillar collapses onto the body, then the iron skin bursts into being
        net.schwarz.remanaoriginssch.neoforge.fx.HitStop.later(lv, 22, () -> Forms.coat(p));
        net.schwarz.remanaoriginssch.neoforge.fx.HitStop.later(lv, 26, () -> {
            Vec3 at = p.position();
            FxNet.sendUlt(p, 1);
            Fx.impactFrame(lv, at, 0.9f, 2);
            Fx.punch(lv, at, 0.1f);
            Fx.flash(lv, at.add(0, 1, 0), 2.2f);
            Fx.column(lv, at, 1.4f, 13f, 22);
            Fx.ring(lv, at, 8f, 16);
            Fx.spikeWave(lv, at, 4f, 2f);
            Fx.cracks(lv, at, 6f, 12, 60);
            Fx.embers(lv, at, null, 3f, 30, 50);
            FxNet.shake(lv, at, 14, 0.7f, 3f);
            Fx.sound(lv, at, SoundEvents.WARDEN_SONIC_BOOM, 1.2f, 0.5f);
            Fx.sound(lv, at, SoundEvents.ANVIL_LAND, 1.5f, 0.4f);
        });
        clearOrbit(d);
        for (int i = 0; i < 4; i++) {
            d.orbit.add(Displays.spawn(lv, c.add(0, 1.1, 0), Forms.stack(i + 1),
                    new Displays.Pose(new org.joml.Quaternionf(), Displays.scale(0.05f, 0.05f), new org.joml.Vector3f(8, 8, 8)),
                    PHASE_TICKS * 2 + 60));
        }
    }

    /** Ends the ultimate. {@code finalMoveUsed} = harsher drawback (used by the Final Move). */
    public static void end(ServerPlayer p, boolean finalMoveUsed) {
        IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
        long now = p.level().getGameTime();
        d.ultPhase = 0;
        d.ultEnd = 0;
        clearModifiers(p);
        clearOrbit(d);
        FxNet.sendUlt(p, 0);
        Fx.melt(p.serverLevel(), p); // the iron skin pours off: the drawback is visible

        p.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, DRAWBACK_TICKS, 0, false, false, true));
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, DRAWBACK_TICKS, finalMoveUsed ? 1 : 0, false, false, true));
        Kla.lock(p, Kla.COMBO, finalMoveUsed ? SKILL1_LOCK_FINAL : SKILL1_LOCK);

        Fx.splash(p.serverLevel(), p.position().add(0, 1, 0), 0.9f);
        Fx.sound(p.serverLevel(), p.position(), SoundEvents.CHAIN_BREAK, 1.2f, 0.5f);
        p.displayClientMessage(Component.translatable("msg.remanaoriginssch.ult_end"), true);
    }

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
        if (d.ultPhase == 0) return;
        long now = p.level().getGameTime();

        if (!IronFlowPower.has(p)) { // origin removed mid-ultimate
            d.ultPhase = 0;
            clearModifiers(p);
            return;
        }
        if (now >= d.ultEnd && d.fmAt == 0) {
            if (d.ultPhase == 1) {
                d.ultPhase = 2;
                d.ultEnd = now + PHASE_TICKS;
                ServerLevel lv = p.serverLevel();
                FxNet.sendUlt(p, 2);
                for (int i = 0; i < d.orbit.size(); i++) { // the anchored relics melt where they stand (gold streams: client)
                    Displays.pose(d.orbit.get(i), Forms.stack(i + 1), new Displays.Pose(Displays.pointing(new Vec3(0, -1, 0)),
                            Displays.scale(0.05f, 0.05f), new org.joml.Vector3f(8, 8, 8)), 12);
                }
                Fx.sound(lv, p.position(), SoundEvents.BEACON_POWER_SELECT, 1.5f, 0.5f);
                Fx.sound(lv, p.position(), SoundEvents.HONEY_BLOCK_SLIDE, 1.5f, 0.4f);
                p.displayClientMessage(Component.translatable("msg.remanaoriginssch.ult_phase2"), true);
                net.schwarz.remanaoriginssch.neoforge.fx.HitStop.later(lv, 13, () -> { // he lands: the vacuum wave
                    Fx.sound(lv, p.position(), SoundEvents.ANVIL_LAND, 1.5f, 0.35f);
                    Fx.sound(lv, p.position(), SoundEvents.WARDEN_SONIC_BOOM, 0.8f, 0.4f);
                    Fx.cracks(lv, p.position(), 3f, 8, 50);
                    FxNet.shake(lv, p.position(), 12, 0.45f, 3f);
                });
                Forms.coat(p);
            } else {
                end(p, false);
                return;
            }
        }

        if (p.tickCount % 20 == 0) applyBuffs(p);
        if (p.tickCount % 30 == 0) Fx.shell(p.serverLevel(), p, 32);
        if (p.tickCount % 2 == 0 && d.fmAt == 0) orbit(p, d, now);
        if (d.ultPhase == 1 && now % 22 == 0) Fx.sound(p.serverLevel(), p.position(), SoundEvents.WARDEN_HEARTBEAT, 0.7f, 0.6f); // the relics' heartbeat
        if (p.tickCount % 40 == 0) FxNet.sendUlt(p, d.ultPhase); // late joiners see the iron skin too
        if (d.ultPhase == 2) {
            if (p.tickCount % 20 == 0) Fx.embers(p.serverLevel(), p.position(), p, 0.5f, 10, 30);
            if (p.tickCount % 8 == 0 && p.getDeltaMovement().horizontalDistanceSqr() > 0.003 && p.onGround()) {
                Fx.cracks(p.serverLevel(), p.position(), 0.9f, 5, 30); // the ground cracks under each step
            }
        }
    }

    /** Dying ends it quietly (no drawback, the body is reset anyway). */
    @SubscribeEvent
    public static void onDeath(LivingDeathEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
        if (d.ultPhase == 0) return;
        d.ultPhase = 0;
        d.fmAt = 0;
        clearModifiers(p);
        clearOrbit(d);
        FxNet.sendUlt(p, 0);
    }

    /**
     * Phase I: knuckle, sword, scythe and staff fall from the sky one by one and impale the ground at the four cardinal
     * points, perfectly still, hilts leaning in toward Kla. Phase II: they have melted into him and wait, hidden, at the chest.
     */
    private static void orbit(ServerPlayer p, IronFlowData d, long now) {
        if (d.ultPhase == 2) {
            if (now - (d.ultEnd - PHASE_TICKS) < 14) return; // still melting where they stand
            for (int i = 0; i < d.orbit.size(); i++) Displays.move(d.orbit.get(i), Forms.stack(i + 1), p.position().add(0, 1.1, 0), 2);
            return;
        }
        float s0 = 1.15f;
        for (int i = 0; i < d.orbit.size(); i++) {
            long land = d.ultStart + 16 + i * 4;
            float fall = Math.min(1f, Math.max(0f, (now - (land - 8)) / 8f));
            float drop = 1f - fall * fall; // accelerating down
            double a = i * Math.PI / 2;
            Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a));
            Vec3 pos = p.position().add(out.scale(2.7)).add(0, 0.3 * s0 + drop * 7.0, 0);
            var stack = Forms.stack(i + 1);
            Displays.move(d.orbit.get(i), stack, pos, 2);
            float s = fall > 0f ? s0 : 0.05f;
            Displays.pose(d.orbit.get(i), stack, new Displays.Pose(Displays.pointing(new Vec3(out.x * 0.14, -1, out.z * 0.14)),
                    Displays.scale(s, s), new org.joml.Vector3f(8, 8, 8)), 2);
            if (now >= land && now < land + 2) { // it bites into the stone
                ServerLevel lv = p.serverLevel();
                Vec3 g = p.position().add(out.scale(2.7));
                Fx.cracks(lv, g, 1.2f, 5, 40);
                Fx.sound(lv, g, SoundEvents.ANVIL_LAND, 1f, 0.5f + 0.05f * i);
                FxNet.shake(lv, g, 4, 0.2f, 4f);
            }
        }
    }

    private static void clearOrbit(IronFlowData d) {
        for (IronDisplay e : d.orbit) e.discard();
        d.orbit.clear();
    }

    private static void applyBuffs(ServerPlayer p) {
        // amplifier 1 = level II
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 40, 1, true, false));
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 40, 1, true, false));
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 40, 1, true, false));
        modifier(p, Attributes.KNOCKBACK_RESISTANCE, KB_ID, 0.6);
        modifier(p, Attributes.ATTACK_SPEED, AS_ID, 1.0);
    }

    private static void modifier(ServerPlayer p, Holder<Attribute> attr, ResourceLocation id, double amount) {
        var inst = p.getAttribute(attr);
        if (inst != null) inst.addOrUpdateTransientModifier(new AttributeModifier(id, amount, AttributeModifier.Operation.ADD_VALUE));
    }

    private static void clearModifiers(ServerPlayer p) {
        var kb = p.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
        if (kb != null) kb.removeModifier(KB_ID);
        var as = p.getAttribute(Attributes.ATTACK_SPEED);
        if (as != null) as.removeModifier(AS_ID);
    }
}
