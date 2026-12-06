package net.schwarz.remanaoriginssch.neoforge.fx;

import com.mojang.math.Transformation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Brightness;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Giant animated weapon models built from item_display entities. Item models are drawn with the
 * "none" transform: model pixel (8,8,8) sits on the entity, 16 px = 1 block at scale 1.
 */
public final class Displays {
    private Displays() {}

    /** Pose of the model. {@code pivot} is the model point (in pixels) that stays on the entity position. */
    public record Pose(Quaternionf rotation, Vector3f scale, Vector3f pivot) {
        Transformation toTransformation() {
            Vector3f g = new Vector3f((pivot.x - 8) / 16f, (pivot.y - 8) / 16f, (pivot.z - 8) / 16f).mul(scale);
            Vector3f t = rotation.transform(g).negate();
            return new Transformation(t, new Quaternionf(rotation), new Vector3f(scale), new Quaternionf());
        }
    }

    /** Rotation that turns the model's +Y axis toward {@code dir} (world space). */
    public static Quaternionf pointing(Vec3 dir) {
        double h = Math.sqrt(dir.x * dir.x + dir.z * dir.z);
        float yaw = (float) Math.atan2(dir.x, dir.z);
        float tilt = (float) Math.atan2(h, dir.y);
        return new Quaternionf().rotationY(yaw).rotateX(tilt);
    }

    /** Model +Y tilted {@code tilt} radians from straight up, leaning along the horizontal {@code facing}. */
    public static Quaternionf leaning(Vec3 facing, float tilt) {
        return new Quaternionf().rotationY((float) Math.atan2(facing.x, facing.z)).rotateX(tilt);
    }

    public static Vector3f scale(float width, float length) {
        return new Vector3f(width, length, width);
    }

    public static IronDisplay spawn(ServerLevel lv, Vec3 pos, ItemStack stack, Pose pose, int life) {
        IronDisplay d = new IronDisplay(lv, life);
        d.setPos(pos.x, pos.y, pos.z);
        CompoundTag t = base(d, stack);
        t.put("transformation", encode(pose));
        t.putInt("interpolation_duration", 0);
        d.apply(t);
        if (net.schwarz.remanaoriginssch.neoforge.logic.Fx.EXTRA_VFX) lv.addFreshEntity(d); // never added = never seen; callers still get a safe handle
        return d;
    }

    /** Animate to {@code pose} over {@code ticks}. */
    public static void pose(IronDisplay d, ItemStack stack, Pose pose, int ticks) {
        if (d == null || d.isRemoved()) return;
        CompoundTag t = base(d, stack);
        t.put("transformation", encode(pose));
        t.putInt("interpolation_duration", ticks);
        t.putInt("start_interpolation", 0);
        d.apply(t);
    }

    /** Glide the entity to {@code pos} over {@code ticks} (max 59). */
    public static void move(IronDisplay d, ItemStack stack, Vec3 pos, int ticks) {
        if (d == null || d.isRemoved()) return;
        CompoundTag t = base(d, stack);
        t.putInt("teleport_duration", ticks);
        d.apply(t);
        d.setPos(pos.x, pos.y, pos.z);
    }

    /** Item display NBT reload clears item and brightness when absent, so always send both. */
    private static CompoundTag base(IronDisplay d, ItemStack stack) {
        CompoundTag t = new CompoundTag();
        t.put("item", stack.save(d.registryAccess()));
        t.putString("item_display", "none");
        t.put("brightness", Brightness.CODEC.encodeStart(NbtOps.INSTANCE, Brightness.FULL_BRIGHT).getOrThrow());
        return t;
    }

    private static net.minecraft.nbt.Tag encode(Pose pose) {
        return Transformation.EXTENDED_CODEC.encodeStart(NbtOps.INSTANCE, pose.toTransformation()).getOrThrow();
    }
}
