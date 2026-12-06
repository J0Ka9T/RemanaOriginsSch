package net.schwarz.remanaoriginssch.neoforge.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;

/**
 * Hit-stop: struck mobs skip their ticks for a few ticks (velocity is held and re-applied after, so
 * knockback still lands). Players can't be frozen safely, so they get a short heavy shake instead.
 * Capped at 6 ticks and never stacked; also hosts a tiny delayed-task scheduler for sequenced beats.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID)
public final class HitStop {
    public static final int MAX = 6;

    private record Freeze(long until, Vec3 velocity) {}

    private record Task(ServerLevel level, long at, Runnable run) {}

    private static final Map<Entity, Freeze> FROZEN = new WeakHashMap<>();
    private static final List<Task> TASKS = new ArrayList<>();

    private HitStop() {}

    /** Freeze {@code target} for {@code ticks} (light 1-2, heavy 3-4, finisher 5-6). */
    public static void freeze(LivingEntity target, int ticks) {
        if (target.level().isClientSide || ticks <= 0) return;
        ticks = Math.min(ticks, MAX);
        if (target instanceof ServerPlayer sp) {
            FxNet.shake(sp.serverLevel(), sp.position(), 1, 0.25f + 0.05f * ticks, 6f);
            return;
        }
        long until = target.level().getGameTime() + ticks;
        Freeze old = FROZEN.get(target);
        if (old != null && old.until >= until) return; // no stacking
        FROZEN.put(target, new Freeze(until, old != null ? old.velocity : target.getDeltaMovement()));
        target.setDeltaMovement(Vec3.ZERO);
        target.hurtMarked = true;
    }

    /** Run {@code r} on the server after {@code delay} ticks (for build -> breath -> release sequencing). */
    public static void later(ServerLevel level, int delay, Runnable r) {
        TASKS.add(new Task(level, level.getGameTime() + delay, r));
    }

    @SubscribeEvent
    public static void entityTick(EntityTickEvent.Pre e) {
        Entity ent = e.getEntity();
        if (ent.level().isClientSide) return;
        Freeze f = FROZEN.get(ent);
        if (f == null) return;
        if (ent.level().getGameTime() < f.until) {
            e.setCanceled(true);
        } else {
            FROZEN.remove(ent);
            ent.setDeltaMovement(f.velocity);
            ent.hurtMarked = true;
        }
    }

    @SubscribeEvent
    public static void serverTick(ServerTickEvent.Post e) {
        if (TASKS.isEmpty()) return;
        List<Task> due = new ArrayList<>();
        TASKS.removeIf(t -> {
            if (t.level.getGameTime() >= t.at) {
                due.add(t);
                return true;
            }
            return false;
        });
        for (Task t : due) t.run.run();
    }
}
