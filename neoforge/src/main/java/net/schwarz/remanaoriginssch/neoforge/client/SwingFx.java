package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.fx.Forms;
import net.schwarz.remanaoriginssch.neoforge.item.LekLaiWeapon;

/**
 * Every swing with Lek Lai lashes living mercury out of the weapon. Four forms x four variants, chained in
 * order like a combo (so consecutive swings never repeat). The moving tip sheds real droplets (FxPhysics) that
 * fall, splat on the blocks and crawl back to Kla; ground hits throw chunks of the block.
 * Fist: jab / uppercut / double jab / hook.
 * Sword: diagonal crescent / reverse crescent / overhead crescent / piercing thrust.
 * Scythe: wide reap / rising reap / full spin / reverse reap.
 * Staff: ground slam / long sweep / poke / overhead twirl.
 * No tendrils: every strike is a blade or smear of metal, shock rings and thrown drops.
 * Client-only visuals: swing state and held item are synced, so everyone sees everyone's lashes.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class SwingFx {
    private static final int SEG = 16;
    private static final int[] DURATION = {0, 9, 10, 12, 13};

    private static final class Lash {
        final int entityId, form, variant, seed;
        final boolean mirror;
        final long start;
        Vec3 tip, prevTip;   // the fastest-moving point this frame / last tick (droplets are thrown from it)
        boolean landed;      // ground-hit debris already thrown
        int bursts;          // drop sprays already thrown (bit per slot)
        int scars;           // cuts burned into the terrain by this lash
        Trail trail;         // the ribbon of light its blade leaves

        Lash(int entityId, int form, int variant, boolean mirror, long start, int seed) {
            this.entityId = entityId;
            this.form = form;
            this.variant = variant;
            this.mirror = mirror;
            this.start = start;
            this.seed = seed;
        }
    }

    private static final List<Lash> LASHES = new ArrayList<>();

    /** Where a blade has been: hilt and tip, sampled every frame (outlives its lash so the ribbon can fade out). */
    private static final class Trail {
        final List<double[]> pts = new ArrayList<>(); // {time, hilt xyz, tip xyz}
        final boolean firstPerson;

        Trail(boolean firstPerson) {
            this.firstPerson = firstPerson;
        }
    }

    private static final List<Trail> TRAILS = new ArrayList<>();
    private static final float TRAIL_LIFE = 5f;
    private static final List<Vec3[]> EDGES = new ArrayList<>(); // blade edges this frame, for the crimson rim
    private static final Int2IntOpenHashMap LAST_SWING = new Int2IntOpenHashMap();
    private static final Int2IntOpenHashMap CHAIN = new Int2IntOpenHashMap();
    private static Lash cur;

    private SwingFx() {}

    static int formOf(Player pl) {
        ItemStack combo = ClientFx.formStack(pl.getId());
        if (!combo.isEmpty()) {
            for (int f = 1; f <= 4; f++) if (Forms.stack(f).getItem() == combo.getItem()) return f;
        }
        ItemStack held = pl.getMainHandItem();
        return held.getItem() instanceof LekLaiWeapon ? LekLaiWeapon.form(held) + 1 : 0;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            LASHES.clear();
            return;
        }
        long now = mc.level.getGameTime();
        LASHES.removeIf(l -> now - l.start > DURATION[l.form] + 1);
        for (Lash l : LASHES) { // the moving metal sheds drops: speed decides how many and how far they fly
            float t = (now - l.start) / (float) DURATION[l.form];
            if (l.tip != null && l.prevTip != null && t > 0.08f && t < 0.8f) {
                Vec3 v = l.tip.subtract(l.prevTip);
                double sp = v.length();
                if (sp > 0.1 && sp < 4) {
                    int n = sp > 0.6 ? 3 : 2;
                    for (int k = 0; k < n; k++) {
                        Vec3 r = FxPhysics.randDir();
                        FxPhysics.drop(l.tip.add(r.scale(0.12)), v.scale(0.32).add(r.scale(0.05)).add(0, 0.05, 0),
                                0.03f + 0.03f * LiquidFx.rnd(l.seed, k + (int) (t * 50)), 0, l.entityId);
                    }
                }
            }
            l.prevTip = l.tip;
        }
        for (Player pl : mc.level.players()) {
            int id = pl.getId();
            int last = LAST_SWING.getOrDefault(id, -1);
            boolean started = pl.swinging && (last < 0 || pl.swingTime < last);
            LAST_SWING.put(id, pl.swinging ? pl.swingTime : -1);
            if (!started) continue;
            int form = formOf(pl);
            if (form == 0 || LASHES.size() > 48) continue;
            int chain = CHAIN.get(id);
            CHAIN.put(id, chain + 1);
            int seed = (int) now * 7 + id;
            LASHES.add(new Lash(id, form, chain & 3, LiquidFx.rnd(seed, 1) < 0.5f, now, seed));
            smear(pl, form, chain & 3);
            LiquidAura.agitate(id, 0.75f);
        }
    }

    /**
     * The crescent smear of a plain swing (the old skill slash, now on every attack): one solid arc round the chest in a
     * plane tilted per combo step. form 1 fist (thrust), 2 sword, 3 scythe, 4 staff.
     */
    private static void smear(Player pl, int form, int variant) {
        Minecraft mc = Minecraft.getInstance();
        boolean fp = pl == mc.player && mc.options.getCameraType().isFirstPerson();
        float k = fp ? 0.55f : 1f; // your own first-person slash: lighter and thinner, the target stays in view
        // aimed: the swing plane follows the look, pitch included, so the cut goes where you look
        Vec3 look = pl.getViewVector(1f);
        Vec3 right = look.cross(new Vec3(0, 1, 0));
        right = right.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : right.normalize();
        Vec3 up = right.cross(look).normalize();
        Vec3 shoulder = pl.getEyePosition(1f).add(up.scale(-0.32)).add(right.scale(fp ? 0.05 : 0.18));
        whoosh(pl, form, shoulder);
        if (form == 1) { // a punch: a short straight streak off the fist, alternating hands
            Vec3 a = shoulder.add(look.scale(0.45)).add(right.scale((variant & 1) == 0 ? 0.12 : -0.3));
            SmearFx.thrust(a, a.add(look.scale(1.9)), 0.28f * k, 1, 4, FxPhysics.CRIMSON, k);
            return;
        }
        if (form == 2 && variant == 3) { // the sword's thrust
            SmearFx.thrust(shoulder.add(look.scale(0.5)), shoulder.add(look.scale(3.0)), 0.36f * k, 1, 5, FxPhysics.CRIMSON, k);
            return;
        }
        // tilt of the swing plane round the look axis: + rises to the left; never 1.57 (edge-on from behind)
        float[][] tilt = {{}, {}, {-0.6f, 0.7f, 1.1f, 0f}, {-0.2f, 0.75f, 0.05f, -0.5f}, {1.1f, -0.15f, 0.4f, -0.7f}};
        float[] reach = {0, 0, 2.2f, 2.8f, 2.6f};   // about the weapon's real reach from the shoulder
        float[] half = {0, 0, 1.15f, 1.5f, 1.25f};
        float[] width = {0, 0, 0.42f, 0.5f, 0.36f}; // band as a fraction of the reach: scythe widest, staff a narrow rod
        float tl = tilt[form][variant % tilt[form].length];
        Vec3 s = right.scale(Mth.cos(tl)).add(up.scale(Mth.sin(tl)));
        boolean spin = form == 3 && variant == 2;
        float h = spin ? 3.1f : half[form];
        boolean back = (variant & 1) == 1; // every other step sweeps the other way
        Vec3 c = spin ? pl.position().add(0, pl.getBbHeight() * 0.55, 0) : shoulder.add(look.scale(fp ? 0.35 : 0.1));
        Vec3 flat = new Vec3(look.x, 0, look.z).lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : new Vec3(look.x, 0, look.z).normalize();
        SmearFx.arc(c, spin ? flat : look, spin ? flat.cross(new Vec3(0, 1, 0)) : s, // the spin stays level
                reach[form], width[form] * (fp ? 0.75f : 1f), back ? h : -h, back ? -h : h, 1, spin ? 7 : 5, FxPhysics.CRIMSON, k);
    }

    /** The air cut by the swing: a sweep pitched by the weapon (fist light, scythe and staff deep). */
    private static void whoosh(Player pl, int form, Vec3 at) {
        Minecraft mc = Minecraft.getInstance();
        float[] pitch = {1f, 1.75f, 1.3f, 0.95f, 0.78f};
        float vol = form == 1 ? 0.3f : 0.5f;
        mc.level.playLocalSound(at.x, at.y, at.z, net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_SWEEP, net.minecraft.sounds.SoundSource.PLAYERS,
                vol, pitch[form] + (mc.level.random.nextFloat() - 0.5f) * 0.16f, false);
    }

    /**
     * The slash connects: a thin crimson cut drawn across the one struck, along the line of the swing (everyone sees it;
     * called from FxPhysics.hits).
     */
    static void onHit(Player att, net.minecraft.world.entity.LivingEntity hurt, Vec3 wound, Vec3 dir) {
        int form = formOf(att);
        if (form < 2) return;
        Vec3 side = dir.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : side.normalize();
        float lean = (CHAIN.get(att.getId()) & 1) == 0 ? 0.45f : -0.45f; // the cut leans with the swing that made it
        float half = hurt.getBbWidth() * 0.75f + 0.25f;
        // drawn on the viewer's side of the body along the camera ray (same spot on screen), or the body and its
        // reaching arms hide it; each client sees its own cut
        Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Vec3 toCam = cam.subtract(wound);
        Vec3 mid = toCam.lengthSqr() < 1e-4 ? wound : wound.add(toCam.normalize().scale(Math.min(hurt.getBbWidth() * 0.5 + 0.8, toCam.length() * 0.45)));
        Vec3 a = mid.add(side.scale(-half)).add(0, lean * half, 0);
        Vec3 b = mid.add(side.scale(half)).add(0, -lean * half, 0);
        SmearFx.thrust(a, b, form == 4 ? 0.18f : 0.13f, 0, 5, FxPhysics.CRIMSON);
    }

    private static float easeOut(float t) {
        return 1f - (1f - t) * (1f - t) * (1f - t);
    }

    // ------------------------------------------------------------------ frame
    static void drawLiquid(VertexConsumer vc, PoseStack.Pose pose, Minecraft mc, float pt) {
        EDGES.clear();
        if (LASHES.isEmpty()) return;
        long now = mc.level.getGameTime();
        for (Lash l : LASHES) {
            if (!(mc.level.getEntity(l.entityId) instanceof Player pl)) continue;
            float t = (now - l.start + pt) / DURATION[l.form];
            if (t < 0f || t > 1f) continue;
            boolean firstPerson = pl == mc.player && mc.options.getCameraType().isFirstPerson();
            Vec3 look = pl.getViewVector(pt);
            Vec3 right = look.cross(new Vec3(0, 1, 0));
            right = right.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : right.normalize();
            if (l.mirror) right = right.scale(-1);
            Vec3 up = right.cross(look).normalize();
            if (l.mirror) up = up.scale(-1);
            Vec3 hand = firstPerson
                    ? pl.getEyePosition(pt).add(look.scale(0.55)).add(right.scale(l.mirror ? -0.32 : 0.32)).add(up.scale(-0.28))
                    : LiquidFx.handOf(pl, pt);
            Vec3 flat = look.multiply(1, 0, 1).normalize();
            Frame f = new Frame(vc, pose, hand, look, right, up, flat, t, l.seed,
                    LevelRenderer.getLightColor(mc.level, BlockPos.containing(hand)));
            cur = l;
            switch (l.form * 4 + l.variant) {
                case 4 -> jab(f);
                case 5 -> uppercut(f, mc);
                case 6 -> doubleJab(f);
                case 7 -> hook(f);
                case 8 -> crescent(f, rotate(f.right, f.up, -0.6f), 2.0f, 1.3f, 2.4f, 0.5f, 0.6f);   // diagonal
                case 9 -> crescent(f, rotate(f.right, f.up, 0.7f), 2.0f, 1.3f, 2.4f, 0.5f, 0.6f);    // reverse
                case 10 -> crescent(f, f.up, 1.9f, 1.2f, 2.2f, 0.52f, 0.55f);                       // overhead
                case 11 -> stab(f);
                case 12 -> crescent(f, rotate(f.right, f.up, -0.2f), 3.0f, 1.7f, 3.0f, 0.62f, 0.78f); // wide reap
                case 13 -> crescent(f, rotate(f.right, f.up, 0.75f), 2.8f, 1.6f, 2.8f, 0.58f, 0.65f); // rising
                case 14 -> spin(f);
                case 15 -> crescent(f, rotate(f.right, f.up, -2.5f), 2.9f, 1.7f, 2.9f, 0.6f, 0.7f);  // reverse reap
                case 16 -> slam(f, mc);
                case 17 -> crescent(f, rotate(f.right, f.up, -0.15f), 3.3f, 1.8f, 3.0f, 0.8f, 0.8f); // long sweep
                case 18 -> poke(f);
                default -> twirl(f);
            }
            if (l.tip != null) {
                if (l.trail == null) TRAILS.add(l.trail = new Trail(firstPerson));
                double time = now + pt;
                List<double[]> ps = l.trail.pts;
                if (ps.isEmpty() || time - ps.get(ps.size() - 1)[0] > 0.05) {
                    if (!ps.isEmpty() && l.scars < 2) { // the blade bites the terrain: a molten cut (or a splash, in water)
                        double[] q = ps.get(ps.size() - 1);
                        Vec3 from = new Vec3(q[4], q[5], q[6]);
                        if (from.distanceToSqr(l.tip) > 1e-4 && from.distanceToSqr(l.tip) < 9) {
                            var hit = mc.level.clip(new net.minecraft.world.level.ClipContext(from, l.tip, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                                    net.minecraft.world.level.ClipContext.Fluid.ANY, net.minecraft.world.phys.shapes.CollisionContext.empty()));
                            if (hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
                                l.scars++;
                                Vec3 nrm = Vec3.atLowerCornerOf(hit.getDirection().getNormal());
                                if (mc.level.getFluidState(hit.getBlockPos()).is(net.minecraft.tags.FluidTags.WATER)) GroundWave.splash(mc.level, hit.getLocation(), 1.2f);
                                else DecalFx.addSlashScar(hit.getLocation(), nrm, l.tip.subtract(from), 1.4f, 0.09f);
                            }
                        }
                    }
                    if (!ps.isEmpty() && mc.level.random.nextFloat() < 0.12f) // a letter of script shed off the edge as it cuts
                        ArkomFx.mote(ArkomFx.M_GLYPH, l.tip, new Vec3(0, 0.03, 0), 0.18f, 22, mc.level.random.nextBoolean() ? ArkomFx.GOLD : ArkomFx.EMBER, mc.level.random.nextInt());
                    if (!ps.isEmpty() && mc.level.random.nextFloat() < 0.35f) { // sparks flung off the cutting edge, along the swing
                        double[] q = ps.get(ps.size() - 1);
                        Vec3 sw = l.tip.subtract(q[4], q[5], q[6]);
                        if (sw.lengthSqr() > 0.01) FxPhysics.spark(l.tip, sw.normalize().scale(0.25).add(FxPhysics.randDir().scale(0.08)), 0);
                    }
                    ps.add(new double[]{time, hand.x, hand.y, hand.z, l.tip.x, l.tip.y, l.tip.z});
                }
            }
            cur = null;
        }
    }

    private record Frame(VertexConsumer vc, PoseStack.Pose pose, Vec3 hand, Vec3 look, Vec3 right, Vec3 up, Vec3 flat,
                         float t, int seed, int light) {}

    private static Vec3 rotate(Vec3 a, Vec3 b, float ang) {
        return a.scale(Mth.cos(ang)).add(b.scale(Mth.sin(ang)));
    }

    private static void tipAt(Vec3 p) {
        if (cur != null) cur.tip = p;
    }

    /** Ground under a point a few blocks ahead (or a guess when there is none). */
    private static Vec3 groundAhead(Frame f, Minecraft mc, double dist) {
        Vec3 spot = f.hand.add(f.flat.scale(dist));
        double g = LiquidAura.groundAt(mc.level, spot.x, spot.z, f.hand.y - 1.2);
        return new Vec3(spot.x, Double.isNaN(g) ? f.hand.y - 1.4 : g, spot.z);
    }

    /** Once per lash: chunks of the block, a ring of drops and pooled light where the metal strikes the ground. */
    private static void groundHit(Frame f, Vec3 at, float power) {
        if (cur == null || cur.landed) return;
        cur.landed = true;
        if (power >= 1.2f) GroundWave.add(at, 3.5f, 0.3f, 6, 0);
        FxPhysics.debris(at, (int) (4 + 4 * power), 0.8f + 0.4f * power, 0);
        FxPhysics.splashDrops(at.add(0, 0.1, 0), Vec3.ZERO, (int) (6 + 6 * power), 0.22f * power, 1f, 0.045f, cur.entityId, 0);
        FxPhysics.light(at, 1.2f * power + 0.4f, 0.32f, 14, 0);
        FxPhysics.glow(at.add(0, 0.2, 0), 0.8f * power, 0.35f, 6, FxPhysics.CRIMSON, 0);
        DecalFx.addSlashScar(at, new Vec3(0, 1, 0), f.flat, 1f + 0.6f * power, 0.08f + 0.04f * power); // the iron burns its mark into the ground
        FxPhysics.darkLight(at.add(0, 0.5, 0), 5f + 2f * power, 0xFF7A1E, 14);
    }

    /**
     * Thick liquid blade swept across the front of the body along {@code sweep} (a direction across the view): a
     * mirror-black crescent with real volume (two faces, a rounded cutting edge and a heavy back edge), tapering at
     * both ends. The arc wraps forward by {@code wrap} (0 = flat across the view, 1 = round the body), so it faces
     * the camera from behind and in first person instead of being seen edge-on.
     */
    private static void crescent(Frame f, Vec3 sweep, float radius, float half, float span, float width, float wrap) {
        Vec3 side = sweep.normalize();
        Vec3 bulge = side.cross(f.look);
        bulge = bulge.lengthSqr() < 1e-4 ? f.up : bulge.normalize();
        if (bulge.dot(f.up) < 0) bulge = bulge.scale(-1);
        float across = Mth.sqrt(1f - wrap * wrap);
        Vec3 fwd = f.look.scale(wrap).add(bulge.scale(across)).normalize();
        Vec3 center = f.hand.add(f.look.scale(0.2)).subtract(bulge.scale(radius * across * 0.75f));
        float lead = Mth.lerp(easeOut(Math.min(1f, f.t * 1.6f)), half, -half - 0.4f);
        float fade = f.t < 0.55f ? 1f : 1f - (f.t - 0.55f) / 0.45f;
        int n = 24;
        Vec3 normal = fwd.cross(side).normalize();
        Vec3[] outer = new Vec3[n + 1], inner = new Vec3[n + 1], outerA = new Vec3[n + 1], innerA = new Vec3[n + 1],
                outerB = new Vec3[n + 1], innerB = new Vec3[n + 1], back = new Vec3[n + 1];
        float[] rim = new float[n + 1], backR = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float s = i / (float) n; // 0 = tail, 1 = leading tip
            float ang = Mth.clamp(lead + span * 0.55f * (1f - s), -half - 0.4f, half);
            Vec3 d = fwd.scale(Mth.cos(ang)).add(side.scale(Mth.sin(ang)));
            float body = Mth.sin(Mth.PI * Math.min(1f, s * 1.05f));
            float w = width * body * (0.35f + 0.65f * s) * fade;
            float th = 0.09f * body * (0.4f + 0.6f * s) * fade;         // blade thickness: thickest behind the tip
            outer[i] = center.add(d.scale(radius));
            inner[i] = center.add(d.scale(radius - w));
            outerA[i] = outer[i].add(normal.scale(th * 0.35));
            outerB[i] = outer[i].add(normal.scale(-th * 0.35));
            innerA[i] = inner[i].add(normal.scale(th));
            innerB[i] = inner[i].add(normal.scale(-th));
            back[i] = inner[i];
            backR[i] = th + 0.004f;
            rim[i] = 0.03f * body * fade + 0.004f;
        }
        int[] al = new int[n + 1];
        java.util.Arrays.fill(al, 255);
        LiquidFx.ribbon(f.vc, f.pose, innerA, outerA, al, normal, f.light);
        LiquidFx.ribbon(f.vc, f.pose, innerB, outerB, al, normal.scale(-1), f.light);
        LiquidFx.tube(f.vc, f.pose, outer, rim, f.light, 255);     // rounded glossy cutting edge
        LiquidFx.tube(f.vc, f.pose, back, backR, f.light, 255);    // heavy rolled back edge = volume
        EDGES.add(outer);
        tipAt(outer[n]);
    }

    // ------------------------------------------------------------------ strikes (no tendrils: blades, smears, shock)
    /** Once per lash and slot: a spray of drops thrown off the metal at {@code at}. */
    private static void burst(int slot, Vec3 at, Vec3 dir, int n, float speed) {
        if (cur == null || (cur.bursts & (1 << slot)) != 0) return;
        cur.bursts |= 1 << slot;
        FxPhysics.splashDrops(at, dir, n, speed, 0.55f, 0.04f, cur.entityId, 0);
        FxPhysics.glow(at, 0.55f, 0.3f, 5, FxPhysics.CRIMSON, 0);
    }

    /** Shock ring snapping open around {@code axis} at {@code c} between t0 and t1. */
    private static void shock(Frame f, Vec3 c, Vec3 axis, float t0, float t1, float size) {
        if (f.t < t0 || f.t > t1) return;
        float u = (f.t - t0) / (t1 - t0);
        ringAround(f, c, axis, (0.15f + 0.85f * easeOut(u)) * size, (1f - u) * Math.min(1.4f, size));
    }

    /**
     * Motion streak of a thrust: a camera-facing liquid smear, solid and pointed at the tip, fading to nothing
     * behind it (the afterimage of the strike, not a rope).
     */
    private static void streak(Frame f, Vec3 from, Vec3 to, float width) {
        float fade = f.t < 0.55f ? 1f : Math.max(0f, 1f - (f.t - 0.55f) / 0.45f);
        Vec3 d = to.subtract(from);
        Vec3 mid = from.add(d.scale(0.5));
        Vec3 toCam = LiquidFx.cam.subtract(mid);
        Vec3 side = d.cross(toCam);
        side = side.lengthSqr() < 1e-8 ? f.up : side.normalize();
        Vec3 nrm = toCam.normalize();
        int n = 12;
        for (int i = 0; i < n; i++) {
            float s0 = i / (float) n, s1 = (i + 1) / (float) n;
            float w0 = width * (0.25f + 0.75f * s0) * (s0 < 0.85f ? 1f : (1f - s0) / 0.15f);
            float w1 = width * (0.25f + 0.75f * s1) * (s1 < 0.85f ? 1f : (1f - s1) / 0.15f);
            int a0 = (int) (255 * fade * s0 * s0), a1 = (int) (255 * fade * s1 * s1);
            Vec3 p0 = from.add(d.scale(s0)), p1 = from.add(d.scale(s1));
            LiquidFx.vertex(f.vc, f.pose, p0.subtract(side.scale(w0)), nrm, 0.15f, s0, f.light, a0);
            LiquidFx.vertex(f.vc, f.pose, p0.add(side.scale(w0)), nrm, 0.85f, s0, f.light, a0);
            LiquidFx.vertex(f.vc, f.pose, p1.add(side.scale(w1)), nrm, 0.85f, s1, f.light, a1);
            LiquidFx.vertex(f.vc, f.pose, p1.subtract(side.scale(w1)), nrm, 0.15f, s1, f.light, a1);
        }
        tipAt(to);
    }

    /** A straight punch / stab: the metal lands as a bulb at the point, a smear behind it, shock rings in front. */
    private static void strike(Frame f, Vec3 dir, float reach, float width, float ringSize, int slot) {
        float ext = f.t < 0.25f ? easeOut(f.t / 0.25f) : 1f;
        Vec3 tip = f.hand.add(dir.scale(reach * ext));
        streak(f, f.hand, tip, width);
        LiquidFx.blob(f.vc, f.pose, tip, dir, width * 1.2f * Math.max(0f, 1f - f.t * 1.2f), f.light, 255);
        shock(f, tip, dir, 0.2f, 0.65f, ringSize);
        shock(f, tip.add(dir.scale(0.6)), dir, 0.32f, 0.8f, ringSize * 0.7f);
        if (f.t > 0.22f) burst(slot, tip, dir.add(0, 0.25, 0), 7, 0.32f);
    }

    // ------------------------------------------------------------------ fist
    private static void jab(Frame f) {
        strike(f, f.look, 1.5f, 0.13f, 0.9f, 0);
    }

    private static void uppercut(Frame f, Minecraft mc) {
        crescent(f, f.up, 1.3f, 1.0f, 2.0f, 0.34f, 0.45f);
        Vec3 base = groundAhead(f, mc, 1.7);
        if (f.t > 0.08f) groundHit(f, base, 0.7f);
        float rise = f.t < 0.3f ? LiquidFx.easeOutBack(f.t / 0.3f) : f.t > 0.7f ? 1f - (f.t - 0.7f) / 0.3f : 1f;
        Vec3 tip = base.add(f.flat.scale(0.35 * rise)).add(0, 1.8 * rise, 0);
        Vec3[] pts = new Vec3[7];
        float[] rad = new float[7];
        for (int i = 0; i < 7; i++) { // a short spike of metal answers from the ground
            float s = i / 6f;
            pts[i] = base.lerp(tip, s);
            rad[i] = 0.26f * (1f - s) * Math.max(0.2f, rise) + 0.004f;
        }
        LiquidFx.tube(f.vc, f.pose, pts, rad, f.light, 255);
    }

    private static void doubleJab(Frame f) {
        Vec3 a = f.look.add(f.right.scale(0.12)).normalize(), b = f.look.add(f.right.scale(-0.12)).normalize();
        strike(f, a, 1.3f, 0.11f, 0.7f, 0);
        if (f.t > 0.3f) {
            Frame g = new Frame(f.vc, f.pose, f.hand, f.look, f.right, f.up, f.flat, (f.t - 0.3f) / 0.7f, f.seed, f.light);
            strike(g, b, 1.7f, 0.13f, 0.9f, 1);
        }
    }

    private static void hook(Frame f) {
        crescent(f, rotate(f.right, f.up, -0.15f), 1.35f, 1.15f, 2.1f, 0.38f, 0.72f);
        shock(f, f.hand.add(f.look.scale(1.3)), f.look, 0.3f, 0.75f, 0.8f);
        if (f.t > 0.3f) burst(0, f.hand.add(f.look.scale(1.3)), f.right.scale(-1), 6, 0.3f);
    }

    // ------------------------------------------------------------------ sword / scythe
    private static void stab(Frame f) {
        strike(f, f.look, 3.4f, 0.2f, 1.0f, 0);
        shock(f, f.hand.add(f.look.scale(1.4)), f.look, 0.1f, 0.5f, 0.7f);
    }

    private static void ringAround(Frame f, Vec3 c, Vec3 axis, float r, float fade) {
        Vec3 s1 = axis.cross(new Vec3(0, 1, 0));
        s1 = s1.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : s1.normalize();
        Vec3 s2 = s1.cross(axis).normalize();
        int n = 22;
        Vec3[] pts = new Vec3[n + 1];
        float[] rad = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float a = i * Mth.TWO_PI / n;
            pts[i] = c.add(s1.scale(Mth.cos(a) * r)).add(s2.scale(Mth.sin(a) * r));
            rad[i] = 0.045f * fade + 0.003f;
        }
        LiquidFx.tube(f.vc, f.pose, pts, rad, f.light, 255);
        EDGES.add(pts);
    }

    private static void spin(Frame f) {
        crescent(f, rotate(f.right, f.up, 0.35f), 2.5f, 2.4f, 3.0f, 0.45f, 0.86f);
        crescent(f, rotate(f.right, f.up, -0.3f), 3.0f, 2.4f, 3.2f, 0.58f, 0.82f);
    }

    // ------------------------------------------------------------------ staff (heavy, wide smears)
    private static void slam(Frame f, Minecraft mc) {
        crescent(f, f.up, 2.6f, 1.3f, 2.6f, 0.78f, 0.45f);
        Vec3 ground = groundAhead(f, mc, 3.0).add(0, 0.02, 0);
        if (f.t > 0.33f) groundHit(f, ground, 1.3f);
        if (f.t > 0.35f && f.t < 0.97f) { // crown splash on the block it hits
            float sp = (f.t - 0.35f) / 0.62f;
            for (int k = 0; k < 10; k++) {
                float a = k * Mth.TWO_PI / 10 + LiquidFx.rnd(f.seed, k) * 0.4f;
                Vec3 d = new Vec3(Mth.cos(a), 0, Mth.sin(a));
                Vec3 p1 = ground.add(d.scale(0.45 + 0.9 * sp)).add(0, 0.5 * Mth.sin(Mth.PI * sp), 0);
                Vec3 p2 = ground.add(d.scale(0.7 + 1.4 * sp));
                LiquidFx.tube(f.vc, f.pose, new Vec3[]{ground.add(d.scale(0.15)), p1, p2},
                        new float[]{0.08f * (1 - sp) + 0.012f, 0.05f * (1 - sp) + 0.007f, 0.005f}, f.light, 255);
            }
            LiquidFx.blob(f.vc, f.pose, ground.add(0, 0.04, 0), new Vec3(0, 1, 0), 0.42f * (1f - sp), f.light, 255);
        }
    }

    private static void poke(Frame f) {
        strike(f, f.look, 4.2f, 0.3f, 1.4f, 0);
    }

    private static void twirl(Frame f) {
        crescent(f, rotate(f.right, f.up, 0.2f), 2.2f, Mth.PI, 3.4f, 0.55f, 0.95f);
        crescent(f, rotate(f.right, f.up, -0.2f).scale(-1), 2.4f, Mth.PI, 3.4f, 0.5f, 0.95f);
    }

    // ------------------------------------------------------------------ crimson veins / edges (glow layer)
    static void drawGlow(VertexConsumer vc, PoseStack.Pose pose) {
        if (EDGES.isEmpty()) return;
        LiquidFx.tint = 0xD8E0283C;
        for (Vec3[] e : EDGES) { // the cutting edge glows thin crimson
            float[] r = new float[e.length];
            for (int i = 0; i < r.length; i++) r[i] = 0.014f * Mth.sin(Mth.PI * i / (r.length - 1)) + 0.002f;
            LiquidFx.tube(vc, pose, e, r, LightTexture.FULL_BRIGHT, 255);
        }
        LiquidFx.tint = 0xFFFFFFFF;
    }

    /**
     * Ribbon trails (additive): a silky band of light between the blade's middle and its tip along every place it
     * has been in the last few ticks, brightest in its middle, fading toward its tail; a white-hot line rides the tip.
     */
    static void drawTrails(VertexConsumer vc, PoseStack.Pose pose, Vec3 cam, float time) {
        TRAILS.removeIf(tr -> {
            tr.pts.removeIf(p -> time - p[0] > TRAIL_LIFE);
            return tr.pts.isEmpty();
        });
        Vec3 n = new Vec3(0, 1, 0);
        for (Trail tr : TRAILS) {
            List<double[]> ps = tr.pts;
            float k = tr.firstPerson ? 0.45f : 1f;
            for (int i = 0; i < ps.size() - 1; i++) {
                double[] a = ps.get(i), b = ps.get(i + 1);
                float fa = (float) Math.pow(Math.max(0, 1 - (time - a[0]) / TRAIL_LIFE), 1.6), fb = (float) Math.pow(Math.max(0, 1 - (time - b[0]) / TRAIL_LIFE), 1.6);
                Vec3 ta = new Vec3(a[4], a[5], a[6]), tb = new Vec3(b[4], b[5], b[6]);
                Vec3 ma = new Vec3(a[1], a[2], a[3]).lerp(ta, 0.4), mb = new Vec3(b[1], b[2], b[3]).lerp(tb, 0.4);
                if (ta.distanceToSqr(tb) > 9) continue; // a jump, not a swing
                int ca = FxPhysics.argb(0.55f * fa * k, FxPhysics.CRIMSON), cb = FxPhysics.argb(0.55f * fb * k, FxPhysics.CRIMSON);
                LiquidFx.tint = ca;
                LiquidFx.vertex(vc, pose, ma, n, 0f, 0.5f, LightTexture.FULL_BRIGHT, 255);
                LiquidFx.vertex(vc, pose, ta, n, 1f, 0.5f, LightTexture.FULL_BRIGHT, 255);
                LiquidFx.tint = cb;
                LiquidFx.vertex(vc, pose, tb, n, 1f, 0.5f, LightTexture.FULL_BRIGHT, 255);
                LiquidFx.vertex(vc, pose, mb, n, 0f, 0.5f, LightTexture.FULL_BRIGHT, 255);
                // the ribbon's core: soft, centred between the two edges
                Vec3 qa = ma.lerp(ta, 0.55), qb = mb.lerp(tb, 0.55);
                Vec3 ea = ta.subtract(ma).scale(0.32), eb = tb.subtract(mb).scale(0.32);
                LiquidFx.tint = FxPhysics.argb(0.5f * fa * k, 0xFF9A50);
                LiquidFx.vertex(vc, pose, qa.subtract(ea), n, 0f, 0.5f, LightTexture.FULL_BRIGHT, 255);
                LiquidFx.vertex(vc, pose, qa.add(ea), n, 1f, 0.5f, LightTexture.FULL_BRIGHT, 255);
                LiquidFx.tint = FxPhysics.argb(0.5f * fb * k, 0xFF9A50);
                LiquidFx.vertex(vc, pose, qb.add(eb), n, 1f, 0.5f, LightTexture.FULL_BRIGHT, 255);
                LiquidFx.vertex(vc, pose, qb.subtract(eb), n, 0f, 0.5f, LightTexture.FULL_BRIGHT, 255);
                // a twisted chrome band riding the ribbon: the mercury turns over on itself as it flows
                Vec3 sw = tb.subtract(ta);
                Vec3 bn = ta.subtract(ma).cross(sw);
                if (bn.lengthSqr() > 1e-8) {
                    bn = bn.normalize();
                    float ph = (float) (a[0] * 1.3), ph2 = (float) (b[0] * 1.3);
                    Vec3 chA = ma.lerp(ta, 0.75).add(bn.scale(0.09 * Mth.sin(ph))), chB = mb.lerp(tb, 0.75).add(bn.scale(0.09 * Mth.sin(ph2)));
                    FxPhysics.beam(vc, pose, chA, chB, 0.035f, FxPhysics.argb(0.6f * fa * k, 0xCED8E1), cam);
                }
                FxPhysics.beam(vc, pose, ta, tb, 0.03f, FxPhysics.argb(0.85f * fa * k, 0xFF7A1E), cam); // molten ember rim
                FxPhysics.beam(vc, pose, ta, tb, 0.012f, FxPhysics.argb(0.9f * fa * k, FxPhysics.HOT), cam);
            }
        }
        LiquidFx.tint = 0xFFFFFFFF;
    }

    static final net.minecraft.resources.ResourceLocation TRAIL_TEX =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(net.schwarz.remanaoriginssch.Remanaoriginssch.MOD_ID, "textures/fx/an_trail.png");

    /**
     * The textured slash: a streaked band of light swept between the blade's middle and its tip, mapped along the swing
     * (fresh at the head, gone at the tail) and across the blade (hottest at the cutting edge), alpha falling off
     * quadratically with age.
     */
    static void drawTexTrails(VertexConsumer vc, PoseStack.Pose pose, float time) {
        Vec3 n = new Vec3(0, 1, 0);
        for (Trail tr : TRAILS) {
            List<double[]> ps = tr.pts;
            if (ps.size() < 2) continue;
            float k = tr.firstPerson ? 0.6f : 1f;
            for (int i = 0; i < ps.size() - 1; i++) {
                double[] a = ps.get(i), b = ps.get(i + 1);
                float fa = Math.max(0f, 1f - (float) (time - a[0]) / TRAIL_LIFE), fb = Math.max(0f, 1f - (float) (time - b[0]) / TRAIL_LIFE);
                Vec3 ta = new Vec3(a[4], a[5], a[6]), tb = new Vec3(b[4], b[5], b[6]);
                if (ta.distanceToSqr(tb) > 9) continue;
                Vec3 ma = new Vec3(a[1], a[2], a[3]).lerp(ta, 0.3), mb = new Vec3(b[1], b[2], b[3]).lerp(tb, 0.3);
                float ua = 1f - fa, ub = 1f - fb;
                int ca = FxPhysics.argb(fa * fa * k, 0xFFB070), cb = FxPhysics.argb(fb * fb * k, 0xFFB070);
                LiquidFx.tint = ca;
                LiquidFx.vertex(vc, pose, ma, n, ua, 0f, LightTexture.FULL_BRIGHT, 255);
                LiquidFx.vertex(vc, pose, ta, n, ua, 1f, LightTexture.FULL_BRIGHT, 255);
                LiquidFx.tint = cb;
                LiquidFx.vertex(vc, pose, tb, n, ub, 1f, LightTexture.FULL_BRIGHT, 255);
                LiquidFx.vertex(vc, pose, mb, n, ub, 0f, LightTexture.FULL_BRIGHT, 255);
            }
        }
        LiquidFx.tint = 0xFFFFFFFF;
    }

    /** Soft halo along every glowing edge (fake bloom). */
    static void drawHalo(VertexConsumer vc, PoseStack.Pose pose) {
        for (Vec3[] e : EDGES) FxPhysics.haloAlong(vc, pose, e, 3, 0.42f, FxPhysics.argb(0.2f, FxPhysics.CRIMSON), LiquidFx.cam);
    }
}
