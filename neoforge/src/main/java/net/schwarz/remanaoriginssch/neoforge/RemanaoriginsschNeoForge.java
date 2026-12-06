package net.schwarz.remanaoriginssch.neoforge;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.data.ModAttachments;
import net.schwarz.remanaoriginssch.neoforge.fx.ModParticles;
import net.schwarz.remanaoriginssch.neoforge.item.ModItems;
import net.schwarz.remanaoriginssch.neoforge.power.RemanaPowers;

@Mod(Remanaoriginssch.MOD_ID)
public final class RemanaoriginsschNeoForge {
    public RemanaoriginsschNeoForge(IEventBus modBus) {
        Remanaoriginssch.init();
        net.schwarz.remanaoriginssch.PhaseHook.phasing = net.schwarz.remanaoriginssch.neoforge.logic.Anon::phasing;
        RemanaPowers.REGISTRY.register(modBus);
        ModAttachments.REGISTRY.register(modBus);
        ModItems.REGISTRY.register(modBus);
        ModItems.COMPONENTS.register(modBus);
        ModParticles.REGISTRY.register(modBus);
    }
}
