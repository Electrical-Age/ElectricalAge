package mods.eln.cad.models;

import org.erisia.cad.Mesh;
import org.erisia.cad.Model;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static mods.eln.cad.models.Mc.box;
import static mods.eln.cad.models.Mc.prism;

/**
 * The Robot Rail's parts (Baughn 2026-12-27: the bolted steel track): a slotted steel track with the rack down its middle,
 * two copper conductors and the bus pair beside it; off its mount, an open cage of four posts the robot runs inside. Drawn
 * on the floor, their arm to the north (and to the east: a block state turns a model about two axes only, which can't
 * bring the north one to a level arm on a wall); ElnModels puts them together by the block's state. And the Rail Feeder,
 * and the robot (RobotBogieRenderer puts its parts together).
 */
public final class RobotParts {
    private RobotParts() {
    }

    static List<Mesh> map(List<Mesh> ms, Consumer<double[]> f) {
        List<Mesh> out = new ArrayList<>();
        for (Mesh m : ms) out.add(m.mapped(f, false));
        return out;
    }

    /** From an arm to the north to one to the east. */
    static List<Mesh> east(List<Mesh> ms) {
        return map(ms, p -> {
            double x = p[0] - 8, z = p[2] - 8;
            p[0] = 8 - z;
            p[2] = 8 + x;
        });
    }

    /** The conductors, the bus pair and the rack, from z0 to z1. */
    static List<Mesh> strips(double z0, double z1) {
        List<Mesh> m = new ArrayList<>();
        for (double x : new double[]{5.3, 9.9}) m.add(box(x, 1.0, z0, x + 0.8, 1.7, z1, "copper"));
        for (double x : new double[]{6.4, 9.1}) m.add(box(x, 1.0, z0, x + 0.5, 1.5, z1, "paint_bus"));
        m.add(box(7.1, 1.0, z0, 8.9, 1.3, z1, "castiron"));
        for (double z = z0 + 0.5; z < z1 - 0.4; z += 2) m.add(box(7.1, 1.2, z, 8.9, 1.9, z + 1, "castiron"));
        return m;
    }

    /** An arm: from the block's edge to the hub's, bolted down, and its strips on into the hub. */
    static List<Mesh> arm() {
        List<Mesh> m = new ArrayList<>();
        m.add(box(4, 0, 0, 12, 1.0, 4, "darksteel"));
        for (double x : new double[]{4, 11}) m.add(box(x, 1.0, 0, x + 1, 2.6, 4, "steel"));
        m.add(box(2.6, 0.1, 3, 13.4, 0.7, 5, "castiron"));
        for (double x : new double[]{3.3, 12.7}) m.add(prism('y', x, 4, 0.45, 0.6, 1.1, "steel", 6));
        m.addAll(strips(0, 6));
        return m;
    }

    static List<Mesh> hub() {
        return List.of(box(4, 0, 4, 12, 1.0, 12, "darksteel"));
    }

    /** The hub's side where there is no arm. */
    static List<Mesh> side() {
        return List.of(box(4, 1.0, 4, 12, 2.6, 5, "steel"));
    }

    /** What joins the strips of two arms that run straight through (north and south); its sides are side(). */
    static List<Mesh> through() {
        List<Mesh> m = strips(6, 10);
        m.add(box(5.1, 0.9, 5.9, 10.9, 1.1, 10.1, "darksteel"));   // (their bed)
        return m;
    }

    /** The turning plate of an end, a corner or a branch. */
    static List<Mesh> plate() {
        return List.of(prism('y', 8, 8, 2.2, 0.8, 2.0, "brass", 12));
    }

    /** The cage's frame: its corners, and thin beams along the twelve edges. */
    static List<Mesh> cage() {
        List<Mesh> m = new ArrayList<>();
        for (double x : new double[]{0, 14}) for (double y : new double[]{0, 14}) for (double z : new double[]{0, 14})
            m.add(box(x, y, z, x + 2, y + 2, z + 2, "darksteel"));
        for (double a : new double[]{0.5, 14.7}) for (double b : new double[]{0.5, 14.7}) {
            m.add(box(1.9, a, b, 14.1, a + 0.8, b + 0.8, "steel"));
            m.add(box(a, 1.9, b, a + 0.8, 14.1, b + 0.8, "steel"));
            m.add(box(a, b, 1.9, a + 0.8, b + 0.8, 14.1, "steel"));
        }
        return m;
    }

