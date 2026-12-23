package mods.eln.robotics.computer.screen;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The whole screen composed in character cells (each cell's code point, ink and paper, ARGB): the desk, the windows
 * back to front with their frames and title rows, their elements, a requester, and the screen bar on row 0. The
 * monitor paints exactly this; the computer's screen draws it too, with what only its own player has (a half-typed
 * line, scrolling) given by a {@link Local}, and overlays (the cursor, menus, a drag) on top.
 * <p>
 * Frames use the game font's box-drawing glyphs: a window's title row has the close box (■) at its left end and the
 * depth box (▒) at its right; its bottom right corner is the size handle (╝).
 */
public final class SceneCells {
    // a window's contents (the desk, bar, frames and buttons follow the scene's Pens)
    public static final int PAPER = 0xFF101418, INK = 0xFFE6E6E6, PROMPT = 0xFF8FB0FF, BUSY = 0xFFE0C060,
        LIST = 0xFF181C22, LIST_INK = 0xFFD0D0D0, RAW = 0xFF0C0E10, BOX = 0xFF404040, EDITOR = 0xFF1C1D22;
    /** The pen set this scene draws with (Pens): desk, bar, titles, buttons, requesters; the colours above are contents'. */
    public Pens pens = Pens.DEFAULT;
    public static final int CLOSE = '■', DEPTH = '▒', SIZE = '╝', ICONIFY = '▄';
    /** The system menu's title, first on the menu bar (Baughn 1572655325104832613). */
    public static final String SYSTEM_MENU = "Dynamo";

    /** What only one player's display has, for the cells it composes (the monitor has none of it). */
    public interface Local {
        /** A line's text as this player is editing it (after the prompt), or null: none. */
        default String lineText(int win, int id) {
            return null;
        }

        /** How far this player scrolled a log back, or a list down. */
        default int scroll(int win, int id) {
            return 0;
        }

        /** An editor this display draws itself (a widget): its cells are left as paper. */
        default boolean ownEditor(int win, int id) {
            return false;
        }

        /** The text of an editor this display holds but isn't drawing just now (under an open menu), or null. */
        default String editorText(int win, int id) {
            return null;
        }

        /** Is this icon selected on this display ("w/id" for a desk icon, "min/w" for a minimised window's)? */
        default boolean selected(String key) {
            return false;
        }

        /** The clock at the menu bar's right end ("" for none). */
        default String clock() {
            return "";
        }
    }

    /**
     * A picture stretched over cells (x, y, cw, ch), drawn only on the cells that are owner's (a window, the desk) and
     * inside the clip [x0, x1) x [y0, y1) (its window's content).
     */
    public record Image(int owner, int x, int y, int cw, int ch, Scene.Pixmap pixmap, int x0, int y0, int x1, int y1) {
        /** Is cell (cx, cy) one this picture shows on? */
        public boolean shows(SceneCells c, int cx, int cy) {
            return cx >= x && cy >= y && cx < x + cw && cy < y + ch && cx >= x0 && cy >= y0 && cx < x1 && cy < y1
                && cx >= 0 && cy >= 0 && cx < c.w && cy < c.h
                && (owner == OWNER_DESK ? c.deskOwners.contains(c.owner[cy * c.w + cx]) : c.owner[cy * c.w + cx] == owner);
        }
    }

    void image(int x, int y, int cw, int ch, Scene.Pixmap pic) {
        images.add(new Image(painting, x, y, cw, ch, pic, cx0, cy0, Math.min(cx1, w), Math.min(cy1, h)));
    }

    /** The pictures, in the order drawn (the desk's first). */
    public final List<Image> images = new ArrayList<>();
    /** Owners the desk's picture shows under: the desk, and backdrop windows (their icons stand on the picture). */
    public final java.util.Set<Integer> deskOwners = new java.util.HashSet<>(List.of(OWNER_DESK));

    public static final Local NONE = new Local() {
    };

    public final int w, h;
    public final int[] glyph, ink, paper;
    /** Whose each cell is: a window's id, OWNER_DESK or OWNER_BAR (a display shades only what shows of a window). */
    public final int[] owner;
    public static final int OWNER_DESK = -1, OWNER_BAR = -2;
    int painting = OWNER_DESK;
    Map<Integer, Scene.Pixmap> pixmaps;

    public SceneCells(int w, int h) {
        this.w = w;
        this.h = h;
        glyph = new int[w * h];
        ink = new int[w * h];
        paper = new int[w * h];
        owner = new int[w * h];
        java.util.Arrays.fill(owner, OWNER_DESK);
        java.util.Arrays.fill(paper, pens.desk());
        java.util.Arrays.fill(glyph, ' ');
    }

