package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.ints.Int2FloatOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Quaternionf;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import net.schwarz.remanaoriginssch.neoforge.logic.Anon;
import net.schwarz.remanaoriginssch.neoforge.power.AnonPower;

/**
 * Anon, the World-Bearer: a tectonic god in sacred dark gilt. Weight is shown with the world itself (real blocks heaving,
 * bedrock torn loose and orbiting, fissures, dust); sanctity with antique gold script and imperial jade light.
 * <ul>
 * <li>bearing the world: a yantra sunburst halo behind the spine, bedrock orbiting, the ground fissuring, gold leaf drawn up</li>
 * <li>earth stomp: the air implodes, a great yantra burns into the ground, the land heaves, stone erupts</li>
 * <li>dam shell: runic bedrock monoliths bound by gold chains; each blow flares the chains and drives a shock into the earth</li>
 * <li>tectonic shift: a continental fault runs outward, stone spikes, steam and embers along it, a gold dust storm behind</li>
 * <li>become Anon: a colossal ethereal Pla Anon dives across the heavens, then swims the sky above its titan bearer</li>
 * <li>blessing of the earth: a pillar of light, monoliths snap round the fallen into a cocoon, then burst with jade life</li>
 * </ul>
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class AnonFx {
    static final int GOLD = 0xF0B428, GOLD_HOT = 0xFFF0B0, LACQUER = 0x5A3805, JADE = 0x34E8A0, JADE_SOUL = 0x4FE0C8, BEDROCK = 0x1E1A18, ASH = 0x8A8075;

    private record Ev(FxNet.Vfx v, long start) {}

    /** A staged moment that outlives its packet. */
    private record Show(int type, Vec3 c, long start, int ticks, float size, int entity, Vec3 dir) {}

    private static final int TIDE = 0, BURST = 1, COCOON = 2, TAIL = 3;

    /** A fault in the ground: jagged gold-lit branches racing outward, cooling to ash. */
    private record Crack(Vec3 c, Vec3[][] branches, long start, float speed, float reach, int life, float width) {}

    /** A column of real rock thrust up by the quake. */
    private record Spike(Vec3 at, BlockState state, int light, long start, float height, float size, float tilt) {}

    private static final List<Ev> EVENTS = new ArrayList<>();
    private static final List<Show> SHOWS = new ArrayList<>();
    private static final List<Crack> CRACKS = new ArrayList<>();
    private static final List<Spike> SPIKES = new ArrayList<>();
    private static final Int2ObjectOpenHashMap<FxNet.AnSync> SYNC = new Int2ObjectOpenHashMap<>();
    private static final Int2LongOpenHashMap DAM_START = new Int2LongOpenHashMap(), DAM_HIT = new Int2LongOpenHashMap(), FORM_START = new Int2LongOpenHashMap();
    private static final Int2FloatOpenHashMap DAM_HEAT = new Int2FloatOpenHashMap(), LIFT = new Int2FloatOpenHashMap();
    private static final Int2IntOpenHashMap CRACKED = new Int2IntOpenHashMap(), LAST_ST = new Int2IntOpenHashMap();
    private static final Int2FloatOpenHashMap CEIL = new Int2FloatOpenHashMap(); // open air above each bearer (99 = the sky)
    private static final Int2LongOpenHashMap THUD = new Int2LongOpenHashMap();    // when the last stack came down
    private static float LA = 1f;                                                 // alpha for the leviathan pass
    private static long hudFlash;
    private static final Int2ObjectOpenHashMap<Vec3> FORM_DIR = new Int2ObjectOpenHashMap<>();
    private static FxNet.AnSync mine = new FxNet.AnSync(-1, 0, 0, 0);
    private static boolean sentHeld;
    static boolean fakeHeld; // test harness only
    private static int sendTimer;

    private static final Vec3 Y = new Vec3(0, 1, 0);
    private static final BlockState MONOLITH = Blocks.CHISELED_DEEPSLATE.defaultBlockState();

    private AnonFx() {}

    // ================================================================== the textured layer (Effekseer-style sprites)
    private static ResourceLocation fx(String n) {
        return ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "textures/fx/" + n + ".png");
    }

    // a soft ring, a sharp broken shock ring, a starry scrolling aura, a jagged crescent, a 4x4 smoke flipbook, a bloom, a 2x2 impact-star flipbook
    private static final ResourceLocation[] TEX = {fx("an_circle"), fx("an_ring"), fx("an_aura"), fx("an_slash"), fx("an_smoke"), fx("an_glow"), fx("an_spark"), fx("kla_crater")};
    static final int X_CIRCLE = 0, X_RING = 1, X_AURA = 2, X_SLASH = 3, X_SMOKE = 4, X_GLOW = 5, X_SPARK = 6, X_CRATER = 7;
    static final int FLAT = 0, BILL = 1, STAND = 2;

    /** One textured sprite: flat on the ground, facing the camera, or standing facing {@code face}; flipbooks run over its life. */
    private record Sprite(int tex, int mode, Vec3 pos, Vec3 vel, Vec3 face, float s0, float s1, float rot, float rotV, long start, int life,
                          int col, float a0, int grid, int frames) {}

    private static final List<Sprite> SPRITES = new ArrayList<>();

    static void sprite(int tex, int mode, Vec3 pos, Vec3 vel, Vec3 face, float s0, float s1, float rot, float rotV, int delay, int life, int col, float a,
                               int grid, int frames) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || SPRITES.size() > 600) return;
        SPRITES.add(new Sprite(tex, mode, pos, vel, face, s0, s1, rot, rotV, mc.level.getGameTime() + delay, life, col, a, grid, frames));
    }

    /** A shock ring lying on the ground, expanding from r0 to r1. */
    static void ring(int tex, Vec3 c, float r0, float r1, int delay, int life, int col, float a) {
        sprite(tex, FLAT, c.add(0, 0.08, 0), Vec3.ZERO, Y, r0, r1, LiquidFx.rnd((int) (c.x * 7 + c.z * 13), delay) * Mth.TWO_PI, 0.02f, delay, life, col, a, 1, 1);
    }

    static void bloom(Vec3 c, float size, int delay, int life, int col, float a) {
        sprite(X_GLOW, BILL, c, Vec3.ZERO, Y, size * 0.6f, size, 0f, 0f, delay, life, col, a, 1, 1);
    }

    static void spark(Vec3 c, float size, int delay, int life, int col) {
        sprite(X_SPARK, BILL, c, Vec3.ZERO, Y, size * 0.7f, size * 1.2f, LiquidFx.rnd((int) (c.x * 31), delay) * Mth.TWO_PI, 0f, delay, life, col, 1f, 2, 4);
    }

    /** Soft dust and smoke: animated puffs that swell, drift and thin out. */
    private static void smoke(Vec3 c, Vec3 vel, float s0, float s1, int delay, int life, int col, float a, int seed) {
        sprite(X_SMOKE, BILL, c, vel, Y, s0 * 0.7f, s1 * 0.65f, LiquidFx.rnd(seed, 1) * Mth.TWO_PI, (LiquidFx.rnd(seed, 2) - 0.5f) * 0.03f, delay, life, col, a * 0.6f, 4, 15);
    }

    /** A ring of smoke puffs rolling out (or in) across the ground. */
    private static void smokeRing(ClientLevel level, Vec3 c, float r0, float r1, float speed, int n, float s0, float s1, int delay, int life, int col, float a, int seed) {
        for (int i = 0; i < n; i++) {
            float ang = (i + LiquidFx.rnd(seed, i)) * Mth.TWO_PI / n, r = r0 + (r1 - r0) * LiquidFx.rnd(seed, i + 50);
            Vec3 p = c.add(Mth.cos(ang) * r, 0, Mth.sin(ang) * r);
            double g = FxPhysics.groundBelow(level, p.add(0, 3, 0));
            smoke(new Vec3(p.x, (Double.isNaN(g) ? c.y : g) + s0 * 0.4, p.z), new Vec3(Mth.cos(ang) * speed, 0.01, Mth.sin(ang) * speed),
                    s0, s1, delay + (int) (3 * LiquidFx.rnd(seed, i + 90)), life, col, a, seed + i);
        }
    }

    /** A textured quad around {@code p} on the plane (U, V), with the sub-rectangle (u0, v0)-(u1, v1) of its texture. */
    private static void texQuad(VertexConsumer vc, PoseStack.Pose pose, Vec3 p, Vec3 U, Vec3 V, float u0, float v0, float u1, float v1, int argb, int light) {
        Vec3 n = U.cross(V);
        n = n.lengthSqr() < 1e-6 ? Y : n.normalize();
        LiquidFx.tint = argb;
        LiquidFx.vertex(vc, pose, p.subtract(U).subtract(V), n, u0, v1, light, 255);
        LiquidFx.vertex(vc, pose, p.add(U).subtract(V), n, u1, v1, light, 255);
        LiquidFx.vertex(vc, pose, p.add(U).add(V), n, u1, v0, light, 255);
        LiquidFx.vertex(vc, pose, p.subtract(U).add(V), n, u0, v0, light, 255);
        LiquidFx.tint = 0xFFFFFFFF;
    }

    private static void drawSprites(VertexConsumer vc, PoseStack.Pose pose, int tex, Minecraft mc, long now, float pt, Vec3 cam) {
        for (Sprite sp : SPRITES) {
            if (sp.tex != tex) continue;
            float age = now - sp.start + pt;
            if (age < 0 || age > sp.life) continue;
            float t = age / sp.life;
            float size = Mth.lerp(LiquidFx.easeOut(t), sp.s0, sp.s1);
            float a = sp.a0 * Math.min(1f, t * 10f) * (float) Math.pow(1f - t, 1.3);
            Vec3 p = sp.pos.add(sp.vel.scale(age * (1f - 0.45f * t)));
            float r = sp.rot + sp.rotV * age, cr = Mth.cos(r), sr = Mth.sin(r);
            Vec3 U, V;
            if (sp.mode == FLAT) {
                U = new Vec3(cr, 0, sr);
                V = new Vec3(-sr, 0, cr);
            } else if (sp.mode == BILL) {
                Vec3 to = cam.subtract(p).normalize(), rt = to.cross(Y);
                rt = rt.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : rt.normalize();
                Vec3 up = rt.cross(to).normalize();
                U = rt.scale(cr).add(up.scale(sr));
                V = up.scale(cr).subtract(rt.scale(sr));
            } else {
                Vec3 side = sp.face.cross(Y);
                side = side.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : side.normalize();
                U = side.scale(cr).add(Y.scale(sr));
                V = Y.scale(cr).subtract(side.scale(sr));
            }
            int f = Math.min(sp.frames - 1, (int) (t * sp.frames)), g = sp.grid;
            float u0 = (f % g) / (float) g, v0 = (f / g) / (float) g, d = 1f / g;
            int light = tex == X_SMOKE ? LevelRenderer.getLightColor(mc.level, BlockPos.containing(p)) : LightTexture.FULL_BRIGHT;
            texQuad(vc, pose, p, U.scale(size), V.scale(size), u0, v0, u0 + d, v0 + d, FxPhysics.argb(a, sp.col), light);
        }
    }

    /** The dam's energy curtains: starry gold aura scrolling up between the monoliths, flaring white at each blow. */
    private static void damCurtains(VertexConsumer vc, PoseStack.Pose pose, Minecraft mc, long now, float pt, float time) {
        for (var pl : mc.level.players()) {
            FxNet.AnSync s = SYNC.get(pl.getId());
            if (s == null || (s.flags() & Anon.F_SHELL) == 0) continue;
            int id = pl.getId();
            Vec3 c = pl.getPosition(pt);
            float sc = pl.getBbHeight() / 1.8f, jolt = damJolt(id, now, pt), heat = Math.min(1f, DAM_HEAT.get(id) / 40f), h = 2.3f * sc;
            for (int layer = 0; layer < 2; layer++) {
                float scroll = 0.25f + 0.25f * Mth.sin(time * (layer == 0 ? 0.03f : -0.045f));
                int col = jolt > 0.2f ? 0xFFFFFF : layer == 0 ? GOLD : JADE;
                float a = (layer == 0 ? 0.45f + 0.3f * heat : 0.25f) + 0.5f * jolt;
                for (int i = 0; i < 6; i++) {
                    int j = (i + 1) % 6;
                    damSpin(id, pt);
                    Vec3 bi = damStone(c, sc, i, time, damRise(id, i, now, pt), jolt), bj = damStone(c, sc, j, time, damRise(id, j, now, pt), jolt);
                    Vec3 mid = bi.lerp(bj, 0.5).add(0, h * 0.5, 0), U = bj.subtract(bi).scale(0.5), V = new Vec3(0, h * 0.5, 0);
                    texQuad(vc, pose, mid, U, V, layer * 0.5f, scroll, layer * 0.5f + 0.5f, scroll + 0.5f, FxPhysics.argb(Math.min(1f, a), col), LightTexture.FULL_BRIGHT);
                }
            }
        }
    }

    /** Tectonic Shift's crests: jagged crescents of light standing all along the running front, surging outward. */
    private static void tideCrests(VertexConsumer vc, PoseStack.Pose pose, long now, float pt) {
        for (Show sh : SHOWS) {
            if (sh.type != TIDE) continue;
            float age = now - sh.start + pt, front = (age - 6f) * 1.1f;
            if (front < 0.8f || front > sh.size) continue;
            float fall = front / sh.size, a = (1f - fall) * Math.min(1f, front);
            int n = Mth.clamp((int) (front * 1.3f), 8, 40);
            for (int i = 0; i < n; i++) {
                float ang = (i + 0.4f * LiquidFx.rnd(sh.entity, i)) * Mth.TWO_PI / n;
                Vec3 out = new Vec3(Mth.cos(ang), 0, Mth.sin(ang)), tan = new Vec3(-Mth.sin(ang), 0, Mth.cos(ang));
                float sz = (1.6f + 0.6f * LiquidFx.rnd(sh.entity, i + 40)) * (1f - 0.55f * fall);
                Vec3 p = sh.c.add(out.scale(front)).add(0, sz * 0.75, 0);
                // the crescent stands facing outward, its horns forward: the face of a breaking wave
                float near = Mth.clamp(((float) p.distanceTo(LiquidFx.cam) - 3f) / 6f, 0f, 1f); // a crest sweeping past the camera must not fill the view
                if (near <= 0.01f) continue;
                texQuad(vc, pose, p, tan.scale(sz), Y.scale(sz), 0f, 0f, 1f, 1f, FxPhysics.argb(0.6f * a * near, GOLD), LightTexture.FULL_BRIGHT);
            }
        }
    }

    /** The front's own ring of fire across the land, the shock ring texture laid at the front's radius. */
    private static void tideRing(VertexConsumer vc, PoseStack.Pose pose, long now, float pt) {
        for (Show sh : SHOWS) {
            if (sh.type != TIDE) continue;
            float age = now - sh.start + pt, front = (age - 6f) * 1.1f;
            if (front < 0.8f || front > sh.size) continue;
            float a = 1f - front / sh.size;
            texQuad(vc, pose, sh.c.add(0, 0.12, 0), new Vec3(front * 1.05, 0, 0), new Vec3(0, 0, front * 1.05), 0f, 0f, 1f, 1f, FxPhysics.argb(0.85f * a, GOLD), LightTexture.FULL_BRIGHT);
        }
    }

    /** The leviathan's wake: a ribbon of scrolling starry aura streaming behind it, jade and gold. */
    private static void leviathanWake(VertexConsumer vc, PoseStack.Pose pose, Minecraft mc, long now, float pt, float time, Vec3 cam) {
        for (var pl : mc.level.players()) {
            FxNet.AnSync s = SYNC.get(pl.getId());
            if (s == null || (s.flags() & Anon.F_FORM) == 0) continue;
            Vec3[] S = leviathan(pl, pt, time, now);
            float k = underground(pl) ? 1.5f : 3.4f, scroll = 0.25f + 0.25f * Mth.sin(time * 0.05f);
            for (int i = FISH_N / 3; i < FISH_N - 1; i++) {
                Vec3 a = S[i], b = S[i + 1], d = b.subtract(a);
                Vec3 side = d.cross(cam.subtract(a.lerp(b, 0.5)));
                if (side.lengthSqr() < 1e-8) continue;
                float u = (i - FISH_N / 3f) / (FISH_N * 2f / 3f), w = k * (0.9f - 0.5f * u);
                side = side.normalize().scale(w);
                int col = FxPhysics.argb(0.5f * (1f - u) * LA, i % 2 == 0 ? JADE : GOLD);
                Vec3 mid = a.lerp(b, 0.5);
                texQuad(vc, pose, mid, side, d.scale(0.55), 0f, scroll + u * 0.5f, 1f, scroll + u * 0.5f + 0.05f, col, LightTexture.FULL_BRIGHT);
            }
        }
    }

    public static void onSync(FxNet.AnSync s) {
        Minecraft mc0 = Minecraft.getInstance();
        if (mc0.player != null && s.entityId() == mc0.player.getId()) Anon.clientBurrow = (s.flags() & Anon.F_BURROW) != 0; // gameplay, not VFX
        if (!ClientFx.ANON_LS_VFX) return; // drives only the aura / leviathan / HUD visuals
        SYNC.put(s.entityId(), s);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && s.entityId() == mc.player.getId()) mine = s;
    }

    private static boolean near(Vec3 at) {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.player.distanceToSqr(at) < 28 * 28;
    }

    /** First-person arm glow: 0 none, 1 bearing the world, 2 the titan form. */
    static int armState(int id) {
        FxNet.AnSync s = SYNC.get(id);
        if (s == null) return 0;
        return (s.flags() & Anon.F_FORM) != 0 ? 2 : (s.flags() & Anon.F_BEARING) != 0 ? 1 : 0;
    }

    /** A spreading ring of foam on water. */
    static void foam(Vec3 c, float r) {
        ring(X_CIRCLE, c, 0.3f, r, 0, 14, 0xE8F4FF, 0.8f);
    }

    private static Entity ent(int id) {
        Minecraft mc = Minecraft.getInstance();
        return id >= 0 && mc.level != null ? mc.level.getEntity(id) : null;
    }

    private static BlockState groundState(ClientLevel level, Vec3 at) {
        BlockState st = level.getBlockState(BlockPos.containing(at.x, at.y - 0.5, at.z));
        return st.isAir() || st.getRenderShape() != RenderShape.MODEL ? Blocks.STONE.defaultBlockState() : st;
    }

    // ================================================================== events
    static void spawn(FxNet.Vfx v) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        long now = mc.level.getGameTime();
        Vec3 at = new Vec3(v.x(), v.y(), v.z());
        int s = v.seed();
        switch (v.kind()) {
            case Anon.STOMP_FX -> { // the air implodes, a yantra burns into the earth, the land heaves and stone erupts
                for (int r = 0; r < 8; r++) { // gold lightning races in along the ground from the rim to the foot
                    double ra = r * Math.PI / 4 + LiquidFx.rnd(s, r) * 0.4;
                    ArkomFx.spell(ArkomFx.ARCS, -1, at.add(Math.cos(ra) * 8, 0.3, Math.sin(ra) * 8), at.add(0, 0.3, 0), 1f, 8, 0, GOLD, GOLD_HOT, s + 30 + r);
                }
                ArkomFx.spell(ArkomFx.VACUUM, -1, at, Vec3.ZERO, 14f, 20, 0, ASH, GOLD, s);
                Atmosphere.on(new FxNet.Cinematic(FxNet.Cinematic.PUSH, 0.05f, 5));          // anticipation: the view draws in
                ring(X_CIRCLE, at, 10f, 0.8f, 0, 4, ASH, 0.6f);                               // the air sucked in
                Atmosphere.negative(2, 2);                                                    // impact frame
                Atmosphere.distort(at, 15f, 1.1f, 14, 2, Atmosphere.SHOCK);                    // the sonic boom bends the air
                FxPhysics.darkLight(at.add(0, 1, 0), 10f, GOLD, 20);
                spark(at.add(0, 0.6, 0), 4.5f, 2, 6, GOLD_HOT);                               // core flash
                bloom(at.add(0, 0.5, 0), 4.5f, 2, 5, GOLD, 0.55f);
                ring(X_RING, at, 0.8f, 15f, 2, 11, GOLD_HOT, 1f);                             // the main shock
                ring(X_CIRCLE, at, 0.6f, 9f, 2, 16, GOLD, 0.9f);
                smokeRing(mc.level, at, 1.2f, 3f, 0.2f, 22, 1.1f, 3.2f, 6, 34, 0xC8B8A0, 0.75f, s + 9); // lingering dust
                ArkomFx.spell(ArkomFx.YANTRA, -1, at, Vec3.ZERO, 8f, 60, 0, GOLD, GOLD_HOT, s + 1);
                DecalFx.add(at, 7f, 60, 0, true, s + 2);
                GroundWave.add(at, 14f, 0.9f, 10, 0);
                dust(mc.level, at, 10f, 14f, -0.5f, 0.02f, 50, 0.5f, s + 3); // dragged in...
                FxPhysics.debris(at.add(0, 0.2, 0), 26, 1.6f, 3);              // ...then the stone erupts
                dust(mc.level, at, 0.5f, 2.5f, 0.55f, 0.05f, 40, 0.55f, s + 4); // and a dense ring of dust rolls out
                cracks(mc.level, at, 10, 7f, 1.8f, 2, 60, 0.07f, s + 5);
                ArkomFx.burst(ArkomFx.M_GLYPH, at.add(0, 0.4, 0), 14, 6f, 0.05f, 0.32f, 50, GOLD, s + 20); // script lifting off the burned yantra
                FxPhysics.light(at, 9f, 0.8f, 22, 0);
            }
            case Anon.STUN, Anon.PULL -> EVENTS.add(new Ev(v, now));
            case Anon.DAM_FX -> {
                if (v.scale() < 0) { // a blow is swallowed: the chains flare and the shock is driven down into the earth
                    DAM_HEAT.addTo(v.entityId(), v.aux());
                    DAM_HIT.put(v.entityId(), now);
                    Entity e = ent(v.entityId());
                    if (e != null) {
                        FxPhysics.glint(e.position().add(0, e.getBbHeight() * 0.6, 0), 1.2f + Math.min(1.5f, v.aux() * 0.08f), 0);
                        GroundWave.add(e.position(), 4f, 0.3f, 5, 0);
                        ring(X_CIRCLE, e.position(), 0.4f, 3.6f, 0, 8, 0xFFFFFF, 0.9f); // the blow driven down into the bedrock
                        spark(e.position().add(0, e.getBbHeight() * 0.6, 0), 1.6f, 0, 5, GOLD_HOT);
                        dust(mc.level, e.position(), 0.6f, 1.4f, 0.3f, 0.01f, 12, 0.3f, s);
                    }
                } else {
                    DAM_START.put(v.entityId(), now);
                    DAM_HEAT.remove(v.entityId());
                    EVENTS.add(new Ev(v, now));
                    GroundWave.add(at, 4f, 0.45f, 6, 0);
                    FxPhysics.debris(at.add(0, 0.2, 0), 14, 0.9f, 0);
                    ring(X_RING, at, 0.5f, 4.5f, 0, 10, GOLD, 0.9f);
                    smokeRing(mc.level, at, 1.5f, 2.2f, 0.06f, 12, 0.8f, 1.8f, 0, 26, 0xB0A490, 0.6f, s + 5);
                    ArkomFx.spell(ArkomFx.YANTRA, v.entityId(), at, Vec3.ZERO, 3f, v.ticks() + 10, 0, GOLD, GOLD_HOT, s + 1);
                    FxPhysics.light(at, 5f, 0.5f, 16, 0);
                }
            }
            case Anon.DAM_END -> { // the bastion breaks: monoliths blasted outward, a gold shock disc, the ground thrown up
                for (int r = 0; r < 6; r++) { // the stored blows discharge as lightning thrown outward
                    double ra = r * Math.PI / 3;
                    ArkomFx.spell(ArkomFx.ARCS, -1, at.add(0, 1, 0), at.add(Math.cos(ra) * 7, 0.4, Math.sin(ra) * 7), 1f, 8, 0, GOLD, GOLD_HOT, s + 30 + r);
                }
                ArkomFx.spell(ArkomFx.IMPACT_LINES, -1, at.add(0, 1, 0), new Vec3(0, 1, 0), 4f, 7, 0, GOLD, GOLD_HOT, s + 40);
                SHOWS.add(new Show(BURST, at, now, 24, Math.min(1f, v.aux() / 40f), v.entityId(), Vec3.ZERO));
                DAM_START.remove(v.entityId());
                DAM_HEAT.remove(v.entityId());
                GroundWave.add(at, v.scale(), 0.7f, 9, 0);
                FxPhysics.debris(at.add(0, 0.5, 0), 30, 1.5f, 0);
                ring(X_RING, at, 1f, 13f, 0, 12, GOLD_HOT, 1f);
                Atmosphere.distort(at, 13f, 1.2f, 14, 0, Atmosphere.SHOCK);
                FxPhysics.darkLight(at.add(0, 1, 0), 9f, GOLD_HOT, 16);
                if (near(at)) SoundFx.tinnitus(0);
                ring(X_CIRCLE, at, 1f, 8f, 0, 18, GOLD, 0.9f);
                spark(at.add(0, 1, 0), 6f, 0, 6, 0xFFFFFF);
                ArkomFx.burst(ArkomFx.M_GLYPH, at.add(0, 1.2, 0), 12, 2f, 0.12f, 0.3f, 40, GOLD, s + 21); // the monoliths' runes torn loose
                bloom(at.add(0, 1, 0), 10f, 0, 5, 0xFFFFFF, 0.9f);
                smokeRing(mc.level, at, 1.5f, 3f, 0.25f, 26, 1.2f, 3.4f, 2, 36, 0xC8B8A0, 0.75f, s + 7);
                dust(mc.level, at, 1f, 2f, 0.6f, 0.04f, 40, 0.5f, s + 1);
                FxPhysics.glint(at.add(0, 1, 0), 2.5f, 0);
                FxPhysics.light(at, 9f, 0.9f, 14, 0);
            }
            case Anon.TECTONIC_FX -> { // a continental fault runs outward: heaving rings, stone spikes, steam and embers
                for (int r = 0; r < 6; r++) { // in the breath before, the earth's lightning gathers into the titan
                    double ra = r * Math.PI / 3 + 0.3;
                    ArkomFx.spell(ArkomFx.ARCS, -1, at.add(Math.cos(ra) * 6, 0.3, Math.sin(ra) * 6), at.add(0, 1.2, 0), 1f, 7, 0, GOLD, GOLD_HOT, s + 30 + r);
                }
                ArkomFx.spell(ArkomFx.IMPACT_LINES, -1, at.add(0, 0.5, 0), new Vec3(0, 1, 0), 5f, 7, 6, GOLD, GOLD_HOT, s + 40);
                SHOWS.add(new Show(TIDE, at, now, 42, v.scale(), v.entityId(), Vec3.ZERO));
                for (int k = 0; k < 3; k++) GroundWave.add(at, 14f, 0.9f - 0.2f * k, 13, 6 + k * 7);
                cracks(mc.level, at, 18, v.scale() - 2f, 1.1f, 6, 90, 0.1f, s + 6);
                spikes(mc.level, at, 3f, v.scale() - 4f, 6, 1.1f, s);
                ArkomFx.spell(ArkomFx.YANTRA, -1, at, Vec3.ZERO, 5f, 50, 0, GOLD, GOLD_HOT, s + 1);
                Atmosphere.on(new FxNet.Cinematic(FxNet.Cinematic.PUSH, 0.06f, 7));
                Atmosphere.distort(at, 30f, 1.3f, 26, 6, Atmosphere.SHOCK);
                FxPhysics.darkLight(at.add(0, 1, 0), 12f, GOLD, 30);
                if (near(at)) {
                    SoundFx.droneFor(0.9f, 6); // a sub-bass swell as the plates load
                    SoundFx.silence(3, 3); // the world goes quiet for the breath before the plates shift
                    SoundFx.tinnitus(6);
                }
                bloom(at.add(0, 1, 0), 3f, 0, 8, GOLD, 0.5f);                                 // the breath before
                spark(at.add(0, 0.8, 0), 5f, 6, 6, GOLD_HOT);
                bloom(at.add(0, 0.8, 0), 9f, 6, 6, GOLD, 0.8f);
                ring(X_CIRCLE, at, 1f, 10f, 6, 14, GOLD_HOT, 0.9f);
                dust(mc.level, at, 0.8f, 2.5f, 0.06f, 0.03f, 30, 0.35f, s + 2); // the breath before: dust lifting off the ground
                FxPhysics.light(at, 12f, 0.8f, 30, 6);
            }
            case Anon.FORM_FX -> { // the titan rises and the leviathan dives across the heavens
                ArkomFx.spell(ArkomFx.ARCS, -1, at.add(0, 30, 0), at.add(0, 1, 0), 1f, 9, 0, JADE, GOLD_HOT, s + 30);   // heaven strikes the bearer
                ArkomFx.spell(ArkomFx.ARCS, -1, at.add(3, 28, -2), at.add(0, 1, 0), 1f, 7, 2, GOLD, GOLD_HOT, s + 31);
                ArkomFx.spell(ArkomFx.SKYSPLIT, -1, at, new Vec3(1, 0, 0.2), 60f, 70, 1, JADE, GOLD_HOT, s + 32);      // and the sky opens for the leviathan
                FORM_START.put(v.entityId(), now);
                Entity fe = ent(v.entityId());
                float yaw = fe != null ? fe.getYRot() * Mth.DEG_TO_RAD : 0f;
                FORM_DIR.put(v.entityId(), new Vec3(-Mth.cos(yaw), 0, -Mth.sin(yaw)));
                Atmosphere.negative(3, 0); // the world holds its breath
                Atmosphere.distort(at, 20f, 1.2f, 20, 1, Atmosphere.SHOCK);
                FxPhysics.darkLight(at.add(0, 1.5, 0), 12f, JADE, 40);
                spark(at.add(0, 1, 0), 6f, 0, 6, JADE);
                bloom(at.add(0, 1, 0), 12f, 0, 8, GOLD, 0.9f);
                ring(X_RING, at, 1f, 16f, 1, 14, GOLD_HOT, 1f);
                ring(X_CIRCLE, at, 1f, 10f, 3, 20, JADE, 0.8f);
                smokeRing(mc.level, at, 1.5f, 4f, 0.28f, 30, 1.3f, 3.8f, 2, 40, 0xC8B8A0, 0.75f, s + 9);
                GroundWave.add(at, 12f, 0.8f, 14, 2);
                FxPhysics.debris(at.add(0, 0.2, 0), 30, 1.6f, 2);
                ArkomFx.spell(ArkomFx.YANTRA, -1, at, Vec3.ZERO, 7f, 80, 0, GOLD, GOLD_HOT, s);
                ArkomFx.rubble(at, 5f, 6, 26, s + 1);
                dust(mc.level, at, 1f, 4f, 0.45f, 0.08f, 50, 0.55f, s + 2);
                FxPhysics.light(at, 10f, 0.8f, 40, 0);
            }
            case Anon.FORM_END -> {
                FORM_START.remove(v.entityId());
                GroundWave.add(at, 6f, 0.4f, 8, 0);
                dust(mc.level, at, 0.5f, 2f, 0.3f, 0.05f, 24, 0.4f, s);
            }
            case Anon.REVIVE -> { // a pillar of light, the monoliths close round the fallen, then burst with jade life
                ArkomFx.spell(ArkomFx.ARCS, -1, at.add(0, 26, 0), at.add(0, 1, 0), 1f, 8, 22, GOLD, GOLD_HOT, s + 30);
                SHOWS.add(new Show(COCOON, at, now, 46, 1f, v.entityId(), Vec3.ZERO));
                bloom(at.add(0, 1, 0), 5f, 0, 12, GOLD_HOT, 0.7f);
                ring(X_CIRCLE, at, 0.5f, 6f, 24, 20, JADE, 1f);
                ring(X_RING, at, 0.5f, 9f, 24, 14, JADE, 0.9f);
                spark(at.add(0, 1, 0), 4f, 24, 6, JADE);
                bloom(at.add(0, 1, 0), 9f, 24, 10, JADE, 0.8f);
                ArkomFx.spell(ArkomFx.YANTRA, -1, at, Vec3.ZERO, 3f, 50, 0, GOLD, GOLD_HOT, s);
                ArkomFx.spell(ArkomFx.YANTRA, -1, at, Vec3.ZERO, 5.5f, 50, 4, JADE_SOUL, GOLD_HOT, s + 1);
                GroundWave.add(at, 6f, 0.35f, 10, 0);
                FxPhysics.light(at, 6f, 0.9f, 46, 0);
            }
            case Anon.RAM -> { // a phantom tail comes down on whatever the titan runs into
                SHOWS.add(new Show(TAIL, at, now, 14, 1f, v.entityId(), new Vec3(v.dx(), 0, v.dz())));
                Vec3 face = new Vec3(v.dx(), 0, v.dz());
                Vec3 fd = face.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : face.normalize(), sd = new Vec3(-fd.z, 0, fd.x);
                for (int k = -1; k <= 1; k += 2) { // the horns of the crescent
                    Vec3 horn = at.add(sd.scale(k * 1.7)).subtract(fd.scale(0.7));
                    GroundWave.add(horn, 2.5f, 0.45f, 5, 3);
                    FxPhysics.debris(horn.add(0, 0.2, 0), 8, 1f, 3);
                }
                FxPhysics.darkLight(at.add(0, 1, 0), 7f, GOLD, 14);
                BlockPos wp = BlockPos.containing(at.x, at.y - 0.2, at.z);
                if (mc.level.getFluidState(wp).is(net.minecraft.tags.FluidTags.WATER) || mc.level.getFluidState(wp.above()).is(net.minecraft.tags.FluidTags.WATER)) {
                    // the tail comes down in water: a column of sea thrown eight blocks high
                    Vec3 surf = new Vec3(at.x, wp.getY() + 1.0, at.z);
                    for (int k = 0; k < 24; k++) {
                        float a = mc.level.random.nextFloat() * Mth.TWO_PI, sp = 0.03f + 0.06f * mc.level.random.nextFloat();
                        ArkomFx.mote(ArkomFx.M_ASH, surf, new Vec3(Mth.cos(a) * sp, 0.45 + 0.3 * mc.level.random.nextFloat(), Mth.sin(a) * sp),
                                0.4f + 0.2f * mc.level.random.nextFloat(), 26, k % 2 == 0 ? 0xE8F4FF : 0x3878B0, s + k);
                    }
                    foam(surf, 4.5f);
                    ring(X_CIRCLE, surf, 0.5f, 6.5f, 3, 18, 0xE8F4FF, 0.7f);
                    mc.level.playLocalSound(at.x, at.y, at.z, net.minecraft.sounds.SoundEvents.GENERIC_SPLASH, net.minecraft.sounds.SoundSource.PLAYERS, 2f, 0.35f, false);
                    mc.level.playLocalSound(at.x, at.y, at.z, net.minecraft.sounds.SoundEvents.WARDEN_SONIC_BOOM, net.minecraft.sounds.SoundSource.PLAYERS, 1f, 0.6f, false);
                }
                sprite(X_SLASH, STAND, at.add(0, 2.2, 0), new Vec3(0, -0.25, 0), face.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : face.normalize(),
                        3.2f, 4.2f, 0.8f, -0.12f, 0, 10, GOLD_HOT, 1f, 1, 1);
                spark(at.add(0, 0.5, 0), 3f, 3, 5, GOLD_HOT);
                Atmosphere.distort(at, 6f, 0.9f, 10, 3, Atmosphere.SHOCK);
                ring(X_RING, at, 0.5f, 6f, 3, 9, GOLD, 1f);
                smokeRing(mc.level, at, 0.6f, 1.6f, 0.2f, 12, 0.9f, 2.4f, 3, 28, 0xC8B8A0, 0.7f, s + 5);
                GroundWave.add(at, 5f, 0.55f, 6, 3);
                FxPhysics.debris(at.add(0, 0.2, 0), 16, 1.2f, 3);
                ArkomFx.spell(ArkomFx.RINGS, -1, at.add(0, 0.2, 0), Y, 5f, 12, 3, GOLD, GOLD_HOT, s);
                dust(mc.level, at, 0.4f, 1.5f, 0.4f, 0.05f, 20, 0.45f, s + 1);
            }
            case Anon.STEP -> {
                float k = v.scale();
                DecalFx.addGold(at, 1.4f, 70, s + 3);                                       // a golden fracture under the boot
                FxPhysics.debris(at.add(0, 0.1, 0), 4, 0.5f, 0);
                GroundWave.add(at, 2.4f * k, 0.15f * k, 6, 0);
                dust(mc.level, at, 0.3f, 0.7f, 0.12f * k, 0.02f, (int) (8 * k), 0.18f * k, s);
            }
            default -> { }
        }
    }

    /** A ring of dust between r0 and r1, drifting out (speed > 0) or dragged in (speed < 0). */
    private static void dust(ClientLevel level, Vec3 c, float r0, float r1, float speed, float rise, int n, float size, int seed) {
        for (int i = 0; i < n; i++) {
            float a = LiquidFx.rnd(seed, i) * Mth.TWO_PI, r = r0 + (r1 - r0) * LiquidFx.rnd(seed, i + 100);
            Vec3 p = c.add(Mth.cos(a) * r, 0, Mth.sin(a) * r);
            double g = FxPhysics.groundBelow(level, p.add(0, 3, 0));
            if (Double.isNaN(g)) g = c.y;
            ArkomFx.mote(ArkomFx.M_ASH, new Vec3(p.x, g + 0.15 + 0.6 * LiquidFx.rnd(seed, i + 200), p.z),
                    new Vec3(Mth.cos(a) * speed, rise, Mth.sin(a) * speed), size * (0.7f + 0.6f * LiquidFx.rnd(seed, i + 300)), 24, ASH, seed + i);
        }
    }

    /** Jagged faults racing out from {@code c}: {@code n} main branches, some forking, hugging the ground. */
    private static void cracks(ClientLevel level, Vec3 c, int n, float radius, float speed, int delay, int life, float width, int seed) {
        if (CRACKS.size() > 28 || radius < 1f) return;
        List<Vec3[]> br = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            float a = (i + 0.7f * LiquidFx.rnd(seed, i)) * Mth.TWO_PI / n;
            float len = radius * (0.55f + 0.45f * LiquidFx.rnd(seed, i + 50));
            Vec3[] main = jag(level, c, c.add(Mth.cos(a) * 0.4, 0, Mth.sin(a) * 0.4), a, len, seed + i * 31);
            if (main.length > 1) br.add(main);
            if (len > 4f && LiquidFx.rnd(seed, i + 90) > 0.4f && main.length > 3) {
                float fa = a + (LiquidFx.rnd(seed, i + 120) > 0.5f ? 0.55f : -0.55f);
                Vec3[] f = jag(level, c, main[main.length / 3], fa, len * 0.4f, seed + i * 53);
                if (f.length > 1) br.add(f);
            }
        }
        if (!br.isEmpty()) CRACKS.add(new Crack(c, br.toArray(new Vec3[0][]), level.getGameTime() + delay, speed, radius / speed, life, width));
    }

    private static Vec3[] jag(ClientLevel level, Vec3 c, Vec3 from, float a, float len, int seed) {
        List<Vec3> pts = new ArrayList<>();
        Vec3 dir = new Vec3(Mth.cos(a), 0, Mth.sin(a)), perp = new Vec3(-Mth.sin(a), 0, Mth.cos(a));
        int steps = Math.max(2, (int) (len / 0.7f));
        float off = 0f;
        for (int k = 0; k <= steps; k++) {
            if (k > 0) off = Mth.clamp(off + (LiquidFx.rnd(seed, k) - 0.5f) * 0.55f, -0.9f, 0.9f);
            Vec3 p = from.add(dir.scale(len * k / steps)).add(perp.scale(off));
            double g = FxPhysics.groundBelow(level, p.add(0, 2, 0));
            if (Double.isNaN(g) || Math.abs(g - c.y) > 3) break;
            pts.add(new Vec3(p.x, g + 0.04, p.z));
        }
        return pts.toArray(new Vec3[0]);
    }

    /** Rings of real rock spikes shattering up out of the ground from r0 to r1, each ring as the front reaches it. */
    private static void spikes(ClientLevel level, Vec3 c, float r0, float r1, int delay, float hScale, int seed) {
        long now = level.getGameTime();
        int idx = 0;
        for (float r = r0; r <= r1 && SPIKES.size() < 400; r += 2.6f) {
            int n = Math.max(5, (int) (r * 0.9f));
            for (int i = 0; i < n; i++, idx++) {
                float a = (i + LiquidFx.rnd(seed, idx) * 0.6f) * Mth.TWO_PI / n;
                float rr = r + (LiquidFx.rnd(seed, idx + 900) - 0.5f) * 1.2f;
                Vec3 p = c.add(Mth.cos(a) * rr, 0, Mth.sin(a) * rr);
                double g = FxPhysics.groundBelow(level, p.add(0, 2, 0));
                if (Double.isNaN(g) || Math.abs(g - c.y) > 4) continue;
                Vec3 base = new Vec3(p.x, g, p.z);
                float h = (0.8f + 1.4f * LiquidFx.rnd(seed, idx + 300)) * hScale * (1.2f - 0.5f * r / Math.max(r1, 1f));
                SPIKES.add(new Spike(base, groundState(level, base), LevelRenderer.getLightColor(level, BlockPos.containing(base).above()),
                        now + delay + (long) (r / 1.1f), h, 0.5f + 0.4f * LiquidFx.rnd(seed, idx + 600), (LiquidFx.rnd(seed, idx + 700) - 0.5f) * 40f));
            }
        }
    }

    // ================================================================== blocks: bedrock, monoliths, spikes
    private static void block(PoseStack ps, MultiBufferSource buf, BlockRenderDispatcher br, BlockState st, Vec3 p, float sx, float sy, float sz,
                              Quaternionf rot, int light) {
        ps.pushPose();
        ps.translate(p.x, p.y, p.z);
        ps.mulPose(rot);
        ps.scale(sx, sy, sz);
        ps.translate(-0.5, -0.5, -0.5);
        br.renderSingleBlock(st, ps, buf, light, OverlayTexture.NO_OVERLAY);
        ps.popPose();
    }

    /** Where the {@code i}th bedrock chunk orbiting a bearer is. */
    private static Vec3 orbitPos(Player pl, float pt, int i, int n, float lift, float time, boolean form) {
        float a = time * 0.018f + i * Mth.TWO_PI / n;
        float r = (form ? 2.8f : 2.1f) + 0.25f * (i % 2);
        float h = 0.25f + lift * ((form ? 1.6f : 0.9f) + 0.4f * (i % 3)) + 0.12f * Mth.sin(time * 0.08f + i * 1.7f);
        return pl.getPosition(pt).add(Mth.cos(a) * r, h, Mth.sin(a) * r);
    }

    private static int orbitCount(FxNet.AnSync s) {
        return (s.flags() & Anon.F_FORM) != 0 ? 6 : 3 + Math.min(2, (int) (s.stacks() / 6));
    }

    /** A runic monolith standing at {@code base} (its foot), turned to face {@code yaw}. */
    private static void monolith(PoseStack ps, MultiBufferSource buf, BlockRenderDispatcher br, Vec3 base, float h, float w, float yaw, Quaternionf tumble, int light) {
        Quaternionf q = new Quaternionf().rotationY(-yaw);
        if (tumble != null) q.mul(tumble);
        block(ps, buf, br, MONOLITH, base.add(0, h * 0.5, 0), w, h, w * 0.55f, q, light);
    }

    /** The dam's monoliths: where each stands now (rise out of the ground, hover, jolt outward on a hit). */
    private static final Int2FloatOpenHashMap SPIN = new Int2FloatOpenHashMap(), RATE = new Int2FloatOpenHashMap();
    private static final Int2ObjectOpenHashMap<Vec3> LAST_POS = new Int2ObjectOpenHashMap<>();
    private static float curSpin, curHeat; // the dam being drawn: its turn and how much it holds

    /** The dam's turn for this frame: it spins faster when the bearer moves and as it fills with swallowed blows. */
    private static void damSpin(int id, float pt) {
        curSpin = SPIN.get(id) + RATE.get(id) * pt;
        curHeat = Math.min(1f, DAM_HEAT.get(id) / 40f);
    }

    private static Vec3 damStone(Vec3 c, float sc, int i, float time, float rise, float jolt) {
        float a = curSpin + i * Mth.TWO_PI / 6;
        float r = (1.7f + 0.35f * jolt) * sc;
        float hover = 0.25f + (0.08f + 0.06f * curHeat) * Mth.sin(time * (0.1f + 0.5f * curHeat) + i); // trembling harder as it fills
        float h = 2.3f * sc;
        return c.add(Mth.cos(a) * r, hover - (1f - rise) * (h + 0.3f), Mth.sin(a) * r);
    }

    private static float damRise(int id, int i, long now, float pt) {
        if (!DAM_START.containsKey(id)) return 1f;
        float u = Mth.clamp((now - DAM_START.get(id) + pt - i * 1.2f) / 7f, 0f, 1f);
        return u <= 0f ? 0f : LiquidFx.easeOutBack(u);
    }

    private static float damJolt(int id, long now, float pt) {
        if (!DAM_HIT.containsKey(id)) return 0f;
        float age = now - DAM_HIT.get(id) + pt;
        return age < 6 ? 1f - age / 6f : 0f;
    }

    private static void drawBlocks(PoseStack ps, MultiBufferSource buf, Minecraft mc, long now, float pt, float time) {
        BlockRenderDispatcher br = mc.getBlockRenderer();
        for (Spike p : SPIKES) { // stone spikes shattering up along the fault
            float age = now - p.start + pt;
            if (age < 0) continue;
            float rise = age < 3 ? LiquidFx.easeOutBack(age / 3f) : age < 14 ? 1f : Math.max(0f, 1f - (age - 14) / 10f);
            if (rise <= 0.01f) continue;
            float h = p.height * rise;
            Quaternionf q = new Quaternionf().rotationY(p.tilt * 0.1f).rotateX(p.tilt * Mth.DEG_TO_RAD * rise);
            block(ps, buf, br, p.state, new Vec3(p.at.x, p.at.y - 0.6 + h * 0.5, p.at.z), p.size, Math.max(0.3f, h), p.size, q, p.light);
        }
        for (var pl : mc.level.players()) {
            FxNet.AnSync s = SYNC.get(pl.getId());
            if (s == null || pl.isInvisible()) continue;
            int light = LevelRenderer.getLightColor(mc.level, pl.blockPosition());
            float lift = LIFT.get(pl.getId());
            if (lift > 0.01f) { // bedrock torn loose and orbiting the bearer
                boolean form = (s.flags() & Anon.F_FORM) != 0;
                int n = orbitCount(s);
                BlockState st = groundState(mc.level, pl.position());
                for (int i = 0; i < n; i++) {
                    Vec3 p = orbitPos(pl, pt, i, n, lift, time, form);
                    float sz = (form ? 0.6f : 0.32f) + 0.1f * (i % 2);
                    Quaternionf q = new Quaternionf().rotationY(time * 0.03f + i).rotateX(time * 0.02f + i * 0.7f);
                    block(ps, buf, br, i % 3 == 0 ? Blocks.DEEPSLATE.defaultBlockState() : st, p, sz, sz, sz, q, light);
                }
            }
            if ((s.flags() & Anon.F_SHELL) != 0) { // the bastion: six runic monoliths
                Vec3 c = pl.getPosition(pt);
                float sc = pl.getBbHeight() / 1.8f, jolt = damJolt(pl.getId(), now, pt);
                for (int i = 0; i < 6; i++) {
                    float rise = damRise(pl.getId(), i, now, pt);
                    if (rise <= 0.01f) continue;
                    damSpin(pl.getId(), pt);
                    Vec3 b = damStone(c, sc, i, time, rise, jolt);
                    monolith(ps, buf, br, b, 2.3f * sc, 0.75f * sc, curSpin + i * Mth.TWO_PI / 6 + Mth.HALF_PI, null, light);
                }
            }
        }
        for (Show sh : SHOWS) {
            float age = now - sh.start + pt, t = age / sh.ticks;
            if (t < 0f || t > 1f) continue;
            Entity e = ent(sh.entity);
            Vec3 c = e != null ? e.getPosition(pt) : sh.c;
            int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(c).above());
            if (sh.type == BURST) { // the monoliths blasted outward, tumbling, crumbling
                float sc = e != null ? e.getBbHeight() / 1.8f : 1f;
                for (int i = 0; i < 6; i++) {
                    float a = i * Mth.TWO_PI / 6 + sh.start * 0.008f;
                    Vec3 out = new Vec3(Mth.cos(a), 0, Mth.sin(a));
                    float sp = 0.55f + 0.3f * sh.size;
                    Vec3 b = sh.c.add(out.scale(1.7f * sc + age * sp)).add(0, 0.25 + age * 0.35 - 0.04 * age * age, 0);
                    float k = age > 16 ? Math.max(0f, 1f - (age - 16) / 8f) : 1f;
                    Quaternionf tumble = new Quaternionf().rotationAxis(age * 0.18f, (float) out.z, 0.3f, (float) -out.x);
                    monolith(ps, buf, br, b, 2.3f * sc * k, 0.75f * sc * k, a + Mth.HALF_PI, tumble, light);
                }
            } else if (sh.type == COCOON) { // monoliths snap in round the fallen, hold, then burst outward
                for (int i = 0; i < 6; i++) {
                    float a = i * Mth.TWO_PI / 6;
                    Vec3 out = new Vec3(Mth.cos(a), 0, Mth.sin(a));
                    float r, y = 0f, k = 1f;
                    if (age < 6) r = Mth.lerp(LiquidFx.easeOut(age / 6f), 4.5f, 0.85f);
                    else if (age < 24) r = 0.85f + 0.03f * Mth.sin(age * 0.9f + i);
                    else {
                        float u = age - 24;
                        r = 0.85f + u * 0.7f;
                        y = u * 0.3f - 0.04f * u * u;
                        k = Math.max(0f, 1f - u / 18f);
                    }
                    Quaternionf lean = new Quaternionf().rotationAxis(age < 24 ? 0.32f : 0.32f + (age - 24) * 0.15f, (float) out.z, 0, (float) -out.x);
                    monolith(ps, buf, br, c.add(out.scale(r)).add(0, y, 0), 2.4f * k, 0.7f * k, a + Mth.HALF_PI, lean, light);
                }
            }
        }
    }

    // ================================================================== light: halo, chains, faults, the leviathan
    private static void ln(VertexConsumer vc, PoseStack.Pose pose, Vec3 a, Vec3 b, float w, int argb, Vec3 cam) {
        ArkomFx.line(vc, pose, a, b, w, argb, cam);
    }

    /** The yantra sunburst halo (สุริยจักรอุณาโลม) standing behind the spine, burning brighter with each stack borne. */
    private static void halo(VertexConsumer vc, PoseStack.Pose pose, Player pl, FxNet.AnSync s, float pt, float time, Vec3 cam) {
        boolean bearing = (s.flags() & Anon.F_BEARING) != 0, over = (s.flags() & Anon.F_OVER) != 0;
        float st = s.stacks();
        if (st <= 0.01f && !bearing) return;
        float yaw = Mth.rotLerp(pt, pl.yBodyRotO, pl.yBodyRot) * Mth.DEG_TO_RAD;
        Vec3 fwd = new Vec3(-Mth.sin(yaw), 0, Mth.cos(yaw)), right = new Vec3(-Mth.cos(yaw), 0, -Mth.sin(yaw));
        float h = pl.getBbHeight();
        Vec3 c = pl.getPosition(pt).add(0, h * 0.68, 0).subtract(fwd.scale(0.42));
        float flare = THUD.containsKey(pl.getId()) ? Math.max(0f, 1f - (pl.level().getGameTime() - THUD.get(pl.getId()) + pt) / 10f) : 0f;
        float heat = Math.min(1f, st / 20f), fade = Math.min(1f, (bearing ? 0.55f + 0.45f * heat : 0.35f + 0.1f * Mth.sin(time * 0.5f)) + flare);
        float R = (0.7f + 0.35f * heat) * h / 1.8f;
        float spin = time * 0.012f;
        Vec3 U = right.scale(Mth.cos(spin)).add(Y.scale(Mth.sin(spin))), V = Y.scale(Mth.cos(spin)).subtract(right.scale(Mth.sin(spin)));
        ArkomFx.yantra(vc, pose, c, U, V, fwd.scale(-1), R, 1f, fade, 0f, pl.getId(), time, GOLD, GOLD_HOT, cam);
        // the sunburst: rays fanning from the rim, more of them and longer as the weight grows
        int rays = 12 + (int) (12 * heat);
        float stride = (float) Math.min(1.0, Math.hypot(pl.getX() - pl.xo, pl.getZ() - pl.zo) * 4.0); // the rays breathe with each step
        for (int i = 0; i < rays; i++) {
            float a = -spin * 0.6f + i * Mth.TWO_PI / rays;
            Vec3 d = right.scale(Mth.cos(a)).add(Y.scale(Mth.sin(a)));
            float len = R * (0.35f + 0.25f * heat) * (i % 2 == 0 ? 1f : 0.6f) * (0.85f + 0.15f * Mth.sin(time * 0.2f + i) + 0.2f * stride * Mth.sin(time * 0.6f));
            ln(vc, pose, c.add(d.scale(R * 1.08f)), c.add(d.scale(R * 1.08f + len)), 0.035f * (i % 2 == 0 ? 1f : 0.6f), FxPhysics.argb(fade * 0.85f, i % 2 == 0 ? GOLD_HOT : GOLD), cam);
            if (i % 2 == 0) ArkomFx.glyphFacing(vc, pose, pl.getId() * 31 + i, c.add(d.scale(R * 1.08f + len + 0.14f * R)), 0.13f * R, 0f, 1f,
                    FxPhysics.argb(fade * 0.9f * ArkomFx.chant(a, time), GOLD), FxPhysics.argb(fade, 0xFFFFFF), cam); // a letter at each ray's tip
        }
        ArkomFx.arc(vc, pose, c, right, Y, R * 1.06f, 0f, Mth.TWO_PI, 0.03f, FxPhysics.argb(fade, GOLD), cam);
        ArkomFx.arc(vc, pose, c, right, Y, R * 0.52f, 0f, Mth.TWO_PI, 0.02f, FxPhysics.argb(fade * 0.75f, over ? JADE : GOLD_HOT), cam);
        // the core: gold, or with refined arkom past 100% a pulsing heart of imperial jade
        float pulse = 0.75f + 0.25f * Mth.sin(time * 0.25f);
        FxPhysics.billboard(vc, pose, c, R * (over ? 0.9f : 0.6f) * pulse, FxPhysics.argb(over ? 0.7f : 0.35f * fade, over ? JADE : GOLD), cam);
        if (over || flare > 0f) FxPhysics.billboard(vc, pose, c, R * (0.3f + 0.6f * flare), FxPhysics.argb(Math.max(over ? 0.9f : 0f, flare), 0xFFFFFF), cam);
        FxPhysics.billboard(vc, pose, c, R * 2.6f, FxPhysics.argb(0.08f * fade, over ? JADE_SOUL : GOLD), cam);
    }

    /** The weight of the world pressing down: gold rain falling onto the bearer, rings of pressure pushed into the ground. */
    private static void weight(VertexConsumer vc, PoseStack.Pose pose, Player pl, FxNet.AnSync s, long now, float pt, float time, Vec3 cam) {
        Vec3 c = pl.getPosition(pt);
        float st = s.stacks(), heat = Math.min(1f, st / 20f);
        int n = 6 + (int) (st * 0.6f);
        for (int k = 0; k < Math.min(n, 22); k++) { // gravity rain: streaks of gold falling fast onto the shoulders
            float ph = (time * (0.05f + 0.02f * LiquidFx.rnd(pl.getId(), k)) + LiquidFx.rnd(pl.getId(), k + 50)) % 1f;
            float a = LiquidFx.rnd(pl.getId(), k + 100) * Mth.TWO_PI, r = 0.3f + 1.3f * LiquidFx.rnd(pl.getId(), k + 150);
            Vec3 top = c.add(Mth.cos(a) * r, 3.4f * (1f - ph) + 0.2f, Mth.sin(a) * r);
            ln(vc, pose, top.add(0, 0.5, 0), top, 0.022f, FxPhysics.argb(0.45f * Mth.sin(Mth.PI * ph) * (0.5f + 0.5f * heat), GOLD), cam);
        }

        float thud = THUD.containsKey(pl.getId()) ? Math.max(0f, 1f - (now - THUD.get(pl.getId()) + pt) / 8f) : 0f;
        if (thud > 0f) { // a stack comes down: a flash at the feet and a ring slammed outward
            FxPhysics.billboard(vc, pose, c.add(0, 0.2, 0), 2.5f * thud, FxPhysics.argb(0.5f * thud, GOLD_HOT), cam);
            ArkomFx.arc(vc, pose, c.add(0, 0.08, 0), new Vec3(1, 0, 0), new Vec3(0, 0, 1), 0.5f + 3f * (1f - thud), 0f, Mth.TWO_PI, 0.1f * thud, FxPhysics.argb(thud, GOLD_HOT), cam);
        }
    }

    /** The bastion's light: runes burning on each monolith, gold talisman chains between them flaring white at each blow. */
    private static void bastion(VertexConsumer vc, PoseStack.Pose pose, Player pl, long now, float pt, float time, Vec3 cam) {
        int id = pl.getId();
        Vec3 c = pl.getPosition(pt);
        float sc = pl.getBbHeight() / 1.8f, jolt = damJolt(id, now, pt), heat = Math.min(1f, DAM_HEAT.get(id) / 40f);
        Vec3[] top = new Vec3[6], mid = new Vec3[6];
        for (int i = 0; i < 6; i++) {
            float rise = damRise(id, i, now, pt);
            damSpin(id, pt);
            Vec3 b = damStone(c, sc, i, time, rise, jolt);
            float a = curSpin + i * Mth.TWO_PI / 6;
            Vec3 out = new Vec3(Mth.cos(a), 0, Mth.sin(a)), tan = new Vec3(-Mth.sin(a), 0, Mth.cos(a));
            float h = 2.3f * sc;
            top[i] = b.add(0, h * 0.82, 0);
            mid[i] = b.add(0, h * 0.4, 0);
            if (rise < 0.5f) continue;
            for (int g = 0; g < 3; g++) { // runes down the outer face
                Vec3 gp = b.add(out.scale(0.24f * sc)).add(0, h * (0.25f + 0.25f * g), 0);
                float ch = ArkomFx.chant(a + g, time);
                ArkomFx.glyph(vc, pose, id * 11 + i * 3 + g, gp, tan.scale(-1), Y, 0.32f * sc, 1f,
                        FxPhysics.argb(Math.min(1f, (0.5f + 0.5f * heat) * ch + jolt * 0.5f), jolt > 0.3f ? 0xFFFFFF : GOLD), FxPhysics.argb(1f, 0xFFFFFF), cam);
            }
        }
        int chainCol = jolt > 0.2f ? 0xFFFFFF : GOLD;
        float ca = Math.min(1f, 0.65f + 0.3f * heat + 0.35f * jolt);
        for (int i = 0; i < 6; i++) { // gold chains, sagging between neighbours, links glinting
            int j = (i + 1) % 6;
            for (Vec3[] row : new Vec3[][]{top, mid}) {
                Vec3 a0 = row[i], b0 = row[j], prev = a0;
                for (int k = 1; k <= 8; k++) {
                    float u = k / 8f;
                    Vec3 p = a0.lerp(b0, u).add(0, -0.35f * sc * 4f * u * (1f - u), 0);
                    float pulse = 0.6f + 0.4f * Mth.sin(time * 0.35f - (i * 8 + k) * 0.5f); // a beat of light running round the ring of chains
                    ln(vc, pose, prev, p, 0.035f + 0.03f * jolt, FxPhysics.argb(ca * pulse, chainCol), cam);
                    if (k % 2 == 0) FxPhysics.billboard(vc, pose, p, 0.09f + 0.06f * jolt, FxPhysics.argb(ca, GOLD_HOT), cam);
                    prev = p;
                }
            }
        }
        FxPhysics.billboard(vc, pose, c.add(0, sc, 0), 3.2f * sc, FxPhysics.argb(0.06f + 0.12f * heat + 0.25f * jolt, GOLD), cam);
    }

    private static void drawCracks(VertexConsumer vc, PoseStack.Pose pose, long now, float pt, Vec3 cam) {
        for (Crack k : CRACKS) {
            float age = now - k.start + pt;
            if (age < 0) continue;
            float front = age * k.speed, fade = Mth.clamp(1f - (age - k.reach) / k.life, 0f, 1f);
            if (fade <= 0f) continue;
            for (Vec3[] b : k.branches)
                for (int j = 0; j < b.length - 1; j++) {
                    double d = Math.sqrt((b[j + 1].x - k.c.x) * (b[j + 1].x - k.c.x) + (b[j + 1].z - k.c.z) * (b[j + 1].z - k.c.z));
                    if (d > front) break;
                    float heat = Mth.clamp(1f - (float) (front - d) / (k.speed * 8f + 2f), 0f, 1f);
                    float w = k.width * (1f - 0.6f * j / b.length);
                    ln(vc, pose, b[j], b[j + 1], w * (1f + heat), FxPhysics.argb(fade * (0.5f + 0.5f * heat), fade > 0.5f ? (heat > 0.5f ? GOLD_HOT : GOLD) : ASH), cam);
                }
        }
    }

    // ------------------------------------------------------------------ the celestial leviathan
    private static final int FISH_N = 24;

    /** Pla Anon swimming the sky in a great slow circle above its bearer, rolling through the clouds. */
    private static Vec3 skyPath(Vec3 c, float time, int i) {
        float th = time * 0.012f - i * 0.055f;
        return c.add(Mth.cos(th) * 17, 17 + 2.5f * Mth.sin(time * 0.05f - i * 0.3f), Mth.sin(th) * 17);
    }

    /** The dive: from high behind, down across the heavens over the bearer, and up away ahead. */
    private static Vec3 divePath(Vec3 c, Vec3 fwd, float age, int i) {
        float u = age / 60f - i * 0.02f;
        Vec3 side = new Vec3(-fwd.z, 0, fwd.x);
        return c.add(fwd.scale(-45 + 90 * u)).add(side.scale(6)).add(0, 34 - 22 * 4f * u * (1f - u), 0);
    }

    /** True when the bearer is under rock: no sky, or a ceiling too low for the leviathan to fly. */
    private static boolean underground(Player pl) {
        return CEIL.getOrDefault(pl.getId(), 99f) < 14f;
    }

    /**
     * Underground, Pla Anon becomes an earth-serpent: a tight circle round its bearer, rolling down through the cave floor
     * and up through the ceiling, swimming through the rock as through water.
     */
    private static Vec3 cavePath(Vec3 c, float time, int i, float ceil) {
        float th = time * 0.03f - i * 0.11f;
        float R = 9.5f + 1.5f * Mth.sin(time * 0.02f);
        float top = Math.max(1.5f, Math.min(ceil - 0.5f, 4.5f));
        float y = Mth.lerp(0.5f + 0.5f * Mth.sin(time * 0.06f - i * 0.35f), -1.2f, top);
        return c.add(Mth.cos(th) * R, y, Mth.sin(th) * R);
    }

    /** How much open air is above {@code pl}, up to 24 blocks; 99 if it can see the sky. */
    private static float ceiling(ClientLevel level, Player pl) {
        BlockPos head = BlockPos.containing(pl.getX(), pl.getEyeY(), pl.getZ());
        if (level.canSeeSky(head)) return 99f;
        for (int dy = 1; dy <= 24; dy++) {
            BlockPos q = head.above(dy);
            if (!level.getBlockState(q).getCollisionShape(level, q).isEmpty()) return (float) (q.getY() - pl.getY());
        }
        return 24f;
    }

    private static boolean solidAt(ClientLevel level, Vec3 p) {
        BlockPos q = BlockPos.containing(p);
        return !level.getBlockState(q).getCollisionShape(level, q).isEmpty();
    }

    private static Vec3[] leviathan(Player pl, float pt, float time, long now) {
        Vec3 c = pl.getPosition(pt);
        Vec3[] S = new Vec3[FISH_N];
        if (underground(pl)) {
            float ceil = CEIL.get(pl.getId());
            for (int i = 0; i < FISH_N; i++) S[i] = cavePath(c, time, i, ceil);
            return S;
        }
        float fa = FORM_START.containsKey(pl.getId()) ? now - FORM_START.get(pl.getId()) + pt : 999f;
        boolean diving = fa < 75f;
        Vec3 fwd = FORM_DIR.getOrDefault(pl.getId(), new Vec3(1, 0, 0));
        for (int i = 0; i < FISH_N; i++) S[i] = diving ? divePath(c, fwd, fa, i) : skyPath(c, time, i);
        return S;
    }

    private static void quad(VertexConsumer vc, PoseStack.Pose pose, Vec3 a, Vec3 b, Vec3 c, Vec3 d, int ca, int cb, int cc, int cd) {
        int L = LightTexture.FULL_BRIGHT;
        LiquidFx.tint = ca;
        LiquidFx.vertex(vc, pose, a, Y, 0.5f, 0.5f, L, 255);
        LiquidFx.tint = cb;
        LiquidFx.vertex(vc, pose, b, Y, 0.5f, 0.5f, L, 255);
        LiquidFx.tint = cc;
        LiquidFx.vertex(vc, pose, c, Y, 0.5f, 0.5f, L, 255);
        LiquidFx.tint = cd;
        LiquidFx.vertex(vc, pose, d, Y, 0.5f, 0.5f, L, 255);
        LiquidFx.tint = 0xFFFFFFFF;
    }

    /** A kranok flame as an ethereal plate of light: a translucent gold body edged with fire. */
    private static void ghostFlame(VertexConsumer vc, PoseStack.Pose pose, Vec3 base, Vec3 dir, Vec3 side, float len, float width, float curl, float a, int body, int rim, Vec3 cam) {
        int n = 12;
        Vec3 N = dir.cross(side);
        if (N.lengthSqr() < 1e-6 || len < 0.05f || a <= 0.01f) return;
        N = N.normalize();
        Vec3[] P = new Vec3[n + 1], L = new Vec3[n + 1], R = new Vec3[n + 1];
        P[0] = base;
        for (int i = 1; i <= n; i++) {
            float u = i / (float) n, ang = curl * (float) Math.pow(u, 2.2) * 4f;
            P[i] = P[i - 1].add(dir.scale(Mth.cos(ang)).add(side.scale(Mth.sin(ang))).scale(len / n * (1f - 0.4f * u)));
        }
        for (int i = 0; i <= n; i++) {
            float u = i / (float) n;
            Vec3 t = (i < n ? P[i + 1].subtract(P[i]) : P[i].subtract(P[i - 1])).normalize();
            Vec3 perp = N.cross(t).normalize();
            float w = width * (float) Math.pow(Math.sin(Math.PI * Math.min(1f, u * 1.2f + 0.1f)), 0.8) * (1f - 0.5f * u);
            L[i] = P[i].add(perp.scale(w));
            R[i] = P[i].subtract(perp.scale(w));
        }
        for (int i = 0; i < n; i++) {
            int c0 = argbL(a * 0.3f, body), c1 = argbL(a * (0.3f + 0.2f * i / n), body);
            quad(vc, pose, L[i], R[i], R[i + 1], L[i + 1], c0, c0, c1, c1);
            ln(vc, pose, L[i], L[i + 1], 0.04f, argbL(a, rim), cam);
            ln(vc, pose, R[i], R[i + 1], 0.04f, argbL(a, rim), cam);
        }
    }

    /**
     * The celestial Pla Anon: a colossal ethereal leviathan of light. Its hull is a veil whose edges burn and whose faces
     * stay clear (so it reads as a silhouette against the sky), with jade eyes, gold-tipped kranok fins and a vast tail.
     */
    private static boolean bodyPass;

    private static int argbL(float a, int rgb) {
        return FxPhysics.argb(Math.min(1f, a * LA), rgb);
    }

    private static void drawLeviathan(VertexConsumer vc, PoseStack.Pose pose, Vec3[] S, float time, Vec3 cam, float k) {
        int N = S.length, M = 12;
        Vec3[] T = new Vec3[N], U = new Vec3[N], W = new Vec3[N];
        float[] r = new float[N];
        for (int i = 0; i < N; i++) {
            Vec3 t = (i == 0 ? S[0].subtract(S[1]) : i == N - 1 ? S[N - 2].subtract(S[N - 1]) : S[i - 1].subtract(S[i + 1])).normalize();
            Vec3 w = t.cross(Y);
            w = w.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : w.normalize();
            T[i] = t;
            W[i] = w;
            U[i] = w.cross(t).normalize();
            float u = i / (N - 1f);
            r[i] = k * (u < 0.2f ? 0.7f + 1.5f * u : 1f - 0.8f * (float) Math.pow((u - 0.2f) / 0.8f, 1.2f));
        }
        Vec3[][] H = new Vec3[N][M + 1];
        int[][] col = new int[N][M + 1];
        for (int i = 0; i < N; i++)
            for (int j = 0; j <= M; j++) {
                float th = j * Mth.TWO_PI / M;
                H[i][j] = S[i].add(U[i].scale(r[i] * Mth.cos(th))).add(W[i].scale(0.6f * r[i] * Mth.sin(th)));
                Vec3 n = U[i].scale(Mth.cos(th)).add(W[i].scale(Mth.sin(th) / 0.6f)).normalize();
                float rim = (float) Math.pow(1 - Math.abs(n.dot(cam.subtract(H[i][j]).normalize())), 2.2); // edges glow, faces stay clear
                col[i][j] = argbL(0.04f + 0.42f * rim, rim > 0.6f ? GOLD_HOT : GOLD);
            }
        if (bodyPass) { // the veil only: amber, deeper on the faces
            for (int i = 0; i < N - 1; i++)
                for (int j = 0; j < M; j++) {
                    int c = argbL(0.22f, 0xB07418);
                    quad(vc, pose, H[i][j], H[i][j + 1], H[i + 1][j + 1], H[i + 1][j], c, c, c, c);
                }
            return;
        }
        for (int i = 0; i < N - 1; i++)
            for (int j = 0; j < M; j++) quad(vc, pose, H[i][j], H[i][j + 1], H[i + 1][j + 1], H[i + 1][j], col[i][j], col[i][j + 1], col[i + 1][j + 1], col[i + 1][j]);
        for (int i = 2; i < N - 4; i += 2) // scale rows as arcs of light along the flanks
            for (int sd = -1; sd <= 1; sd += 2)
                ArkomFx.arc(vc, pose, S[i].add(W[i].scale(sd * 0.6f * r[i])), T[i].scale(-1), U[i], r[i] * 0.5f, -Mth.HALF_PI, Mth.PI, 0.05f, argbL(0.3f, GOLD), cam);
        Vec3 h = S[0], t = T[0], up = U[0], w = W[0];
        for (int sd = -1; sd <= 1; sd += 2) { // jade eyes, and the gold-tipped pectoral fins
            Vec3 eye = h.add(t.scale(0.2f * k)).add(up.scale(0.3f * r[0])).add(w.scale(sd * 0.6f * r[0]));
            FxPhysics.billboard(vc, pose, eye, 0.5f * k, argbL(0.9f, JADE), cam);
            FxPhysics.billboard(vc, pose, eye, 0.18f * k, argbL(1f, 0xFFFFFF), cam);
            Vec3 pb = S[3].add(w.scale(sd * 0.55f * r[3])).add(up.scale(-0.4f * r[3]));
            ghostFlame(vc, pose, pb, w.scale(sd * 0.6f).add(t.scale(-0.75f)).add(up.scale(-0.3f)).normalize(), t.scale(-1), 1.6f * k, 0.35f * k, sd * 0.5f, 0.9f, GOLD, GOLD_HOT, cam);
        }
        Vec3 snout = h.add(t.scale(0.9f * k));
        ln(vc, pose, H[0][0], snout, 0.08f, argbL(0.8f, GOLD_HOT), cam);
        ln(vc, pose, H[0][M / 2], snout, 0.08f, argbL(0.8f, GOLD_HOT), cam);
        for (int i = 3; i < N - 5; i += 3) // sacred script written down both flanks
            for (int sd = -1; sd <= 1; sd += 2)
                ArkomFx.glyph(vc, pose, i * 13 + sd, S[i].add(W[i].scale(sd * 0.62f * r[i])), T[i].scale(sd), U[i], 0.42f * r[i], 1f,
                        argbL(0.6f * ArkomFx.chant(i * 0.4f, time), GOLD_HOT), argbL(0.8f, 0xFFFFFF), cam);
        for (int i = 0; i < N - 1; i++) // glowing celestial spine
            ln(vc, pose, H[i][0], H[i + 1][0], 0.06f * k, argbL(0.85f, GOLD_HOT), cam);
        for (int i = 4; i <= N - 8; i += 2) { // the dorsal crest
            float u = (i - 4f) / (N - 12f);
            ghostFlame(vc, pose, H[i][0], U[i].scale(0.75f).add(T[i].scale(-0.65f)).normalize(), T[i].scale(-1), k * (1.3f - 0.6f * u), 0.35f * k, 0.45f, 0.8f, GOLD, GOLD_HOT, cam);
        }
        Vec3 tb = S[N - 1], back = T[N - 1].scale(-1), tu = U[N - 1];
        // central grand tail plume flanked by two outer silk ribbons
        ghostFlame(vc, pose, tb, back.scale(0.85f).add(tu.scale(0.35f)).normalize(), back, 3.2f * k, 0.75f * k, 0f, 0.95f, GOLD, GOLD_HOT, cam);
        for (int sd = -1; sd <= 1; sd += 2)
            ghostFlame(vc, pose, tb, back.scale(0.65f).add(tu.scale(sd * (0.75f + 0.2f * Mth.sin(time * 0.12f + sd)))).normalize(), back, 2.5f * k, 0.55f * k,
                    sd * (-0.55f + 0.3f * Mth.sin(time * 0.15f + sd * 1.3f)), 0.85f, GOLD, GOLD_HOT, cam); // silk ribbons, rippling
        FxPhysics.billboard(vc, pose, tb, 1.4f * k, argbL(0.35f, JADE), cam);
        FxPhysics.billboard(vc, pose, tb.add(back.scale(2.2f * k)), 0.8f * k, argbL(0.25f, JADE), cam);
        FxPhysics.billboard(vc, pose, S[N / 3], k * 4f, argbL(0.08f, JADE_SOUL), cam);
    }

    // ------------------------------------------------------------------ the shows' light
    private static void drawShows(VertexConsumer vc, PoseStack.Pose pose, long now, float pt, float time, Vec3 cam) {
        for (Show sh : SHOWS) {
            float age = now - sh.start + pt, t = age / sh.ticks;
            if (t < 0f || t > 1f) continue;
            Entity e = ent(sh.entity);
            switch (sh.type) {
                case TIDE -> { // the running front: a line of gold fire and ash across the land
                    float front = (age - 6f) * 1.1f;
                    if (front < 0.5f || front > sh.size) break;
                    float a = 1f - front / sh.size;
                    Vec3 c = sh.c.add(0, 0.15, 0);
                    ArkomFx.arc(vc, pose, c, new Vec3(1, 0, 0), new Vec3(0, 0, 1), front, 0f, Mth.TWO_PI, 0.14f, FxPhysics.argb(0.5f * a, ASH), cam);
                    ArkomFx.arc(vc, pose, c, new Vec3(1, 0, 0), new Vec3(0, 0, 1), front, 0f, Mth.TWO_PI, 0.06f, FxPhysics.argb(0.9f * a, GOLD_HOT), cam);
                }
                case COCOON -> { // the pillar of light comes down from the clouds onto the fallen, then the jade life bursts out
                    Vec3 c = e != null ? e.getPosition(pt) : sh.c;
                    float down = Math.min(1f, age / 8f), a = 1f - Mth.clamp((t - 0.7f) / 0.3f, 0f, 1f);
                    ray(vc, pose, c.add(0, 40, 0), c.add(0, 40 - 40 * down, 0), 3.5f, 1.1f, FxPhysics.argb(0.45f * a, GOLD_HOT), cam);
                    if (age > 24) {
                        float u = (age - 24) / 22f;
                        FxPhysics.billboard(vc, pose, c.add(0, 1, 0), 1.5f + 5f * u, FxPhysics.argb(0.5f * (1f - u), JADE), cam);
                        ArkomFx.arc(vc, pose, c.add(0, 0.1, 0), new Vec3(1, 0, 0), new Vec3(0, 0, 1), 1f + 7f * u, 0f, Mth.TWO_PI, 0.08f * (1f - u), FxPhysics.argb(1f - u, JADE), cam);
                    }
                }
                case TAIL -> { // the phantom tail of Pla Anon swings down out of the air onto the rammed
                    float u = Math.min(1f, age / 4f), a = 1f - Mth.clamp((t - 0.4f) / 0.6f, 0f, 1f);
                    Vec3 d = sh.dir.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : sh.dir.normalize();
                    Vec3 base = sh.c.add(0, 6f - 5.6f * LiquidFx.easeOut(u), 0).subtract(d.scale(2f * (1f - u)));
                    for (int sd = -1; sd <= 1; sd += 2)
                        ghostFlame(vc, pose, base, Y.scale(-0.4).add(d.scale(0.3)).add(new Vec3(-d.z, 0, d.x).scale(sd * 0.8)).normalize(), Y.scale(-1), 4f, 1.2f, sd * 0.4f, a, GOLD, GOLD_HOT, cam);
                    if (age > 3 && age < 7) FxPhysics.billboard(vc, pose, sh.c.add(0, 0.5, 0), 3f, FxPhysics.argb(0.6f * (1f - (age - 3) / 4f), 0xFFFFFF), cam);
                }
                default -> { }
            }
        }
    }

    /** A soft shaft of light, wide above and narrow below, fading into the sky. */
    private static void ray(VertexConsumer vc, PoseStack.Pose pose, Vec3 sky, Vec3 ground, float wSky, float wGround, int argb, Vec3 cam) {
        Vec3 d = ground.subtract(sky), mid = sky.add(d.scale(0.5));
        Vec3 side = d.cross(cam.subtract(mid));
        if (side.lengthSqr() < 1e-8) return;
        side = side.normalize();
        Vec3 n = cam.subtract(mid).normalize();
        int L = LightTexture.FULL_BRIGHT;
        LiquidFx.tint = argb & 0xFFFFFF;
        LiquidFx.vertex(vc, pose, sky.subtract(side.scale(wSky)), n, 0f, 0.5f, L, 255);
        LiquidFx.vertex(vc, pose, sky.add(side.scale(wSky)), n, 1f, 0.5f, L, 255);
        LiquidFx.tint = argb;
        LiquidFx.vertex(vc, pose, ground.add(side.scale(wGround)), n, 1f, 0.5f, L, 255);
        LiquidFx.vertex(vc, pose, ground.subtract(side.scale(wGround)), n, 0f, 0.5f, L, 255);
        LiquidFx.tint = 0xFFFFFFFF;
    }

    private static void drawLight(VertexConsumer vc, PoseStack.Pose pose, Minecraft mc, long now, float pt, float time, Vec3 cam) {
        for (Ev ev : EVENTS) {
            FxNet.Vfx v = ev.v;
            float t = (now - ev.start + pt) / Math.max(1, v.ticks());
            if (t > 1f) continue;
            Entity e = ent(v.entityId());
            switch (v.kind()) {
                case Anon.STUN -> { // dazed: script and grit wheeling round the head
                    if (e == null) break;
                    Vec3 hd = e.getPosition(pt).add(0, e.getBbHeight() + 0.3, 0);
                    float a = Math.min(1f, (1f - t) * 4f);
                    for (int i = 0; i < 4; i++) {
                        float ang = time * 0.25f + i * Mth.HALF_PI;
                        Vec3 p = hd.add(Mth.cos(ang) * 0.45, 0.06 * Mth.sin(time * 0.5f + i), Mth.sin(ang) * 0.45);
                        if (i % 2 == 0) ArkomFx.glyphFacing(vc, pose, v.seed() + i, p, 0.18f, 0f, 1f, FxPhysics.argb(a, GOLD), FxPhysics.argb(a, 0xFFFFFF), cam);
                        else FxPhysics.billboard(vc, pose, p, 0.12f, FxPhysics.argb(a, ASH), cam);
                    }
                }
                case Anon.PULL -> { // a rope of dust and earth drags the target in
                    Entity caster = ent((int) v.aux());
                    if (e == null || caster == null) break;
                    Vec3 a0 = e.getPosition(pt).add(0, 0.5, 0), b0 = caster.getPosition(pt).add(0, 0.3, 0);
                    float a = 1f - t;
                    Vec3 mid = a0.lerp(b0, 0.5).add(0, -0.3, 0), prev = a0;
                    for (int i = 1; i <= 10; i++) {
                        Vec3 p = LiquidFx.bezier(a0, mid, b0, i / 10f);
                        ln(vc, pose, prev, p, 0.08f * (1f - 0.5f * i / 10f), FxPhysics.argb(0.5f * a, ASH), cam);
                        ln(vc, pose, prev, p, 0.02f, FxPhysics.argb(0.7f * a, GOLD), cam);
                        prev = p;
                    }
                }
                default -> { }
            }
        }
        for (var pl : mc.level.players()) {
            FxNet.AnSync s = SYNC.get(pl.getId());
            if (s == null || pl.isInvisible()) continue;
            boolean self = pl == mc.player && mc.options.getCameraType().isFirstPerson();
            if (!self) halo(vc, pose, pl, s, pt, time, cam);
            if ((s.flags() & Anon.F_BEARING) != 0) weight(vc, pose, pl, s, now, pt, time, cam);
            if ((s.flags() & Anon.F_SHELL) != 0) bastion(vc, pose, pl, now, pt, time, cam);
            if ((s.flags() & Anon.F_FORM) != 0) drawLeviathan(vc, pose, leviathan(pl, pt, time, now), time, cam, underground(pl) ? 1.5f : 3.4f);
        }
        drawCracks(vc, pose, now, pt, cam);
        drawShows(vc, pose, now, pt, time, cam);
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (!net.schwarz.remanaoriginssch.neoforge.logic.Fx.EXTRA_VFX || e.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || (EVENTS.isEmpty() && SHOWS.isEmpty() && SYNC.isEmpty() && CRACKS.isEmpty() && SPIKES.isEmpty() && SPRITES.isEmpty())) return;
        long now = mc.level.getGameTime();
        float pt = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        float time = now + pt;
        Vec3 cam = e.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        PoseStack ps = e.getPoseStack();
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        drawBlocks(ps, buffers, mc, now, pt, time);
        buffers.endBatch();
        PoseStack.Pose pose = ps.last();
        net.minecraft.client.renderer.RenderType veil = net.minecraft.client.renderer.RenderType.entityTranslucentEmissive(LiquidFx.GLOW);
        VertexConsumer vv = null;
        bodyPass = true;
        for (var pl : mc.level.players()) {
            FxNet.AnSync s = SYNC.get(pl.getId());
            if (s == null || (s.flags() & Anon.F_FORM) == 0 || underground(pl)) continue;
            if (vv == null) vv = buffers.getBuffer(veil);
            drawLeviathan(vv, pose, leviathan(pl, pt, time, now), time, cam, 3.4f);
        }
        bodyPass = false;
        if (vv != null) buffers.endBatch(veil);
        drawLight(buffers.getBuffer(GlowRender.ADDITIVE), pose, mc, now, pt, time, cam);
        buffers.endBatch(GlowRender.ADDITIVE);
        // under the rock: the leviathan seen faintly through the walls it swims in, jade eyes and gilt spine
        VertexConsumer xr = null;
        for (var pl : mc.level.players()) {
            FxNet.AnSync s = SYNC.get(pl.getId());
            if (s == null || (s.flags() & Anon.F_FORM) == 0 || !underground(pl)) continue;
            if (xr == null) xr = buffers.getBuffer(GlowRender.XRAY);
            LA = 0.35f;
            drawLeviathan(xr, pose, leviathan(pl, pt, time, now), time, cam, 1.5f);
            LA = 1f;
        }
        if (xr != null) buffers.endBatch(GlowRender.XRAY);
        // the textured layer, one batch per texture
        for (int tex = 0; tex < TEX.length; tex++) {
            if (tex == X_SMOKE) continue;
            net.minecraft.client.renderer.RenderType rt = GlowRender.additive(TEX[tex]);
            VertexConsumer tv = buffers.getBuffer(rt);
            drawSprites(tv, pose, tex, mc, now, pt, cam);
            if (tex == X_AURA) {
                damCurtains(tv, pose, mc, now, pt, time);
                leviathanWake(tv, pose, mc, now, pt, time, cam);
            }
            if (tex == X_SLASH) tideCrests(tv, pose, now, pt);
            if (tex == X_RING) tideRing(tv, pose, now, pt);
            buffers.endBatch(rt);
        }
        net.minecraft.client.renderer.RenderType smokeRt = GlowRender.smoke(TEX[X_SMOKE]);
        drawSprites(buffers.getBuffer(smokeRt), pose, X_SMOKE, mc, now, pt, cam);
        buffers.endBatch(smokeRt);
        ps.popPose();
    }

    // ================================================================== ticking, the bear key
    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            EVENTS.clear();
            SPRITES.clear();
            SHOWS.clear();
            CRACKS.clear();
            SPIKES.clear();
            SYNC.clear();
            DAM_START.clear();
            DAM_HIT.clear();
            DAM_HEAT.clear();
            LIFT.clear();
            CEIL.clear();
            THUD.clear();
            LAST_ST.clear();
            CRACKED.clear();
            FORM_START.clear();
            FORM_DIR.clear();
            return;
        }
        long now = mc.level.getGameTime();
        EVENTS.removeIf(ev -> now - ev.start > ev.v.ticks() + 2);
        SHOWS.removeIf(sh -> now - sh.start > sh.ticks + 1);
        CRACKS.removeIf(k -> now - k.start > k.reach + k.life);
        SPIKES.removeIf(p -> now - p.start > 26);
        SPRITES.removeIf(sp -> now - sp.start > sp.life + 1);
        SYNC.int2ObjectEntrySet().removeIf(en -> mc.level.getEntity(en.getIntKey()) == null);
        for (Show sh : SHOWS) {
            long age = now - sh.start;
            if (sh.type == TIDE) { // steam, embers and a gold dust storm along and behind the running front
                float front = (age - 6) * 1.1f;
                if (front > 1f && front < sh.size)
                    for (int i = 0; i < 14; i++) {
                        int k = (int) (now * 14 + i);
                        float a = LiquidFx.rnd(sh.entity, k) * Mth.TWO_PI, r = front - 1.5f * LiquidFx.rnd(sh.entity, k + 3);
                        Vec3 p = sh.c.add(Mth.cos(a) * r, 0, Mth.sin(a) * r);
                        double g = FxPhysics.groundBelow(mc.level, p.add(0, 3, 0));
                        if (Double.isNaN(g)) continue;
                        Vec3 at = new Vec3(p.x, g + 0.2, p.z);
                        if (i == 0 && age % 2 == 0) ArkomFx.mote(ArkomFx.M_GLYPH, at.add(0, 0.5, 0), new Vec3(0, 0.07, 0), 0.34f, 40, GOLD, k); // script on the fault
                        else if (i % 5 == 0) ArkomFx.mote(ArkomFx.M_LEAF, at, new Vec3(0, 0.12, 0), 0.12f, 30, GOLD, k);       // embers
                        else if (i % 5 == 1) ArkomFx.mote(ArkomFx.M_ASH, at, new Vec3(0, 0.1, 0), 0.6f, 30, 0xE8E2D8, k);  // steam
                        else if (i % 5 == 2) smoke(at.add(0, 0.6, 0), new Vec3(Mth.cos(a) * 0.05, 0.02, Mth.sin(a) * 0.05), 1f, 2.6f, 0, 30, i % 4 == 0 ? 0xE0C890 : 0xB0A490, 0.6f, k); // dust storm
                        else ArkomFx.mote(ArkomFx.M_ASH, at, new Vec3(Mth.cos(a) * 0.06, 0.05, Mth.sin(a) * 0.06), 0.4f, 24, i % 4 == 0 ? GOLD : ASH, k);
                    }
            }
            if (sh.type == COCOON && age == 24) { // the cocoon breaks: gold lotus leaf and jade life burst out
                Entity en = ent(sh.entity);
                Vec3 c = en != null ? en.position() : sh.c;
                ArkomFx.burst(ArkomFx.M_LEAF, c.add(0, 1, 0), 40, 1.5f, 0.12f, 0.16f, 50, GOLD, (int) now);
                ArkomFx.burst(ArkomFx.M_LEAF, c.add(0, 1, 0), 24, 1.2f, 0.1f, 0.14f, 40, JADE, (int) now + 1);
                ArkomFx.burst(ArkomFx.M_GLYPH, c.add(0, 1, 0), 10, 1.4f, 0.07f, 0.28f, 50, JADE, (int) now + 2);
                GroundWave.add(c, 7f, 0.5f, 8, 0);
                FxPhysics.debris(c.add(0, 0.2, 0), 16, 1f, 0);
                FxPhysics.glint(c.add(0, 1, 0), 3f, 0);
            }
        }
        for (var pl : mc.level.players()) {
            FxNet.AnSync s = SYNC.get(pl.getId());
            if (s == null) continue;
            int id = pl.getId();
            boolean bearing = (s.flags() & Anon.F_BEARING) != 0, form = (s.flags() & Anon.F_FORM) != 0;
            // the bedrock lifts while the world is borne (or the titan walks), and slams down when it is let go
            float lift = LIFT.get(id), target = bearing && s.stacks() >= 1 || form ? 1f : 0f;
            float next = target > lift ? Math.min(1f, lift + 0.05f) : Math.max(0f, lift - 0.34f);
            if (lift > 0.3f && next == 0f) {
                int n = orbitCount(s);
                for (int i = 0; i < n; i++) {
                    Vec3 p = orbitPos(pl, 0f, i, n, 0f, now, form);
                    FxPhysics.debris(p, 6, 0.6f, 0);
                    dust(mc.level, p, 0.1f, 0.5f, 0.15f, 0.02f, 6, 0.4f, id * 7 + i + (int) now);
                }
                GroundWave.add(pl.position(), 3f, 0.25f, 5, 0);
            }
            LIFT.put(id, next);
            if (pl == mc.player && bearing) SoundFx.drone(0.25f + 0.04f * Math.min(20f, s.stacks())); // the seismic hum of the weight
            if (pl.tickCount % 10 == 0 || !CEIL.containsKey(id)) CEIL.put(id, ceiling(mc.level, pl));
            if ((s.flags() & Anon.F_SHELL) != 0) {
                Vec3 lp = LAST_POS.get(id);
                double speed = lp == null ? 0 : Math.sqrt(Math.pow(pl.getX() - lp.x, 2) + Math.pow(pl.getZ() - lp.z, 2));
                float rate = 0.008f + (float) Math.min(0.06, speed * 0.12) + 0.025f * Math.min(1f, DAM_HEAT.get(id) / 40f);
                RATE.put(id, rate);
                SPIN.put(id, SPIN.get(id) + rate);
            }
            LAST_POS.put(id, pl.position());
            int stk = (int) s.stacks();
            if (bearing && stk > LAST_ST.get(id)) { // each stack borne lands with weight
                THUD.put(id, now);
                ring(X_RING, pl.position(), 0.3f, 2.5f + 0.08f * Math.min(20, stk), 0, 9, GOLD_HOT, 0.9f);
                spark(pl.position().add(0, 0.3, 0), 1.2f + 0.05f * Math.min(20, stk), 0, 5, GOLD_HOT);
                if (pl == mc.player) hudFlash = now;
                GroundWave.add(pl.position(), 2f + 0.1f * Math.min(20, stk), 0.15f + 0.01f * Math.min(20, stk), 5, 0);
                dust(mc.level, pl.position(), 0.4f, 1f, 0.12f, 0.01f, 8, 0.3f, id + (int) now);
            }
            LAST_ST.put(id, stk);
            if ((s.flags() & Anon.F_SHELL) != 0 && pl.tickCount % 9 == 0) { // gold lightning jumps between neighbouring monoliths
                int i = pl.getRandom().nextInt(6), j = (i + 1) % 6;
                float sc = pl.getBbHeight() / 1.8f;
                damSpin(id, 0f);
                Vec3 c0 = pl.position();
                Vec3 a0 = damStone(c0, sc, i, now, 1f, 0f).add(0, 2.0 * sc, 0), b0 = damStone(c0, sc, j, now, 1f, 0f).add(0, 2.0 * sc, 0);
                ArkomFx.spell(ArkomFx.ARCS, -1, a0, b0, 1f, 5, 0, GOLD, GOLD_HOT, pl.tickCount);
            }
            if (form && underground(pl) && pl.tickCount % 2 == 0) { // rock dust and gold leaf where it breaks out of the walls
                Vec3[] S = leviathan(pl, 0f, now, now);
                for (int i = 0; i < FISH_N - 1; i += 2)
                    if (solidAt(mc.level, S[i]) != solidAt(mc.level, S[i + 1])) {
                        ArkomFx.mote(ArkomFx.M_ASH, S[i], new Vec3(0, -0.02, 0), 0.5f, 26, ASH, pl.tickCount + i);
                        ArkomFx.mote(ArkomFx.M_LEAF, S[i], new Vec3(0, -0.06, 0), 0.14f, 40, GOLD, pl.tickCount + i + 1);
                    }
            }
            // the ground gives under the weight: a fissure each fifth stack
            int st = (int) s.stacks();
            if (bearing && st >= 5 && st / 5 > CRACKED.get(id)) {
                CRACKED.put(id, st / 5);
                DecalFx.add(pl.position(), Math.min(3.5f, 0.8f + 0.12f * st), 120, 0, false, id * 13 + st);
                cracks(mc.level, pl.position(), 5 + Math.min(5, st / 5), Math.min(4f, 1f + 0.15f * st), 0.8f, 0, 100, 0.05f, id * 13 + st);
                FxPhysics.debris(pl.position().add(0, 0.1, 0), 4, 0.35f, 0);
            } else if (!bearing && st == 0) CRACKED.remove(id);
            if (bearing && pl.tickCount % 25 == 0) // pressure rings pushed out into the ground by the weight
                ring(X_CIRCLE, pl.position(), 0.5f, 3f + 0.06f * Math.min(20, s.stacks()), 0, 30, GOLD, 0.45f + 0.02f * Math.min(20, s.stacks()));
            if (bearing && pl.tickCount % 12 == 0) { // a letter of script drawn up out of the earth into the bearer
                float a = pl.getRandom().nextFloat() * Mth.TWO_PI;
                ArkomFx.mote(ArkomFx.M_GLYPH, pl.position().add(Mth.cos(a) * 1.4, 0.2, Mth.sin(a) * 1.4), new Vec3(-Mth.cos(a) * 0.03, 0.05, -Mth.sin(a) * 0.03),
                        0.22f, 40, (s.flags() & Anon.F_OVER) != 0 ? JADE : GOLD, pl.tickCount);
            }
            if (bearing && pl.tickCount % 2 == 0) { // gold leaf and ash drawn up out of the cracked earth into the bearer
                float a = pl.getRandom().nextFloat() * Mth.TWO_PI;
                ArkomFx.mote(pl.tickCount % 6 == 0 ? ArkomFx.M_ASH : ArkomFx.M_LEAF, pl.position().add(Mth.cos(a) * 1.6, 0.1, Mth.sin(a) * 1.6),
                        new Vec3(-Mth.cos(a) * 0.05, 0.06, -Mth.sin(a) * 0.05), 0.12f, 30, pl.tickCount % 6 == 0 ? ASH : GOLD, pl.tickCount);
            }
            if (form) {
                if (pl.tickCount % 40 == 0) // runic carvings pulsing up the titan's body
                    ArkomFx.spell(ArkomFx.BAND, id, pl.position(), Y, 0.9f, 40, 0, JADE, GOLD_HOT, pl.tickCount);
                if (pl.tickCount % 2 == 0 && !underground(pl)) { // gold leaf and jade stardust falling from the leviathan
                    Vec3[] S = leviathan(pl, 0f, now, now);
                    Vec3 p = S[3 + pl.getRandom().nextInt(FISH_N - 6)];
                    ArkomFx.mote(ArkomFx.M_LEAF, p, new Vec3(0, -0.12, 0), 0.25f, 60, pl.tickCount % 4 == 0 ? JADE : GOLD, pl.tickCount);
                }
            }
        }
        // the bear key: polled raw so it can share Ctrl with sprint
        Player p = mc.player;
        if (p == null || !AnonPower.has(p)) return;
        boolean held = fakeHeld || mc.screen == null && InputConstants.isKeyDown(mc.getWindow().getWindow(), ClientKeys.BEAR.getKey().getValue());
        if (held != sentHeld || ++sendTimer >= 20) {
            sendTimer = 0;
            sentHeld = held;
            PacketDistributor.sendToServer(new FxNet.Bear(held));
        }
    }

    // ================================================================== HUD
    @SubscribeEvent
    public static void layers(RegisterGuiLayersEvent e) {
        e.registerAbove(VanillaGuiLayers.HOTBAR, ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "an_hud"), AnonFx::hud);
    }

    private static final int H_BACK = 0xEE0D0A14, H_GOLD = 0xFFD4A028, H_BEVEL = 0xFF7A4A0A, H_TRIM = 0xFF9A7220, H_HOT = 0xFFFFF0B0,
            H_TEXT = 0xFFFFE7A0, H_GREY = 0xFF8A8494, H_JADE = 0xFF34E8A0;
    private static final int[] CD_MAX = {600, 600, 1200, 3600};

    /** A lacquered panel with a gold frame and a dark bevel inside it. */
    private static void panel(GuiGraphics g, int x0, int y0, int x1, int y1, int frame) {
        g.fill(x0, y0, x1, y1, H_BACK);
        g.renderOutline(x0 - 1, y0 - 1, x1 - x0 + 2, y1 - y0 + 2, frame);
        g.fill(x0, y0, x1, y0 + 1, H_BEVEL);
        g.fill(x0, y1 - 1, x1, y1, H_BEVEL);
    }

    /** Kranok pips: little notched gold brackets hooked round each corner. */
    private static void pips(GuiGraphics g, int x0, int y0, int x1, int y1, int col) {
        int[][] c = {{x0 - 2, y0 - 2, 1, 1}, {x1 + 1, y0 - 2, -1, 1}, {x0 - 2, y1 + 1, 1, -1}, {x1 + 1, y1 + 1, -1, -1}};
        for (int[] k : c) {
            g.fill(Math.min(k[0], k[0] + 3 * k[2]), k[1], Math.max(k[0], k[0] + 3 * k[2]) + 1, k[1] + 1, col);
            g.fill(k[0], Math.min(k[1], k[1] + 3 * k[3]), k[0] + 1, Math.max(k[1], k[1] + 3 * k[3]) + 1, col);
            g.fill(k[0] + 2 * k[2], k[1] + 2 * k[3], k[0] + 2 * k[2] + 1, k[1] + 2 * k[3] + 1, H_HOT); // the curl's tip
        }
    }

    private static int lerpRgb(int a, int b, float t) {
        t = Mth.clamp(t, 0f, 1f);
        int r = (int) Mth.lerp(t, (a >> 16) & 0xFF, (b >> 16) & 0xFF), g = (int) Mth.lerp(t, (a >> 8) & 0xFF, (b >> 8) & 0xFF), bl = (int) Mth.lerp(t, a & 0xFF, b & 0xFF);
        return (r << 16) | (g << 8) | bl;
    }

    private static int alpha(int argb, float a) {
        return ((int) (Mth.clamp(a, 0f, 1f) * ((argb >>> 24) & 0xFF)) << 24) | (argb & 0xFFFFFF);
    }

    /** The world-bearer's mantle: a gilded mana bar to 200%, the weight borne, and the four skill seals. */
    private static void hud(GuiGraphics g, DeltaTracker dt) {
        Minecraft mc = Minecraft.getInstance();
        if (!KlaHud.CUSTOM_HUD || mc.player == null || mc.level == null || mc.options.hideGui || !AnonPower.has(mc.player)) return;
        float time = mc.level.getGameTime() + dt.getGameTimeDeltaPartialTick(false);
        int w = g.guiWidth(), h = g.guiHeight();
        int bw = 112, bh = 6, x0 = w - bw - 10, y = h - 16;
        int m = mine.mana(), half = bw / 2;
        boolean refined = m > 100;
        // the refined arkom breathes: jade light swelling out above and below the frame
        if (refined) {
            float br = 0.5f + 0.5f * Mth.sin(time * 0.2f);
            for (int k = 1; k <= 3; k++) {
                int col = alpha(H_JADE, (0.28f - 0.08f * k) * br);
                g.fill(x0 + half, y - 1 - k, x0 + half + (m - 100) * half / 100, y - k, col);
                g.fill(x0 + half, y + bh + k, x0 + half + (m - 100) * half / 100, y + bh + k + 1, col);
            }
        }
        panel(g, x0, y, x0 + bw, y + bh, H_GOLD);
        pips(g, x0, y, x0 + bw, y + bh, H_GOLD);
        // molten gold to 100%, with a glint travelling along it
        int gw = Math.min(half, m * half / 100);
        if (gw > 0) {
            g.fillGradient(x0, y + 1, x0 + gw, y + bh - 1, 0xFFFFD86A, 0xFFB07A10);
            int gx = x0 + (int) ((time * 1.6f) % (gw + 10)) - 5;
            for (int k = 0; k < 5; k++) {
                int xx = gx + k;
                if (xx >= x0 && xx < x0 + gw) g.fill(xx, y + 1, xx + 1, y + bh - 1, alpha(0xFFFFFFFF, 0.55f - Math.abs(k - 2) * 0.2f));
            }
        }
        if (refined) { // imperial jade past 100%
            int jw = (m - 100) * half / 100;
            g.fillGradient(x0 + half, y + 1, x0 + half + jw, y + bh - 1, 0xFF8CFFD0, 0xFF1A9A68);
        }
        // the hundred mark: a runic needle-diamond
        int dx = x0 + half;
        g.fill(dx, y - 3, dx + 1, y + bh + 3, H_HOT);
        g.fill(dx - 1, y - 2, dx + 2, y - 1, H_HOT);
        g.fill(dx - 1, y + bh + 1, dx + 2, y + bh + 2, H_HOT);
        if (m >= 200 && ((int) (time / 3) % 4 == 0)) { // at the full 200% the frame glitters with gold and jade stardust
            for (int k = 0; k < 4; k++) {
                int sx = x0 + (int) (LiquidFx.rnd((int) (time / 3), k) * bw), sy = LiquidFx.rnd((int) (time / 3), k + 9) > 0.5f ? y - 1 : y + bh;
                g.fill(sx, sy, sx + 1, sy + 1, k % 2 == 0 ? H_HOT : H_JADE);
            }
        }
        g.drawString(mc.font, "มานา " + m + "%", x0, y - 11, refined ? H_JADE : H_TEXT, true);
        // the weight borne: a little rune-carved megalith, flashing white-gold as each stack lands
        float st = mine.stacks();
        boolean bearing = (mine.flags() & Anon.F_BEARING) != 0;
        if (st > 0.01f || bearing) {
            float flash = Math.max(0f, 1f - (mc.level.getGameTime() - hudFlash + dt.getGameTimeDeltaPartialTick(false)) / 8f);
            int stk = Mth.floor(st);
            String txt = "แบกโลก ×" + stk + " (เกราะ +" + stk * 3 + "%)";
            int tw = mc.font.width(txt), tx = x0 + bw - tw, ty = y - 23;
            int ix = tx - 9;
            g.fill(ix, ty, ix + 6, ty + 9, 0xFF2A2630);                                  // the stone
            g.fill(ix + 1, ty - 1, ix + 5, ty, 0xFF2A2630);
            g.renderOutline(ix - 1, ty - 1, 8, 11, flash > 0.3f ? 0xFFFFFFFF : H_TRIM);
            int rune = flash > 0.3f ? 0xFFFFFFFF : (bearing ? H_GOLD : H_BEVEL);            // its rune
            g.fill(ix + 2, ty + 2, ix + 4, ty + 3, rune);
            g.fill(ix + 3, ty + 3, ix + 4, ty + 6, rune);
            g.fill(ix + 2, ty + 6, ix + 5, ty + 7, rune);
            int col = flash > 0f ? 0xFF000000 | lerpRgb(bearing ? 0xFFE7A0 : 0xB9A78A, 0xFFFFFF, flash) : (bearing ? H_TEXT : 0xFFB9A78A);
            g.drawString(mc.font, txt, tx, ty + 1, col, true);
        }
        if ((mine.flags() & Anon.F_FORM) != 0) g.drawString(mc.font, "ปลาอานนท์", x0, y - 23, H_JADE, true);
        // the four seals
        String[] keys = {"R", "V", "C", "X"};
        ResourceLocation[] ids = {Anon.STOMP, Anon.DAM, Anon.TECTONIC, Anon.FORM};
        int sw = 24, sh = 13, gap = 5, sx = x0 + bw - 4 * sw - 3 * gap, yy = y - 42;
        for (int i = 0; i < 4; i++) {
            int cd = net.schwarz.remanaoriginssch.neoforge.logic.Kla.cooldown(mc.player, ids[i]);
            int x = sx + i * (sw + gap);
            boolean ult = i == 3, ready = cd <= 0;
            int frame = ult ? (ready ? H_JADE : 0xFF1F6A50) : (ready ? 0xFFF0C040 : H_TRIM);
            panel(g, x, yy, x + sw, yy + sh, frame);
            if (ult) g.renderOutline(x - 2, yy - 2, sw + 4, sh + 4, ready ? alpha(H_GOLD, 0.8f + 0.2f * Mth.sin(time * 0.15f)) : H_BEVEL); // the god's seal: jade within gold
            if (!ready) { // slate, drained from the top as the cooldown runs out
                float frac = Mth.clamp(cd / (float) CD_MAX[i], 0f, 1f);
                int fh = Math.round((sh - 2) * frac);
                g.fill(x + 1, yy + 1 + (sh - 2 - fh), x + sw - 1, yy + sh - 1, 0xCC2A2833);
                int sweep = yy + 1 + (sh - 2 - fh);
                g.fill(x + 1, sweep, x + sw - 1, sweep + 1, alpha(H_TRIM, 0.9f));
            } else {
                g.fill(x + 1, yy + sh - 2, x + sw - 1, yy + sh - 1, ult ? H_JADE : H_GOLD);
                pips(g, x, yy, x + sw, yy + sh, ult ? H_JADE : H_GOLD);
            }
            String t = ready ? keys[i] : (cd + 19) / 20 + "s";
            g.drawString(mc.font, t, x + sw / 2 - mc.font.width(t) / 2, yy + 3, ready ? (ult ? 0xFFB8FFE0 : H_TEXT) : H_GREY, true);
        }
    }
}
