package mods.eln.robotics.computer.hw;

import mods.eln.bus.Packet;
import mods.eln.bus.PacketType;
import mods.eln.robotics.computer.screen.Form;
import mods.eln.robotics.computer.screen.Scene;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The stdlib's import, load, getline and data packets, and the Applications floppy's programs (rom/disks/applications),
 * the networked ones on two computers whose bus ports are joined by the test.
 */
class ApplicationsTest extends StdlibTest {
    static byte[] applications() throws IOException {
        try (var in = ApplicationsTest.class.getResourceAsStream("/eln/computer/disks/applications.img")) {
            assertNotNull(in, "the Applications image in the resources");
            return in.readAllBytes();
        }
    }

    void formatA() {
        m.floppy.insert(0, new Floppy(java.util.UUID.randomUUID(), null, false));
        type("(do (disk/format :a) (spit \"a:/lib.janet\" \"(defn twice [x] (* 2 x))\") :ok)");
        tick(60, ":ok\n> ");
    }

    @Test
    void importFindsFilesOnTheFloppies() {
        formatA();
        type("(import a:/lib)");
        tick(40, "\n> ");
        type("(lib/twice 21)");
        tick(20, "\n42\n> ");
    }

    @Test
    void loadDefinesIntoTheRepl() {
        formatA();
        type("(load \"a:/lib.janet\")");
        tick(40, "\n> ");
        type("(twice 4)");
        tick(20, "\n8\n> ");
    }

    @Test
    void getlineReadsTheReplsLine() {
        type("(getline \"name? \")");
        tick(5, null);
        m.editor.give(screen.submit("Ada"));
        tick(20, "@\"Ada\\n\"");
        assertTrue(out.toString().contains("name? Ada"), out.toString());
        tick(20, "\n> ");   // (the form's last busy mark covers the line getline took: the screen shows no pending line)
        type("(+ 1 2)");
        tick(20, "\n3\n> ");
    }

    @Test
    void readingStdinDoesNotHang() {
        type("(file/read stdin :line)");
        tick(20, "\nnil\n> ");
    }

    @Test
    void busHandlersEndWithTheirProcess() {
        type("(def hits @[])");
        tick(10, "\n> ");
        type("(proc/start \"p\" (fn [] (bus/on :press (fn [p] (array/push hits (p :index)))) (forever (sleep 1))))");
        tick(20, "\n2\n> ");
        m.bus.give(List.of(new Packet(0, 23, PacketType.PRESS, 4, 0)));
        tick(5, null);
        type("(length hits)");
        tick(10, "\n1\n> ");
        type("(proc/close 2)");
        tick(10, "\n> ");
        m.bus.give(List.of(new Packet(0, 23, PacketType.PRESS, 5, 0)));
        tick(5, null);
        type("(length hits)");
        tick(10, "\n1\n> ");
    }

    @Test
    void dataPacketsCarryBytes() {
        type("(bus/send 30 :data 7 \"hello\")");
        tick(10, "\ntrue\n> ");
        assertEquals(Packet.data(30, 200, 7, "hello".getBytes(StandardCharsets.UTF_8)), sent.get(0));
        type("(bus/send 30 :data 7 (string/repeat \"x\" 65))");
        tick(10, "64 bytes at most");
        tick(10, "\n> ");
        type("(bus/wait)");
        tick(3, null);
        byte[] b = new byte[64];
        for (int i = 0; i < b.length; i++) b[i] = (byte) (i + 1);
        m.bus.give(List.of(Packet.data(200, 41, 3, b)));
        tick(10, ":type :data");
        assertTrue(out.toString().contains(":index 3"), out.toString());
        assertTrue(out.toString().contains("\\x01\\x02\\x03"), out.toString());
    }

    @Test
    void dataPacketsKeepTheirWireForm() {
        Packet p = Packet.data(0, 40, 9, "a post".getBytes(StandardCharsets.UTF_8));
        assertEquals(p, Packet.decode(p.encode()));
        assertEquals(3 + 2 + 6, p.encode().length);
        assertNull(Packet.decode(new byte[]{0, 40, 9, 1, 5, 1, 2}), "a data packet shorter than it says");
        assertEquals(64, new Packet(0, 40, PacketType.DATA, 0, 0, new byte[100]).dataLength(), "cut to 64 bytes");
    }

    // ---- the programs

    /** Element id of tab t, or null. */
    static Scene.Element element(ScreenProbe s, int t, int id) {
        Scene.Window tab = s.scene.windows.get(t);
        return tab == null ? null : tab.elements.get(id);
    }

    /** A text element's text, or "". */
    static String text(ScreenProbe s, int t, int id) {
        Scene.Element e = element(s, t, id);
        return e == null || e.msg.size() < 7 ? "" : e.msg.get(6).toString();
    }

