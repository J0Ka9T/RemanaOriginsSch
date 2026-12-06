package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.data.IronFlowData;
import net.schwarz.remanaoriginssch.neoforge.data.ModAttachments;
import net.schwarz.remanaoriginssch.neoforge.item.LekLaiWeapon;
import net.schwarz.remanaoriginssch.neoforge.item.ModItems;
import net.schwarz.remanaoriginssch.neoforge.logic.FinalMove;
import net.schwarz.remanaoriginssch.neoforge.logic.Kla;
import net.schwarz.remanaoriginssch.neoforge.logic.Anon;
import net.schwarz.remanaoriginssch.neoforge.logic.LakSon;
import net.schwarz.remanaoriginssch.neoforge.logic.Skill1;
import net.schwarz.remanaoriginssch.neoforge.logic.Skill2;
import net.schwarz.remanaoriginssch.neoforge.logic.Skill3;
import net.schwarz.remanaoriginssch.neoforge.logic.Ultimate;
import net.schwarz.remanaoriginssch.neoforge.power.IronFlowPower;
import org.slf4j.Logger;

/**
 * DEV ONLY (create the empty file run/kla_showcase, then runClient): opens "New World", plays every Kla effect in the
 * dev world and saves screenshots to run/screenshots/kla_*.png so the visuals can be checked, then quits.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class Showcase {
    /** Active when run/kla_showcase exists (deleted when the run finishes). */
    private static final java.io.File MARKER = new java.io.File("kla_showcase");
    private static final boolean ON = MARKER.exists();
    private static boolean opened;
    private static final Logger LOG = LogUtils.getLogger();

    private record Step(int at, Consumer<ServerPlayer> server, Runnable client, String shot) {}

    private static final List<Step> STEPS = new ArrayList<>();
    private static int clock = -1, ready;

    private Showcase() {}

    private static void cmd(ServerPlayer p, String c) {
        MinecraftServer s = p.getServer();
        s.getCommands().performPrefixedCommand(s.createCommandSourceStack().withPermission(4).withEntity(p)
                .withPosition(p.position()).withRotation(p.getRotationVector()), c);
    }

    private static void at(int t, Consumer<ServerPlayer> server, Runnable client, String shot) {
        STEPS.add(new Step(t, server, client, shot));
    }

    private static void camera(CameraType type) {
        Minecraft.getInstance().options.setCameraType(type);
    }

    private static void reset(ServerPlayer p) {
        Kla.setMana(p, Kla.MAX_MANA);
        for (var id : new net.minecraft.resources.ResourceLocation[]{Kla.COMBO, Kla.COUNTER, Kla.SMASH, Kla.IRON_BODY}) {
            Kla.setCooldown(p, id, 0);
        }
        IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
        d.endlagUntil = 0;
    }

    private static void hold(ServerPlayer p, int form) {
        ItemStack w = new ItemStack(ModItems.LEK_LAI.get());
        LekLaiWeapon.setForm(w, form);
        p.setItemInHand(InteractionHand.MAIN_HAND, w);
    }

    /** Marker file content picks a short section ("hold", "morph", "skills"); empty = the full run. */
    private static String section() {
        try {
            return new String(java.nio.file.Files.readAllBytes(MARKER.toPath())).trim();
        } catch (java.io.IOException e) {
            return "";
        }
    }

    private static void setup(ServerPlayer p) {
        cmd(p, "origin set @s origins:origin remanaoriginssch:kla");
        cmd(p, "time set noon");
        cmd(p, "weather clear");
        cmd(p, "gamemode creative");
        cmd(p, "effect clear @s");
        cmd(p, "tp @s ~ -60 ~ 0 10"); // back on the superflat surface whatever the last run left
        cmd(p, "kill @e[type=!player]");
        cmd(p, "tp @s ~ ~ ~ 0 10");
        cmd(p, "summon husk ~4 ~ ~2 {NoAI:1b,PersistenceRequired:1b}");  // off to the sides: never between camera and Kla
        cmd(p, "summon husk ~-4 ~ ~3 {NoAI:1b,PersistenceRequired:1b}");
        cmd(p, "summon husk ~3 ~ ~-3 {NoAI:1b,PersistenceRequired:1b}");
        Kla.setMass(p, 60);
        reset(p);
    }

    private static int finish(int t) {
        at(t += 20, null, () -> {
            LOG.info("[showcase] done");
            MARKER.delete();
            Minecraft.getInstance().stop();
        }, null);
        return t;
    }

    /** How each weapon sits in the hand: vanilla iron sword for reference, then the four forms; front, side, first person. */
    private static void buildHold() {
        int t = 0;
        at(t, Showcase::setup, () -> camera(CameraType.THIRD_PERSON_FRONT), null);
        String[] names = {"vanilla", "0", "1", "2", "3", "hammer"};
        at(t += 2, null, () -> Minecraft.getInstance().options.fov().set(30), null); // zoom in on the hand
        for (int i = 0; i < 6; i++) {
            final int k = i;
            at(t += 30, p -> {
                cmd(p, "tp @s ~ ~ ~ 0 10");
                if (k == 0) p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
                else if (k == 5) p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.schwarz.remanaoriginssch.neoforge.item.ModItems.HAMMER.get()));
                else hold(p, k - 1);
            }, () -> camera(CameraType.THIRD_PERSON_FRONT), null);
            at(t += 12, null, null, "grip_" + names[k] + "_front");
            at(t += 2, p -> cmd(p, "tp @s ~ ~ ~ 90 10"), null, null);
            at(t += 8, null, null, "grip_" + names[k] + "_side");
            at(t += 2, p -> cmd(p, "tp @s ~ ~ ~ 0 10"), () -> camera(CameraType.FIRST_PERSON), null);
            at(t += 8, null, null, "grip_" + names[k] + "_fp");
            // swing smear, seen from behind and from the front
            at(t += 4, p -> p.swing(InteractionHand.MAIN_HAND, true), () -> camera(CameraType.THIRD_PERSON_BACK), null);
            at(t += 2, null, null, "grip_" + names[k] + "_swing_a");
            at(t += 14, p -> p.swing(InteractionHand.MAIN_HAND, true), () -> camera(CameraType.THIRD_PERSON_FRONT), null);
            at(t += 2, null, null, "grip_" + names[k] + "_swing_b");
        }
        at(t += 2, null, () -> Minecraft.getInstance().options.fov().set(70), null);
        // hotbar icons (gui perspective of the LOD models)
        at(t += 4, p -> {
            p.getInventory().clearContent();
            for (String n : new String[]{"kla_knuckle", "kla_sword", "kla_mace", "kla_scythe", "hammer"})
                cmd(p, "give @s remanaoriginssch:" + n);
            p.getInventory().selected = 5;
        }, () -> Minecraft.getInstance().options.hideGui = false, null);
        at(t += 10, null, null, "grip_icons");
        finish(t);
    }

    // ---- perf: frame time with a crowd of armor stands holding one item each (DEV measure for the mesh budget)
    private static boolean perfOn;
    private static long perfLast;
    private static final List<Long> PERF = new ArrayList<>();

    @SubscribeEvent
    public static void frame(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre e) {
        if (!perfOn) return;
        long now = System.nanoTime();
        if (perfLast != 0) PERF.add(now - perfLast);
        perfLast = now;
    }

    /** 400 invisible armor stands in front of the camera, each holding the item; mean / p95 frame ms per item. */
    private static void buildPerf() {
        int t = 0;
        at(t, Showcase::setup, () -> {
            camera(CameraType.FIRST_PERSON);
            Minecraft.getInstance().options.framerateLimit().set(260); // 260 = unlimited
            Minecraft.getInstance().options.enableVsync().set(false);
        }, null);
        String[] items = {"", "minecraft:iron_sword", "remanaoriginssch:kla_scythe", "remanaoriginssch:kla_sword",
                "remanaoriginssch:kla_mace", "remanaoriginssch:kla_knuckle", "remanaoriginssch:hammer", ""};
        for (String it : items) {
            at(t += 20, p -> {
                cmd(p, "tp @s ~ ~ ~ 0 8");
                cmd(p, "kill @e[type=!player]");
                p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                String hand = it.isEmpty() ? "{}" : "{id:\"" + it + "\",count:1}";
                for (int x = 0; x < 20; x++)
                    for (int z = 0; z < 20; z++)
                        cmd(p, "summon armor_stand ~" + (x - 9.5) * 1.2 + " ~ ~" + (4 + z * 1.2)
                                + " {Invisible:1b,NoGravity:1b,ShowArms:1b,Rotation:[180f,0f],HandItems:[" + hand + ",{}]}");
            }, null, null);
            t += 40;
            for (boolean gpu : new boolean[]{true, false, true, false}) { // A/B twice, same stands, same run
                at(t, null, () -> {
                    MeshVbo.enabled = gpu;
                    PERF.clear();
                    perfLast = 0;
                    perfOn = true;
                }, null);
                at(t += 60, null, () -> {
                    perfOn = false;
                    long[] s = PERF.stream().mapToLong(Long::longValue).sorted().toArray();
                    double mean = java.util.Arrays.stream(s).average().orElse(0) / 1e6;
                    double p95 = s.length == 0 ? 0 : s[(int) (s.length * 0.95)] / 1e6;
                    LOG.info("[perf] {} {} frames={} mean={} ms p95={} ms vbos={} path={}", it.isEmpty() ? "(empty)" : it, gpu ? "GPU" : "CPU",
                            s.length, String.format("%.3f", mean), String.format("%.3f", p95), MeshVbo.cached(), MeshVbo.lastPath);
                }, "perf_" + (it.isEmpty() ? "empty" : it.substring(it.indexOf(':') + 1)) + (gpu ? "_gpu" : "_cpu"));
                t += 5;
            }
            at(t, null, () -> MeshVbo.enabled = true, null);
        }
        finish(t);
    }

    /** Kla slashes: each form swung twice from behind (two combo steps), once in first person, then a hit from the side. */
    private static void buildSlash() {
        int t = 0;
        at(t, Showcase::setup, () -> camera(CameraType.THIRD_PERSON_BACK), null);
        for (int f = 0; f < 4; f++) {
            final int form = f;
            at(t += 20, p -> {
                cmd(p, "tp @s ~ ~ ~ 0 5");
                cmd(p, "kill @e[type=husk]");
                hold(p, form);
            }, () -> camera(CameraType.THIRD_PERSON_BACK), null);
            for (int v = 0; v < 2; v++) {
                at(t += 16, p -> p.swing(InteractionHand.MAIN_HAND, true), null, null);
                at(t += 2, null, null, "slash_" + form + "_" + v + "_b");
                at(t += 2, null, null, "slash_" + form + "_" + v + "_d");
            }
            at(t += 14, p -> p.swing(InteractionHand.MAIN_HAND, true), () -> camera(CameraType.FIRST_PERSON), null);
            at(t += 2, null, null, "slash_" + form + "_fp");
            at(t += 14, p -> {
                cmd(p, "tp @s ~ ~ ~ 0 5");
                cmd(p, "summon husk ~ ~ ~2.3 {NoAI:1b,PersistenceRequired:1b}");
            }, () -> camera(CameraType.THIRD_PERSON_FRONT), null);
            at(t += 20, p -> {
                var near = p.level().getEntitiesOfClass(net.minecraft.world.entity.monster.Husk.class, p.getBoundingBox().inflate(3.5));
                if (!near.isEmpty()) p.attack(near.get(0));
                p.swing(InteractionHand.MAIN_HAND, true);
            }, null, null);
            at(t += 2, null, null, "slash_" + form + "_hit");
        }
        finish(t);
    }

    /** War Hammer hits: the impact frame filmed tick by tick, first person then from the side. */
    private static void buildHammer() {
        int t = 0;
        at(t, Showcase::setup, () -> camera(CameraType.FIRST_PERSON), null);
        for (int pass = 0; pass < 2; pass++) {
            final boolean fp = pass == 0;
            at(t += 30, p -> {
                cmd(p, "tp @s ~ ~ ~ 0 10");
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.schwarz.remanaoriginssch.neoforge.item.ModItems.HAMMER.get()));
                cmd(p, "kill @e[type=husk]");
                cmd(p, "summon husk ~ ~ ~2.3 {NoAI:1b,PersistenceRequired:1b}");
            }, () -> camera(fp ? CameraType.FIRST_PERSON : CameraType.THIRD_PERSON_FRONT), null);
            at(t += 20, p -> {
                var near = p.level().getEntitiesOfClass(net.minecraft.world.entity.monster.Husk.class, p.getBoundingBox().inflate(3.5));
                if (!near.isEmpty()) p.attack(near.get(0));
                p.swing(InteractionHand.MAIN_HAND, true);
            }, null, null);
            String v = fp ? "fp" : "tp";
            at(t += 1, null, null, "hammer_" + v + "_1");
            at(t += 1, null, null, "hammer_" + v + "_2");
            at(t += 1, null, null, "hammer_" + v + "_3");
            at(t += 2, null, null, "hammer_" + v + "_5");
        }
        finish(t);
    }

    /** Weapon shift: each form change filmed at several moments, front and first person. */
    private static void buildMorph() {
        int t = 0;
        at(t, p -> {
            setup(p);
            hold(p, LekLaiWeapon.FIST);
        }, () -> camera(CameraType.THIRD_PERSON_FRONT), null);
        for (int pass = 0; pass < 2; pass++) {
            final boolean fp = pass == 1;
            for (int f = 1; f <= 4; f++) {
                final int form = f % 4;
                at(t += 20, p -> LekLaiWeapon.shiftTo(p, form), () -> camera(fp ? CameraType.FIRST_PERSON : CameraType.THIRD_PERSON_FRONT), null);
                String v = (fp ? "fp_" : "") + form;
                at(t += 1, null, null, "morph_" + v + "_1");
                at(t += 2, null, null, "morph_" + v + "_3");
                at(t += 2, null, null, "morph_" + v + "_5");
                at(t += 3, null, null, "morph_" + v + "_8");
            }
        }
        finish(t);
    }

    /** Skills 2..Final Move, each beat captured. */
    private static void anonReset(ServerPlayer p) {
        for (var id : new net.minecraft.resources.ResourceLocation[]{Anon.STOMP, Anon.DAM, Anon.TECTONIC, Anon.FORM}) Kla.setCooldown(p, id, 0);
        Anon.setMana(p, 100);
        p.getData(net.schwarz.remanaoriginssch.neoforge.data.ModAttachments.ANON).blessingReady = 0;
    }

    private static void husks(ServerPlayer p) {
        cmd(p, "kill @e[type=husk]");
        cmd(p, "summon husk ~9 ~ ~6 {NoAI:1b,PersistenceRequired:1b}");
        cmd(p, "summon husk ~-10 ~ ~5 {NoAI:1b,PersistenceRequired:1b}");
        cmd(p, "summon husk ~6 ~ ~-9 {NoAI:1b,PersistenceRequired:1b}");
        cmd(p, "summon husk ~-5 ~ ~12 {NoAI:1b,PersistenceRequired:1b}");
    }

    /** Anon (the earth bearer): bearing, stomp, dam, tectonic shift, Anon form, the earth's blessing. */
    private static void buildAnon() {
        int t = 0;
        at(t, p -> {
            setup(p);
            cmd(p, "origin set @s origins:origin remanaoriginssch:anon");
        }, () -> {
            if (net.minecraft.client.Minecraft.getInstance().player != null && net.minecraft.client.Minecraft.getInstance().player.isDeadOrDying())
                net.minecraft.client.Minecraft.getInstance().player.respawn();
            camera(CameraType.THIRD_PERSON_FRONT);
            gui = true;
        }, null);
        at(t += 20, p -> anonReset(p), () -> AnonFx.fakeHeld = true, null);
        at(t += 70, null, null, "an_bear_a");
        at(t += 120, null, null, "an_bear_b");
        at(t += 2, null, () -> AnonFx.fakeHeld = false, null);
        at(t += 6, null, null, "an_release");
        at(t += 10, p -> husks(p), null, null);
        at(t += 20, p -> {
            anonReset(p);
            Anon.stomp(p);
        }, null, null);
        at(t += 3, null, null, "an_stomp_a");
        at(t += 6, null, null, "an_stomp_b");
        at(t += 14, null, null, "an_stomp_c");
        at(t += 20, p -> husks(p), null, null);
        at(t += 10, p -> {
            anonReset(p);
            Anon.dam(p);
        }, null, null);
        at(t += 6, null, null, "an_dam_a");
        at(t += 20, p -> cmd(p, "damage @s 30 minecraft:generic"), null, null);
        at(t += 2, null, null, "an_dam_hit");
        at(t += 54, null, null, "an_dam_end");
        at(t += 20, p -> husks(p), null, null);
        at(t += 10, p -> {
            anonReset(p);
            Anon.tectonic(p);
        }, null, null);
        at(t += 8, null, null, "an_tect_a");
        at(t += 8, null, null, "an_tect_b");
        at(t += 10, null, null, "an_tect_c");
        at(t += 30, p -> {
            anonReset(p);
            Anon.form(p);
        }, null, null);
        at(t += 6, null, null, "an_form_a");
        at(t += 6, null, null, "an_form_a2");
        at(t += 14, null, null, "an_form_a3");
        at(t += 30, null, null, "an_form_b");
        at(t += 20, null, null, "an_form_b2");
        for (int i = 0; i < 5; i++) at(t += 4, p -> cmd(p, "tp @s ~ ~ ~-1.5"), null, null);
        at(t += 2, null, () -> camera(CameraType.THIRD_PERSON_BACK), "an_form_c");
        at(t += 2, p -> cmd(p, "fill ~-14 ~5 ~-14 ~14 ~6 ~14 stone"), null, null); // a cave roof: the leviathan goes underground
        at(t += 30, null, null, "an_cave_a");
        at(t += 15, null, null, "an_cave_b");
        at(t += 2, p -> cmd(p, "fill ~-14 ~5 ~-14 ~14 ~6 ~14 air"), null, null);
        at(t += 10, p -> {
            cmd(p, "gamemode survival");
            Anon.setMana(p, 74);
            cmd(p, "damage @s 500 minecraft:generic");
        }, () -> camera(CameraType.THIRD_PERSON_FRONT), null);
        at(t += 4, null, null, "an_revive");
        at(t += 20, p -> cmd(p, "gamemode creative"), null, "an_revive_b");
        finish(t);
    }

    /** Iron Body awakening and the Final Move only, with dense shots of each beat. */
    private static void buildUlt() {
        int t = 0;
        at(t, p -> setup(p), () -> {
            camera(CameraType.THIRD_PERSON_FRONT);
            gui = false;
        }, null);
        at(t += 30, p -> {
            reset(p);
            Kla.setMass(p, 100);
            Ultimate.perform(p);
        }, null, null);
        at(t += 12, null, null, "aw_fall");
        at(t += 14, null, null, "aw_landed");
        at(t += 30, null, null, "aw_p1");
        at(t += 9, p -> cmd(p, "tp @s ~ ~ ~ 30 0"), null, null);
        at(t += 2, null, null, "aw_p1_beat");
        at(t += 4, p -> p.getData(ModAttachments.IRON_FLOW).ultEnd = p.level().getGameTime(), null, null);
        at(t += 5, null, null, "aw_streams");
        at(t += 9, null, null, "aw_land");
        at(t += 4, null, null, "aw_vacuum");
        at(t += 25, null, null, "aw_p2");
        at(t += 2, null, () -> camera(CameraType.THIRD_PERSON_BACK), "aw_p2_back");
        for (int i = 0; i < 5; i++) at(t += 3, p -> cmd(p, "tp @s ~ ~ ~-1"), null, null);
        at(t += 2, null, null, "aw_steps");
        at(t += 2, p -> {
            cmd(p, "kill @e[type=husk]");
            cmd(p, "summon husk ^ ^ ^7 {NoAI:1b,PersistenceRequired:1b,Health:200f,attributes:[{id:\"minecraft:generic.max_health\",base:200d}]}");
        }, null, null);
        at(t += 2, p -> {
            reset(p);
            Kla.setMana(p, Kla.MAX_MANA);
            Kla.setMass(p, 100);
            FinalMove.perform(p);
        }, () -> camera(CameraType.THIRD_PERSON_BACK), null);
        at(t += 10, null, null, "fm_gather_a");
        at(t += 18, null, null, "fm_gather_b");
        at(t += 10, null, null, "fm_t0");
        at(t += 1, null, null, "fm_t1");
        at(t += 1, null, null, "fm_t2");
        at(t += 1, null, null, "fm_t3");
        at(t += 1, null, null, "fm_t4");
        at(t += 3, null, null, "fm_impact");
        at(t += 6, null, null, "fm_plunge");
        at(t += 9, null, null, "fm_after");
        at(t += 20, null, null, "ult_end");
        finish(t);
    }

    private static void buildSkills() {
        int t = 0;
        at(t, p -> {
            setup(p);
            hold(p, LekLaiWeapon.SWORD);
        }, () -> camera(CameraType.THIRD_PERSON_FRONT), null);
        // Skill 2: armed, then a melee hit triggers the counter; then a whiffed stance
        at(t += 30, p -> {
            reset(p);
            Skill2.perform(p);
        }, null, null);
        at(t += 4, null, null, "s2_armed_a");
        at(t += 10, null, null, "s2_armed_b");
        at(t += 2, p -> {
            var near = p.level().getEntitiesOfClass(net.minecraft.world.entity.monster.Husk.class, p.getBoundingBox().inflate(6));
            cmd(p, "gamemode survival"); // creative ignores damage, so the counter would never trigger
            if (!near.isEmpty()) p.hurt(p.damageSources().mobAttack(near.get(0)), 1f);
            cmd(p, "gamemode creative");
        }, null, null);
        at(t += 1, null, null, "s2_trigger_a");
        at(t += 3, null, null, "s2_trigger_b");
        at(t += 6, null, null, "s2_trigger_c");
        at(t += 30, p -> {
            reset(p);
            Skill2.perform(p);
        }, null, null);
        at(t += 100, null, null, "s2_miss");
        // Skill 3
        at(t += 20, p -> {
            reset(p);
            Kla.setMass(p, 100);
            Skill3.perform(p);
        }, () -> camera(CameraType.THIRD_PERSON_BACK), null);
        at(t += 8, null, null, "s3_build");
        at(t += 10, null, null, "s3_breath");
        at(t += 3, null, null, "s3_release");
        at(t += 6, null, null, "s3_after_a");
        at(t += 15, null, null, "s3_after_b");
        // Ultimate
        at(t += 30, p -> {
            reset(p);
            Kla.setMass(p, 100);
            Ultimate.perform(p);
        }, () -> {
            camera(CameraType.THIRD_PERSON_FRONT);
            gui = true;
        }, null);
        at(t += 8, null, null, "ult_build_a");
        at(t += 8, null, null, "ult_build_b");
        at(t += 10, null, null, "ult_release");
        at(t += 30, null, null, "ult_p1");
        at(t += 4, p -> p.getData(ModAttachments.IRON_FLOW).ultEnd = p.level().getGameTime(), null, null);
        at(t += 20, null, null, "ult_p2");
        for (int i = 0; i < 5; i++) at(t += 3, p -> cmd(p, "tp @s ~ ~ ~-1"), null, null); // molten steps
        at(t += 2, null, () -> camera(CameraType.THIRD_PERSON_BACK), "ult_steps");
        at(t += 2, null, () -> camera(CameraType.FIRST_PERSON), null);
        at(t += 4, null, null, "ult_fp");
        at(t += 2, null, () -> camera(CameraType.THIRD_PERSON_FRONT), null);
        // Final Move
        at(t += 2, p -> {
            cmd(p, "kill @e[type=husk]");
            cmd(p, "summon husk ^ ^ ^7 {NoAI:1b,PersistenceRequired:1b,Health:200f,attributes:[{id:\"minecraft:generic.max_health\",base:200d}]}");
        }, null, null);
        at(t += 2, p -> {
            reset(p);
            Kla.setMana(p, Kla.MAX_MANA);
            Kla.setMass(p, 100);
            FinalMove.perform(p);
        }, () -> {
            camera(CameraType.THIRD_PERSON_BACK);
            gui = true;
        }, null);
        at(t += 10, null, null, "fm_gather_a");
        at(t += 18, null, null, "fm_gather_b");
        at(t += 9, null, null, "fm_t0");
        at(t += 1, null, null, "fm_t1");
        at(t += 1, null, null, "fm_t2");
        at(t += 1, null, null, "fm_release");
        at(t += 1, null, null, "fm_negative");
        at(t += 1, null, null, "fm_t5");
        at(t += 3, null, null, "fm_impact");
        at(t += 20, null, null, "fm_after");
        at(t += 20, null, null, "ult_end");
        finish(t);
    }

    /** Phi Lak Son: devour a rift, then every ability, at dusk. */
    private static void buildLakSon() {
        int t = 0;
        at(t, p -> {
            cmd(p, "origin set @s origins:origin remanaoriginssch:lak_son");
            cmd(p, "time set 12800");
            cmd(p, "weather clear");
            cmd(p, "gamemode creative");
            cmd(p, "kill @e[type=!player]");
            cmd(p, "tp @s ~ ~ ~ 0 10");
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }, () -> camera(CameraType.THIRD_PERSON_BACK), null);
        // Passive 2: a supernatural death leaves a rift; devour it
        at(t += 30, p -> cmd(p, "summon enderman ~ ~ ~3 {NoAI:1b}"), null, null);
        at(t += 10, p -> cmd(p, "kill @e[type=enderman]"), null, null);
        at(t += 25, null, null, "ls_core");
        at(t += 2, p -> {
            cmd(p, "tp @s ~ ~ ~2.6 0 10");
            p.setShiftKeyDown(true);
        }, null, null);
        at(t += 20, null, null, "ls_devour_a");
        at(t += 24, null, null, "ls_devour_b");
        at(t += 4, p -> {
            p.setShiftKeyDown(false);
            LakSon.data(p).devoured = 10;
            LakSon.data(p).deathCheatReady = 0;
            LakSon.data(p).lifespan = 80f;
            LOG.info("[showcase] lak son devoured, unlocked");
        }, null, null);
        // Erase Self
        at(t += 20, p -> LakSon.erase(p), () -> camera(CameraType.THIRD_PERSON_FRONT), null);
        at(t += 3, null, null, "ls_erase_a");
        at(t += 10, null, null, "ls_erase_b");
        at(t += 4, null, () -> camera(CameraType.FIRST_PERSON), null);
        at(t += 4, null, null, "ls_erase_fp");
        at(t += 2, p -> LakSon.erase(p), () -> camera(CameraType.THIRD_PERSON_FRONT), null);
        at(t += 4, null, null, "ls_reveal");
        // Hidden Domain on a husk in front
        at(t += 20, p -> {
            cmd(p, "summon husk ~ ~ ~2.6 {NoAI:1b,PersistenceRequired:1b}");
            reset(p);
        }, () -> camera(CameraType.THIRD_PERSON_BACK), null);
        at(t += 10, p -> LakSon.domain(p), null, null);
        at(t += 4, null, null, "ls_domain_a");
        at(t += 5, null, null, "ls_domain_m");
        at(t += 5, null, null, "ls_domain_b");
        at(t += 2, p -> LakSon.domain(p), null, null); // release
        at(t += 5, null, null, "ls_domain_release");
        // Hidden Domain on yourself (sneak), seen from inside
        at(t += 20, p -> {
            Kla.setCooldown(p, LakSon.DOMAIN, 0);
            p.setShiftKeyDown(true);
            LakSon.domain(p);
            p.setShiftKeyDown(false);
        }, () -> camera(CameraType.FIRST_PERSON), null);
        at(t += 14, null, null, "ls_domain_self");
        at(t += 2, p -> {
            p.setShiftKeyDown(true); // sneak + R lets everything out
            LakSon.domain(p);
            p.setShiftKeyDown(false);
        }, () -> camera(CameraType.THIRD_PERSON_BACK), null);
        // Disarm a sword-armed zombie
        at(t += 20, p -> {
            cmd(p, "kill @e[type=husk]");
            cmd(p, "summon zombie ~ ~ ~4 {NoAI:1b,PersistenceRequired:1b,HandItems:[{id:\"minecraft:iron_sword\",count:1},{}]}");
        }, null, null);
        at(t += 10, p -> LakSon.disarm(p), null, null);
        at(t += 4, null, null, "ls_disarm_a");
        at(t += 10, null, null, "ls_disarm_b");
        // Hidden Weight + an air dash
        at(t += 20, p -> LakSon.weightless(p), () -> camera(CameraType.THIRD_PERSON_FRONT), null);
        at(t += 5, null, null, "ls_weight_a");
        at(t += 10, null, null, "ls_weight_b");
        at(t += 2, p -> {
            p.setOnGround(false);
            LakSon.weightless(p);
        }, null, null);
        at(t += 3, null, null, "ls_dash");
        // Layered Concealment: seal the zombie, then hide wounds
        at(t += 30, p -> {
            reset(p);
            Kla.setCooldown(p, LakSon.CONCEAL, 0);
            cmd(p, "tp @s ~ ~ ~ 0 10");
        }, () -> camera(CameraType.THIRD_PERSON_BACK), null);
        at(t += 4, p -> LakSon.conceal(p), null, null);
        at(t += 6, null, null, "ls_seal_a");
        at(t += 14, null, null, "ls_seal_b");
        at(t += 10, null, null, "ls_seal_c");
        at(t += 2, p -> {
            reset(p);
            Kla.setCooldown(p, LakSon.CONCEAL, 0);
            cmd(p, "gamemode survival");
            p.setHealth(6f);
            p.setShiftKeyDown(true);
            LakSon.conceal(p);
            p.setShiftKeyDown(false);
        }, () -> camera(CameraType.THIRD_PERSON_FRONT), null);
        at(t += 6, null, null, "ls_wounds");
        // Death Concealment
        at(t += 30, p -> {
            var d = LakSon.data(p);
            LOG.info("[showcase] before death: devoured {} ready {} now {} lifespan {}", d.devoured, d.deathCheatReady, p.level().getGameTime(), d.lifespan);
            cmd(p, "kill @s");
        }, () -> gui = true, null);
        at(t += 1, null, null, "ls_death_neg");
        at(t += 3, null, null, "ls_death_a");
        at(t += 16, null, null, "ls_death_b");
        at(t += 4, p -> {
            LOG.info("[showcase] alive after death veil = {} hp {}", p.isAlive(), p.getHealth());
            cmd(p, "gamemode creative");
        }, null, null);
        // close-up of the ghost hands from the side
        at(t += 30, p -> {
            if (LakSon.data(p).erased) LakSon.erase(p);
            cmd(p, "kill @e[type=!player]");
            cmd(p, "tp @s ~ ~ ~ 0 10");
            cmd(p, "summon husk ~1.8 ~ ~ {NoAI:1b,PersistenceRequired:1b,Rotation:[90f,0f]}");
        }, () -> camera(CameraType.THIRD_PERSON_FRONT), null);
        for (int m = 0; m < 3; m++) {
            final int mode = m;
            at(t += 10, p -> {
                var lv = (net.minecraft.server.level.ServerLevel) p.level();
                var husk = lv.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, p.getBoundingBox().inflate(4), e -> e != p).stream().findFirst().orElse(null);
                if (husk == null) return;
                if (mode == 2) LakSon.vfx(lv, LakSon.HANDS, husk.getId(), husk.position(), net.minecraft.world.phys.Vec3.ZERO, 1.3f, 2, 30);
                else LakSon.vfx(lv, LakSon.HANDS, husk.getId(), husk.position().add(0, 0, 3), net.minecraft.world.phys.Vec3.ZERO, mode == 0 ? 1f : 0.55f, mode, 22);
            }, null, null);
            at(t += 5, null, null, "ls_hand" + m + "_a");
            at(t += 5, null, null, "ls_hand" + m + "_b");
            at(t += 6, null, null, "ls_hand" + m + "_c");
        }
        finish(t);
    }

    private static boolean gui; // show the HUD in the shots from here on

    /** Skill 1, all four steps, dense frames of each, seen from behind. */
    private static void buildCombo() {
        int t = 0;
        at(t, p -> setup(p), () -> {
            camera(CameraType.THIRD_PERSON_BACK);
            gui = false;
        }, null);
        at(t += 20, p -> {
            reset(p);
            hold(p, LekLaiWeapon.FIST);
            cmd(p, "kill @e[type=husk]");
            cmd(p, "summon husk ^ ^ ^3 {NoAI:1b,PersistenceRequired:1b}");
            cmd(p, "summon husk ^2 ^ ^2 {NoAI:1b,PersistenceRequired:1b}");
        }, null, null);
        int[][] shots = {{1, 2, 4}, {1, 3, 5}, {1, 3, 6}, {4, 6, 7, 9}};
        for (int s = 0; s < 4; s++) {
            final int step = s;
            at(t += 14, p -> {
                cmd(p, "tp @s ~ ~ ~ facing ^ ^ ^5");
                Skill1.perform(p);
            }, null, null);
            int last = 0;
            for (int k : shots[s]) {
                at(t += k - last, null, null, "cb" + step + "_" + k);
                last = k;
            }
        }
        finish(t + 10);
    }

    // ------------------------------------------------------------------ gameplay test ("test" section): asserts, no screenshots
    private static int pass, fail;

    private static void chk(String name, boolean ok) {
        if (ok) pass++;
        else fail++;
        LOG.info("[test] {} {}", ok ? "PASS" : "FAIL", name);
    }

    private static void shift(boolean down) {
        Minecraft.getInstance().options.keyShift.setDown(down);
    }

    private static final double[] POS = new double[3];

    private static void testSetup(ServerPlayer p, String origin) {
        cmd(p, "origin set @s origins:origin remanaoriginssch:" + origin);
        cmd(p, "time set noon");
        cmd(p, "weather clear");
        cmd(p, "gamemode survival");
        cmd(p, "effect clear @s");
        cmd(p, "tp @s ~ -60 ~ 0 0");
        cmd(p, "kill @e[type=!player]");
        cmd(p, "tp @s ~ ~ ~ 0 0");
        p.setHealth(p.getMaxHealth());
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }

    /** Anon, Lak Son and Kla changes of this round, run for real in the dev world. */
    private static void buildTest() {
        int t = 0;
        // ---- Anon
        at(t, p -> {
            testSetup(p, "anon");
        }, null, null);
        at(t += 30, p -> {
            anonReset(p);
            chk("mixin hook installed", net.schwarz.remanaoriginssch.PhaseHook.phasing != null);
            chk("anon origin active", Anon.has(p));
            LOG.info("[test] info start y={} onGround={}", p.getY(), p.onGround());
        }, null, null);
        at(t += 20, p -> {
            Anon.form(p);
            chk("anon form on", Anon.data(p).formUntil > p.level().getGameTime());
        }, () -> shift(true), null);
        at(t += 22, p -> { // the void under the superflat floor ends a dive soon: look right after it starts
            LOG.info("[test] info sneak={} onGround={} y={} sneakTicks={}", p.isShiftKeyDown(), p.onGround(), p.getY(), Anon.data(p).sneakTicks);
            chk("burrow starts after sneaking 15 ticks", Anon.data(p).burrow);
            chk("server player noPhysics while burrowing (mixin)", p.noPhysics);
        }, () -> {
            var cp = Minecraft.getInstance().player;
            chk("client burrow flag synced", Anon.clientBurrow);
            chk("client player noPhysics while burrowing (mixin)", cp != null && cp.noPhysics);
        }, null);
        at(t += 18, p -> LOG.info("[test] info burrow y={} burrow={}", p.getY(), Anon.data(p).burrow), () -> shift(false), null);
        at(t += 5, p -> cmd(p, "tp @s ~ -60 ~ 0 0"), null, null);
        at(t += 70, p -> {
            chk("burrow ends once it surfaces", !Anon.data(p).burrow);
            chk("noPhysics off after surfacing", !p.noPhysics);
            cmd(p, "effect clear @s");
            cmd(p, "tp @s ~ -60 ~ 0 0");
            anonReset(p);
            Kla.setCooldown(p, Anon.DAM, 0);
        }, null, null);
        // ground dash
        at(t += 10, p -> {
            POS[0] = p.getX();
            POS[1] = p.getY();
            POS[2] = p.getZ();
            cmd(p, "summon husk ~ ~ ~8 {NoAI:1b,PersistenceRequired:1b,Health:100f,attributes:[{id:\"minecraft:generic.max_health\",base:100d}]}");
            Anon.dam(p);
            chk("dash armed", Anon.data(p).dashUntil > p.level().getGameTime());
            chk("dash shell armed", Anon.data(p).shellUntil > p.level().getGameTime());
        }, null, null);
        at(t += 25, p -> {
            double dist = Math.sqrt((p.getX() - POS[0]) * (p.getX() - POS[0]) + (p.getZ() - POS[2]) * (p.getZ() - POS[2]));
            LOG.info("[test] info dash travelled {} blocks", dist);
            chk("dash moved > 10 blocks in 25 ticks", dist > 10);
            var husk = p.level().getEntitiesOfClass(net.minecraft.world.entity.monster.Husk.class, p.getBoundingBox().inflate(40));
            chk("dash hurt the husk in its path", !husk.isEmpty() && husk.get(0).getHealth() < husk.get(0).getMaxHealth());
        }, null, null);
        at(t += 5, p -> {
            float before = p.getHealth();
            cmd(p, "damage @s 12 minecraft:generic");
            chk("shell absorbs damage", p.getHealth() >= before - 0.01f);
            chk("absorbed damage counted", Anon.data(p).absorbed > 0);
        }, null, null);
        at(t += 100, p -> {
            AnonDataLog(p);
            chk("shell end arms strike", Anon.data(p).strikeDmg > 0);
        }, null, null);
        // airborne 3d dash
        at(t += 5, p -> {
            cmd(p, "tp @s ~ ~12 ~ 0 40");
            anonReset(p);
            Kla.setCooldown(p, Anon.DAM, 0);
        }, null, null);
        at(t += 4, p -> {
            Anon.dam(p);
            chk("airborne dash follows aim downward", Anon.data(p).dashDir.y < -0.3);
        }, null, null);
        at(t += 8, p -> chk("airborne dash lost height", p.getY() < -60 + 12 - 3), null, null);

        // ---- Lak Son
        at(t += 60, p -> {
            testSetup(p, "lak_son");
        }, null, null);
        at(t += 30, p -> {
            LakSon.setMana(p, 100);
            Kla.setCooldown(p, LakSon.WEIGHT, 0);
            LakSon.weightless(p);
            chk("weightless sets gravity modifier", LakSon.weightlessNow(p));
        }, null, null);
        at(t += 5, null, () -> chk("client sees weightless (wall-run gate)", LakSon.weightlessNow(Minecraft.getInstance().player)), null);
        at(t += 5, p -> {
            cmd(p, "kill @e[type=!player]");
            cmd(p, "summon husk ~ ~ ~3 {NoAI:1b,PersistenceRequired:1b}");
            LakSon.setMana(p, 200);
            Kla.setCooldown(p, LakSon.CONCEAL, 0);
        }, null, null);
        at(t += 5, p -> {
            LakSon.conceal(p);
            var husk = p.level().getEntitiesOfClass(net.minecraft.world.entity.monster.Husk.class, p.getBoundingBox().inflate(10));
            chk("conceal seals the aimed husk", !husk.isEmpty() && LakSon.sealed(husk.get(0)));
            chk("sealed husk has weakness", !husk.isEmpty() && husk.get(0).hasEffect(net.minecraft.world.effect.MobEffects.WEAKNESS));
        }, null, null);

        // ---- Kla
        at(t += 10, p -> {
            testSetup(p, "kla");
        }, null, null);
        at(t += 30, p -> {
            reset(p);
            Kla.setMass(p, 10);
            int mana = Kla.mana(p);
            Skill3.perform(p);
            chk("skill 3 refused under 25% mass", Kla.mana(p) == mana && p.getData(ModAttachments.IRON_FLOW).slamAt == 0);
            Kla.setMass(p, 60);
            Skill3.perform(p);
            chk("skill 3 fires at 60% mass", p.getData(ModAttachments.IRON_FLOW).slamAt != 0);
            chk("phase 0 not weak", !p.getData(ModAttachments.IRON_FLOW).slamWeak);
        }, null, null);
        at(t += 40, p -> {
            reset(p);
            IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
            d.slamAt = 0;
            d.ultPhase = 2;
            d.ultEnd = p.level().getGameTime() + 600;
            Kla.setMass(p, 30);
            Skill3.perform(p);
            chk("phase II low mass weakens skill 3", d.slamWeak);
        }, null, null);
        at(t += 40, p -> {
            reset(p);
            IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
            d.slamAt = 0;
            d.ultPhase = 1;
            Kla.setMass(p, 100);
            int mana = Kla.mana(p);
            FinalMove.perform(p);
            chk("final move refused in phase I", Kla.mana(p) == mana);
            d.ultPhase = 0;
        }, null, null);
        at(t += 20, null, () -> {
            LOG.info("[test] RESULT pass={} fail={}", pass, fail);
            MARKER.delete();
            Minecraft.getInstance().stop();
        }, null);
    }

    private static void AnonDataLog(ServerPlayer p) {
        var d = Anon.data(p);
        LOG.info("[test] info absorbed={} strikeDmg={} shellUntil={} now={}", d.absorbed, d.strikeDmg, d.shellUntil, p.level().getGameTime());
    }

    private static void build() {
        String sec = section();
        if (sec.equals("test")) {
            buildTest();
            return;
        }
        if (sec.equals("laksonsk")) {
            buildLakSon();
            return;
        }
        if (sec.equals("hold")) {
            buildHold();
            return;
        }
        if (sec.equals("hammer")) {
            buildHammer();
            return;
        }
        if (sec.equals("perf")) {
            buildPerf();
            return;
        }
        if (sec.equals("slash")) {
            buildSlash();
            return;
        }
        if (sec.equals("morph")) {
            buildMorph();
            return;
        }
        if (sec.equals("skills")) {
            buildSkills();
            return;
        }
        if (sec.equals("anon")) {
            buildAnon();
            return;
        }
        if (sec.equals("ult")) {
            buildUlt();
            return;
        }
        if (sec.equals("combo")) {
            buildCombo();
            return;
        }
        int t = 0;
        at(t, p -> {
            cmd(p, "origin set @s origins:origin remanaoriginssch:kla");
            cmd(p, "time set noon");
            cmd(p, "weather clear");
            cmd(p, "gamemode creative");
            cmd(p, "kill @e[type=!player]");
            cmd(p, "tp @s ~ ~ ~ 0 10");
            cmd(p, "summon husk ~ ~ ~4 {NoAI:1b,PersistenceRequired:1b}");
            cmd(p, "summon husk ~2 ~ ~5 {NoAI:1b,PersistenceRequired:1b}");
            cmd(p, "summon husk ~-2 ~ ~5 {NoAI:1b,PersistenceRequired:1b}");
            Kla.setMass(p, 10);
            reset(p);
            hold(p, LekLaiWeapon.FIST);
        }, () -> {
            camera(CameraType.THIRD_PERSON_FRONT);
            Minecraft.getInstance().options.hideGui = true;
        }, null);
        at(t += 30, p -> LOG.info("[showcase] kla power = {}", IronFlowPower.has(p)), null, null);
        // aura at three mass levels
        at(t += 10, null, null, "aura_low");
        at(t += 5, p -> Kla.setMass(p, 55), null, null);
        at(t += 30, null, null, "aura_mid");
        at(t += 5, p -> Kla.setMass(p, 100), null, null);
        at(t += 40, null, null, "aura_max");
        // Metal Devourer: iron blocks nearby + dropped ingots, then sneak to devour
        at(t += 4, p -> {
            Kla.setMass(p, 20);
            cmd(p, "setblock ~3 ~ ~1 minecraft:iron_block");
            cmd(p, "setblock ~-3 ~ ~2 minecraft:iron_block");
            cmd(p, "setblock ~2 ~ ~-3 minecraft:iron_block");
            cmd(p, "summon item ~2 ~1 ~3 {Item:{id:\"minecraft:iron_ingot\",count:3}}");
            cmd(p, "summon item ~-3 ~1 ~4 {Item:{id:\"minecraft:iron_block\",count:1}}");
        }, () -> camera(CameraType.THIRD_PERSON_FRONT), null);
        at(t += 25, null, null, "absorb_passive");
        at(t += 2, p -> p.setShiftKeyDown(true), null, null);
        at(t += 8, null, null, "devour_a");
        at(t += 10, null, null, "devour_b");
        at(t += 25, null, null, "devour_c");
        at(t += 2, p -> {
            p.setShiftKeyDown(false);
            LOG.info("[showcase] mass after devour = {}", Kla.mass(p));
            cmd(p, "fill ~-4 ~ ~-4 ~4 ~ ~4 minecraft:air replace minecraft:iron_block");
        }, null, null);
        // weapons held, each form, front + first person
        for (int f = 0; f < 4; f++) {
            final int form = f;
            at(t += 6, p -> hold(p, form), () -> camera(CameraType.THIRD_PERSON_FRONT), null);
            at(t += 8, null, null, "hold_" + form + "_front");
            at(t += 2, null, () -> camera(CameraType.FIRST_PERSON), null);
            at(t += 6, null, null, "hold_" + form + "_fp");
        }
        // every swing variant from behind
        at(t += 4, null, () -> camera(CameraType.THIRD_PERSON_BACK), null);
        for (int f = 0; f < 4; f++) {
            final int form = f;
            for (int v = 0; v < 4; v++) {
                at(t += 14, p -> {
                    hold(p, form);
                    p.swing(InteractionHand.MAIN_HAND, true);
                }, null, null);
                at(t += 3, null, null, "swing_" + form + "_" + v + "_a");
                at(t += 3, null, null, "swing_" + form + "_" + v + "_b");
                at(t += 5, null, null, "swing_" + form + "_" + v + "_c");
            }
        }
        // melee hits on a dummy, one per form (impact + droplets + sparks)
        for (int f = 0; f < 4; f++) {
            final int form = f;
            at(t += 16, p -> {
                hold(p, form);
                cmd(p, "kill @e[type=husk,distance=..3.5]");
                cmd(p, "summon husk ~ ~ ~2.3 {NoAI:1b,PersistenceRequired:1b}");
            }, null, null);
            at(t += 2, p -> {
                var near = p.level().getEntitiesOfClass(net.minecraft.world.entity.monster.Husk.class, p.getBoundingBox().inflate(3.5));
                if (!near.isEmpty()) p.attack(near.get(0));
                p.swing(InteractionHand.MAIN_HAND, true);
            }, null, null);
            at(t += 2, null, null, "hit_" + form + "_a");
            at(t += 6, null, null, "hit_" + form + "_b");
        }
        // skills
        at(t += 15, p -> {
            reset(p);
            hold(p, LekLaiWeapon.FIST);
        }, () -> camera(CameraType.THIRD_PERSON_FRONT), null);
        for (int s = 0; s < 4; s++) {
            final int step = s;
            at(t += 12, Skill1::perform, null, null);
            at(t += 3, null, null, "combo_" + step);
            at(t += 4, null, null, "combo_" + step + "_b");
        }
        at(t += 15, p -> {
            reset(p);
            Skill2.perform(p);
        }, null, null);
        at(t += 8, null, null, "counter_armed");
        at(t += 90, p -> reset(p), null, null);
        at(t += 2, p -> {
            Kla.setMass(p, 100);
            Skill3.perform(p);
        }, () -> camera(CameraType.THIRD_PERSON_BACK), null);
        at(t += 8, null, null, "smash_build");
        at(t += 12, null, null, "smash_release");
        at(t += 10, null, null, "smash_after");
        at(t += 30, p -> {
            reset(p);
            Kla.setMass(p, 100);
            Ultimate.perform(p);
        }, () -> camera(CameraType.THIRD_PERSON_FRONT), null);
        at(t += 12, null, null, "ult_build");
        at(t += 16, null, null, "ult_release");
        at(t += 30, null, null, "ult_active");
        at(t += 4, p -> {
            IronFlowData d = p.getData(ModAttachments.IRON_FLOW);
            d.ultEnd = p.level().getGameTime(); // jump to Phase II
        }, null, null);
        at(t += 20, null, null, "ult_phase2");
        at(t += 2, p -> {
            cmd(p, "kill @e[type=husk]");
            cmd(p, "summon husk ^ ^ ^7 {NoAI:1b,PersistenceRequired:1b,Health:200f,attributes:[{id:\"minecraft:generic.max_health\",base:200d}]}");
        }, null, null);
        at(t += 2, p -> {
            reset(p);
            Kla.setMana(p, Kla.MAX_MANA);
            Kla.setMass(p, 100);
            FinalMove.perform(p);
        }, () -> camera(CameraType.THIRD_PERSON_BACK), null);
        at(t += 20, null, null, "final_gather");
        at(t += 21, null, null, "final_release");
        at(t += 6, null, null, "final_release_b");
        at(t += 20, null, null, "final_after");
        // night: the mercury must still read when there is no sky to reflect
        at(t += 30, p -> {
            cmd(p, "time set midnight");
            Kla.setMass(p, 80);
            hold(p, LekLaiWeapon.SWORD);
        }, () -> camera(CameraType.THIRD_PERSON_FRONT), null);
        at(t += 30, null, null, "night_aura");
        at(t += 2, p -> p.swing(InteractionHand.MAIN_HAND, true), null, null);
        at(t += 4, null, null, "night_swing");
        at(t += 40, null, () -> {
            LOG.info("[showcase] done");
            MARKER.delete();
            Minecraft.getInstance().stop();
        }, null);
    }

    @SubscribeEvent
    public static void title(net.neoforged.neoforge.client.event.ScreenEvent.Init.Post e) {
        if (!ON || opened || !(e.getScreen() instanceof net.minecraft.client.gui.screens.TitleScreen)) return;
        opened = true;
        Minecraft mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;
        mc.createWorldOpenFlows().openWorld("New World", () -> { });
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        if (!ON) return;
        Minecraft mc = Minecraft.getInstance();
        Player cp = mc.player;
        MinecraftServer srv = mc.getSingleplayerServer();
        if (cp == null || srv == null || mc.level == null) return;
        if (clock < 0) {
            if (++ready < 60) return; // let the world settle
            build();
            clock = 0;
        }
        mc.options.hideGui = !gui && !mc.options.getCameraType().isFirstPerson();
        if (mc.screen != null && !(mc.screen instanceof net.minecraft.client.gui.screens.ChatScreen)) mc.setScreen(null); // the origin picker would cover every shot
        for (Step s : STEPS) {
            if (s.at != clock) continue;
            if (s.server != null) {
                srv.execute(() -> {
                    ServerPlayer sp = srv.getPlayerList().getPlayer(cp.getUUID());
                    if (sp != null) s.server.accept(sp);
                });
            }
            if (s.client != null) s.client.run();
            if (s.shot != null) {
                Screenshot.grab(mc.gameDirectory, "kla_" + s.shot + ".png", mc.getMainRenderTarget(), msg -> { });
            }
        }
        clock++;
    }
}
