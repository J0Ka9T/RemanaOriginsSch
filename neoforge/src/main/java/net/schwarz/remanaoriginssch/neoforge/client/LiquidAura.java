package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.ints.Int2FloatOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.logic.Kla;
import net.schwarz.remanaoriginssch.neoforge.power.IronFlowPower;

/**
 * Lek Lai pool at Kla's feet, sized by stored mass.
 * Idle: the metal breathes slowly; crimson energy waves roll outward under the ground.
 * Walking: the metal follows the feet and leaves traces that slowly flow back to Kla.
 * Maximum power (mass >= 75% or Iron Body): it spreads fast, the ground cracks in several layers,
 * twisted metal pillars spiral up and sink, and waves of energy sweep the area.
 * The surface lies on the real block tops, stops at walls and pours over ledges.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class LiquidAura {
    private static final int SECTORS = 28, RINGS = 5, PRINT_LIFE = 60;
    private static final Int2FloatOpenHashMap AGITATION = new Int2FloatOpenHashMap();
    private static final Int2FloatOpenHashMap PHASE = new Int2FloatOpenHashMap();
    private static final Int2FloatOpenHashMap SIZE = new Int2FloatOpenHashMap(); // smoothed radius
    private static final Int2ObjectOpenHashMap<Deque<Print>> PRINTS = new Int2ObjectOpenHashMap<>();

    private record Print(Vec3 pos, long born, int seed) {}

    private LiquidAura() {}

    /** Current pool radius of this player (0 when none). */
    static float poolRadius(int entityId) {
        return 0.5f; // no visible pool any more: metal landing at the feet is drawn back into the body
    }

    static void agitate(int entityId, float amount) {
        AGITATION.put(entityId, Math.min(1f, Math.max(AGITATION.get(entityId), amount)));
    }

    private static boolean shows(AbstractClientPlayer pl) {
        return !pl.isInvisible() && !pl.isSpectator() && IronFlowPower.has(pl);
    }

    /** 0..1 stored mass of this player (Origins component; 0.4 if this client can't see it). */
    private static float power(Player pl) {
        float m = Kla.mass(pl);
        return m <= 0f && pl != Minecraft.getInstance().player ? 0.4f : Mth.clamp(m / 100f, 0f, 1f);
    }

    private static boolean maxPower(Player pl) {
        return Kla.mass(pl) >= 75f || ClientFx.ultPhase(pl.getId()) > 0;
    }

    private static float targetRadius(Player pl, float agitation) {
        return 0.42f + 0.5f * power(pl) + (maxPower(pl) ? 0.3f : 0f) + 0.3f * agitation;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            AGITATION.clear();
            PHASE.clear();
            SIZE.clear();
            PRINTS.clear();
            return;
        }
        long now = mc.level.getGameTime();
        for (Player pl : mc.level.players()) {
            int id = pl.getId();
            float a = Math.max(0f, AGITATION.get(id) - 0.04f);
            AGITATION.put(id, a);
            PHASE.put(id, PHASE.get(id) + 0.03f + 0.18f * a + (maxPower(pl) ? 0.03f : 0f));
            // grows fast at max power, eases back slowly
            float target = targetRadius(pl, a), cur = SIZE.containsKey(id) ? SIZE.get(id) : target;
            SIZE.put(id, cur + (target - cur) * (target > cur ? 0.25f : 0.06f));
            if (!(pl instanceof AbstractClientPlayer cp) || !shows(cp)) continue;
            Deque<Print> prints = PRINTS.computeIfAbsent(id, k -> new ArrayDeque<>());
            while (!prints.isEmpty() && now - prints.peekFirst().born > PRINT_LIFE) prints.pollFirst();
            if (now % 3 == 0 && pl.onGround() && pl.getDeltaMovement().horizontalDistanceSqr() > 0.003) {
                prints.addLast(new Print(pl.position(), now, (int) now * 31 + id));
            }
        }
    }

    /** Top of the ground at (x, z) near {@code fromY}; NaN for open air or a wall. */
    static double groundAt(ClientLevel level, double x, double z, double fromY) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int top = Mth.floor(fromY + 0.45);
        for (int y = top; y >= top - 2; y--) {
            m.set(Mth.floor(x), y, Mth.floor(z));
            VoxelShape shape = level.getBlockState(m).getCollisionShape(level, m);
            if (!shape.isEmpty()) {
                double h = y + shape.max(Direction.Axis.Y);
                return h > fromY + 0.55 ? Double.NaN : h;
            }
        }
        return Double.NaN;
    }

    /** Supported radius along each sector (pulled in at walls and drops). ledge[i] = the edge pours over a drop. */
    private static float[] supportedRadius(ClientLevel level, Vec3 c, double baseY, float radius, float ph, int seed,
                                           boolean[] ledge) {
        float[] out = new float[SECTORS + 1];
        for (int i = 0; i <= SECTORS; i++) {
            float ang = i % SECTORS * Mth.TWO_PI / SECTORS;
            float r = radius * (1f + 0.11f * Mth.sin(3 * ang + ph * 0.7f + seed) + 0.07f * Mth.sin(5 * ang - ph * 0.9f));
            float rr = r;
            for (int step = 0; step < 4; step++) {
                double y = groundAt(level, c.x + Mth.cos(ang) * rr, c.z + Mth.sin(ang) * rr, baseY);
                if (!Double.isNaN(y) && Math.abs(y - baseY) < 0.6) break;
                rr *= 0.62f;
            }
            out[i] = Math.max(0.12f, rr);
            if (ledge != null) ledge[i] = rr < r * 0.7f;
        }
        for (int pass = 0; pass < 2; pass++) { // smooth the outline: no star points at block edges
            float[] sm = out.clone();
            for (int i = 0; i < SECTORS; i++) {
                int a = (i + SECTORS - 1) % SECTORS, b = (i + 1) % SECTORS;
                sm[i] = Math.min(out[i], (out[a] + 2 * out[i] + out[b]) / 4f);
            }
            sm[SECTORS] = sm[0];
            out = sm;
        }
        return out;
    }

    // ------------------------------------------------------------------ liquid
    static void drawLiquid(VertexConsumer vc, PoseStack.Pose pose, Minecraft mc, float pt) {
        long now = mc.level.getGameTime();
        for (AbstractClientPlayer pl : mc.level.players()) {
            if (!shows(pl)) continue;
            int id = pl.getId();
            float a = AGITATION.get(id);
            float ph = PHASE.get(id) + pt * 0.05f;
            Vec3 c = pl.getPosition(pt);
            int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(c.add(0, 0.5, 0)));
            boolean max = maxPower(pl);

            // walking traces: puddles that shrink and slide back toward Kla, joined by a thin returning thread
            Deque<Print> prints = PRINTS.get(id);
            if (prints != null) {
                for (Print p : prints) {
                    float life = (now - p.born + pt) / PRINT_LIFE;
                    if (life >= 1f) continue;
                    float back = life * life;
                    Vec3 pos = p.pos.lerp(c, back * 0.85);
                    double y = groundAt(mc.level, pos.x, pos.z, pos.y);
                    if (Double.isNaN(y)) continue;
                    float r = 0.34f * (1f - life * 0.75f);
                    surface(vc, pose, mc.level, new Vec3(pos.x, y, pos.z), y, r, ph + p.seed, p.seed, light, null, 0.4f, 3);
                    if (life > 0.55f) {
                        Vec3 from = new Vec3(pos.x, y + 0.04, pos.z), to = new Vec3(c.x, y + 0.04, c.z);
                        LiquidFx.tube(vc, pose, new Vec3[]{from, from.lerp(to, 0.5).add(0, 0.05, 0), to},
                                new float[]{0.03f, 0.018f, 0.025f}, light, 255);
                    }
                }
            }

            double baseY = groundAt(mc.level, c.x, c.z, c.y);
            if (Double.isNaN(baseY) || c.y - baseY > 1.2) continue; // airborne: no pool
            float radius = SIZE.containsKey(id) ? SIZE.get(id) : targetRadius(pl, a);
            radius *= 1f + 0.05f * Mth.sin(ph * 1.6f);               // breathing
            Vec3 center = new Vec3(c.x, baseY, c.z);
            boolean[] ledge = new boolean[SECTORS + 1];
            float[] edge = surface(vc, pose, mc.level, center, baseY, radius, ph, id, light, ledge, 1f + a, RINGS);

            for (int i = 0; i < SECTORS; i++) { // pouring over ledges
                if (!ledge[i]) continue;
                float ang = i * Mth.TWO_PI / SECTORS;
                Vec3 top = center.add(Mth.cos(ang) * edge[i], 0.03, Mth.sin(ang) * edge[i]);
                Vec3 out = new Vec3(Mth.cos(ang), 0, Mth.sin(ang)).scale(0.07);
                float len = 0.3f + 0.35f * (0.5f + 0.5f * Mth.sin(ph * 2f + i));
                LiquidFx.tube(vc, pose, new Vec3[]{top, top.add(out).add(0, -len * 0.5, 0), top.add(out).add(0, -len, 0)},
                        new float[]{0.045f, 0.028f, 0.012f}, light, 255);
                LiquidFx.blob(vc, pose, top.add(out).add(0, -len - 0.035, 0), new Vec3(0, 1, 0), 0.035f, light, 255);
            }

            // beads of metal rolling on the surface
            int beads = 2 + (int) (3 * power(pl));
            for (int k = 0; k < beads; k++) {
                float ang = LiquidFx.rnd(id, k) * Mth.TWO_PI + ph * (0.15f + 0.05f * k);
                float d = radius * (0.25f + 0.55f * LiquidFx.rnd(id, k + 9));
                double y = groundAt(mc.level, c.x + Mth.cos(ang) * d, c.z + Mth.sin(ang) * d, baseY);
                if (Double.isNaN(y) || Math.abs(y - baseY) > 0.6) continue;
                float bob = 0.5f + 0.5f * Mth.sin(ph * 3f + k * 1.9f);
                LiquidFx.blob(vc, pose, new Vec3(c.x + Mth.cos(ang) * d, y + 0.05 + 0.06 * bob * a, c.z + Mth.sin(ang) * d),
                        new Vec3(0, 1, 0), 0.035f + 0.02f * bob, light, 255);
            }

            if (ClientFx.ultPhase(id) > 0) pillars(vc, pose, mc.level, c, baseY, radius + 0.6f, ph, id, light, 1f);
        }
    }

    /**
     * Mercury surface as a polar grid lying on the blocks; normals are bent by travelling ripples so the
     * mirror reflections move across it. Returns the supported edge radius per sector.
     */
    private static float[] surface(VertexConsumer vc, PoseStack.Pose pose, ClientLevel level, Vec3 center, double baseY,
                                   float radius, float ph, int seed, int light, boolean[] ledge, float waves, int rings) {
        float[] edge = supportedRadius(level, center, baseY, radius, ph, seed, ledge);
        Vec3[][] pos = new Vec3[rings + 1][SECTORS + 1];
        Vec3[][] nrm = new Vec3[rings + 1][SECTORS + 1];
        for (int j = 0; j <= rings; j++) {
            float f = j / (float) rings;
            for (int i = 0; i <= SECTORS; i++) {
                float ang = i % SECTORS * Mth.TWO_PI / SECTORS;
                float d = edge[i] * f;
                double x = center.x + Mth.cos(ang) * d, z = center.z + Mth.sin(ang) * d;
                double y = j == 0 ? baseY : groundAt(level, x, z, baseY);
                if (Double.isNaN(y) || Math.abs(y - baseY) > 0.6) y = baseY;
                float phase = d * 7f - ph * 4f;
                float dome = 0.055f * (float) Math.sqrt(Math.max(0f, 1f - f * f * f));  // thick rounded meniscus
                float h = 0.02f + dome + 0.008f * waves * Mth.sin(phase) * (1f - f);
                pos[j][i] = new Vec3(x, y + h, z);
                float slope = 0.3f * waves * Mth.cos(phase) * (1f - f) + 1.6f * f * f * f; // ripples + rolled edge
                nrm[j][i] = new Vec3(Mth.cos(ang) * slope, 1, Mth.sin(ang) * slope).normalize();
            }
        }
        for (int j = 0; j < rings; j++) {
            for (int i = 0; i < SECTORS; i++) {
                LiquidFx.vertex(vc, pose, pos[j][i], nrm[j][i], 0.5f, j / (float) rings, light, 255);
                LiquidFx.vertex(vc, pose, pos[j + 1][i], nrm[j + 1][i], 0.2f, (j + 1) / (float) rings, light, 255);
                LiquidFx.vertex(vc, pose, pos[j + 1][i + 1], nrm[j + 1][i + 1], 0.8f, (j + 1) / (float) rings, light, 255);
                LiquidFx.vertex(vc, pose, pos[j][i + 1], nrm[j][i + 1], 0.5f, j / (float) rings, light, 255);
            }
        }
        // rounded lip where the meniscus meets the ground
        float[] rad = new float[SECTORS + 1];
        for (int i = 0; i <= SECTORS; i++) rad[i] = 0.035f + 0.006f * Mth.sin(i * 1.7f + ph * 2f);
        LiquidFx.tube(vc, pose, pos[rings], rad, light, 255);
        return edge;
    }

    /** Twisted metal pillars: two strands spiralling round each other, rising, holding, sinking back in turn. */
    private static void pillars(VertexConsumer vc, PoseStack.Pose pose, ClientLevel level, Vec3 c, double baseY, float radius,
                                float ph, int seed, int light, float strength) {
        int count = 3;
        for (int k = 0; k < count; k++) {
            float cyc = (ph * 0.22f + k / (float) count) % 1f;            // each pillar on its own cycle
            float g = cyc < 0.3f ? LiquidFx.easeOutBack(cyc / 0.3f) : cyc > 0.7f ? 1f - (cyc - 0.7f) / 0.3f : 1f;
            g = Math.max(0f, g) * strength;
            if (g < 0.02f) continue;
            float ang = k * Mth.TWO_PI / count + ph * 0.05f + LiquidFx.rnd(seed, k) * 0.6f;
            float d = radius * 0.8f;
            double y = groundAt(level, c.x + Mth.cos(ang) * d, c.z + Mth.sin(ang) * d, baseY);
            if (Double.isNaN(y) || Math.abs(y - baseY) > 0.8) continue;
            Vec3 base = new Vec3(c.x + Mth.cos(ang) * d, y, c.z + Mth.sin(ang) * d);
            float h = (1.4f + 0.9f * LiquidFx.rnd(seed, k + 5)) * g;
            for (int st = 0; st < 2; st++) {
                int n = 16;
                Vec3[] pts = new Vec3[n + 1];
                float[] rad = new float[n + 1];
                for (int i = 0; i <= n; i++) {
                    float s = i / (float) n;
                    float tw = s * 9f + ph * 2.5f + st * Mth.PI;
                    float rr = 0.09f * (1f - 0.5f * s);
                    pts[i] = base.add(Mth.cos(tw) * rr, s * h, Mth.sin(tw) * rr);
                    rad[i] = (0.11f * (1f - 0.75f * s) + 0.02f) * (0.6f + 0.4f * g);
                }
                LiquidFx.tube(vc, pose, pts, rad, light, 255);
            }
            LiquidFx.blob(vc, pose, base.add(0, 0.05, 0), new Vec3(0, 1, 0), 0.16f * g, light, 255); // foot of the pillar
        }
    }

    // ------------------------------------------------------------------ crimson energy (glow layer)
    static void drawVeins(VertexConsumer vc, PoseStack.Pose pose, Minecraft mc, float pt) {
        for (AbstractClientPlayer pl : mc.level.players()) {
            if (!shows(pl)) continue;
            int id = pl.getId();
            float a = AGITATION.get(id);
            float ph = PHASE.get(id) + pt * 0.05f;
            Vec3 c = pl.getPosition(pt);
            double baseY = groundAt(mc.level, c.x, c.z, c.y);
            if (Double.isNaN(baseY) || c.y - baseY > 1.2) continue;
            boolean max = maxPower(pl);
            float radius = SIZE.containsKey(id) ? SIZE.get(id) : 1f;
            Vec3 g0 = new Vec3(c.x, baseY + 0.012, c.z);

            // energy waves rolling outward under the ground (one every breath; wide and frequent at max power)
            int waves = max ? 3 : 1;
            for (int w = 0; w < waves; w++) {
                float cyc = (ph * (max ? 0.35f : 0.18f) + w / (float) waves) % 1f;
                float r = (max ? radius * 2.6f : radius * 1.6f) * LiquidFx.easeOut(cyc);
                float alpha = (1f - cyc) * (1f - cyc) * (max ? 0.22f : 0.1f);
                LiquidFx.tint = ((int) (255 * alpha) << 24) | 0xA0102A;
                LiquidFx.flatRing(vc, pose, g0, Math.max(0f, r - 0.18f - 0.25f * cyc), r, 255, LightTexture.FULL_BRIGHT);
            }

            // veins inside the pool
            for (int k = 0; k < 4; k++) {
                float glow = 0.15f + 0.3f * Math.max(0f, Mth.sin(ph * 2f + k * 1.3f)) + 0.2f * a;
                LiquidFx.tint = (Mth.clamp((int) (255 * glow), 0, 255) << 24) | 0xB0122A;
                int n = 8;
                Vec3[] lo = new Vec3[n + 1], hi = new Vec3[n + 1];
                int[] al = new int[n + 1];
                float ang0 = k * Mth.TWO_PI / 4 + ph * 0.1f;
                for (int i = 0; i <= n; i++) {
                    float s = i / (float) n;
                    float ang = ang0 + Mth.sin(s * 4f + ph + k) * 0.35f;
                    float d = radius * 0.8f * s;
                    double y = groundAt(mc.level, c.x + Mth.cos(ang) * d, c.z + Mth.sin(ang) * d, baseY);
                    if (Double.isNaN(y) || Math.abs(y - baseY) > 0.6) y = baseY;
                    Vec3 p = new Vec3(c.x + Mth.cos(ang) * d, y + 0.06 + 0.03 * (1 - s * s), c.z + Mth.sin(ang) * d);
                    Vec3 side = new Vec3(-Mth.sin(ang), 0, Mth.cos(ang)).scale(0.012 * (1 - s) + 0.004);
                    lo[i] = p.subtract(side);
                    hi[i] = p.add(side);
                    al[i] = 255;
                }
                LiquidFx.ribbon(vc, pose, lo, hi, al, new Vec3(0, 1, 0), LightTexture.FULL_BRIGHT);
            }

            // maximum power: the ground splits in several layers of glowing cracks
            if (ClientFx.ultPhase(id) > 0) {
                for (int layer = 0; layer < 3; layer++) {
                    float pulse = 0.25f + 0.2f * Mth.sin(ph * 1.5f + layer * 1.7f); // t: lower = hotter
                    LiquidFx.cracks(vc, pose, g0, radius * (1.1f + 0.8f * layer), 4 + layer, pulse + 0.25f + 0.12f * layer,
                            30, id * 13 + layer, LightTexture.FULL_BRIGHT, true);
                    LiquidFx.tint = 0xFFFFFFFF;
                }
            }
            LiquidFx.tint = 0xFFFFFFFF;
        }
    }
}