    /** Log id of tab t as text. */
    static String log(ScreenProbe s, int t, int id) {
        Scene.Element e = element(s, t, id);
        if (e == null) return "";
        StringBuilder b = new StringBuilder();
        for (List<Scene.Run> line : e.lines) {
            for (Scene.Run r : line) b.append(r.text());
            b.append('\n');
        }
        return b.toString();
    }

    /** What a failing test shows of a screen: the REPL, tab 2's texts and logs. */
    static String dump(ScreenProbe s) {
        StringBuilder b = new StringBuilder("[repl " + s.log() + "] [console " + s.console + "]");
        Scene.Window t = s.scene.windows.get(2);
        if (t != null)
            for (var en : t.elements.entrySet()) {
                String k = en.getValue().kind;
                if (k.equals("text") || k.equals("line")) b.append(" [").append(en.getKey()).append(' ').append(en.getValue().msg).append(']');
                if (k.equals("log")) b.append(" [log ").append(en.getKey()).append(' ').append(log(s, 2, en.getKey())).append(']');
            }
        return b.toString();
    }

    static byte[] event(Object... parts) {
        return (Form.print(parts) + "\n").getBytes(StandardCharsets.UTF_8);
    }

    static byte[] key(int t, int id, String k) {
        return event(new Form.Symbol("key"), (long) t, (long) id, k, 0L);
    }

    void run(int ticks) {
        for (int t = 0; t < ticks; t++) {
            m.tick();
            m.run(1_000_000);
            screen.feed(m);
            sent.addAll(m.bus.take());
        }
    }

    /** The floppy's application directory of a program: calculator is A:/Calculator.app/. */
    static String app(String file) {
        return "A:/" + (file.equals("bbs") ? "BBS" : Character.toUpperCase(file.charAt(0)) + file.substring(1)) + ".app/";
    }

    void start(String file) throws IOException {
        m.floppy.insert(0, new Floppy(java.util.UUID.randomUUID(), applications(), false));
        type("(app/launch \"" + app(file) + "\")");
        tick(40, "\n2\n> ");
    }

    /**
     * Baughn (2026-11-18): the desk is made by scanning the drives for NAME.app directories; a double-click on an
     * application's icon starts it, one of each.
     */
    @Test
    void theDeskStartsAnApplicationOnce() throws IOException {
        m.floppy.insert(0, new Floppy(java.util.UUID.randomUUID(), applications(), false));
        type("(proc/start \"desk\" run-file \"a:/startup.janet\")");
        tick(40, "\n2\n> ");
        run(60);
        var desk = screen.scene.windows.get(2);
        assertNotNull(desk, dump(screen));
        assertTrue(desk.has("backdrop"), "the desk is a backdrop");
        assertTrue(screen.scene.pixmaps.containsKey(1), "the desk's picture");
        long calc = -1;
        java.util.List<String> labels = new java.util.ArrayList<>();
        for (var en : desk.elements.entrySet())
            if (en.getValue().kind.equals("icon")) {
                String label = Form.str(en.getValue().msg, 5, "");
                labels.add(label);
                if (label.equals("Calculator")) calc = en.getKey();
            }
        assertTrue(labels.containsAll(java.util.List.of("A:", "RAM:", "Shell", "BBS", "Calculator", "Gorillas", "Snake", "Tutorial")), labels + " " + dump(screen) + " console " + screen.console);
        m.editor.give(event(new Form.Symbol("open"), 2L, calc));
        run(40);
        assertNotNull(element(screen, 3, 30), "the calculator's tape in window 3; " + dump(screen));
        m.editor.give(event(new Form.Symbol("open"), 2L, calc));
        run(20);
        assertNull(screen.scene.windows.get(4), "one calculator");
    }

    /**
     * Baughn (2026-11-22, "a little noisy"): an idle desk doesn't read the floppy; it looks again when the disk is
     * written to (an application copied on shows up) or changed.
     */
    @Test
    void anIdleDeskLeavesTheFloppyAlone() throws IOException {
        m.floppy.insert(0, new Floppy(java.util.UUID.randomUUID(), applications(), false));
        type("(proc/start \"desk\" run-file \"a:/startup.janet\")");
        tick(40, "\n2\n> ");
        run(80);
        m.floppy.takeAccess(0);
        run(200);   // (10 s: the desk's loop went round five times)
        assertFalse(m.floppy.takeAccess(0), "no reads while nothing changed");
        type("(do (disk/mkdir \"a:/Hello.app\") (spit \"a:/Hello.app/main.janet\" \"(print 1)\") :ok)");
        tick(40, ":ok\n> ");
        run(60);
        boolean shown = false;
        for (var en : screen.scene.windows.get(2).elements.entrySet())
            shown |= en.getValue().kind.equals("icon") && "Hello".equals(Form.str(en.getValue().msg, 5, ""));
        assertTrue(shown, "an application written to the disk shows up: " + dump(screen));
    }

