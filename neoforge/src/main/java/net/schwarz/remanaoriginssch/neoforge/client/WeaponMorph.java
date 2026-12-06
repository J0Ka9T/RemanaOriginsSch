package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.item.LekLaiWeapon;
import net.schwarz.remanaoriginssch.neoforge.item.ModItems;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Weapon shift as living metal. When the held Lek Lai changes form, the real held model is driven through a morph:
 * the old weapon melts down into the grip under a mercury sheath (it collapses into a bulb in the fist), then liquid
 * extrudes along the new weapon's shape and the solid weapon hardens out of it from the grip, a crimson seam running
 * up to the tip as it sets. Works wherever the item is held (first and third person) because it hooks the item
 * model itself; the liquid is drawn in the item's own space with the mercury shading.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class WeaponMorph {
    static final int TICKS = 14;
    private static final float MELT = 0.35f; // share of the morph spent melting the old weapon

    private record Morph(int from, int to, long start, int ticks) {}

    private static final Int2IntOpenHashMap LAST = new Int2IntOpenHashMap();
    private static final Int2ObjectOpenHashMap<Morph> ACTIVE = new Int2ObjectOpenHashMap<>();

    /** Per form (LekLaiWeapon index): grip, liquid path through the weapon (model px), grip position on it, radius px. */
    private record Shape(Vector3f grip, Vector3f[] path, float gripAt, float radius, boolean uniform) {}

    private static final Shape[] SHAPES = {
            new Shape(new Vector3f(8.5f, -3.75f, 8f), pts(0, 2, 8, 17, 2, 8), 0.5f, 3.4f, true),               // fist
            new Shape(new Vector3f(8f, -6f, 8f), pts(8, -14, 8, 8, 30, 8), 0.18f, 2.8f, false),                 // sword
            new Shape(new Vector3f(2f, -6.5f, 8f), pts(2, -15, 8, 2, 23, 8, 10, 29, 8, 26, 28, 8), 0.13f, 2f, false), // scythe
            new Shape(new Vector3f(8f, 8f, 8f), pts(8, -15.5f, 8, 8, 31.5f, 8), 0.5f, 2.2f, false),              // staff
    };

    private WeaponMorph() {}

    private static Vector3f[] pts(float... v) {
        Vector3f[] out = new Vector3f[v.length / 3];
        for (int i = 0; i < out.length; i++) out[i] = new Vector3f(v[i * 3], v[i * 3 + 1], v[i * 3 + 2]);
        return out;
    }

    private static int heldForm(Player p) {
        ItemStack s = p.getMainHandItem();
        return s.getItem() instanceof LekLaiWeapon ? LekLaiWeapon.form(s) : -1;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            LAST.clear();
            ACTIVE.clear();
            return;
        }
        long now = mc.level.getGameTime();
        ACTIVE.int2ObjectEntrySet().removeIf(en -> now - en.getValue().start > en.getValue().ticks + 1);
        for (Player p : mc.level.players()) {
            int id = p.getId();
            int f = heldForm(p);
            int last = LAST.containsKey(id) ? LAST.get(id) : f;
            LAST.put(id, f);
            if (f == last || f < 0) continue;
            ACTIVE.put(id, new Morph(last, f, now, ClientFx.ultPhase(id) > 0 ? 8 : TICKS)); // Iron Body: the metal answers faster
            Vec3 hand = LiquidFx.handOf(p, 1f);
            FxPhysics.splashDrops(hand, new Vec3(0, -0.2, 0), 5, 0.12f, 1f, 0.035f, id, 2); // drips off the reshaping metal
            mc.level.playLocalSound(hand.x, hand.y, hand.z, net.minecraft.sounds.SoundEvents.HONEY_BLOCK_SLIDE,
                    net.minecraft.sounds.SoundSource.PLAYERS, 0.5f, 0.6f, false);
        }
    }

    /** Morph progress 0..1 for this entity, or -1 when not morphing. */
    private static float progress(int id, float pt) {
        Morph m = ACTIVE.get(id);
        ClientLevel level = Minecraft.getInstance().level;
        if (m == null || level == null) return -1f;
        float t = (level.getGameTime() - m.start + pt) / m.ticks;
        return t >= 1f ? -1f : Math.max(0f, t);
    }

    // ------------------------------------------------------------------ model hook
    @EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Models {
        private Models() {}

        @SubscribeEvent
        public static void wrap(ModelEvent.ModifyBakingResult e) {
            ModelResourceLocation key = ModelResourceLocation.inventory(ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "lek_lai"));
            BakedModel base = e.getModels().get(key);
            if (base != null) e.getModels().put(key, new Root(base));
        }
    }

    /** The Lek Lai model: resolves the form as usual, then wraps it with the morph of whoever holds it. */
    private static final class Root extends BakedModelWrapper<BakedModel> {
        private final ItemOverrides overrides;

        Root(BakedModel base) {
            super(base);
            ItemOverrides inner = base.getOverrides();
            this.overrides = new ItemOverrides() {
                @Override
                public BakedModel resolve(BakedModel model, ItemStack stack, ClientLevel level, LivingEntity entity, int seed) {
                    float t = entity == null ? -1f : progress(entity.getId(), Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
                    if (t < 0f) {
                        BakedModel far = FarModels.isFar(entity) ? FarModels.far(LekLaiWeapon.form(stack)) : null;
                        return MeshVbo.wrap(far != null ? far : inner.resolve(model, stack, level, entity, seed));
                    }
                    Morph m = ACTIVE.get(entity.getId());
                    boolean melting = t < MELT && m.from >= 0;
                    int form = melting ? m.from : m.to;
                    ItemStack shown = stack;
                    if (form != LekLaiWeapon.form(stack)) {
                        shown = stack.copy();
                        shown.set(ModItems.FORM.get(), form);
                    }
                    BakedModel r = inner.resolve(model, shown, level, entity, seed);
                    if (r == null) r = model;
                    r = MeshVbo.wrap(r);
                    int light = level == null ? LightTexture.FULL_BRIGHT : LevelRenderer.getLightColor(level, entity.blockPosition().above());
                    return new Morphing(r, form, melting, melting ? t / MELT : m.from < 0 ? t : (t - MELT) / (1f - MELT), light);
                }
            };
        }

        @Override
        public ItemOverrides getOverrides() {
            return overrides;
        }
    }

    /** One frame of the morph: scales the solid weapon about its grip and draws the liquid in item space. */
    private static final class Morphing extends BakedModelWrapper<BakedModel> {
        private final int form, light;
        private final boolean melting;
        private final float u;

        Morphing(BakedModel model, int form, boolean melting, float u, int light) {
            super(model);
            this.form = form;
            this.melting = melting;
            this.u = Mth.clamp(u, 0f, 1f);
            this.light = light;
        }

        @Override
        public BakedModel applyTransform(ItemDisplayContext ctx, PoseStack ps, boolean leftHand) {
            BakedModel r = super.applyTransform(ctx, ps, leftHand);
            Shape sh = SHAPES[Mth.clamp(form, 0, SHAPES.length - 1)];
            float solidY, solidXZ, front, sheath;
            if (melting) { // the weapon sinks into the grip, its metal running down under the sheath
                float k = u * u;
                solidY = 1f - k;
                solidXZ = 1f - 0.45f * u;
                front = 1f - k;
                sheath = 0.35f + 0.65f * Mth.sin(Mth.PI * Math.min(1f, u * 1.2f));
            } else { // liquid shoots out along the shape first; the solid hardens behind it; the sheath peels away
                front = Math.min(1f, u * 1.8f);
                solidY = Mth.clamp((u - 0.18f) / 0.6f, 0f, 1f);
                solidY = solidY < 1f ? LiquidFx.easeOutBack(solidY) : 1f;
                solidXZ = 0.6f + 0.4f * Mth.clamp((u - 0.3f) / 0.5f, 0f, 1f);
                sheath = 1f - Mth.clamp((u - 0.5f) / 0.5f, 0f, 1f);
            }
            boolean hand = ctx.firstPerson() || ctx == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
            if (hand) drawLiquid(ps.last(), sh, front, sheath, melting ? 0f : u);
            float gx = sh.grip.x / 16f - 0.5f, gy = sh.grip.y / 16f - 0.5f, gz = sh.grip.z / 16f - 0.5f;
            ps.translate(gx, gy, gz);
            if (sh.uniform) {
                float s = Math.max(0.001f, Math.min(solidY, solidXZ));
                ps.scale(s, s, s);
            } else {
                ps.scale(Math.max(0.001f, solidXZ), Math.max(0.001f, solidY), Math.max(0.001f, solidXZ));
            }
            ps.translate(-gx, -gy, -gz);
            return r;
        }

        /** Mercury along the weapon's path (item space), plus the crimson seam that runs up it as it sets. */
        private void drawLiquid(PoseStack.Pose pose, Shape sh, float front, float sheath, float seam) {
            var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
            Vector3f[] path = sh.path;
            float[] acc = new float[path.length];
            for (int i = 1; i < path.length; i++) acc[i] = acc[i - 1] + path[i].distance(path[i - 1]);
            float total = acc[path.length - 1];
            float g = sh.gripAt;
            float lo = g - front * g, hi = g + front * (1f - g);
            int n = 22;
            Vec3[] pts = new Vec3[n + 1];
            float[] rad = new float[n + 1];
            float time = (Minecraft.getInstance().level.getGameTime() % 1000) + Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
            for (int i = 0; i <= n; i++) {
                float s = lo + (hi - lo) * i / n;
                Vector3f p = along(path, acc, s * total);
                pts[i] = view(pose, p);
                float edge = Math.min(1f, Math.min(s - lo, hi - s) / Math.max(0.02f, (hi - lo) * 0.12f)); // rounded ends
                float wobble = 1f + 0.22f * Mth.sin(s * 23f - time * 1.7f);
                rad[i] = sh.radius / 16f * sheath * wobble * (0.35f + 0.65f * Mth.sqrt(Math.max(0f, edge))) * scaleOf(pose) + 0.001f;
            }
            PoseStack.Pose id = new PoseStack().last();
            VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucent(LiquidFx.LIQUID));
            int old = LiquidFx.shade;
            LiquidFx.shade = 2;
            if (sheath > 0.02f) LiquidFx.tube(vc, id, pts, rad, light, 255);
            if (seam > 0f && front < 1f) { // heavy bead leading the liquid as it races out along the shape
                Vec3 head = pts[n], dir = pts[n].subtract(pts[n - 1]);
                LiquidFx.blob(vc, id, head, dir.lengthSqr() < 1e-8 ? new Vec3(0, 1, 0) : dir.normalize(),
                        sh.radius / 16f * 1.5f * scaleOf(pose), light, 255);
            }
            // the bulb of metal in the fist: swells while the old weapon drains into it, shrinks as the new one forms
            Vec3 grip = view(pose, sh.grip);
            float bulb = sh.radius / 16f * 1.6f * sheath * scaleOf(pose);
            LiquidFx.blob(vc, id, grip, new Vec3(0, 1, 0), bulb, light, 255);
            LiquidFx.shade = old;
            if (seam > 0.55f && seam < 1f) { // crimson seam travels from the grip to the tip as the weapon sets
                float k = (seam - 0.55f) / 0.45f;
                float a = g + (1f - g) * Math.max(0f, k - 0.2f), b = g + (1f - g) * k;
                Vec3[] sp = {view(pose, along(path, acc, a * total)), view(pose, along(path, acc, (a + b) / 2 * total)),
                        view(pose, along(path, acc, b * total))};
                float r0 = 0.6f / 16f * scaleOf(pose);
                VertexConsumer glow = buffers.getBuffer(RenderType.entityTranslucentEmissive(LiquidFx.MOLTEN));
                LiquidFx.tint = (220 << 24) | FxPhysics.CRIMSON;
                LiquidFx.tube(glow, id, sp, new float[]{r0 * 0.4f, r0, r0 * 0.4f}, LightTexture.FULL_BRIGHT, 255);
                LiquidFx.tint = 0xFFFFFFFF;
            }
        }
    }

    private static Vector3f along(Vector3f[] path, float[] acc, float d) {
        for (int i = 1; i < path.length; i++) {
            if (d <= acc[i] || i == path.length - 1) {
                float seg = Math.max(1e-4f, acc[i] - acc[i - 1]);
                float k = Mth.clamp((d - acc[i - 1]) / seg, 0f, 1f);
                return new Vector3f(path[i - 1]).lerp(path[i], k);
            }
        }
        return new Vector3f(path[0]);
    }

    /** Model px -> view space (the item renderer draws the model offset by -0.5 after this pose). */
    private static Vec3 view(PoseStack.Pose pose, Vector3f px) {
        Vector3f v = new Vector3f(px.x / 16f - 0.5f, px.y / 16f - 0.5f, px.z / 16f - 0.5f);
        pose.pose().transformPosition(v);
        return new Vec3(v.x, v.y, v.z);
    }

    /** How much the pose scales lengths (display scale x hand transforms). */
    private static float scaleOf(PoseStack.Pose pose) {
        Matrix4f m = pose.pose();
        return new Vector3f(m.m00(), m.m01(), m.m02()).length();
    }
}
