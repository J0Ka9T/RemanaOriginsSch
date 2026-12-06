package net.schwarz.remanaoriginssch.mixin;

import net.minecraft.world.entity.player.Player;
import net.schwarz.remanaoriginssch.PhaseHook;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla resets noPhysics to "is spectator" at the top of every Player tick; re-assert it for a phasing player before the move. */
@Mixin(Player.class)
public abstract class PlayerPhaseMixin {
    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;tick()V"))
    private void remanaoriginssch$phase(CallbackInfo ci) {
        Player self = (Player) (Object) this;
        if (PhaseHook.phasing != null && PhaseHook.phasing.test(self)) self.noPhysics = true;
    }
}