    /** Baughn (2026-11-18): two text modes, 80 x 25 (the start) and 120 x 40; windows are kept on the screen. */
    @Test
    void theScreenHasTwoModes() throws IOException {
        type("(do (ui/mode 120 40) [ui/screen-width ui/screen-height ui/width ui/height])");
        tick(40, "(120 40 118 37)");
        run(5);
        assertEquals(120, screen.scene.w);
        assertEquals(40, screen.scene.h);
        type("(ui/mode 81 25)");
        tick(40, "the modes are");
    }

    /**
     * lashtear (2026-11-23): saving a file over 31 KB in Ed halted a two-chip computer (Janet ran out of memory), and
     * only a power cycle brought it back. Two chips, the desk, Ed on RAM:, the file typed in pieces to 33 KB: every
     * save is written.
     */
    @Test
    void edSavesABigFileOnTwoChips() throws IOException {
        m.floppy.insert(0, new Floppy(java.util.UUID.randomUUID(), applications(), false));
        type("(proc/start \"desk\" run-file \"a:/startup.janet\")");
        tick(40, "\n2\n> ");
        run(60);
        String name = "RAM:/Untitled.janet";
        type("(edit \"" + name + "\")");
        run(20);
        int w = screen.scene.windows.keySet().stream().filter(k -> k > 1 && k < 250).max(Integer::compare).orElse(-1);
        Scene.Element ed = element(screen, w, 4);
        assertNotNull(ed, "Ed's editor; " + dump(screen));
        String rev = ed.msg.get(9).toString();
        // (each save sends what changed: 40 lines of 64 bytes more, as a player types)
        int have = 0;
        for (long seq = 1; have < 520; seq++) {
            List<Object> lines = new ArrayList<>();
            for (int i = 0; i < 40; i++) lines.add(String.format("%-63d", have + i));
            m.editor.give(event(new Form.Symbol("save"), (long) w, 4L, seq, rev, List.of(List.of((long) have, have == 0 ? 1L : 0L, lines))));
            have += 40;
            rev = savedRev(w, seq, 40);
            assertFalse(m.halted(), "halted at " + have + " lines: " + screen.console);
            assertNotNull(rev, "saved at " + have + " lines; " + dump(screen) + " " + screen.console);
        }
        // (its size without reading it: a slurp of 33 KB wants a 64 KB piece, which a two-chip computer may not have)
        type("(with [f (file/open \"" + name + "\")] (file/seek f :end 0) (file/tell f))");
        tick(60, String.valueOf(520 * 64 - 1));
    }

    /** A program that runs out of memory halts the computer, saying so and what is free; Reset brings it back. */
    @Test
    void runningOutOfMemoryHaltsSayingWhy() {
        type("(do (def hog @[]) (forever (array/push hog (buffer/new-filled 20000))))");
        run(200);
        assertTrue(m.halted());
        assertTrue(screen.console.indexOf("janet out of memory (the largest free piece is ") >= 0, screen.console.toString());
        m.reset(Machine.RESET_POWER);
        type("(+ 1 2)");
        tick(200, "3\n> ");
    }

    @Test
    void theRamdiskKeepsFiles() throws IOException {
        type("(do (spit \"RAM:/note.txt\" \"hello\") [(string (slurp \"ram:/note.txt\")) (disk/list :ram) (disk/present? :ram)])");
        tick(40, "(\"hello\" @[\"note.txt\"] true)");
    }

    @Test
    void rightClickClosesAProgramsTab() throws IOException {
        start("gorillas");
        run(20);
        m.editor.give(event(new Form.Symbol("close"), 2L));
        run(10);
        assertNull(screen.scene.windows.get(2), "the tab is gone; " + dump(screen));
    }

    /** Text and button rows of window t, and no two elements on one row overlapping: the lesson fits its window. */
    static void fits(ScreenProbe s, int t) {
        Scene.Window w = s.scene.windows.get(t);
        java.util.Map<Integer, List<int[]>> rows = new java.util.HashMap<>();
        for (Scene.Element e : w.elements.values()) {
            int x = e.x(w), y = e.y(w);
            int end = x + (e.kind.equals("text") ? Form.str(e.msg, 6, "").length() : e.size(5, w, 1));
            assertTrue(y < w.ch && end <= w.cw, e.msg + " runs out of " + w.cw + " x " + w.ch);
            for (int[] o : rows.computeIfAbsent(y, k -> new ArrayList<>()))
                assertTrue(end <= o[0] || x >= o[1], e.msg + " covers another; " + dump(s));
            rows.get(y).add(new int[]{x, end});
        }
    }

    void tutorialGives(Object... parts) {
        screen.scene.applyPlayer(Form.parse(Form.print(parts)));   // (the screen keeps where the player puts windows)
        m.editor.give(event(parts));
        run(20);
        fits(screen, 2);
    }

