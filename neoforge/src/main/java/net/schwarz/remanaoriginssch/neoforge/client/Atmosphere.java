package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;

/**
 * Screen-level beats for the big moves: world darkening (fog + sky + vignette), the black/orange impact
 * frame, a slow FOV push-in during build-ups and an FOV kick on release. All scaled by the vanilla
 * Screen Effects accessibility slider.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class Atmosphere {
    private static final ResourceLocation VIGNETTE = ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "textures/gui/dread_vignette.png");
    private static final ResourceLocation IMPACT = ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "textures/gui/impact_frame.png");

    private static float darkStrength;
    private static int darkTicks, darkAge;
    private static int impactLeft;
    private static float impactStrength;
    private static float pushStrength;
    private static int pushTicks, pushAge;
    private static float punch;
    private static int negIn = -1, negAge = -1, negTicks;
    private static int darkIn = -1, darkNextTicks;
    private static float darkNext;
    private static TextureTarget copy;

    private Atmosphere() {}

    // ------------------------------------------------------------------ screen-space refraction
    public static final int SHOCK = 0, HAZE = 1, LENS = 2;

    /** A refraction in the frame: a sonic shock ring, a shimmer of heat, or the pull of a gravitational lens. */
    public record DistortionWave(Vec3 center, float maxRadius, float strength, int life, long start, int kind) {}

    private static final java.util.List<DistortionWave> WAVES = new java.util.ArrayList<>();
    private static Matrix4f viewProj = new Matrix4f();
    private static Vec3 camPos = Vec3.ZERO, camUp = new Vec3(0, 1, 0);

    /** A spherical shockwave of refraction rolling out from {@code center} to {@code maxRadius} blocks over {@code ticks}. */
    public static void distort(Vec3 center, float maxRadius, float strength, int ticks) {
        distort(center, maxRadius, strength, ticks, 0, SHOCK);
    }

    public static void distort(Vec3 center, float maxRadius, float strength, int ticks, int delay, int kind) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.player.distanceToSqr(center) > 64 * 64) return;
        if (WAVES.size() >= 6) WAVES.remove(0);
        WAVES.add(new DistortionWave(center, maxRadius, strength, Math.max(1, ticks), mc.level.getGameTime() + Math.max(0, delay), kind));
    }

    /** Keep the camera's matrices of the frame being drawn, to find where the waves sit on screen. */
    @SubscribeEvent
    public static void captureView(net.neoforged.neoforge.client.event.RenderLevelStageEvent e) {
        if (e.getStage() != net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        viewProj = new Matrix4f(e.getProjectionMatrix()).mul(e.getModelViewMatrix());
        camPos = e.getCamera().getPosition();
        org.joml.Vector3f up = e.getCamera().getUpVector();
        camUp = new Vec3(up.x(), up.y(), up.z());
    }

    /** World point to GUI coordinates, or null when it is behind the camera. */
    static float[] toScreen(Vec3 p, int w, int h) {
        org.joml.Vector4f v = new org.joml.Vector4f((float) (p.x - camPos.x), (float) (p.y - camPos.y), (float) (p.z - camPos.z), 1f);
        viewProj.transform(v);
        if (v.w <= 0.05f) return null;
        return new float[]{(v.x / v.w * 0.5f + 0.5f) * w, (1f - (v.y / v.w * 0.5f + 0.5f)) * h};
    }

    /**
     * The refraction pass: the frame is copied and redrawn through a grid whose texture coordinates are pushed about by
     * every live wave. A shock is a ring travelling out from its centre, pushing the image radially with a
     * {@code sin(d * f) * exp(-d^2)} profile; haze jitters the image inside a disc; a lens pulls it toward a centre.
     */
    private static void renderDistort(GuiGraphics g, DeltaTracker dt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || WAVES.isEmpty() || effects() < 0.2f) return;
        float pt = dt.getGameTimeDeltaPartialTick(false), time = mc.level.getGameTime() + pt;
        int w = g.guiWidth(), h = g.guiHeight();
        // the live waves, on screen
        java.util.List<float[]> live = new java.util.ArrayList<>(); // {cx, cy, radiusPx, ampPx, t, kind}
        for (DistortionWave wv : WAVES) {
            float age = time - wv.start(), t = age / wv.life();
            if (t < 0f || t > 1f) continue;
            float[] c = toScreen(wv.center(), w, h), e = toScreen(wv.center().add(camUp.scale(wv.maxRadius())), w, h);
            if (c == null || e == null) continue;
            float rpx = Math.min(Math.max(w, h) * 1.5f, (float) Math.hypot(e[0] - c[0], e[1] - c[1]));
            if (rpx < 4f) continue;
            live.add(new float[]{c[0], c[1], rpx, wv.strength() * effects() * h * 0.018f, t, wv.kind()});
        }
        if (live.isEmpty()) return;
        g.flush();
        RenderTarget main = mc.getMainRenderTarget();
        if (copy == null || copy.width != main.width || copy.height != main.height) {
            if (copy != null) copy.destroyBuffers();
            copy = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
        }
        copy.bindWrite(true);
        main.blitToScreen(main.width, main.height, true);
        main.bindWrite(true);
        Matrix4f m = g.pose().last().pose();
        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, copy.getColorTextureId());
        int gx = 48, gy = 28;
        float[][] ux = new float[gx + 1][gy + 1], uy = new float[gx + 1][gy + 1];
        for (int i = 0; i <= gx; i++)
            for (int j = 0; j <= gy; j++) {
                float sx = w * i / (float) gx, sy = h * j / (float) gy, ox = 0f, oy = 0f;
                for (float[] L : live) {
                    float dx = sx - L[0], dy = sy - L[1], d = (float) Math.sqrt(dx * dx + dy * dy) + 1e-3f;
                    float nx = dx / d, ny = dy / d, t = L[4], amp = L[3];
                    switch ((int) L[5]) {
                        case SHOCK -> { // the sonic ring: the image pushed out at the front, pulled behind it
                            float R = L[2] * LiquidFx.easeOut(t), band = d - R, width = 10f + 26f * (1f - t);
                            float k = Mth.sin(band * 0.22f) * (float) Math.exp(-(band * band) / (width * width)) * amp * (1f - t);
                            ox += nx * k;
                            oy += ny * k;
                        }
                        case HAZE -> { // heat: a fine trembling inside the disc
                            if (d > L[2]) break;
                            float env = Mth.sin(Mth.PI * t) * (1f - d / L[2]);
                            ox += Mth.sin(sy * 0.45f + time * 1.3f + sx * 0.05f) * amp * 0.12f * env;
                            oy += Mth.sin(sx * 0.37f + time * 1.7f) * amp * 0.08f * env;
                        }
                        default -> { // the lens: the world bends toward the seam
                            if (d > L[2]) break;
                            float u = d / L[2], env = Mth.sin(Mth.PI * Math.min(1f, t * 1.5f)) * (1f - t * 0.5f);
                            float k = -amp * 1.4f * u * (1f - u) * (1f - u) * 4f * env;
                            ox += nx * k;
                            oy += ny * k;
                        }
                    }
                }
                ux[i][j] = Mth.clamp((sx + ox) / w, 0f, 1f);
                uy[i][j] = Mth.clamp(1f - (sy + oy) / h, 0f, 1f);
            }
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        for (int i = 0; i < gx; i++)
            for (int j = 0; j < gy; j++) {
                float x0 = w * i / (float) gx, x1 = w * (i + 1) / (float) gx, y0 = h * j / (float) gy, y1 = h * (j + 1) / (float) gy;
                b.addVertex(m, x0, y1, 0).setUv(ux[i][j + 1], uy[i][j + 1]);
                b.addVertex(m, x1, y1, 0).setUv(ux[i + 1][j + 1], uy[i + 1][j + 1]);
                b.addVertex(m, x1, y0, 0).setUv(ux[i + 1][j], uy[i + 1][j]);
                b.addVertex(m, x0, y0, 0).setUv(ux[i][j], uy[i][j]);
            }
        BufferUploader.drawWithShader(b.buildOrThrow());
        RenderSystem.enableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }

    /** The manga negative: the whole frame inverts for {@code ticks}, {@code delay} ticks from now. */
    static void negative(int ticks, int delay) {
        negIn = Math.max(0, delay);
        negTicks = ticks;
        negAge = -1;
    }

    /** Darken the world {@code delay} ticks from now (the breath before a finisher). */
    static void darkenLater(int delay, float strength, int ticks) {
        darkIn = Math.max(0, delay);
        darkNext = strength;
        darkNextTicks = ticks;
    }

    static void on(FxNet.Cinematic c) {
        switch (c.beat()) {
            case FxNet.Cinematic.DARKEN -> {
                darkStrength = Math.max(darkStrength * envelope(darkAge, darkTicks), c.strength());
                darkTicks = c.ticks();
                darkAge = 0;
            }
            case FxNet.Cinematic.IMPACT -> {
                impactLeft = Math.max(impactLeft, c.ticks());
                impactStrength = c.strength();
            }
            case FxNet.Cinematic.PUSH -> {
                pushStrength = c.strength();
                pushTicks = c.ticks();
                pushAge = 0;
            }
            case FxNet.Cinematic.PUNCH -> punch = Math.max(punch, c.strength());
            default -> { }
        }
    }

    /** 0..1: quick ease in (25%), hold, slow ease out (last 35%). */
    private static float envelope(float age, int ticks) {
        if (ticks <= 0 || age >= ticks) return 0f;
        float t = age / ticks;
        if (t < 0.25f) return Mth.sin(t / 0.25f * Mth.HALF_PI);
        if (t > 0.65f) return 1f - (t - 0.65f) / 0.35f;
        return 1f;
    }

    static float effects() {
        return Minecraft.getInstance().options.screenEffectScale().get().floatValue();
    }

    static float darkness(float pt) {
        return 0f; // the sky stays natural: no fog, sky or vignette darkening; the ground light carries the moves
    }

    private static int monoIn = -1, monoAge = -1, monoTicks;
    private static net.minecraft.client.renderer.PostChain mono;
    private static boolean monoBroken;

    /** The impact freeze: the whole frame drops to hard monochrome for {@code ticks}, {@code delay} ticks from now. */
    static void mono(int ticks, int delay) {
        monoIn = Math.max(0, delay);
        monoTicks = ticks;
        monoAge = -1;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        if (darkAge < darkTicks) darkAge++;
        if (pushAge < pushTicks) pushAge++;
        if (impactLeft > 0) impactLeft--;
        if (negIn > 0) negIn--;
        else if (negIn == 0) {
            negIn = -1;
            negAge = 0;
        } else if (negAge >= 0 && ++negAge > negTicks + 6) negAge = -1;
        if (monoIn > 0) monoIn--;
        else if (monoIn == 0) {
            monoIn = -1;
            monoAge = 0;
        } else if (monoAge >= 0 && ++monoAge >= monoTicks) monoAge = -1;
        if (darkIn >= 0 && darkIn-- == 0) on(new FxNet.Cinematic(FxNet.Cinematic.DARKEN, darkNext, darkNextTicks));
        punch = Math.max(0f, punch * 0.72f - 0.004f);
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) WAVES.clear();
        else {
            long now = mc.level.getGameTime();
            WAVES.removeIf(wv -> now - wv.start() > wv.life() + 1);
        }
    }

    @SubscribeEvent
    public static void fogColor(ViewportEvent.ComputeFogColor e) {
        float d = darkness((float) e.getPartialTick());
        if (d <= 0f) return;
        float k = 1f - 0.85f * d;
        // pull toward a deep warm black so the molten accents carry the frame
        e.setRed(e.getRed() * k + 0.02f * d);
        e.setGreen(e.getGreen() * k + 0.01f * d);
        e.setBlue(e.getBlue() * k + 0.01f * d);
    }

    @SubscribeEvent
    public static void fog(ViewportEvent.RenderFog e) {
        float d = darkness((float) e.getPartialTick());
        if (d <= 0f) return;
        e.setFarPlaneDistance(Mth.lerp(d * 0.7f, e.getFarPlaneDistance(), 20f));
        e.setNearPlaneDistance(Mth.lerp(d * 0.7f, e.getNearPlaneDistance(), 2f));
        e.setCanceled(true);
    }

    @SubscribeEvent
    public static void fov(ViewportEvent.ComputeFov e) {
        float pt = (float) e.getPartialTick();
        float push = pushStrength * envelope(pushAge + pt, pushTicks);
        float k = 1f - push + punch;
        if (k != 1f) e.setFOV(e.getFOV() * (1f + (k - 1f) * Math.max(0.2f, effects())));
    }

    @SubscribeEvent
    public static void layers(RegisterGuiLayersEvent e) {
        e.registerBelowAll(ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "dread"), Atmosphere::renderDread);
        e.registerAbove(VanillaGuiLayers.HOTBAR, ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "impact"), Atmosphere::renderImpact);
        e.registerBelowAll(ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "negative"), Atmosphere::renderNegative);
        e.registerBelowAll(ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "distort"), Atmosphere::renderDistort);
    }

    private static void renderDread(GuiGraphics g, DeltaTracker dt) {
        float d = darkness(dt.getGameTimeDeltaPartialTick(false));
        if (d <= 0.01f) return;
        RenderSystem.enableBlend();
        g.setColor(1f, 1f, 1f, Math.min(1f, d * 0.9f));
        g.blit(VIGNETTE, 0, 0, 0, 0, g.guiWidth(), g.guiHeight(), g.guiWidth(), g.guiHeight());
        g.setColor(1f, 1f, 1f, 1f);
        RenderSystem.disableBlend();
    }

    /**
     * The negative: for its first ticks the rendered world inverts (one minus the colour: the void goes white, molten
     * orange goes electric cyan) with the colour channels torn apart toward the edges; then the fringe relaxes over six
     * ticks into a warm vignette. Off at low Screen Effects.
     */
    private static void renderNegative(GuiGraphics g, DeltaTracker dt) {
        renderMono(g, dt);
        if (negAge < 0 || effects() < 0.35f) return;
        float age = negAge + dt.getGameTimeDeltaPartialTick(false);
        int w = g.guiWidth(), h = g.guiHeight();
        g.flush();
        if (age < negTicks) {
            Matrix4f m = g.pose().last().pose();
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE_MINUS_DST_COLOR, GlStateManager.DestFactor.ZERO,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            b.addVertex(m, 0, h, 0).setColor(255, 255, 255, 255);
            b.addVertex(m, w, h, 0).setColor(255, 255, 255, 255);
            b.addVertex(m, w, 0, 0).setColor(255, 255, 255, 255);
            b.addVertex(m, 0, 0, 0).setColor(255, 255, 255, 255);
            BufferUploader.drawWithShader(b.buildOrThrow());
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            chroma(g, 0.028f * effects());
        } else {
            float u = (age - negTicks) / 6f;
            if (u >= 1f) return;
            chroma(g, 0.028f * (1f - u) * (1f - u) * effects());
            RenderSystem.enableBlend();
            g.setColor(1f, 0.55f, 0.2f, 0.75f * (1f - u));
            g.blit(VIGNETTE, 0, 0, 0, 0, w, h, w, h);
            g.setColor(1f, 1f, 1f, 1f);
            g.flush();
            RenderSystem.disableBlend();
        }
    }

    private static void renderMono(GuiGraphics g, DeltaTracker dt) {
        if (monoAge < 0 || monoBroken || effects() < 0.35f) return;
        Minecraft mc = Minecraft.getInstance();
        RenderTarget main = mc.getMainRenderTarget();
        if (mono == null) {
            try {
                mono = new net.minecraft.client.renderer.PostChain(mc.getTextureManager(), mc.getResourceManager(), main,
                        ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "shaders/post/mono.json"));
            } catch (Exception ex) {
                com.mojang.logging.LogUtils.getLogger().error("mono post chain failed", ex);
                monoBroken = true;
                return;
            }
        }
        g.flush();
        mono.resize(main.width, main.height);
        mono.process(dt.getGameTimeDeltaPartialTick(false));
        main.bindWrite(true);
    }

    /**
     * Radial chromatic aberration: copies the frame, then redraws it channel by channel, red scaled out from the centre,
     * blue scaled in, so colour fringes split toward the edges of the screen.
     */
    private static void chroma(GuiGraphics g, float k) {
        if (k < 0.0015f) return;
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        if (copy == null || copy.width != main.width || copy.height != main.height) {
            if (copy != null) copy.destroyBuffers();
            copy = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
        }
        copy.bindWrite(true);
        main.blitToScreen(main.width, main.height, true);
        main.bindWrite(true);
        int w = g.guiWidth(), h = g.guiHeight();
        Matrix4f m = g.pose().last().pose();
        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, copy.getColorTextureId());
        float[] scale = {1f + k, 1f, 1f - k};
        for (int ch = 0; ch < 3; ch++) {
            RenderSystem.colorMask(ch == 0, ch == 1, ch == 2, false);
            float s = scale[ch];
            float x0 = w / 2f - w / 2f * s, x1 = w / 2f + w / 2f * s, y0 = h / 2f - h / 2f * s, y1 = h / 2f + h / 2f * s;
            BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            b.addVertex(m, x0, y1, 0).setUv(0f, 0f);
            b.addVertex(m, x1, y1, 0).setUv(1f, 0f);
            b.addVertex(m, x1, y0, 0).setUv(1f, 1f);
            b.addVertex(m, x0, y0, 0).setUv(0f, 1f);
            BufferUploader.drawWithShader(b.buildOrThrow());
        }
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.enableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }

    /** JJK-style impact still: black wash + molten radial burst, 1-2 ticks. Soft flash only at low Screen Effects. */
    private static void renderImpact(GuiGraphics g, DeltaTracker dt) {
        if (true || impactLeft <= 0) return; // disabled: covered the screen; FOV kick + shake carry the hit
        float fx = effects();
        int w = g.guiWidth(), h = g.guiHeight();
        RenderSystem.enableBlend();
        if (fx < 0.35f) {
            g.fill(0, 0, w, h, ((int) (90 * impactStrength) << 24) | 0xFFD9A0);
        } else {
            g.fill(0, 0, w, h, ((int) (70 * impactStrength * fx) << 24)); // brief accent, not a darkening
            g.setColor(1f, 1f, 1f, Math.min(1f, impactStrength * fx));
            int s = Math.max(w, h);
            g.blit(IMPACT, (w - s) / 2, (h - s) / 2, 0, 0, s, s, s, s);
            g.setColor(1f, 1f, 1f, 1f);
        }
        RenderSystem.disableBlend();
    }
}
