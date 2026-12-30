package mods.eln.cad.models;

import org.erisia.cad.Face;
import org.erisia.cad.Mesh;

import java.util.ArrayList;
import java.util.List;

import static mods.eln.cad.models.Column.rod;
import static mods.eln.cad.models.LoftKit.bent;
import static mods.eln.cad.models.LoftKit.hoop;
import static mods.eln.cad.models.LoftKit.lathe;
import static mods.eln.cad.models.LoftKit.loft;
import static mods.eln.cad.models.LoftKit.pipe;
import static mods.eln.cad.models.LoftKit.spring;
import static mods.eln.cad.models.Mc.box;
import static mods.eln.cad.models.Mc.prism;
import static mods.eln.cad.models.Mc.tube;
import static mods.eln.cad.models.Mc.v;

/**
 * The quad bike (mods.eln.quadbike; Baughn 2026-12-30: a utility quad midway to a car, "something that really deserves
 * the top-tier billing"). Built about its own middle: x to the right, y up from the ground, the front toward -z; written
 * moved by half a block, so that QuadBikeRenderer draws it about the block's centre line. Where the game needs to know
 * the model (wheels, seats, grips, dyed panels), mods.eln.quadbike.QuadBikeShape has the numbers; QuadBikeShapeTest
 * holds the two together.
 * <p>
 * Parts: the unpainted "chassis" and "details" (left out from afar, as is "tread"); the dyed "panels", "fenders", "saddle" and "trunk"; "lamps" and "taillights" (lit);
 * "wheel" with its "tread", the front right one, drawn at all four corners; "bars", which steer; and the modules' "light_mast",
 * "light_glass", "table", "rear_seat_post" and "rear_seat" (dyed as the saddle).
 */
public final class QuadBikeParts {
    private QuadBikeParts() {
    }

    /** The wheels' radius with the lugs, the hubs from the middle; the handlebars' pivot, a grip's middle beside it. */
    static final double R = 8, AXLE_Z = 13.2, WHEEL_X = 11.5, BARS_Y = 20.8, BARS_Z = -4.2, GRIP_X = 7;

    static Mesh mirrored(Mesh m) {
        Mesh r = m.mapped(p -> p[0] = -p[0], true);
        if (m.coax != null && m.coax[0] == 0) r.coax = new double[]{0, m.coax[1], m.coax[2], m.coax[3], m.coax[4], -m.coax[6], -m.coax[5]};
        return r;
    }

    /** On both sides. */
    static void pair(List<Mesh> out, Mesh m) {
        out.add(m);
        out.add(m.free == null ? mirrored(m) : mirrored(m).free(m.free));
    }

    /**
     * A body section across the bike at z: eight corners, widest (w1) from y1 to y2, w0 at its floor y0, w3 at its top y3.
     */
    static double[][] sec(double z, double w0, double w1, double w3, double y0, double y1, double y2, double y3) {
        return new double[][]{{w0, y0, z}, {w1, y1, z}, {w1, y2, z}, {w3, y3, z}, {-w3, y3, z}, {-w1, y2, z}, {-w1, y1, z}, {-w0, y0, z}};
    }

    /** A rectangle with its corners cut by c, level at y, about (x, z): half sizes hx, hz. */
    static double[][] deck(double y, double x, double z, double hx, double hz, double c) {
        return new double[][]{{x + hx, y, z - hz + c}, {x + hx, y, z + hz - c}, {x + hx - c, y, z + hz}, {x - hx + c, y, z + hz}, {x - hx, y, z + hz - c},
            {x - hx, y, z - hz + c}, {x - hx + c, y, z - hz}, {x + hx - c, y, z - hz}};
    }

    /** A box turned by a about x (its top toward +z for a > 0), centre c. */
    static Mesh tilted(double[] c, double a, double hx, double hy, double hz, String mat) {
        return OilKit.obox(c, v(1, 0, 0), v(0, Math.cos(a), Math.sin(a)), v(0, -Math.sin(a), Math.cos(a)), hx, hy, hz, mat);
    }

    // ---- a wheel, about its hub: x outward

    static List<Mesh> wheel() {
        List<Mesh> m = new ArrayList<>();
        m.add(lathe("rubber", 0, 0, 18, -2.1, 4.2, -2.75, 5.1, -2.85, 6.3, -2.2, 7.15, -0.9, 7.4, 0.9, 7.4, 2.2, 7.15, 2.85, 6.3, 2.75, 5.1, 2.1, 4.2));
        // the rim: a barrel, a bright lip, a dark dish with six spokes over it
        m.add(lathe("darksteel", 0, 0, 18, -2.2, 3.7, -2.2, 4.4, 2.0, 4.4, 2.0, 3.7));
        m.add(lathe("alloy", 0, 0, 18, 1.9, 3.5, 1.9, 4.5, 2.35, 4.4, 2.35, 3.8));
        m.add(prism('x', 0, 0, 3.75, 0.3, 0.8, "darksteel", 18));
        for (int i = 0; i < 6; i++) {
            double a = Math.PI * i / 3 + 0.2;
            double[] out = v(0, Math.cos(a), Math.sin(a)), along = v(0, -Math.sin(a), Math.cos(a));
            m.add(loft("alloy", spoke(out, along, 0.9, 0.55, 0.7, 2.0), spoke(out, along, 2.4, 0.42, 0.7, 1.75), spoke(out, along, 3.75, 0.7, 0.7, 2.1)));
        }
        m.add(prism('x', 0, 0, 1.35, 0.7, 2.2, "alloy", 12));
        m.add(prism('x', 0, 0, 0.8, 2.1, 2.6, "darksteel", 8));
        m.add(prism('x', 0, 0, 2.5, -1.7, 0.4, "castiron", 14));   // (the brake drum)
        return m;
    }