    /** Window over covers no text or button of window under. */
    void clearOf(int under, int over) {
        Scene.Window w = screen.scene.windows.get(under);
        int[] o = screen.scene.windows.get(over).outer();
        for (Scene.Element e : w.elements.values()) {
            int x = w.x + e.x(w), y = w.y + e.y(w);
            int end = x + (e.kind.equals("text") ? Form.str(e.msg, 6, "").length() : e.size(5, w, 1));
            assertTrue(y < o[1] || y >= o[1] + o[3] || end <= o[0] || x >= o[0] + o[2], e.msg + " is covered");
        }
    }

    String tutorialNext() {
        return Form.str(element(screen, 2, 6).msg, 6, "");   // ("Skip", or "Next" once the lesson is done)
    }

    void tutorialDone(String lesson) {
        assertEquals("Next", tutorialNext(), lesson + "; " + dump(screen));
        tutorialGives(new Form.Symbol("press"), 2L, 6L);
    }

    /** Tutorial: each lesson sees what it asks for (and nothing else) done, at the usual size and at its least. */
    @Test
    void theTutorialSeesEachLessonDone() throws IOException {
        start("tutorial");
        run(30);
        for (long[] size : new long[][]{{58, 15}, {50, 13}}) {
            var press = new Form.Symbol("press");
            var moved = new Form.Symbol("moved");
            assertEquals("Pointing and clicking", text(screen, 2, 1), dump(screen));
            tutorialGives(moved, 2L, 8L, 4L, size[0], size[1]);
            assertEquals("Skip", tutorialNext(), "a move is not a click");
            tutorialGives(press, 2L, 3L);
            tutorialDone("click");
            tutorialGives(moved, 2L, 9L, 5L, size[0], size[1]);
            tutorialDone("move");
            tutorialGives(moved, 2L, 10L, 5L, size[0], size[1]);
            assertEquals("Skip", tutorialNext(), "a move is not a sizing");
            tutorialGives(moved, 2L, 10L, 5L, size[0] + 1, size[1]);
            tutorialGives(moved, 2L, 10L, 5L, size[0], size[1]);
            tutorialDone("size");
            tutorialGives(new Form.Symbol("minimized"), 2L);
            assertNotNull(screen.scene.windows.get(3), "a note on the desk while the window is an icon");
            assertEquals("Skip", tutorialNext(), "not back yet");
            tutorialGives(new Form.Symbol("restored"), 2L);
            assertNull(screen.scene.windows.get(3), "the note is gone");
            tutorialDone("icon");
            tutorialGives(new Form.Symbol("pick"), 2L, "Lamp", "Red");
            tutorialDone("menu");
            assertNotNull(screen.scene.windows.get(3), "the practice window");
            assertEquals(58 - 1, element(screen, 2, 2).x(screen.scene.windows.get(2)) + text(screen, 2, 2).length(), "laid out for the size it is put back to");
            tutorialGives(moved, 2L, 6L, 3L, size[0], size[1]);
            tutorialGives(new Form.Symbol("click"), 3L, 1L, 2L, 2L);
            clearOf(2, 3);
            tutorialDone("front");
            tutorialGives(new Form.Symbol("closed"), 3L);
            assertNull(screen.scene.windows.get(3), "the practice window closed");
            tutorialDone("close");
            assertEquals("That's all", text(screen, 2, 1), dump(screen));
            m.editor.give(event(press, 2L, 5L));
            run(20);
            assertEquals("Closing a window", text(screen, 2, 1), "Back");
            tutorialGives(new Form.Symbol("closed"), 3L);
            tutorialDone("close again");
            tutorialGives(press, 2L, 7L);   // Start again
        }
        // a double-click on Skip goes on by one lesson
        m.editor.give(event(new Form.Symbol("press"), 2L, 6L));
        tutorialGives(new Form.Symbol("press"), 2L, 6L);
        assertEquals("Moving a window", text(screen, 2, 1), dump(screen));
        // sized too small to read, it comes back to its first size
        var tiny = new Object[]{new Form.Symbol("moved"), 2L, 8L, 4L, 12L, 4L};
        screen.scene.applyPlayer(Form.parse(Form.print(tiny)));
        assertEquals(12, screen.scene.windows.get(2).cw);
        m.editor.give(event(tiny));
        run(60);
        assertEquals(58, screen.scene.windows.get(2).cw);
        fits(screen, 2);
        // closed with the practice window up, it takes that with it
        for (int i = 0; i < 4; i++) tutorialGives(new Form.Symbol("press"), 2L, 6L);
        assertNotNull(screen.scene.windows.get(3), "the practice window");
        m.editor.give(event(new Form.Symbol("closed"), 2L));
        run(20);
        assertNull(screen.scene.windows.get(2), dump(screen));
        assertNull(screen.scene.windows.get(3), dump(screen));
        assertFalse(screen.console.toString().contains("error"), screen.console.toString());
    }

