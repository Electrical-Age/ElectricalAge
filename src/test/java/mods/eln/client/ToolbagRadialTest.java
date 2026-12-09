package mods.eln.client;

import mods.eln.client.gui.RadialMenu;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.CableSpec;
import mods.eln.node.voxel.ToolbagItem.Kind;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The Toolbag radial's colours (Baughn 2026-12-09): a hue per family of kinds, shades within it, all distinct. */
public class ToolbagRadialTest {
    /** Every first-ring kind there is: iron and alloy pipe, signal, the five power tiers, thermal, the field bus. */
    static List<Kind> firsts() {
        List<Kind> out = new java.util.ArrayList<>(List.of(new Kind(true, 0, -1, -1), new Kind(true, 1, -1, -1), new Kind(false, 0, -1, -1)));
        for (int t : CableSpec.POWER_TIERS) out.add(new Kind(false, t, -1, -1));
        out.add(new Kind(false, 5, -1, -1));
        out.add(new Kind(false, CablePart.BUS, -1, -1));
        return out;
    }

    /** A bag with every kind: both pipe metals, signal, each power tier (230 V in several sizes and colours), thermal, bus. */
    public static Map<Kind, Integer> fullBag() {
        Map<Kind, Integer> kinds = new LinkedHashMap<>();
        kinds.put(new Kind(true, 0, -1, -1), 640);
        kinds.put(new Kind(true, 1, -1, -1), 640);
        kinds.put(new Kind(false, 0, -1, -1), 320);
        for (int t : CableSpec.POWER_TIERS) kinds.put(Kind.cable(t, null), 320);
        for (int[] mc : new int[][]{{2, CableSpec.BLACK}, {4, CableSpec.BLACK}, {5, CableSpec.BLACK}, {7, CableSpec.BLACK}, {3, CableSpec.BROWN},
            {3, CableSpec.GRAY}, {3, CableSpec.RED}, {3, 11}, {3, 0}, {3, 13}})
            kinds.put(new Kind(false, 2, mc[0], mc[1]), 160);
        kinds.put(new Kind(false, 5, -1, -1), 320);
        kinds.put(new Kind(false, CablePart.BUS, -1, -1), 320);
        return kinds;
    }

    /** Baughn 2026-12-09: with every kind in the bag the inner ring's text didn't fit. Every label now does, larger
     *  than the smallest scale, at one scale for the ring, clear of the rim and seams on every ring; with a route on
     *  (Undo, Cancel) too. */
    @Test
    void aFullToolbagsLabelsFit() {
        Kind cable = new Kind(false, 2, 3, CableSpec.BLACK), pipe = new Kind(true, 1, 3, 0);
        for (boolean routing : new boolean[]{false, true})
            for (Kind sel : List.of(cable, pipe)) {
                var rings = ToolbagRadial.spec(routing, false, sel, fullBag(), new RadialMenu[1]).rings();
                var labels = RadialMenu.fitRing(RadialMenu.texts(rings.get(0)), mods.eln.client.gui.FontWidths::of, 0, 0.5, true);
                double s = labels.get(0).scale();
                assertTrue(s > 0.5 && s < 1, "scale " + s);
                for (var l : labels) assertEquals(s, l.scale(), "one scale for the ring");
                assertTrue(labels.stream().anyMatch(l -> l.lines().size() == 2), "a two-word label split");
                for (double min : new double[]{0.5, 1 / 3.0}) mods.eln.client.gui.RadialMenuTest.assertLabelsClear(rings, min);
            }
    }

    @Test
    void everyKindHasItsOwnTintInItsFamilysHue() {
        var seen = new HashSet<Integer>();
        for (Kind k : firsts()) assertTrue(seen.add(ToolbagRadial.tint(k)), "distinct: " + k.first());
        var hues = new HashSet<Float>();
        for (Kind k : List.of(new Kind(true, 0, -1, -1), new Kind(false, 0, -1, -1), new Kind(false, 1, -1, -1), new Kind(false, 5, -1, -1),
            new Kind(false, CablePart.BUS, -1, -1)))
            hues.add(ToolbagRadial.hue(k));
        assertEquals(5, hues.size(), "power, signal, thermal, bus and pipe apart");
        for (Kind k : firsts()) {
            float[] hsl = mods.eln.misc.HSLColor.Companion.fromRGB(new java.awt.Color(ToolbagRadial.tint(k)));
            float d = Math.abs(hsl[0] - ToolbagRadial.hue(k));
            assertTrue(Math.min(d, 360 - d) < 8, k.first() + " hue " + hsl[0]);
        }
        // the power tiers a progression (Baughn 2026-12-09): one amber, 48 V lightest to 11 kV darkest, steps apart
        double last = 101;
        int prev = -1;
        for (int t : CableSpec.POWER_TIERS) {
            int c = ToolbagRadial.tint(new Kind(false, t, -1, -1));
            double l = RadialMenu.lightness(luminance(c));
            assertTrue(l < last - 4, CableSpec.voltsLabel(t) + " darker than the tier below");
            float[] hsl = mods.eln.misc.HSLColor.Companion.fromRGB(new java.awt.Color(c));
            assertTrue(hsl[1] >= 40, CableSpec.voltsLabel(t) + " reads as amber: saturation " + hsl[1]);
            if (prev >= 0) assertTrue(mods.eln.client.gui.RadialMenuTest.deltaE(prev, c) > 5, CableSpec.voltsLabel(t) + " apart from the tier below");
            last = l;
            prev = c;
        }
        // thermal (copper red) clearly apart from every amber, the darkest too
        int thermal = ToolbagRadial.tint(new Kind(false, 5, -1, -1));
        for (int t : CableSpec.POWER_TIERS)
            assertTrue(mods.eln.client.gui.RadialMenuTest.deltaE(thermal, ToolbagRadial.tint(new Kind(false, t, -1, -1))) > 15, "thermal vs " + CableSpec.voltsLabel(t));
    }

    @Test
    void jacketTintsAreDistinct() {
        var seen = new HashSet<Integer>();
        for (int c = 0; c < 16; c++) assertTrue(seen.add(ToolbagRadial.jacketTint(c)), "dye " + c);
    }

    /** The menu as built: the inner ring tinted by kind, Undo and Cancel grey; a pipe's sizes and walls in pipe blue. */
    @Test
    void theMenuCarriesTheTints() {
        Map<Kind, Integer> kinds = new LinkedHashMap<>();
        for (Kind f : firsts()) kinds.put(f.pipe() ? f : Kind.cable(f.tier(), null), 160);
        var rings = ToolbagRadial.spec(true, false, new Kind(true, 1, 2, 0), kinds, new RadialMenu[1]).rings();
        for (var s : rings.get(0)) {
            String l = s.label().getString();
            if (l.equals("Undo") || l.equals("Cancel")) assertEquals(RadialMenu.NO_TINT, s.tint());
            else assertNotEquals(RadialMenu.NO_TINT, s.tint());
        }
        for (var s : rings.get(1)) assertEquals(ToolbagRadial.HUE_PIPE, hue(s.tint()), 8);
        for (var s : rings.get(2)) assertEquals(ToolbagRadial.HUE_PIPE, hue(s.tint()), 8);
    }

    static float hue(int rgb) {
        return mods.eln.misc.HSLColor.Companion.fromRGB(new java.awt.Color(rgb))[0];
    }

    static double luminance(int rgb) {
        return RadialMenu.luminance(rgb);
    }
}
