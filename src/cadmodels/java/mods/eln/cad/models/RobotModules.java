package mods.eln.cad.models;

import org.erisia.cad.Mesh;

import java.util.ArrayList;
import java.util.List;

import static mods.eln.cad.models.Mc.box;
import static mods.eln.cad.models.Mc.prism;

/**
 * What bolts onto a robot (RobotParts), and the Rail Dock its rail is bolted to. A module is a cube of ten pixels in the
 * middle of its block, so it clears a rail's track whichever side that lies on (MARGIN), and a link joins it to its neighbour
 * at the block's face. Drawn facing north, a mast hanging down.
 */
public final class RobotModules {
    private RobotModules() {
    }

    /** Free on every side of a module: a track is 2.6 high. */
    static final double MARGIN = 3, A = MARGIN, B = 16 - MARGIN;

    /** A cube's twelve edges, w thick. */
    static List<Mesh> edges(double a, double b, double w, String mat) {
        List<Mesh> m = new ArrayList<>();
        for (double p : new double[]{a, b - w}) for (double q : new double[]{a, b - w}) {
            m.add(box(p, a, q, p + w, b, q + w, mat));
            m.add(box(a + w, p, q, b - w, p + w, q + w, mat));
            m.add(box(p, q, a + w, p + w, q + w, b - w, mat));
        }
        return m;
    }

    /** From a module's (or the body's) face to the block's, to the north. */
    static List<Mesh> link(double from) {
        List<Mesh> m = new ArrayList<>();
        m.add(box(6, 6, 1, 10, 10, from + 0.2, "darksteel"));
        m.add(box(5, 5, 0, 11, 11, 1.1, "steel"));
        for (double x : new double[]{5.8, 10.2}) for (double y : new double[]{5.8, 10.2}) m.add(prism('z', x, y, 0.45, 1, 1.6, "castiron", 6));
        return m;
    }

    static List<Mesh> frame() {
        List<Mesh> m = edges(A, B, 1.4, "steel");
        m.add(box(6.6, 6.6, A + 0.1, 9.4, 9.4, B - 0.1, "darksteel"));       // (the spars its links go to)
        m.add(box(A + 0.1, 6.6, 6.6, B - 0.1, 9.4, 9.4, "darksteel"));
        m.add(box(6.6, A + 0.1, 6.6, 9.4, B - 0.1, 9.4, "darksteel"));
        for (double q : new double[]{A + 0.2, B - 1.2}) {                     // (a bar over each side, from edge to edge)
            m.add(box(A + 1.2, 6.9, q, B - 1.2, 9.1, q + 1, "steel"));
            m.add(box(q, A + 1.2, 6.9, q + 1, B - 1.2, 9.1, "steel"));
            m.add(box(6.9, q, A + 1.2, 9.1, q + 1, B - 1.2, "steel"));
        }
        return m;
    }

    static List<Mesh> crate() {
        List<Mesh> m = edges(A, B, 1.4, "darksteel");
        m.add(box(A + 0.5, A + 0.5, A + 0.5, B - 0.5, B - 0.5, B - 0.5, "wood"));
        m.add(box(6.8, 9.2, A - 0.1, 9.2, 11.2, A + 0.7, "brass"));           // the latch
        return m;
    }

    /** The mast's case with its winch; its tubes come out below. */
    static List<Mesh> mast() {
        List<Mesh> m = new ArrayList<>();
        m.add(box(3.6, 4, 3.6, 12.4, 12.2, 12.4, "welder"));
        m.add(box(A, 12, A, B, B, B, "darksteel"));
        m.add(box(A, A, A, B, 4.2, B, "darksteel"));
        m.add(prism('x', 8, 12.2, 1.5, 4.6, 11.4, "louvre", 12));              // the winch
        return m;
    }

    static final int TUBES = 4;

