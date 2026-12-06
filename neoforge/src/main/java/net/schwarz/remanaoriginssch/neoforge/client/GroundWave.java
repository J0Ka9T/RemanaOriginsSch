package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The ground answers heavy hits: the real top blocks heave up as a shock front rolls outward through them and
 * drop back behind it (rendered copies of the blocks, lifted; the world itself is untouched).
 */
final class GroundWave {
    private record Cell(BlockPos pos, BlockState state, float dist, int light) {}

    private record Wave(List<Cell> cells, float radius, float height, float speed, long start) {}

    private static final List<Wave> WAVES = new ArrayList<>();
    private static final int MAX_WAVES = 6;

    private GroundWave() {}

    /**
     * A shock front from {@code c} out to {@code radius}, lifting blocks up to {@code height}, reaching the edge in
     * {@code ticks}, starting after {@code delay} ticks.
     */
    /** The front of a wave sweeping over what is not solid ground: grass, flowers, water, snow. */
    private static final class Env {
        final Vec3 c;
        final float radius, speed;
        final long start;
        float done;

        Env(Vec3 c, float radius, float speed, long start) {
            this.c = c;
            this.radius = radius;
            this.speed = speed;
            this.start = start;
        }
    }

    private static final List<Env> ENV = new ArrayList<>();

    static void tick(ClientLevel level) {
        long now = level.getGameTime();
        ENV.removeIf(e -> {
            float age = now - e.start;
            if (age < 0) return false;
            float front = Math.min(e.radius, age * e.speed);
            int n = (int) (3 + (front - e.done) * front * 0.5f);
            for (int i = 0; i < Math.min(n, 30); i++) {
                float a = level.random.nextFloat() * Mth.TWO_PI, r = Mth.lerp(level.random.nextFloat(), e.done, front);
                react(level, e.c.add(Mth.cos(a) * r, 0, Mth.sin(a) * r), i);
            }
            e.done = front;
            return front >= e.radius;
        });
    }

