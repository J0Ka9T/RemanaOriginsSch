package net.schwarz.remanaoriginssch.neoforge.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import net.schwarz.remanaoriginssch.neoforge.logic.Kla;
import net.schwarz.remanaoriginssch.neoforge.logic.LakSon;
import net.schwarz.remanaoriginssch.neoforge.power.LakSonPower;

/**
 * Phi Lak Son HUD, bottom-right: the hour (dusk / shade / day), five skill slots with cooldowns and live timers,
 * MANA and LIFESPAN bars, rifts devoured and the death-veil.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class LakSonHud {
    private static final ResourceLocation ICONS = ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "textures/gui/ls_icons.png");
    private static final int SLOT = 22, GAP = 4, BAR_W = 104;
    private static final int VIOLET = 0xFF7A5CFF, MOON = 0xFFDDE3FF, DIM = 0xFF6E6A86, FRAME = 0xFF15121F, EDGE = 0xFF3A3352;
    static FxNet.LsState state = new FxNet.LsState(0, 800, 0, 600, false, 0, 0, 1, 0, 0, 0, -1, 0);
    private static long stateAt;

    private LakSonHud() {}

    public static void onState(FxNet.LsState s) {
        state = s;
        var level = Minecraft.getInstance().level;
        stateAt = level == null ? 0 : level.getGameTime();
    }

    @SubscribeEvent
    public static void layers(RegisterGuiLayersEvent e) {
        e.registerAbove(VanillaGuiLayers.HOTBAR, ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "ls_hud"), LakSonHud::render);
    }

    private static int left(int ticks, long now) {
        return (int) Math.max(0, ticks - (now - stateAt));
    }

    private static void render(GuiGraphics g, DeltaTracker dt) {
        Minecraft mc = Minecraft.getInstance();
        Player p = mc.player;
        if (!KlaHud.CUSTOM_HUD || p == null || mc.options.hideGui || !LakSonPower.has(p)) return;
        long now = p.level().getGameTime();
        Font font = mc.font;
        int w = g.guiWidth(), h = g.guiHeight();
        int x0 = w - (SLOT * 5 + GAP * 4) - 6;
        int yLife = h - 13, yMana = yLife - 11, ySlots = yMana - SLOT - 9;
        FxNet.LsState s = state;
        boolean locked = s.devoured() <= 0;

        // the hour
        String[] hour = {"DAY · ตะวัน", "SHADE · เงา", "DUSK · โพล้เพล้"};
        int hc = s.power() == 2 ? MOON : s.power() == 1 ? 0xFFA79BD8 : 0xFF8C8478;
        small(g, font, hour[Mth.clamp(s.power(), 0, 2)], x0, ySlots - 14, hc);
        String rifts = "RIFTS " + s.devoured() + "  x" + s.domainMax();
        small(g, font, rifts, x0 + SLOT * 5 + GAP * 4 - font.width(rifts) / 2, ySlots - 14, locked ? DIM : VIOLET);

        // bars
        int mana = LakSon.mana(p);
        bar(g, font, x0 + 11, yMana, mana / (float) LakSon.MAX_MANA, VIOLET, "MANA", mana + "/" + LakSon.MAX_MANA);
        float life = s.lifespan() / 10f;
        bar(g, font, x0 + 11, yLife, life / 80f, MOON, "LIFE", String.format("%.1f ปี", life));

        incense(g, x0 - 17, ySlots + SLOT, life / 80f, p.tickCount + dt.getGameTimeDeltaPartialTick(false));

        // slots: B erase, R domain, V disarm, C weight, X ultimate
        int x = x0;
        boolean erased = s.erased();
        slot(g, font, x, ySlots, 0, Kla.cooldown(p, LakSon.ERASE), 200, erased, false, ClientKeys.FINAL);
        if (s.power() < 2) { // borrowed time outside its hour
            float frac = s.eraseBudget() / 600f;
            g.fill(x + 2, ySlots + SLOT - 3, x + 2 + Math.round((SLOT - 4) * frac), ySlots + SLOT - 2, erased ? MOON : DIM);
        }
        x += SLOT + GAP;
        int dl = left(s.domainLeft(), now);
        slot(g, font, x, ySlots, 1, Kla.cooldown(p, LakSon.DOMAIN), 300, dl > 0, locked, ClientKeys.SKILL1);
        if (dl > 0) small(g, font, s.domainCount() + "/" + s.domainMax() + " " + (dl + 19) / 20 + "s", x + 1, ySlots - 6, VIOLET);
        x += SLOT + GAP;
        slot(g, font, x, ySlots, 2, Kla.cooldown(p, LakSon.DISARM), 100, false, locked, ClientKeys.SKILL2);
        x += SLOT + GAP;
        int wl = left(s.weightLeft(), now);
        slot(g, font, x, ySlots, 3, Kla.cooldown(p, LakSon.WEIGHT), 320, wl > 0, locked, ClientKeys.SKILL3);
        if (wl > 0) {
            for (int i = 0; i < 3; i++) g.fill(x + 3 + i * 4, ySlots - 4, x + 6 + i * 4, ySlots - 2, i < s.dashes() ? MOON : EDGE);
            small(g, font, (wl + 19) / 20 + "s", x + 15, ySlots - 6, MOON);
        }
        x += SLOT + GAP;
        int wo = left(s.woundsLeft(), now);
        slot(g, font, x, ySlots, 4, Kla.cooldown(p, LakSon.CONCEAL), 1800, wo > 0, locked, ClientKeys.ULT);
        if (wo > 0) small(g, font, "แผล " + (wo + 19) / 20 + "s", x, ySlots - 6, 0xFFC0182A);
        if (s.deathCd() >= 0) { // Ultimate level 1, the death-veil
            String v = s.deathCd() == 0 ? "VEIL ✦" : "VEIL " + (s.deathCd() / 60) + "m";
            small(g, font, v, x0 - 4 - font.width(v) / 2, yLife + 2, s.deathCd() == 0 ? MOON : DIM);
        }
        if (s.devourProgress() > 0) { // devouring a rift
            int pw = Math.round(60 * Math.min(1f, s.devourProgress() / 40f));
            int cx = w / 2 - 30, cy = h / 2 + 14;
            g.fill(cx - 1, cy - 1, cx + 61, cy + 4, FRAME);
            g.fill(cx, cy, cx + pw, cy + 3, VIOLET);
            String txt = "กลืนกินรอยแยก...";
            g.drawString(font, txt, w / 2 - font.width(txt) / 2, cy + 6, MOON, true);
        }
    }

    /**
     * The lifespan as an incense stick (ธูป) in a brass bowl: it burns down as the years are spent, its ember
     * breathing, ash flaking off, a thread of smoke curling up from the tip.
     */
    private static void incense(GuiGraphics g, int x, int base, float frac, float time) {
        int cx = x + 6;
        g.fill(x, base - 4, x + 13, base, 0xFF6B4A1E);           // the bowl
        g.fill(x + 1, base - 5, x + 12, base - 4, 0xFFC9A04A);
        g.fill(x + 2, base, x + 11, base + 1, 0xFF3A2810);
        int len = Math.round(44 * Mth.clamp(frac, 0f, 1f));
        int tip = base - 5 - len;
        if (len > 0) {
            g.fill(cx, tip, cx + 1, base - 5, 0xFF9C2E28);         // the stick
            g.fill(cx, base - 12, cx + 1, base - 5, 0xFFB58A4A);   // its bare wooden foot
            g.fill(cx, tip, cx + 1, tip + 2, 0xFF7A7470);           // ash crown
        }
        float breathe = 0.6f + 0.4f * Mth.sin(time * 0.15f);
        g.fill(cx - 1, tip - 1, cx + 2, tip + 1, ((int) (120 * breathe) << 24) | 0xFF7A1E);
        g.fill(cx, tip - 1, cx + 1, tip, ((int) (255 * breathe) << 24) | 0xFFD9A0); // the ember
        for (int i = 0; i < 16; i++) { // the smoke
            float u = i / 16f;
            float sx = cx + ArkomFx.noise(time * 0.04f - u * 2.5f, 3) * 5f * u + Mth.sin(time * 0.05f + i * 0.5f) * u * 1.5f;
            int sy = tip - 2 - i * 2;
            int a = (int) (110 * (1f - u));
            g.fill(Math.round(sx), sy, Math.round(sx) + 1 + (u > 0.5f ? 1 : 0), sy + 2, (a << 24) | 0xC9C2E0);
        }
        int f = (int) (time * 0.5f) % 30; // a flake of ash dropping off now and then
        if (f < 12 && len > 0) g.fill(cx + 1 + f / 6, tip + f, cx + 2 + f / 6, tip + f + 1, 0xC07A7470);
    }

    private static void bar(GuiGraphics g, Font font, int x, int y, float frac, int color, String label, String value) {
        g.fill(x, y, x + BAR_W, y + 8, EDGE);
        g.fill(x + 1, y + 1, x + BAR_W - 1, y + 7, FRAME);
        int fw = Math.round((BAR_W - 4) * Mth.clamp(frac, 0f, 1f));
        if (fw > 0) {
            g.fill(x + 2, y + 2, x + 2 + fw, y + 6, color);
            g.fill(x + 2, y + 2, x + 2 + fw, y + 3, 0x40FFFFFF);
        }
        small(g, font, label, x - 11 - font.width(label) / 2 + 6, y + 2, DIM);
        small(g, font, value, x + BAR_W - 2 - font.width(value) / 2, y - 4, MOON);
    }

    private static void slot(GuiGraphics g, Font font, int x, int y, int icon, int cd, int cdMax, boolean active, boolean locked, KeyMapping key) {
        boolean ready = cd <= 0 && !locked;
        g.fill(x, y, x + SLOT, y + SLOT, active ? VIOLET : ready ? 0xFF4B4170 : EDGE);
        g.fill(x + 1, y + 1, x + SLOT - 1, y + SLOT - 1, FRAME);
        g.blit(ICONS, x + 3, y + 3, icon * 16, 0, 16, 16, 80, 16);
        if (locked) g.fill(x + 2, y + 2, x + SLOT - 2, y + SLOT - 2, 0xA0000000);
        if (cd > 0) {
            int shade = Math.round((SLOT - 4) * Math.min(1f, cd / (float) cdMax));
            g.fill(x + 2, y + 2, x + SLOT - 2, y + 2 + shade, 0xB0000000);
            String sec = String.valueOf((cd + 19) / 20);
            g.drawString(font, sec, x + (SLOT - font.width(sec)) / 2, y + 7, 0xFFFFFFFF, true);
        }
        String k = key.getTranslatedKeyMessage().getString();
        if (k.length() > 3) k = k.substring(0, 3);
        small(g, font, k, x + SLOT - 2 - font.width(k) / 2, y + SLOT - 5, ready ? MOON : DIM);
    }

    private static void small(GuiGraphics g, Font font, String s, int x, int y, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(0.5f, 0.5f, 1f);
        g.drawString(font, s, 0, 0, color, true);
        g.pose().popPose();
    }
}
