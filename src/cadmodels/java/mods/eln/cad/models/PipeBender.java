package mods.eln.cad.models;

import org.erisia.cad.Frustum;
import org.erisia.cad.Mesh;
import org.erisia.cad.Solid;
import org.erisia.cad.Sweep;

import java.util.ArrayList;
import java.util.List;

import static mods.eln.cad.models.Mc.box;
import static mods.eln.cad.models.Mc.prism;
import static mods.eln.cad.models.Mc.tube;

/**
 * Pipe benders (Baughn 2026-12-06): a three-roll bender on a painted stand. Two grooved lower rolls and an upper roll on
 * a slide block, pressed down by a screw from the yoke on top of the cast housing, are cantilevered forward from it; a
 * short pipe lies on the lower rolls, under the upper one, and curves up out of them on both sides. Behind the housing a
 * gearbox and the motor (power on the back face, its terminal plate low there). Two models, alike but for the paint, as
 * the wire drawers: pipebender48 (green) and pipebender230 (blue). Drawn by PipeBenderRender through Obj3D. Front XN
 * (x = 0). The rolls are parts of their own that turn about x while it bends.
 */
public final class PipeBender {
    private PipeBender() {
    }

    /** The stand's top (px). */
    static final double TOP = 5.0;
    /** The rolls run from x = ROLL_X0 to ROLL_X1; the pipe lies in their grooves at PIPE_X. */
    static final double ROLL_X0 = 3.5, ROLL_X1 = 8.0, PIPE_X = 5.75, PIPE_R = 0.8;
    /** The lower rolls' axes (y, z each), their flanges' and grooves' radii. */
    static final double LOW_Y = 7.6, LOW_Z1 = 4.0, LOW_Z2 = 12.0, LOW_R = 2.1, LOW_GROOVE = 1.5;
    /** The upper roll's axis, its flanges' and groove's radii. */
    static final double UP_Y = 11.2, UP_Z = 8.0, UP_R = 1.7, UP_GROOVE = 1.1;
    /** Clearance between the pipe and the grooves. */
    static final double GAP = 0.2;

    static List<Solid> machine() {
        List<Solid> m = new ArrayList<>();
        // the stand: a dark plinth and the painted body, a control panel on its front
        m.add(box(0.5, 0, 0.5, 15.5, 1.0, 15.5, "darksteel"));
        m.add(box(1.0, 1.0, 1.0, 15.0, TOP, 15.0, "paint"));
        m.add(box(0.9, 1.8, 4.0, 1.0, 4.2, 12.0, "dials", "w").free("the control panel, a decal 0.1 px proud of the stand"));
        // the cast housing the rolls stand out of, the slide block of the upper roll in it, the yoke on top
        m.add(box(9.0, TOP - 0.2, 1.2, 11.0, 14.4, 14.8, "castiron"));
        m.add(box(8.8, UP_Y - 1.3, 6.3, 11.2, UP_Y + 1.3, 9.7, "steel"));
        m.add(box(8.6, 14.2, 1.0, 11.4, 15.2, 15.0, "castiron"));
        // the screw from the yoke down to the slide block, and its handwheel
        m.add(prism('y', 10.0, UP_Z, 0.35, UP_Y + 1.3, 15.4, "darksteel", 8));
        m.addAll(OilKit.handwheel(10.0, 15.5, UP_Z, 1.4, 'y', "darksteel"));
        // the gearbox behind the housing, the motor on its feet behind it
        m.add(box(10.8, TOP - 0.1, 2.5, 13.6, 12.0, 13.5, "castiron"));
        m.add(box(13.6, TOP - 0.1, 6.0, 14.9, 6.4, 10.0, "castiron"));
        m.add(prism('x', 8.5, 8.0, 2.6, 13.4, 15.4, "paint", 16));
        for (double x : new double[]{13.9, 14.5, 15.1}) m.add(tube('x', 8.5, 8.0, 2.5, 2.85, x - 0.12, x + 0.12, "darksteel", 16, Double.NaN, true));
        m.add(prism('x', 8.5, 8.0, 1.8, 15.4, 15.8, "darksteel", 16));
        // the pipe in the rolls: an arc on the lower rolls' grooves and under the upper one's, curving up at both ends
        double low = LOW_Y + LOW_GROOVE + GAP + PIPE_R, up = UP_Y - UP_GROOVE - GAP - PIPE_R;
        double d = LOW_Z2 - UP_Z, yc = (d * d + low * low - up * up) / (2 * (low - up)), r = yc - up;
        double[] zs = {0.4, 2.0, 4.0, 6.0, 8.0, 10.0, 12.0, 14.0, 15.6};
        double[] pts = new double[3 * zs.length];
        for (int i = 0; i < zs.length; i++) {
            pts[3 * i] = PIPE_X;
            pts[3 * i + 1] = yc - Math.sqrt(r * r - (zs[i] - UP_Z) * (zs[i] - UP_Z));
            pts[3 * i + 2] = zs[i];
        }
        for (Frustum f : Sweep.along(pts, PIPE_R, 0.3)) m.add(f.material("steel").free("the pipe being bent, held by the rolls"));
        // the terminal plate, low on the back face, recessed 0.1 px; its studs stand 0.1 px proud
        m.add(box(15.0, 1.0, 4.5, 15.9, 5.0, 11.5, "steel"));
        m.add(box(15.0, 5.0, 4.5, 15.9, 5.5, 11.5, "darksteel"));
        for (double z : new double[]{5.75, 8.0, 10.25}) m.add(box(15.5, 2.0, z - 0.5, 16.0, 3.0, z + 0.5, "copper"));
        return m;
    }

