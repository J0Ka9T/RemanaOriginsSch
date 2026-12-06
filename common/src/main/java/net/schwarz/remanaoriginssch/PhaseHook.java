package net.schwarz.remanaoriginssch;

import java.util.function.Predicate;
import net.minecraft.world.entity.player.Player;

/** Players for whom collisions are off this tick (Anon swimming through rock). Set by the loader side; read by the Player mixin. */
public final class PhaseHook {
    public static Predicate<Player> phasing;

    private PhaseHook() {}
}