    /** The i-th tube, the widest first, with the collar at its lower end, one block each. They hang from y MARGIN + 1; drawn in
     *  they end at the block's face, so what is on the tip is a block of its own. */
    static List<Mesh> tube(int i) {
        double r = 3.6 - 0.65 * i, y0 = 4 - 16 * (i + 1);
        return List.of(box(8 - r, y0 + 0.1, 8 - r, 8 + r, y0 + 16.1, 8 + r, i % 2 == 0 ? "steel" : "plate"));
    }

    static List<Mesh> collar(int i) {
        double r = 4.0 - 0.65 * i, y0 = 4 - 16 * (i + 1);
        return List.of(box(8 - r, y0, 8 - r, 8 + r, y0 + 1.2, 8 + r, "darksteel"));
    }

    static List<Mesh> saw() {
        List<Mesh> m = new ArrayList<>();
        m.add(box(4.2, 5.2, 7, 11.8, 12, B - 0.2, "welder"));
        m.add(box(3.8, 11.8, 6.6, 12.2, 12.8, B, "darksteel"));
        m.add(box(3.8, 4.4, 6.6, 12.2, 5.4, B, "darksteel"));
        m.add(box(5.4, 6.4, B - 0.4, 10.6, 10.8, B, "louvre"));
        return m;
    }

    /** Its blade and arm, drawn in: inside its own block, so a robot carries it past anything. It slides REACH out to cut. */
    static List<Mesh> blade() {
        List<Mesh> m = new ArrayList<>();
        m.add(box(6.8, 7.6, 4, 9.2, 9.4, 12.6, "darksteel").free("slides in the saw's case"));
        m.add(prism('y', 8, 5, 4.9, 7.0, 7.5, "steel", 20));
        m.add(prism('y', 8, 5, 4.2, 6.9, 7.65, "plate", 20));
        m.add(prism('y', 8, 5, 1.4, 6.6, 9.7, "castiron", 10));
        return m;
    }

    /** How far the blade comes out: its arm still in the case. */
    public static final double REACH = 5.5;

    /** The Rail Dock, a whole block, its rail on top: the lift's plate up there, a hatch in each side its goods go out by. */
    static List<Mesh> dock() {
        List<Mesh> m = new ArrayList<>();
        m.add(box(1, 0.8, 1, 15, 14.4, 15, "paint_plain"));
        m.add(box(0, 14.2, 0, 16, 16, 16, "darksteel"));
        m.add(box(0, 0, 0, 16, 1.6, 16, "darksteel"));
        for (double x : new double[]{0, 14}) for (double z : new double[]{0, 14}) m.add(box(x, 1.4, z, x + 2, 14.4, z + 2, "darksteel"));
        List<Mesh> hatch = new ArrayList<>();
        hatch.add(box(3.6, 3.4, 0.5, 12.4, 11.4, 1.2, "welder"));
        hatch.add(box(4.6, 4.4, 0.3, 11.4, 10.4, 0.8, "louvre"));
        for (int i = 0; i < 4; i++) {
            m.addAll(hatch);
            hatch = RobotParts.east(hatch);
        }
        return m;
    }

    private static NodeModel model(String name, String particle, List<Mesh> main) {
        NodeModel n = new NodeModel(name, particle);
        n.part("main", main);
        return n;
    }

    public static List<NodeModel> models() {
        NodeModel mast = model("robotmast", "welder", mast()), saw = model("robotsaw", "welder", saw());
        for (int i = 0; i < TUBES; i++) {
            mast.part("tube" + i, tube(i));
            mast.part("collar" + i, collar(i));
        }
        saw.part("blade", blade());
        return List.of(model("robotlink", "steel", link(A)), model("robotlinkbody", "steel", link(4.6)), model("robotframe", "steel", frame()),
            model("robotcrate", "wood", crate()), mast, saw);
    }

    public static List<BlockModel> blocks() {
        org.erisia.cad.Model m = new org.erisia.cad.Model();
        m.addAll(dock());
        return List.of(new BlockModel("rail_dock", m, "raildock", "darksteel"));
    }
}
