package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.logic.Anon;
import net.schwarz.remanaoriginssch.neoforge.logic.LakSon;

/**
 * The shared painted-sprite layer every origin can call: flares, sparks, shock rings, energy streaks, runes, smoke.
 * Textures are white so one sheet serves every palette; each sprite shifts from a hot colour to a cool one over its
 * life, drifts with drag and gravity, spins, and flickers, so a single hit reads as light that is alive, not a decal.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class SpriteFx {
    private SpriteFx() {}

    private static ResourceLocation fx(String n) {
        return ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "textures/fx/" + n + ".png");
    }

    private static final ResourceLocation[] TEX = {fx("sp_flare"), fx("sp_spark"), fx("sp_shock"), fx("sp_streak"), fx("sp_rune"), fx("sp_smoke"),
            fx("sp_splash"), fx("sp_wisp"), fx("sp_rift"), fx("sp_yantra"), fx("sp_burst")};
    static final int FLARE = 0, SPARK = 1, SHOCK = 2, STREAK = 3, RUNE = 4, SMOKE = 5, SPLASH = 6, WISP = 7, RIFT = 8, YANTRA = 9, BURST = 10;
    /** FLAT lies on the ground, BILL faces the camera, ALONG is a camera-facing streak stretched down its velocity. */
    static final int FLAT = 0, BILL = 1, ALONG = 2;

    private static final Vec3 Y = new Vec3(0, 1, 0);

    private record Sprite(int tex, int mode, Vec3 pos, Vec3 vel, float grav, float s0, float s1, float rot, float rotV, long start, int life,
                          int col0, int col1, float a0, float flicker) {}

    private static final List<Sprite> SPRITES = new ArrayList<>();

    /** The one primitive: everything below is a preset of it. */
    static void add(int tex, int mode, Vec3 pos, Vec3 vel, float grav, float s0, float s1, float rot, float rotV, int delay, int life,
                    int col0, int col1, float a, float flicker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || SPRITES.size() > 900) return; // ponytail: hard cap, oldest-first eviction if bursts ever starve
        SPRITES.add(new Sprite(tex, mode, pos, vel, grav, s0, s1, rot, rotV, mc.level.getGameTime() + delay, life, col0, col1, a, flicker));
    }

    private static float rnd(int seed, int k) {
        return LiquidFx.rnd(seed, k);
    }

    /** A blinding core that blooms and dies fast. */
    static void flare(Vec3 c, float size, int delay, int life, int hot, int cool) {
        int s = (int) (c.x * 13 + c.z * 7 + delay);
        flareA(c, size, delay, life, hot, cool, 0.85f);
    }

    static void flareA(Vec3 c, float size, int delay, int life, int hot, int cool, float a) {
        int s = (int) (c.x * 13 + c.z * 7 + delay);
        add(FLARE, BILL, c, Vec3.ZERO, 0, size * 0.4f, size, rnd(s, 1) * Mth.TWO_PI, (rnd(s, 2) - 0.5f) * 0.08f, delay, life, hot, cool, a, 0.15f);
    }

    /** A shock ring racing out across the ground. */
    static void shock(Vec3 c, float r0, float r1, int delay, int life, int hot, int cool, float a) {
        add(SHOCK, FLAT, c.add(0, 0.06, 0), Vec3.ZERO, 0, r0, r1, 0, 0, delay, life, hot, cool, a, 0);
    }

    /** The same ring, standing up to face the camera: a pulse in the air. */
    static void pulse(Vec3 c, float r0, float r1, int delay, int life, int hot, int cool, float a) {
        add(SHOCK, BILL, c, Vec3.ZERO, 0, r0, r1, 0, 0, delay, life, hot, cool, a, 0);
    }

    /** A rune circle on the ground that turns slowly as it fades. */
    static void rune(Vec3 c, float size, int delay, int life, int hot, int cool, float a) {
        int s = (int) (c.x * 5 + c.z * 11);
        add(RUNE, FLAT, c.add(0, 0.05, 0), Vec3.ZERO, 0, size * 0.85f, size, rnd(s, 3) * Mth.TWO_PI, 0.03f, delay, life, hot, cool, a, 0.05f);
    }

    /** n sparks sprayed in a cone around dir (Y for a fountain), streaked along their flight, falling under gravity. */
    static void sparks(Vec3 c, Vec3 dir, float spread, float speed, int n, float size, int delay, int life, int hot, int cool, int seed) {
        Vec3 d = dir.lengthSqr() < 1e-6 ? Y : dir.normalize();
        for (int i = 0; i < n; i++) {
            Vec3 r = new Vec3(rnd(seed, i * 3) - 0.5, rnd(seed, i * 3 + 1) - 0.5, rnd(seed, i * 3 + 2) - 0.5).scale(2 * spread);
            Vec3 v = d.add(r).normalize().scale(speed * (0.5f + rnd(seed, i + 70)));
            int l = (int) (life * (0.6f + 0.6f * rnd(seed, i + 140)));
            add(STREAK, ALONG, c, v, 0.018f, size * (0.6f + 0.6f * rnd(seed, i + 210)), size * 0.3f, 0, 0,
                    delay + (int) (2 * rnd(seed, i + 280)), l, hot, cool, 1f, 0.3f);
        }
    }

    /** Soft twinkles hanging in the air around c. */
    static void glints(Vec3 c, float radius, int n, float size, int delay, int life, int hot, int cool, int seed) {
        for (int i = 0; i < n; i++) {
            Vec3 p = c.add((rnd(seed, i * 3) - 0.5) * 2 * radius, (rnd(seed, i * 3 + 1) - 0.5) * 2 * radius, (rnd(seed, i * 3 + 2) - 0.5) * 2 * radius);
            add(SPARK, BILL, p, new Vec3(0, 0.01 + 0.02 * rnd(seed, i + 40), 0), 0, size * 0.3f, size, rnd(seed, i + 80) * Mth.TWO_PI, 0.06f,
                    delay + (int) (life * 0.5f * rnd(seed, i + 120)), life, hot, cool, 1f, 0.5f);
        }
    }

    /** A puff of smoke that swells, rises and thins. col is the smoke colour (it takes the world's light). */
    static void smoke(Vec3 c, Vec3 vel, float s0, float s1, int delay, int life, int col, float a, int seed) {
        add(SMOKE, BILL, c, vel, -0.002f, s0, s1, rnd(seed, 1) * Mth.TWO_PI, (rnd(seed, 2) - 0.5f) * 0.04f, delay, life, col, col, a, 0);
    }

    /** The whole hit in one call: flare, standing pulse, ground shock, spark spray, a smoke ring. */
    static void impact(Vec3 c, Vec3 dir, float size, int hot, int cool, int seed) {
        flareA(c, Math.min(3f, size * 1.6f), 0, 5, 0xFFFFFF, hot, 0.55f);
        flare(c, Math.min(2.4f, size * 1.1f), 1, 11, hot, cool);
        pulse(c, size * 0.3f, size * 2.4f, 0, 8, hot, cool, 0.8f);
        Minecraft mc = Minecraft.getInstance();
        double g = mc.level == null ? Double.NaN : FxPhysics.groundBelow(mc.level, c.add(0, 0.5, 0));
        if (!Double.isNaN(g) && c.y - g < 2.5) shock(new Vec3(c.x, g, c.z), size * 0.4f, size * 3.2f, 1, 12, hot, cool, 0.7f);
        sparks(c, dir, 0.7f, 0.35f * size, 10 + (int) (size * 4), 0.45f * size, 0, 14, 0xFFFFFF, hot, seed);
        for (int i = 0; i < 5; i++) {
            float ang = (i + rnd(seed, i + 400)) * Mth.TWO_PI / 5;
            smoke(c.add(Mth.cos(ang) * 0.3 * size, -0.2 * size, Mth.sin(ang) * 0.3 * size), new Vec3(Mth.cos(ang) * 0.03, 0.02, Mth.sin(ang) * 0.03),
                    0.5f * size, 1.6f * size, 2, 26, 0x9A9A9A, 0.45f, seed + i);
        }
    }

    /** A crown of liquid thrown up from c, facing the camera, base on the ground. */
    static void splash(Vec3 c, float size, int delay, int life, int hot, int cool) {
        size = Math.min(size, 2.2f);
        add(SPLASH, BILL, c.add(0, size * 0.55, 0), new Vec3(0, 0.01, 0), 0, size * 0.5f, size, 0, 0, delay, life, hot, cool, 0.5f, 0);
    }

    /** Ghost wisps curling up from c. */
    static void wisps(Vec3 c, float radius, int n, float size, int delay, int life, int hot, int cool, int seed) {
        for (int i = 0; i < n; i++) {
            float ang = rnd(seed, i) * Mth.TWO_PI, r = radius * rnd(seed, i + 30);
            add(WISP, BILL, c.add(Mth.cos(ang) * r, 0.2, Mth.sin(ang) * r), new Vec3(0, 0.035 + 0.03 * rnd(seed, i + 60), 0), -0.0004f,
                    size * 0.6f, size * 1.3f, (rnd(seed, i + 90) - 0.5f) * 0.6f, (rnd(seed, i + 120) - 0.5f) * 0.02f,
                    delay + (int) (life * 0.4f * rnd(seed, i + 150)), life, hot, cool, 0.85f, 0.2f);
        }
    }

    /** A tear in space standing at c: opens wide, then seals. */
    static void rift(Vec3 c, float size, int delay, int life, int hot, int cool) {
        add(RIFT, BILL, c, Vec3.ZERO, 0, size * 0.2f, Math.min(size, 3.2f), 0, 0, delay, life, hot, cool, 0.7f, 0.25f);
    }

    /** A great yantra unrolled on the ground, turning as it burns out. */
    static void yantra(Vec3 c, float size, int delay, int life, int hot, int cool, float a) {
        add(YANTRA, FLAT, c.add(0, 0.04, 0), Vec3.ZERO, 0, size * 0.6f, size, rnd((int) (c.x * 3 + c.z), 9) * Mth.TWO_PI, 0.012f, delay, life, hot, cool, a, 0.08f);
    }

    /** An anime impact frame: speed lines out of a white core, a few ticks of pure punch. */
    static void burst(Vec3 c, float size, int delay, int life, int hot, int cool) {
        size = Math.min(size, 2.4f);
        add(BURST, BILL, c, Vec3.ZERO, 0, size * 0.7f, size * 1.4f, rnd((int) (c.y * 17), 4) * Mth.TWO_PI, 0, delay, life, hot, cool, 0.6f, 0);
    }

    // ------------------------------------------------------------------ per-origin accents, all fed from the one VFX packet
    private static final int WHITE = 0xFFFFFF;
    // Kla: living mercury, molten iron, the asura gold
    private static final int K_SILVER = 0xDDE6F0, K_CRIMSON = 0xE0283C, K_GOLD = 0xFFC861;
    // Phi Lak Son: dusk violet, moonlight
    private static final int L_VIOLET = 0x7A5CFF, L_MOON = 0xDDE3FF, L_DEEP = 0x2A1A5A;
    // Anon: lacquer gold, jade soul
    private static final int A_GOLD = 0xF0B428, A_HOT = 0xFFF0B0, A_JADE = 0x34E8A0;

    /** Painted accents layered on top of each origin's own geometry, keyed by the VFX kind. */
    static void react(net.schwarz.remanaoriginssch.neoforge.fx.FxNet.Vfx v) {
        Vec3 c = new Vec3(v.x(), v.y(), v.z()), d = new Vec3(v.dx(), v.dy(), v.dz());
        float sc = Mth.clamp(v.scale() <= 0 ? 1f : v.scale(), 0.5f, 2.5f); // skill scales run past 6: accents stay accents
        int seed = v.seed();
        switch (v.kind()) {
            // ---------------------------------------------------------------- Kla
            case LiquidFx.BURST, LiquidFx.IMPACT, LiquidFx.FIST -> {
                impact(c, d, sc, K_GOLD, K_CRIMSON, seed);
                burst(c, sc * 1.6f, 0, 4, WHITE, K_CRIMSON);
                splash(c.add(0, -0.4 * sc, 0), sc * 1.4f, 1, 12, K_SILVER, 0x6A7080);
            }
            case LiquidFx.SLASH, LiquidFx.STAFF -> {
                sparks(c, d, 0.35f, 0.4f * sc, 12, 0.4f * sc, 0, 12, WHITE, K_CRIMSON, seed);
                glints(c, 0.8f * sc, 5, 0.5f * sc, 0, 14, K_SILVER, K_CRIMSON, seed);
            }
            case LiquidFx.RING, LiquidFx.SPIKE_WAVE -> {
                shock(c, 0.5f, 4f * sc, 0, 16, K_GOLD, K_CRIMSON, 0.9f);
                shock(c, 0.3f, 2.6f * sc, 3, 14, K_SILVER, 0x404858, 0.6f);
                sparks(c, Vec3.ZERO, 1f, 0.3f * sc, 14, 0.35f * sc, 0, 14, K_GOLD, K_CRIMSON, seed);
            }
            case LiquidFx.SPIKES, LiquidFx.CRACKS -> {
                splash(c, sc * 1.2f, 0, 12, K_SILVER, 0x50586A);
                sparks(c, Y, 0.6f, 0.3f * sc, 8, 0.3f * sc, 0, 12, K_GOLD, K_CRIMSON, seed);
            }
            case LiquidFx.PILLAR, LiquidFx.COLUMN -> {
                rune(c, 3.2f * sc, 0, 40, K_GOLD, K_CRIMSON, 0.9f);
                yantra(c, 4.5f * sc, 4, 48, K_GOLD, K_CRIMSON, 0.7f);
                flare(c.add(0, 1.2, 0), 3.5f * sc, 0, 10, WHITE, K_GOLD);
                sparks(c, Y, 0.3f, 0.6f * sc, 24, 0.5f * sc, 2, 22, K_GOLD, K_CRIMSON, seed);
            }
            case LiquidFx.FLASH, LiquidFx.CONVERGE -> {
                flare(c, 2.4f * sc, 0, 9, WHITE, K_GOLD);
                pulse(c, 0.3f, 2.2f * sc, 0, 10, K_SILVER, K_CRIMSON, 0.7f);
                glints(c, 1.2f * sc, 8, 0.6f * sc, 0, 18, K_GOLD, K_CRIMSON, seed);
            }
            case LiquidFx.EMBERS -> glints(c, 1f * sc, 6, 0.35f * sc, 0, 24, K_GOLD, K_CRIMSON, seed);
            // ---------------------------------------------------------------- Phi Lak Son
            case LakSon.SEAM, LakSon.FOLD, LakSon.SEAL -> {
                rift(c.add(0, 1, 0), 2.4f * sc, 0, 18, L_MOON, L_VIOLET);
                wisps(c, 0.8f * sc, 5, 0.8f * sc, 2, 30, L_VIOLET, L_DEEP, seed);
            }
            case LakSon.CORE, LakSon.DEVOUR, LakSon.MANIFEST -> {
                rift(c.add(0, 1.2, 0), 3.5f * sc, 0, 24, L_MOON, L_VIOLET);
                pulse(c.add(0, 1, 0), 3f * sc, 0.2f, 0, 14, L_MOON, L_VIOLET, 0.8f); // an implosion: big to nothing
                wisps(c, 1.6f * sc, 10, 1f * sc, 0, 36, L_VIOLET, L_DEEP, seed); // no yantra: Lak Son already draws its own circles
            }
            case LakSon.WOUND, LakSon.DASH -> {
                sparks(c, d, 0.4f, 0.3f * sc, 8, 0.35f * sc, 0, 12, L_MOON, L_VIOLET, seed);
                wisps(c, 0.5f * sc, 3, 0.6f * sc, 0, 24, L_VIOLET, L_DEEP, seed);
            }
            case LakSon.HANDS, LakSon.ITEM_TAKE -> wisps(c, 0.6f * sc, 4, 0.7f * sc, 0, 28, L_MOON, L_VIOLET, seed);
            // ---------------------------------------------------------------- Anon
            case Anon.STOMP_FX, Anon.RAM -> {
                impact(c, Y, sc, A_GOLD, 0x8A6020, seed);
                burst(c.add(0, 0.5, 0), sc * 1.8f, 0, 4, A_HOT, A_GOLD);
            }
            case Anon.TECTONIC_FX -> {
                shock(c, 1f, 7f * sc, 0, 22, A_HOT, A_GOLD, 0.9f);
                shock(c, 0.5f, 5f * sc, 5, 20, A_GOLD, 0x4A3010, 0.7f);
                sparks(c, Y, 0.8f, 0.45f * sc, 26, 0.5f * sc, 0, 20, A_HOT, A_GOLD, seed);
            }
            case Anon.FORM_FX, Anon.REVIVE -> {
                yantra(c, 6f * sc, 0, 60, A_GOLD, A_JADE, 0.85f);
                rune(c, 4f * sc, 6, 50, A_JADE, A_GOLD, 0.7f);
                flare(c.add(0, 1.5, 0), 4f * sc, 0, 14, WHITE, A_GOLD);
                glints(c.add(0, 1.5, 0), 2.5f * sc, 16, 0.7f * sc, 0, 40, A_HOT, A_JADE, seed);
            }
            case Anon.STUN -> glints(c.add(0, 2, 0), 0.6f, 5, 0.4f, 0, 20, A_HOT, A_GOLD, seed);
            default -> { }
        }
    }

    private static int lerpArgb(float a, int c0, int c1, float t) {
        int r = (int) Mth.lerp(t, (c0 >> 16) & 0xFF, (c1 >> 16) & 0xFF), g = (int) Mth.lerp(t, (c0 >> 8) & 0xFF, (c1 >> 8) & 0xFF),
                b = (int) Mth.lerp(t, c0 & 0xFF, c1 & 0xFF);
        return (Mth.clamp((int) (a * 255), 0, 255) << 24) | (r << 16) | (g << 8) | b;
    }

    private static void vert(VertexConsumer vc, PoseStack.Pose pose, Vec3 p, Vec3 n, float u, float v, int argb, int light) {
        vc.addVertex(pose, (float) p.x, (float) p.y, (float) p.z).setColor(argb).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(pose, (float) n.x, (float) n.y, (float) n.z);
    }

    private static void draw(VertexConsumer vc, PoseStack.Pose pose, int tex, Minecraft mc, long now, float pt, Vec3 cam) {
        for (Sprite sp : SPRITES) {
            if (sp.tex != tex) continue;
            float age = now - sp.start + pt;
            if (age < 0 || age > sp.life) continue;
            float t = age / sp.life;
            float size = Mth.lerp(LiquidFx.easeOut(t), sp.s0, sp.s1);
            float fl = sp.flicker == 0 ? 1f : 1f - sp.flicker * (0.5f + 0.5f * Mth.sin(age * 2.7f + sp.start * 1.3f));
            float a = sp.a0 * fl * Math.min(1f, t * 8f) * (float) Math.pow(1f - t, 1.4);
            // drag (velocity bleeds off) and gravity, integrated in closed form so the path is smooth at any frame rate
            float drag = 1f - 0.5f * t;
            Vec3 p = sp.pos.add(sp.vel.scale(age * drag)).add(0, -0.5 * sp.grav * age * age, 0);
            Vec3 to = cam.subtract(p).normalize(), U, V;
            if (sp.mode == FLAT) {
                float r = sp.rot + sp.rotV * age, cr = Mth.cos(r), sr = Mth.sin(r);
                U = new Vec3(cr, 0, sr).scale(size);
                V = new Vec3(-sr, 0, cr).scale(size);
            } else if (sp.mode == ALONG) {
                Vec3 v = sp.vel.scale(drag).add(0, -sp.grav * age, 0);
                Vec3 side = v.cross(to);
                if (side.lengthSqr() < 1e-8) continue;
                float len = Math.max(size, (float) v.length() * 3.5f);
                U = v.normalize().scale(len);                      // the streak's long axis (texture u)
                V = side.normalize().scale(size * 0.22f);
                p = p.subtract(U.scale(0.5));                        // tail trails behind the head
            } else {
                Vec3 rt = to.cross(Y);
                rt = rt.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : rt.normalize();
                Vec3 up = rt.cross(to).normalize();
                float r = sp.rot + sp.rotV * age, cr = Mth.cos(r), sr = Mth.sin(r);
                U = rt.scale(cr).add(up.scale(sr)).scale(size);
                V = up.scale(cr).subtract(rt.scale(sr)).scale(size);
            }
            int argb = lerpArgb(a, sp.col0, sp.col1, Math.min(1f, t * 1.6f));
            int light = tex == SMOKE ? LevelRenderer.getLightColor(mc.level, BlockPos.containing(p)) : LightTexture.FULL_BRIGHT;
            Vec3 n = sp.mode == FLAT ? Y : to;
            vert(vc, pose, p.subtract(U).subtract(V), n, 0, 1, argb, light);
            vert(vc, pose, p.add(U).subtract(V), n, 1, 1, argb, light);
            vert(vc, pose, p.add(U).add(V), n, 1, 0, argb, light);
            vert(vc, pose, p.subtract(U).add(V), n, 0, 0, argb, light);
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (!net.schwarz.remanaoriginssch.neoforge.logic.Fx.EXTRA_VFX || e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || SPRITES.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        long now = mc.level.getGameTime();
        float pt = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 cam = e.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        PoseStack ps = e.getPoseStack();
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose pose = ps.last();
        RenderType smokeRt = GlowRender.smoke(TEX[SMOKE]); // smoke first, so the light lands on top of it
        draw(buffers.getBuffer(smokeRt), pose, SMOKE, mc, now, pt, cam);
        buffers.endBatch(smokeRt);
        for (int tex = 0; tex < TEX.length; tex++) {
            if (tex == SMOKE) continue;
            RenderType rt = GlowRender.additive(TEX[tex]);
            draw(buffers.getBuffer(rt), pose, tex, mc, now, pt, cam);
            buffers.endBatch(rt);
        }
        ps.popPose();
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            SPRITES.clear();
            return;
        }
        long now = mc.level.getGameTime();
        SPRITES.removeIf(sp -> now - sp.start > sp.life + 1);
    }
}
