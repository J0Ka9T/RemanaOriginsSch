package net.schwarz.remanaoriginssch.neoforge.client;

import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;

/**
 * The breath of silence.
 * <ul>
 *   <li>Hidden (erased, or inside a domain): the world goes muffled and far (quieter, lower), and in the hush a slow
 *       heartbeat and now and then a deep gong (ฆ้อง) carry instead.</li>
 *   <li>Final Move: three ticks of total silence before the fist lands, then the bass.</li>
 * </ul>
 * Client-only, sound only.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class SoundFx {
    private static int silenceIn = -1, silenceLeft, boomIn = -1;
    private static float drone, droneTarget;           // the seismic sub-bass hum, 0..1
    private static int ringIn = -1, duck;              // tinnitus pending; ticks of muffled world after it
    private static float hush; // 0..1, eased

    private SoundFx() {}

    /** Silence everything for {@code ticks} starting in {@code delay} ticks; then a deep boom. */
    static void silence(int delay, int ticks) {
        silenceIn = Math.max(0, delay);
        silenceLeft = ticks;
        boomIn = delay + ticks;
    }

    /** Hold the seismic drone at {@code level} (0..1) this tick: call every tick while weight is borne or power builds. */
    public static void drone(float level) {
        droneTarget = Math.max(droneTarget, Mth.clamp(level, 0f, 1f));
    }

    private static float heldLevel;
    private static int heldTicks;

    /** Hold the drone at {@code level} for {@code ticks} (a seismic build-up), without per-tick calls. */
    public static void droneFor(float level, int ticks) {
        heldLevel = Math.max(heldLevel, level);
        heldTicks = Math.max(heldTicks, ticks);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.level != null) // the swell starts now, not on the next beat
            mc.level.playLocalSound(mc.player.getX(), mc.player.getY(), mc.player.getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.MASTER, 0.4f + 0.5f * level, 0.35f, false);
    }

    /** After a world-shaking release: a high ring in the ears and the world muffled for a moment, {@code delay} ticks from now. */
    public static void tinnitus(int delay) {
        ringIn = Math.max(0, delay);
    }

    /** A high, fading whine heard inside the head. */
    private static final class Ring extends net.minecraft.client.resources.sounds.AbstractTickableSoundInstance {
        private int age;

        Ring() {
            super(SoundEvents.CONDUIT_AMBIENT, SoundSource.MASTER, net.minecraft.util.RandomSource.create());
            this.looping = true;
            this.relative = true;
            this.attenuation = Attenuation.NONE;
            this.pitch = 2f;
            this.volume = 0.6f;
        }

        @Override
        public void tick() {
            if (++age >= 24) stop();
            else volume = 0.6f * (1f - age / 24f) * (1f - age / 24f);
        }
    }

    /** Striking armour: a high anvil ring and the crack of something dense giving way, over the thud. */
    static void clang(net.minecraft.world.phys.Vec3 at) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        mc.level.playLocalSound(at.x, at.y, at.z, SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.7f, 1.85f, false);
        mc.level.playLocalSound(at.x, at.y, at.z, SoundEvents.ITEM_BREAK, SoundSource.PLAYERS, 0.6f, 0.5f, false);
    }

    private static boolean underground;
    private static final java.util.Set<SoundInstance> ECHOES = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    /** Under rock: no sky and a ceiling within 16 blocks. */
    private static boolean underRock(Minecraft mc, Player me) {
        net.minecraft.core.BlockPos head = net.minecraft.core.BlockPos.containing(me.getX(), me.getEyeY(), me.getZ());
        if (mc.level.canSeeSky(head)) return false;
        for (int dy = 1; dy <= 16; dy++)
            if (!mc.level.getBlockState(head.above(dy)).getCollisionShape(mc.level, head.above(dy)).isEmpty()) return true;
        return false;
    }

    private static boolean heavy(SoundInstance s) {
        String p = s.getLocation().getPath();
        return p.contains("explode") || p.contains("sonic_boom") || p.contains("anvil") || p.contains("roar") || p.contains("thunder")
                || p.contains("ravager.step") || p.contains("emerge") || p.contains("deepslate.break") || p.contains("bell");
    }

    private static boolean hidden(Player me) {
        return LakSonFx.mode(me.getId()) != 0;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        Player me = mc.player;
        if (me == null || mc.level == null) return;
        if (silenceIn > 0) silenceIn--;
        else if (silenceIn == 0 && silenceLeft > 0) silenceLeft--;
        if (boomIn >= 0 && boomIn-- == 0) {
            mc.level.playLocalSound(me.getX(), me.getY(), me.getZ(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.MASTER, 1.2f, 0.45f, false);
            mc.level.playLocalSound(me.getX(), me.getY(), me.getZ(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.MASTER, 0.8f, 0.55f, false);
        }
        // the seismic hum: a heartbeat pitched down to a felt rumble, louder with the power held
        if (heldTicks > 0) {
            heldTicks--;
            droneTarget = Math.max(droneTarget, heldLevel);
        } else heldLevel = 0f;
        drone += (droneTarget - drone) * 0.15f;
        droneTarget = 0f;
        if (drone > 0.05f && mc.level.getGameTime() % 18 == 0)
            mc.level.playLocalSound(me.getX(), me.getY(), me.getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.MASTER, 0.25f + 0.6f * drone, 0.35f, false);
        if (ringIn > 0) ringIn--;
        else if (ringIn == 0) {
            ringIn = -1;
            mc.getSoundManager().play(new Ring());
            duck = 16;
        }
        if (duck > 0) duck--;
        if (me.tickCount % 20 == 0) underground = underRock(mc, me);
        boolean h = hidden(me);
        hush += ((h ? 1f : 0f) - hush) * 0.1f;
        if (h) {
            long t = mc.level.getGameTime();
            if (t % 34 == 0) mc.level.playLocalSound(me.getX(), me.getY(), me.getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.MASTER, 0.5f, 0.7f, false);
            if (t % 160 == 80) { // a far gong
                mc.level.playLocalSound(me.getX(), me.getY(), me.getZ(), SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.MASTER, 0.35f, 0.5f, false);
                mc.level.playLocalSound(me.getX(), me.getY(), me.getZ(), SoundEvents.BELL_RESONATE, SoundSource.MASTER, 0.25f, 0.6f, false);
            }
        }
    }

    @SubscribeEvent
    public static void play(PlaySoundEvent e) {
        SoundInstance s = e.getSound();
        if (s == null) return;
        if (underground && heavy(s) && !ECHOES.contains(s)) { // a cave throws the boom back: two echoes, later and fainter
            Minecraft mc = Minecraft.getInstance();
            for (int k = 1; k <= 2; k++) {
                SoundInstance echo = new net.minecraft.client.resources.sounds.SimpleSoundInstance(s.getLocation(), s.getSource(), 0.45f / k, 0.94f - 0.03f * k,
                        net.minecraft.util.RandomSource.create(), false, 0, s.getAttenuation(), s.getX(), s.getY(), s.getZ(), s.isRelative());
                ECHOES.add(echo);
                mc.getSoundManager().playDelayed(echo, 5 * k + 2 * k * k);
            }
        }
        if (s.getSource() == SoundSource.MASTER) return; // our own beats pass
        if (silenceIn == 0 && silenceLeft > 0) { // only the heartbeat of the breath gets through
            if (!s.getLocation().getPath().contains("heartbeat")) e.setSound(null);
            return;
        }
        if (duck > 0 && !(s instanceof TickableSoundInstance)) { // acoustic shock: the world comes through at 40%
            e.setSound(new Muffled(s, 0.4f, 0.92f));
            return;
        }
        if (hush < 0.05f || s instanceof TickableSoundInstance) return;
        if (s.getSource() == SoundSource.VOICE) return;
        e.setSound(new Muffled(s, 1f - 0.7f * hush, 1f - 0.18f * hush));
    }

    /** A sound heard through the veil: quieter and lower. */
    private record Muffled(SoundInstance s, float volume, float pitch) implements SoundInstance {
        @Override public ResourceLocation getLocation() { return s.getLocation(); }
        @Override public WeighedSoundEvents resolve(SoundManager m) { return s.resolve(m); }
        @Override public Sound getSound() { return s.getSound(); }
        @Override public SoundSource getSource() { return s.getSource(); }
        @Override public boolean isLooping() { return s.isLooping(); }
        @Override public boolean isRelative() { return s.isRelative(); }
        @Override public int getDelay() { return s.getDelay(); }
        @Override public float getVolume() { return s.getVolume() * volume; }
        @Override public float getPitch() { return s.getPitch() * pitch; }
        @Override public double getX() { return s.getX(); }
        @Override public double getY() { return s.getY(); }
        @Override public double getZ() { return s.getZ(); }
        @Override public Attenuation getAttenuation() { return s.getAttenuation(); }
        @Override public boolean canStartSilent() { return s.canStartSilent(); }
        @Override public boolean canPlaySound() { return s.canPlaySound(); }
        @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary lib, Sound sound, boolean looping) {
            return s.getStream(lib, sound, looping);
        }
    }
}
