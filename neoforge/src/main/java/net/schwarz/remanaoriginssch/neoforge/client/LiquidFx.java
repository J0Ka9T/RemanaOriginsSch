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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;

/**
 * All of Kla's VFX, drawn as geometry: glossy black liquid iron (tubes / ribbons with a specular stripe)
 * and full-bright molten accents. Kinds match logic.Fx.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class LiquidFx {
    static final int HAND = 0, COAT = 1, BURST = 2, SLASH = 3, RING = 4, SPIKES = 5, TRAIL = 6,
            MARK = 7, CONVERGE = 8, ABSORB = 9, SHELL = 10, FLASH = 11,
            CRACKS = 12, SPIKE_WAVE = 13, CHAIN = 14, VEINS = 15, PILLAR = 16, EMBERS = 17, COLUMN = 18, IMPACT = 19,
            STAFF = 20, FIST = 21, DRIP = 22;
    /** Vertex tint (ARGB) for the next draws; molten shapes cool by tinting the texture darker. */
    static int tint = 0xFFFFFFFF;
    /** Liquid shading: 0 = off (glow layer), 1 = world space (view from {@link #cam}), 2 = view space (camera at origin). */
    static int shade = 0;
    static Vec3 cam = Vec3.ZERO;
    /** Liquid within ~2 blocks of the camera turns see-through instead of walling off the view. */
    static boolean nearFade;
    private static final Vec3 KEY_LIGHT = new Vec3(0.35, 0.85, 0.4).normalize();   // cold silver highlight
    private static final Vec3 FILL_LIGHT = new Vec3(-0.5, -0.3, -0.6).normalize(); // crimson bounce from below
    static final ResourceLocation LIQUID = ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "textures/misc/liquid_iron_ripple.png");
    static final ResourceLocation MOLTEN = ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "textures/misc/molten.png");
    static final ResourceLocation GLOW = ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "textures/misc/glow.png");
    /** Sky colour reflected by the mercury this frame (dark at night, blue at noon). */
    private static float skyR = 0.5f, skyG = 0.65f, skyB = 1f, horR = 0.8f, horG = 0.85f, horB = 1f, ftime;
    private static final int SIDES = 12, SEGS = 14;
    private static final int FULL = LightTexture.FULL_BRIGHT;

    private record Effect(FxNet.Vfx v, long start) {
        Vec3 at() { return new Vec3(v.x(), v.y(), v.z()); }
        Vec3 dir() { return new Vec3(v.dx(), v.dy(), v.dz()); }
    }

    private static final List<Effect> EFFECTS = new ArrayList<>();

    private LiquidFx() {}

    static void spawn(FxNet.Vfx v) {
        if (v.kind() >= 30 && !ClientFx.ANON_LS_VFX) return; // Anon (50+) / Phi Lak Son (30+) VFX off
        ArkomFx.react(v);
        SpriteFx.react(v);
        if (v.kind() >= 50) { // Anon
            AnonFx.spawn(v);
            return;
        }
        if (v.kind() >= 30) { // Phi Lak Son
            LakSonFx.spawn(v);
            return;
        }
        var level = Minecraft.getInstance().level;
        if (level != null && EFFECTS.size() < 256 && (net.schwarz.remanaoriginssch.neoforge.logic.Fx.EXTRA_VFX || v.kind() == SLASH || v.kind() == HAND))
            EFFECTS.add(new Effect(v, level.getGameTime()));
        if (v.entityId() >= 0) LiquidAura.agitate(v.entityId(), v.kind() == ABSORB ? 0.15f : 1f);
        FxPhysics.react(v);
    }

    private static float progress(Effect fx, long now, float pt) {
        float t = (now - fx.start + pt) / Math.max(1, fx.v.ticks());
        return t > 1f ? -1f : Math.max(0f, t);
    }

    /** Small per-instance random in [0,1). */
    static float rnd(int seed, int k) {
        int h = seed * 0x9E3779B1 + k * 0x85EBCA77;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        h ^= h >>> 12;
        return (h & 0xFFFF) / 65536f;
    }

    static float easeOut(float t) {
        return 1f - (1f - t) * (1f - t) * (1f - t);
    }

    static float easeOutBack(float t) {
        float c1 = 1.70158f, c3 = c1 + 1f, u = t - 1f;
        return 1f + c3 * u * u * u + c1 * u * u;
    }

    // ------------------------------------------------------------------ world rendering
    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        long now = mc.level.getGameTime();
        float pt = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        EFFECTS.removeIf(fx -> progress(fx, now, 1f) < 0f);

        Vec3 cp = e.getCamera().getPosition();
        cam = cp;
        Vec3 sky = mc.level.getSkyColor(cp, pt);
        skyR = (float) sky.x;
        skyG = (float) sky.y;
        skyB = (float) sky.z;
        ftime = now + pt;
        Vec3 fog = new Vec3(skyR, skyG, skyB).lerp(new Vec3(1, 1, 1), 0.55); // the horizon is paler than the zenith
        horR = (float) fog.x;
        horG = (float) fog.y;
        horB = (float) fog.z;
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer liquid = buffers.getBuffer(RenderType.entityTranslucent(LIQUID));
        PoseStack ps = e.getPoseStack();
        ps.pushPose();
        ps.translate(-cp.x, -cp.y, -cp.z);
        PoseStack.Pose pose = ps.last();
        List<Effect> glow = new ArrayList<>();
        shade = 1;
        nearFade = !mc.options.getCameraType().isFirstPerson(); // your own first-person blades are meant to be close
        SwingFx.drawLiquid(liquid, pose, mc, pt);
        if (net.schwarz.remanaoriginssch.neoforge.logic.Fx.EXTRA_VFX) FxPhysics.drawLiquid(liquid, pose, mc, pt);
        for (Effect fx : EFFECTS) {
            float t = progress(fx, now, pt);
            if (t < 0f) continue;
            if (fx.v.kind() == HAND && fx.v.entityId() == (mc.player == null ? -2 : mc.player.getId())
                    && mc.options.getCameraType().isFirstPerson()) continue; // drawn in hand
            drawLiquid(liquid, pose, fx, t, pt, mc);
            glow.add(fx);
        }
        shade = 0;
        nearFade = false;
        buffers.endBatch(RenderType.entityTranslucent(LIQUID));
        if (net.schwarz.remanaoriginssch.neoforge.logic.Fx.EXTRA_VFX) {
            FxPhysics.drawDebris(ps, buffers, mc, pt);
            GroundWave.render(ps, buffers, mc, pt);
        }
        buffers.endBatch();
        VertexConsumer molten = buffers.getBuffer(RenderType.entityTranslucentEmissive(MOLTEN));
        SwingFx.drawGlow(molten, pose);
        for (Effect fx : glow) drawMolten(molten, pose, fx, progress(fx, now, pt), pt, mc);
        buffers.endBatch(RenderType.entityTranslucentEmissive(MOLTEN));
        // soft light: halos (fake bloom), light pooled on the ground, sparks
        VertexConsumer halo = buffers.getBuffer(GlowRender.ADDITIVE);
        if (net.schwarz.remanaoriginssch.neoforge.logic.Fx.EXTRA_VFX) FxPhysics.drawGlow(halo, pose, cp, pt);
        SwingFx.drawHalo(halo, pose);
        for (Effect fx : glow) drawHalo(halo, pose, fx, progress(fx, now, pt));
        buffers.endBatch(GlowRender.ADDITIVE);
        ps.popPose();
    }

    /** Glow pass per effect: soft crimson halos on the hot parts. */
    private static void drawHalo(VertexConsumer vc, PoseStack.Pose pose, Effect fx, float t) {
        if (t < 0f) return;
        FxNet.Vfx v = fx.v;
        Vec3 at = fx.at();
        switch (v.kind()) {
            case COLUMN -> {
                if (v.scale() >= 0.5f) return;
                float h = v.aux() * easeOut(Math.min(1f, t * 3f));
                float a = 0.22f * Math.min(1f, (1f - t) * 4f) * (0.8f + 0.2f * Mth.sin(t * 60f));
                FxPhysics.beam(vc, pose, at, at.add(0, h, 0), 0.32f, FxPhysics.argb(a, FxPhysics.CRIMSON), cam);
            }
            case MARK -> FxPhysics.groundQuad(vc, pose, at.add(0, 0.05, 0), v.scale() * 1.1f,
                    FxPhysics.argb(0.12f + 0.18f * t, FxPhysics.DEEP));
            case SLASH -> {
                float fade = t < 0.45f ? 1f : 1f - (t - 0.45f) / 0.55f;
                Vec3 f = new Vec3(v.dx(), 0, v.dz());
                f = f.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : f.normalize();
                float tilt = v.dy() * Mth.DEG_TO_RAD;
                Vec3 up = new Vec3(0, Mth.cos(tilt), 0).add(f.cross(new Vec3(0, 1, 0)).scale(Mth.sin(tilt)));
                Vec3 s = up.cross(f).normalize();
                float half = v.aux();
                float lead = -half + 2 * half * easeOut(Math.min(1f, t * 2.2f));
                for (int i = 0; i < 6; i++) {
                    float ang = lead - i * half * 0.22f;
                    if (ang < -half) break;
                    Vec3 p = at.add(f.scale(Mth.cos(ang) * v.scale())).add(s.scale(Mth.sin(ang) * v.scale()));
                    FxPhysics.billboard(vc, pose, p, 0.55f * (1f - i / 7f), FxPhysics.argb(0.22f * fade, FxPhysics.CRIMSON), cam);
                }
            }
            case EMBERS, CRACKS -> { }
            default -> { }
        }
    }

    /** First-person HAND effect, drawn from the hand render with the arm pose applied. */
    static void renderInHand(PoseStack ps, MultiBufferSource buffers, int light, int playerId) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        long now = mc.level.getGameTime();
        float pt = mc.getTimer().getGameTimeDeltaPartialTick(false);
        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucent(LIQUID));
        shade = 2;
        for (Effect fx : EFFECTS) {
            if (fx.v.kind() != HAND || fx.v.entityId() != playerId) continue;
            float t = progress(fx, now, pt);
            if (t < 0f) continue;
            handBurst(vc, ps.last(), new Vec3(0, 0.05, 0), new Vec3(0, 0.75, -0.66).normalize(), new Vec3(1, 0, 0),
                    t, fx.v.seed(), light, 0.8f);
        }
        shade = 0;
    }

    private static int light(Minecraft mc, Vec3 p) {
        return LevelRenderer.getLightColor(mc.level, BlockPos.containing(p));
    }

    static Vec3 handOf(LivingEntity le, float pt) {
        float yaw = Mth.rotLerp(pt, le.yBodyRotO, le.yBodyRot) * Mth.DEG_TO_RAD;
        Vec3 fwd = new Vec3(-Mth.sin(yaw), 0, Mth.cos(yaw));
        Vec3 right = new Vec3(-Mth.cos(yaw), 0, -Mth.sin(yaw));
        return le.getPosition(pt).add(0, le.getBbHeight() * 0.58, 0).add(right.scale(0.36)).add(fwd.scale(0.22));
    }

    // ------------------------------------------------------------------ liquid layer
    private static void drawLiquid(VertexConsumer vc, PoseStack.Pose pose, Effect fx, float t, float pt, Minecraft mc) {
        FxNet.Vfx v = fx.v;
        Entity ent = v.entityId() >= 0 ? mc.level.getEntity(v.entityId()) : null;
        Vec3 at = fx.at();
        int seed = v.seed();
        switch (v.kind()) {
            case HAND -> {
                if (!(ent instanceof LivingEntity le)) return;
                float yaw = Mth.rotLerp(pt, le.yBodyRotO, le.yBodyRot) * Mth.DEG_TO_RAD;
                Vec3 fwd = new Vec3(-Mth.sin(yaw), 0, Mth.cos(yaw));
                Vec3 right = new Vec3(-Mth.cos(yaw), 0, -Mth.sin(yaw));
                Vec3 hand = handOf(le, pt);
                handBurst(vc, pose, hand, fwd.scale(0.8).add(0, 0.6, 0).normalize(), right, t, seed, light(mc, hand), 1f);
            }
            case COAT -> {
                Vec3 base = ent != null ? ent.getPosition(pt) : at;
                float h = ent != null ? ent.getBbHeight() : 1.8f;
                if (v.scale() < 0) meltDown(vc, pose, base, h, t, seed, light(mc, base));
                else coat(vc, pose, base, h, t, seed, light(mc, base));
            }
            case BURST -> splash(vc, pose, at, v.scale(), t, seed, light(mc, at));
            case SLASH -> slash(vc, pose, at, fx.dir(), v.scale(), v.aux(), t, light(mc, at), false);
            case RING -> ring(vc, pose, at, v.scale(), t, light(mc, at), false);
            case SPIKES -> spikes(vc, pose, at, v.scale(), v.aux(), (int) v.dx(), t, seed, light(mc, at));
            case TRAIL -> trail(vc, pose, at, at.add(fx.dir()), t, light(mc, at), false);
            case MARK -> ring(vc, pose, at, v.scale(), 0.35f, light(mc, at), false);
            case CONVERGE -> converge(vc, pose, at, v.scale(), t, seed, light(mc, at));
            case ABSORB -> {
                if (ent == null) return;
                Vec3 end = ent.getPosition(pt).add(0, 0.08, 0);
                absorb(vc, pose, at, end, t, seed, light(mc, end.add(0, 0.5, 0)));
            }
            case CRACKS -> cracks(vc, pose, at, v.scale(), (int) v.aux(), t, v.ticks(), seed, light(mc, at), false);
            case SPIKE_WAVE -> spikeWave(vc, pose, at, fx.dir(), v.scale(), v.aux(), t, seed, light(mc, at));
            case CHAIN -> {
                Entity other = mc.level.getEntity((int) v.aux());
                Vec3 from = ent instanceof LivingEntity le ? handOf(le, pt) : at;
                Vec3 to = other != null ? other.getPosition(pt).add(0, other.getBbHeight() * 0.55, 0) : at;
                chain(vc, pose, from, to, t, seed, light(mc, from));
            }
            case VEINS -> veins(vc, pose, at, at.add(fx.dir()), v.scale() < 0, t, seed, light(mc, at), false);
            case PILLAR -> pillar(vc, pose, at, v.scale(), v.aux(), t, seed, light(mc, at));
            case COLUMN -> {
                if (v.scale() >= 0.5f) geyser(vc, pose, at, v.scale(), v.aux(), t, seed, light(mc, at));
            }
            case IMPACT -> impact(vc, pose, at, fx.dir(), v.scale(), t, seed, light(mc, at));
            case STAFF -> {
                if (ent instanceof LivingEntity le) giantStaff(vc, pose, le, at, (int) v.dx(), (int) v.dy(), t * v.ticks(), pt, light(mc, at), false);
            }
            case FIST -> {
                if (ent instanceof LivingEntity le) giantFist(vc, pose, le, at, (int) v.dx(), t * v.ticks(), pt, light(mc, le.position().add(0, 1, 0)), false);
            }
            case SHELL -> {
                if (ent == null) return;
                shell(vc, pose, ent.getPosition(pt), ent.getBbHeight(), t, seed, light(mc, ent.position()), ent.tickCount + pt);
            }
            default -> { }
        }
    }

    // ------------------------------------------------------------------ molten (glowing) layer
    private static void drawMolten(VertexConsumer vc, PoseStack.Pose pose, Effect fx, float t, float pt, Minecraft mc) {
        if (t < 0f) return;
        FxNet.Vfx v = fx.v;
        Vec3 at = fx.at();
        switch (v.kind()) {
            case SLASH -> slash(vc, pose, at, fx.dir(), v.scale(), v.aux(), t, FULL, true);
            case RING -> ring(vc, pose, at, v.scale(), t, FULL, true);
            case TRAIL -> trail(vc, pose, at, at.add(fx.dir()), t, FULL, true);
            case MARK -> { // steady outer circle + inner circle closing in = "it lands here, now"
                int a = (int) (170 + 60 * Mth.sin((mc.level.getGameTime() + pt) * 0.6f));
                flatRing(vc, pose, at.add(0, 0.06, 0), v.scale() - 0.12f, v.scale(), a, FULL);
                float r = Math.max(0.1f, v.scale() * (1f - t));
                flatRing(vc, pose, at.add(0, 0.07, 0), r - 0.08f, r, 230, FULL);
            }
            case CRACKS -> cracks(vc, pose, at, v.scale(), (int) v.aux(), t, v.ticks(), v.seed(), FULL, true);
            case VEINS -> veins(vc, pose, at, at.add(fx.dir()), v.scale() < 0, t, v.seed(), FULL, true);
            case ABSORB -> {
                Entity ent = mc.level.getEntity(v.entityId());
                if (ent == null) return;
                Vec3 end = ent.getPosition(pt).add(0, 0.08, 0);
                Vec3 ctrl = at.lerp(end, 0.5).add(0, 0.9 + rnd(v.seed(), 1), 0);
                blob(vc, pose, bezier(at, ctrl, end, Math.min(1f, t * 1.25f)), new Vec3(0, 1, 0), 0.05f, FULL, 255);
            }
            case EMBERS -> {
                Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
                Entity ent = v.entityId() >= 0 ? mc.level.getEntity(v.entityId()) : null;
                Vec3 base = ent != null ? ent.getPosition(pt) : at;
                if (base.distanceToSqr(cam) < 32 * 32) embers(vc, pose, base, v.scale(), (int) v.aux(), t, v.ticks(), v.seed(), cam);
            }
            case COLUMN -> {
                if (v.scale() < 0.5f) column(vc, pose, at, v.aux(), t);
            }
            case STAFF -> {
                if (mc.level.getEntity(v.entityId()) instanceof LivingEntity le)
                    giantStaff(vc, pose, le, at, (int) v.dx(), (int) v.dy(), t * v.ticks(), pt, FULL, true);
            }
            case FIST -> {
                if (mc.level.getEntity(v.entityId()) instanceof LivingEntity le)
                    giantFist(vc, pose, le, at, (int) v.dx(), t * v.ticks(), pt, FULL, true);
            }
            case SPIKES -> { // glowing cracks at each spike root
                float g = t < 0.2f ? t / 0.2f : 1f - Math.max(0f, (t - 0.6f) / 0.4f);
                for (int i = 0; i < (int) v.dx(); i++) {
                    Vec3 p = spikeBase(at, v.scale(), v.seed(), i);
                    flatRing(vc, pose, p.add(0, 0.05, 0), 0.05f, 0.32f * g + 0.05f, (int) (200 * g), FULL);
                }
            }
            default -> { }
        }
    }

    // ------------------------------------------------------------------ shapes
    /** Tendrils spiral out of the fist along the weapon axis, then retract; a blob swells at the fist. */
    private static void handBurst(VertexConsumer vc, PoseStack.Pose pose, Vec3 hand, Vec3 axis, Vec3 right,
                                  float t, int seed, int light, float size) {
        // no tendrils: the metal wells up in the fist as a wobbling bulb of mercury and is drawn back in
        Vec3 side = axis.cross(right).normalize();
        float swell = Mth.sin(Mth.PI * Math.min(1f, t * 1.3f));
        for (int k = 0; k < 3; k++) {
            float a = k * Mth.TWO_PI / 3 + t * 7f + rnd(seed, k) * 2f;
            Vec3 off = right.scale(Mth.cos(a) * 0.05 * size).add(side.scale(Mth.sin(a) * 0.05 * size)).add(axis.scale(0.04 * k * size));
            blob(vc, pose, hand.add(off.scale(swell)), axis, (0.09f + 0.03f * Mth.sin(t * 20f + k)) * size * swell, light, 255);
        }
        blob(vc, pose, hand, axis, 0.13f * size * swell, light, 255);
    }

    /** Liquid metal rises up the body as one sleeve (no strands): a rippling skin climbing from the feet, rounded lip on top. */
    private static void coat(VertexConsumer vc, PoseStack.Pose pose, Vec3 base, float height, float t, int seed, int light) {
        // a single ring of mercury surges up the body and is drawn in at the crown (no sleeve round the body)
        float y = easeOut(Math.min(1f, t * 1.5f)) * height;
        float fade = 1f - Math.max(0f, (t - 0.55f) / 0.45f);
        if (fade <= 0f) return;
        float r = 0.42f - 0.12f * (y / height);
        ringTube(vc, pose, base.add(0, y, 0), r, 0.06f * fade + 0.01f, light);
        ringTube(vc, pose, base.add(0, y * 0.75f, 0), r * 1.05f, 0.03f * fade, light);
    }

    /** Mercury crown: a thin sheet flares up out of the impact and its rim breaks into beaded points (drops: FxPhysics). */
    private static void splash(VertexConsumer vc, PoseStack.Pose pose, Vec3 at, float scale, float t, int seed, int light) {
        float grow = easeOut(Math.min(1f, t * 1.6f));
        float rise = Mth.sin(Mth.PI * Math.min(1f, t * 1.25f));
        float r0 = (0.12f + 0.45f * grow) * scale, hgt = 0.55f * scale * rise;
        float fade = 1f - Math.max(0f, (t - 0.55f) / 0.45f);
        if (hgt > 0.02f) {
            float[] h = {0f, hgt * 0.45f, hgt * 0.85f, hgt};
            float[] r = {r0 * 0.55f, r0 * 0.85f, r0 * 1.12f, r0 * 1.25f};
            int a = (int) (240 * fade);
            lathe(vc, pose, at, h, r, new int[]{a, a, (int) (a * 0.9f), (int) (a * 0.7f)}, seed, 0.18f, 5, light);
            int pts = 9;
            for (int k = 0; k < pts; k++) { // crown points, each ending in a bead about to fly off
                float ang = (k + rnd(seed, k) * 0.5f) * Mth.TWO_PI / pts;
                Vec3 d = new Vec3(Mth.cos(ang), 0, Mth.sin(ang));
                Vec3 rim = at.add(d.scale(r0 * 1.25f)).add(0, hgt, 0);
                float len = (0.12f + 0.1f * rnd(seed, k + 9)) * scale * rise;
                Vec3 tip = rim.add(d.scale(len * 0.5)).add(0, len, 0);
                tube(vc, pose, new Vec3[]{rim, rim.lerp(tip, 0.6), tip}, new float[]{0.03f * scale * fade + 0.004f, 0.018f * scale + 0.003f, 0.004f}, light, 255);
                blob(vc, pose, tip, new Vec3(0, 1, 0), 0.035f * scale * fade, light, 255);
            }
        }
        blob(vc, pose, at, new Vec3(0, 1, 0), 0.22f * scale * (1 - t) * (1 - t), light, 255);
    }

    /** Crescent ribbon swept around {@code origin}; molten = thin glowing leading edge. */
    private static void slash(VertexConsumer vc, PoseStack.Pose pose, Vec3 origin, Vec3 dirTilt, float radius,
                              float half, float t, int light, boolean molten) {
        Vec3 f = new Vec3(dirTilt.x, 0, dirTilt.z);
        f = f.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : f.normalize();
        float tilt = (float) dirTilt.y * Mth.DEG_TO_RAD;
        Vec3 up = new Vec3(0, Mth.cos(tilt), 0).add(f.cross(new Vec3(0, 1, 0)).scale(Mth.sin(tilt)));
        Vec3 s = up.cross(f).normalize();
        float lead = -half + 2 * half * easeOut(Math.min(1f, t * 2.2f));
        float span = 2 * half * 0.8f;
        float tail = Math.max(-half, lead - span);
        int fade = (int) (255 * (t < 0.45f ? 1f : 1f - (t - 0.45f) / 0.55f));
        int n = 24;
        Vec3[] a = new Vec3[n + 1], b = new Vec3[n + 1];
        int[] al = new int[n + 1];
        for (int i = 0; i <= n; i++) {
            float u = i / (float) n;
            float ang = tail + (lead - tail) * u;
            Vec3 dir = f.scale(Mth.cos(ang)).add(s.scale(Mth.sin(ang)));
            float width = radius * 0.55f * tear(u);
            float rOut = molten ? radius * 1.02f : radius;
            float rIn = molten ? radius * 0.94f : radius - width;
            a[i] = origin.add(dir.scale(rIn));
            b[i] = origin.add(dir.scale(rOut));
            al[i] = (int) (fade * u);
        }
        if (molten) {
            ribbon(vc, pose, a, b, al, up, light);
            return;
        }
        for (int i = 0; i < n; i++) { // motion smear: solid at the cutting edge, fading to nothing inside
            vertex(vc, pose, a[i], up, 0.15f, i / (float) n, light, 0);
            vertex(vc, pose, b[i], up, 0.85f, i / (float) n, light, al[i]);
            vertex(vc, pose, b[i + 1], up, 0.85f, (i + 1) / (float) n, light, al[i + 1]);
            vertex(vc, pose, a[i + 1], up, 0.15f, (i + 1) / (float) n, light, 0);
        }
        float[] er = new float[n + 1], br = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float u = i / (float) n;
            float body = tear(u) * fade / 255f;
            er[i] = 0.1f * radius / 3f * body + 0.004f;    // rounded cutting edge
            br[i] = 0.17f * radius / 3f * body + 0.004f;   // rolled back edge: the blade has volume
        }
        tube(vc, pose, b, er, light, 255);
    }

    /** Blade profile: thin at the root, swelling to a belly at ~60%, then drawn to a needle tip (a crescent / teardrop). */
    static float tear(float u) {
        u = Mth.clamp(u, 0f, 1f);
        return (float) (Math.pow(u, 0.6) * Math.pow(1f - u, 0.35) / 0.535);
    }

    /** Shockwave: flat liquid band + a short crest wall; molten = thin glowing inner edge. */
    private static void ring(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, float radius, float t, int light, boolean molten) {
        float r = radius * easeOut(t);
        float w = 0.7f * (1 - t) + 0.12f;
        int a = (int) (255 * (1 - t));
        if (molten) {
            flatRing(vc, pose, c.add(0, 0.07, 0), Math.max(0, r - w), Math.max(0.05f, r - w + 0.12f), a, light);
            return;
        }
        int n = 40;
        Vec3[] crest = new Vec3[n + 1];
        float[] cr = new float[n + 1];
        float k = Math.min(1f, radius / 3f);
        for (int i = 0; i <= n; i++) {
            float ang = i * Mth.TWO_PI / n;
            crest[i] = c.add(Mth.cos(ang) * r, 0.06 + 0.1 * (1 - t) * k, Mth.sin(ang) * r);
            cr[i] = (0.16f * (1 - t) * k + 0.02f) * (1f + 0.25f * Mth.sin(ang * 7f + t * 9f));
        }
        tube(vc, pose, crest, cr, light, 255);
        Vec3[] lo = new Vec3[n + 1], hi = new Vec3[n + 1];
        int[] al = new int[n + 1];
        float h = 0.55f * (1 - t) * Math.min(1f, radius / 3f);
        for (int i = 0; i <= n; i++) {
            float ang = i * Mth.TWO_PI / n;
            Vec3 d = new Vec3(Mth.cos(ang), 0, Mth.sin(ang));
            lo[i] = c.add(d.scale(r));
            hi[i] = c.add(d.scale(r - w * 0.4f)).add(0, h, 0);
            al[i] = a;
        }
        ribbon(vc, pose, lo, hi, al, new Vec3(0, 1, 0), light);
    }

    static void flatRing(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, float rIn, float rOut, int alpha, int light) {
        int n = 40;
        Vec3[] a = new Vec3[n + 1], b = new Vec3[n + 1];
        int[] al = new int[n + 1];
        for (int i = 0; i <= n; i++) {
            float ang = i * Mth.TWO_PI / n;
            Vec3 d = new Vec3(Mth.cos(ang), 0, Mth.sin(ang));
            a[i] = c.add(d.scale(Math.max(0, rIn)));
            b[i] = c.add(d.scale(rOut));
            al[i] = Mth.clamp(alpha, 0, 255);
        }
        ribbon(vc, pose, a, b, al, new Vec3(0, 1, 0), light);
    }

    static Vec3 spikeBase(Vec3 c, float radius, int seed, int i) {
        float ang = rnd(seed, i * 3) * Mth.TWO_PI;
        float d = radius * Mth.sqrt(0.15f + 0.85f * rnd(seed, i * 3 + 1));
        return c.add(Mth.cos(ang) * d, 0, Mth.sin(ang) * d);
    }

    /** Spikes shoot up (with overshoot), hold, then melt back into the ground. */
    private static void spikes(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, float radius, float height, int count,
                               float t, int seed, int light) {
        for (int i = 0; i < count; i++) {
            float delay = rnd(seed, i * 3 + 2) * 0.15f;
            float tt = Mth.clamp((t - delay) / (1f - delay), 0f, 1f);
            float g = tt < 0.25f ? easeOutBack(tt / 0.25f) : tt > 0.65f ? 1f - (tt - 0.65f) / 0.35f : 1f;
            if (g <= 0.01f) continue;
            Vec3 base = spikeBase(c, radius, seed, i);
            Vec3 out = base.subtract(c);
            out = out.lengthSqr() < 1e-4 ? Vec3.ZERO : out.normalize();
            float h = height * (0.55f + 0.45f * rnd(seed, i * 7 + 5)) * g;
            Vec3 tip = base.add(out.scale(h * 0.35f)).add(0, h, 0);
            Vec3[] pts = new Vec3[7];
            float[] rad = new float[7];
            for (int k = 0; k < 7; k++) {
                float s = k / 6f;
                pts[k] = base.lerp(tip, s).add(0, -0.15f * (1 - s), 0);
                rad[k] = 0.24f * (1 - s) * (0.7f + 0.3f * g) + 0.005f;
            }
            tube(vc, pose, pts, rad, light, 255);
        }
    }

    private static void trail(VertexConsumer vc, PoseStack.Pose pose, Vec3 a, Vec3 b, float t, int light, boolean molten) {
        if (!molten) { // a thick liquid wake that thins from the head back and drains away
            int n = 16;
            Vec3[] pts = new Vec3[n + 1];
            float[] rad = new float[n + 1];
            for (int i = 0; i <= n; i++) {
                float u = i / (float) n;
                pts[i] = a.lerp(b, u).add(0, -0.25 * t * Mth.sin(Mth.PI * u), 0);
                rad[i] = (0.07f + 0.3f * u * u) * (1f - t) + 0.004f;
            }
            tube(vc, pose, pts, rad, light, 255);
            Vec3 ax = b.subtract(a);
            Vec3 sd = ax.cross(new Vec3(0, 1, 0));
            sd = sd.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : sd.normalize();
            Vec3 upv = sd.cross(ax).normalize();
            for (int k = 0; k < 2; k++) { // the helix: mercury winding round the arm's path, unwinding as it fades
                Vec3[] hp = new Vec3[n + 1];
                float[] hr = new float[n + 1];
                for (int i = 0; i <= n; i++) {
                    float u = i / (float) n, ang = u * 9f + k * Mth.PI + t * 6f, rr = (0.22f + 0.2f * u) * (1f + t);
                    hp[i] = a.lerp(b, u).add(sd.scale(Mth.cos(ang) * rr)).add(upv.scale(Mth.sin(ang) * rr));
                    hr[i] = 0.035f * Mth.sin(Mth.PI * u) * (1f - t) + 0.003f;
                }
                tube(vc, pose, hp, hr, light, 255);
            }
            return;
        }
        int n = 16;
        Vec3 d = b.subtract(a);
        Vec3 side = d.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : side.normalize();
        Vec3 up = side.cross(d).normalize();
        float w = (molten ? 0.05f : 0.32f) * (1 - t);
        Vec3[] lo = new Vec3[n + 1], hi = new Vec3[n + 1];
        int[] al = new int[n + 1];
        for (int i = 0; i <= n; i++) {
            float u = i / (float) n;
            Vec3 p = a.add(d.scale(u));
            float ww = w * Mth.sin(Mth.PI * u);
            lo[i] = p.add(up.scale(-ww));
            hi[i] = p.add(up.scale(ww));
            al[i] = (int) (255 * (1 - t) * u);
        }
        ribbon(vc, pose, lo, hi, al, side, light);
    }

    /** Metal flowing in from all round: trains of heavy drops running along curved paths into the point. */
    private static void converge(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, float scale, float t, int seed, int light) {
        for (int k = 0; k < 8; k++) {
            float yaw = rnd(seed, k) * Mth.TWO_PI, pitch = (rnd(seed, k + 20) - 0.3f) * 1.4f;
            Vec3 start = c.add(new Vec3(Mth.cos(yaw) * Mth.cos(pitch), Mth.sin(pitch), Mth.sin(yaw) * Mth.cos(pitch)).scale(2.4 * scale));
            Vec3 ctrl = start.lerp(c, 0.5).add(0, 0.8 * scale, 0);
            float head = Math.min(1f, t * 1.3f + rnd(seed, k + 40) * 0.15f);
            for (int j = 0; j < 6; j++) {
                float s = head - j * 0.075f;
                if (s <= 0f || s >= 1f) continue;
                Vec3 p = bezier(start, ctrl, c, s);
                Vec3 tan = bezier(start, ctrl, c, Math.min(1f, s + 0.02f)).subtract(p);
                float r = (0.075f - 0.01f * j) * scale * (0.6f + 0.4f * s);
                blob(vc, pose, p, tan.lengthSqr() < 1e-8 ? new Vec3(0, 1, 0) : tan.normalize(), r, light, 255);
            }
        }
        blob(vc, pose, c, new Vec3(0, 1, 0), 0.2f * scale * easeOut(t), light, 255);
    }

    private static void absorb(VertexConsumer vc, PoseStack.Pose pose, Vec3 from, Vec3 to, float t, int seed, int light) {
        if (t < 0.25f) blob(vc, pose, from, new Vec3(0, 1, 0), 0.09f * Mth.sin(Mth.PI * t / 0.25f) + 0.01f, light, 255); // the metal sweats out
        Vec3 ctrl0 = from.lerp(to, 0.5).add(0, 0.9 + rnd(seed, 1), 0);
        for (int k = 0; k < 3; k++) { // drops riding alongside the stream
            float s = Math.min(1f, t * 1.25f) - 0.08f * (k + 1);
            if (s <= 0f || s >= 1f) continue;
            Vec3 side = to.subtract(from).cross(new Vec3(0, 1, 0)).normalize().scale(0.12 * Mth.sin(t * 20f + k * 2f));
            blob(vc, pose, bezier(from, ctrl0, to, s).add(side), new Vec3(0, 1, 0), 0.025f, light, 255);
        }
        if (t > 0.8f) { // arrival: a ripple spreads round the feet
            float u = (t - 0.8f) / 0.2f;
            Vec3 feet = to;
            int al = (int) (200 * (1 - u));
            int old = tint;
            tint = (al << 24) | 0xFFFFFF;
            flatRing(vc, pose, feet.add(0, 0.04, 0), 0.3f + 0.9f * u, 0.38f + 0.95f * u, 255, light);
            tint = old;
        }
        Vec3 ctrl = from.lerp(to, 0.5).add(0, 0.9 + rnd(seed, 1), 0);
        float head = Math.min(1f, t * 1.25f);
        float tail = Math.max(0f, head - 0.3f);
        Vec3[] pts = new Vec3[SEGS + 1];
        float[] rad = new float[SEGS + 1];
        for (int i = 0; i <= SEGS; i++) {
            float s = tail + (head - tail) * i / SEGS;
            pts[i] = bezier(from, ctrl, to, s);
            float bulge = Mth.sin(i * 1.1f - t * 30f);
            rad[i] = (0.05f + 0.045f * bulge * bulge) * Mth.sin(Mth.PI * i / SEGS) + 0.008f;
        }
        tube(vc, pose, pts, rad, light, 255);
    }

    /** Counter stance: no body effect (the coat sleeve marks the start, the trigger does the talking). */
    private static void shell(VertexConsumer vc, PoseStack.Pose pose, Vec3 base, float height, float t, int seed, int light, float time) {
    }

    static Vec3 bezier(Vec3 a, Vec3 b, Vec3 c, float s) {
        return a.lerp(b, s).lerp(b.lerp(c, s), s);
    }

    static void blob(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, Vec3 axis, float r, int light, int alpha) {
        if (r <= 0.005f) return;
        Vec3[] pts = new Vec3[7];
        float[] rad = new float[7];
        for (int i = 0; i < 7; i++) {
            float s = i / 6f;
            pts[i] = c.add(axis.scale((s - 0.5f) * r * 1.6f));
            rad[i] = r * Mth.sin(Mth.PI * s) + 0.002f;
        }
        tube(vc, pose, pts, rad, light, alpha);
    }

    /** Molten colour cooling from white-hot to dark red to black, as an ARGB tint over the molten texture. */
    static int cooling(float heat, float alpha) {
        heat = Mth.clamp(heat, 0f, 1f);
        int r = (int) Mth.lerp(heat, 50f, 255f);
        int g = (int) (heat > 0.75f ? Mth.lerp((heat - 0.75f) / 0.25f, 40f, 235f) : Mth.lerp(heat / 0.75f, 0f, 40f));
        int b = (int) (heat > 0.75f ? Mth.lerp((heat - 0.75f) / 0.25f, 70f, 240f) : Mth.lerp(heat / 0.75f, 8f, 70f));
        return ((int) (255 * Mth.clamp(alpha, 0f, 1f)) << 24) | (r << 16) | (g << 8) | b;
    }

    /** Jagged fissures radiating from an impact; grow in ~3 ticks, then cool and fade (molten = the glowing core). */
    static void cracks(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, float radius, int count, float t, int ticks,
                               int seed, int light, boolean molten) {
        float grow = easeOut(Math.min(1f, t * ticks / 3f));
        float heat = 0.8f * (1f - t);
        if (molten) tint = cooling(heat, Math.min(0.85f, (1f - t) * 1.4f));
        else tint = (((int) (220 * (1f - t * t))) << 24) | 0xFFFFFF;
        Vec3 up = new Vec3(0, 1, 0);
        for (int k = 0; k < count; k++) {
            float ang = k * Mth.TWO_PI / count + (rnd(seed, k) - 0.5f) * 0.6f;
            float len = radius * (0.55f + 0.45f * rnd(seed, k + 50)) * grow;
            int n = 8;
            Vec3[] a = new Vec3[n + 1], b = new Vec3[n + 1];
            int[] al = new int[n + 1];
            Vec3 dir = new Vec3(Mth.cos(ang), 0, Mth.sin(ang));
            Vec3 side = new Vec3(-dir.z, 0, dir.x);
            for (int i = 0; i <= n; i++) {
                float u = i / (float) n;
                float jag = (rnd(seed, k * 31 + i) - 0.5f) * 0.5f * u;
                Vec3 p = c.add(dir.scale(u * len)).add(side.scale(jag)).add(0, molten ? 0.035 : 0.03, 0);
                float w = (molten ? 0.035f : 0.13f) * (1f - u * 0.85f);
                a[i] = p.add(side.scale(-w));
                b[i] = p.add(side.scale(w));
                al[i] = 255;
            }
            ribbon(vc, pose, a, b, al, up, light);
        }
        tint = 0xFFFFFFFF;
    }

    /** Spikes in staggered rings (a wave). dir == 0: from the ground; dir != 0: lances bursting out of a body along dir. */
    private static void spikeWave(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, Vec3 dir, float radius, float height,
                                  float t, int seed, int light) {
        boolean lances = dir.lengthSqr() > 1e-4;
        Vec3 fwd = lances ? dir.normalize() : Vec3.ZERO;
        int rings = lances ? 1 : 4;
        int idx = 0;
        for (int ring = 0; ring < rings; ring++) {
            int count = lances ? 9 : 5 + ring * 3;
            float delay = ring * 0.11f;
            float tt = Mth.clamp((t - delay) / (1f - delay), 0f, 1f);
            float g = tt < 0.22f ? easeOutBack(tt / 0.22f) : tt > 0.6f ? 1f - (tt - 0.6f) / 0.4f : 1f;
            if (g <= 0.01f) {
                idx += count;
                continue;
            }
            for (int i = 0; i < count; i++, idx++) {
                Vec3 base, tip;
                float r0;
                if (lances) {
                    float yaw = (rnd(seed, idx) - 0.5f) * 1.6f, pitch = (rnd(seed, idx + 99) - 0.35f) * 1.1f;
                    Vec3 side = fwd.cross(new Vec3(0, 1, 0)).normalize();
                    Vec3 d = fwd.add(side.scale(yaw)).add(0, pitch, 0).normalize();
                    base = c.add(d.scale(0.25));
                    tip = base.add(d.scale(radius * (0.6f + 0.4f * rnd(seed, idx + 7)) * g));
                    r0 = 0.11f;
                } else {
                    float ang = (i + rnd(seed, idx) * 0.8f) * Mth.TWO_PI / count;
                    float d = radius * (ring + 0.6f + 0.4f * rnd(seed, idx + 3)) / rings;
                    base = c.add(Mth.cos(ang) * d, 0, Mth.sin(ang) * d);
                    Vec3 out = new Vec3(Mth.cos(ang), 0, Mth.sin(ang));
                    float h = height * (1.15f - ring * 0.18f) * (0.6f + 0.4f * rnd(seed, idx + 5)) * g;
                    tip = base.add(out.scale(h * 0.35f)).add(0, h, 0);
                    r0 = 0.26f * (1f - ring * 0.12f);
                }
                Vec3[] pts = new Vec3[7];
                float[] rad = new float[7];
                for (int k = 0; k < 7; k++) {
                    float s = k / 6f;
                    pts[k] = base.lerp(tip, s).add(0, lances ? 0 : -0.15f * (1 - s), 0);
                    rad[k] = r0 * (1 - s) * (0.7f + 0.3f * g) + 0.004f;
                }
                tube(vc, pose, pts, rad, light, 255);
            }
        }
    }

    /** Tendril from a to b: shoots out, pulls taut, then snaps and both halves whip back. */
    private static void chain(VertexConsumer vc, PoseStack.Pose pose, Vec3 a, Vec3 b, float t, int seed, int light) {
        Vec3 d = b.subtract(a);
        Vec3 side = d.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : side.normalize();
        float reach = Math.min(1f, t / 0.3f);
        float slack = t < 0.3f ? 0.6f * (1 - reach) : t < 0.7f ? 0.05f : 0f;
        float snap = t < 0.7f ? 0f : (t - 0.7f) / 0.3f;
        for (int half = 0; half < (snap > 0 ? 2 : 1); half++) {
            Vec3[] pts = new Vec3[SEGS + 1];
            float[] rad = new float[SEGS + 1];
            for (int i = 0; i <= SEGS; i++) {
                float u = i / (float) SEGS;
                float s;
                if (snap <= 0) s = u * reach;
                else s = half == 0 ? u * 0.5f * (1 - snap) : 1f - u * 0.5f * (1 - snap);
                Vec3 p = a.add(d.scale(s)).add(side.scale(Mth.sin(s * Mth.PI * 3 + seed) * slack))
                        .add(0, -Mth.sin(s * Mth.PI) * slack, 0);
                pts[i] = p;
                rad[i] = 0.05f * (1 - 0.6f * u) * (1 - snap * 0.5f) + 0.008f;
            }
            tube(vc, pose, pts, rad, light, 255);
        }
    }

    /** Liquid veins crawling along the ground from a to b (reverse = draining back from b to a). */
    private static void veins(VertexConsumer vc, PoseStack.Pose pose, Vec3 a, Vec3 b, boolean reverse, float t, int seed,
                              int light, boolean molten) {
        if (reverse) {
            Vec3 tmp = a;
            a = b;
            b = tmp;
        }
        Vec3 d = b.subtract(a);
        Vec3 side = new Vec3(-d.z, 0, d.x);
        side = side.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : side.normalize();
        float head = easeOut(Math.min(1f, t * 1.5f));
        float tail = reverse ? Math.max(0f, head - 0.4f) : 0f;
        float fade = t > 0.75f ? 1f - (t - 0.75f) / 0.25f : 1f;
        tint = molten ? cooling(0.75f, fade * 0.9f) : ((int) (230 * fade) << 24) | 0xFFFFFF;
        for (int k = 0; k < 3; k++) {
            int n = 14;
            Vec3[] lo = new Vec3[n + 1], hi = new Vec3[n + 1];
            int[] al = new int[n + 1];
            for (int i = 0; i <= n; i++) {
                float s = tail + (head - tail) * i / n;
                float wob = (Mth.sin(s * 9f + k * 2.1f + seed) * 0.35f + (k - 1) * 0.3f) * Mth.sin(s * Mth.PI);
                Vec3 p = a.add(d.scale(s)).add(side.scale(wob)).add(0, molten ? 0.045 : 0.04, 0);
                float w = (molten ? 0.035f : 0.11f) * (0.6f + 0.4f * Mth.sin(Mth.PI * i / n));
                lo[i] = p.add(side.scale(-w));
                hi[i] = p.add(side.scale(w));
                al[i] = 255;
            }
            ribbon(vc, pose, lo, hi, al, new Vec3(0, 1, 0), light);
        }
        tint = 0xFFFFFFFF;
    }

    /**
     * A crown of great mercury spikes erupts in a ring round the centre, leans in over it like closing fingers, holds,
     * then melts back into the ground.
     */
    private static void pillar(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, float radius, float height, float t, int seed, int light) {
        int count = 8;
        for (int k = 0; k < count; k++) {
            float delay = rnd(seed, k) * 0.12f;
            float tt = Mth.clamp((t - delay) / (1f - delay), 0f, 1f);
            float g = tt < 0.3f ? easeOutBack(tt / 0.3f) : tt > 0.72f ? 1f - (tt - 0.72f) / 0.28f : 1f;
            if (g <= 0.01f) continue;
            float lean = Math.min(1f, Math.max(0f, (tt - 0.25f) / 0.35f));
            float ang = (k + rnd(seed, k + 8) * 0.4f) * Mth.TWO_PI / count;
            Vec3 out = new Vec3(Mth.cos(ang), 0, Mth.sin(ang));
            Vec3 base = c.add(out.scale(radius * 1.1f));
            float h = height * (0.6f + 0.4f * rnd(seed, k + 16)) * g;
            Vec3 tip = base.add(out.scale(-radius * 0.95f * lean)).add(0, h, 0); // curls in over the centre
            Vec3 mid = base.add(out.scale(0.25 * radius)).add(0, h * 0.55, 0);
            int n = 10;
            Vec3[] pts = new Vec3[n + 1];
            float[] rad = new float[n + 1];
            for (int i = 0; i <= n; i++) {
                float s = i / (float) n;
                pts[i] = bezier(base, mid, tip, s);
                rad[i] = (0.32f * (1f - s) * (1f - s) + 0.03f * (1f - s)) * (0.6f + 0.4f * g) + 0.004f;
            }
            tube(vc, pose, pts, rad, light, 255);
            blob(vc, pose, base.add(0, 0.05, 0), new Vec3(0, 1, 0), 0.38f * g, light, 255); // where it tears out of the ground
        }
    }

    /** The metal skin slides down off the body as one sleeve and spreads into a puddle (drips: FxPhysics). */
    private static void meltDown(VertexConsumer vc, PoseStack.Pose pose, Vec3 base, float height, float t, int seed, int light) {
        // the metal runs off: a ring slides down the body (drips: FxPhysics) and spreads into a puddle
        float fall = easeOut(Math.min(1f, t * 1.3f));
        float y = height * (1f - fall);
        if (y > 0.05f) ringTube(vc, pose, base.add(0, y, 0), 0.38f + 0.06f * fall, 0.055f, light);
        int al = (int) (230 * (1f - Math.max(0f, t - 0.6f) / 0.4f));
        tint = (al << 24) | 0xFFFFFF;
        flatRing(vc, pose, base.add(0, 0.03, 0), 0f, 0.35f + 0.6f * fall, 255, light);
        tint = 0xFFFFFFFF;
    }

    /** Fast tiny molten specks drifting up (tertiary detail); crossed quads so they read from any angle. */
    private static void embers(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, float radius, int count, float t, int ticks,
                               int seed, Vec3 cam) {
        float age = t * ticks;
        for (int i = 0; i < count; i++) {
            float life = 0.4f + 0.6f * rnd(seed, i);
            float local = (age / ticks - rnd(seed, i + 300) * 0.5f) / life;
            if (local < 0f || local > 1f) continue;
            float ang = rnd(seed, i + 100) * Mth.TWO_PI;
            float r = radius * Mth.sqrt(rnd(seed, i + 200));
            Vec3 p = c.add(Mth.cos(ang) * r + Mth.sin(local * 6f + i) * 0.15f, local * (1.5f + 2f * rnd(seed, i + 7)),
                    Mth.sin(ang) * r + Mth.cos(local * 5f + i) * 0.15f);
            float s = 0.05f * (1f - local * 0.7f);
            tint = cooling(1f - local * 0.6f, 1f - local);
            Vec3 toCam = cam.subtract(p).normalize();
            Vec3 right = toCam.cross(new Vec3(0, 1, 0));
            right = right.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : right.normalize().scale(s);
            Vec3 up = right.cross(toCam).normalize().scale(s);
            vertex(vc, pose, p.subtract(right).subtract(up), toCam, 0.4f, 0f, FULL, 255);
            vertex(vc, pose, p.add(right).subtract(up), toCam, 0.6f, 0f, FULL, 255);
            vertex(vc, pose, p.add(right).add(up), toCam, 0.6f, 1f, FULL, 255);
            vertex(vc, pose, p.subtract(right).add(up), toCam, 0.4f, 1f, FULL, 255);
        }
        tint = 0xFFFFFFFF;
    }

    /** Thin crimson lock beam standing on a target (its soft halo is drawn in the glow pass). */
    private static void column(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, float height, float t) {
        float h = height * easeOut(Math.min(1f, t * 3f));
        tint = (((int) (230 * Math.min(1f, (1f - t) * 4f))) << 24) | FxPhysics.CRIMSON;
        tube(vc, pose, new Vec3[]{c, c.add(0, h * 0.5, 0), c.add(0, h, 0)}, new float[]{0.05f, 0.035f, 0.004f}, FULL, 255);
        tint = 0xFFFFFFFF;
    }

    /**
     * Mercury geyser: braided streams shoot up out of the ground, a heavy crown swells at the top, then the column
     * collapses back into the ground (the physics layer rains the drops down around it).
     */
    private static void geyser(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, float radius, float height, float t, int seed, int light) {
        float rise = easeOut(Math.min(1f, t / 0.22f));
        float fall = t > 0.45f ? (t - 0.45f) / 0.55f : 0f;
        float h = height * rise * (1f - fall * fall);
        if (h < 0.05f) return;
        float thick = radius * 0.17f * (1f - 0.6f * fall);
        for (int k = 0; k < 5; k++) {
            float a0 = k * Mth.TWO_PI / 5 + rnd(seed, k);
            Vec3[] pts = new Vec3[SEGS + 1];
            float[] rad = new float[SEGS + 1];
            for (int i = 0; i <= SEGS; i++) {
                float s = i / (float) SEGS;
                float a = a0 + s * 3.2f + t * 6f;
                float r = thick * (0.9f - 0.5f * s) + 0.05f;
                pts[i] = c.add(Mth.cos(a) * r, s * h * (0.85f + 0.15f * rnd(seed, k + 5)), Mth.sin(a) * r);
                rad[i] = thick * (0.75f - 0.45f * s) + 0.03f;
            }
            tube(vc, pose, pts, rad, light, 255);
        }
        float crown = thick * 2.3f * Mth.sin(Mth.PI * Math.min(1f, t / 0.6f));
        blob(vc, pose, c.add(0, h, 0), new Vec3(0, 1, 0), crown, light, 255);
        blob(vc, pose, c.add(0, 0.1, 0), new Vec3(0, 1, 0), radius * 0.42f * (1f - fall), light, 255); // swell at the root
    }

    /** A hit drives metal straight through the target: short spikes burst out of its back, a ring snaps round the blow. */
    private static void impact(VertexConsumer vc, PoseStack.Pose pose, Vec3 at, Vec3 dir, float s, float t, int seed, int light) {
        Vec3 f = dir.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : dir.normalize();
        Vec3 side = f.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : side.normalize();
        Vec3 up = side.cross(f).normalize();
        float g = t < 0.2f ? easeOutBack(t / 0.2f) : 1f - (t - 0.2f) / 0.8f;
        g = Math.max(0f, g);
        float u = easeOut(t);
        int n = 18;
        Vec3[] pts = new Vec3[n + 1];
        float[] rad = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float a = i * Mth.TWO_PI / n;
            pts[i] = at.add(side.scale(Mth.cos(a) * (0.2f + 0.7f * u) * s)).add(up.scale(Mth.sin(a) * (0.2f + 0.7f * u) * s));
            rad[i] = 0.06f * (1f - u) * s + 0.004f;
        }
        tube(vc, pose, pts, rad, light, 255);
        blob(vc, pose, at, f, 0.22f * s * g, light, 255); // the metal bulb that lands the blow
    }

    // ------------------------------------------------------------------ giant liquid weapons
    /** Ring of tube around an axis (staff bands). */
    private static void band(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, Vec3 axis, float r, float thick, int light) {
        Vec3 a = axis.cross(new Vec3(0, 1, 0));
        a = a.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : a.normalize();
        Vec3 b = axis.cross(a).normalize();
        int n = 16;
        Vec3[] pts = new Vec3[n + 1];
        float[] rad = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float ang = i * Mth.TWO_PI / n;
            pts[i] = c.add(a.scale(Mth.cos(ang) * r)).add(b.scale(Mth.sin(ang) * r));
            rad[i] = thick;
        }
        tube(vc, pose, pts, rad, light, 255);
    }

    /**
     * Skill 3's colossal Jingu staff, all liquid: grows out of the fist and rises overhead (build), trembles at its
     * peak (breath), whips down extending onto the mark (release), stays planted, then sags and melts (afterglow).
     * molten = the crimson bands and core vein.
     */
    private static void giantStaff(VertexConsumer vc, PoseStack.Pose pose, LivingEntity le, Vec3 target, int w, int tier,
                                   float e, float pt, int light, boolean molten) {
        Vec3 grip = handOf(le, pt);
        float yaw = Mth.rotLerp(pt, le.yBodyRotO, le.yBodyRot) * Mth.DEG_TO_RAD;
        Vec3 fwd = new Vec3(-Mth.sin(yaw), 0, Mth.cos(yaw));
        Vec3 rightV = new Vec3(-Mth.cos(yaw), 0, -Mth.sin(yaw));
        Vec3 raised = new Vec3(0, 0.92, 0).add(rightV.scale(0.34)).add(fwd.scale(0.12)).normalize(); // overhead, off to the weapon side
        Vec3 toT = target.subtract(grip);
        float reach = Math.max(1f, (float) toT.length());
        Vec3 down = toT.normalize();
        float peak = 3.4f + 1.4f * tier;
        float r0 = 0.2f * (1f + 0.18f * tier);
        Vec3 dir;
        float len, r, melt = 0f, wave = 0f;
        if (e < w - 4) {
            float u = easeOut(e / Math.max(1f, w - 4f));
            dir = raised;
            len = 0.4f + (peak - 0.4f) * u;
            r = r0 * (0.35f + 0.65f * u);
            wave = 1f - u;
        } else if (e < w - 2) {
            dir = raised.add(fwd.scale(0.03 * Mth.sin(e * 11f))).normalize();
            len = peak;
            r = r0;
        } else if (e < w) {
            float u = (e - (w - 2)) / 2f;
            u = u * u;
            dir = raised.lerp(down, u).normalize();
            len = Mth.lerp(u, peak, reach);
            r = r0;
            wave = 0.6f;
        } else {
            dir = down;
            len = reach;
            r = r0;
            melt = Mth.clamp((e - w - 5) / 13f, 0f, 1f);
        }
        int n = 18;
        Vec3[] pts = new Vec3[n + 1];
        float[] rad = new float[n + 1];
        Vec3 side = dir.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : side.normalize();
        for (int i = 0; i <= n; i++) {
            float s = i / (float) n;
            float sag = melt * melt * Mth.sin(Mth.PI * s) * 0.12f * len;
            pts[i] = grip.add(dir.scale(len * s)).add(side.scale(wave * 0.12f * Mth.sin(s * 9f + e * 2f))).add(0, -sag, 0);
            float bandK = s < 0.09f || s > 0.91f ? 1.18f : 1f;
            rad[i] = r * bandK * (1f - melt * (0.75f + 0.25f * Mth.sin(s * 13f))) + 0.004f;
        }
        boolean mace = w <= 8 && tier == 0; // Skill 1's finisher is a mace, Skill 3 the Jingu staff
        float swell = mace ? (e < w ? 0.6f + 0.55f * easeOutBack(Mth.clamp(e / w, 0f, 1f)) : 1.15f) * (1f - melt) : 0f;
        Vec3 headC = pts[n];
        if (!molten) {
            tube(vc, pose, pts, rad, light, 255);
            blob(vc, pose, pts[0], dir, rad[0] * 1.1f, light, 255);
            if (!mace) {
                blob(vc, pose, pts[n], dir, rad[n] * 1.15f, light, 255);
                return;
            }
            float hr = 0.62f * swell;
            blob(vc, pose, headC, dir, hr, light, 255);                          // the head
            Vec3 hs = dir.cross(new Vec3(0, 1, 0));
            hs = hs.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : hs.normalize();
            Vec3 hu = hs.cross(dir).normalize();
            for (int k = 0; k < 7; k++) { // flanges: blades of metal fanned round the head
                float a = k * Mth.TWO_PI / 7 + e * 0.05f;
                Vec3 out = hs.scale(Mth.cos(a)).add(hu.scale(Mth.sin(a)));
                Vec3 f0 = headC.subtract(dir.scale(hr * 0.7)).add(out.scale(hr * 0.6)), f1 = headC.add(dir.scale(hr * 0.5)).add(out.scale(hr * 1.25));
                tube(vc, pose, new Vec3[]{f0, f0.lerp(f1, 0.5).add(out.scale(hr * 0.15)), f1}, new float[]{hr * 0.16f, hr * 0.13f, 0.01f}, light, 255);
            }
            for (int k = 0; k < 10; k++) { // spikes all over it
                float a = k * 2.39996f, z = -0.6f + 1.4f * (k / 9f);
                Vec3 out = hs.scale(Mth.cos(a)).add(hu.scale(Mth.sin(a))).add(dir.scale(z)).normalize();
                Vec3 s0 = headC.add(out.scale(hr * 0.85)), s1 = headC.add(out.scale(hr * 1.75));
                tube(vc, pose, new Vec3[]{s0, s0.lerp(s1, 0.5), s1}, new float[]{hr * 0.14f, hr * 0.07f, 0.004f}, light, 255);
            }
            Vec3 tipSpike = headC.add(dir.scale(hr * 1.9));
            tube(vc, pose, new Vec3[]{headC.add(dir.scale(hr * 0.8)), tipSpike}, new float[]{hr * 0.2f, 0.004f}, light, 255);
            return;
        }
        if (mace && swell > 0.05f) { // molten seams glowing between the flanges, white-hot as it comes down
            float hot = e < w ? Mth.clamp((e - (w - 3)) / 3f, 0f, 1f) : 1f - melt;
            tint = (((int) (230 * (0.5f + 0.5f * hot))) << 24) | (hot > 0.6f ? 0xFFD9A0 : FxPhysics.CRIMSON);
            band(vc, pose, headC.subtract(dir.scale(0.62f * swell * 0.3)), dir, 0.62f * swell * 0.95f, 0.04f, FULL);
            band(vc, pose, headC.add(dir.scale(0.62f * swell * 0.3)), dir, 0.62f * swell * 0.95f, 0.04f, FULL);
            tint = 0xFFFFFFFF;
        }
        float heat = (1f - melt) * (e < w ? 0.55f + 0.45f * Math.min(1f, e / w) : 1f);
        tint = (((int) (220 * heat)) << 24) | FxPhysics.CRIMSON;
        Vec3 ax0 = pts[1].subtract(pts[0]).normalize(), ax1 = pts[n].subtract(pts[n - 1]).normalize();
        band(vc, pose, pts[1], ax0, rad[1] * 1.04f, 0.025f + 0.01f * tier, FULL);
        band(vc, pose, pts[n - 1], ax1, rad[n - 1] * 1.04f, 0.025f + 0.01f * tier, FULL);
        tint = (((int) (150 * heat)) << 24) | FxPhysics.DEEP;
        Vec3[] vein = new Vec3[n + 1];
        float[] vr = new float[n + 1];
        for (int i = 0; i <= n; i++) { // a vein winding round the shaft under the surface
            float s = i / (float) n;
            Vec3 tan = i < n ? pts[i + 1].subtract(pts[i]) : pts[i].subtract(pts[i - 1]);
            Vec3 a = tan.cross(new Vec3(0, 1, 0));
            a = a.lengthSqr() < 1e-6 ? side : a.normalize();
            Vec3 b = tan.cross(a).normalize();
            float ang = s * 14f + e * 0.3f;
            vein[i] = pts[i].add(a.scale(Mth.cos(ang) * rad[i] * 0.98)).add(b.scale(Mth.sin(ang) * rad[i] * 0.98));
            vr[i] = 0.012f;
        }
        tube(vc, pose, vein, vr, FULL, 255);
        tint = 0xFFFFFFFF;
    }

    /**
     * Final Move fist, all liquid: swells on Kla's hand with a thick arm of metal (gather), launches onto the lock
     * (release), swells on impact and sinks melting into the ground (afterglow). molten = crimson veins.
     */
    private static final it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<Vec3> FIST_AT = new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>();

    private static void giantFist(VertexConsumer vc, PoseStack.Pose pose, LivingEntity le, Vec3 target, int g,
                                  float e, float pt, int light, boolean molten) {
        Vec3 live = handOf(le, pt);
        if (e < 1f || !FIST_AT.containsKey(le.getId())) FIST_AT.put(le.getId(), live); // the fist is anchored where it is raised
        Vec3 hand = FIST_AT.get(le.getId());
        Vec3 f = target.subtract(hand);
        f = f.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : f.normalize();
        Vec3 right = f.cross(new Vec3(0, 1, 0));
        right = right.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : right.normalize();
        Vec3 up = right.cross(f).normalize();
        float s;
        Vec3 c;
        float melt = 0f;
        boolean attached;
        float wind = Mth.clamp((e - (g - 8f)) / 8f, 0f, 1f);
        wind = wind * wind;
        Vec3 reach = hand.add(f.scale(Math.min(hand.distanceTo(target), 6.0))); // the fist strikes in front of Kla; its force goes on
        Vec3 drawn = hand.add(f.scale(1.55f * 0.9f - 0.7f)).add(right.scale(0.75)).add(up.scale(0.15)); // cocked back beside the shoulder, clear of the body
        if (e < g + 1.5f) { // growing, then drawn back and trembling, then the held breath
            s = 0.25f + 1.3f * easeOut(Math.min(1f, e / g));
            float shiver = 0.05f * wind;
            c = hand.add(f.scale(s * 0.9)).lerp(drawn, wind).add(right.scale(shiver * Mth.sin(e * 23f))).add(up.scale(shiver * Mth.cos(e * 29f)));
            attached = true;
        } else if (e < g + 3) { // the snap
            float u = (e - g - 1.5f) / 1.5f;
            s = 1.55f;
            c = drawn.lerp(reach.subtract(f.scale(s * 0.6)), (float) Math.pow(u, 1.6));
            attached = false;
        } else {
            float k = e - g - 3;
            s = 1.55f + 0.5f * Math.min(1f, k / 2f);
            c = reach.subtract(f.scale(s * 0.6));
            melt = Mth.clamp((k - 3f) / 12f, 0f, 1f);
            attached = false;
        }
        c = c.add(0, -melt * 0.9, 0);
        s *= 1f - 0.85f * melt;
        if (s < 0.03f) return;
        if (molten) {
            float sm = e >= g + 1.5f ? 1f - Mth.clamp((e - g - 3f) / 5f, 0f, 1f) : 0f;
            if (sm > 0f) { // the smear: streaks of light torn off the fist along the path it took
                Vec3 end = c.subtract(f.scale(s * 0.5));
                for (int q = 0; q < 10; q++) {
                    float a = q * Mth.TWO_PI / 10 + rnd(le.getId(), q);
                    float rr = s * (0.2f + 0.35f * rnd(le.getId(), q + 20));
                    Vec3 off = right.scale(Mth.cos(a) * rr).add(up.scale(Mth.sin(a) * rr));
                    Vec3 a0 = drawn.add(off), a1 = end.add(off);
                    tint = ((int) (220 * sm * (0.5f + 0.5f * rnd(le.getId(), q + 40))) << 24) | (q % 3 == 0 ? 0xFFFFFF : 0xFFB070);
                    tube(vc, pose, new Vec3[]{a0, a0.lerp(a1, 0.6), a1}, new float[]{0.003f, 0.018f * s, 0.035f * s}, FULL, 255);
                }
            }
            float heat = (1f - melt) * (attached ? 0.4f + 0.6f * Math.min(1f, e / g) + 0.6f * wind : 1f); // white-hot as it is drawn back
            tint = (((int) (230 * heat)) << 24) | FxPhysics.CRIMSON;
            for (int k = 0; k < 3; k++) { // veins running from the wrist over the back of the hand to the knuckles
                float x = (k - 1) * 0.32f * s;
                Vec3 a = c.subtract(f.scale(s * 0.75)).add(up.scale(s * 0.42)).add(right.scale(x * 0.6));
                Vec3 m = c.add(up.scale(s * 0.62)).add(right.scale(x + 0.06f * s * Mth.sin(e + k)));
                Vec3 b = c.add(f.scale(s * 0.62)).add(up.scale(s * 0.42)).add(right.scale(x * 1.1));
                Vec3[] pts = new Vec3[9];
                float[] rad = new float[9];
                for (int i = 0; i < 9; i++) {
                    pts[i] = bezier(a, m, b, i / 8f);
                    rad[i] = 0.018f * s + 0.004f;
                }
                tube(vc, pose, pts, rad, FULL, 255);
            }
            tint = 0xFFFFFFFF;
            return;
        }
        // a real fist: a broad back of the hand, four fingers curled into a ridge of knuckles, the thumb locked over them
        for (int k = -1; k <= 1; k++) blob(vc, pose, c.add(right.scale(k * 0.3 * s)).add(up.scale(0.05 * s)), f, s * 0.42f, light, 255);
        for (int i = 0; i < 4; i++) {
            float x = (i - 1.5f) * 0.3f * s;
            Vec3 k0 = c.add(f.scale(s * 0.42)).add(up.scale(s * 0.22)).add(right.scale(x));
            Vec3 k1 = c.add(f.scale(s * 0.7)).add(up.scale(-s * 0.06)).add(right.scale(x));
            Vec3 k2 = c.add(f.scale(s * 0.48)).add(up.scale(-s * 0.36)).add(right.scale(x * 0.95f));
            Vec3[] fp = new Vec3[7];
            float[] fr = new float[7];
            for (int q = 0; q < 7; q++) {
                fp[q] = bezier(k0, k1, k2, q / 6f);
                fr[q] = s * (0.165f - 0.02f * q / 6f);
            }
            tube(vc, pose, fp, fr, light, 255);
            blob(vc, pose, k0.add(f.scale(s * 0.05)), right, s * 0.17f, light, 255); // knuckle
        }
        Vec3 t0 = c.add(right.scale(-s * 0.5)).add(up.scale(-s * 0.05)), t1 = c.add(f.scale(s * 0.35)).add(right.scale(-s * 0.45)).add(up.scale(-s * 0.3)),
                t2 = c.add(f.scale(s * 0.42)).add(right.scale(-s * 0.1)).add(up.scale(-s * 0.36));
        tube(vc, pose, new Vec3[]{t0, bezier(t0, t1, t2, 0.5f), t2}, new float[]{s * 0.17f, s * 0.15f, s * 0.12f}, light, 255); // thumb
        // the punch: the arm of metal stays rooted in Kla's shoulder and drives the fist home, then drains back
        float armK = e < g + 7 ? 1f : Math.max(0f, 1f - (e - g - 7) / 5f);
        if (armK > 0f) {
            Vec3 wrist = c.subtract(f.scale(s * 0.75));
            Vec3 front = live.lerp(wrist, armK); // the arm stretches from the living shoulder to the anchored fist
            float len = (float) front.subtract(live).length();
            int n = Math.max(8, Math.min(24, (int) (len * 3)));
            Vec3[] pts = new Vec3[n + 1];
            float[] rad = new float[n + 1];
            for (int i = 0; i <= n; i++) {
                float u = i / (float) n;
                pts[i] = live.lerp(front, u);
                float surge = 1f + 0.22f * Mth.sin(u * len * 2.2f - e * 2.4f);   // waves running down the arm into the fist
                rad[i] = (0.11f + 0.34f * s * u * u) * surge * (attached ? 1f : 0.85f) * (0.4f + 0.6f * armK) + 0.01f;
            }
            tube(vc, pose, pts, rad, light, 255);
        }
    }

    /**
     * Surface of revolution round a vertical axis at {@code c}: rings at heights h with radii r. The surface carries
     * {@code lobes} travelling ripples (phase) that bend its normals, so reflections crawl over it like liquid.
     */
    static void lathe(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, float[] h, float[] r, int[] alpha, float phase,
                      float ripple, int lobes, int light) {
        int seg = 22, n = h.length;
        Vec3[][] pos = new Vec3[n][seg + 1];
        Vec3[][] nrm = new Vec3[n][seg + 1];
        for (int i = 0; i < n; i++) {
            int i0 = Math.max(0, i - 1), i1 = Math.min(n - 1, i + 1);
            float dh = Math.max(1e-3f, h[i1] - h[i0]);
            float slope = (r[i1] - r[i0]) / dh;
            for (int j = 0; j <= seg; j++) {
                float a = j % seg * Mth.TWO_PI / seg;
                float w = ripple * Mth.sin(a * lobes + h[i] * 6f + phase * 0.3f);
                float rr = Math.max(0.005f, r[i] * (1f + w * 0.25f));
                pos[i][j] = c.add(Mth.cos(a) * rr, h[i], Mth.sin(a) * rr);
                float tw = ripple * 2.2f * Mth.cos(a * lobes + h[i] * 6f + phase * 0.3f);
                nrm[i][j] = new Vec3(Mth.cos(a) - Mth.sin(a) * tw, -slope, Mth.sin(a) + Mth.cos(a) * tw).normalize();
            }
        }
        for (int i = 0; i < n - 1; i++) {
            for (int j = 0; j < seg; j++) {
                float u0 = j / (float) seg, u1 = (j + 1) / (float) seg, v0 = i / (n - 1f), v1 = (i + 1) / (n - 1f);
                vertex(vc, pose, pos[i][j], nrm[i][j], u0, v0, light, alpha[i]);
                vertex(vc, pose, pos[i + 1][j], nrm[i + 1][j], u0, v1, light, alpha[i + 1]);
                vertex(vc, pose, pos[i + 1][j + 1], nrm[i + 1][j + 1], u1, v1, light, alpha[i + 1]);
                vertex(vc, pose, pos[i][j + 1], nrm[i][j + 1], u1, v0, light, alpha[i]);
            }
        }
    }

    /** Horizontal ring of tube (a rounded lip). */
    static void ringTube(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, float r, float thick, int light) {
        if (thick < 0.004f) return;
        int n = 22;
        Vec3[] pts = new Vec3[n + 1];
        float[] rad = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float a = i * Mth.TWO_PI / n;
            pts[i] = c.add(Mth.cos(a) * r, 0, Mth.sin(a) * r);
            rad[i] = thick;
        }
        tube(vc, pose, pts, rad, light, 255);
    }

    // ------------------------------------------------------------------ primitives
    /** Six-sided tube along a polyline; u wraps the circumference so the texture stripe reads as gloss. */
    static void tube(VertexConsumer vc, PoseStack.Pose pose, Vec3[] pts, float[] rad, int light, int alpha) {
        int n = pts.length;
        Vec3[][] ring = new Vec3[n][SIDES + 1];
        Vec3[][] nrm = new Vec3[n][SIDES + 1];
        for (int i = 0; i < n; i++) {
            Vec3 tan = (i < n - 1 ? pts[i + 1].subtract(pts[i]) : pts[i].subtract(pts[i - 1]));
            tan = tan.lengthSqr() < 1e-8 ? new Vec3(0, 1, 0) : tan.normalize();
            Vec3 ref = Math.abs(tan.y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
            Vec3 nx = tan.cross(ref).normalize();
            Vec3 ny = tan.cross(nx);
            for (int j = 0; j <= SIDES; j++) {
                float a = j * Mth.TWO_PI / SIDES;
                Vec3 d = nx.scale(Mth.cos(a)).add(ny.scale(Mth.sin(a)));
                nrm[i][j] = d;
                ring[i][j] = pts[i].add(d.scale(rad[i]));
            }
        }
        for (int i = 0; i < n - 1; i++) {
            for (int j = 0; j < SIDES; j++) {
                float u0 = j / (float) SIDES, u1 = (j + 1) / (float) SIDES;
                float v0 = i / (float) (n - 1), v1 = (i + 1) / (float) (n - 1);
                vertex(vc, pose, ring[i][j], nrm[i][j], u0, v0, light, alpha);
                vertex(vc, pose, ring[i + 1][j], nrm[i + 1][j], u0, v1, light, alpha);
                vertex(vc, pose, ring[i + 1][j + 1], nrm[i + 1][j + 1], u1, v1, light, alpha);
                vertex(vc, pose, ring[i][j + 1], nrm[i][j + 1], u1, v0, light, alpha);
            }
        }
    }

    /** Quad strip between two polylines (double sided via the no-cull render types). */
    static void ribbon(VertexConsumer vc, PoseStack.Pose pose, Vec3[] a, Vec3[] b, int[] alpha, Vec3 normal, int light) {
        for (int i = 0; i < a.length - 1; i++) {
            float v0 = i / (float) (a.length - 1), v1 = (i + 1) / (float) (a.length - 1);
            vertex(vc, pose, a[i], normal, 0.15f, v0, light, alpha[i]);
            vertex(vc, pose, b[i], normal, 0.85f, v0, light, alpha[i]);
            vertex(vc, pose, b[i + 1], normal, 0.85f, v1, light, alpha[i + 1]);
            vertex(vc, pose, a[i + 1], normal, 0.15f, v1, light, alpha[i + 1]);
        }
    }

    private static float near(Vec3 p) {
        float d = (float) p.distanceTo(cam);
        return Mth.clamp((d - 0.5f) / 2.2f, 0.12f, 1f);
    }

    static void vertex(VertexConsumer vc, PoseStack.Pose pose, Vec3 p, Vec3 n, float u, float v, int light, int alpha) {
        int r = (tint >> 16) & 0xFF, g = (tint >> 8) & 0xFF, b = tint & 0xFF;
        if (shade != 0) {
            // living mercury: a dark chrome mirror. What sells liquid metal is the reflected world: a hard bright horizon line,
            // the sky above it, dark ground below it, a fresnel sheen at grazing angles and a pinpoint sun. The normal is
            // stirred by slow travelling ripples so all of that crawls over the surface as it moves.
            Vec3 view = (shade == 1 ? cam.subtract(p) : p.scale(-1)).normalize();
            float rip = 0.16f;
            n = n.add(rip * Mth.sin((float) (p.x * 6.3 + p.y * 2.1) + ftime * 0.21f), rip * Mth.sin((float) (p.y * 5.7 + p.z * 1.7) + ftime * 0.17f),
                    rip * Mth.sin((float) (p.z * 6.9 + p.x * 1.3) - ftime * 0.19f)).normalize();
            double nv = n.dot(view);
            if (nv < 0) {
                n = n.scale(-1);
                nv = -nv;
            }
            Vec3 refl = n.scale(2 * nv).subtract(view);           // mirror direction
            float y = (float) refl.y;
            float fres = 0.55f + 0.45f * (float) Math.pow(1 - nv, 3); // a dark mirror head-on, a bright one at the edges
            float er, eg, eb;
            if (y >= 0) { // the sky: pale at the horizon, deep overhead
                float k = (float) Math.pow(y, 0.45);
                er = Mth.lerp(k, horR, skyR);
                eg = Mth.lerp(k, horG, skyG);
                eb = Mth.lerp(k, horB, skyB);
                float edge = Math.max(0f, 1f - y / 0.07f); // the horizon line itself, hard and white
                er += 0.55f * edge;
                eg += 0.55f * edge;
                eb += 0.55f * edge;
            } else { // the ground: dark, with crimson bounce light from the molten iron below
                float k = Math.min(1f, -y * 3f);
                er = Mth.lerp(k, 0.22f, 0.10f);
                eg = Mth.lerp(k, 0.13f, 0.03f);
                eb = Mth.lerp(k, 0.13f, 0.04f);
            }
            float lum = (er + eg + eb) / 3f; // mercury is silver: the world comes back nearly colourless, and in hard contrast
            er = Mth.lerp(0.75f, er, lum);
            eg = Mth.lerp(0.75f, eg, lum);
            eb = Mth.lerp(0.72f, eb, lum);
            float con = (float) Math.pow(Math.min(1f, lum), 2.2) / Math.max(0.05f, lum);
            er *= con;
            eg *= con;
            eb *= con;
            float spec = (float) Math.pow(Math.max(0, refl.dot(KEY_LIGHT)), 90) * 1.4f + (float) Math.pow(Math.max(0, refl.dot(KEY_LIGHT)), 14) * 0.18f;
            float spec2 = (float) Math.pow(Math.max(0, refl.dot(FILL_LIGHT)), 10) * 0.3f;
            float base = 8f; // the iron's own black
            float cr = base + 255 * (er * fres * 1.15f + spec + spec2);
            float cg = base + 255 * (eg * fres * 1.15f + spec + spec2 * 0.2f);
            float cb = base + 3 + 255 * (eb * fres * 1.2f + spec + spec2 * 0.3f);
            r = (int) Math.min(255, cr * r / 255f);
            g = (int) Math.min(255, cg * g / 255f);
            b = (int) Math.min(255, cb * b / 255f);
        }
        vc.addVertex(pose, (float) p.x, (float) p.y, (float) p.z)
                .setColor(r, g, b,
                        Mth.clamp((int) (alpha * ((tint >>> 24) & 0xFF) / 255 * (nearFade && shade == 1 ? near(p) : 1f)), 0, 255))
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, (float) n.x, (float) n.y, (float) n.z);
    }
}
