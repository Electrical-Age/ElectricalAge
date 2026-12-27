package mods.eln.robotics.computer.hw;

import mods.eln.bus.Packet;
import mods.eln.bus.PacketType;
import mods.eln.robotics.computer.cpu.Memory;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/** A computer driven as the world drives it: ticks on this thread, slices on the pool, saves between slices. */
class RunnerTest {
    /** Tick (as the server would, 1 ms apart so slices finish) until cond holds for the screen. */
    static void until(Runner r, ScreenProbe s, java.util.function.BooleanSupplier cond) {
        for (int t = 0; t < 2000; t++) {
            r.tick(true);
            s.feed(r.takeEditor(), r.takeTerminal());
            if (cond.getAsBoolean()) return;
            try {
                Thread.sleep(1);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }
        fail("not reached; log: " + s.log() + "; console: " + s.console);
    }

    @Test
    void bootsOnThePoolAndAnswers() throws IOException {
        Runner r = new Runner(JanetRomTest.machine(2));
        ScreenProbe s = new ScreenProbe();
        until(r, s, s::ready);
        r.toEditor(s.submit("(* 6 7)"));
        until(r, s, () -> s.done() && s.log().contains("\n42\n"));
        r.awaitIdle();
        assertFalse(r.machine.runnable(), "asleep waiting for input");
    }

    /**
     * lashtear (2026-11-23): a halted computer kept the screen events sent to it (Ctrl+S on a 33 KB file, again and
     * again), and Reset handed them, and half of one, to the program it started. Reset drops them.
     */
    @Test
    void resetDropsWhatTheOldProgramNeverRead() throws IOException {
        Runner r = new Runner(JanetRomTest.machine(2));
        ScreenProbe s = new ScreenProbe();
        until(r, s, s::ready);
        r.awaitIdle();
        r.hold(() -> r.machine.halted = true);
        byte[] big = ("(save 9 4 1 \"0\" [[0 1 [\"" + "x".repeat(40_000) + "\"]]])\n").getBytes(StandardCharsets.UTF_8);
        for (int k = 0; k < 3; k++) r.toEditor(big);   // (more than the channel holds: the rest waits in the runner)
        r.tick(true);
        r.awaitIdle();
        assertTrue(r.machine.editor.status() % 2 == 1, "input waiting in the channel");
        assertTrue(r.screenInputWaiting() > 0, "and in the runner");
        r.hold(() -> r.machine.reset(Machine.RESET_POWER));   // (as the Reset button does)
        r.tick(true);
        r.awaitIdle();
        assertEquals(0, r.screenInputWaiting(), "nothing waiting in the runner after the reset");
        // (the check that guards the drop: kept, the runner's events would be in the channel by now)
        assertEquals(0, r.machine.editor.status() & 1, "nor in the channel");
        ScreenProbe again = new ScreenProbe();
        until(r, again, again::ready);
        r.toEditor(again.submit("(* 6 7)"));
        until(r, again, () -> again.done() && again.log().contains("\n42\n"));
    }

    @Test
    void aSaveResumesMidSession() throws IOException {
        Runner r = new Runner(JanetRomTest.machine(2));
        ScreenProbe s = new ScreenProbe();
        until(r, s, s::ready);
        r.toEditor(s.submit("(def answer 1234)"));
        until(r, s, () -> s.done() && s.log().contains("\n1234\n"));
        r.awaitIdle();
        r.requestSave();
        r.tick(false);
        Machine.Saved saved = r.takeSaved();
        assertNotNull(saved);
        // the running computer goes on and changes its RAM; the save mustn't see that
        r.toEditor(s.submit("(def answer 99)"));
        until(r, s, () -> s.done() && s.log().contains("\n99\n"));

        ByteArrayOutputStream file = new ByteArrayOutputStream();
        saved.write(file);
        Machine m = JanetRomTest.machine(2);
        assertTrue(m.load(Machine.Saved.read(new ByteArrayInputStream(file.toByteArray()))));
        Runner back = new Runner(m);
        ScreenProbe s2 = new ScreenProbe();
        // the host keeps the screen's scene with the save and replays it (the computer doesn't redraw)
        s2.feed(String.join("\n", s.scene.replay()).concat("\n").getBytes(StandardCharsets.UTF_8), new byte[0]);
        back.toEditor(s2.submit("answer"));
        until(back, s2, () -> s2.log().contains("> answer\n1234\n"));
    }

    private static int register(int device, int register) {
        return device << 12 | register;
    }

    /** A program that set its transfer buffers once goes on using them after a save; a save without them still resumes. */
    @Test
    void aSaveKeepsTheBlockTransferRegisters() throws IOException {
        Machine m = JanetRomTest.machine(2);
        int[] set = {Console.TX_ADDR, 0x123400, Console.TX_LEN, 77, Console.RX_ADDR, 0x234500, Console.RX_CAP, 512};
        for (int d : new int[]{Machine.TERMINAL, Machine.EDITOR})
            for (int i = 0; i < set.length; i += 2) m.write(register(d, set[i]), 4, set[i + 1] + d);
        Machine.Saved saved = m.save();
        Machine back = JanetRomTest.machine(2);
        assertTrue(back.load(saved));
        for (int d : new int[]{Machine.TERMINAL, Machine.EDITOR})
            for (int i = 0; i < set.length; i += 2) assertEquals(set[i + 1] + d, back.read(register(d, set[i]), 4), "device " + d + " register " + set[i]);
        int consoles = 2 * (5 * 4 + 1), bus = 6 * 4 + Packet.MAX_DATA + 1, floppy = 7 * 4 + 2;
        int before = saved.state().length - consoles - bus - floppy;
        Machine old = JanetRomTest.machine(2);
        assertTrue(old.load(new Machine.Saved(java.util.Arrays.copyOf(saved.state(), before), saved.pages())), "a save from before");
        assertEquals(0, old.read(register(Machine.EDITOR, Console.TX_ADDR), 4));
    }

    /** A disk transfer in progress comes back as failed, and says so: its program sleeps until the drive's interrupt. */
    @Test
    void aSaveFailsTheDiskTransferInProgress() throws IOException {
        Machine m = JanetRomTest.machine(2);
        m.floppy.insert(1, new Floppy(java.util.UUID.randomUUID(), null, false));
        m.floppy.write(FloppyController.IRQ, 1);
        DevicesTest.cmd(m.floppy, 1, 3, Memory.SLOT_BYTES, 100, 1);
        assertEquals(1, m.floppy.read(FloppyController.STATUS) & 7, "busy");
        Machine back = JanetRomTest.machine(2);
        assertTrue(back.load(m.save()));
        assertEquals(6, back.floppy.read(FloppyController.STATUS) & 7, "done, with an error");
        assertEquals(FloppyController.ERR_NO_DISK, back.floppy.read(FloppyController.ERROR));
        for (int r : new int[]{FloppyController.DRIVE, FloppyController.LBA, FloppyController.ADDR, FloppyController.COUNT, FloppyController.IRQ, FloppyController.CHANGED})
            assertEquals(m.floppy.read(r), back.floppy.read(r), "register " + r);
        assertTrue(back.floppy.interrupt(), "wakes the program");

        m.tick();
        back = JanetRomTest.machine(2);
        assertTrue(back.load(m.save()));
        assertEquals(2, back.floppy.read(FloppyController.STATUS) & 7, "a finished one stays finished, without an error");
    }

    @Test
    void aSaveKeepsThePacketBeingSentAndTheOneBeingRead() throws IOException {
        Machine m = JanetRomTest.machine(2);
        m.bus.write(BusDevice.TX_TARGET, 40);
        m.bus.write(BusDevice.TX_TYPE, PacketType.DATA.id);
        m.bus.write(BusDevice.TX_SOURCE, 77);
        m.bus.write(BusDevice.TX_INDEX, 8);
        m.bus.write(BusDevice.TX_VALUE, Float.floatToRawIntBits(2.5f));
        m.bus.write(BusDevice.TX_LEN, 5);
        m.bus.write(BusDevice.TX_DATA, 0x04030201);
        m.bus.write(BusDevice.TX_DATA + 4, 0x05);
        Packet read = Packet.data(200, 41, 3, new byte[]{7, 8, 9});
        m.bus.give(java.util.List.of(read));
        m.bus.write(BusDevice.RX_POP, 1);
        Machine back = JanetRomTest.machine(2);
        assertTrue(back.load(m.save()));
        for (int r : new int[]{BusDevice.TX_VALUE, BusDevice.RX_TARGET, BusDevice.RX_SOURCE, BusDevice.RX_TYPE, BusDevice.RX_INDEX, BusDevice.RX_LEN, BusDevice.RX_DATA})
            assertEquals(m.bus.read(r), back.bus.read(r), "register " + r);
        assertEquals(3, back.bus.read(BusDevice.RX_LEN));
        back.bus.write(BusDevice.SEND, 2);
        assertEquals(java.util.List.of(Packet.data(40, 77, 8, new byte[]{1, 2, 3, 4, 5})), back.bus.take());
    }

    @Test
    void aChangedRomColdBoots() throws IOException {
        Machine m = JanetRomTest.machine(2);
        Machine.Saved saved = m.save();
        Machine other = new Machine();
        other.mem.setRom(0, new mods.eln.robotics.computer.cpu.Rom(new byte[4096]));
        other.mem.setRam(1, Machine.RAM_CHIP);
        other.mem.setRam(2, Machine.RAM_CHIP);
        assertFalse(other.load(saved));
        assertEquals(0x1000, other.cpu.pc);
    }

    @Test
    void aChangedRomColdBootsAndRunsJanetAgain() throws IOException {
        Machine m = JanetRomTest.machine(2);
        Runner r = new Runner(m);
        ScreenProbe s = new ScreenProbe();
        until(r, s, s::ready);
        r.awaitIdle();
        Machine.Saved saved = m.save();
        // the same chips, but the ROM image changed (a mod update): one byte of padding past its end
        byte[] rom = JanetRomTest.class.getResourceAsStream("/eln/computer/rom/janet.rom").readAllBytes();
        Machine other = new Machine();
        other.mem.setRom(0, new mods.eln.robotics.computer.cpu.Rom(java.util.Arrays.copyOf(rom, rom.length + 4)));
        other.mem.setRam(1, Machine.RAM_CHIP);
        other.mem.setRam(2, Machine.RAM_CHIP);
        assertFalse(other.load(saved));
        ScreenProbe s2 = new ScreenProbe();
        until(new Runner(other), s2, () -> s2.console.indexOf("Janet 1.41.2 on Electrical Age") >= 0);
    }

    @Test
    void aKickAnswersWithinTheTick() throws IOException, InterruptedException {
        Runner r = new Runner(JanetRomTest.machine(2));
        ScreenProbe s = new ScreenProbe();
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        // the screen's output as it is made, in order, from whichever thread holds the machine (the host's way)
        r.screenOut = (resets, d, t) -> {
            synchronized (s) {
                s.feed(d, t);
                if (s.log().contains("> (+ 40 2)\n42\n")) done.countDown();
            }
        };
        for (int t = 0; t < 2000 && !s.ready(); t++) {
            r.tick(true);
            assertEquals(0, r.takeEditor().length, "nothing left for the exchange's buffers");
            Thread.sleep(1);
        }
        assertTrue(s.ready(), "booted to the REPL through screenOut alone; console: " + s.console);
        r.awaitIdle();
        // (the boot's last slices, finishing the stdlib's start: 2 to 4 ticks' worth; then a new tick's budget)
        for (int t = 0; t < 10 && r.machine.runnable(); t++) {
            r.tick(true);
            r.awaitIdle();
        }
        assertFalse(r.machine.runnable(), "asleep at the prompt within 10 ticks of it showing");
        r.tick(true);
        r.awaitIdle();
        // no tick() from here: the kick alone runs the computer, on what is left of this tick's budget
        r.toEditor(s.submit("(+ 40 2)"));
        r.kick();
        assertTrue(done.await(5, java.util.concurrent.TimeUnit.SECONDS), s.log());
    }

    @Test
    void holdAndStopKeepKicksOff() throws IOException {
        Runner r = new Runner(JanetRomTest.machine(2));
        ScreenProbe s = new ScreenProbe();
        until(r, s, s::ready);
        int[] pcs = new int[2];
        r.hold(() -> {
            pcs[0] = r.machine.cpu.pc;
            r.toEditor(s.submit("(+ 1 1)"));
            r.kick();   // (held: it must not run)
            pcs[1] = r.machine.cpu.pc;
        });
        assertEquals(pcs[0], pcs[1]);
        r.stop();
        r.toEditor(s.submit("(+ 2 2)"));
        r.kick();
        assertFalse(r.tick(true), "a stopped runner doesn't exchange");
        r.hold(() -> {
        });   // (runs inline on a stopped runner rather than waiting forever)
    }
}
