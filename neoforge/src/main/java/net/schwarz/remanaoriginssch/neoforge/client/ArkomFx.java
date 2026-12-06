package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import net.schwarz.remanaoriginssch.neoforge.logic.LakSon;

/**
 * Arkom (อาคม): the Thai incantation layer every effect is written in.
 * <ul>
 *   <li>Khom-script glyphs, written stroke by stroke with a glowing brush tip ({@link #glyph}).</li>
 *   <li>Yantra (ยันต์) circles: lotus petals, a chanting band of script, the nine-cell grid, the unalom at the heart.</li>
 *   <li>The unalom (อุณาโลม), kranok (กนก) flame curls, rings of script, columns of script, incense smoke.</li>
 *   <li>Motes: floating glyphs, gold leaf (ทองคำเปลว), talisman ash.</li>
 * </ul>
 * Spells are cast from the same Vfx packets the other layers read ({@link #react}), so the server is unchanged.
 * Phi Lak Son writes in gold over moonlight; Kla in molten orange.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class ArkomFx {
    static final int GOLD = 0xFFC861, GOLD_HOT = 0xFFF1C4, EMBER = 0xFF7A1E, EMBER_HOT = 0xFFD9A0, SMOKE = 0xC9C2E0;
    static final int LS_SCRIPT = 0xBFC6FF, LS_HOT = 0xFFF1D8; // Lak Son: moon-silver script, a warm white light running through it

    // spell types
    static final int YANTRA = 0, BAND = 1, COLUMN = 2, KRANOK = 3, UNALOM = 4, INCENSE = 5, WALL = 6,
            EMIT_GLYPHS = 7, EMIT_LEAVES = 8, EMIT_ASH = 9, THREAD = 10, CHAINS = 11, WARDS = 12, VORTEX = 13, FOOT = 14,
            CONE = 15, DISC = 16, BELL = 17, RINGS = 18, CRUCIBLE = 19, CYLINDER = 20, LOTUS = 21, TALISMAN = 22,
            WRAP = 23, SHARDS = 24, BLINK = 25, EMIT_VFX = 26, STREAMS = 27, VACUUM = 28, GODFIST = 29, SPEAR = 30, IMPACT_LINES = 31, ARCS = 32, GHOSTFIST = 33, SKYSPLIT = 34, EDGE = 35, SPEEDLINES = 36, STREAK = 37;
    static final int CHROME = 0xCED8E1, MOON = 0xDDE3FF, VIOLET = 0x7A5CFF, VOID = 0x07050C, PARCHMENT = 0xF2E6C8;
    // mote types
    static final int M_GLYPH = 0, M_LEAF = 1, M_ASH = 2;

    private static final class Spell {
        final int type, entity, ticks, delay, col, hot, seed;
        final Vec3 at, dir;
        final float size;
        final long start;
        boolean flared;
        FxNet.Vfx payload; // EMIT_VFX: an effect to set off when the delay runs out

        Spell(int type, int entity, Vec3 at, Vec3 dir, float size, int ticks, int delay, int col, int hot, int seed, long start) {
            this.type = type; this.entity = entity; this.at = at; this.dir = dir; this.size = size; this.ticks = Math.max(1, ticks);
            this.delay = delay; this.col = col; this.hot = hot; this.seed = seed; this.start = start;
        }
    }

    private static final class Mote {
        final int type, seed, col, life;
        final float size;
        Vec3 pos, prev, vel;
        int age;

        Mote(int type, Vec3 pos, Vec3 vel, float size, int life, int col, int seed) {
            this.type = type; this.pos = pos; this.prev = pos; this.vel = vel; this.size = size; this.life = life; this.col = col; this.seed = seed;
        }
    }

    /** Chunks of the ground lifted by a gathering power: they rise and hang, turning, then slam down and burst. */
    private static final class Rubble {
        final Vec3[] base;
        final BlockState[] state;
        final float[] rise, size;
        final int seed, windup;
        final long start;
        boolean landed;

        Rubble(Vec3[] base, BlockState[] state, float[] rise, float[] size, int seed, int windup, long start) {
            this.base = base; this.state = state; this.rise = rise; this.size = size; this.seed = seed; this.windup = windup; this.start = start;
        }
    }

    private static final it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap PHASE = new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap();
    private static final it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<Vec3> STEP = new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>();
    private static final it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap FOOTSIDE = new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap();
    private static final List<Spell> SPELLS = new ArrayList<>();
    private static final List<Rubble> RUBBLE = new ArrayList<>();

    /** Lift up to {@code n} chunks of whatever the ground is made of round {@code c}, slamming down after {@code windup} ticks. */
    static void rubble(Vec3 c, float radius, int n, int windup, int seed) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || RUBBLE.size() > 6) return;
        List<Vec3> base = new ArrayList<>();
        List<BlockState> st = new ArrayList<>();
        for (int i = 0; i < n * 2 && base.size() < n; i++) {
            float a = LiquidFx.rnd(seed, i) * Mth.TWO_PI, r = radius * (0.35f + 0.65f * LiquidFx.rnd(seed, i + 100));
            double x = c.x + Mth.cos(a) * r, z = c.z + Mth.sin(a) * r;
            double g = LiquidAura.groundAt(mc.level, x, z, c.y + 1.5);
            if (Double.isNaN(g)) continue;
            BlockState b = mc.level.getBlockState(BlockPos.containing(x, g - 0.5, z));
            if (b.isAir() || b.getRenderShape() != RenderShape.MODEL) continue;
            base.add(new Vec3(x, g, z));
            st.add(b);
        }
        int k = base.size();
        if (k == 0) return;
        float[] rise = new float[k], size = new float[k];
        for (int i = 0; i < k; i++) {
            rise[i] = 0.8f + 1.8f * LiquidFx.rnd(seed, i + 200);
            size[i] = 0.22f + 0.3f * LiquidFx.rnd(seed, i + 300);
        }
        RUBBLE.add(new Rubble(base.toArray(new Vec3[0]), st.toArray(new BlockState[0]), rise, size, seed, Math.max(4, windup), mc.level.getGameTime()));
    }

    private static Vec3 rubblePos(Rubble rb, int i, float age) {
        float lift = LiquidFx.easeOut(Math.min(1f, age / (rb.windup * 0.7f)));
        float h = rb.rise[i] * lift + 0.12f * noise(age * 0.08f + i * 3.1f, rb.seed);
        if (age > rb.windup) h *= Math.max(0f, 1f - (age - rb.windup) / 3f); // slammed down
        return rb.base[i].add(0, h, 0);
    }

    private static void drawRubble(PoseStack ps, MultiBufferSource buf, Minecraft mc, long now, float pt) {
        for (Rubble rb : RUBBLE) {
            float age = now - rb.start + pt;
            if (age > rb.windup + 3) continue;
            for (int i = 0; i < rb.base.length; i++) {
                Vec3 p = rubblePos(rb, i, age);
                float sz = rb.size[i] * Math.min(1f, age / 3f);
                ps.pushPose();
                ps.translate(p.x, p.y + sz * 0.5, p.z);
                ps.mulPose(Axis.YP.rotation(age * 0.05f * (1 + LiquidFx.rnd(rb.seed, i + 400)) + i));
                ps.mulPose(Axis.XP.rotation(age * 0.04f + i * 0.7f));
                ps.scale(sz, sz, sz);
                ps.translate(-0.5, -0.5, -0.5);
                mc.getBlockRenderer().renderSingleBlock(rb.state[i], ps, buf, LevelRenderer.getLightColor(mc.level, BlockPos.containing(p)), OverlayTexture.NO_OVERLAY);
                ps.popPose();
            }
        }
    }
    private static final List<Mote> MOTES = new ArrayList<>();
    private static final it.unimi.dsi.fastutil.ints.Int2FloatOpenHashMap SLASH_HALF = new it.unimi.dsi.fastutil.ints.Int2FloatOpenHashMap();

    private record After(long when, Runnable run) {}

    private static final List<After> AFTER = new ArrayList<>();

    /** Run something on the client {@code delay} ticks from now (a beat in a sequence). */
    static void after(int delay, Runnable r) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && AFTER.size() < 64) AFTER.add(new After(mc.level.getGameTime() + delay, r));
    }
    private static int glyphs; // loose letters alive

    private ArkomFx() {}

    // ================================================================== casting
    static Spell cast(int type, int entity, Vec3 at, Vec3 dir, float size, int ticks, int delay, int col, int hot, int seed) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || SPELLS.size() > 120) return null;
        if (type == YANTRA && delay == 0) FxPhysics.glow(at.add(0, 0.3, 0), size * 0.9f, 0.3f, 24, col, 0); // it lights the ground it is written on
        Spell sp = new Spell(type, entity, at, dir, size, ticks, delay, col, hot, seed, mc.level.getGameTime());
        SPELLS.add(sp);
        return sp;
    }

    /** {@link #cast} for callers outside this class (the Spell handle stays private). */
    static void spell(int type, int entity, Vec3 at, Vec3 dir, float size, int ticks, int delay, int col, int hot, int seed) {
        cast(type, entity, at, dir, size, ticks, delay, col, hot, seed);
    }

    /** Set off another effect (any kind, through the normal pipeline) {@code delay} ticks from now. */
    static void later(FxNet.Vfx v, int delay) {
        Spell sp = cast(EMIT_VFX, -1, new Vec3(v.x(), v.y(), v.z()), Vec3.ZERO, 0f, 1, delay, 0, 0, v.seed());
        if (sp != null) sp.payload = v;
    }

    private static boolean ironBodyNear(Vec3 at) {
        Minecraft mc = Minecraft.getInstance();
        for (var pl : mc.level.players()) if (pl.distanceToSqr(at) < 9 && ClientFx.ultPhase(pl.getId()) > 0) return true;
        return false;
    }

    private static Vec3 rot(Vec3 v, Vec3 k, float a) {
        double c = Math.cos(a), s = Math.sin(a);
        return v.scale(c).add(k.cross(v).scale(s)).add(k.scale(k.dot(v) * (1 - c)));
    }

    static void mote(int type, Vec3 pos, Vec3 vel, float size, int life, int col, int seed) {
        if (MOTES.size() >= 600 || type == M_GLYPH && glyphs >= 36) return;
        if (type == M_GLYPH) glyphs++;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(pos) > 48 * 48) return; // too far to matter
        MOTES.add(new Mote(type, pos, vel, size, life, col, seed));
    }

    /** A spray of motes of one type from a point. */
    static void burst(int type, Vec3 at, int n, float spread, float speed, float size, int life, int col, int seed) {
        for (int i = 0; i < n; i++) {
            float a = LiquidFx.rnd(seed, i) * Mth.TWO_PI;
            float r = spread * LiquidFx.rnd(seed, i + 300);
            Vec3 p = at.add(Mth.cos(a) * r, (LiquidFx.rnd(seed, i + 600) - 0.3f) * spread, Mth.sin(a) * r);
            Vec3 v = new Vec3(Mth.cos(a) * speed * 0.6, speed * (0.5 + LiquidFx.rnd(seed, i + 900)), Mth.sin(a) * speed * 0.6);
            mote(type, p, v, size * (0.7f + 0.6f * LiquidFx.rnd(seed, i + 1200)), (int) (life * (0.7f + 0.6f * LiquidFx.rnd(seed, i + 1500))), col, seed + i * 13);
        }
    }

    private static Vec3 posOf(int id, Vec3 fallback) {
        Minecraft mc = Minecraft.getInstance();
        Entity e = id >= 0 && mc.level != null ? mc.level.getEntity(id) : null;
        return e != null ? e.position() : fallback;
    }

    private static float heightOf(int id) {
        Minecraft mc = Minecraft.getInstance();
        Entity e = id >= 0 && mc.level != null ? mc.level.getEntity(id) : null;
        return e != null ? e.getBbHeight() : 1.8f;
    }

    /**
     * A finisher landing in {@code delay} ticks: three ticks of silence and the manga negative for everyone near,
     * and the calligraphy cut-in for the one who cast it.
     */
    private static void finisher(Vec3 at, int caster, int delay, String name, String sub, int accent, boolean mono) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.distanceToSqr(at) > 40 * 40) return;
        SoundFx.silence(delay - 3, 3);
        if (mono) Atmosphere.mono(2, delay);
        else Atmosphere.negative(2, delay);
        // no cut-in banner: the screen stays clear. A shockwave of refraction and the ringing in the ears carry the blow
        Atmosphere.distort(at, 18f, 1.2f, 22, delay, Atmosphere.SHOCK);
        FxPhysics.darkLight(at.add(0, 1, 0), 12f, accent, 24);
        SoundFx.tinnitus(delay);
    }

    /** Every Vfx packet passes through here: the incantation each effect is spoken with. */
    static void react(FxNet.Vfx v) {
        Vec3 at = new Vec3(v.x(), v.y(), v.z());
        Vec3 dir = new Vec3(v.dx(), v.dy(), v.dz());
        int s = v.seed(), id = v.entityId(), T = v.ticks();
        int G = GOLD, GH = GOLD_HOT, E = EMBER, EH = EMBER_HOT;
        if (v.kind() >= 30 && v.kind() < 50) { // Lak Son writes in moonlight
            G = LS_SCRIPT;
            GH = LS_HOT;
        }
        switch (v.kind()) {
            // ---------------------------------------------------------- Kla: เหล็กไหล
            case LiquidFx.HAND -> burst(M_GLYPH, at.add(0, 0.2, 0), 2, 0.3f, 0.04f, 0.16f, 22, E, s);
            case LiquidFx.COAT -> {
                if (v.scale() >= 0) cast(BAND, id, at, new Vec3(0, 1, 0), 0.8f, 30, 0, E, EH, s);
                else cast(EMIT_ASH, id, at, Vec3.ZERO, 14, 1, 0, E, EH, s);
            }
            case LiquidFx.TRAIL -> { // Combo I: the punch drives a cone of compressed air ahead of it
                if (dir.lengthSqr() > 0.01) cast(CONE, -1, at.add(0, 1.2, 0), dir.normalize(), (float) Math.min(4.5, dir.length() + 1.5), 10, 0, EMBER, CHROME, s);
                if (net.schwarz.remanaoriginssch.neoforge.logic.Fx.EXTRA_VFX && dir.lengthSqr() > 0.01) SmearFx.thrust(at.add(0, 1.0, 0).subtract(dir.normalize().scale(0.6)), at.add(0, 1.0, 0).add(dir).add(dir.normalize().scale(1.2)), 0.55f, 0, 5, FxPhysics.CRIMSON);
            }
            case LiquidFx.SHELL -> { if (ClientFx.ultPhase(id) == 0) cast(BAND, id, at, Vec3.ZERO, 0.7f, Math.max(10, T), 0, EMBER, EMBER_HOT, s); } // the counter stance (not the Iron Body's periodic shell)
            case LiquidFx.SLASH -> {
                { // the smear: one solid crescent, white-hot edge over a crimson body, there within a tick and gone in five
                    Vec3 sf = new Vec3(dir.x, 0, dir.z);
                    sf = sf.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : sf.normalize();
                    boolean spin0 = v.aux() >= 3.1f;
                    float tilt = (float) dir.y * Mth.DEG_TO_RAD * (spin0 ? 1f : 1.9f); // a steep diagonal reads from any angle; a flat arc is a line from behind
                    Vec3 sup = new Vec3(0, Mth.cos(tilt), 0).add(sf.cross(new Vec3(0, 1, 0)).scale(Mth.sin(tilt)));
                    Vec3 ss = sup.cross(sf).normalize();
                    boolean spin = v.aux() >= 3.1f;
                    SmearFx.arc(at, sf, ss, v.scale() * 1.02f, spin ? 0.42f : 0.6f, -v.aux(), v.aux(), 0, spin ? 7 : 6, FxPhysics.CRIMSON);
                }
                if (v.aux() >= 3.1f) cast(SPEEDLINES, -1, at, dir, v.scale(), 10, 0, CHROME, 0xFFFFFF, s + 4); // the air cut by the spin
                if (v.aux() >= 3.1f && Math.abs(v.dy()) < 0.5f) { // Combo III: a full reaping spin becomes a vortex disc
                    float rad = ironBodyNear(at) ? 8f : 5f;
                    cast(DISC, -1, at.add(0, 0.2, 0), Vec3.ZERO, rad, 16, 0, EMBER, CHROME, s);
                    for (int i = 0; i < 28; i++) { // and drags the air and dust in toward the reaper
                        float a = LiquidFx.rnd(s, i) * Mth.TWO_PI;
                        Vec3 rim = at.add(Mth.cos(a) * rad, 0.2 + LiquidFx.rnd(s, i + 50), Mth.sin(a) * rad);
                        mote(M_ASH, rim, at.subtract(rim).scale(0.07), 0.05f, 14, LiquidFx.rnd(s, i + 9) < 0.5f ? EMBER : SMOKE, s + i);
                    }
                }
                Vec3 f = new Vec3(dir.x, 0, dir.z);
                if (f.lengthSqr() > 1e-4) burst(M_GLYPH, at.add(f.normalize().scale(v.scale() * 0.8)).add(0, 0.2, 0), 1, 0.2f, 0.03f, 0.18f, 18, E, s);
            }
            case LiquidFx.RING -> cast(YANTRA, -1, at, Vec3.ZERO, Math.max(1.2f, v.scale() * 0.55f), 28, 0, E, EH, s);
            case LiquidFx.MARK -> cast(YANTRA, -1, at, Vec3.ZERO, v.scale(), T + 10, 0, E, EH, s);
            case LiquidFx.CONVERGE -> cast(BAND, -1, at.add(0, -0.6, 0), Vec3.ZERO, Math.max(0.7f, v.scale() * 0.7f), T + 6, 0, E, EH, s);
            case LiquidFx.PILLAR -> {
                cast(YANTRA, -1, at, Vec3.ZERO, v.scale() * 2.2f + 1.6f, T + 30, 0, E, EH, s);
                cast(COLUMN, -1, at, new Vec3(0, v.aux(), 0), v.scale() + 0.4f, T + 10, 4, E, EH, s);
                cast(UNALOM, -1, at.add(0, v.aux() + 0.9, 0), Vec3.ZERO, 1.4f, T + 20, 6, E, EH, s);
                cast(SKYSPLIT, -1, at, new Vec3(1, 0, 0.35), 34f, T + 30, 4, E, EH, s + 5);          // the heavens crack over the awakening
                for (int r = 0; r < 4; r++) {                                                        // lightning from the four quarters into the heart
                    double ra = r * Math.PI / 2;
                    cast(ARCS, -1, at.add(Math.cos(ra) * 2.7, 0.3, Math.sin(ra) * 2.7), at.add(0, 1.2, 0), 1f, Math.max(14, T), 2 + r * 4, FxPhysics.CRIMSON, EH, s + 10 + r);
                }
            }
            case LiquidFx.FIST -> {
                int gather = (int) v.dx();
                Vec3 owner = posOf(id, at);
                Vec3 fwd = at.subtract(owner).multiply(1, 0, 1);
                fwd = fwd.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : fwd.normalize();
                Vec3 ground = at.add(0, -0.9, 0);
                // A frontal strike (after Saitama's Serious Punch: the blow is a cone of force driven forward from the fist,
                // splitting everything down a corridor; Black Flash: one hard black-and-crimson spark at contact).
                // Nothing is drawn round the target: the whole move points one way, out of Kla's fist.
                Vec3 shoulder = owner.add(0, 1.4, 0);
                Vec3 pf = at.subtract(shoulder);
                double dist = Math.max(1.0, pf.length());
                pf = pf.normalize();
                Vec3 fistAt = shoulder.add(pf.scale(1.6));
                Vec3 tip = shoulder.add(pf.scale(Math.min(dist, 6.0)));      // as far as the fist itself reaches
                float range = (float) Math.max(dist + 10, 22);                // the force runs on far past it
                int hit = gather + 3;
                // BUILD: a yantra burns on the air at Kla's back, driving forward; the fist charges inside its scripture
                cast(WALL, -1, owner.add(0, 1.55, 0).subtract(fwd.scale(0.35)), fwd, 1.3f, gather + 4, 0, G, GH, s);
                cast(WALL, -1, shoulder.add(pf.scale(2.6)), pf, 1.2f, gather + 4, 6, E, EH, s + 2);   // and a seal before the fist, to punch through
                cast(GODFIST, id, at, Vec3.ZERO, 1f, gather, 0, FxPhysics.CRIMSON, EH, s + 12);
                cast(VACUUM, -1, owner, Vec3.ZERO, 7f, gather, 0, SMOKE, E, s + 4);                    // the air round Kla is drawn in
                for (int k = 0; k < 5; k++) {                                                          // the fist's heartbeat, quickening
                    int when = (int) (gather * (1f - (float) Math.pow(0.62, k + 1)));
                    cast(RINGS, -1, fistAt, pf, 1.4f + 0.3f * k, 9, when, k >= 3 ? GH : E, EH, s + 40 + k);
                }
                SoundFx.droneFor(1f, gather);
                Atmosphere.on(new net.schwarz.remanaoriginssch.neoforge.fx.FxNet.Cinematic(net.schwarz.remanaoriginssch.neoforge.fx.FxNet.Cinematic.PUSH, 0.1f, gather));
                // LIVELY BUILD: lightning crackles from each relic into the fist, embers stream in from all round it
                Vec3 sideH = new Vec3(-fwd.z, 0, fwd.x);
                double[] roff = {-2.4, -1.2, 1.2, 2.4}, rup = {1.7, 3.0, 3.0, 1.7};
                for (int r = 0; r < 4; r++) {
                    Vec3 rp = owner.add(sideH.scale(roff[r])).add(0, rup[r], 0).add(fwd.scale(0.6));
                    cast(ARCS, -1, rp, fistAt, 1f, gather - 6 - r * 3, 8 + r * 3, FxPhysics.CRIMSON, EH, s + 60 + r);
                }
                for (int k = 2; k < gather - 3; k += 2) {
                    final int kk = k;
                    after(k, () -> {
                        for (int i = 0; i < 5; i++) {
                            float a = LiquidFx.rnd(s + kk, i) * Mth.TWO_PI, b = (LiquidFx.rnd(s + kk, i + 9) - 0.5f) * 2f;
                            Vec3 inD = new Vec3(Mth.cos(a) * Math.sqrt(1 - b * b * 0.5), b * 0.7, Mth.sin(a) * Math.sqrt(1 - b * b * 0.5)).normalize();
                            Vec3 from0 = fistAt.add(inD.scale(3.2 + LiquidFx.rnd(s + kk, i + 20)));
                            mote(M_ASH, from0, fistAt.subtract(from0).scale(0.075), 0.06f + 0.04f * kk / gather, 14, kk > gather * 0.6f ? EMBER_HOT : EMBER, s + kk * 7 + i);
                        }
                    });
                }
                after(gather + 1, () -> { // the body throws it
                    Minecraft m = Minecraft.getInstance();
                    if (m.level != null && m.level.getEntity(id) instanceof net.minecraft.world.entity.LivingEntity le) le.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                    if (m.player != null && m.player.getId() == id)
                        Atmosphere.on(new net.schwarz.remanaoriginssch.neoforge.fx.FxNet.Cinematic(net.schwarz.remanaoriginssch.neoforge.fx.FxNet.Cinematic.PUNCH, 0.32f, 0));
                });
                finisher(tip, id, gather, "มหาสังหาร", "จตุรศาสตรา", 0xFFC861, true); // the freeze, the silence, the ring in the ears
                // RELEASE at the fist: Black Flash contact spark
                cast(IMPACT_LINES, -1, tip, pf, 4.5f, 7, hit, FxPhysics.CRIMSON, EH, s + 22);
                FxPhysics.glint(tip, 4f, hit);
                FxPhysics.light(tip, 8f, 0.8f, 14, hit);
                FxPhysics.darkLight(tip, 14f, FxPhysics.CRIMSON, 26);
                Atmosphere.distort(tip, 7f, 1.2f, 10, hit, Atmosphere.SHOCK);
                // the cone of force driven forward: rings racing ahead and widening, the cone, the lance, the air bent down the line
                for (int k = 0; k < 9; k++) {
                    float d = range * (k + 1) / 10f;
                    cast(RINGS, -1, tip.add(pf.scale(d)), pf, 1.2f + d * 0.22f, 12, hit + k / 2, k % 2 == 0 ? CHROME : G, GH, s + 13 + k);
                }
                cast(CONE, -1, tip, pf, range, 16, hit, CHROME, G, s + 20);
                cast(SPEAR, -1, tip, pf, range + 6, 18, hit, G, GH, s + 23);
                cast(CYLINDER, id, tip, Vec3.ZERO, 1f, 14, gather - 2, E, GOLD_HOT, s + 10);           // the fist flies down a tunnel of scripture
                for (int k = 1; k <= 3; k++)
                    Atmosphere.distort(tip.add(pf.scale(range * k / 4f)), 5f + 2f * k, 0.9f, 10, hit + k, Atmosphere.SHOCK);
                for (int i = 0; i < 28; i++) {                                                         // needles of light thrown forward only
                    Vec3 d = pf.scale(1.6).add(FxPhysics.randDir().scale(0.35)).normalize();
                    FxPhysics.spark(tip, d.scale(1.0 + 1.0 * LiquidFx.rnd(s, i)), hit);
                }
                // AFTERGLOW: the corridor stays lit, white-gold at the fist cooling to crimson down its length
                for (int k = 0; k < 10; k++) {
                    Vec3 q = tip.add(pf.scale(range * k / 10f));
                    FxPhysics.glow(q, 1.1f + 0.08f * k, 0.5f - 0.03f * k, 20 + k * 2, k < 3 ? GH : FxPhysics.CRIMSON, hit + k / 2);
                }
                Atmosphere.distort(tip, 4f, 1f, 40, hit, Atmosphere.HAZE);
                if (dist > 6.5) cast(IMPACT_LINES, -1, at.subtract(pf.scale(0.4)), pf, 2.2f, 6, hit + 1, FxPhysics.CRIMSON, EH, s + 24); // a small spark where it reaches the target
                // MIND-BLOWING: the fist's ghost flies on down the corridor, the sky is cut along the line, and a beat later the far end booms
                cast(GHOSTFIST, -1, tip, pf, range, 14, hit, FxPhysics.CRIMSON, GH, s + 70);
                cast(SKYSPLIT, -1, tip, pf, range * 3f, 50, hit + 1, E, GH, s + 71);
                Vec3 far = tip.add(pf.scale(range));
                cast(RINGS, -1, far, pf, 9f, 16, hit + 6, CHROME, GH, s + 72);
                cast(IMPACT_LINES, -1, far, pf, 6f, 8, hit + 6, FxPhysics.CRIMSON, EH, s + 73);
                Atmosphere.distort(far, 14f, 1.2f, 14, hit + 6, Atmosphere.SHOCK);
                FxPhysics.glint(far, 6f, hit + 6);
                after(hit + 6, () -> {
                    Minecraft m = Minecraft.getInstance();
                    if (m.level != null && m.player != null && m.player.distanceToSqr(far) < 64 * 64)
                        m.level.playLocalSound(far.x, far.y, far.z, net.minecraft.sounds.SoundEvents.WARDEN_SONIC_BOOM, net.minecraft.sounds.SoundSource.PLAYERS, 2f, 0.5f, false);
                });
                // the wind of the blow throws up dust curtains along both sides of the corridor (the ground is left whole)
                final Vec3 pfF = pf;
                after(hit + 1, () -> {
                    Minecraft m = Minecraft.getInstance();
                    if (m.level == null) return;
                    Vec3 pf2 = pfF;
                    Vec3 sd = new Vec3(-pf2.z, 0, pf2.x);
                    sd = sd.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : sd.normalize();
                    for (int i = 0; i < 48; i++) {
                        float dd = 2f + (range - 2f) * LiquidFx.rnd(s + 80, i), side = (i % 2 == 0 ? 1 : -1) * (0.8f + dd * 0.15f);
                        Vec3 q = tip.add(pf2.multiply(1, 0, 1).normalize().scale(dd)).add(sd.scale(side));
                        double gy = FxPhysics.groundBelow(m.level, q.add(0, 3, 0));
                        if (Double.isNaN(gy)) continue;
                        mote(M_ASH, new Vec3(q.x, gy + 0.2, q.z), sd.scale(side > 0 ? 0.12 : -0.12).add(0, 0.14, 0), 0.5f, 32, SMOKE, s + 90 + i);
                    }
                });
            }
            case LiquidFx.STAFF -> {
                int windup = (int) v.dx(), tier = (int) v.dy();
                cast(YANTRA, -1, at, Vec3.ZERO, 2.3f + 0.5f * tier, windup + 22, 0, E, EH, s);
                cast(KRANOK, -1, at, Vec3.ZERO, 1.6f + 0.4f * tier, 20, windup + 3, E, EH, s + 1);
                rubble(at, 2.5f + 0.5f * tier, 8 + 2 * tier, windup + 2, s + 2);
                Atmosphere.distort(at, 3f + tier, 0.8f, 40, windup + 3, Atmosphere.HAZE);   // the molten crater shimmers
                Atmosphere.distort(at, 6f + 2f * tier, 0.6f, 12, windup + 3, Atmosphere.SHOCK);
                cast(RINGS, -1, at.add(0, 0.1, 0), new Vec3(0, 1, 0), 5f + tier, 14, windup + 3, E, EH, s + 3); // the slam: a planar shock
                later(new FxNet.Vfx(LiquidFx.SPIKES, -1, (float) at.x, (float) at.y, (float) at.z, 10 + tier, 0, 0, 2.4f + 0.4f * tier,
                        2.2f + 0.4f * tier, 18, s + 4), windup + 3);                                                    // and iron spikes erupt round it
                if (windup > 8) {
                    cast(CRUCIBLE, id, at, Vec3.ZERO, 1f, windup, 0, E, EH, s + 5); // Skill 3: the crucible charges
                    Vec3 hand = posOf(id, at).add(0, 1.6, 0);
                    for (int r = 0; r < 3; r++) {
                        double ra = r * Mth.TWO_PI / 3 + s;
                        cast(ARCS, -1, at.add(Math.cos(ra) * (3 + tier), 0.2, Math.sin(ra) * (3 + tier)), hand, 1f, windup - 2, r * 3, FxPhysics.CRIMSON, EH, s + 6 + r);
                    }
                }
                cast(RINGS, -1, at.add(0, 0.15, 0), new Vec3(0, 1, 0), 9f + 2f * tier, 16, windup + 9, CHROME, EH, s + 9); // the aftershock
                if (windup <= 8) { // Skill 1's mace: the overhead swing smears down onto the ground
                    Vec3 owner = posOf(id, at);
                    Vec3 mf = at.subtract(owner).multiply(1, 0, 1);
                    mf = mf.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : mf.normalize();
                    Vec3 pivot = owner.add(0, 1.5, 0);
                    float reach = (float) pivot.distanceTo(at) + 0.6f;
                    if (net.schwarz.remanaoriginssch.neoforge.logic.Fx.EXTRA_VFX) SmearFx.arc(pivot, mf, new Vec3(0, 1, 0), reach, 0.55f, 1.75f, -0.55f, windup - 2, 7, FxPhysics.CRIMSON);
                }
                if (windup <= 8) { // Skill 1's mace: a one-frame white shock ring, a star, then the slower crimson wave of metal behind it
                    AnonFx.ring(AnonFx.X_RING, at, 0.6f, 6.5f, windup, 4, 0xFFFFFF, 1f);
                    AnonFx.ring(AnonFx.X_CRATER, at, 2.4f, 3.1f, windup, 40, 0xFFFFFF, 1f);     // the crater: cracks white-hot, cooling, runes round it
                    AnonFx.ring(AnonFx.X_CIRCLE, at, 0.6f, 5f, windup + 1, 14, FxPhysics.CRIMSON, 0.9f);
                    AnonFx.spark(at.add(0, 0.6, 0), 3.2f, windup, 6, 0xFFE0C0);
                    AnonFx.bloom(at.add(0, 0.5, 0), 4f, windup, 5, EMBER, 0.7f);
                    Atmosphere.distort(at, 7f, 1f, 10, windup, Atmosphere.SHOCK);
                }
                cast(IMPACT_LINES, -1, at.add(0, 1, 0), new Vec3(0, 1, 0), 3f + tier, 6, windup + 3, FxPhysics.CRIMSON, EH, s + 10);
            }
            case LiquidFx.CHAIN -> cast(THREAD, -1, posOf(id, at).add(0, 1.2, 0), new Vec3(v.aux(), 0, 0), 1f, T + 4, 0, E, EH, s);
            case LiquidFx.IMPACT -> {
                cast(KRANOK, -1, at.add(0, -0.9, 0), Vec3.ZERO, 0.7f * Math.max(0.6f, v.scale()), 14, 0, E, EH, s);
                burst(M_GLYPH, at, 2, 0.4f, 0.06f, 0.16f, 20, E, s);
                Vec3 hd = new Vec3(dir.x, 0, dir.z);
                hd = hd.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : hd.normalize();
                float pw = Math.max(0.7f, v.scale());
                AnonFx.spark(at, 1.5f * pw, 0, 4, 0xFFF0E0);                                               // L1: the core flash (2-3 ticks)
                AnonFx.sprite(AnonFx.X_RING, AnonFx.STAND, at.add(hd.scale(0.3)), hd.scale(0.25), hd, 0.25f, 2.2f * pw, 0f, 0f, 0, 6, FxPhysics.CRIMSON, 0.95f, 1, 1); // the cone shock, thrown forward
                for (int i = 0; i < 10; i++) {                                                          // L4: sparks thrown out the far side
                    Vec3 sd = hd.scale(0.9).add(FxPhysics.randDir().scale(0.45)).add(0, 0.15, 0).normalize();
                    FxPhysics.spark(at, sd.scale(0.35 + 0.35 * LiquidFx.rnd(s, i)), 0);
                }
            }
            case LiquidFx.SPIKE_WAVE -> {
                if (dir.lengthSqr() < 1e-4) cast(YANTRA, -1, at, Vec3.ZERO, v.scale() * 0.8f, 26, 0, E, EH, s);
                else if (v.scale() > 2.6f) { // the counter springs: needles in every direction, shock rings racing out
                    for (int i = 0; i < 44; i++) {
                        Vec3 d = FxPhysics.randDir();
                        FxPhysics.spark(at, d.scale(0.55 + 0.6 * LiquidFx.rnd(s, i)), 0);
                    }
                    FxPhysics.glint(at, 2.2f, 0);
                    cast(RINGS, -1, at, dir.normalize(), 4.5f, 12, 0, E, EH, s);
                    cast(IMPACT_LINES, -1, at, dir.normalize(), 3.2f, 6, 0, FxPhysics.CRIMSON, EH, s + 1);
                    Atmosphere.distort(at, 6f, 0.9f, 10, 0, Atmosphere.SHOCK);
                }
            }
            // ---------------------------------------------------------- Phi Lak Son
            case LakSon.SEAM -> {
                if (v.dy() >= 1.5f) {
                    cast(ARCS, -1, at.add(0, v.dy(), 0), at, 1f, T, 0, VIOLET, MOON, s + 7);           // lightning crawling down the cut
                    cast(YANTRA, -1, at, Vec3.ZERO, v.dy() * 0.8f, T, 0, G, GH, s);
                    cast(INCENSE, -1, at, Vec3.ZERO, 1f, T, 0, SMOKE, GH, s);
                }
            }
            case LakSon.FOLD -> {
                cast(YANTRA, -1, at, Vec3.ZERO, v.scale() * 0.55f, Math.max(T, 40), 0, G, GH, s);
                cast(UNALOM, -1, at.add(0, 2.6, 0), Vec3.ZERO, 1f, 40, 2, G, GH, s);
                cast(SKYSPLIT, -1, at, new Vec3(0.4, 0, 1), 44f, 60, 2, VIOLET, MOON, s + 3);         // reality cracks across the sky
            }
            case LakSon.CORE -> cast(BAND, -1, at.add(0, -0.5, 0), Vec3.ZERO, 0.65f, T, 0, G, GH, s);
            case LakSon.DEVOUR -> {
                if (v.scale() < 0) {
                    cast(KRANOK, -1, at.add(0, -0.9, 0), Vec3.ZERO, 1.3f, 18, 0, G, GH, s);
                    cast(IMPACT_LINES, -1, at, new Vec3(0, 1, 0), 2.6f, 6, 0, VIOLET, MOON, s + 3);
                    burst(M_GLYPH, at, 8, 0.6f, 0.07f, 0.2f, 30, G, s);
                }
            }
            case LakSon.SEAL -> {
                cast(TALISMAN, id, at, Vec3.ZERO, 1f, Math.max(30, T), 0, G, GH, s + 2);
                cast(YANTRA, -1, at, Vec3.ZERO, 1.6f, T + 10, 0, G, GH, s);
                cast(BAND, id, at, new Vec3(0, -1, 0), 0.75f, Math.max(20, T), 0, G, GH, s + 1);
                for (int r = 0; r < 4; r++) {
                    double ra = r * Math.PI / 2 + Math.PI / 4;
                    cast(ARCS, -1, at.add(Math.cos(ra) * 2.4, 2.2, Math.sin(ra) * 2.4), at.add(0, 0.9, 0), 1f, Math.max(16, T / 2), r * 2, VIOLET, MOON, s + 4 + r);
                }
            }
            case LakSon.WEIGHT_FX -> cast(YANTRA, -1, at, Vec3.ZERO, 1.0f, T, 0, G, GH, s);
            case LakSon.WOUND -> {
                if (v.scale() >= 0) { // wounds concealed: a golden lotus opens under the feet, gold leaf showering down
                    cast(LOTUS, id, posOf(id, at), Vec3.ZERO, 1f, 40, 0, G, GH, s);
                    cast(EMIT_LEAVES, id, at, Vec3.ZERO, 22, 1, 6, G, GH, s + 1);
                }
            }
            case LakSon.DASH -> {
                burst(M_GLYPH, at.add(0, 0.9, 0), 3, 0.4f, 0.03f, 0.18f, 20, G, s);
                cast(BLINK, id, at.add(0, 0.9, 0), Vec3.ZERO, 1f, 16, 0, VIOLET, MOON, s + 1); // the void-blink ribbon
                Vec3 dd = new Vec3(dir.x, 0, dir.z);
                if (dd.lengthSqr() > 1e-4) cast(ARCS, -1, at.add(0, 0.9, 0).subtract(dd.normalize().scale(3.5)), at.add(0, 0.9, 0), 1f, 7, 0, VIOLET, MOON, s + 2);
            }
            case LakSon.HANDS -> {
                Vec3 p = posOf(id, at);
                int mode = (int) v.aux();
                if (mode == 0) {
                    Vec3 back = p.subtract(at).multiply(1, 0, 1);
                    cast(WRAP, id, p, back.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : back.normalize(), 1f, T, 0, MOON, VIOLET, s + 3); // the shroud
                    cast(YANTRA, -1, p, Vec3.ZERO, 2.1f, T + 18, 0, G, GH, s);
                    cast(BAND, id, p, new Vec3(0, 0, -1), 1.0f, T + 4, 0, G, GH, s + 1); // binding: tightens round it
                    cast(THREAD, -1, at.add(0, 1.2, 0), new Vec3(id, 0, 0), 1f, T, 0, 0xFFF4E0, GH, s + 2); // sai sin from the caster
                } else if (mode == 1) {
                    burst(M_GLYPH, p.add(0, 1, 0), 3, 0.3f, 0.04f, 0.16f, 22, G, s);
                    cast(THREAD, -1, at.add(0, 1.2, 0), new Vec3(id, 0, 0), 1f, T, 0, 0xFFF4E0, GH, s + 2);
                } else {
                    cast(YANTRA, -1, p, Vec3.ZERO, 2.4f, T + 20, 0, G, GH, s);
                }
            }
            case LakSon.MANIFEST -> {
                Vec3 p = posOf(id, at);
                cast(YANTRA, -1, p, Vec3.ZERO, 2.0f, T, 0, G, GH, s);
                cast(EMIT_LEAVES, id, p.add(0, 2.2, 0), Vec3.ZERO, 26, 1, (int) (T * 0.6f), G, GH, s + 1);
            }
            case LakSon.LIFE -> {
                Vec3 p = posOf(id, at).add(0, 1.0, 0);
                burst(M_GLYPH, p, Math.min(10, 2 + (int) (v.scale() * 2)), 0.4f, 0.05f, 0.17f, 40, G, s);
            }
            case LakSon.ITEM_TAKE -> burst(M_GLYPH, at, 3, 0.25f, 0.04f, 0.14f, 20, G, s);
            case LakSon.ECHO -> {
                Vec3 p = posOf(id, at);
                switch ((int) v.aux()) {
                    case LakSon.E_RISE -> {
                        cast(BAND, id, p, new Vec3(0, 1, 0), 0.7f, 22, 0, G, GH, s);
                        cast(INCENSE, -1, p, Vec3.ZERO, 0.8f, 40, 0, SMOKE, GH, s);
                    }
                    case LakSon.E_EMERGE -> cast(BAND, id, p, new Vec3(0, -1, 0), 0.7f, 20, 0, G, GH, s);
                    case LakSon.E_SPLIT -> cast(KRANOK, -1, p, Vec3.ZERO, 1.1f, 18, 0, G, GH, s);
                    case LakSon.E_CORPSE -> {
                        cast(SHARDS, -1, p, Vec3.ZERO, 1f, 40, 0, MOON, VIOLET, s + 7);        // the illusion breaks like a mirror
                        cast(EMIT_ASH, id, p, Vec3.ZERO, 26, 1, 2, VIOLET, MOON, s + 8);       // the real body goes to twilight mist
                        cast(UNALOM, -1, p.add(0, 2.4, 0), Vec3.ZERO, 1.1f, 50, 0, G, GH, s);
                        cast(EMIT_ASH, -1, p.add(0, 0.4, 0), Vec3.ZERO, 18, 1, 20, G, GH, s);
                        if (id >= 0 && posOf(id, p) != null) finisher(p, id, 0, "ลบลืม", "DEATH CONCEALMENT", GOLD, false);
                    }
                    case LakSon.E_FOLD -> burst(M_GLYPH, p.add(0, 1, 0), 4, 0.4f, 0.04f, 0.18f, 26, G, s);
                    default -> { }
                }
            }
            default -> { }
        }
    }

    // ================================================================== Khom script
    /**
     * The sixteen sacred syllables (stylised Khom), as letter-body waypoints in a unit box (x right, y up), each
     * written from its round head loop; and the mark each carries.
     * 0-4 นะ โม พุท ธา ยะ (the five Buddhas) · 5-7 มะ อะ อุ (the triad) · 8-11 กะ ระ สะ ติ and 12-13 พะ ทะ
     * (the elements) · 14 the Buddha crown (องค์พระ) · 15 the triskelion finial (ใบพัด).
     */
    private static final float[][][] TPL = {
            {{.25f, .78f}, {.21f, .2f}, {.48f, .07f}, {.76f, .24f}, {.79f, .8f}, {.9f, .7f}},                 // นะ
            {{.2f, .15f}, {.2f, .82f}, {.5f, .42f}, {.8f, .82f}, {.8f, .12f}},                                 // โม
            {{.14f, .86f}, {.3f, .14f}, {.5f, .62f}, {.7f, .14f}, {.86f, .86f}},                               // พุท
            {{.32f, .8f}, {.18f, .42f}, {.45f, .12f}, {.77f, .3f}, {.72f, .88f}},                              // ธา
            {{.25f, .8f}, {.25f, .18f}, {.56f, .13f}, {.82f, .4f}, {.6f, .6f}, {.82f, .86f}},                  // ยะ
            {{.2f, .2f}, {.2f, .84f}, {.5f, .5f}, {.8f, .84f}, {.8f, .1f}, {.62f, .16f}},                      // มะ
            {{.32f, .7f}, {.2f, .34f}, {.46f, .08f}, {.76f, .3f}, {.76f, .84f}, {.52f, .95f}},                 // อะ
            {{.32f, .7f}, {.2f, .34f}, {.46f, .08f}, {.76f, .3f}, {.76f, .84f}},                               // อุ
            {{.2f, .74f}, {.46f, .9f}, {.8f, .84f}, {.8f, .08f}},                                              // กะ
            {{.72f, .86f}, {.3f, .86f}, {.56f, .6f}, {.28f, .4f}, {.52f, .08f}},                               // ระ
            {{.8f, .76f}, {.4f, .9f}, {.2f, .55f}, {.6f, .45f}, {.8f, .2f}, {.45f, .05f}},                     // สะ
            {{.2f, .8f}, {.2f, .1f}, {.8f, .1f}, {.8f, .62f}, {.5f, .6f}},                                     // ติ
            {{.16f, .84f}, {.32f, .14f}, {.5f, .55f}, {.68f, .14f}, {.84f, .84f}},                             // พะ
            {{.2f, .86f}, {.2f, .1f}, {.5f, .36f}, {.8f, .1f}, {.8f, .86f}},                                   // ทะ
            {{.5f, .96f}, {.18f, .14f}, {.82f, .14f}, {.5f, .96f}},                                            // องค์พระ
            {{.5f, .5f}, {.84f, .6f}, {.62f, .92f}, {.28f, .72f}, {.34f, .32f}, {.68f, .22f}},                 // ใบพัด
            {{.22f, .78f}, {.22f, .3f}, {.45f, .12f}, {.62f, .35f}, {.8f, .12f}, {.82f, .82f}},                // จะ
            {{.18f, .82f}, {.3f, .12f}, {.5f, .55f}, {.7f, .12f}, {.84f, .84f}, {.84f, -.08f}},                // ภะ
            {{.32f, .7f}, {.2f, .34f}, {.46f, .08f}, {.76f, .3f}, {.76f, .84f}},                               // อิ
            {{.2f, .8f}, {.2f, .14f}, {.52f, .1f}, {.8f, .32f}, {.66f, .6f}, {.84f, .84f}},                    // วิ
            {{.2f, .58f}, {.34f, .86f}, {.5f, .6f}, {.66f, .86f}, {.82f, .58f}, {.78f, .14f}, {.9f, .5f}, {1.02f, 1.22f}}, // นะ ปถมัง
    };
    /** นะ ปถมัง: the first, the master letter. */
    static final int NA_PATHAMANG = 20;
    /** The outer mantra border, chanted in order: นะมะพะทะ จะภะกะสะ อิกะวิติ. */
    static final int[] SUTRA = {0, 5, 12, 13, 16, 17, 8, 10, 18, 8, 19, 11};
    private static final int NONE = 0, VISARGA = 1, PINTHU = 2, NIKKHAHIT = 3, TAIL = 4, ARCH = 5;
    /** The mark on each letter: ะ (two stacked rings), พินทุ (dot under), นิคหิต (ring over), a swooping tail, a vowel arch. */
    private static final int[] MARK = {VISARGA, ARCH, TAIL, TAIL, VISARGA, VISARGA, VISARGA, PINTHU,
            VISARGA, VISARGA, VISARGA, ARCH, VISARGA, VISARGA, NIKKHAHIT, NIKKHAHIT,
            VISARGA, VISARGA, ARCH, ARCH, NONE};
    private static final float[][][][] GLYPHS = new float[64][][][];
    private static float[][][] finialStrokes;
    private static float[][][] unalomStrokes;

    private static void catmull(List<float[]> out, float[][] wp, int sub) {
        int n = wp.length;
        for (int i = 0; i < n - 1; i++) {
            float[] p0 = wp[Math.max(i - 1, 0)], p1 = wp[i], p2 = wp[i + 1], p3 = wp[Math.min(i + 2, n - 1)];
            for (int k = 0; k < sub; k++) {
                float t = k / (float) sub, t2 = t * t, t3 = t2 * t;
                float[] q = new float[2];
                for (int c = 0; c < 2; c++) {
                    q[c] = 0.5f * (2 * p1[c] + (-p0[c] + p2[c]) * t + (2 * p0[c] - 5 * p1[c] + 4 * p2[c] - p3[c]) * t2 + (-p0[c] + 3 * p1[c] - 3 * p2[c] + p3[c]) * t3);
                }
                out.add(q);
            }
        }
        out.add(wp[n - 1].clone());
    }

    private static void circlePts(List<float[]> out, float cx, float cy, float r, float a0, float sweep, int n) {
        for (int i = 0; i <= n; i++) {
            float a = a0 + sweep * i / n;
            out.add(new float[]{cx + r * Mth.cos(a), cy + r * Mth.sin(a)});
        }
    }

    private static float[][][] toArr(List<List<float[]>> strokes) {
        float[][][] r = new float[strokes.size()][][];
        for (int i = 0; i < r.length; i++) {
            List<float[]> s = strokes.get(i);
            r[i] = new float[s.size()][];
            for (int j = 0; j < s.size(); j++) r[i][j] = new float[]{s.get(j)[0] - 0.5f, s.get(j)[1] - 0.5f};
        }
        return r;
    }

    /** Glyph {@code id}: letter id % 16, with a small seeded hand-tremor so repeats are never identical. */
    static float[][][] glyphStrokes(int id) {
        id &= 63;
        if (GLYPHS[id] != null) return GLYPHS[id];
        int sd = id * 31 + 7, L = id % TPL.length;
        float[][] tpl = TPL[L];
        float[][] wp = new float[tpl.length][];
        for (int i = 0; i < tpl.length; i++) {
            wp[i] = new float[]{tpl[i][0] + (LiquidFx.rnd(sd, i) - 0.5f) * 0.05f, tpl[i][1] + (LiquidFx.rnd(sd, i + 20) - 0.5f) * 0.05f};
        }
        List<List<float[]>> strokes = new ArrayList<>();
        List<float[]> body = new ArrayList<>();
        // the head: an inward spiral that winds out into the first stroke (หัวกลมอักขระ); นะ ปถมัง winds twice, clockwise
        float hx = wp[0][0] - 0.07f, hy = wp[0][1] + 0.02f;
        boolean master = L == NA_PATHAMANG;
        for (int i = 0; i <= (master ? 20 : 12); i++) {
            float u = i / (master ? 20f : 12f), ang = master ? Mth.PI - u * 2f * Mth.TWO_PI : Mth.PI + u * 1.6f * Mth.TWO_PI;
            float r = 0.012f + 0.068f * u;
            body.add(new float[]{hx + r * Mth.cos(ang), hy + r * Mth.sin(ang)});
        }
        catmull(body, wp, 6);
        strokes.add(body);
        List<float[]> mark = new ArrayList<>();
        float[] last = wp[wp.length - 1];
        switch (MARK[L]) {
            case VISARGA -> { // ะ: two little rings stacked to the right
                circlePts(mark, 1.02f, 0.62f, 0.05f, 0f, Mth.TWO_PI, 8);
                strokes.add(mark);
                mark = new ArrayList<>();
                circlePts(mark, 1.02f, 0.3f, 0.05f, 0f, Mth.TWO_PI, 8);
            }
            case PINTHU -> circlePts(mark, 0.5f, -0.14f, 0.035f, 0f, Mth.TWO_PI, 8);
            case NIKKHAHIT -> circlePts(mark, 0.5f, 1.14f, 0.05f, 0f, Mth.TWO_PI, 10);
            case TAIL -> catmull(mark, new float[][]{last, {last[0] + .04f, -.06f}, {last[0] - .16f, -.18f}, {last[0] - .32f, -.1f}}, 5); // หางตวัด
            case ARCH -> catmull(mark, new float[][]{{.28f, 1.0f}, {.5f, 1.16f}, {.72f, 1.1f}, {.78f, .98f}}, 5);
            default -> { }
        }
        if (!mark.isEmpty()) strokes.add(mark);
        if (L <= 4) { // the five Buddhas carry a subscript foot (เชิงอักขระ)
            List<float[]> foot = new ArrayList<>();
            catmull(foot, new float[][]{{.32f, -.02f}, {.5f, -.16f}, {.74f, -.1f}, {.8f, .01f}}, 5);
            strokes.add(foot);
        }
        return GLYPHS[id] = toArr(strokes);
    }

    /** อุณาโลม: a three-tier spiral, a three-step sawtooth, a lightning spike, three dewdrops of light above it. */
    static float[][][] unalom() {
        if (unalomStrokes != null) return unalomStrokes;
        List<float[]> s = new ArrayList<>();
        int n = 54;
        for (int i = 0; i <= n; i++) { // the spiral winds three times out from its heart
            float u = i / (float) n;
            float a = Mth.HALF_PI - (1f - u) * 6f * Mth.PI;
            float r = 0.012f + 0.15f * u;
            s.add(new float[]{0.5f + r * Mth.cos(a), 0.2f + r * Mth.sin(a)});
        }
        float[][] zig = {{.5f, .35f}, {.63f, .45f}, {.39f, .55f}, {.63f, .65f}, {.39f, .75f}, {.5f, .82f}, {.5f, 1.04f}};
        for (float[] z : zig) s.add(z); // the sawtooth of the worldly path, then the spike of release
        List<List<float[]>> all = new ArrayList<>();
        all.add(s);
        for (int d = 0; d < 3; d++) {
            List<float[]> dot = new ArrayList<>();
            circlePts(dot, 0.5f, 1.13f + d * 0.09f, 0.022f - d * 0.004f, 0f, Mth.TWO_PI, 7);
            all.add(dot);
        }
        return unalomStrokes = toArr(all);
    }

    /** ยอดเศียรองค์พระ: a tiered stupa finial, three diminishing tiers under a needle spire. */
    static float[][][] finial() {
        if (finialStrokes != null) return finialStrokes;
        List<List<float[]>> all = new ArrayList<>();
        float y = 0f, hw = 0.42f;
        for (int t = 0; t < 3; t++) {
            List<float[]> tier = new ArrayList<>();
            float th = 0.2f - t * 0.03f;
            tier.add(new float[]{0.5f - hw, y});
            tier.add(new float[]{0.5f, y + th});
            tier.add(new float[]{0.5f + hw, y});
            all.add(tier);
            y += th * 0.7f;
            hw *= 0.66f;
        }
        List<float[]> spire = new ArrayList<>();
        spire.add(new float[]{0.5f, y});
        spire.add(new float[]{0.5f, y + 0.42f});
        all.add(spire);
        return finialStrokes = toArr(all);
    }

    /**
     * Strokes in the plane (right, up) round {@code c}, revealed up to {@code prog} (0..1) as if being written, with a
     * hot brush tip at the writing point. Calligraphic weight: the first stroke (head loop and torso) starts heavy and
     * thins to a needle at its tail; marks are light. Two-tone: the caller colour as the amber body, a white-gold core.
     * {@code width} is the stroke's average weight.
     */
    static void strokes(VertexConsumer vc, PoseStack.Pose pose, float[][][] st, Vec3 c, Vec3 right, Vec3 up, float size,
                        float prog, float width, int argb, int tipArgb, Vec3 cam) {
        if ((argb >>> 24) < 3 || prog <= 0f) return;
        int total = 0;
        for (float[][] s : st) total += s.length - 1;
        float limit = prog * total;
        int g = 0;
        int core = (argb & 0xFF000000) | 0xFFFFF0;
        int aura = (((argb >>> 24) * 2 / 5) << 24) | 0xD4881E;
        Vec3 tip = null;
        float tipW = width;
        for (int k = 0; k < st.length; k++) {
            float[][] s = st[k];
            int n = s.length - 1;
            Vec3 prev = c.add(right.scale(s[0][0] * size)).add(up.scale(s[0][1] * size));
            for (int j = 1; j <= n; j++, g++) {
                if (g >= limit) break;
                Vec3 p = c.add(right.scale(s[j][0] * size)).add(up.scale(s[j][1] * size));
                float frac = Math.min(1f, limit - g);
                Vec3 end = frac < 1f ? prev.lerp(p, frac) : p;
                float u = j / (float) n;
                float w = k == 0 ? width * (1.78f - 1.56f * (float) Math.pow(u, 1.4)) // an ink well at the head, a needle at the flicked tail
                        : width * 0.55f * (1f - 0.6f * u);
                FxPhysics.beam(vc, pose, prev, end, w * 1.7f, aura, cam);  // molten ember rim
                FxPhysics.beam(vc, pose, prev, end, w, argb, cam);         // temple gold body
                FxPhysics.beam(vc, pose, prev, end, w * 0.36f, core, cam); // incandescent core
                if (j == 1) FxPhysics.billboard(vc, pose, prev, w * 1.6f, core, cam); // the knot where the brush lands
                tip = end;
                tipW = w;
                prev = p;
            }
        }
        if (prog < 1f && tip != null) FxPhysics.billboard(vc, pose, tip, tipW * 3.4f, tipArgb, cam);
    }

    /** The chanting wave: brightness of a glyph at {@code angle} on a ring, a pulse running round and round. */
    static float chant(float angle, float time) {
        return 0.55f + 0.45f * Math.max(0f, Mth.sin(angle * 4f - time / 20f * 3.5f));
    }

    static void glyph(VertexConsumer vc, PoseStack.Pose pose, int id, Vec3 c, Vec3 right, Vec3 up, float size, float prog, int argb, int tipArgb, Vec3 cam) {
        strokes(vc, pose, glyphStrokes(id), c, right, up, size, prog, Math.max(0.006f, size * 0.045f), argb, tipArgb, cam);
    }

    /** A glyph facing the camera. */
    static void glyphFacing(VertexConsumer vc, PoseStack.Pose pose, int id, Vec3 c, float size, float roll, float prog, int argb, int tipArgb, Vec3 cam) {
        Vec3 to = cam.subtract(c);
        if (to.lengthSqr() < 1e-6) return;
        to = to.normalize();
        Vec3 r = to.cross(new Vec3(0, 1, 0));
        r = r.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : r.normalize();
        Vec3 u = r.cross(to).normalize();
        Vec3 rr = r.scale(Mth.cos(roll)).add(u.scale(Mth.sin(roll))), uu = u.scale(Mth.cos(roll)).subtract(r.scale(Mth.sin(roll)));
        glyph(vc, pose, id, c, rr.scale(-1), uu, size, prog, argb, tipArgb, cam);
    }

    /** A line of light: a coloured body with a white-hot core, so script reads in daylight as well as at night. */
    static void line(VertexConsumer vc, PoseStack.Pose pose, Vec3 a, Vec3 b, float w, int argb, Vec3 cam) {
        FxPhysics.beam(vc, pose, a, b, w, argb, cam);
        int al = argb >>> 24;
        if (al < 8) return;
        int r = ((argb >> 16) & 0xFF) + 255 >> 1, g = ((argb >> 8) & 0xFF) + 255 >> 1, bl = (argb & 0xFF) + 255 >> 1;
        FxPhysics.beam(vc, pose, a, b, w * 0.38f, (al << 24) | (r << 16) | (g << 8) | bl, cam);
    }

    // ================================================================== ornaments
    static void arc(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, Vec3 U, Vec3 V, float r, float a0, float sweep, float w, int argb, Vec3 cam) {
        int n = Math.max(4, (int) (Math.abs(sweep) * r * 6f) + 6);
        n = Math.min(n, 96);
        Vec3 prev = c.add(U.scale(r * Mth.cos(a0))).add(V.scale(r * Mth.sin(a0)));
        for (int i = 1; i <= n; i++) {
            float a = a0 + sweep * i / n;
            Vec3 p = c.add(U.scale(r * Mth.cos(a))).add(V.scale(r * Mth.sin(a)));
            line(vc, pose, prev, p, w, argb, cam);
            prev = p;
        }
    }

    private static Vec3 onPlane(Vec3 c, Vec3 U, Vec3 V, float x, float y) {
        return c.add(U.scale(x)).add(V.scale(y));
    }

    /**
     * A yantra in the plane (U, V) with normal N, composed the traditional way: a double outer border chanting the
     * mantra นะมะพะทะ จะภะกะสะ อิกะวิติ with light travelling clockwise, an eight-petal lotus (บัวแปดทิศ) each petal
     * crowned by an unalom spire, and at the heart the bone lines (กระดูกยันต์): a diamond of sixteen cells holding
     * script, with the unalom under a stupa finial at the centre. p = how far it has been inscribed (0..1);
     * fade = overall alpha; lift = how far the script has risen off it (release).
     */
    static void yantra(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, Vec3 U, Vec3 V, Vec3 N, float R, float p, float fade,
                       float lift, int seed, float time, int col, int hot, Vec3 cam) {
        if (fade <= 0.01f) return;
        float w = Math.max(0.018f, R * 0.012f);
        float spin = time * 0.006f;
        FxPhysics.billboard(vc, pose, c.add(N.scale(0.02)), R * 1.25f, FxPhysics.argb(0.07f * fade * Math.min(1f, p * 3f), col), cam);
        // the border: two rings sweeping round, the mantra between them
        float sweep = Mth.TWO_PI * Math.min(1f, p / 0.28f);
        arc(vc, pose, c, U, V, R, spin, sweep, w * 1.3f, FxPhysics.argb(0.95f * fade, hot), cam);
        arc(vc, pose, c, U, V, R * 0.8f, spin + Mth.PI, -sweep, w, FxPhysics.argb(0.85f * fade, col), cam);
        int glyphs = SUTRA.length;
        float gr = R * 0.9f, gs = R * 0.12f;
        for (int i = 0; i < glyphs; i++) {
            float gp = Mth.clamp((p - 0.25f - 0.03f * i) / 0.1f, 0f, 1f);
            if (gp <= 0f) continue;
            float a = spin * 2f - i * Mth.TWO_PI / glyphs; // laid clockwise
            Vec3 radial = U.scale(Mth.cos(a)).add(V.scale(Mth.sin(a)));
            Vec3 tan = U.scale(-Mth.sin(a)).add(V.scale(Mth.cos(a)));
            float lit = chant(-a, time); // the light travels clockwise, syllable to syllable
            Vec3 gc = c.add(radial.scale(gr)).add(N.scale(lift * (0.6f + 0.8f * LiquidFx.rnd(seed, i))));
            glyph(vc, pose, SUTRA[i], gc, tan, radial.scale(-1), gs, gp, FxPhysics.argb(fade * lit, col), FxPhysics.argb(fade, 0xFFFFFF), cam);
        }
        // the eight-petal lotus, each petal crowned with an unalom
        for (int i = 0; i < 8; i++) {
            float pp = Mth.clamp((p - 0.2f - 0.03f * i) / 0.14f, 0f, 1f);
            if (pp <= 0f) continue;
            float a = -spin + i * Mth.TWO_PI / 8, hw = Mth.PI / 8 * 0.95f;
            float baseR = R * 0.62f, tipR = R * (0.62f + 0.16f * LiquidFx.easeOutBack(pp));
            Vec3 b0 = onPlane(c, U, V, baseR * Mth.cos(a - hw), baseR * Mth.sin(a - hw)), b1 = onPlane(c, U, V, baseR * Mth.cos(a + hw), baseR * Mth.sin(a + hw));
            Vec3 tip = onPlane(c, U, V, tipR * Mth.cos(a), tipR * Mth.sin(a));
            Vec3 k0 = onPlane(c, U, V, R * 0.74f * Mth.cos(a - hw * 0.9f), R * 0.74f * Mth.sin(a - hw * 0.9f));
            Vec3 k1 = onPlane(c, U, V, R * 0.74f * Mth.cos(a + hw * 0.9f), R * 0.74f * Mth.sin(a + hw * 0.9f));
            int pa = FxPhysics.argb(0.8f * fade * pp, col);
            Vec3 q0 = b0, q1 = b1;
            for (int k = 1; k <= 6; k++) {
                float s = k / 6f;
                Vec3 n0 = LiquidFx.bezier(b0, k0, tip, s), n1 = LiquidFx.bezier(b1, k1, tip, s);
                line(vc, pose, q0, n0, w * 0.85f, pa, cam);
                line(vc, pose, q1, n1, w * 0.85f, pa, cam);
                q0 = n0;
                q1 = n1;
            }
            Vec3 radial = U.scale(Mth.cos(a)).add(V.scale(Mth.sin(a))), tan = U.scale(-Mth.sin(a)).add(V.scale(Mth.cos(a)));
            float up = Mth.clamp((pp - 0.5f) * 2f, 0f, 1f);
            strokes(vc, pose, unalom(), tip.add(radial.scale(R * 0.06f)).add(N.scale(lift * 0.4f)), tan, radial, R * 0.1f, up, w * 0.8f,
                    FxPhysics.argb(fade, hot), FxPhysics.argb(fade, 0xFFFFFF), cam);
        }
        arc(vc, pose, c, U, V, R * 0.62f, -spin, Mth.TWO_PI * Mth.clamp((p - 0.25f) / 0.2f, 0f, 1f), w, FxPhysics.argb(0.8f * fade, col), cam);
        // the bone lines: a diamond of sixteen cells
        float pg = Mth.clamp((p - 0.4f) / 0.25f, 0f, 1f);
        if (pg <= 0f) return;
        float s2 = Mth.SQRT_OF_TWO / 2f;
        Vec3 D1 = U.scale(s2).add(V.scale(s2)), D2 = V.scale(s2).subtract(U.scale(s2)); // the diamond's axes
        float h = R * 0.4f;
        int ga = FxPhysics.argb(0.85f * fade, col);
        for (int k = 0; k <= 4; k++) {
            float x = -h + h * k / 2f;
            float len = h * pg;
            line(vc, pose, c.add(D1.scale(x)).subtract(D2.scale(len)), c.add(D1.scale(x)).add(D2.scale(len)), w * (k % 4 == 0 ? 1.2f : 0.8f), ga, cam);
            line(vc, pose, c.add(D2.scale(x)).subtract(D1.scale(len)), c.add(D2.scale(x)).add(D1.scale(len)), w * (k % 4 == 0 ? 1.2f : 0.8f), ga, cam);
        }
        for (int k = 0; k < 16; k++) {
            int ix = k % 4, iy = k / 4;
            if ((ix == 1 || ix == 2) && (iy == 1 || iy == 2)) continue; // the heart is kept for the unalom
            float cp = Mth.clamp((p - 0.55f - 0.015f * k) / 0.1f, 0f, 1f);
            if (cp <= 0f) continue;
            Vec3 cc = c.add(D1.scale(-h + h * (2 * ix + 1) / 4f)).add(D2.scale(-h + h * (2 * iy + 1) / 4f)).add(N.scale(lift * 0.5f));
            glyph(vc, pose, seed + 40 + k, cc, U, V, h * 0.32f, cp, FxPhysics.argb(0.9f * fade, col), FxPhysics.argb(fade, 0xFFFFFF), cam);
        }
        float hc = Mth.clamp((p - 0.7f) / 0.2f, 0f, 1f);
        if (hc > 0f) { // the master: นะ ปถมัง within the unalom, the stupa finial over it
            strokes(vc, pose, unalom(), c.subtract(V.scale(h * 0.1f)), U, V, h * 0.62f, hc, w, FxPhysics.argb(fade, hot), FxPhysics.argb(fade, 0xFFFFFF), cam);
            strokes(vc, pose, finial(), c.add(V.scale(h * 0.42f)), U, V, h * 0.36f, hc, w * 0.8f, FxPhysics.argb(fade, hot), FxPhysics.argb(fade, 0xFFFFFF), cam);
            glyph(vc, pose, NA_PATHAMANG, c.subtract(V.scale(h * 0.32f)), U, V, h * 0.22f, hc, FxPhysics.argb(fade, col), FxPhysics.argb(fade, 0xFFFFFF), cam);
        }
    }

    /** A kranok (กนก) flame: a tapering tongue that curls into a spiral at its tip, with flame barbs along its back. */
    static void kranok(VertexConsumer vc, PoseStack.Pose pose, Vec3 base, Vec3 dir, Vec3 side, float len, float curl, float w,
                       float alpha, int col, int hot, Vec3 cam) {
        if (alpha <= 0.01f || len < 0.02f) return;
        int n = 18;
        Vec3[] pts = new Vec3[n + 1];
        pts[0] = base;
        float step = len / n;
        for (int i = 1; i <= n; i++) {
            float u = i / (float) n;
            float ang = curl * (float) Math.pow(u, 2.3) * 4.4f;
            Vec3 d = dir.scale(Mth.cos(ang)).add(side.scale(Mth.sin(ang)));
            pts[i] = pts[i - 1].add(d.scale(step * (1f - 0.45f * u)));
        }
        for (int i = 0; i < n; i++) {
            float u = i / (float) n;
            int c = u < 0.35f ? hot : col;
            line(vc, pose, pts[i], pts[i + 1], w * (float) Math.pow(1f - u, 0.7) + 0.004f, FxPhysics.argb(alpha * (1f - 0.4f * u), c), cam);
        }
        for (int b = 0; b < 3; b++) { // barbs flicking off the outer edge
            int i = 4 + b * 4;
            Vec3 t = pts[i + 1].subtract(pts[i]).normalize();
            Vec3 out = t.cross(dir.cross(side)).normalize().scale(-Math.signum(curl == 0 ? 1 : curl));
            Vec3 bt = pts[i].add(out.scale(len * 0.16f * (1f - i / (float) n))).add(t.scale(len * 0.08f));
            line(vc, pose, pts[i], bt, w * 0.45f * (1f - i / (float) n), FxPhysics.argb(alpha * 0.8f, col), cam);
        }
        FxPhysics.billboard(vc, pose, base, w * 4f, FxPhysics.argb(alpha * 0.25f, hot), cam);
    }

    /** Smooth 1D value noise in [-1, 1]. */
    static float noise(float x, int seed) {
        int i = Mth.floor(x);
        float f = x - i;
        f = f * f * (3f - 2f * f);
        return Mth.lerp(f, LiquidFx.rnd(seed, i), LiquidFx.rnd(seed, i + 1)) * 2f - 1f;
    }

    // ================================================================== spells
    private static float spellT(Spell s, long now, float pt) {
        return (now - s.start - s.delay + pt) / s.ticks;
    }

    private static void drawSpell(VertexConsumer vc, PoseStack.Pose pose, Spell s, float t, float time, Vec3 cam, Minecraft mc, float pt) {
        if (t < 0f || t > 1f) return;
        Entity ent = s.entity >= 0 ? mc.level.getEntity(s.entity) : null;
        Vec3 c = ent != null ? ent.getPosition(pt) : s.at;
        float fadeIn = Math.min(1f, t * 8f);
        float fadeOut = 1f - Mth.clamp((t - 0.8f) / 0.2f, 0f, 1f);
        switch (s.type) {
            case YANTRA -> {
                float p = LiquidFx.easeOut(Math.min(1f, t / 0.55f));
                float lift = Math.max(0f, t - 0.72f) * 3f;
                yantra(vc, pose, c.add(0, 0.06, 0), new Vec3(1, 0, 0), new Vec3(0, 0, 1), new Vec3(0, 1, 0), s.size, p, fadeIn * fadeOut, lift,
                        s.seed, time, s.col, s.hot, cam);
            }
            case WALL -> {
                Vec3 f = s.dir;
                Vec3 U = f.cross(new Vec3(0, 1, 0)).normalize(), V = new Vec3(0, 1, 0);
                float p = LiquidFx.easeOut(Math.min(1f, t / 0.5f));
                yantra(vc, pose, c, U, V, f.scale(-1), s.size * (1f + 0.15f * Math.max(0f, t - 0.75f) * 4f), p, fadeIn * fadeOut,
                        Math.max(0f, t - 0.75f) * 2f, s.seed, time, s.col, s.hot, cam);
            }
            case BAND -> {
                if (ent == mc.player && mc.options.getCameraType().isFirstPerson()) return;
                float h = ent != null ? ent.getBbHeight() : 1.6f;
                float y;
                float r = s.size;
                if (s.dir.y > 0) y = h * (0.05f + 0.95f * LiquidFx.easeOut(t));             // rising up the body
                else if (s.dir.y < 0) y = h * (1f - 0.95f * LiquidFx.easeOut(t));          // settling down it
                else y = h * 0.55f;
                if (s.dir.z < 0) r *= 1f - 0.45f * LiquidFx.easeOut(t);                     // binding tight
                int n = Math.max(6, (int) (r * 11f));
                float spin = time * 0.05f * (s.seed % 2 == 0 ? 1 : -1);
                float gs = 0.22f + 0.06f * r;
                float a0 = fadeIn * fadeOut;
                arc(vc, pose, c.add(0, y - gs * 0.62, 0), new Vec3(1, 0, 0), new Vec3(0, 0, 1), r, spin, Mth.TWO_PI, 0.012f, FxPhysics.argb(0.7f * a0, s.hot), cam);
                arc(vc, pose, c.add(0, y + gs * 0.62, 0), new Vec3(1, 0, 0), new Vec3(0, 0, 1), r, -spin, Mth.TWO_PI, 0.012f, FxPhysics.argb(0.7f * a0, s.hot), cam);
                for (int i = 0; i < n; i++) {
                    float a = spin + i * Mth.TWO_PI / n;
                    Vec3 rad = new Vec3(Mth.cos(a), 0, Mth.sin(a)), tan = new Vec3(-Mth.sin(a), 0, Mth.cos(a));
                    float gp = Mth.clamp(t * 4f - i * 0.06f, 0f, 1f);
                    float chant = chant(a, time);
                    glyph(vc, pose, s.seed + i, c.add(rad.scale(r)).add(0, y, 0), tan.scale(-1), new Vec3(0, 1, 0), gs, gp,
                            FxPhysics.argb(a0 * chant, s.col), FxPhysics.argb(a0, 0xFFFFFF), cam);
                }
            }
            case COLUMN -> {
                float H = (float) s.dir.y;
                int n = 26;
                float a0 = fadeIn * fadeOut;
                for (int i = 0; i < n; i++) {
                    float yy = ((i / (float) n) + time * 0.012f) % 1f;
                    float a = i * 2.4f + time * 0.03f;
                    float r = s.size * (1f + 0.25f * Mth.sin(time * 0.05f + i));
                    Vec3 rad = new Vec3(Mth.cos(a), 0, Mth.sin(a)), tan = new Vec3(-Mth.sin(a), 0, Mth.cos(a));
                    float al = a0 * Mth.sin(Mth.PI * yy);
                    glyph(vc, pose, s.seed + i, c.add(rad.scale(r)).add(0, yy * H, 0), tan.scale(-1), new Vec3(0, 1, 0), 0.32f, 1f,
                            FxPhysics.argb(al, s.col), 0, cam);
                }
            }
            case KRANOK -> {
                float grow = LiquidFx.easeOutBack(Math.min(1f, t / 0.25f));
                float a0 = (1f - Mth.clamp((t - 0.45f) / 0.55f, 0f, 1f));
                int n = 10;
                FxPhysics.billboard(vc, pose, c.add(0, 0.5 * s.size, 0), s.size * 1.6f, FxPhysics.argb(0.25f * a0, s.hot), cam);
                for (int i = 0; i < n; i++) {
                    float a = i * Mth.TWO_PI / n + 0.3f * LiquidFx.rnd(s.seed, i);
                    Vec3 rad = new Vec3(Mth.cos(a), 0, Mth.sin(a));
                    Vec3 dir = new Vec3(0, 1, 0).scale(0.9).add(rad.scale(0.35)).normalize();
                    float len = s.size * (1.1f + 0.5f * LiquidFx.rnd(s.seed, i + 20)) * grow * (1f + 0.07f * Mth.sin(time * 0.7f + i));
                    float curl = (i % 2 == 0 ? 1f : 0.7f);
                    kranok(vc, pose, c.add(rad.scale(0.25 * s.size)), dir, rad, len, curl, 0.05f * s.size + 0.02f, a0, s.col, s.hot, cam);
                }
                arc(vc, pose, c.add(0, 0.05, 0), new Vec3(1, 0, 0), new Vec3(0, 0, 1), s.size * (0.3f + 1.2f * LiquidFx.easeOut(t)), 0, Mth.TWO_PI,
                        0.03f, FxPhysics.argb(0.6f * (1f - t), s.hot), cam);
            }
            case THREAD -> { // sai sin: a sacred thread drawn taut between two bodies, humming, then it snaps
                Entity to = mc.level.getEntity((int) s.dir.x);
                if (to == null) return;
                Vec3 a = s.at, b = to.getPosition(pt).add(0, to.getBbHeight() * 0.55, 0);
                float tension = LiquidFx.easeOut(Math.min(1f, t / 0.35f));
                float snap = Mth.clamp((t - 0.82f) / 0.18f, 0f, 1f);
                float dist = (float) a.distanceTo(b);
                Vec3 d = b.subtract(a);
                Vec3 side = d.cross(new Vec3(0, 1, 0));
                side = side.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : side.normalize();
                int n = 28;
                Vec3 prev = a;
                float reach = Math.min(1f, t / 0.15f);
                for (int i = 1; i <= n; i++) {
                    float u = i / (float) n;
                    if (u > reach) break;
                    boolean cut = snap > 0f && Math.abs(u - 0.5f) < snap * 0.5f;
                    float sag = dist * 0.18f * (1f - tension) * 4f * u * (1f - u);
                    float hum = 0.025f * tension * (1f - snap) * Mth.sin(time * 1.3f + u * 14f) * Mth.sin(Mth.PI * u);
                    Vec3 p = a.add(d.scale(u)).add(0, -sag, 0).add(side.scale(hum));
                    if (snap > 0f) p = p.add(0, -0.4 * snap * snap * Math.sin(Mth.PI * u), 0);
                    if (!cut) line(vc, pose, prev, p, 0.012f, FxPhysics.argb(0.9f * fadeIn * (1f - snap), s.col), cam);
                    if (i % 5 == 0 && !cut) FxPhysics.billboard(vc, pose, p, 0.045f, FxPhysics.argb(0.8f * (1f - snap), s.hot), cam); // knots
                    prev = p;
                }
            }
            case CHAINS -> { // four Lek Lai chains burst from the ground and bind the body, then sink into it
                float h = ent != null ? ent.getBbHeight() : 1.8f;
                Vec3 torso = c.add(0, h * 0.6, 0);
                float shoot = LiquidFx.easeOut(Math.min(1f, t / 0.25f));
                float absorb = Mth.clamp((t - 0.62f) / 0.38f, 0f, 1f);
                for (int k = 0; k < 4; k++) {
                    Vec3 d = new Vec3(Mth.cos(k * Mth.HALF_PI), 0, Mth.sin(k * Mth.HALF_PI));
                    Vec3 ground = s.at.add(d.scale(4.2));
                    Vec3 ctrl = ground.lerp(torso, 0.45).add(0, 1.8, 0);
                    Vec3 prev = null;
                    int n = 22;
                    for (int i = 0; i <= n; i++) {
                        float u = absorb + (1f - absorb) * i / n;         // the tail reels in toward the body
                        if (i / (float) n > shoot) break;
                        float hum = 0.05f * (1f - absorb) * Mth.sin(time * 1.7f + u * 22f + k) * Mth.sin(Mth.PI * u);
                        Vec3 p = LiquidFx.bezier(ground, ctrl, torso, u).add(d.cross(new Vec3(0, 1, 0)).scale(hum));
                        if (prev != null) line(vc, pose, prev, p, 0.055f, FxPhysics.argb(0.95f * (1f - absorb * 0.5f), s.col), cam);
                        if (i % 2 == 0) FxPhysics.billboard(vc, pose, p, 0.07f, FxPhysics.argb(0.7f, s.hot), cam); // links catching light
                        prev = p;
                    }
                    if (absorb == 0f) FxPhysics.billboard(vc, pose, ground.add(0, 0.1, 0), 0.6f, FxPhysics.argb(0.4f, s.hot), cam);
                }
                FxPhysics.billboard(vc, pose, torso, 0.5f + 0.6f * absorb, FxPhysics.argb(0.35f * absorb, s.hot), cam);
            }
            case WARDS -> { // four Khom pillars round the locked target, script climbing them, threads binding it
                float rise = LiquidFx.easeOut(Math.min(1f, t / 0.3f));
                float a0 = fadeIn * (1f - Mth.clamp((t - 0.88f) / 0.12f, 0f, 1f));
                Vec3 heart = c.add(0, 1.0, 0);
                for (int k = 0; k < 4; k++) {
                    float ang = Mth.PI / 4 + k * Mth.HALF_PI;
                    Vec3 d = new Vec3(Mth.cos(ang), 0, Mth.sin(ang));
                    Vec3 foot = c.add(d.scale(s.size));
                    float H = 3.2f * rise;
                    Vec3 side = new Vec3(-d.z, 0, d.x);
                    line(vc, pose, foot.add(side.scale(0.22)), foot.add(side.scale(0.22)).add(0, H, 0), 0.03f, FxPhysics.argb(0.9f * a0, s.col), cam);
                    line(vc, pose, foot.subtract(side.scale(0.22)), foot.subtract(side.scale(0.22)).add(0, H, 0), 0.03f, FxPhysics.argb(0.9f * a0, s.col), cam);
                    for (int g = 0; g < 4; g++) {
                        float gp = Mth.clamp(t * 5f - g * 0.35f - k * 0.1f, 0f, 1f);
                        if (0.4f + g * 0.75f > H) continue;
                        glyph(vc, pose, s.seed + k * 5 + g, foot.add(0, 0.4 + g * 0.75, 0).add(d.scale(0.02)), side.scale(-1), new Vec3(0, 1, 0), 0.34f, gp,
                                FxPhysics.argb(a0, s.hot), FxPhysics.argb(a0, 0xFFFFFF), cam);
                    }
                    Vec3 top = foot.add(0, H, 0);
                    FxPhysics.billboard(vc, pose, top, 0.35f, FxPhysics.argb(0.6f * a0, s.hot), cam);
                    Vec3 prev = top; // the binding thread, humming taut to the target
                    for (int i = 1; i <= 12; i++) {
                        float u = i / 12f;
                        Vec3 p = top.lerp(heart, u).add(0, -0.3 * Mth.sin(Mth.PI * u) * (1f - rise) + 0.03 * Mth.sin(time * 1.5f + u * 15f + k), 0);
                        line(vc, pose, prev, p, 0.012f, FxPhysics.argb(0.85f * a0, 0xFFF4E0), cam);
                        prev = p;
                    }
                }
                arc(vc, pose, c.add(0, 0.05, 0), new Vec3(1, 0, 0), new Vec3(0, 0, 1), s.size, time * 0.01f, Mth.TWO_PI * rise, 0.03f, FxPhysics.argb(0.8f * a0, s.col), cam);
            }
            case VORTEX -> { // the metal of the four weapons spirals in, faster and faster, into the right fist
                if (!(ent instanceof net.minecraft.world.entity.LivingEntity le)) return;
                Vec3 hand = LiquidFx.handOf(le, pt);
                Vec3 body = le.getPosition(pt).add(0, 1.1, 0);
                for (int k = 0; k < 4; k++) {
                    Vec3 prev = null;
                    for (int i = 0; i <= 16; i++) {
                        float tt = t - i * 0.012f;                         // a short trail behind the head of each stream
                        if (tt < 0f) break;
                        float ang = k * Mth.HALF_PI + tt * tt * 26f;      // accelerating
                        float rad = 2.6f * (1f - (float) Math.pow(tt, 1.4)) + 0.05f;
                        Vec3 p = body.add(Mth.cos(ang) * rad, 0.6 * Mth.sin(ang * 0.5f) * (1f - tt), Mth.sin(ang) * rad).lerp(hand, tt * tt);
                        if (prev != null) line(vc, pose, prev, p, 0.05f * (1f - i / 17f), FxPhysics.argb(0.9f * (1f - i / 17f), i < 3 ? s.hot : s.col), cam);
                        else FxPhysics.billboard(vc, pose, p, 0.18f, FxPhysics.argb(0.8f, s.hot), cam);
                        prev = p;
                    }
                }
                FxPhysics.billboard(vc, pose, hand, 0.3f + 0.9f * t * t, FxPhysics.argb(0.4f * t, s.hot), cam);
            }
            case CONE -> { // a cone of compressed air along the punch: refracting wire rings racing ahead
                Vec3 ax = s.dir;
                Vec3 sd = ax.cross(new Vec3(0, 1, 0));
                sd = sd.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : sd.normalize();
                Vec3 up = sd.cross(ax).normalize();
                float u = LiquidFx.easeOut(t), a0 = 1f - t;
                float len = s.size * (0.4f + 0.6f * u);
                for (int k = 0; k < 12; k++) { // the generators
                    float ang = k * Mth.TWO_PI / 12 + t * 2f;
                    Vec3 rim = c.add(ax.scale(len)).add(sd.scale(Mth.cos(ang) * len * 0.22f)).add(up.scale(Mth.sin(ang) * len * 0.22f));
                    line(vc, pose, c, rim, 0.012f, FxPhysics.argb(0.4f * a0, s.hot), cam);
                }
                for (int k = 1; k <= 3; k++) {
                    float d = len * k / 3f;
                    arc(vc, pose, c.add(ax.scale(d)), sd, up, d * 0.22f, 0, Mth.TWO_PI, 0.02f, FxPhysics.argb((k == 3 ? 0.8f : 0.45f) * a0, k == 3 ? s.col : s.hot), cam);
                }
            }
            case DISC -> { // the reaping vortex: three crescents counter-rotating, spiralling in toward the reaper
                float a0 = fadeIn * (1f - t);
                float rad = s.size * (1f - 0.65f * LiquidFx.easeOut(t));
                for (int b = 0; b < 3; b++) {
                    float dirn = b % 2 == 0 ? 1f : -1f;
                    float a = b * Mth.TWO_PI / 3 + dirn * t * 9f;
                    for (int k = 0; k < 5; k++) { // the blade: nested arcs, thick at its heart
                        float rr = rad * (0.78f + 0.06f * k);
                        float span = 2.0f * (1f - Math.abs(k - 2) * 0.18f);
                        arc(vc, pose, c, new Vec3(1, 0, 0), new Vec3(0, 0, 1), rr, a - span / 2, span, 0.02f + (k == 4 ? 0.02f : 0f),
                                FxPhysics.argb(a0 * (k == 4 ? 0.95f : 0.4f), k == 4 ? s.hot : s.col), cam);
                    }
                }
                arc(vc, pose, c, new Vec3(1, 0, 0), new Vec3(0, 0, 1), rad * 0.4f, -t * 6f, Mth.TWO_PI, 0.015f, FxPhysics.argb(0.4f * a0, s.hot), cam);
            }
            case BELL -> { // the counter: a bell of living mercury swirling round the body (bands, not a shell)
                if (ent == null || ent == mc.player && mc.options.getCameraType().isFirstPerson()) return;
                float h = ent.getBbHeight() + 0.35f;
                float a0 = fadeIn * fadeOut;
                for (int k = 0; k < 10; k++) { // spiral meridians
                    Vec3 prev = null;
                    for (int i = 0; i <= 10; i++) {
                        float y = i / 10f;
                        float r = 0.32f + 0.5f * (1f - y) * (1f - y) + 0.08f;
                        float ang = k * Mth.TWO_PI / 10 + y * 1.6f + time * 0.09f;
                        Vec3 p = c.add(Mth.cos(ang) * r, y * h, Mth.sin(ang) * r);
                        if (prev != null) line(vc, pose, prev, p, 0.012f, FxPhysics.argb(0.4f * a0, s.col), cam);
                        prev = p;
                    }
                }
                for (int k = 0; k < 4; k++) { // rippling latitude bands
                    float y = (k + 0.5f) / 4f + 0.03f * Mth.sin(time * 0.3f + k);
                    float r = 0.32f + 0.5f * (1f - y) * (1f - y) + 0.08f;
                    arc(vc, pose, c.add(0, y * h, 0), new Vec3(1, 0, 0), new Vec3(0, 0, 1), r, time * 0.05f * (k % 2 == 0 ? 1 : -1), Mth.TWO_PI, 0.014f,
                            FxPhysics.argb(0.55f * a0, s.col), cam);
                }
                arc(vc, pose, c.add(0, 0.05, 0), new Vec3(1, 0, 0), new Vec3(0, 0, 1), 0.9f, 0, Mth.TWO_PI, 0.03f, FxPhysics.argb(0.85f * a0, s.hot), cam);
            }
            case RINGS -> { // radial shock rings: three, racing out one after another
                Vec3 ax = s.dir.lengthSqr() < 1e-4 ? new Vec3(0, 1, 0) : s.dir;
                Vec3 U2 = ax.cross(new Vec3(0, 1, 0));
                if (U2.lengthSqr() < 1e-4) U2 = new Vec3(1, 0, 0);
                U2 = U2.normalize();
                Vec3 V2 = ax.cross(U2).normalize();
                if (Math.abs(ax.y) > 0.9) { U2 = new Vec3(1, 0, 0); V2 = new Vec3(0, 0, 1); }
                for (int k = 0; k < 3; k++) {
                    float u = Mth.clamp((t - k * 0.12f) / 0.7f, 0f, 1f);
                    if (u <= 0f || u >= 1f) continue;
                    float r = s.size * LiquidFx.easeOut(u);
                    arc(vc, pose, c, U2, V2, r, 0, Mth.TWO_PI, 0.06f * (1f - u) + 0.01f, FxPhysics.argb(0.9f * (1f - u), k == 0 ? s.hot : s.col), cam);
                }
            }
            case CRUCIBLE -> { // Skill 3 charging: molten globules fall upward into the weapon, three yantra rings interlock above
                if (!(ent instanceof net.minecraft.world.entity.LivingEntity le)) return;
                Vec3 hand = LiquidFx.handOf(le, pt);
                Vec3 base = le.getPosition(pt);
                for (int i = 0; i < 22; i++) {
                    float st = LiquidFx.rnd(s.seed, i);
                    float u = (t * 2.2f + st) % 1f;
                    float a = LiquidFx.rnd(s.seed, i + 40) * Mth.TWO_PI, rr = 1.2f + 2f * LiquidFx.rnd(s.seed, i + 80);
                    Vec3 from = base.add(Mth.cos(a) * rr, 0.05, Mth.sin(a) * rr);
                    Vec3 p = from.lerp(hand, u * u); // accelerating up, a reversed fall
                    FxPhysics.billboard(vc, pose, p, 0.07f + 0.05f * u, FxPhysics.argb(0.9f * fadeIn, u > 0.7f ? s.hot : s.col), cam);
                    line(vc, pose, from.lerp(hand, Math.max(0f, u - 0.08f) * Math.max(0f, u - 0.08f)), p, 0.02f, FxPhysics.argb(0.4f * fadeIn, s.col), cam);
                }
                Vec3 crown = base.add(0, le.getBbHeight() + 1.4, 0);
                for (int k = 0; k < 3; k++) {
                    Vec3 ax = rot(new Vec3(0, 1, 0), new Vec3(Mth.cos(k * 2.1f), 0, Mth.sin(k * 2.1f)), 0.6f);
                    Vec3 U2 = ax.cross(new Vec3(0, 0, 1)).normalize(), V2 = ax.cross(U2).normalize();
                    float spin = time * 0.06f * (k == 1 ? -1 : 1);
                    float rr = 0.9f + 0.25f * k;
                    arc(vc, pose, crown, U2, V2, rr, spin, Mth.TWO_PI * Math.min(1f, t * 3f), 0.025f, FxPhysics.argb(0.9f * fadeIn, s.hot), cam);
                    for (int g = 0; g < 6; g++) {
                        float a = spin + g * Mth.TWO_PI / 6;
                        Vec3 rad = U2.scale(Mth.cos(a)).add(V2.scale(Mth.sin(a))), tan = U2.scale(-Mth.sin(a)).add(V2.scale(Mth.cos(a)));
                        glyph(vc, pose, SUTRA[(g + k * 4) % SUTRA.length], crown.add(rad.scale(rr)), tan, ax, 0.22f, Math.min(1f, t * 4f),
                                FxPhysics.argb(chant(a, time) * fadeIn, s.col), FxPhysics.argb(fadeIn, 0xFFFFFF), cam);
                    }
                }
            }
            case CYLINDER -> { // the Great Slayer flies down a turning tunnel of scripture
                if (!(ent instanceof net.minecraft.world.entity.LivingEntity le)) return;
                Vec3 from = LiquidFx.handOf(le, pt), to = s.at;
                Vec3 ax = to.subtract(from);
                double L = ax.length();
                if (L < 0.5) return;
                ax = ax.scale(1 / L);
                Vec3 U2 = ax.cross(new Vec3(0, 1, 0));
                U2 = U2.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : U2.normalize();
                Vec3 V2 = U2.cross(ax).normalize();
                float a0 = fadeIn * fadeOut;
                int rings = (int) Math.min(14, L / 0.7);
                for (int k = 0; k <= rings; k++) {
                    float d = (float) (k * L / Math.max(1, rings));
                    float rr = 1.1f - 0.4f * k / Math.max(1, rings);
                    float spin = time * 0.35f * (k % 2 == 0 ? 1 : -1) + k * 0.4f;
                    Vec3 ctr = from.add(ax.scale(d));
                    for (int g = 0; g < 7; g++) {
                        float a = spin + g * Mth.TWO_PI / 7;
                        Vec3 rad = U2.scale(Mth.cos(a)).add(V2.scale(Mth.sin(a))), tan = U2.scale(-Mth.sin(a)).add(V2.scale(Mth.cos(a)));
                        glyph(vc, pose, SUTRA[(g + k) % SUTRA.length], ctr.add(rad.scale(rr)), tan, ax, 0.3f, 1f,
                                FxPhysics.argb(a0 * chant(a + k, time), s.col), 0, cam);
                    }
                }
                if (FxPhysics.ink) return;
                if ((int) (time) % 2 == 0) { // smoke and gold leaf left hanging in the tunnel
                    Vec3 p = from.add(ax.scale(L * LiquidFx.rnd((int) time, 3)));
                    mote(M_ASH, p, new Vec3(0, 0.02, 0), 0.25f, 30, SMOKE, (int) time);
                    mote(M_LEAF, p.add(0, 0.5, 0), new Vec3(0, -0.01, 0), 0.035f, 34, 0xFFD700, (int) time + 1);
                }
            }
            case LOTUS -> { // a golden lotus mandala unfurling under the feet: three layers of petals opening upward
                float open = LiquidFx.easeOut(Math.min(1f, t / 0.4f));
                float a0 = fadeIn * fadeOut;
                Vec3 g = c.add(0, 0.05, 0);
                int[] counts = {8, 12, 16};
                for (int l = 0; l < 3; l++) {
                    float r0 = 0.25f + 0.32f * l, r1 = r0 + 0.5f;
                    float lift = (0.55f - 0.15f * l) * open;
                    for (int i = 0; i < counts[l]; i++) {
                        float a = i * Mth.TWO_PI / counts[l] + l * 0.2f + time * 0.004f * (l % 2 == 0 ? 1 : -1);
                        float hw = Mth.PI / counts[l] * 0.9f;
                        Vec3 b0 = g.add(Mth.cos(a - hw) * r0, 0, Mth.sin(a - hw) * r0), b1 = g.add(Mth.cos(a + hw) * r0, 0, Mth.sin(a + hw) * r0);
                        Vec3 tip = g.add(Mth.cos(a) * (r0 + (r1 - r0) * open), lift, Mth.sin(a) * (r0 + (r1 - r0) * open));
                        Vec3 mid = g.add(Mth.cos(a) * (r0 + 0.3f), lift * 0.3f, Mth.sin(a) * (r0 + 0.3f));
                        int pc = FxPhysics.argb(a0 * (0.9f - 0.2f * l), l == 0 ? s.hot : s.col);
                        Vec3 q0 = b0, q1 = b1;
                        for (int k = 1; k <= 5; k++) {
                            float u = k / 5f;
                            Vec3 n0 = LiquidFx.bezier(b0, mid.add(Mth.cos(a - hw) * 0.1, 0, Mth.sin(a - hw) * 0.1), tip, u);
                            Vec3 n1 = LiquidFx.bezier(b1, mid.add(Mth.cos(a + hw) * 0.1, 0, Mth.sin(a + hw) * 0.1), tip, u);
                            line(vc, pose, q0, n0, 0.014f, pc, cam);
                            line(vc, pose, q1, n1, 0.014f, pc, cam);
                            q0 = n0;
                            q1 = n1;
                        }
                    }
                }
                FxPhysics.billboard(vc, pose, g.add(0, 0.4, 0), 1.6f, FxPhysics.argb(0.15f * a0, s.col), cam);
            }
            case TALISMAN -> { // four parchment talismans whip up from the ground and bind the limbs, threads twined through them
                if (ent == null) return;
                float h = ent.getBbHeight();
                float whip = LiquidFx.easeOut(Math.min(1f, t / 0.3f));
                float a0 = fadeIn * fadeOut;
                for (int k = 0; k < 4; k++) {
                    float a = k * Mth.HALF_PI + 0.4f;
                    Vec3 root = c.add(Mth.cos(a) * 1.8, 0.02, Mth.sin(a) * 1.8);
                    float y = h * (k < 2 ? 0.3f : 0.75f); // legs, then arms
                    int n = 14;
                    Vec3 pa = null, pb = null;
                    for (int i = 0; i <= n; i++) {
                        float u = i / (float) n;
                        if (u > whip) break;
                        float wrapA = a + Mth.PI + u * u * 5f;                  // it coils round the limb at its end
                        float wr = Mth.lerp(u * u, 1.8f, 0.32f);
                        Vec3 p = c
                                .add(root.subtract(c).scale(1 - u)).add(Mth.cos(wrapA) * 0.32 * u, y * u + 0.25 * Mth.sin(Mth.PI * u), Mth.sin(wrapA) * 0.32 * u);
                        Vec3 wv = new Vec3(0, 0.09, 0);
                        if (FxPhysics.ink && pa != null) { // the parchment itself
                            LiquidFx.tint = FxPhysics.argb(0.75f * a0, PARCHMENT);
                            LiquidFx.vertex(vc, pose, pa, wv, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                            LiquidFx.vertex(vc, pose, pa.add(wv), wv, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                            LiquidFx.vertex(vc, pose, p.add(wv), wv, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                            LiquidFx.vertex(vc, pose, p, wv, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                            LiquidFx.tint = 0xFFFFFFFF;
                        }
                        if (!FxPhysics.ink && pb != null) { // the thread twined through it, and the script on it
                            Vec3 tw = p.add(0, 0.045 + 0.06 * Mth.sin(u * 20f + time * 0.4f), 0);
                            line(vc, pose, pb, tw, 0.01f, FxPhysics.argb(0.9f * a0, s.hot), cam);
                            pb = tw;
                            if (i % 4 == 2) glyph(vc, pose, SUTRA[(i + k * 3) % SUTRA.length], p.add(0, 0.045, 0), p.subtract(pa).normalize(), new Vec3(0, 1, 0),
                                    0.08f, 1f, FxPhysics.argb(a0, s.col), 0, cam);
                        } else if (pb == null) pb = p;
                        pa = p;
                    }
                }
                if (!FxPhysics.ink) FxPhysics.billboard(vc, pose, c.add(0, h * 0.5, 0), 1.2f * (1f - t), FxPhysics.argb(0.25f * (1f - t), s.hot), cam); // its aura snuffed
            }
            case WRAP -> { // the burial shroud billows up round what the domain takes, then folds into the seam
                if (ent == null) return;
                float h = ent.getBbHeight();
                float rise = LiquidFx.easeOut(Mth.clamp(t * 22f / 6f, 0f, 1f)); // six ticks to wrap
                float fold = Mth.clamp((t - 0.55f) / 0.45f, 0f, 1f);
                Vec3 into = s.dir.scale(1.2 * fold * fold);
                int K = 8, M = 8;
                for (int k = 0; k < K; k++) {
                    Vec3[] A = new Vec3[M + 1], B = new Vec3[M + 1];
                    for (int j = 0; j <= M; j++) {
                        float u = j / (float) M;
                        float a = k * Mth.TWO_PI / K + u * 1.2f + time * 0.05f;
                        float r = (0.9f - 0.45f * rise) * (1f - 0.2f * u) * (1f - 0.8f * fold) + 0.05f * Mth.sin(time * 0.4f + u * 6f + k);
                        Vec3 cen = c.add(into).add(Mth.cos(a) * r, u * (h + 0.3) * rise * (1f - 0.6f * fold), Mth.sin(a) * r);
                        Vec3 tan = new Vec3(-Mth.sin(a), 0, Mth.cos(a)).scale(0.28 * (1f - 0.7f * fold));
                        A[j] = cen.subtract(tan);
                        B[j] = cen.add(tan);
                    }
                    for (int j = 0; j < M; j++) {
                        float top = 1f - j / (float) M;
                        if (FxPhysics.ink) {
                            LiquidFx.tint = FxPhysics.argb(0.45f * fadeIn * (1f - fold) * Math.min(1f, top * 3f + 0.2f), s.col);
                            Vec3 n = new Vec3(0, 1, 0);
                            LiquidFx.vertex(vc, pose, A[j], n, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                            LiquidFx.vertex(vc, pose, B[j], n, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                            LiquidFx.vertex(vc, pose, B[j + 1], n, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                            LiquidFx.vertex(vc, pose, A[j + 1], n, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                            LiquidFx.tint = 0xFFFFFFFF;
                        } else {
                            FxPhysics.beam(vc, pose, A[j], A[j + 1], 0.012f, FxPhysics.argb(0.5f * (1f - fold), s.col), cam);
                        }
                    }
                }
            }
            case SHARDS -> { // the dying illusion breaks like a mirror: tumbling silver shards with glints
                int n = 30;
                for (int i = 0; i < n; i++) {
                    float age = t * s.ticks;
                    Vec3 d = new Vec3(LiquidFx.rnd(s.seed, i) - 0.5, 0.35 + 0.6 * LiquidFx.rnd(s.seed, i + 30), LiquidFx.rnd(s.seed, i + 60) - 0.5).normalize();
                    float sp = 0.12f + 0.16f * LiquidFx.rnd(s.seed, i + 90);
                    Vec3 p = c.add(0, 0.3 + 1.4 * LiquidFx.rnd(s.seed, i + 120), 0).add(d.scale(sp * age)).add(0, -0.012 * age * age, 0);
                    if (p.y < c.y + 0.03) p = new Vec3(p.x, c.y + 0.03, p.z);
                    Vec3 axis = new Vec3(LiquidFx.rnd(s.seed, i + 150) - 0.5, LiquidFx.rnd(s.seed, i + 180) - 0.5, LiquidFx.rnd(s.seed, i + 210) - 0.5).normalize();
                    float spin = age * (0.25f + 0.3f * LiquidFx.rnd(s.seed, i + 240));
                    float sz = 0.12f + 0.16f * LiquidFx.rnd(s.seed, i + 270);
                    Vec3 e1 = rot(new Vec3(1, 0, 0), axis, spin).scale(sz), e2 = rot(new Vec3(0.3, 0.9, 0), axis, spin).scale(sz);
                    Vec3 nrm = e1.cross(e2).normalize();
                    float face = (float) Math.abs(nrm.dot(cam.subtract(p).normalize()));
                    float a0 = 1f - t * t;
                    if (FxPhysics.ink) {
                        LiquidFx.tint = FxPhysics.argb(a0 * (0.35f + 0.4f * face), s.col);
                        LiquidFx.vertex(vc, pose, p.subtract(e1), nrm, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                        LiquidFx.vertex(vc, pose, p.add(e1), nrm, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                        LiquidFx.vertex(vc, pose, p.add(e2), nrm, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                        LiquidFx.vertex(vc, pose, p.add(e2), nrm, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                        LiquidFx.tint = 0xFFFFFFFF;
                    } else {
                        FxPhysics.beam(vc, pose, p.subtract(e1), p.add(e1), 0.006f, FxPhysics.argb(0.7f * a0, s.col), cam); // a lit edge
                        float glint = (float) Math.pow(face, 12);                                                       // a flash when it faces you
                        if (glint > 0.05f) FxPhysics.billboard(vc, pose, p, 0.25f * glint, FxPhysics.argb(a0 * glint, 0xFFFFFF), cam);
                    }
                }
            }
            case STREAMS -> { // the four relics run as liquid gold from where they stood into the body
                float h = ent != null ? ent.getBbHeight() : 1.8f;
                Vec3 torso = c.add(0, h * 0.6 + (ent instanceof net.minecraft.world.entity.player.Player pl ? lift(pl, pt) : 0f), 0);
                float head = LiquidFx.easeOut(Mth.clamp(t / 0.55f, 0f, 1f)), tail = Mth.clamp((t - 0.35f) / 0.65f, 0f, 1f);
                for (int k = 0; k < 4; k++) {
                    Vec3 d = new Vec3(Mth.cos(k * Mth.HALF_PI), 0, Mth.sin(k * Mth.HALF_PI));
                    Vec3 anchor = s.at.add(d.scale(s.size)).add(0, 0.7, 0);
                    Vec3 ctrl = anchor.lerp(torso, 0.5).add(0, 1.1, 0).add(new Vec3(-d.z, 0, d.x).scale(0.8)); // they swirl in
                    Vec3 prev = null;
                    int n = 20;
                    for (int i = 0; i <= n; i++) {
                        float u = tail + (head - tail) * i / n;
                        Vec3 p = LiquidFx.bezier(anchor, ctrl, torso, u).add(0, 0.04 * Mth.sin(time * 1.3f + i + k), 0);
                        if (prev != null) {
                            line(vc, pose, prev, p, 0.11f, FxPhysics.argb(0.85f, s.col), cam);
                            line(vc, pose, prev, p, 0.035f, FxPhysics.argb(1f, s.hot), cam);
                        }
                        if (i % 4 == 0) FxPhysics.billboard(vc, pose, p, 0.1f, FxPhysics.argb(0.6f, s.hot), cam);
                        prev = p;
                    }
                    if (tail < 0.25f) FxPhysics.billboard(vc, pose, anchor, 0.9f * (1f - tail * 4f), FxPhysics.argb(0.45f, s.col), cam); // what is left of the relic
                }
                if (head > 0.95f) FxPhysics.billboard(vc, pose, torso, 0.5f + 0.7f * tail, FxPhysics.argb(0.45f * (1f - tail), s.hot), cam);
            }
            case VACUUM -> { // a ground-level ripple: first drawn in, then rolling out flat
                Vec3 g = c.add(0, 0.08, 0);
                Vec3 X = new Vec3(1, 0, 0), Z = new Vec3(0, 0, 1);
                if (t < 0.3f) {
                    float r = s.size * (1f - t / 0.3f);
                    arc(vc, pose, g, X, Z, r, 0f, Mth.TWO_PI, 0.03f, FxPhysics.argb(0.35f * (t / 0.3f), s.col), cam);
                } else {
                    float u = (t - 0.3f) / 0.7f, r = s.size * LiquidFx.easeOut(u), a = (1f - u);
                    arc(vc, pose, g, X, Z, r, 0f, Mth.TWO_PI, 0.07f * a + 0.01f, FxPhysics.argb(0.55f * a, s.col), cam);
                    arc(vc, pose, g, X, Z, r * 0.93f, 0f, Mth.TWO_PI, 0.03f * a, FxPhysics.argb(0.35f * a, s.hot), cam);
                    arc(vc, pose, g.add(0, 0.25 * a, 0), X, Z, r * 0.97f, 0f, Mth.TWO_PI, 0.015f, FxPhysics.argb(0.2f * a, s.col), cam); // the displaced air above it
                }
            }
            case GODFIST -> { // rings of crimson scripture bind the gathering god-fist
                if (!(ent instanceof net.minecraft.world.entity.LivingEntity le)) break;
                float e = t * s.ticks, g = s.ticks;
                Vec3 hand = LiquidFx.handOf(le, pt);
                Vec3 f = s.at.subtract(hand);
                f = f.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : f.normalize();
                Vec3 r = f.cross(new Vec3(0, 1, 0));
                r = r.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : r.normalize();
                Vec3 u = r.cross(f).normalize();
                float sz = 0.22f + 1.0f * LiquidFx.easeOut(e / g);
                Vec3 fc = hand.add(f.scale(sz * 0.9));
                float a0 = Math.min(1f, e / 6f) * (1f - Mth.clamp((e - g + 2) / 2f, 0f, 1f));
                for (int ring = 0; ring < 3; ring++) {
                    Vec3 rc = fc.add(f.scale(sz * (-0.9 + ring * 0.55)));
                    float rr = sz * (0.95f - 0.12f * ring) + 0.1f;
                    float spin = time * 0.08f * (ring % 2 == 0 ? 1 : -1);
                    int n = 7;
                    for (int i = 0; i < n; i++) {
                        float ang = spin + i * Mth.TWO_PI / n;
                        Vec3 rad = r.scale(Mth.cos(ang)).add(u.scale(Mth.sin(ang))), tan = r.scale(-Mth.sin(ang)).add(u.scale(Mth.cos(ang)));
                        glyph(vc, pose, s.seed + ring * 9 + i, rc.add(rad.scale(rr)), tan, f, 0.16f + 0.1f * sz,
                                Mth.clamp(e / g * 2.5f - i * 0.07f - ring * 0.2f, 0f, 1f), FxPhysics.argb(a0 * chant(ang, time), s.col), FxPhysics.argb(a0, s.hot), cam);
                    }
                    arc(vc, pose, rc, r, u, rr, spin, Mth.TWO_PI, 0.012f, FxPhysics.argb(0.6f * a0, s.col), cam);
                }
            }
            case STREAK -> { // the white-hot core of a punch: a hard line racing ahead along the blow, gone in a few ticks
                Vec3 a0 = c.add(0, 1.0, 0), a1 = a0.add(s.dir.scale(LiquidFx.easeOut(Math.min(1f, t * 2.5f))));
                float k = 1f - t;
                line(vc, pose, a0, a1, 0.16f * k, FxPhysics.argb(0.45f * k, s.col), cam);
                line(vc, pose, a0.lerp(a1, 0.2), a1, 0.045f * k, FxPhysics.argb(k, s.hot), cam);
                FxPhysics.billboard(vc, pose, a1, 0.5f * k, FxPhysics.argb(0.8f * k, s.hot), cam);
            }
            case EDGE -> { // the slash's leading edge: a white-hot core and a crimson band riding just ahead of the black metal
                Vec3 f = new Vec3(s.dir.x, 0, s.dir.z);
                f = f.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : f.normalize();
                float tilt = (float) s.dir.y * Mth.DEG_TO_RAD;
                Vec3 up = new Vec3(0, Mth.cos(tilt), 0).add(f.cross(new Vec3(0, 1, 0)).scale(Mth.sin(tilt)));
                Vec3 sd = up.cross(f).normalize();
                float half = SLASH_HALF.getOrDefault(s.seed, 1.15f); // the slash's half-angle, kept from its packet
                float lead = -half + 2 * half * LiquidFx.easeOut(Math.min(1f, t * 2.4f)) + 0.08f; // a hair ahead of the metal
                float tail = Math.max(-half, lead - half * 0.9f);
                float fade = t < 0.4f ? 1f : 1f - (t - 0.4f) / 0.6f;
                int n = 22;
                Vec3 prevO = null, prevI = null;
                for (int i = 0; i <= n; i++) {
                    float u = i / (float) n, ang = tail + (lead - tail) * u;
                    Vec3 d = f.scale(Mth.cos(ang)).add(sd.scale(Mth.sin(ang)));
                    float w = LiquidFx.tear(u);
                    Vec3 o = c.add(d.scale(s.size * 1.03f)), in = c.add(d.scale(s.size * (1.03f - 0.16f * w)));
                    if (prevO != null) {
                        line(vc, pose, prevO, o, (0.08f + 0.2f * w) * fade, FxPhysics.argb(0.6f * fade * u, s.col), cam);   // L3: crimson heat
                        line(vc, pose, prevO, o, (0.025f + 0.06f * w) * fade, FxPhysics.argb(fade * u, s.hot), cam);       // L1: white-hot core
                        line(vc, pose, prevI, in, 0.02f * fade, FxPhysics.argb(0.3f * fade * u, s.col), cam);
                    }
                    prevO = o;
                    prevI = in;
                }
                if (prevO != null) FxPhysics.billboard(vc, pose, prevO, 0.35f * fade, FxPhysics.argb(0.9f * fade, s.hot), cam); // the tip's glint
            }
            case SPEEDLINES -> { // streaks of torn air whipping round the spin, two tiers, faster than the blade
                for (int tier = 0; tier < 2; tier++) {
                    float y = tier * 0.5f, rr = s.size * (0.75f - 0.15f * tier);
                    for (int i = 0; i < 14; i++) {
                        float a0 = i * Mth.TWO_PI / 14 + t * 9f * (tier == 0 ? 1 : -1) + LiquidFx.rnd(s.seed, i + tier * 20);
                        float len = 0.5f + 0.4f * LiquidFx.rnd(s.seed, i + 40), r = rr * (0.7f + 0.35f * LiquidFx.rnd(s.seed, i + 60));
                        arc(vc, pose, c.add(0, y, 0), new Vec3(1, 0, 0), new Vec3(0, 0, 1), r, a0, len, 0.025f,
                                FxPhysics.argb(0.7f * (1f - t), i % 3 == 0 ? s.hot : s.col), cam);
                    }
                }
            }
            case ARCS -> { // crimson lightning crackling from a relic to the fist, re-forking every half tick, flickering
                int fork = s.seed + (int) (time * 2f);
                if (LiquidFx.rnd(fork, 99) < 0.3f) return;
                Vec3 to = s.dir;
                float a0 = fadeIn * fadeOut * (0.45f + 0.55f * t);
                for (int b = 0; b < 2; b++) {
                    Vec3 prev = c;
                    for (int i = 1; i <= 9; i++) {
                        float u = i / 9f, j = 0.45f * Mth.sin(Mth.PI * u);
                        Vec3 p = c.lerp(to, u).add((LiquidFx.rnd(fork + b * 31, i) - 0.5f) * j, (LiquidFx.rnd(fork + b * 31, i + 9) - 0.5f) * j,
                                (LiquidFx.rnd(fork + b * 31, i + 18) - 0.5f) * j);
                        line(vc, pose, prev, p, 0.09f, FxPhysics.argb(0.3f * a0, s.col), cam);
                        line(vc, pose, prev, p, 0.025f, FxPhysics.argb(a0, b == 0 ? 0xFFFFFF : s.hot), cam);
                        prev = p;
                    }
                }
                FxPhysics.billboard(vc, pose, c, 0.35f, FxPhysics.argb(0.6f * a0, s.hot), cam);
            }
            case GHOSTFIST -> { // the fist's ghost: a colossal fist of light flying on down the corridor, swelling as it goes
                Vec3 ax = s.dir.normalize();
                Vec3 U = ax.cross(new Vec3(0, 1, 0));
                U = U.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : U.normalize();
                Vec3 V = U.cross(ax).normalize();
                float u = LiquidFx.easeOut(t), sc = 2f + 6f * u, a = (1f - t) * 0.95f;
                Vec3 p = c.add(ax.scale(s.size * u)).add(V.scale(0.4f * sc)); // risen a little, so it clears Kla's own silhouette
                for (int k = 0; k < 4; k++) { // the knuckles, seen from behind as the fist flies away
                    Vec3 kc = p.add(U.scale((k - 1.5f) * 0.52f * sc)).add(V.scale(0.32f * sc));
                    arc(vc, pose, kc, U, V, 0.25f * sc, 0f, Mth.PI, 0.05f + 0.02f * sc, FxPhysics.argb(a, k % 2 == 0 ? s.hot : 0xFFFFFF), cam);
                }
                Vec3 tl = p.add(U.scale(-1.0f * sc)).add(V.scale(0.32f * sc)), tr = p.add(U.scale(1.0f * sc)).add(V.scale(0.32f * sc));
                Vec3 bl = p.add(U.scale(-0.85f * sc)).add(V.scale(-0.75f * sc)), br = p.add(U.scale(0.85f * sc)).add(V.scale(-0.75f * sc));
                line(vc, pose, tl, bl, 0.07f + 0.02f * sc, FxPhysics.argb(a, s.col), cam);
                line(vc, pose, tr, br, 0.07f + 0.02f * sc, FxPhysics.argb(a, s.col), cam);
                line(vc, pose, bl, br, 0.07f + 0.02f * sc, FxPhysics.argb(a, s.col), cam);
                arc(vc, pose, p.add(U.scale(-1.05f * sc)).add(V.scale(-0.15f * sc)), U, V, 0.38f * sc, Mth.HALF_PI, Mth.PI, 0.06f + 0.02f * sc,
                        FxPhysics.argb(a, s.hot), cam); // the thumb
                FxPhysics.billboard(vc, pose, p, 1.6f * sc, FxPhysics.argb(0.16f * a, s.col), cam);
                for (int k = 1; k <= 4; k++) // a wake of fading copies behind it
                    FxPhysics.billboard(vc, pose, p.subtract(ax.scale(k * 1.4f)), 1.1f * sc, FxPhysics.argb(0.07f * a / k, s.hot), cam);
            }
            case SKYSPLIT -> { // the sky is cut: a seam of white light ripping across the heavens along the line of the punch
                Vec3 h = new Vec3(s.dir.x, 0, s.dir.z);
                h = h.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : h.normalize();
                float grow = LiquidFx.easeOut(Math.min(1f, t * 3.5f)), a = 1f - t;
                Vec3 a0 = c.add(0, 24, 0).subtract(h.scale(10)), a1 = a0.add(h.scale(10 + s.size * grow)).add(0, 8 * grow, 0);
                line(vc, pose, a0, a1, 3.2f * a, FxPhysics.argb(0.07f * a, s.col), cam);
                line(vc, pose, a0, a1, 2.2f * a, FxPhysics.argb(0.25f * a, s.hot), cam);
                line(vc, pose, a0, a1, 0.5f, FxPhysics.argb(0.95f * a, 0xFFFFFF), cam);
            }
            case IMPACT_LINES -> { // anime impact lines: hard white spokes slammed in round the point of contact, snapping back out
                Vec3 ax = s.dir.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : s.dir.normalize();
                Vec3 U = ax.cross(new Vec3(0, 1, 0));
                U = U.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : U.normalize();
                Vec3 V = U.cross(ax).normalize();
                float k = 1f - t;
                for (int i = 0; i < 34; i++) {
                    float a = LiquidFx.rnd(s.seed, i) * Mth.TWO_PI;
                    Vec3 d = U.scale(Mth.cos(a)).add(V.scale(Mth.sin(a)));
                    float r1 = s.size * (0.8f + 0.7f * LiquidFx.rnd(s.seed, i + 40)), r0 = s.size * (0.18f + 0.12f * LiquidFx.rnd(s.seed, i + 80));
                    float inner = Mth.lerp(t * t, r0, r1);
                    line(vc, pose, c.add(d.scale(inner)), c.add(d.scale(r1)), (0.07f + 0.05f * LiquidFx.rnd(s.seed, i + 120)) * k,
                            FxPhysics.argb(k, i % 3 == 0 ? s.hot : 0xFFFFFF), cam);
                }
                FxPhysics.billboard(vc, pose, c, s.size * 0.55f * k * k, FxPhysics.argb(k, 0xFFFFFF), cam); // the contact flash
                FxPhysics.billboard(vc, pose, c, s.size * 1.1f * k, FxPhysics.argb(0.4f * k, s.hot), cam);
            }
            case SPEAR -> { // the punch's force running on through the target: a white-gold lance with scripture rings racing along it
                Vec3 f = s.dir;
                Vec3 r = f.cross(new Vec3(0, 1, 0));
                r = r.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : r.normalize();
                Vec3 u = r.cross(f).normalize();
                float reach = s.size * LiquidFx.easeOut(Math.min(1f, t * 5f)), a = 1f - t;
                Vec3 tip = c.add(f.scale(reach));
                for (int k = 0; k < 3; k++) {
                    float w = (1.1f - 0.35f * k) * a * a;
                    int col = k == 0 ? s.col : k == 1 ? s.hot : 0xFFFFFF;
                    line(vc, pose, c, c.lerp(tip, 0.5), w, FxPhysics.argb(0.55f + 0.15f * k, col), cam);
                    line(vc, pose, c.lerp(tip, 0.5), tip, w * 0.35f, FxPhysics.argb(0.4f + 0.2f * k, col), cam);
                }
                for (int g = 0; g < 5; g++) { // rings of Khom script racing down the lance
                    float d = reach * (0.12f + 0.2f * g) * (0.6f + 0.4f * t);
                    float rr = (1.6f - g * 0.22f) * (0.4f + 0.6f * t);
                    Vec3 rc = c.add(f.scale(d));
                    int n = 8;
                    for (int i = 0; i < n; i++) {
                        float ang = i * Mth.TWO_PI / n + time * 0.2f * (g % 2 == 0 ? 1 : -1);
                        Vec3 rad = r.scale(Mth.cos(ang)).add(u.scale(Mth.sin(ang))), tan = r.scale(-Mth.sin(ang)).add(u.scale(Mth.cos(ang)));
                        glyph(vc, pose, s.seed + g * 9 + i, rc.add(rad.scale(rr)), tan, f, 0.32f, 1f, FxPhysics.argb(0.9f * a, FxPhysics.CRIMSON), FxPhysics.argb(a, 0xFFFFFF), cam);
                    }
                    arc(vc, pose, rc, r, u, rr, 0f, Mth.TWO_PI, 0.03f * a, FxPhysics.argb(0.6f * a, s.col), cam);
                }
                FxPhysics.billboard(vc, pose, c, 3.5f * a * a, FxPhysics.argb(0.6f * a, s.hot), cam);
            }
            case BLINK -> { // the void blink: a razor ribbon of void edged with moonlight from where the dash began to the body
                if (ent == null) return;
                Vec3 to = ent.getPosition(pt).add(0, 0.9, 0);
                float a0 = 1f - t;
                if (FxPhysics.ink) {
                    line(vc, pose, s.at, to, 0.06f, FxPhysics.argb(a0, VOID), cam);
                } else {
                    line(vc, pose, s.at, to, 0.022f * a0 + 0.004f, FxPhysics.argb(0.9f * a0, s.hot), cam);
                    FxPhysics.beam(vc, pose, s.at, to, 0.12f * a0, FxPhysics.argb(0.25f * a0, s.col), cam);
                }
            }
            case FOOT -> { // a molten footprint: fissures splayed from the heel, cooling to nothing
                float heat = 1f - t;
                Vec3 f = s.dir, sd = new Vec3(-f.z, 0, f.x);
                int col = heat > 0.6f ? EMBER_HOT : heat > 0.3f ? EMBER : 0xB02A10;
                for (int k = -1; k <= 1; k++) {
                    Vec3 prev = c;
                    for (int i = 1; i <= 3; i++) {
                        Vec3 p = c.add(f.scale(0.12 * i)).add(sd.scale(0.06 * k * i + (LiquidFx.rnd(s.seed, k * 7 + i) - 0.5f) * 0.05f));
                        line(vc, pose, prev, p, 0.018f * heat + 0.004f, FxPhysics.argb(heat, col), cam);
                        prev = p;
                    }
                }
                FxPhysics.billboard(vc, pose, c.add(f.scale(0.15)), 0.3f, FxPhysics.argb(0.25f * heat, EMBER), cam);
            }
            case UNALOM -> {
                float p = Math.min(1f, t / 0.45f);
                Vec3 at = c.add(0, 0.08 * Mth.sin(time * 0.08f), 0);
                Vec3 to = cam.subtract(at).multiply(1, 0, 1);
                to = to.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : to.normalize();
                Vec3 r = new Vec3(-to.z, 0, to.x);
                float a0 = fadeIn * fadeOut;
                FxPhysics.billboard(vc, pose, at, s.size * 0.9f, FxPhysics.argb(0.16f * a0, s.col), cam);
                strokes(vc, pose, unalom(), at, r, new Vec3(0, 1, 0), s.size, p, s.size * 0.03f, FxPhysics.argb(a0, s.hot),
                        FxPhysics.argb(a0, 0xFFFFFF), cam);
            }
            case INCENSE -> {
                float a0 = fadeIn * fadeOut;
                for (int k = 0; k < 3; k++) {
                    Vec3 base = c.add((LiquidFx.rnd(s.seed, k) - 0.5f) * 1.2f * s.size, 0.1, (LiquidFx.rnd(s.seed, k + 5) - 0.5f) * 1.2f * s.size);
                    Vec3 prev = base;
                    for (int j = 1; j <= 14; j++) {
                        float u = j / 14f;
                        float ph = time * 0.03f - u * 2.2f + k * 7.3f;
                        Vec3 p = base.add(noise(ph, s.seed + k) * 0.45f * u * s.size, u * 2.2f * s.size, noise(ph + 50f, s.seed + k) * 0.45f * u * s.size);
                        FxPhysics.beam(vc, pose, prev, p, 0.03f + 0.14f * u, FxPhysics.argb(0.2f * a0 * (1f - u), s.col), cam);
                        prev = p;
                    }
                }
            }
            default -> { }
        }
    }

    private static Entity ent(int id) {
        Minecraft mc = Minecraft.getInstance();
        return id >= 0 && mc.level != null ? mc.level.getEntity(id) : null;
    }

    /**
     * How high Kla hangs above the ground: Phase I he rises one foot and floats in meditation; at the awakening he holds,
     * then drops and lands as the vacuum wave goes out.
     */
    static float lift(net.minecraft.world.entity.player.Player pl, float pt) {
        return 0f; // Kla stands on the ground (no levitation)
    }

    /** Lub-dub every 22 ticks (in step with the server's heartbeat sound): 0..1. */
    private static float heartbeat(float time) {
        float m = time % 22f;
        return (float) (Math.exp(-m * m / 2.5) + 0.65 * Math.exp(-(m - 5) * (m - 5) / 2.5) + Math.exp(-(m - 22) * (m - 22) / 2.5));
    }

    /** Small stones of the ground itself hanging round the mandala in slow micro-gravity (Phase I). */
    private static void drawPebbles(PoseStack ps, MultiBufferSource buf, Minecraft mc, float pt, float time) {
        var br = mc.getBlockRenderer();
        for (var pl : mc.level.players()) {
            if (ClientFx.ultPhase(pl.getId()) != 1 || pl.distanceToSqr(mc.gameRenderer.getMainCamera().getPosition()) > 48 * 48) continue;
            float form = Mth.clamp(ClientFx.ultAge(pl.getId(), pt) / 30f, 0f, 1f);
            Vec3 c = pl.getPosition(pt);
            BlockPos below = BlockPos.containing(c.x, c.y - 0.5, c.z);
            BlockState st = mc.level.getBlockState(below);
            if (st.isAir() || st.getRenderShape() != RenderShape.MODEL) st = net.minecraft.world.level.block.Blocks.COBBLESTONE.defaultBlockState();
            int light = LevelRenderer.getLightColor(mc.level, below.above());
            int id = pl.getId();
            for (int i = 0; i < 18; i++) {
                float a = LiquidFx.rnd(id, i) * Mth.TWO_PI + time * 0.002f * (LiquidFx.rnd(id, i + 40) - 0.5f);
                float r = 0.9f + 3.2f * LiquidFx.rnd(id, i + 80);
                float y = (0.15f + 1.3f * LiquidFx.rnd(id, i + 120)) * form + 0.08f * Mth.sin(time * 0.05f + i * 1.3f);
                float sz = 0.07f + 0.14f * LiquidFx.rnd(id, i + 160) * LiquidFx.rnd(id, i + 170);
                ps.pushPose();
                ps.translate(c.x + Mth.cos(a) * r, c.y + y, c.z + Mth.sin(a) * r);
                ps.mulPose(Axis.YP.rotationDegrees(time * (0.4f + LiquidFx.rnd(id, i + 200)) + i * 40));
                ps.mulPose(Axis.XP.rotationDegrees(time * 0.3f * (LiquidFx.rnd(id, i + 210) - 0.5f) + i * 25));
                ps.scale(sz, sz, sz);
                ps.translate(-0.5, -0.5, -0.5);
                br.renderSingleBlock(st, ps, buf, light, OverlayTexture.NO_OVERLAY);
                ps.popPose();
            }
        }
    }

    /** Phase I: the Yantra of the Eight Directions under the floating body, a Khom letter burning at each point. */
    private static void mandala(VertexConsumer vc, PoseStack.Pose pose, net.minecraft.world.entity.player.Player pl, float pt, float time, Vec3 cam, float form) {
        Vec3 g = pl.getPosition(pt).add(0, 0.07, 0);
        float R = 3.3f, beat = heartbeat(time);
        yantra(vc, pose, g, new Vec3(1, 0, 0), new Vec3(0, 0, 1), new Vec3(0, 1, 0), R, form, 0.85f + 0.15f * beat, 0f, pl.getId(), time, GOLD, GOLD_HOT, cam);
        for (int k = 0; k < 8; k++) {
            float a = k * Mth.TWO_PI / 8;
            Vec3 d = new Vec3(Mth.cos(a), 0, Mth.sin(a)), side = new Vec3(-d.z, 0, d.x);
            boolean card = k % 2 == 0;
            float len = card ? 1.6f : 0.9f;
            float p = Mth.clamp(form * 2f - k * 0.08f, 0f, 1f);
            if (p <= 0f) continue;
            Vec3 a0 = g.add(d.scale(R)), a1 = g.add(d.scale(R + len * p));
            line(vc, pose, a0, a1, card ? 0.05f : 0.03f, FxPhysics.argb(0.9f * form, GOLD), cam);       // the spoke of the direction
            line(vc, pose, a1, a1.add(d.scale(-0.3)).add(side.scale(0.18)), 0.025f, FxPhysics.argb(0.8f * form, GOLD), cam);
            line(vc, pose, a1, a1.add(d.scale(-0.3)).add(side.scale(-0.18)), 0.025f, FxPhysics.argb(0.8f * form, GOLD), cam);
            glyph(vc, pose, pl.getId() * 3 + k, g.add(d.scale(R + len + 0.45)), side, d, card ? 0.55f : 0.38f, p,
                    FxPhysics.argb((0.75f + 0.25f * beat) * form, GOLD), FxPhysics.argb(form, 0xFFFFFF), cam);
        }
        FxPhysics.billboard(vc, pose, g.add(0, 0.1, 0), R * 1.4f, FxPhysics.argb(0.12f * form * (0.7f + 0.3f * beat), GOLD), cam); // it lights the ground
    }

    /** Phase I: a Lek Lai chain from each impaled relic's hilt into the core, a heartbeat of light running in along it. */
    private static void tethers(VertexConsumer vc, PoseStack.Pose pose, net.minecraft.world.entity.player.Player pl, Vec3 core, float pt, float time, Vec3 cam, Minecraft mc, float form) {
        float beat = heartbeat(time);
        int k = 0;
        for (var d : mc.level.getEntitiesOfClass(net.schwarz.remanaoriginssch.neoforge.fx.IronDisplay.class, pl.getBoundingBox().inflate(4.5))) {
            Vec3 w = d.getPosition(pt);
            if (w.y > pl.getY() + 2.5) continue; // still falling
            Vec3 hilt = w.add(0, 0.55, 0);
            Vec3 ctrl = hilt.lerp(core, 0.5).add(0, -0.35 + 0.08 * Mth.sin(time * 0.06f + k), 0); // the chain sags
            Vec3 prev = hilt;
            int n = 18;
            for (int i = 1; i <= n; i++) {
                float u = i / (float) n;
                Vec3 p = LiquidFx.bezier(hilt, ctrl, core, u);
                float run = Math.max(0f, 1f - Math.abs(u - (time % 22f) / 22f * 1.3f) * 6f); // the pulse travels into the heart
                int col = FxPhysics.lerpRgb(GOLD, GOLD_HOT, Math.min(1f, run + 0.3f * beat));
                line(vc, pose, prev, p, 0.08f + 0.04f * run, FxPhysics.argb(0.95f * form, col), cam);
                line(vc, pose, prev, p, 0.025f, FxPhysics.argb(form, 0xFFFFFF), cam); // the mercury core
                if (i % 2 == 0) FxPhysics.billboard(vc, pose, p, 0.12f + 0.14f * run, FxPhysics.argb((0.5f + 0.5f * run) * form, GOLD_HOT), cam); // links catching light
                prev = p;
            }
            for (int g = 0; g < 2; g++) { // Khom letters drifting along the chain
                float u = (time * 0.012f + g * 0.5f + k * 0.17f) % 1f;
                Vec3 p = LiquidFx.bezier(hilt, ctrl, core, u).add(0, 0.25, 0);
                glyphFacing(vc, pose, pl.getId() + k * 7 + g, p, 0.2f, 0f, 1f, FxPhysics.argb(0.85f * form * Mth.sin(Mth.PI * u), GOLD), FxPhysics.argb(form, 0xFFFFFF), cam);
            }
            FxPhysics.billboard(vc, pose, w.add(0, -0.4, 0), 0.9f, FxPhysics.argb(0.25f * form, GOLD), cam); // where it bites the ground
            k++;
        }
        FxPhysics.billboard(vc, pose, core, 0.35f + 0.35f * beat, FxPhysics.argb((0.3f + 0.5f * beat) * form, GOLD_HOT), cam);
    }

    /**
     * Phase II: a flame aureole (ประภามณฑล) behind head and shoulders: a pointed bodhi-leaf outline in molten gold with a
     * crimson inner line, kranok flames licking up off its rim (taller toward the tip), a quiet disc ring round the
     * head and one bright point at the spire. One colour family, clean negative space inside.
     */
    private static Vec3 leaf(Vec3 c, Vec3 right, Vec3 up, float w, float h, float t) {
        float ct = Mth.cos(t);
        float top = (1f - ct) * 0.5f;                                    // 0 at the bottom, 1 at the tip
        float y = -h * ct + 0.75f * h * top * top * top;                // drawn up into a flame-point
        return c.add(right.scale(w * Mth.sin(t) * (1f - 0.45f * top * top))).add(up.scale(y));
    }

    private static void rangsi(VertexConsumer vc, PoseStack.Pose pose, Vec3 halo, Vec3 right, float time, float form, Vec3 cam) {
        if (form <= 0.01f) return;
        Vec3 up = new Vec3(0, 1, 0);
        Vec3 c = halo.add(0, -0.15, 0);
        float w = 0.78f, h = 0.82f, breath = 0.5f + 0.5f * Mth.sin(time * 0.08f);
        int n = 48;
        float drawn = Mth.TWO_PI * form;
        Vec3 prev = leaf(c, right, up, w, h, 0f), prevIn = leaf(c, right, up, w * 0.9f, h * 0.9f, 0f);
        for (int i = 1; i <= n; i++) { // the outline traced up both sides from the bottom
            float t = i * Mth.TWO_PI / n;
            float d = Math.min(t, Mth.TWO_PI - t) * 2f;
            if (d > drawn) { prev = leaf(c, right, up, w, h, t); prevIn = leaf(c, right, up, w * 0.9f, h * 0.9f, t); continue; }
            Vec3 p = leaf(c, right, up, w, h, t), pi = leaf(c, right, up, w * 0.9f, h * 0.9f, t);
            line(vc, pose, prev, p, 0.04f, FxPhysics.argb(0.95f * form, GOLD), cam);
            line(vc, pose, prevIn, pi, 0.016f, FxPhysics.argb(0.8f * form, FxPhysics.CRIMSON), cam);
            prev = p;
            prevIn = pi;
        }
        for (int i = 3; i < n - 2; i += 3) { // flames licking up off the rim, tallest near the spire
            float t = i * Mth.TWO_PI / n;
            if (Math.min(t, Mth.TWO_PI - t) * 2f > drawn) continue;
            Vec3 p = leaf(c, right, up, w, h, t), q = leaf(c, right, up, w, h, t + 0.05f);
            Vec3 tan = q.subtract(p).normalize(), out = tan.cross(right.cross(up)).normalize();
            if (out.dot(p.subtract(c)) < 0) out = out.scale(-1);
            float height = 1f - Math.abs(Mth.cos(t * 0.5f)); // 0 at the bottom, 1 at the tip
            Vec3 dir = out.add(up.scale(0.9f)).normalize();
            float len = (0.22f + 0.42f * height) * (0.85f + 0.15f * Mth.sin(time * 0.2f + i)) * form;
            kranok(vc, pose, p, dir, t < Mth.PI ? right : right.scale(-1), len, 0.6f, 0.032f, 0.95f * form, GOLD, GOLD_HOT, cam);
        }
        arc(vc, pose, halo, right, up, 0.36f, 0f, Mth.TWO_PI * form, 0.022f, FxPhysics.argb(0.75f * form, GOLD_HOT), cam); // the head's disc
        FxPhysics.billboard(vc, pose, halo, 0.9f, FxPhysics.argb((0.1f + 0.06f * breath) * form, GOLD), cam);
        Vec3 tip = leaf(c, right, up, w, h, Mth.PI);
        FxPhysics.billboard(vc, pose, tip.add(0, 0.06, 0), 0.12f + 0.05f * breath, FxPhysics.argb(form, 0xFFFFFF), cam);
        FxPhysics.billboard(vc, pose, tip.add(0, 0.06, 0), 0.4f, FxPhysics.argb(0.25f * form, GOLD), cam);
    }

    /**
     * Kla's Iron Body is a sak yant made armour: a yantra burns on the chest, a chant ring turns round the waist
     * (two, counter-turning, in Phase II) and a line of script runs down the spine.
     */
    private static void ironBody(VertexConsumer vc, PoseStack.Pose pose, net.minecraft.world.entity.player.Player pl, float pt, float time, Vec3 cam, Minecraft mc) {
        int phase = ClientFx.ultPhase(pl.getId());
        if (phase == 0 || pl.isInvisible()) return;
        if (pl == mc.player && mc.options.getCameraType().isFirstPerson()) return;
        float age = ClientFx.ultAge(pl.getId(), pt);
        float form = Mth.clamp(age / 30f, 0f, 1f);
        boolean p2 = phase == 2;
        float yaw = Mth.rotLerp(pt, pl.yBodyRotO, pl.yBodyRot) * Mth.DEG_TO_RAD;
        Vec3 fwd = new Vec3(-Mth.sin(yaw), 0, Mth.cos(yaw)), right = new Vec3(-Mth.cos(yaw), 0, -Mth.sin(yaw));
        Vec3 base = pl.getPosition(pt).add(0, lift(pl, pt), 0);
        float h = pl.getBbHeight();
        float pulse = 0.75f + 0.25f * Mth.sin(time * (p2 ? 0.4f : 0.15f));
        if (!p2) {
            mandala(vc, pose, pl, pt, time, cam, form);
            tethers(vc, pose, pl, base.add(0, h * 0.6, 0), pt, time, cam, mc, form);
        } else {
            float awake = Mth.clamp((age - 8f) / 16f, 0f, 1f);
            int me = pl.getId();
            if (SPELLS.stream().anyMatch(sp -> sp.type == GODFIST && sp.entity == me)) awake *= 0.15f; // all of it is drawn into the fist
            Vec3 halo = base.add(0, h * 0.98, 0).subtract(fwd.scale(0.45));
            rangsi(vc, pose, halo, right, time, awake, cam);
            return; // the armour (and the script written on it) is gone in Phase II
        }
        // the chest yantra
        yantra(vc, pose, base.add(0, h * 0.72, 0).add(fwd.scale(0.2)), right.scale(-1), new Vec3(0, 1, 0), fwd, 0.21f, form, pulse, 0f,
                pl.getId(), time, EMBER, EMBER_HOT, cam);
        // the chant rings
        for (int k = 0; k < (p2 ? 2 : 1); k++) {
            float y = h * (k == 0 ? 0.45f : 0.82f);
            float r = 0.62f + 0.06f * Mth.sin(time * 0.1f + k);
            float spin = time * (p2 ? 0.07f : 0.035f) * (k == 0 ? 1 : -1);
            int n = 9;
            for (int i = 0; i < n; i++) {
                float a = spin + i * Mth.TWO_PI / n;
                Vec3 rad = new Vec3(Mth.cos(a), 0, Mth.sin(a)), tan = new Vec3(-Mth.sin(a), 0, Mth.cos(a));
                float chant = chant(a, time);
                glyph(vc, pose, pl.getId() + i + k * 9, base.add(rad.scale(r)).add(0, y, 0), tan.scale(-1), new Vec3(0, 1, 0), 0.2f,
                        Mth.clamp(form * 2f - i * 0.08f, 0f, 1f), FxPhysics.argb(0.9f * chant * form, EMBER), FxPhysics.argb(form, 0xFFFFFF), cam);
            }
            arc(vc, pose, base.add(0, y - 0.14, 0), new Vec3(1, 0, 0), new Vec3(0, 0, 1), r, spin, Mth.TWO_PI * form, 0.01f,
                    FxPhysics.argb(0.6f * form, EMBER_HOT), cam);
        }
        // script down the spine
        for (int g = 0; g < 4; g++) {
            Vec3 at = base.add(0, h * (0.82f - g * 0.13f), 0).subtract(fwd.scale(0.19));
            glyph(vc, pose, pl.getId() + 50 + g, at, right, new Vec3(0, 1, 0), 0.15f, Mth.clamp(form * 2f - g * 0.2f, 0f, 1f),
                    FxPhysics.argb(pulse, EMBER), FxPhysics.argb(1f, 0xFFFFFF), cam);
        }
    }

    private static void drawMote(VertexConsumer vc, PoseStack.Pose pose, Mote m, float pt, float time, Vec3 cam) {
        float u = (m.age + pt) / m.life;
        if (u >= 1f) return;
        Vec3 p = m.prev.lerp(m.pos, pt);
        float a = Math.min(1f, u * 6f) * (1f - u);
        switch (m.type) {
            case M_GLYPH -> {
                float prog = Math.min(1f, u * 4f);
                glyphFacing(vc, pose, m.seed, p, m.size, 0.3f * Mth.sin(time * 0.05f + m.seed), prog, FxPhysics.argb(a, m.col), FxPhysics.argb(a, 0xFFFFFF), cam);
                FxPhysics.billboard(vc, pose, p, m.size * 0.9f, FxPhysics.argb(0.12f * a, m.col), cam);
            }
            case M_LEAF -> { // a fleck of gold leaf, flashing as it turns, burning out to ash at the end
                float flash = 0.35f + 0.65f * Math.abs(Mth.sin(time * 0.35f + m.seed));
                if (u > 0.7f) {
                    FxPhysics.billboard(vc, pose, p, m.size * 0.7f, FxPhysics.argb(a * 0.6f, SMOKE), cam);
                    return;
                }
                FxPhysics.billboard(vc, pose, p, m.size * (0.6f + 0.4f * flash), FxPhysics.argb(a * flash, m.col), cam);
                FxPhysics.billboard(vc, pose, p, m.size * 0.35f, FxPhysics.argb(a * flash, 0xFFFFFF), cam);
            }
            default -> { // talisman ash: an ember going grey
                int c = u < 0.4f ? m.col : SMOKE;
                FxPhysics.billboard(vc, pose, p, m.size, FxPhysics.argb(a * (u < 0.4f ? 1f : 0.5f), c), cam);
            }
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        long now = mc.level.getGameTime();
        float pt = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        float time = now + pt;
        Vec3 cam = e.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        PoseStack ps = e.getPoseStack();
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose pose = ps.last();
        if (!net.schwarz.remanaoriginssch.neoforge.logic.Fx.EXTRA_VFX) { // only the slash trails of the swing
            SwingFx.drawTrails(buffers.getBuffer(GlowRender.ADDITIVE), pose, cam, time);
            buffers.endBatch(GlowRender.ADDITIVE);
            RenderType slashRt = GlowRender.additive(SwingFx.TRAIL_TEX);
            SwingFx.drawTexTrails(buffers.getBuffer(slashRt), pose, time);
            buffers.endBatch(slashRt);
            ps.popPose();
            return;
        }
        drawRubble(ps, buffers, mc, now, pt);
        drawPebbles(ps, buffers, mc, pt, time);
        buffers.endBatch();
        DecalFx.render(buffers.getBuffer(RenderType.entityTranslucentEmissive(LiquidFx.GLOW)), pose, now, pt);
        buffers.endBatch(RenderType.entityTranslucentEmissive(LiquidFx.GLOW));
        // black lacquer under the gold (ลายรดน้ำ): keeps the script's colour against a bright sky
        VertexConsumer inkVc = buffers.getBuffer(RenderType.entityTranslucentEmissive(LiquidFx.GLOW));
        FxPhysics.ink = true;
        for (Spell s : SPELLS) if (s.type != INCENSE) drawSpell(inkVc, pose, s, spellT(s, now, pt), time, cam, mc, pt);
        for (var pl : mc.level.players()) ironBody(inkVc, pose, pl, pt, time, cam, mc);
        FxPhysics.ink = false;
        buffers.endBatch(RenderType.entityTranslucentEmissive(LiquidFx.GLOW));
        VertexConsumer vc = buffers.getBuffer(GlowRender.ADDITIVE);
        SwingFx.drawTrails(vc, pose, cam, time);
        for (Spell s : SPELLS) drawSpell(vc, pose, s, spellT(s, now, pt), time, cam, mc, pt);
        for (Mote m : MOTES) drawMote(vc, pose, m, pt, time, cam);
        for (var pl : mc.level.players()) ironBody(vc, pose, pl, pt, time, cam, mc);
        buffers.endBatch(GlowRender.ADDITIVE);
        RenderType trailRt = GlowRender.additive(SwingFx.TRAIL_TEX); // the textured slash over the ribbon
        SwingFx.drawTexTrails(buffers.getBuffer(trailRt), pose, time);
        buffers.endBatch(trailRt);
        ps.popPose();
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            SPELLS.clear();
            MOTES.clear();
            RUBBLE.clear();
            PHASE.clear();
            DecalFx.clear();
            return;
        }
        long now = mc.level.getGameTime();
        AFTER.removeIf(a -> {
            if (now < a.when()) return false;
            a.run().run();
            return true;
        });
        List<Spell> fired = new ArrayList<>();
        for (Spell s : SPELLS) {
            float t = spellT(s, now, 0f);
            if (t < 0f) continue;
            Vec3 c = s.entity >= 0 ? posOf(s.entity, s.at) : s.at;
            switch (s.type) {
                case EMIT_VFX -> {
                    if (s.payload != null) LiquidFx.spawn(s.payload);
                    fired.add(s);
                }
                case EMIT_GLYPHS -> { burst(M_GLYPH, c, (int) s.size, 0.6f, 0.05f, 0.2f, 34, s.col, s.seed); fired.add(s); }
                case VACUUM -> {
                    if (t < 0.3f) { // the breath in: dust from far around streaks toward the centre
                        for (int i = 0; i < 6; i++) {
                            float a = LiquidFx.rnd(s.seed, (int) now * 7 + i) * Mth.TWO_PI, r = s.size * (0.75f + 0.3f * LiquidFx.rnd(s.seed, (int) now * 7 + i + 99));
                            Vec3 p = c.add(Mth.cos(a) * r, 0.15 + 0.4 * LiquidFx.rnd(s.seed, i), Mth.sin(a) * r);
                            mote(M_ASH, p, c.subtract(p).multiply(1, 0, 1).scale(0.09), 0.1f, 10, SMOKE, s.seed + (int) now + i);
                        }
                    } else if (!s.flared) { // and the wave rolls out flat across the ground
                        s.flared = true;
                        GroundWave.add(c, s.size, 0.45f, 16, 0);
                        for (int i = 0; i < 80; i++) {
                            float a = i * Mth.TWO_PI / 80 + LiquidFx.rnd(s.seed, i) * 0.08f;
                            Vec3 d = new Vec3(Mth.cos(a), 0, Mth.sin(a));
                            float sp = 0.45f + 0.35f * LiquidFx.rnd(s.seed, i + 200);
                            mote(M_ASH, c.add(d.scale(0.6 + LiquidFx.rnd(s.seed, i + 300))).add(0, 0.1, 0), d.scale(sp).add(0, 0.02, 0),
                                    0.14f + 0.1f * LiquidFx.rnd(s.seed, i + 400), 22, i % 5 == 0 ? s.hot : SMOKE, s.seed + i);
                        }
                    }
                }
                case GODFIST -> { // gold runes are drawn in out of the air into the right arm
                    if (ent(s.entity) instanceof net.minecraft.world.entity.LivingEntity le && now % 2 == 0) {
                        Vec3 hand = LiquidFx.handOf(le, 0f);
                        float a = LiquidFx.rnd(s.seed, (int) now) * Mth.TWO_PI;
                        Vec3 p = hand.add(Mth.cos(a) * 3.2, (LiquidFx.rnd(s.seed, (int) now + 5) - 0.3) * 2.4, Mth.sin(a) * 3.2);
                        mote(M_GLYPH, p, hand.subtract(p).scale(0.16), 0.2f, 9, GOLD, s.seed + (int) now);
                    }
                }
                case EMIT_LEAVES -> {
                    Vec3 at = s.entity >= 0 ? posOf(s.entity, s.at).add(0, 2.2, 0) : s.at;
                    burst(M_LEAF, at, (int) s.size, 1.2f, 0.03f, 0.06f, 60, s.col, s.seed);
                    fired.add(s);
                }
                case EMIT_ASH -> {
                    Vec3 at = s.entity >= 0 ? posOf(s.entity, s.at).add(0, heightOf(s.entity) * 0.5, 0) : s.at;
                    burst(M_ASH, at, (int) s.size, 0.5f, 0.05f, 0.05f, 40, s.col, s.seed);
                    fired.add(s);
                }
                case YANTRA, WALL -> { // at release the script lifts off and flies as loose words
                    if (s.type == YANTRA && t > 0.3f && t < 0.8f && now % 3 == 0) { // gold leaf rubs off the lines
                        float a = LiquidFx.rnd(s.seed, (int) now) * Mth.TWO_PI, rr = s.size * (0.6f + 0.4f * LiquidFx.rnd(s.seed, (int) now + 1));
                        mote(M_LEAF, c.add(Mth.cos(a) * rr, 0.25, Mth.sin(a) * rr), new Vec3(0, 0.02, 0), 0.035f, 34, 0xFFD700, s.seed + (int) now);
                    }
                    if (!s.flared && t >= 0.75f) {
                        s.flared = true;
                        burst(M_GLYPH, c.add(0, 0.2, 0), Math.min(10, 3 + (int) (s.size * 2f)), s.size * 0.8f, 0.05f, 0.2f + 0.04f * s.size, 34, s.col, s.seed + 77);
                    }
                }
                default -> { }
            }
        }
        SPELLS.removeAll(fired);
        for (var pl : mc.level.players()) { // Iron Body: the forge wakes, then the Asura
            int id = pl.getId(), ph = ClientFx.ultPhase(id), prev = PHASE.put(id, ph);
            Vec3 at = pl.position();
            if (prev == 0 && ph == 1) {
                cast(YANTRA, -1, at, Vec3.ZERO, 8f, 80, 0, GOLD, GOLD_HOT, id * 31 + (int) now);
                FxPhysics.light(at, 6f, 0.45f, 30, 0);
            } else if (prev == 1 && ph == 2) { // the awakening: no burst, the relics pour in as gold and the ground is sucked flat
                int sd = id * 37 + (int) now;
                cast(STREAMS, id, at, Vec3.ZERO, 2.7f, 14, 0, GOLD, GOLD_HOT, sd);
                cast(YANTRA, -1, at, Vec3.ZERO, 5f, 50, 12, GOLD, GOLD_HOT, sd + 2);
                cast(VACUUM, -1, at, Vec3.ZERO, 12f, 30, 9, CHROME, GOLD, sd + 3);
                FxPhysics.light(at, 5f, 0.5f, 20, 13);
            }
            if (ph == 2 && pl.onGround()) { // molten steps
                Vec3 last = STEP.get(id);
                if (last == null || last.distanceToSqr(at) > 0.8 * 0.8) {
                    int side = FOOTSIDE.get(id);
                    FOOTSIDE.put(id, side ^ 1);
                    float yaw = pl.getYRot() * Mth.DEG_TO_RAD;
                    Vec3 fwd = new Vec3(-Mth.sin(yaw), 0, Mth.cos(yaw)), right = new Vec3(-Mth.cos(yaw), 0, -Mth.sin(yaw));
                    if (last != null) {
                        Vec3 foot = at.add(right.scale(side == 0 ? -0.16 : 0.16)).add(0, 0.03, 0);
                        cast(FOOT, -1, foot, fwd, 1f, 40, 0, GOLD, GOLD_HOT, (int) now + id);
                        mote(M_ASH, foot, new Vec3(0, 0.03, 0), 0.18f, 30, SMOKE, (int) now);
                        mote(M_GLYPH, foot.add(0, 0.15, 0), new Vec3(0, 0.035, 0), 0.13f, 26, GOLD, (int) now + id); // a rune ember lifts off the print
                    }
                    STEP.put(id, at);
                }
            } else STEP.remove(id);
        }
        for (Rubble rb : RUBBLE) { // the slam: every chunk bursts where it lands
            if (!rb.landed && now - rb.start >= rb.windup + 3) {
                rb.landed = true;
                for (int i = 0; i < rb.base.length; i++) FxPhysics.debris(rb.base[i].add(0, 0.1, 0), 3, 0.7f, 0);
            }
        }
        RUBBLE.removeIf(rb -> now - rb.start > rb.windup + 4);
        DecalFx.tick(now);
        for (Rubble rb : RUBBLE) { // dust trickles off them as they hang
            if (now - rb.start < rb.windup && now % 3 == 0) {
                int i = (int) (now % rb.base.length);
                mote(M_ASH, rubblePos(rb, i, now - rb.start), new Vec3(0, -0.04, 0), 0.04f, 14, SMOKE, rb.seed + (int) now);
            }
        }
        for (var pl : mc.level.players()) { // Phase II: the script on the armour smoulders and sheds ash
            if (ClientFx.ultPhase(pl.getId()) == 2 && pl.tickCount % 3 == 0) {
                mote(M_ASH, pl.position().add((pl.getRandom().nextFloat() - 0.5f) * 0.8f, 0.3f + pl.getRandom().nextFloat() * 1.4f,
                        (pl.getRandom().nextFloat() - 0.5f) * 0.8f), new Vec3(0, 0.03, 0), 0.045f, 30, EMBER, pl.tickCount);
            }
        }
        SPELLS.removeIf(s -> spellT(s, now, 0f) > 1f);
        List<Mote> shed = new ArrayList<>();
        for (Mote m : MOTES) {
            m.prev = m.pos;
            m.age++;
            if (m.type == M_GLYPH && m.age % 7 == 3 && m.age < m.life * 0.8f) { // a fleck of gold leaf comes away
                shed.add(new Mote(M_LEAF, m.pos.add(0, -m.size * 0.3, 0), new Vec3(0, -0.01, 0), 0.03f, 30, 0xFFD700, m.seed + m.age));
            }
            float sway = noise(m.age * 0.08f, m.seed);
            switch (m.type) {
                case M_LEAF -> m.vel = new Vec3(m.vel.x * 0.9 + sway * 0.012, m.vel.y * 0.9 - 0.006, m.vel.z * 0.9 + noise(m.age * 0.08f + 40f, m.seed) * 0.012);
                case M_ASH -> m.vel = new Vec3(m.vel.x * 0.93 + sway * 0.006, m.vel.y * 0.95 + 0.004, m.vel.z * 0.93 + noise(m.age * 0.08f + 40f, m.seed) * 0.006);
                default -> m.vel = new Vec3(m.vel.x * 0.92 + sway * 0.004, m.vel.y * 0.92 + 0.004, m.vel.z * 0.92);
            }
            m.pos = m.pos.add(m.vel);
        }
        if (MOTES.size() < 600) MOTES.addAll(shed);
        MOTES.removeIf(m -> m.age >= m.life);
        glyphs = 0;
        for (Mote m : MOTES) if (m.type == M_GLYPH) glyphs++;
    }
}
