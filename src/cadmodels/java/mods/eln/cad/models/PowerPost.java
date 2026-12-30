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
        m.add(box(6.4, 1.1, 6.4, 9.6, 7, 9.6, "darksteel"));
        m.add(box(4.8, 6.2, 4.7, 11.2, 11.1, 11.3, "paint_plain"));          // the box
        m.add(box(4.65, 6.7, 4.55, 11.35, 7.4, 11.45, "paint_green"));       // the 48 V band
        m.add(box(4.5, 11, 4.4, 11.5, 11.7, 11.6, "darksteel"));             // its hood: small, and well under the gland, so the lead clears it
        m.add(prism('y', 8, 8, 1.3, 11.6, 12.4, "steel", 10));               // the gland
        m.add(prism('y', 8, 8, 0.7, 12.3, 15.5, "rubber", 8));
        m.add(prism('x', 9.3, 8, 0.9, 3.2, 4.9, "steel", 8));                // the hook, and the spare lead's coil on it
        for (int i = 0; i < 2; i++) m.add(tube('x', 8.8 - 0.1 * i, 8, 1.4 + 0.1 * i, 2.1 + 0.1 * i, 3.4 + 0.75 * i, 4.0 + 0.75 * i, "rubber", 14, Double.NaN).free("a coil hanging on the hook"));
        m.add(box(9.5, 2.2, 7.1, 15.4, 3.8, 8.9, "darksteel"));              // the arm to the terminal
        m.add(box(15.2, 0.1, 6, 16, 5, 10, "copper"));                       // the 48 V terminal, down to a cable on the ground
        NodeModel n = new NodeModel("powerpost", "paint_plain");
        n.part("main", m);
        return List.of(n);
    }
}
