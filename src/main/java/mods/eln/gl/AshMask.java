package mods.eln.gl;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.resources.Identifier;

import java.io.InputStream;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Which quads of a burnt device are cut out of their texture (render thread). The ash overlay (GlFrame.soot) covers a
 * quad with its own texture; over a quad whose shape comes from its texture's alpha (a lamp socket is crossed sprites)
 * it drew the whole quad, a box of ash where nothing is (AdventurAgent 2026-12-02). Such quads are darkened through
 * their own texture instead, which keeps the cutout. A texture's alpha is read once from its resource.
 */
final class AshMask {
    private AshMask() {
    }

    /** Alpha at or below this is a hole (the pipelines' cutout is 0.1). */
    static final int HOLE = 25;
    /** A texture with no holes, or one that couldn't be read. */
    private static final byte[] SOLID = new byte[0];
    private static final ConcurrentHashMap<Identifier, byte[]> MASKS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Identifier, int[]> SIZES = new ConcurrentHashMap<>();

    /** Does the quad at q[i..] (4 vertices of stride GlFrame.STRIDE, u and v at +3 and +4) cross a hole of texture t? */
    static boolean cut(Identifier t, float[] q, int i, int stride) {
        byte[] m = MASKS.computeIfAbsent(t, AshMask::load);
        if (m == SOLID) return false;
        int[] wh = SIZES.get(t);
        int w = wh[0], h = wh[1];
        // (a 5 x 5 grid over the quad, just inside its edges, in its own bilinear parameters)
        for (int a = 0; a < 5; a++)
            for (int b = 0; b < 5; b++) {
                float s = 0.05f + 0.225f * a, r = 0.05f + 0.225f * b;
                float u = lerp(lerp(q[i + 3], q[i + stride + 3], s), lerp(q[i + 3 * stride + 3], q[i + 2 * stride + 3], s), r);
                float v = lerp(lerp(q[i + 4], q[i + stride + 4], s), lerp(q[i + 3 * stride + 4], q[i + 2 * stride + 4], s), r);
                int x = Math.floorMod((int) Math.floor(u * w), w), y = Math.floorMod((int) Math.floor(v * h), h);
                if (m[y * w + x] == 0) return true;
            }
        return false;
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /** 1 per texel that shows, 0 per hole; SOLID if none is a hole or the texture can't be read. */
    private static byte[] load(Identifier t) {
        var res = net.minecraft.client.Minecraft.getInstance().getResourceManager().getResource(t);
        if (res.isEmpty()) return SOLID;
        try (InputStream in = res.get().open(); NativeImage img = NativeImage.read(in)) {
            int w = img.getWidth(), h = img.getHeight();
            byte[] m = new byte[w * h];
            boolean holes = false;
            for (int y = 0; y < h; y++)
                for (int x = 0; x < w; x++) {
                    boolean shows = (img.getPixel(x, y) >>> 24) > HOLE;
                    m[y * w + x] = (byte) (shows ? 1 : 0);
                    if (!shows) holes = true;
                }
            if (!holes) return SOLID;
            SIZES.put(t, new int[]{w, h});
            return m;
        } catch (Exception e) {
            return SOLID;
        }
    }
}
