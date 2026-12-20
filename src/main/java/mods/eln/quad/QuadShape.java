package mods.eln.quad;

import org.erisia.cad.Box;
import org.erisia.cad.Model;
import org.erisia.cad.Part;
import org.erisia.cad.Solid;

/**
 * The quadcopter's solids (the checked model library, board #44), in px with y up from the bottom of its box (the
 * rider's feet), as it flies: the swing hanging taut. One part, "copter", holds the frame and everything on it; it
 * pivots at the hub, where the renderer tilts it, and drops by {@link #DROP} when the engine is off so the skids stand
 * on the ground. Under the hub a plate carries the engine and four legs to two skids, and a bar between the skids holds
 * the swing: two chains of two links each (moving parts: they hang plumb, and fold at the middle link when the frame
 * comes down) and the seat on their ends. Four arms (turned about y) carry a motor, a rotor and a guard ring each.
 * Every part holds solids of one dye group (QuadModel draws one group at a time): frame, guards, seat, or unpainted.
 */
public final class QuadShape {
    private QuadShape() {
    }

    /** The entity model's ground (y down, px), as the bike's. */
    public static final float GROUND = 24;

    /** Texture regions (u, v) and sizes; FRAME, GUARD and SEAT are neutral, tinted per dye group. */
    public static final int[] FRAME = {0, 0}, METAL = {0, 17}, TANK = {36, 17}, ENGINE = {0, 29}, SEAT = {24, 29}, BLACK = {24, 35},
        GUARD = {24, 38};
    public static final int[][] REGIONS = {FRAME, METAL, TANK, ENGINE, SEAT, BLACK, GUARD};
    public static final int[][] REGION_SIZE = {{60, 17}, {36, 12}, {24, 9}, {24, 12}, {34, 6}, {30, 3}, {18, 3}};
    public static final String[] REGION_NAME = {"frame", "metal", "tank", "engine", "seat", "black", "guard"};
    public static final int TEX_W = 64, TEX_H = 64;

    /** The hub's underside, from the box's bottom (px): the copter part's pivot. */
    public static final float HUB_Y = 40;
    /** Arms: from the hub's middle to the rotor (px); the guard ring's radius. */
    public static final float ARM = 16, RING = 7.5f;
    /** The swing bar, down from the hub (its middle); the chains' two links (px each); their x either side. */
    public static final float BAR = -10.5f, LINK = 10.75f, CHAIN_X = 5.5f;
    /** How far the frame comes down with the engine off (px): the skids' bottom on the ground. */
    public static final float DROP = HUB_Y - 11;
    /** The seat's top as it hangs (px from the box's bottom): where the rider sits. */
    public static final float SEAT_TOP = HUB_Y + BAR - 2 * LINK;

    static final org.erisia.cad.UvMap UV = org.erisia.cad.entity.EntityLayout.uv(TEX_W, TEX_H);

    static final class Build {
        final Model m = new Model();

        Part part(String name, Part parent, float x, float y, float z, float rx, float ry, float rz) {
            return m.part(name, parent, x, y, z, rx, ry, rz);
        }

        /** A box from (x0, y0, z0) to (x1, y1, z1), y up, in part p. */
        Solid box(Part p, int[] region, float x0, float y0, float z0, float x1, float y1, float z1) {
            Box b = m.add(new Box(x0, y0, z0, x1, y1, z1));
            b.in(p).tex(region[0], region[1]).material(region).named(p.name).uv(UV);
            return b;
        }
    }

