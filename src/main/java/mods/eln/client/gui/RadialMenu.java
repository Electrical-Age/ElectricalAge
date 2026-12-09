package mods.eln.client.gui;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/**
 * A radial menu centred on the screen, for a held tool's modes (first: the chisel's brush, client/ChiselRadial).
 * Rings of segments round a centre; each segment picks one choice. Opened while a key is held: releasing the key
 * picks the segment under the mouse and commits; a click picks a segment and stays open while the key is held (so one
 * opening can set a choice on every ring), otherwise commits. A click on the centre commits, Esc cancels. Opened by a
 * tap (key already up): clicks pick and commit; pressing the key again commits.
 * <p>
 * Labels too wide for their segment are drawn smaller, the same scale for the whole ring (fitRing), split onto two
 * lines at a space where that lets them be larger. A segment may carry a tint (the Toolbag's kinds): its fill, hover
 * and current shades come from it (shades), within a band of luminance that keeps white text readable; untinted
 * segments keep the grey and green of COL_RING .. COL_CURRENT_HOVER.
 */
public class RadialMenu extends Screen {
    /** One choice: its label, whether it is the current choice (highlighted), what picking it does, and its tint
     *  (0xRRGGBB from tint(), or NO_TINT). */
    public record Segment(Component label, BooleanSupplier current, Runnable pick, int tint) {
        public Segment(Component label, BooleanSupplier current, Runnable pick) {
            this(label, current, pick, NO_TINT);
        }
    }

    public static final int NO_TINT = -1;

    /** Radii (GUI pixels): the centre disc, the gap between rings, a ring's width. */
    static final int CENTRE = 22, GAP = 3, RING = 34;
    static final int COL_RING = 0x90101010, COL_HOVER = 0xB0505050, COL_CURRENT = 0xA0285A28, COL_CURRENT_HOVER = 0xC0408040,
        COL_CENTRE = 0xA0000000, COL_TEXT = 0xFFFFFFFF, COL_TEXT_DIM = 0xFFB0B0B0;
    /** A tinted segment's label when not current (lighter than COL_TEXT_DIM: its fills are lighter than COL_RING). */
    static final int COL_TEXT_DIM_TINTED = 0xFFD0D0D0;
    /**
     * Tints: relative luminance (WCAG) of the darkest and lightest fill a tint() gives; hover and current add to it.
     * Up to 0.12 (hover on the lightest) white text keeps 6:1 opaque and 4.4:1 over a white sky at TINT_ALPHA_LIT,
     * as good as the grey ring's; the HSL saturation is TINT_SATURATION at most (low: Baughn, "we don't want to make
     * it harder to read").
     */
    static final double TINT_DARK = 0.025, TINT_LIGHT = 0.07, TINT_HOVER = 0.05, TINT_CURRENT = 0.03, TINT_OUTLINE = 0.45;
    static final float TINT_SATURATION = 30;
    static final int TINT_ALPHA = 0xC8, TINT_ALPHA_LIT = 0xD8;
    /** Label fitting: the font's line height, the clearance kept from a segment's edges, the smallest scale. */
    static final int LINE = 9;
    static final double FIT_MARGIN = 1, MIN_SCALE = 0.5;
    /** shades() by tint (colourAt asks for every pixel; client thread). */
    static final Map<Integer, int[]> SHADES = new HashMap<>();

    final List<List<Segment>> rings;
    final Supplier<Component> centre;
    final KeyMapping holdKey;
    final Runnable commit;
    boolean held;
    /** Clicks on the rings pick and stay open (the centre, or a pick that calls commitAndClose, takes the choices):
     *  rings whose choices depend on each other, as the Toolbag's. Off for the chisel. */
    boolean stayOpen;
    double mouseX, mouseY;
    /** fitRing's answers by ring, labels and smallest scale (they change only when a ring is refilled). */
    final Map<String, List<Label>> fitted = new HashMap<>();

    /**
     * rings: innermost first, segment 0 of each centred at the top and going clockwise. centre: the text in the middle
     * (the choices so far). held: opened while holdKey is down. commit: runs once when the choices are taken.
     */
    public RadialMenu(Component title, List<List<Segment>> rings, Supplier<Component> centre, KeyMapping holdKey, boolean held, Runnable commit) {
        super(title);
        this.rings = rings;
        this.centre = centre;
        this.holdKey = holdKey;
        this.held = held;
        this.commit = commit;
    }

