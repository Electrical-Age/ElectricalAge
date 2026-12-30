package mods.eln.cad.models;

import org.erisia.cad.Mesh;

import java.util.ArrayList;
import java.util.List;

import static mods.eln.cad.models.Mc.box;
import static mods.eln.cad.models.Mc.prism;
import static mods.eln.cad.models.Mc.tube;

/**
 * The Vehicle Power Post (mods.eln.quadbike.PowerPostDescriptor), front XN: a post with a hooded box on top, a coil of lead on
 * its front, 48 V on its back. The lead to the vehicle comes out of the gland on top (PowerPostElement.gland), whichever way
 * the post faces.
 */
public final class PowerPost {
    private PowerPost() {
    }

    public static List<NodeModel> models() {
        List<Mesh> m = new ArrayList<>();
        m.add(box(4, 0, 4, 12, 1.2, 12, "castiron"));
        for (double x : new double[]{4.9, 11.1}) for (double z : new double[]{4.9, 11.1}) m.add(prism('y', x, z, 0.5, 1.1, 1.7, "steel", 6));   // the anchor bolts
        m.add(box(6.4, 1.1, 6.4, 9.6, 9, 9.6, "darksteel"));
        m.add(box(4.8, 8.4, 4.6, 11.2, 13.4, 11.4, "paint_plain"));          // the box
        m.add(box(4.65, 9.0, 4.45, 11.35, 9.7, 11.55, "paint_green"));         // the 48 V band
        m.add(box(4.2, 13.3, 4.0, 11.8, 14.2, 12.0, "darksteel"));           // its hood
        m.add(prism('y', 8, 8, 1.3, 14.1, 14.8, "steel", 10));               // the gland
        m.add(prism('y', 8, 8, 0.7, 14.7, 15.5, "rubber", 8));
        m.add(prism('x', 11.4, 8, 0.9, 3.2, 4.9, "steel", 8));               // the hook, and the spare lead's coil on it
        for (int i = 0; i < 2; i++) m.add(tube('x', 10.9 - 0.1 * i, 8, 1.4 + 0.1 * i, 2.1 + 0.1 * i, 3.4 + 0.75 * i, 4.0 + 0.75 * i, "rubber", 14, Double.NaN).free("a coil hanging on the hook"));
        m.add(box(9.5, 5.2, 7.1, 15.4, 6.8, 8.9, "darksteel"));              // the arm to the terminal
        m.add(box(15.2, 4, 6, 16, 8, 10, "copper"));                         // the 48 V terminal
        NodeModel n = new NodeModel("powerpost", "paint_plain");
        n.part("main", m);
        return List.of(n);
    }
}
