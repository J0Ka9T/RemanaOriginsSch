package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Iron Body as armour of living mercury worn over the body (the skin stays the player's own): greaves, gauntlets,
 * a segmented waist, a chest plate with a crimson spine, layered pauldrons and a swept crest. It flows up from the
 * feet when the Ultimate starts (each piece swelling into place with a slight overshoot), ripples while worn, sheds
 * drops, grows horns and spikes in Phase II, and sags and drains away when it ends.
 * Drawn per body part in the part's own space (model pixels), shaded as mercury in camera space.
 */
public class IronSkinLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static final int FORM_TICKS = 22, MELT_TICKS = 18;
    private static final Int2IntOpenHashMap LAST_PHASE = new Int2IntOpenHashMap();
    private static final Int2LongOpenHashMap ENDED = new Int2LongOpenHashMap();
    private static final Int2LongOpenHashMap LAST_DRIP = new Int2LongOpenHashMap();

    public IronSkinLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    /** One body part's frame: model px to camera space. */
    private record Part(Matrix4f m, float scale, VertexConsumer vc, int light, float grow, float time) {
        Vec3 p(float x, float y, float z) {
            Vector3f v = new Vector3f(x / 16f, y / 16f, z / 16f);
            m.transformPosition(v);
            return new Vec3(v.x, v.y, v.z);
        }

        float r(float px) {
            return px / 16f * scale;
        }

        void tube(float[][] pts, float[] rad) {
            Vec3[] q = new Vec3[pts.length];
            float[] rr = new float[pts.length];
            for (int i = 0; i < pts.length; i++) {
                q[i] = p(pts[i][0], pts[i][1], pts[i][2]);
                rr[i] = r(rad[i]) * grow + 0.0005f;
            }
            LiquidFx.tube(vc, ID, q, rr, light, 255);
        }

        void blob(float x, float y, float z, float ax, float ay, float az, float rpx) {
            if (grow <= 0.01f) return;
            Vec3 c = p(x, y, z), a = p(x + ax, y + ay, z + az).subtract(c);
            LiquidFx.blob(vc, ID, c, a.lengthSqr() < 1e-10 ? new Vec3(0, 1, 0) : a.normalize(), r(rpx) * grow, light, 255);
        }
    }

    private static final PoseStack.Pose ID = new PoseStack().last();

    @Override
    public void render(PoseStack ps, MultiBufferSource buf, int light, AbstractClientPlayer player, float limbSwing,
                       float limbAmount, float partialTick, float age, float headYaw, float headPitch) {
        if (!net.schwarz.remanaoriginssch.neoforge.logic.Fx.EXTRA_VFX) return;
        int id = player.getId();
        int phase = ClientFx.ultPhase(id);
        long now = player.level().getGameTime();
        int last = LAST_PHASE.getOrDefault(id, 0);
        if (phase == 0 && last > 0) ENDED.put(id, now);
        LAST_PHASE.put(id, phase);
        float grow;
        boolean melting = false;
        if (phase == 2) { // the awakening: the armour pours away into the body, Phase II is bare
            float m = ClientFx.ultAge(id, partialTick) / MELT_TICKS;
            if (m >= 1f) return;
            grow = 1f - m;
            melting = true;
        } else if (phase == 1) {
            grow = Math.min(1f, ClientFx.ultAge(id, partialTick) / FORM_TICKS);
        } else {
            if (!ENDED.containsKey(id)) return;
            float m = (now - ENDED.get(id) + partialTick) / MELT_TICKS;
            if (m >= 1f) {
                ENDED.remove(id);
                return;
            }
            grow = 1f - m;
            melting = true;
        }
        if (player.isInvisible()) return;
        float time = player.tickCount + partialTick;
        boolean p2 = phase == 2;
        PlayerModel<AbstractClientPlayer> model = getParentModel();
        VertexConsumer vc = buf.getBuffer(RenderType.entityTranslucent(LiquidFx.LIQUID));
        int oldShade = LiquidFx.shade;
        LiquidFx.shade = 2;
        // pieces form from the feet up: legs, forearms, waist, chest, shoulders, crest
        legs(ps, vc, light, model, piece(grow, 0, melting), time);
        arms(ps, vc, light, model, piece(grow, 1, melting), piece(grow, 4, melting), time, p2);
        torso(ps, vc, light, model, piece(grow, 2, melting), piece(grow, 3, melting), time);
        head(ps, vc, light, model, piece(grow, 5, melting), time, p2);
        LiquidFx.shade = oldShade;
        // crimson veins under the surface
        VertexConsumer glow = buf.getBuffer(RenderType.entityTranslucentEmissive(LiquidFx.MOLTEN));
        float pulse = 0.5f + 0.5f * Mth.sin(time * (p2 ? 0.45f : 0.18f));
        int veinRgb = 0xE0283C; // solar gold breathing through crimson
        LiquidFx.tint = (((int) ((p2 ? 200 + 55 * pulse : 120 + 70 * pulse) * Math.min(1f, grow * 1.5f))) << 24) | veinRgb;
        veins(ps, glow, model, piece(grow, 3, melting), piece(grow, 1, melting));
        // solar gold trim: the chada crown, cuff rings, pauldron edges, belt and knee guards
        LiquidFx.tint = (((int) (235 * Math.min(1f, grow * 1.5f))) << 24) | 0xFFC861;
        trim(ps, glow, model, grow, melting, time);
        LiquidFx.tint = 0xFFFFFFFF;
        // the armour sheds drops (more of them in Phase II, a flood when it melts)
        long lastDrip = LAST_DRIP.getOrDefault(id, 0L);
        int every = melting ? 1 : p2 ? 6 : 14;
        if (now - lastDrip >= every && grow > 0.5f) {
            LAST_DRIP.put(id, now);
            float a = player.getRandom().nextFloat() * Mth.TWO_PI;
            Vec3 at = player.position().add(Mth.cos(a) * 0.32, 0.5 + player.getRandom().nextFloat() * 0.9, Mth.sin(a) * 0.32);
            FxPhysics.drop(at, new Vec3(Mth.cos(a) * 0.02, 0, Mth.sin(a) * 0.02), 0.035f + 0.02f * player.getRandom().nextFloat(), 0, id);
        }
    }

    /** Growth of piece {@code order} (0..5) for an overall growth g: forming overshoots slightly, melting sags. */
    private static float piece(float g, int order, boolean melting) {
        float k = Mth.clamp((g * 1.5f - order * 0.1f) / 0.6f, 0f, 1f);
        if (melting) return k * k;
        return k < 1f ? LiquidFx.easeOutBack(k) : 1f;
    }

    private static Part part(PoseStack ps, ModelPart mp, VertexConsumer vc, int light, float grow, float time) {
        ps.pushPose();
        mp.translateAndRotate(ps);
        Matrix4f m = new Matrix4f(ps.last().pose());
        ps.popPose();
        float scale = new Vector3f(m.m00(), m.m01(), m.m02()).length();
        return new Part(m, scale, vc, light, grow, time);
    }

    private static float w(float time, float k) {
        return 0.18f * Mth.sin(time * 0.12f + k); // slow flowing ripple
    }

    private void legs(PoseStack ps, VertexConsumer vc, int light, PlayerModel<?> model, float g, float time) {
        if (g <= 0.01f) return;
        for (ModelPart leg : new ModelPart[]{model.rightLeg, model.leftLeg}) {
            Part p = part(ps, leg, vc, light, g, time);
            p.tube(new float[][]{{0, 5f, 0}, {0, 7.5f, 0}, {0, 10f, 0}, {0, 12.2f, 0}},
                    new float[]{2.75f + w(time, 1), 2.55f, 2.6f + w(time, 2), 2.8f});        // greave
            p.blob(0, 5.2f, -2.2f, 0, 1, 0, 1.9f);                                        // knee cap
            p.blob(0, 12f, -1.2f, 0, 0, -1, 2.2f);                                        // sabaton toe
        }
    }

    private void arms(PoseStack ps, VertexConsumer vc, int light, PlayerModel<?> model, float gGaunt, float gShoulder,
                      float time, boolean p2) {
        int side = -1;
        for (ModelPart arm : new ModelPart[]{model.rightArm, model.leftArm}) {
            float cx = side * 1f, out = side;
            if (gGaunt > 0.01f) {
                Part p = part(ps, arm, vc, light, gGaunt, time);
                p.tube(new float[][]{{cx, 5.2f, 0}, {cx, 7.4f, 0}, {cx, 9.4f, 0}, {cx, 10.7f, 0}},
                        new float[]{3.0f, 2.6f + w(time, 3), 2.7f, 2.45f});                 // gauntlet with a flared cuff
                p.blob(cx, 10.2f, -2.1f, 0, 0, -1, 1.5f);                                // knuckle plate
                if (p2) for (int k = 0; k < 2; k++) {                                    // Phase II: forearm blades
                    float y = 6.5f + k * 2.2f;
                    p.tube(new float[][]{{cx + out * 2.6f, y, 0}, {cx + out * 4.6f, y - 1.2f, 0.4f}}, new float[]{0.9f, 0.05f});
                }
            }
            if (gShoulder > 0.01f) {
                Part p = part(ps, arm, vc, light, gShoulder, time);
                p.blob(cx + out * 0.6f, -1.4f, 0, out, -0.35f, 0, 3.1f + w(time, 4));     // pauldron: a cap swept outward
                p.blob(cx + out * 1.2f, 1.2f, 0, out, -0.2f, 0, 2.5f);                    // and one lame below it
                p.tube(new float[][]{{cx + out * 2.4f, -3.3f, -2.6f}, {cx + out * 3.6f, -2.2f, 0}, {cx + out * 2.4f, -3.3f, 2.6f}},
                        new float[]{0.35f, 0.7f, 0.35f});                                // rolled edge
                if (p2) p.tube(new float[][]{{cx + out * 1.8f, -2.4f, 0}, {cx + out * 3.6f, -5.2f, 0.5f}, {cx + out * 4.4f, -7.4f, 1.6f}},
                        new float[]{1.3f, 0.6f, 0.03f});                                   // Phase II: shoulder horn
            }
            side = 1;
        }
    }

    private void torso(PoseStack ps, VertexConsumer vc, int light, PlayerModel<?> model, float gWaist, float gChest, float time) {
        if (gWaist > 0.01f) {
            Part p = part(ps, model.body, vc, light, gWaist, time);
            for (float y : new float[]{8.8f, 10.6f}) { // segmented waist bands
                int n = 16;
                float[][] pts = new float[n + 1][];
                float[] rad = new float[n + 1];
                for (int i = 0; i <= n; i++) {
                    float a = i * Mth.TWO_PI / n;
                    pts[i] = new float[]{4.5f * Mth.cos(a), y, 2.55f * Mth.sin(a)};
                    rad[i] = 0.75f + 0.12f * Mth.sin(a * 3 + time * 0.1f);
                }
                p.tube(pts, rad);
            }
        }
        if (gChest > 0.01f) {
            Part p = part(ps, model.body, vc, light, gChest, time);
            plate(p, -1, 0.95f, time);   // breastplate
            plate(p, 1, 0.6f, time);     // back plate
        }
    }

    /** A domed plate over the front (-1) or back (+1) of the torso, with a rolled rim. */
    private void plate(Part p, int face, float dome, float time) {
        int nx = 8, ny = 6;
        Vec3[][] pos = new Vec3[nx + 1][ny + 1];
        Vec3[][] nrm = new Vec3[nx + 1][ny + 1];
        float g = p.grow;
        for (int i = 0; i <= nx; i++) {
            for (int j = 0; j <= ny; j++) {
                float x = -4.4f + 8.8f * i / nx, y = 0.3f + 7.9f * j / ny;
                float fx = x / 4.7f, fy = (y - 3.6f) / 5.2f;
                float b = dome * g * (1 - fx * fx) * (1 - fy * fy) + 0.12f * Mth.sin(y * 1.3f - time * 0.15f) * g;
                float z = face * (2.2f + b);
                pos[i][j] = p.p(x, y, z);
                float dbx = dome * g * (-2 * fx / 4.7f) * (1 - fy * fy), dby = dome * g * (1 - fx * fx) * (-2 * fy / 5.2f);
                Vec3 local = new Vec3(-face * dbx * 1.0, -face * dby * 1.0, face).normalize();
                Vec3 a = p.p(x, y, z), bb = p.p(x + (float) local.x, y + (float) local.y, z + (float) local.z);
                nrm[i][j] = bb.subtract(a).normalize();
            }
        }
        for (int i = 0; i < nx; i++) {
            for (int j = 0; j < ny; j++) {
                LiquidFx.vertex(p.vc, ID, pos[i][j], nrm[i][j], 0.2f, 0f, p.light, 255);
                LiquidFx.vertex(p.vc, ID, pos[i + 1][j], nrm[i + 1][j], 0.8f, 0f, p.light, 255);
                LiquidFx.vertex(p.vc, ID, pos[i + 1][j + 1], nrm[i + 1][j + 1], 0.8f, 1f, p.light, 255);
                LiquidFx.vertex(p.vc, ID, pos[i][j + 1], nrm[i][j + 1], 0.2f, 1f, p.light, 255);
            }
        }
        // rolled rim: the liquid's thickness at the plate's edge
        int n = 2 * (nx + ny);
        Vec3[] rim = new Vec3[n + 1];
        float[] rr = new float[n + 1];
        int k = 0;
        for (int i = 0; i < nx; i++) rim[k++] = pos[i][0];
        for (int j = 0; j < ny; j++) rim[k++] = pos[nx][j];
        for (int i = nx; i > 0; i--) rim[k++] = pos[i][ny];
        for (int j = ny; j > 0; j--) rim[k++] = pos[0][j];
        rim[n] = rim[0];
        java.util.Arrays.fill(rr, p.r(0.55f) * g + 0.0005f);
        LiquidFx.tube(p.vc, ID, rim, rr, p.light, 255);
    }

    private void head(PoseStack ps, VertexConsumer vc, int light, PlayerModel<?> model, float g, float time, boolean p2) {
        if (g <= 0.01f) return;
        Part p = part(ps, model.head, vc, light, g, time);
        p.tube(new float[][]{{0, -8.4f, -3.6f}, {0, -9.6f, -0.5f}, {0, -9.2f, 2.6f}, {0, -7.2f, 4.9f}, {0, -4.8f, 5.6f}},
                new float[]{0.9f, 1.25f, 1.15f, 0.8f, 0.25f});                                   // swept crest
        if (p2) for (int s = -1; s <= 1; s += 2) {                                              // Phase II: horns
            p.tube(new float[][]{{s * 3.7f, -7.4f, -0.8f}, {s * 5.4f, -9.4f, 1.4f}, {s * 6.0f, -11.4f, 4.4f}},
                    new float[]{1.1f, 0.6f, 0.03f});
        }
    }

    /** Gold over the black iron: a tiered chada spire on the head, ringed cuffs, edged pauldrons, a belt with a boss, knee bosses. */
    private void trim(PoseStack ps, VertexConsumer glow, PlayerModel<?> model, float g, boolean melting, float time) {
        int L = LightTexture.FULL_BRIGHT;
        float gh = piece(g, 5, melting), ga = piece(g, 4, melting), gw = piece(g, 2, melting), gl = piece(g, 0, melting), gg = piece(g, 1, melting);
        if (gh > 0.05f) {
            Part p = part(ps, model.head, glow, L, gh, time);
            float[] ty = {-8.3f, -9.6f, -10.8f, -11.9f}, tr = {4.3f, 3.2f, 2.2f, 1.3f};
            for (int k = 0; k < ty.length; k++) ring(p, 0, ty[k], 0, tr[k], 0.45f - 0.07f * k);   // the stacked tiers of the chada
            p.tube(new float[][]{{0, -11.9f, 0}, {0, -14.2f, 0}, {0.25f, -16.4f, 0}}, new float[]{0.9f, 0.45f, 0.04f}); // the spire
            for (int s = -1; s <= 1; s += 2)                                                       // kranok ear-flames
                p.tube(new float[][]{{s * 4.2f, -6.5f, 0}, {s * 5.4f, -8.4f, 0.6f}, {s * 4.9f, -10.2f, 1.6f}}, new float[]{0.55f, 0.35f, 0.04f});
            ring(p, 0, -8.0f, 0, 4.6f, 0.5f);                                                       // the brow band
        }
        int side = -1;
        for (ModelPart arm : new ModelPart[]{model.rightArm, model.leftArm}) {
            float cx = side;
            if (gg > 0.05f) {
                Part p = part(ps, arm, glow, L, gg, time);
                ring(p, cx, 5.0f, 0, 3.1f, 0.4f);
                ring(p, cx, 10.4f, 0, 2.6f, 0.3f);
            }
            if (ga > 0.05f) {
                Part p = part(ps, arm, glow, L, ga, time);
                float out = side;
                p.tube(new float[][]{{cx + out * 2.6f, -3.6f, -2.8f}, {cx + out * 3.9f, -2.3f, 0}, {cx + out * 2.6f, -3.6f, 2.8f}},
                        new float[]{0.3f, 0.45f, 0.3f});
                p.tube(new float[][]{{cx + out * 3.6f, -2.6f, 0}, {cx + out * 4.6f, -4.0f, 0.3f}, {cx + out * 4.2f, -5.4f, 1.0f}},
                        new float[]{0.45f, 0.25f, 0.03f});                                          // a kranok flick off each pauldron
            }
            side = 1;
        }
        if (gw > 0.05f) {
            Part p = part(ps, model.body, glow, L, gw, time);
            int n = 16;
            float[][] pts = new float[n + 1][];
            float[] rad = new float[n + 1];
            for (int i = 0; i <= n; i++) {
                float a = i * Mth.TWO_PI / n;
                pts[i] = new float[]{4.7f * Mth.cos(a), 11.6f, 2.75f * Mth.sin(a)};
                rad[i] = 0.4f;
            }
            p.tube(pts, rad);
            p.blob(0, 11.4f, -2.9f, 0, 0, -1, 1.2f);                                                 // belt boss
        }
        if (gl > 0.05f) for (ModelPart leg : new ModelPart[]{model.rightLeg, model.leftLeg}) {
            Part p = part(ps, leg, glow, L, gl, time);
            p.blob(0, 5.2f, -2.6f, 0, 0, -1, 0.9f);
            ring(p, 0, 10.2f, 0, 2.8f, 0.3f);
        }
    }

    private static void ring(Part p, float cx, float y, float cz, float r, float w) {
        int n = 14;
        float[][] pts = new float[n + 1][];
        float[] rad = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float a = i * Mth.TWO_PI / n;
            pts[i] = new float[]{cx + r * Mth.cos(a), y, cz + r * Mth.sin(a)};
            rad[i] = w;
        }
        p.tube(pts, rad);
    }

    private void veins(PoseStack ps, VertexConsumer glow, PlayerModel<?> model, float gChest, float gGaunt) {
        if (gChest > 0.3f) {
            Part p = part(ps, model.body, glow, LightTexture.FULL_BRIGHT, gChest, 0);
            p.tube(new float[][]{{0, 0.8f, -3.3f}, {0.3f, 3f, -3.38f}, {-0.2f, 5.5f, -3.25f}, {0, 7.8f, -2.7f}},
                    new float[]{0.18f, 0.28f, 0.24f, 0.12f});
            p.tube(new float[][]{{0, 3f, -3.35f}, {-2.2f, 2.2f, -3.05f}, {-3.6f, 1f, -2.6f}}, new float[]{0.2f, 0.15f, 0.08f});
            p.tube(new float[][]{{0, 3f, -3.35f}, {2.2f, 2.2f, -3.05f}, {3.6f, 1f, -2.6f}}, new float[]{0.2f, 0.15f, 0.08f});
        }
        if (gGaunt > 0.3f) {
            int side = -1;
            for (ModelPart arm : new ModelPart[]{model.rightArm, model.leftArm}) {
                Part p = part(ps, arm, glow, LightTexture.FULL_BRIGHT, gGaunt, 0);
                float cx = side;
                p.tube(new float[][]{{cx, 5.6f, -3.05f}, {cx + 0.3f * side, 8f, -2.8f}, {cx, 10.2f, -2.6f}}, new float[]{0.12f, 0.2f, 0.1f});
                side = 1;
            }
        }
    }

    @EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
    public static final class Register {
        private Register() {}

        @SubscribeEvent
        public static void layers(EntityRenderersEvent.AddLayers e) {
            for (PlayerSkin.Model skin : e.getSkins()) {
                if (e.getSkin(skin) instanceof PlayerRenderer r) r.addLayer(new IronSkinLayer(r));
            }
        }
    }

    @SuppressWarnings("unused")
    private static Minecraft mc() {
        return Minecraft.getInstance();
    }
}
