package net.schwarz.remanaoriginssch.neoforge.client;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.schwarz.remanaoriginssch.Remanaoriginssch;

/**
 * Far tier for the mesh weapons: a held weapon costs ~0.2 us per quad per frame (measured, linear in quads), so when
 * the holder is past FAR blocks from the camera the same weapon is drawn from a model with about half the segments
 * (tools/kla_ref_weapons.py build_far; same outline, texture and display). The local player in first person, the
 * hotbar and item frames are always near, so what you look at up close never changes.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class FarModels {
    /** item name -> far model name; the Lek Lai forms use the kla_* entries through far(form). */
    private static final String[] NAMES = {"kla_knuckle", "kla_sword", "kla_scythe", "kla_mace", "hammer"}; // index = Lek Lai form; hammer is its own item
    private static final double FAR = 12.0, IN = 10.5; // hysteresis so a holder at the edge does not flicker
    private static final Map<String, BakedModel> BAKED = new HashMap<>();
    private static final IntOpenHashSet FAR_IDS = new IntOpenHashSet();

    private FarModels() {}

    private static ResourceLocation rl(String p) {
        return ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, p);
    }

    @SubscribeEvent
    public static void register(ModelEvent.RegisterAdditional e) {
        for (String n : NAMES) e.register(ModelResourceLocation.standalone(rl("item/" + n + "_far")));
    }

    @SubscribeEvent(priority = EventPriority.LOW) // after WeaponMorph wraps lek_lai
    public static void bake(ModelEvent.ModifyBakingResult e) {
        BAKED.clear();
        for (String n : NAMES) {
            BakedModel far = e.getModels().get(ModelResourceLocation.standalone(rl("item/" + n + "_far")));
            if (far == null) continue;
            BAKED.put(n, far);
            ModelResourceLocation key = ModelResourceLocation.inventory(rl(n)); // the standalone kla_* items
            BakedModel near = e.getModels().get(key);
            if (near != null) e.getModels().put(key, new Swap(near, far));
        }
    }

    /** Far model for a Lek Lai form, or null. */
    static BakedModel far(int form) {
        return form < 0 || form >= NAMES.length ? null : BAKED.get(NAMES[form]);
    }

    /** True when the holder is far from the camera (never for the camera entity itself). */
    static boolean isFar(LivingEntity e) {
        if (e == null) return false;
        Minecraft mc = Minecraft.getInstance();
        if (e == mc.getCameraEntity()) return false;
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        double d2 = e.position().distanceToSqr(cam);
        if (FAR_IDS.size() > 1024) FAR_IDS.clear();
        if (d2 > FAR * FAR) FAR_IDS.add(e.getId());
        else if (d2 < IN * IN) FAR_IDS.remove(e.getId());
        return FAR_IDS.contains(e.getId());
    }

    private static final class Swap extends BakedModelWrapper<BakedModel> {
        private final ItemOverrides overrides;

        Swap(BakedModel near, BakedModel far) {
            super(near);
            ItemOverrides inner = near.getOverrides();
            overrides = new ItemOverrides() {
                @Override
                public BakedModel resolve(BakedModel model, ItemStack stack, ClientLevel level, LivingEntity entity, int seed) {
                    return MeshVbo.wrap(isFar(entity) ? far : inner.resolve(model, stack, level, entity, seed));
                }
            };
        }

        @Override
        public ItemOverrides getOverrides() {
            return overrides;
        }
    }
}
