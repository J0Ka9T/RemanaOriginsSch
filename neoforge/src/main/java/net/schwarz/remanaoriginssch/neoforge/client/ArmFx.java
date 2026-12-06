package net.schwarz.remanaoriginssch.neoforge.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderArmEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.power.LakSonPower;

/**
 * First-person arms that show the power in them (the view players spend most of their time in):
 * <ul>
 * <li>Kla: molten crimson-gold veins pulsing under the skin while Iron Body burns</li>
 * <li>Lak Son: a pale lunar-silver ghost sheen over the hand while veiled, hidden or creeping</li>
 * <li>Anon: runic carvings and jade veins glowing round the wrist while bearing the world, brighter as the titan</li>
 * </ul>
 * The arm is drawn as vanilla draws it, then the same arm again with an emissive overlay texture laid over the skin.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class ArmFx {
    private static final ResourceLocation VEINS = ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "textures/misc/asura_veins.png");
    private static final ResourceLocation GHOST = ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "textures/fx/arm_ghost.png");
    private static final ResourceLocation RUNES = ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "textures/fx/arm_runes.png");

    private static boolean drawing; // renderRightHand fires this event again: let that inner one through to vanilla

    private ArmFx() {}

    @SubscribeEvent
    public static void arm(RenderArmEvent e) {
        if (!net.schwarz.remanaoriginssch.neoforge.logic.Fx.EXTRA_VFX || drawing) return;
        AbstractClientPlayer pl = e.getPlayer();
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float time = mc.level.getGameTime() + mc.getTimer().getGameTimeDeltaPartialTick(false);
        ResourceLocation tex;
        int rgb;
        float a;
        int anon = AnonFx.armState(pl.getId());
        if (ClientFx.ultPhase(pl.getId()) > 0) { // Kla: veins of molten iron, beating
            tex = VEINS;
            rgb = ClientFx.ultPhase(pl.getId()) >= 2 ? 0xFFC861 : 0xE0283C;
            a = 0.55f + 0.45f * Math.max(0f, Mth.sin(time * 0.35f));
        } else if (ClientFx.ANON_LS_VFX && (LakSonFx.mode(pl.getId()) != 0 || pl.isCrouching() && LakSonPower.has(pl))) { // Lak Son: the hand half gone
            tex = GHOST;
            rgb = 0xDDE3FF;
            a = 0.35f + 0.2f * Mth.sin(time * 0.15f);
        } else if (ClientFx.ANON_LS_VFX && anon > 0) { // Anon: carvings waking at the wrist
            tex = RUNES;
            rgb = anon == 2 ? 0x34E8A0 : 0xF0B428;
            a = (anon == 2 ? 0.8f : 0.55f) + 0.2f * Mth.sin(time * 0.12f);
        } else return;
        if (!(mc.getEntityRenderDispatcher().getRenderer(pl) instanceof PlayerRenderer r)) return;
        e.setCanceled(true);
        drawing = true;
        try {
            if (e.getArm() == HumanoidArm.RIGHT) r.renderRightHand(e.getPoseStack(), e.getMultiBufferSource(), e.getPackedLight(), pl);
            else r.renderLeftHand(e.getPoseStack(), e.getMultiBufferSource(), e.getPackedLight(), pl);
        } finally {
            drawing = false;
        }
        ModelPart part = e.getArm() == HumanoidArm.RIGHT ? r.getModel().rightArm : r.getModel().leftArm;
        int color = ((int) (Mth.clamp(a, 0f, 1f) * 255) << 24) | rgb;
        boolean slim = pl.getSkin().model() == net.minecraft.client.resources.PlayerSkin.Model.SLIM;
        // a hair larger than the arm so it never z-fights; the 3-px Alex arm needs a narrower shell, nudged in half a pixel
        float sx = part.xScale, sy = part.yScale, sz = part.zScale, px = part.x;
        part.xScale = sx * (slim ? 1.03f : 1.04f);
        part.yScale = sy * 1.02f;
        part.zScale = sz * 1.04f;
        if (slim) part.x += e.getArm() == HumanoidArm.RIGHT ? -0.5f : 0.5f;
        try {
            part.render(e.getPoseStack(), e.getMultiBufferSource().getBuffer(RenderType.entityTranslucentEmissive(tex)), LightTexture.FULL_BRIGHT,
                    OverlayTexture.NO_OVERLAY, color);
        } finally {
            part.xScale = sx;
            part.yScale = sy;
            part.zScale = sz;
            part.x = px;
        }
    }
}
