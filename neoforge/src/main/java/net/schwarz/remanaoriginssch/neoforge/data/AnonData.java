package net.schwarz.remanaoriginssch.neoforge.data;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.INBTSerializable;

/** Anon state: the blessing's cooldown (saved) and the live timers (not saved). */
public class AnonData implements INBTSerializable<CompoundTag> {
    // saved
    public long blessingReady;          // game time the Blessing of the Earth can save a life again

    // live
    public boolean bearing;             // the bear key is held
    public float stacks;                // "weight borne": each stack = +3% defence
    public int stillTicks;
    public boolean decaying;
    public float decayFrom;
    public long decayStart;
    public long shellUntil;
    public float absorbed;
    public long formUntil;
    public Vec3 lastStep;
    public long lastRam;
    // Dam Shell: dash, then the one empowered blow
    public long dashUntil;
    public net.minecraft.world.phys.Vec3 dashDir = net.minecraft.world.phys.Vec3.ZERO;
    public final java.util.Set<Integer> dashHit = new java.util.HashSet<>();
    public long strikeUntil;
    public float strikeDmg;
    // swimming through rock in the titan form
    public boolean burrow;
    public long burrowGrace;
    public int sneakTicks;

    @Override
    public CompoundTag serializeNBT(HolderLookup.Provider p) {
        CompoundTag t = new CompoundTag();
        t.putLong("blessingReady", blessingReady);
        return t;
    }

    @Override
    public void deserializeNBT(HolderLookup.Provider p, CompoundTag t) {
        blessingReady = t.getLong("blessingReady");
    }
}
