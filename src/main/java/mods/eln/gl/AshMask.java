package mods.eln.gl;

import net.minecraft.resources.Identifier;

/**
 * Which quads of a burnt device are cut out of their texture. The ash overlay (GlFrame.soot) covers a quad with its own
 * texture; over a quad whose shape comes from its texture's alpha (a lamp socket is crossed sprites) it drew the whole
 * quad, a box of ash where nothing is (AdventurAgent 2026-12-02). Such quads are darkened through their own texture
 * instead, which keeps the cutout. The holes are those ModelSprites found loading the texture.
 */
final class AshMask {
    private AshMask() {
    }

    /** Does the quad at q[i..] (4 vertices of stride GlFrame.STRIDE, u and v at +3 and +4) span a hole of texture t? */
    static boolean cut(Identifier t, float[] q, int i, int stride) {
        float u0 = q[i + 3], u1 = u0, v0 = q[i + 4], v1 = v0;
        for (int k = 1; k < 4; k++) {
            float u = q[i + k * stride + 3], v = q[i + k * stride + 4];
            u0 = Math.min(u0, u);
            u1 = Math.max(u1, u);
            v0 = Math.min(v0, v);
            v1 = Math.max(v1, v);
        }
        return mods.eln.client.render.bake.ModelSprites.holeIn(t, u0, u1, v0, v1);
    }
}
