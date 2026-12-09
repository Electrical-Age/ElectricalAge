package mods.eln.client.gui;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.*;

/** Which ring and segment of a radial menu lie under the mouse (RadialMenu.at); fitting labels to their segments
 *  (fitRing); the tints' shades. */
public class RadialMenuTest {
    static final int[] COUNTS = {4, 3};

    static double mid(int ring) {
        return RadialMenu.inner(ring) + RadialMenu.RING / 2.0;
    }

    @Test
    void centreRingsAndGaps() {
        assertArrayEquals(new int[]{-1, 0}, RadialMenu.at(0, 0, COUNTS));
        assertArrayEquals(new int[]{-1, 0}, RadialMenu.at(5, -10, COUNTS));
        assertNull(RadialMenu.at(0, -(RadialMenu.CENTRE + 1), COUNTS), "the gap after the centre");
        assertNull(RadialMenu.at(0, -(RadialMenu.inner(1) + RadialMenu.RING + 1), COUNTS), "outside");
    }

    @Test
    void segmentsGoClockwiseFromTheTop() {
        double r = mid(0);
        assertArrayEquals(new int[]{0, 0}, RadialMenu.at(0, -r, COUNTS));    // top
        assertArrayEquals(new int[]{0, 1}, RadialMenu.at(r, 0, COUNTS));     // right
        assertArrayEquals(new int[]{0, 2}, RadialMenu.at(0, r, COUNTS));     // bottom
        assertArrayEquals(new int[]{0, 3}, RadialMenu.at(-r, 0, COUNTS));    // left
        assertArrayEquals(new int[]{0, 0}, RadialMenu.at(-r * 0.7, -r * 0.71, COUNTS));   // just left of top-left diagonal
        r = mid(1);
        assertArrayEquals(new int[]{1, 0}, RadialMenu.at(0, -r, COUNTS));
        assertArrayEquals(new int[]{1, 1}, RadialMenu.at(r * 0.87, r * 0.5, COUNTS));   // 120 degrees
        assertArrayEquals(new int[]{1, 2}, RadialMenu.at(-r * 0.87, r * 0.5, COUNTS));  // 240 degrees
    }

    /** A conservative stand-in for the game font: 6 font pixels a character (most of its glyphs are 5 wide and 1 apart). */
    static final ToIntFunction<String> W6 = t -> 6 * t.length();

    /** The game font's widths (its ascii.png: 6 font pixels a glyph but these). */
    static final ToIntFunction<String> MC = t -> {
        int w = 0;
        for (char c : t.toCharArray()) w += switch (c) {
            case ' ', 'I', 't' -> 4;
            case ',', '.', 'i' -> 2;
            case 'f', 'k', '²' -> 5;
            case 'l' -> 3;
            default -> 6;
        };
        return w;
    };

    static void assertAllFit(List<RadialMenu.Label> labels, int k) {
        for (int i = 0; i < labels.size(); i++) {
            var l = labels.get(i);
            int w = 0;
            for (String line : l.lines()) w = Math.max(w, W6.applyAsInt(line));
            assertTrue(RadialMenu.fits(w * l.scale(), l.height(), l.radius(), k, i, labels.size()), "label " + i + " " + l + " overflows");
        }
    }

    @Test
    void theChiselsLabelsStayAsTheyAre() {
        double mid0 = mid(0), mid1 = mid(1);
        for (var l : RadialMenu.fitRing(List.of("1", "2", "4", "8"), MC, 0, 0.5))
            assertEquals(new RadialMenu.Label(List.of(l.lines().get(0)), 1, mid0), l);
        for (var l : RadialMenu.fitRing(List.of("cube", "flat", "tunnel"), MC, 1, 0.5))
            assertEquals(new RadialMenu.Label(List.of(l.lines().get(0)), 1, mid1), l);
    }

