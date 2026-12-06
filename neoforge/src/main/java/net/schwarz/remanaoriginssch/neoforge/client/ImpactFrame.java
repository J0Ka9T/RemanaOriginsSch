package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.item.ModItems;

import java.util.ArrayList;
import java.util.List;

/**
 * War Hammer impact, in the world for everyone who can see the hit: the sacred syllable Om (the user's glyph,
 * textures/fx/om.png) bursts out of the wound white-hot, settles into gold and hangs for a breath inside a lotus seal
 * that unrolls round it, while a pale echo of the glyph rushes outward like a shock wave; then it rises and fades.
 * A dark ink copy sits under the light so it reads against a bright sky. No screen overlay.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class ImpactFrame {
    private static final ResourceLocation OM = tex("om"), GLOW = tex("om_glow"), RING = tex("om_ring");
    private static final int LIFE = 24;
    private static final float SIZE = 0.75f; // half-size in blocks at full scale
    private static final int GOLD = 0xFFC860, HOT = 0xFFF6DE, EMBER = 0xFF8A2A, INK = 0x1A0604;

    private record Impact(Vec3 at, long start, float spin) {}

    private static final List<Impact> IMPACTS = new ArrayList<>();

    private ImpactFrame() {}

    private static ResourceLocation tex(String n) {
        return ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "textures/fx/" + n + ".png");
    }

    /** Called from FxPhysics.hits for every hit any client sees (att = nearest player to the struck entity). */
    static void onHit(Player att, LivingEntity hurt, Vec3 point) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !att.getMainHandItem().is(ModItems.HAMMER.get())) return;
        long now = mc.level.getGameTime();
        IMPACTS.removeIf(i -> now - i.start() > LIFE);
        if (IMPACTS.size() >= 8) IMPACTS.remove(0);
        IMPACTS.add(new Impact(point, now, (hurt.getId() * 0.37f) % Mth.TWO_PI));
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || IMPACTS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            IMPACTS.clear();
            return;
        }
        long now = mc.level.getGameTime();
        float pt = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        IMPACTS.removeIf(i -> now - i.start() > LIFE);
        if (IMPACTS.isEmpty()) return;
        Vec3 cam = e.getCamera().getPosition();
        org.joml.Vector3f l = e.getCamera().getLeftVector(), u = e.getCamera().getUpVector();
        Vec3 right = new Vec3(-l.x(), -l.y(), -l.z()), up = new Vec3(u.x(), u.y(), u.z());
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        PoseStack ps = e.getPoseStack();
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose pose = ps.last();
        // pass 1: the ink under the light
        RenderType ink = RenderType.entityTranslucentEmissive(GLOW);
        VertexConsumer vc = buffers.getBuffer(ink);
        for (Impact i : IMPACTS) {
            float t = now - i.start() + pt;
            sprite(vc, pose, centre(i, t, cam), right, up, scale(t) * 1.22f, 0f, INK, 0.6f * alpha(t));
        }
        buffers.endBatch(ink);
        // pass 2: light (additive): halo, lotus seal, shock echo and the glyph
        for (ResourceLocation tx : new ResourceLocation[]{GLOW, RING, OM}) {
            RenderType rt = GlowRender.additive(tx);
            vc = buffers.getBuffer(rt);
            for (Impact i : IMPACTS) {
                float t = now - i.start() + pt, a = alpha(t), s = scale(t);
                Vec3 c = centre(i, t, cam);
                float hot = Mth.clamp(1f - t / 4f, 0f, 1f); // white-hot for the first ticks, then gold
                if (tx == GLOW) sprite(vc, pose, c, right, up, s * 1.35f, 0f, lerp(EMBER, HOT, hot), 0.7f * a);
                if (tx == RING) {
                    float k = Mth.clamp(t / 12f, 0f, 1f), open = 1f - (1f - k) * (1f - k);
                    float ra = (t < 12f ? 1f : Math.max(0f, 1f - (t - 12f) / 8f)) * 0.85f;
                    sprite(vc, pose, c, right, up, SIZE * (1.1f + 1.3f * open), i.spin() + t * 0.035f, GOLD, ra);
                }
                if (tx == OM) {
                    float et = Mth.clamp(t / 9f, 0f, 1f); // the echo rushes out and is gone in nine ticks
                    if (et < 1f) sprite(vc, pose, c, right, up, s * (1f + 1.8f * et), 0f, HOT, 0.55f * (1f - et) * (1f - et));
                    sprite(vc, pose, c, right, up, s, 0f, lerp(GOLD, HOT, hot), a);
                }
            }
            buffers.endBatch(rt);
        }
        ps.popPose();
    }

    /** Pop (0-3 ticks, overshoot), breathe (3-15), rise and grow a touch while fading (15-24). */
    private static float scale(float t) {
        if (t < 3f) {
            float k = t / 3f;
            return SIZE * (0.35f + 0.85f * (1f - (1f - k) * (1f - k) * (1f - k)));
        }
        return SIZE * (1.2f - 0.05f * Mth.clamp((t - 3f) / 3f, 0f, 1f) + 0.012f * Math.max(0f, t - 6f));
    }

    private static float alpha(float t) {
        if (t < 1f) return t;
        return t < 15f ? 1f : Math.max(0f, 1f - (t - 15f) / (LIFE - 15f));
    }

    /** At the wound, nudged toward each viewer so the body never hides it, rising as it fades. */
    private static Vec3 centre(Impact i, float t, Vec3 cam) {
        Vec3 to = cam.subtract(i.at());
        double d = to.length();
        Vec3 nudge = d < 1e-3 ? Vec3.ZERO : to.scale(Math.min(1.1, d * 0.35) / d);
        return i.at().add(nudge).add(0, 0.25 + 0.04 * Math.max(0f, t - 15f), 0);
    }

    private static void sprite(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, Vec3 right, Vec3 up, float half, float rot, int rgb, float a) {
        if (a <= 0.003f) return;
        float cs = Mth.cos(rot), sn = Mth.sin(rot);
        Vec3 r = right.scale(cs).add(up.scale(sn)).scale(half), q = up.scale(cs).subtract(right.scale(sn)).scale(half);
        Vec3 n = r.cross(q).normalize();
        LiquidFx.tint = ((int) (Mth.clamp(a, 0f, 1f) * 255) << 24) | rgb;
        LiquidFx.vertex(vc, pose, c.subtract(r).subtract(q), n, 0f, 1f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.vertex(vc, pose, c.add(r).subtract(q), n, 1f, 1f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.vertex(vc, pose, c.add(r).add(q), n, 1f, 0f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.vertex(vc, pose, c.subtract(r).add(q), n, 0f, 0f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.tint = 0xFFFFFFFF;
    }

    private static int lerp(int a, int b, float k) {
        int r = (int) Mth.lerp(k, a >> 16 & 255, b >> 16 & 255), g = (int) Mth.lerp(k, a >> 8 & 255, b >> 8 & 255),
                bl = (int) Mth.lerp(k, a & 255, b & 255);
        return r << 16 | g << 8 | bl;
    }
}
