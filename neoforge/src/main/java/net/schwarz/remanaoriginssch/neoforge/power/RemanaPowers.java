package net.schwarz.remanaoriginssch.neoforge.power;

import com.iafenvoy.origins.data.power.Power;
import com.iafenvoy.origins.data.power.PowerRegistries;
import com.mojang.serialization.MapCodec;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.schwarz.remanaoriginssch.Remanaoriginssch;

/** Custom power types. Use as `"type": "remanaoriginssch:<name>"` in power JSON. */
public final class RemanaPowers {
    public static final DeferredRegister<MapCodec<? extends Power>> REGISTRY =
            DeferredRegister.create(PowerRegistries.POWER_TYPE, Remanaoriginssch.MOD_ID);

    public static final DeferredHolder<MapCodec<? extends Power>, MapCodec<IronFlowPower>> IRON_FLOW =
            REGISTRY.register("iron_flow", () -> IronFlowPower.CODEC);
    public static final DeferredHolder<MapCodec<? extends Power>, MapCodec<IronSkillPower>> IRON_SKILL =
            REGISTRY.register("iron_skill", () -> IronSkillPower.CODEC);
    public static final DeferredHolder<MapCodec<? extends Power>, MapCodec<LakSonPower>> LAK_SON =
            REGISTRY.register("lak_son", () -> LakSonPower.CODEC);
    public static final DeferredHolder<MapCodec<? extends Power>, MapCodec<AnonPower>> ANON =
            REGISTRY.register("anon", () -> AnonPower.CODEC);
    public static final DeferredHolder<MapCodec<? extends Power>, MapCodec<GajaPower>> GAJA =
            REGISTRY.register("gaja", () -> GajaPower.CODEC);
    public static final DeferredHolder<MapCodec<? extends Power>, MapCodec<PhiangFanPower>> PHIANG_FAN =
            REGISTRY.register("phiang_fan", () -> PhiangFanPower.CODEC);

    private RemanaPowers() {}
}
