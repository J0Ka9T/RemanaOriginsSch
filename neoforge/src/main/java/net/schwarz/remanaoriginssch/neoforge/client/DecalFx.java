package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Cooling magma laid over the terrain: a grid of quads draped on the block surface, coloured per vertex through a
 * thermal life — white-hot core, then dark crust split by glowing fissures that redden, then charred slag that fades.
 * A crater can be yantra-shaped: its fissures follow the rings, the lotus petals and the diamond of a yantra.
 * Steam and ember geysers rise off it while it is hot.
 */
final class DecalFx {
    private static final class Decal {
        final Vec3 c;
        final float r;
        final int n, life, delay, seed;
        final boolean yantra;
        boolean gold; // a titan's fracture: white-gold core, antique-gold fissures, charred deepslate crust
        final long start;
        final double[] h; // ground height per grid vertex (NaN = no ground)

        Decal(Vec3 c, float r, int n, int life, int delay, int seed, boolean yantra, long start, double[] h) {
            this.c = c; this.r = r; this.n = n; this.life = life; this.delay = delay; this.seed = seed; this.yantra = yantra; this.start = start; this.h = h;
        }
    }

    private static final List<Decal> DECALS = new ArrayList<>();

    private DecalFx() {}

    /** A pool of cooling magma of radius {@code r} at {@code c}, appearing after {@code delay} ticks, gone after {@code life}. */
    static void add(Vec3 c, float r, int life, int delay, boolean yantra, int seed) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || DECALS.size() >= 24 || far(c)) return;
        int n = Math.max(8, Math.min(40, (int) (r * 3.2f)));
        double[] h = new double[(n + 1) * (n + 1)];
        for (int i = 0; i <= n; i++) {
            for (int j = 0; j <= n; j++) {
                double x = c.x - r + 2.0 * r * i / n, z = c.z - r + 2.0 * r * j / n;
                h[i * (n + 1) + j] = LiquidAura.groundAt(mc.level, x, z, c.y + 2.5);
            }
        }
        DECALS.add(new Decal(c, r, n, life, delay, seed, yantra, mc.level.getGameTime(), h));
    }

    /** Beyond 48 blocks from the camera these are not worth drawing. */
    private static boolean far(Vec3 c) {
        Minecraft mc = Minecraft.getInstance();
        return mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(c) > 48 * 48;
    }

    /** A golden ground fracture under a titan's step: white-gold, cooling to antique gold over 2 s, then charred cracks. */
    static void addGold(Vec3 c, float r, int life, int seed) {
        int before = DECALS.size();
        add(c, r, life, 0, false, seed);
        if (DECALS.size() > before) DECALS.get(DECALS.size() - 1).gold = true;
    }

    /** A mercury splatter on a wall: glossy black, a cold silver rim, drips running down it. */
    private record Splat(Vec3 at, Vec3 normal, float r, long start, int seed) {}

    private static final List<Splat> SPLATS = new ArrayList<>();
    private static final int SPLAT_LIFE = 70;

    static void addMercurySplat(Vec3 at, Vec3 normal, float r) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || far(at)) return;
        if (SPLATS.size() >= 16) SPLATS.remove(0);
        SPLATS.add(new Splat(at.add(normal.scale(0.015)), normal.normalize(), r, mc.level.getGameTime(), mc.level.random.nextInt()));
    }

    private static void quadOn(VertexConsumer vc, PoseStack.Pose pose, Vec3 a, Vec3 b, Vec3 c, Vec3 d, Vec3 n, int argb) {
        LiquidFx.tint = argb;
        LiquidFx.vertex(vc, pose, a, n, 0.5f, 0.5f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.vertex(vc, pose, b, n, 0.5f, 0.5f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.vertex(vc, pose, c, n, 0.5f, 0.5f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.vertex(vc, pose, d, n, 0.5f, 0.5f, LightTexture.FULL_BRIGHT, 255);
    }

    private static void renderSplats(VertexConsumer vc, PoseStack.Pose pose, long now, float pt) {
        for (Splat s : SPLATS) {
            float age = now - s.start + pt;
            if (age < 0 || age > SPLAT_LIFE) continue;
            float fade = Math.min(1f, (SPLAT_LIFE - age) / 15f), grow = Math.min(1f, age / 3f);
            Vec3 n = s.normal;
            Vec3 down = new Vec3(0, -1, 0).subtract(n.scale(-n.y)); // gravity along the wall
            if (down.lengthSqr() < 1e-4) down = Math.abs(n.y) > 0.9 ? new Vec3(1, 0, 0) : n.cross(new Vec3(0, 1, 0));
            down = down.normalize();
            Vec3 side = n.cross(down).normalize();
            int m = 14;
            Vec3 prevO = null, prevI = null;
            for (int k = 0; k <= m; k++) { // the puddle: an irregular blob, a silver rim round it
                float a = k * Mth.TWO_PI / m, rr = s.r * grow * (0.75f + 0.4f * LiquidFx.rnd(s.seed, k % m));
                Vec3 dir = side.scale(Mth.cos(a)).add(down.scale(Mth.sin(a)));
                Vec3 o = s.at.add(dir.scale(rr)), in = s.at.add(dir.scale(rr * 0.82f));
                if (prevO != null) {
                    quadOn(vc, pose, s.at, s.at, prevI, in, n, ((int) (0xEE * fade) << 24) | 0x120E18);
                    quadOn(vc, pose, prevI, in, o, prevO, n, ((int) (0xFF * fade) << 24) | 0xDDE3FF);
                }
                prevO = o;
                prevI = in;
            }
            for (int d = 0; d < 4; d++) { // drips running down the wall under their own weight
                float off = (LiquidFx.rnd(s.seed, d + 30) - 0.5f) * s.r * 1.3f;
                float len = s.r * (0.4f + 1.6f * LiquidFx.rnd(s.seed, d + 40)) * Math.min(1f, age / SPLAT_LIFE * 1.6f);
                float w = 0.03f + 0.02f * LiquidFx.rnd(s.seed, d + 50);
                Vec3 top = s.at.add(side.scale(off)).add(down.scale(s.r * 0.4f)), bot = top.add(down.scale(len));
                quadOn(vc, pose, top.add(side.scale(w)), top.subtract(side.scale(w)), bot.subtract(side.scale(w * 0.6f)), bot.add(side.scale(w * 0.6f)), n,
                        ((int) (0xEE * fade) << 24) | 0x120E18);
                quadOn(vc, pose, bot.add(side.scale(w * 0.8f)), bot.subtract(side.scale(w * 0.8f)), bot.add(down.scale(w * 1.6f)), bot.add(down.scale(w * 1.6f)), n,
                        ((int) (0xFF * fade) << 24) | 0xDDE3FF); // the bead of light at its tip
            }
        }
        LiquidFx.tint = 0xFFFFFFFF;
    }

    /** 0..1 how much of a fissure is at (x, z) (local, metres). */
    private static float fissure(Decal d, float x, float z) {
        float dist = Mth.sqrt(x * x + z * z) / d.r;
        if (d.yantra) {
            float ang = (float) Math.atan2(z, x);
            float f = 0f;
            for (float ring : new float[]{0.95f, 0.85f, 0.6f}) f = Math.max(f, 1f - Math.abs(dist - ring) / 0.025f);
            float petal = 0.95f + 0.12f * Math.abs(Mth.sin(ang * 8f));     // the lotus edge
            f = Math.max(f, 1f - Math.abs(dist - petal) / 0.02f);
            float dia = (Math.abs(x) + Math.abs(z)) / d.r;                 // the diamond
            f = Math.max(f, 1f - Math.abs(dia - 0.6f) / 0.025f);
            float spoke = Math.abs(Mth.sin(ang * 6f));                     // spokes from the heart
            if (dist < 0.6f) f = Math.max(f, (1f - spoke / 0.06f) * (1f - dist / 0.6f));
            return Mth.clamp(f, 0f, 1f);
        }
        float a = ArkomFx.noise(x * 1.7f + d.seed, 3) + ArkomFx.noise(z * 1.7f - d.seed, 5); // cracked crust
        return Mth.clamp(1f - Math.abs(a) / 0.18f, 0f, 1f);
    }

    private static int color(Decal d, float x, float z, float age) {
        float dist = Mth.sqrt(x * x + z * z) / d.r;
        if (dist > 1f) return 0;
        float edge = Mth.clamp((1f - dist) / 0.2f, 0f, 1f);
        float t = age / d.life;
        float f = fissure(d, x, z);
        float hot = Mth.clamp(1f - t / 0.25f, 0f, 1f);       // 0..25%: white-hot
        float glow = Mth.clamp(1f - (t - 0.2f) / 0.5f, 0f, 1f); // fissures glow until ~70%
        float fade = Mth.clamp((1f - t) / 0.3f, 0f, 1f);
        // crust: charcoal; fissures: orange, reddening as they cool; the core white-hot at first
        float core = hot * Mth.clamp(1f - dist / 0.55f, 0f, 1f);
        float fr = Mth.lerp(f * glow, 0.10f, 1f), fg = Mth.lerp(f * glow, 0.07f, 0.32f + 0.3f * glow), fb = Mth.lerp(f * glow, 0.06f, 0.08f);
        float r = Mth.lerp(core, fr, 1f), g = Mth.lerp(core, fg, 0.95f), b = Mth.lerp(core, fb, 0.82f);
        if (d.gold) { // white-gold core -> antique gold fissures -> charred deepslate crust
            float gl = f * glow;
            r = Mth.lerp(core, Mth.lerp(gl, 0.16f, 0.94f), 1f);
            g = Mth.lerp(core, Mth.lerp(gl, 0.16f, 0.71f), 0.94f);
            b = Mth.lerp(core, Mth.lerp(gl, 0.19f, 0.16f), 0.69f);
        }
        float a = edge * fade * Mth.lerp(f * glow, 0.75f, 1f);
        return ((int) (a * 255) << 24) | ((int) (r * 255) << 16) | ((int) (g * 255) << 8) | (int) (b * 255);
    }

    /** A thermal cut burned into a block face by a blade of molten iron. */
    private record Scar(Vec3 at, Vec3 normal, Vec3 tangent, float length, float width, long start, int seed) {}

    private static final List<Scar> SCARS = new ArrayList<>();
    private static final int SCAR_HOT = 50, SCAR_LIFE = 90;

    /**
     * Stamp a cutting scar on a surface: it starts white-hot, cools through molten orange-red with pulsing embers over
     * 2.5 s, and is left as charred slag that fades.
     */
    static void addSlashScar(Vec3 at, Vec3 normal, Vec3 tangent, float length, float width) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || far(at)) return;
        if (SCARS.size() >= 32) SCARS.remove(0);
        Vec3 t = tangent.subtract(normal.scale(tangent.dot(normal)));
        if (t.lengthSqr() < 1e-4) t = normal.cross(new Vec3(0, 1, 0)).lengthSqr() > 1e-4 ? normal.cross(new Vec3(0, 1, 0)) : new Vec3(1, 0, 0);
        SCARS.add(new Scar(at.add(normal.scale(0.012)), normal.normalize(), t.normalize(), length, width, mc.level.getGameTime(), mc.level.random.nextInt()));
        ArkomFx.mote(ArkomFx.M_GLYPH, at.add(normal.scale(0.2)), normal.scale(0.03).add(0, 0.03, 0), 0.22f, 30, ArkomFx.EMBER, mc.level.random.nextInt()); // the cut speaks
    }

    private static int scarColor(float age, float u) {
        float t = age / SCAR_HOT;
        int c;
        float a;
        if (t < 0.12f) {
            c = FxPhysics.lerpRgb(0xFFFFFF, 0xFFD9A0, t / 0.12f);
            a = 1f;
        } else if (t < 1f) {
            float pulse = 0.85f + 0.15f * Mth.sin(age * 0.6f + u * 9f); // embers breathing in the cut
            c = FxPhysics.lerpRgb(0xFF7A1E, 0xB0122A, (t - 0.12f) / 0.88f);
            c = FxPhysics.lerpRgb(0, c, pulse);
            a = 1f;
        } else { // charred slag
            c = 0x1A1210;
            a = 0.85f * Math.max(0f, 1f - (age - SCAR_HOT) / (SCAR_LIFE - SCAR_HOT));
        }
        return ((int) (a * 255) << 24) | c;
    }

    private static void renderScars(VertexConsumer vc, PoseStack.Pose pose, long now, float pt) {
        for (Scar s : SCARS) {
            float age = now - s.start + pt;
            if (age < 0 || age > SCAR_LIFE) continue;
            Vec3 side = s.normal.cross(s.tangent).normalize();
            int n = 8;
            for (int i = 0; i < n; i++) {
                float u0 = i / (float) n, u1 = (i + 1f) / n;
                float w0 = s.width * Mth.sin(Mth.PI * u0) + 0.01f, w1 = s.width * Mth.sin(Mth.PI * u1) + 0.01f; // a cut: pointed at both ends
                float j0 = (LiquidFx.rnd(s.seed, i) - 0.5f) * s.width * 0.6f, j1 = (LiquidFx.rnd(s.seed, i + 1) - 0.5f) * s.width * 0.6f;
                Vec3 p0 = s.at.add(s.tangent.scale((u0 - 0.5f) * s.length)).add(side.scale(j0)), p1 = s.at.add(s.tangent.scale((u1 - 0.5f) * s.length)).add(side.scale(j1));
                int c0 = scarColor(age, u0), c1 = scarColor(age, u1);
                LiquidFx.tint = c0;
                LiquidFx.vertex(vc, pose, p0.subtract(side.scale(w0)), s.normal, 0.5f, 0.5f, LightTexture.FULL_BRIGHT, 255);
                LiquidFx.vertex(vc, pose, p0.add(side.scale(w0)), s.normal, 0.5f, 0.5f, LightTexture.FULL_BRIGHT, 255);
                LiquidFx.tint = c1;
                LiquidFx.vertex(vc, pose, p1.add(side.scale(w1)), s.normal, 0.5f, 0.5f, LightTexture.FULL_BRIGHT, 255);
                LiquidFx.vertex(vc, pose, p1.subtract(side.scale(w1)), s.normal, 0.5f, 0.5f, LightTexture.FULL_BRIGHT, 255);
            }
        }
        LiquidFx.tint = 0xFFFFFFFF;
    }

    static void render(VertexConsumer vc, PoseStack.Pose pose, long now, float pt) {
        renderScars(vc, pose, now, pt);
        renderSplats(vc, pose, now, pt);
        Vec3 up = new Vec3(0, 1, 0);
        for (Decal d : DECALS) {
            float age = now - d.start - d.delay + pt;
            if (age < 0f) continue;
            int n = d.n;
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    double h00 = d.h[i * (n + 1) + j], h10 = d.h[(i + 1) * (n + 1) + j], h11 = d.h[(i + 1) * (n + 1) + j + 1], h01 = d.h[i * (n + 1) + j + 1];
                    if (Double.isNaN(h00) || Double.isNaN(h10) || Double.isNaN(h11) || Double.isNaN(h01)) continue;
                    if (Math.max(Math.max(h00, h10), Math.max(h11, h01)) - Math.min(Math.min(h00, h10), Math.min(h11, h01)) > 1.2) continue; // a cliff: skip
                    float x0 = -d.r + 2f * d.r * i / n, x1 = -d.r + 2f * d.r * (i + 1) / n;
                    float z0 = -d.r + 2f * d.r * j / n, z1 = -d.r + 2f * d.r * (j + 1) / n;
                    if (x0 * x0 + z0 * z0 > d.r * d.r * 1.1f && x1 * x1 + z1 * z1 > d.r * d.r * 1.1f
                            && x0 * x0 + z1 * z1 > d.r * d.r * 1.1f && x1 * x1 + z0 * z0 > d.r * d.r * 1.1f) continue;
                    vert(vc, pose, d, x0, h00, z0, age, up);
                    vert(vc, pose, d, x0, h01, z1, age, up);
                    vert(vc, pose, d, x1, h11, z1, age, up);
                    vert(vc, pose, d, x1, h10, z0, age, up);
                }
            }
        }
    }

    private static void vert(VertexConsumer vc, PoseStack.Pose pose, Decal d, float x, double y, float z, float age, Vec3 up) {
        LiquidFx.tint = color(d, x, z, age);
        LiquidFx.vertex(vc, pose, new Vec3(d.c.x + x, y + 0.025, d.c.z + z), up, 0.5f, 0.5f, LightTexture.FULL_BRIGHT, 255);
    }

    static void tick(long now) {
        Minecraft mc = Minecraft.getInstance();
        for (Decal d : DECALS) {
            long age = now - d.start - d.delay;
            if (age < 0 || age > d.life * 0.75f) continue;
            float t = age / (float) d.life;
            int puffs = Math.max(1, (int) (d.r * 0.6f));
            for (int k = 0; k < puffs; k++) { // steam off the cooling crust, embers off the hot fissures
                float a = LiquidFx.rnd(d.seed + (int) age, k) * Mth.TWO_PI, rr = d.r * Mth.sqrt(LiquidFx.rnd(d.seed + (int) age, k + 50));
                double x = d.c.x + Mth.cos(a) * rr, z = d.c.z + Mth.sin(a) * rr;
                double g = LiquidAura.groundAt(mc.level, x, z, d.c.y + 2.5);
                if (Double.isNaN(g)) continue;
                Vec3 p = new Vec3(x, g + 0.1, z);
                if (t < 0.5f) ArkomFx.mote(ArkomFx.M_ASH, p, new Vec3(0, 0.06 + 0.06 * LiquidFx.rnd(d.seed, k + (int) age), 0), 0.05f, 22, ArkomFx.EMBER, d.seed + k + (int) age);
                if (age % 2 == 0) ArkomFx.mote(ArkomFx.M_ASH, p, new Vec3(0, 0.03, 0), 0.22f, 34, ArkomFx.SMOKE, d.seed + k * 7 + (int) age);
            }
            if (d.r > 5f && age % 9 == 0 && t < 0.5f) { // ember geysers out of the crater's heart
                float a = LiquidFx.rnd(d.seed, (int) age) * Mth.TWO_PI, rr = d.r * 0.5f * LiquidFx.rnd(d.seed, (int) age + 9);
                Vec3 p = d.c.add(Mth.cos(a) * rr, 0.2, Mth.sin(a) * rr);
                ArkomFx.burst(ArkomFx.M_ASH, p, 14, 0.3f, 0.22f, 0.06f, 30, ArkomFx.EMBER, d.seed + (int) age);
                FxPhysics.glow(p.add(0, 0.6, 0), 1.2f, 0.5f, 8, FxPhysics.CRIMSON, 0);
            }
        }
        DECALS.removeIf(d -> now - d.start - d.delay > d.life);
        for (Scar s : SCARS) { // embers spitting from the hot cut
            long age = now - s.start;
            if (age > SCAR_HOT || age % 3 != 0) continue;
            Vec3 p = s.at.add(s.tangent.scale((LiquidFx.rnd(s.seed, (int) age) - 0.5f) * s.length * 0.8f));
            ArkomFx.mote(ArkomFx.M_ASH, p, s.normal.scale(0.04).add(0, 0.04, 0), 0.05f, 18, ArkomFx.EMBER, s.seed + (int) age);
            if (age < 8) FxPhysics.glow(p, 0.5f, 0.4f, 4, 0xFF7A1E, 0);
        }
        SCARS.removeIf(s -> now - s.start > SCAR_LIFE);
        SPLATS.removeIf(s -> now - s.start > SPLAT_LIFE);
    }

    static void clear() {
        DECALS.clear();
    }
}
