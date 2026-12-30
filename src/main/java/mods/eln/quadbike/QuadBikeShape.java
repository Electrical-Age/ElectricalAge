package mods.eln.quadbike;

import org.erisia.cad.Box;
import org.erisia.cad.Model;
import org.erisia.cad.Part;
import org.erisia.cad.Solid;
import org.erisia.cad.UvMap;
import org.erisia.cad.entity.EntityLayout;

/**
 * The quad bike's solids (the checked model library, board #44), in px with y up from the ground, the front toward -z:
 * four fat wheels, a body with the engine showing under the saddle, a rack at the front and the cargo box on one at the
 * back, and the parts of EA's own modules (drawn only when installed: {@link #module}). Every part holds solids of one
 * dye group (QuadBikeModel draws one group at a time): body, fenders, seats, cargo box, or unpainted.
 */
public final class QuadBikeShape {
    private QuadBikeShape() {
    }

    /** The entity model's ground (y down, px), as the bike's. */
    public static final float GROUND = 24;

    /** Texture regions (u, v) and sizes; PAINT, FENDER, SEAT and TRUNK are neutral, tinted per dye group. */
    public static final int[] PAINT = {0, 0}, FENDER = {34, 0}, SEAT = {70, 0}, LAMP = {98, 0}, TIRE = {98, 5}, TRUNK = {0, 15}, METAL = {42, 15},
        ENGINE = {86, 15}, BLACK = {0, 28}, WOOD = {34, 28};
    public static final int[][] REGIONS = {PAINT, FENDER, SEAT, LAMP, TIRE, TRUNK, METAL, ENGINE, BLACK, WOOD};
    public static final int[][] REGION_SIZE = {{34, 15}, {36, 12}, {28, 10}, {12, 4}, {20, 8}, {42, 13}, {44, 13}, {32, 13}, {34, 14}, {14, 12}};
    public static final String[] REGION_NAME = {"paint", "fender", "seat", "lamp", "tire", "trunk", "metal", "engine", "black", "wood"};
    public static final int TEX_W = 128, TEX_H = 64;

    /** The wheels: their radius (with the knobs: QuadBike.WHEEL_RADIUS), the hubs' distance from the middle, fore and aft and to the side. */
    public static final float R = QuadBike.WHEEL_RADIUS * 16, AXLE_Z = 9.5f, WHEEL_X = 8;
    /** The furthest the front wheels steer (degrees) before their tyres meet the body. */
    public static final float STEER = 25;
    /** The saddle's top, and the second seat's (px): where the riders sit. */
    public static final float SADDLE_TOP = 14, REAR_SEAT_TOP = 19;
    /** The handlebars' pivot, and a grip's middle to the side of it. */
    public static final float BARS_Y = 19, BARS_Z = -4.2f, GRIP_X = 6;

    static final UvMap UV = EntityLayout.uv(TEX_W, TEX_H);

    static final class Build {
        final Model m = new Model();

        Part part(String name, Part parent, float x, float y, float z, float rx, float ry, float rz) {
            return m.part(name, parent, x, y, z, rx, ry, rz);
        }

        Part part(String name) {
            return part(name, null, 0, 0, 0, 0, 0, 0);
        }

        /** A box from (x0, y0, z0) to (x1, y1, z1), y up, in part p. */
        Solid box(Part p, int[] region, float x0, float y0, float z0, float x1, float y1, float z1) {
            Box b = m.add(new Box(x0, y0, z0, x1, y1, z1));
            b.in(p).tex(region[0], region[1]).material(region).named(p.name).uv(UV);
            return b;
        }

        /** The same on both sides, x given on the right (positive). */
        void pair(Part p, int[] region, float x0, float y0, float z0, float x1, float y1, float z1) {
            box(p, region, x0, y0, z0, x1, y1, z1);
            box(p, region, -x1, y0, z0, -x0, y1, z1);
        }