    public static Model model() {
        Build b = new Build();
        Part copter = b.part("copter", null, 0, HUB_Y, 0, 0, 0, 0).moving();
        // the frame: hub, the plate under it, four legs, two skids (dyed: group frame)
        Part frame = b.part("frame", copter, 0, 0, 0, 0, 0, 0);
        b.box(frame, FRAME, -4, 0, -4, 4, 3, 4);
        b.box(frame, FRAME, -9, -1, -6, 9, 0, 6);
        for (float x : new float[]{-8, 8})
            for (float z : new float[]{-5, 5}) b.box(frame, FRAME, x - 0.75f, -10.5f, z - 0.75f, x + 0.75f, -0.5f, z + 0.75f);
        for (float x : new float[]{-8, 8}) b.box(frame, FRAME, x - 1, -11, -8, x + 1, -10, 8);
        // the engine under the plate, the tank on the hub, the swing bar between the skids (unpainted)
        Part body = b.part("body", copter, 0, 0, 0, 0, 0, 0);
        b.box(body, ENGINE, -3, -6, -3, 3, -0.5f, 3);
        b.box(body, TANK, -3, 2.5f, -2.5f, 3, 5.5f, 3.5f);
        // (0.1 px thinner than the skids it runs into: their tops and bottoms would lie in one plane)
        b.box(body, METAL, -7.5f, BAR - 0.4f, -0.4f, 7.5f, BAR + 0.4f, 0.4f);
        // four arms, each with a motor at its end, a rotor on the motor, and a guard ring round the rotor held by a strut
        for (int i = 0; i < 4; i++) {
            float ry = (float) Math.toRadians(45 + 90 * i);
            Part arm = b.part("arm" + i, copter, 0, 0, 0, 0, ry, 0);
            // (its ends 0.5-1 px into the hub and the motor: a joint holds when the overlap is shallower than the tube is wide)
            b.box(arm, FRAME, -0.8f, 0.7f, 4.3f, 0.8f, 2.3f, ARM - 1);
            Part motor = b.part("motor" + i, arm, 0, 0, 0, 0, 0, 0);
            b.box(motor, ENGINE, -1.5f, 0.2f, ARM - 1.5f, 1.5f, 4.1f, ARM + 1.5f);
            b.box(motor, METAL, -0.5f, 3.2f, ARM + 1, 0.5f, 4.3f, ARM + RING + 0.5f);
            Part rotor = b.part("rotor" + i, arm, 0, 4.2f, ARM, 0, 0, 0).moving();
            b.box(rotor, BLACK, -0.4f, -0.6f, -0.4f, 0.4f, 0.2f, 0.4f);
            b.box(rotor, BLACK, -6.5f, 0.2f, -0.75f, 6.5f, 0.6f, 0.75f);
            // (1.2 px longer than the octagon's side: neighbours overlap enough at their corners to hold together)
            float seg = 2 * RING * (float) Math.tan(Math.PI / 8) + 1.2f;
            for (int s = 0; s < 8; s++) {
                // (every other segment 0.1 px thinner: neighbours overlap at their joints, and their tops and bottoms
                // would lie in one plane there, as the bike's rims did)
                float in = s % 2 == 0 ? 0 : 0.1f;
                Part g = b.part("guard" + i + "_" + s, arm, 0, 4.3f, ARM, 0, (float) (s * Math.PI / 4), 0);
                b.box(g, GUARD, -seg / 2, -0.6f + in, RING, seg / 2, 0.6f - in, RING + 1);
            }
        }
        // the swing: two chains of two links from the bar, the seat on their ends
        Part seatEnd = null;
        for (float x : new float[]{-CHAIN_X, CHAIN_X}) {
            String side = x < 0 ? "_l" : "_r";
            Part up = b.part("chain" + side, copter, x, BAR, 0, 0, 0, 0).moving();
            b.box(up, METAL, -0.3f, -LINK, -0.3f, 0.3f, 0.3f, 0.3f);
            Part low = b.part("link" + side, up, 0, -LINK, 0, 0, 0, 0).moving();
            // (the lower link 0.05 px thinner than the upper: where they overlap their sides would lie in one plane)
            b.box(low, METAL, -0.25f, -LINK - 0.2f, -0.25f, 0.25f, 0.2f, 0.25f);
            if (x < 0) seatEnd = low;
        }
        Part seat = b.part("seat", seatEnd, CHAIN_X, -LINK, 0, 0, 0, 0);
        b.box(seat, SEAT, -6, -1, -2.5f, 6, 0, 2.5f);
        return b.m;
    }

