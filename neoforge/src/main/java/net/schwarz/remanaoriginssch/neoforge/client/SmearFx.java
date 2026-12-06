package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;

/**
 * The smear: one big, solid, textured crescent per swing, the way anime smear frames and game slash meshes do it - the
 * whole arc is there within a tick or two, white-hot at the cutting edge over a crimson body, streaked along the motion,
 * then it thins and slides off toward its head and is gone in a few ticks. One strong shape instead of many thin lines.
 * <p>
 * Each smear is drawn twice (additive): a wide crimson body, then a narrow white-hot edge on top.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class SmearFx {
    private static final ResourceLocation TEX = ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "textures/fx/kla_smear.png");
    /** The painted blade: black chrome body, crimson heat band, white-hot edge (its colour is in the texture, drawn untinted). */
    private static final ResourceLocation BODY = ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "textures/fx/kla_slash_color.png");

    /** An arc in the plane (f, s) round c, from angle a0 to a1 (radians, f = 0); or a straight thrust when {@code line}. */
    private record Smear(Vec3 c, Vec3 f, Vec3 s, float r, float width, float a0, float a1, long start, int life, int body, boolean line, Vec3 to, float alpha) {}

    private static final List<Smear> SMEARS = new ArrayList<>();

    private SmearFx() {}

    private static long now() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? 0 : mc.level.getGameTime();
    }

    /** A crescent swept round {@code c} in the plane (f, s), from a0 to a1, radius r, blade width w (as a fraction of r). */
    static void arc(Vec3 c, Vec3 f, Vec3 s, float r, float w, float a0, float a1, int delay, int life, int body) {
        arc(c, f, s, r, w, a0, a1, delay, life, body, 1f);
    }

    /** As above, with an overall opacity (your own first-person slash is drawn lighter so the target stays visible). */
    static void arc(Vec3 c, Vec3 f, Vec3 s, float r, float w, float a0, float a1, int delay, int life, int body, float alpha) {
        if (SMEARS.size() >= 32) SMEARS.remove(0);
        SMEARS.add(new Smear(c, f.normalize(), s.normalize(), r, w, a0, a1, now() + delay, life, body, false, Vec3.ZERO, alpha));
    }

    /** A straight thrust smear from a to b, {@code w} blocks wide at the head. */
    static void thrust(Vec3 a, Vec3 b, float w, int delay, int life, int body) {
        thrust(a, b, w, delay, life, body, 1f);
    }

    static void thrust(Vec3 a, Vec3 b, float w, int delay, int life, int body, float alpha) {
        if (SMEARS.size() >= 32) SMEARS.remove(0);
        SMEARS.add(new Smear(a, Vec3.ZERO, Vec3.ZERO, 0f, w, 0f, 0f, now() + delay, life, body, true, b, alpha));
    }

    private static void v(VertexConsumer vc, PoseStack.Pose pose, Vec3 p, float u, float vv, int argb) {
        LiquidFx.tint = argb;
        LiquidFx.vertex(vc, pose, p, new Vec3(0, 1, 0), u, vv, LightTexture.FULL_BRIGHT, 255);
    }

    private static void draw(VertexConsumer vc, PoseStack.Pose pose, Smear m, float age, int layer) {
        boolean core = layer == 2;
        float t = age / m.life;
        if (t < 0f || t > 1f) return;
        // reveal in the first ~30% (the swing), then the tail chases the head while the band thins
        float head = LiquidFx.easeOut(Math.min(1f, t / 0.3f));
        float tail = t < 0.3f ? 0f : Mth.clamp((t - 0.3f) / 0.7f, 0f, 1f);
        tail = tail * tail * 0.95f;
        float thin = 1f - 0.6f * tail;
        float a = m.alpha * (core ? 1f : layer == 0 ? 0.92f : 0.7f) * (t < 0.3f ? 1f : (float) Math.pow(1f - (t - 0.3f) / 0.7f, 1.3));
        int col = core ? 0xFFF4E8 : layer == 0 ? 0xFFFFFF : m.body; // 0: the dark body that reads against any sky, 1: crimson heat, 2: the white edge
        int n = 26;
        Vec3 pi0 = null, po0 = null;
        float u0 = 0f;
        for (int i = 0; i <= n; i++) {
            float k = tail + (head - tail) * i / n; // 0..1 of the full sweep
            if (head - tail < 1e-3f) return;
            float uTex = (k - tail) / (head - tail); // texture: tail -> head
            Vec3 po, pi;
            if (m.line) {
                Vec3 p = m.c.lerp(m.to, k);
                Vec3 d = m.to.subtract(m.c);
                Vec3 sd = d.cross(LiquidFx.cam.subtract(p));
                sd = sd.lengthSqr() < 1e-6 ? new Vec3(0, 1, 0) : sd.normalize();
                float w = m.width * (0.15f + 0.85f * uTex) * thin * (core ? 0.3f : layer == 1 ? 0.65f : 1f);
                po = p.add(sd.scale(w));
                pi = p.subtract(sd.scale(w));
            } else {
                float ang = m.a0 + (m.a1 - m.a0) * k;
                Vec3 d = m.f.scale(Mth.cos(ang)).add(m.s.scale(Mth.sin(ang)));
                float prof = LiquidFx.tear(uTex) * thin;
                float rOut = m.r * (core ? 1.03f : 1.03f), band = m.r * m.width * prof * (core ? 0.22f : layer == 1 ? 0.6f : 1f);
                po = m.c.add(d.scale(rOut));
                pi = m.c.add(d.scale(rOut - band));
            }
            int c = FxPhysics.argb(a, col);
            if (pi0 != null) {
                v(vc, pose, pi0, u0, 0f, c);
                v(vc, pose, po0, u0, 1f, c);
                v(vc, pose, po, uTex, 1f, c);
                v(vc, pose, pi, uTex, 0f, c);
            }
            pi0 = pi;
            po0 = po;
            u0 = uTex;
        }
        LiquidFx.tint = 0xFFFFFFFF;
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || SMEARS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float pt = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        long now = mc.level.getGameTime();
        Vec3 cam = e.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        PoseStack ps = e.getPoseStack();
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose pose = ps.last();
        RenderType solid = RenderType.entityTranslucentEmissive(BODY);
        VertexConsumer sv = buffers.getBuffer(solid);
        for (Smear m : SMEARS) draw(sv, pose, m, now - m.start + pt, 0);
        buffers.endBatch(solid);
        RenderType rt = GlowRender.additive(TEX);
        VertexConsumer vc = buffers.getBuffer(rt);
        for (Smear m : SMEARS) draw(vc, pose, m, now - m.start + pt, 1);
        for (Smear m : SMEARS) draw(vc, pose, m, now - m.start + pt, 2);
        buffers.endBatch(rt);
        ps.popPose();
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            SMEARS.clear();
            return;
        }
        long now = mc.level.getGameTime();
        SMEARS.removeIf(m -> now - m.start > m.life + 1);
    }
}
