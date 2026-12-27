package mods.eln.robotics.computer.hw;

import mods.eln.bus.Packet;
import mods.eln.bus.PacketType;
import mods.eln.robotics.bogie.Protocol;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The Janet ROM's stdlib (rom/janet/ea.janet) at its REPL: tasks, sleeping, Break, the bus. */
class StdlibTest {
    Machine m;
    ScreenProbe screen = new ScreenProbe();
    /** The REPL's log and the console since the last mark(). */
    final StringBuilder out = new StringBuilder();
    int logMark, consoleMark;
    final List<Packet> sent = new ArrayList<>();

    @BeforeEach
    void boot() throws IOException {
        m = JanetRomTest.machine(2);   // (the fewest RAM chips Janet runs on, as many players build it: lashtear)
        m.bus.setState(200, true, null);
        // (the stdlib compiles at boot: ~83 ticks of 1M instructions with the System disk's tools, ~65 before)
        for (int t = 0; t < 150 && !screen.ready(); t++) {
            m.tick();
            m.run(1_000_000);
            screen.feed(m);
        }
        assertTrue(screen.ready(), "the REPL's tab is up");
        // (the rest of the boot, 2 to 4M instructions after the tab, by where the ticks fall: the tests time what they type)
        for (int t = 0; t < 10 && m.runnable(); t++) {
            m.tick();
            m.run(1_000_000);
            screen.feed(m);
        }
        assertFalse(m.runnable(), "booted: asleep at the prompt");
        mark();
    }

    void mark() {
        logMark = screen.log().length();
        consoleMark = screen.console.length();
        out.setLength(0);
    }

    /**
     * Ticks of 1M instructions until the log (or console) shows want; returns the ticks taken. A want ending in "> " (the
     * old prompt) also waits for the submission to finish.
     */
    int tick(int max, String want) {
        boolean prompt = want != null && want.endsWith("\n> ");
        String w = prompt ? want.substring(0, want.length() - 2) : want;
        for (int t = 1; t <= max; t++) {
            m.tick();
            m.run(1_000_000);
            screen.feed(m);
            sent.addAll(m.bus.take());
            String log = screen.log();
            out.setLength(0);
            out.append(log, Math.min(logMark, log.length()), log.length()).append(screen.console.substring(consoleMark));
            if (want != null && (w.equals("\n") || out.indexOf(w) >= 0) && (!prompt || screen.done())) return t;
        }
        if (want != null) fail("no \"" + want + "\"; got: " + out + " [log " + screen.log() + "] [tabs " + screen.scene.windows.keySet() + " done " + screen.done() + "]");
        return max;
    }

    /** The Break button on tab t, as the host passes it on: the interrupt, then the event. */
    void breakTab(int t) {
        m.pressBreak();
        m.editor.give(("(break " + t + ")\n").getBytes(StandardCharsets.UTF_8));
    }

    /** Ed's answer to save seq on window w: its new revision, or null if it said nothing (or "conflict"). */
    String savedRev(int w, long seq, int ticks) {
        String want = "(saved " + w + " 4 " + seq + " ";
        for (int t = 0; t < ticks; t++) {
            m.tick();
            m.run(1_000_000);
            byte[] d = m.editor.take();
            String text = new String(d, StandardCharsets.UTF_8);
            screen.feed(d, m.terminal.take());
            int k = text.indexOf(want);
            if (k >= 0) return text.substring(k + want.length(), text.indexOf(")", k)).replace("\"", "");
        }
        return null;
    }

    void type(String s) {
        mark();
        m.editor.give(screen.submit(s));
    }

    /** The Shell's plain commands: relative paths, cd, copy into a directory, errors said, Janet untouched. */
    @Test
    void shellCommandsRunAndJanetStillEvaluates() {
        type("(spit \"RAM:/a.txt\" \"hello there\")");
        tick(40, "\n> ");
        type("cd RAM:");
        tick(40, "RAM:/");
        type("type a.txt");
        tick(40, "hello there");
        type("copy a.txt b.txt");
        tick(40, "copied RAM:/a.txt to RAM:/b.txt");
        type("makedir d");
        tick(40, "made RAM:/d");
        type("copy b.txt d/");
        tick(40, "to RAM:/d/b.txt");
        type("cd d");
        tick(40, "RAM:/d/");
        type("dir");
        tick(40, "b.txt");
        type("cd ..");
        tick(40, "RAM:/\n");
        type("type \"d/b.txt\"");
        tick(40, "hello there");
        type("delete nope.txt");
        tick(40, "delete: ");
        type("type");
        tick(40, "usage: type file");
        type("(+ 1 2)");
        tick(40, "3");
        type("help");
        tick(40, "Shell commands");
        assertTrue(out.indexOf("copy from to") >= 0, "help lists the commands: " + out);
    }

    /** A second Shell: its own window, line and current directory; what it prints goes to its own log. */
    @Test
    void aSecondShellHasItsOwnWindowAndDirectory() {
        type("(shell/new)");
        tick(40, "\n> ");
        int w = screen.scene.windows.keySet().stream().filter(k -> k > 1 && k < 250).max(Integer::compare).orElse(-1);
        assertTrue(w > 1, "a new window: " + screen.scene.windows.keySet());
        for (int t = 0; t < 20 && !screen.scene.windows.get(w).elements.containsKey(2); t++) {
            m.tick();
            m.run(1_000_000);
            screen.feed(m);
        }
        m.editor.give(screen.submit(w, "cd RAM:"));
        m.editor.give(screen.submit(w, "(def here 42)"));
        for (int t = 0; t < 40 && screen.log(w).indexOf("42") < 0; t++) {
            m.tick();
            m.run(1_000_000);
            screen.feed(m);
        }
        assertTrue(screen.log(w).contains("RAM:/") && screen.log(w).contains("42"), "Shell 2's log: " + screen.log(w));
        // Break on Shell 2 stops what it runs, and its line takes the next one (it hung before the joiners heard)
        m.editor.give(screen.submit(w, "(sleep 100)"));
        for (int t = 0; t < 5; t++) {
            m.tick();
            m.run(1_000_000);
            screen.feed(m);
        }
        breakTab(w);
        m.editor.give(screen.submit(w, "(+ 20 22 1000)"));
        for (int t = 0; t < 40 && screen.log(w).indexOf("1042") < 0; t++) {
            m.tick();
            m.run(1_000_000);
            screen.feed(m);
        }
        assertTrue(screen.log(w).contains("stopped by Break") && screen.log(w).contains("1042"), "Shell 2 after a Break: " + screen.log(w));
        // the first Shell keeps A:/ and its own definitions
        type("(dyn :cwd)");
        tick(40, "\n> ");
        type("help");
        tick(40, "The current directory: A:/");
        assertTrue(screen.log().contains("(dyn :cwd)\n\"A:/\""), "Shell 1 keeps A:/: " + screen.log());
    }

