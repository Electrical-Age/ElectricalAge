package mods.eln.quadbike;

/**
 * What the game knows of the quad bike's model (mods.eln.cad.models.QuadBikeParts in src/cadmodels makes it, model quadbike;
 * QuadBikeShapeTest holds the two together), in px with y up from the ground, x to the right, the front toward -z: where it
 * turns, where its riders sit and hold on, which parts belong to a dye group or a module, and where a dye lands.
 */
public final class QuadBikeShape {
    private QuadBikeShape() {
    }

    /** The wheels: their radius (with the lugs: QuadBike.WHEEL_RADIUS), the hubs' distance from the middle, fore and aft and to the side. */
    public static final float R = QuadBike.WHEEL_RADIUS * 16, AXLE_Z = 13.2f, WHEEL_X = 11.5f;
    /** The furthest the front wheels steer (degrees) before their tyres meet the body. */
    public static final float STEER = 25;
    /** The saddle's top, and the second seat's (px): where the riders sit. */
    public static final float SADDLE_TOP = 15.8f, REAR_SEAT_TOP = 21.1f;
    /** The handlebars' pivot, and a grip's middle to the side of it. */
    public static final float BARS_Y = 20.8f, BARS_Z = -4.2f, GRIP_X = 7;

    /** The parts that turn, drawn on their own. */
    public static final java.util.Set<String> TURNING = java.util.Set.of("wheel", "tread", "bars");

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

    /**
     * The dyed parts as boxes for PaintPick: {group, x0, y0, z0, x1, y1, z1}, px, by the module place they belong to (null:
     * always there). A little round them, as the bike's.
     */
    static final java.util.Map<VehicleModule.Place, java.util.List<double[]>> PICK = pickBoxes();

    private static java.util.Map<VehicleModule.Place, java.util.List<double[]>> pickBoxes() {
        java.util.List<double[]> bike = new java.util.ArrayList<>(java.util.List.of(
            // the nose, the tank, the tail
            new double[]{0, -5.2, 10.8, -20.6, 5.2, 18.3, -14}, new double[]{0, -5.2, 10.8, -14, 5.2, 19.4, -4}, new double[]{0, -4.6, 11.8, -4, 4.6, 18.4, 1},
            new double[]{0, -5.1, 11.5, 5.5, 5.1, 17, 7.2}, new double[]{0, -5.1, 11.5, 7.2, 5.1, 18.3, 20.2},
            // the saddle, the cargo box with its lid
            new double[]{2, -4.6, 13.1, -1, 4.6, 16.2, 5}, new double[]{2, -4.6, 13.1, 5, 4.6, 17.6, 7},
            new double[]{3, -10.5, 19.1, 13.5, 10.5, 26, 22.1}, new double[]{3, -10.9, 26, 13.2, 10.9, 28.7, 22.4}));
        // the fenders: an arch round each hub, in steps (9 to 10.65 px out, from 52 degrees before the top to 92 behind it)
        for (int end = -1; end <= 1; end += 2)
            for (int i = 0; i < 12; i++) {
                double a = Math.toRadians(-52 + 12 * i), b = Math.toRadians(-52 + 12 * (i + 1));
                double top = a <= 0 && b >= 0 ? 10.7 : 10.7 * Math.max(Math.cos(a), Math.cos(b)), floor = 8.9 * Math.min(Math.cos(a), Math.cos(b));
                double z0 = Math.min(8.9 * Math.sin(a), 10.7 * Math.sin(a)), z1 = Math.max(8.9 * Math.sin(b), 10.7 * Math.sin(b));
                double from = end * AXLE_Z - end * (end < 0 ? z0 : z1), to = end * AXLE_Z - end * (end < 0 ? z1 : z0);
                for (int side = -1; side <= 1; side += 2)
                    bike.add(new double[]{1, side < 0 ? -14.3 : 3.8, R + floor, Math.min(from, to), side < 0 ? -3.8 : 14.3, R + top, Math.max(from, to)});
            }
        java.util.Map<VehicleModule.Place, java.util.List<double[]>> out = new java.util.HashMap<>();
        out.put(null, bike);
        out.put(VehicleModule.Place.SEAT, java.util.List.of(new double[]{2, -4.4, 19.2, 6.1, 4.4, 21.6, 12.7}, new double[]{2, -3.8, 22, 12.2, 3.8, 26.8, 13.5}));
        return out;
    }

    /** Where a lead to a point (from the bike's place) is plugged in: low on the cargo box, or on the fender in front, whichever is nearer, on the side towards it; from the bike's place too, the bike facing yaw. */
    public static net.minecraft.world.phys.Vec3 plug(net.minecraft.world.phys.Vec3 to, float yaw) {
        double a = Math.toRadians(yaw), fx = -Math.sin(a), fz = Math.cos(a);   // (forward; the left is (fz, -fx))
        double side = to.x * fz - to.z * fx >= 0 ? 1 : -1, mid = (17.8 - AXLE_Z) / 2 / 16;
        boolean ahead = to.x * fx + to.z * fz > -mid;
        double back = (ahead ? -AXLE_Z : 17.8) / 16, out = side * (ahead ? 9 : 10.6) / 16;
        return new net.minecraft.world.phys.Vec3(out * fz - back * fx, (ahead ? 18 : 20.6) / 16, -out * fx - back * fz);
    }

    /** The dye group a look ray meets first: from eye (off the bike's own place) along the unit vector look, both in the world, the bike facing yaw. */
    public static int pick(net.minecraft.world.phys.Vec3 eye, net.minecraft.world.phys.Vec3 look, float yaw, java.util.function.Predicate<VehicleModule.Place> installed) {
        double[] o = mods.eln.vehicle.PaintPick.inFrame(eye, yaw), r = mods.eln.vehicle.PaintPick.inFrame(look, yaw);
        for (int i = 0; i < 3; i += 2) {   // (from left and forward to right and back)
            o[i] = -o[i];
            r[i] = -r[i];
        }
        return pick(o, r, installed);
    }

    /** The dye group a look ray meets first (o, r: in the bike's frame, blocks, x, y, z as here; r a unit vector), or -1; installed: which modules are on it. */
    public static int pick(double[] o, double[] r, java.util.function.Predicate<VehicleModule.Place> installed) {
        java.util.List<double[]> boxes = new java.util.ArrayList<>();
        PICK.forEach((place, all) -> {
            if (place != null && !installed.test(place)) return;
            for (double[] b : all) boxes.add(new double[]{b[0], b[1] / 16, b[2] / 16, b[3] / 16, b[4] / 16, b[5] / 16, b[6] / 16});
        });
        return mods.eln.vehicle.PaintPick.first(o, r, boxes);
    }
}
