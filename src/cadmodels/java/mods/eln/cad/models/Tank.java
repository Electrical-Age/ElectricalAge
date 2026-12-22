package mods.eln.cad.models;

import org.erisia.cad.Mesh;

import java.util.ArrayList;
import java.util.List;

import static mods.eln.cad.models.Mc.box;
import static mods.eln.cad.models.Mc.prism;
import static mods.eln.cad.models.Mc.tube;

/**
 * Pipe tanks (Iron Tank / Alloy Tank; Baughn 2026-10-29, the shaft redo): an upright riveted vessel on a skid with a
 * sight glass on its front. Ports: the top centre (vapour), and on each side face a low one (liquid, 4 px up) and a
 * high one (vapour, 12 px up); the bottom port is a plain opening under the skid.
 * <p>
 * Parts: shell; glass (the sight glass), level, liquid and vapour: the water, any other liquid (white, tinted as
 * drawn) and the steam in its window, 2..14 px, which TankRender scales to the fill; pipe_iron, pipe_alloy and collar:
 * unit-radius, 1 px long cylinders (placed on the back edge x 15..16 at disjoint heights with their origins written to
 * the model's .txt, so the model checks cleanly and TankRender translates and scales them to each coupled port's
 * connected pipe diameter, running the pipe straight into the shell with a compact bolted collar seated on the shell
 * surface; Baughn 2026-12-18). A box of tanks (TankGroup) is drawn as one: the shell scaled to the box, the sight glass
 * only to its height. Front XN (x = 0).
 */
public final class Tank {
    private Tank() {
    }


    record Tier(String name, String paint, String shell, String band, String collar) {
    }

    static final List<Tier> TIERS = List.of(new Tier("iron", "paint_tankiron", "darksteel", "castiron", "steel"),
        new Tier("alloy", "paint_tankalloy", "steel", "paint", "darksteel"));
    static final double C = 8.0, R = 5.5;
    static final double PORT_X0 = 15.0, PIPE_IRON_Y = 4.0, COLLAR_Y = 8.0, PIPE_ALLOY_Y = 12.0;

    static List<Mesh> shellPart(Tier t) {
        List<Mesh> m = new ArrayList<>();
        m.add(box(1.5, 0, 1.5, 14.5, 1.0, 14.5, "darksteel"));
        m.add(prism('y', C, C, R, 1.0, 14.5, t.shell, 14));
        m.add(prism('y', C, C, R, 14.5, 15.0, t.shell, 14, R - 1.5, Double.NaN));
        m.add(prism('y', C, C, R - 0.5, 1.0, 1.5, t.shell, 14));
        for (double y : new double[]{3.0, 8.0, 13.0}) m.add(tube('y', C, C, R - 0.1, R + 0.4, y, y + 0.6, t.band, 14, Double.NaN));
        return m;
    }

    /**
     * Unit continuation pipe (radius 1 px, length 1 px along +x from PORT_X0): TankRender translates and scales it to
     * run from the block boundary into the shell at the connected pipe's radius and metal. Closed at
     * both ends: the outer cap (x = PORT_X0) lies in the pipe's own bore, the inner one inside the shell.
     */
    static List<Mesh> pipePart(double y, String mat) {
        return List.of(prism('x', y, C, 1.0, PORT_X0, PORT_X0 + 1.0, mat, 12));
    }

    /**
     * Unit flange collar (radius 1 px, length 1 px along +x from PORT_X0): TankRender scales it to ~1.3x the connected
     * pipe's diameter and seats it where the pipe penetrates the tank shell, with six brass screws sunk in its outer face.
     */
    static List<Mesh> collarPart(Tier t) {
        List<Mesh> m = new ArrayList<>();
        m.add(prism('x', COLLAR_Y, C, 1.0, PORT_X0 + 0.14, PORT_X0 + 1.0, t.collar, 12));
        for (int k = 0; k < 6; k++) {
            double a = Math.PI / 6 + 2 * Math.PI * k / 6;   // (aligned with 12-gon flats, centred cleanly inside the rim)
            m.add(prism('x', COLLAR_Y + 0.87 * Math.cos(a), C + 0.87 * Math.sin(a), 0.08, PORT_X0, PORT_X0 + 0.2, "brass", 6));
        }
        return m;
    }

