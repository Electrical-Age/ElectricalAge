package mods.eln.cad.models;

import org.erisia.cad.Model;

import java.util.List;

import static mods.eln.cad.models.Mc.box;
import static mods.eln.cad.models.Mc.prism;
import static mods.eln.cad.models.Mc.tube;

/**
 * The Tank Minecart's tank and the Tank Loading Station (mods.eln.oil.TankCart, TankStationBlock; Baughn 2026-11-25, todo
 * #611), block models.
 * <ul>
 * <li>tank_cart_load_iron, tank_cart_load_alloy: a horizontal tank along x on two saddles, with dished ends, two bands
 * and a manway on top; the iron tank's dark shell and cast bands, the alloy's steel and its paint. Vanilla's minecart
 * renderer draws it as the cart's display block, as it draws a chest minecart's chest.</li>
 * <li>tank_loading_station, tank_loading_station_on: along north-south (z), a plate under two rails, a riser with a
 * flange on each side across the track (4 px up, centred: TankStationEntity's ports, a tank's low side port), and on
 * the east side a post with a hose arm over the track and its signal lamp: red while the station holds the cart, green
 * while it is powered and lets it go.</li>
 * <li>iron_pressure_tank_car, alloy_pressure_tank_car (mods.eln.compat.trainmod; Baughn 2026-12-07): a trainmod railcar's
 * body, item models trainmod draws as placed (car-local: x across centred on 8, y up from the rail at 8, z along centred
 * on 8; the car is 3 blocks long, z -12..28 of its -16..32). The Tank Minecart's tank in two sections along z (its
 * shell, dished ends, bands and a manway each, a pipe over the middle joining the manways) on saddles, on a deck in two
 * halves over a centre sill and two bogies. The middle (z 5..11) is clear but for the sill under the deck height and
 * the pipe on top: a Tank Loading Station's post and hose arm come up there when the car stands on it. The ends keep
 * clear of trainmod's couplers (z beyond -12 and 28) and its handbrake wheel (at the rear end, beside the tank's end).</li>
 * </ul>
 */
public final class TankCartParts {
    private TankCartParts() {
    }

    static Model load(String shell, String band) {
        Model m = new Model();
        m.add(prism('x', 8, 8, 6, 1, 15, shell, 16, Double.NaN, false, false, Double.NaN));        // the shell
        m.add(prism('x', 8, 8, 4.5, 0, 1, shell, 16, 6, true, false, Double.NaN));                 // its dished ends
        m.add(prism('x', 8, 8, 6, 15, 16, shell, 16, 4.5, false, true, Double.NaN));
        for (double x : new double[]{4.2, 11.2}) m.add(tube('x', 8, 8, 5.9, 6.4, x, x + 0.6, band, 16, Double.NaN, false));
        m.add(prism('y', 8, 8, 1.6, 13.6, 15, "steel", 12));                                      // the manway
        m.add(box(3, 0, 3, 5, 3, 13, "darksteel"));                                               // the saddles
        m.add(box(11, 0, 3, 13, 3, 13, "darksteel"));
        return m;
    }

    static Model station(boolean on) {
        Model m = new Model();
        m.add(box(0.5, 0, 0.5, 15.5, 1, 15.5, "darksteel"));                                      // the plate
        m.add(box(2.25, 1, 0, 3.5, 2, 16, "steel"));                                              // the rails
        m.add(box(12.5, 1, 0, 13.75, 2, 16, "steel"));
        m.add(box(0.75, 1, 5, 2.25, 7, 11, "darksteel"));                                         // the risers under the flanges
        m.add(box(13.75, 1, 5, 15.25, 7, 11, "darksteel"));
        m.add(prism('x', 4, 8, 2.5, 0, 0.75, "steel", 12));                                       // the flanges
        m.add(prism('x', 4, 8, 2.5, 15.25, 16, "steel", 12));
        m.add(box(14.1, 7, 7.3, 14.9, 15, 8.7, "steel"));                                         // the hose arm's post
        m.add(box(7.4, 15, 7.3, 14.9, 16, 8.7, "steel"));                                         // its arm over the track
        m.add(prism('y', 8, 8, 0.6, 13.6, 15, "rubber", 8));                                      // the hose's end
        m.add(box(14.9, 10, 7.5, 15.4, 11.5, 8.5, on ? "paint_green" : "red"));                   // the signal lamp
        return m;
    }

    /** The pressure tank car's tank: its centre line's height (px; 0.9 blocks above the rail) and radius (0.4 blocks). */
    static final double CAR_TANK_Y = 22.4, CAR_TANK_R = 6.4;

