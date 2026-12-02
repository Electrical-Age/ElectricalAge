package mods.eln.client.render.bake;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.serialization.MapCodec;
import mods.eln.gl.BakeMesh;
import mods.eln.misc.UtilsClient;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Puts the textures the block entity renderers bind whole (assets/eln/model, and assets/eln/sprites but for its gui
 * folder) into the block atlas, so chunk geometry can use them: a chunk layer samples nothing else. A sprite is named as the texture is bound. It is padded
 * to multiples of 16 pixels by repeating its edge (an odd size would cap the atlas' mipmap levels), and its alpha
 * becomes 0 or 255 at the renderers' cutoff of 0.1: the chunk's cutout layer discards below 0.5. They are there
 * whether or not the chunk draws device parts just now, so that turning it on needs no reload of the resources.
 */
public final class ModelSprites implements SpriteSource {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("eln", "model_textures");
    public static final MapCodec<ModelSprites> CODEC = MapCodec.unit(new ModelSprites());

    /** The renderers' alpha cutout (0.1) in 0..255: a texel at or below it is a hole. */
    public static final int HOLE = 25;
    /** Holes per texture that has any: width, height and a summed-area table of holes ((w + 1) x (h + 1)). */
    private record Holes(int w, int h, int[] sum) {
    }

    private static final Map<Identifier, Holes> HOLES = new ConcurrentHashMap<>();

    /**
     * Does the texel rectangle of texture id spanned by texture coordinates u0..u1, v0..v1 hold a hole? False for a
     * texture with none, or one not loaded here. Coordinates outside 0..1 (a repeating texture) test the whole width or
     * height. The burnt overlay asks it per quad (GlFrame, AshMask).
     */
    public static boolean holeIn(Identifier id, float u0, float u1, float v0, float v1) {
        Holes h = HOLES.get(id);
        if (h == null) return false;
        int x0 = span(Math.min(u0, u1), h.w, false), x1 = span(Math.max(u0, u1), h.w, true);
        int y0 = span(Math.min(v0, v1), h.h, false), y1 = span(Math.max(v0, v1), h.h, true);
        if (Math.min(u0, u1) < 0 || Math.max(u0, u1) > 1) {
            x0 = 0;
            x1 = h.w;
        }
        if (Math.min(v0, v1) < 0 || Math.max(v0, v1) > 1) {
            y0 = 0;
            y1 = h.h;
        }
        // (a texel in from each side of a span of 3 or more: a face's own island has a ragged edge on many models, the
        // holes round it were caught and the whole model went to the plain tint; holes well inside still count)
        if (x1 - x0 >= 3) {
            x0++;
            x1--;
        }
        if (y1 - y0 >= 3) {
            y0++;
            y1--;
        }
        if (x1 <= x0 || y1 <= y0) return false;
        int W = h.w + 1;
        int[] s = h.sum;
        return s[y1 * W + x1] - s[y0 * W + x1] - s[y1 * W + x0] + s[y0 * W + x0] > 0;
    }

    /** A coordinate's texel edge, a hair inside the rectangle (an edge on a texel boundary leaves its neighbour out). */
    private static int span(float c, int n, boolean hi) {
        double t = Math.max(0, Math.min(1, c)) * n;
        return (int) Math.max(0, Math.min(n, hi ? Math.ceil(t - 1e-3) : Math.floor(t + 1e-3)));
    }

    /** Sizes as loaded: original width, height, padded width, height, 1 = has holes. */
    private static final Map<Identifier, int[]> LOADED = new ConcurrentHashMap<>();
    /** The sprites of the atlas in use, by bound texture (the white texture stands for "untextured"). Replaced whole. */
    public static volatile Map<Identifier, BakeMesh.Spr> table = Map.of();

    @Override
    public void run(ResourceManager resourceManager, Output output) {
        Map<Identifier, Resource> found = new HashMap<>(resourceManager.listResources("model",
            id -> id.getNamespace().equals("eln") && id.getPath().endsWith(".png")));
        found.putAll(resourceManager.listResources("sprites",
            id -> id.getNamespace().equals("eln") && id.getPath().endsWith(".png") && !id.getPath().startsWith("sprites/gui/")));
        resourceManager.getResource(UtilsClient.WHITE).ifPresent(r -> found.put(UtilsClient.WHITE, r));
        for (Map.Entry<Identifier, Resource> e : found.entrySet()) {
            Identifier id = e.getKey();
            Resource resource = e.getValue();
            output.add(id, (DiscardableLoader) loader -> load(id, resource));
        }
    }

    private static SpriteContents load(Identifier id, Resource resource) {
        try (InputStream in = resource.open(); NativeImage src = NativeImage.read(in)) {
            int w = src.getWidth(), h = src.getHeight();
            int pw = Math.max(16, (w + 15) & ~15), ph = Math.max(16, (h + 15) & ~15);
            NativeImage out = new NativeImage(NativeImage.Format.RGBA, pw, ph, false);
            boolean holes = false;
            int[] sum = new int[(w + 1) * (h + 1)];
            for (int y = 0; y < ph; y++) {
                for (int x = 0; x < pw; x++) {
                    int p = src.getPixel(Math.min(x, w - 1), Math.min(y, h - 1));
                    boolean keep = (p >>> 24) > HOLE;
                    if (!keep) holes = true;
                    out.setPixel(x, y, keep ? p | 0xFF000000 : p & 0xFFFFFF);
                    if (x < w && y < h)
                        sum[(y + 1) * (w + 1) + x + 1] = (keep ? 0 : 1) + sum[y * (w + 1) + x + 1] + sum[(y + 1) * (w + 1) + x] - sum[y * (w + 1) + x];
                }
            }
            LOADED.put(id, new int[]{w, h, pw, ph, holes ? 1 : 0});
            if (holes) HOLES.put(id, new Holes(w, h, sum));
            else HOLES.remove(id);
            return new SpriteContents(id, new FrameSize(pw, ph), out);
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger("eln").warn("model texture {} not added to the block atlas: {}", id, e.toString());
            return null;
        }
    }

    /** The atlas was built: if it is the one holding the model textures, note where each one is. */
    public static void stitched(TextureAtlas atlas) {
        Map<Identifier, TextureAtlasSprite> sprites = atlas.getTextures();
        if (!sprites.containsKey(UtilsClient.WHITE)) return;
        Map<Identifier, BakeMesh.Spr> t = new HashMap<>();
        for (Map.Entry<Identifier, int[]> e : LOADED.entrySet()) {
            TextureAtlasSprite s = sprites.get(e.getKey());
            if (s == null) continue;
            int[] d = e.getValue();
            t.put(e.getKey(), new BakeMesh.Spr(s.getU0(), s.getV0(), (s.getU1() - s.getU0()) * d[0] / d[2], (s.getV1() - s.getV0()) * d[1] / d[3], d[4] != 0));
        }
        table = t;
        long pixels = 0;
        for (int[] d : LOADED.values()) pixels += (long) d[2] * d[3];
        org.slf4j.LoggerFactory.getLogger("eln").info("[eln bake] {} model textures in the block atlas ({} pixels)", t.size(), pixels);
        ChunkBake.INSTANCE.reset();
    }

    @Override
    public MapCodec<? extends SpriteSource> codec() {
        return CODEC;
    }
}