    @Test
    void sleepWaitsTheComputersTimeAndCostsNothing() {
        type("(do (sleep 1) :woke)");
        tick(3, null);
        assertFalse(m.runnable(), "asleep while the task sleeps");
        int t = tick(40, ":woke\n> ");
        assertTrue(t >= 15 && t <= 22, "about 20 ticks: " + t);
    }

    @Test
    void tasksRunSideBySide() {
        type("(do (spawn (fn [] (sleep 0.5) (print \"second\"))) (print \"first\") (sleep 1) :done)");
        tick(40, ":done\n> ");
        String s = out.toString();
        assertTrue(s.endsWith("\nfirst\nsecond\n:done\n"), s);
    }

    @Test
    void breakStopsALoopThatNeverEnds() {
        type("(while true)");
        tick(3, null);
        assertTrue(m.runnable(), "busy");
        breakTab(1);
        tick(5, "stopped by Break");
        tick(5, "\n> ");
        type("(+ 2 2)");
        tick(5, "\n4\n> ");
    }

    @Test
    void breakStopsALongSleep() {
        type("(sleep 1000)");
        tick(3, null);
        breakTab(1);
        tick(5, "stopped by Break");
        tick(5, "\n> ");
    }

    @Test
    void anErrorShowsAndTheReplGoesOn() {
        type("(error \"boom\")");
        tick(5, "boom");
        tick(5, "\n> ");
        type("(foo)");
        tick(5, "unknown symbol foo");
    }

    @Test
    void busSendAndRawSend() {
        type("(do (bus/send 30 :write 0 5) (bus/raw-send 31 42 :power 0 1) (light/set 32 0.5) (bus/set :red 0.25) :ok)");
        tick(5, ":ok\n> ");
        assertEquals(List.of(new Packet(30, 200, PacketType.WRITE, 0, 5), new Packet(31, 42, PacketType.POWER, 0, 1),
            new Packet(32, 200, PacketType.POWER, 0, 0.5f), new Packet(15, 200, PacketType.SIGNAL, 0, 0.25f)), sent);
    }

    @Test
    void deviceReadWaitsForTheReply() {
        type("(device/read 40 1)");
        tick(3, null);
        assertEquals(new Packet(40, 200, PacketType.READ, 1, 0), sent.get(0));
        assertFalse(m.runnable(), "asleep waiting for the reply");
        m.bus.give(List.of(new Packet(200, 41, PacketType.REPLY, 1, 9), new Packet(200, 40, PacketType.REPLY, 1, 3.5f)));
        tick(5, "\n3.5\n> ");
    }

    @Test
    void deviceReadTimesOut() {
        type("(device/read 40 1)");
        int t = tick(40, "no reply from 40");
        assertTrue(t >= 18, "after a second: " + t);
    }

    // ---- the robots' calls, a robot at address 40 played by the test

    /** The data packets sent since the last call, to 40. */
    List<Packet> asked() {
        List<Packet> l = sent.stream().filter(p -> p.type() == PacketType.DATA && p.target() == 40).toList();
        sent.clear();
        return l;
    }

    void answer(Protocol.Frame... f) {
        m.bus.give(java.util.Arrays.stream(f).map(q -> Packet.data(200, 40, q.index(), q.data())).toList());
    }

    /** The command in a request, checked as the robot reads it. */
    static Protocol.Command command(Packet p) {
        byte[] d = p.data();
        return Protocol.read(Protocol.Op.byId(p.index()), java.util.Arrays.copyOfRange(d, 1, d.length));
    }

    static int seq(Packet p) {
        return p.data()[0] & 0xFF;
    }

    @Test
    void aRobotIsAskedAgainWithTheSameNumberUntilItAnswers() {
        type("(bot/move 40 :up 300)");
        tick(25, null);
        var q = asked();
        assertTrue(q.size() >= 2, "asked again: " + q);
        assertEquals(new Protocol.Command.Move(net.minecraft.core.Direction.UP, 300), command(q.getFirst()));
        assertTrue(seq(q.getFirst()) != 0 && q.stream().allMatch(q.getFirst()::equals), "the same request: " + q);
        answer(Protocol.ack(Protocol.Op.MOVE_AXIS, seq(q.getFirst()), Protocol.Result.OK));
        tick(30, null);
        assertFalse(out.toString().contains(":ok"), "it is under way: " + out);
        assertTrue(asked().isEmpty(), "and not asked again");
        answer(Protocol.done(Protocol.Op.MOVE_AXIS, seq(q.getFirst()), Protocol.Result.NO_RAIL));
        tick(5, "\n:no-rail\n> ");
    }

    /** The end of a move lost on the bus: its registers tell. */
    @Test
    void aRobotsLostEndIsReadFromItsRegisters() {
        type("(bot/turn 40 :around)");
        tick(3, null);
        int n = seq(asked().getFirst());
        answer(Protocol.ack(Protocol.Op.TURN, n, Protocol.Result.OK));
        // (held up without power it is still at it, whatever its last one was)
        var reads = registers(200, n, n, Protocol.Result.OK);
        assertTrue(reads.size() >= 4 && Set.copyOf(reads).equals(Set.of(Protocol.REG_SEQ)), "asks if it is under way, every 2 s: " + reads);
        assertFalse(screen.done(), out.toString());
        assertEquals(List.of(Protocol.REG_SEQ, Protocol.REG_LAST_SEQ, Protocol.REG_LAST_RESULT), registers(60, 0, n, Protocol.Result.BLOCKED));
        assertTrue(out.toString().contains(":blocked"), out.toString());
    }

