package mods.eln.cad.models;

import org.erisia.cad.Solid;

import java.util.ArrayList;
import java.util.List;

import static mods.eln.cad.models.Mc.box;
import static mods.eln.cad.models.Mc.prism;
import static mods.eln.cad.models.OilKit.boltRing;

/**
 * The Chimney's foot (Baughn 2026-11-27): a brick block, the stack's first, with a steel flange on its front (x 0) half
 * way up for the flue pipe, as ChimneyElement's port; bricks stacked on it carry the stack on up. 0..16 px, front XN.
 */
public final class Chimney {
    private Chimney() {
    }

    static List<Solid> main() {
        List<Solid> m = new ArrayList<>();
        m.add(box(1.0, 0, 0, 16, 16, 16, "brick"));
        // the flue's flange on the front face, a short collar into the brickwork
        m.add(prism('x', 8, 8, 2.75, 0.0, 1.0, "steel", 12));
        m.add(prism('x', 8, 8, 2.0, 1.0, 1.4, "steel", 12));
        m.addAll(boltRing('x', 8, 8, 2.35, 1.0, 1.2, 6, "brass", 0.2, 0));
        return m;
    }

    public static List<NodeModel> models() {
        NodeModel n = new NodeModel("chimney", OilKit.PAINT_BOILER);
        n.part("main", main());
        return List.of(n);
    }
}
