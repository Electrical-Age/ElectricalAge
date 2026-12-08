package mods.eln.cad.models;

import org.erisia.cad.Mesh;

import java.util.ArrayList;
import java.util.List;

import static mods.eln.cad.models.Mc.box;
import static mods.eln.cad.models.Mc.prism;
import static mods.eln.cad.models.OilKit.boltRing;
import static mods.eln.cad.models.OilKit.dial;
import static mods.eln.cad.models.OilKit.handwheel;
import static mods.eln.cad.models.OilKit.terminalPlate;
import static mods.eln.cad.models.OilKit.turned;

/**
 * Oil pump (48V / 230V / 400V; models oilpump50v, oilpump200v, oilpump400v): an electric well-head pump (progressing-cavity style drive head) on top of the well casing.
 * Drawn by FrontDrawnRender -> OilPumpDescriptor.draw() (part main), after front.glRotateXnRef(). Connections
 * (OilPumpElement): electrical power on all four horizontal faces at the floor. The block below is the well casing, so
 * the wellhead stands at the bottom centre. Crude/water leaves through the fluid capability (pipes on any side): the
 * discharge line is decoration. Front XN (x = 0):
 * <ul>
 * <li>floor: skid with a floor terminal plate and junction box on every face; casing-head flange with bolts at the centre;</li>
 * <li>stack: tubing head, flanged flow tee (pressure gauge to the front, discharge line with gate valve and red
 * handwheel to z+), brass stuffing box, polished rod, drive-head frame and cast-iron gearbox;</li>
 * <li>drive: vertical finned motor at the back (x+) on a pedestal, tier paint band, terminal box with conduit, belt
 * guard in tier paint over gearbox and motor.</li>
 * </ul>
 * The 400V pump (4 kW, HV orange as the Steam Cracker and the HV converters) is the same machine built heavier (Baughn
 * 2026-12-07: "a heftier-looking 400V pump"): a thicker skid with a post on a bolted pad at each corner, a taller casing
 * flange with eight heavier bolts, a wellhead stack and discharge line a quarter thicker, stouter drive-head posts, a
 * bigger, taller, ribbed gearbox, a fatter five-finned motor on a wider pedestal with two porcelain HV bushings out of
 * its terminal box, and a wider belt guard.
 */
public final class OilPump {
    private OilPump() {
    }

    /**
     * fr: casing flange radius; mx/mr: motor axis x and radius; fins: motor fin heights; gb: gearbox x span; gtop: gearbox
     * top; hw: handwheel radius; skid: skid height; fh: casing flange height; nb/rb: its bolts' count and radius; post:
     * drive-head post thickness (z); gz: gearbox half depth (z); gr: belt guard radius over the gearbox (over the motor and
     * its straight run: 0.3 less); stack: the wellhead stack's and discharge line's girth (x the 230V's); ped: the motor
     * pedestal's (x the 230V's); heavy: the 400V's extras (corner posts on bolted pads, gearbox ribs, porcelain bushings).
     */
    record Tier(String name, String paint, double fr, double mx, double mr, double[] fins, double[] gb, double gtop, double hw,
                double skid, double fh, int nb, double rb, double post, double gz, double gr, double stack, double ped, boolean heavy) {
        /** The 48V and 230V pumps' frame: everything but the drive's size the same. */
        Tier(String name, String paint, double fr, double mx, double mr, double[] fins, double[] gb, double gtop, double hw) {
            this(name, paint, fr, mx, mr, fins, gb, gtop, hw, 0.75, 1.5, 6, 0.3, 0.5, 2.25, 2.0, 1.0, 1.0, false);
        }
    }

    static final List<Tier> TIERS = List.of(
        new Tier("50v", OilKit.PAINT_50V, 3.0, 12.75, 2.25, new double[]{6.0, 8.0, 10.0}, new double[]{5.75, 10.25}, 12.5, 1.1),
        new Tier("200v", OilKit.PAINT_200V, 3.4, 12.85, 2.6, new double[]{5.75, 7.25, 8.75, 10.25}, new double[]{5.6, 10.15}, 12.75, 1.3),
        new Tier("400v", "paint_orange", 4.0, 12.7, 2.9, new double[]{5.4, 7.0, 8.3, 9.6, 10.65}, new double[]{5.3, 9.95}, 13.4, 1.5,
            1.1, 2.1, 8, 0.38, 0.8, 2.75, 2.4, 1.25, 1.2, true));
    static final double C = 8.0;

