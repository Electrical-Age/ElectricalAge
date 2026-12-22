package mods.eln.cad.models;

import org.erisia.cad.Frustum;
import org.erisia.cad.Mesh;
import org.erisia.cad.Solid;
import org.erisia.cad.Sweep;

import java.util.ArrayList;
import java.util.List;

import static mods.eln.cad.models.Mc.box;
import static mods.eln.cad.models.Mc.prism;
import static mods.eln.cad.models.OilKit.boltRing;

/**
 * The Florentine Flask (FlorentineFlaskElement; Baughn 2026-12-17: a realistic flask in a translucent shell with steel
 * reinforcements): a straight-sided glass flask (its liquid inside, so the layers fill it truly), shoulder and neck up to
 * the condensate flange on top; a glass arm out of it at the weir to the oil flange on the right (z 16, y 12) and a glass
 * tube out of its foot to the water flange on the left (z 0, y 4); the float valve is not drawn. Around it a shell: steel
 * base and top plates, corner posts and a band round its middle, glass panes between. Front XN (x = 0); right ZP, as
 * Direction.right of XN. Part main is opaque, parts flask and panes are drawn see-through, and part level is the
 * liquid, drawn layer by layer in the liquids' colours (SightGlass).
 */
public final class FlorentineFlask {
    private FlorentineFlask() {
    }

    /** The flask's axis (x, z), radius, floor and top (px, as FlorentineFlaskElement.BODY_Y0/Y1); its neck's radius. */
    static final double C = 8, R = 4.5, Y0 = 1.5, Y1 = 13, NECK = 1.5;
    /**
     * Where its straight side ends and its shoulder narrows to the neck (px): the body's top, so the liquid (scaled up to
     * Y1 when the flask fills) always stays inside the straight wall, and the oil arm leaves the straight side.
     */
    static final double SIDE = Y1;
    /** The shell: its posts' outer and inner bounds (the posts are 0.1 inside them), its top plate, its panes' plane (px from each face). */
    static final double P0 = 0.5, P1 = 1.5, TOP = 14.8, PANE = 1.0;
    /** The water leg's riser (x, z) and its top (px: about where it holds gasoline's interface at 0.4, as a real leg would). */
    static final double LEG_X = 5.6, LEG_Z = 2.4, LEG_TOP = 10.5, TUBE = 0.55;
    static final int N = 16;

    static List<Solid> main() {
        List<Solid> m = new ArrayList<>();
        // the shell's steel: base plate, top plate, four corner posts, a band round the middle of each face
        m.add(box(P0, 0, P0, 16 - P0, Y0, 16 - P0, "darksteel"));
        m.add(box(P0, TOP, P0, 16 - P0, TOP + 0.5, 16 - P0, "darksteel"));
        for (double x : new double[]{P0, 16 - P1})
            for (double z : new double[]{P0, 16 - P1}) m.add(box(x + 0.1, Y0 - 0.2, z + 0.1, x + 0.9, TOP + 0.2, z + 0.9, "steel"));   // (into the plates, inset from their edges)
        // (the bands run into the posts)
        double b0 = P1 - 0.3, b1 = 16 - P1 + 0.3;
        m.add(box(P0 + 0.15, 7.5, b0, PANE - 0.1, 8.5, b1, "steel"));
        m.add(box(16 - PANE + 0.1, 7.5, b0, 16 - P0 - 0.15, 8.5, b1, "steel"));
        m.add(box(b0, 7.5, P0 + 0.15, b1, 8.5, PANE - 0.1, "steel"));
        m.add(box(b0, 7.5, 16 - PANE + 0.1, b1, 8.5, 16 - P0 - 0.15, "steel"));
        // the condensate flange on top, set into the top plate (the oil flange's top, 14.75, stays under the plate)
        m.add(prism('y', C, C, 2.75, TOP + 0.4, 16.0, "steel", 12));
        // the oil flange on the right, the water flange on the left
        m.add(box(C - 0.5, 8.4, 16 - PANE + 0.1, C + 0.5, TOP + 0.1, 16 - P0 - 0.15, "steel"));   // (its strap, band to top plate)
        m.add(prism('z', C, 12.0, 2.75, 15.0, 16.0, "steel", 12));
        m.addAll(boltRing('z', C, 12.0, 2.35, 14.8, 15.0, 6, "brass", 0.2, 0));
        m.add(prism('z', C, 4.0, 2.75, 0.0, 1.0, "steel", 12));
        m.addAll(boltRing('z', C, 4.0, 2.35, 1.0, 1.2, 6, "brass", 0.2, 0));
        return m;
    }

