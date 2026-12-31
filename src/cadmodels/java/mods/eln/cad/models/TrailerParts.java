package mods.eln.cad.models;

import org.erisia.cad.Mesh;

import java.util.ArrayList;
import java.util.List;

import static mods.eln.cad.models.Column.rod;
import static mods.eln.cad.models.LoftKit.bent;
import static mods.eln.cad.models.LoftKit.loft;
import static mods.eln.cad.models.LoftKit.pipe;
import static mods.eln.cad.models.Mc.box;
import static mods.eln.cad.models.Mc.prism;
import static mods.eln.cad.models.Mc.tube;
import static mods.eln.cad.models.Mc.v;
import static mods.eln.cad.models.QuadBikeParts.pair;
import static mods.eln.cad.models.QuadBikeParts.placed;
import static mods.eln.cad.models.QuadBikeParts.tilted;

/**
 * The quad bike's trailer (mods.eln.trailer; Baughn 2026-12-31: "the trailer itself should normally be modelled. It's not made
 * of arbitrary blocks, it just holds them"): a flat deck of 3 x 4 blocks on two close axles. Built about the deck's middle: x to
 * the right, y up from the ground, the front toward -z; written moved by half a block, as the bike. Where the game needs to know
 * the model, mods.eln.trailer.TrailerShape has the numbers; TrailerShapeTest holds the two together.
 * <p>
 * Parts: the unpainted "chassis", "deck" and "details" (left out from afar, as is "tread"); the dyed "panels" and "board"; "taillights";
 * "wheel" with its "tread", the front right one, drawn at all four places; "leg", the front right one lying along the frame, which
 * swings down about its origin.
 */
public final class TrailerParts {
    private TrailerParts() {
    }

    /** The deck's top, its half width and half length; the wheels' radius with the lugs, the hubs from the middle. */
    static final double TOP = 16, HALF_X = 24, HALF_Z = 32, R = 6, AXLE_Z = 7, WHEEL_X = 21.2;
    /** The hitch (the coupler's middle, over the bike's tow ball); a leg's pivot and its length. */
    static final double HITCH_Y = 11, HITCH_Z = -54, LEG_X = 13.5, LEG_Y = 10.6, LEG_Z = -1.5, LEG = 28;

    /** The bike's wheel and tyre, smaller. */
    static List<Mesh> smaller(List<Mesh> ms) {
        double k = R / QuadBikeParts.R;
        List<Mesh> out = new ArrayList<>();
        for (Mesh m : ms) {
            Mesh w = m.mapped(p -> {
                for (int i = 0; i < 3; i++) p[i] *= k;
                p[0] += WHEEL_X;
                p[1] += R;
                p[2] -= AXLE_Z;
            }, false);
            if (m.coax != null) w.coax = new double[]{0, R, -AXLE_Z, m.coax[3] * k, m.coax[4] * k, m.coax[5] * k + WHEEL_X, m.coax[6] * k + WHEEL_X};
            if (m.free != null) w.free(m.free);
            out.add(w);
        }
        return out;
    }