    /** The sight glass's window: GLASS_W px wide, y 2..14 (TankRender scales its contents about these ends). */
    static final double GLASS_W = 3.0, GLASS_Y0 = 2.0, GLASS_Y1 = 14.0;

    /**
     * The sight glass on the front (Baughn 2026-11-03: there was no seeing what's inside; the old one was a 1.5 px slit):
     * brass rails and end caps, sunk into the shell, round a window with a dark backing (empty: air).
     */
    static List<Mesh> glassPart() {
        double h = GLASS_W / 2, x0 = C - R - 0.75, x1 = C - R + 1.1;
        // (the checker: closed, the rails' and the top cap's tops lay in the shell's top; they end 0.1 px lower)
        return List.of(box(x0, GLASS_Y0 - 0.5, C - h - 0.75, x1, GLASS_Y1 + 0.4, C - h, "brass"),
            box(x0, GLASS_Y0 - 0.5, C + h, x1, GLASS_Y1 + 0.4, C + h + 0.75, "brass"),
            box(x0, GLASS_Y0 - 0.5, C - h, x1, GLASS_Y0, C + h, "brass"),
            box(x0, GLASS_Y1, C - h, x1, GLASS_Y1 + 0.4, C + h, "brass"),
            box(C - R - 0.4, GLASS_Y0, C - h, C - R - 0.3, GLASS_Y1, C + h, "darksteel"));   // (behind the contents)
    }

    /** The liquid in the window, its whole height: TankRender scales it about its foot to the fill. */
    static List<Mesh> levelPart() {
        // (the checker: closed, the three layers overlapped; each is a 0.1 px slab, one behind the other, x 1.8..2.1)
        return List.of(box(C - R - 0.7, GLASS_Y0, C - GLASS_W / 2, C - R - 0.6, GLASS_Y1, C + GLASS_W / 2, "gaugewater"));
    }

    /** Any other liquid's layer (oil...), its whole height: white, TankRender tints it by the species' colour. */
    static List<Mesh> liquidPart() {
        // (the checker: in the level's plane it z-fought it; 0.1 px further back, the steam and the backing 0.1 px behind that)
        return List.of(box(C - R - 0.6, GLASS_Y0, C - GLASS_W / 2, C - R - 0.5, GLASS_Y1, C + GLASS_W / 2, "gaugeliquid"));
    }

    /** Steam over the liquid (a vessel whose gas is mostly steam), its whole height: scaled about its top. */
    static List<Mesh> vapourPart() {
        // (the checker: modelled full height, it z-fought the level's face; drawn they never overlap, but it sits 0.1 px
        // further back, x 2.0)
        return List.of(box(C - R - 0.5, GLASS_Y0, C - GLASS_W / 2, C - R - 0.4, GLASS_Y1, C + GLASS_W / 2, "gaugesteam"));
    }

    public static List<NodeModel> models() {
        List<NodeModel> out = new ArrayList<>();
        for (Tier t : TIERS) {
            NodeModel n = new NodeModel("tank" + t.name, t.paint);
            n.part("shell", shellPart(t));
            n.part("glass", glassPart());
            n.part("level", levelPart());
            n.part("vapour", vapourPart());
            n.part("liquid", liquidPart());
            n.part("pipe_iron", pipePart(PIPE_IRON_Y, "pipe_iron"));
            n.part("pipe_alloy", pipePart(PIPE_ALLOY_Y, "pipe_alloy"));
            n.part("collar", collarPart(t));
            // (the descriptor's hitboxModelParts: the ports are drawn only where something connects)
            n.outlineWithout("level", "vapour", "liquid", "pipe_iron", "pipe_alloy", "collar");
            n.origin("pipe_iron", PORT_X0, PIPE_IRON_Y, C)
                .origin("pipe_alloy", PORT_X0, PIPE_ALLOY_Y, C)
                .origin("collar", PORT_X0, COLLAR_Y, C);
            out.add(n);
        }
        return out;
    }
}
