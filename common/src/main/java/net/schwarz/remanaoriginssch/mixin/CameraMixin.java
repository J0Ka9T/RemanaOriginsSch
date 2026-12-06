package net.schwarz.remanaoriginssch.mixin;

import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.schwarz.remanaoriginssch.CameraOverride;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Cutscene camera: after vanilla places the camera, move it where the cutscene wants it. */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow private boolean detached;

    @Shadow protected abstract void setPosition(double x, double y, double z);

    @Shadow protected abstract void setRotation(float yRot, float xRot);

    @Inject(method = "setup", at = @At("TAIL"))
    private void remanaoriginssch$cutscene(BlockGetter level, Entity entity, boolean detached, boolean mirror, float partialTick, CallbackInfo ci) {
        if (!CameraOverride.active) return;
        this.detached = true; // so the player's own body is drawn in the shot
        setRotation(CameraOverride.yaw, CameraOverride.pitch);
        setPosition(CameraOverride.x, CameraOverride.y, CameraOverride.z);
    }
}