    /** The same, a click on a ring picking without closing (stayOpen). */
    public RadialMenu(Component title, List<List<Segment>> rings, Supplier<Component> centre, KeyMapping holdKey, Runnable commit, boolean stayOpen) {
        this(title, rings, centre, holdKey, false, commit);
        this.stayOpen = stayOpen;
    }

    /** Take the choices so far and close (a pick that completes them). */
    public void commitAndClose() {
        commit.run();
        onClose();
    }

    static int inner(int ring) {
        return CENTRE + GAP + ring * (RING + GAP);
    }

    /** The radius of a ring's middle, where its labels go when they fit. */
    public static double mid(int ring) {
        return inner(ring) + RING / 2.0;
    }

    /** The outer radius of the outermost of that many rings. */
    public static int outer(int rings) {
        return inner(rings - 1) + RING;
    }

    /**
     * The ring and segment at (dx, dy) from the centre (screen axes, y down), given each ring's segment count:
     * {ring, segment}, ring -1 = the centre; null between rings or outside. Segment i of n spans the angle
     * (i - 1/2 .. i + 1/2) * 360/n clockwise from the top.
     */
    public static int[] at(double dx, double dy, int[] counts) {
        double r = Math.sqrt(dx * dx + dy * dy);
        if (r < CENTRE) return new int[]{-1, 0};
        for (int k = 0; k < counts.length; k++) {
            if (r < inner(k) || r >= inner(k) + RING || counts[k] == 0) continue;
            double step = 2 * Math.PI / counts[k];
            double a = Math.atan2(dx, -dy) + step / 2;
            a = (a % (2 * Math.PI) + 2 * Math.PI) % (2 * Math.PI);
            return new int[]{k, Math.min(counts[k] - 1, (int) (a / step))};
        }
        return null;
    }

    /** Each ring's segment count. */
    int[] counts() {
        return counts(rings);
    }

    public static int[] counts(List<List<Segment>> rings) {
        int[] c = new int[rings.size()];
        for (int k = 0; k < c.length; k++) c[k] = rings.get(k).size();
        return c;
    }

    int[] hovered() {
        return at(mouseX - width / 2.0, mouseY - height / 2.0, counts());
    }

    @Override
    protected void init() {
        mouseX = width / 2.0;
        mouseY = height / 2.0;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** No blur or dimming: the world stays visible round the menu (subtitles still drawn, as Screen does). */
    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        minecraft.gui.hud.extractDeferredSubtitles();
    }

    @Override
    public void mouseMoved(double x, double y) {
        mouseX = x;
        mouseY = y;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float a) {
        mouseX = mx;
        mouseY = my;
        int cx = width / 2, cy = height / 2, outer = outer(rings.size());
        int[] counts = counts(), hover = hovered();
        // the rings, a row of spans at a time (GuiGraphicsExtractor only fills rectangles); 1-pixel gaps between segments
        for (int y = -outer; y < outer; y++) {
            int runStart = -outer, runCol = 0;
            for (int x = -outer; x <= outer; x++) {
                int col = x == outer ? 0 : colourAt(rings, x + 0.5, y + 0.5, counts, hover);
                if (col != runCol) {
                    if (runCol != 0) g.fill(cx + runStart, cy + y, cx + x, cy + y + 1, runCol);
                    runStart = x;
                    runCol = col;
                }
            }
        }
        double minScale = Math.max(MIN_SCALE, 1.0 / minecraft.getWindow().getGuiScale());   // (under a screen pixel a font pixel: unreadable)
        for (int k = 0; k < rings.size(); k++) {
            var ring = rings.get(k);
            double mid = mid(k);
            List<Label> labels = labels(k, font::width, minScale);
            for (int i = 0; i < ring.size(); i++) {
                double ang = i * 2 * Math.PI / ring.size();
                var s = ring.get(i);
                Label l = labels.get(i);
                int col = textColour(s);
                if (l.scale() == 1 && l.lines().size() == 1 && l.radius() == mid) {   // (as it fits: drawn as always)
                    g.centeredText(font, s.label(), cx + (int) Math.round(mid * Math.sin(ang)), cy - (int) Math.round(mid * Math.cos(ang)) - 4, col);
                    continue;
                }
                float x = (float) (cx + l.radius() * Math.sin(ang)), top = (float) (cy - l.radius() * Math.cos(ang) - l.height() / 2);
                for (int j = 0; j < l.lines().size(); j++) {
                    g.pose().pushMatrix();
                    g.pose().translate(x, top + (float) (j * LINE * l.scale()));
                    g.pose().scale((float) l.scale(), (float) l.scale());
                    g.centeredText(font, l.lines().size() == 1 ? s.label() : Component.literal(l.lines().get(j)), 0, 0, col);
                    g.pose().popMatrix();
                }
            }
        }
        Label c = centreLabel(centre.get().getString(), font::width, minScale);
        for (int j = 0; j < c.lines().size(); j++) {   // (at scale 1 on one line: as it always was)
            g.pose().pushMatrix();
            g.pose().translate((float) cx, (float) (c.scale() == 1 && c.lines().size() == 1 ? cy - 4 : cy - c.height() / 2 + j * LINE * c.scale()));
            g.pose().scale((float) c.scale(), (float) c.scale());
            g.centeredText(font, Component.literal(c.lines().get(j)), 0, 0, COL_TEXT);
            g.pose().popMatrix();
        }
        g.centeredText(font, title, cx, cy - outer - 12, COL_TEXT);
    }

