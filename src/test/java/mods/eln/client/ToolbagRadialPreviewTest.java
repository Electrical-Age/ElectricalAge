package mods.eln.client;

import mods.eln.client.gui.RadialMenu;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.CableSpec;
import mods.eln.node.voxel.ToolbagItem.Kind;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pictures of the Toolbag radial (Baughn 2026-12-09: fitted labels, colour-coded kinds) without a client: the menu's
 * own fills (RadialMenu.colourAt) and label layout (RadialMenu.fitRing), the text drawn from the game font's ascii.png
 * if it is on the test classpath (else an AWT stand-in, said in the caption), over a sky and grass backdrop (the menu
 * doesn't dim the world). EA has no offline GUI renderer: the title isn't drawn, and the game's own text rendering may
 * differ by a pixel. -PcadPreviews=DIR writes toolbag-radial.png there.
 */
public class ToolbagRadialPreviewTest {
    /** The game font's ascii page: glyph cells and their advances, or null. */
    static final class McFont {
        BufferedImage page;
        int cell;
        final Map<Character, int[]> at = new LinkedHashMap<>();   // char -> {col, row, advance}

        static McFont load() {
            try (var png = ClassLoader.getSystemResourceAsStream("assets/minecraft/textures/font/ascii.png");
                 var json = ClassLoader.getSystemResourceAsStream("assets/minecraft/font/include/default.json")) {
                if (png == null || json == null) return null;
                McFont f = new McFont();
                f.page = javax.imageio.ImageIO.read(png);
                f.cell = f.page.getWidth() / 16;
                var root = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(json, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                for (var p : root.getAsJsonArray("providers")) {
                    var o = p.getAsJsonObject();
                    if (!o.has("file") || !o.get("file").getAsString().endsWith("ascii.png")) continue;
                    var rows = o.getAsJsonArray("chars");
                    for (int r = 0; r < rows.size(); r++) {
                        String s = rows.get(r).getAsString();
                        for (int c = 0; c < s.length(); c++) {
                            int max = -1;
                            for (int x = 0; x < f.cell; x++)
                                for (int y = 0; y < f.cell; y++)
                                    if ((f.page.getRGB(c * f.cell + x, r * f.cell + y) >>> 24) != 0) max = x;
                            f.at.put(s.charAt(c), new int[]{c, r, max < 0 ? 0 : max + 2});
                        }
                    }
                }
                f.at.put(' ', new int[]{-1, -1, 4});
                return f;
            } catch (Exception e) {
                System.err.println("no game font: " + e);
                return null;
            }
        }

        int width(String s) {
            int w = 0;
            for (char ch : s.toCharArray()) w += at.containsKey(ch) ? at.get(ch)[2] : 6;
            return w;
        }
    }

    static McFont font;

    static int width(String s) {
        if (font != null) return font.width(s);
        int w = 0;   // (the ascii page's advances: 6 but these)
        for (char c : s.toCharArray()) w += switch (c) {
            case ' ', 'I', 't' -> 4;
            case ',', '.', 'i' -> 2;
            case 'f', 'k', '²' -> 5;
            case 'l' -> 3;
            default -> 6;
        };
        return w;
    }

    static void blend(int[] px, int w, int x, int y, int argb) {
        if (x < 0 || y < 0 || x >= w || y >= px.length / w) return;
        double a = (argb >>> 24) / 255.0;
        int bg = px[y * w + x], out = 0xFF000000;
        for (int sh = 16; sh >= 0; sh -= 8)
            out |= (int) Math.round(a * (argb >> sh & 0xFF) + (1 - a) * (bg >> sh & 0xFF)) << sh;
        px[y * w + x] = out;
    }

    /** Text as Font.drawInBatch with its shadow: font pixel (u, v) of the string at (x + u s, y + v s) GUI px. */
    static void text(int[] px, int w, int gs, Graphics awt, String s, double x, double y, double scale, int argb) {
        int shadow = argb & 0xFF000000 | (argb & 0xFCFCFC) >> 2;
        for (int pass = 0; pass < 2; pass++) {
            int col = pass == 0 ? shadow : argb;
            double off = pass == 0 ? 1 : 0, pen = 0;
            for (char ch : s.toCharArray()) {
                int adv = font != null && font.at.containsKey(ch) ? font.at.get(ch)[2] : width(String.valueOf(ch));
                if (font != null && font.at.containsKey(ch) && font.at.get(ch)[0] >= 0) {
                    int[] g = font.at.get(ch);
                    for (int u = 0; u < font.cell; u++)
                        for (int v = 0; v < font.cell; v++) {
                            if ((font.page.getRGB(g[0] * font.cell + u, g[1] * font.cell + v) >>> 24) == 0) continue;
                            int x0 = (int) Math.floor((x + (pen + u + off) * scale) * gs), x1 = (int) Math.floor((x + (pen + u + 1 + off) * scale) * gs);
                            int y0 = (int) Math.floor((y + (v + off) * scale) * gs), y1 = (int) Math.floor((y + (v + 1 + off) * scale) * gs);
                            for (int yy = y0; yy < y1; yy++) for (int xx = x0; xx < x1; xx++) blend(px, w, xx, yy, col);
                        }
                } else if (font == null && awt != null && ch != ' ') awt.add(ch, (x + (pen + off) * scale) * gs, (y + (7 + off) * scale) * gs, 8 * scale * gs, col);
                pen += adv;
            }
        }
    }

    /** AWT glyphs drawn after the pixels (no game font). */
    static final class Graphics {
        final List<Object[]> glyphs = new ArrayList<>();

        void add(char c, double x, double y, double size, int argb) {
            glyphs.add(new Object[]{c, x, y, size, argb});
        }

        void drawOn(java.awt.Graphics2D g) {
            for (Object[] o : glyphs) {
                g.setColor(new java.awt.Color((int) o[4], true));
                g.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.BOLD, (int) Math.round((double) o[3])));
                g.drawString(String.valueOf((char) o[0]), (float) (double) o[1], (float) (double) o[2]);
            }
        }
    }

    /** The menu at GUI scale gs, the mouse over hover ({ring, segment} or null). */
    static BufferedImage draw(ToolbagRadial.Spec m, int[] hover, int gs) {
        int rings = m.rings().size(), outer = RadialMenu.outer(rings), half = outer + 8, side = 2 * half * gs;
        int[] px = new int[side * side];
        for (int y = 0; y < side; y++)
            for (int x = 0; x < side; x++) {
                int gy = y / gs, gx = x / gs;
                boolean sky = gy < half + 20;
                boolean check = (gx / 16 + gy / 16) % 2 == 0;
                px[y * side + x] = 0xFF000000 | (sky ? (check ? 0xA8C4F0 : 0xDCE8FA) : (check ? 0x5D8A3A : 0x7A5A3C));
            }
        int[] counts = RadialMenu.counts(m.rings());
        for (int y = -half; y < half; y++)
            for (int x = -half; x < half; x++) {
                int c = RadialMenu.colourAt(m.rings(), x + 0.5, y + 0.5, counts, hover);
                if (c == 0) continue;
                for (int yy = 0; yy < gs; yy++)
                    for (int xx = 0; xx < gs; xx++) blend(px, side, (x + half) * gs + xx, (y + half) * gs + yy, c);
            }
        Graphics awt = font == null ? new Graphics() : null;
        double minScale = Math.max(0.5, 1.0 / gs);
        for (int k = 0; k < rings; k++) {
            var ring = m.rings().get(k);
            double mid = RadialMenu.mid(k);
            var labels = RadialMenu.fitRing(RadialMenu.texts(ring), ToolbagRadialPreviewTest::width, k, minScale);
            for (int i = 0; i < ring.size(); i++) {
                double ang = i * 2 * Math.PI / ring.size();
                var l = labels.get(i);
                int col = RadialMenu.textColour(ring.get(i));
                if (l.scale() == 1 && l.lines().size() == 1 && l.radius() == mid) {
                    String s = l.lines().get(0);
                    int cx = half + (int) Math.round(mid * Math.sin(ang)), cy = half - (int) Math.round(mid * Math.cos(ang)) - 4;
                    text(px, side, gs, awt, s, cx - width(s) / 2, cy, 1, col);
                    continue;
                }
                double x = half + l.radius() * Math.sin(ang), top = half - l.radius() * Math.cos(ang) - l.height() / 2;
                for (int j = 0; j < l.lines().size(); j++) {
                    String s = l.lines().get(j);
                    text(px, side, gs, awt, s, x - (width(s) / 2) * l.scale(), top + j * 9 * l.scale(), l.scale(), col);
                }
            }
        }
        var c = RadialMenu.fitCentre(m.centre().get().getString(), ToolbagRadialPreviewTest::width, minScale);   // (as RadialMenu draws it)
        for (int j = 0; j < c.lines().size(); j++) {
            String s = c.lines().get(j);
            double top = c.scale() == 1 && c.lines().size() == 1 ? half - 4 : half - c.height() / 2 + j * 9 * c.scale();
            text(px, side, gs, awt, s, half - (width(s) / 2) * c.scale(), top, c.scale(), 0xFFFFFFFF);
        }
        var img = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
        img.setRGB(0, 0, side, side, px, 0, side);
        if (awt != null) {
            var g = img.createGraphics();
            awt.drawOn(g);
            g.dispose();
        }
        return img;
    }

    /** A bag with every kind: both pipe metals, signal, each power tier (230 V in several sizes and colours), thermal, bus. */
    static Map<Kind, Integer> fullBag() {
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

    @Test
    void preview() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null, "-PcadPreviews=DIR");
        font = McFont.load();
        var bag = fullBag();
        Kind cable = new Kind(false, 2, 3, CableSpec.BLACK), pipe = new Kind(true, 1, 3, 0);
        List<String> captions = new ArrayList<>();
        List<BufferedImage> pics = new ArrayList<>();
        for (int gs : new int[]{2, 3}) {
            pics.add(draw(ToolbagRadial.spec(false, false, cable, bag, new RadialMenu[1]), new int[]{0, 8}, gs));
            captions.add("every kind, 230 V 1.5 mm² black picked, mouse on Thermal (GUI scale " + gs + ")");
            pics.add(draw(ToolbagRadial.spec(true, false, pipe, bag, new RadialMenu[1]), new int[]{1, 4}, gs));
            captions.add("routing, alloy pipe 1.25 picked, mouse on size 1.5 (GUI scale " + gs + ")");
        }
        int cols = 2, cw = 0, chh = 0;
        for (var p : pics) {
            cw = Math.max(cw, p.getWidth());
            chh = Math.max(chh, p.getHeight());
        }
        int top = 40, cap = 24, W = cols * cw + (cols + 1) * 10, H = top + 2 * (chh + cap + 10);
        var sheet = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        var g = sheet.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, W, H);
        for (int i = 0; i < pics.size(); i++) {
            int x = 10 + (i % cols) * (cw + 10), y = top + (i / cols) * (chh + cap + 10);
            g.drawImage(pics.get(i), x, y + cap, null);
            try {
                g.setColor(java.awt.Color.BLACK);
                g.setFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 14));
                g.drawString(captions.get(i), x, y + 16);
            } catch (Throwable t) {
                System.err.println("no captions: " + t);
            }
        }
        try {
            g.setFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 16));
            g.drawString("Toolbag radial (offline: fills and layout as RadialMenu, text " + (font != null ? "from the game font" : "approximate, AWT")
                + "; no title)", 10, 22);
        } catch (Throwable t) {
            System.err.println("no captions: " + t);
        }
        g.dispose();
        javax.imageio.ImageIO.write(sheet, "png", Path.of(dir, "toolbag-radial.png").toFile());
    }
}
