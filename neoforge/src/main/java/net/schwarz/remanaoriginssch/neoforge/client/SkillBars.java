package net.schwarz.remanaoriginssch.neoforge.client;

import com.iafenvoy.origins.attachment.OriginDataHolder;
import com.iafenvoy.origins.config.OriginsConfig;
import com.iafenvoy.origins.data._common.HudRender;
import com.iafenvoy.origins.data.power.HasCooldownPower;
import com.iafenvoy.origins.data.power.HudRenderable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.schwarz.remanaoriginssch.Remanaoriginssch;

/**
 * Origins' resource / cooldown bars, redrawn so a ready cooldown takes no screen space. Same layout as Origins
 * 0.4-beta.2 HudRenderOverlay. It cannot be done from power JSON: that version crashes on a hidden bar
 * (Map.entry with a null value).
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class SkillBars {
    private static final ResourceLocation ORIGINS_LAYER = ResourceLocation.fromNamespaceAndPath("origins", "overlay");

    private SkillBars() {}

    @SubscribeEvent
    public static void replace(RenderGuiLayerEvent.Pre e) {
        if (!ORIGINS_LAYER.equals(e.getName())) return;
        e.setCanceled(true);
        draw(e.getGuiGraphics());
    }

    private static void draw(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        Player p = mc.player;
        if (mc.options.hideGui || p == null) return;
        OriginDataHolder holder = OriginDataHolder.get(p);

        List<Map.Entry<HudRenderable, HudRender>> bars = new ArrayList<>();
        holder.streamPowers(HudRenderable.class).forEach(power -> {
            boolean counting = power.shouldRender(holder);
            if (power instanceof HasCooldownPower && !counting) return; // ready: no bar
            HudRender hud = power.getHudRenderData().map(h -> h.getActive(p, counting)).orElse(null);
            if (hud != null) bars.add(Map.entry(power, hud));
        });
        bars.sort(Comparator.comparingDouble(b -> b.getValue().order().resolve(p)));

        int x = g.guiWidth() / 2 + 20 + (Integer) OriginsConfig.INSTANCE.general.hudOffsetX.getValue();
        int y = g.guiHeight() - 47 + (Integer) OriginsConfig.INSTANCE.general.hudOffsetY.getValue();
        if (p.getVehicle() instanceof LivingEntity mount) y -= 8 * (int) (mount.getMaxHealth() / 20f);
        if (p.isEyeInFluidType(NeoForgeMod.WATER_TYPE.value()) || p.getAirSupply() < p.getMaxAirSupply()) y -= 8;

        for (var bar : bars) {
            HudRender hud = bar.getValue();
            ResourceLocation sprite = hud.spriteLocation();
            int barV = 8 + (int) hud.barIndex().resolve(p) * 10, iconV = 8 + (int) hud.iconIndex().resolve(p) * 10;
            float fill = bar.getKey().getRenderPercentage(holder);
            if (hud.inverted()) fill = 1f - fill;
            g.blit(sprite, x, y, 0, 0, 71, 5);
            g.blit(sprite, x, y - 2, 0, barV, (int) (fill * 71), 8);
            g.blit(sprite, x - 10, y - 2, 73, iconV, 8, 8);
            y -= 8;
        }
    }
}