    /** The robot at 40 answers reads of its registers so, for this many ticks or until the prompt is back; the registers read. */
    List<Integer> registers(int ticks, int seq, int lastSeq, Protocol.Result last) {
        var reads = new ArrayList<Integer>();
        for (int t = 0; t < ticks && !screen.done(); t++) {
            tick(1, null);
            for (Packet p : sent)
                if (p.type() == PacketType.READ && p.target() == 40) {
                    reads.add(p.index());
                    m.bus.give(List.of(new Packet(200, 40, PacketType.REPLY, p.index(), switch (p.index()) {
                        case Protocol.REG_SEQ -> seq;
                        case Protocol.REG_LAST_SEQ -> lastSeq;
                        case Protocol.REG_LAST_RESULT -> last.id;
                        default -> -1;
                    })));
                }
            sent.clear();
        }
        return reads;
    }

    /** Its end lost, and the robot busy with somebody else's orders ever since: it isn't waited for. */
    @Test
    void aRobotThatForgotTheMoveIsGivenUp() {
        type("(bot/turn 40 :left)");
        tick(3, null);
        int n = seq(asked().getFirst());
        answer(Protocol.ack(Protocol.Op.TURN, n, Protocol.Result.OK));
        registers(200, n % 255 + 1, 0, Protocol.Result.OK);
        assertTrue(screen.done() && out.toString().contains(":no-reply"), out.toString());
    }

    @Test
    void aComputerWithoutAnAddressIsToldSo() {
        m.bus.setState(0, true, null);
        type("(try (bot/stop 40) ([e] e))");
        tick(5, "needs a bus address");
        assertTrue(asked().isEmpty());
    }

    @Test
    void aRobotThatFallsSilentIsGivenUp() {
        type("(bot/stop 40)");
        tick(60, "\n:no-reply\n> ");
        assertEquals(4, asked().size());
        type("(bot/goto 40 \"dock\")");
        tick(3, null);
        var q = asked().getFirst();
        assertEquals(new Protocol.Command.Goto("dock"), command(q));
        answer(Protocol.ack(Protocol.Op.GOTO_STATION, seq(q), Protocol.Result.OK));
        int t = tick(220, "\n:no-reply\n> ");
        assertTrue(t > 100, "after three tries, in " + t + " ticks");
    }

    @Test
    void aRobotDescribesItselfInParts() {
        type("(get (bot/describe 40) :stations)");
        tick(3, null);
        var q = asked().getFirst();
        String text = "{:pos [1 -2 3] :facing :north :fault nil :stations [\"dock\" \"" + "x".repeat(150) + "\"]}";
        answer(Protocol.contents(Protocol.Op.DESCRIBE, seq(q), text.getBytes(StandardCharsets.US_ASCII)).toArray(Protocol.Frame[]::new));
        tick(5, "\n> ");
        assertTrue(out.toString().contains("[\"dock\" \"" + "x".repeat(150) + "\"]"), out.toString());
        type("(try (bot/move 40 :sideways) ([e] e))");
        tick(5, "no way sideways");
        type("(try (bot/move 40 :up 0) ([e] e))");
        tick(5, "a move is 1 to 65535 rails, not 0");
        assertTrue(asked().isEmpty());
    }

    /** Two at once, each in a task of its own; one is over before anybody waits for it. */
    @Test
    void tasksAreJoined() {
        type("(do (def a (spawn (fn [] (sleep 0.1) :first))) (def b (spawn (fn [] (sleep 1) (error \"second\")))) (sleep 0.5) [(join a) (try (join b) ([e] e))])");
        tick(40, "(:first \"second\")");
    }

    /** With no disk in a drive a window asks for one; it starts the disk put in, and a line typed in the Shell puts it away. */
    @Test
    void anEmptyComputerAsksForADisk() {
        tick(60, null);
        var notice = screen.scene.windows.get(253);
        assertNotNull(notice, "asks for a disk: " + screen.scene.windows.keySet());
        assertEquals("image", notice.elements.get(1).kind);
        assertEquals(253, screen.scene.active, "it has the keyboard");
        type("(+ 1 2)");
        tick(20, "\n3\n> ");
        assertNull(screen.scene.windows.get(253), "the Shell is in use");
        // its button
        m.reset(Machine.RESET_POWER);
        tick(200, null);
        assertNotNull(screen.scene.windows.get(253));
        breakTab(1);
        tick(20, null);
        assertNotNull(screen.scene.windows.get(253), "Break leaves it alone");
        send("(press 253 3)");
        assertNull(screen.scene.windows.get(253));
        assertEquals(1, screen.scene.active, "the Shell has the keyboard");
        // a line typed at the notice, which is in front, is the Shell's
        m.reset(Machine.RESET_POWER);
        tick(200, null);
        mark();
        send("(submit 253 4 9 \"(+ 40 2)\")");
        tick(20, "\n42\n");
        assertNull(screen.scene.windows.get(253));
    }

    /** At boot the ROM's own functions lose their names and lines (ea/trim): they still marshal, and a program's keep theirs. */
    @Test
    void trimmedFunctionsStillMarshal() {
        type("[(> (length (marshal inc)) 10) ((unmarshal (marshal (fn [x] ((fn [y] (inc y)) x)))) 1)]");
        tick(20, "(true 2)\n> ");
    }

    /** The menu bar's arithmetic (ComputerScreen.clock), around the start of a minute, noon and midnight. */
    @Test
    void theWorldsTimeIsTheMenuBars() {
        for (long t : new long[]{0, 249, 250, 5999, 6000, 17999, 18000, 23999, 24000 * 7 + 13250}) {
            m.worldTime = t;
            long of = Math.floorMod(t + 6000, 24000);
            type("(let [{:day d :hour h :minute mi} (world-time)] [d h mi])");
            tick(20, "(" + (t + 6000) / 24000 + " " + of / 1000 + " " + of % 1000 * 60 / 1000 + ")\n> ");
        }
    }

    @Test
    void pressHandlersRunAsTasks() {
        type("(bus/on-press 23 (fn [i] (print \"pressed \" i)))");
        tick(5, "\n> ");
        m.bus.give(List.of(new Packet(0, 23, PacketType.PRESS, 2, 0), new Packet(0, 24, PacketType.PRESS, 7, 0)));
        tick(5, "pressed 2");
        assertFalse(out.toString().contains("pressed 7"), out.toString());
    }