    /**
     * Clock (Baughn 2026-12-23): alarms that write to the bus at a time of the world's day, once however far the time
     * jumps (sleep), in their order, not when it is set back; kept on the disk.
     */
    @Test
    void theClocksAlarmsWriteToTheBus() throws IOException {
        m.bus.setState(200, true, new double[16]);
        m.worldTime = 24000 * 3 + 500;
        start("clock");
        run(20);
        assertTrue(text(screen, 2, 16).startsWith("Day 3"), dump(screen));
        assertTrue(text(screen, 2, 10).contains("\u2588"), text(screen, 2, 10));
        m.editor.give(event(new Form.Symbol("press"), 2L, 21L));
        run(10);
        String[][] entries = {{"5", "7:15 pm"}, {"6", "30/2"}, {"7", "0.5"}};
        for (String[] e : entries) {
            m.editor.give(screen.submit(2, Integer.parseInt(e[0]), e[1]));
            run(10);
            assertEquals(screen.seq, element(screen, 2, Integer.parseInt(e[0])).busySeq, "the line is free again");
        }
        assertTrue(element(screen, 2, 3).msg.toString().contains("off 19:15  write 0.5 to address 30, index 2"), element(screen, 2, 3).msg.toString());
        m.editor.give(screen.submit(2, 5, "25:00"));
        run(10);
        assertTrue(text(screen, 2, 4).startsWith("A time is like"), text(screen, 2, 4));
        m.editor.give(event(new Form.Symbol("press"), 2L, 22L));   // on
        m.editor.give(event(new Form.Symbol("press"), 2L, 21L));   // and another: 6:00, red to 1
        run(20);
        m.editor.give(event(new Form.Symbol("press"), 2L, 22L));
        run(20);
        assertTrue(element(screen, 2, 3).msg.toString().contains("on  06:00  set red to 1"), element(screen, 2, 3).msg.toString());
        sent.clear();
        m.worldTime = 24000 * 3 + 13249;
        run(10);
        assertEquals(List.of(), sent, "not yet");
        m.worldTime++;
        run(10);
        assertEquals(1, sent.size(), sent.toString());
        assertTrue(sent.get(0).target() == 30 && sent.get(0).type() == PacketType.WRITE && sent.get(0).index() == 2 && sent.get(0).value() == 0.5f, sent.toString());
        run(20);
        assertEquals(1, sent.size(), "once");
        m.worldTime = 24000 * 5 + 14000;   // (two days on: each once, 6:00 before 19:15)
        run(10);
        assertEquals(List.of(15, 30), sent.subList(1, sent.size()).stream().map(Packet::target).toList(), sent.toString());
        assertTrue(sent.get(1).type() == PacketType.SIGNAL && sent.get(1).value() == 1, sent.toString());
        m.worldTime = 0;
        run(10);
        assertEquals(3, sent.size(), "set back: none");
        type("(length (parse (slurp \"A:/Clock.app/alarms.jdn\")))");
        tick(20, "\n2\n> ");
        type("(do (proc/close 2) (app/launch \"A:/Clock.app/\"))");
        tick(40, "\n2\n> ");
        run(20);
        assertTrue(element(screen, 2, 3).msg.toString().contains("on  19:15"), "kept: " + dump(screen));
        // Prefs' 12 hours reach it while it is open
        type("(ui/clock 12)");
        run(20);
        assertTrue(element(screen, 2, 3).msg.toString().contains("on   7:15 pm"), element(screen, 2, 3).msg.toString());
        // alarms at one minute ring as they stand in the list; one that doesn't read is put aside, not lost
        type("(do (proc/close 2) (spit \"A:/Clock.app/alarms.jdn\" (string/format \"%j\" [;(seq [i :range [0 8]] {:at 360 :to \"red\" :value (/ i 8) :on true})"
            + " {:at 7.5 :to \"red\" :value 1 :on true}])) (app/launch \"A:/Clock.app/\"))");
        tick(60, "\n2\n> ");
        run(20);
        assertTrue(text(screen, 2, 4).startsWith("Skipped unreadable"), text(screen, 2, 4));
        sent.clear();
        m.worldTime = 24000;
        run(10);
        assertEquals(List.of(0f, 0.125f, 0.25f, 0.375f, 0.5f, 0.625f, 0.75f, 0.875f), sent.stream().map(Packet::value).toList());
        type("(length (parse (slurp \"A:/Clock.app/alarms.old\")))");
        tick(20, "\n9\n> ");
    }

    /** The System disk put into a computer that asked for one starts its desk; another disk says why it doesn't, quietly. */
    @Test
    void theDiskAskedForStarts() throws IOException {
        run(60);
        assertTrue(text(screen, 253, 2).contains("Insert a System disk"), dump(screen));
        m.floppy.insert(1, new Floppy(java.util.UUID.randomUUID(), null, false));
        run(60);
        assertTrue(text(screen, 253, 2).contains("That disk isn't formatted"), text(screen, 253, 2));
        m.floppy.takeAccess(1);
        run(100);
        assertFalse(m.floppy.takeAccess(1), "it doesn't read the disk again and again");
        type("(disk/format :b)");   // (typed at window 1, as a player who clicked the Shell: the notice goes)
        tick(60, "\n> ");
        assertNull(screen.scene.windows.get(253));
        m.reset(Machine.RESET_POWER);
        m.floppy.insert(1, null);
        run(200);
        assertNotNull(screen.scene.windows.get(253), dump(screen));
        m.floppy.insert(0, new Floppy(java.util.UUID.randomUUID(), applications(), false));
        run(120);
        assertNull(screen.scene.windows.get(253));
        assertTrue(screen.scene.windows.get(2) != null && screen.scene.windows.get(2).has("backdrop"), dump(screen));
    }

