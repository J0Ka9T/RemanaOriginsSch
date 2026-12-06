package net.schwarz.remanaoriginssch.neoforge.logic;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.data.IronFlowData;
import net.schwarz.remanaoriginssch.neoforge.data.ModAttachments;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import net.schwarz.remanaoriginssch.neoforge.power.IronFlowPower;

/**
 * Passive 2 (Metal Devourer) + mana regen + absorb / aura visuals.
 * Passive: metal nearby (blocks, carried metal, golems, minecarts) feeds the mass bar smoothly.
 * Devour (sneak): triples the pull from blocks and drags dropped metal items in, eating them for their worth.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID)
public final class IronFlowTicker {
    public static final TagKey<Block> METAL = TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "absorbable_metal"));

    // ponytail: doc gives no numbers. Radius / gain are tunable guesses; more metal nearby = faster, capped.
    public static final TagKey<Item> METAL_ITEM = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "absorbable_metal"));

    private static final int RADIUS = 6;
    private static final int MAX_COUNTED = 50;
    private static final float GAIN_PER_BLOCK_PER_SEC = 0.25f;  // 10 metal blocks nearby = +2.5%/s
    private static final float GAIN_PER_ITEM_PER_SEC = 0.05f;   // metal carried or worn
    private static final float GAIN_PER_ENTITY_PER_SEC = 1.0f;  // iron golems, minecarts...
    private static final float DEVOUR_MULT = 3f;
    private static final int MAX_ITEMS = 64;
    private static final int MAX_FX_SOURCES = 12;
    private static final int MANA_REGEN_PER_SEC = 6; // ponytail: doc gives no regen rate; full bar in ~33s

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !IronFlowPower.has(p)) return;
        IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
        boolean devour = p.isShiftKeyDown() && Kla.mass(p) < 100f;

        if (p.tickCount % 20 == 0) {
            Kla.setMana(p, Kla.mana(p) + MANA_REGEN_PER_SEC);
            scan(p, d);
        }
        if (p.tickCount % 5 == 0 && d.gainRate > 0) gain(p, d.gainRate * (devour ? DEVOUR_MULT : 1f) / 4f);
        if (p.tickCount % (devour ? 4 : 10) == 0) absorbFx(p, d, devour);
        if (devour) devourItems(p);
        if (devour && p.tickCount % 16 == 0 && !d.metalNear.isEmpty()) {
            Fx.sound(p.serverLevel(), p.position(), SoundEvents.BEACON_AMBIENT, 0.5f, 0.5f);
        }
        if (p.tickCount % 50 == 0 && Kla.mass(p) >= 75f) Fx.drip(p.serverLevel(), p); // full of metal: it drips from the hands
        if (p.tickCount % 5 == 0) {
            long now = p.level().getGameTime();
            FxNet.state(p, new FxNet.State(d.combo, (int) Math.max(0, d.comboExpire - now), (int) Math.max(0, d.counterEnd - now),
                    d.ultPhase, d.ultPhase == 0 ? 0 : (int) Math.max(0, d.ultEnd - now), (int) Math.max(0, d.endlagUntil - now)));
        }
    }

    /** Adds mass; crossing 25/50/75/100% surges the metal (body coat, a wave out of the pool, a deep chime). */
    static void gain(ServerPlayer p, float amount) {
        float before = Kla.mass(p);
        Kla.setMass(p, before + amount);
        int t0 = (int) (before / 25f), t1 = (int) (Kla.mass(p) / 25f);
        if (t1 > t0 && t1 >= 1) {
            net.schwarz.remanaoriginssch.neoforge.fx.Forms.coat(p);
            Fx.ring(p.serverLevel(), p.position(), 2.2f + 0.6f * t1, 14);
            Fx.sound(p.serverLevel(), p.position(), SoundEvents.RESPAWN_ANCHOR_SET_SPAWN, 0.8f, 0.5f + 0.1f * t1);
        }
    }

    private static void scan(ServerPlayer p, IronFlowData d) {
        int count = 0;
        List<BlockPos> sources = new ArrayList<>();
        BlockPos c = p.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(c.offset(-RADIUS, -RADIUS, -RADIUS), c.offset(RADIUS, RADIUS, RADIUS))) {
            if (p.level().getBlockState(pos).is(METAL)) {
                if (sources.size() < MAX_FX_SOURCES) sources.add(pos.immutable());
                if (++count >= MAX_COUNTED) break;
            }
        }
        // metal in the inventory/armor
        int items = 0;
        for (ItemStack s : p.getInventory().items) if (s.is(METAL_ITEM)) items += s.getCount();
        for (ItemStack s : p.getInventory().armor) if (s.is(METAL_ITEM)) items += 4;
        for (ItemStack s : p.getInventory().offhand) if (s.is(METAL_ITEM)) items += s.getCount();
        AABB area = p.getBoundingBox().inflate(RADIUS);
        for (ItemEntity ie : p.level().getEntitiesOfClass(ItemEntity.class, area, ie -> ie.getItem().is(METAL_ITEM))) {
            if (sources.size() < MAX_FX_SOURCES) sources.add(ie.blockPosition());
        }
        // metal creatures and vehicles
        int bodies = 0;
        for (Entity en : p.level().getEntities(p, area, en -> en instanceof IronGolem || en instanceof AbstractMinecart)) {
            bodies++;
            if (sources.size() < MAX_FX_SOURCES) sources.add(en.blockPosition());
        }
        d.metalNear = sources;
        d.gainRate = count * GAIN_PER_BLOCK_PER_SEC + Math.min(items, MAX_ITEMS) * GAIN_PER_ITEM_PER_SEC
                + bodies * GAIN_PER_ENTITY_PER_SEC;
    }

    /** What one item is worth when devoured, in mass %. */
    private static float worth(ItemStack s) {
        String path = BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
        if (path.contains("nugget")) return 0.12f;
        if (path.endsWith("_block") || path.equals("anvil")) return 9f;
        if (path.contains("ingot") || path.startsWith("raw_")) return 1f;
        if (path.contains("ore")) return 0.8f;
        return 1.5f;
    }

    /** Devour: dropped metal items are dragged in through the air and melt into Kla's pool. */
    private static void devourItems(ServerPlayer p) {
        ServerLevel lv = p.serverLevel();
        Vec3 core = p.position().add(0, 0.6, 0);
        for (ItemEntity ie : lv.getEntitiesOfClass(ItemEntity.class, p.getBoundingBox().inflate(RADIUS),
                ie -> ie.isAlive() && ie.getItem().is(METAL_ITEM))) {
            Vec3 to = core.subtract(ie.position());
            double dist = to.length();
            if (dist < 1.1) {
                float worth = worth(ie.getItem()) * ie.getItem().getCount();
                Fx.splash(lv, ie.position(), Math.min(1.2f, 0.35f + worth * 0.05f));
                Fx.sound(lv, ie.position(), SoundEvents.BUCKET_EMPTY_LAVA, 0.7f, 1.4f);
                ie.discard();
                gain(p, worth);
                continue;
            }
            ie.setPickUpDelay(10);
            ie.setDeltaMovement(to.scale(Math.min(0.45, 0.12 + 0.6 / dist) / dist).add(0, 0.06, 0)); // + lift against gravity
            ie.hurtMarked = true;
            if (p.tickCount % 6 == 0) Fx.absorb(lv, ie.position(), p);
        }
    }

    /** Threads of metal flowing from nearby metal into the pool at Kla's feet. */
    private static void absorbFx(ServerPlayer p, IronFlowData d, boolean devour) {
        if (d.metalNear.isEmpty()) return;
        ServerLevel lv = p.serverLevel();
        for (int i = 0; i < (devour ? 3 : 2); i++) {
            BlockPos src = d.metalNear.get(p.getRandom().nextInt(d.metalNear.size()));
            Fx.absorb(lv, Vec3.atCenterOf(src), p);
        }
    }
}