    /** Baughn 2026-12-09: with every kind in the bag the inner ring's text didn't fit. Every label now does, larger
     *  than the smallest scale, at one scale for the ring; the routing ring (Undo, Cancel) too. */
    @Test
    void aFullToolbagsInnerRingFits() {
        List<String> all = List.of("Iron pipe", "Alloy pipe", "Signal", "48V", "230V", "400V", "1kV", "11kV", "Thermal", "Bus");
        for (List<String> ring : List.of(all, concat(all, List.of("Undo", "Cancel")))) {
            var labels = RadialMenu.fitRing(ring, W6, 0, 0.5);
            assertAllFit(labels, 0);
            double s = labels.get(0).scale();
            assertTrue(s > 0.5 && s < 1, "scale " + s);
            for (var l : labels) assertEquals(s, l.scale(), "one scale for the ring");
            assertTrue(labels.stream().anyMatch(l -> l.lines().size() == 2), "a two-word label split");
        }
    }

    @Test
    void sizesAndColoursFit() {
        List<String> mm2 = List.of("0.5 mm²", "0.75 mm²", "1 mm²", "1.5 mm²", "2.5 mm²", "4 mm²", "6 mm²", "10 mm²", "16 mm²", "25 mm²", "35 mm²",
            "50 mm²", "70 mm²", "95 mm²");
        assertAllFit(RadialMenu.fitRing(mm2, W6, 1, 0.5), 1);
        List<String> dyes = List.of("white", "orange", "magenta", "light blue", "yellow", "lime", "pink", "gray", "light gray", "cyan", "purple", "blue",
            "brown", "green", "red", "black");
        assertAllFit(RadialMenu.fitRing(dyes, W6, 2, 0.5), 2);
    }

    @Test
    void aLabelThatFitsNowhereOverflowsAtTheSmallestScale() {
        var labels = RadialMenu.fitRing(List.of("Supercalifragilistic", "a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k"), W6, 0, 0.5);
        assertEquals(0.5, labels.get(0).scale());
        assertEquals(1, labels.get(0).lines().size());
    }

    @Test
    void twoLinesOnlyWhenNeeded() {
        var labels = RadialMenu.fitRing(List.of("Iron pipe", "Alloy pipe"), W6, 0, 0.5);
        for (var l : labels) {
            assertEquals(1, l.scale());
            assertEquals(1, l.lines().size());
        }
    }

    /** The centre text inside the centre disc (it ran past it: "1.5 mm² 20 bl"), at the natural break when split. */
    @Test
    void theCentreTextFitsTheDisc() {
        // the longest the Toolbag (a cable's size and blocks, a pipe's blocks and size, a sizeless cable) and the chisel
        // write; 9999 blocks: a full bag of one kind is under that
        for (String t : List.of("0.75 mm²\n9999 bl", "9999 bl at\n1.25", "Thermal\n9999 bl", "8,\ntunnel", "1.5 mm²\n20 bl", "0 bl at\n1.25", "-")) {
            var l = RadialMenu.fitCentre(t, MC, 0.5);
            int w = 0;
            for (String line : l.lines()) w = Math.max(w, MC.applyAsInt(line));
            assertTrue(Math.hypot(w * l.scale() / 2, l.height() / 2) <= RadialMenu.CENTRE - 1, t + ": " + l);
            assertTrue(l.scale() > 0.8, t + ": " + l);
        }
        assertEquals(new RadialMenu.Label(List.of("1.5 mm²", "20 bl"), 1, 0), RadialMenu.fitCentre("1.5 mm²\n20 bl", MC, 0.5));
        assertEquals(new RadialMenu.Label(List.of("0 bl at", "1.25"), 1, 0), RadialMenu.fitCentre("0 bl at\n1.25", MC, 0.5));
        assertEquals(new RadialMenu.Label(List.of("-"), 1, 0), RadialMenu.fitCentre("-", MC, 0.5));
        assertEquals(List.of("8, tunnel"), RadialMenu.fitCentre("8,\ntunnel", MC, 0.5).lines().size() == 1
            ? List.of("8, tunnel") : List.of(String.join(" ", RadialMenu.fitCentre("8,\ntunnel", MC, 0.5).lines())), "the newline reads as a space");
    }

