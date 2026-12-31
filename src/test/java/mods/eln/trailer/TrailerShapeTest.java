package mods.eln.trailer;

import mods.eln.cad.models.Catalog;
import mods.eln.cad.models.NodeModel;
import net.minecraft.world.phys.Vec3;
import org.erisia.cad.Face;
import org.erisia.cad.Solid;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The trailer's model (cadmodels TrailerParts) against the numbers the game has of it (TrailerShape). */
class TrailerShapeTest {
    private static final NodeModel MODEL = Catalog.ofClass("TrailerParts").get(0);

    /** {lo x, y, z, hi x, y, z} of a part's solids, px about the deck's middle. */
    private static double[] bounds(Iterable<Solid> solids) {
        double[] b = {999, 999, 999, -999, -999, -999};
        for (Solid s : solids)
            for (Face f : s.faces())
                for (int i = 0; i < f.n; i++)
                    for (int k = 0; k < 3; k++) {
                        double v = f.xyz[3 * i + k] - (k == 1 ? 0 : 8);
                        b[k] = Math.min(b[k], v);
                        b[k + 3] = Math.max(b[k + 3], v);
                    }
        return b;
    }

    private static double[] bounds(String part) {
        return bounds(MODEL.parts.get(part).solids);
    }

    @Test
    void theGameKnowsWhereItsPartsAre() {
        assertArrayEquals(new double[]{TrailerShape.WHEEL_X + 8, TrailerShape.R, 8 - TrailerShape.AXLE_Z}, MODEL.origins.get("wheel"), 1e-5, "the front right wheel's hub");
        assertArrayEquals(new double[]{TrailerShape.LEG_X + 8, TrailerShape.LEG_Y, 8 + TrailerShape.LEG_Z}, MODEL.origins.get("leg"), 1e-5, "the front right leg's pivot");
        double[] leg = bounds("leg"), chassis = bounds("chassis");
        assertEquals(TrailerShape.LEG_Z - TrailerShape.LEG - TrailerShape.FOOT, leg[2], 0.1, "a leg's length");
        assertEquals(0, bounds("tread")[1], 0.1, "the tyres stand on the ground");
        assertTrue(TrailerShape.TOP - bounds("deck")[4] < 0.1 && bounds("deck")[4] <= TrailerShape.TOP, "the deck's top: " + bounds("deck")[4]);
        assertTrue(chassis[2] > -Trailer.FRONT * 16 && chassis[5] < Trailer.REAR * 16 && bounds("panels")[3] <= Trailer.HALF_WIDTH * 16, "all of it within its box");
        assertEquals(TrailerShape.HITCH_Z, chassis[2], 1.5, "the coupler is in front of all else");
        assertEquals(Towing.LENGTH, -TrailerShape.HITCH_Z / 16, 1e-6);
    }

    /** What hangs lowest between the wheels clears what the game lets stick up under it. */
    @Test
    void groundClearsTheFrame() {
        for (Solid s : MODEL.parts.get("chassis").solids) {
            double[] b = bounds(List.of(s));
            // (the axles and what they hang on are low, over the ground the wheels stand on)
            if (b[2] > -10 && b[5] < 10) continue;
            assertTrue(b[1] >= TrailerShape.CLEARANCE, s + " is at " + b[1]);
        }
    }

    /** A leg swung down as far as the ground is below stands on it. */
    @Test
    void aLegReachesTheGround() {
        for (float below = 0; below <= TrailerShape.LEG_REACH; below++) {
            double a = Math.toRadians(TrailerShape.swing(below)), foot = TrailerShape.LEG_Y - TrailerShape.LEG * Math.sin(a) - TrailerShape.FOOT;
            assertEquals(-below, foot, 0.01);
            assertTrue(a < Math.toRadians(80), "not past upright");
        }
    }

    private static int look(double x, double y, double z, double tx, double ty, double tz, float yaw, float pitch) {
        // the model's right and front in the world: facing yaw 0 (+z) its right is -x
        Vec3 from = turned(x, y, z, yaw, pitch), to = turned(tx, ty, tz, yaw, pitch);
        return TrailerShape.pick(from, to.subtract(from).normalize(), yaw, pitch).what();
    }

    private static Vec3 turned(double x, double y, double z, float yaw, float pitch) {
        double a = Math.toRadians(pitch), up = y - TrailerShape.R, ahead = -z;
        double u = up * Math.cos(a) - ahead * Math.sin(a) + TrailerShape.R, f = ahead * Math.cos(a) + up * Math.sin(a);
        double fx = Towing.dirX(yaw), fz = Towing.dirZ(yaw);
        return new Vec3((f * fx - x * fz) / 16, u / 16, (f * fz + x * fx) / 16);
    }

    @Test
    void aLookFindsThePartItIsOn() {
        for (float[] stands : new float[][]{{0, 0}, {-90, 0}, {33, 8}, {200, -15}}) {
            float yaw = stands[0], pitch = stands[1];
            assertEquals(TrailerShape.HITCH, look(20, 40, -52, 0, 12, -52, yaw, pitch), "the drawbar");
            assertEquals(TrailerShape.BOARD, look(0, 24, 10, 12, 24, -34, yaw, pitch), "the headboard, from the deck");
            assertEquals(TrailerShape.SKIRTS, look(60, 30, -24, 24, 11, -24, yaw, pitch), "the right skirt");
            assertEquals(TrailerShape.SKIRTS, look(-60, 30, 24, -24, 11, 24, yaw, pitch), "the left one, behind");
            assertEquals(TrailerShape.BODY, look(60, 30, 0, 24, 5, 0, yaw, pitch), "a wheel");
            assertEquals(-1, look(60, 30, 0, 0, 80, 0, yaw, pitch), "the sky");
        }
    }

    /** Every dyed part is in a box of its own group. */
    @Test
    void whatIsDyedIsClicked() {
        for (String part : List.of("panels", "board"))
            for (Solid s : MODEL.parts.get(part).solids) {
                double[] b = bounds(List.of(s));
                double[] mid = {(b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2};
                assertTrue(String.valueOf(s.material).startsWith("dye"), s + "");
                boolean in = TrailerShape.BOXES.stream().anyMatch(x -> x[0] == TrailerShape.group(part) && mid[0] >= x[1] && mid[1] >= x[2] && mid[2] >= x[3] && mid[0] <= x[4] && mid[1] <= x[5] && mid[2] <= x[6]);
                if (part.equals("panels") && Math.abs(mid[2]) < 1) continue;   // (the strip over the wheels goes with them)
                assertTrue(in, part + " " + s + " " + java.util.Arrays.toString(mid));
            }
    }
}
