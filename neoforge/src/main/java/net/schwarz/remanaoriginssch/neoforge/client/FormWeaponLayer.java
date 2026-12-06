package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;

/** Third person: draws the current Lek Lai form in the right hand (same placement as vanilla held items). */
public class FormWeaponLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private final ItemInHandRenderer items;

    public FormWeaponLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent, ItemInHandRenderer items) {
        super(parent);
        this.items = items;
    }

    @Override
    public void render(PoseStack ps, MultiBufferSource buf, int light, AbstractClientPlayer player, float limbSwing,
                       float limbAmount, float partialTick, float age, float headYaw, float headPitch) {
        ItemStack stack = ClientFx.formStack(player.getId());
        if (stack.isEmpty()) return;
        ps.pushPose();
        getParentModel().translateToHand(HumanoidArm.RIGHT, ps);
        ClientFx.sheath(ps, buf, light, player.getId(), partialTick, new net.minecraft.world.phys.Vec3(0, 0.1, 0), new net.minecraft.world.phys.Vec3(0, 1, 0), 0.8f);
        ps.mulPose(Axis.XP.rotationDegrees(-90f));
        ps.mulPose(Axis.YP.rotationDegrees(180f));
        ps.translate(1 / 16f, 0.125f, -0.625f);
        float g = ClientFx.growScale(player.getId(), partialTick);
        ps.scale(g, g, g);
        items.renderItem(player, stack, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, false, ps, buf, ClientFx.formLight(player.getId(), light, partialTick));
        ps.popPose();
    }

    @EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
    public static final class Register {
        private Register() {}

        @SubscribeEvent
        public static void layers(EntityRenderersEvent.AddLayers e) {
            for (PlayerSkin.Model skin : e.getSkins()) {
                if (e.getSkin(skin) instanceof PlayerRenderer r) {
                    r.addLayer(new FormWeaponLayer(r, e.getContext().getItemInHandRenderer()));
                }
            }
        }
    }
}