    static List<Mesh> pump(Tier t) {
        List<Mesh> m = new ArrayList<>();
        // skid, four floor terminals with junction boxes
        double sk = t.skid;
        m.add(box(1.0, 0, 1.0, 15.0, sk, 15.0, "darksteel"));
        List<Mesh> jb = List.of(box(0.85, sk, 5.5, 2.0, 3.0, 10.5, "steel"), box(0.85, 3.0, 5.35, 2.15, 3.3, 10.65, "darksteel"));
        for (int k = 0; k < 4; k++) {
            m.addAll(turned(terminalPlate(), k));
            m.addAll(turned(jb, k));
        }
        // casing head flange (meets the well casing below), tubing head, flanged flow tee
        double fr = t.fr;
        double fh = t.fh;
        // (the checker: closed, its bottom lay in the skid's; it starts 0.1 px up, in the skid)
        m.add(prism('y', C, C, fr, 0.1, fh, "castiron", 12));
        m.addAll(boltRing('y', C, C, fr - 0.55 - (t.rb - 0.3), fh, fh + 0.35, t.nb, "brass", t.rb, 0));
        double st = t.stack;
        m.add(prism('y', C, C, 2.0 * st, fh, 3.5, "castiron", 10));
        m.add(prism('y', C, C, 2.6 * st, 3.5, 4.1, "steel", 12));
        m.addAll(boltRing('y', C, C, 2.25 * st, 4.1, 4.35, 6, "brass", 0.22, 0));
        m.add(prism('y', C, C, 1.4 * st, 4.1, 7.0, "steel", 8));
        m.add(prism('y', C, C, 1.8 * st, 7.0, 7.4, "steel", 10));
        // discharge line to z+: pipe, gate valve with bonnet and handwheel, flange at the face (vt: the valve body's half
        // height; up: how much higher the bonnet stands for it, 0 on the 230V's girth)
        double dy = 6.0, vt = 1.1 * st, up = vt - 1.1;
        m.add(prism('z', C, dy, 0.75 * st, C + 1.2, 15.3, "darksteel", 6));
        m.add(box(C - 1.0 * st, dy - vt, 10.75, C + 1.0 * st, dy + vt, 12.5, "castiron"));
        m.add(prism('y', C, 11.6, 0.5 * st, dy + vt, dy + 2.4 + up, "castiron", 6));
        m.add(prism('y', C, 11.6, 0.2 * st, dy + 2.4 + up, dy + 3.0 + up, "darksteel", 6));
        m.addAll(handwheel(C, dy + 3.1 + up, 11.6, t.hw, 'y'));
        m.add(prism('z', C, dy, 1.2 * st, 15.3, 15.85, "steel", 8));
        // pressure gauge on the tee, facing the front
        m.add(prism('x', 5.6, C, 0.2, C - 2.6, C - 1.3, "brass", 6));
        m.addAll(dial(C - 3.0, 5.6, C, 0.8, "xn", 0.4));
        // stuffing box, polished rod, drive-head frame, gearbox
        m.add(prism('y', C, C, 1.0 * st, 7.4, 8.6, "brass", 8));
        m.addAll(boltRing('y', C, C, 0.8 * st, 8.6, 8.8, 2, "brass", 0.2, Math.PI / 2));
        m.add(prism('y', C, C, 0.35 * st, 8.6, 10.0, "steel", 6));
        for (double z : new double[]{C - 1.4 - t.post, C + 1.4}) m.add(box(C - 0.5, 7.4, z, C + 0.5, 10.0, z + t.post, "darksteel"));
        double g0 = t.gb[0], g1 = t.gb[1], gz = t.gz;
        // (the checker: the gearbox's bottom z-fought its flange plate's; it starts 0.1 px up, in the plate)
        m.add(box(g0, 10.1, C - gz, g1, t.gtop, C + gz, "castiron"));
        m.add(box(g0 - 0.15, 10.0, C - gz - 0.15, g1 + 0.15, 10.4, C + gz + 0.15, "darksteel"));
        m.add(prism('x', 11.25, C, 0.6, g0 - 0.3, g0, "darksteel", 6));   // inspection plug
        // motor: pedestal, bottom bell, finned frame, tier band, adapter into the belt guard
        double mx = t.mx, mr = t.mr;
        // (the checker: closed, the pedestal's bottom lay in the back junction box's and the bell's in the 400V's tee
        // flange's; the pedestal starts 0.1 px down in the skid, the bell 0.1 px down in the pedestal)
        m.add(box(mx - 1.75 * t.ped, sk - 0.1, C - 2.0 * t.ped, mx + 1.75 * t.ped, 3.5, C + 2.0 * t.ped, "darksteel"));
        m.add(prism('y', mx, C, mr - 0.5, 3.4, 4.25, "darksteel", 10));
        m.add(prism('y', mx, C, mr, 4.25, 12.0, "steel", 10));
        for (double y : t.fins) m.add(prism('y', mx, C, mr + 0.35, y - 0.2, y + 0.2, "darksteel", 10));
        m.add(prism('y', mx, C, mr + 0.3, 10.9, 11.6, "paint", 10));
        m.add(prism('y', mx, C, 1.5, 12.0, t.gtop + 0.1, "darksteel", 8));
        // terminal box on the motor's z- side, conduit to the skid
        // (the checker: the box's top, under its lid, z-fought the 200V's third motor fin, 0.05 px below it; the lid reaches
        // 0.1 px down over the box, y 8.9, and 0.1 px further into the motor, and hides it)
        m.add(box(mx - 1.0, 6.5, C - mr - 0.9, mx + 1.0, 9.0, C - mr + 0.3, "steel"));
        m.add(box(mx - 1.15, 8.9, C - mr - 1.05, mx + 1.15, 9.3, C - mr + 0.4, "darksteel"));
        m.add(box(mx - 0.35, sk, C - mr - 0.75, mx + 0.35, 6.5, C - mr - 0.15, "darksteel"));
        // belt guard (tier paint): rounded ends over the gearbox and the motor, lid
        double gy0 = t.gtop + 0.1, gy1 = t.gtop + 1.9;
        double gr = t.gr, gm = gr - 0.3;
        m.add(prism('y', C, C, gr, gy0, gy1, "paint", 10));
        m.add(prism('y', mx, C, gm, gy0, gy1, "paint", 10));
        m.add(box(C, gy0, C - gm, mx, gy1, C + gm, "paint"));
        m.add(box(C - 0.5, gy1, C - 0.6, mx + 0.5, gy1 + 0.3, C + 0.6, "darksteel"));   // lid seam / lifting bar
        if (t.heavy) m.addAll(heavy(t));
        return m;
    }