    /** Its tyre's lugs: chevrons on the tread, a side at a time, and the shoulders'. */
    static List<Mesh> tread() {
        List<Mesh> m = new ArrayList<>();
        int n = 12;
        for (int i = 0; i < 2 * n; i++) {
            double a = Math.PI * i / n;
            int s = i % 2 == 0 ? 1 : -1;
            m.add(lug(a, s * 0.95, 7.42, 0.95, 0.62, 0.5, s * 0.45, 0));
            m.add(lug(a + 0.1 * s, s * 2.15, 6.98, 0.72, 0.62, 0.55, 0, -s * 0.62));
        }
        return m;
    }

    static double[][] spoke(double[] out, double[] along, double r, double half, double x0, double x1) {
        double[][] s = {{x0, -half}, {x1, -half * 0.7}, {x1, half * 0.7}, {x0, half}};
        double[][] ring = new double[4][];
        for (int i = 0; i < 4; i++) ring[i] = v(s[i][0], r * out[1] + s[i][1] * along[1], r * out[2] + s[i][1] * along[2]);
        return ring;
    }

    /** A lug at angle a round the tyre, x across, r out: half sizes across, along, out; yaw turns it on the tread, roll leans it over the shoulder. */
    static Mesh lug(double a, double x, double r, double hx, double along, double out, double yaw, double roll) {
        double[] rad = v(0, Math.cos(a), Math.sin(a)), tan = v(0, -Math.sin(a), Math.cos(a)), ax = v(1, 0, 0);
        double[] ax1 = LoftKit.add(LoftKit.add(v(0, 0, 0), ax, Math.cos(yaw)), tan, Math.sin(yaw)), tan1 = LoftKit.add(LoftKit.add(v(0, 0, 0), tan, Math.cos(yaw)), ax, -Math.sin(yaw));
        double[] ax2 = LoftKit.add(LoftKit.add(v(0, 0, 0), ax1, Math.cos(roll)), rad, Math.sin(roll)), rad2 = LoftKit.add(LoftKit.add(v(0, 0, 0), rad, Math.cos(roll)), ax1, -Math.sin(roll));
        return OilKit.obox(v(x, r * rad[1], r * rad[2]), ax2, rad2, tan1, hx, out, along, "tread");
    }

    // ---- the fixed, unpainted parts; fine: what goes with the details

    static List<Mesh> chassis(List<Mesh> fine) {
        List<Mesh> m = new ArrayList<>();
        // the frame: two rails swept up at both ends, joined across; a skid plate; the gear cases in the middle
        pair(m, pipe("frame", 0.65, 6, bent(2.5, 3, false, v(3, 12.5, -19.2), v(3.4, 6.8, -16.6), v(3.6, 6.6, -4), v(3.6, 6.6, 15.5), v(3, 12.8, 19))));
        for (double z : new double[]{-16.2, -5.2, 5.4, 15.4}) fine.add(rod(v(-3.5, 6.75, z), v(3.5, 6.75, z), 0.5, "frame", 6));
        m.add(box(-3.4, 5.7, -15.8, 3.4, 6.2, 15, "alloy"));
        m.add(tilted(v(0, 7.05, -17.4), -0.62, 3.4, 0.25, 2.1, "alloy"));
        m.add(box(-2.4, 6.45, -16.4, 2.4, 11.5, -5, "plastic"));
        m.add(box(-2.4, 6.45, 5.8, 2.4, 12, 17, "plastic"));
        // the footwells: a tread plate with grips, an outer bar, outriggers under it
        pair(m, loft("plastic", deck(7.1, 9, 0, 4.9, 4.3, 0.6), deck(7.85, 9, 0, 5.0, 4.4, 0.6)));
        for (int i = -2; i <= 2; i++) pair(fine, box(5.4, 7.8, i * 1.4 - 0.22, 12.8, 8.2, i * 1.4 + 0.22, "alloy"));
        pair(m, pipe("frame", 0.55, 6, bent(1.2, 2, false, v(3.5, 6.6, -3.4), v(14.1, 7.2, -3.4), v(14.1, 7.2, 3.4), v(3.5, 6.6, 3.4))));
        for (int s = -1; s <= 1; s += 2) suspension(m, fine, s * AXLE_Z);
        engine(m, fine);
        nose(m, fine);
        racks(m, fine);
        // the tail: lamp housings, a bumper, a tow ball
        pair(m, box(1.7, 14.5, 19, 3.9, 16.6, 20.6, "plastic"));
        m.add(pipe("frame", 0.55, 6, bent(1.6, 3, false, v(-3.1, 9, 16.6), v(-4.6, 9.4, 21.4), v(4.6, 9.4, 21.4), v(3.1, 9, 16.6))));
        m.add(box(-1.1, 8.9, 16.6, 1.1, 9.8, 23, "darksteel"));
        fine.add(prism('y', 0, 22.3, 0.35, 9.7, 10.6, "alloy", 8));
        fine.add(prism('y', 0, 22.3, 0.7, 10.5, 11.5, "alloy", 8));
        // the socket panel of the charger (left), copper contacts on a cream insulator
        m.add(box(-5.5, 13, 7.4, -4.4, 16, 10.8, "plastic"));
        for (double z : new double[]{8.3, 9.9}) {
            fine.add(prism('x', 14.5, z, 0.6, -5.8, -5.4, "ceramic", 8));
            fine.add(prism('x', 14.5, z, 0.32, -6.1, -5.7, "copper", 6));
        }
        return m;
    }

