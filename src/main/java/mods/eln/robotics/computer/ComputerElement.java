package mods.eln.robotics.computer;

import mods.eln.api.MachineState;
import mods.eln.api.element.ElementMachine;
import mods.eln.api.element.Machines;
import mods.eln.bus.BusChannel;
import mods.eln.bus.BusPort;
import mods.eln.bus.Packet;
import mods.eln.gui.ElnNodeMenu;
import mods.eln.i18n.I18N;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.misc.Utils;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeElement;
import mods.eln.node.transparent.TransparentNodeElementInventory;
import mods.eln.robotics.computer.cpu.Rom;
import mods.eln.robotics.computer.hw.Floppy;
import mods.eln.robotics.computer.hw.Machine;
import mods.eln.robotics.computer.hw.Runner;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.ThermalLoad;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The robotics computer (ComputerDescriptor). Slots 0..7 hold its chips (slot k's chip at k MB), 8 and 9 its floppies
 * (drives A and B). Changing a chip rebuilds the machine and cold-boots it (Baughn: RAM is volatile; a chip pulled
 * from a running computer resets it). Each tick its Runner exchanges with it: bus packets in and out, the colour
 * channels' levels, and the screen: the display channel's messages go into a ScreenHost, which keeps the scene
 * (players opening the screen get it from there, without asking the computer) and batches what the players watching
 * get; their events go the other way, checked. Saving takes its RAM copy-on-write and writes it, and the scene, beside
 * the world (ComputerStore); the NBT keeps only its id.
 */
public class ComputerElement extends TransparentNodeElement implements mods.eln.node.PoweredDevice {
    public static final int CHIP_SLOTS = 8, DRIVE_A = 8, DRIVE_B = 9;
    /** Its state, for the lamp, the screen and Jade. */
    public static final byte OFF = 0, RUNNING = 1, SLEEPING = 2, HALTED = 3, NO_CHIPS = 4;
    /** Screen packets: reset, its address, Break, a screen protocol event (one line). */
    public static final byte RESET_ID = 2, SET_ADDRESS_ID = 3, BREAK_ID = 4, SCREEN_EVENT_ID = 7, POWER_ID = 8;
    /** Server-to-screen packets: protocol lines to apply. */
    public static final byte SCREEN_ID = 4, CELLS_ID = 5;
    /** Events a player may send a tick (Argon's review: clients are untrusted). */
    static final int EVENTS_PER_TICK = 20;

    final ElementMachine machine;
    public final BusPort port;
    final TransparentNodeElementInventory inventory = new TransparentNodeElementInventory(10, 16, this);
    UUID id = UUID.randomUUID();
    Runner runner;
    /** The chips the machine was built from (item ids by slot), to see a change. */
    String builtFrom = "";
    boolean loadPending = true;
    byte status = OFF;
    public final mods.eln.robotics.computer.screen.ScreenHost screen = new mods.eln.robotics.computer.screen.ScreenHost();
    /** The players with the screen open, as watch() last saw them (the first of them operates it). */
    volatile List<ServerPlayer> typing = List.of();
    /**
     * The one player whose events the computer takes (Baughn 2026-11-24: "Computers are single user in principle"):
     * the first of those with the screen open; everyone else only watches. Submission and save numbers belong to the
     * computer: each new operator starts after the highest one it has seen (seqHigh), so a line's busy mark and a
     * save's answer can't be taken for another player's.
     */
    volatile ServerPlayer operator;
    volatile long seqHigh;
    /** How near a player must be to get the monitor's picture, blocks. */
    public static final double MONITOR_RANGE = 24;
    final Map<UUID, Integer> eventsThisTick = new java.util.concurrent.ConcurrentHashMap<>();
    int seenResets = -1;
    /** Its power switch (Baughn: power on/off beside Reset). Off: it stops and its RAM is lost; on: a cold boot. */
    boolean switchedOn = true;
    final UUID[] mountedDisk = new UUID[2];
    /** Drive sounds (todo #541): ticks each drive's motor keeps spinning, and the drives spinning as last synced. */
    final int[] spinTicks = new int[2];
    byte spinning;
    /** How long a drive spins on after its last read or write (and after a disk goes in). */
    static final int SPIN_ON_TICKS = 50, SPIN_INSERT_TICKS = 20;
    final Floppy[] floppies = new Floppy[2];
    final double[] levels = new double[BusChannel.COUNT];

    public ComputerElement(TransparentNode node, TransparentNodeDescriptor d) {
        super(node, d);
        machine = Machines.forElement(this, ComputerDescriptor.spec());
        port = machine.busPort();
        port.listen(true);
        slowProcessList.add(this::step);
    }

    MinecraftServer server() {
        var l = node.coordonate.world();
        return l == null ? null : l.getServer();
    }

    // ---- chips and disks

    static String chipKey(ItemStack s) {
        return s.isEmpty() || !(s.getItem() instanceof ChipItem c) ? "-" : c.kind.name();
    }

    String chipsNow() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < CHIP_SLOTS; i++) b.append(chipKey(inventory.getItem(i))).append(',');
        return b.toString();
    }

    /** The machine from the chips now in the slots, cold-booted; none if no slot holds a chip. */
    void rebuild() {
        String now = chipsNow();
        if (runner != null) {
            runner.stop();
            unmountAll();
        }
        runner = null;
        builtFrom = now;
        Machine m = new Machine();
        m.hello = concat(HELLO, programOperatorLine(operator));
        boolean any = false;
        for (int s = 0; s < CHIP_SLOTS; s++) {
            ItemStack st = inventory.getItem(s);
            if (!(st.getItem() instanceof ChipItem c)) continue;
            switch (c.kind) {
                case RAM -> m.mem.setRam(s, Machine.RAM_CHIP);
                case JANET, BOOT -> {
                    Rom r = c.kind == ChipItem.Kind.JANET ? Roms.janet() : Roms.boot();
                    if (r != null) m.mem.setRom(s, r);
                }
            }
            any = true;
        }
        if (!any) return;
        m.reset(Machine.RESET_POWER);
        synchronized (screen) {
            screen.reset();
            seenResets = m.resets();
        }
        runner = newRunner(m);
        syncDisks();
    }

    /** Put the floppies in the drive slots into the drives (and take out what left). */
    void syncDisks() {
        MinecraftServer s = server();
        for (int d = 0; d < 2; d++) {
            ItemStack st = inventory.getItem(DRIVE_A + d);
            UUID want = null;
            if (st.getItem() instanceof FloppyItem && s != null) {
                want = FloppyItem.disk(st);
                if (want == null || (!want.equals(mountedDisk[d]) && !ComputerStore.mount(want))) {
                    // a blank disk, or a clone of one in another drive: it gets a disk of its own
                    UUID fresh = UUID.randomUUID();
                    if (want != null) ComputerStore.copyFloppy(s, want, fresh);
                    else if (st.getItem() instanceof ProgramDiskItem pd && pd.image() != null) ComputerStore.saveFloppy(s, fresh, pd.image());
                    FloppyItem.setDisk(st, fresh);
                    want = fresh;
                    ComputerStore.mount(want);
                }
            }
            if (java.util.Objects.equals(want, mountedDisk[d])) {
                if (floppies[d] != null) floppies[d].writeProtected = FloppyItem.writeProtected(st);
                continue;
            }
            eject(d);
            if (want != null) {
                floppies[d] = new Floppy(want, ComputerStore.loadFloppy(s, want), FloppyItem.writeProtected(st));
                mountedDisk[d] = want;
                if (runner != null) runner.insert(d, floppies[d]);
            }
        }
    }

    void eject(int d) {
        if (mountedDisk[d] == null) return;
        if (runner != null) {
            Runner r = runner;
            r.insert(d, null);
            r.hold(() -> {
                r.machine.floppy.insert(d, null);
                saveDisk(d);
            });
        } else saveDisk(d);
        ComputerStore.unmount(mountedDisk[d]);
        mountedDisk[d] = null;
        floppies[d] = null;
    }

    void saveDisk(int d) {
        MinecraftServer s = server();
        if (floppies[d] != null && floppies[d].dirty() && s != null) ComputerStore.saveFloppy(s, floppies[d].id, floppies[d].snapshot());
    }

    void unmountAll() {
        for (int d = 0; d < 2; d++) eject(d);
    }

    @Override
    public Container getInventory() {
        return inventory;
    }

    @Override
    public void inventoryChange(Container inv) {
        super.inventoryChange(inv);
        UUID[] before = mountedDisk.clone();
        if (!chipsNow().equals(builtFrom)) rebuild();
        else syncDisks();
        for (int d = 0; d < 2; d++)
            if (!java.util.Objects.equals(before[d], mountedDisk[d])) {
                driveSound(mountedDisk[d] != null ? "eln:floppy_insert" : "eln:floppy_eject", 0.6f, 1f);
                if (mountedDisk[d] != null) spinTicks[d] = Math.max(spinTicks[d], SPIN_INSERT_TICKS);
            }
        needPublish();
    }

    // ---- the tick

    void step(double dt) {
        if (loadPending) {
            loadPending = false;
            resume();
            var l = node.coordonate.world();
            if (l != null) ScreenEventPayload.add(l, node.coordonate.pos(), this);
        }
        if (runner == null) {
            port.tap(false);
            setStatus(chipsNow().replace("-,", "").isEmpty() ? NO_CHIPS : OFF);
            return;
        }
        boolean powered = switchedOn && machine.state() == MachineState.RUNNING;
        List<Packet> in = new ArrayList<>();
        for (Packet k; (k = port.poll()) != null; ) in.add(k);
        if (!in.isEmpty()) runner.deliver(in);
        port.tap(powered && runner.tapping());   // (Bus Monitor: every packet on the wire)
        List<Packet> overheard = new ArrayList<>();
        for (Packet k; (k = port.pollTap()) != null; ) overheard.add(k);
        if (!overheard.isEmpty()) runner.overhear(overheard);
        for (int c = 0; c < levels.length; c++) levels[c] = port.read(c);
        runner.busState(port.address(), port.bus() != null, levels);
        var world = node.coordonate.world();
        if (world != null) runner.worldTime(world.getOverworldClockTime());   // (as the menu bar's clock: ComputerScreen.clock)
        if (runner.tick(powered)) {   // (its screen output went to screenOutput)
            for (Packet p : runner.takePackets()) port.send(p);
            if (powered) machine.takeJoules(machine.ratedJoulesPerTick() * Math.min(1.0, runner.lastRan() / (double) runner.budget));
        }
        driveSounds(runner.machine.floppy);
        watch();
        eventsThisTick.clear();
        Machine m = runner.machine;   // (halted is volatile)
        setStatus(!powered ? OFF : m.halted() ? HALTED : runner.running() || runner.lastRan() > 0 ? RUNNING : SLEEPING);
    }

    /** The drives' head steps as ticks (a seek's burst if several this tick), and their motors' spin for the client's whir. */
    void driveSounds(mods.eln.robotics.computer.hw.FloppyController fc) {
        byte spin = 0;
        for (int d = 0; d < 2; d++) {
            if (fc.takeAccess(d)) spinTicks[d] = Math.max(spinTicks[d], SPIN_ON_TICKS);
            int n = fc.takeSteps(d);
            if (n == 1) driveSound("eln:floppy_step", 0.25f, 0.95f + 0.1f * (float) Math.random());
            else if (n > 1) driveSound("eln:floppy_seek", 0.25f, 0.95f + 0.1f * (float) Math.random());
            if (spinTicks[d] > 0) {
                spinTicks[d]--;
                spin |= (byte) (1 << d);
            }
        }
        if (spin != spinning) {
            spinning = spin;
            needPublish();
        }
    }

    void driveSound(String event, float volume, float pitch) {
        if (node.coordonate.world() instanceof net.minecraft.server.level.ServerLevel sl)
            sl.playSound(null, node.coordonate.pos(), mods.eln.sound.ElnSounds.event(event), net.minecraft.sounds.SoundSource.BLOCKS, volume, pitch);
    }

    void setStatus(byte s) {
        if (s != status) {
            status = s;
            needPublish();
        }
    }

    /** After a load: the chips' machine, resumed from its saved RAM if the chips are the same (else cold-booted). */
    void resume() {
        rebuild();
        MinecraftServer s = server();
        if (runner == null || s == null) return;
        Runner old = runner;
        old.stop();
        Machine.Saved saved = ComputerStore.loadMachine(s, id);
        if (saved != null && old.machine.load(saved)) {
            synchronized (screen) {
                screen.load(ComputerStore.loadScreen(s, id));   // (the computer won't redraw: its scene was saved)
                seenResets = old.machine.resets();
            }
        }
        runner = newRunner(old.machine);
        for (int d = 0; d < 2; d++) if (floppies[d] != null) runner.insert(d, floppies[d]);
    }

    // ---- the terminal and its viewers

    List<ServerPlayer> viewers() {
        return ElnNodeMenu.viewers(node);
    }

    /** The viewers, and the players in the same level within MONITOR_RANGE of it (they see the monitor). */
    List<ServerPlayer> audience(List<ServerPlayer> viewers) {
        List<ServerPlayer> l = new ArrayList<>(viewers);
        var level = node.coordonate.world();
        if (level == null) return l;
        var c = net.minecraft.world.phys.Vec3.atCenterOf(node.coordonate.pos()).add(0, 1, 0);
        for (var p : level.players())
            if (p instanceof ServerPlayer sp && !l.contains(sp) && sp.distanceToSqr(c) < MONITOR_RANGE * MONITOR_RANGE) l.add(sp);
        return l;
    }

    /**
     * New viewers get the whole scene (as does a player who opens the screen, in case its copy went with a reloaded
     * block entity); the others what is left of this tick's batch; viewers who left are forgotten.
     * Under the screen's lock, so a new viewer's replay and the pool's batches (screenOutput) can't miss each other.
     */
    void watch() {
        List<ServerPlayer> gui = viewers(), v = audience(gui);
        synchronized (screen) {
            List<String> batch = screen.takeBatch();
            java.util.Set<ServerPlayer> opened = new java.util.HashSet<>(typing);
            ServerPlayer was = operator;
            ServerPlayer op = was != null && gui.contains(was) ? was : null;
            if (op == null) for (ServerPlayer p : gui) if (opened.contains(p)) {   // (who already had it open goes first)
                op = p;
                break;
            }
            if (op == null && !gui.isEmpty()) op = gui.get(0);
            if (op != was) {
                seqHigh = Math.max(seqHigh, screen.highestSeq());
                // (Wire 2: the program hears who operates it, or that nobody does)
                Runner r = runner;
                byte[] line = programOperatorLine(op);
                if (r != null) {
                    r.toEditor(line);
                    r.machine.hello = concat(HELLO, line);   // (after a reset the new program hears it too)
                }
            }
            operator = op;
            // the operator gets the scene (whole when they become it or open the screen again), then its batches
            if (op != null) {
                if (op != was || !opened.contains(op) || batch == null) sendScreen(op, screen.replay());
                else if (!batch.isEmpty()) sendScreen(op, batch);
            }
            for (ServerPlayer p : gui)   // (who may type, told to each screen when it opens or the operator changes)
                if (op != was || !opened.contains(p)) {
                    sendScreen(p, List.of(operatorLine(p, op)));
                    cellsSent.remove(p);   // (a watcher's screen draws cells: theirs come again below, now)
                }
            // everyone else watches: the composed cells, twice a second when something changed, at once for a newcomer
            cellsSent.keySet().retainAll(v);
            if (op != null) cellsSent.remove(op);
            boolean due = tickCount++ % 10 == 0 && screen.version != cellsVersion;
            boolean composed = false;
            for (ServerPlayer p : v) {
                if (p == op) continue;
                boolean fresh = !cellsSent.containsKey(p);
                if (!fresh && !due) continue;
                if (!composed || cellsNow == null) {   // (once a tick for all of them)
                    cellsNow = mods.eln.robotics.computer.screen.SceneCells.of(screen.scene);
                    composed = true;
                }
                sendCells(p, mods.eln.robotics.computer.screen.CellsCodec.encode(cellsNow,
                    cellsSent.computeIfAbsent(p, k -> new java.util.LinkedHashSet<>())));
            }
            if (due) cellsVersion = screen.version;
            typing = List.copyOf(gui);
        }
    }

    /** Per watcher, the pixmaps (versions) their client has; the scene version their cells show; a tick count. */
    private final java.util.Map<ServerPlayer, java.util.Set<Integer>> cellsSent = new java.util.HashMap<>();
    private long cellsVersion = -1;
    private int tickCount;
    private mods.eln.robotics.computer.screen.SceneCells cellsNow;

    void sendCells(ServerPlayer p, byte[] data) {
        sendPacket(p, CELLS_ID, data);
    }

    /** What the program hears of the operator: (operator true "name") or (operator false ""), with its newline. */
    static byte[] programOperatorLine(ServerPlayer op) {
        return (mods.eln.robotics.computer.screen.Form.print(new mods.eln.robotics.computer.screen.Form.Symbol("operator"),
            op != null, op == null ? "" : op.getName().getString()) + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    static byte[] concat(byte[] a, byte[] b) {
        byte[] c = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, c, a.length, b.length);
        return c;
    }

    /** (operator true NEXT-SEQ) to the operator, (operator false "name") to the others. */
    String operatorLine(ServerPlayer p, ServerPlayer op) {
        if (p == op) return mods.eln.robotics.computer.screen.Form.print(new mods.eln.robotics.computer.screen.Form.Symbol("operator"), true, seqHigh + 1);
        return mods.eln.robotics.computer.screen.Form.print(new mods.eln.robotics.computer.screen.Form.Symbol("operator"), false, op == null ? "" : op.getName().getString());
    }

    void sendScreen(ServerPlayer p, List<String> lines) {
        // (in packets of about 256 KB: one big picture or file mustn't make one huge packet)
        int from = 0, bytes = 0;
        for (int k = 0; k < lines.size(); k++) {
            bytes += lines.get(k).length() + 1;
            if (bytes > 256 * 1024 && k > from) {
                sendScreenPacket(p, lines.subList(from, k));
                from = k;
                bytes = lines.get(k).length() + 1;
            }
        }
        if (from < lines.size()) sendScreenPacket(p, lines.subList(from, lines.size()));
    }

    private void sendScreenPacket(ServerPlayer p, List<String> lines) {
        sendPacket(p, SCREEN_ID, String.join("\n", lines).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** A screen packet to one player: its kind, then the bytes with their length. */
    private void sendPacket(ServerPlayer p, byte kind, byte[] data) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(data.length + 64);
        DataOutputStream o = new DataOutputStream(bos);
        preparePacketForClient(o);
        try {
            o.writeByte(kind);
            o.writeInt(data.length);
            o.write(data);
        } catch (IOException e) {
            return;
        }
        node.sendPacketToClient(bos, p);
    }

    /** How long each screen event takes to answer, at debug level (debug.log): latency checks. */
    static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("eln.computer");
    volatile long tracedAt;

    /**
     * A player's screen event (on the network thread: ScreenEventPayload): checked, counted, and passed on to the
     * computer at once, without waiting for the server thread. Only players watching the screen may send them.
     */
    public void screenEvent(ServerPlayer player, String line) {
        if (LOG.isDebugEnabled()) {
            tracedAt = System.nanoTime();
            LOG.debug("screen event {}", line.length() > 60 ? line.substring(0, 60) : line);
        }
        Runner r = runner;
        if (r == null) return;
        if (player != null) {
            if (player != operator) return;   // (watchers only watch)
            if (eventsThisTick.merge(player.getUUID(), 1, Integer::sum) > EVENTS_PER_TICK) return;
        }
        String ok;
        synchronized (screen) {
            ok = screen.check(line);   // (the operator's own moves: watchers see them in their next cells)
        }
        if (ok == null) return;
        List<Object> parsed = mods.eln.robotics.computer.screen.Form.parse(ok);
        String verb = parsed == null ? "" : mods.eln.robotics.computer.screen.Form.verb(parsed);
        if (verb.equals("submit") || verb.equals("save") || verb.equals("stash")) seqHigh = Math.max(seqHigh, mods.eln.robotics.computer.screen.Form.num(parsed, 3, 0));
        if (ok.startsWith("(break ")) r.pressBreak();   // (the interrupt stops a running task; the event says whose tab)
        r.toEditor((ok + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        r.kick();
    }

    /**
     * The computer's screen output, as it is made (on the pool thread after a slice, or the server thread at an
     * exchange; the Machine held, so in order): into the scene, and to the players watching at once.
     */
    void screenOutput(int resets, byte[] display, byte[] console) {
        synchronized (screen) {
            if (resets != seenResets) {
                seenResets = resets;
                screen.reset();
            }
            screen.console(console);
            screen.fromComputer(display);
            List<String> told = screen.takeToComputer();
            Runner tr = runner;
            if (!told.isEmpty() && tr != null) {
                tr.dropIfReset();   // (what was waiting for the program before a reset goes first; these are the new one's)
                for (String e : told) tr.toEditor((e + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            List<String> batch = screen.takeBatch();
            List<String> replies = screen.takeReplies();
            ServerPlayer op = operator;
            if (!replies.isEmpty() && op != null) sendScreen(op, replies);
            if (batch != null && batch.isEmpty()) return;
            if (op != null) sendScreen(op, batch == null ? screen.replay() : batch);   // (watchers get cells: watch())
            if (tracedAt != 0 && LOG.isDebugEnabled()) {
                LOG.debug("screen sent {} ms after the event", (System.nanoTime() - tracedAt) / 1e6);
                tracedAt = 0;
            }
        }
    }

    /** A new runner, its screen output going to screenOutput. */
    static final byte[] HELLO = (mods.eln.robotics.computer.screen.ScreenHost.hello() + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);

    /** The world's clock as its programs see it, or -1 with no computer running (tests). */
    public long worldTimeSeen() {
        return runner == null ? -1 : runner.machine.worldTime;
    }

    Runner newRunner(Machine m) {
        m.hello = concat(HELLO, programOperatorLine(operator));
        Runner r = new Runner(m);
        r.screenOut = this::screenOutput;
        return r;
    }

    /** What the REPL's log and the console hold, as text (GameTests read it). */
    public String screenText() {
        StringBuilder b = new StringBuilder();
        synchronized (screen) {
            for (var win : screen.scene.windows.values())
                for (var e : win.elements.values())
                    for (var line : e.lines) {
                        for (var r : line) b.append(r.text());
                        b.append('\n');
                    }
        }
        return b.toString();
    }

    @Override
    public boolean hasGui() {
        return true;
    }

    @Override
    public void initialize() {
        connect();
    }

    @Override
    public boolean onBlockActivated(net.minecraft.world.entity.player.Player player, Direction side, float vx, float vy, float vz) {
        return false;
    }

    @Override
    public byte networkUnserialize(DataInputStream stream, ServerPlayer player) {
        byte id = super.networkUnserialize(stream, player);
        // (a watcher's buttons do nothing while someone operates it: Baughn, one user at a time)
        if (player != null && operator != null && player != operator
            && (id == POWER_ID || id == RESET_ID || id == BREAK_ID || id == SET_ADDRESS_ID)) return id;
        try {
            switch (id) {
                case SCREEN_EVENT_ID -> screenEvent(player, stream.readUTF());
                case POWER_ID -> {
                    switchedOn = !switchedOn;
                    if (switchedOn) rebuild();   // (a cold boot: the RAM lost what it held while off)
                    else if (runner != null) {
                        runner.powerOff();
                        runner.hold(() -> {
                        });   // (waits out a slice, whose output goes before the screen empties)
                        screen.reset();
                    }
                    needPublish();
                }
                case RESET_ID -> {
                    if (runner != null) {
                        Runner r = runner;
                        r.hold(() -> r.machine.reset(Machine.RESET_POWER));
                    }
                }
                case BREAK_ID -> {
                    if (runner != null) runner.pressBreak();
                }
                case SET_ADDRESS_ID -> {
                    port.setAddress(Math.round(stream.readFloat()));
                    needPublish();
                }
                default -> {
                    return id;
                }
            }
        } catch (IOException e) {
            return unserializeNulldId;
        }
        return unserializeNulldId;
    }

    // ---- faces

    @Override
    public mods.eln.bus.BusPort busPortOn(Direction side) {
        return machine.busPortOn(side);
    }

    @Override
    public List<mods.eln.node.FacePins.FacePin> facePins(Direction side) {
        return machine.facePins(side);
    }

    @Override
    public ElectricalLoad getElectricalLoad(Direction side, LRDU lrdu) {
        return machine.electricalLoad(side, lrdu);
    }

    @Override
    public ThermalLoad getThermalLoad(Direction side, LRDU lrdu) {
        return null;
    }

    @Override
    public int getConnectionMask(Direction side, LRDU lrdu) {
        return machine.connectionMask(side, lrdu);
    }

    @Override
    public String multiMeterString(Direction side) {
        return Utils.plotUIP(machine.volts(), machine.amps());
    }

    @Override
    public String thermoMeterString(Direction side) {
        return "";
    }

    // ---- sync and saving

    @Override
    public void networkSerialize(DataOutputStream stream) {
        super.networkSerialize(stream);
        try {
            stream.writeByte(status);
            stream.writeByte(port.address());
            stream.writeBoolean(port.bus() != null);
            stream.writeBoolean(switchedOn);
            stream.writeByte(spinning);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public void writeToNBT(CompoundTag nbt) {
        super.writeToNBT(nbt);
        nbt.putString("cid", id.toString());
        if (!switchedOn) nbt.putBoolean("off", true);
        if (port.address() != 0) nbt.putInt("addr", port.address());
        MinecraftServer s = server();
        if (runner != null && s != null && !loadPending) {
            Runner r = runner;
            r.hold(() -> {
                ComputerStore.saveMachine(s, id, r.machine.save());
                ComputerStore.saveScreen(s, id, screen.replay());
                for (int d = 0; d < 2; d++) saveDisk(d);
            });
        }
    }

    @Override
    public void readFromNBT(CompoundTag nbt) {
        super.readFromNBT(nbt);
        try {
            id = UUID.fromString(nbt.getStringOr("cid", ""));
        } catch (IllegalArgumentException e) {
            id = UUID.randomUUID();
        }
        port.setAddress(nbt.getIntOr("addr", 0));
        switchedOn = !nbt.getBooleanOr("off", false);
        loadPending = true;
    }

    @Override
    public void unload() {
        super.unload();
        unlist();
        if (runner != null) runner.stop();
        for (int d = 0; d < 2; d++) {
            saveDisk(d);
            if (mountedDisk[d] != null) ComputerStore.unmount(mountedDisk[d]);
        }
    }

    @Override
    public void onBreakElement() {
        unlist();
        if (runner != null) runner.stop();
        unmountAll();
        MinecraftServer s = server();
        if (s != null) ComputerStore.deleteMachine(s, id);
        runner = null;
        super.onBreakElement();
    }

    void unlist() {
        var l = node.coordonate.world();
        if (l != null) ScreenEventPayload.remove(l, node.coordonate.pos(), this);
    }

    /** The drives whose motors spin (bit 0 A, bit 1 B), as the client has it for the whir. */
    public byte spinning() {
        return spinning;
    }

    public byte status() {
        return status;
    }

    public String stateText() {
        return switch (status) {
            case RUNNING -> I18N.tr("Running");
            case SLEEPING -> I18N.tr("Waiting");
            case HALTED -> I18N.tr("Halted");
            case NO_CHIPS -> I18N.tr("No chips");
            default -> runner == null ? I18N.tr("No chips") : !switchedOn ? I18N.tr("Off") : I18N.tr("No power");   // (Off wins: node/PoweredDevice)
        };
    }

    @Override
    public Map<String, String> getWaila() {
        var info = mods.eln.compat.jade.ProbeLines.of();
        info.headline(I18N.tr("State"), stateText());
        info.headline(I18N.tr("Power"), Utils.plotPower("", machine.watts()));
        info.headline(I18N.tr("Address"), port.address() == 0 ? I18N.tr("None") : String.valueOf(port.address()));
        info.detail(I18N.tr("Voltage"), Utils.plotVolt("", machine.volts()));
        return info;
    }

    public static boolean chipMayGo(ItemStack s) {
        return s.getItem() instanceof ChipItem;
    }

    public static boolean floppyMayGo(ItemStack s) {
        return s.getItem() instanceof FloppyItem;
    }

    /** Its power terminal and the spec's nominal: Jade says "No power" under 2 % of it (node/PoweredDevice). */
    @Override
    public mods.eln.sim.ElectricalLoad powerLoad() {
        return machine.powerLoad();
    }

    @Override
    public double nominalVolts() {
        return machine.spec().nominalVolts();
    }

    @Override
    public boolean switchedOn() {
        return switchedOn;
    }
}