    /** The ARGB at (x, y) from the centre of those rings (0: nothing drawn), hover the hovered {ring, segment} or null. */
    public static int colourAt(List<List<Segment>> rings, double x, double y, int[] counts, int[] hover) {
        double r = Math.sqrt(x * x + y * y);
        int[] at = at(x, y, counts);
        if (at == null) return 0;
        if (at[0] < 0) return r < CENTRE - 1 ? COL_CENTRE : 0;
        double step = 2 * Math.PI / counts[at[0]];
        if (counts[at[0]] > 1) {
            double a = Math.atan2(x, -y) + step / 2;
            a = (a % step + step) % step;   // angle from the segment's start
            if (Math.min(a, step - a) * r < 1) return 0;
        }
        boolean h = hover != null && hover[0] == at[0] && hover[1] == at[1];
        var seg = rings.get(at[0]).get(at[1]);
        boolean cur = seg.current().getAsBoolean();
        if (seg.tint() == NO_TINT) return cur ? (h ? COL_CURRENT_HOVER : COL_CURRENT) : h ? COL_HOVER : COL_RING;
        int[] sh = SHADES.computeIfAbsent(seg.tint(), RadialMenu::shades);
        if (cur) {   // (the current one also gets a light rim, in any hue)
            double a = Math.atan2(x, -y) + step / 2;
            a = (a % step + step) % step;
            double edge = Math.min(r - inner(at[0]), inner(at[0]) + RING - r);
            if (counts[at[0]] > 1) edge = Math.min(edge, Math.min(a, step - a) * r - 1);
            if (edge < 1.5) return sh[4];
        }
        return sh[cur ? (h ? 3 : 2) : h ? 1 : 0];
    }

    /** A segment's label colour: white if it is the current choice, else dimmed. */
    public static int textColour(Segment s) {
        return s.current().getAsBoolean() ? COL_TEXT : s.tint() == NO_TINT ? COL_TEXT_DIM : COL_TEXT_DIM_TINTED;
    }

    // --- tints ---