    /** What is too small or too hidden to miss from afar: the suspension's arms and springs, the engine's fins and pipes, the winch, the racks' slats, the cargo box's ironwork. */
    static List<Mesh> details(List<Mesh> fine) {
        List<Mesh> m = new ArrayList<>(fine);
        fittings(m);
        return m;
    }

    /** One axle: its gear case, half shafts with rubber boots, two arms a side, the hub carrier, a shock absorber in its spring. */
    static void suspension(List<Mesh> far, List<Mesh> m, double z) {
        int f = z < 0 ? -1 : 1;
        far.add(prism('z', 0, 8, 2.9, z - 2.1, z + 2.1, "castiron", 10));
        pair(far, prism('x', 8, z, 0.5, 2, 10.2, "steel", 8));
        pair(m, prism('x', 8, z, 1.25, 2.6, 4.6, "rubber", 8, 0.7, Double.NaN));
        for (double y : new double[]{6.6, 9.5}) {
            pair(m, rod(v(3.2, y, z - 2.5), v(9.6, y - 0.1, z - 0.3), 0.42, "frame", 6));
            pair(m, rod(v(3.2, y, z + 2.5), v(9.6, y - 0.1, z + 0.3), 0.42, "frame", 6));
            m.add(box(-3.5, y - 0.5, z - 3.1, 3.5, y + 0.5, z + 3.1, "frame"));
        }
        pair(m, box(9, 5.9, z - 0.8, 9.9, 10.1, z + 0.8, "castiron"));
        double[] low = v(7.3, 6.9, z - 0.2 * f), top = v(4.6, 13.2, z - 1.4 * f), d = LoftKit.sub(top, low);
        pair(m, rod(low, top, 0.42, "alloy", 6));
        pair(m, rod(LoftKit.add(low, d, 0.05), LoftKit.add(low, d, 0.45), 0.75, "darksteel", 6));
        pair(m, spring("springred", LoftKit.add(low, d, 0.2), LoftKit.add(low, d, 0.9), 1.05, 0.24, 4, 6, 4).free("its ends sit in the shock's collars"));
        for (double t : new double[]{0.17, 0.9}) pair(m, rod(LoftKit.add(low, d, t), LoftKit.add(low, d, t + 0.06), 1.3, "darksteel", 10));
        m.add(box(-5.1, 12.4, z - 1.4 * f - 0.7, 5.1, 13.6, z - 1.4 * f + 0.7, "frame"));
    }

