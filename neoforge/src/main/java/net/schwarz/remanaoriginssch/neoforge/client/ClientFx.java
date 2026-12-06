package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.fx.Forms;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;

/** Client state for Kla's visuals: weapon forms, iron-skin phase, first-person weapon, weighted camera shake. */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class ClientFx {
    /** false = Anon and Phi Lak Son show no custom VFX (gameplay visuals such as hidden bodies stay). */
    public static final boolean ANON_LS_VFX = false;

    private static final Int2IntOpenHashMap FORMS = new Int2IntOpenHashMap();
    private static final Int2LongOpenHashMap FORM_START = new Int2LongOpenHashMap();
    private static final Int2IntOpenHashMap ULT = new Int2IntOpenHashMap();
    private static final Int2LongOpenHashMap ULT_CHANGED = new Int2LongOpenHashMap();
    private static final ItemStack[] STACKS = new ItemStack[5];
    // two shake channels: heavy = slow rumble that decays slowly, light = fast tiny buzz
    private static float rumble, buzz;
    private static float rumbleFreq = 4f, buzzFreq = 18f;

    private ClientFx() {}

    private static long now() {
        var level = Minecraft.getInstance().level;
        return level == null ? 0 : level.getGameTime();
    }

    public static void onForm(int entityId, int form) {
        if (form == Forms.NONE) FORMS.remove(entityId);
        else FORMS.put(entityId, form);
        FORM_START.put(entityId, now());
    }

    public static void onUlt(int entityId, int phase) {
        int prev = ULT.put(entityId, phase);
        if (prev != phase || !ULT_CHANGED.containsKey(entityId)) ULT_CHANGED.put(entityId, now()); // the 2s resync must not restart the forming
    }

    public static void onVfx(FxNet.Vfx v) {
        LiquidFx.spawn(v);
    }

    public static void onState(FxNet.State s) {
        KlaHud.onState(s);
    }

    public static void onCinematic(FxNet.Cinematic c) {
        Atmosphere.on(c);
    }

    public static void onShake(float strength, float freq) {
        if (freq < 9f) {
            rumble = Math.min(1f, rumble + strength);
            rumbleFreq = freq;
        } else {
            buzz = Math.min(1f, buzz + strength);
            buzzFreq = freq;
        }
    }

    /**
     * While a weapon is forming (6 ticks), three strands of glossy black mercury twist round the arm and fling outward
     * into the shape of the weapon, thinning as it hardens.
     */
    static void sheath(PoseStack ps, MultiBufferSource buf, int light, int id, float pt, Vec3 base, Vec3 axis, float len) {
        if (!FORM_START.containsKey(id)) return;
        float t = (now() - FORM_START.get(id) + pt) / 6f;
        if (t < 0f || t >= 1f) return;
        com.mojang.blaze3d.vertex.VertexConsumer vc = buf.getBuffer(net.minecraft.client.renderer.RenderType.entityTranslucent(LiquidFx.LIQUID));
        Vec3 a = axis.normalize(), u = Math.abs(a.y) < 0.9 ? a.cross(new Vec3(0, 1, 0)).normalize() : a.cross(new Vec3(1, 0, 0)).normalize(), w = a.cross(u);
        LiquidFx.shade = 2;
        for (int k = 0; k < 3; k++) {
            Vec3[] pts = new Vec3[14];
            float[] rad = new float[14];
            for (int i = 0; i < 14; i++) {
                float s = i / 13f, ang = k * Mth.TWO_PI / 3 + s * 5f + t * 7f;
                float r = 0.1f + 0.38f * s * Mth.sin(Mth.PI * Math.min(1f, t * 1.3f));
                pts[i] = base.add(a.scale(len * s * (0.4f + 0.6f * t))).add(u.scale(Mth.cos(ang) * r)).add(w.scale(Mth.sin(ang) * r));
                rad[i] = (0.055f * (1f - 0.5f * s) + 0.01f) * (1f - t * t);
            }
            LiquidFx.tube(vc, ps.last(), pts, rad, light, 255);
        }
        LiquidFx.shade = 0;
    }

    static int ultPhase(int entityId) {
        return ULT.get(entityId);
    }

    /** Ticks since this entity's Iron Body phase last changed. */
    static float ultAge(int entityId, float pt) {
        return ULT_CHANGED.containsKey(entityId) ? now() - ULT_CHANGED.get(entityId) + pt : 999f;
    }

    /** Weapon scale while it grows out of the liquid: 0 -> overshoot -> 1 over 6 ticks (ease-out-back). */
    static float growScale(int entityId, float partialTick) {
        if (!FORM_START.containsKey(entityId)) return 1f;
        float t = Math.min(1f, (now() - FORM_START.get(entityId) + partialTick) / 6f);
        float c1 = 1.70158f, c3 = c1 + 1f, u = t - 1f;
        return 1f + c3 * u * u * u + c1 * u * u;
    }

    /** While a weapon is forming it glows like freshly poured metal, then cools to normal lighting. */
    static int formLight(int entityId, int light, float partialTick) {
        if (!FORM_START.containsKey(entityId)) return light;
        float age = now() - FORM_START.get(entityId) + partialTick;
        return age < 5f ? LightTexture.FULL_BRIGHT : light;
    }

    static ItemStack formStack(int entityId) {
        int form = FORMS.get(entityId);
        if (form == Forms.NONE) return ItemStack.EMPTY;
        if (STACKS[form] == null) STACKS[form] = Forms.stack(form);
        return STACKS[form];
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        rumble = Math.max(0f, rumble - 0.035f);
        buzz = Math.max(0f, buzz - 0.12f);
        if (Minecraft.getInstance().level == null) {
            FORMS.clear();
            ULT.clear();
        }
    }

    /** Trauma shake (offset ~ trauma^2), smooth layered sines; heavy = low frequency and large, light = fast and tiny. */
    @SubscribeEvent
    public static void camera(ViewportEvent.ComputeCameraAngles e) {
        if (rumble <= 0f && buzz <= 0f) return;
        Minecraft mc = Minecraft.getInstance();
        float fx = mc.options.screenEffectScale().get().floatValue();
        double t = ((mc.player == null ? 0 : mc.player.tickCount) + e.getPartialTick()) / 20.0 * Mth.TWO_PI;
        float r = rumble * rumble * fx * 5f, b = buzz * buzz * fx * 1.4f;
        double wr = rumbleFreq, wb = buzzFreq;
        e.setYaw(e.getYaw() + (float) (r * (Math.sin(t * wr) + 0.4 * Math.sin(t * wr * 2.3 + 1.1))
                + b * Math.sin(t * wb + 0.7)));
        e.setPitch(e.getPitch() + (float) (r * 0.8 * (Math.sin(t * wr * 1.2 + 2.0) + 0.4 * Math.sin(t * wr * 2.9))
                + b * Math.sin(t * wb * 1.3 + 2.3)));
        e.setRoll(e.getRoll() + (float) (r * 0.9 * Math.sin(t * wr * 0.8 + 0.4)));
    }

    private static final net.minecraft.resources.ResourceLocation VEINS = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
            net.schwarz.remanaoriginssch.Remanaoriginssch.MOD_ID, "textures/misc/asura_veins.png");

    /**
     * Phase II, first person: the arm burns from inside, molten veins pulsing up it (drawn where the vanilla arm
     * sits, slightly proud of the skin, emissive), whether the hand is empty or holding Lek Lai.
     */
    @SuppressWarnings("unchecked")
    private static void asuraArm(RenderHandEvent e, Minecraft mc) {
        if (ultPhase(mc.player.getId()) != 2) return;
        if (!(mc.getEntityRenderDispatcher().getRenderer(mc.player) instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer pr)) return;
        var model = pr.getModel();
        PoseStack ps = e.getPoseStack();
        float sw = e.getSwingProgress(), sq = Mth.sqrt(sw);
        ps.pushPose();
        ps.translate(-0.3f * Mth.sin(sq * Mth.PI) + 0.64f, 0.4f * Mth.sin(sq * Mth.TWO_PI) - 0.6f + e.getEquipProgress() * -0.6f, -0.4f * Mth.sin(sw * Mth.PI) - 0.72f);
        ps.mulPose(Axis.YP.rotationDegrees(45f));
        ps.mulPose(Axis.YP.rotationDegrees(Mth.sin(sq * Mth.PI) * 70f));
        ps.mulPose(Axis.ZP.rotationDegrees(Mth.sin(sw * sw * Mth.PI) * -20f));
        ps.translate(-1f, 3.6f, 3.5f);
        ps.mulPose(Axis.ZP.rotationDegrees(120f));
        ps.mulPose(Axis.XP.rotationDegrees(200f));
        ps.mulPose(Axis.YP.rotationDegrees(-135f));
        ps.translate(5.6f, 0f, 0f);
        model.attackTime = 0f;
        model.crouching = false;
        model.swimAmount = 0f;
        model.setupAnim(mc.player, 0f, 0f, 0f, 0f, 0f);
        model.rightArm.xRot = 0f;
        float t = mc.player.tickCount + e.getPartialTick();
        float pulse = 0.55f + 0.45f * Mth.sin(t * 0.35f) * Mth.sin(t * 0.13f + 1f);
        int argb = ((int) (255 * Mth.clamp(0.45f + 0.55f * pulse, 0f, 1f)) << 24) | 0xFFFFFF;
        ps.pushPose();
        ps.translate(model.rightArm.x / 16f, model.rightArm.y / 16f, model.rightArm.z / 16f);
        ps.scale(1.06f, 1.02f, 1.06f); // just proud of the skin
        ps.translate(-model.rightArm.x / 16f, -model.rightArm.y / 16f, -model.rightArm.z / 16f);
        var vc = e.getMultiBufferSource().getBuffer(net.minecraft.client.renderer.RenderType.entityTranslucentEmissive(VEINS));
        model.rightArm.render(ps, vc, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, argb);
        model.rightSleeve.render(ps, vc, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, argb);
        ps.popPose();
        ps.popPose();
    }

    /** First person: replace the main-hand item with the current Lek Lai form (vanilla hand transforms). */
    @SubscribeEvent
    public static void hand(RenderHandEvent e) {
        Minecraft mc = Minecraft.getInstance();
        if (e.getHand() != InteractionHand.MAIN_HAND || mc.player == null) return;
        if (net.schwarz.remanaoriginssch.neoforge.logic.Fx.EXTRA_VFX) asuraArm(e, mc);
        ItemStack stack = formStack(mc.player.getId());
        PoseStack ps = e.getPoseStack();
        if (stack.isEmpty()) { // weapon dissolving: liquid only, keep the vanilla hand
            ps.pushPose();
            ps.translate(0.56f, -0.52f, -0.72f);
            LiquidFx.renderInHand(ps, e.getMultiBufferSource(), e.getPackedLight(), mc.player.getId());
            ps.popPose();
            return;
        }
        e.setCanceled(true);

        ps.pushPose();
        float sw = e.getSwingProgress();
        float sq = Mth.sqrt(sw);
        ps.translate(-0.4f * Mth.sin(sq * Mth.PI), 0.2f * Mth.sin(sq * Mth.PI * 2), -0.2f * Mth.sin(sw * Mth.PI));
        ps.translate(0.56f, -0.52f + e.getEquipProgress() * -0.6f, -0.72f);
        ps.mulPose(Axis.YP.rotationDegrees(45f + Mth.sin(sw * sw * Mth.PI) * -20f));
        ps.mulPose(Axis.ZP.rotationDegrees(Mth.sin(sq * Mth.PI) * -20f));
        ps.mulPose(Axis.XP.rotationDegrees(Mth.sin(sq * Mth.PI) * -80f));
        ps.mulPose(Axis.YP.rotationDegrees(-45f));
        LiquidFx.renderInHand(ps, e.getMultiBufferSource(), e.getPackedLight(), mc.player.getId());
        sheath(ps, e.getMultiBufferSource(), e.getPackedLight(), mc.player.getId(), e.getPartialTick(), new Vec3(0, 0.05, 0), new Vec3(0, 0.75, -0.66), 0.9f);
        float g = growScale(mc.player.getId(), e.getPartialTick());
        ps.scale(g, g, g);
        mc.getEntityRenderDispatcher().getItemInHandRenderer().renderItem(mc.player, stack,
                ItemDisplayContext.FIRST_PERSON_RIGHT_HAND, false, ps, e.getMultiBufferSource(),
                formLight(mc.player.getId(), e.getPackedLight(), e.getPartialTick()));
        ps.popPose();
    }
}
