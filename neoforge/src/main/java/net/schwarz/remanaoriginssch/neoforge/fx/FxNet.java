package net.schwarz.remanaoriginssch.neoforge.fx;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.client.ClientFx;

/** Server to client visual-only packets: weapon form, camera, VFX, iron-skin phase and Kla's HUD state. */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID)
public final class FxNet {
    private FxNet() {}

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, path);
    }

    public record Form(int entityId, int form) implements CustomPacketPayload {
        public static final Type<Form> TYPE = new Type<>(id("form"));
        public static final StreamCodec<ByteBuf, Form> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Form::entityId, ByteBufCodecs.VAR_INT, Form::form, Form::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Camera shake. freq (Hz): low = heavy rumble, high = light buzz. */
    public record Shake(float strength, float freq) implements CustomPacketPayload {
        public static final Type<Shake> TYPE = new Type<>(id("shake"));
        public static final StreamCodec<ByteBuf, Shake> CODEC = StreamCodec.composite(
                ByteBufCodecs.FLOAT, Shake::strength, ByteBufCodecs.FLOAT, Shake::freq, Shake::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Screen-level beats: DARKEN (world dims for ticks), IMPACT (impact frame for ticks), PUSH (slow FOV push-in), PUNCH (FOV kick). */
    public record Cinematic(int beat, float strength, int ticks) implements CustomPacketPayload {
        public static final int DARKEN = 0, IMPACT = 1, PUSH = 2, PUNCH = 3;
        public static final Type<Cinematic> TYPE = new Type<>(id("cinematic"));
        public static final StreamCodec<ByteBuf, Cinematic> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Cinematic::beat, ByteBufCodecs.FLOAT, Cinematic::strength,
                ByteBufCodecs.VAR_INT, Cinematic::ticks, Cinematic::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Iron Body phase of a player (0 = off), for the iron-skin render layer on every client. */
    public record Ult(int entityId, int phase) implements CustomPacketPayload {
        public static final Type<Ult> TYPE = new Type<>(id("ult"));
        public static final StreamCodec<ByteBuf, Ult> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Ult::entityId, ByteBufCodecs.VAR_INT, Ult::phase, Ult::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** One VFX instance; field meaning per kind is documented on logic.Fx. entityId -1 = not anchored. */
    public record Vfx(int kind, int entityId, float x, float y, float z, float dx, float dy, float dz,
                      float scale, float aux, int ticks, int seed) implements CustomPacketPayload {
        public static final Type<Vfx> TYPE = new Type<>(id("vfx"));
        public static final StreamCodec<ByteBuf, Vfx> CODEC = StreamCodec.of((b, v) -> {
            b.writeByte(v.kind);
            b.writeInt(v.entityId);
            b.writeFloat(v.x).writeFloat(v.y).writeFloat(v.z);
            b.writeFloat(v.dx).writeFloat(v.dy).writeFloat(v.dz);
            b.writeFloat(v.scale).writeFloat(v.aux);
            b.writeShort(v.ticks);
            b.writeInt(v.seed);
        }, b -> new Vfx(b.readByte(), b.readInt(), b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat(),
                b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat(), b.readShort(), b.readInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Kla's skill state the client can't see in Origins components (for the HUD). Remaining times in ticks. */
    public record State(int combo, int comboLeft, int counterLeft, int ultPhase, int ultLeft, int endlag)
            implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(id("state"));
        public static final StreamCodec<ByteBuf, State> CODEC = StreamCodec.of((b, v) -> {
            b.writeByte(v.combo).writeShort(v.comboLeft).writeShort(v.counterLeft);
            b.writeByte(v.ultPhase).writeShort(v.ultLeft).writeShort(v.endlag);
        }, b -> new State(b.readByte(), b.readShort(), b.readShort(), b.readByte(), b.readShort(), b.readShort()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Phi Lak Son: an entity's hidden state for every client (0 = visible, 1 = erased, 2 = in the hidden dimension). */
    public record Hidden(int entityId, int mode, int casterId) implements CustomPacketPayload {
        public static final Type<Hidden> TYPE = new Type<>(id("hidden"));
        public static final StreamCodec<ByteBuf, Hidden> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Hidden::entityId, ByteBufCodecs.VAR_INT, Hidden::mode,
                ByteBufCodecs.VAR_INT, Hidden::casterId, Hidden::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Phi Lak Son HUD state for its owner. Times in ticks; lifespan in tenths of a year. */
    public record LsState(int power, int lifespan, int devoured, int eraseBudget, boolean erased, int domainLeft,
                          int domainCount, int domainMax, int weightLeft, int dashes, int woundsLeft, int deathCd,
                          int devourProgress) implements CustomPacketPayload {
        public static final Type<LsState> TYPE = new Type<>(id("ls_state"));
        public static final StreamCodec<ByteBuf, LsState> CODEC = StreamCodec.of((b, v) -> {
            b.writeByte(v.power).writeShort(v.lifespan).writeShort(v.devoured).writeShort(v.eraseBudget);
            b.writeBoolean(v.erased).writeShort(v.domainLeft).writeByte(v.domainCount).writeByte(v.domainMax);
            b.writeShort(v.weightLeft).writeByte(v.dashes).writeShort(v.woundsLeft).writeShort(v.deathCd);
            b.writeByte(v.devourProgress);
        }, b -> new LsState(b.readByte(), b.readShort(), b.readShort(), b.readShort(), b.readBoolean(), b.readShort(),
                b.readByte(), b.readByte(), b.readShort(), b.readByte(), b.readShort(), b.readShort(), b.readByte()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client to server: Lek Lai form chosen on the wheel (0..3), or -1 = next form (tap). */
    public record Shift(int form) implements CustomPacketPayload {
        public static final Type<Shift> TYPE = new Type<>(id("shift"));
        public static final StreamCodec<ByteBuf, Shift> CODEC = ByteBufCodecs.VAR_INT.map(Shift::new, Shift::form);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Anon: the bear-the-world key is held (client to server). */
    public record Bear(boolean held) implements CustomPacketPayload {
        public static final Type<Bear> TYPE = new Type<>(id("an_bear"));
        public static final StreamCodec<ByteBuf, Bear> CODEC = StreamCodec.composite(ByteBufCodecs.BOOL, Bear::held, Bear::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Anon state for the aura and HUD: weight stacks, flags (1 bearing, 2 dam shell, 4 Anon form, 8 overflowing mana), mana. */
    public record AnSync(int entityId, float stacks, int flags, int mana) implements CustomPacketPayload {
        public static final Type<AnSync> TYPE = new Type<>(id("an_sync"));
        public static final StreamCodec<ByteBuf, AnSync> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, AnSync::entityId, ByteBufCodecs.FLOAT, AnSync::stacks,
                ByteBufCodecs.VAR_INT, AnSync::flags, ByteBufCodecs.VAR_INT, AnSync::mana, AnSync::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }


    /** Phiang Fan: right-click in Karavek form (client to server). */
    public record FanShot() implements CustomPacketPayload {
        public static final Type<FanShot> TYPE = new Type<>(id("fan_shot"));
        public static final StreamCodec<ByteBuf, FanShot> CODEC = StreamCodec.unit(new FanShot());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent e) {
        var r = e.registrar("1");
        r.playToServer(FanShot.TYPE, FanShot.CODEC, (v, ctx) -> {
            if (ctx.player() instanceof ServerPlayer p) net.schwarz.remanaoriginssch.neoforge.logic.PhiangFan.shot(p);
        });
        r.playToServer(Bear.TYPE, Bear.CODEC, (v, ctx) -> {
            if (ctx.player() instanceof ServerPlayer p) net.schwarz.remanaoriginssch.neoforge.logic.Anon.bear(p, v.held());
        });
        r.playToClient(AnSync.TYPE, AnSync.CODEC, (v, ctx) -> net.schwarz.remanaoriginssch.neoforge.client.AnonFx.onSync(v));
        r.playToServer(Shift.TYPE, Shift.CODEC, (v, ctx) -> {
            if (ctx.player() instanceof ServerPlayer p) net.schwarz.remanaoriginssch.neoforge.item.LekLaiWeapon.shiftTo(p, v.form());
        });
        r.playToClient(Form.TYPE, Form.CODEC, (v, ctx) -> ClientFx.onForm(v.entityId(), v.form()));
        r.playToClient(Shake.TYPE, Shake.CODEC, (v, ctx) -> ClientFx.onShake(v.strength(), v.freq()));
        r.playToClient(Cinematic.TYPE, Cinematic.CODEC, (v, ctx) -> ClientFx.onCinematic(v));
        r.playToClient(Ult.TYPE, Ult.CODEC, (v, ctx) -> ClientFx.onUlt(v.entityId(), v.phase()));
        r.playToClient(Vfx.TYPE, Vfx.CODEC, (v, ctx) -> ClientFx.onVfx(v));
        r.playToClient(State.TYPE, State.CODEC, (v, ctx) -> ClientFx.onState(v));
        r.playToClient(Hidden.TYPE, Hidden.CODEC, (v, ctx) -> net.schwarz.remanaoriginssch.neoforge.client.LakSonFx.onHidden(v));
        r.playToClient(LsState.TYPE, LsState.CODEC, (v, ctx) -> net.schwarz.remanaoriginssch.neoforge.client.LakSonHud.onState(v));
    }

    public static void sendForm(ServerPlayer p, int form) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(p, new Form(p.getId(), form));
    }

    public static void sendUlt(ServerPlayer p, int phase) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(p, new Ult(p.getId(), phase));
    }

    public static void vfx(ServerLevel lv, Vfx v) {
        PacketDistributor.sendToPlayersNear(lv, null, v.x(), v.y(), v.z(), 96, v);
    }

    public static void state(ServerPlayer p, State s) {
        PacketDistributor.sendToPlayer(p, s);
    }

    /** A screen beat for players within {@code radius} of {@code c} (strength fades with distance). */
    public static void cinematic(ServerLevel lv, Vec3 c, double radius, int type, float strength, int ticks) {
        for (ServerPlayer pl : lv.players()) {
            double d = pl.position().distanceTo(c);
            if (d < radius) PacketDistributor.sendToPlayer(pl, new Cinematic(type, strength * (float) (1 - d / radius * 0.6), ticks));
        }
    }

    /** Camera shake for players near {@code c}, fading with distance. freq: ~4 heavy rumble, ~18 light buzz. */
    public static void shake(ServerLevel lv, Vec3 c, double radius, float strength, float freq) {
        for (ServerPlayer pl : lv.players()) {
            double d = pl.position().distanceTo(c);
            if (d < radius) PacketDistributor.sendToPlayer(pl, new Shake(strength * (float) (1 - d / radius), freq));
        }
    }

    /** Legacy call sites: treat as a mid-weight rumble. */
    public static void shake(ServerLevel lv, Vec3 c, double radius, float strength) {
        shake(lv, c, radius, strength, strength >= 0.4f ? 4f : 14f);
    }
}