    /** Two chips, the least a computer runs on: with the desk up, there is still room for a program and its big pieces. */
    @Test
    void theDeskLeavesRoomOnTwoChips() throws IOException {
        m.floppy.insert(0, new Floppy(java.util.UUID.randomUUID(), applications(), false));
        type("(proc/start \"desk\" run-file \"a:/startup.janet\")");
        tick(40, "\n2\n> ");
        run(80);
        type("(do (gccollect) (let [[_ free _ largest] (ea/heap)] (if (and (> free 650000) (> largest 100000)) \"room\" [free largest])))");
        tick(20, "\n\"room\"\n> ");
    }

    /** Bus Monitor: packets for others show; an address or a type picks among them; closed, it stops listening. */
    @Test
    void theBusMonitorShowsTheWholeWire() throws IOException {
        start("monitor");
        run(20);
        assertTrue(m.bus.tapping(), dump(screen));
        m.bus.overhear(List.of(new Packet(31, 30, PacketType.WRITE, 1, 2.5f), new Packet(0, 23, PacketType.PRESS, 4, 0),
            new Packet(15, 40, PacketType.SIGNAL, 0, 0.5f), Packet.data(41, 40, 3, "hi there".getBytes(StandardCharsets.UTF_8))), 0);
        run(20);
        String all = log(screen, 2, 3);
        assertTrue(all.contains("30   31         write   1     2.5"), all);
        assertTrue(all.contains("23   everyone   press   4"), all);
        assertTrue(all.contains("40   red        signal        0.5"), all);
        assertTrue(all.contains("40   41         data    3     8 bytes \"hi there\""), all);
        assertTrue(text(screen, 2, 4).contains("4 heard"), text(screen, 2, 4));
        m.editor.give(screen.submit(2, 5, "41"));
        run(20);
        assertEquals(1, log(screen, 2, 3).strip().lines().count(), "address 41: " + dump(screen));
        m.editor.give(screen.submit(2, 5, "plaid"));
        run(20);
        assertTrue(text(screen, 2, 4).contains("Not an address: plaid"), text(screen, 2, 4));
        assertEquals(screen.seq, element(screen, 2, 5).busySeq, "the line is free again (it locks for 10 s otherwise)");
        m.bus.overhear(List.of(new Packet(41, 60, PacketType.POWER, 0, 1)), 0);
        run(20);
        assertTrue(text(screen, 2, 4).contains("Not an address: plaid"), "traffic doesn't wipe it: " + text(screen, 2, 4));
        m.editor.give(screen.submit(2, 5, ""));
        m.editor.give(event(new Form.Symbol("pick"), 2L, "Type", "  press"));
        run(20);
        assertTrue(log(screen, 2, 3).contains("press") && log(screen, 2, 3).strip().lines().count() == 1, dump(screen));
        m.editor.give(event(new Form.Symbol("pick"), 2L, "Type", "  all"));
        run(20);
        m.bus.overhear(java.util.Collections.nCopies(200, new Packet(0, 23, PacketType.PRESS, 4, 0)), 7);
        run(20);
        assertTrue(log(screen, 2, 3).contains("... 188 skipped"), "a flood is cut short: " + dump(screen));
        assertTrue(text(screen, 2, 4).contains("205 heard, 7 missed"), text(screen, 2, 4));
        // paused, it still listens, and shows what went by when it goes on
        m.editor.give(event(new Form.Symbol("press"), 2L, 6L));
        run(20);
        String still = log(screen, 2, 3);
        m.bus.overhear(List.of(new Packet(77, 60, PacketType.READ, 9, 0)), 0);
        run(80);
        assertEquals(still, log(screen, 2, 3), "paused: the list holds still");
        assertTrue(text(screen, 2, 4).startsWith("Paused") && text(screen, 2, 4).contains("206 heard"), text(screen, 2, 4));
        m.editor.give(event(new Form.Symbol("press"), 2L, 6L));
        run(20);
        assertTrue(log(screen, 2, 3).contains("60   77         read    9"), "what went by meanwhile: " + dump(screen));
        m.editor.give(event(new Form.Symbol("press"), 2L, 7L));
        run(20);
        assertEquals("", log(screen, 2, 3).strip(), "cleared");
        assertTrue(text(screen, 2, 4).endsWith(" 0 heard"), text(screen, 2, 4));
        m.editor.give(event(new Form.Symbol("closed"), 2L));
        run(60);
        assertNull(screen.scene.windows.get(2));
        assertFalse(m.bus.tapping(), "closed: it no longer listens");
        assertFalse(screen.console.toString().contains("error"), screen.console.toString());
    }