    /** The screen as everyone sees it. */
    public static SceneCells of(Scene s) {
        return of(s, NONE, s.active);
    }

    /** The screen with one display's own state, and its idea of the active window. */
    public static SceneCells of(Scene s, Local local, int active) {
        SceneCells c = new SceneCells(s.w, s.h);
        c.pens = Pens.of(s.pens);
        java.util.Arrays.fill(c.paper, c.pens.desk());   // (the constructor laid the default desk)
        c.pixmaps = s.pixmaps;
        Scene.Pixmap back = s.pixmaps.get(s.backdrop);
        if (back != null) c.images.add(new Image(OWNER_DESK, 0, 1, s.w, s.h - 1, back, 0, 1, s.w, s.h));
        // backdrops, then the minimised windows' icons on the desk, then the other windows
        for (int id : s.order) {
            Scene.Window win = s.windows.get(id);
            if (win != null && !win.minimized && win.has("backdrop")) c.window(id, win, id == active, local);
        }
        for (int id : s.minimizedOrder()) c.minimized(s, id, local);
        for (int id : s.order) {
            Scene.Window win = s.windows.get(id);
            if (win != null && !win.minimized && !win.has("backdrop")) c.window(id, win, id == active, local);
        }
        c.bar(s, active, local);
        return c;
    }

    /** Owner value of a minimised window's icon (not its window: it isn't drawn). */
    public static int iconOwner(int wid) {
        return -1000 - wid;
    }

    /** A minimised window's icon at its slot on the desk: its picture, and its title under it. */
    void minimized(Scene s, int id, Local local) {
        Scene.Window win = s.windows.get(id);
        int[] at = s.iconSlot(id);
        if (win == null || at == null) return;
        unclip();
        painting = iconOwner(id);
        iconAt(at[0], at[1], win.title, s.pixmaps.getOrDefault(win.icon, Scene.WINDOW_ICON), local.selected("min/" + id), true);
    }

    /**
     * An icon at cell (x, y): its picture in the 4 x 3 cells from (x + 1, y), its label under it, centred in 6 cells
     * (the label stands on its own paper, so it reads over a picture; selected, it is inverted).
     */
    void iconAt(int x, int y, String label, Scene.Pixmap pic, boolean selected, boolean ownPaper) {
        for (int yy = y; yy < y + 3; yy++)
            for (int xx = x + 1; xx < x + 5; xx++)
                if (in(xx, yy)) owner[yy * w + xx] = painting;
        if (pic != null) image(x + 1, y, 4, 3, pic);
        // (a label may reach a cell past the icon on each side: "Calculator" reads as "Calculat")
        String l = label.length() > Scene.ICON_W + 2 ? label.substring(0, Scene.ICON_W + 2) : label;
        int lx = x + Math.floorDiv(Scene.ICON_W - l.length(), 2);
        fill(lx, y + 3, l.length(), 1, selected ? INK : PAPER);
        text(l, lx, y + 3, l.length(), selected ? PAPER : INK);
    }

    public int at(int x, int y) {
        return glyph[y * w + x];
    }

    // ---- painting, clipped to a rectangle (the window being drawn)

    int cx0, cy0, cx1 = Integer.MAX_VALUE, cy1 = Integer.MAX_VALUE;

    void clip(int x, int y, int cw, int ch) {
        cx0 = Math.max(0, x);
        cy0 = Math.max(0, y);
        cx1 = Math.min(w, x + cw);
        cy1 = Math.min(h, y + ch);
    }

    void unclip() {
        cx0 = 0;
        cy0 = 0;
        cx1 = w;
        cy1 = h;
    }

    boolean in(int x, int y) {
        return x >= cx0 && y >= cy0 && x < cx1 && y < cy1 && x < w && y < h;
    }

    void put(int x, int y, int cp, int colour) {
        if (!in(x, y)) return;
        glyph[y * w + x] = cp;
        ink[y * w + x] = colour;
    }

    /** Text from cell (x, y), at most max cells; spaces leave the paper alone. */
    void text(String s, int x, int y, int max, int colour) {
        for (int k = 0, c = 0; k < s.length() && c < max; c++) {
            int cp = s.codePointAt(k);
            k += Character.charCount(cp);
            put(x + c, y, cp, colour);
        }
    }

    void fill(int x, int y, int fw, int fh, int colour) {
        for (int yy = y; yy < y + fh; yy++)
            for (int xx = x; xx < x + fw; xx++)
                if (in(xx, yy)) {
                    paper[yy * w + xx] = colour;
                    glyph[yy * w + xx] = ' ';
                    owner[yy * w + xx] = painting;
                }
    }