    /** The V-twin under the saddle, its crank across the bike: finned cylinders fore and aft, the alternator on the left, the exhaust on the right. */
    static void engine(List<Mesh> far, List<Mesh> m) {
        double cy = 8.9, cz = 0.9;
        far.add(prism('x', cy, cz, 2.6, -3.9, 3.9, "castiron", 14));
        far.add(box(-3.2, 6.1, -2.4, 3.2, 8.6, 5.7, "castiron"));
        m.add(prism('x', cy, cz, 1.9, 3.8, 4.5, "alloy", 14));
        m.add(prism('x', cy, cz, 0.8, 4.4, 4.8, "darksteel", 8));
        for (int i = 0; i < 6; i++) m.add(prism('x', cy + 1.5 * Math.cos(i * Math.PI / 3), cz + 1.5 * Math.sin(i * Math.PI / 3), 0.22, 4.4, 4.65, "darksteel", 5));
        // the alternator: a steel cage with its copper windings showing round the pulley
        m.add(prism('x', cy, cz, 2.3, -4.5, -3.8, "darksteel", 14));
        m.add(tube('x', cy, cz, 1.0, 1.9, -5.0, -4.4, "coil", 14));
        m.add(prism('x', cy, cz, 0.8, -5.2, -4.4, "alloy", 10));
        for (int s = -1; s <= 1; s += 2) {
            double a = s * 0.46;
            double[] up = v(0, Math.cos(a), Math.sin(a));
            far.add(tilted(LoftKit.add(v(0, cy, cz), up, 2.9), a, 2.4, 1.5, 1.25, "castiron"));
            for (int i = 0; i < 4; i++) m.add(tilted(LoftKit.add(v(0, cy, cz), up, 2.35 + 0.55 * i), a, 3.4, 0.14, 1.65, "alloy"));
            far.add(tilted(LoftKit.add(v(0, cy, cz), up, 4.55), a, 3.0, 0.4, 1.5, "alloy"));
            m.add(pipe("exhaust", 0.55, 6, bent(1.1, 3, false, v(0.6, 12.8, cz + s * 1.9), v(4.7, 12.3, cz + s * 1.9), v(4.7, 9.6, 3.2 + s * 0.4), v(4.9, 11, 5.8), v(6, 14, 8.6))).free("a bent pipe: its ends are inside the cylinder head and the muffler"));
        }
        far.add(prism('x', 12, cz, 1.05, -4.3, 4.3, "alloy", 12));   // (the air cleaner, between the cylinders)
        m.add(prism('x', 12, cz, 0.7, 4.2, 4.6, "darksteel", 10));
        far.add(prism('z', 6.2, 14.1, 1.2, 8.2, 17.4, "exhaust", 12));
        for (double z : new double[]{8.0, 12.6, 16.6}) m.add(tube('z', 6.2, 14.1, 1.1, 1.35, z, z + 0.6, "darksteel", 12));
        m.add(pipe("darksteel", 0.5, 6, bent(1, 2, false, v(6.2, 14.1, 17), v(6.2, 14.1, 18.8), v(6.2, 13.4, 20))));
    }

    /** What is on the nose: the grille, the headlight pods, the brush guard with the winch, the dash's stem. */
    static void nose(List<Mesh> m, List<Mesh> fine) {
        m.add(box(-2.5, 12.2, -20.7, 2.5, 14.9, -19.5, "plastic"));
        for (int i = 0; i < 4; i++) m.add(box(-2.1, 12.5 + i * 0.6, -20.9, 2.1, 12.8 + i * 0.6, -20.5, "alloy"));
        pair(m, prism('z', 5.1, 15.3, 1.5, -20.6, -16.5, "plastic", 14, 1.9, Double.NaN).mapped(p -> p[2] = -37.1 - p[2], true));
        pair(m, tube('z', 5.1, 15.3, 1.45, 1.85, -21.1, -20.4, "alloy", 14));
        m.add(pipe("frame", 0.55, 6, bent(2, 3, false, v(-3.1, 8, -16.4), v(-3.4, 8.6, -22.2), v(-3.4, 17.6, -22.2), v(3.4, 17.6, -22.2), v(3.4, 8.6, -22.2), v(3.1, 8, -16.4))));
        m.add(rod(v(-3.4, 11.6, -22.2), v(3.4, 11.6, -22.2), 0.4, "frame", 6));
        for (double x : new double[]{-1.2, 1.2}) m.add(rod(v(x, 11.5, -22.2), v(x, 17.6, -22.2), 0.32, "frame", 6));
        pair(m, rod(v(3.3, 16.6, -22.1), v(3.3, 16.9, -17.6), 0.4, "frame", 6));
        // the winch: a drum of cable between two cases, on a plate; its hook at the front
        fine.add(box(-3.5, 7.6, -21.6, 3.5, 8.2, -16.6, "darksteel"));
        pair(fine, box(1.9, 8.1, -21, 3.2, 10.4, -18.6, "plastic"));
        fine.add(prism('x', 9.3, -19.8, 0.95, -2, 2, "cable", 10));
        fine.add(box(-1.3, 8.1, -22, 1.3, 9.9, -21.5, "alloy"));
        fine.add(hoop("red", 0.28, 6, bent(0.5, 2, true, v(0, 9.4, -22), v(0, 9.4, -23.4), v(0, 7.9, -23.4), v(0, 7.9, -22))));
        // the steering column's cowl
        m.add(loft("plastic", sec(-7.6, 1.5, 1.9, 1.3, 17.4, 17.9, 18.7, 19.2), sec(-5.4, 1.8, 2.3, 1.6, 17.4, 18, 19.4, 19.8), sec(-3.4, 1.6, 2.0, 1.4, 17, 17.6, 18.9, 19.4)));
        m.add(rod(v(0, 18.6, BARS_Z), v(0, BARS_Y, BARS_Z), 0.6, "alloy", 10));
        m.add(prism('y', 0, -1.9, 1.15, 16.6, 18.3, "alloy", 12));   // (the fuel cap on the tank)
        m.add(prism('y', 0, -1.9, 0.75, 18.2, 18.55, "darksteel", 8));
    }

