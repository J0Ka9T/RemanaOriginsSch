package net.schwarz.remanaoriginssch.neoforge.fx;

import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.schwarz.remanaoriginssch.Remanaoriginssch;

public final class ModParticles {
    public static final DeferredRegister<ParticleType<?>> REGISTRY =
            DeferredRegister.create(Registries.PARTICLE_TYPE, Remanaoriginssch.MOD_ID);

    /** Glossy black liquid-iron droplet with gravity (velocity from the spawn delta). */
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> LIQUID_IRON =
            REGISTRY.register("liquid_iron", () -> new SimpleParticleType(false));

    private ModParticles() {}
}