    /**
     * The flask's glass (body, shoulder, neck), its oil arm, its dip tube, its water leg and the leg's vent: drawn
     * see-through, a little denser than the panes.
     */
    static List<Solid> flask() {
        List<Solid> m = new ArrayList<>();
        m.add(bottle());
        m.add(prism('z', C, 12.0, 1.0, C + R - 0.6, 15.0, "glass", 10));
        // the condensate's dip tube, from the inlet down the neck to below the oil's surface
        m.add(prism('y', C, C, TUBE, 9.5, TOP + 0.45, "glass", 10));
        // the water leg, a Florentine flask's own: out of its foot, up the side to about the interface's balance height, over
        // and down to the water flange (the float valve that really holds the interface isn't drawn)
        double[] pts = {LEG_X, 2.6, 4.6, LEG_X, 2.6, LEG_Z, LEG_X, LEG_TOP, LEG_Z, C, LEG_TOP, LEG_Z, C, 4.0, LEG_Z, C, 4.0, 1.0};
        for (Frustum f : Sweep.along(pts, TUBE, 0.6)) m.add(f.material("glass"));
        // its siphon break: a thin vent from the top of the bend up beside the flask and in through its shoulder
        double[] vent = {C - 1.2, LEG_TOP, LEG_Z, C - 1.2, 13.6, LEG_Z, C - 1.2, 13.6, 6.5};
        for (Frustum f : Sweep.along(vent, 0.3, 0.4)) m.add(f.material("glass"));
        return m;
    }

    /** The flask's body, shoulder and neck as one surface: drawn see-through, stacked pieces would show their ends inside. */
    static Mesh bottle() {
        double[][] rings = {{Y0 - 0.1, R}, {SIDE, R}, {14.0, NECK}, {15.0, NECK}};   // (height, radius; its foot sunk
        // in the base plate, clear of the liquid's)
        Mesh m = new Mesh("glass");
        double[][] foot = null, lo = null;
        for (double[] h : rings) {
            double[][] hi = new double[N][];   // (counter-clockwise from above, a flat side to the front as Mc.prism's)
            for (int i = 0; i < N; i++) {
                double a = -2 * Math.PI * (i + 0.5) / N;
                hi[i] = new double[]{C + h[1] * Math.cos(a), h[0], C + h[1] * Math.sin(a)};
            }
            if (lo == null) foot = hi;
            else for (int i = 0; i < N; i++) m.poly(lo[i], lo[(i + 1) % N], hi[(i + 1) % N], hi[i]);
            lo = hi;
        }
        double[][] base = new double[N][];
        for (int i = 0; i < N; i++) base[i] = foot[N - 1 - i];
        return m.poly(base).poly(lo);
    }

    /** The shell's four glass panes (all four run into the posts and meet there: one shell). */
    static List<Solid> panes() {
        List<Solid> m = new ArrayList<>();
        m.add(box(PANE - 0.1, Y0, PANE - 0.1, PANE + 0.1, TOP, 16 - PANE + 0.1, "glass"));
        m.add(box(16 - PANE - 0.1, Y0, PANE - 0.1, 16 - PANE + 0.1, TOP, 16 - PANE + 0.1, "glass"));
        m.add(box(PANE - 0.1, Y0, PANE - 0.1, 16 - PANE + 0.1, TOP, PANE + 0.1, "glass"));
        m.add(box(PANE - 0.1, Y0, 16 - PANE - 0.1, 16 - PANE + 0.1, TOP, 16 - PANE + 0.1, "glass"));
        return m;
    }

    /** The liquid inside the flask, just within its glass, the body's height (SightGlass scales it to each layer). */
    static List<Mesh> level() {
        return List.of(prism('y', C, C, R - 0.2, Y0, Y1, "gaugeliquid", N));
    }

    public static List<NodeModel> models() {
        NodeModel n = new NodeModel("florentineflask", OilKit.PAINT_BOILER);
        n.part("main", main());
        n.part("flask", flask());
        n.part("panes", panes());
        n.seeThrough("flask", "panes");
        n.part("level", level());
        n.origin("level", C, Y0, C);
        n.txt.addAll(List.of("o level", "f height " + Catalog.fmt((Y1 - Y0) / 16)));
        return List.of(n);
    }
}
