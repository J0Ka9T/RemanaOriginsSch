package net.schwarz.remanaoriginssch.neoforge.fx;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.data.IronFlowData;
import net.schwarz.remanaoriginssch.neoforge.data.ModAttachments;
import net.schwarz.remanaoriginssch.neoforge.item.ModItems;
import net.schwarz.remanaoriginssch.neoforge.logic.Fx;

/** Lek Lai weapon forms shown in Kla's hand, and the black liquid-iron reshaping effects. */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID)
public final class Forms {
    public static final int NONE = 0, KNUCKLE = 1, SWORD = 2, SCYTHE = 3, STAFF = 4;

    private Forms() {}

    public static ItemStack stack(int form) {
        return switch (form) {
            case KNUCKLE -> new ItemStack(ModItems.KNUCKLE.get());
            case SWORD -> new ItemStack(ModItems.SWORD.get());
            case SCYTHE -> new ItemStack(ModItems.SCYTHE.get());
            case STAFF -> new ItemStack(ModItems.MACE.get());
            default -> ItemStack.EMPTY;
        };
    }

    /** Hold {@code form} for {@code ticks}; changing form makes the liquid iron reshape at the hand. */
    public static void set(ServerPlayer p, int form, int ticks) {
        IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
        d.formUntil = p.level().getGameTime() + ticks;
        if (d.form == form) return;
        d.form = form;
        FxNet.sendForm(p, form);
        reshape(p, handPos(p), 0);
    }

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
        if (d.form != NONE && p.level().getGameTime() >= d.formUntil) set(p, NONE, 0);
    }

    /** Right-hand position in the world (approximate, good enough for effects). */
    public static Vec3 handPos(ServerPlayer p) {
        Vec3 look = p.getLookAngle();
        Vec3 right = look.cross(new Vec3(0, 1, 0)).normalize();
        return p.getEyePosition().add(look.scale(0.45)).add(right.scale(0.38)).add(0, -0.5, 0);
    }

    /** Liquid-iron tendrils reshaping at the fist. {@code ignored} kept for older call sites. */
    public static void reshape(ServerPlayer p, Vec3 at, int ignored) {
        if (ignored == 0 || Fx.EXTRA_VFX) Fx.hand(p.serverLevel(), p, at); // 0 = weapon change, else a skill effect
        p.serverLevel().playSound(null, at.x, at.y, at.z, SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.PLAYERS, 0.9f, 0.55f);
        p.serverLevel().playSound(null, at.x, at.y, at.z, SoundEvents.BUCKET_EMPTY_LAVA, SoundSource.PLAYERS, 0.35f, 1.6f);
    }

    /** Liquid iron climbing over the whole body (counter stance, Iron Body). */
    public static void coat(ServerPlayer p) {
        Fx.coat(p.serverLevel(), p);
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.PLAYERS, 1.2f, 0.45f);
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ARMOR_EQUIP_NETHERITE.value(), SoundSource.PLAYERS, 1f, 0.7f);
    }

    /** Liquid iron thrown outward from a point (impacts, counters). */
    public static void burst(ServerPlayer p, Vec3 at) {
        Fx.splash(p.serverLevel(), at, 1f);
        p.serverLevel().playSound(null, at.x, at.y, at.z, SoundEvents.BUCKET_EMPTY_LAVA, SoundSource.PLAYERS, 0.6f, 1.3f);
    }
}
