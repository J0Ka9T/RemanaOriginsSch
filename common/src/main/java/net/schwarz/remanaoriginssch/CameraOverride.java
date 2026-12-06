package net.schwarz.remanaoriginssch;

/**
 * A cutscene camera: while {@link #active}, the client camera is placed at (x, y, z) looking (yaw, pitch), detached
 * from the player. Set every frame by the loader-side effect code; read by the Camera mixin.
 */
public final class CameraOverride {
    public static boolean active;
    public static double x, y, z;
    public static float yaw, pitch, roll;
    /** Field of view while active; 0 keeps the player's own. */
    public static float fov;

    /** Optional pose hook for player models: (entity, model, ageInTicks). Set by the loader side. */
    public static PoseHook poseHook;

    @FunctionalInterface
    public interface PoseHook {
        void apply(net.minecraft.world.entity.LivingEntity entity, net.minecraft.client.model.HumanoidModel<?> model, float age);
    }

    private CameraOverride() {}
}