    /** Guide: the System disk's manual opens on its contents; a link goes to its node, Retrace comes back. */
    @Test
    void guideOpensTheManualAndFollowsLinks() throws IOException {
        start("guide");
        run(30);
        var w = screen.scene.windows.get(2);
        long shellLink = -1;
        for (var en : w.elements.entrySet())
            if (en.getValue().kind.equals("button") && "The Shell and its commands".equals(Form.str(en.getValue().msg, 6, ""))) shellLink = en.getKey();
        assertTrue(shellLink > 0, "a link to the Shell's node on the contents page: " + dump(screen));
        m.editor.give(event(new Form.Symbol("press"), 2L, shellLink));
        run(20);
        assertTrue(dump(screen).contains("The Shell and its commands") && dump(screen).contains("list a directory"), "the Shell's node: " + dump(screen));
        m.editor.give(event(new Form.Symbol("press"), 2L, 2L));   // Retrace
        run(20);
        assertTrue(dump(screen).contains("Welcome to Dynamo"), "back on the contents: " + dump(screen));
    }

    /** Prefs: a choice shows at once; Save keeps it on the System disk, and prefs/load brings it back. */
    @Test
    void prefsShowAtOnceAndSaveOnTheSystemDisk() throws IOException {
        start("prefs");
        run(20);
        long amber = -1, save = -1;
        for (var en : screen.scene.windows.get(2).elements.entrySet())
            if (en.getValue().kind.equals("button")) {
                String label = Form.str(en.getValue().msg, 6, "").trim();
                if (label.endsWith("Amber")) amber = en.getKey();
                if (label.equals("Save")) save = en.getKey();
            }
        assertTrue(amber > 0 && save > 0, "Prefs' buttons: " + dump(screen));
        m.editor.give(event(new Form.Symbol("press"), 2L, amber));
        run(10);
        assertEquals("Amber", screen.scene.pens, "shown at once");
        m.editor.give(screen.submit(2, 6, "Mill"));
        run(10);
        assertEquals(screen.seq, element(screen, 2, 6).busySeq, "the line is free again");
        m.editor.give(event(new Form.Symbol("press"), 2L, save));
        run(20);
        assertNull(screen.scene.windows.get(2), "Save closes it; " + dump(screen));
        type("(do (prefs/apply (merge prefs/defaults {})) [(get (prefs/load) :pens) (get (prefs/load) :name)])");
        tick(40, "(\"Amber\" \"Mill\")");
        type("ui/pen-sets");
        tick(40, "(\"" + String.join("\" \"", mods.eln.robotics.computer.screen.Pens.SETS.keySet()) + "\")");   // (the ROM names Java's sets)
        type("(do (prefs/apply (prefs/load)) (bus/name))");
        tick(40, "\"Mill\"");
        run(5);
        assertEquals("Amber", screen.scene.pens);
    }

    @Test
    void calculatorAddsAndKeepsATape() throws IOException {
        start("calculator");
        run(20);
        for (long id : new long[]{110, 143, 111, 144})   // 7 + 8 =
            m.editor.give(event(new Form.Symbol("press"), 2L, id));
        run(10);
        assertEquals("15", text(screen, 2, 3).trim());
        assertTrue(log(screen, 2, 30).contains("= 15"), dump(screen));
        for (String k : new String[]{"*", "3", "enter"}) m.editor.give(key(2, 1, k));   // typed: * 3 Enter
        run(10);
        assertEquals("45", text(screen, 2, 3).trim());
        for (long id : new long[]{110, 113, 140, 144})   // 7 / 0 = shows Error, C clears it
            m.editor.give(event(new Form.Symbol("press"), 2L, id));
        run(10);
        assertEquals("Error", text(screen, 2, 3).trim());
        m.editor.give(event(new Form.Symbol("press"), 2L, 104L));
        run(5);
        assertEquals("0", text(screen, 2, 3).trim());
    }

    @Test
    void snakeMovesAndDies() throws IOException {
        start("snake");
        run(5);
        assertTrue(text(screen, 2, 16).contains("oo@"), "the snake on row 6: " + text(screen, 2, 16));
        m.editor.give(key(2, 1, "up"));
        run(50);
        assertTrue(text(screen, 2, 2).startsWith("game over"), text(screen, 2, 2));
    }

    // ---- two computers on one bus

    /** A second computer, with its own screen, joined to the first by the test's bus. */
    static final class Other {
        final Machine m;
        final ScreenProbe screen = new ScreenProbe();
        final int address;

        Other(int address) throws IOException {
            this.address = address;
            m = JanetRomTest.machine(3);
            m.bus.setState(address, true, null);
            for (int t = 0; t < 150 && !screen.ready(); t++) {
                m.tick();
                m.run(1_000_000);
                screen.feed(m);
            }
            assertTrue(screen.ready());
        }