    @Test
    void levelsReadTheChannels() {
        double[] l = new double[16];
        l[14] = 0.75;
        m.bus.setState(200, true, l);
        type("(bus/level :red)");
        tick(5, "\n0.75\n> ");
    }

    @Test
    void floppiesFormatWriteReadList() {
        Floppy f = new Floppy(java.util.UUID.randomUUID(), null, false);
        m.floppy.insert(0, f);
        type("(do (disk/format :a \"WORK\") (spit \"a:/notes.txt\" \"hello\") (disk/mkdir \"a:/lib\") :ok)");
        tick(60, ":ok\n> ");
        type("[(slurp \"a:/notes.txt\") (disk/list) (disk/label :a)]");
        tick(20, "\n> ");
        assertTrue(out.toString().contains("(@\"hello\" @[\"notes.txt\" \"lib/\"] \"WORK\")"), out.toString());
        assertTrue(f.dirty());
    }

    @Test
    void noDiskAndUnformattedSaySo() {
        type("(slurp \"a:/x\")");
        tick(20, "\n> ");
        type("(disk/list)");
        tick(20, "no disk in the drive");
        m.floppy.insert(1, new Floppy(java.util.UUID.randomUUID(), null, false));
        type("(disk/list \"b:/\")");
        tick(20, "isn't formatted");
    }

    @Test
    void writeProtectedDisksRefuseWrites() {
        Floppy f = new Floppy(java.util.UUID.randomUUID(), null, false);
        m.floppy.insert(0, f);
        type("(disk/format :a)");
        tick(60, "\n> ");
        f.writeProtected = true;
        type("(spit \"a:/x.txt\" \"no\")");
        tick(20, "\n> ");
        assertTrue(out.toString().contains("write-protected"), out.toString());
        type("(disk/exists? \"a:/x.txt\")");
        tick(20, "\nfalse\n> ");
    }

    @Test
    void mainJanetRunsAtBoot() {
        Floppy f = new Floppy(java.util.UUID.randomUUID(), null, false);
        m.floppy.insert(0, f);
        type("(do (disk/format :a) (spit \"a:/main.janet\" \"(def x (do (sleep 0.2) 40)) (print (+ x 2))\") :ok)");
        tick(60, ":ok\n> ");
        m.reset(Machine.RESET_POWER);
        mark();
        tick(150, "Running A:/main.janet");
        for (int t = 0; t < 40 && !screen.log(2).contains("42"); t++) tick(1, null);
        assertTrue(screen.log(2).contains("42"), "it prints in its own tab: " + screen.log(2));
        assertEquals("main.janet", screen.scene.windows.get(2).title);
    }

    @Test
    void waitingInsideTryWorks() {
        type("(try (device/read 40 1) ([e] (string \"caught \" e)))");
        tick(40, "caught no reply from 40");
        type("(do (var x (try (device/read 40 1) ([_] 7))) x)");
        tick(40, "\n7\n> ");
    }

    @Test
    void breakWithNothingAtTheReplStopsThePrograms() {
        type("(do (spawn (fn [] (forever (sleep 0.2) (print \"tick\")))) (bus/on :press (fn [p] (print \"press\"))) :started)");
        tick(10, ":started\n> ");
        tick(10, "tick");
        breakTab(1);
        tick(5, "stopped 1 task and the bus handlers");
        mark();
        m.bus.give(List.of(new Packet(0, 23, PacketType.PRESS, 0, 0)));
        tick(20, null);
        assertFalse(out.toString().contains("tick") || out.toString().contains("press"), out.toString());
        type("(+ 1 1)");
        tick(5, "\n2\n> ");
    }

    /** A Break while the Shell itself is at work (taking a line, showing its answer) never stops the Shell. */
    @Test
    void breakLeavesTheShellItselfAlone() throws IOException {
        for (int k = 0; k < 450_000; k += 500) {   // (finer than the moments that once caught it: 1,000 to 4,000 long)
            if (k % (200 * 500) >= 199 * 500) {   // (a new computer before the log is full: mark() counts from its start)
                screen = new ScreenProbe();
                boot();
            }
            mark();
            type("(do (spawn (fn [] (forever (sleep 0.2)))) :up)");
            for (int i = 0; i < 500 && screen.log().length() == logMark; i++) {   // (until the Shell has the line)
                if (i % 50 == 0) m.tick();
                m.run(20_000);
                screen.feed(m);
            }
            m.run(k);
            breakTab(1);
            tick(8, null);
            mark();
            type("(+ 40 2)");
            for (int i = 0; i < 20 && !out.toString().contains("\n42\n"); i++) tick(1, null);
            assertTrue(out.toString().contains("\n42\n"), "Break after " + k + " instructions: " + screen.log() + screen.console);
        }
    }

    @Test
    void processesHaveTabsAndBreakStopsTheirs() {
        type("(proc/start \"ticker\" (fn [] (forever (print \"tick\") (sleep 0.2))))");
        tick(10, "\n2\n> ");
        for (int t = 0; t < 20 && !screen.log(2).contains("tick"); t++) tick(1, null);
        assertTrue(screen.log(2).contains("tick"), screen.log(2));
        breakTab(2);
        tick(5, null);
        assertTrue(screen.log(2).contains("Break: stopped 1 task"), screen.log(2));
        type("(proc/list)");
        tick(5, "@[(2 \"ticker\" 0)]\n> ");
        m.editor.give("(close 2)\n".getBytes(StandardCharsets.UTF_8));
        tick(3, null);
        assertNull(screen.scene.windows.get(2), "closed");
    }

    @Test
    void editorTabsSaveHunksAndRefuseStaleRevisions() {
        m.floppy.insert(0, new Floppy(java.util.UUID.randomUUID(), null, false));
        type("(do (disk/format :a) (spit \"a:/t.janet\" \"one\\ntwo\\nthree\") (edit \"a:/t.janet\"))");
        tick(60, "\n2\n> ");
        var ed = screen.scene.windows.get(2).elements.get(4);
        assertEquals("editor", ed.kind);
        assertEquals("one\ntwo\nthree", ed.msg.get(10));
        String rev = (String) ed.msg.get(9);
        // the client replaced line 1 ("two") with two lines
        m.editor.give(("(save 2 4 7 \"" + rev + "\" [[1 1 [\"TWO\" \"2b\"]]])\n").getBytes(StandardCharsets.UTF_8));
        assertNotNull(savedRev(2, 7, 20), "saved");
        type("(slurp \"a:/t.janet\")");
        tick(10, "@\"one\\nTWO\\n2b\\nthree\"\n> ");
        // a save against the old revision is refused, with the file as it is now
        m.editor.give(("(save 2 4 8 \"" + rev + "\" [[0 1 []]])\n").getBytes(StandardCharsets.UTF_8));
        boolean conflict = false;
        for (int t = 0; t < 20 && !conflict; t++) {
            m.tick();
            m.run(1_000_000);
            conflict = new String(m.editor.take(), StandardCharsets.UTF_8).contains("(conflict 2 4 8 ");
        }
        assertTrue(conflict);
    }

