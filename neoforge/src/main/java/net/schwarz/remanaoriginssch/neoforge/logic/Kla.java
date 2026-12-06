package net.schwarz.remanaoriginssch.neoforge.logic;

import com.iafenvoy.origins.attachment.OriginDataHolder;
import com.iafenvoy.origins.data.power.component.builtin.CooldownComponent;
import com.iafenvoy.origins.data.power.component.builtin.ResourceComponent;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.schwarz.remanaoriginssch.Remanaoriginssch;

/**
 * Mass, mana and cooldowns live in Origins power components (synced + drawn by Origins' own HUD).
 * Power ids match data/remanaoriginssch/origins/power/*.json.
 */
public final class Kla {
    public static final ResourceLocation MASS = id("kla_mass");          // origins:resource 0..1000 (0.1% units)
    public static final ResourceLocation MANA = id("kla_mana");          // origins:resource 0..200
    public static final ResourceLocation COMBO = id("kla_combo");
    public static final ResourceLocation COUNTER = id("kla_counter");
    public static final ResourceLocation SMASH = id("kla_smash");
    public static final ResourceLocation IRON_BODY = id("kla_iron_body");

    public static final int MAX_MANA = 200;

    private Kla() {}

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, path);
    }

    private static Optional<ResourceComponent> res(Player p, ResourceLocation power) {
        return OriginDataHolder.get(p).getComponent(power, ResourceComponent.class);
    }

    /** Stored metal mass in percent (0..100). */
    public static float mass(Player p) {
        return res(p, MASS).map(c -> c.getValue() / 10f).orElse(0f);
    }

    public static void setMass(Player p, float percent) {
        res(p, MASS).ifPresent(c -> c.setValue(Math.round(Mth.clamp(percent, 0f, 100f) * 10)));
    }

    /** True when at least {@code min} percent of mass is stored; otherwise tells the player. */
    public static boolean needMass(Player p, float min) {
        if (mass(p) >= min) return true;
        p.displayClientMessage(Component.translatable("msg.remanaoriginssch.no_mass", Math.round(min)), true);
        return false;
    }

    public static int mana(Player p) {
        return res(p, MANA).map(ResourceComponent::getValue).orElse(0);
    }

    public static void setMana(Player p, int value) {
        res(p, MANA).ifPresent(c -> c.setValue(Mth.clamp(value, 0, MAX_MANA)));
    }

    public static boolean spendMana(Player p, int cost) {
        int m = mana(p);
        if (m < cost) {
            p.displayClientMessage(Component.translatable("msg.remanaoriginssch.no_mana"), true);
            return false;
        }
        setMana(p, m - cost);
        return true;
    }

    /** Remaining cooldown ticks of a skill power (Origins ticks it down and draws the bar). */
    public static int cooldown(Player p, ResourceLocation skill) {
        return OriginDataHolder.get(p).getComponent(skill, CooldownComponent.class).map(CooldownComponent::getValue).orElse(0);
    }

    public static void setCooldown(Player p, ResourceLocation skill, int ticks) {
        OriginDataHolder.get(p).getComponent(skill, CooldownComponent.class).ifPresent(c -> c.setValue(ticks));
    }

    /** Lock a skill for at least {@code ticks} (keeps a longer running cooldown). */
    public static void lock(Player p, ResourceLocation skill, int ticks) {
        setCooldown(p, skill, Math.max(cooldown(p, skill), ticks));
    }
}
