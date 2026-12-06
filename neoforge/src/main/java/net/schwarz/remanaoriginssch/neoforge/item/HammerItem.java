package net.schwarz.remanaoriginssch.neoforge.item;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tiers;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import net.schwarz.remanaoriginssch.neoforge.fx.HitStop;

/** War Hammer: a heavy hit freezes the target for a beat (the client draws the impact frame) and rumbles the camera. */
public class HammerItem extends SwordItem {
    public HammerItem(Properties props) {
        super(Tiers.NETHERITE, props);
    }

    @Override
    public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        if (attacker.level() instanceof ServerLevel lv) {
            HitStop.freeze(target, 3);
            FxNet.shake(lv, target.position(), 10, 0.45f, 4f);
        }
        return super.hurtEnemy(stack, target, attacker);
    }
}