    /** The tube racks: the front one with a raised rail, the rear one under the cargo box. */
    static void racks(List<Mesh> m, List<Mesh> fine) {
        m.add(hoop("frame", 0.45, 6, bent(1.6, 3, true, v(-9.4, 19.9, -19.6), v(9.4, 19.9, -19.6), v(9.4, 19.9, -9.9), v(-9.4, 19.9, -9.9))));
        for (double x : new double[]{2.2, 5.6}) pair(fine, rod(v(x, 19.9, -19.6), v(x, 19.9, -9.9), 0.32, "frame", 6));
        m.add(pipe("frame", 0.38, 6, bent(1.3, 3, false, v(-9.4, 19.9, -12.6), v(-9.4, 21.9, -14.6), v(-9.4, 21.9, -19.6), v(9.4, 21.9, -19.6), v(9.4, 21.9, -14.6), v(9.4, 19.9, -12.6))));
        for (double x : new double[]{2.2, 7}) pair(fine, rod(v(x, 19.9, -19.6), v(x, 21.9, -19.6), 0.32, "frame", 6));
        for (double z : new double[]{-17, -10.4}) pair(fine, rod(v(5.6, 16.6, z), v(5.6, 19.9, z), 0.42, "frame", 6));
        m.add(hoop("frame", 0.45, 6, bent(1.6, 3, true, v(-11, 18.9, 12.9), v(11, 18.9, 12.9), v(11, 18.9, 22.5), v(-11, 18.9, 22.5))));
        for (double x : new double[]{3, 7.4}) pair(fine, rod(v(x, 18.9, 12.9), v(x, 18.9, 22.5), 0.35, "frame", 6));
        for (double z : new double[]{13.6, 18}) pair(fine, rod(v(7.4, 16.6, z), v(7.4, 18.9, z), 0.42, "frame", 6));
        pair(fine, rod(v(3, 16.4, 16), v(3, 18.9, 16), 0.42, "frame", 6));
    }

    /** The cargo box's ironwork: two bands over it, latches behind, hinges in front, a handle, reflectors. */
    static void fittings(List<Mesh> m) {
        pair(m, pipe("plastic", 0.42, 4, v(6, 19.6, 22), v(6, 26.5, 22.2), v(6, 27.9, 22.2), v(6, 28.45, 21.4), v(6, 28.45, 14.1), v(6, 27.9, 13.3), v(6, 26.5, 13.3), v(6, 19.6, 13.6)));
        pair(m, box(5.2, 24.9, 21.8, 6.8, 27, 22.9, "alloy"));
        pair(m, box(5.6, 25.3, 22.7, 6.4, 26.4, 23.1, "darksteel"));
        m.add(pipe("alloy", 0.3, 6, bent(0.7, 2, false, v(-1.8, 23.6, 21.6), v(-1.8, 23.6, 23), v(1.8, 23.6, 23), v(1.8, 23.6, 21.6))));
        pair(m, box(8, 20.6, 21.4, 9.6, 21.6, 22.1, "red"));
        pair(m, box(14.5, 16.9, -14, 15.15, 17.45, -12.4, "lamp").free("sunk into the fender's curved edge, which the straight joint test can't see"));
    }

    // ---- the dyed parts

    /** The bodywork: the nose, the tank between the rider's knees, the tail. */
    static List<Mesh> panels() {
        List<Mesh> m = new ArrayList<>();
        m.add(loft("dye", sec(-20.4, 2.4, 3.3, 2.6, 11.4, 12.2, 14.9, 15.7), sec(-18.8, 3.0, 4.7, 3.6, 10.9, 12, 16, 17.2), sec(-12.5, 3.2, 5.1, 3.9, 10.9, 12, 17, 18.5),
            sec(-7, 3.2, 5.0, 3.3, 11, 12.2, 17.6, 19.2), sec(-4.6, 3.0, 4.5, 2.9, 11.6, 12.8, 17.4, 18.7)));
        m.add(loft("dye", sec(-1.9, 1.2, 1.6, 1.1, 17, 17.2, 17.5, 17.9), sec(-18.4, 1.0, 1.5, 1.0, 16, 16.4, 17, 17.6)));   // (the bonnet's raised spine)
        m.add(loft("dye", sec(-4.9, 2.8, 4.3, 2.8, 11.7, 12.9, 17.3, 18.6), sec(-2, 2.8, 4.4, 2.9, 12, 13.2, 16.5, 17.7), sec(0, 2.6, 4.1, 2.7, 12.6, 13.4, 15.4, 16.4), sec(1, 2.4, 3.6, 2.4, 13, 13.6, 14.6, 15.3)));
        m.add(loft("dye", sec(5.6, 3.0, 4.4, 3.4, 11.6, 12.6, 14.8, 15.7), sec(7.2, 3.1, 4.6, 3.5, 11.6, 12.6, 16.1, 17.1), sec(10, 3.3, 5.0, 3.9, 11.6, 12.6, 16.8, 17.9), sec(17, 3.2, 4.9, 3.8, 12, 13, 17.1, 18.2), sec(20, 2.4, 4.3, 3.1, 13.4, 14.2, 17, 17.9)));
        return m;
    }

