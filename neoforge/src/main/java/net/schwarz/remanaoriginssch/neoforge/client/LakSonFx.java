package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import net.schwarz.remanaoriginssch.neoforge.logic.LakSon;
import net.schwarz.remanaoriginssch.neoforge.power.LakSonPower;

/**
 * Phi Lak Son visuals. Language: the world is a sheet that can be cut. A vertical seam of absolute black with a
 * moon-silver rim opens and things slip through it; what is taken leaves an echo (a pale, translucent copy of the body)
 * that folds, sinks or crumples. Palette: void black, dusk violet, moon silver. No smoke, no vanilla particles.
 * <ul>
 *   <li>Hidden entities: nobody sees them; their caster (and the erased owner, in third person) sees a pale ghost.</li>
 *   <li>Screen: erased = a cold silver rim round the view; inside the hidden dimension = the world seen through a
 *       closing ring of dark violet.</li>
 * </ul>
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class LakSonFx {
    static final int VIOLET = 0x7A5CFF, MOON = 0xDDE3FF, VOID = 0x07050C;
    private static final ResourceLocation VIGNETTE = ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "textures/misc/ls_vignette.png");
    private static final Int2IntOpenHashMap MODE = new Int2IntOpenHashMap();
    private static final Int2IntOpenHashMap CASTER = new Int2IntOpenHashMap();
    private static float veilErase, veilDomain; // smoothed screen veils
    private static float tear;                  // a brief tear across the view when a great seam opens nearby
    private static int lastPower = -1;

    private record Fx(FxNet.Vfx v, long start) {
        Vec3 at() {
            return new Vec3(v.x(), v.y(), v.z());
        }
    }

    /** A pale copy of a body, frozen in its pose at the moment it was made. */
    private record Echo(int entityId, Vec3 pos, float bodyRot, float netHead, float pitch, float limbPos, float limbSpeed,
                        float age, int mode, long start, int ticks) {}

    private static final List<Fx> EFFECTS = new ArrayList<>();

    /** A footstep the void swallows: a small black well with a silver rim that pulls in and closes. */
    private record Well(Vec3 at, long start) {}

    private static final List<Well> WELLS = new ArrayList<>();
    private static float stepDist;
    private static final List<Echo> ECHOES = new ArrayList<>();

    private LakSonFx() {}

    // ------------------------------------------------------------------ state from the server
    public static void onHidden(FxNet.Hidden h) {
        if (h.mode() == 0) {
            MODE.remove(h.entityId());
            CASTER.remove(h.entityId());
        } else {
            MODE.put(h.entityId(), h.mode());
            CASTER.put(h.entityId(), h.casterId());
        }
    }

    static int mode(int id) {
        return MODE.getOrDefault(id, 0);
    }

    static void spawn(FxNet.Vfx v) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        long now = mc.level.getGameTime();
        if (v.kind() == LakSon.ECHO) {
            if (mc.level.getEntity(v.entityId()) instanceof LivingEntity le && (int) v.aux() == LakSon.E_EMERGE) // reality shatters as it lets go
                ArkomFx.spell(ArkomFx.SHARDS, -1, le.position(), Vec3.ZERO, 1f, 30, 0, ArkomFx.MOON, ArkomFx.VIOLET, v.seed());
            if (mc.level.getEntity(v.entityId()) instanceof LivingEntity le) {
                ECHOES.add(new Echo(le.getId(), le.position(), le.yBodyRot, le.yHeadRot - le.yBodyRot, le.getXRot(),
                        le.walkAnimation.position(), Math.min(1f, le.walkAnimation.speed()), le.tickCount, (int) v.aux(), now, Math.max(1, v.ticks())));
            }
            return;
        }
        if (v.kind() == LakSon.DEVOUR && v.scale() < 0) { // the rift is gone: drop its core
            Vec3 at = new Vec3(v.x(), v.y(), v.z());
            EFFECTS.removeIf(f -> f.v.kind() == LakSon.CORE && f.at().distanceToSqr(at) < 1);
        }
        if (EFFECTS.size() < 200) EFFECTS.add(new Fx(v, now));
        Vec3 at = new Vec3(v.x(), v.y(), v.z());
        switch (v.kind()) { // light and motes from the physics layer
            case LakSon.SEAM -> {
                if (v.dy() >= 1.5f && at.distanceToSqr(mc.gameRenderer.getMainCamera().getPosition()) < 14 * 14) tear = 1f;
                Atmosphere.distort(at.add(0, v.dy() * 0.5, 0), Math.max(1.5f, v.dy()), 0.9f, Math.max(10, v.ticks()), 0, Atmosphere.LENS); // gravity bends round the seam
                Atmosphere.distort(at.add(0, v.dy() * 0.5, 0), 1.5f, 1.2f, 6, Math.max(0, v.ticks() - 2), Atmosphere.LENS);           // the tethers snap
                if (at.distanceToSqr(mc.gameRenderer.getMainCamera().getPosition()) > 2.5 * 2.5) {
                    FxPhysics.glow(at.add(0, v.dy() * 0.5, 0), v.dy() * 0.6f, 0.22f, 14, VIOLET, 0);
                }
            }
            case LakSon.DEVOUR -> {
                if (v.scale() < 0) {
                    Atmosphere.distort(at, 6f, 1f, 12, 0, Atmosphere.SHOCK); // the rift snaps shut
                    ArkomFx.spell(ArkomFx.SHARDS, -1, at.add(0, -0.5, 0), Vec3.ZERO, 1f, 30, 0, ArkomFx.MOON, ArkomFx.VIOLET, v.seed());
                    FxPhysics.darkLight(at, 7f, ArkomFx.VIOLET, 16);
                    FxPhysics.glow(at, 2.6f, 0.5f, 14, MOON, 0);
                    FxPhysics.glow(at, 0.7f, 0.9f, 4, 0xFFFFFF, 0);
                }
            }
            case LakSon.SEAL -> {
                FxPhysics.light(at, 2.2f, 0.35f, 40, 0);
                Atmosphere.distort(at, 3.5f, 1f, 40, 0, Atmosphere.LENS);
                FxPhysics.darkLight(at.add(0, 0.5, 0), 6f, ArkomFx.VIOLET, 40);
            }
            case LakSon.DASH -> { // three faint silhouettes strung along the blink
                if (mc.level.getEntity(v.entityId()) instanceof LivingEntity le) {
                    Vec3 d = new Vec3(v.dx(), 0, v.dz());
                    d = d.lengthSqr() < 1e-6 ? Vec3.ZERO : d.normalize();
                    for (int k = 0; k < 3; k++) {
                        ECHOES.add(new Echo(le.getId(), at.add(d.scale(k * 1.1)), le.yBodyRot, 0f, le.getXRot(), le.walkAnimation.position(),
                                0.6f, le.tickCount, LakSon.E_TRAIL, now + k, 8 + k * 2));
                    }
                }
            }
            default -> { }
        }
    }

    // ------------------------------------------------------------------ hiding bodies
    @SubscribeEvent
    public static void renderLiving(RenderLivingEvent.Pre<?, ?> e) {
        LivingEntity le = e.getEntity();
        int mode = mode(le.getId());
        if (mode == 0) return;
        Minecraft mc = Minecraft.getInstance();
        Player me = mc.player;
        if (me == null) return;
        if (mode == LakSon.IN_DOMAIN && mode(me.getId()) == LakSon.IN_DOMAIN) return; // inside, you see each other
        e.setCanceled(true);
        boolean mine = le == me || CASTER.getOrDefault(le.getId(), -1) == me.getId();
        if (!mine) return; // simply gone
        float pt = e.getPartialTick();
        float pulse = 0.22f + 0.06f * Mth.sin((le.tickCount + pt) * 0.15f);
        int argb = argb(pulse, mode == LakSon.IN_DOMAIN ? 0xB8A8FF : MOON);
        drawModel(le, e.getPoseStack(), e.getMultiBufferSource(), LightTexture.FULL_BRIGHT, argb,
                Mth.rotLerp(pt, le.yBodyRotO, le.yBodyRot), Mth.rotLerp(pt, le.yHeadRotO, le.yHeadRot) - Mth.rotLerp(pt, le.yBodyRotO, le.yBodyRot),
                Mth.lerp(pt, le.xRotO, le.getXRot()), le.walkAnimation.position(pt), Math.min(1f, le.walkAnimation.speed(pt)),
                le.tickCount + pt, pt, 1f, 1f, 0f);
    }

    static int argb(float a, int rgb) {
        return (Mth.clamp((int) (a * 255), 0, 255) << 24) | (rgb & 0xFFFFFF);
    }

    /** Draws an entity's own model translucent, in a given pose, at the current pose-stack origin (its feet). */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void drawModel(LivingEntity e, PoseStack ps, MultiBufferSource buf, int light, int argb, float bodyRot,
                                  float netHead, float pitch, float limbPos, float limbSpeed, float age, float pt,
                                  float sx, float sy, float roll) {
        EntityRenderer<?> r = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(e);
        if (!(r instanceof LivingEntityRenderer lr)) return;
        EntityModel<LivingEntity> model = (EntityModel<LivingEntity>) lr.getModel();
        ResourceLocation tex = ((EntityRenderer<LivingEntity>) r).getTextureLocation(e);
        ps.pushPose();
        ps.mulPose(Axis.YP.rotationDegrees(180f - bodyRot));
        if (roll != 0f) ps.mulPose(Axis.ZP.rotationDegrees(roll));
        ps.scale(sx, sy, sx);
        ps.scale(-1f, -1f, 1f);
        if (e instanceof Player) ps.scale(0.9375f, 0.9375f, 0.9375f);
        ps.translate(0f, -1.501f, 0f);
        model.attackTime = 0f;
        model.riding = false;
        model.young = e.isBaby();
        model.prepareMobModel(e, limbPos, limbSpeed, pt);
        model.setupAnim(e, limbPos, limbSpeed, age, netHead, pitch);
        model.renderToBuffer(ps, buf.getBuffer(RenderType.entityTranslucent(tex)), light, OverlayTexture.NO_OVERLAY, argb);
        ps.popPose();
    }

    // ------------------------------------------------------------------ world effects
    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (!ClientFx.ANON_LS_VFX) {
            EFFECTS.clear();
            ECHOES.clear();
            return;
        }
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        long now = mc.level.getGameTime();
        float pt = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        EFFECTS.removeIf(f -> now - f.start > f.v.ticks() + 1);
        ECHOES.removeIf(x -> now - x.start > x.ticks + 1);
        Vec3 cam = e.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        PoseStack ps = e.getPoseStack();
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);

        for (Echo x : ECHOES) drawEcho(mc, x, ps, buffers, now, pt);
        buffers.endBatch();

        PoseStack.Pose pose = ps.last();
        float time = now + pt;
        // void interiors (unlit black, drawn first) ...
        VertexConsumer dark = buffers.getBuffer(RenderType.entityTranslucent(LiquidFx.LIQUID));
        for (Fx f : EFFECTS) if (!wrapsCamera(f, cam)) drawDark(dark, pose, f, t(f, now, pt), cam, time);
        for (Fx f : EFFECTS) if (f.v.kind() == LakSon.HANDS) drawHands(dark, pose, f, t(f, now, pt), mc, pt, cam, time, 0);
        buffers.endBatch(RenderType.entityTranslucent(LiquidFx.LIQUID));
        VertexConsumer ghost = buffers.getBuffer(RenderType.entityTranslucent(LiquidFx.LIQUID));
        for (Fx f : EFFECTS) {
            if (f.v.kind() == LakSon.HANDS) drawHands(ghost, pose, f, t(f, now, pt), mc, pt, cam, time, 1);
            else if (f.v.kind() == LakSon.MANIFEST) drawShroud(ghost, pose, f, t(f, now, pt), mc, pt, cam, time, false);
        }
        buffers.endBatch(RenderType.entityTranslucent(LiquidFx.LIQUID));
        // ... then the moonlit rims, stars and halos
        VertexConsumer glow = buffers.getBuffer(GlowRender.ADDITIVE);
        for (Fx f : EFFECTS) if (!wrapsCamera(f, cam)) drawGlow(glow, pose, f, t(f, now, pt), cam, time, mc, pt);
        for (Fx f : EFFECTS) {
            if (f.v.kind() == LakSon.HANDS) drawHands(glow, pose, f, t(f, now, pt), mc, pt, cam, time, 2);
            else if (f.v.kind() == LakSon.MANIFEST) drawShroud(glow, pose, f, t(f, now, pt), mc, pt, cam, time, true);
        }
        for (Fx f : EFFECTS) if (f.v.kind() == LakSon.LIFE) drawLife(glow, pose, f, t(f, now, pt), cam, mc, pt);
        drawSpirits(glow, pose, mc, cam, now + pt, pt);
        buffers.endBatch(GlowRender.ADDITIVE);
        for (Fx f : EFFECTS) if (f.v.kind() == LakSon.ITEM_TAKE) drawItem(f, t(f, now, pt), ps, buffers, mc, now + pt);
        buffers.endBatch();
        ps.popPose();
    }

    /** A seam opened right where the camera is (your own, in first person) would only fog the view: skip it. */
    private static boolean wrapsCamera(Fx f, Vec3 cam) {
        if (f.v.kind() != LakSon.SEAM) return false;
        Vec3 at = f.at();
        double dx = at.x - cam.x, dz = at.z - cam.z;
        return dx * dx + dz * dz < 0.8 * 0.8 && cam.y > at.y - 0.5 && cam.y < at.y + f.v.dy() + 0.5;
    }

    private static float t(Fx f, long now, float pt) {
        return Mth.clamp((now - f.start + pt) / Math.max(1, f.v.ticks()), 0f, 1f);
    }

    private static void drawEcho(Minecraft mc, Echo x, PoseStack ps, MultiBufferSource buf, long now, float pt) {
        if (!(mc.level.getEntity(x.entityId) instanceof LivingEntity le)) return;
        if (le == mc.player && mc.options.getCameraType().isFirstPerson() && x.mode != LakSon.E_CORPSE) return; // it would wrap the camera
        float u = Mth.clamp((now - x.start + pt) / x.ticks, 0f, 1f);
        float a, sx = 1f, sy = 1f, roll = 0f, dy = 0f, side = 0f;
        int col = MOON;
        switch (x.mode) {
            case LakSon.E_RISE -> { // vanishing: the image thins and lifts away
                a = 0.45f * (1f - u);
                sx = 1f - 0.6f * u;
                sy = 1f + 0.15f * u;
                dy = 0.7f * u * u;
            }
            case LakSon.E_FOLD -> { // taken: folded flat into the seam beside it
                float k = u * u;
                a = 0.5f * (1f - 0.6f * u);
                sx = Math.max(0.02f, 1f - k);
                side = 0.35f * k;
                col = 0xB8A8FF;
            }
            case LakSon.E_SINK -> { // its weight left behind, sinking through the floor
                a = 0.35f * (1f - u);
                dy = -1.9f * u * u;
                col = 0x9C8CFF;
            }
            case LakSon.E_CORPSE -> { // the illusion that died: falls, lies still, dissolves
                float fall = Math.min(1f, u / 0.25f);
                roll = 90f * fall * fall;
                a = u < 0.6f ? 0.85f : 0.85f * (1f - (u - 0.6f) / 0.4f);
                dy = -0.35f * Math.max(0f, u - 0.6f) / 0.4f;
                col = 0xFFFFFF;
            }
            case LakSon.E_TRAIL -> a = 0.3f * (1f - u);
            case LakSon.E_EMERGE -> { // stepping out: the image unfolds over the returning body
                a = 0.45f * (1f - u);
                sx = Math.max(0.02f, LiquidFx.easeOut(u));
            }
            default -> { // E_SPLIT: its power torn out of it, pulled down into the dark
                a = 0.7f * (1f - u);
                dy = -1.3f * u * u;
                side = -0.25f * u;
                sx = 1f + 0.2f * u;
                col = 0x8A6CFF;
            }
        }
        if (a <= 0.01f) return;
        if (x.pos.add(0, 1, 0).distanceToSqr(mc.gameRenderer.getMainCamera().getPosition()) < 1.6 * 1.6) return; // sitting on the camera
        Vec3 right = new Vec3(-Mth.cos(x.bodyRot * Mth.DEG_TO_RAD), 0, -Mth.sin(x.bodyRot * Mth.DEG_TO_RAD));
        Vec3 p = x.pos.add(0, dy, 0).add(right.scale(side));
        ps.pushPose();
        ps.translate(p.x, p.y, p.z);
        drawModel(le, ps, buf, LightTexture.FULL_BRIGHT, argb(a, col), x.bodyRot, x.netHead, x.pitch, x.limbPos, x.limbSpeed,
                x.age, pt, sx, sy, roll);
        ps.popPose();
    }

    /** Opening curve of a seam: snaps open, holds, seals shut. */
    private static float open(float t) {
        return t < 0.22f ? LiquidFx.easeOutBack(t / 0.22f) : t > 0.68f ? Math.max(0f, 1f - (t - 0.68f) / 0.32f) : 1f;
    }

    /** Edge points of a vertical seam (lens shape, ragged), facing the camera. side = -1 / +1. */
    private static Vec3[] seamEdge(Vec3 base, float h, float w, Vec3 across, int seed, int side, int n) {
        Vec3[] pts = new Vec3[n + 1];
        for (int i = 0; i <= n; i++) {
            float s = i / (float) n;
            float jag = 1f + 0.35f * (LiquidFx.rnd(seed + side, i) - 0.5f) * Mth.sin(Mth.PI * s);
            float half = w * (float) Math.pow(Mth.sin(Mth.PI * s), 0.8) * jag;
            pts[i] = base.add(0, s * h, 0).add(across.scale(side * half));
        }
        return pts;
    }

    private static Vec3 across(Vec3 at, Vec3 cam) {
        Vec3 to = cam.subtract(at).multiply(1, 0, 1);
        if (to.lengthSqr() < 1e-6) return new Vec3(1, 0, 0);
        to = to.normalize();
        return new Vec3(-to.z, 0, to.x);
    }

    private static void drawDark(VertexConsumer vc, PoseStack.Pose pose, Fx f, float t, Vec3 cam, float time) {
        FxNet.Vfx v = f.v;
        Vec3 at = f.at();
        switch (v.kind()) {
            case LakSon.SEAM -> voidLens(vc, pose, at, v.dy(), v.scale() * open(t), across(at, cam), v.seed());
            case LakSon.CORE -> {
                float o = Math.min(1f, t * 20f) * (t > 0.95f ? (1f - t) / 0.05f : 1f);
                float breathe = 1f + 0.12f * Mth.sin(time * 0.2f);
                voidLens(vc, pose, at.add(0, -0.55, 0), 1.1f, 0.22f * o * breathe, across(at, cam), v.seed());
            }
            case LakSon.DEVOUR -> {
                if (v.scale() >= 0) voidLens(vc, pose, at.add(0, -0.7, 0), 1.4f, 0.22f + 0.3f * v.scale(), across(at, cam), v.seed());
                else voidLens(vc, pose, at.add(0, -0.8, 0), 1.6f, 0.55f * open(Math.min(1f, 0.68f + t * 0.32f)), across(at, cam), v.seed());
            }
            case LakSon.WEIGHT_FX -> { // a seam lying on the floor under the feet
                float o = open(t);
                Vec3 dir = new Vec3(1, 0, 0);
                Vec3[] a = flatEdge(at.add(0, 0.03, 0), 1.6f, 0.22f * o, dir, -1), b = flatEdge(at.add(0, 0.03, 0), 1.6f, 0.22f * o, dir, 1);
                fill(vc, pose, a, b, new Vec3(0, 1, 0));
            }
            case LakSon.SEAL -> { // the void opens under the sealed one
                float o = open(t);
                LiquidFx.tint = (220 << 24) | VOID;
                LiquidFx.flatRing(vc, pose, at.add(0, 0.03, 0), 0f, 1.1f * o, 255, LightTexture.FULL_BRIGHT);
                LiquidFx.tint = 0xFFFFFFFF;
            }
            case LakSon.ITEM_TAKE -> {
                float o1 = open(Math.min(1f, t / 0.55f));
                voidLens(vc, pose, at.add(0, -0.3, 0), 0.6f, 0.13f * o1, across(at, cam), v.seed());
                if (t > 0.4f) {
                    Vec3 dst = at.add(v.dx(), v.dy(), v.dz());
                    voidLens(vc, pose, dst.add(0, -0.25, 0), 0.5f, 0.1f * open((t - 0.4f) / 0.6f), across(dst, cam), v.seed() + 7);
                }
            }
            case LakSon.WOUND -> {
                if (v.scale() < 0) return;
                if (!(Minecraft.getInstance().level.getEntity(v.entityId()) instanceof LivingEntity le)) return;
                for (int k = 0; k < 3; k++) { // wounds folded shut one after another
                    float tt = Mth.clamp((t - k * 0.12f) / 0.6f, 0f, 1f);
                    Vec3 p = le.position().add((LiquidFx.rnd(v.seed(), k) - 0.5) * 0.5, le.getBbHeight() * (0.35 + 0.45 * LiquidFx.rnd(v.seed(), k + 3)), (LiquidFx.rnd(v.seed(), k + 6) - 0.5) * 0.5);
                    voidLens(vc, pose, p, 0.45f, 0.08f * open(tt), across(p, cam), v.seed() + k);
                }
            }
            default -> { }
        }
    }

    private static Vec3[] flatEdge(Vec3 c, float len, float w, Vec3 dir, int side) {
        int n = 14;
        Vec3[] pts = new Vec3[n + 1];
        Vec3 perp = new Vec3(-dir.z, 0, dir.x);
        for (int i = 0; i <= n; i++) {
            float s = i / (float) n;
            pts[i] = c.add(dir.scale((s - 0.5f) * len)).add(perp.scale(side * w * (float) Math.pow(Mth.sin(Mth.PI * s), 0.8)));
        }
        return pts;
    }

    /** The black inside of a seam. */
    private static void voidLens(VertexConsumer vc, PoseStack.Pose pose, Vec3 base, float h, float w, Vec3 across, int seed) {
        if (w < 0.004f) return;
        Vec3[] l = seamEdge(base, h, w, across, seed, -1, 18), r = seamEdge(base, h, w, across, seed, 1, 18);
        fill(vc, pose, l, r, across.cross(new Vec3(0, 1, 0)));
    }

    private static void fill(VertexConsumer vc, PoseStack.Pose pose, Vec3[] l, Vec3[] r, Vec3 n) {
        LiquidFx.tint = (245 << 24) | VOID;
        int[] al = new int[l.length];
        java.util.Arrays.fill(al, 255);
        LiquidFx.ribbon(vc, pose, l, r, al, n, LightTexture.FULL_BRIGHT);
        LiquidFx.tint = 0xFFFFFFFF;
    }

    private static void rim(VertexConsumer vc, PoseStack.Pose pose, Vec3[] edge, float width, float alpha, Vec3 cam) {
        for (int i = 0; i < edge.length - 1; i++) {
            FxPhysics.beam(vc, pose, edge[i], edge[i + 1], width, argb(alpha, MOON), cam);
        }
        FxPhysics.haloAlong(vc, pose, edge, 3, width * 9f, argb(alpha * 0.18f, VIOLET), cam);
    }

    private static void seamGlow(VertexConsumer vc, PoseStack.Pose pose, Vec3 base, float h, float w, Vec3 cam, int seed, float time, float alpha) {
        seamGlow(vc, pose, base, h, w, cam, seed, time, alpha, 1f);
    }

    /** o = how far the seam has opened (0..1): the stitches that held it shut snap as it opens and sew again as it closes. */
    private static void seamGlow(VertexConsumer vc, PoseStack.Pose pose, Vec3 base, float h, float w, Vec3 cam, int seed, float time, float alpha, float o) {
        if (w < 0.004f) return;
        Vec3 ac = across(base, cam);
        Vec3[] lft = seamEdge(base, h, w, ac, seed, -1, 18), rgt = seamEdge(base, h, w, ac, seed, 1, 18);
        rim(vc, pose, lft, 0.035f, alpha, cam);
        rim(vc, pose, rgt, 0.035f, alpha, cam);
        // the dark beyond: its stars lie deep behind the cut and slide against it as you move
        double par = cam.subtract(base).dot(ac);
        int stars = 6 + (int) (h * 4);
        for (int k = 0; k < stars; k++) {
            float s = 0.12f + 0.76f * LiquidFx.rnd(seed, k + 40) + 0.03f * Mth.sin(time * 0.03f + k);
            float half = 0.8f * w * (float) Math.pow(Math.max(0f, Mth.sin(Mth.PI * s)), 0.8);
            if (half < 0.01f) continue;
            float depth = 0.5f + LiquidFx.rnd(seed, k + 60);
            float x = (float) ((LiquidFx.rnd(seed, k + 50) - 0.5f) * 2f * half - par * 0.09 * depth);
            x = ((x + half) % (2 * half) + 2 * half) % (2 * half) - half;
            float edge = 1f - Math.abs(x) / half; // stars fade at the lips
            float tw = 0.5f + 0.5f * Mth.sin(time * 0.3f + k * 2f);
            FxPhysics.billboard(vc, pose, base.add(0, s * h, 0).add(ac.scale(x)), 0.02f + 0.02f / depth, argb(alpha * tw * Math.min(1f, edge * 3f), 0xFFFFFF), cam);
        }
        // frayed fibres along the torn lips, stirring in a wind from the other side
        for (int side = -1; side <= 1; side += 2) {
            Vec3[] e = side < 0 ? lft : rgt;
            for (int i = 2; i < e.length - 2; i += 2) {
                float len = (0.04f + 0.08f * LiquidFx.rnd(seed + side, i + 70)) * Math.min(1f, h);
                Vec3 tip = e[i].add(ac.scale(side * len)).add(0, 0.035 * Mth.sin(time * 0.35f + i + side), 0);
                FxPhysics.beam(vc, pose, e[i], tip, 0.006f, argb(alpha * 0.55f, MOON), cam);
            }
        }
        // the stitches
        if (o < 0.999f) for (int j = 0; j < 5; j++) {
            int idx = 3 + j * 3;
            float snapAt = 0.3f + 0.12f * j + 0.08f * LiquidFx.rnd(seed, j + 80);
            if (o < snapAt) {
                FxPhysics.beam(vc, pose, lft[idx], rgt[idx], 0.008f, argb(alpha, 0xFFF2D8), cam);
            } else {
                float k = (o - snapAt) / 0.2f;
                if (k >= 1f) continue;
                Vec3 mid = lft[idx].lerp(rgt[idx], 0.5);
                FxPhysics.beam(vc, pose, lft[idx], lft[idx].lerp(mid, 1f - k).add(0, -0.12 * k, 0), 0.007f, argb(alpha * (1f - k), 0xFFF2D8), cam);
                FxPhysics.beam(vc, pose, rgt[idx], rgt[idx].lerp(mid, 1f - k).add(0, -0.12 * k, 0), 0.007f, argb(alpha * (1f - k), 0xFFF2D8), cam);
            }
        }
        // the incantation that cut it, written down both lips
        for (int side = -1; side <= 1; side += 2) {
            Vec3[] e = side < 0 ? lft : rgt;
            for (int i = 3, g = 0; i < e.length - 2; i += 3, g++) {
                float wp = Mth.clamp((o - 0.15f - g * 0.08f) * 3f, 0f, 1f);
                float gs = 0.13f * Math.min(1.4f, h * 0.6f);
                Vec3 gc = e[i].add(ac.scale(side * (0.1 + gs * 0.6))).add(0, 0.03 * Mth.sin(time * 0.1f + i), 0);
                float chant = 0.6f + 0.4f * Math.max(0f, Mth.sin(time * 0.15f - g * 0.9f));
                ArkomFx.glyph(vc, pose, seed + g * 2 + (side > 0 ? 1 : 0), gc, ac.scale(-1), new Vec3(0, 1, 0), gs, wp,
                        argb(alpha * chant, ArkomFx.LS_SCRIPT), argb(alpha, 0xFFFFFF), cam);
            }
        }
        if (h < 1.2f) return;
        // kranok flames curl off both tips
        for (int tip = 0; tip < 2; tip++) {
            Vec3 p = tip == 0 ? base : base.add(0, h, 0);
            Vec3 d = new Vec3(0, tip == 0 ? -1 : 1, 0);
            for (int side = -1; side <= 1; side += 2) {
                float len = 0.38f * h * Math.min(1f, o) * (1f + 0.06f * Mth.sin(time * 0.5f + side + tip * 2));
                ArkomFx.kranok(vc, pose, p, d, ac.scale(side), len, 0.85f, 0.035f, alpha * 0.9f, ArkomFx.LS_SCRIPT, ArkomFx.LS_HOT, cam);
            }
        }
        if (h < 1.5f || w < 0.12f || o < 0.85f) return;
        // and something on the other side looks back
        float eo = Math.min(1f, (o - 0.85f) / 0.15f);
        float ph = (time * 0.035f + LiquidFx.rnd(seed, 99)) % 1f;
        if (ph > 0.93f) eo *= Math.abs(ph - 0.965f) / 0.035f; // a slow blink
        Vec3 ec = base.add(0, h * 0.6 + 0.04 * Mth.sin(time * 0.04f), 0).add(ac.scale(0.15f * w * Mth.sin(time * 0.02f + seed)));
        float sep = Math.min(0.32f * w, 0.11f);
        for (int side = -1; side <= 1; side += 2) {
            Vec3 e = ec.add(ac.scale(side * sep));
            FxPhysics.beam(vc, pose, e.subtract(ac.scale(0.05)), e.add(ac.scale(0.05)), 0.016f * eo, argb(alpha * eo, 0xFFF4E0), cam);
            FxPhysics.billboard(vc, pose, e, 0.012f * eo, argb(alpha * eo, 0xFFFFFF), cam);
            FxPhysics.billboard(vc, pose, e, 0.12f, argb(alpha * 0.15f * eo, VIOLET), cam);
        }
    }

    private static void drawGlow(VertexConsumer vc, PoseStack.Pose pose, Fx f, float t, Vec3 cam, float time, Minecraft mc, float pt) {
        FxNet.Vfx v = f.v;
        Vec3 at = f.at();
        switch (v.kind()) {
            case LakSon.SEAM -> {
                seamGlow(vc, pose, at, v.dy(), v.scale() * open(t), cam, v.seed(), time, 0.95f, open(t));
                for (int g = 0; g < 4; g++) { // script drifting up out of the cut and fading
                    float u = (time * 0.015f + g * 0.25f) % 1f;
                    Vec3 gp = at.add(0, v.dy() * u, 0).add(across(at, cam).scale((g % 2 == 0 ? 1 : -1) * (0.25 + v.scale() * open(t))));
                    ArkomFx.glyphFacing(vc, pose, v.seed() + g, gp, 0.2f, 0f, 1f, argb(0.7f * open(t) * Mth.sin(Mth.PI * u), MOON), argb(open(t), 0xFFFFFF), cam);
                }
                Player caster = seamCaster(mc, at);
                if (caster != null && caster.distanceToSqr(at) > 1.5) { // silver filaments from the hands to the seam's heart, like puppet strings
                    Vec3 hand = LiquidFx.handOf(caster, pt), mid = at.add(0, v.dy() * 0.5, 0);
                    float shiver = t > 0.8f ? (t - 0.8f) / 0.2f : 0f; // they thrum before they snap
                    for (int k = 0; k < 3; k++) {
                        Vec3 prev = hand;
                        for (int i = 1; i <= 10; i++) {
                            float u = i / 10f;
                            Vec3 p = hand.lerp(mid, u).add(0, -0.25 * 4 * u * (1 - u) + (k - 1) * 0.06 * Mth.sin(Mth.PI * u), 0)
                                    .add(0, shiver * 0.08f * Mth.sin(time * 9f + i * 2f + k) * Mth.sin(Mth.PI * u), 0);
                            FxPhysics.beam(vc, pose, prev, p, 0.008f, argb(0.6f * open(t) * (0.7f + 0.3f * shiver), MOON), cam);
                            prev = p;
                        }
                    }
                }
            }
            case LakSon.CORE -> {
                float o = Math.min(1f, t * 20f) * (t > 0.95f ? (1f - t) / 0.05f : 1f);
                float breathe = 1f + 0.12f * Mth.sin(time * 0.2f);
                seamGlow(vc, pose, at.add(0, -0.55, 0), 1.1f, 0.22f * o * breathe, cam, v.seed(), time, 0.9f);
                FxPhysics.billboard(vc, pose, at, 1.2f * o, argb(0.18f, VIOLET), cam);
                FxPhysics.beam(vc, pose, at, at.add(0, 7, 0), 0.25f, argb(0.12f * o, VIOLET), cam); // seen from afar
                for (int k = 0; k < 6; k++) { // motes circling the wound in the world
                    float a = time * 0.08f + k * Mth.TWO_PI / 6;
                    Vec3 p = at.add(Mth.cos(a) * 0.7, 0.3 * Mth.sin(time * 0.05f + k), Mth.sin(a) * 0.7);
                    FxPhysics.billboard(vc, pose, p, 0.05f, argb(0.8f * o, MOON), cam);
                }
            }
            case LakSon.DEVOUR -> {
                Entity who = mc.level.getEntity(v.entityId());
                if (v.scale() >= 0) {
                    seamGlow(vc, pose, at.add(0, -0.7, 0), 1.4f, 0.22f + 0.3f * v.scale(), cam, v.seed(), time, 1f);
                    if (who != null) { // the rift's light streams into the one devouring it
                        Vec3 to = who.getPosition(pt).add(0, 1.0, 0);
                        for (int k = 0; k < 10; k++) {
                            float s = (k / 10f + t) % 1f;
                            Vec3 ctrl = at.lerp(to, 0.5).add(0, 0.8, 0);
                            FxPhysics.billboard(vc, pose, LiquidFx.bezier(at, ctrl, to, s), 0.06f * (1f - s * 0.5f), argb(0.9f, MOON), cam);
                        }
                    }
                } else {
                    seamGlow(vc, pose, at.add(0, -0.8, 0), 1.6f, 0.55f * open(Math.min(1f, 0.68f + t * 0.32f)), cam, v.seed(), time, 1f);
                }
            }
            case LakSon.FOLD -> { // the world ripples like cloth around the cut
                for (int k = 0; k < 3; k++) {
                    float u = Mth.clamp((t - k * 0.14f) / 0.7f, 0f, 1f);
                    if (u <= 0f || u >= 1f) continue;
                    float r = v.scale() * LiquidFx.easeOut(u);
                    flatGlowRing(vc, pose, at.add(0, 0.04 + k * 0.01, 0), r, 0.12f + 0.2f * (1f - u), argb(0.45f * (1f - u), k == 1 ? MOON : VIOLET));
                }
            }
            case LakSon.WEIGHT_FX -> {
                float o = open(t);
                Vec3 dir = new Vec3(1, 0, 0);
                for (int side = -1; side <= 1; side += 2) {
                    Vec3[] e = flatEdge(at.add(0, 0.04, 0), 1.6f, 0.22f * o, dir, side);
                    for (int i = 0; i < e.length - 1; i++) FxPhysics.beam(vc, pose, e[i], e[i + 1], 0.03f, argb(0.9f, MOON), cam);
                }
            }
            case LakSon.SEAL -> {
                float o = open(t);
                flatGlowRing(vc, pose, at.add(0, 0.05, 0), 1.1f * o, 0.08f, argb(0.8f, MOON));
                flatGlowRing(vc, pose, at.add(0, 0.05, 0), 1.6f * o, 0.25f, argb(0.3f, VIOLET));
            }
            case LakSon.ITEM_TAKE -> {
                seamGlow(vc, pose, at.add(0, -0.3, 0), 0.6f, 0.13f * open(Math.min(1f, t / 0.55f)), cam, v.seed(), time, 0.9f);
                if (t > 0.4f) {
                    Vec3 dst = at.add(v.dx(), v.dy(), v.dz());
                    seamGlow(vc, pose, dst.add(0, -0.25, 0), 0.5f, 0.1f * open((t - 0.4f) / 0.6f), cam, v.seed() + 7, time, 0.9f);
                }
            }
            case LakSon.WOUND -> {
                if (!(mc.level.getEntity(v.entityId()) instanceof LivingEntity le)) return;
                for (int k = 0; k < 3; k++) {
                    float tt = Mth.clamp((t - k * 0.12f) / 0.6f, 0f, 1f);
                    Vec3 p = le.getPosition(pt).add((LiquidFx.rnd(v.seed(), k) - 0.5) * 0.5, le.getBbHeight() * (0.35 + 0.45 * LiquidFx.rnd(v.seed(), k + 3)), (LiquidFx.rnd(v.seed(), k + 6) - 0.5) * 0.5);
                    if (v.scale() >= 0) seamGlow(vc, pose, p, 0.45f, 0.08f * open(tt), cam, v.seed() + k, time, 0.9f);
                    else FxPhysics.billboard(vc, pose, p, 0.45f * (1f - tt), argb(0.55f * (1f - tt), 0xC0182A), cam); // the wounds come back
                }
            }
            case LakSon.DASH -> {
                Vec3 d = new Vec3(v.dx(), v.dy(), v.dz());
                d = d.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : d.normalize();
                float u = LiquidFx.easeOut(t);
                verticalRing(vc, pose, at.add(0, 0.9, 0), d, 0.4f + 1.1f * u, argb(0.6f * (1f - t), MOON));
                verticalRing(vc, pose, at.add(0, 0.9, 0).add(d.scale(0.5)), d, 0.2f + 0.7f * u, argb(0.4f * (1f - t), VIOLET));
            }
            default -> { }
        }
    }

    private static void flatGlowRing(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, float r, float w, int argb) {
        int n = 48;
        Vec3 up = new Vec3(0, 1, 0);
        LiquidFx.tint = argb;
        for (int i = 0; i < n; i++) {
            float a0 = i * Mth.TWO_PI / n, a1 = (i + 1) * Mth.TWO_PI / n;
            Vec3 d0 = new Vec3(Mth.cos(a0), 0, Mth.sin(a0)), d1 = new Vec3(Mth.cos(a1), 0, Mth.sin(a1));
            float r0 = Math.max(0f, r - w), r1 = r + w;
            LiquidFx.vertex(vc, pose, c.add(d0.scale(r0)), up, 0f, 0.5f, LightTexture.FULL_BRIGHT, 255);
            LiquidFx.vertex(vc, pose, c.add(d0.scale(r1)), up, 1f, 0.5f, LightTexture.FULL_BRIGHT, 255);
            LiquidFx.vertex(vc, pose, c.add(d1.scale(r1)), up, 1f, 0.5f, LightTexture.FULL_BRIGHT, 255);
            LiquidFx.vertex(vc, pose, c.add(d1.scale(r0)), up, 0f, 0.5f, LightTexture.FULL_BRIGHT, 255);
        }
        LiquidFx.tint = 0xFFFFFFFF;
    }

    private static void verticalRing(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, Vec3 axis, float r, int argb) {
        Vec3 a = axis.cross(new Vec3(0, 1, 0));
        a = a.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : a.normalize();
        Vec3 b = a.cross(axis).normalize();
        int n = 40;
        float w = 0.08f;
        LiquidFx.tint = argb;
        for (int i = 0; i < n; i++) {
            float a0 = i * Mth.TWO_PI / n, a1 = (i + 1) * Mth.TWO_PI / n;
            Vec3 d0 = a.scale(Mth.cos(a0)).add(b.scale(Mth.sin(a0))), d1 = a.scale(Mth.cos(a1)).add(b.scale(Mth.sin(a1)));
            LiquidFx.vertex(vc, pose, c.add(d0.scale(r - w)), axis, 0f, 0.5f, LightTexture.FULL_BRIGHT, 255);
            LiquidFx.vertex(vc, pose, c.add(d0.scale(r + w)), axis, 1f, 0.5f, LightTexture.FULL_BRIGHT, 255);
            LiquidFx.vertex(vc, pose, c.add(d1.scale(r + w)), axis, 1f, 0.5f, LightTexture.FULL_BRIGHT, 255);
            LiquidFx.vertex(vc, pose, c.add(d1.scale(r - w)), axis, 0f, 0.5f, LightTexture.FULL_BRIGHT, 255);
        }
        LiquidFx.tint = 0xFFFFFFFF;
    }

    /** Disarm: the item shrinks into a seam at the victim and pops out of one at the thief's hand, tiny, then gone. */
    private static void drawItem(Fx f, float t, PoseStack ps, MultiBufferSource buf, Minecraft mc, float time) {
        ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.byId((int) f.v.aux()));
        if (stack.isEmpty()) return;
        Vec3 at = f.at();
        Vec3 dst = at.add(f.v.dx(), f.v.dy(), f.v.dz());
        Vec3 p;
        float s;
        if (t < 0.45f) {
            float u = t / 0.45f;
            p = at.add(0, 0.05 * Mth.sin(u * 9f), 0);
            s = 0.55f * (1f - u * u);
        } else {
            float u = (t - 0.45f) / 0.55f;
            p = dst;
            s = 0.35f * Mth.sin(Mth.PI * Math.min(1f, u * 1.2f));
        }
        if (s <= 0.01f) return;
        ps.pushPose();
        ps.translate(p.x, p.y, p.z);
        ps.mulPose(Axis.YP.rotation(time * 0.4f));
        ps.scale(s, s, s);
        mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ps, buf, mc.level, 0);
        ps.popPose();
    }

    // ------------------------------------------------------------------ the contracted ghost itself
    /** Rodrigues rotation of v about the unit axis k. */
    private static Vec3 rot(Vec3 v, Vec3 k, float a) {
        double c = Math.cos(a), s = Math.sin(a);
        return v.scale(c).add(k.cross(v).scale(s)).add(k.scale(k.dot(v) * (1 - c)));
    }

    /**
     * One spectral hand, long and gaunt: a bony forearm with a torn sleeve fluttering off it, a flat palm, four
     * three-jointed fingers ending in claws that curl by {@code grip} (0 open, 1 closed), and a thumb.
     * {@code glow} draws only its light (claw glints, the cold halo along the arm) for the emissive pass.
     */
    private static void ghostHand(VertexConsumer vc, PoseStack.Pose pose, Vec3 root, Vec3 palm, float s, float grip, int alpha,
                                  float time, int seed, boolean glow, Vec3 cam) {
        Vec3 f = palm.subtract(root);
        f = f.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : f.normalize();
        Vec3 side = f.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : side.normalize();
        Vec3 up = side.cross(f).normalize(); // back of the hand
        int fb = LightTexture.FULL_BRIGHT;
        Vec3 wrist = palm.subtract(f.scale(0.2 * s));

        // the forearm: thin, sinuous, thinning to nothing inside the seam
        int n = 10;
        Vec3 ctrl = root.lerp(wrist, 0.5).add(up.scale(0.22 * s * Mth.sin(time * 0.12f + seed))).add(side.scale(0.1 * s * Mth.sin(time * 0.09f + seed)));
        Vec3[] arm = new Vec3[n + 1];
        float[] ar = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float u = i / (float) n;
            arm[i] = LiquidFx.bezier(root, ctrl, wrist, u);
            ar[i] = s * (0.025f + 0.045f * u + 0.012f * Mth.sin(Mth.PI * u * 0.8f));
        }

        // the fingers: knuckle -> three bones -> a claw
        Vec3[][] fingers = new Vec3[4][];
        float[] lenK = {0.92f, 1f, 0.95f, 0.76f};
        for (int i = 0; i < 4; i++) {
            float x = (i - 1.5f) * 0.095f * s;
            Vec3 knuckle = palm.add(f.scale(0.19 * s * (1 - 0.1 * Math.abs(i - 1.5f)))).add(side.scale(x));
            Vec3 d = rot(f, up, -(i - 1.5f) * 0.13f * (1 - grip));
            float wig = 0.14f * Mth.sin(time * 0.27f + i * 1.3f + seed) * (1 - 0.6f * grip);
            float[] bone = {0.2f, 0.15f, 0.11f, 0.09f};
            float[] curl = {0.15f + 0.85f * grip + wig, 0.2f + 1.05f * grip + wig, 0.15f + 0.85f * grip, 0.35f + 0.3f * grip};
            Vec3[] p = new Vec3[5];
            p[0] = knuckle;
            for (int j = 0; j < 4; j++) {
                d = rot(d, side, -curl[j]);
                p[j + 1] = p[j].add(d.scale(bone[j] * lenK[i] * s));
            }
            fingers[i] = p;
        }
        Vec3 tb = wrist.add(side.scale(-0.08 * s)).add(f.scale(0.06 * s));
        Vec3 td0 = f.scale(0.6).add(side.scale(-0.7)).add(up.scale(-0.25)).normalize();
        Vec3 td1 = td0.add(side.scale(0.7 * grip)).add(f.scale(0.4)).add(up.scale(-0.3 * grip)).normalize();
        Vec3 td2 = td1.add(side.scale(0.6 * grip)).add(up.scale(-0.4 * grip)).normalize();
        Vec3 t1 = tb.add(td0.scale(0.13 * s)), t2 = t1.add(td1.scale(0.11 * s)), t3 = t2.add(td2.scale(0.08 * s));

        if (glow) {
            int a = alpha;
            FxPhysics.haloAlong(vc, pose, arm, 3, 0.22f * s, argb(a / 255f * 0.16f, VIOLET), cam);
            FxPhysics.billboard(vc, pose, palm, 0.45f * s, argb(a / 255f * 0.12f, VIOLET), cam);
            float k = a / 255f;
            for (Vec3[] p : fingers) { // a moonlit rim along every bone, the claws catching the light
                for (int j = 0; j < 3; j++) FxPhysics.beam(vc, pose, p[j], p[j + 1], 0.012f * s, argb(0.35f * k, MOON), cam);
                FxPhysics.beam(vc, pose, p[3], p[4], 0.01f * s, argb(k, MOON), cam);
                FxPhysics.billboard(vc, pose, p[4], 0.04f * s, argb(k * 0.9f, 0xFFFFFF), cam);
            }
            FxPhysics.beam(vc, pose, t2, t3, 0.01f * s, argb(k, MOON), cam);
            // sak yant: lines of Khom script burning gold down the forearm, the unalom on the back of the hand
            for (int g = 0; g < 4; g++) {
                int idx = 3 + g * 2;
                Vec3 tan = arm[Math.min(n, idx + 1)].subtract(arm[idx - 1]).normalize();
                Vec3 sk = arm[idx].add(up.scale(ar[idx] + 0.012 * s));
                float write = Mth.clamp(k * 1.4f - g * 0.15f, 0f, 1f);
                ArkomFx.glyph(vc, pose, seed + g, sk, tan, side, 0.13f * s, write, argb(0.95f * k, ArkomFx.LS_SCRIPT), argb(k, 0xFFFFFF), cam);
            }
            ArkomFx.strokes(vc, pose, ArkomFx.unalom(), palm.add(up.scale(0.05 * s)), side, f, 0.2f * s, 1f, 0.007f * s,
                    argb(k, ArkomFx.LS_HOT), 0, cam);
            FxPhysics.billboard(vc, pose, palm.add(up.scale(0.05 * s)), 0.16f * s, argb(0.2f * k, ArkomFx.LS_SCRIPT), cam);
            return;
        }

        LiquidFx.tube(vc, pose, arm, ar, fb, (int) (alpha * 0.75f));
        // the torn sleeve of its shroud, streaming back along the arm
        for (int m = 0; m < 3; m++) {
            float phi = m * Mth.TWO_PI / 3 + 0.4f;
            Vec3 dr = side.scale(Mth.cos(phi)).add(up.scale(Mth.sin(phi)));
            Vec3 wv = dr.cross(f);
            int k = 6;
            Vec3[] a = new Vec3[k + 1], b = new Vec3[k + 1];
            int[] al = new int[k + 1];
            for (int j = 0; j <= k; j++) {
                float u = 1f - 0.65f * j / k;
                int idx = Math.min(n, Math.round(u * n));
                float fl = 0.06f * s * (j / (float) k) * Mth.sin(time * 0.45f + j * 1.1f + m * 2f);
                a[j] = arm[idx].add(dr.scale(ar[idx] + 0.015 * s + fl));
                b[j] = a[j].add(wv.scale(0.13 * s * (1 - 0.3f * j / k))).add(dr.scale(fl * 2.5));
                al[j] = (int) (alpha * 0.3f * (1f - j / (float) k));
            }
            LiquidFx.ribbon(vc, pose, a, b, al, dr, fb);
        }
        // the palm: a flat web over the bones of the hand
        Vec3 kn0 = fingers[0][0], kn3 = fingers[3][0];
        LiquidFx.ribbon(vc, pose, new Vec3[]{wrist.add(side.scale(-0.07 * s)), kn0.add(side.scale(-0.02 * s))},
                new Vec3[]{wrist.add(side.scale(0.07 * s)), kn3.add(side.scale(0.02 * s))}, new int[]{alpha, alpha}, up, fb);
        for (Vec3[] p : fingers) { // metacarpals, then the finger with its knuckles and its claw
            LiquidFx.tube(vc, pose, new Vec3[]{wrist, wrist.lerp(p[0], 0.5), p[0]}, new float[]{0.03f * s, 0.026f * s, 0.03f * s}, fb, alpha);
            LiquidFx.tube(vc, pose, p, new float[]{0.034f * s, 0.028f * s, 0.023f * s, 0.017f * s, 0.002f * s}, fb, alpha);
            LiquidFx.blob(vc, pose, p[1], p[2].subtract(p[0]).normalize(), 0.034f * s, fb, alpha);
            LiquidFx.blob(vc, pose, p[2], p[3].subtract(p[1]).normalize(), 0.028f * s, fb, alpha);
        }
        LiquidFx.tube(vc, pose, new Vec3[]{tb, t1, t2, t3}, new float[]{0.04f * s, 0.032f * s, 0.022f * s, 0.002f * s}, fb, alpha);
        LiquidFx.blob(vc, pose, wrist, f, 0.065f * s, fb, alpha);
    }

    /** How open a hand's seam is: snaps open, holds while the hand works, closes behind what it took. */
    private static float handSeam(float t) {
        return t < 0.15f ? LiquidFx.easeOutBack(t / 0.15f) : t > 0.85f ? Math.max(0f, 1f - (t - 0.85f) / 0.15f) : 1f;
    }

    /**
     * HANDS: 0 = two hands reach out of seams behind the target, seize it and drag it into the dark, 1 = a small hand
     * plucks the weapon, 2 = hands rise through a seam in the floor to cradle the owner.
     * pass 0 = the seams' dark, 1 = the hands, 2 = their light.
     */
    private static void drawHands(VertexConsumer vc, PoseStack.Pose pose, Fx fx, float t, Minecraft mc, float pt, Vec3 cam, float time, int pass) {
        if (!(mc.level.getEntity(fx.v.entityId()) instanceof LivingEntity le)) return;
        int mode = (int) fx.v.aux();
        float s = fx.v.scale();
        Vec3 body = le.getPosition(pt).add(0, le.getBbHeight() * (mode == 1 ? 0.55 : 0.6), 0);
        Vec3 back = body.subtract(fx.at()).multiply(1, 0, 1);
        back = back.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : back.normalize();
        Vec3 side = new Vec3(-back.z, 0, back.x);
        float o = handSeam(t);
        Vec3 floor = le.getPosition(pt).add(0, 0.03, 0);
        int hands = mode == 1 ? 1 : 2;
        if (mode == 2 && pass != 1) { // one seam in the floor for both
            if (pass == 0) {
                LiquidFx.tint = (235 << 24) | VOID;
                LiquidFx.flatRing(vc, pose, floor, 0f, 1.0f * s * o, 255, LightTexture.FULL_BRIGHT);
                LiquidFx.tint = 0xFFFFFFFF;
            } else {
                flatGlowRing(vc, pose, floor.add(0, 0.01, 0), 1.0f * s * o, 0.05f, argb(0.85f, MOON));
                flatGlowRing(vc, pose, floor.add(0, 0.01, 0), 1.3f * s * o, 0.22f, argb(0.25f, VIOLET));
            }
        }
        float reach = t < 0.3f ? LiquidFx.easeOut(t / 0.3f) : 1f;
        float grip = Mth.clamp((t - 0.25f) / 0.15f, 0f, 1f);
        float pull = t > 0.45f ? (t - 0.45f) / 0.55f : 0f;
        int alpha = (int) (185 * Math.min(1f, t * 6f) * (1f - Math.max(0f, (t - 0.82f) / 0.18f)));
        for (int k = 0; k < hands; k++) {
            float sd = hands == 1 ? 0f : (k == 0 ? -1f : 1f);
            Vec3 root = mode == 2
                    ? floor.add(side.scale(sd * 0.45 * s)).add(back.scale(0.15))                      // up through the floor
                    : body.add(back.scale(1.2 * s)).add(0, 0.7 * s, 0).add(side.scale(sd * 0.75 * s)); // from the dark behind it
            if (mode != 2 && pass != 1) { // the seam each arm comes out of
                float h = 0.95f * s, w = 0.17f * s * o;
                Vec3 base = root.add(0, -h * 0.5, 0);
                if (pass == 0) voidLens(vc, pose, base, h, w, across(base, cam), fx.v.seed() + k);
                else seamGlow(vc, pose, base, h, w, cam, fx.v.seed() + k, time, 0.95f, o);
                continue;
            }
            if (pass == 0) continue;
            Vec3 grab = body.add(side.scale(sd * 0.28 * s)).add(back.scale(-0.12));
            Vec3 palm = root.lerp(grab, reach * (1f - 0.88f * pull * pull));
            LiquidFx.tint = (255 << 24) | (pass == 2 ? 0xFFFFFF : 0x5A5288);
            ghostHand(vc, pose, root, palm, s, mode == 2 ? 0.3f + 0.35f * grip : grip, alpha, time, fx.v.seed() + k * 7, pass == 2, cam);
            LiquidFx.tint = 0xFFFFFFFF;
        }
    }

    /**
     * SHROUD: strips of pale burial cloth rise from the ground in a spiral round the owner, wind tight about it, a
     * sacred thread binds them, then the thread snaps and the cloth unravels upward into motes.
     * glow = the hems, the thread and the motes.
     */
    private static void drawShroud(VertexConsumer vc, PoseStack.Pose pose, Fx fx, float t, Minecraft mc, float pt, Vec3 cam, float time, boolean glow) {
        if (!(mc.level.getEntity(fx.v.entityId()) instanceof LivingEntity le)) return;
        if (le == mc.player && mc.options.getCameraType().isFirstPerson()) return;
        Vec3 c = le.getPosition(pt);
        float bh = le.getBbHeight();
        float rise = LiquidFx.easeOut(Math.min(1f, t / 0.28f));
        float wrap = LiquidFx.easeOut(Mth.clamp((t - 0.2f) / 0.3f, 0f, 1f));
        float rel = Math.max(0f, (t - 0.6f) / 0.4f);
        float fade = Math.min(1f, t * 6f) * (1f - rel * rel);
        float r0 = Mth.lerp(wrap, 1.7f, 0.5f) + 1.4f * rel;
        float spin = time * 0.03f + wrap * 2.4f + rel * 1.5f;
        int K = 7, M = 12;
        int seed = fx.v.seed();
        for (int k = 0; k < K; k++) {
            float th0 = k * Mth.TWO_PI / K + spin + 0.3f * LiquidFx.rnd(seed, k);
            float wid = (0.4f + 0.16f * LiquidFx.rnd(seed, k + 20)) * (1f - 0.55f * rel);
            float hk = bh * 1.75f * rise * (0.75f + 0.25f * LiquidFx.rnd(seed, k + 40));
            float u0 = 0.85f * rel; // the bottom unravels first
            float lift = 1.8f * rel * rel;
            Vec3[] a = new Vec3[M + 1], b = new Vec3[M + 1];
            int[] al = new int[M + 1];
            for (int j = 0; j <= M; j++) {
                float u = u0 + (1f - u0) * j / M;
                float th = th0 + u * 1.1f * (1f - 0.35f * wrap) + 0.13f * Mth.sin(time * 0.18f + u * 5f + k);
                float r = r0 * (1f - 0.22f * u * wrap) + 0.07f * Mth.sin(time * 0.25f + u * 7f + k * 2f);
                Vec3 radial = new Vec3(Mth.cos(th), 0, Mth.sin(th)), tan = new Vec3(-Mth.sin(th), 0, Mth.cos(th));
                Vec3 p = c.add(radial.scale(r)).add(0, lift + u * hk, 0);
                a[j] = p.subtract(tan.scale(wid * 0.5));
                b[j] = p.add(tan.scale(wid * 0.5)).add(0, 0.04 * Mth.sin(time * 0.3f + j + k), 0);
                float top = Math.min(1f, (1f - u) * 5f + 0.15f);
                float bottom = 1f - rel * Mth.clamp(1f - j / (float) M * 4f, 0f, 1f);
                al[j] = (int) (255 * fade * top * bottom);
            }
            if (!glow) {
                LiquidFx.tint = (125 << 24) | 0xE4E0F4;
                LiquidFx.ribbon(vc, pose, a, b, al, new Vec3(0, 1, 0), LightTexture.FULL_BRIGHT);
                LiquidFx.tint = 0xFFFFFFFF;
                continue;
            }
            for (int j = 1; j < M - 1; j += 2) { // the burial cloth is written over with script
                Vec3 mid = a[j].lerp(b[j], 0.5);
                Vec3 rt = b[j].subtract(a[j]);
                Vec3 upv = a[j + 1].subtract(a[j]);
                if (rt.lengthSqr() < 1e-5 || upv.lengthSqr() < 1e-5) continue;
                float ga = al[j] / 255f;
                ArkomFx.glyph(vc, pose, seed + k * 16 + j, mid, rt.normalize(), upv.normalize(), wid * 0.55f, Math.min(1f, t * 3f - j * 0.05f),
                        argb(0.85f * ga, ArkomFx.LS_SCRIPT), argb(ga, 0xFFFFFF), cam);
            }
            for (int j = 0; j < M; j++) { // moonlit hems
                float ea = al[j] / 255f * 0.5f;
                FxPhysics.beam(vc, pose, a[j], a[j + 1], 0.01f, argb(ea, MOON), cam);
                FxPhysics.beam(vc, pose, b[j], b[j + 1], 0.01f, argb(ea, MOON), cam);
            }
            if (rel > 0f) for (int q = 0; q < 5; q++) { // the frayed bottom drifts away as motes
                float st = LiquidFx.rnd(seed, k * 9 + q) * 0.6f;
                float u = Mth.clamp((rel - st) / 0.4f, 0f, 1f);
                if (u <= 0f || u >= 1f) continue;
                Vec3 p = a[0].lerp(b[0], LiquidFx.rnd(seed, k * 9 + q + 50)).add(0, u * 1.4, 0);
                FxPhysics.billboard(vc, pose, p, 0.05f * (1f - u), argb(0.9f * (1f - u), MOON), cam);
                FxPhysics.billboard(vc, pose, p, 0.2f, argb(0.1f * (1f - u), VIOLET), cam);
            }
        }
        if (glow && wrap > 0f && rel < 0.35f) { // the sacred thread round the waist: tightens, then snaps
            float snap = rel / 0.35f;
            float gap = snap * Mth.PI;
            float rr = r0 * 0.93f + 0.04f;
            int seg = 40;
            Vec3 prev = null;
            for (int i = 0; i <= seg; i++) {
                float an = spin * 0.5f + gap + (Mth.TWO_PI - 2 * gap) * i / seg;
                float recoil = snap * (i < seg / 2 ? 1f - i / (seg / 2f) : (i - seg / 2f) / (seg / 2f));
                Vec3 p = c.add(Mth.cos(an) * rr * (1 + 0.3f * recoil), bh * 0.55 - 0.3 * recoil * recoil, Mth.sin(an) * rr * (1 + 0.3f * recoil));
                if (prev != null) FxPhysics.beam(vc, pose, prev, p, 0.012f, argb(0.9f * wrap * (1f - snap), 0xFFF2D8), cam);
                prev = p;
            }
        }
    }

    /** LIFE: the spent years leave the body as pale motes that drift up and go out. */
    private static void drawLife(VertexConsumer vc, PoseStack.Pose pose, Fx fx, float t, Vec3 cam, Minecraft mc, float pt) {
        if (!(mc.level.getEntity(fx.v.entityId()) instanceof LivingEntity le)) return;
        int n = Math.min(60, (int) (fx.v.scale() * 14) + 6);
        Vec3 base = le.getPosition(pt);
        for (int i = 0; i < n; i++) {
            float st = LiquidFx.rnd(fx.v.seed(), i) * 0.5f;
            float u = (t - st) / 0.5f;
            if (u <= 0f || u >= 1f) continue;
            float a = LiquidFx.rnd(fx.v.seed(), i + 99) * Mth.TWO_PI;
            float r = 0.25f + 0.5f * u;
            Vec3 p = base.add(Mth.cos(a + u * 2f) * r, 0.4 + 1.2 * LiquidFx.rnd(fx.v.seed(), i + 7) + u * 2.2, Mth.sin(a + u * 2f) * r);
            FxPhysics.billboard(vc, pose, p, 0.06f * (1f - u * 0.5f), argb(0.85f * (1f - u), 0xF4E7C0), cam);
            FxPhysics.billboard(vc, pose, p, 0.22f, argb(0.12f * (1f - u), VIOLET), cam);
        }
    }

    /** Dusk: pale wisps gather and circle every Phi Lak Son, slow, never quite still. */
    private static void drawSpirits(VertexConsumer vc, PoseStack.Pose pose, Minecraft mc, Vec3 cam, float time, float pt) {
        if (!LakSon.twilight(mc.level) && mc.level.dimension() == net.minecraft.world.level.Level.OVERWORLD) return;
        for (Player pl : mc.level.players()) {
            if (!LakSonPower.has(pl) || mode(pl.getId()) != 0 && pl != mc.player) continue;
            if (pl == mc.player && mc.options.getCameraType().isFirstPerson()) continue;
            Vec3 c = pl.getPosition(pt);
            for (int k = 0; k < 7; k++) {
                float sp = 0.02f + 0.012f * LiquidFx.rnd(pl.getId(), k);
                float a = time * sp + k * Mth.TWO_PI / 7;
                float r = 0.9f + 0.35f * Mth.sin(time * 0.03f + k);
                Vec3 p = c.add(Mth.cos(a) * r, 0.6 + 1.1 * (0.5 + 0.5 * Mth.sin(time * 0.025f + k * 1.7f)), Mth.sin(a) * r);
                float tw = 0.55f + 0.45f * Mth.sin(time * 0.2f + k * 2.3f);
                ArkomFx.glyphFacing(vc, pose, pl.getId() + k, p, 0.14f, 0.3f * Mth.sin(time * 0.04f + k), 1f, argb(0.75f * tw, ArkomFx.LS_SCRIPT), 0, cam);
                FxPhysics.billboard(vc, pose, p, 0.2f, argb(0.12f * tw, VIOLET), cam);
            }
        }
    }

    // ------------------------------------------------------------------ the owner's side: screen veils and wall running
    /**
     * Spirit sight: a vertex consumer that throws away the entity's texture and lighting and paints it in flat additive
     * light, brightest at its grazing edges, so it reads as a glowing outline.
     */
    private static final class Silhouette implements com.mojang.blaze3d.vertex.VertexConsumer {
        final com.mojang.blaze3d.vertex.VertexConsumer out;
        final int rgb;
        float x, y, z;

        Silhouette(com.mojang.blaze3d.vertex.VertexConsumer out, int rgb) {
            this.out = out;
            this.rgb = rgb;
        }

        @Override public com.mojang.blaze3d.vertex.VertexConsumer addVertex(float x, float y, float z) { this.x = x; this.y = y; this.z = z; return this; }
        @Override public com.mojang.blaze3d.vertex.VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public com.mojang.blaze3d.vertex.VertexConsumer setUv(float u, float v) { return this; }
        @Override public com.mojang.blaze3d.vertex.VertexConsumer setUv1(int u, int v) { return this; }
        @Override public com.mojang.blaze3d.vertex.VertexConsumer setUv2(int u, int v) { return this; }

        @Override
        public com.mojang.blaze3d.vertex.VertexConsumer setNormal(float nx, float ny, float nz) {
            float len = (float) Math.sqrt(x * x + y * y + z * z) + 1e-4f;
            float facing = Math.abs((nx * x + ny * y + nz * z) / len);       // the normal against the line of sight
            float rim = (float) Math.pow(1f - facing, 3.2);                  // razor-thin edge contour
            int a = (int) (255 * Math.min(1f, 0.04f + 0.92f * rim));
            out.addVertex(x, y, z).setColor((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, a).setUv(0.5f, 0.5f)
                    .setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).setLight(net.minecraft.client.renderer.LightTexture.FULL_BRIGHT)
                    .setNormal(nx, ny, nz);
            return this;
        }
    }

    @SubscribeEvent
    public static void wells(RenderLevelStageEvent e) {
        if (!ClientFx.ANON_LS_VFX || e.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || WELLS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float pt = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        long now = mc.level.getGameTime();
        Vec3 cam = e.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        net.minecraft.client.renderer.RenderType rt = net.minecraft.client.renderer.RenderType.entityTranslucentEmissive(LiquidFx.GLOW);
        VertexConsumer vc = buffers.getBuffer(rt);
        PoseStack ps = e.getPoseStack();
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose pose = ps.last();
        Vec3 up = new Vec3(0, 1, 0);
        for (Well w : WELLS) {
            float t = Mth.clamp((now - w.start() + pt) / 12f, 0f, 1f);
            float r = 0.35f * (t < 0.25f ? 1f + 0.25f * Mth.sin(t / 0.25f * Mth.PI) : 1f - (t - 0.25f) / 0.75f); // a pulse, then it closes
            if (r <= 0.01f) continue;
            int n = 16;
            for (int k = 0; k < n; k++) {
                float a0 = k * Mth.TWO_PI / n, a1 = (k + 1) * Mth.TWO_PI / n;
                Vec3 o0 = w.at().add(Mth.cos(a0) * r, 0, Mth.sin(a0) * r), o1 = w.at().add(Mth.cos(a1) * r, 0, Mth.sin(a1) * r);
                Vec3 i0 = w.at().add(Mth.cos(a0) * r * 0.86, 0, Mth.sin(a0) * r * 0.86), i1 = w.at().add(Mth.cos(a1) * r * 0.86, 0, Mth.sin(a1) * r * 0.86);
                LiquidFx.tint = 0xFF05030A; // the void: denser than the dark round it
                LiquidFx.vertex(vc, pose, w.at(), up, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                LiquidFx.vertex(vc, pose, w.at(), up, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                LiquidFx.vertex(vc, pose, i1, up, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                LiquidFx.vertex(vc, pose, i0, up, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                LiquidFx.tint = 0xFFDDE3FF; // a razor-thin rim of moonlight
                LiquidFx.vertex(vc, pose, i0, up, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                LiquidFx.vertex(vc, pose, i1, up, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                LiquidFx.vertex(vc, pose, o1, up, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
                LiquidFx.vertex(vc, pose, o0, up, 0.5f, 0.5f, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, 255);
            }
        }
        LiquidFx.tint = 0xFFFFFFFF;
        ps.popPose();
        buffers.endBatch(rt);
    }

    /** The Lak Son nearest a seam: whose hands its silver tethers run from. */
    private static Player seamCaster(Minecraft mc, Vec3 at) {
        Player best = null;
        double bd = 12 * 12;
        for (Player p : mc.level.players()) {
            if (!LakSonPower.has(p)) continue;
            double d = p.distanceToSqr(at);
            if (d < bd) {
                bd = d;
                best = p;
            }
        }
        return best;
    }

    /**
     * The astrolabe of the domain: three concentric rings of starlight turning slowly overhead, each tilted a little off
     * the last, with a few stars riding them. Hair-thin, so the sky stays open.
     */
    @SubscribeEvent
    public static void astrolabe(RenderLevelStageEvent e) {
        if (!ClientFx.ANON_LS_VFX || e.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || veilDomain < 0.05f) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        float pt = e.getPartialTick().getGameTimeDeltaPartialTick(false), time = mc.level.getGameTime() + pt;
        int casterId = CASTER.getOrDefault(mc.player.getId(), -1);
        Entity caster = casterId >= 0 ? mc.level.getEntity(casterId) : null;
        Vec3 c = (caster != null ? caster.getPosition(pt) : mc.player.getPosition(pt)).add(0, 9, 0);
        Vec3 cam = e.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer vc = buffers.getBuffer(GlowRender.ADDITIVE);
        PoseStack ps = e.getPoseStack();
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose pose = ps.last();
        float a = veilDomain;
        float[] radii = {4f, 6.5f, 9f};
        for (int k = 0; k < 3; k++) {
            float spin = time * (0.004f + 0.002f * k) * (k % 2 == 0 ? 1 : -1), tilt = 0.12f * (k - 1);
            Vec3 U = new Vec3(Mth.cos(spin), 0, Mth.sin(spin)), V = new Vec3(-Mth.sin(spin), Mth.sin(tilt), Mth.cos(spin)).normalize();
            ArkomFx.arc(vc, pose, c, U, V, radii[k], 0f, Mth.TWO_PI, 0.02f, argb(0.7f * a, k == 1 ? 0xB8A8FF : MOON), cam);
            for (int m = 0; m < 3 + k; m++) { // starlight riding the ring
                float ang = m * Mth.TWO_PI / (3 + k) + time * 0.01f * (k + 1);
                Vec3 p = c.add(U.scale(radii[k] * Mth.cos(ang))).add(V.scale(radii[k] * Mth.sin(ang)));
                FxPhysics.billboard(vc, pose, p, 0.14f, argb(0.9f * a, 0xFFFFFF), cam);
                FxPhysics.billboard(vc, pose, p, 0.45f, argb(0.18f * a, MOON), cam);
                ArkomFx.glyphFacing(vc, pose, k * 17 + m, p.add(0, -0.45, 0), 0.32f, 0f, 1f, argb(0.75f * a * ArkomFx.chant(ang, time), MOON),
                        argb(a, 0xFFFFFF), cam); // a letter hanging under each star
            }
        }
        ps.popPose();
        buffers.endBatch(GlowRender.ADDITIVE);
    }

    @SubscribeEvent
    public static void spiritSight(RenderLevelStageEvent e) {
        if (!ClientFx.ANON_LS_VFX || e.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || veilDomain < 0.05f) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mode(mc.player.getId()) != LakSon.IN_DOMAIN) return;
        Vec3 cam = e.getCamera().getPosition();
        float pt = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        com.mojang.blaze3d.vertex.VertexConsumer xray = buffers.getBuffer(GlowRender.XRAY);
        var dispatcher = mc.getEntityRenderDispatcher();
        boolean shadows = mc.options.entityShadows().get();
        dispatcher.setRenderShadow(false);
        for (Entity en : mc.level.entitiesForRendering()) {
            if (!(en instanceof LivingEntity le) || le == mc.player || le.isInvisible() || le.distanceToSqr(mc.player) > 32 * 32) continue;
            if (mode(le.getId()) == LakSon.ERASED) continue; // the erased stay erased
            int rgb = le instanceof net.minecraft.world.entity.player.Player ? MOON : 0xB8A8FF; // moon-silver players, astral-violet beasts
            MultiBufferSource sil = rt -> new Silhouette(xray, rgb);
            Vec3 p = le.getPosition(pt);
            dispatcher.render(le, p.x - cam.x, p.y - cam.y, p.z - cam.z, le.getViewYRot(pt), pt, e.getPoseStack(), sil, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT);
        }
        dispatcher.setRenderShadow(shadows);
        buffers.endBatch(GlowRender.XRAY);
    }

    /** Inside the domain the world goes to twilight: a violet haze that thickens with distance. */
    @SubscribeEvent
    public static void domainFogColor(net.neoforged.neoforge.client.event.ViewportEvent.ComputeFogColor e) {
        if (!ClientFx.ANON_LS_VFX || veilDomain < 0.02f) return;
        float k = veilDomain * 0.7f;
        e.setRed(Mth.lerp(k, e.getRed(), 0.16f));
        e.setGreen(Mth.lerp(k, e.getGreen(), 0.11f));
        e.setBlue(Mth.lerp(k, e.getBlue(), 0.30f));
    }

    @SubscribeEvent
    public static void domainFog(net.neoforged.neoforge.client.event.ViewportEvent.RenderFog e) {
        if (!ClientFx.ANON_LS_VFX || veilDomain < 0.02f) return;
        e.setFarPlaneDistance(Mth.lerp(veilDomain, e.getFarPlaneDistance(), Math.min(e.getFarPlaneDistance(), 48f)));
        e.setNearPlaneDistance(Mth.lerp(veilDomain, e.getNearPlaneDistance(), 4f));
        e.setCanceled(true);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            MODE.clear();
            CASTER.clear();
            EFFECTS.clear();
            ECHOES.clear();
            return;
        }
        Player me = mc.player;
        if (me == null) return;
        int m = mode(me.getId());
        veilErase += ((m == LakSon.ERASED ? 1f : 0f) - veilErase) * 0.15f;
        veilDomain += ((m == LakSon.IN_DOMAIN ? 1f : 0f) - veilDomain) * 0.12f;
        tear = Math.max(0f, tear - 0.2f);
        if (ClientFx.ANON_LS_VFX && m != 0 && me.onGround() && me.walkDist - stepDist > 0.9f) { // only you see your own wells, as with the afterimages
            stepDist = me.walkDist;
            if (WELLS.size() >= 24) WELLS.remove(0);
            WELLS.add(new Well(me.position().add(0, 0.02, 0), mc.level.getGameTime()));
        } else if (m == 0) stepDist = me.walkDist;
        WELLS.removeIf(w -> mc.level.getGameTime() - w.start() > 12);
        if (ClientFx.ANON_LS_VFX && m != 0 && me.isSprinting() && me.tickCount % 3 == 0 && ECHOES.size() < 120)
            ECHOES.add(new Echo(me.getId(), me.position(), me.yBodyRot, 0f, me.getXRot(), me.walkAnimation.position(), Math.min(1f, me.walkAnimation.speed()),
                    me.tickCount, LakSon.E_TRAIL, mc.level.getGameTime(), 14));
        if (ClientFx.ANON_LS_VFX && LakSonPower.has(me)) {
            int pw = LakSonHud.state.power();
            if (lastPower >= 0 && pw == 2 && lastPower < 2) { // the hour begins: a bell, and the world ripples round you
                mc.level.playLocalSound(me.getX(), me.getY(), me.getZ(), net.minecraft.sounds.SoundEvents.BELL_RESONATE,
                        net.minecraft.sounds.SoundSource.PLAYERS, 1f, 0.5f, false);
                LiquidFx.spawn(new FxNet.Vfx(LakSon.FOLD, -1, (float) me.getX(), (float) me.getY(), (float) me.getZ(), 0, 0, 0, 7f, 0, 30, me.tickCount));
            }
            lastPower = pw;
            // weightless: the body leaves a fading trail of itself when it moves fast
            if (LakSonHud.state.weightLeft() > 0 && me.tickCount % 3 == 0 && me.getDeltaMovement().length() > 0.3) {
                ArkomFx.mote(ArkomFx.M_GLYPH, me.position().add(0, 0.4, 0), me.getDeltaMovement().scale(-0.1).add(0, 0.02, 0), 0.17f, 24, ArkomFx.LS_SCRIPT, me.tickCount);
                ArkomFx.mote(ArkomFx.M_ASH, me.position().add(0, 0.1, 0), new Vec3(0, 0.02, 0), 0.04f, 20, ArkomFx.LS_SCRIPT, me.tickCount + 1);
            }
        }
        // Hidden Weight: run along and up walls
        if (LakSon.weightlessNow(me) && me.horizontalCollision && !me.onGround()
                && me.zza > 0 && !me.isShiftKeyDown()) {
            Vec3 dv = me.getDeltaMovement();
            me.setDeltaMovement(dv.x, Math.max(dv.y, 0.16), dv.z);
            me.fallDistance = 0;
            if (ClientFx.ANON_LS_VFX && me.tickCount % 3 == 0) {
                FxPhysics.glow(me.position().add(0, 0.1, 0), 0.4f, 0.4f, 8, MOON, 0);
            }
        }
    }

    @SubscribeEvent
    public static void layers(RegisterGuiLayersEvent e) {
        e.registerBelow(VanillaGuiLayers.HOTBAR, ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "ls_veil"), LakSonFx::veil);
    }

    private static void veil(GuiGraphics g, DeltaTracker dt) {
        if (!ClientFx.ANON_LS_VFX || veilErase < 0.01f && veilDomain < 0.01f && tear < 0.01f) return;
        Minecraft mc = Minecraft.getInstance();
        float time = mc.level == null ? 0 : (mc.level.getGameTime() + dt.getGameTimeDeltaPartialTick(false));
        int w = g.guiWidth(), h = g.guiHeight();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        if (veilErase > 0.01f) { // erased: a cold silver frost round the edge of sight
            g.setColor(0.55f, 0.6f, 0.86f, 0.22f * veilErase);
            RenderSystem.enableBlend(); // setColor flushes the batch, which turns blending off
            g.blit(VIGNETTE, 0, 0, w, h, 0, 0, 256, 256, 256, 256);
        }
        if (veilDomain > 0.01f) { // inside the hidden dimension: the world through a ring of dark, breathing slowly
            float b = 0.85f + 0.15f * Mth.sin(time * 0.06f);
            g.fill(0, 0, w, h, argb(0.14f * veilDomain, 0x1A1030));
            g.setColor(0.07f, 0.04f, 0.16f, 0.85f * veilDomain * b);
            RenderSystem.enableBlend();
            g.blit(VIGNETTE, 0, 0, w, h, 0, 0, 256, 256, 256, 256);
        }
        if (tear > 0.01f) { // the view itself is cut for an instant
            int cx = w / 2;
            g.fill(0, 0, w, h, argb(0.12f * tear, VOID));
            g.fill(cx - 10, 0, cx + 10, h, argb(0.1f * tear, VIOLET));
            g.fill(cx - 1, 0, cx + 1, h, argb(0.65f * tear, MOON));
        }
        g.setColor(1f, 1f, 1f, 1f);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }

    @SuppressWarnings("unused")
    private static int light(Minecraft mc, Vec3 p) {
        return LevelRenderer.getLightColor(mc.level, BlockPos.containing(p));
    }
}