        /** A fat off-road wheel: an octagon of tyre with knobs on its tread, a hub and spokes; it turns about its hub. */
        void wheel(String name, float x, float z) {
            Part w = part(name, null, x, R, z, 0, 0, 0).moving();
            float r = R - 0.4f, seg = 2 * r * (float) Math.tan(Math.PI / 8) + 0.2f, half = 2;
            for (int i = 0; i < 8; i++) {
                float in = i % 2 == 0 ? 0 : 0.2f;   // (every other segment narrower: their sides would lie in one plane at the joints)
                box(part(name + "_rim" + i, w, 0, 0, 0, (float) (i * Math.PI / 4), 0, 0), TIRE, -half + in, -r, -seg / 2, half - in, -r + 2.4f, seg / 2);
            }
            for (int i = 0; i < 16; i++) {
                float a = i % 2 == 0 ? -half + 0.1f : 0.2f;
                box(part(name + "_knob" + i, w, 0, 0, 0, (float) (i * Math.PI / 8), 0, 0), TIRE, a, -r - 0.4f, -0.6f, a + 1.7f, -r + 0.3f, 0.6f);
            }
            for (int i = 0; i < 4; i++)
                box(part(name + "_spoke" + i, w, 0, 0, 0, (float) (i * Math.PI / 4), 0, 0), METAL, -0.6f + i * 0.1f, -r + 1, -0.5f, 0.6f - i * 0.1f, r - 1, 0.5f);
            box(part(name + "_hub", w, 0, 0, 0, 0, 0, 0), METAL, -1.3f, -1.2f, -1.2f, 1.3f, 1.2f, 1.2f);
        }
    }

    public static Model model() {
        Build b = new Build();
        for (int f = 0; f < 2; f++)
            for (int s = -1; s <= 1; s += 2) b.wheel((f == 0 ? "front" : "rear") + (s < 0 ? "_l" : "_r"), s * WHEEL_X, f == 0 ? -AXLE_Z : AXLE_Z);

        // unpainted: the chassis with its footwells and axles, the engine under the saddle, exhaust, bumper, racks, headlights
        Part body = b.part("chassis");
        b.box(body, BLACK, -3, 5, -10.5f, 3, 8.2f, 0.2f);
        b.box(body, BLACK, -2.9f, 5.1f, -0.2f, 2.9f, 8.1f, 10.5f);
        b.pair(body, BLACK, 2, 5.4f, -3.3f, 9, 6.2f, 3.4f);
        for (float z : new float[]{-AXLE_Z, AXLE_Z}) b.box(body, METAL, -7, R - 0.6f, z - 0.6f, 7, R + 0.6f, z + 0.6f);
        b.box(body, ENGINE, -4, 6.5f, -3, 4, 11, 4);
        b.box(body, METAL, 3.1f, 8.4f, 2.5f, 4.5f, 9.8f, 13.4f);
        b.box(body, BLACK, -3.5f, 6, -14.4f, 3.5f, 7.2f, -13.4f);
        b.pair(body, BLACK, 1.6f, 6.1f, -13.6f, 2.6f, 7.1f, -10);
        b.box(body, METAL, -6, 13.8f, -13, 6, 14.4f, -7);
        for (float z : new float[]{-11.5f, -8.5f}) b.box(body, METAL, -2.5f, 12.5f, z, 2.5f, 14.1f, z + 1);
        b.box(body, METAL, -7.4f, 13.4f, 10.4f, 7.4f, 14.1f, 16.4f);
        for (float z : new float[]{10.8f, 12}) b.box(body, METAL, -2.4f, 12.6f, z, 2.4f, 13.8f, z + 0.8f);
        b.box(body, METAL, -2, 13, -5.2f, 2, 13.9f, -3.2f);
        b.box(b.part("stem", null, 0, 13.4f, BARS_Z, 0, 0, 0), METAL, -0.8f, 0, -0.8f, 0.8f, BARS_Y - 13.4f + 0.3f, 0.8f);
        // body panels (dyed: group 0): the nose, the tank in front of the saddle, the tail
        Part panels = b.part("panels");
        b.box(panels, PAINT, -3.5f, 8, -12, 3.5f, 13.2f, -5);
        b.box(panels, PAINT, -3.2f, 8.1f, -5.4f, 3.2f, 13.6f, -1.2f);
        b.box(panels, PAINT, -3.4f, 8, 4, 3.4f, 13.1f, 13);
        // the four fenders, their inner ends in the panels (group 1)
        Part fenders = b.part("fenders");
        b.pair(fenders, FENDER, 3, 11.6f, -14, 10.3f, 12.6f, -4.6f);
        b.pair(fenders, FENDER, 3, 11.7f, 4.6f, 10.3f, 12.7f, 14);
        // the saddle (group 2), and the cargo box with its lid (group 3)
        b.box(b.part("saddle"), SEAT, -2.8f, 11, -1.6f, 2.8f, SADDLE_TOP, 5.4f);
        Part trunk = b.part("trunk");
        b.box(trunk, TRUNK, -7, 13.9f, 10.8f, 7, 19, 16.2f);
        b.box(trunk, TRUNK, -7.2f, 18.6f, 10.6f, 7.2f, 20, 16.4f);
        // the headlights in the nose (their own part: they light up), and the handlebars, which steer with the front wheels
        b.pair(b.part("lamps"), LAMP, 1, 9.6f, -12.5f, 3, 11.4f, -11.6f);
        Part bars = b.part("bars", null, 0, BARS_Y, BARS_Z, 0, 0, 0).moving();
        b.box(bars, METAL, -5, -0.5f, -0.5f, 5, 0.5f, 0.5f);
        b.pair(bars, BLACK, GRIP_X - 1.4f, -0.7f, -0.7f, GRIP_X + 1.4f, 0.7f, 0.7f);
        b.box(bars, BLACK, -1.2f, -0.3f, -1.6f, 1.2f, 1.1f, 0.9f);

        // EA's modules. The floodlight: a mast on the front rack, its head turned forward
        Part mast = b.part("light_mast");
        b.box(mast, METAL, 4, 13.9f, -9.5f, 5, 18.5f, -8.5f);
        b.box(mast, BLACK, 2.4f, 17.5f, -10, 6.6f, 20.7f, -8);
        b.box(b.part("light_glass"), LAMP, 2.8f, 17.9f, -10.4f, 6.2f, 20.3f, -9.7f);
        // the crafting table, folded against the cargo box's side
        b.box(b.part("table"), WOOD, 6.8f, 13.9f, 11.2f, 8, 19.6f, 15.8f);
        // the second seat, on a post on the tail in front of the cargo box: high enough to look over the driver
        b.box(b.part("rear_seat"), SEAT, -2.7f, 17, 5.6f, 2.7f, REAR_SEAT_TOP, 10.4f);
        b.box(b.part("rear_seat_post"), METAL, -1.8f, 12.9f, 6.6f, 1.8f, 17.3f, 9.4f);
        return b.m;
    }

