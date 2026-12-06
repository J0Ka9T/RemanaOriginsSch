package net.schwarz.remanaoriginssch.neoforge.logic;

import com.iafenvoy.origins.attachment.OriginDataHolder;
import com.iafenvoy.origins.data.power.component.builtin.ResourceComponent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.data.AnonData;
import net.schwarz.remanaoriginssch.neoforge.data.ModAttachments;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import net.schwarz.remanaoriginssch.neoforge.fx.HitStop;
import net.schwarz.remanaoriginssch.neoforge.power.AnonPower;

/**
 * Anon (ผู้แบกโลก), the one who bears the world, after Pla Anon, the great fish under the earth whose every turn is an
 * earthquake.
 * <ul>
 *   <li>Passive 1, Bearer of the World (hold Ctrl, standing still): every second +1 "weight borne" stack = +3% defence
 *       (incoming damage divided by 1 + defence, so it works with no armour), no cap. Let go or move: half the stacks fall at once, the rest drain away over 10 s.
 *       While bearing, the arkom is refined: mana keeps filling past 100% (up to 200%).</li>
 *   <li>Passive 2, Blessing of the Earth: a lethal blow is cancelled; all mana is spent and HP returns as the same % of
 *       max HP (mana 74% = 74% HP, capped at 100%). 3 min cooldown.</li>
 *   <li>Skill 1, Earth Stomp (R, 30%): everyone within 16 is stunned 2 s and pulled in; you gain Resistance I and 20 HP.
 *       With mana over 100%, every step you take shakes the screens of those around you.</li>
 *   <li>Skill 2, Dam Shell (V, 30%): dash up to 32 blocks (press again to cancel), 15 damage to what you pass through; the
 *       dam swallows every blow (untouchable) during the dash and 4 s after, +60% speed. Then 12 s to land one normal hit
 *       worth 50% of the damage swallowed.</li>
 *   <li>Skill 3, Tectonic Shift (C, 60%): a quake wave rolls out to 32 blocks; damage = 10% max HP + 0.5 x defence%.</li>
 *   <li>Ultimate, Become Anon (X): 30 s giant form: Health Boost/Resistance/Regeneration III, +40% speed, swims like the
 *       fish (water, and through rock: crouch on the ground for 0.75 s to dive), every step quakes, sprinting rams, attacks
 *       deal + 5% max HP.</li>
 * </ul>
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID)
public final class Anon {
    public static final ResourceLocation MANA = id("an_mana"), STOMP = id("an_stomp"), DAM = id("an_dam"),
            TECTONIC = id("an_tectonic"), FORM = id("an_form");
    public static final int MAX_MANA = 200, FULL = 100;

    // VFX kinds (client: AnonFx)
    public static final int STOMP_FX = 50, DAM_FX = 51, DAM_END = 52, TECTONIC_FX = 53, FORM_FX = 54, REVIVE = 55,
            STEP = 56, STUN = 57, PULL = 58, FORM_END = 59, RAM = 60;
    public static final int F_BEARING = 1, F_SHELL = 2, F_FORM = 4, F_OVER = 8, F_BURROW = 16;

    /** Client side only: the local player is swimming through rock (from the server's sync). */
    public static volatile boolean clientBurrow;

    private static final int STOMP_CD = 600, DAM_CD = 600, TECTONIC_CD = 1200, FORM_CD = 3600, BLESSING_CD = 3600;
    private static final int COST_MID = 30, COST_HIGH = 60;
    private static final int FORM_TICKS = 600, SHELL_AFTER = 80, STUN_TICKS = 40, STRIKE_WINDOW = 240, BURROW_SNEAK = 15;
    private static final double DASH_RANGE = 32, DASH_SPEED = 1.6;
    private static final float DASH_DMG = 15f;

    private static final ResourceLocation FLIGHT_ID = id("an_burrow_flight"),
            SHELL_SPEED = id("an_dam_speed"), FORM_SCALE = id("an_form_scale"), FORM_SPEED = id("an_form_speed"),
            STUN_MOVE = id("an_stun_move"), STUN_JUMP = id("an_stun_jump");

    private record Wave(ServerPlayer caster, Vec3 c, long start, float dmg, Set<Integer> hit) {}

    private static final List<Wave> WAVES = new ArrayList<>();
    private static final Map<LivingEntity, Long> STUNNED = new WeakHashMap<>();

    private Anon() {}

    private static ResourceLocation id(String p) {
        return ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, p);
    }

    public static boolean has(Player p) {
        return AnonPower.has(p);
    }

    public static AnonData data(Player p) {
        return p.getData(ModAttachments.ANON);
    }

    // ------------------------------------------------------------------ mana
    public static int mana(Player p) {
        return OriginDataHolder.get(p).getComponent(MANA, ResourceComponent.class).map(ResourceComponent::getValue).orElse(0);
    }

    public static void setMana(Player p, int v) {
        OriginDataHolder.get(p).getComponent(MANA, ResourceComponent.class).ifPresent(c -> c.setValue(Mth.clamp(v, 0, MAX_MANA)));
    }

    private static boolean ready(ServerPlayer p, ResourceLocation skill, int cost) {
        if (!has(p) || Kla.cooldown(p, skill) > 0) return false;
        if (mana(p) < cost) {
            p.displayClientMessage(Component.translatable("msg.remanaoriginssch.no_mana"), true);
            return false;
        }
        setMana(p, mana(p) - cost);
        return true;
    }

    /** Defence % granted by the weight borne (3% per stack). */
    public static float defencePct(Player p) {
        return data(p).stacks * 3f;
    }

    static void vfx(ServerLevel lv, int kind, int entity, Vec3 at, Vec3 dir, float scale, float aux, int ticks) {
        Fx.send(lv, kind, entity, at, dir, scale, aux, ticks);
    }

    private static List<LivingEntity> foes(ServerPlayer p, double r) {
        return p.serverLevel().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(r),
                e -> e != p && e.isAlive() && !e.isAlliedTo(p) && e.distanceToSqr(p) <= r * r && !e.isSpectator());
    }

    private static void modifier(LivingEntity e, Holder<Attribute> attr, ResourceLocation id, double amount, AttributeModifier.Operation op) {
        var inst = e.getAttribute(attr);
        if (inst == null) return;
        if (amount == 0) inst.removeModifier(id);
        else inst.addOrUpdateTransientModifier(new AttributeModifier(id, amount, op));
    }

    /** Drag toward {@code c}: farther targets fly harder, all land around the caster. */
    private static void pull(LivingEntity t, Vec3 c, double cap) {
        Vec3 d = c.subtract(t.position()).multiply(1, 0, 1);
        double dist = d.length();
        if (dist < 1.2) return;
        Vec3 v = d.normalize().scale(Math.min(cap, dist * 0.085));
        t.setDeltaMovement(v.x, 0.38, v.z);
        t.hurtMarked = true;
    }

    private static void stun(LivingEntity t, int ticks) {
        STUNNED.put(t, t.level().getGameTime() + ticks);
        modifier(t, Attributes.MOVEMENT_SPEED, STUN_MOVE, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        modifier(t, Attributes.JUMP_STRENGTH, STUN_JUMP, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        if (t instanceof Mob m) m.getNavigation().stop();
        vfx((ServerLevel) t.level(), STUN, t.getId(), t.position(), Vec3.ZERO, 1f, 0, ticks);
    }

    // ------------------------------------------------------------------ passive 1: bearer of the world
    public static void bear(ServerPlayer p, boolean held) {
        if (has(p)) data(p).bearing = held;
    }

    private static void tickWeight(ServerPlayer p, AnonData d, long now) {
        Vec3 mv = p.getDeltaMovement();
        boolean still = p.onGround() && mv.x * mv.x + mv.z * mv.z < 0.0004 && !p.isPassenger();
        boolean holding = d.bearing && still;
        if (holding) {
            if (d.decaying) d.decaying = false; // the weight is taken up again where it was
            if (++d.stillTicks % 20 == 0) {
                d.stacks = (float) Math.floor(d.stacks) + 1f;
                ServerLevel lv = p.serverLevel();
                if ((int) d.stacks % 5 == 0) {
                    Fx.sound(lv, p.position(), SoundEvents.DEEPSLATE_BREAK, 0.8f, 0.5f);
                    FxNet.shake(lv, p.position(), 6, 0.08f + 0.01f * Math.min(20, d.stacks), 4f);
                }
            }
        } else {
            d.stillTicks = 0;
            if (d.stacks > 0f) {
                if (!d.decaying) { // let go: half falls away at once, the rest drains over 10 s
                    d.decaying = true;
                    d.decayFrom = d.stacks * 0.5f;
                    d.decayStart = now;
                    Fx.sound(p.serverLevel(), p.position(), SoundEvents.GRAVEL_BREAK, 1f, 0.6f);
                }
                d.stacks = Math.max(0f, d.decayFrom * (1f - (now - d.decayStart) / 200f));
                if (d.stacks <= 0f) d.decaying = false;
            }
        }
    }

    /** The hook read by the Player mixin: swimming through rock turns collisions off. */
    public static boolean phasing(Player p) {
        return p.level().isClientSide ? clientBurrow && p.isControlledByLocalInstance() : has(p) && data(p).burrow;
    }

    // ------------------------------------------------------------------ passive 2: blessing of the earth
    @SubscribeEvent
    public static void onDeath(LivingDeathEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !has(p)) return;
        AnonData d = data(p);
        long now = p.level().getGameTime();
        int m = mana(p);
        if (now < d.blessingReady || m <= 0) return;
        e.setCanceled(true);
        float pct = Math.min(1f, m / (float) FULL);
        p.setHealth(Math.max(1f, p.getMaxHealth() * pct));
        setMana(p, 0);
        d.blessingReady = now + BLESSING_CD;
        ServerLevel lv = p.serverLevel();
        vfx(lv, REVIVE, p.getId(), p.position(), Vec3.ZERO, pct, 0, 50);
        Fx.sound(lv, p.position(), SoundEvents.TOTEM_USE, 0.7f, 0.5f);
        Fx.sound(lv, p.position(), SoundEvents.BELL_RESONATE, 1.5f, 0.6f);
        FxNet.shake(lv, p.position(), 16, 0.4f, 3f);
        p.displayClientMessage(Component.translatable("msg.remanaoriginssch.an_blessing", Math.round(pct * 100)), true);
    }

    // ------------------------------------------------------------------ skill 1: earth stomp
    public static void stomp(ServerPlayer p) {
        if (!ready(p, STOMP, COST_MID)) return;
        Kla.setCooldown(p, STOMP, STOMP_CD);
        ServerLevel lv = p.serverLevel();
        Vec3 c = p.position();
        for (LivingEntity t : foes(p, 16)) {
            pull(t, c, 1.5);
            stun(t, STUN_TICKS);
            vfx(lv, PULL, t.getId(), t.position(), Vec3.ZERO, 1f, p.getId(), 12);
        }
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 200, 0, false, true, true));
        p.heal(20f);
        vfx(lv, STOMP_FX, p.getId(), c, Vec3.ZERO, 16f, 0, 30);
        FxNet.shake(lv, c, 24, 0.6f, 4f);
        Fx.punch(lv, c, 0.12f);
        Fx.sound(lv, c, SoundEvents.WARDEN_SONIC_BOOM, 1.2f, 0.4f);
        Fx.sound(lv, c, SoundEvents.ANVIL_LAND, 1.5f, 0.4f);
        Fx.sound(lv, c, SoundEvents.ROOTED_DIRT_BREAK, 2f, 0.5f);
    }

    // ------------------------------------------------------------------ skill 2: dam shell
    public static void dam(ServerPlayer p) {
        AnonData d = data(p);
        ServerLevel lv = p.serverLevel();
        long now = lv.getGameTime();
        if (d.dashUntil > now) { // pressed again mid-dash: stop here (the shell keeps its 4 s)
            endDash(p, d, now);
            return;
        }
        if (!ready(p, DAM, COST_MID)) return;
        Kla.setCooldown(p, DAM, DAM_CD);
        Vec3 dir = p.getLookAngle();
        if (p.onGround() || dir.horizontalDistanceSqr() < 1e-4) { // on the ground: along it; in the air: along the aim, up or down
            dir = dir.multiply(1, 0, 1);
            dir = dir.lengthSqr() < 1e-4 ? Vec3.directionFromRotation(0, p.getYRot()).multiply(1, 0, 1) : dir;
        }
        dir = dir.normalize();
        Vec3 from = p.position().add(0, 0.9, 0);
        var hit = lv.clip(new net.minecraft.world.level.ClipContext(from, from.add(dir.scale(DASH_RANGE)),
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, p));
        double dist = hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? DASH_RANGE
                : Math.max(0, from.distanceTo(hit.getLocation()) - 1.0);
        int dashTicks = (int) Math.ceil(dist / DASH_SPEED);
        d.dashDir = dir;
        d.dashUntil = dashTicks > 0 ? now + dashTicks : 0;
        d.dashHit.clear();
        d.shellUntil = now + dashTicks + SHELL_AFTER; // untouchable through the dash and 4 s after it
        d.absorbed = 0;
        d.strikeUntil = 0;
        d.strikeDmg = 0;
        modifier(p, Attributes.MOVEMENT_SPEED, SHELL_SPEED, 0.6, AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
        Vec3 c = p.position();
        vfx(lv, DAM_FX, p.getId(), c, Vec3.ZERO, 1f, 0, dashTicks + SHELL_AFTER);
        Fx.sound(lv, c, SoundEvents.RESPAWN_ANCHOR_CHARGE, 1.5f, 0.5f);
        Fx.sound(lv, c, SoundEvents.BASALT_PLACE, 2f, 0.4f);
        FxNet.shake(lv, c, 12, 0.3f, 5f);
        Fx.punch(lv, c, 0.06f);
    }

    private static void endDash(ServerPlayer p, AnonData d, long now) {
        d.dashUntil = 0;
        d.shellUntil = now + SHELL_AFTER;
        p.setDeltaMovement(p.getDeltaMovement().multiply(0.2, 1, 0.2));
        p.hurtMarked = true;
    }

    /** One tick of the dash: run along the aim at a fixed speed, 15 damage to whatever is passed through (once each). */
    private static void dashTick(ServerPlayer p, AnonData d, long now) {
        if (now >= d.dashUntil || p.horizontalCollision || d.dashDir.y != 0 && p.verticalCollision) {
            endDash(p, d, now);
            return;
        }
        Vec3 dm = p.getDeltaMovement();
        p.setDeltaMovement(d.dashDir.x * DASH_SPEED, d.dashDir.y != 0 ? d.dashDir.y * DASH_SPEED : p.onGround() ? 0 : Math.max(dm.y, -0.08), d.dashDir.z * DASH_SPEED);
        p.hurtMarked = true;
        ServerLevel lv = p.serverLevel();
        for (LivingEntity t : lv.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(1.2),
                e -> e != p && e.isAlive() && !e.isAlliedTo(p) && !e.isSpectator() && !d.dashHit.contains(e.getId()))) {
            d.dashHit.add(t.getId());
            t.hurt(p.damageSources().playerAttack(p), DASH_DMG);
            t.setDeltaMovement(d.dashDir.x * 0.8, 0.4, d.dashDir.z * 0.8);
            t.hurtMarked = true;
            vfx(lv, RAM, t.getId(), t.position(), d.dashDir, 1f, p.getId(), 16);
            Fx.sound(lv, t.position(), SoundEvents.PLAYER_ATTACK_KNOCKBACK, 1.5f, 0.5f);
        }
    }

    /** The shell is spent: whatever it swallowed becomes one empowered blow (50%) for the next 12 s. */
    private static void shellEnd(ServerPlayer p, AnonData d, long now) {
        modifier(p, Attributes.MOVEMENT_SPEED, SHELL_SPEED, 0, AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
        ServerLevel lv = p.serverLevel();
        Vec3 c = p.position();
        if (d.absorbed > 0) {
            d.strikeDmg = d.absorbed * 0.5f;
            d.strikeUntil = now + STRIKE_WINDOW;
        }
        vfx(lv, DAM_END, p.getId(), c, Vec3.ZERO, 4f, d.absorbed, 24);
        Fx.sound(lv, c, SoundEvents.DEEPSLATE_BREAK, 2f, 0.4f);
        FxNet.shake(lv, c, 8, 0.3f, 4f);
        if (d.strikeDmg > 0) p.displayClientMessage(Component.translatable("msg.remanaoriginssch.an_strike", Math.round(d.strikeDmg)), true);
    }

    @SubscribeEvent
    public static void onHurt(LivingIncomingDamageEvent e) {
        if (e.getEntity() instanceof ServerPlayer p && has(p)) {
            AnonData d = data(p);
            if (p.level().getGameTime() < d.shellUntil) { // the dam swallows every blow
                d.absorbed += e.getAmount();
                vfx(p.serverLevel(), DAM_FX, p.getId(), p.position(), Vec3.ZERO, -1f, e.getAmount(), 8); // a ripple on the dam
                e.setCanceled(true);
                return;
            }
            // weight borne: +3% defence per stack
            float def = defencePct(p);
            if (def > 0 && !e.getSource().is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) {
                e.setAmount(e.getAmount() / (1f + def / 100f));
            }
        }
        if (e.getSource().getEntity() instanceof ServerPlayer p && e.getSource().getDirectEntity() == p && has(p)) {
            AnonData d = data(p);
            long now = p.level().getGameTime();
            if (now < d.strikeUntil && d.strikeDmg > 0) { // the one blow the dam gives back: 50% of what it swallowed
                e.setAmount(d.strikeDmg);
                d.strikeDmg = 0;
                d.strikeUntil = 0;
                FxNet.shake(p.serverLevel(), e.getEntity().position(), 10, 0.4f, 4f);
                Fx.sound(p.serverLevel(), e.getEntity().position(), SoundEvents.ANVIL_LAND, 1.2f, 0.5f);
            } else if (now < d.formUntil) { // Anon's blows carry the weight of its body
                e.setAmount(e.getAmount() + p.getMaxHealth() * 0.05f);
            }
        }
    }

    // ------------------------------------------------------------------ skill 3: tectonic shift
    public static void tectonic(ServerPlayer p) {
        if (!ready(p, TECTONIC, COST_HIGH)) return;
        Kla.setCooldown(p, TECTONIC, TECTONIC_CD);
        ServerLevel lv = p.serverLevel();
        Vec3 c = p.position();
        float dmg = p.getMaxHealth() * 0.10f + defencePct(p) * 0.5f;
        WAVES.add(new Wave(p, c, lv.getGameTime() + 6, dmg, new HashSet<>()));
        vfx(lv, TECTONIC_FX, p.getId(), c, Vec3.ZERO, 32f, 0, 40);
        Fx.sound(lv, c, SoundEvents.WARDEN_EMERGE, 1.5f, 0.6f);
        Fx.soundLater(lv, 6, c, SoundEvents.WARDEN_SONIC_BOOM, 2f, 0.35f);
        Fx.soundLater(lv, 6, c, SoundEvents.GENERIC_EXPLODE.value(), 1.5f, 0.5f);
        Fx.pushIn(lv, c, 0.07f, 8);
        HitStop.later(lv, 6, () -> {
            FxNet.shake(lv, c, 40, 0.9f, 3f);
            Fx.punch(lv, c, 0.2f);
        });
    }

    private static void tickWaves() {
        for (Iterator<Wave> it = WAVES.iterator(); it.hasNext(); ) {
            Wave w = it.next();
            long now = w.caster.level().getGameTime();
            float front = (now - w.start) * 1.1f; // the wave reaches 32 blocks in ~1.5 s
            if (front < 0) continue;
            if (front > 33 || !w.caster.isAlive()) {
                it.remove();
                continue;
            }
            ServerLevel lv = w.caster.serverLevel();
            for (LivingEntity t : lv.getEntitiesOfClass(LivingEntity.class, new AABB(w.c, w.c).inflate(front + 1, 6, front + 1),
                    e -> e != w.caster && e.isAlive() && !e.isAlliedTo(w.caster) && !w.hit.contains(e.getId()))) {
                double dist = Math.sqrt(t.distanceToSqr(w.c.x, t.getY(), w.c.z));
                if (dist > front || Math.abs(t.getY() - w.c.y) > 5) continue;
                w.hit.add(t.getId());
                t.hurt(w.caster.damageSources().playerAttack(w.caster), w.dmg);
                Vec3 out = t.position().subtract(w.c).multiply(1, 0, 1);
                out = out.lengthSqr() < 1e-4 ? Vec3.ZERO : out.normalize().scale(0.35);
                t.setDeltaMovement(out.x, 0.62, out.z); // thrown up by the heaving ground
                t.hurtMarked = true;
            }
        }
    }

    // ------------------------------------------------------------------ ultimate: become Anon
    public static void form(ServerPlayer p) {
        AnonData d = data(p);
        ServerLevel lv = p.serverLevel();
        if (lv.getGameTime() < d.formUntil || !ready(p, FORM, 0)) return;
        Kla.setCooldown(p, FORM, FORM_CD);
        d.formUntil = lv.getGameTime() + FORM_TICKS;
        modifier(p, Attributes.SCALE, FORM_SCALE, 0.6, AttributeModifier.Operation.ADD_VALUE);
        modifier(p, Attributes.MOVEMENT_SPEED, FORM_SPEED, 0.4, AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
        p.addEffect(new MobEffectInstance(MobEffects.HEALTH_BOOST, FORM_TICKS, 2, false, false, true));
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, FORM_TICKS, 2, false, false, true));
        p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, FORM_TICKS, 2, false, false, true));
        p.addEffect(new MobEffectInstance(MobEffects.DOLPHINS_GRACE, FORM_TICKS, 0, false, false, true));
        p.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, FORM_TICKS, 0, false, false, true));
        p.setHealth(p.getMaxHealth());
        Vec3 c = p.position();
        vfx(lv, FORM_FX, p.getId(), c, Vec3.ZERO, 1f, 0, FORM_TICKS);
        Fx.sound(lv, c, SoundEvents.ELDER_GUARDIAN_CURSE, 1.5f, 0.5f);
        Fx.sound(lv, c, SoundEvents.WARDEN_ROAR, 1.5f, 0.5f);
        Fx.soundLater(lv, 10, c, SoundEvents.GENERIC_SPLASH, 2f, 0.4f);
        FxNet.shake(lv, c, 32, 0.8f, 3f);
        Fx.pushIn(lv, c, 0.08f, 16);
        HitStop.later(lv, 15, () -> Fx.punch(lv, c, 0.16f)); // the fish at the top of its leap
        Fx.soundLater(lv, 30, c, SoundEvents.GENERIC_SPLASH, 2f, 0.35f); // and its dive
        p.displayClientMessage(Component.translatable("msg.remanaoriginssch.an_form"), true);
    }

    private static void formEnd(ServerPlayer p, AnonData d) {
        d.formUntil = 0;
        modifier(p, Attributes.SCALE, FORM_SCALE, 0, AttributeModifier.Operation.ADD_VALUE);
        modifier(p, Attributes.MOVEMENT_SPEED, FORM_SPEED, 0, AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
        vfx(p.serverLevel(), FORM_END, p.getId(), p.position(), Vec3.ZERO, 1f, 0, 30);
        Fx.sound(p.serverLevel(), p.position(), SoundEvents.GENERIC_SPLASH, 1.5f, 0.6f);
    }

    /** In Anon form a sprint is the great fish turning: whatever stands in the way is rammed aside. */
    private static void ram(ServerPlayer p, AnonData d, long now) {
        if (!p.isSprinting() || now - d.lastRam < 4) return;
        Vec3 f = p.getLookAngle().multiply(1, 0, 1).normalize();
        for (LivingEntity t : p.serverLevel().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(0.6),
                e -> e != p && e.isAlive() && !e.isAlliedTo(p) && e.invulnerableTime == 0)) {
            d.lastRam = now;
            t.hurt(p.damageSources().playerAttack(p), (float) p.getAttributeValue(Attributes.ATTACK_DAMAGE));
            t.setDeltaMovement(f.x * 1.4, 0.5, f.z * 1.4);
            t.hurtMarked = true;
            FxNet.shake(p.serverLevel(), t.position(), 8, 0.3f, 5f);
            vfx(p.serverLevel(), RAM, t.getId(), t.position(), f, 1f, p.getId(), 16); // the phantom tail comes down on it
            Fx.sound(p.serverLevel(), t.position(), SoundEvents.PLAYER_ATTACK_KNOCKBACK, 1.5f, 0.5f);
        }
    }

    // ------------------------------------------------------------------ ticking
    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !has(p)) return;
        AnonData d = data(p);
        ServerLevel lv = p.serverLevel();
        long now = lv.getGameTime();
        tickWeight(p, d, now);
        boolean form = now < d.formUntil;
        if (d.formUntil > 0 && !form) formEnd(p, d);
        if (d.dashUntil > 0) dashTick(p, d, now);
        if (d.shellUntil > 0 && now >= d.shellUntil) {
            d.shellUntil = 0;
            shellEnd(p, d, now);
        }
        burrowTick(p, d, form, now);
        if (form) ram(p, d, now);
        // mana: refills to 100%; while bearing the world the arkom is refined past it, up to 200%
        if (p.tickCount % 20 == 0) {
            int m = mana(p);
            boolean refining = d.bearing && d.stillTicks > 0;
            if (refining) setMana(p, Math.min(MAX_MANA, m + 6));
            else if (m < FULL) setMana(p, Math.min(FULL, m + 3));
        }
        // the earth answers the step: with overflowing mana (or as Anon) each stride shakes those around
        boolean over = mana(p) > FULL;
        if (p.onGround() && (over || form)) {
            if (d.lastStep == null || d.lastStep.distanceToSqr(p.position()) > (form ? 2.6 * 2.6 : 1.6 * 1.6)) {
                if (d.lastStep != null) {
                    double r = form ? 16 : 10;
                    for (ServerPlayer o : lv.players()) {
                        double dist = o.distanceTo(p);
                        if (o != p && dist < r) PacketDistributor.sendToPlayer(o, new FxNet.Shake((form ? 0.25f : 0.12f) * (float) (1 - dist / r), 5f));
                    }
                    vfx(lv, STEP, p.getId(), p.position(), Vec3.ZERO, form ? 2f : 1f, 0, 16);
                    if (form) Fx.sound(lv, p.position(), SoundEvents.RAVAGER_STEP, 1.2f, 0.5f);
                }
                d.lastStep = p.position();
            }
        } else if (!p.onGround()) d.lastStep = null;
        if (p.tickCount % 5 == 0) sync(p, d, now, form);
    }

    private static void sync(ServerPlayer p, AnonData d, long now, boolean form) {
        int flags = (d.bearing && d.stillTicks > 0 ? F_BEARING : 0) | (now < d.shellUntil ? F_SHELL : 0) | (form ? F_FORM : 0)
                | (mana(p) > FULL ? F_OVER : 0) | (d.burrow ? F_BURROW : 0);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(p, new FxNet.AnSync(p.getId(), d.stacks, flags, mana(p)));
    }

    // ------------------------------------------------------------------ titan form: swimming through rock
    private static boolean solid(ServerLevel lv, Vec3 at) {
        BlockPos q = BlockPos.containing(at);
        return !lv.getBlockState(q).getCollisionShape(lv, q).isEmpty();
    }

    /** Crouch on the ground for 0.75 s in the titan form and Anon dives: no collisions, free swimming, until it surfaces. */
    private static void burrowTick(ServerPlayer p, AnonData d, boolean form, long now) {
        if (!form) {
            d.sneakTicks = 0;
            if (d.burrow) endBurrow(p, d, now);
            return;
        }
        ServerLevel lv = p.serverLevel();
        if (!d.burrow) {
            d.sneakTicks = p.isShiftKeyDown() && p.onGround() ? d.sneakTicks + 1 : 0;
            if (d.sneakTicks < BURROW_SNEAK) return;
            d.sneakTicks = 0;
            d.burrow = true;
            d.burrowGrace = now + 40;
            modifier(p, NeoForgeMod.CREATIVE_FLIGHT, FLIGHT_ID, 1, AttributeModifier.Operation.ADD_VALUE);
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.setDeltaMovement(0, -0.5, 0);
            p.hurtMarked = true;
            Fx.sound(lv, p.position(), SoundEvents.ROOTED_DIRT_BREAK, 2f, 0.5f);
            Fx.sound(lv, p.position(), SoundEvents.GENERIC_SPLASH, 1.5f, 0.5f);
            sync(p, d, now, true); // the client needs to know right away, or its own collisions fight the dive
            return;
        }
        p.fallDistance = 0;
        if (solid(lv, p.getEyePosition()) || solid(lv, p.position().add(0, p.getBbHeight() * 0.5, 0))) d.burrowGrace = now + 10;
        else if (now > d.burrowGrace) endBurrow(p, d, now);
    }

    private static void endBurrow(ServerPlayer p, AnonData d, long now) {
        d.burrow = false;
        modifier(p, NeoForgeMod.CREATIVE_FLIGHT, FLIGHT_ID, 0, AttributeModifier.Operation.ADD_VALUE);
        if (!p.getAbilities().instabuild && !p.isSpectator()) {
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
        }
        p.fallDistance = 0;
        p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 60, 0, false, false, false));
        sync(p, d, now, now < d.formUntil);
    }

    @SubscribeEvent
    public static void serverTick(ServerTickEvent.Post e) {
        if (!WAVES.isEmpty()) tickWaves();
        if (STUNNED.isEmpty()) return;
        for (Iterator<Map.Entry<LivingEntity, Long>> it = STUNNED.entrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            LivingEntity t = en.getKey();
            if (!t.isAlive() || t.level().getGameTime() >= en.getValue()) {
                modifier(t, Attributes.MOVEMENT_SPEED, STUN_MOVE, 0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
                modifier(t, Attributes.JUMP_STRENGTH, STUN_JUMP, 0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
                it.remove();
            } else if (t instanceof Mob m) m.getNavigation().stop();
        }
    }
}