    // ---- the screen bar, windows, requesters

    /** The menu bar: the system menu, the active window's menus, the screen's title after them, the clock at the end. */
    void bar(Scene s, int active, Local local) {
        unclip();
        painting = OWNER_BAR;
        fill(0, 0, w, 1, pens.bar());
        List<String> titles = menuTitles(s, active);
        int x = 1;
        for (String t : titles) {
            text(t, x, 0, w - x, pens.barText());
            x += t.length() + 2;
        }
        String clock = local.clock();
        if (!s.title.isEmpty() && x + s.title.length() + clock.length() + 2 < w) text(s.title, x + 1, 0, w - x, pens.titleIdle());
        // (the clock stands clear of the corner, where inventory mods draw their buttons on the panel)
        if (!clock.isEmpty()) text(clock, w - clock.length() - 9, 0, clock.length(), pens.barText());
    }

    /** The menu bar's titles: the system menu, then the active window's (each menu's first entry). */
    public static List<String> menuTitles(Scene s, int active) {
        List<String> out = new ArrayList<>();
        out.add(SYSTEM_MENU);
        Scene.Window win = s.windows.get(active);
        if (win != null)
            for (Object o : win.menus) if (o instanceof List<?> l && !l.isEmpty()) out.add(String.valueOf(l.get(0)));
        return out;
    }

    /** Menu title k's first cell on the bar (titles from cell 1, two cells apart). */
    public static int menuX(List<String> titles, int k) {
        int x = 1;
        for (int i = 0; i < k; i++) x += titles.get(i).length() + 2;
        return x;
    }

    void window(int id, Scene.Window win, boolean active, Local local) {
        int[] o = win.outer();
        painting = id;
        clip(o[0], o[1], o[2], o[3]);
        // (a framed window's border is its title's colour all round, as the period's desks had it; a display bevels it;
        // a backdrop is the desk itself: its picture shows through)
        if (win.has("backdrop")) deskOwners.add(id);
        else fill(o[0], o[1], o[2], o[3], win.framed() ? (active ? pens.titleActive() : pens.titleIdle()) : PAPER);
        if (win.framed()) {
            int x0 = win.x - 1, x1 = win.x + win.cw, y0 = win.y - 1, y1 = win.y + win.ch;
            fill(win.x, win.y, win.cw, win.ch, PAPER);
            int tink = active ? pens.titleActiveText() : pens.titleIdleText();
            put(x0, y0, win.has("close") ? CLOSE : ' ', tink);
            put(x1, y0, win.has("depth") ? DEPTH : ' ', tink);
            if (win.has("iconify")) put(x1 - 1, y0, ICONIFY, tink);
            String t = win.title;
            int room = win.cw - (win.has("iconify") ? 2 : 1);
            text(t.length() > room ? t.substring(0, Math.max(0, room)) : t, win.x + 1, y0, room, tink);
            if (win.has("size")) put(x1, y1, SIZE, tink);
        }
        clip(win.x, win.y, win.cw, win.ch);
        for (Map.Entry<Integer, Scene.Element> en : win.elements.entrySet()) draw(id, en.getKey(), en.getValue(), win, local);
        if (win.ask != null) ask(win);
        unclip();
    }

    /** A requester's box over its window: [x, y, w, h] in cells, and each button's [x, w] on its last row. */
    public static int[][] askLayout(Scene.Window win) {
        List<Object> m = win.ask;
        String title = Form.str(m, 3, ""), body = Form.str(m, 4, "");
        List<String> buttons = buttons(m);
        String[] lines = body.split("\n", -1);
        int bw = 0;
        for (String b : buttons) bw += b.length() + 4;
        int inner = Math.max(title.length() + 2, bw);
        for (String l : lines) inner = Math.max(inner, l.length() + 2);
        inner = Math.min(inner, win.cw - 2);
        int bh = Math.max(3, Math.min(lines.length + 4, win.ch));   // (in a low window the text gives way, not the buttons)
        int x = win.x + Math.max(0, (win.cw - inner - 2) / 2), y = win.y + (win.ch < 3 ? -1 : (win.ch - bh) / 2);
        int[][] out = new int[1 + buttons.size()][];
        out[0] = new int[]{x, y, inner + 2, bh};
        int bx = x + 1 + Math.max(0, (inner - bw) / 2) + 1;
        for (int i = 0; i < buttons.size(); i++) {
            out[1 + i] = new int[]{bx, buttons.get(i).length() + 2};
            bx += buttons.get(i).length() + 4;
        }
        return out;
    }