    /** A pressure tank car's body (see the class comment). */
    static Model car(String shell, String band) {
        Model m = new Model();
        double y = CAR_TANK_Y, r = CAR_TANK_R;
        for (int side = 0; side < 2; side++) {
            // (each half as the +z one, mirrored about z = 8 for the other)
            boolean minus = side == 1;
            java.util.function.DoubleUnaryOperator z = v -> minus ? 16 - v : v;
            double z0 = Math.min(z.applyAsDouble(12), z.applyAsDouble(27.2)), z1 = Math.max(z.applyAsDouble(12), z.applyAsDouble(27.2));
            double in0 = minus ? z1 - 0.8 : z0, out0 = minus ? z0 : z1 - 0.8;   // (the inner and outer dished ends' near faces)
            m.add(prism('z', 8, y, r, z0 + 0.8, z1 - 0.8, shell, 16, Double.NaN, false, false, Double.NaN));                // the shell
            // its dished ends: from 4.8 at the end out to the shell's radius
            if (minus) {
                m.add(prism('z', 8, y, r, in0, in0 + 0.8, shell, 16, 4.8, false, true, Double.NaN));
                m.add(prism('z', 8, y, 4.8, out0, out0 + 0.8, shell, 16, r, true, false, Double.NaN));
            } else {
                m.add(prism('z', 8, y, 4.8, in0, in0 + 0.8, shell, 16, r, true, false, Double.NaN));
                m.add(prism('z', 8, y, r, out0, out0 + 0.8, shell, 16, 4.8, false, true, Double.NaN));
            }
            for (double b : new double[]{17, 23.1}) {                                                                // two bands
                double a = z.applyAsDouble(b), c = z.applyAsDouble(b + 0.6);
                m.add(tube('z', 8, y, r - 0.1, r + 0.4, Math.min(a, c), Math.max(a, c), band, 16, Double.NaN, false));
            }
            m.add(prism('y', 8, z.applyAsDouble(14.6), 1.6, y + r - 0.4, y + r + 1.4, "steel", 12));                    // the manway
            for (double s0 : new double[]{14, 24}) {                                                                    // two saddles
                double a = z.applyAsDouble(s0), c = z.applyAsDouble(s0 + 1.5);
                m.add(box(3, 15.6, Math.min(a, c), 13, 18.8, Math.max(a, c), "darksteel"));
            }
            double d0 = z.applyAsDouble(11), d1 = z.applyAsDouble(28);
            m.add(box(0.8, 14.72, Math.min(d0, d1), 15.2, 16, Math.max(d0, d1), "darksteel"));                          // the deck's half
            double l0 = z.applyAsDouble(10.5), l1 = z.applyAsDouble(27.5);
            m.add(box(6, 12.8, Math.min(l0, l1), 10, 15, Math.max(l0, l1), "darksteel"));                                // the centre sill's half
            double g0 = z.applyAsDouble(18.4), g1 = z.applyAsDouble(27);
            m.add(box(3, 8.8, Math.min(g0, g1), 13, 12.6, Math.max(g0, g1), "darksteel"));                               // a bogie
            double o0 = z.applyAsDouble(21), o1 = z.applyAsDouble(24.4);
            m.add(box(5.5, 12.2, Math.min(o0, o1), 10.5, 13.4, Math.max(o0, o1), "darksteel"));                          // its bolster, under the sill
            for (double wz : new double[]{20.8, 25.6})                                                                  // its wheels
                for (double[] wx : new double[][]{{1.6, 3.2}, {12.8, 14.4}})
                    m.add(prism('x', 10, z.applyAsDouble(wz), 2, wx[0], wx[1], "castiron", 12));
        }
        m.add(box(7, 13, 5, 9, 14.6, 11, "darksteel"));                                                                // the coupling bar between the sill's halves
        m.add(prism('z', 8, y + r + 0.9, 0.7, 16 - 14.6, 14.6, "steel", 8));                                           // the pipe joining the manways
        return m;
    }

    /** The cars' display transforms (src/main/resources: a 3-block car scaled down in a slot or a hand; none as placed). */
    static final String CAR_DISPLAY = "eln:item/pressure_tank_car_display";

    public static List<BlockModel> blocks() {
        return List.of(new BlockModel("tank_cart_load_iron", load("darksteel", "castiron"), "tankcart", "darksteel"),
            new BlockModel("tank_cart_load_alloy", load("steel", "paint_tankalloy"), "tankcart", "steel"),
            new BlockModel("tank_loading_station", station(false), "tankcart", "steel"),
            new BlockModel("tank_loading_station_on", station(true), "tankcart", "steel"),
            new BlockModel("iron_pressure_tank_car", car("darksteel", "castiron"), "tankcart", "darksteel", true, CAR_DISPLAY),
            new BlockModel("alloy_pressure_tank_car", car("steel", "paint_tankalloy"), "tankcart", "steel", true, CAR_DISPLAY));
    }
}