    /**
     * Ed's menus: Save As asks on the path's row; the picking display's changes (its stash) go under the new name only,
     * the original stays as it was on the disk, and Ed goes on with the new file.
     */
    @Test
    void edSaveAsCopiesAndFollowsTheNewFile() {
        m.floppy.insert(0, new Floppy(java.util.UUID.randomUUID(), null, false));
        type("(do (disk/format :a) (spit \"a:/t.janet\" \"(print 1)\") (edit \"a:/t.janet\"))");
        tick(60, "\n2\n> ");
        var win = screen.scene.windows.get(2);
        assertTrue(win.menus.toString().contains("Save As..."), "Ed's menus: " + win.menus);
        String rev = (String) win.elements.get(4).msg.get(9);
        m.editor.give(("(stash 2 4 9 \"" + rev + "\" [[0 1 [\"(print 2)\"]]])\n").getBytes(StandardCharsets.UTF_8));
        m.editor.give("(pick 2 \"Project\" \"Save As...\")\n".getBytes(StandardCharsets.UTF_8));
        for (int t = 0; t < 20 && !screen.scene.windows.get(2).elements.containsKey(101); t++) tick(1, null);
        assertEquals("line", screen.scene.windows.get(2).elements.get(101).kind, "a line asks for the name");
        m.editor.give(screen.submit(2, 101, "u.janet"));
        for (int t = 0; t < 40 && !"a:/u.janet".equals(screen.scene.windows.get(2).elements.get(4).msg.get(8)); t++) tick(1, null);
        assertEquals("a:/u.janet", screen.scene.windows.get(2).elements.get(4).msg.get(8), "the editor follows the new file");
        type("[(string (slurp \"a:/u.janet\")) (string (slurp \"a:/t.janet\"))]");
        tick(20, "(\"(print 2)\" \"(print 1)\")\n> ");
        assertEquals("u.janet", screen.scene.windows.get(2).title, "the window's title follows the file");
    }

    // ---- Probe

    static final String PROGRAM = "(defn twice [x]\\n  (def y (* x 2))\\n  y)\\n\\n(defn work [n]\\n  (def a (twice n))\\n"
        + "  (def b (try (do\\n    (def q (twice a))\\n    (+ q 1)) ([e] 0)))\\n  (sleep 0.5)\\n  (+ a b))\\n\\n(var i 0)\\n(forever\\n  (work (++ i)))\\n";

    /** The rows of list id in Probe's window (the last opened). */
    List<String> rows(int w, int id) {
        var e = screen.scene.windows.get(w).elements.get(id);
        List<String> out = new ArrayList<>();
        if (e != null) for (Object o : (List<?>) e.msg.get(7)) out.add(o.toString());
        return out;
    }

    List<String> source(int w) {
        return rows(w, screen.scene.windows.get(w).elements.containsKey(100) ? 100 : 101);
    }

    String label(int w, int id) {
        var e = screen.scene.windows.get(w).elements.get(id);
        return e == null ? "" : e.msg.get(6).toString();
    }

    void send(String event) {
        m.editor.give((event + "\n").getBytes(StandardCharsets.UTF_8));
        tick(25, null);
    }

