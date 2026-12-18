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

    /** A small window (720p at GUI scale 3: 426 x 240) scales the menu so its rings and title stay inside; a big one
     *  doesn't. */
    @Test
    void theMenuFitsTheWindow() {
        assertEquals(1, RadialMenu.zoom(640, 360, 3));   // (1080p at GUI scale 3)
        double z = RadialMenu.zoom(426, 240, 3);
        assertTrue(z < 1);
        assertTrue(z * (RadialMenu.outer(3) + 13) <= 120 && z * RadialMenu.outer(3) <= 213);
        assertEquals(1, RadialMenu.zoom(426, 240, 2), "the chisel's two rings fit");
    }

    /** The zoom goes by the rings shown (nothing chosen yet: only the inner ring), and a point on a drawn segment hits
     *  that segment when the menu is zoomed (hovered and mouseClicked both use hit). */
    @Test
    void hitsFollowTheZoom() {
        assertEquals(1, RadialMenu.shown(new int[]{10, 0, 0}));
        assertEquals(3, RadialMenu.shown(new int[]{10, 0, 16}));
        assertEquals(1, RadialMenu.zoom(426, 240, RadialMenu.shown(new int[]{10, 0, 0})), "only the inner ring: no zoom");
        int[] counts = {10, 14, 16};
        double z = RadialMenu.zoom(426, 240, RadialMenu.shown(counts));
        assertTrue(z < 1);
        for (int k = 0; k < 3; k++)
            for (int i = 0; i < counts[k]; i++) {
                double ang = i * 2 * Math.PI / counts[k], r = mid(k);
                assertArrayEquals(new int[]{k, i}, RadialMenu.hit(213 + z * r * Math.sin(ang), 120 - z * r * Math.cos(ang), 426, 240, counts), k + "/" + i);
            }
        assertNull(RadialMenu.hit(213, 120 - z * (RadialMenu.outer(3) + 2), 426, 240, counts), "outside the drawn rings");
    }

    @Test
    void theSmallestLabelScale() {
        assertEquals(0.5, RadialMenu.minScale(3, 1));
        assertEquals(0.5, RadialMenu.minScale(2, 1));
        assertEquals(1 / (3 * 0.5), RadialMenu.minScale(3, 0.5), 1e-9);
        assertEquals(1, RadialMenu.minScale(1, 0.8), "never above full size");
    }

    /** Hovered labels turn white in a menu with tints, the grey Undo and Cancel too; the chisel's stay dim. */
    @Test
    void hoveredLabels() {
        var undo = seg("Undo", RadialMenu.NO_TINT);
        assertEquals(RadialMenu.COL_TEXT, RadialMenu.textColour(undo, true, true));
        assertEquals(RadialMenu.COL_TEXT_DIM, RadialMenu.textColour(undo, false, true));
        assertEquals(RadialMenu.COL_TEXT_DIM, RadialMenu.textColour(undo, true, false), "the chisel's, as before");
        assertEquals(RadialMenu.COL_TEXT, RadialMenu.textColour(seg("48 V", RadialMenu.tint(38, 50, 1)), true, true));
    }

    /** A menu with tints is 85 % opaque everywhere, its grey segments (the Toolbag's Undo, Cancel) and centre too, so
     *  the route's outline doesn't show through; a menu without (the chisel's) keeps the grey ring as it was. */
    @Test
    void everyFillOfATintedMenuIsAsOpaque() {
        int t = RadialMenu.tint(40, 2, 5);
        var tinted = List.of(List.of(seg("48 V", t), seg("Undo", RadialMenu.NO_TINT), seg("Cancel", RadialMenu.NO_TINT)), ring(MM2, t), ring(DYES, t));
        int[] counts = RadialMenu.counts(tinted);
        int[][][] sh = RadialMenu.shadesOf(tinted);
        for (int k = 0; k < 3; k++)
            for (double a = 0; a < 2 * Math.PI; a += 0.05) {
                double r = mid(k);
                int c = RadialMenu.colourAt(tinted, sh, r * Math.sin(a), -r * Math.cos(a), counts, null);
                if (c != 0) assertEquals(0xD8, c >>> 24, "ring " + k + " at " + a);
            }
        assertEquals(0xD8, RadialMenu.colourAt(tinted, sh, 0, 0, counts, null) >>> 24, "centre");
        var chisel = List.of(ring(List.of("1", "2", "4", "8"), RadialMenu.NO_TINT), ring(List.of("cube", "flat", "tunnel"), RadialMenu.NO_TINT));
        int[][][] none = RadialMenu.shadesOf(chisel);
        int[] cc = RadialMenu.counts(chisel);
        assertEquals(RadialMenu.COL_RING, RadialMenu.colourAt(chisel, none, 0, -mid(0), cc, null));
        assertEquals(RadialMenu.COL_HOVER, RadialMenu.colourAt(chisel, none, 0, -mid(1), cc, new int[]{1, 0}));
        assertEquals(RadialMenu.COL_CENTRE, RadialMenu.colourAt(chisel, none, 0, 0, cc, null));
    }

    static final ToIntFunction<String> MC = FontWidths::of;

    /**
     * Every label of those rings, drawn as RadialMenu places it, lies on its own segment's fill: sampled with colourAt
     * over the box its glyphs and shadow cover, never the seam, the rim, the next segment or outside. Each segment is
     * made current for this (the current one has the rim), with no hover.
     */
    public static void assertLabelsClear(List<List<RadialMenu.Segment>> rings0, double minScale) {
        List<List<RadialMenu.Segment>> rings = new java.util.ArrayList<>();
        for (var ring : rings0) {
            List<RadialMenu.Segment> r = new java.util.ArrayList<>();
            for (var s : ring) r.add(new RadialMenu.Segment(s.label(), () -> true, () -> {
            }, s.tint()));
            rings.add(r);
        }
        int[] counts = RadialMenu.counts(rings);
        int[][][] shades = RadialMenu.shadesOf(rings);
        for (int k = 0; k < rings.size(); k++) {
            var ring = rings.get(k);
            var labels = RadialMenu.fitRing(RadialMenu.texts(ring), MC, k, minScale, RadialMenu.rimmed(ring));
            for (int i = 0; i < ring.size(); i++) {
                int want = shades[k][i] != null ? shades[k][i][2] : RadialMenu.COL_CURRENT;
                for (var line : RadialMenu.place(labels.get(i), k, i, ring.size())) {
                    int w = MC.applyAsInt(line.text());
                    double left = line.x() - (w / 2) * line.scale(), right = left + w * line.scale();   // (centeredText: x - width / 2)
                    double top = line.y(), bottom = top + RadialMenu.LINE * line.scale();               // (8 rows and the shadow's)
                    for (double y = top; y <= bottom; y += 0.25)
                        for (double x = left; x <= right; x += 0.25)
                            assertEquals(want, RadialMenu.colourAt(rings, shades, x, y, counts, null),
                                "ring " + k + " '" + line.text() + "' at " + x + ", " + y + " off its fill");
                }
            }
        }
    }

    static RadialMenu.Segment seg(String label, int tint) {
        return new RadialMenu.Segment(net.minecraft.network.chat.Component.literal(label), () -> false, () -> {
        }, tint);
    }

    static List<RadialMenu.Segment> ring(List<String> labels, int tint) {
        return labels.stream().map(l -> seg(l, tint)).toList();
    }

    @Test
    void theChiselsLabelsStayAsTheyAre() {
        double mid0 = mid(0), mid1 = mid(1);
        for (var l : RadialMenu.fitRing(List.of("1", "2", "4", "8"), MC, 0, 0.5, false))
            assertEquals(new RadialMenu.Label(List.of(l.lines().get(0)), 1, mid0), l);
        for (var l : RadialMenu.fitRing(List.of("cube", "flat", "tunnel"), MC, 1, 0.5, false))
            assertEquals(new RadialMenu.Label(List.of(l.lines().get(0)), 1, mid1), l);
        assertLabelsClear(List.of(ring(List.of("1", "2", "4", "8"), RadialMenu.NO_TINT), ring(List.of("cube", "flat", "tunnel"), RadialMenu.NO_TINT)), 0.5);
    }

    static final List<String> MM2 = List.of("0.5 mm²", "0.75 mm²", "1 mm²", "1.5 mm²", "2.5 mm²", "4 mm²", "6 mm²", "10 mm²", "16 mm²", "25 mm²", "35 mm²",
        "50 mm²", "70 mm²", "95 mm²");
    static final List<String> DYES = List.of("white", "orange", "magenta", "light blue", "yellow", "lime", "pink", "grey", "light grey", "cyan", "purple",
        "blue", "brown", "green", "red", "black");

    /** Every size and every dye name on their rings, tinted (so rimmed), clear of the rim and seams. */
    @Test
    void sizesAndColoursFit() {
        int t = RadialMenu.tint(40, 2, 5);
        assertLabelsClear(List.of(ring(List.of("230 V"), t), ring(MM2, t), ring(DYES, t)), 0.5);
        assertLabelsClear(List.of(ring(List.of("230 V"), t), ring(MM2, t), ring(DYES, t)), 1 / 3.0);
    }

    @Test
    void aLabelThatFitsNowhereOverflowsAtTheSmallestScale() {
        var labels = RadialMenu.fitRing(List.of("Supercalifragilistic", "a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k"), MC, 0, 0.5, true);
        assertEquals(0.5, labels.get(0).scale());
        assertEquals(1, labels.get(0).lines().size());
    }

    @Test
    void twoLinesOnlyWhenNeeded() {
        for (var l : RadialMenu.fitRing(List.of("Iron pipe", "Alloy pipe"), MC, 0, 0.5, true)) {
            assertEquals(1, l.scale());
            assertEquals(1, l.lines().size());
        }
    }

    /** The centre text inside the centre disc (it ran past it: "1.5 mm² 20 bl"), at the natural break when split. */
    @Test
    void theCentreTextFitsTheDisc() {
        // the longest the Toolbag (a cable's size and blocks, a pipe's size and blocks, a sizeless cable) and the chisel
        // write. Lengths read to two places (KitItem.blocksNumber). Cables: 15 kits of 64 blocks, under 960. Pipes: a bag of
        // a light metal's stock at size 0.5 reaches 153600 blocks ("153599.94 bl"), the widest, drawn smaller (0.61:
        // the size above it no longer shares its line; above the 0.5 floor), as are other long pipe readings
        for (String t : List.of("0.75 mm²\n9999 bl", "1.25\n9999 bl", "Thermal\n9999 bl", "8,\ntunnel", "1.5 mm²\n20 bl", "1.25\n0 bl", "-",
                "0.75 mm²\n959.75 bl", "1.25\n1023.75 bl", "0.5\n153599.94 bl")) {
            var c = RadialMenu.fitCentre(t, MC, 0.5);
            String[] ls = t.split("\n");
            boolean longPipe = ls.length == 2 && !ls[0].contains("mm²") && ls[1].endsWith(" bl") && ls[1].contains(".");
            assertTrue(c.scale() > (longPipe ? 0.6 : 0.8), t + ": " + c);
            for (var line : RadialMenu.placeCentre(c)) {   // (every corner of what is drawn inside the disc)
                int w = MC.applyAsInt(line.text());
                double left = line.x() - (w / 2) * line.scale(), right = left + w * line.scale(), bottom = line.y() + RadialMenu.LINE * line.scale();
                for (double x : new double[]{left, right})
                    for (double y : new double[]{line.y(), bottom})
                        assertTrue(Math.hypot(x, y) <= RadialMenu.CENTRE - 1, t + ": " + line);
            }
        }
        assertEquals(new RadialMenu.Label(List.of("1.5 mm²", "20 bl"), 1, 0), RadialMenu.fitCentre("1.5 mm²\n20 bl", MC, 0.5));
        assertEquals(new RadialMenu.Label(List.of("1.25", "0 bl"), 1, 0), RadialMenu.fitCentre("1.25\n0 bl", MC, 0.5));
        assertEquals(List.of("9999 bl", "at 1.25"), RadialMenu.fitCentre("9999 bl at\n1.25", MC, 0.5).lines(), "a better space than the mark");
        assertEquals(List.of("8,", "tunnel"), RadialMenu.fitCentre("8,\ntunnel", MC, 0.5).lines());
        assertEquals(new RadialMenu.Label(List.of("-"), 1, 0), RadialMenu.fitCentre("-", MC, 0.5));
        assertEquals(List.of("1 2"), RadialMenu.fitCentre("1\n2", MC, 0.5).lines(), "on one line the newline reads as a space");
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

    static final float[] SATURATIONS = {RadialMenu.TINT_SATURATION, RadialMenu.TINT_SATURATION_MAX};

    @Test
    void tintsAreMutedAndInTheirBand() {
        for (float sat : SATURATIONS)
            for (float h : HUES)
                for (int i = 0; i < 5; i++) {
                    int c = RadialMenu.tint(h, sat, i / 4.0);
                    float[] hsl = mods.eln.misc.HSLColor.Companion.fromRGB(new java.awt.Color(c));
                    assertTrue(hsl[1] <= sat + 2, "saturation " + hsl[1]);
                    double l = RadialMenu.lightness(RadialMenu.luminance(c));
                    assertTrue(l > RadialMenu.TINT_DARK_L - 0.5 && l < RadialMenu.TINT_LIGHT_L + 0.5, "lightness " + l);
                    if (i > 0) assertTrue(l - RadialMenu.lightness(RadialMenu.luminance(RadialMenu.tint(h, sat, (i - 1) / 4.0))) > 4.5, "shades apart");
                }
    }

    /**
     * Text stays readable on every state of every tint (TINT_ALPHA over the world: over black, mid-grey and a white
     * sky). White (current or hovered labels): 4.5:1 opaque, 3.3:1 over a white sky. Dimmed (plain fills only): 4.5:1
     * opaque, 3:1 over a white sky. Hover is clearly lighter (12 L* at least), current lighter and rimmed.
     */
    @Test
    void textKeepsItsContrastOnEveryShade() {
        int dim = RadialMenu.COL_TEXT_DIM_TINTED & 0xFFFFFF;
        for (float sat : SATURATIONS)
            for (float h : HUES)
                for (int i = 0; i < 5; i++) {
                    int[] sh = RadialMenu.shades(RadialMenu.tint(h, sat, i / 4.0));
                    String what = "hue " + h + " saturation " + sat + " shade " + i;
                    for (int k = 0; k < 4; k++) {
                        assertTrue(contrast(0xFFFFFF, sh[k] & 0xFFFFFF) >= 4.5, "white opaque, state " + k + ", " + what);
                        for (int bg : new int[]{0x000000, 0x808080, 0xFFFFFF})
                            assertTrue(contrast(0xFFFFFF, over(sh[k], bg)) >= 3.3, "white over " + bg + ", state " + k + ", " + what);
                    }
                    assertTrue(contrast(dim, sh[0] & 0xFFFFFF) >= 4.5, "dim opaque, " + what);
                    for (int bg : new int[]{0x000000, 0x808080, 0xFFFFFF})
                        assertTrue(contrast(dim, over(sh[0], bg)) >= 3, "dim over " + bg + ", " + what);
                    double l = RadialMenu.lightness(RadialMenu.luminance(sh[0] & 0xFFFFFF));
                    assertTrue(RadialMenu.lightness(RadialMenu.luminance(sh[1] & 0xFFFFFF)) - l >= 11.5, "hover, " + what);
                    assertTrue(RadialMenu.lightness(RadialMenu.luminance(sh[2] & 0xFFFFFF)) - l >= 5, "current, " + what);
                    assertTrue(contrast(sh[4] & 0xFFFFFF, sh[2] & 0xFFFFFF) > 2.5, "rim, " + what);
                    assertEquals(0xD8, sh[0] >>> 24, "about 85 % opaque");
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

    /** The grey dyes (white, light grey, grey, black) come out grey, within 6/255 a channel (the grey dye is a little
     *  blue). Near-white is about 100 % HSL saturation, so the white jacket was teal before the saturation followed
     *  the chroma. */
    @Test
    void greyDyesStayGrey() {
        for (int rgb : new int[]{0xF9FFFE, 0x9D9D97, 0x474F52, 0x1D1D21}) {
            int t = RadialMenu.tintOf(rgb), r = t >> 16 & 0xFF, g = t >> 8 & 0xFF, b = t & 0xFF;
            assertTrue(Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) <= 6, String.format("%06x -> %06x", rgb, t));
        }
    }

    /** CIE76 colour difference of two 0xRRGGBB (about 2.3 is just noticeable). */
    public static double deltaE(int a, int b) {
        double[] la = lab(a), lb = lab(b);
        return Math.sqrt(Math.pow(la[0] - lb[0], 2) + Math.pow(la[1] - lb[1], 2) + Math.pow(la[2] - lb[2], 2));
    }

    static double[] lab(int rgb) {
        double[] c = new double[3];
        for (int i = 0; i < 3; i++) {
            double v = (rgb >> (16 - 8 * i) & 0xFF) / 255.0;
            c[i] = v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        double x = (0.4124 * c[0] + 0.3576 * c[1] + 0.1805 * c[2]) / 0.95047, y = 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2],
            z = (0.0193 * c[0] + 0.1192 * c[1] + 0.9505 * c[2]) / 1.08883;
        java.util.function.DoubleUnaryOperator f = t -> t > 0.008856 ? Math.cbrt(t) : 7.787 * t + 16 / 116.0;
        return new double[]{116 * f.applyAsDouble(y) - 16, 500 * (f.applyAsDouble(x) - f.applyAsDouble(y)), 200 * (f.applyAsDouble(y) - f.applyAsDouble(z))};
    }

    /** The dyes that share a hue still tell apart: orange and brown, lime and green; and every pair of the 16. */
    @Test
    void likeDyesTellApart() {
        assertTrue(deltaE(RadialMenu.tintOf(0xF9801D), RadialMenu.tintOf(0x835432)) > 5, "orange, brown");
        assertTrue(deltaE(RadialMenu.tintOf(0x80C71F), RadialMenu.tintOf(0x5E7C16)) > 5, "lime, green");
        int[] dyes = {0xF9FFFE, 0xF9801D, 0xC74EBD, 0x3AB3DA, 0xFED83D, 0x80C71F, 0xF38BAA, 0x474F52, 0x9D9D97, 0x169C9C, 0x8932B8, 0x3C44AA, 0x835432,
            0x5E7C16, 0xB02E26, 0x1D1D21};
        for (int i = 0; i < dyes.length; i++)
            for (int j = i + 1; j < dyes.length; j++)
                assertTrue(deltaE(RadialMenu.tintOf(dyes[i]), RadialMenu.tintOf(dyes[j])) > 4, i + ", " + j);
    }
}