    /**
     * How far the chains swing forward from plumb (radians) when the frame has risen this far (0 down, 1 up): none
     * while the seat hangs clear of the ground; as the frame comes down the seat rests on the ground and slides forward
     * on the taut chains (Baughn: the swing collapses when the engine is off).
     */
    public static double swing(double rise) {
        double bar = HUB_Y + BAR - (1 - rise) * DROP;
        // (the seat's top, where the chains end, is 1 px up when it lies on the ground)
        double c = (bar - 1) / (2 * LINK);
        // (the bar ends up half a pixel lower than the seat's top: the chains then point a little up)
        return c >= 1 ? 0 : Math.acos(Math.max(-1, c));
    }

    /**
     * The dyed parts' bounds for picking a group with a dye, as {group, x0, y0, z0, x1, y1, z1} (px, y up, the front
     * toward -z) with the frame risen this far: one box per solid (a turned solid's box round it), the seat where the
     * swing puts it.
     */
    public static double[][] pickBoxes(double rise) {
        java.util.List<double[]> out = new java.util.ArrayList<>();
        double drop = (1 - rise) * DROP, sw = swing(rise);
        for (Solid s : model().solids) {
            int g = group(s.part.name);
            if (g < 0 || !(s instanceof Box b)) continue;
            double[] lo = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE}, hi = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
            var w = s.part.world();
            for (int c = 0; c < 8; c++) {
                double[] p = {(c & 1) == 0 ? b.lo[0] : b.hi[0], (c & 2) == 0 ? b.lo[1] : b.hi[1], (c & 4) == 0 ? b.lo[2] : b.hi[2]};
                w.apply(p, 0);
                for (int i = 0; i < 3; i++) {
                    lo[i] = Math.min(lo[i], p[i]);
                    hi[i] = Math.max(hi[i], p[i]);
                }
            }
            // the frame and guards come down with the copter; the seat swings forward and up (its top where the chains end)
            double dy = -drop, dz = 0;
            if (g == 2) {
                dy = HUB_Y + BAR - drop - 2 * LINK * Math.cos(sw) - SEAT_TOP;
                dz = -2 * LINK * Math.sin(sw);
            }
            out.add(new double[]{g, lo[0], lo[1] + dy, lo[2] + dz, hi[0], hi[1] + dy, hi[2] + dz});
        }
        return out.toArray(new double[0][]);
    }

    /** Margin round each dyed part for picking (blocks), as the bike's. */
    static final double PICK_MARGIN = 0.03;

    /**
     * The dye group a look ray meets first (o, r: in the copter's frame, blocks, as x, y, z here; r a unit vector), within
     * a player's reach, or -1: against the dyed parts' boxes as they stand at this rise.
     */
    public static int pick(double[] o, double[] r, double rise) {
        int best = -1;
        double bestT = Double.MAX_VALUE, m = PICK_MARGIN;
        for (double[] b : pickBoxes(rise)) {
            double t = mods.eln.bike.BikeColors.hit(o, r, new double[]{b[1] / 16 - m, b[2] / 16 - m, b[3] / 16 - m},
                new double[]{b[4] / 16 + m, b[5] / 16 + m, b[6] / 16 + m});
            if (t >= 0 && t <= mods.eln.bike.BikeColors.REACH && t < bestT) {
                bestT = t;
                best = (int) b[0];
            }
        }
        return best;
    }

    /** The dye group a part's solids are in (the part's name): 0 frame, 1 guards, 2 seat, -1 unpainted. */
    public static int group(String part) {
        if (part.equals("frame") || part.startsWith("arm")) return 0;
        if (part.startsWith("guard")) return 1;
        if (part.equals("seat")) return 2;
        return -1;
    }
}
