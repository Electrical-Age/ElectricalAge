package mods.eln.client.render;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import mods.eln.gl.GlFrame;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/**
 * EA's render types (1.21.1 backport of the 26.x entity pipelines): vanilla's entity shaders with 1.12's
 * fixed-function choices. Blending off (alpha-tested at 0.1, as 1.12's glAlphaFunc(GREATER, 0.1)) / alpha /
 * additive (halos: SRC_ALPHA, ONE, no depth write) / multiply (DST_COLOR, ZERO: the burnt overlay), culling on or
 * off. GL_LIGHTING off has no shader switch on 1.21.1: GlSubmit gives unlit vertices an up normal, which the entity
 * shader lights fully.
 */
public final class ElnPipelines {
    private ElnPipelines() {
    }

    static final RenderStateShard.TransparencyStateShard MULTIPLY = new RenderStateShard.TransparencyStateShard("eln_multiply", () -> {
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.DST_COLOR, GlStateManager.DestFactor.ZERO);
    }, () -> {
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
    });

    static int index(boolean cull, int blend) {
        return (cull ? 4 : 0) + blend;
    }

    private static final Map<Integer, Map<ResourceLocation, RenderType>> TYPES = new HashMap<>();

    /** The RenderType for a batch key (memoised per state and texture). */
    public static synchronized RenderType type(GlFrame.Key key, ResourceLocation texture) {
        int blend = switch (key.blend()) {
            case NONE -> 0;
            case ALPHA -> 1;
            case MULTIPLY -> 3;
            default -> 2;
        };
        boolean cull = key.cull();
        int i = index(cull, blend);
        return TYPES.computeIfAbsent(i, k -> new HashMap<>()).computeIfAbsent(texture, t -> create(i, t, cull, blend));
    }

    private static RenderType create(int i, ResourceLocation texture, boolean cull, int blend) {
        RenderType.CompositeState.CompositeStateBuilder s = RenderType.CompositeState.builder()
            .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
            .setCullState(cull ? RenderStateShard.CULL : RenderStateShard.NO_CULL)
            .setLightmapState(RenderStateShard.LIGHTMAP)
            .setOverlayState(RenderStateShard.OVERLAY);
        switch (blend) {
            case 0 -> s.setShaderState(RenderStateShard.RENDERTYPE_ENTITY_CUTOUT_NO_CULL_SHADER)
                .setTransparencyState(RenderStateShard.NO_TRANSPARENCY);
            case 1 -> s.setShaderState(RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY);
            case 2 -> s.setShaderState(RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                .setTransparencyState(RenderStateShard.LIGHTNING_TRANSPARENCY)
                .setWriteMaskState(RenderStateShard.COLOR_WRITE);
            default -> s.setShaderState(RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                .setTransparencyState(MULTIPLY)
                .setWriteMaskState(RenderStateShard.COLOR_WRITE);
        }
        String name = "eln_node_" + (cull ? "cull" : "nocull") + "_" + new String[]{"opaque", "alpha", "additive", "multiply"}[blend];
        return RenderType.create(name, DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 1536, blend == 0, blend != 0,
            s.createCompositeState(blend == 0));
    }
}
