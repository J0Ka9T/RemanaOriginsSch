package net.schwarz.remanaoriginssch.neoforge.data;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.INBTSerializable;

/** Phi Lak Son state: contract progress (saved) and the live skill timers (not saved). */
public class LakSonData implements INBTSerializable<CompoundTag> {
    public static final float LIFESPAN_MAX = 80f;
    public static final int POCKET_SIZE = 27;

    // saved
    public int devoured;                       // rifts devoured ("devouring the mysterious domains")
    public float lifespan = LIFESPAN_MAX;      // years left; the Ultimate spends it
    public NonNullList<ItemStack> pocket = NonNullList.withSize(POCKET_SIZE, ItemStack.EMPTY);
    public long deathCheatReady;               // game time the death concealment is ready again

    // live
    public boolean erased;
    public int eraseBudget = 600;              // ticks of erasure left while outside its hour (refills when visible)
    public long eraseLockUntil;                // forced reveal cooldown
    public final List<Integer> domain = new ArrayList<>(); // entity ids held in the hidden dimension
    public long domainUntil;
    public long weightlessUntil;
    public int dashes;
    public float wounds;                       // hidden damage that returns
    public long woundsUntil;
    public List<Integer> woundAllies = new ArrayList<>();

    @Override
    public CompoundTag serializeNBT(HolderLookup.Provider p) {
        CompoundTag t = new CompoundTag();
        t.putInt("devoured", devoured);
        t.putFloat("lifespan", lifespan);
        t.putLong("deathCheatReady", deathCheatReady);
        ContainerHelper.saveAllItems(t, pocket, p);
        return t;
    }

    @Override
    public void deserializeNBT(HolderLookup.Provider p, CompoundTag t) {
        devoured = t.getInt("devoured");
        lifespan = t.contains("lifespan") ? t.getFloat("lifespan") : LIFESPAN_MAX;
        deathCheatReady = t.getLong("deathCheatReady");
        pocket = NonNullList.withSize(POCKET_SIZE, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(t, pocket, p);
    }
}