    /** The posts of the cage's half to the north, where there is an arm. */
    static List<Mesh> cageArm() {
        List<Mesh> m = new ArrayList<>();
        for (double x : new double[]{0.2, 14.4}) for (double y : new double[]{0.2, 14.4}) m.add(box(x, y, 1.9, x + 1.4, y + 1.4, 8, "steel").free("held in the cage's corners"));
        // (the conductors, on every post's inner edge: alike whichever way the arm is turned)
        for (double x : new double[]{1.5, 13.8}) for (double y : new double[]{1.5, 13.8}) m.add(box(x, y, 1.96, x + 0.7, y + 0.7, 7.94, "copper").free("held in the cage's corners"));
        return m;
    }

    /** The way straight off a mount (to the north, the mount at the south): the cage's posts, standing on the mount. */
    static List<Mesh> rise() {
        List<Mesh> m = new ArrayList<>();
        for (double x : new double[]{0, 14}) for (double y : new double[]{0, 14}) m.add(box(x, y, 0, x + 2, y + 2, 2, "darksteel").free("one of four posts"));
        for (double x : new double[]{0.2, 14.4}) for (double y : new double[]{0.2, 14.4}) m.add(box(x, y, 1.9, x + 1.4, y + 1.4, 16, "steel").free("one of four posts"));
        for (double x : new double[]{1.5, 13.8}) for (double y : new double[]{1.5, 13.8}) m.add(box(x, y, 1.96, x + 0.7, y + 0.7, 15.9, "copper").free("on its post"));
        return m;
    }

    static BlockModel part(String name, List<Mesh> meshes, String particle) {
        Model m = new Model();
        m.addAll(meshes);
        return new BlockModel("robot_rail_" + name, m, "robotrail", particle);
    }

    public static List<BlockModel> blocks() {
        return List.of(part("hub", hub(), "darksteel"), part("plate", plate(), "brass"),
            part("arm", arm(), "steel"), part("arm_east", east(arm()), "steel"),
            part("side", side(), "steel"), part("side_east", east(side()), "steel"),
            part("through", through(), "darksteel"), part("through_east", east(through()), "darksteel"),
            part("cage", cage(), "darksteel"), part("cage_arm", cageArm(), "steel"), part("rise", rise(), "steel"));
    }

    // ---- the Rail Feeder

    /** A cabinet at the rail's end, which comes in at the north (z 0): 400 V on its back, the bus pin on its east flank. */
    static List<Mesh> feeder() {
        List<Mesh> m = new ArrayList<>(arm());
        m.add(box(1.5, 0, 5, 14.5, 1.4, 16, "castiron"));
        m.add(box(2, 1.3, 4.6, 14, 12, 15.4, "paint_plain"));
        m.add(box(1.6, 11.8, 4.2, 14.4, 13, 15.8, "darksteel"));
        m.add(box(1.9, 9.2, 4.5, 14.1, 10.4, 15.5, "hvtier"));               // the 400 V band
        m.add(box(4, 2.8, 4.2, 12, 8.4, 4.8, "louvre"));
        for (double x : new double[]{5, 11}) {
            m.add(prism('y', x, 10, 1.2, 12.9, 14.6, "ceramic", 10));
            m.add(prism('y', x, 10, 0.6, 14.5, 15.6, "copper", 8));
        }
        for (double x : new double[]{5.2, 9.8}) m.add(box(x, 1.6, 2.8, x + 1.0, 2.7, 4.8, "copper"));   // the brushes onto the rail
        m.add(box(7.3, 1.8, 2.8, 8.7, 2.7, 4.8, "paint_bus"));
        m.add(box(6, 4, 15.2, 10, 8, 16, "copper"));                         // the 400 V terminal
        m.add(prism('x', 6, 10, 1.4, 13.9, 15.2, "paint_bus", 10));
        m.add(prism('x', 6, 10, 0.6, 15.1, 16, "brass", 8));
        return m;
    }