    /** Round the axle at z: a section {x, distance from the hub, ...} swept from angle a0 to a1 (degrees from the top, positive toward dir along z). */
    static Mesh arch(String mat, double z, int dir, double a0, double a1, int steps, double... section) {
        double[][][] rings = new double[steps + 1][section.length / 2][];
        for (int i = 0; i <= steps; i++) {
            double a = Math.toRadians(a0 + (a1 - a0) * i / steps);
            for (int j = 0; j < section.length / 2; j++) rings[i][j] = v(section[2 * j], R + section[2 * j + 1] * Math.cos(a), z + dir * section[2 * j + 1] * Math.sin(a));
        }
        return loft(mat, rings);
    }

    static final String ALONG = "sunk into its fender all along the arch, which the straight joint test can't see";

    static List<Mesh> fenders() {
        List<Mesh> m = new ArrayList<>();
        for (int s = -1; s <= 1; s += 2) {
            pair(m, arch("dye", s * AXLE_Z, -s, -52, 92, 10, 3.9, 9.0, 3.9, 9.8, 7, 10.2, 12.4, 10.1, 14.2, 9.6, 14.2, 9.0));
            pair(m, arch("dye", s * AXLE_Z, -s, -46, 74, 8, 9.2, 9.6, 9.7, 10.65, 12.0, 10.6, 12.6, 9.6).free(ALONG));   // (a raised crease along it)
        }
        return m;
    }

    /** The fenders' rubber edges (unpainted). */
    static List<Mesh> flares() {
        List<Mesh> m = new ArrayList<>();
        for (int s = -1; s <= 1; s += 2)
            pair(m, arch("plastic", s * AXLE_Z, -s, -54, 90.5, 10, 13.9, 8.75, 13.9, 9.75, 14.7, 9.5, 15, 8.75).free(ALONG));
        return m;
    }

    static List<Mesh> saddle() {
        List<Mesh> m = new ArrayList<>();
        m.add(loft("dyeseat", sec(-0.9, 1.4, 2.0, 1.5, 14.6, 15, 15.9, 16.3), sec(0.4, 2.2, 3.1, 2.4, 13.6, 14.2, 15.3, 15.9), sec(2.4, 2.8, 4.0, 3.1, 13.2, 13.8, 15.2, 15.8),
            sec(4.6, 3.2, 4.5, 3.5, 13.2, 13.8, 15.3, 16.0), sec(6.0, 3.2, 4.4, 3.4, 13.4, 14, 16.4, 17.2), sec(6.9, 2.8, 3.8, 3.0, 13.8, 14.4, 16.8, 17.5)));
        return m;
    }

    static List<Mesh> trunk() {
        List<Mesh> m = new ArrayList<>();
        m.add(loft("dye", deck(19.2, 0, 17.8, 9.6, 3.6, 1), deck(20.2, 0, 17.8, 10.2, 4.0, 1.1), deck(26.2, 0, 17.8, 10.4, 4.15, 1.2)));
        m.add(loft("dye", deck(26.0, 0, 17.8, 10.75, 4.45, 1.3), deck(27.3, 0, 17.8, 10.75, 4.45, 1.3), deck(28.2, 0, 17.8, 9.9, 3.6, 1.1)));
        m.add(loft("dye", deck(28.1, 0, 17.8, 4.4, 2.8, 0.7), deck(28.6, 0, 17.8, 4.0, 2.4, 0.7)));
        return m;
    }

    // ---- lamps and the handlebars

    static List<Mesh> lamps() {
        List<Mesh> m = new ArrayList<>();
        pair(m, prism('z', 5.1, 15.3, 1.5, -20.9, -20.3, "headlight", 14));
        return m;
    }

    static List<Mesh> taillights() {
        List<Mesh> m = new ArrayList<>();
        pair(m, box(2.0, 14.8, 20.3, 3.6, 16.3, 20.9, "red"));
        return m;
    }

    static List<Mesh> bars() {
        List<Mesh> m = new ArrayList<>();
        double y = BARS_Y, z = BARS_Z;
        m.add(pipe("darksteel", 0.45, 6, bent(1, 2, false, v(-GRIP_X - 1.9, y, z), v(-4.2, y, z), v(-2, y - 0.5, z - 0.8), v(2, y - 0.5, z - 0.8), v(4.2, y, z), v(GRIP_X + 1.9, y, z))));
        m.add(box(-1.3, y - 1.3, z - 1.7, 1.3, y + 0.3, z + 0.8, "darksteel"));
        pair(m, prism('x', y, z, 0.75, GRIP_X - 1.6, GRIP_X + 1.7, "rubber", 10));
        for (int i = 0; i < 3; i++) pair(m, prism('x', y, z, i == 0 ? 1.1 : 0.9, GRIP_X - 1.75 + i * 1.6, GRIP_X - 1.45 + i * 1.6, "rubber", 10));
        String mirror = "on the end of its bent stalk";
        // levers, in their clamps; mirrors on stalks; the instrument pod, turned up to the rider
        pair(m, box(4.1, y - 0.6, z - 1.1, 5, y + 0.7, z + 0.6, "plastic"));
        pair(m, pipe("alloy", 0.24, 6, v(4.3, y, z - 0.2), v(5.3, y - 0.1, z - 1.8), v(8.7, y - 0.2, z - 1.5)));
        pair(m, pipe("plastic", 0.24, 6, v(4.5, y - 0.6, z), v(4.9, y + 1.8, z - 0.5), v(8.6, y + 2.3, z - 0.65), v(8.6, y + 4.2, z - 0.65)));
        pair(m, loft("plastic", face(8.6, y + 3.7, z - 1, 1.2, 0.7), face(8.6, y + 3.7, z - 0.3, 1.6, 1.0)).free(mirror));
        pair(m, loft("mirror", face(8.6, y + 3.7, z - 0.4, 1.35, 0.8), face(8.6, y + 3.7, z - 0.2, 1.35, 0.8)).free(mirror));
        m.add(tilted(v(0, y + 0.9, z - 1.3), -0.75, 2.0, 1.2, 0.5, "plastic"));
        Mesh dial = tilted(v(0, y + 0.9 + 0.55 * Math.sin(0.75), z - 1.3 + 0.55 * Math.cos(0.75)), -0.75, 1.7, 0.95, 0.06, "dials");
        dial.uv(QuadBikeParts::whole);
        m.add(dial);
        return m;
    }

