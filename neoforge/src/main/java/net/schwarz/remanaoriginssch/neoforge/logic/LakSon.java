package net.schwarz.remanaoriginssch.neoforge.logic;

import com.iafenvoy.origins.attachment.OriginDataHolder;
import com.iafenvoy.origins.data.power.component.builtin.ResourceComponent;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.data.LakSonData;
import net.schwarz.remanaoriginssch.neoforge.data.ModAttachments;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import net.schwarz.remanaoriginssch.neoforge.power.LakSonPower;

/**
 * Phi Lak Son (ผีลักซ่อน), the hiding ghost. A contract that hides things from the world.
 * <ul>
 *   <li>Passive 1, Erase Self (B, no mana): vanish completely; nothing can find you. Free from dusk to before dawn
 *       (and in the Nether/End); in shade it lasts ~30 s, in sunlight only a few seconds.</li>
 *   <li>Passive 2, Devour the Mysterious Domains: supernatural creatures leave a dimensional rift when they die near you;
 *       sneak on it to devour it. Grows the hidden dimension, and gives back lifespan.</li>
 *   <li>Skill 1, Hidden Domain (R): pull a target into the hidden dimension (sneak: yourself). It still sees the world
 *       but cannot touch or be touched, and nobody else can see it.</li>
 *   <li>Skill 2, Disarm (V): hide the weapon in a target's hand, a dropped item or a trap into your pocket dimension
 *       (sneak + V opens the pocket).</li>
 *   <li>Skill 3, Hidden Weight (C): hide your weight, or a friend's (aim at them): low gravity, high jumps, wall running (self);
 *       press again in mid-air to dash (self).</li>
 *   <li>Ultimate, Layered Concealment (X): hide an enemy's power (it forgets you, loses its buffs and half its force),
 *       or (sneak / no target) hide the wounds of you and nearby allies for 20 s. Costs lifespan.</li>
 *   <li>Death veil (every 10 minutes): a lethal blow only kills an illusion; the real body is hidden away unhurt.</li>
 * </ul>
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID)
public final class LakSon {
    public static final ResourceLocation MANA = id("ls_mana");
    public static final ResourceLocation ERASE = id("ls_erase"), DOMAIN = id("ls_domain"), DISARM = id("ls_disarm"),
            WEIGHT = id("ls_weightless"), CONCEAL = id("ls_conceal");
    public static final int MAX_MANA = 200;
    public static final TagKey<Block> TRAPS = TagKey.create(Registries.BLOCK, id("hideable_traps"));

    // VFX kinds (client: LakSonFx)
    public static final int SEAM = 30, ECHO = 31, FOLD = 32, CORE = 33, DEVOUR = 34, ITEM_TAKE = 35, SEAL = 36,
            WOUND = 37, WEIGHT_FX = 38, DASH = 39,
            LIFE = 40, HANDS = 41, MANIFEST = 42;
    // echo modes
    public static final int E_RISE = 0, E_FOLD = 1, E_SINK = 2, E_CORPSE = 3, E_TRAIL = 4, E_EMERGE = 5, E_SPLIT = 6;

    public static final int ERASED = 1, IN_DOMAIN = 2;

    private record Hide(int mode, int caster, long until) {}

    private record Core(ResourceLocation dim, Vec3 pos, long until, int weight) {}

    private record Wound(float amount, long until) {}

    private static final Int2ObjectOpenHashMap<Hide> HIDDEN = new Int2ObjectOpenHashMap<>();
    private static final Int2LongOpenHashMap SEALED = new Int2LongOpenHashMap();
    private static final java.util.Map<Integer, Integer> SEALED_BY = new java.util.HashMap<>(); // sealed entity id -> the one it forgot
    private static final Int2ObjectOpenHashMap<Wound> WOUNDS = new Int2ObjectOpenHashMap<>();
    private static final List<Core> CORES = new ArrayList<>();
    private static final Object2IntOpenHashMap<UUID> DEVOURING = new Object2IntOpenHashMap<>();
    private static final Int2LongOpenHashMap FRIEND_WEIGHT = new Int2LongOpenHashMap(); // friend entity id -> weightless until

    private static final ResourceLocation GRAVITY_ID = id("ls_weightless_gravity"), JUMP_ID = id("ls_weightless_jump"),
            FALL_ID = id("ls_weightless_fall"), SPEED_ID = id("ls_weightless_speed"), LIFE_ID = id("ls_lifespan"),
            SEAL_ID = id("ls_sealed_damage");

    private LakSon() {}

    private static ResourceLocation id(String p) {
        return ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, p);
    }

    public static boolean has(Player p) {
        return LakSonPower.has(p);
    }

    public static LakSonData data(Player p) {
        return p.getData(ModAttachments.LAK_SON);
    }

    // ------------------------------------------------------------------ mana, time of day
    public static int mana(Player p) {
        return OriginDataHolder.get(p).getComponent(MANA, ResourceComponent.class).map(ResourceComponent::getValue).orElse(0);
    }

    public static void setMana(Player p, int v) {
        OriginDataHolder.get(p).getComponent(MANA, ResourceComponent.class).ifPresent(c -> c.setValue(Mth.clamp(v, 0, MAX_MANA)));
    }

    private static boolean spend(ServerPlayer p, int cost) {
        if (mana(p) < cost) {
            p.displayClientMessage(Component.translatable("msg.remanaoriginssch.no_mana"), true);
            return false;
        }
        setMana(p, mana(p) - cost);
        return true;
    }

    /** Dusk ("phlae-phlae") until before dawn. */
    public static boolean twilight(Level l) {
        long t = l.getDayTime() % 24000L;
        return t >= 12000L && t < 23000L;
    }

    /** 2 = its hour (dusk to dawn, or a forbidden realm), 1 = in shade, 0 = in the light of day. */
    public static int power(Player p) {
        Level l = p.level();
        if (twilight(l) || l.dimension() != Level.OVERWORLD) return 2;
        return l.getMaxLocalRawBrightness(p.blockPosition()) <= 7 ? 1 : 0;
    }

    private static float timeScale(Player p) {
        return switch (power(p)) {
            case 2 -> 1f;
            case 1 -> 0.6f;
            default -> 0.3f;
        };
    }

    /** How many can be held in the hidden dimension at once: grows with every domain devoured. */
    public static int capacity(LakSonData d) {
        return d.devoured >= 15 ? 6 : d.devoured >= 5 ? 2 : 1;
    }

    // ------------------------------------------------------------------ hidden state (shared by Erase Self and the Domain)
    public static int hiddenMode(Entity e) {
        Hide h = HIDDEN.get(e.getId());
        return h == null ? 0 : h.mode;
    }

    /** Hidden Weight on this body (self or a friend's): the client lets it run up walls. */
    public static boolean weightlessNow(LivingEntity e) {
        var g = e.getAttribute(Attributes.GRAVITY);
        return g != null && g.hasModifier(GRAVITY_ID);
    }

    public static boolean sealed(Entity e) {
        return SEALED.containsKey(e.getId()) && SEALED.get(e.getId()) > e.level().getGameTime();
    }

    private static void sync(Entity e, int mode, int caster) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(e, new FxNet.Hidden(e.getId(), mode, caster));
    }

    private static void hide(LivingEntity e, int mode, int caster, long until) {
        HIDDEN.put(e.getId(), new Hide(mode, caster, until));
        e.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, until == Long.MAX_VALUE ? -1 : (int) (until - e.level().getGameTime()) + 5,
                0, false, false, false)); // also stops the shadow on every client
        e.removeEffect(MobEffects.GLOWING);
        if (e instanceof Mob m) m.setTarget(null);
        for (Mob m : e.level().getEntitiesOfClass(Mob.class, e.getBoundingBox().inflate(48), m -> m.getTarget() == e)) m.setTarget(null);
        sync(e, mode, caster);
    }

    private static void unhide(LivingEntity e) {
        if (HIDDEN.remove(e.getId()) == null) return;
        e.removeEffect(MobEffects.INVISIBILITY);
        sync(e, 0, -1);
    }

    // ------------------------------------------------------------------ VFX helpers
    public static void vfx(ServerLevel lv, int kind, int entity, Vec3 at, Vec3 dir, float scale, float aux, int ticks) {
        Fx.send(lv, kind, entity, at, dir, scale, aux, ticks);
    }

    /** A vertical seam in the world opens, holds and closes. */
    private static void seam(ServerLevel lv, Vec3 at, float height, float width, int ticks) {
        vfx(lv, SEAM, -1, at, new Vec3(0, height, 0), width, 0, ticks);
    }

    private static void echo(ServerLevel lv, Entity e, int mode, int ticks) {
        vfx(lv, ECHO, e.getId(), e.position(), Vec3.ZERO, 1f, mode, ticks);
    }

    private static void fold(ServerLevel lv, Vec3 at, float radius, int ticks) {
        vfx(lv, FOLD, -1, at, Vec3.ZERO, radius, 0, ticks);
    }

    private static void sound(ServerLevel lv, Vec3 at, SoundEvent s, float v, float p) {
        Fx.sound(lv, at, s, v, p);
    }

    /** The signature: a body slips out of the world through a seam beside it, leaving its echo to fade. */
    private static void vanishFx(ServerLevel lv, LivingEntity e, int echoMode) {
        float h = e.getBbHeight();
        seam(lv, e.position().add(0, -0.1, 0), h * 1.35f, 0.55f, 18);
        echo(lv, e, echoMode, 24);
        fold(lv, e.position(), 2.4f, 22);
        sound(lv, e.position(), SoundEvents.ILLUSIONER_MIRROR_MOVE, 1f, 0.55f);
        sound(lv, e.position(), SoundEvents.ENDERMAN_TELEPORT, 0.6f, 0.5f);
    }

    private static void emergeFx(ServerLevel lv, LivingEntity e) {
        seam(lv, e.position().add(0, -0.1, 0), e.getBbHeight() * 1.35f, 0.55f, 16);
        echo(lv, e, E_EMERGE, 14);
        fold(lv, e.position(), 1.8f, 16);
        sound(lv, e.position(), SoundEvents.ILLUSIONER_MIRROR_MOVE, 0.8f, 0.8f);
    }

    // ------------------------------------------------------------------ Passive 1: Erase Self
    public static void erase(ServerPlayer p) {
        if (!has(p)) return;
        LakSonData d = data(p);
        ServerLevel lv = p.serverLevel();
        if (d.erased) {
            reveal(p, d);
            return;
        }
        long now = lv.getGameTime();
        if (now < d.eraseLockUntil) {
            p.displayClientMessage(Component.translatable("msg.remanaoriginssch.ls_erase_lock", (d.eraseLockUntil - now + 19) / 20), true);
            return;
        }
        if (hiddenMode(p) == IN_DOMAIN) return;
        d.erased = true;
        vanishFx(lv, p, E_RISE);
        hide(p, ERASED, p.getId(), Long.MAX_VALUE);
    }

    private static void reveal(ServerPlayer p, LakSonData d) {
        if (!d.erased) return;
        d.erased = false;
        unhide(p);
        emergeFx(p.serverLevel(), p);
    }

    // ------------------------------------------------------------------ Skill 1: Hidden Domain
    public static void domain(ServerPlayer p) {
        if (!has(p) || sealed(p)) return;
        LakSonData d = data(p);
        ServerLevel lv = p.serverLevel();
        LivingEntity seen = p.isShiftKeyDown() ? null
                : lookEntity(p, 16, e -> e instanceof LivingEntity le && le.isAlive() && hiddenMode(le) == 0) instanceof LivingEntity le ? le : null;
        if (!d.domain.isEmpty() && (p.isShiftKeyDown() || seen == null || d.domain.size() >= capacity(d))) {
            releaseDomain(p, d); // asked, nothing new in sight, or full: let them all out
            return;
        }
        if (Kla.cooldown(p, DOMAIN) > 0) return;
        LivingEntity target = p.isShiftKeyDown() ? p : seen; // sneak: the owner steps into their own dimension
        if (target == null) {
            p.displayClientMessage(Component.translatable("msg.remanaoriginssch.ls_no_target"), true);
            return;
        }
        if (!spend(p, 50)) return;
        if (target == p && d.erased) reveal(p, d);
        long now = lv.getGameTime();
        int ticks = (int) ((200 + Math.min(600, d.devoured * 40)) * timeScale(p));
        d.domainUntil = Math.max(d.domainUntil, now + ticks);
        d.domain.add(target.getId());
        vanishFx(lv, target, E_FOLD);
        if (target != p) vfx(lv, HANDS, target.getId(), p.position(), Vec3.ZERO, 1f, 0, 22); // the ghost's hands drag it in
        sound(lv, target.position(), SoundEvents.WARDEN_HEARTBEAT, 1.2f, 0.5f);
        hide(target, IN_DOMAIN, p.getId(), d.domainUntil);
        if (target instanceof ServerPlayer victim && victim != p) {
            victim.displayClientMessage(Component.translatable("msg.remanaoriginssch.ls_taken"), true);
        }
    }

    private static void releaseDomain(ServerPlayer p, LakSonData d) {
        ServerLevel lv = p.serverLevel();
        for (int id : d.domain) {
            if (lv.getEntity(id) instanceof LivingEntity e) {
                unhide(e);
                emergeFx(lv, e);
            }
        }
        if (!d.domain.isEmpty()) Kla.setCooldown(p, DOMAIN, 300);
        d.domain.clear();
        d.domainUntil = 0;
    }

    // ------------------------------------------------------------------ Skill 2: Disarm (and the pocket dimension)
    public static void disarm(ServerPlayer p) {
        if (!has(p) || sealed(p)) return;
        LakSonData d = data(p);
        if (p.isShiftKeyDown()) {
            openPocket(p, d);
            return;
        }
        if (Kla.cooldown(p, DISARM) > 0) return;
        ServerLevel lv = p.serverLevel();
        Entity e = lookEntity(p, 24, x -> (x instanceof LivingEntity le && le.isAlive() && hasWeapon(le)) || x instanceof ItemEntity);
        ItemStack taken = ItemStack.EMPTY;
        Vec3 from = null;
        if (e instanceof ItemEntity ie) {
            taken = ie.getItem().copy();
            from = ie.position();
            ie.discard();
        } else if (e instanceof LivingEntity le) {
            boolean main = !le.getMainHandItem().isEmpty();
            taken = (main ? le.getMainHandItem() : le.getOffhandItem()).copy();
            le.setItemInHand(main ? net.minecraft.world.InteractionHand.MAIN_HAND : net.minecraft.world.InteractionHand.OFF_HAND, ItemStack.EMPTY);
            from = le.position().add(0, le.getBbHeight() * 0.55, 0);
            if (le instanceof Mob m) m.setTarget(null); // empty-handed and confused
            vfx(lv, HANDS, le.getId(), p.position(), Vec3.ZERO, 0.55f, 1, 18);         // a small hand plucks it away
            if (le instanceof ServerPlayer victim) victim.displayClientMessage(Component.translatable("msg.remanaoriginssch.ls_disarmed"), true);
        } else {
            HitResult hit = p.pick(24, 0f, false);
            if (hit instanceof BlockHitResult bh && hit.getType() == HitResult.Type.BLOCK) {
                BlockState st = lv.getBlockState(bh.getBlockPos());
                if (st.is(TRAPS)) {
                    taken = new ItemStack(st.getBlock().asItem());
                    from = Vec3.atCenterOf(bh.getBlockPos());
                    lv.removeBlock(bh.getBlockPos(), false);
                }
            }
        }
        if (taken.isEmpty() || from == null) {
            p.displayClientMessage(Component.translatable("msg.remanaoriginssch.ls_nothing"), true);
            return;
        }
        if (!spend(p, 20)) { // put it back where it was: nothing hidden
            p.drop(taken, false);
            return;
        }
        Kla.setCooldown(p, DISARM, 100);
        int itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getId(taken.getItem());
        Vec3 hand = net.schwarz.remanaoriginssch.neoforge.fx.Forms.handPos(p);
        vfx(lv, ITEM_TAKE, p.getId(), from, hand.subtract(from), 1f, itemId, 22);
        sound(lv, from, SoundEvents.ILLUSIONER_MIRROR_MOVE, 0.9f, 1.4f);
        sound(lv, hand, SoundEvents.ALLAY_ITEM_TAKEN, 0.8f, 0.6f);
        if (!stash(d, taken)) p.drop(taken, false); // pocket full: it falls out at your feet
    }

    private static boolean hasWeapon(LivingEntity le) {
        return !le.getMainHandItem().isEmpty() || !le.getOffhandItem().isEmpty();
    }

    private static boolean stash(LakSonData d, ItemStack s) {
        for (int i = 0; i < d.pocket.size() && !s.isEmpty(); i++) {
            ItemStack in = d.pocket.get(i);
            if (in.isEmpty()) {
                d.pocket.set(i, s.copy());
                s.setCount(0);
            } else if (ItemStack.isSameItemSameComponents(in, s) && in.getCount() < in.getMaxStackSize()) {
                int n = Math.min(s.getCount(), in.getMaxStackSize() - in.getCount());
                in.grow(n);
                s.shrink(n);
            }
        }
        return s.isEmpty();
    }

    private static void openPocket(ServerPlayer p, LakSonData d) {
        SimpleContainer box = new SimpleContainer(LakSonData.POCKET_SIZE);
        for (int i = 0; i < LakSonData.POCKET_SIZE; i++) box.setItem(i, d.pocket.get(i));
        box.addListener(c -> {
            for (int i = 0; i < LakSonData.POCKET_SIZE; i++) d.pocket.set(i, box.getItem(i));
        });
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> ChestMenu.threeRows(id, inv, box),
                Component.translatable("container.remanaoriginssch.ls_pocket")));
        ServerLevel lv = p.serverLevel();
        Vec3 hand = net.schwarz.remanaoriginssch.neoforge.fx.Forms.handPos(p);
        seam(lv, hand.add(0, -0.4, 0), 0.8f, 0.3f, 14);
        sound(lv, hand, SoundEvents.ILLUSIONER_MIRROR_MOVE, 0.6f, 1.2f);
    }

    // ------------------------------------------------------------------ Skill 3: Hidden Weight
    public static void weightless(ServerPlayer p) {
        if (!has(p) || sealed(p)) return;
        LakSonData d = data(p);
        ServerLevel lv = p.serverLevel();
        long now = lv.getGameTime();
        // aimed at a friend: their weight is hidden instead of yours
        var friend = Team.look(p, 16).filter(x -> x != p && x instanceof ServerPlayer && Team.friend(p, x));
        if (friend.isPresent()) {
            if (Kla.cooldown(p, WEIGHT) > 0 || !spend(p, 30)) return;
            ServerPlayer f = (ServerPlayer) friend.get();
            Kla.setCooldown(p, WEIGHT, 320);
            FRIEND_WEIGHT.put(f.getId(), now + (int) (280 * timeScale(p)) + 60);
            setWeightless(f, true);
            vfx(lv, WEIGHT_FX, f.getId(), f.position(), Vec3.ZERO, 1f, 0, 30);
            echo(lv, f, E_SINK, 28);
            sound(lv, f.position(), SoundEvents.ILLUSIONER_MIRROR_MOVE, 0.8f, 1.6f);
            f.setDeltaMovement(f.getDeltaMovement().add(0, 0.35, 0));
            f.hurtMarked = true;
            return;
        }
        if (now < d.weightlessUntil) { // already weightless: a dash through the air
            if (p.onGround() || d.dashes <= 0) return;
            d.dashes--;
            Vec3 look = p.getLookAngle();
            vfx(lv, DASH, p.getId(), p.position(), look, 1f, 0, 14);
            echo(lv, p, E_TRAIL, 12);
            p.setDeltaMovement(look.scale(1.25).add(0, 0.12, 0));
            p.hurtMarked = true;
            p.fallDistance = 0;
            sound(lv, p.position(), SoundEvents.PHANTOM_FLAP, 1f, 1.6f);
            return;
        }
        if (Kla.cooldown(p, WEIGHT) > 0 || !spend(p, 30)) return;
        int ticks = (int) (280 * timeScale(p)) + 60;
        d.weightlessUntil = now + ticks;
        d.dashes = 3;
        setWeightless(p, true);
        vfx(lv, WEIGHT_FX, p.getId(), p.position(), Vec3.ZERO, 1f, 0, 30); // its weight sinks away through the floor
        echo(lv, p, E_SINK, 28);
        sound(lv, p.position(), SoundEvents.ILLUSIONER_MIRROR_MOVE, 0.8f, 1.6f);
        sound(lv, p.position(), SoundEvents.PHANTOM_FLAP, 0.8f, 0.6f);
        p.setDeltaMovement(p.getDeltaMovement().add(0, 0.35, 0));
        p.hurtMarked = true;
    }

    private static void setWeightless(LivingEntity p, boolean on) {
        var g = p.getAttribute(Attributes.GRAVITY);
        var j = p.getAttribute(Attributes.JUMP_STRENGTH);
        var f = p.getAttribute(Attributes.SAFE_FALL_DISTANCE);
        var s = p.getAttribute(Attributes.MOVEMENT_SPEED);
        if (on) {
            if (g != null) g.addOrUpdateTransientModifier(new AttributeModifier(GRAVITY_ID, -0.72, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            if (j != null) j.addOrUpdateTransientModifier(new AttributeModifier(JUMP_ID, 0.35, AttributeModifier.Operation.ADD_VALUE));
            if (f != null) f.addOrUpdateTransientModifier(new AttributeModifier(FALL_ID, 60, AttributeModifier.Operation.ADD_VALUE));
            if (s != null) s.addOrUpdateTransientModifier(new AttributeModifier(SPEED_ID, 0.25, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        } else {
            if (g != null) g.removeModifier(GRAVITY_ID);
            if (j != null) j.removeModifier(JUMP_ID);
            if (f != null) f.removeModifier(FALL_ID);
            if (s != null) s.removeModifier(SPEED_ID);
        }
    }

    // ------------------------------------------------------------------ Ultimate: Layered Concealment
    public static void conceal(ServerPlayer p) {
        if (!has(p) || sealed(p) || Kla.cooldown(p, CONCEAL) > 0) return;
        LakSonData d = data(p);
        ServerLevel lv = p.serverLevel();
        long now = lv.getGameTime();
        LivingEntity target = p.isShiftKeyDown() ? null
                : lookEntity(p, 16, e -> e instanceof LivingEntity le && le.isAlive()) instanceof LivingEntity le ? le : null;
        if (!spend(p, 100)) return;
        float cost;
        if (target != null) { // hide its power: it becomes an ordinary thing that has forgotten you
            SEALED.put(target.getId(), now + 240);
            SEALED_BY.put(target.getId(), p.getId());
            List<MobEffectInstance> good = target.getActiveEffects().stream().filter(i -> i.getEffect().value().isBeneficial()).toList();
            for (MobEffectInstance i : good) target.removeEffect(i.getEffect());
            target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 240, 1, false, false, true));
            var atk = target.getAttribute(Attributes.ATTACK_DAMAGE);
            if (atk != null) atk.addOrUpdateTransientModifier(new AttributeModifier(SEAL_ID, -0.5, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            if (target instanceof Mob m) m.setTarget(null);
            target.setLastHurtByMob(null); // it forgets who hurt it, who it was angry at, who it was hunting
            var brain = target.getBrain();
            brain.eraseMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.ATTACK_TARGET);
            brain.eraseMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.ANGRY_AT);
            brain.eraseMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.HURT_BY_ENTITY);
            if (target instanceof ServerPlayer victim) victim.displayClientMessage(Component.translatable("msg.remanaoriginssch.ls_sealed"), true);
            vfx(lv, SEAL, target.getId(), target.position(), Vec3.ZERO, 1f, 0, 40);
            echo(lv, target, E_SPLIT, 34);
            seam(lv, target.position().add(0, -0.2, 0), target.getBbHeight() * 1.6f, 0.75f, 30);
            sound(lv, target.position(), SoundEvents.EVOKER_CAST_SPELL, 1f, 0.5f);
            sound(lv, target.position(), SoundEvents.WARDEN_HEARTBEAT, 1.5f, 0.4f);
            cost = 1f;
        } else { // hide the wounds of you and the allies around you
            List<ServerPlayer> group = new ArrayList<>(lv.getEntitiesOfClass(ServerPlayer.class, p.getBoundingBox().inflate(8),
                    x -> x.isAlive() && !x.isSpectator()));
            if (!group.contains(p)) group.add(p);
            for (ServerPlayer x : group) {
                float missing = x.getMaxHealth() - x.getHealth();
                WOUNDS.put(x.getId(), new Wound(missing + (WOUNDS.containsKey(x.getId()) ? WOUNDS.get(x.getId()).amount : 0), now + 400));
                x.setHealth(x.getMaxHealth());
                vfx(lv, WOUND, x.getId(), x.position(), Vec3.ZERO, 1f, 0, 30);
            }
            fold(lv, p.position(), 8f, 30);
            sound(lv, p.position(), SoundEvents.ILLUSIONER_CAST_SPELL, 1f, 0.6f);
            sound(lv, p.position(), SoundEvents.BELL_RESONATE, 0.8f, 0.7f);
            cost = 1f + 0.5f * (group.size() - 1);
        }
        vfx(lv, MANIFEST, p.getId(), p.position(), Vec3.ZERO, 1f, 0, 45); // the burial shroud winds round its owner
        payLifespan(p, d, cost);
        Kla.setCooldown(p, CONCEAL, 1800);
        FxNet.shake(lv, p.position(), 10, 0.2f, 3f);
    }

    private static void payLifespan(ServerPlayer p, LakSonData d, float years) {
        d.lifespan = Math.max(0f, d.lifespan - years);
        vfx(p.serverLevel(), LIFE, p.getId(), p.position(), Vec3.ZERO, years, 0, 50); // the years drift out of the body
        p.displayClientMessage(Component.translatable("msg.remanaoriginssch.ls_lifespan", String.format("%.1f", years),
                String.format("%.1f", d.lifespan)), true);
        updateLifespanHealth(p, d);
    }

    /** Spent lifespan shows on the body: one heart less for every ten years given to the ghost. */
    private static void updateLifespanHealth(ServerPlayer p, LakSonData d) {
        var mh = p.getAttribute(Attributes.MAX_HEALTH);
        if (mh == null) return;
        int hearts = (int) ((LakSonData.LIFESPAN_MAX - d.lifespan) / 10f);
        if (hearts <= 0) mh.removeModifier(LIFE_ID);
        else mh.addOrUpdateTransientModifier(new AttributeModifier(LIFE_ID, -2.0 * Math.min(8, hearts), AttributeModifier.Operation.ADD_VALUE));
        if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
    }

    // ------------------------------------------------------------------ tick
    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        long now = p.level().getGameTime();
        tickWounds(p, now);
        if (!FRIEND_WEIGHT.isEmpty() && FRIEND_WEIGHT.containsKey(p.getId()) && now >= FRIEND_WEIGHT.get(p.getId())) {
            FRIEND_WEIGHT.remove(p.getId());
            setWeightless(p, false);
        }
        if (!has(p)) return;
        LakSonData d = data(p);
        ServerLevel lv = p.serverLevel();
        int pw = power(p);
        if (p.tickCount % 20 == 0) {
            setMana(p, mana(p) + (pw == 2 ? 8 : 4));
            updateLifespanHealth(p, d);
        }
        // erasure: free in its hour, borrowed time in shade, a few seconds in daylight
        if (d.erased) {
            d.eraseBudget -= pw == 2 ? 0 : pw == 1 ? 1 : 4;
            if (d.eraseBudget <= 0) {
                reveal(p, d);
                d.eraseLockUntil = now + 200;
                p.displayClientMessage(Component.translatable("msg.remanaoriginssch.ls_light"), true);
            }
        } else d.eraseBudget = Math.min(600, d.eraseBudget + 2);
        // domain timer
        if (!d.domain.isEmpty()) {
            d.domain.removeIf(id -> !(lv.getEntity(id) instanceof LivingEntity le) || !le.isAlive());
            if (now >= d.domainUntil || d.domain.isEmpty()) releaseDomain(p, d);
        }
        // weightless: wall running is client-side; here the timer and a gentle air-glide
        if (d.weightlessUntil != 0 && now >= d.weightlessUntil) {
            d.weightlessUntil = 0;
            setWeightless(p, false);
            Kla.setCooldown(p, WEIGHT, 320);
            sound(lv, p.position(), SoundEvents.ILLUSIONER_MIRROR_MOVE, 0.6f, 0.7f);
        }
        if (d.weightlessUntil != 0 && p.onGround()) d.dashes = Math.max(d.dashes, 1);
        devour(p, d, lv, now);
        if (p.tickCount % 4 == 0) {
            int devourProgress = DEVOURING.getInt(p.getUUID());
            PacketDistributor.sendToPlayer(p, new FxNet.LsState(pw, Math.round(d.lifespan * 10), d.devoured, d.eraseBudget,
                    d.erased, (int) Math.max(0, d.domainUntil - now), d.domain.size(), capacity(d),
                    (int) Math.max(0, d.weightlessUntil - now), d.dashes,
                    WOUNDS.containsKey(p.getId()) ? (int) Math.max(0, WOUNDS.get(p.getId()).until - now) : 0,
                    (int) Math.max(0, (d.deathCheatReady - now) / 20), devourProgress));
        }
    }

    private static void tickWounds(ServerPlayer p, long now) {
        Wound w = WOUNDS.get(p.getId());
        if (w == null || now < w.until) return;
        WOUNDS.remove(p.getId());
        float back = Math.min(w.amount, p.getHealth() - 1f); // the wounds come back, but never kill
        if (back > 0) p.setHealth(p.getHealth() - back);
        vfx(p.serverLevel(), WOUND, p.getId(), p.position(), Vec3.ZERO, -1f, 0, 24);
        sound(p.serverLevel(), p.position(), SoundEvents.PLAYER_HURT, 0.8f, 0.6f);
    }

    // ------------------------------------------------------------------ Passive 2: devouring rifts
    private static int weightOf(LivingEntity e) {
        EntityType<?> t = e.getType();
        if (t == EntityType.WITHER || t == EntityType.ENDER_DRAGON) return 5;
        if (t == EntityType.WARDEN || (e instanceof Player pl && has(pl))) return 3; // another Phi Lak Son
        if (t == EntityType.ELDER_GUARDIAN) return 2;
        if (t == EntityType.ENDERMAN || t == EntityType.PHANTOM || t == EntityType.VEX || t == EntityType.EVOKER
                || t == EntityType.SHULKER) return 1;
        return 0;
    }

    /** Rifts stay findable without the custom VFX: a plain column of portal particles. */
    @SubscribeEvent
    public static void markRifts(net.neoforged.neoforge.event.tick.ServerTickEvent.Post e) {
        if (!net.schwarz.remanaoriginssch.neoforge.logic.Fx.EXTRA_VFX || CORES.isEmpty() || e.getServer().getTickCount() % 5 != 0) return;
        for (Core c : CORES) {
            ServerLevel lv = e.getServer().getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, c.dim));
            if (lv != null) lv.sendParticles(net.minecraft.core.particles.ParticleTypes.REVERSE_PORTAL, c.pos.x, c.pos.y + 1, c.pos.z, 6, 0.15, 0.6, 0.15, 0.01);
        }
    }

    private static void devour(ServerPlayer p, LakSonData d, ServerLevel lv, long now) {
        if (now % 20 == 0) CORES.removeIf(c -> now > c.until);
        Core near = null;
        for (Core c : CORES) {
            if (c.dim.equals(lv.dimension().location()) && c.pos.distanceToSqr(p.position()) < 2.6 * 2.6) {
                near = c;
                break;
            }
        }
        if (near == null || !p.isShiftKeyDown()) {
            DEVOURING.removeInt(p.getUUID());
            return;
        }
        int prog = DEVOURING.getInt(p.getUUID()) + 1;
        DEVOURING.put(p.getUUID(), prog);
        if (prog % 6 == 1) vfx(lv, DEVOUR, p.getId(), near.pos, Vec3.ZERO, prog / 40f, 0, 8);
        if (prog % 10 == 0) sound(lv, near.pos, SoundEvents.WARDEN_HEARTBEAT, 1f, 0.5f + prog / 60f);
        if (prog < 40) return;
        DEVOURING.removeInt(p.getUUID());
        CORES.remove(near);
        d.devoured += near.weight;
        d.lifespan = Math.min(LakSonData.LIFESPAN_MAX, d.lifespan + near.weight);
        vfx(lv, DEVOUR, p.getId(), near.pos, Vec3.ZERO, -1f, 0, 30); // the rift folds into its new owner
        fold(lv, p.position(), 6f, 30);
        vfx(lv, MANIFEST, p.getId(), p.position(), Vec3.ZERO, 1f, 0, 40);
        sound(lv, p.position(), SoundEvents.ILLUSIONER_CAST_SPELL, 1f, 0.5f);
        sound(lv, p.position(), SoundEvents.BELL_RESONATE, 1f, 0.5f);
        FxNet.shake(lv, p.position(), 8, 0.25f, 3f);
        p.displayClientMessage(Component.translatable("msg.remanaoriginssch.ls_devoured", d.devoured, capacity(d)), false);
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent e) {
        LivingEntity dead = e.getEntity();
        if (!(dead.level() instanceof ServerLevel lv)) return;
        // Ultimate level 1: the lethal blow strikes an illusion; the real body is hidden away unhurt
        if (dead instanceof ServerPlayer p && has(p)) {
            LakSonData d = data(p);
            long now = lv.getGameTime();
            if (now >= d.deathCheatReady && d.lifespan >= 5f) {
                e.setCanceled(true);
                vfx(lv, ECHO, p.getId(), p.position(), Vec3.ZERO, 1f, E_CORPSE, 60); // the illusion crumples
                vfx(lv, HANDS, p.getId(), p.position(), Vec3.ZERO, 1.3f, 2, 30);
                vfx(lv, MANIFEST, p.getId(), p.position(), Vec3.ZERO, 1f, 0, 50);
                seam(lv, p.position(), 2.4f, 0.8f, 30);
                Vec3 back = p.position().subtract(p.getLookAngle().multiply(1, 0, 1).normalize().scale(4));
                if (lv.noCollision(p, p.getBoundingBox().move(back.subtract(p.position())))) p.teleportTo(back.x, back.y, back.z);
                p.setHealth(p.getMaxHealth() * 0.5f);
                p.clearFire();
                p.removeAllEffects();
                d.deathCheatReady = now + 12000;
                if (!d.erased) {
                    d.erased = true;
                    hide(p, ERASED, p.getId(), Long.MAX_VALUE);
                }
                d.eraseBudget = Math.max(d.eraseBudget, 200);
                payLifespan(p, d, 5f);
                sound(lv, p.position(), SoundEvents.TOTEM_USE, 0.6f, 0.4f);
                sound(lv, p.position(), SoundEvents.ILLUSIONER_MIRROR_MOVE, 1f, 0.4f);
                p.displayClientMessage(Component.translatable("msg.remanaoriginssch.ls_death_hidden"), false);
                return;
            }
        }
        HIDDEN.remove(dead.getId());
        int w = weightOf(dead);
        if (w <= 0) return;
        boolean ghostNear = !lv.getEntitiesOfClass(ServerPlayer.class, dead.getBoundingBox().inflate(32), LakSon::has).isEmpty();
        if (!ghostNear) return;
        Vec3 at = dead.position().add(0, dead.getBbHeight() * 0.5, 0);
        CORES.add(new Core(lv.dimension().location(), at, lv.getGameTime() + 400, w));
        vfx(lv, CORE, -1, at, Vec3.ZERO, w, 0, 400);
        sound(lv, at, SoundEvents.ILLUSIONER_PREPARE_MIRROR, 1f, 0.5f);
    }

    // ------------------------------------------------------------------ the rules of being hidden
    @SubscribeEvent
    public static void onTarget(LivingChangeTargetEvent e) {
        LivingEntity next = e.getNewAboutToBeSetTarget();
        if (next == null) return;
        if (hiddenMode(next) != 0 || hiddenMode(e.getEntity()) == IN_DOMAIN || sealed(e.getEntity())) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onDamage(LivingIncomingDamageEvent e) {
        Entity src = e.getSource().getEntity();
        LivingEntity victim = e.getEntity();
        boolean vIn = hiddenMode(victim) == IN_DOMAIN;
        boolean aIn = src != null && hiddenMode(src) == IN_DOMAIN;
        if (src != null && sealed(src) && SEALED_BY.getOrDefault(src.getId(), -1) == victim.getId()) { // it forgot you: players too
            e.setCanceled(true);
            return;
        }
        if (src != null && vIn != aIn) { // across the veil, hands pass through like air
            e.setCanceled(true);
            return;
        }
        if (src instanceof ServerPlayer p && hiddenMode(p) == ERASED && has(p)) { // a strike out of nowhere, then you are seen
            e.setAmount(e.getAmount() * 1.5f);
            reveal(p, data(p));
        }
    }

    @SubscribeEvent
    public static void onAttack(AttackEntityEvent e) {
        if (hiddenMode(e.getEntity()) == IN_DOMAIN && hiddenMode(e.getTarget()) != IN_DOMAIN) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onUseBlock(PlayerInteractEvent.RightClickBlock e) {
        if (hiddenMode(e.getEntity()) == IN_DOMAIN && !isOwnerSelf(e.getEntity())) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onUseEntity(PlayerInteractEvent.EntityInteract e) {
        if (hiddenMode(e.getEntity()) == IN_DOMAIN) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent e) {
        if (hiddenMode(e.getPlayer()) == IN_DOMAIN) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onPickup(ItemEntityPickupEvent.Pre e) {
        if (hiddenMode(e.getPlayer()) == IN_DOMAIN) e.setCanPickup(TriState.FALSE);
    }

    @SubscribeEvent
    public static void onEffect(MobEffectEvent.Applicable e) {
        if (e.getEffectInstance().getEffect().equals(MobEffects.GLOWING) && hiddenMode(e.getEntity()) != 0) {
            e.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY); // no light finds the hidden
        }
    }

    @SubscribeEvent
    public static void onTrack(PlayerEvent.StartTracking e) {
        Hide h = HIDDEN.get(e.getTarget().getId());
        if (h != null && e.getEntity() instanceof ServerPlayer sp) {
            PacketDistributor.sendToPlayer(sp, new FxNet.Hidden(e.getTarget().getId(), h.mode, h.caster));
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (e.getEntity() instanceof ServerPlayer p && has(p)) {
            LakSonData d = data(p);
            releaseDomain(p, d);
            d.erased = false;
        }
        FRIEND_WEIGHT.remove(e.getEntity().getId());
        if (HIDDEN.remove(e.getEntity().getId()) != null) e.getEntity().removeEffect(MobEffects.INVISIBILITY);
    }

    /** Hiding never survives a relog: drop our hidden invisibility (infinite, no particles) if it was saved. */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        Player p = e.getEntity();
        MobEffectInstance inv = p.getEffect(MobEffects.INVISIBILITY);
        if (inv != null && !inv.isVisible() && (inv.isInfiniteDuration() || !HIDDEN.containsKey(p.getId()))) {
            p.removeEffect(MobEffects.INVISIBILITY);
        }
    }

    /** Sealed creatures fight at half strength until the seal fades. */
    @SubscribeEvent
    public static void onSealTick(PlayerTickEvent.Pre e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || p.tickCount % 20 != 0 || SEALED.isEmpty()) return;
        long now = p.level().getGameTime();
        for (Iterator<Int2LongOpenHashMap.Entry> it = SEALED.int2LongEntrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            if (en.getLongValue() > now) continue;
            if (p.serverLevel().getEntity(en.getIntKey()) instanceof LivingEntity le) {
                var atk = le.getAttribute(Attributes.ATTACK_DAMAGE);
                if (atk != null) atk.removeModifier(SEAL_ID);
            }
            it.remove();
            SEALED_BY.remove(en.getIntKey());
        }
    }

    private static boolean isOwnerSelf(Player p) {
        Hide h = HIDDEN.get(p.getId());
        return h != null && h.caster == p.getId();
    }

    /** First entity under the crosshair within {@code range}. */
    private static Entity lookEntity(ServerPlayer p, double range, java.util.function.Predicate<Entity> ok) {
        Vec3 eye = p.getEyePosition(), look = p.getLookAngle();
        Vec3 end = eye.add(look.scale(range));
        HitResult block = p.pick(range, 0f, false);
        if (block.getType() != HitResult.Type.MISS) end = block.getLocation();
        AABB box = p.getBoundingBox().expandTowards(look.scale(range)).inflate(1.5);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(p.level(), p, eye, end, box, x -> x != p && ok.test(x), 0.4f);
        return hit == null ? null : hit.getEntity();
    }
}