    public static List<NodeModel> models() {
        // (front XN: north goes to -x, and the east flank to +z, the front's right)
        List<Mesh> m = new ArrayList<>();
        for (Mesh q : feeder()) m.add(q.mapped(p -> {
            double x = p[0];
            p[0] = p[2];
            p[2] = x;
        }, true));
        NodeModel n = new NodeModel("railfeeder", "paint_plain");
        n.part("main", m);
        return List.of(n, robot());
    }

    // ---- the robot

    /** From the floor frame upside down, about the block's middle. */
    static List<Mesh> flipped(List<Mesh> ms) {
        return map(ms, p -> {
            p[0] = 16 - p[0];
            p[1] = 16 - p[1];
        });
    }

    /** The truck on a rail's track, drawn on the floor and turned to the rail's mount: square, and it never turns with the body. */
    static List<Mesh> truck() {
        List<Mesh> m = new ArrayList<>();
        m.add(box(3.4, 3.2, 3.4, 12.6, 4.4, 12.6, "darksteel"));
        for (double x : new double[]{4.5, 11.5}) for (double z : new double[]{4.5, 11.5}) {
            m.add(prism('y', x, z, 1.1, 2.7, 3.3, "rubber", 10));
            m.add(box(x - 0.9, 4.3, z - 0.9, x + 0.9, 4.65, z + 0.9, "steel"));
        }
        m.add(prism('y', 8, 8, 1.7, 2.0, 3.3, "steel", 10));                 // the pinion
        for (double z : new double[]{6.1, 9.9}) for (double x : new double[]{5.3, 9.9}) m.add(box(x, 1.75, z - 0.5, x + 0.8, 3.3, z + 0.5, "copper"));   // the shoes
        m.add(prism('y', 8, 8, 3.2, 4.3, 5.2, "castiron", 12));              // the turntable's neck
        return m;
    }

    /** What holds it in a cage, off any mount: a plate over and under the body, with a roller to each of the eight corners. */
    static List<Mesh> carriage() {
        List<Mesh> m = new ArrayList<>();
        m.add(box(3.4, 3.2, 3.4, 12.6, 4.4, 12.6, "darksteel"));
        m.add(prism('y', 8, 8, 3.2, 4.3, 5.2, "castiron", 12));
        for (double x : new double[]{2.6, 10.6}) for (double z : new double[]{2.6, 10.6}) {
            m.add(box(x, 2.6, z, x + 2.8, 3.9, z + 2.8, "steel"));
            double u = x < 8 ? 2.25 : 12.55, w = z < 8 ? 2.25 : 12.55;
            m.add(box(u, 2.25, w, u + 1.2, 3.45, w + 1.2, "rubber"));
        }
        for (Mesh q : flipped(m)) m.add(q.free("the body is between the halves"));
        return m;
    }

    /** The body, facing north: always upright, it alone turns. */
    static List<Mesh> body() {
        List<Mesh> m = new ArrayList<>();
        m.add(box(4.6, 5.0, 4.6, 11.4, 11.0, 11.4, "welder"));
        for (double x : new double[]{4.1, 10.9}) for (double z : new double[]{4.1, 10.9}) m.add(box(x, 4.7, z, x + 1, 11.3, z + 1, "darksteel"));
        for (double y : new double[]{4.8, 10.2}) for (double t : new double[]{4.2, 10.8}) {
            m.add(box(5.0, y, t, 11.0, y + 1, t + 1, "darksteel"));
            m.add(box(t, y, 5.0, t + 1, y + 1, 11.0, "darksteel"));
        }
        m.add(box(5.7, 6.7, 4.3, 10.3, 9.3, 4.8, "screen"));                 // the front: a dark window (its lamp is a part of its own)
        m.add(box(5.7, 6.3, 11.2, 10.3, 9.7, 11.7, "louvre"));               // the back
        return m;
    }

    /** The status lamp in the front's window, drawn in the state's colour. */
    static List<Mesh> lamp() {
        return List.of(box(6.3, 7.6, 3.9, 7.5, 8.4, 4.5, "lamp").free("in the body's window"));
    }

    static NodeModel robot() {
        NodeModel n = new NodeModel("robot", "welder");
        n.part("truck", truck());
        n.part("carriage", carriage());
        n.part("body", body());
        n.part("lamp", lamp());
        return n;
    }
}