    public static List<String> buttons(List<Object> m) {
        List<String> out = new ArrayList<>();
        if (m.size() > 5 && m.get(5) instanceof List<?> l) for (Object o : l) if (o instanceof String s) out.add(s);
        if (out.isEmpty()) out.add("OK");
        return out;
    }

    /** This window's pictures so far (a backdrop's: the desk's too) no longer show in a box: each is left as the up to four parts around it. */
    void hidePictures(int x, int y, int bw, int bh) {
        List<Image> before = new ArrayList<>(images);
        images.clear();
        for (Image i : before) {
            if (i.owner != painting && !(i.owner == OWNER_DESK && deskOwners.contains(painting))) {
                images.add(i);
                continue;
            }
            int top = Math.max(i.y0, y), bottom = Math.min(i.y1, y + bh);
            part(i, i.x0, i.y0, i.x1, Math.min(i.y1, y));
            part(i, i.x0, top, Math.min(i.x1, x), bottom);
            part(i, Math.max(i.x0, x + bw), top, i.x1, bottom);
            part(i, i.x0, Math.max(i.y0, y + bh), i.x1, i.y1);
        }
    }

    /** Picture i in [x0, x1) x [y0, y1) only, if any of it is there. */
    private void part(Image i, int x0, int y0, int x1, int y1) {
        if (Math.max(x0, i.x) < Math.min(x1, i.x + i.cw) && Math.max(y0, i.y) < Math.min(y1, i.y + i.ch))
            images.add(new Image(i.owner, i.x, i.y, i.cw, i.ch, i.pixmap, x0, y0, x1, y1));
    }

    void ask(Scene.Window win) {
        int[][] lay = askLayout(win);
        // (a crashed program's is red in every pen set: Baughn 2026-12-23)
        boolean fault = win.ask.size() > 6 && win.ask.get(6) instanceof Form.Keyword k && k.name().equals("fault");
        int paper = fault ? 0xFF9A2A22 : pens.ask(), ink = fault ? 0xFFF4F0E6 : pens.askText(), button = fault ? 0xFFB8564A : pens.askButton();
        int x = lay[0][0], y = lay[0][1], bw = lay[0][2], bh = lay[0][3];
        hidePictures(x, y, bw, bh);
        fill(x, y, bw, bh, paper);
        put(x, y, '╔', ink);
        put(x + bw - 1, y, '╗', ink);
        put(x, y + bh - 1, '╚', ink);
        put(x + bw - 1, y + bh - 1, '╝', ink);
        for (int xx = x + 1; xx < x + bw - 1; xx++) {
            put(xx, y, '═', ink);
            put(xx, y + bh - 1, '═', ink);
        }
        for (int yy = y + 1; yy < y + bh - 1; yy++) {
            put(x, yy, '║', ink);
            put(x + bw - 1, yy, '║', ink);
        }
        String title = Form.str(win.ask, 3, "");
        if (!title.isEmpty()) text(" " + title + " ", x + 1, y, bw - 2, ink);
        String[] lines = Form.str(win.ask, 4, "").split("\n", -1);
        for (int i = 0; i < Math.min(lines.length, bh - 3); i++) text(lines[i], x + 2, y + 1 + i, bw - 4, ink);
        List<String> b = buttons(win.ask);
        for (int i = 0; i < b.size(); i++) {
            int[] at = lay[1 + i];
            fill(at[0], y + bh - 2, at[1], 1, button);
            text(" " + b.get(i) + " ", at[0], y + bh - 2, at[1], ink);
        }
    }