        void type(String s) {
            m.editor.give(screen.submit(s));
        }
    }

    /** Ticks both computers, passing each one's packets to the other, until done says so; the ticks taken. */
    int both(Other o, int max, BooleanSupplier done) {
        for (int t = 1; t <= max; t++) {
            m.tick();
            m.run(1_000_000);
            screen.feed(m);
            o.m.tick();
            o.m.run(1_000_000);
            o.screen.feed(o.m);
            List<Packet> a = m.bus.take(), b = o.m.bus.take();
            List<Packet> toO = new ArrayList<>(), toM = new ArrayList<>();
            for (Packet p : a) if (p.target() == 0 || p.target() == o.address) toO.add(p);
            for (Packet p : b) if (p.target() == 0 || p.target() == 200) toM.add(p);
            if (!toO.isEmpty()) o.m.bus.give(toO);
            if (!toM.isEmpty()) m.bus.give(toM);
            if (done != null && done.getAsBoolean()) return t;
        }
        if (done != null) fail("not done after " + max + " ticks; " + dump(screen) + "\n/// " + dump(o.screen));
        return max;
    }

    void startBoth(Other o, String file) throws IOException {
        o.m.floppy.insert(0, new Floppy(java.util.UUID.randomUUID(), applications(), false));
        m.floppy.insert(0, new Floppy(java.util.UUID.randomUUID(), applications(), false));
        String run = "(app/launch \"" + app(file) + "\")";
        type(run);
        o.type(run);
        both(o, 60, () -> element(screen, 2, 1) != null && element(o.screen, 2, 1) != null);
    }

    @Test
    void gorillasPairsUpAndThrowsOnBothScreens() throws IOException {
        Other o = new Other(201);
        startBoth(o, "gorillas");
        both(o, 200, () -> text(screen, 2, 3).contains("You 0 : 0 Them") && text(o.screen, 2, 3).contains("You 0 : 0 Them"));
        // the same city on both
        for (int id = 10; id < 20; id++) {
            Scene.Element a = element(screen, 2, id), b = element(o.screen, 2, id);
            assertEquals(a == null ? null : a.msg, b == null ? null : b.msg, "building " + id);
        }
        for (int id = 200; id < 202; id++) assertEquals(3901L, element(screen, 2, id).msg.get(7), "a gorilla's picture");
        assertTrue(screen.scene.pixmaps.keySet().containsAll(List.of(3901, 3902, 3903)), screen.scene.pixmaps.keySet().toString());
        // the lower address throws first
        both(o, 20, () -> text(screen, 2, 4).startsWith("Angle"));
        assertTrue(text(o.screen, 2, 4).startsWith("Their throw"), text(o.screen, 2, 4));
        for (String k : new String[]{"4", "5", "enter", "6", "0", "enter"}) m.editor.give(key(2, 1, k));
        both(o, 40, () -> text(o.screen, 2, 4).startsWith("They threw at 45 degrees, speed 60"));
        assertTrue(text(screen, 2, 4).startsWith("You threw at 45 degrees, speed 60"), text(screen, 2, 4));
        // then it is the other's turn, on both
        both(o, 600, () -> text(o.screen, 2, 4).startsWith("Angle") || text(o.screen, 2, 4).contains("win"));
        long busy = 0;
        for (int t = 0; t < 20; t++) {
            o.m.tick();
            busy += o.m.run(1_000_000);
            o.screen.feed(o.m);
        }
        System.out.println("gorillas, waiting for a key: " + busy / 20 + " instructions a tick");
    }

    @Test
    void bbsPostsReachTheOtherComputerAndStayOnItsFloppy() throws IOException {
        Other o = new Other(201);
        startBoth(o, "bbs");
        both(o, 40, () -> element(screen, 2, 4) != null);
        String post = "Selling 64 copper cables, ask at the depot. " + "x".repeat(150);
        m.editor.give(event(new Form.Symbol("submit"), 2L, 4L, 1L, post));
        both(o, 200, () -> log(o.screen, 2, 3).contains(post.substring(0, 40)));
        assertTrue(log(o.screen, 2, 3).replace("\n", "").contains(post), "the whole post: " + log(o.screen, 2, 3));
        // a second board, and a post back
        o.m.editor.give(event(new Form.Symbol("submit"), 2L, 4L, 1L, "/board trade"));
        o.m.editor.give(event(new Form.Symbol("submit"), 2L, 4L, 2L, "Buying steam turbines"));
        both(o, 200, () -> text(screen, 2, 1).contains("2 posts"));
        o.type("(string (slurp \"a:/BBS.app/bbs/posts.jdn\"))");
        both(o, 40, () -> o.screen.log().contains("Buying steam turbines"));
        assertTrue(o.screen.log().contains("Selling 64 copper"), o.screen.log());
    }
}