    static List<Mesh> chassis(List<Mesh> fine) {
        List<Mesh> m = new ArrayList<>();
        // two long beams, cross members under the deck
        pair(m, box(8.6, 10.6, -32.4, 10.8, 13.4, 32.2, "frame"));
        for (double z : new double[]{-30.6, -17, 17, 30.4}) m.add(box(-22.6, 11.6, z - 0.9, 22.6, 13.3, z + 0.9, "frame"));
        // the drawbar: two tubes to the coupler, which sits on the bike's ball
        pair(m, pipe("frame", 1.05, 8, v(10, 12, -28), v(10, 12, -35), v(1.6, HITCH_Y + 0.4, HITCH_Z + 5), v(0.7, HITCH_Y + 0.4, HITCH_Z + 2.2)));
        m.add(box(-1.5, HITCH_Y - 0.9, HITCH_Z + 1.2, 1.5, HITCH_Y + 1.6, HITCH_Z + 7, "darksteel"));
        m.add(prism('y', 0, HITCH_Z, 1.45, HITCH_Y - 0.4, HITCH_Y + 1.5, "darksteel", 12));
        m.add(box(-1.2, HITCH_Y + 0.2, HITCH_Z, 1.2, HITCH_Y + 1.4, HITCH_Z + 2, "darksteel"));
        fine.add(tilted(v(0, HITCH_Y + 1.7, HITCH_Z + 3.4), -0.2, 0.45, 0.4, 2, "springred"));     // (the coupler's latch)
        for (double z : new double[]{HITCH_Z + 11}) fine.add(box(-5.2, 11.2, z - 0.6, 5.2, 12.4, z + 0.6, "frame"));
        // the lead from the bike's engine to the headboard's socket, along the drawbar
        fine.add(pipe("rubber", 0.45, 6, bent(1.5, 3, false, v(0.4, HITCH_Y + 0.6, HITCH_Z + 5.5), v(0.8, 14, HITCH_Z + 7), v(1.6, 13.4, -44), v(2.6, 13.5, -39.6), v(2.6, 19.6, -38.8), v(2.6, 19.6, -34.5))).free("a bent lead: its ends are inside the coupler and the socket's box"));
        // the axles: a beam each, hung with its pair on a rocker a side
        for (int s = -1; s <= 1; s += 2) {
            m.add(prism('x', R, s * AXLE_Z, 0.95, -WHEEL_X + 1.6, WHEEL_X - 1.6, "steel", 10));
            pair(fine, box(14.6, R - 1.3, s * AXLE_Z - 1.3, 16, R + 1.3, s * AXLE_Z + 1.3, "castiron"));
        }
        pair(m, loft("darksteel", rocker(14.8), rocker(15.8)));
        pair(m, box(10.6, 8.6, -2.6, 17.2, 13.2, 2.6, "darksteel"));
        pair(fine, prism('x', 9.4, 0, 1.2, 14, 18, "alloy", 10));
        // the tail: a bumper with the lamps in it
        m.add(box(-23.4, 9.6, 32.1, 23.4, 12.9, 33.6, "darksteel"));
        pair(m, box(16.8, 9.9, 33.4, 22.6, 12.6, 34.1, "plastic"));
        fine.add(box(-4.2, 9.9, 33.4, 4.2, 12.5, 33.9, "alloy"));    // (a number plate, with nothing on it)
        return m;
    }

    /** The rocker between the two axles, at x. */
    static double[][] rocker(double x) {
        return new double[][]{{x, 4.9, -8.2}, {x, 7.2, -8.2}, {x, 10.6, -2}, {x, 10.6, 2}, {x, 7.2, 8.2}, {x, 4.9, 8.2}};
    }

    /** The deck: planks along it between steel edges. Its top is where the blocks stand. */
    static List<Mesh> deck(List<Mesh> fine) {
        List<Mesh> m = new ArrayList<>();
        m.add(box(-23, 13.2, -31.2, 23, 15.7, 31.2, "wood"));
        for (int i = -3; i <= 3; i++) fine.add(box(i * 6.4 - 0.25, 15.5, -31, i * 6.4 + 0.25, TOP - 0.06, 31, "darksteel"));
        pair(m, box(22.8, 13, -32, HALF_X, TOP - 0.03, 32, "darksteel"));
        for (int s = -1; s <= 1; s += 2) m.add(box(-22.9, 13, s * 31.5 - 0.5, 22.9, TOP - 0.03, s * 31.5 + 0.5, "darksteel"));
        // rings to lash things to
        for (double z : new double[]{-24, -8, 8, 24}) pair(fine, tube('x', 14.7, z, 0.5, 0.95, 23.7, 24.7, "alloy", 10));
        return m;
    }

    /** The dyed sides, under the deck's edge: long skirts, cut away over the wheels. */
    static List<Mesh> panels() {
        List<Mesh> m = new ArrayList<>();
        for (int s = -1; s <= 1; s += 2) {
            double[][] out = {{0, 13.6, s * 31.8}, {0, 8.2, s * 31.8}, {0, 8.2, s * 18}, {0, 12.2, s * 14.2}, {0, 13.6, s * 14.2}};
            pair(m, loft("dye", at(out, 23.3), at(out, 24.5)));
        }
        pair(m, box(23.4, 12.3, -14.4, 24.5, 13.6, 14.4, "dye"));
        return m;
    }

