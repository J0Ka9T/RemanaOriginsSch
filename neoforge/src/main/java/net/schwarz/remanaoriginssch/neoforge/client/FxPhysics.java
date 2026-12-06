package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import net.schwarz.remanaoriginssch.neoforge.power.IronFlowPower;
import org.joml.Quaternionf;

/**
 * Secondary, physically simulated layer under every Kla effect (our own simulation, no vanilla particles):
 * <ul>
 *   <li>DROP: mercury droplets with gravity and drag, stretched along their velocity; they collide with real blocks
 *       and land as SPLATs.</li>
 *   <li>SPLAT: a domed puddle on the block top that spreads on landing, then crawls back to its Kla and is re-absorbed.</li>
 *   <li>DEBRIS: chunks of the real ground block thrown by heavy hits; tumble, bounce, settle, shrink away.</li>
 *   <li>GLOW / LIGHT: soft crimson halos (fake bloom) and light pooled on the ground under impacts.</li>
 *   <li>SPARK: tiny white-hot to crimson streaks off metal-on-metal impacts.</li>
 * </ul>
 * Spawned client-side from each {@link FxNet.Vfx} ({@link #react}) and from swings, so no extra packets.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class FxPhysics {
    static final int DROP = 0, SPLAT = 1, DEBRIS = 2, GLOW = 3, LIGHT = 4, SPARK = 5, WIND = 6, AIR_RING = 7, GLINT = 8;
    static final int AIR = 0xE6EBF5;
    static final int CRIMSON = 0xE0283C, DEEP = 0xB0122A, HOT = 0xFFE2E4;

    static int lerpRgb(int a, int b, float u) {
        int r = (int) Mth.lerp(u, a >> 16 & 255, b >> 16 & 255), g = (int) Mth.lerp(u, a >> 8 & 255, b >> 8 & 255), bl = (int) Mth.lerp(u, a & 255, b & 255);
        return r << 16 | g << 8 | bl;
    }
    private static final int CAP = 1400;
    private static final double GRAVITY = 0.05;

    static final class P {
        int type, age, life, color, owner = -1;
        double x, y, z, px, py, pz, vx, vy, vz;
        float size, peak, angle, spin;
        Vec3 axis = new Vec3(0, 1, 0);
        BlockState block;
        boolean rest;
    }

    private static final List<P> PS = new ArrayList<>();
    private static final Random R = new Random();
    private static int soundBudget;

    /** Positional client sound, a few per tick at most (mercury drips, debris clatter). */
    private static void sound(double x, double y, double z, net.minecraft.sounds.SoundEvent ev, float vol, float pitch) {
        Minecraft mc = Minecraft.getInstance();
        if (soundBudget <= 0 || mc.level == null) return;
        soundBudget--;
        mc.level.playLocalSound(x, y, z, ev, net.minecraft.sounds.SoundSource.PLAYERS, vol, pitch, false);
    }

    private FxPhysics() {}

    // ------------------------------------------------------------------ spawning
    static P add(int type, Vec3 at, Vec3 vel, float size, int life, int delay) {
        if (PS.size() >= CAP) return null;
        P p = new P();
        p.type = type;
        p.x = p.px = at.x;
        p.y = p.py = at.y;
        p.z = p.pz = at.z;
        p.vx = vel.x;
        p.vy = vel.y;
        p.vz = vel.z;
        p.size = size;
        p.life = life;
        p.age = -delay;
        PS.add(p);
        return p;
    }

    static void drop(Vec3 at, Vec3 vel, float size, int delay, int owner) {
        P p = add(DROP, at, vel, size, 80, delay);
        if (p != null) p.owner = owner;
    }

    static void glow(Vec3 at, float size, float peak, int life, int color, int delay) {
        P p = add(GLOW, at, Vec3.ZERO, size, life, delay);
        if (p != null) {
            p.peak = peak;
            p.color = color;
        }
    }

    /** Crimson light pooled on the ground under {@code at} (if there is ground within 3 blocks). */
    static void light(Vec3 at, float radius, float peak, int life, int delay) {
        Minecraft mc = Minecraft.getInstance();
        double g = groundBelow(mc.level, at);
        if (Double.isNaN(g)) return;
        P p = add(LIGHT, new Vec3(at.x, g + 0.02, at.z), Vec3.ZERO, radius, life, delay);
        if (p != null) {
            p.peak = peak;
            p.color = DEEP;
        }
    }

    /** A streak of torn air: flies fast, slows, curls (swirl = signed turn per tick). */
    static void wind(Vec3 at, Vec3 vel, float swirl, int life, int delay) {
        P p = add(WIND, at, vel, 0.05f + 0.05f * R.nextFloat(), life, delay);
        if (p != null) p.spin = swirl;
    }

    /** A ring of compressed air bursting outward round {@code axis} up to {@code radius}. */
    static void airRing(Vec3 at, Vec3 axis, float radius, int life, float peak, int delay) {
        P p = add(AIR_RING, at, axis.normalize(), radius, life, delay);
        if (p != null) p.peak = peak;
    }

    /**
     * The Final Move's punch hits hard enough to tear the air: pressure rings along the blow, a wall of air bursting
     * from the impact, a ring racing over the ground, and hundreds of wind streaks ripping outward and on through.
     */
    static void punchWind(Vec3 from, Vec3 at, int delay) {
        Vec3 dir = at.subtract(from);
        dir = dir.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : dir.normalize();
        double dist = from.distanceTo(at);
        Vec3 tip = from.add(dir.scale(Math.min(dist, 6.0)));
        float range = (float) Math.max(dist + 10, 22);
        Vec3 side = dir.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : side.normalize();
        Vec3 up = side.cross(dir).normalize();
        airRing(tip, dir, 3.5f, 8, 0.75f, delay);                         // the air bursts off the knuckles
        for (int i = 0; i < 6; i++)                                         // then rings race ahead down the line, widening
            airRing(tip.add(dir.scale(range * (i + 1) / 7f)), dir, 1.8f + 1.2f * i, 10, 0.6f - 0.06f * i, delay + i / 2);
        for (int i = 0; i < 150; i++) { // a corridor of torn air: streaks shooting forward, the cone widening with distance
            float d = range * R.nextFloat(), wid = 0.5f + d * 0.16f, a = R.nextFloat() * Mth.TWO_PI, r = wid * Mth.sqrt(R.nextFloat());
            Vec3 o = side.scale(Mth.cos(a) * r).add(up.scale(Mth.sin(a) * r));
            Vec3 v = dir.add(o.scale(0.04)).normalize().scale(1.5 + 1.3 * R.nextFloat());
            wind(tip.add(dir.scale(d * 0.35)).add(o), v, (R.nextFloat() - 0.5f) * 0.04f, 10 + R.nextInt(10), delay + (int) (3 * d / range));
        }
        for (int i = 0; i < 24; i++) { // backdraft: the air rushes in behind the fist to fill what it left
            float a = R.nextFloat() * Mth.TWO_PI, r = 1.2f + 1.5f * R.nextFloat();
            Vec3 o = side.scale(Mth.cos(a) * r).add(up.scale(Mth.sin(a) * r));
            wind(from.add(o), o.scale(-0.25).add(dir.scale(0.4)), 0.1f, 14 + R.nextInt(8), delay + 3 + R.nextInt(4));
        }
    }


    private static final it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap HURT = new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap();

    /**
     * Every blow that lands (melee or ability, anyone's): a sharp two-frame flash at the point of impact and a spray of
     * sparks thrown along the line of the attack.
     */
    private static void hits(Minecraft mc) {
        if (mc.player == null) return;
        if (HURT.size() > 512) HURT.clear();
        for (net.minecraft.world.entity.Entity en : mc.level.entitiesForRendering()) {
            if (!(en instanceof net.minecraft.world.entity.LivingEntity le) || le.distanceToSqr(mc.player) > 32 * 32) continue;
            int h = le.hurtTime, was = HURT.put(le.getId(), h);
            if (h <= was || h < le.hurtDuration - 1) continue;
            Vec3 c = le.position().add(0, le.getBbHeight() * 0.55, 0);
            net.minecraft.world.entity.player.Player att = null;
            double best = 7 * 7;
            for (var pl : mc.level.players()) {
                if (pl == le) continue;
                double d = pl.distanceToSqr(le);
                if (d < best) {
                    best = d;
                    att = pl;
                }
            }
            Vec3 dir = att != null ? c.subtract(att.getEyePosition()).normalize() : randDir();
            if (att != null) {
                ImpactFrame.onHit(att, le, c);
                SwingFx.onHit(att, le, c, dir);
            }
            Vec3 at = c.subtract(dir.scale(le.getBbWidth() * 0.5));
            P flash = add(GLINT, at, Vec3.ZERO, 1.5f, 2, 0); // two frames, then gone
            if (flash != null) flash.angle = R.nextFloat() * Mth.PI;
            glow(at, 0.9f, 0.7f, 3, 0xFFF0D0, 0);
            Vec3 side = dir.cross(new Vec3(0, 1, 0));
            side = side.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : side.normalize();
            if (att != null && IronFlowPower.has(att)) {
                int form = SwingFx.formOf(att);
                if (form == net.schwarz.remanaoriginssch.neoforge.fx.Forms.KNUCKLE || form == net.schwarz.remanaoriginssch.neoforge.fx.Forms.STAFF) {
                    Atmosphere.distort(at, 5f, 0.8f, 10, 0, Atmosphere.SHOCK); // a kinetic shock bends the air (a punch, not a ground skill)
                }
            }
            if (att != null && IronFlowPower.has(att)) { // liquid iron sprayed through the target onto what is behind it, then home to Kla
                Vec3 through = le.position().subtract(att.position()).multiply(1, 0.3, 1);
                through = through.lengthSqr() < 1e-4 ? dir : through.normalize();
                Vec3 back = c.add(through.scale(le.getBbWidth() * 0.5 + 0.05));
                var wall = mc.level.clip(new net.minecraft.world.level.ClipContext(back, back.add(through.scale(4)), net.minecraft.world.level.ClipContext.Block.COLLIDER,
                        net.minecraft.world.level.ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty()));
                if (wall.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK)
                    DecalFx.addMercurySplat(wall.getLocation(), Vec3.atLowerCornerOf(wall.getDirection().getNormal()), 0.35f + 0.15f * R.nextFloat());
                splashDrops(back, through, 6 + R.nextInt(5), 0.38f, 0.45f, 0.045f, att.getId(), 0);
            }
            if (att != null && (le.getArmorValue() > 10 || !le.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).isEmpty()))
                SoundFx.clang(at); // metal under the blow
            if (ClientFx.ANON_LS_VFX && att != null && LakSonFx.mode(att.getId()) != 0) // struck from the unseen: reality shatters at the wound
                ArkomFx.spell(ArkomFx.SHARDS, -1, le.position(), Vec3.ZERO, 1f, 28, 0, ArkomFx.MOON, ArkomFx.VIOLET, R.nextInt());
            int n = 8 + R.nextInt(7);
            for (int i = 0; i < n; i++)
                spark(at, dir.scale(0.3 + 0.25 * R.nextFloat()).add(side.scale(R.nextGaussian() * 0.25)).add(0, 0.08 + 0.22 * R.nextFloat(), 0)
                        .add(randDir().scale(0.06)), 0);
        }
    }

    /** Light cast onto the surfaces round a burst of power, in the dark: soft coloured pools where its rays land. */
    private record LightCast(Vec3[] hits, Vec3[] normals, float[] dist, float radius, int color, long start, int life) {}

    private static final List<LightCast> CASTS = new ArrayList<>();

    static void darkLight(Vec3 at, float radius, int color, int life) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.player.distanceToSqr(at) > 48 * 48) return;
        if (mc.level.getMaxLocalRawBrightness(BlockPos.containing(at)) >= 7) return; // only where it is dark enough to matter
        if (CASTS.size() >= 12) CASTS.remove(0);
        int n = 26;
        List<Vec3> hs = new ArrayList<>(), ns = new ArrayList<>();
        List<Float> ds = new ArrayList<>();
        for (int i = 0; i < n; i++) { // rays in every direction (a Fibonacci sphere)
            float y = 1f - 2f * (i + 0.5f) / n, r = Mth.sqrt(1f - y * y), ph = i * 2.39996f;
            Vec3 d = new Vec3(Mth.cos(ph) * r, y, Mth.sin(ph) * r);
            var hit = mc.level.clip(new net.minecraft.world.level.ClipContext(at, at.add(d.scale(radius)), net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty()));
            if (hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) continue;
            Vec3 nrm = Vec3.atLowerCornerOf(hit.getDirection().getNormal());
            hs.add(hit.getLocation().add(nrm.scale(0.02)));
            ns.add(nrm);
            ds.add((float) hit.getLocation().distanceTo(at));
        }
        if (hs.isEmpty()) return;
        float[] dist = new float[ds.size()];
        for (int i = 0; i < dist.length; i++) dist[i] = ds.get(i);
        CASTS.add(new LightCast(hs.toArray(new Vec3[0]), ns.toArray(new Vec3[0]), dist, radius, color, mc.level.getGameTime(), life));
    }

    private static void drawCasts(VertexConsumer vc, PoseStack.Pose pose, float pt) {
        Minecraft mc = Minecraft.getInstance();
        long now = mc.level.getGameTime();
        CASTS.removeIf(c -> now - c.start() > c.life());
        for (LightCast c : CASTS) {
            float t = (now - c.start() + pt) / c.life(), env = Math.min(1f, t * 6f) * (1f - t);
            for (int i = 0; i < c.hits().length; i++) {
                Vec3 nrm = c.normals()[i], p = c.hits()[i];
                Vec3 u = Math.abs(nrm.y) > 0.9 ? new Vec3(1, 0, 0) : nrm.cross(new Vec3(0, 1, 0)).normalize(), v = nrm.cross(u);
                float s = 0.8f + c.dist()[i] * 0.5f, a = 0.55f * env * (1f - c.dist()[i] / c.radius());
                LiquidFx.tint = argb(a, c.color());
                LiquidFx.vertex(vc, pose, p.subtract(u.scale(s)).subtract(v.scale(s)), nrm, 0f, 0f, LightTexture.FULL_BRIGHT, 255);
                LiquidFx.vertex(vc, pose, p.add(u.scale(s)).subtract(v.scale(s)), nrm, 1f, 0f, LightTexture.FULL_BRIGHT, 255);
                LiquidFx.vertex(vc, pose, p.add(u.scale(s)).add(v.scale(s)), nrm, 1f, 1f, LightTexture.FULL_BRIGHT, 255);
                LiquidFx.vertex(vc, pose, p.subtract(u.scale(s)).add(v.scale(s)), nrm, 0f, 1f, LightTexture.FULL_BRIGHT, 255);
            }
        }
        LiquidFx.tint = 0xFFFFFFFF;
    }

    static void spark(Vec3 at, Vec3 vel, int delay) {
        add(SPARK, at, vel, 0.03f + 0.02f * R.nextFloat(), 8 + R.nextInt(7), delay);
    }

    /** The star a blow leaves where it lands: a cross of light that flares and pinches out. */
    static void glint(Vec3 at, float size, int delay) {
        P p = add(GLINT, at, Vec3.ZERO, size, 5, delay);
        if (p != null) p.angle = R.nextFloat() * Mth.PI;
    }

    /** Chunks of the block under {@code at}, thrown up and out. */
    static void debris(Vec3 at, int count, float power, int delay) {
        Minecraft mc = Minecraft.getInstance();
        double g = groundBelow(mc.level, at);
        if (Double.isNaN(g)) return;
        BlockPos bp = BlockPos.containing(at.x, g - 0.5, at.z);
        BlockState st = mc.level.getBlockState(bp);
        if (st.isAir() || st.getRenderShape() != RenderShape.MODEL) return;
        for (int i = 0; i < count; i++) {
            float a = R.nextFloat() * Mth.TWO_PI;
            float out = (0.06f + 0.14f * R.nextFloat()) * power;
            Vec3 vel = new Vec3(Mth.cos(a) * out, (0.22f + 0.25f * R.nextFloat()) * power, Mth.sin(a) * out);
            P p = add(DEBRIS, new Vec3(at.x + Mth.cos(a) * 0.3, g + 0.1, at.z + Mth.sin(a) * 0.3), vel,
                    0.1f + 0.16f * R.nextFloat() * Math.min(1.5f, power), 45 + R.nextInt(30), delay);
            if (p == null) return;
            p.block = st;
            p.axis = new Vec3(R.nextFloat() - 0.5, R.nextFloat() - 0.5, R.nextFloat() - 0.5).normalize();
            p.angle = R.nextFloat() * Mth.TWO_PI;
            p.spin = 0.25f + 0.5f * R.nextFloat();
        }
    }

    static Vec3 randDir() {
        double u = R.nextDouble() * 2 - 1, a = R.nextDouble() * Math.PI * 2, s = Math.sqrt(1 - u * u);
        return new Vec3(Math.cos(a) * s, u, Math.sin(a) * s);
    }

    /** Burst of droplets: {@code n} drops along {@code dir} (or all around when zero) with {@code speed}. */
    static void splashDrops(Vec3 at, Vec3 dir, int n, float speed, float spread, float size, int owner, int delay) {
        boolean aimed = dir.lengthSqr() > 1e-4;
        Vec3 d0 = aimed ? dir.normalize() : Vec3.ZERO;
        for (int i = 0; i < n; i++) {
            Vec3 r = randDir();
            Vec3 v = aimed ? d0.add(r.scale(spread)).normalize() : new Vec3(r.x, Math.abs(r.y) * 0.8 + 0.35, r.z).normalize();
            float sp = speed * (0.5f + 0.7f * R.nextFloat());
            drop(at.add(r.scale(0.08)), v.scale(sp), size * (0.6f + 0.8f * R.nextFloat()), delay + (i % 3 == 0 ? 1 : 0), owner);
        }
    }

    /** The Kla that owns effects near {@code at}: the closest Lek Lai user within 24 blocks (or -1). */
    static int ownerNear(Vec3 at) {
        Minecraft mc = Minecraft.getInstance();
        int best = -1;
        double bd = 24 * 24;
        for (AbstractClientPlayer pl : mc.level.players()) {
            if (!IronFlowPower.has(pl)) continue;
            double d = pl.position().distanceToSqr(at);
            if (d < bd) {
                bd = d;
                best = pl.getId();
            }
        }
        return best;
    }

    static double groundBelow(ClientLevel level, Vec3 at) {
        for (int k = 0; k < 3; k++) {
            double g = LiquidAura.groundAt(level, at.x, at.z, at.y + 0.4 - k * 1.5);
            if (!Double.isNaN(g)) return g;
        }
        return Double.NaN;
    }

    /** Secondary physics for one server effect. */
    static void react(FxNet.Vfx v) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        Vec3 at = new Vec3(v.x(), v.y(), v.z());
        if (at.distanceToSqr(mc.player.position()) > 64 * 64) return;
        Vec3 dir = new Vec3(v.dx(), v.dy(), v.dz());
        float s = v.scale();
        int ticks = Math.max(1, v.ticks());
        int owner = v.entityId() >= 0 ? v.entityId() : ownerNear(at);
        Entity ent = v.entityId() >= 0 ? mc.level.getEntity(v.entityId()) : null;
        switch (v.kind()) {
            case LiquidFx.HAND -> {
                Vec3 h = ent instanceof LivingEntity le ? LiquidFx.handOf(le, 1f) : at;
                splashDrops(h, new Vec3(0, 1, 0), 4, 0.18f, 0.9f, 0.035f, owner, 2);
            }
            case LiquidFx.COAT -> {
                if (s >= 0 || ent == null) return;
                float h = ent.getBbHeight();
                for (int i = 0; i < 18; i++) { // the skin runs off in heavy drips
                    float a = R.nextFloat() * Mth.TWO_PI;
                    Vec3 p = ent.position().add(Mth.cos(a) * 0.36, h * (0.2 + 0.75 * R.nextFloat()), Mth.sin(a) * 0.36);
                    drop(p, new Vec3(Mth.cos(a) * 0.03, 0, Mth.sin(a) * 0.03), 0.05f + 0.04f * R.nextFloat(),
                            R.nextInt((int) (ticks * 0.7f) + 1), -1);
                }
            }
            case LiquidFx.BURST -> {
                splashDrops(at, Vec3.ZERO, (int) (8 + 14 * s), 0.3f * Math.max(0.6f, s) + 0.08f, 1f,
                        0.045f * Math.min(1.4f, 0.6f + s), owner, 0);
                glow(at, 0.9f * s + 0.3f, 0.3f, 7, CRIMSON, 0);
            }
            case LiquidFx.SLASH -> {
                Vec3 f = new Vec3(dir.x, 0, dir.z);
                f = f.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : f.normalize();
                float tilt = (float) dir.y * Mth.DEG_TO_RAD;
                if (v.aux() < 3f) { // sparks flung off the needle-tip as the arc finishes
                    Vec3 sd0 = new Vec3(0, Mth.cos(tilt), 0).add(f.cross(new Vec3(0, 1, 0)).scale(Mth.sin(tilt))).cross(f).normalize();
                    float end = v.aux();
                    Vec3 tipDir = f.scale(Mth.cos(end)).add(sd0.scale(Mth.sin(end)));
                    Vec3 tipAt = at.add(tipDir.scale(v.scale()));
                    Vec3 tang = f.scale(-Mth.sin(end)).add(sd0.scale(Mth.cos(end)));
                    for (int i = 0; i < 12; i++) spark(tipAt, tang.scale(0.5).add(tipDir.scale(0.25)).add(randDir().scale(0.2)), 2 + R.nextInt(2));
                }
                Vec3 up = new Vec3(0, Mth.cos(tilt), 0).add(f.cross(new Vec3(0, 1, 0)).scale(Mth.sin(tilt)));
                Vec3 side = up.cross(f).normalize();
                float half = v.aux();
                for (int i = 0; i < 12; i++) {
                    float u = R.nextFloat();
                    float a = -half + 2 * half * u;
                    Vec3 d = f.scale(Mth.cos(a)).add(side.scale(Mth.sin(a)));
                    Vec3 tan = f.scale(-Mth.sin(a)).add(side.scale(Mth.cos(a)));
                    drop(at.add(d.scale(s)), tan.scale(0.25 + 0.2 * R.nextFloat()).add(d.scale(0.08)).add(0, 0.1, 0),
                            0.04f + 0.03f * R.nextFloat(), (int) (u * ticks * 0.45f), owner);
                }
            }
            case LiquidFx.RING -> {
                light(at, s * 0.55f, 0.28f, (int) (ticks * 1.6f), 0);
                if (s >= 2.5f) GroundWave.add(at, s, Math.min(0.6f, 0.2f + 0.04f * s), ticks, 0);
                debris(at, Math.min(14, 3 + (int) (s * 1.4f)), 0.9f + s * 0.06f, 0);
            }
            case LiquidFx.SPIKES -> {
                int count = (int) v.dx();
                for (int i = 0; i < count; i++) {
                    Vec3 b = LiquidFx.spikeBase(at, s, v.seed(), i);
                    if (i < 8) debris(b, 2, 0.9f, 0);
                    splashDrops(b.add(0, v.aux() * 0.6, 0), Vec3.ZERO, 2, 0.08f, 1f, 0.05f, owner, (int) (ticks * 0.65f));
                }
                light(at, s * 0.7f, 0.25f, ticks + 10, 0);
            }
            case LiquidFx.SPIKE_WAVE -> {
                if (dir.lengthSqr() > 1e-4) { // lances out of a body
                    splashDrops(at, dir, 14, 0.45f, 0.5f, 0.045f, owner, 1);
                    glow(at, 1.1f, 0.45f, 8, CRIMSON, 0);
                    return;
                }
                for (int ring = 0; ring < 4; ring++) {
                    int count = Math.min(8, 4 + ring * 2);
                    float d = s * (ring + 0.8f) / 4f;
                    for (int i = 0; i < count; i++) {
                        float a = (i + R.nextFloat() * 0.8f) * Mth.TWO_PI / count;
                        Vec3 b = at.add(Mth.cos(a) * d, 0, Mth.sin(a) * d);
                        debris(b, 1, 1.1f, (int) (ring * 0.11f * ticks));
                        if (i % 2 == 0) splashDrops(b.add(0, v.aux() * 0.7, 0), Vec3.ZERO, 2, 0.07f, 1f, 0.05f, owner,
                                (int) ((0.6f + ring * 0.08f) * ticks));
                    }
                }
                light(at, s * 0.6f, 0.38f, ticks * 2, 0);
                GroundWave.add(at, s + 1.5f, 0.45f, (int) (ticks * 0.5f), 0);
            }
            case LiquidFx.FLASH -> {
                glow(at, 1.25f * s + 0.4f, 0.55f, 8, CRIMSON, 0);
                glow(at, 0.32f * s + 0.12f, 0.9f, 3, HOT, 0);
                glint(at, 0.8f + 0.5f * s, 0);
                for (int i = 0; i < 8 + (int) (8 * s); i++) {
                    Vec3 r = randDir();
                    spark(at, new Vec3(r.x, Math.abs(r.y) * 0.7 + 0.2, r.z).scale(0.35 + 0.5 * R.nextFloat()), 0);
                }
                light(at, 1.3f * s + 0.5f, 0.42f, 16, 0);
            }
            case LiquidFx.CRACKS -> light(at, s * 0.6f, 0.3f, ticks, 0);
            case LiquidFx.CHAIN -> {
                Entity other = mc.level.getEntity((int) v.aux());
                Vec3 to = other != null ? other.position().add(0, other.getBbHeight() * 0.55, 0) : at;
                splashDrops(to, Vec3.ZERO, 6, 0.15f, 1f, 0.04f, owner, (int) (ticks * 0.7f));
            }
            case LiquidFx.PILLAR -> {
                debris(at, 8, 1.2f, 0);
                for (int i = 0; i < 26; i++) { // the column sheds heavy drops as it collapses
                    float a = R.nextFloat() * Mth.TWO_PI, r = s * (0.3f + 0.6f * R.nextFloat());
                    drop(at.add(Mth.cos(a) * r, v.aux() * (0.4 + 0.6 * R.nextFloat()), Mth.sin(a) * r),
                            new Vec3(Mth.cos(a) * 0.08, 0.05, Mth.sin(a) * 0.08), 0.06f + 0.05f * R.nextFloat(),
                            (int) (ticks * (0.6f + 0.3f * R.nextFloat())), owner);
                }
            }
            case LiquidFx.COLUMN -> {
                if (s < 0.5f) return; // thin lock beam: no liquid
                geyser(at, s, v.aux(), ticks, owner);
            }
            case LiquidFx.DRIP -> {
                if (ent instanceof LivingEntity le) drop(LiquidFx.handOf(le, 1f).add(0, -0.12, 0), new Vec3(0, -0.02, 0), 0.06f, 0, owner);
            }
            case LiquidFx.ABSORB -> { // arrival: a crown of drops falls into the pool at the feet
                if (ent != null) {
                    Vec3 feet = ent.position().add(0, 0.35, 0);
                    splashDrops(feet, Vec3.ZERO, 3, 0.1f, 1f, 0.035f, owner, (int) (ticks * 0.8f));
                }
            }
            case LiquidFx.STAFF -> { // planted staff melts: heavy drips along its length
                int w = (int) dir.x;
                Vec3 grip = ent != null ? ent.position().add(0, 1.3, 0) : at;
                for (int i = 0; i < 24; i++) {
                    Vec3 p = grip.lerp(at, R.nextFloat());
                    drop(p.add(randDir().scale(0.15)), new Vec3(0, -0.02, 0), 0.05f + 0.05f * R.nextFloat(),
                            w + 6 + R.nextInt(12), owner);
                }
                glow(at.add(0, 0.3, 0), 2.2f, 0.5f, 10, CRIMSON, w);
                GroundWave.add(at, 6f + 1.5f * (int) dir.y, 0.5f, 8, w);
            }
            case LiquidFx.FIST -> {
                int g = (int) dir.x;
                Vec3 from = ent instanceof LivingEntity le ? LiquidFx.handOf(le, 1f) : at.subtract(0, 0, 3);
                Vec3 pf = at.subtract(from);
                pf = pf.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : pf.normalize();
                Vec3 tip = from.add(pf.scale(Math.min(from.distanceTo(at), 6.0)));
                splashDrops(tip, pf, 26, 0.7f, 0.35f, 0.07f, owner, g + 3);   // liquid iron flung forward off the fist
                punchWind(from, at, g + 3);
                glow(tip, 2.6f, 0.55f, 12, CRIMSON, g + 3);
                glow(tip, 0.9f, 0.9f, 4, HOT, g + 3);
            }
            case LiquidFx.IMPACT -> {
                Vec3 d = dir.lengthSqr() > 1e-4 ? dir.normalize() : new Vec3(0, 0.3, 0);
                splashDrops(at, d.add(0, 0.25, 0), (int) (10 + 10 * s), 0.34f + 0.2f * s, 0.6f, 0.045f, owner, 0);
                glow(at, 0.7f * s + 0.3f, 0.5f, 6, CRIMSON, 0);
                glow(at, 0.18f * s + 0.08f, 0.85f, 2, HOT, 0);
                glint(at, 0.9f + 0.6f * s, 0);
                for (int i = 0; i < 10 + (int) (6 * s); i++) { // a fan of needles thrown back off the struck body
                    Vec3 refl = d.scale(-0.55).add(randDir().scale(0.7)).add(0, 0.35, 0).normalize();
                    spark(at, refl.scale(0.45 + 0.5 * R.nextFloat()), 0);
                }
                if (s >= 1f) {
                    debris(at, 4, 0.8f, 0);
                    light(at, 1.4f, 0.3f, 14, 0);
                }
            }
            default -> { }
        }
    }

    /** A mercury geyser: heavy drops shot up from the centre over the first 40% of its life; they rain back down. */
    static void geyser(Vec3 c, float radius, float height, int ticks, int owner) {
        float vy = (float) Math.sqrt(2 * GRAVITY * height * 0.75);
        int n = Math.min(70, 30 + (int) (height * 2.5f));
        for (int i = 0; i < n; i++) {
            float a = R.nextFloat() * Mth.TWO_PI, r = radius * 0.3f * R.nextFloat();
            float out = 0.04f + 0.1f * R.nextFloat();
            drop(c.add(Mth.cos(a) * r, 0.2, Mth.sin(a) * r),
                    new Vec3(Mth.cos(a) * out, vy * (0.65f + 0.4f * R.nextFloat()), Mth.sin(a) * out),
                    0.06f + 0.07f * R.nextFloat(), (int) (R.nextFloat() * ticks * 0.4f), owner);
        }
        debris(c, 10, 1.4f, 0);
        light(c, radius * 1.3f + 0.8f, 0.42f, ticks * 2, 0);
    }

    // ------------------------------------------------------------------ simulation
    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) {
            if (mc.level == null) {
                PS.clear();
                GroundWave.clear();
            }
            return;
        }
        soundBudget = 3;
        ClientLevel level = mc.level;
        hits(mc);
        GroundWave.tick(level);
        List<P> born = new ArrayList<>();
        PS.removeIf(p -> {
            p.age++;
            if (p.age <= 0) return false;
            if (p.age > p.life) return true;
            p.px = p.x;
            p.py = p.y;
            p.pz = p.z;
            return switch (p.type) {
                case DROP -> stepDrop(level, p, born);
                case SPLAT -> stepSplat(level, p);
                case DEBRIS -> {
                    stepDebris(level, p);
                    yield false;
                }
                case WIND -> {
                    double c = Math.cos(p.spin), sn = Math.sin(p.spin);
                    double vx = p.vx * c - p.vz * sn, vz = p.vx * sn + p.vz * c;
                    p.vx = vx * 0.93;
                    p.vy *= 0.93;
                    p.vz = vz * 0.93;
                    p.x += p.vx;
                    p.y += p.vy;
                    p.z += p.vz;
                    yield false;
                }
                case SPARK -> {
                    p.vy -= 0.03;
                    p.vx *= 0.94;
                    p.vy *= 0.94;
                    p.vz *= 0.94;
                    double nx = p.x + p.vx, ny = p.y + p.vy, nz = p.z + p.vz;
                    BlockPos hit = BlockPos.containing(nx, ny, nz);
                    if (p.vy < 0 && !mc.level.getBlockState(hit).getCollisionShape(mc.level, hit).isEmpty()) {
                        if (p.rest) yield true;       // second touch: it goes out
                        p.rest = true;                // first touch: one skip off the block, losing most of its speed
                        p.vy = -p.vy * 0.4;
                        p.vx *= 0.55;
                        p.vz *= 0.55;
                        ny = Math.floor(ny) + 1.01;
                    }
                    p.x = nx;
                    p.y = ny;
                    p.z = nz;
                    yield false;
                }
                case GLINT -> false;
                default -> false;
            };
        });
        if (PS.size() + born.size() <= CAP) PS.addAll(born);
    }

    private static VoxelShape solid(ClientLevel level, BlockPos bp) {
        return level.getBlockState(bp).getCollisionShape(level, bp);
    }

    /** Returns true when the drop is gone (became a splat). */
    private static boolean stepDrop(ClientLevel level, P p, List<P> born) {
        p.vy -= GRAVITY;
        p.vx *= 0.985;
        p.vy *= 0.985;
        p.vz *= 0.985;
        double nx = p.x + p.vx, ny = p.y + p.vy, nz = p.z + p.vz;
        BlockPos bp = BlockPos.containing(nx, ny, nz);
        VoxelShape sh = solid(level, bp);
        if (!sh.isEmpty()) {
            double top = bp.getY() + sh.max(Direction.Axis.Y);
            if (p.y >= top - 0.1 && p.vy < 0) { // landed on the block top
                Entity own = p.owner >= 0 ? level.getEntity(p.owner) : null;
                if (own != null && Math.abs(own.getY() - top) < 0.8) { // fell back into Kla's pool: it merges
                    double dx = own.getX() - nx, dz = own.getZ() - nz;
                    if (dx * dx + dz * dz < Math.pow(LiquidAura.poolRadius(p.owner) + 0.15, 2)) {
                        LiquidAura.agitate(p.owner, Math.min(0.6f, 0.15f + p.size * 3f));
                        sound(nx, top, nz, net.minecraft.sounds.SoundEvents.POINTED_DRIPSTONE_DRIP_LAVA_INTO_CAULDRON, 0.25f, 1.1f + R.nextFloat() * 0.4f);
                        return true;
                    }
                }
                sound(nx, top, nz, net.minecraft.sounds.SoundEvents.POINTED_DRIPSTONE_DRIP_LAVA, Math.min(0.45f, p.size * 6f), 0.8f + R.nextFloat() * 0.6f);
                P s = new P();
                s.type = SPLAT;
                s.x = s.px = nx;
                s.y = s.py = top + 0.012;
                s.z = s.pz = nz;
                s.size = Math.min(0.32f, p.size * 2.6f);
                s.life = 70 + R.nextInt(40);
                s.owner = p.owner;
                s.angle = R.nextFloat() * Mth.TWO_PI;
                born.add(s);
                double speed = Math.sqrt(p.vx * p.vx + p.vy * p.vy + p.vz * p.vz);
                if (speed > 0.45 && p.size > 0.045) { // crown: a few tiny beads bounce off
                    for (int k = 0; k < 2; k++) {
                        Vec3 r = randDir();
                        P b = new P();
                        b.type = DROP;
                        b.x = b.px = nx;
                        b.y = b.py = top + 0.05;
                        b.z = b.pz = nz;
                        b.vx = r.x * 0.12 + p.vx * 0.3;
                        b.vy = 0.12 + 0.1 * R.nextFloat();
                        b.vz = r.z * 0.12 + p.vz * 0.3;
                        b.size = p.size * 0.4f;
                        b.life = 30;
                        b.owner = p.owner;
                        born.add(b);
                    }
                }
                return true;
            }
            p.vx *= -0.25; // hit a wall: slide down it
            p.vz *= -0.25;
            nx = p.x;
            nz = p.z;
        }
        p.x = nx;
        p.y = ny;
        p.z = nz;
        return p.y < level.getMinBuildHeight() - 4;
    }

    /** Spreads on landing, then the puddle crawls back to its owner and is drawn in. Returns true when absorbed. */
    private static boolean stepSplat(ClientLevel level, P p) {
        Entity owner = p.owner >= 0 ? level.getEntity(p.owner) : null;
        if (owner != null && p.age > 14) {
            Vec3 to = owner.position().subtract(p.x, p.y, p.z).multiply(1, 0, 1);
            double d = to.length();
            if (d < Math.max(0.45, LiquidAura.poolRadius(p.owner) * 0.9) || d > 20) {
                LiquidAura.agitate(p.owner, 0.2f);
                return true;
            }
            double sp = Math.min(d, 0.03 + 0.012 * (p.age - 14));
            Vec3 step = to.scale(sp / d);
            double g = LiquidAura.groundAt(level, p.x + step.x, p.z + step.z, p.y + 0.3);
            if (!Double.isNaN(g) && Math.abs(g - p.y) < 1.1) {
                p.x += step.x;
                p.z += step.z;
                p.y = g + 0.012;
            } else if (p.age > 40) {
                return true;
            }
            p.size *= 0.992f;
        }
        return false;
    }

    private static void stepDebris(ClientLevel level, P p) {
        if (p.rest) return;
        p.vy -= 0.06;
        p.vx *= 0.98;
        p.vz *= 0.98;
        double nx = p.x + p.vx, ny = p.y + p.vy, nz = p.z + p.vz;
        BlockPos bp = BlockPos.containing(nx, ny - p.size * 0.5, nz);
        VoxelShape sh = solid(level, bp);
        if (!sh.isEmpty()) {
            double top = bp.getY() + sh.max(Direction.Axis.Y);
            if (p.y - p.size * 0.5 >= top - 0.15 && p.vy < 0) {
                if (p.vy < -0.15) sound(nx, top, nz, p.block.getSoundType().getHitSound(), 0.35f, 0.8f + R.nextFloat() * 0.4f);
                ny = top + p.size * 0.5;
                p.vy = -p.vy * 0.32;
                p.vx *= 0.55;
                p.vz *= 0.55;
                p.spin *= 0.5f;
                if (Math.abs(p.vy) < 0.07) {
                    p.rest = true;
                    p.vy = 0;
                }
            } else {
                p.vx *= -0.3;
                p.vz *= -0.3;
                nx = p.x;
                nz = p.z;
            }
        }
        p.x = nx;
        p.y = ny;
        p.z = nz;
        p.angle += p.spin;
    }

    // ------------------------------------------------------------------ rendering
    private static Vec3 pos(P p, float pt) {
        return new Vec3(Mth.lerp(pt, p.px, p.x), Mth.lerp(pt, p.py, p.y), Mth.lerp(pt, p.pz, p.z));
    }

    /** Mercury drops (stretched along velocity) and splats; drawn in the shaded liquid pass. */
    static void drawLiquid(VertexConsumer vc, PoseStack.Pose pose, Minecraft mc, float pt) {
        for (P p : PS) {
            if (p.age <= 0 || (p.type != DROP && p.type != SPLAT)) continue;
            Vec3 at = pos(p, pt);
            int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(at.x, at.y + 0.2, at.z));
            if (p.type == DROP) {
                Vec3 v = new Vec3(p.vx, p.vy, p.vz);
                double sp = v.length();
                Vec3 ax = sp < 1e-4 ? new Vec3(0, 1, 0) : v.scale(1 / sp);
                float len = p.size * (2f + Math.min(4f, (float) sp * 9f)); // motion stretch
                drop(vc, pose, at, ax, p.size, len, light);
            } else {
                float spread = LiquidFx.easeOut(Math.min(1f, (p.age + pt) / 4f));
                float fade = p.owner >= 0 ? 1f : 1f - Math.max(0f, (p.age + pt) / p.life - 0.6f) / 0.4f;
                splat(vc, pose, at, p.size * spread * fade, p.angle, p.age + pt, light);
            }
        }
    }

    /** Ellipsoid droplet: round head, tapered tail behind it. */
    private static void drop(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, Vec3 axis, float r, float len, int light) {
        int n = 9;
        Vec3[] pts = new Vec3[n];
        float[] rad = new float[n];
        for (int i = 0; i < n; i++) {
            float s = i / (n - 1f); // 0 = tail, 1 = head
            pts[i] = c.add(axis.scale((s - 0.8f) * len));
            float shape = s < 0.8f ? (float) Math.pow(s / 0.8f, 1.4) : Mth.sqrt(Math.max(0f, 1f - (s - 0.8f) / 0.2f * ((s - 0.8f) / 0.2f)));
            rad[i] = r * shape + 0.003f;
        }
        LiquidFx.tube(vc, pose, pts, rad, light, 255);
    }

    /** Domed puddle with a wobbling outline. */
    private static void splat(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, float r, float rot, float time, int light) {
        if (r < 0.02f) return;
        int n = 16;
        float h = Math.min(0.085f, r * 0.34f) * (1f + 0.08f * Mth.sin(time * 0.2f + rot * 3f)); // a dome, breathing
        Vec3 top = c.add(0, h, 0);
        Vec3 up = new Vec3(0, 1, 0);
        Vec3[] mid = new Vec3[n + 1], rim = new Vec3[n + 1], mn = new Vec3[n + 1], rn = new Vec3[n + 1];
        for (int i = 0; i <= n; i++) {
            float a = rot + i % n * Mth.TWO_PI / n;
            float w = 1f + 0.16f * Mth.sin(a * 3f + time * 0.15f) + 0.08f * Mth.sin(a * 5f - time * 0.1f);
            Vec3 d = new Vec3(Mth.cos(a), 0, Mth.sin(a));
            mid[i] = c.add(d.scale(r * w * 0.6)).add(0, h * 0.75, 0);
            rim[i] = c.add(d.scale(r * w)).add(0, 0.004, 0);
            mn[i] = new Vec3(d.x * 0.6, 1, d.z * 0.6).normalize();
            rn[i] = new Vec3(d.x * 2.2, 1, d.z * 2.2).normalize();
        }
        for (int i = 0; i < n; i++) {
            LiquidFx.vertex(vc, pose, top, up, 0.5f, 0f, light, 255);
            LiquidFx.vertex(vc, pose, mid[i], mn[i], 0.3f, 0.6f, light, 255);
            LiquidFx.vertex(vc, pose, mid[i + 1], mn[i + 1], 0.7f, 0.6f, light, 255);
            LiquidFx.vertex(vc, pose, top, up, 0.5f, 0f, light, 255);
            LiquidFx.vertex(vc, pose, mid[i], mn[i], 0.3f, 0.6f, light, 255);
            LiquidFx.vertex(vc, pose, rim[i], rn[i], 0.2f, 1f, light, 255);
            LiquidFx.vertex(vc, pose, rim[i + 1], rn[i + 1], 0.8f, 1f, light, 255);
            LiquidFx.vertex(vc, pose, mid[i + 1], mn[i + 1], 0.7f, 0.6f, light, 255);
        }
    }

    /** Tumbling chunks of real blocks. */
    static void drawDebris(PoseStack ps, MultiBufferSource buffers, Minecraft mc, float pt) {
        var br = mc.getBlockRenderer();
        for (P p : PS) {
            if (p.type != DEBRIS || p.age <= 0) continue;
            Vec3 at = pos(p, pt);
            float shrink = Math.min(1f, (p.life - p.age - pt) / 12f);
            if (shrink <= 0f) continue;
            float s = p.size * shrink;
            ps.pushPose();
            ps.translate(at.x, at.y, at.z);
            ps.mulPose(new Quaternionf().rotateAxis(p.angle + (p.rest ? 0 : p.spin * pt), (float) p.axis.x, (float) p.axis.y, (float) p.axis.z));
            ps.scale(s, s, s);
            ps.translate(-0.5, -0.5, -0.5);
            br.renderSingleBlock(p.block, ps, buffers, LevelRenderer.getLightColor(mc.level, BlockPos.containing(at)),
                    OverlayTexture.NO_OVERLAY);
            ps.popPose();
        }
    }

    /** Soft crimson halos, ground light and sparks (glow pass: full-bright, alpha blended). */
    static void drawGlow(VertexConsumer vc, PoseStack.Pose pose, Vec3 cam, float pt) {
        drawCasts(vc, pose, pt);
        for (P p : PS) {
            if (p.age <= 0) continue;
            float life = (p.age + pt) / p.life;
            if (life > 1f) continue;
            Vec3 at = pos(p, pt);
            switch (p.type) {
                case GLOW -> {
                    float a = p.peak * pop(p.age + pt, p.life);
                    billboard(vc, pose, at, p.size * (0.75f + 0.25f * Math.min(1f, life * 3f)), argb(a, p.color), cam);
                }
                case LIGHT -> {
                    float a = p.peak * pop(p.age + pt, p.life);
                    groundQuad(vc, pose, at, p.size * (0.8f + 0.2f * Math.min(1f, life * 4f)), argb(a, p.color));
                }
                case WIND -> {
                    Vec3 v = new Vec3(p.vx, p.vy, p.vz);
                    float a = 0.6f * (1f - life) * Math.min(1f, life * 6f);
                    Vec3 mid = at.subtract(v.scale(2.2)), tail = at.subtract(v.scale(5.0));
                    beam(vc, pose, mid, at, p.size, argb(a, AIR), cam);
                    beam(vc, pose, tail, mid, p.size * 0.7f, argb(a * 0.45f, AIR), cam);
                }
                case AIR_RING -> {
                    float u = LiquidFx.easeOut(life);
                    float r = p.size * (0.15f + 0.85f * u);
                    float a = p.peak * (1f - life) * (1f - life);
                    airRingQuads(vc, pose, at, new Vec3(p.vx, p.vy, p.vz), r, 0.12f + 0.5f * (1f - u) * Math.min(1f, p.size / 4f), argb(a, AIR));
                }
                case SPARK -> { // a needle stretched along its flight, cooling white -> gold -> orange -> crimson ember
                    int col = life < 0.12f ? 0xFFFFFF : life < 0.3f ? 0xFFE082 : life < 0.65f ? 0xFF7A1E : 0x8B1E0F;
                    Vec3 v = new Vec3(p.vx, p.vy, p.vz);
                    double sp = v.length();
                    Vec3 tail = sp < 1e-4 ? at : at.subtract(v.scale(Math.min(0.55, sp * 1.4) / sp)); // longer the faster, capped
                    float a = 1f - life * life;
                    beam(vc, pose, tail, at, p.size * 0.8f, argb(a, col), cam);
                    if (life < 0.35f) beam(vc, pose, tail.lerp(at, 0.5), at, p.size * 0.35f, argb(a, 0xFFFFFF), cam);
                    billboard(vc, pose, at, p.size * 3f, argb(0.22f * a, col), cam);
                }
                case GLINT -> { // a four-point star in screen space, flaring then pinching
                    float k = life < 0.25f ? life / 0.25f : 1f - (life - 0.25f) / 0.75f;
                    Vec3 to = cam.subtract(at).normalize();
                    Vec3 rt = to.cross(new Vec3(0, 1, 0));
                    rt = rt.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : rt.normalize();
                    Vec3 up = rt.cross(to).normalize();
                    Vec3 d1 = rt.scale(Mth.cos(p.angle)).add(up.scale(Mth.sin(p.angle))), d2 = rt.scale(-Mth.sin(p.angle)).add(up.scale(Mth.cos(p.angle)));
                    float len = p.size * (0.4f + 0.6f * k);
                    float w = 0.05f * p.size * k + 0.004f;
                    beam(vc, pose, at.subtract(d1.scale(len)), at.add(d1.scale(len)), w, argb(k, HOT), cam);
                    beam(vc, pose, at.subtract(d2.scale(len * 0.6)), at.add(d2.scale(len * 0.6)), w * 0.8f, argb(k, HOT), cam);
                    billboard(vc, pose, at, p.size * 0.5f * k, argb(0.5f * k, CRIMSON), cam);
                    billboard(vc, pose, at, p.size * 0.15f * k, argb(k, 0xFFFFFF), cam);
                }
                default -> { }
            }
        }
    }

    /** Fast attack, smooth decay. */
    static float pop(float age, float life) {
        float t = age / life;
        return t < 0.12f ? t / 0.12f : (float) Math.pow(1f - (t - 0.12f) / 0.88f, 1.6);
    }

    static int argb(float a, int rgb) {
        return (Mth.clamp((int) (a * 255), 0, 255) << 24) | (rgb & 0xFFFFFF);
    }

    /** Ink pass: lines are drawn wide and dark (lacquer under gold leaf), halos are skipped. */
    static boolean ink;

    static void billboard(VertexConsumer vc, PoseStack.Pose pose, Vec3 p, float size, int argb, Vec3 cam) {
        if (ink || (argb >>> 24) < 2 || size <= 0f) return;
        Vec3 toCam = cam.subtract(p).normalize();
        Vec3 right = toCam.cross(new Vec3(0, 1, 0));
        right = right.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : right.normalize();
        Vec3 up = right.cross(toCam).normalize();
        right = right.scale(size);
        up = up.scale(size);
        LiquidFx.tint = argb;
        LiquidFx.vertex(vc, pose, p.subtract(right).subtract(up), toCam, 0f, 0f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.vertex(vc, pose, p.add(right).subtract(up), toCam, 1f, 0f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.vertex(vc, pose, p.add(right).add(up), toCam, 1f, 1f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.vertex(vc, pose, p.subtract(right).add(up), toCam, 0f, 1f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.tint = 0xFFFFFFFF;
    }

    /** Camera-facing strip between a and b (sparks, beams); uses the centre row of the glow texture. */
    static void beam(VertexConsumer vc, PoseStack.Pose pose, Vec3 a, Vec3 b, float width, int argb, Vec3 cam) {
        if ((argb >>> 24) < 2) return;
        if (ink) {
            width = width * 2.2f + 0.008f;
            argb = (Math.min(255, (int) ((argb >>> 24) * 0.55f)) << 24) | 0x140802;
        }
        Vec3 d = b.subtract(a);
        Vec3 mid = a.add(d.scale(0.5));
        Vec3 side = d.cross(cam.subtract(mid));
        if (side.lengthSqr() < 1e-8) return;
        side = side.normalize().scale(width);
        Vec3 n = cam.subtract(mid).normalize();
        LiquidFx.tint = argb;
        LiquidFx.vertex(vc, pose, a.subtract(side), n, 0f, 0.5f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.vertex(vc, pose, a.add(side), n, 1f, 0.5f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.vertex(vc, pose, b.add(side), n, 1f, 0.5f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.vertex(vc, pose, b.subtract(side), n, 0f, 0.5f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.tint = 0xFFFFFFFF;
    }

    static void airRingQuads(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, Vec3 axis, float r, float w, int argb) {
        if ((argb >>> 24) < 2) return;
        Vec3 a = axis.cross(new Vec3(0, 1, 0));
        a = a.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : a.normalize();
        Vec3 b = a.cross(axis).normalize();
        int n = 48;
        LiquidFx.tint = argb;
        for (int i = 0; i < n; i++) {
            float a0 = i * Mth.TWO_PI / n, a1 = (i + 1) * Mth.TWO_PI / n;
            Vec3 d0 = a.scale(Mth.cos(a0)).add(b.scale(Mth.sin(a0))), d1 = a.scale(Mth.cos(a1)).add(b.scale(Mth.sin(a1)));
            LiquidFx.vertex(vc, pose, c.add(d0.scale(Math.max(0, r - w))), axis, 0f, 0.5f, LightTexture.FULL_BRIGHT, 255);
            LiquidFx.vertex(vc, pose, c.add(d0.scale(r + w)), axis, 1f, 0.5f, LightTexture.FULL_BRIGHT, 255);
            LiquidFx.vertex(vc, pose, c.add(d1.scale(r + w)), axis, 1f, 0.5f, LightTexture.FULL_BRIGHT, 255);
            LiquidFx.vertex(vc, pose, c.add(d1.scale(Math.max(0, r - w))), axis, 0f, 0.5f, LightTexture.FULL_BRIGHT, 255);
        }
        LiquidFx.tint = 0xFFFFFFFF;
    }

    static void groundQuad(VertexConsumer vc, PoseStack.Pose pose, Vec3 c, float r, int argb) {
        if ((argb >>> 24) < 2) return;
        Vec3 up = new Vec3(0, 1, 0);
        LiquidFx.tint = argb;
        LiquidFx.vertex(vc, pose, c.add(-r, 0, -r), up, 0f, 0f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.vertex(vc, pose, c.add(-r, 0, r), up, 0f, 1f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.vertex(vc, pose, c.add(r, 0, r), up, 1f, 1f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.vertex(vc, pose, c.add(r, 0, -r), up, 1f, 0f, LightTexture.FULL_BRIGHT, 255);
        LiquidFx.tint = 0xFFFFFFFF;
    }

    /** Halos strung along a polyline (glowing edges, veins). */
    static void haloAlong(VertexConsumer vc, PoseStack.Pose pose, Vec3[] pts, int step, float size, int argb, Vec3 cam) {
        for (int i = step / 2; i < pts.length; i += step) {
            float u = i / (float) Math.max(1, pts.length - 1);
            billboard(vc, pose, pts[i], size * (0.4f + 0.6f * Mth.sin(Mth.PI * u)), argb, cam);
        }
    }
}