    /** An eight-cornered plate facing along z, about (x, y). */
    static double[][] face(double x, double y, double z, double hx, double hy) {
        double c = 0.5 * hy;
        return new double[][]{{x + hx, y - hy + c, z}, {x + hx, y + hy - c, z}, {x + hx - c, y + hy, z}, {x - hx + c, y + hy, z}, {x - hx, y + hy - c, z}, {x - hx, y - hy + c, z},
            {x - hx + c, y - hy, z}, {x + hx - c, y - hy, z}};
    }

    /** A four-cornered face shows its material's whole cell. */
    static float[] whole(Face f) {
        float[] uv = new float[2 * f.n];
        double x0 = 1e9, x1 = -1e9, y0 = 1e9, y1 = -1e9;
        for (int i = 0; i < f.n; i++) {
            x0 = Math.min(x0, f.xyz[3 * i]);
            x1 = Math.max(x1, f.xyz[3 * i]);
            y0 = Math.min(y0, f.xyz[3 * i + 1]);
            y1 = Math.max(y1, f.xyz[3 * i + 1]);
        }
        for (int i = 0; i < f.n; i++) {
            uv[2 * i] = x1 - x0 < 1e-6 ? 0 : (float) ((f.xyz[3 * i] - x0) / (x1 - x0));
            uv[2 * i + 1] = y1 - y0 < 1e-6 ? 0 : (float) ((f.xyz[3 * i + 1] - y0) / (y1 - y0));
        }
        return uv;
    }

    // ---- EA's modules

    /** The floodlight: two work lamps in a finned case on a mast on the front rack. */
    static List<Mesh> lightMast() {
        List<Mesh> m = new ArrayList<>();
        m.add(box(5.2, 19.4, -14.8, 8.8, 20.5, -12.8, "darksteel"));
        m.add(rod(v(7, 20.3, -13.8), v(7, 24.2, -13.8), 0.45, "alloy", 8));
        m.add(loft("plastic", face(7, 24.6, -15.4, 3.2, 1.8), face(7, 24.6, -13.6, 3.2, 1.8), face(7, 24.6, -12.8, 2.5, 1.3)));
        for (int i = -2; i <= 2; i++) m.add(box(6.9 + i * 0.9, 23.5, -13, 7.1 + i * 0.9, 25.7, -12.1, "alloy"));
        for (double x : new double[]{5.5, 8.5}) m.add(tube('z', x, 24.6, 1.05, 1.35, -15.9, -15.2, "alloy", 12));
        return m;
    }

    static List<Mesh> lightGlass() {
        List<Mesh> m = new ArrayList<>();
        for (double x : new double[]{5.5, 8.5}) m.add(prism('z', x, 24.6, 1.1, -15.7, -15.1, "headlight", 12));
        return m;
    }

    /** The crafting table folded against the cargo box's right side: its top outward with the grid on it, the legs under the edge. */
    static List<Mesh> table() {
        List<Mesh> m = new ArrayList<>();
        m.add(box(10.1, 19.8, 14.4, 11.2, 25.8, 21.2, "wood"));
        for (double y : new double[]{19.7, 25.2}) m.add(box(10.2, y, 14.3, 11.45, y + 0.7, 21.3, "darksteel"));
        for (double z : new double[]{14.3, 20.6}) m.add(box(10.2, 20.3, z, 11.4, 25.3, z + 0.7, "darksteel"));
        for (double t : new double[]{1.6, 3.3}) {
            m.add(box(10.3, 20.3, 14.95 + t + 0.2, 11.3, 25.3, 15.2 + t + 0.2, "darksteel"));
            m.add(box(10.3, 20.2 + t, 14.9, 11.27, 20.45 + t, 20.7, "darksteel"));
        }
        return m;
    }