    int row(List<String> rows, String want) {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).contains(want)) return i;
        return fail("no " + want + " in " + rows);
    }

    /** Selects the row of list id holding want. */
    void pick(int w, int id, String want) {
        send("(select " + w + " " + id + " " + row(rows(w, id), want) + ")");
    }

    /** The line Probe marks as the one the task stands at. */
    String here(int w) {
        return source(w).stream().filter(r -> r.startsWith(" >") || r.startsWith("*>")).findFirst().orElse("nowhere in " + source(w)).substring(2).strip();
    }

    /** Baughn (2026-12-23): Probe shows a program's source, calls and variables, stops it at a line and steps it on. */
    @Test
    void probeStopsAndStepsAProgram() {
        type("(do (spit \"RAM:/p.janet\" \"" + PROGRAM + "\") (proc/start \"worker\" run-file \"RAM:/p.janet\"))");
        tick(40, "\n2\n> ");
        type("(probe)");
        tick(60, "\n3\n> ");
        tick(20, null);
        pick(3, 20, "worker");
        assertTrue(source(3).size() >= 15 && source(3).get(0).contains("1 (defn twice"), source(3) + " " + screen.console);
        // a breakpoint on a blank line goes to the next with code
        send("(select 3 " + (screen.scene.windows.get(3).elements.containsKey(100) ? 100 : 101) + " 3)");
        assertEquals(List.of(true), source(3).stream().filter(r -> r.startsWith("*")).map(r -> !r.contains("  4 ")).toList(), source(3).toString());
        send("(press 3 4)");
        // clear it again, and set one in work
        type("(do (table/clear breaks) (ea/line-breaks nil nil false) (put breaks \"RAM:/p.janet\" @{6 true}) (ea/line-breaks \"RAM:/p.janet\" [6] true))");
        tick(60, "\n1\n> ");
        for (int t = 0; t < 60 && !label(3, 9).startsWith("Stopped"); t++) tick(1, null);
        assertTrue(label(3, 9).startsWith("Stopped at p.janet line 6"), label(3, 9) + " " + screen.console);
        assertEquals("6   (def a (twice n))", here(3));
        assertTrue(rows(3, 21).get(0).startsWith("work 6"), rows(3, 21).toString());
        assertTrue(rows(3, 22).stream().anyMatch(r -> r.startsWith("n = ")), rows(3, 22).toString());
        // the computer runs on meanwhile
        type("(+ 40 2)");
        tick(20, "\n42\n> ");
        send("(press 3 1)");   // into the call
        assertEquals("2   (def y (* x 2))", here(3));
        assertTrue(rows(3, 22).stream().anyMatch(r -> r.startsWith("x = ")), rows(3, 22).toString());
        send("(press 3 1)");   // its last line: back to the caller, not to its first line
        assertTrue(here(3).startsWith("7 ") || here(3).startsWith("8 "), here(3));
        for (int k = 0; k < 6 && !here(3).startsWith("8 "); k++) send("(press 3 2)");
        assertEquals("8     (def q (twice a))", here(3));
        send("(press 3 1)");   // into a call inside a try
        assertEquals("2   (def y (* x 2))", here(3));
        assertTrue(rows(3, 21).stream().anyMatch(r -> r.startsWith("work ")), "the calls go on through the try: " + rows(3, 21));
        send("(press 3 3)");
        for (int k = 0; k < 6 && !here(3).startsWith("10 "); k++) send("(press 3 2)");
        assertEquals("10   (sleep 0.5)", here(3));
        send("(press 3 2)");   // over a sleep: it stops when it wakes
        assertEquals("11   (+ a b))", here(3));
        send("(press 3 4)");   // on, to the breakpoint in the next round
        assertEquals("6   (def a (twice n))", here(3));
        // closed, Probe takes its breakpoints along and lets the task go
        send("(closed 3)");
        assertNull(screen.scene.windows.get(3));
        type("(do (def before (length paused)) (sleep 2) [before (length paused) (length breaks) (length tasks)])");
        tick(80, "(0 0 0 ");
        assertFalse(screen.console.toString().contains("error"), screen.console.toString());
    }

    /** What the inspector did: any task's calls, their variables, and what is inside a value; one Probe at a time. */
    @Test
    void probeShowsTasksAndValues() {
        type("(proc/start \"sleeper\" (fn [] (var secret @[42 @{:deep \"down\"}]) (sleep 100) secret))");
        tick(20, "\n2\n> ");
        type("(probe)");
        tick(60, "\n3\n> ");
        tick(20, null);
        assertTrue(rows(3, 20).contains("sleeper"), rows(3, 20).toString());
        pick(3, 20, "waiting");
        assertTrue(rows(3, 21).get(0).startsWith("sleep"), rows(3, 21).toString());
        send("(select 3 21 1)");
        pick(3, 22, "secret = @[...] 2");
        assertTrue(rows(3, 22).contains("0 = 42"), rows(3, 22).toString());
        pick(3, 22, "1 = @{...}");
        assertTrue(rows(3, 22).contains(":deep = \"down\""), rows(3, 22).toString());
        assertTrue(label(3, 12).startsWith("secret > 1"), label(3, 12));
        pick(3, 22, ".. back");
        assertTrue(rows(3, 22).contains("0 = 42"), rows(3, 22).toString());
        type("(inspect)");
        tick(20, "\n3\n> ");
        assertNull(screen.scene.windows.get(4), "one Probe");
        assertEquals(3, screen.scene.active);
    }

    void press(int address) {
        m.bus.give(List.of(new Packet(0, address, PacketType.PRESS, 1, 0)));
    }

    /** Clicks a row of Probe's source (window 3). */
    void clickSource(int row) {
        send("(select 3 " + (screen.scene.windows.get(3).elements.containsKey(100) ? 100 : 101) + " " + row + ")");
    }

    static final String STEPS = String.join("\\n",
        "(sleep 10)",                                    // 1
        "(def rng (math/rng 1))",
        "(var got 0)",
        "(defn one [x]",
        "  (+ x 1))",                                    // 5
        "(defn two [x]",
        "  (one x))",
        "(def t (try (two 1) ([e] 0)))",
        "(def s (string/replace \\\"a\\\" (fn [m]",
        "  \\\"b\\\") \\\"cat\\\"))",                   // 10
        "(forever",
        "  (def v (bus/wait (fn [p]",
        "    (= :press (p :type))) 1))",
        "  (++ got))") + "\\n";

    /** A step goes on to the file's next form and past calls in a tail or a try; code the scheduler or C calls never stops. */
    @Test
    void probeStepsAFilesFormsAndNeverStopsTheScheduler() {
        type("(do (spit \"RAM:/q.janet\" \"" + STEPS + "\") (proc/start \"forms\" run-file \"RAM:/q.janet\"))");
        tick(20, "\n2\n> ");
        type("(probe)");
        tick(60, "\n3\n> ");
        tick(20, null);
        pick(3, 20, "waiting line 1");
        assertEquals("1 (sleep 10)", here(3), "a task that sleeps is shown where its program waits, not in the ROM");
        send("(press 3 1)");
        for (int t = 0; t < 250 && !label(3, 9).startsWith("Stopped"); t++) tick(1, null);
        tick(10, null);   // (the source comes after the state)
        assertEquals("2 (def rng (math/rng 1))", here(3));
        assertTrue(rows(3, 21).get(0).startsWith("(program) 2") && rows(3, 21).size() == 1, rows(3, 21).toString());
        for (int k = 0; k < 10 && !here(3).startsWith("8 "); k++) send("(press 3 2)");
        assertEquals("8 (def t (try (two 1) ([e] 0)))", here(3));
        send("(press 3 2)");
        assertTrue(here(3).startsWith("9 "), "over a try in one step: " + here(3));
        send("(press 3 2)");   // (string/replace calls the function on line 10: it isn't stopped there, nor broken)
        assertTrue(here(3).startsWith("11 "), here(3) + " " + screen.console);
        send("(press 3 2)");
        assertTrue(here(3).startsWith("12 "), "the loop's body, though Janet makes a function of it: " + here(3));
        // its definitions are the program's, values that aren't data among them
        pick(3, 20, "forms");
        assertTrue(rows(3, 22).stream().anyMatch(r -> r.startsWith("rng = <core/rng")), rows(3, 22).toString());
        assertTrue(rows(3, 22).containsAll(List.of("t = 2", "s = \"cbt\"")), rows(3, 22).toString());
        // a breakpoint in a bus/wait test, which runs in the scheduler: the computer lives on
        clickSource(12);
        assertTrue(source(3).get(12).startsWith("*"), source(3).toString());
        pick(3, 20, "stopped");
        send("(press 3 4)");
        tick(10, null);
        press(23);
        tick(10, null);
        type("(+ 40 2)");
        tick(20, "\n42\n> ");
        // the program shown is closed: Probe goes on with the Shell
        pick(3, 20, "forms");
        type("(proc/close 2)");
        tick(40, null);
        assertNull(screen.scene.windows.get(3).ask, String.valueOf(screen.scene.windows.get(3).ask));
        assertEquals("Shell", rows(3, 20).get(0));
        // closed from outside, it still takes its breakpoints along
        type("(proc/close 3)");
        tick(20, null);
        type("(length breaks)");
        tick(20, "\n0\n> ");
    }

    /** Out of a call that ends a try; a breakpoint can't cut an import short; a Shell inside a program leaves its output alone. */
    @Test
    void probeLeavesATryAndAnImportWhole() {
        type("(do (spit \"RAM:/lb.janet\" \"(defn helper [x]\\n  (+ x 1))\\n\")"
            + " (spit \"RAM:/la.janet\" \"(import RAM:/lb :as lb)\\n(def before 1)\\n(def mid (lb/helper 1))\\n(def after 3)\\n\")"
            + " (spit \"RAM:/m.janet\" \"(defn tick []\\n  (sleep 0.5)\\n  (print \\\"tock\\\"))\\n(forever\\n  (try (tick) ([e] nil)))\\n\")"
            + " (proc/start \"ticks\" run-file \"RAM:/m.janet\"))");
        tick(60, "\n2\n> ");
        type("(probe)");
        tick(60, "\n3\n> ");
        tick(20, null);
        pick(3, 20, "waiting line 2");
        send("(press 3 3)");
        assertTrue(label(3, 9).startsWith("Stopped") && here(3).startsWith("4 ") || here(3).startsWith("5 "), label(3, 9) + here(3));
        send("(press 3 4)");
        type("(do (put breaks \"RAM:/lb.janet\" @{2 true}) (import RAM:/la :as la) nil)");
        tick(60, "\n> ");
        type("[la/before la/mid la/after]");
        tick(60, "(1 2 3)\n> ");
        send("(pick 3 \"Probe\" \"Shell here\")");
        tick(20, null);
        assertEquals("Shell in ticks", screen.scene.windows.get(4).title);
        m.editor.give("(submit 4 2 1 \"(tick)\")\n".getBytes(StandardCharsets.UTF_8));
        tick(40, null);
        assertTrue(screen.log(4).contains("nil"), "it knows the program's names: " + screen.log(4));
        m.editor.give("(submit 4 2 2 \"(proc/tab)\")\n".getBytes(StandardCharsets.UTF_8));
        tick(20, null);
        assertTrue(screen.log(4).contains("(proc/tab)\n4\n"), "its own window, not the program's: " + screen.log(4));
        assertEquals(1, screen.log(4).split("tock", -1).length - 1, "only what was typed there prints there: " + screen.log(4));
    }

    /** Break ends a Shell form that Probe stopped, or that a long step is running, and the Shell takes the next. */
    @Test
    void breakEndsAStoppedForm() {
        type("(do (debug) (forever))");
        tick(80, null);
        assertEquals("Probe", screen.scene.windows.get(2).title, screen.console.toString());
        breakTab(1);
        tick(20, "stopped by Break\n> ");
        type("[(length paused) (length stepping)]");
        tick(20, "(0 0)\n> ");
        type("(do (spit \"RAM:/l.janet\" \"(defn spin []\\n  (var i 0)\\n  (while true\\n    (++ i)\\n    (+ i 1)))\\n\") (load \"RAM:/l.janet\"))");
        tick(20, "\n> ");
        type("(do (debug) (spin))");
        tick(40, null);
        send("(press 2 3)");   // out of a call that never ends
        breakTab(1);
        tick(40, "stopped by Break\n> ");
        type("[(length paused) (length stepping) (length ready)]");
        tick(20, "(0 0 0)\n> ");
    }

    /** A bus/on breakpoint stops one task, not one a packet; a crash in every packet's task asks once, and Ignore holds a while. */
    @Test
    void busyHandlersDontPileUp() {
        type("(do (spit \"RAM:/h.janet\" \"(var n 0)\\n(bus/on :press (fn [p]\\n  (++ n)\\n  (when (> n 100) (error \\\"full\\\"))))\\n(forever (sleep 1))\\n\")"
            + " (proc/start \"busy\" run-file \"RAM:/h.janet\"))");
        tick(40, "\n2\n> ");
        type("(probe)");
        tick(60, "\n3\n> ");
        tick(20, null);
        pick(3, 20, "busy");
        clickSource(2);
        for (int k = 0; k < 6; k++) {
            press(23);
            tick(3, null);
        }
        tick(20, null);
        assertEquals(1, rows(3, 20).stream().filter(r -> r.startsWith(" stopped")).count(), rows(3, 20).toString());
        assertTrue(label(3, 9).startsWith("Stopped at h.janet line 3"), label(3, 9));
        send("(press 3 4)");
        clickSource(2);   // (the breakpoint goes)
        // a test of packets that breaks is a crash of its program, not the computer's end
        type("(proc/start \"broken\" (fn [] (bus/wait (fn [p] (+ nil 1)))))");
        tick(20, "\n4\n> ");
        type("(proc/start \"storm\" (fn [] (bus/on :press (fn [p] (error \"again\")))))");
        tick(20, "\n5\n> ");
        for (int k = 0; k < 5; k++) {
            press(23);
            tick(3, null);
        }
        assertNotNull(screen.scene.windows.get(4).ask, "the broken test's box");
        assertNotNull(screen.scene.windows.get(5).ask, "the storm's box");
        type("(length failed)");
        tick(20, "\n2\n> ");   // (one kept for each box)
        send("(answer 5 65001 1)");
        press(23);
        tick(10, null);
        assertNull(screen.scene.windows.get(5).ask, "ignored: the same crash stays quiet a while");
        tick(200, null);
        press(23);
        tick(10, null);
        assertNotNull(screen.scene.windows.get(5).ask, "and is told again after it");
        type("(proc/close 5)");
        tick(20, null);
        type("(proc/start \"next\" (fn [] (sleep 1) (error \"mine\")))");
        tick(20, "\n5\n> ");
        tick(30, null);
        assertNotNull(screen.scene.windows.get(5).ask, "a new program in that window has its own box");
    }

    /**
     * Baughn (2026-12-23): a crashed task says so in a red box over its program's window; Probe opens where it crashed.
     * One box for a program, behind any requester of its own; a task stopped by Break has none.
     */
    @Test
    void aCrashedTaskSaysSo() {
        type("(do (spit \"RAM:/bad.janet\" \"(defn f [a]\\n  (def b (* 2 a))\\n  (+ b nil))\\n(f 21)\\n\")"
            + " (proc/start \"bad\" run-file \"RAM:/bad.janet\"))");
        tick(40, "\n2\n> ");
        tick(10, null);
        var ask = screen.scene.windows.get(2).ask;
        assertNotNull(ask, screen.console.toString());
        assertTrue(ask.toString().contains("at bad.janet line 3") && ask.toString().contains("Task halted. Dynamo fault 0000"), ask.toString());
        assertEquals("fault", ((mods.eln.robotics.computer.screen.Form.Keyword) ask.get(6)).name());
        send("(answer 2 65001 0)");
        tick(60, null);
        assertNull(screen.scene.windows.get(2).ask);
        assertTrue(label(3, 9).startsWith("Crash at bad.janet:3"), label(3, 9) + " " + screen.console);
        assertEquals("3   (+ b nil))", here(3));
        assertTrue(rows(3, 22).containsAll(List.of("a = 21", "b = 42")), rows(3, 22).toString());
        // a program's own requester stays until it is answered; its crash's box comes after it
        type("(proc/start \"asks\" (fn [] (def t (proc/tab)) (ui/ask t 1 \"Mine\" \"?\" [\"OK\"] (fn [i] (print \"answered\"))) (error \"oops\")))");
        tick(20, "\n4\n> ");
        tick(5, null);
        assertEquals("Mine", screen.scene.windows.get(4).ask.get(3));
        send("(answer 4 1 0)");
        assertEquals("Program fault", screen.scene.windows.get(4).ask.get(3));
        send("(answer 4 65001 1)");
        assertNull(screen.scene.windows.get(4).ask);
        // Break isn't a crash
        type("(proc/start \"loop\" (fn [] (forever)))");
        tick(5, null);
        m.pressBreak();
        send("(break 5)");
        assertNotNull(screen.scene.windows.get(5), "the window stays");
        assertNull(screen.scene.windows.get(5).ask);
    }

    @Test
    void filesOpensAnEditor() {
        m.floppy.insert(0, new Floppy(java.util.UUID.randomUUID(), null, false));
        type("(do (disk/format :a) (spit \"a:/x.janet\" \"(print 1)\") (files))");
        tick(60, "\n2\n> ");
        m.editor.give("(select 2 2 0)\n".getBytes(StandardCharsets.UTF_8));
        for (int t = 0; t < 20 && screen.scene.windows.get(3) == null; t++) tick(1, null);
        assertNotNull(screen.scene.windows.get(3), "an editor tab; console: " + screen.console);
        tick(5, null);   // (its window comes before what is in it)
        assertEquals("(print 1)", screen.scene.windows.get(3).elements.get(4).msg.get(10));
    }

    @Test
    void aRawAreaGetsKeysAndClicks() {
        type("(do (def t (proc/new-tab \"game\")) (ui/raw t 1 0 0 20 5 (fn [k m] (ui/text t 2 0 0 :white (string \"key \" k \" \" m))) (fn [x y] (ui/text t 3 0 1 :white (string \"click \" x \" \" y)))) t)");
        tick(20, "\n2\n> ");
        assertEquals("raw", screen.scene.windows.get(2).elements.get(1).kind);
        m.editor.give("(key 2 1 \"left\" 2)\n(click 2 1 4 3)\n".getBytes(StandardCharsets.UTF_8));
        tick(5, null);
        assertEquals("key left 2", screen.scene.windows.get(2).elements.get(2).msg.get(6));
        assertEquals("click 4 3", screen.scene.windows.get(2).elements.get(3).msg.get(6));
    }

    /** The handbook's example (janet.md, "Drawing your own screen"), as printed there. */
    @Test
    void theHandbookCounterWorks() {
        type("(var n 0)");
        tick(20, "> ");
        type("(defn show [t] (ui/text t 2 2 1 :yellow (string \"count: \" n)))");
        tick(20, "> ");
        type("(defn up [t] (++ n) (show t))");
        tick(20, "> ");
        type("(defn down [t] (-- n) (show t))");
        tick(20, "> ");
        type("(defn counter [] (def t (proc/tab)) (ui/clear t) (ui/button t 3 2 3 5 \"+1\" |(up t)) (ui/button t 4 8 3 5 \"-1\" |(down t)) (show t))");
        tick(20, "> ");
        type("(proc/start \"counter\" counter)");
        tick(20, "\n2\n> ");
        assertEquals("count: 0", screen.scene.windows.get(2).elements.get(2).msg.get(6));
        m.editor.give("(press 2 3)\n(press 2 3)\n(press 2 4)\n".getBytes(StandardCharsets.UTF_8));
        tick(5, null);
        assertEquals("count: 1", screen.scene.windows.get(2).elements.get(2).msg.get(6));
    }

    /** Ctrl+C on a tab made by proc/new-tab (whose process prints nowhere) used to halt the computer (check 8). */
    @Test
    void breakOnABareTabKeepsRunning() {
        type("(proc/new-tab \"game\")");
        tick(20, "\n2\n> ");
        m.editor.give("(break 2)\n".getBytes(StandardCharsets.UTF_8));
        tick(5, null);
        type("(+ 20 3)");
        tick(20, "\n23\n> ");
        assertFalse(m.halted());
    }

    /** A line longer than other events' 256 bytes is taken (the handbook's counter example is 260). */
    @Test
    void aLongLineIsTaken() {
        String expr = "(+ " + "1 ".repeat(200) + ")";
        var host = new mods.eln.robotics.computer.screen.ScreenHost();
        host.fromComputer("(window 1 1 2 78 22 \"Shell\" [:close])\n(line 1 2 0 -1 :fill \"> \")\n".getBytes(StandardCharsets.UTF_8));
        assertNotNull(host.check(new String(screen.submit(expr), StandardCharsets.UTF_8).trim()));
        type(expr);
        tick(20, "\n200\n> ");
    }
}