    /** The 400V's extras: a post on a bolted pad at each corner of the skid, stiffening ribs on the gearbox's front, and
     *  two HV porcelain bushings out of the motor's terminal box. */
    static List<Mesh> heavy(Tier t) {
        List<Mesh> m = new ArrayList<>();
        double sk = t.skid;
        List<Mesh> pad = List.of(box(1.2, sk, 1.2, 2.8, sk + 0.35, 2.8, "castiron"),
            box(1.5, sk + 0.35, 1.5, 2.5, 8.6, 2.5, "darksteel"), box(1.3, 8.6, 1.3, 2.7, 9.0, 2.7, "castiron"));
        for (int k = 0; k < 4; k++) m.addAll(turned(pad, k));
        for (double z : new double[]{C - 1.75, C + 1.45}) m.add(box(t.gb[0] - 0.3, 10.5, z, t.gb[0], t.gtop - 0.2, z + 0.3, "castiron"));
        // the bushings: from the terminal box's outer face (z = C - mr - 0.9), sheds on a porcelain stem, a brass stud
        double bz = t.mr + 0.9, by = 7.75;
        for (double x : new double[]{t.mx - 0.65, t.mx + 0.65}) {
            m.add(prism('z', x, by, 0.25, C - bz - 1.0, C - bz + 0.1, "porcelain", 8));
            m.add(prism('z', x, by, 0.45, C - bz - 0.63, C - bz - 0.47, "porcelain", 8));
            m.add(prism('z', x, by, 0.12, C - bz - 1.3, C - bz - 1.0, "brass", 6));
        }
        return m;
    }

    public static List<NodeModel> models() {
        List<NodeModel> out = new ArrayList<>();
        for (Tier t : TIERS) {
            NodeModel n = new NodeModel("oilpump" + t.name, t.paint);
            n.part("main", pump(t));
            out.add(n);
        }
        return out;
    }
}
