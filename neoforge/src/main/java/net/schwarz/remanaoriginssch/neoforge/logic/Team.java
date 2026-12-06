package net.schwarz.remanaoriginssch.neoforge.logic;

import com.iafenvoy.origins.attachment.OriginDataHolder;
import com.iafenvoy.origins.data.power.component.builtin.ResourceComponent;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;

/**
 * Shared helpers for the Gaja origin: who counts as a friend, look targets, roots/stuns,
 * optional effects from other mods, and Origins-backed mana / cooldowns.
 * <p>
 * Friend rule (same as the other origins): yourself, anything {@code isAlliedTo} you, players on your scoreboard team,
 * and pets owned by a friendly player. Everything else alive, teamless players included, is a foe.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID)
public final class Team {
    private static final ResourceLocation ROOT_MOVE = id("team_root_move"), ROOT_JUMP = id("team_root_jump");
    private static final Map<LivingEntity, Long> ROOTED = new WeakHashMap<>();

    private Team() {}

    static ResourceLocation id(String p) {
        return ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, p);
    }

    // ------------------------------------------------------------------ friend / foe
    public static boolean friend(Entity a, Entity b) {
        if (a == b || a.isAlliedTo(b)) return true;
        if (b instanceof Player) {
            return a instanceof Player && a.getTeam() != null && a.getTeam() == b.getTeam();
        }
        if (b instanceof OwnableEntity own && own.getOwner() instanceof Player owner) return friend(a, owner);
        return false;
    }

    public static List<LivingEntity> friends(Entity p, Vec3 c, double r) {
        return p.level().getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(r),
                e -> e.isAlive() && !e.isSpectator() && friend(p, e) && e.position().distanceToSqr(c) <= r * r);
    }

    public static List<LivingEntity> foes(Entity p, Vec3 c, double r) {
        return p.level().getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(r),
                e -> e.isAlive() && !e.isSpectator() && !friend(p, e) && e.position().distanceToSqr(c) <= r * r);
    }

    public static List<ServerPlayer> friendPlayers(ServerPlayer p, double r) {
        return p.serverLevel().getPlayers(o -> o != p && o.isAlive() && !o.isSpectator() && friend(p, o) && o.distanceToSqr(p) <= r * r);
    }

    /** The living entity under the crosshair within {@code range}, blocks in the way stop it. */
    public static Optional<LivingEntity> look(ServerPlayer p, double range) {
        Vec3 eye = p.getEyePosition(), dir = p.getViewVector(1f);
        Vec3 end = eye.add(dir.scale(range));
        var block = p.level().clip(new net.minecraft.world.level.ClipContext(eye, end,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, p));
        if (block.getType() != net.minecraft.world.phys.HitResult.Type.MISS) end = block.getLocation();
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(p.level(), p, eye, end,
                p.getBoundingBox().expandTowards(dir.scale(range)).inflate(1.0),
                e -> e instanceof LivingEntity l && l.isAlive() && !e.isSpectator(), 0.3f);
        return hit == null ? Optional.empty() : Optional.of((LivingEntity) hit.getEntity());
    }

    // ------------------------------------------------------------------ effects
    /** An effect from another mod, if that mod is installed. */
    public static Optional<Holder.Reference<MobEffect>> effect(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? Optional.empty() : BuiltInRegistries.MOB_EFFECT.getHolder(rl);
    }

    public static void give(LivingEntity e, String id, int ticks, int amp) {
        effect(id).ifPresent(h -> e.addEffect(new MobEffectInstance(h, ticks, amp, false, true, true)));
    }

    public static void give(LivingEntity e, Holder<MobEffect> h, int ticks, int amp) {
        e.addEffect(new MobEffectInstance(h, ticks, amp, false, true, true));
    }

    /** Removes every harmful effect. */
    public static void cleanse(LivingEntity e) {
        e.getActiveEffects().stream().filter(i -> !i.getEffect().value().isBeneficial()).map(MobEffectInstance::getEffect)
                .toList().forEach(e::removeEffect);
    }

    /** Removes every beneficial effect. */
    public static void strip(LivingEntity e) {
        e.getActiveEffects().stream().filter(i -> i.getEffect().value().isBeneficial()).map(MobEffectInstance::getEffect)
                .toList().forEach(e::removeEffect);
    }

    // ------------------------------------------------------------------ root (cannot walk or jump)
    public static void root(LivingEntity t, int ticks) {
        if (Gaja.planted(t)) return; // Prathameshvara: no stun, no root
        hold(t, ticks);
    }

    /** Root that nothing can refuse (Gaja holding itself in place). */
    public static void hold(LivingEntity t, int ticks) {
        long until = t.level().getGameTime() + ticks;
        ROOTED.merge(t, until, Math::max);
        modifier(t, Attributes.MOVEMENT_SPEED, ROOT_MOVE, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        modifier(t, Attributes.JUMP_STRENGTH, ROOT_JUMP, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        t.setDeltaMovement(0, Math.min(0, t.getDeltaMovement().y), 0);
        t.hurtMarked = true;
        if (t instanceof Mob m) m.getNavigation().stop();
    }

    public static boolean rooted(LivingEntity t) {
        Long u = ROOTED.get(t);
        return u != null && t.level().getGameTime() < u;
    }

    public static void unroot(LivingEntity t) {
        ROOTED.remove(t);
        modifier(t, Attributes.MOVEMENT_SPEED, ROOT_MOVE, 0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        modifier(t, Attributes.JUMP_STRENGTH, ROOT_JUMP, 0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    }

    public static void modifier(LivingEntity e, Holder<Attribute> attr, ResourceLocation id, double amount, AttributeModifier.Operation op) {
        var inst = e.getAttribute(attr);
        if (inst == null) return;
        if (amount == 0) inst.removeModifier(id);
        else inst.addOrUpdateTransientModifier(new AttributeModifier(id, amount, op));
    }

    @SubscribeEvent
    public static void serverTick(ServerTickEvent.Post e) {
        if (ROOTED.isEmpty()) return;
        for (Iterator<Map.Entry<LivingEntity, Long>> it = ROOTED.entrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            LivingEntity t = en.getKey();
            if (!t.isAlive() || t.level().getGameTime() >= en.getValue()) {
                modifier(t, Attributes.MOVEMENT_SPEED, ROOT_MOVE, 0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
                modifier(t, Attributes.JUMP_STRENGTH, ROOT_JUMP, 0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
                it.remove();
            } else if (t instanceof Mob m) m.getNavigation().stop();
        }
    }

    // ------------------------------------------------------------------ mana / cooldown (Origins components)
    public static int res(Player p, ResourceLocation power) {
        return OriginDataHolder.get(p).getComponent(power, ResourceComponent.class).map(ResourceComponent::getValue).orElse(0);
    }

    public static void setRes(Player p, ResourceLocation power, int v) {
        OriginDataHolder.get(p).getComponent(power, ResourceComponent.class).ifPresent(c -> c.setValue(Mth.clamp(v, c.getMin(), c.getMax())));
    }

    /** Spends mana if there is enough, otherwise tells the player. */
    public static boolean spend(Player p, ResourceLocation mana, int cost) {
        int m = res(p, mana);
        if (m < cost) {
            p.displayClientMessage(Component.translatable("msg.remanaoriginssch.no_mana"), true);
            return false;
        }
        setRes(p, mana, m - cost);
        return true;
    }

    static void sound(ServerLevel lv, Vec3 at, net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent> s, float vol, float pitch) {
        lv.playSound(null, at.x, at.y, at.z, s, net.minecraft.sounds.SoundSource.PLAYERS, vol, pitch);
    }

    static void sound(ServerLevel lv, Vec3 at, net.minecraft.sounds.SoundEvent s, float vol, float pitch) {
        lv.playSound(null, at.x, at.y, at.z, s, net.minecraft.sounds.SoundSource.PLAYERS, vol, pitch);
    }
}
