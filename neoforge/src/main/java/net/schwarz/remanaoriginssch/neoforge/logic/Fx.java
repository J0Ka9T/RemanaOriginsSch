package net.schwarz.remanaoriginssch.neoforge.logic;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;

/**
 * Server-side VFX API. Every effect is rendered on the client as liquid-iron / molten geometry
 * (see client.LiquidFx); no vanilla particles are used.
 */
public final class Fx {
    // kinds, mirrored in client.LiquidFx
    public static final int HAND = 0, COAT = 1, BURST = 2, SLASH = 3, RING = 4, SPIKES = 5, TRAIL = 6,
            MARK = 7, CONVERGE = 8, ABSORB = 9, SHELL = 10, FLASH = 11;

    /**
     * false = only Kla's slash and the Lek Lai weapon change are drawn; every other particle, 3D effect, render layer
     * and giant display weapon is hidden. Sounds, screen effects and HUD are not affected.
     * shortcut: hidden effects are still spawned and ticked on the client; delete them if they never come back.
     */
    public static final boolean EXTRA_VFX = false;

    private Fx() {}

    static void send(ServerLevel lv, int kind, int entity, Vec3 at, Vec3 dir, float scale, float aux, int ticks) {
        FxNet.vfx(lv, new FxNet.Vfx(kind, entity, (float) at.x, (float) at.y, (float) at.z,
                (float) dir.x, (float) dir.y, (float) dir.z, scale, aux, ticks, lv.random.nextInt()));
    }

    /** Crescent of liquid iron with a molten edge sweeping around {@code origin}. half = arc half-angle (rad), PI = full spin. */
    public static void slash(ServerLevel lv, Vec3 origin, Vec3 forward, float radius, float half, float tiltDeg) {
        send(lv, SLASH, -1, origin, new Vec3(forward.x, tiltDeg, forward.z), radius, half, 8);
    }

    /** Liquid shockwave rolling outward on the ground. */
    public static void ring(ServerLevel lv, Vec3 center, float radius, int ticks) {
        send(lv, RING, -1, center, Vec3.ZERO, radius, 0, ticks);
    }

    /** Liquid-iron spikes erupting from the ground, then sinking back. */
    public static void spikes(ServerLevel lv, Vec3 center, float radius, int count, float height) {
        send(lv, SPIKES, -1, center, new Vec3(count, 0, 0), radius, height, 18);
    }

    /** Fading liquid streak from a to b. */
    public static void trail(ServerLevel lv, Vec3 a, Vec3 b) {
        send(lv, TRAIL, -1, a, b.subtract(a), 1f, 0, 7);
    }

    /** Liquid arcs splashing out of a point. */
    public static void splash(ServerLevel lv, Vec3 at, float scale) {
        send(lv, BURST, -1, at, Vec3.ZERO, scale, 0, 12);
    }

    /** Molten flash bulb at a point (impact accent). */
    public static void flash(ServerLevel lv, Vec3 at, float scale) {
        send(lv, FLASH, -1, at, Vec3.ZERO, scale, 0, 6);
    }

    /** Warning circle on a locked target spot for {@code ticks}. */
    public static void mark(ServerLevel lv, Vec3 center, float radius, int ticks) {
        send(lv, MARK, -1, center, Vec3.ZERO, radius, 0, ticks);
    }

    /** Liquid streams pulled in from all around into a point. */
    public static void converge(ServerLevel lv, Vec3 at, float scale, int ticks) {
        send(lv, CONVERGE, -1, at, Vec3.ZERO, scale, 0, ticks);
    }

    /** A thread of metal flowing from {@code from} into the entity. */
    public static void absorb(ServerLevel lv, Vec3 from, Entity into) {
        send(lv, ABSORB, into.getId(), from, Vec3.ZERO, 1f, 0, 12);
    }

    /** Liquid bands orbiting the entity's body. */
    public static void shell(ServerLevel lv, Entity e, int ticks) {
        send(lv, SHELL, e.getId(), e.position(), Vec3.ZERO, 1f, 0, ticks);
    }

    /** Effects anchored to an entity's hand / body. */
    public static void hand(ServerLevel lv, Entity e, Vec3 at) {
        send(lv, HAND, e.getId(), at, Vec3.ZERO, 1f, 0, 12);
    }

    public static void coat(ServerLevel lv, Entity e) {
        send(lv, COAT, e.getId(), e.position(), Vec3.ZERO, 1f, 0, 18);
    }

    // ------------------------------------------------------------------ majestic layer
    public static final int CRACKS = 12, SPIKE_WAVE = 13, CHAIN = 14, VEINS = 15, PILLAR = 16, EMBERS = 17, COLUMN = 18;

    /** Molten fissures radiating across the ground; cool from white-hot to black over {@code ticks}. */
    public static void cracks(ServerLevel lv, Vec3 c, float radius, int count, int ticks) {
        send(lv, CRACKS, -1, c, Vec3.ZERO, radius, count, ticks);
    }

