package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.OutlineBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.item.ModItems;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * GPU-resident held weapons. The normal item path re-sends every quad of a held mesh through the CPU each frame
 * (~0.2 us per quad, measured). A held weapon's vertices never change, only its pose and light do, so each hand
 * model is baked once into static vertex buffers and drawn with one call per buffer.
 * <ul>
 * <li>No shader pack: our core shader mesh_vbo (vanilla item lighting and fog) takes the pose and light as uniforms.</li>
 * <li>Shader pack (Iris / Oculus): the same buffers are drawn with the program the pack gives for
 * RenderType.itemEntityTranslucentCull (gbuffers, hand or shadow pass, whatever Iris has bound), with the hand pose
 * folded into ModelViewMat (Iris derives NormalMat and view position from it) and the holder's light fed as a constant
 * UV2 vertex attribute. Glowing faces sit in their own buffer and get full-bright UV2.</li>
 * </ul>
 * Hook: {@link #wrap} wraps the model resolved for the stack; for hand views its applyTransform stashes the real
 * (posed) mesh model and returns a custom-renderer marker, so ItemRenderer calls {@link Renderer#renderByItem} with
 * the final pose. GUI / ground / frame views keep their 2-quad icon models. Glint, entity outlines, or a pack program
 * without a UV2 input fall back to the vanilla quad path; {@link #enabled} is the A/B switch.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class MeshVbo {
    /** Showcase flips it for the A/B frame-time test; run/kla_novbo forces the vanilla path from start. */
    public static boolean enabled = !new java.io.File("kla_novbo").exists();
    private static ShaderInstance shader;
    /** Baked buffers per model, one map per pipeline (Iris extends the vertex format while a pack is on). */
    private static final Map<BakedModel, Mesh> PLAIN = new IdentityHashMap<>(), PACKED = new IdentityHashMap<>();
    private static final Map<BakedModel, BakedModel> HANDS = new IdentityHashMap<>(), MARKERS = new IdentityHashMap<>();
    private static final Int2IntOpenHashMap UV2_LOC = new Int2IntOpenHashMap(); // program id -> UV2 attribute location
    private static final Direction[] SIDES = {null, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
    private static final float[] ONES = {1f, 1f, 1f, 1f};
    private static final int[] DARK = {0, 0, 0, 0};
    private static final int FULL = 0xF0; // full-bright lightmap coordinate (block and sky)
    private static final int FLOAT_UV2 = 1 << 16;
    private static BakedModel pending; // set by Hand.applyTransform, consumed by the renderer right after (render thread)
    private static Renderer renderer;
    private static Method irisPackInUse;
    private static Object irisApi;
    private static boolean irisChecked;
    static String lastPath = "none"; // for the showcase log
    private static final boolean DEBUG = new java.io.File("kla_showcase").exists();

    /** lit = faces lit by the holder's light; glow = emissive faces (baked full-bright). Either may be null. */
    private record Mesh(VertexBuffer lit, VertexBuffer glow) {
        void close() {
            if (lit != null) lit.close();
            if (glow != null) glow.close();
        }
    }

    private MeshVbo() {}

    @SubscribeEvent
    public static void shaders(RegisterShadersEvent e) throws IOException {
        e.registerShader(new ShaderInstance(e.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "mesh_vbo"), DefaultVertexFormat.NEW_ENTITY), s -> shader = s);
    }

    @SubscribeEvent
    public static void extensions(RegisterClientExtensionsEvent e) {
        e.registerItem(new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) {
                    Minecraft mc = Minecraft.getInstance();
                    renderer = new Renderer(mc.getBlockEntityRenderDispatcher(), mc.getEntityModels());
                }
                return renderer;
            }
        }, ModItems.LEK_LAI.get(), ModItems.KNUCKLE.get(), ModItems.SWORD.get(), ModItems.SCYTHE.get(), ModItems.MACE.get(),
                ModItems.HAMMER.get());
    }

    /** A reload re-bakes models and moves atlas UVs: drop every buffer (GL objects closed on the render thread). */
    @SubscribeEvent
    public static void reload(ModelEvent.ModifyBakingResult e) {
        RenderSystem.recordRenderCall(() -> {
            PLAIN.values().forEach(Mesh::close);
            PACKED.values().forEach(Mesh::close);
            PLAIN.clear();
            PACKED.clear();
            HANDS.clear();
            MARKERS.clear();
            UV2_LOC.clear();
        });
    }

    /** Iris API (also shipped by Oculus), by reflection so there is no compile dependency. */
    static boolean packInUse() {
        if (!irisChecked) {
            irisChecked = true;
            try {
                Class<?> c = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                irisApi = c.getMethod("getInstance").invoke(null);
                irisPackInUse = c.getMethod("isShaderPackInUse");
            } catch (ReflectiveOperationException | LinkageError ignored) {
                irisApi = null;
            }
        }
        if (irisApi == null) return false;
        try {
            return (Boolean) irisPackInUse.invoke(irisApi);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    /** Wrap a resolved weapon model so its hand views go through the GPU path. Render thread only. */
    static BakedModel wrap(BakedModel m) {
        if (m == null || m instanceof Hand || !RenderSystem.isOnRenderThread()) return m;
        return HANDS.computeIfAbsent(m, Hand::new);
    }

    private static boolean hand(ItemDisplayContext ctx) {
        return ctx.firstPerson() || ctx == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
    }

    private static final class Hand extends BakedModelWrapper<BakedModel> {
        Hand(BakedModel m) {
            super(m);
        }

        @Override
        public BakedModel applyTransform(ItemDisplayContext ctx, PoseStack ps, boolean leftHand) {
            BakedModel r = super.applyTransform(ctx, ps, leftHand);
            if (!hand(ctx) || r.isCustomRenderer()) return r;
            pending = r;
            return MARKERS.computeIfAbsent(r, Marker::new);
        }
    }

    /** Same model, but tells ItemRenderer to call the custom renderer. */
    private static final class Marker extends BakedModelWrapper<BakedModel> {
        Marker(BakedModel m) {
            super(m);
        }

        @Override
        public boolean isCustomRenderer() {
            return true;
        }
    }

    private static Mesh bake(BakedModel m) {
        return new Mesh(bakePart(m, false), bakePart(m, true));
    }

    private static VertexBuffer bakePart(BakedModel m, boolean glow) {
        try (ByteBufferBuilder bytes = new ByteBufferBuilder(1 << 16)) {
            // NEW_ENTITY; with a pack on, Iris widens it to its entity format (tangent, mid UV) as it does for entities
            BufferBuilder bb = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
            PoseStack.Pose id = new PoseStack().last();
            RandomSource rand = RandomSource.create();
            for (Direction d : SIDES) {
                rand.setSeed(42L);
                for (BakedQuad q : m.getQuads(null, d, rand)) { // same call ItemRenderer makes; baked light/normals kept
                    if (emissive(q) != glow) continue;
                    bb.putBulkData(id, q, ONES, 1f, 1f, 1f, 1f, DARK, OverlayTexture.NO_OVERLAY, true);
                }
            }
            MeshData mesh = bb.build();
            if (mesh == null) return null;
            VertexBuffer vb = new VertexBuffer(VertexBuffer.Usage.STATIC);
            vb.bind();
            vb.upload(mesh);
            VertexBuffer.unbind();
            return vb;
        }
    }

    /** A quad baked full-bright (OBJ emissive material): its UV2 (int 6 of each 8-int BLOCK vertex) is not zero. */
    private static boolean emissive(BakedQuad q) {
        int[] v = q.getVertices();
        return v.length >= 8 && v[6] != 0;
    }

    /** UV2 attribute location of a program, | FLOAT_UV2 when the program declares it as float (vec2), -1 if absent. */
    private static int uv2Location(ShaderInstance sh) {
        return UV2_LOC.computeIfAbsent(sh.getId(), id -> {
            String uv2 = "UV2";
            int loc = GL20.glGetAttribLocation(id, uv2);
            if (loc < 0) loc = GL20.glGetAttribLocation(id, uv2 = "iris_UV2"); // Iris renames vanilla inputs iris_*
            int n = GL20.glGetProgrami(id, GL20.GL_ACTIVE_ATTRIBUTES);
            if (DEBUG) try (var stack = org.lwjgl.system.MemoryStack.stackPush()) { // DEV: which inputs a pack program has
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < n; i++) {
                    String nm = GL20.glGetActiveAttrib(id, i, stack.mallocInt(1), stack.mallocInt(1));
                    sb.append(nm).append('@').append(GL20.glGetAttribLocation(id, nm)).append(' ');
                }
                com.mojang.logging.LogUtils.getLogger().info("[meshvbo] program {} {} attribs: {}", id, sh.getName(), sb);
            }
            if (loc < 0) return -1;
            try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
                var size = stack.mallocInt(1);
                var type = stack.mallocInt(1);
                for (int i = 0; i < n; i++)
                    if (uv2.equals(GL20.glGetActiveAttrib(id, i, size, type)))
                        return type.get(0) == GL20.GL_FLOAT_VEC2 ? loc | FLOAT_UV2 : loc;
            }
            return loc;
        });
    }

    static final class Renderer extends BlockEntityWithoutLevelRenderer {
        Renderer(net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher d, net.minecraft.client.model.geom.EntityModelSet s) {
            super(d, s);
        }

        @Override
        public void renderByItem(ItemStack stack, ItemDisplayContext ctx, PoseStack ps, MultiBufferSource buffers, int light, int overlay) {
            BakedModel m = pending;
            pending = null;
            if (m == null) return;
            if (!enabled || stack.hasFoil() || buffers instanceof OutlineBufferSource || !(packInUse() ? packed(m, ps, light) : plain(m, ps, light))) {
                lastPath = "vanilla";
                vanilla(m, stack, ps, buffers, light, overlay);
            }
        }

        /** No shader pack: our shader, pose and light as uniforms. */
        private static boolean plain(BakedModel model, PoseStack ps, int light) {
            if (shader == null) return false;
            Mesh mesh = PLAIN.computeIfAbsent(model, MeshVbo::bake);
            PoseStack.Pose pose = ps.last();
            var pm = shader.getUniform("PoseMat");
            var nm = shader.getUniform("NormalMat");
            var lu = shader.getUniform("LightUV");
            if (pm != null) pm.set(pose.pose());
            if (nm != null) nm.set(pose.normal());
            if (lu != null) lu.set(light & 0xFFFF, light >> 16 & 0xFFFF);
            Minecraft mc = Minecraft.getInstance();
            // match RenderType.itemEntityTranslucentCull(blocks): no blur/mipmap, translucent blend, cull, depth write
            mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).setFilter(false, false);
            RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_BLOCKS);
            mc.gameRenderer.lightTexture().turnOnLightLayer();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            int loc = uv2Location(shader);
            for (VertexBuffer vb : new VertexBuffer[]{mesh.lit(), mesh.glow()}) {
                if (vb == null) continue;
                vb.bind();
                if (loc >= 0) GL20.glEnableVertexAttribArray(loc & 0xFFFF); // the pack path may have switched it to a constant
                vb.drawWithShader(RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix(), shader);
            }
            VertexBuffer.unbind();
            RenderSystem.disableBlend();
            lastPath = "gpu";
            return true;
        }

        /** Shader pack on: the pack's own program for this render type, pose folded into the model-view matrix. */
        private static boolean packed(BakedModel model, PoseStack ps, int light) {
            RenderType rt = net.minecraft.client.renderer.Sheets.translucentItemSheet(); // what ItemRenderer uses for these
            rt.setupRenderState();
            try {
                ShaderInstance sh = RenderSystem.getShader();
                if (DEBUG && sh == null) com.mojang.logging.LogUtils.getLogger().info("[meshvbo] pack path: no shader bound");
                int loc = sh == null ? -1 : uv2Location(sh);
                if (loc < 0) return false; // a program without a UV2 input: let the vanilla path draw it
                Mesh mesh = PACKED.computeIfAbsent(model, MeshVbo::bake);
                Matrix4f mv = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(ps.last().pose());
                draw(mesh.lit(), sh, mv, loc, light & 0xFFFF, light >> 16 & 0xFFFF);
                draw(mesh.glow(), sh, mv, loc, FULL, FULL);
                VertexBuffer.unbind();
                lastPath = "gpu-pack";
                return true;
            } finally {
                rt.clearRenderState();
            }
        }

        private static void draw(VertexBuffer vb, ShaderInstance sh, Matrix4f mv, int loc, int u, int v) {
            if (vb == null) return;
            vb.bind();
            int at = loc & 0xFFFF;
            GL20.glDisableVertexAttribArray(at); // UV2 becomes one constant for the whole draw: the holder's light
            if ((loc & FLOAT_UV2) != 0) GL20.glVertexAttrib2f(at, u, v);
            else GL30.glVertexAttribI2i(at, u, v);
            vb.drawWithShader(mv, RenderSystem.getProjectionMatrix(), sh);
        }

        private static void vanilla(BakedModel m, ItemStack stack, PoseStack ps, MultiBufferSource buffers, int light, int overlay) {
            for (var rt : m.getRenderTypes(stack, Minecraft.useShaderTransparency())) { // as ItemRenderer.render does
                var vc = ItemRenderer.getFoilBufferDirect(buffers, rt, true, stack.hasFoil());
                Minecraft.getInstance().getItemRenderer().renderModelLists(m, stack, light, overlay, ps, vc);
            }
        }
    }

    /** Buffers alive (for the perf log). */
    static int cached() {
        return PLAIN.size() + PACKED.size();
    }
}
