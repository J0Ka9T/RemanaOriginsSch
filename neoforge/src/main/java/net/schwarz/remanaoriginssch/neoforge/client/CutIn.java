package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.math.Axis;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;

/**
 * Calligraphy cut-in: on a finisher, a slanted black brush band slashes across the screen with the move's name
 * in large Thai letters edged in gold, holds a breath, and is torn away. Only the one who cast it sees it.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class CutIn {
    private static final int IN = 4, HOLD = 22, OUT = 8;
    private static String title = "", sub = "";
    private static int ink, accent;
    private static long at = Long.MIN_VALUE;

    private CutIn() {}

    static void show(String title, String sub, int accent, int ink, int delay) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        CutIn.title = title;
        CutIn.sub = sub;
        CutIn.accent = accent;
        CutIn.ink = ink;
        at = level.getGameTime() + delay;
    }

    /** The unalom drawn in GUI pixels round (cx, cy): a soft halo, then the stroke in gold with a white-hot core. */
    private static void unalom(GuiGraphics g, int cx, int cy, float size, float a, int accent) {
        float[][][] st = ArkomFx.unalom();
        for (int pass = 0; pass < 3; pass++) {
            int r = pass == 0 ? 3 : pass == 1 ? 1 : 0;
            int col = pass == 0 ? ((int) (40 * a) << 24) | (accent & 0xFFFFFF)
                    : pass == 1 ? ((int) (230 * a) << 24) | (accent & 0xFFFFFF) : ((int) (255 * a) << 24) | 0xFFF8DC;
            for (float[][] s : st) {
                for (int j = 0; j < s.length - 1; j++) {
                    for (int k = 0; k < 3; k++) { // fill between points
                        float u = k / 3f;
                        float x = cx + (s[j][0] + (s[j + 1][0] - s[j][0]) * u) * size;
                        float y = cy - (s[j][1] + (s[j + 1][1] - s[j][1]) * u) * size;
                        g.fill(Math.round(x) - r, Math.round(y) - r, Math.round(x) + r + 1, Math.round(y) + r + 1, col);
                    }
                }
            }
        }
    }

    private static boolean mark(int cp) {
        return Character.getType(cp) == Character.NON_SPACING_MARK;
    }

    static int thaiWidth(Font f, String s) {
        int w = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (!mark(cp)) w += f.width(new String(Character.toChars(cp)));
        }
        return w;
    }

    /**
     * Thai text with its vowel and tone marks stacked over (or under) their consonant, which the vanilla font
     * lays out as separate letters; a second mark on the same consonant sits higher.
     */
    static void thai(GuiGraphics g, Font f, String s, int x, int y, int color) {
        int cx = x, baseX = x, baseW = 0, stacked = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            String ch = new String(Character.toChars(cp));
            int w = f.width(ch);
            if (mark(cp)) {
                boolean below = cp == 0x0E38 || cp == 0x0E39 || cp == 0x0E3A;
                g.drawString(f, ch, baseX + (baseW - w) / 2, y + (below ? 0 : -3 * stacked), color, false);
                if (!below) stacked++;
                continue;
            }
            g.drawString(f, ch, cx, y, color, false);
            baseX = cx;
            baseW = w;
            stacked = 0;
            cx += w;
        }
    }

    @SubscribeEvent
    public static void layers(RegisterGuiLayersEvent e) {
        e.registerAboveAll(ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "cut_in"), CutIn::render);
    }

    private static void render(GuiGraphics g, DeltaTracker dt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.options.hideGui) return;
        float age = mc.level.getGameTime() - at + dt.getGameTimeDeltaPartialTick(false);
        if (age < 0 || age > IN + HOLD + OUT) return;
        int w = g.guiWidth(), h = g.guiHeight();
        float slide; // band offset: sweeps in from the left, tears off to the right
        float a = 1f;
        if (age < IN) slide = -1f + LiquidFx.easeOut(age / IN);
        else if (age < IN + HOLD) slide = 0.02f * (age - IN) / HOLD;
        else {
            float u = (age - IN - HOLD) / OUT;
            slide = 0.02f + u * u * 1.2f;
            a = 1f - u;
        }
        Font font = mc.font;
        g.pose().pushPose();
        g.pose().translate(w / 2f + slide * w, h * 0.38f, 400);
        g.pose().mulPose(Axis.ZP.rotationDegrees(-7f));
        int bh = 26;
        int al = (int) (220 * a) << 24;
        // the brush band, with ragged bristle ends
        g.fill(-w, -bh, w, bh, al | (ink & 0xFFFFFF));
        for (int i = 0; i < 26; i++) {
            int y = -bh + i * 2;
            int len = (int) (10 + 30 * LiquidFx.rnd(7, i));
            g.fill(w - 2, y, w + len, y + 1, al | (ink & 0xFFFFFF));
            g.fill(-w - len, y, -w + 2, y + 1, al | (ink & 0xFFFFFF));
        }
        int gold = ((int) (255 * a) << 24) | (accent & 0xFFFFFF);
        g.fill(-w, -bh - 2, w, -bh, gold);
        g.fill(-w, bh, w, bh + 1, gold);
        for (int i = 0; i < 14; i++) { // ink spatter
            int x = (int) ((LiquidFx.rnd(11, i) - 0.5f) * w * 0.9f), y = (int) ((LiquidFx.rnd(13, i) - 0.5f) * bh * 2.6f);
            int s = 1 + (int) (3 * LiquidFx.rnd(17, i));
            g.fill(x, y, x + s, y + s, (al >>> 1 & 0xFF000000) | (accent & 0xFFFFFF));
        }
        // the incantation etched faintly in deep gold leaf behind the name
        g.pose().pushPose();
        g.pose().scale(2f, 2f, 1f);
        String chant = "นะโมพุทธายะ  ";
        int cw = Math.max(1, thaiWidth(font, chant));
        for (int x = -w / 2 - cw; x < w / 2 + cw; x += cw) thai(g, font, chant, x + (int) (age * 0.6f) % cw, -5, ((int) (46 * a) << 24) | 0x9A6A1C);
        g.pose().popPose();
        // ink thrown off the brush: black and gold droplets along both edges of the band
        for (int i = 0; i < 40; i++) {
            int x = (int) ((LiquidFx.rnd(41, i) - 0.5f) * w * 1.8f);
            boolean top = LiquidFx.rnd(43, i) < 0.5f;
            int y = top ? -bh - 3 - (int) (14 * LiquidFx.rnd(47, i)) : bh + 2 + (int) (14 * LiquidFx.rnd(47, i));
            int sz = 1 + (int) (4 * LiquidFx.rnd(53, i) * LiquidFx.rnd(59, i));
            int col = LiquidFx.rnd(61, i) < 0.65f ? (ink & 0xFFFFFF) : (accent & 0xFFFFFF);
            g.fill(x, y, x + sz, y + sz, ((int) (200 * a) << 24) | col);
            if (sz > 2) g.fill(x + sz, y + sz / 2, x + sz + 3, y + sz / 2 + 1, ((int) (140 * a) << 24) | col); // a streak where it flew
        }
        // the name, large, edged
        float scale = 3.2f;
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1f);
        int tw = thaiWidth(font, title);
        int tx = -tw / 2, ty = -font.lineHeight / 2 - 1;
        int edge = ((int) (255 * a) << 24) | 0x1A0A00;
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) if (dx != 0 || dy != 0) thai(g, font, title, tx + dx, ty + dy, edge);
        thai(g, font, title, tx, ty, gold);
        g.pose().popPose();
        // unalom bookends either side of the name, glowing and breathing
        int bx = (int) (tw * scale / 2f) + 30;
        float breathe = 0.75f + 0.25f * Mth.sin(age * 0.5f);
        for (int side = -1; side <= 1; side += 2) unalom(g, side * bx, 0, 34f, a * breathe, accent);
        for (int i = 0; i < 18; i++) { // flakes of gold leaf caught on the ink, catching the light
            float glint = 0.5f + 0.5f * Mth.sin(age * 0.6f + i * 2.1f);
            int x = (int) ((LiquidFx.rnd(23, i) - 0.5f) * w * 0.7f), y = (int) ((LiquidFx.rnd(29, i) - 0.5f) * bh * 1.8f);
            int s = 1 + (int) (2 * LiquidFx.rnd(31, i));
            g.fill(x, y, x + s, y + s, ((int) (255 * a * glint) << 24) | 0xFFE7A0);
        }
        if (!sub.isEmpty()) {
            int sw = thaiWidth(font, sub);
            thai(g, font, sub, -sw / 2, bh - 11, ((int) (220 * a) << 24) | 0xE8E0D0);
        }
        g.pose().popPose();
    }
}
