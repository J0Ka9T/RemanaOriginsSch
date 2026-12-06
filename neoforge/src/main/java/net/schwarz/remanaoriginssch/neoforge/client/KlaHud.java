package net.schwarz.remanaoriginssch.neoforge.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.fx.Forms;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import net.schwarz.remanaoriginssch.neoforge.logic.Kla;
import net.schwarz.remanaoriginssch.neoforge.power.IronFlowPower;

/**
 * Kla's HUD, bottom-right: five skill slots (weapon / painted icons, cooldown shade + seconds, key),
 * combo pips, Iron Body phase timer, and labelled MASS / MANA bars with Skill 3 tier ticks.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class KlaHud {
    private static final ResourceLocation SHEET = ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "textures/gui/kla_hud.png");
    private static final int TEX_W = 128, TEX_H = 64, SLOT = 22, GAP = 4, BAR_W = 104;
    private static final int MOLTEN = 0xFFE0283C, TEXT = 0xFFE4ECF4, DIM = 0xFF7D8794;
    /** false = every origin uses Origins' normal resource / cooldown bars; these custom HUDs stay in code but don't draw. */
    public static final boolean CUSTOM_HUD = false;
    private static FxNet.State state = new FxNet.State(0, 0, 0, 0, 0, 0);
    private static long stateAt;

    private KlaHud() {}

    static void onState(FxNet.State s) {
        state = s;
        var level = Minecraft.getInstance().level;
        stateAt = level == null ? 0 : level.getGameTime();
    }

    @SubscribeEvent
    public static void layers(RegisterGuiLayersEvent e) {
        e.registerAbove(VanillaGuiLayers.HOTBAR, ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "kla_hud"), KlaHud::render);
    }

    private static int left(int ticks, long now) {
        return (int) Math.max(0, ticks - (now - stateAt));
    }

    private static void render(GuiGraphics g, DeltaTracker dt) {
        Minecraft mc = Minecraft.getInstance();
        Player p = mc.player;
        if (!CUSTOM_HUD || p == null || mc.options.hideGui || !IronFlowPower.has(p)) return;
        long now = p.level().getGameTime();
        Font font = mc.font;
        int w = g.guiWidth(), h = g.guiHeight();
        int x0 = w - (SLOT * 5 + GAP * 4) - 6;
        int yMana = h - 13, yMass = yMana - 11, ySlots = yMass - SLOT - 9;

        // bars
        float mass = Kla.mass(p);
        bar(g, font, x0 + 11, yMass, mass / 100f, 32, "MASS", Math.round(mass) + "%");
        for (int tier : new int[]{25, 50, 75}) { // Skill 3 tiers (50% also unlocks Iron Body)
            g.fill(x0 + 13 + tier, yMass + 1, x0 + 14 + tier, yMass + 7, mass >= tier ? MOLTEN : 0xFF3A404A);
        }
        vial(g, font, x0 - 36, ySlots + 2, mass / 100f, p, dt.getRealtimeDeltaTicks());
        int mana = Kla.mana(p);
        bar(g, font, x0 + 11, yMana, mana / (float) Kla.MAX_MANA, 36, "MANA", mana + "/" + Kla.MAX_MANA);

        // skill slots
        boolean stunned = left(state.endlag(), now) > 0;
        int ult = state.ultPhase();
        int x = x0;
        slot(g, font, x, ySlots, Forms.stack(state.combo() >= 1 && left(state.comboLeft(), now) > 0 ? state.combo() + 1 > 4 ? 1 : state.combo() + 1 : Forms.KNUCKLE),
                -1, Kla.cooldown(p, Kla.COMBO), 200, false, stunned, ClientKeys.SKILL1);
        for (int i = 0; i < 4; i++) { // combo progress pips
            boolean lit = left(state.comboLeft(), now) > 0 && i < state.combo();
            g.blit(SHEET, x + 3 + i * 4, ySlots - 5, lit ? 48 : 52, 40, 3, 3, TEX_W, TEX_H);
        }
        x += SLOT + GAP;
        slot(g, font, x, ySlots, ItemStack.EMPTY, 0, Kla.cooldown(p, Kla.COUNTER), ult == 2 ? 120 : 280,
                left(state.counterLeft(), now) > 0, stunned, ClientKeys.SKILL2);
        x += SLOT + GAP;
        slot(g, font, x, ySlots, Forms.stack(Forms.STAFF), -1, Kla.cooldown(p, Kla.SMASH), 400,
                false, stunned || mass < 25f, ClientKeys.SKILL3);
        x += SLOT + GAP;
        slot(g, font, x, ySlots, ItemStack.EMPTY, 1, ult > 0 ? 0 : Kla.cooldown(p, Kla.IRON_BODY), 2400,
                ult > 0, stunned || (ult == 0 && mass < 50f), ClientKeys.ULT);
        if (ult > 0) {
            String txt = (ult == 1 ? "I " : "II ") + (left(state.ultLeft(), now) + 19) / 20 + "s";
            small(g, font, txt, x + SLOT / 2 - font.width(txt) / 4, ySlots - 6, MOLTEN);
        }
        x += SLOT + GAP;
        slot(g, font, x, ySlots, ItemStack.EMPTY, 2, 0, 1, ult == 2, ult != 2 || stunned || mass < 30f, ClientKeys.FINAL);
    }

    // ------------------------------------------------------------------ the mercury vial
    private static float tilt, tiltV, wave, lastYaw = Float.NaN;

    /**
     * A glass vial of living mercury filled to the mass: the surface tilts against the way you move and turn and
     * sloshes back on a spring, with a silver meniscus and, past 75%, a molten glint in the metal.
     */
    private static void vial(GuiGraphics g, Font font, int x, int y, float frac, Player p, float dtTicks) {
        int vw = 14, vh = 46;
        dtTicks = Math.min(dtTicks, 3f);
        var cam = Minecraft.getInstance().gameRenderer.getMainCamera();
        float yaw = p.getYRot();
        float yawRate = Float.isNaN(lastYaw) ? 0f : (yaw - lastYaw) / Math.max(0.05f, dtTicks);
        lastYaw = yaw;
        net.minecraft.world.phys.Vec3 right = new net.minecraft.world.phys.Vec3(cam.getLeftVector()).scale(-1);
        float lateral = (float) p.getDeltaMovement().dot(right);
        float target = net.minecraft.util.Mth.clamp(-lateral * 2.2f - yawRate * 0.012f, -0.6f, 0.6f);
        tiltV += ((target - tilt) * 0.35f - tiltV * 0.18f) * dtTicks; // a damped spring: it overshoots and settles
        tilt += tiltV * dtTicks;
        wave = Math.max(Math.abs(tiltV) * 3f, wave * (float) Math.pow(0.95, dtTicks));
        float time = p.tickCount + Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        // glass: neck and body
        g.fill(x + 4, y - 4, x + vw - 4, y, 0xFF3A404A);
        g.fill(x + 3, y - 5, x + vw - 3, y - 4, 0xFF7D8794);
        g.fill(x, y, x + vw, y + vh, 0xFF3A404A);
        g.fill(x + 1, y + 1, x + vw - 1, y + vh - 1, 0xFF0B0D11);
        // the metal, column by column
        int inner = vh - 2;
        float level = inner * Math.max(0f, Math.min(1f, frac));
        for (int c = 1; c < vw - 1; c++) {
            float off = (c - vw / 2f) * tilt + wave * 1.5f * (float) Math.sin(time * 0.35f + c * 0.7f);
            int top = Math.round(y + vh - 1 - level + off);
            top = Math.max(y + 1, Math.min(y + vh - 1, top));
            if (top >= y + vh - 1) continue;
            g.fill(x + c, top, x + c + 1, y + vh - 1, 0xFF1C2028);
            g.fill(x + c, top, x + c + 1, top + 1, 0xFFC9D2DE);            // silver meniscus
            if (c == 3) g.fill(x + c, top + 2, x + c + 1, y + vh - 3, 0xFF4A5260); // reflection streak
            if (frac > 0.75f && (c + (int) (time * 0.2f)) % 5 == 0) g.fill(x + c, top + 1, x + c + 1, top + 3, MOLTEN);
        }
        for (int tier : new int[]{25, 50, 75}) { // tier marks etched on the glass
            int ty = y + vh - 1 - Math.round(inner * tier / 100f);
            g.fill(x + vw - 1, ty, x + vw + 2, ty + 1, frac * 100 >= tier ? MOLTEN : 0xFF5A6270);
        }
        g.fill(x + 1, y + 1, x + 2, y + vh - 1, 0x30FFFFFF);                // glass shine
    }

    private static void bar(GuiGraphics g, Font font, int x, int y, float frac, int fillV, String label, String value) {
        g.blit(SHEET, x, y, 0, 24, BAR_W, 8, TEX_W, TEX_H);
        int fw = Math.round(100 * Math.max(0f, Math.min(1f, frac)));
        if (fw > 0) g.blit(SHEET, x + 2, y + 2, 0, fillV, fw, 4, TEX_W, TEX_H);
        small(g, font, label, x - 11 - font.width(label) / 2 + 6, y + 2, DIM);
        small(g, font, value, x + BAR_W - 2 - font.width(value) / 2, y - 4, TEXT);
    }

    /** One skill slot. icon >= 0 = painted icon index in the sheet, otherwise {@code item} is drawn. */
    private static void slot(GuiGraphics g, Font font, int x, int y, ItemStack item, int icon, int cd, int cdMax,
                             boolean active, boolean locked, KeyMapping key) {
        boolean ready = cd <= 0 && !locked;
        g.blit(SHEET, x, y, active ? 44 : ready ? 22 : 0, 0, SLOT, SLOT, TEX_W, TEX_H);
        if (icon >= 0) g.blit(SHEET, x + 3, y + 3, icon * 16, 40, 16, 16, TEX_W, TEX_H);
        else g.renderItem(item, x + 3, y + 3);
        g.pose().pushPose();
        g.pose().translate(0, 0, 200); // above the item render
        if (locked && cd <= 0) g.fill(x + 2, y + 2, x + SLOT - 2, y + SLOT - 2, 0x99000000);
        if (cd > 0) {
            int shade = Math.round((SLOT - 4) * Math.min(1f, cd / (float) cdMax));
            g.fill(x + 2, y + 2, x + SLOT - 2, y + 2 + shade, 0xB0000000);
            String sec = String.valueOf((cd + 19) / 20);
            g.drawString(font, sec, x + (SLOT - font.width(sec)) / 2, y + 7, 0xFFFFFFFF, true);
        }
        String k = key.getTranslatedKeyMessage().getString();
        if (k.length() > 3) k = k.substring(0, 3);
        small(g, font, k, x + SLOT - 2 - font.width(k) / 2, y + SLOT - 5, ready ? TEXT : DIM);
        g.pose().popPose();
    }

    private static void small(GuiGraphics g, Font font, String s, int x, int y, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(0.5f, 0.5f, 1f);
        g.drawString(font, s, 0, 0, color, true);
        g.pose().popPose();
    }
}
