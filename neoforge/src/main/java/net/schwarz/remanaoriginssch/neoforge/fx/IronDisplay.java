package net.schwarz.remanaoriginssch.neoforge.fx;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;

/**
 * A vanilla item_display (clients see a plain display entity, no client code needed) that the
 * server can re-pose with interpolation and that removes itself after {@code life} ticks.
 */
public class IronDisplay extends Display.ItemDisplay {
    private int life;

    public IronDisplay(Level level, int life) {
        super(EntityType.ITEM_DISPLAY, level);
        this.life = life;
    }

    /** Apply display NBT (transformation, interpolation, item...) like /data merge would. */
    public void apply(CompoundTag tag) {
        readAdditionalSaveData(tag);
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide && --life <= 0) discard();
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }
}