    /** The relative luminance (WCAG 2) of 0xRRGGBB. */
    public static double luminance(int rgb) {
        double y = 0, w[] = {0.2126, 0.7152, 0.0722};
        for (int c = 0; c < 3; c++) {
            double v = (rgb >> (16 - 8 * c) & 0xFF) / 255.0;
            y += w[c] * (v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4));
        }
        return y;
    }

    /** The colour of that hue (degrees) and HSL saturation (percent) with relative luminance y (0xRRGGBB). Luminance
     *  rather than lightness, so every hue's shades are equally light and the text equally readable on them. */
    static int ofLuminance(float hue, float saturation, double y) {
        double lo = 0, hi = 100;
        for (int n = 0; n < 24; n++) {
            double m = (lo + hi) / 2;
            if (luminance(hsl(hue, saturation, m)) < y) lo = m;
            else hi = m;
        }
        return hsl(hue, saturation, lo);
    }

    static int hsl(float hue, float saturation, double lightness) {
        return mods.eln.misc.HSLColor.Companion.toRGB(hue, saturation, (float) lightness, 1f).getRGB() & 0xFFFFFF;
    }

    /**
     * A segment tint: hue (degrees) at shade t, 0 the darkest (TINT_DARK) to 1 the lightest (TINT_LIGHT), with the
     * saturation given (percent, at most TINT_SATURATION).
     */
    public static int tint(float hue, float saturation, double t) {
        t = mods.eln.misc.Utils.limit(t, 0, 1);
        return ofLuminance(hue, Math.min(saturation, TINT_SATURATION), TINT_DARK + t * (TINT_LIGHT - TINT_DARK));
    }

    /** Shade i of n of a hue, darkest first (one alone: the middle shade). */
    public static int tint(float hue, int i, int n) {
        return tint(hue, TINT_SATURATION, n <= 1 ? 0.5 : (double) i / (n - 1));
    }

    /** A colour's tint (0xRRGGBB): its hue, its saturation up to TINT_SATURATION, its luminance put in the tint band
     *  (black the darkest, white the lightest). */
    public static int tintOf(int rgb) {
        float[] hsl = mods.eln.misc.HSLColor.Companion.fromRGB(new java.awt.Color(rgb & 0xFFFFFF));
        return tint(hsl[0], hsl[1], Math.sqrt(luminance(rgb)));   // (sqrt: dark dyes apart, not all at the bottom)
    }

    /** A tint's ARGB fills: plain, hovered, current, current and hovered; then the current one's rim. */
    static int[] shades(int tint) {
        float[] hsl = mods.eln.misc.HSLColor.Companion.fromRGB(new java.awt.Color(tint & 0xFFFFFF));
        double y = luminance(tint);
        int plain = TINT_ALPHA << 24 | tint;
        int hover = TINT_ALPHA_LIT << 24 | ofLuminance(hsl[0], hsl[1], y + TINT_HOVER);
        int current = TINT_ALPHA_LIT << 24 | ofLuminance(hsl[0], hsl[1], y + TINT_CURRENT);
        int both = TINT_ALPHA_LIT << 24 | ofLuminance(hsl[0], hsl[1], y + TINT_CURRENT + TINT_HOVER / 2);
        int rim = 0xF0000000 | ofLuminance(hsl[0], hsl[1], TINT_OUTLINE);
        return new int[]{plain, hover, current, both, rim};
    }

    // --- fitting labels ---

    /** A label as drawn: its lines, their scale, and the radius of their centre. */
    public record Label(List<String> lines, double scale, double radius) {
        /** Its height on screen (GUI pixels). */
        public double height() {
            return (lines.size() * LINE - 1) * scale;
        }
    }

    /** A ring's label texts. */
    public static List<String> texts(List<Segment> ring) {
        List<String> texts = new ArrayList<>();
        for (var s : ring) texts.add(s.label().getString());
        return texts;
    }

    /** Ring k's labels as fitRing lays them out (cached). */
    List<Label> labels(int k, ToIntFunction<String> width, double minScale) {
        List<String> texts = texts(rings.get(k));
        String key = k + "|" + minScale + "|" + String.join("\n", texts);
        if (fitted.size() > 64) fitted.clear();
        return fitted.computeIfAbsent(key, x -> fitRing(texts, width, k, minScale));
    }

    /** The centre text as fitCentre lays it out (cached). */
    Label centreLabel(String text, ToIntFunction<String> width, double minScale) {
        String key = "centre|" + minScale + "|" + text;
        if (fitted.size() > 64) fitted.clear();
        return fitted.computeIfAbsent(key, x -> List.of(fitCentre(text, width, minScale))).get(0);
    }

    /**
     * The centre text laid out inside the centre disc, FIT_MARGIN clear of its rim: at the largest scale up to 1 (not
     * under minScale) on one line, or on two where that is larger: split at the newline in the text (its natural
     * break: "1.5 mm²" / "20 bl"), or at the space that makes the wider line narrowest if that is larger still
     * ("9999 bl" / "at 1.25"). The newline reads as a space. Radius 0: centred.
     */
    public static Label fitCentre(String text, ToIntFunction<String> width, double minScale) {
        int nl = text.indexOf('\n');
        String flat = text.replace('\n', ' ');
        List<List<String>> ways = new ArrayList<>(layouts(flat, width));
        if (nl >= 0) ways.add(1, List.of(text.substring(0, nl), text.substring(nl + 1)));   // (before the other split: ties go to it)
        double room = CENTRE - 1 - FIT_MARGIN, bestS = -1;   // (the disc is drawn to CENTRE - 1)
        List<String> best = ways.get(0);
        for (var l : ways) {
            int w = 0;
            for (String line : l) w = Math.max(w, width.applyAsInt(line));
            double h = l.size() * LINE - 1, s = Math.min(1, room / Math.hypot(w / 2.0, h / 2.0));   // (the corners reach farthest)
            if (s > bestS + 1e-9) {
                bestS = s;
                best = l;
            }
        }
        return new Label(best, mods.eln.misc.Utils.limit(bestS, minScale, 1), 0);
    }

    /**
     * Whether a box w x h (GUI pixels) centred at radius r on the middle of segment i of n of ring k lies inside the
     * segment, FIT_MARGIN clear of its edges (points along its outline: the ring's inner edge is concave).
     */
    static boolean fits(double w, double h, double r, int k, int i, int n) {
        double ang = i * 2 * Math.PI / n, half = Math.PI / n, cxs = r * Math.sin(ang), cys = -r * Math.cos(ang);
        double lo = inner(k) + FIT_MARGIN, hi = inner(k) + RING - FIT_MARGIN;
        int steps = 8;
        for (int e = 0; e < 4; e++)
            for (int j = 0; j < steps; j++) {
                double t = (double) j / steps, px, py;
                switch (e) {
                    case 0 -> { px = -w / 2 + t * w; py = -h / 2; }
                    case 1 -> { px = w / 2; py = -h / 2 + t * h; }
                    case 2 -> { px = w / 2 - t * w; py = h / 2; }
                    default -> { px = -w / 2; py = h / 2 - t * h; }
                }
                double x = cxs + px, y = cys + py, d = Math.sqrt(x * x + y * y);
                if (d < lo || d > hi) return false;
                if (n > 1) {
                    double off = Math.atan2(x, -y) - ang;   // (from the segment's middle, in -pi .. pi)
                    off = Math.IEEEremainder(off, 2 * Math.PI);
                    double left = half - Math.abs(off);
                    if (left < 0 || left < Math.PI / 2 && d * Math.sin(left) < FIT_MARGIN) return false;
                }
            }
        return true;
    }

    /** The largest scale up to 1 at which lines of that width (font pixels) fit at radius r (0 if none). */
    static double scaleAt(double w, int lines, double r, int k, int i, int n) {
        double h = lines * LINE - 1;
        if (fits(w, h, r, k, i, n)) return 1;
        double lo = 0, hi = 1;
        for (int it = 0; it < 12; it++) {
            double m = (lo + hi) / 2;
            if (fits(w * m, h * m, r, k, i, n)) lo = m;
            else hi = m;
        }
        return lo;
    }

    /** The ways to write a label: on one line, or on two split at the space that makes the wider line narrowest. */
    static List<List<String>> layouts(String text, ToIntFunction<String> width) {
        List<List<String>> out = new ArrayList<>();
        out.add(List.of(text));
        List<String> best = null;
        int bestW = Integer.MAX_VALUE;
        for (int p = text.indexOf(' '); p > 0; p = text.indexOf(' ', p + 1)) {
            String a = text.substring(0, p), b = text.substring(p + 1);
            int w = Math.max(width.applyAsInt(a), width.applyAsInt(b));
            if (!b.isEmpty() && w < bestW) {
                bestW = w;
                best = List.of(a, b);
            }
        }
        if (best != null) out.add(best);
        return out;
    }

    /** {scale, radius}: a layout's largest scale (up to 1) anywhere across the ring, at the radius nearest the middle. */
    static double[] best(List<String> lines, ToIntFunction<String> width, int k, int i, int n) {
        int w = 0;
        for (String l : lines) w = Math.max(w, width.applyAsInt(l));
        double mid = mid(k), bestS = -1, bestR = mid;
        for (int d = 0; d <= 2 * RING; d++) {   // (outwards and inwards from the middle by half pixels)
            double r = mid + (d % 2 == 0 ? d / 4.0 : -(d + 1) / 4.0);
            double s = scaleAt(w, lines.size(), r, k, i, n);
            if (s > bestS + 1e-9) {
                bestS = s;
                bestR = r;
            }
            if (bestS >= 1) break;
        }
        return new double[]{bestS, bestR};
    }

    /** The radius nearest the middle where the lines fit at that scale, else NaN. */
    static double radiusFor(List<String> lines, ToIntFunction<String> width, double scale, int k, int i, int n) {
        int w = 0;
        for (String l : lines) w = Math.max(w, width.applyAsInt(l));
        double mid = mid(k), h = (lines.size() * LINE - 1) * scale;
        for (int d = 0; d <= 2 * RING; d++) {
            double r = mid + (d % 2 == 0 ? d / 4.0 : -(d + 1) / 4.0);
            if (fits(w * scale, h, r, k, i, n)) return r;
        }
        return Double.NaN;
    }

    /**
     * Ring k's labels (texts, segment i centred at i/n of a turn from the top) laid out to fit: the whole ring at one
     * scale, the largest up to 1 at which every label fits on one line or split on two, but not under minScale (a
     * label that fits nowhere then overflows, at minScale). Each label is on one line if it fits so, at the radius
     * nearest the ring's middle. width: a string's width in font pixels.
     */
    public static List<Label> fitRing(List<String> texts, ToIntFunction<String> width, int k, double minScale) {
        int n = texts.size();
        List<List<List<String>>> ways = new ArrayList<>();
        double scale = 1;
        for (int i = 0; i < n; i++) {
            var ls = layouts(texts.get(i), width);
            ways.add(ls);
            double s = 0;
            for (var l : ls) s = Math.max(s, best(l, width, k, i, n)[0]);
            scale = Math.min(scale, s);
        }
        scale = mods.eln.misc.Utils.limit(scale, minScale, 1);
        List<Label> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Label pick = null;
            for (var l : ways.get(i)) {
                double r = radiusFor(l, width, scale, k, i, n);
                if (!Double.isNaN(r)) {
                    pick = new Label(l, scale, r);
                    break;
                }
            }
            if (pick == null) {   // (fits nowhere at minScale: the layout and place it overflows least)
                List<String> bestL = ways.get(i).get(0);
                double[] b = best(bestL, width, k, i, n);
                for (var l : ways.get(i)) {
                    double[] c = best(l, width, k, i, n);
                    if (c[0] > b[0]) {
                        b = c;
                        bestL = l;
                    }
                }
                pick = new Label(bestL, scale, b[1]);
            }
            out.add(pick);
        }
        return out;
    }

    /** Picks the segment under the mouse (if any), commits and closes. */
    void finish() {
        int[] h = hovered();
        if (h != null && h[0] >= 0) rings.get(h[0]).get(h[1]).pick().run();
        commit.run();
        onClose();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (holdKey.matchesMouse(e)) {
            if (!held) finish();   // (as keyPressed: the key bound to a mouse button)
            return true;
        }
        if (e.button() != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) return false;   // (26.3: left is 1, AdventurAgent)
        int[] h = at(e.x() - width / 2.0, e.y() - height / 2.0, counts());
        if (h == null) return true;
        if (stayOpen && h[0] >= 0) {
            rings.get(h[0]).get(h[1]).pick().run();
            return true;
        }
        if (h[0] < 0 || !held) {
            mouseX = e.x();
            mouseY = e.y();
            finish();
        } else rings.get(h[0]).get(h[1]).pick().run();
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        if (held && holdKey.matchesMouse(e)) {
            finish();
            return true;
        }
        return super.mouseReleased(e);
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (holdKey.matches(e)) {
            if (!held) finish();   // (opened by a tap: the key again takes the choices; while held, key repeats)
            return true;
        }
        return super.keyPressed(e);
    }

    @Override
    public boolean keyReleased(KeyEvent e) {
        if (held && holdKey.matches(e)) {
            finish();
            return true;
        }
        return super.keyReleased(e);
    }
}
