package mods.eln.cad.models;

import mods.eln.cad.DeviceModelPreviewTest;
import mods.eln.misc.ModelShape;
import mods.eln.misc.Obj3D;
import org.erisia.cad.Face;
import org.erisia.cad.Outline;
import org.erisia.cad.Solid;
import org.erisia.cad.obj.ObjReader;
import org.erisia.cad.preview.Raster;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Device models with their selection outlines drawn over them as wireframes, four sides and above: today's (top row,
 * orange: ModelShape.outlineOfParts on the generated triangles, block by block, as the game computes it, with the
 * model's hand-written hitbox in magenta) and the outline from the solids (org.erisia.cad.Outline, a row per setting,
 * cyan). -PcadPreviews=DIR writes DIR/outline-NAME.png, DIR/summary.txt (box counts, overshoot, fill and cover per
 * outline) and, for the priority list, DIR/contact.png; -PcadPreviewModels=a,b picks them: a model class (all its
 * models), a model name, "priority" (Baughn's list: the steam turbines, their supporting machines, the machines) or
 * "all"; -PcadOutlineSettings=0.6:8,0.5:6 the settings (fill:N[:gap:minIsland]), else Outline.Settings.DEFAULT.
 */
public class OutlinePreviewTest {
    static final String[] PRIORITY = {"SteamTurbine", "ShaftTurbines", "CompactTurbine", "Condenser", "PlantCondenser", "Boiler", "LargeBoiler",
        "HeatExchanger", "ShaftGas", "ShaftMotor", "ShaftParts", "InlinePump", "AirBlower", "Macerator", "Compressor", "Magnetizer", "PlateMachine",
        "WireDrawer", "PipeBender", "SteamOven", "Smelter"};
    static final int OLD = 0xFFFF9020, OLD_HIDDEN = 0xFF7A4A20, NEW = 0xFF30E0FF, NEW_HIDDEN = 0xFF206878, HAND = 0xFFFF40FF, HAND_HIDDEN = 0xFF803080;
    static final int SIZE = 280, BG = 0xFF2B2F36;

    /** The models a class makes (its static models()), or null if there is no such class. */
    @SuppressWarnings("unchecked")
    static List<NodeModel> ofClass(String name) {
        try {
            var m = Class.forName("mods.eln.cad.models." + name).getDeclaredMethod("models");
            m.setAccessible(true);
            return (List<NodeModel>) m.invoke(null);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    static List<Outline.Settings> settings() {
        String want = System.getProperty("cad.outline.settings");
        if (want == null || want.isBlank()) return List.of(Outline.Settings.DEFAULT);
        List<Outline.Settings> out = new ArrayList<>();
        var d = Outline.Settings.DEFAULT;
        for (String s : want.split(",")) {
            String[] w = s.trim().split(":");
            out.add(new Outline.Settings(Double.parseDouble(w[0]), w.length > 1 ? Integer.parseInt(w[1]) : d.max(), w.length > 2 ? Double.parseDouble(w[2]) : d.gap(),
                w.length > 3 ? Double.parseDouble(w[3]) : d.minIsland()));
        }
        return out;
    }

    /** One outline of a model: its boxes (px), and its measures over the model's blocks. */
    record Drawn(List<double[]> boxes, double overshoot, double fill, double cover) {
        String text() {
            return String.format(Locale.ROOT, "%2d boxes, overshoot %4.2f px, fill %3.0f%%, cover %3.0f%%", boxes.size(), overshoot, fill * 100, cover * 100);
        }
    }

    /** Measures boxes kept per block (each block's boxes against its own solids). */
    static Drawn measured(Map<int[], Outline.Block> blocks, Map<int[], List<double[]>> boxes) {
        List<double[]> all = new ArrayList<>();
        double over = 0, solid = 0, covered = 0, space = 0;
        for (var e : blocks.entrySet()) {
            List<double[]> bs = boxes.get(e.getKey());
            all.addAll(bs);
            Outline.Block b = e.getValue();
            for (double[] x : bs) over = Math.max(over, b.overshoot(x));
            double[] c = b.cover(bs);
            double v = b.volume();
            solid += v;
            covered += c[0] * v;
            space += c[1] == 0 ? 0 : c[0] * v / c[1];
        }
        return new Drawn(all, over, space == 0 ? 1 : covered / space, solid == 0 ? 1 : covered / solid);
    }

    @Test
    void outlines() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null, "-PcadPreviews=DIR");
        Files.createDirectories(Path.of(dir));
        String want = System.getProperty("cad.preview.models", "priority");
        Map<String, NodeModel> models = new LinkedHashMap<>();
        List<String> priority = new ArrayList<>();
        for (String token : want.split(",")) {
            String t = token.trim();
            if (t.isEmpty()) continue;
            if (t.equals("all")) for (NodeModel n : Catalog.nodes()) models.putIfAbsent(n.name, n);
            else if (t.equals("priority"))
                for (String c : PRIORITY)
                    for (NodeModel n : ofClass(c)) {
                        models.putIfAbsent(n.name, n);
                        if (!priority.contains(n.name)) priority.add(n.name);
                    }
            else {
                List<NodeModel> ms = ofClass(t);
                if (ms == null) ms = Catalog.nodes().stream().filter(n -> n.name.equals(t)).toList();
                for (NodeModel n : ms) models.putIfAbsent(n.name, n);
            }
        }
        List<Outline.Settings> settings = settings();
        Path root = DeviceModelPreviewTest.generated();
        List<String> summary = new ArrayList<>();
        summary.add("Outlines: old = ModelShape.outlineOfParts on the generated triangles, per block (+ hand = the hand-written .hitbox, which the game adds);");
        summary.add("new = org.erisia.cad.Outline from the solids. overshoot: the farthest point of any box from a solid (px, to 1/4 px): the");
        summary.add("empty corners inside a merged box or round a round solid count, so it is not how far a box face stands off the model;");
        summary.add("fill: the share of the outline's space that is solid; cover: the share of the solid inside the outline. Multiblocks (blocks > 1) keep");
        summary.add("today a plain block shape in the game (TransparentNodeDescriptor.modelHitbox is null with a ghost group): their old row is what");
        summary.add("ModelShape would give, not what the game shows.");
        for (int i = 0; i < settings.size(); i++) summary.add("setting " + (i + 1) + ": " + settings.get(i));
        summary.add("");
        Map<String, List<BufferedImage>> tiles = new LinkedHashMap<>();
        for (NodeModel n : models.values()) {
            Path obj = root.resolve(n.name).resolve(n.name + ".obj");
            if (!Files.exists(obj)) continue;
            List<Face> faces = ObjReader.read(obj, true).faces();
            List<Solid> solids = new ArrayList<>();
            for (var m : n.parts.values()) solids.addAll(m.solids);
            // the frames agree: the solids' bounds are the OBJ's
            double[] sb = bounds(solids.stream().filter(s -> !s.ghost).flatMap(s -> s.faces().stream()).toList()), ob = bounds(faces);
            String frame = "";
            for (int k = 0; k < 6; k++) if (Math.abs(sb[k] - ob[k]) > 1e-3) frame = " FRAME MISMATCH solids " + java.util.Arrays.toString(sb) + " obj " + java.util.Arrays.toString(ob);
            // today's: the triangles part by part (light planes left out, as hitboxParts does), cut to each block
            Map<String, List<double[]>> parts = new LinkedHashMap<>();
            for (Face f : faces) {
                String part = String.valueOf(f.material()).split("/", 2)[0];
                if (Obj3D.isLightPlane(part)) continue;
                for (int i = 1; i + 1 < f.n; i++)
                    parts.computeIfAbsent(part, k -> new ArrayList<>()).add(new double[]{f.xyz[0], f.xyz[1], f.xyz[2], f.xyz[3 * i], f.xyz[3 * i + 1], f.xyz[3 * i + 2],
                        f.xyz[3 * i + 3], f.xyz[3 * i + 4], f.xyz[3 * i + 5]});
            }
            Map<int[], Outline.Block> blocks = new LinkedHashMap<>();
            for (int[] c : Outline.blocks(solids)) blocks.put(c, new Outline.Block(solids.stream().filter(s -> !s.ghost).toList(), c[0], c[1], c[2]));
            Map<int[], List<double[]>> old = new LinkedHashMap<>();
            for (int[] c : blocks.keySet()) {
                List<List<double[]>> cut = new ArrayList<>();
                for (List<double[]> p : parts.values()) {
                    List<double[]> t = new ArrayList<>();
                    for (double[] tri : p) {
                        double[] u = new double[9];
                        for (int i = 0; i < 9; i++) u[i] = tri[i] / 16 - c[i % 3];
                        t.add(u);
                    }
                    cut.add(t);
                }
                List<double[]> bs = new ArrayList<>();
                for (double[] b : ModelShape.outlineOfParts(cut)) {
                    double[] p = new double[6];
                    for (int i = 0; i < 6; i++) p[i] = (b[i] + c[i % 3]) * 16;
                    bs.add(p);
                }
                old.put(c, bs);
            }
            List<Drawn> rows = new ArrayList<>();
            rows.add(measured(blocks, old));
            for (Outline.Settings s : settings) {
                Map<int[], List<double[]>> nb = new LinkedHashMap<>();
                for (var e : blocks.entrySet()) nb.put(e.getKey(), Outline.boxes(e.getValue(), s));
                rows.add(measured(blocks, nb));
            }
            List<double[]> hand = n.writeHitbox ? n.hitbox : List.of();
            StringBuilder line = new StringBuilder(String.format(Locale.ROOT, "%-28s blocks %d%s%n  old %s", n.name, blocks.size(), frame, rows.get(0).text()));
            if (!hand.isEmpty()) line.append(" (+ hand ").append(hand.size()).append(")");
            for (int i = 1; i < rows.size(); i++) line.append(String.format(Locale.ROOT, "%n  s%d  %s", i, rows.get(i).text()));
            summary.add(line.toString());

            double[] fit = DeviceModelPreviewTest.fit(faces);
            Raster.Sampler sampler = DeviceModelPreviewTest.sampler(root.resolve(n.name).resolve("tex.png"));
            BufferedImage img = new BufferedImage(DeviceModelPreviewTest.VIEWS.length * (SIZE + 4) - 4, rows.size() * (SIZE + 4) - 4, BufferedImage.TYPE_INT_ARGB);
            List<BufferedImage> strip = new ArrayList<>();
            for (int r = 0; r < rows.size(); r++) {
                for (int v = 0; v < DeviceModelPreviewTest.VIEWS.length; v++) {
                    double[] view = DeviceModelPreviewTest.VIEWS[v];
                    Raster pic = new Raster(SIZE, BG);
                    pic.draw(faces, sampler, view[0], view[1], fit);
                    if (r == 0) for (double[] b : hand) pic.box(b, HAND, HAND_HIDDEN, view[0], view[1], fit);
                    for (double[] b : rows.get(r).boxes) pic.box(b, r == 0 ? OLD : NEW, r == 0 ? OLD_HIDDEN : NEW_HIDDEN, view[0], view[1], fit);
                    img.setRGB(v * (SIZE + 4), r * (SIZE + 4), SIZE, SIZE, pic.rgb, 0, SIZE);
                    if (v == 1) {
                        java.util.Hashtable<String, Object> props = new java.util.Hashtable<>();
                        props.put("count", (r == 0 ? "old" : "s" + r) + ": " + rows.get(r).boxes.size());
                        var cm = java.awt.image.ColorModel.getRGBdefault();
                        BufferedImage t = new BufferedImage(cm, cm.createCompatibleWritableRaster(SIZE, SIZE), false, props);
                        t.setRGB(0, 0, SIZE, SIZE, pic.rgb, 0, SIZE);
                        strip.add(t);
                    }
                }
                label(img, (r == 0 ? "old (ModelShape)" : "s" + r + " " + settings.get(r - 1)) + ": " + rows.get(r).text(), 0, r * (SIZE + 4));
            }
            label(img, n.name, 0, rows.size() * (SIZE + 4) - 24);
            javax.imageio.ImageIO.write(img, "png", Path.of(dir, "outline-" + n.name + ".png").toFile());
            if (priority.contains(n.name)) tiles.put(n.name, strip);
        }
        Files.write(Path.of(dir, "summary.txt"), summary);
        if (!tiles.isEmpty()) contact(Path.of(dir, "contact.png"), tiles);
    }

    /** The size of a contact sheet's tile, and the strips a row. */
    static final int TILE = 160, ACROSS = 3;

    /** The priority models, a strip each (the front-left view: old, then each setting, scaled to TILE), ACROSS a row. */
    static void contact(Path out, Map<String, List<BufferedImage>> tiles) throws java.io.IOException {
        int per = tiles.values().iterator().next().size(), w = per * (TILE + 2) + 12, rows = (tiles.size() + ACROSS - 1) / ACROSS;
        BufferedImage img = new BufferedImage(ACROSS * w, rows * (TILE + 2), BufferedImage.TYPE_INT_ARGB);
        var g = img.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        int i = 0;
        for (var e : tiles.entrySet()) {
            int x0 = (i % ACROSS) * w, y0 = (i / ACROSS) * (TILE + 2);
            for (int k = 0; k < e.getValue().size(); k++) g.drawImage(e.getValue().get(k), x0 + k * (TILE + 2), y0, TILE, TILE, null);
            i++;
        }
        g.dispose();
        i = 0;
        for (var e : tiles.entrySet()) {
            int x0 = (i % ACROSS) * w, y0 = (i / ACROSS) * (TILE + 2);
            label(img, e.getKey(), x0, y0 + TILE - 20);
            for (int k = 0; k < e.getValue().size(); k++) label(img, String.valueOf(e.getValue().get(k).getProperty("count")), x0 + k * (TILE + 2), y0);
            i++;
        }
        javax.imageio.ImageIO.write(img, "png", out.toFile());
    }

    /** Text in the corner at (x, y), if the JVM has a font (headless builds may not): the picture stands without it. */
    static void label(BufferedImage img, String text, int x, int y) {
        try {
            var g = img.createGraphics();
            g.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, 13));
            g.setColor(new Color(0, 0, 0, 160));
            g.fillRect(x, y, g.getFontMetrics().stringWidth(text) + 8, 20);
            g.setColor(Color.WHITE);
            g.drawString(text, x + 4, y + 15);
            g.dispose();
        } catch (Throwable t) {
            // (no fonts: unlabelled)
        }
    }

    static double[] bounds(List<Face> faces) {
        double[] r = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (Face f : faces)
            for (int i = 0; i < f.n; i++)
                for (int k = 0; k < 3; k++) {
                    r[k] = Math.min(r[k], f.xyz[3 * i + k]);
                    r[k + 3] = Math.max(r[k + 3], f.xyz[3 * i + k]);
                }
        return r;
    }
}