    /** A grooved roll about x through (y, z): two flanges, the groove between, its shaft into the housing, a bolt head
     *  on its face to show it turning. */
    static List<Mesh> roll(double y, double z, double r, double groove) {
        List<Mesh> m = new ArrayList<>();
        double g0 = PIPE_X - 1.25, g1 = PIPE_X + 1.25;
        m.add(prism('x', y, z, r, ROLL_X0, g0, "steel", 16));
        m.add(prism('x', y, z, groove, g0, g1, "darksteel", 16));
        m.add(prism('x', y, z, r, g1, ROLL_X1, "steel", 16));
        m.add(prism('x', y, z, 0.6, ROLL_X1, 9.6, "darksteel", 8));
        m.add(prism('x', y, z, 0.7, ROLL_X0 - 0.4, ROLL_X0, "darksteel", 8));
        m.add(box(ROLL_X0 - 0.3, y + r - 0.9, z - 0.35, ROLL_X0, y + r - 0.2, z + 0.35, "darksteel")
            .free("a bolt head on the roll's face, standing proud of it"));
        return m;
    }

    public static List<NodeModel> models() {
        List<NodeModel> out = new ArrayList<>();
        for (String[] v : new String[][]{{"pipebender48", "paint_green"}, {"pipebender230", "paint_blue"}}) {
            NodeModel n = new NodeModel(v[0], v[1]);
            n.part("main", machine());
            n.part("roll1", roll(LOW_Y, LOW_Z1, LOW_R, LOW_GROOVE));
            n.part("roll2", roll(LOW_Y, LOW_Z2, LOW_R, LOW_GROOVE));
            n.part("rolltop", roll(UP_Y, UP_Z, UP_R, UP_GROOVE));
            n.origin("roll1", PIPE_X, LOW_Y, LOW_Z1).origin("roll2", PIPE_X, LOW_Y, LOW_Z2).origin("rolltop", PIPE_X, UP_Y, UP_Z)
                .spin("roll1", 'x').spin("roll2", 'x').spin("rolltop", 'x');
            out.add(n);
        }
        return out;
    }
}
