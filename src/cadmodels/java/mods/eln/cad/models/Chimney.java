package mods.eln.cad.models;

import org.erisia.cad.Mesh;
import org.erisia.cad.Model;

import java.util.ArrayList;
import java.util.List;

import static mods.eln.cad.models.Mc.box;
import static mods.eln.cad.models.Mc.prism;
import static mods.eln.cad.models.Mc.tube;

/**
 * The chimneys (Baughn 2026-12-27, designs B and C): a foot (a node model: a steel flange on its front half way up for the
 * flue pipe, as ChimneyElement's port, and a soot door on its right) and a section block stacked on it, whose top one ends
 * in a crown with an open mouth. Brick: a square foot under an eight-sided, iron-banded stack with a corbelled crown. Steel: a
 * riveted drum on a bolted plate, flanged joints, rungs, a rain cap. The foot's part "shaft" carries the stack on up;
 * "mouth" ends it there while nothing stands on it (ChimneyRender). 0..16 px, front XN.
 */
public final class Chimney {
    private Chimney() {
    }

    /**
     * The shafts' sides, and their radii (px): the foot's and the sections' meet, so both must be one. The brick one has
     * eight flat sides 5 px wide, a course of whole bricks on each (courses): no brick bends round a corner (Baughn).
     */
    static final int N = 12, BRICK_N = 8;
    static final double BRICK_R = 6.5, STEEL_R = 4.6;

    /**
     * An eight-sided piece of the brick stack (r0 at y0, r1 at y1), each side laid with "stackcourse", whose 5 texels (a
     * brick and its joint) are fitted to the side's width.
     */
    static Mesh courses(double r0, double r1, double y0, double y1) {
        Mesh m = prism('y', 8, 8, r0, y0, y1, "stackcourse", BRICK_N, r1, Double.NaN);
        m.uv(f -> {
            if (Math.abs(f.ny) > 0.9) return null;   // (an end: hidden, or a ledge)
            double h = Math.hypot(f.nx, f.nz), tx = -f.nz / h, tz = f.nx / h;
            float[] uv = new float[2 * f.n];
            for (int i = 0; i < f.n; i++) {
                double x = f.xyz[3 * i] - 8, y = f.xyz[3 * i + 1], z = f.xyz[3 * i + 2] - 8, s = x * tx + z * tz;
                uv[2 * i] = (float) ((s > 0 ? 5.0 : 0.0) / 16);
                uv[2 * i + 1] = (float) (y / 16);
            }
            return uv;
        });
        return m;
    }

    /** The flue flange on the front, its neck back to x1. */
    static List<Mesh> flange(double x1) {
        List<Mesh> m = new ArrayList<>();
        m.add(prism('x', 8, 8, 2.0, 0.8, x1, "darksteel", N));
        m.add(prism('x', 8, 8, 2.75, 0.1, 0.8, "steel", N));
        m.addAll(OilKit.boltRing('x', 8, 8, 2.35, 0.0, 0.1, 6, "darksteel", 0.25, 0));
        return m;
    }

    /** A cast-iron soot door on the side facing z 16, set in a wall at z. */
    static List<Mesh> door(double z, double y0, double y1) {
        List<Mesh> m = new ArrayList<>();
        m.add(box(5, y0, z - 0.5, 11, y1, z + 0.35, "castiron"));
        m.add(box(5.7, y0 + 0.7, z + 0.2, 10.3, y1 - 0.7, z + 0.7, "darksteel"));
        m.add(box(9.4, (y0 + y1) / 2 - 0.3, z + 0.6, 10.0, (y0 + y1) / 2 + 0.3, z + 1.1, "brass"));
        for (double y : new double[]{y0 + 1.0, y1 - 1.6}) m.add(box(5.2, y, z + 0.3, 6.4, y + 0.6, z + 0.9, "castiron"));
        return m;
    }

    // ---- brick ----

    static NodeModel brickFoot() {
        List<Mesh> m = new ArrayList<>();
        m.add(box(0.9, 0, 0, 16, 2, 16, "stackstone"));
        m.add(box(2, 1.9, 1.5, 15, 10.6, 14.5, "stackbrick"));
        m.add(box(1.5, 10.5, 1, 15.5, 11.6, 15, "stackstone"));
        m.add(courses(7.4, BRICK_R, 11.5, 13.6));
        m.addAll(flange(3));
        m.addAll(door(14.5, 3.6, 8.8));
        return foot("brickchimney", m, List.of(courses(BRICK_R, BRICK_R, 13.5, 16)),
            List.of(tube('y', 8, 8, 4.0, 7.0, 13.5, 15.9, "stackstone", BRICK_N), prism('y', 8, 8, 4.1, 13.4, 14.2, "soot", BRICK_N)));
    }

    static List<Mesh> band(double y) {
        return List.of(tube('y', 8, 8, BRICK_R - 0.4, BRICK_R + 0.3, y, y + 1.4, "castiron", BRICK_N));
    }