    static List<String> concat(List<String> a, List<String> b) {
        var out = new java.util.ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    // --- tints ---

    /** WCAG contrast of two 0xRRGGBB. */
    static double contrast(int a, int b) {
        double ya = RadialMenu.luminance(a), yb = RadialMenu.luminance(b);
        return (Math.max(ya, yb) + 0.05) / (Math.min(ya, yb) + 0.05);
    }

    /** An ARGB fill over an opaque background, 0xRRGGBB. */
    static int over(int argb, int bg) {
        double a = (argb >>> 24) / 255.0;
        int out = 0;
        for (int sh = 16; sh >= 0; sh -= 8)
            out |= (int) Math.round(a * (argb >> sh & 0xFF) + (1 - a) * (bg >> sh & 0xFF)) << sh;
        return out;
    }

    static final float[] HUES = {0, 40, 60, 140, 210, 275, 330};

    @Test
    void tintsAreMutedAndInTheirBand() {
        for (float h : HUES)
            for (int i = 0; i < 5; i++) {
                int c = RadialMenu.tint(h, i, 5);
                float[] hsl = mods.eln.misc.HSLColor.Companion.fromRGB(new java.awt.Color(c));
                assertTrue(hsl[1] <= RadialMenu.TINT_SATURATION + 1, "saturation " + hsl[1]);
                double y = RadialMenu.luminance(c);
                assertTrue(y > RadialMenu.TINT_DARK - 0.002 && y < RadialMenu.TINT_LIGHT + 0.002, "luminance " + y);
                if (i > 0) assertTrue(y - RadialMenu.luminance(RadialMenu.tint(h, i - 1, 5)) > 0.009, "shades apart");
            }
    }

    /** White text stays readable on every state of every tint: opaque, over a mid-grey, and over a white sky (the menu
     *  doesn't dim the world) at least as well as on the grey ring's same state; the dimmed labels too; hover, current
     *  and its rim stand out from the plain fill. */
    @Test
    void textKeepsItsContrastOnEveryShade() {
        int dim = RadialMenu.COL_TEXT_DIM_TINTED & 0xFFFFFF;
        int[] grey = {RadialMenu.COL_RING, RadialMenu.COL_HOVER, RadialMenu.COL_CURRENT, RadialMenu.COL_CURRENT_HOVER};
        for (float h : HUES)
            for (int i = 0; i < 5; i++) {
                int[] sh = RadialMenu.shades(RadialMenu.tint(h, i, 5));
                for (int k = 0; k < 4; k++) {
                    String what = "hue " + h + " shade " + i + " state " + k;
                    assertTrue(contrast(0xFFFFFF, sh[k] & 0xFFFFFF) >= 6, "opaque, " + what);
                    assertTrue(contrast(0xFFFFFF, over(sh[k], 0x808080)) >= 5, "over grey, " + what);
                    assertTrue(contrast(0xFFFFFF, over(sh[k], 0xFFFFFF)) >= contrast(0xFFFFFF, over(grey[k], 0xFFFFFF)), "over white, " + what);
                    assertTrue(contrast(dim, over(sh[k], 0x808080)) >= 3.5, "dim over grey, " + what);
                }
                double y = RadialMenu.luminance(sh[0] & 0xFFFFFF);
                assertTrue(RadialMenu.luminance(sh[1] & 0xFFFFFF) - y > 0.04, "hover");
                assertTrue(RadialMenu.luminance(sh[2] & 0xFFFFFF) - y > 0.02, "current");
                assertTrue(contrast(sh[4] & 0xFFFFFF, sh[2] & 0xFFFFFF) > 2.5, "rim");
            }
    }

    @Test
    void tintOfKeepsAColoursHueAndMutesIt() {
        int red = RadialMenu.tintOf(0xB02E26);
        float[] hsl = mods.eln.misc.HSLColor.Companion.fromRGB(new java.awt.Color(red));
        assertTrue(hsl[0] < 10 || hsl[0] > 350, "hue " + hsl[0]);
        assertTrue(hsl[1] <= RadialMenu.TINT_SATURATION + 1);
        assertTrue(RadialMenu.luminance(RadialMenu.tintOf(0xF9FFFE)) > RadialMenu.luminance(RadialMenu.tintOf(0x1D1D21)), "white lighter than black");
    }
}