    static List<Mesh> rearSeatPost() {
        List<Mesh> m = new ArrayList<>();
        m.add(box(-3.2, 17.3, 7, 3.2, 18.4, 12.2, "darksteel"));
        for (double z : new double[]{7.8, 11.4}) pair(m, rod(v(2.6, 18, z), v(2.6, 19.8, z), 0.5, "frame", 8));
        m.add(box(-3.4, 19, 6.8, 3.4, 19.5, 12.5, "darksteel"));
        pair(m, pipe("alloy", 0.32, 6, bent(1, 3, false, v(3, 19.3, 8.4), v(5.2, 19.6, 8.6), v(5.2, 21.6, 10), v(5.2, 21.6, 12.2), v(3, 19.3, 12))));   // (grab rails)
        // footrests, out from the rear fenders
        pair(m, box(8.4, 16.2, 0.8, 12.4, 16.8, 5.4, "darksteel"));
        pair(m, box(9, 13.2, 3.9, 11.8, 16.5, 6.6, "darksteel"));
        for (double z : new double[]{1.4, 2.6, 3.8}) pair(m, box(8.7, 16.7, z, 12.1, 17.05, z + 0.4, "alloy"));
        for (double x : new double[]{-2, 2}) m.add(rod(v(x, 19.2, 12.2), v(x, 25, 12.9), 0.4, "alloy", 6));
        return m;
    }

    static List<Mesh> rearSeat() {
        List<Mesh> m = new ArrayList<>();
        m.add(loft("dyeseat", sec(6.2, 2.6, 3.2, 2.6, 19.6, 20, 20.5, 20.8), sec(7.2, 3.4, 4.2, 3.4, 19.3, 19.8, 20.6, 21.1), sec(11.4, 3.4, 4.3, 3.4, 19.3, 19.8, 20.6, 21.1), sec(12.6, 3.0, 3.8, 3.2, 19.5, 20, 21.0, 21.5)));
        m.add(loft("dyeseat", face(0, 24.4, 12.3, 3.2, 1.9), face(0, 24.4, 12.7, 3.7, 2.3), face(0, 24.4, 13.4, 3.5, 2.1)));
        return m;
    }

    // ---- put together

    /** Moved by half a block to the kit's corner origin, with its name for the checker. */
    static List<Mesh> placed(List<Mesh> ms, String body) {
        List<Mesh> out = new ArrayList<>();
        for (Mesh m : ms) {
            Mesh p = m.mapped(q -> {
                q[0] += 8;
                q[2] += 8;
            }, false);
            if (m.coax != null) {
                double[] c = m.coax.clone();
                int axis = (int) c[0];
                double[] off = {8, 0, 8};
                int[] o = axis == 0 ? new int[]{1, 2} : axis == 1 ? new int[]{0, 2} : new int[]{0, 1};
                c[1] += off[o[0]];
                c[2] += off[o[1]];
                c[5] += off[axis];
                c[6] += off[axis];
                p.coax = c;
            }
            if (m.uv != null) p.uv(m.uv);
            if (m.free != null) p.free(m.free);
            p.body = body;
            out.add(p);
        }
        return out;
    }

    /** From about its hub to the front right corner. */
    static List<Mesh> onHub(List<Mesh> ms) {
        List<Mesh> out = new ArrayList<>();
        for (Mesh m : ms) {
            Mesh w = m.mapped(p -> {
                p[0] += WHEEL_X;
                p[1] += R;
                p[2] -= AXLE_Z;
            }, false);
            if (m.coax != null) w.coax = new double[]{0, R, -AXLE_Z, m.coax[3], m.coax[4], m.coax[5] + WHEEL_X, m.coax[6] + WHEEL_X};
            out.add(w);
        }
        return out;
    }

    static List<NodeModel> models() {
        NodeModel n = new NodeModel("quadbike", "dye");
        List<Mesh> fine = new ArrayList<>(), chassis = chassis(fine);
        chassis.addAll(flares());
        n.part("chassis", placed(chassis, "bike"));
        n.part("panels", placed(panels(), "bike"));
        n.part("fenders", placed(fenders(), "bike"));
        n.part("saddle", placed(saddle(), "bike"));
        n.part("trunk", placed(trunk(), "bike"));
        n.part("lamps", placed(lamps(), "bike"));
        n.part("taillights", placed(taillights(), "bike"));
        n.part("details", placed(details(fine), "bike"));
        n.part("wheel", placed(onHub(wheel()), "wheel"));
        n.part("tread", placed(onHub(tread()), "wheel"));
        for (String p : new String[]{"wheel", "tread"}) n.origin(p, WHEEL_X + 8, R, 8 - AXLE_Z);
        n.part("bars", placed(bars(), "bars"));
        n.origin("bars", 8, BARS_Y, 8 + BARS_Z);
        n.part("light_mast", placed(lightMast(), "bike"));
        n.part("light_glass", placed(lightGlass(), "bike"));
        n.part("table", placed(table(), "bike"));
        n.part("rear_seat_post", placed(rearSeatPost(), "bike"));
        n.part("rear_seat", placed(rearSeat(), "bike"));
        n.outlineWithout(n.parts.keySet().toArray(new String[0]));   // (an entity: no block outline)
        return List.of(n);
    }
}
