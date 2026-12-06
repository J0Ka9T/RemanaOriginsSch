package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;

/**
 * Additive light (src * alpha + dst): glyphs, sigils and blade ribbons add light to the world instead of painting
 * over it, so overlapping strokes bloom. No depth write, so light never hides what is behind it; full-bright
 * emissive shader, so shader packs (Iris / Oculus) treat it as a light source.
 */
public final class GlowRender extends RenderType {
    static final RenderType ADDITIVE = create("remanaoriginssch_additive_glow", DefaultVertexFormat.NEW_ENTITY,
            VertexFormat.Mode.QUADS, 1536, false, false,
            CompositeState.builder()
                    .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                    .setTextureState(new TextureStateShard(LiquidFx.GLOW, false, false))
                    .setTransparencyState(LIGHTNING_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setOverlayState(OVERLAY)
                    .createCompositeState(false));

    /** The same light, drawn through walls: for what swims inside the rock to still be seen. */
    static final RenderType XRAY = create("remanaoriginssch_xray_glow", DefaultVertexFormat.NEW_ENTITY,
            VertexFormat.Mode.QUADS, 1536, false, false,
            CompositeState.builder()
                    .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                    .setTextureState(new TextureStateShard(LiquidFx.GLOW, false, false))
                    .setTransparencyState(LIGHTNING_TRANSPARENCY)
                    .setDepthTestState(NO_DEPTH_TEST)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .setOverlayState(OVERLAY)
                    .createCompositeState(false));

    private static final java.util.Map<net.minecraft.resources.ResourceLocation, RenderType> TEXTURED = new java.util.HashMap<>();

    /** Additive light with any effect texture (rings, auras, slashes, flipbooks). */
    static RenderType additive(net.minecraft.resources.ResourceLocation tex) {
        return TEXTURED.computeIfAbsent(tex, t -> create("remanaoriginssch_additive_" + t.getPath().replace('/', '_').replace(".png", ""),
                DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 1536, false, false,
                CompositeState.builder()
                        .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                        .setTextureState(new TextureStateShard(t, true, false)) // smooth: painted effect textures, not pixel art
                        .setTransparencyState(LIGHTNING_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setWriteMaskState(COLOR_WRITE)
                        .setOverlayState(OVERLAY)
                        .createCompositeState(false)));
    }

    private static final java.util.Map<net.minecraft.resources.ResourceLocation, RenderType> SMOKE = new java.util.HashMap<>();

    /** Soft alpha-blended smoke that takes the world's light, smoothly filtered. */
    static RenderType smoke(net.minecraft.resources.ResourceLocation tex) {
        return SMOKE.computeIfAbsent(tex, t -> create("remanaoriginssch_smoke_" + t.getPath().replace('/', '_').replace(".png", ""),
                DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 1536, false, true,
                CompositeState.builder()
                        .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                        .setTextureState(new TextureStateShard(t, true, false))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setLightmapState(LIGHTMAP)
                        .setOverlayState(OVERLAY)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false)));
    }

    private GlowRender(String name, VertexFormat format, VertexFormat.Mode mode, int size, boolean crumble, boolean sort, Runnable setup, Runnable clear) {
        super(name, format, mode, size, crumble, sort, setup, clear);
    }
}