    /** Spikes erupting from the ground in staggered rings (a wave travelling outward). */
    public static void spikeWave(ServerLevel lv, Vec3 c, float radius, float height) {
        send(lv, SPIKE_WAVE, -1, c, Vec3.ZERO, radius, height, 22);
    }

    /** Liquid lances bursting out of a body along {@code dir} (Venom spikes). */
    public static void lances(ServerLevel lv, Vec3 c, Vec3 dir, float length) {
        send(lv, SPIKE_WAVE, -1, c, dir, length, 0, 14);
    }

    /** Tendril from {@code from}'s hand to {@code to}: shoots, pulls taut, snaps. */
    public static void chain(ServerLevel lv, Entity from, Entity to) {
        send(lv, CHAIN, from.getId(), to.position(), Vec3.ZERO, 1f, to.getId(), 12);
    }

    /** Liquid veins crawling along the ground from a to b; {@code drain} = flowing back from b to a. */
    public static void veins(ServerLevel lv, Vec3 a, Vec3 b, int ticks, boolean drain) {
        send(lv, VEINS, -1, a, b.subtract(a), drain ? -1f : 1f, 0, ticks);
    }

    /** Column of liquid tubes erupting upward, then collapsing inward. */
    public static void pillar(ServerLevel lv, Vec3 c, float radius, float height, int ticks) {
        send(lv, PILLAR, -1, c, Vec3.ZERO, radius, height, ticks);
    }

    /** Tiny molten specks rising around a point (or following an entity). */
    public static void embers(ServerLevel lv, Vec3 c, Entity follow, float radius, int count, int ticks) {
        send(lv, EMBERS, follow == null ? -1 : follow.getId(), c, Vec3.ZERO, radius, count, ticks);
    }

    /** Tall glowing molten column flare. */
    public static void column(ServerLevel lv, Vec3 c, float radius, float height, int ticks) {
        send(lv, COLUMN, -1, c, Vec3.ZERO, radius, height, ticks);
    }

    public static final int IMPACT = 19, STAFF = 20, FIST = 21, DRIP = 22;

    /** A heavy drop falls from the entity's hand (full of metal). */
    public static void drip(ServerLevel lv, Entity e) {
        send(lv, DRIP, e.getId(), e.position(), Vec3.ZERO, 1f, 0, 2);
    }

    /**
     * Colossal liquid Jingu staff for Skill 3: grows out of {@code owner}'s fist and rises overhead during
     * {@code windup} ticks, holds a breath, strikes down onto {@code target}, stays planted, then melts away.
     */
    public static void staff(ServerLevel lv, Entity owner, Vec3 target, int windup, int tier) {
        send(lv, STAFF, owner.getId(), target, new Vec3(windup, tier, 0), 1f, 0, windup + 20);
    }

    /** Final Move fist: swells on {@code owner}'s hand for {@code gather} ticks, flies onto {@code target}, melts. */
    public static void fist(ServerLevel lv, Entity owner, Vec3 target, int gather) {
        send(lv, FIST, owner.getId(), target, new Vec3(gather, 0, 0), 1f, 0, gather + 18);
    }

    /** A blow landing: metal punches through the target along {@code dir}, drops and sparks fly out of its back. */
    public static void impact(ServerLevel lv, Vec3 at, Vec3 dir, float strength) {
        send(lv, IMPACT, -1, at, dir, strength, 0, 8);
    }

    /** Liquid metal pouring down off the entity's body into a puddle. */
    public static void melt(ServerLevel lv, Entity e) {
        send(lv, COAT, e.getId(), e.position(), Vec3.ZERO, -1f, 0, 26);
    }

    // screen beats (players within 24 blocks)
    public static void darken(ServerLevel lv, Vec3 c, float strength, int ticks) {
        FxNet.cinematic(lv, c, 24, FxNet.Cinematic.DARKEN, strength, ticks);
    }

    public static void impactFrame(ServerLevel lv, Vec3 c, float strength, int ticks) {
        FxNet.cinematic(lv, c, 24, FxNet.Cinematic.IMPACT, strength, ticks);
    }

    public static void pushIn(ServerLevel lv, Vec3 c, float strength, int ticks) {
        FxNet.cinematic(lv, c, 12, FxNet.Cinematic.PUSH, strength, ticks);
    }

    public static void punch(ServerLevel lv, Vec3 c, float strength) {
        FxNet.cinematic(lv, c, 20, FxNet.Cinematic.PUNCH, strength, 0);
    }

    /** Sound after {@code delay} ticks (sequenced beats). */
    public static void soundLater(ServerLevel l, int delay, Vec3 c, SoundEvent s, float vol, float pitch) {
        if (delay <= 0) sound(l, c, s, vol, pitch);
        else net.schwarz.remanaoriginssch.neoforge.fx.HitStop.later(l, delay, () -> sound(l, c, s, vol, pitch));
    }

    public static void sound(ServerLevel l, Vec3 c, SoundEvent s, float vol, float pitch) {
        l.playSound(null, c.x, c.y, c.z, s, SoundSource.PLAYERS, vol, pitch);
    }
}
