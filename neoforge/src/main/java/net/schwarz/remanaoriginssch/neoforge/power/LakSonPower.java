package net.schwarz.remanaoriginssch.neoforge.power;

import com.iafenvoy.origins.attachment.OriginDataHolder;
import com.iafenvoy.origins.data.power.Power;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.entity.player.Player;

/** Marker power: grants the Phi Lak Son contract (passives + skills). All logic lives in {@code logic/} and gates on {@link #has}. */
public class LakSonPower extends Power {
    public static final MapCodec<LakSonPower> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            BaseSettings.CODEC.forGetter(Power::getSettings)
    ).apply(i, LakSonPower::new));

    public LakSonPower(BaseSettings settings) {
        super(settings);
    }

    @Override
    public MapCodec<? extends Power> codec() {
        return CODEC;
    }

    public static boolean has(Player player) {
        return OriginDataHolder.get(player).streamActivePowers(LakSonPower.class).findAny().isPresent();
    }
}