    static double[][] at(double[][] ring, double x) {
        double[][] r = new double[ring.length][];
        for (int i = 0; i < r.length; i++) r[i] = v(x, ring[i][1], ring[i][2]);
        return r;
    }

    /** The dyed headboard: it keeps a load off the bike and carries the socket. */
    static List<Mesh> board() {
        List<Mesh> m = new ArrayList<>();
        m.add(loft("dye", QuadBikeParts.face(0, 23.2, -34.6, 21.6, 6.4), QuadBikeParts.face(0, 23.2, -33.2, 21.6, 6.4)));
        for (int s = -1; s <= 1; s += 2) m.add(loft("dye", QuadBikeParts.face(s * 12, 23.4, -35.2, 6.6, 3.6), QuadBikeParts.face(s * 12, 23.4, -34.4, 7.2, 4.2)));
        return m;
    }

    /** The headboard's frame, its reflectors, and the 48 V socket. */
    static void headboard(List<Mesh> m, List<Mesh> fine) {
        m.add(pipe("frame", 0.95, 8, bent(3, 3, false, v(-22.4, 11.6, -33.9), v(-22.4, 30.2, -33.9), v(22.4, 30.2, -33.9), v(22.4, 11.6, -33.9))));
        pair(m, box(18, 11, -35, 23, 13.2, -31.4, "frame"));
        m.add(box(-23, 13.1, -35, 23, 16.9, -32.9, "frame"));
        pair(fine, box(18.6, 14, -35.6, 21.4, 15.2, -34.9, "lamp"));
        // the socket: a box through the board, its copper just over the deck, where a cable lies
        m.add(box(-4.6, 16.4, -37, 4.6, 26, -33, "darksteel"));
        m.add(box(-3.8, 16.2, -33.4, 3.8, 24.6, -32.3, "paint_plain"));
        fine.add(box(-3.95, 22.2, -33.3, 3.95, 23, -32.2, "paint_green"));   // (the 48 V band)
        m.add(box(-2, 15.9, -33, 2, 20, -31.9, "copper"));
    }

    static List<Mesh> taillights() {
        List<Mesh> m = new ArrayList<>();
        pair(m, box(17.4, 10.4, 34, 22, 12.1, 34.5, "red"));
        return m;
    }

    /** A leg: an arm along the frame from its pivot, a roller foot at its end. */
    static List<Mesh> leg() {
        List<Mesh> m = new ArrayList<>();
        double end = LEG_Z - LEG;
        m.add(prism('x', LEG_Y, LEG_Z, 1.5, LEG_X - 1.4, LEG_X + 1.4, "darksteel", 12));
        m.add(box(LEG_X - 1, LEG_Y - 1, end + 8, LEG_X + 1, LEG_Y + 1, LEG_Z, "alloy"));
        m.add(box(LEG_X - 0.65, LEG_Y - 0.65, end, LEG_X + 0.65, LEG_Y + 0.65, end + 9, "steel"));
        m.add(prism('x', LEG_Y, end, 1.6, LEG_X - 2.6, LEG_X + 2.6, "rubber", 12));
        return m;
    }

    static List<NodeModel> models() {
        NodeModel n = new NodeModel("trailer", "dye");
        List<Mesh> fine = new ArrayList<>(), chassis = chassis(fine);
        headboard(chassis, fine);
        n.part("chassis", placed(chassis, "trailer"));
        n.part("deck", placed(deck(fine), "trailer"));
        n.part("panels", placed(panels(), "trailer"));
        n.part("board", placed(board(), "trailer"));
        n.part("taillights", placed(taillights(), "trailer"));
        n.part("details", placed(fine, "trailer"));
        n.part("wheel", placed(smaller(QuadBikeParts.wheel()), "wheel"));
        n.part("tread", placed(smaller(QuadBikeParts.tread()), "wheel"));
        for (String p : new String[]{"wheel", "tread"}) n.origin(p, WHEEL_X + 8, R, 8 - AXLE_Z);
        n.part("leg", placed(leg(), "leg"));
        n.origin("leg", LEG_X + 8, LEG_Y, 8 + LEG_Z);
        n.outlineWithout(n.parts.keySet().toArray(new String[0]));   // (an entity: no block outline)
        return List.of(n);
    }
}
