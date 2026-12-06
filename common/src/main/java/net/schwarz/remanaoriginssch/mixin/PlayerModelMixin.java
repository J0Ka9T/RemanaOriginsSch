package net.schwarz.remanaoriginssch.mixin;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.LivingEntity;
import net.schwarz.remanaoriginssch.CameraOverride;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Ability poses: after vanilla animates a humanoid, let the effect code pose its arms and body for a technique. */
@Mixin(HumanoidModel.class)
public abstract class PlayerModelMixin<T extends LivingEntity> {
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void remanaoriginssch$pose(T entity, float limbSwing, float limbAmount, float age, float headYaw, float headPitch, CallbackInfo ci) {
        if (CameraOverride.poseHook != null) CameraOverride.poseHook.apply(entity, (HumanoidModel<?>) (Object) this, age);
    }
}
