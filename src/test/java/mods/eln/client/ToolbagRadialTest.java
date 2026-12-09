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
        // the power tiers lighter with the voltage
        double last = 0;
        for (int t : CableSpec.POWER_TIERS) {
            double y = luminance(ToolbagRadial.tint(new Kind(false, t, -1, -1)));
            assertTrue(y > last, CableSpec.voltsLabel(t));
            last = y;
        }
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