    /** The module place whose installed module a part belongs to, or null: drawn always. */
    public static VehicleModule.Place module(String part) {
        if (part.startsWith("light_")) return VehicleModule.Place.LIGHT;
        if (part.equals("table")) return VehicleModule.Place.CRAFTING;
        if (part.startsWith("rear_seat")) return VehicleModule.Place.SEAT;
        return null;
    }

    /** The dye group a part's solids are in (the part's name): 0 body, 1 fenders, 2 seats, 3 cargo box, -1 unpainted. */
    public static int group(String part) {
        return switch (part) {
            case "panels" -> 0;
            case "fenders" -> 1;
            case "saddle", "rear_seat" -> 2;
            case "trunk" -> 3;
            default -> -1;
        };
    }

    /** Margin round each dyed part for picking (blocks), as the bike's. */
    static final double PICK_MARGIN = 0.03;

    /** The dyed solids as PaintPick's boxes (blocks; none of them is turned), by the module place they belong to (null: always there). */
    private static final java.util.Map<VehicleModule.Place, java.util.List<double[]>> PICK = pickBoxes();

    private static java.util.Map<VehicleModule.Place, java.util.List<double[]>> pickBoxes() {
        java.util.Map<VehicleModule.Place, java.util.List<double[]>> out = new java.util.HashMap<>();
        for (Solid s : model().solids) {
            int g = group(s.part.name);
            if (g < 0 || !(s instanceof Box b)) continue;
            double[] p = {g, 0, 0, 0, 0, 0, 0};
            for (int i = 0; i < 3; i++) {
                p[1 + i] = b.lo[i] / 16 - PICK_MARGIN;
                p[4 + i] = b.hi[i] / 16 + PICK_MARGIN;
            }
            out.computeIfAbsent(module(s.part.name), k -> new java.util.ArrayList<>()).add(p);
        }
        return out;
    }

    /** The dye group a look ray meets first (o, r: in the bike's frame, blocks, x, y, z as here; r a unit vector), or -1; installed: which modules are on it. */
    public static int pick(double[] o, double[] r, java.util.function.Predicate<VehicleModule.Place> installed) {
        java.util.List<double[]> boxes = new java.util.ArrayList<>();
        PICK.forEach((place, b) -> {
            if (place == null || installed.test(place)) boxes.addAll(b);
        });
        return mods.eln.vehicle.PaintPick.first(o, r, boxes);
    }
}
