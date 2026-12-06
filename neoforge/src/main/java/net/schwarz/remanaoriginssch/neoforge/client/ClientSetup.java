package net.schwarz.remanaoriginssch.neoforge.client;

import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.item.LekLaiWeapon;
import net.schwarz.remanaoriginssch.neoforge.item.ModItems;

@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class ClientSetup {
    private ClientSetup() {}

    /** "remanaoriginssch:form" item property picks the Lek Lai model (see models/item/lek_lai.json overrides). */
    @SubscribeEvent
    public static void setup(FMLClientSetupEvent e) {
        e.enqueueWork(() -> ItemProperties.register(ModItems.LEK_LAI.get(),
                ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "form"),
                (stack, level, entity, seed) -> LekLaiWeapon.form(stack)));
    }
}