    static List<Mesh> brickSection(boolean crown) {
        List<Mesh> m = new ArrayList<>();
        m.add(courses(BRICK_R, BRICK_R, 0, crown ? 10.6 : 16));
        m.addAll(band(crown ? 5.3 : 7.3));
        if (!crown) return m;
        m.add(courses(BRICK_R + 0.5, BRICK_R + 0.5, 10.5, 12.1));
        m.add(courses(BRICK_R + 1.0, BRICK_R + 1.0, 12.0, 13.6));
        m.add(tube('y', 8, 8, 4.4, BRICK_R + 1.5, 13.5, 16, "stackstone", BRICK_N));
        m.add(prism('y', 8, 8, 4.5, 13.4, 14.2, "soot", BRICK_N));
        return m;
    }

    // ---- steel ----

    static Mesh ring(double y0, double y1) {
        return tube('y', 8, 8, STEEL_R - 0.4, STEEL_R + 1.0, y0, y1, "darksteel", N);
    }

    static NodeModel steelFoot() {
        List<Mesh> m = new ArrayList<>();
        m.add(box(1, 0, 1, 15, 1.2, 15, "castiron"));
        for (double x : new double[]{2.4, 13.6}) for (double z : new double[]{2.4, 13.6}) m.add(prism('y', z, x, 0.7, 1.1, 2.0, "darksteel", 6));
        m.add(prism('y', 8, 8, 6.0, 1.1, 11.0, "plate", N));
        for (double y : new double[]{1.1, 10.2}) m.add(tube('y', 8, 8, 5.6, 6.4, y, y + 1.1, "darksteel", N));
        m.add(prism('y', 8, 8, 5.9, 10.9, 13.6, "plate", N, STEEL_R, Double.NaN));
        m.addAll(flange(4));
        m.addAll(door(13.6, 3.6, 8.8));
        return foot("steelchimney", m, List.of(prism('y', 8, 8, STEEL_R, 13.5, 15.9, "plate", N), ring(15.1, 16)),
            List.of(tube('y', 8, 8, 3.5, STEEL_R + 0.7, 13.5, 15.0, "darksteel", N), prism('y', 8, 8, 3.7, 13.4, 14.2, "soot", N)));
    }

    static List<Mesh> steelSection(boolean crown) {
        List<Mesh> m = new ArrayList<>();
        double top = crown ? 11 : 15.9;
        m.add(prism('y', 8, 8, STEEL_R, 0.1, top, "plate", N));
        m.add(ring(0, 0.9));
        m.addAll(OilKit.boltRing('y', 8, 8, STEEL_R + 0.5, 0.85, 1.2, 12, "rivet", 0.28, 0));
        for (double x : new double[]{6.2, 9.4}) {   // (rungs up its south side: a look, there is no room to climb)
            m.add(box(x, 0, 13.6, x + 0.4, crown ? 11 : 16, 14.0, "darksteel"));
            m.add(box(x, 8, 11, x + 0.4, 8.4, 13.8, "darksteel"));
        }
        for (double y = 1.6; y < top - 0.5; y += 3.2) m.add(box(6.0, y, 13.65, 10.0, y + 0.4, 13.95, "darksteel"));
        if (!crown) {
            m.add(ring(15.1, 16));
            return m;
        }
        // its mouth, and a rain cap on three struts over it
        m.add(tube('y', 8, 8, 3.5, STEEL_R + 0.7, 10.6, 12.0, "darksteel", N));
        m.add(prism('y', 8, 8, 3.6, 10.5, 11.3, "soot", N));
        for (int k = 0; k < 3; k++) {
            double t = 2 * Math.PI * k / 3 + 0.3, x = 8 + 4.4 * Math.cos(t), z = 8 + 4.4 * Math.sin(t);
            m.add(box(x - 0.3, 11.5, z - 0.3, x + 0.3, 14.3, z + 0.3, "darksteel"));
        }
        m.add(prism('y', 8, 8, 6.4, 13.8, 16, "plate", N, 1.0, Double.NaN));
        return m;
    }

    // ---- the models ----

    static NodeModel foot(String name, List<Mesh> main, List<Mesh> shaft, List<Mesh> mouth) {
        NodeModel n = new NodeModel(name, OilKit.PAINT_BOILER);
        n.part("main", main);
        n.part("shaft", shaft);
        n.part("mouth", mouth);
        return n.outlineWithout("mouth");
    }

    public static List<NodeModel> models() {
        return List.of(brickFoot(), steelFoot());
    }

    static BlockModel section(String name, List<Mesh> meshes, String particle) {
        Model m = new Model();
        m.addAll(meshes);
        return new BlockModel(name, m, "chimney", particle);
    }

    public static List<BlockModel> blocks() {
        return List.of(section("brick_chimney_section", brickSection(false), "stackcourse"), section("brick_chimney_section_crown", brickSection(true), "stackcourse"),
            section("steel_chimney_section", steelSection(false), "plate"), section("steel_chimney_section_crown", steelSection(true), "plate"));
    }
}