    void draw(int wid, int id, Scene.Element e, Scene.Window win, Local local) {
        List<Object> m = e.msg;
        int x = win.x + e.x(win), y = win.y + e.y(win);
        switch (e.kind) {
            case "box" -> fill(x, y, e.size(5, win, 1), e.size(6, win, 1), colour(m.size() > 7 ? m.get(7) : null, BOX));
            case "text" -> {
                String s = Form.str(m, 6, "");
                if (m.size() > 7 && m.get(7) != null) fill(x, y, s.codePointCount(0, s.length()), 1, colour(m.get(7), 0));
                text(s, x, y, win.cw - e.x(win), colour(m.size() > 5 ? m.get(5) : null, INK));
            }
            case "log" -> {
                int lw = e.size(5, win, 1), lh = e.size(6, win, 1);
                List<List<Scene.Run>> rows = new ArrayList<>();
                int need = lh + local.scroll(wid, id);
                var it = e.lines.descendingIterator();
                while (it.hasNext() && rows.size() < need) {
                    List<List<Scene.Run>> wrapped = wrap(it.next(), lw);
                    for (int k = wrapped.size() - 1; k >= 0 && rows.size() < need; k--) rows.add(0, wrapped.get(k));
                }
                int off = Math.max(0, Math.min(local.scroll(wid, id), Math.max(0, rows.size() - lh)));
                int first = Math.max(0, rows.size() - lh - off);
                for (int r = 0; r < lh && first + r < rows.size(); r++) {
                    int c = 0;
                    for (Scene.Run run : rows.get(first + r)) {
                        text(run.text(), x + c, y + r, lw - c, colour(Form.kw(run.colour()), INK));
                        c += run.text().codePointCount(0, run.text().length());
                    }
                }
            }
            case "line" -> {
                int lw = e.size(5, win, 1);
                String prompt = Form.str(m, 6, "");
                text(prompt, x, y, lw, PROMPT);
                String own = local.lineText(wid, id);
                int px = prompt.codePointCount(0, prompt.length());
                if (own != null) text(own, x + px, y, lw - px - 1, INK);
                if (e.busy) text("*", x + lw - 1, y, 1, BUSY);
            }
            case "button" -> {
                int bw = e.size(5, win, 4);
                String label = Form.str(m, 6, "");
                fill(x, y, bw, 1, pens.button());
                text(label, x + Math.max(0, (bw - label.length()) / 2), y, bw, 0xFFFFFFFF);
            }
            case "list" -> {
                int lw = e.size(5, win, 1), lh = e.size(6, win, 1);
                List<?> items = m.size() > 7 && m.get(7) instanceof List<?> l ? l : List.of();
                int sel = (int) Form.num(m, 8, -1);   // (the row the program marks as chosen: drawn inverted)
                int off = Math.max(0, Math.min(local.scroll(wid, id), Math.max(0, items.size() - lh)));
                fill(x, y, lw, lh, LIST);
                for (int r = 0; r < lh && off + r < items.size(); r++) {
                    boolean on = off + r == sel;
                    if (on) fill(x, y + r, lw, 1, LIST_INK);
                    text(String.valueOf(items.get(off + r)), x, y + r, lw, on ? LIST : LIST_INK);
                }
            }
            case "editor" -> {
                int ew = e.size(5, win, 1), eh = e.size(6, win, 1);
                fill(x, y, ew, eh, EDITOR);
                String own = local.editorText(wid, id);
                if (own == null && local.ownEditor(wid, id)) break;
                String[] lines = (own != null ? own : Form.str(m, 10, "")).split("\n", -1);
                for (int r = 0; r < eh - 1 && r < lines.length; r++) text(lines[r].replace('\t', ' '), x, y + r, ew, INK);
            }
            case "raw" -> fill(x, y, e.size(5, win, 1), e.size(6, win, 1), RAW);
            case "image" -> {   // (image w id x y cw ch pixmap)
                Scene.Pixmap pic = pixmaps == null ? null : pixmaps.get((int) Form.num(m, 7, 0));
                if (pic != null) image(x, y, e.size(5, win, 1), e.size(6, win, 1), pic);
            }
            case "icon" -> {   // (icon w id x y "label" pixmap): a desk icon
                Scene.Pixmap pic = pixmaps == null ? null : pixmaps.get((int) Form.num(m, 6, 0));
                iconAt(x, y, Form.str(m, 5, ""), pic == null ? Scene.WINDOW_ICON : pic, local.selected(wid + "/" + id), false);
            }
            default -> {
            }
        }
    }

    /** A screen colour by its keyword (the 16 bus colours), or dflt. */
    public static int colour(Object kw, int dflt) {
        if (!(kw instanceof Form.Keyword k)) return dflt;
        int c = mods.eln.bus.BusChannel.byName(k.name().replace('-', '_'));
        return c < 0 ? dflt : 0xFF000000 | mods.eln.bus.BusChannel.rgb(c);
    }

    /** A log line cut into rows of w cells. */
    public static List<List<Scene.Run>> wrap(List<Scene.Run> line, int w) {
        List<List<Scene.Run>> out = new ArrayList<>();
        List<Scene.Run> cur = new ArrayList<>();
        int col = 0;
        for (Scene.Run r : line) {
            String t = r.text();
            while (!t.isEmpty() && w > 0) {
                int room = w - col;
                if (room <= 0) {
                    out.add(cur);
                    cur = new ArrayList<>();
                    col = 0;
                    room = w;
                }
                int n = Math.min(room, t.length());
                cur.add(new Scene.Run(r.colour(), t.substring(0, n)));
                col += n;
                t = t.substring(n);
            }
        }
        out.add(cur);
        return out;
    }
}