    private static void react(ClientLevel level, Vec3 p, int i) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int y = Mth.floor(p.y) + 2; y >= Mth.floor(p.y) - 3; y--) {
            m.set(Mth.floor(p.x), y, Mth.floor(p.z));
            BlockState st = level.getBlockState(m);
            Vec3 top = new Vec3(p.x, y + 1.0, p.z);
            if (level.getFluidState(m).is(net.minecraft.tags.FluidTags.WATER)) { // a geyser of water and a ring of foam
                if (!level.getBlockState(m.above()).isAir()) return;
                Vec3 s = new Vec3(p.x, y + 0.95, p.z);
                for (int k = 0; k < 4; k++)
                    ArkomFx.mote(ArkomFx.M_ASH, s, new Vec3((level.random.nextFloat() - 0.5f) * 0.08, 0.22 + 0.25 * level.random.nextFloat(),
                            (level.random.nextFloat() - 0.5f) * 0.08), 0.32f, 22, k % 2 == 0 ? 0xE8F4FF : 0x3878B0, level.random.nextInt());
                if (i % 3 == 0) AnonFx.foam(s, 1.6f + level.random.nextFloat());
                return;
            }
            if (st.is(net.minecraft.world.level.block.Blocks.ICE) || st.is(net.minecraft.world.level.block.Blocks.PACKED_ICE)
                    || st.is(net.minecraft.world.level.block.Blocks.BLUE_ICE)) { // ice cracks: shards of cold glass thrown up
                for (int k = 0; k < 5; k++)
                    ArkomFx.mote(ArkomFx.M_LEAF, top, new Vec3((level.random.nextFloat() - 0.5f) * 0.2, 0.12 + 0.15 * level.random.nextFloat(),
                            (level.random.nextFloat() - 0.5f) * 0.2), 0.1f, 20, 0x7AE5FF, level.random.nextInt());
                if (i % 4 == 0) level.playLocalSound(top.x, top.y, top.z, net.minecraft.sounds.SoundEvents.GLASS_BREAK, net.minecraft.sounds.SoundSource.BLOCKS, 0.6f, 1.4f, false);
                return;
            }
            if (st.is(net.minecraft.world.level.block.Blocks.SNOW) || st.is(net.minecraft.world.level.block.Blocks.SNOW_BLOCK)
                    || st.is(net.minecraft.world.level.block.Blocks.POWDER_SNOW)) { // snow blown off as fine powder
                for (int k = 0; k < 3; k++)
                    ArkomFx.mote(ArkomFx.M_ASH, top, new Vec3((level.random.nextFloat() - 0.5f) * 0.2, 0.06 + 0.1 * level.random.nextFloat(),
                            (level.random.nextFloat() - 0.5f) * 0.2), 0.45f, 30, 0xFFFFFF, level.random.nextInt());
                return;
            }
            if (st.getBlock() instanceof net.minecraft.world.level.block.BushBlock || st.is(net.minecraft.tags.BlockTags.FLOWERS)
                    || st.is(net.minecraft.tags.BlockTags.LEAVES)) { // grass and flowers flattened: a burst of torn leaf
                int col = st.is(net.minecraft.tags.BlockTags.FLOWERS) ? (level.random.nextBoolean() ? 0xE8C040 : 0xD060A0) : 0x6FA845;
                Vec3 at = new Vec3(p.x, y + 0.4, p.z);
                for (int k = 0; k < 3; k++)
                    ArkomFx.mote(ArkomFx.M_LEAF, at, new Vec3((level.random.nextFloat() - 0.5f) * 0.18, 0.08 + 0.1 * level.random.nextFloat(),
                            (level.random.nextFloat() - 0.5f) * 0.18), 0.12f, 30, k == 0 ? col : 0x6FA845, level.random.nextInt());
                continue; // look under it for the ground
            }
            if (!st.isAir()) return;
        }
    }

    /** A hit on water: a geyser of spray, foam droplets thrown out and a ripple ring spreading on the surface. */
    static void splash(ClientLevel level, Vec3 at, float power) {
        for (int k = 0; k < (int) (8 * power); k++) {
            float a = level.random.nextFloat() * Mth.TWO_PI, sp = 0.05f + 0.12f * level.random.nextFloat();
            ArkomFx.mote(ArkomFx.M_ASH, at, new Vec3(Mth.cos(a) * sp, 0.18 + 0.3 * level.random.nextFloat() * power, Mth.sin(a) * sp),
                    0.25f + 0.15f * level.random.nextFloat(), 24, k % 2 == 0 ? 0xE8F4FF : 0x3878B0, level.random.nextInt());
        }
        AnonFx.foam(at, 1.2f + power);
    }

    static void add(Vec3 c, float radius, float height, int ticks, int delay) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        if (ENV.size() < 12) ENV.add(new Env(c, Math.min(radius * 1.2f, 20f), Math.min(radius * 1.2f, 20f) / Math.max(1, ticks), level.getGameTime() + delay));
        if (WAVES.size() >= MAX_WAVES) return;
        radius = Math.min(radius, 14f);
        double g = FxPhysics.groundBelow(level, c);
        if (Double.isNaN(g)) return;
        int baseY = Mth.floor(g - 0.5);
        int r = Mth.ceil(radius);
        List<Cell> cells = new ArrayList<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                float d = Mth.sqrt(dx * dx + dz * dz);
                if (d > radius || d < 0.8f) continue;
                int x = Mth.floor(c.x) + dx, z = Mth.floor(c.z) + dz;
                for (int y = baseY + 2; y >= baseY - 2; y--) { // the top solid block of this column
                    m.set(x, y, z);
                    BlockState st = level.getBlockState(m);
                    if (st.isAir()) continue;
                    if (st.getRenderShape() == RenderShape.MODEL && st.isCollisionShapeFullBlock(level, m)
                            && level.getBlockState(m.above()).isAir()) {
                        cells.add(new Cell(m.immutable(), st, d, LevelRenderer.getLightColor(level, m.above())));
                    }
                    break;
                }
            }
        }
        if (!cells.isEmpty()) WAVES.add(new Wave(cells, radius, height, radius / Math.max(1, ticks), level.getGameTime() + delay));
    }

    static void render(PoseStack ps, MultiBufferSource buffers, Minecraft mc, float pt) {
        if (WAVES.isEmpty()) return;
        long now = mc.level.getGameTime();
        WAVES.removeIf(w -> (now - w.start) * w.speed > w.radius + 2.5f);
        var br = mc.getBlockRenderer();
        for (Wave w : WAVES) {
            float age = now - w.start + pt;
            if (age < 0) continue;
            float front = age * w.speed;
            for (Cell c : w.cells) {
                float k = (c.dist - front) / 0.9f;
                if (k > 2.2f || k < -2.6f) continue;
                // sharp heave at the front, a small dip and settle behind it; weaker towards the edge
                float h = w.height * (float) (Math.exp(-k * k * 1.6) - 0.25 * Math.exp(-(k + 1.6) * (k + 1.6) * 1.2))
                        * (1f - 0.6f * c.dist / (w.radius + 1f));
                if (h < 0.03f) continue;
                ps.pushPose();
                ps.translate(c.pos.getX(), c.pos.getY() + h, c.pos.getZ());
                float tilt = 6f * h * Mth.sin(c.pos.getX() * 1.7f + c.pos.getZ() * 2.3f); // blocks heave unevenly
                ps.translate(0.5, 0.5, 0.5);
                ps.mulPose(com.mojang.math.Axis.XP.rotationDegrees(tilt));
                ps.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(-tilt * 0.7f));
                ps.translate(-0.5, -0.5, -0.5);
                br.renderSingleBlock(c.state, ps, buffers, c.light, OverlayTexture.NO_OVERLAY);
                ps.popPose();
            }
        }
    }

    static void clear() {
        WAVES.clear();
        ENV.clear();
    }
}
