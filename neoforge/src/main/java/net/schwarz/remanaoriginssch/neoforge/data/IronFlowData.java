package net.schwarz.remanaoriginssch.neoforge.data;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.common.util.INBTSerializable;
import net.schwarz.remanaoriginssch.neoforge.fx.IronDisplay;

/**
 * Per-player skill state that Origins has no component for. Times are game ticks.
 * Mass, mana and cooldowns are Origins components, see {@code logic.Kla}.
 */
public class IronFlowData implements INBTSerializable<CompoundTag> {
    public int combo;           // next Skill 1 step is combo+1
    public long comboExpire;
    public long counterEnd;     // Skill 2 window end (0 = inactive)
    public long endlagUntil;    // no skills, no melee attacks until then

    public long slamAt;         // Skill 3 pending slam (0 = none)
    public double slamX, slamY, slamZ;
    public int slamTier;        // 0 low, 1 mid, 2 high
    public boolean slamWeak;    // Phase II with little mass left: the forged weapon is brittle
    public int slamWindup = 20;

    public int ultPhase;        // 0 none, 1 = Phase I, 2 = Phase II
    public long ultEnd;         // end of current phase
    public long ultStart;       // not saved: activation tick, for the build-up reveal

    public long fmAt;           // Final Move fire time while gathering (0 = none)
    public double fmX, fmY, fmZ;
    public float fmDamage;

    // not saved: visuals only
    public int form;            // Forms.* currently in hand
    public long formUntil;
    public IronDisplay slamDisplay;
    public long slamRetractAt;
    public IronDisplay fmDisplay;
    public List<IronDisplay> orbit = new ArrayList<>();
    public List<net.minecraft.world.phys.Vec3> fmRelics = new ArrayList<>(); // where the Final Move relics hang (not saved)

    /** Not saved: metal blocks found by the last scan, used for absorb visuals. */
    public List<BlockPos> metalNear = new ArrayList<>();
    public float gainRate;      // not saved: passive mass gain per second from the last scan, applied smoothly

    @Override
    public CompoundTag serializeNBT(HolderLookup.Provider p) {
        CompoundTag t = new CompoundTag();
        t.putLong("endlagUntil", endlagUntil);
        t.putInt("ultPhase", ultPhase);
        t.putLong("ultEnd", ultEnd);
        return t;
    }

    @Override
    public void deserializeNBT(HolderLookup.Provider p, CompoundTag t) {
        endlagUntil = t.getLong("endlagUntil");
        ultPhase = t.getInt("ultPhase");
        ultEnd = t.getLong("ultEnd");
    }
}
