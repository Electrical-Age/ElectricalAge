package mods.eln.cad.models;

import org.erisia.cad.Mesh;

import java.util.ArrayList;
import java.util.List;

import static mods.eln.cad.models.Mc.box;
import static mods.eln.cad.models.Mc.prism;
import static mods.eln.cad.models.Mc.tube;
import static mods.eln.cad.models.OilKit.boltRing;
import static mods.eln.cad.models.OilKit.dial;
import static mods.eln.cad.models.OilKit.handwheel;

/**
 * The Steam Injection Wellhead (model steaminjection; Baughn 2026-12-21: it wore the 48V oil pump's body, terminals and
 * all, and showed no steam port): an injection wellhead on the well casing. Drawn by FrontDrawnRender ->
 * SteamInjectionDescriptor.draw() (part main), after front.glRotateXnRef(). It has no electrical connection, so no
 * terminal plates; its one port is the steam inlet on its top face (SteamInjectionElement: face up, height 1), where
 * a pipe from above meets the IN flange at the face centre. Front XN (x = 0), bottom to top at the block's centre line:
 * <ul>
 * <li>a plain skid and the casing-head flange with its bolts (the well casing is the block below);</li>
 * <li>the tubing head and its flange, the master gate valve (red handwheel on its bonnet to z+), a gauge spool with a
 * pressure gauge to the front;</li>
 * <li>the lagged riser with two bands, the blue IN collar and the steam inlet flange, its label and bolts.</li>
 * </ul>
 */
public final class SteamInjection {
    private SteamInjection() {
    }

    static final double C = 8.0;
    /** The riser's radius, the valve's centre height, the gauge spool's centre height. */
    static final double RR = 1.2, VY = 6.3, GY = 9.5;

    static List<Mesh> mainPart() {
        List<Mesh> m = new ArrayList<>();
        // skid and casing-head flange (meets the well casing below), its bolts
        m.add(box(2.0, 0, 2.0, 14.0, 0.75, 14.0, "darksteel", "nsewu"));
        m.add(prism('y', C, C, 3.0, 0, 1.5, "castiron", 12, false, true));
        m.addAll(boltRing('y', C, C, 2.45, 1.5, 1.85, 6, "brass", 0.3, 0));
        // tubing head and its flange
        m.add(prism('y', C, C, 2.0, 1.5, 3.5, "castiron", 10, false, false));
        m.add(prism('y', C, C, 2.6, 3.5, 4.1, "steel", 12));
        m.addAll(boltRing('y', C, C, 2.25, 4.1, 4.35, 6, "brass", 0.22, 0));
        // the riser from the tubing head to the inlet flange
        m.add(prism('y', C, C, RR, 4.1, 15.2, "steel", 12, false, false));
        // master gate valve: flanged body, bonnet to z+, stem and red handwheel
        m.add(prism('y', C, C, 1.9, 4.6, 5.0, "steel", 12));
        m.add(box(C - 1.5, 5.0, C - 1.7, C + 1.5, 7.6, C + 1.7, "castiron"));
        m.add(prism('y', C, C, 1.9, 7.6, 8.0, "steel", 12));
        m.add(prism('z', C, VY, 0.6, C + 1.7, C + 3.4, "castiron", 8, false, true));
        m.add(prism('z', C, VY, 0.2, C + 3.4, C + 4.1, "darksteel", 6, false, false));
        m.addAll(handwheel(C, VY, C + 4.2, 1.2, 'z'));
        // gauge spool, the pressure gauge on a stalk to the front
        m.add(prism('y', C, C, 1.7, GY - 0.7, GY + 0.7, "steel", 12));
        m.add(prism('x', GY, C, 0.2, C - 2.6, C - 1.5, "brass", 6, false, false));
        m.addAll(dial(C - 3.0, GY, C, 0.8, "xn", 0.4));
        // the lagged riser and its bands
        m.add(tube('y', C, C, RR, 1.75, 10.4, 14.4, "lagging", 12, Double.NaN, false));
        for (double y : new double[]{11.0, 13.8}) m.add(tube('y', C, C, 1.75, 1.9, y - 0.2, y + 0.2, "steel", 12, Double.NaN, false));
        // the steam inlet on top (the port: top face centre): the blue IN collar, the flange, its bolts and label
        m.add(prism('y', C, C, 1.75, 14.4, 15.2, "paint_blue", 12));
        m.add(prism('y', C, C, 2.4, 15.2, 15.75, "steel", 12));
        m.addAll(boltRing('y', C, C, 2.0, 15.75, 15.9, 6, "darksteel", 0.2, 0));
        m.add(MachineKit.flangeLabelUp(15.75, C, C, 1.1, "label_in"));
        return m;
    }

    public static List<NodeModel> models() {
        NodeModel n = new NodeModel("steaminjection", OilKit.PAINT_BOILER);
        n.part("main", mainPart());
        return List.of(n);
    }
}
