package mods.eln.gametest.cases;

import mods.eln.bus.BusNet;
import mods.eln.bus.BusPort;
import mods.eln.bus.Packet;
import mods.eln.bus.PacketType;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.robotics.Robotics;
import mods.eln.robotics.bogie.Protocol;
import mods.eln.robotics.bogie.Protocol.Command;
import mods.eln.robotics.bogie.Protocol.Op;
import mods.eln.robotics.bogie.Protocol.Result;
import mods.eln.robotics.bogie.RobotBogie;
import mods.eln.robotics.bogie.RobotMenu;
import mods.eln.robotics.bogie.RobotPendantItem;
import mods.eln.robotics.bogie.RobotStatusPayload;
import mods.eln.robotics.bogie.StationPayload;
import mods.eln.robotics.rail.RailFeederElement;
import mods.eln.robotics.rail.RailGraphData;
import mods.eln.robotics.rail.RobotRailBlock;
import mods.eln.sim.mna.component.VoltageSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Robots (robotics v2, board #117): driving, turning, the bus, what stops them, saving. */
public final class RobotBogieCases {
    private RobotBogieCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new Drives());
        cases.add(new OverTheBus());
        cases.add(new TwoOnARail());
        cases.add(new SavedOnTheWay());
        cases.add(new TickingEdge());
        cases.add(new ScreenAndPendant());
        cases.add(new DrivenByAProgram());
        cases.add(new InSlowTime());
    }

    /** A feeder on its own 400 V, its front against rail from `side`. */
    static VoltageSource feeder(TestContext c, BlockPos rail, Direction side) {
        var f = (RailFeederElement) c.placeTransparent(RobotRailCases.Feeders.FEEDER, rail.relative(side));
        f.front = mods.eln.misc.Direction.fromEnumFacing(side.getOpposite());
        f.reconnect();
        return TestContext.hold(f.machine.powerLoad(), 400);
    }

    static RobotBogie robot(TestContext c, BlockPos rail, Direction facing) {
        RobotBogie r = Robotics.ROBOT_BOGIE.get().create(c.level(), EntitySpawnReason.COMMAND);
        r.standOn(rail, facing);
        c.level().addFreshEntity(r);
        return r;
    }

    static void rail(TestContext c, BlockPos p, Direction mount, Direction... arms) {
        c.level().setBlock(p, RobotRailCases.rail().state(mount, RobotRailCases.arms(arms)), Block.UPDATE_ALL);
    }

    static String at(TestContext c, RobotBogie r) {
        return r.rail().subtract(c.at(0, 0, 0)).toShortString() + " facing " + r.facing();
    }

    abstract static class Room extends RobotRailCases.Room {
        VoltageSource source;

        void done(RobotBogie... robots) {
            for (RobotBogie r : robots) r.discard();
            mods.eln.Eln.simulator.removeElectricalComponent(source);
        }
    }

    /** Put on a rail by hand, it drives along the floor and up a wall, turns, finds a station, and stops at the rails' end. */
    static final class Drives extends Room {
        RobotBogie r;
        BlockPos a;
        boolean ended;

        public String id() {
            return "robot_drives_turns_and_climbs";
        }

        public int ticks() {
            return 330;
        }

        public void build(TestContext c) {
            var l = c.level();
            a = c.at(2, 1, 3);
            RobotRailCases.row(c, a, Direction.EAST, 4);
            rail(c, a.east(4), Direction.DOWN, Direction.WEST, Direction.UP);
            for (int y = 1; y < 4; y++) rail(c, a.east(4).above(y), null, Direction.DOWN, Direction.UP);
            RailGraphData.get(l).setStation(a.east(4).above(3), "top");
            source = feeder(c, a, Direction.WEST);
            var p = c.player();
            Vec3 hit = Vec3.atCenterOf(a);
            c.holding(new ItemStack(Robotics.ROBOT_BOGIE_ITEM.get()), q -> c.withPlayerAt(p, hit.add(0, 0.5, 2), 180, 30, () -> {
                c.useOn(p, a.below(), Direction.UP, hit.add(0, -0.5, 0));
                c.check("not on a plain block", l.getEntitiesOfClass(RobotBogie.class, new AABB(a).inflate(2)).isEmpty(), "");
                return c.useOn(p, a, Direction.UP, hit);
            }));
            var there = l.getEntitiesOfClass(RobotBogie.class, new AABB(a));
            c.check("put on the rail", there.size() == 1, there.size() + "");
            r = there.getFirst();
            c.check("facing as the player does", r.facing() == Direction.NORTH && r.rail().equals(a), at(c, r));
            c.check("its owner", p.getUUID().equals(r.owner()), "");
            c.after(10, () -> c.check("goes", r.commands.accept(new Command.MoveRel(Protocol.Way.RIGHT, 2)) == Result.OK
                && r.commands.accept(new Command.Turn(1)) == Result.BUSY, r.commands.fault() + ""));
            c.after(70, () -> {
                c.check("two rails on, still facing north", at(c, r).equals(a.east(2).subtract(c.at(0, 0, 0)).toShortString() + " facing north") && r.driver().idle(), at(c, r));
                c.check("in the middle of its rail", r.getBoundingBox().getCenter().distanceTo(Vec3.atCenterOf(r.rail())) < 1e-6, "");
                c.check("turns", r.commands.accept(new Command.Turn(1)) == Result.OK, "");
            });
            c.after(120, () -> {
                c.check("facing east", r.facing() == Direction.EAST && r.getDirection() == Direction.EAST, r.facing() + ", " + r.getDirection());
                c.check("no such station", r.commands.accept(new Command.Goto("attic")) == Result.INVALID, "");
                c.check("one search a tick", r.commands.accept(new Command.Goto("top")) == Result.BUSY, "");
            });
            c.after(121, () -> {
                c.check("off to one", r.commands.accept(new Command.Goto("top")) == Result.OK, "");
            });
            c.after(260, () -> {
                c.check("up there", r.rail().equals(a.east(4).above(3)) && r.driver().idle(), at(c, r));
                c.withPlayerAt(p, Vec3.atCenterOf(r.rail()).add(0, 0, 2), 180, 0, () -> {
                    // (a fake player opens no menu: what the click comes to tells)
                    var post = new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(r.rail()).add(0.45, 0.45, 0.5), Direction.SOUTH, r.rail(), false);
                    var used = l.getBlockState(r.rail()).useWithoutItem(l, p, post);
                    c.check("an empty hand on its cage's posts is on the robot", used.consumesAction(), used + "");
                    c.check("... on a rail without one it is not", !l.getBlockState(r.rail().below()).useWithoutItem(l, p, post.withPosition(r.rail().below())).consumesAction(), "");
                });
                c.check("no rail further up", r.commands.accept(new Command.Move(Direction.UP, 1)) == Result.NO_RAIL, "");
                c.check("down, as far as there are rails", r.commands.accept(new Command.Move(Direction.DOWN, 9)) == Result.OK, "");
                c.check("not to another dimension", r.teleport(new net.minecraft.world.level.portal.TeleportTransition(l.getServer().getLevel(net.minecraft.world.level.Level.NETHER),
                    r.position(), Vec3.ZERO, 0, 0, net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING)) == null && !r.isRemoved(), "");
            });
            boolean[] was = {false};
            for (int t = 261; t < 328; t++) c.after(t, () -> {
                if (was[0] && r.driver().idle()) {
                    ended = true;
                    c.check("its lamp goes from amber to red, not green between", r.shownState() == Protocol.State.FAULT, r.shownState() + "");
                }
                was[0] = !r.driver().idle();
            });
        }

        public void measure(TestContext c) {
            c.check("its end was seen", ended, "");
            c.check("down again, and why", r.rail().equals(a.east(4)) && r.commands.fault() == Result.NO_RAIL && r.commands.state() == Protocol.State.FAULT,
                at(c, r) + " " + r.commands.fault());
            c.check("it has its rail and no other", RailGraphData.get(c.level()).claimOf(r.getUUID()).equals(Set.of(a.east(4))), "");
            var p = c.player();
            for (int i = 0; i < 3; i++) {
                c.check("not yet broken", !r.isRemoved(), "");
                r.hurtServer(c.level(), c.level().damageSources().playerAttack(p), 1);
                if (i < 2) r.setDamage(Math.max(0, r.getDamage() - 6));   // (over a second between hits)
            }
            c.check("hit by a player: an item again, its place free", r.isRemoved() && c.drops(r.rail(), 2).stream().anyMatch(s -> s.is(Robotics.ROBOT_BOGIE_ITEM.get()))
                && RailGraphData.get(c.level()).claimOf(r.getUUID()).isEmpty(), "");
            done();
        }
    }

    /** Told over the bus: begun, over, asked again, registers, a description in parts; no answer to what isn't for it. */
    static final class OverTheBus extends Room {
        RobotBogie r;
        final BusPort pc = new BusPort();
        BlockPos a;

        public String id() {
            return "robot_answers_on_the_bus";
        }

        public int ticks() {
            return 170;
        }

        void ask(int seq, Command cmd) {
            byte[] args = Protocol.args(cmd), d = new byte[args.length + 1];
            d[0] = (byte) seq;
            System.arraycopy(args, 0, d, 1, args.length);
            pc.send(Packet.data(70, 20, Protocol.op(cmd).id, d));
        }

        List<String> heard() {
            List<String> l = new ArrayList<>();
            for (Packet p; (p = pc.poll()) != null; ) {
                if (p.type() != PacketType.DATA) l.add("reg " + p.index() + " = " + p.value());
                else l.add(Integer.toHexString(p.index()) + " " + java.util.HexFormat.of().formatHex(p.data()));
            }
            return l;
        }

        public void build(TestContext c) {
            a = c.at(2, 1, 3);
            RobotRailCases.row(c, a, Direction.EAST, 6);
            RailGraphData.get(c.level()).setStation(a.east(5), "the \"end\" of the line");
            for (int i = 0; i < 3; i++) RailGraphData.get(c.level()).setStation(a.east(i), "station number " + i);
            source = feeder(c, a, Direction.WEST);
            r = robot(c, a, Direction.EAST);
            r.commands.port.setAddress(70);
            pc.setAddress(20);
            pc.listen(true);
            var f = (RailFeederElement) ((mods.eln.node.transparent.TransparentNode) c.nodeAt(a.west())).element;
            BusNet.link(pc, f.port());
            c.after(10, () -> ask(200, new Command.MoveRel(Protocol.Way.FORWARD, 2)));
            c.after(14, () -> {
                c.check("begun", heard().equals(List.of("82 c800")), "");
                ask(200, new Command.MoveRel(Protocol.Way.FORWARD, 2));
                ask(201, new Command.Turn(1));
                pc.send(Packet.data(Packet.BROADCAST, 20, Op.STOP.id, new byte[]{9}));
                pc.send(Packet.data(70, 0, Op.STOP.id, new byte[]{9}));
                pc.send(new Packet(70, 20, PacketType.READ, Protocol.REG_STATE, 0));
            });
            c.after(18, () -> {
                var h = heard();
                c.check("asked again: the same answer; another: busy; moving; not a word to anyone else", h.equals(List.of("82 c800", "84 c909", "reg 0 = 1.0")), h + "");
            });
            c.after(70, () -> {
                var h = heard();
                c.check("over", h.equals(List.of("c2 c800")) && r.rail().equals(a.east(2)), h + " " + at(c, r));
                ask(200, new Command.MoveRel(Protocol.Way.FORWARD, 2));
                pc.send(new Packet(70, 20, PacketType.READ, Protocol.REG_LAST_SEQ, 0));
                pc.send(new Packet(70, 20, PacketType.READ, Protocol.REG_X, 0));
                pc.send(new Packet(70, 20, PacketType.READ, Protocol.REG_SUPPLY, 0));
            });
            c.after(74, () -> {
                var h = heard();
                c.check("asked again: both answers, and it stays; its registers", h.equals(List.of("82 c800", "c2 c800", "reg 8 = 200.0", "reg 1 = " + (float) (a.getX() + 2), "reg 6 = 1.0"))
                    && r.driver().idle(), h + "");
                ask(202, new Command.Move(Direction.EAST, 3));
                pc.send(Packet.data(70, 20, Op.TURN.id, new byte[]{7, 5}));
            });
            c.after(84, () -> ask(203, new Command.Stop()));
            c.after(110, () -> {
                var h = heard();
                c.check("a turn that makes no sense; stopped", h.equals(List.of("83 ca00", "84 0708", "8b cb00", "c3 ca0a")) && r.driver().idle(), h + " " + at(c, r));
                RailGraphData.get(c.level()).setStation(r.rail(), "here");
                ask(205, new Command.Goto("here"));
            });
            int[] told = {0, 0};   // (the ticks of its answer and of its end)
            for (int t = 111; t < 118; t++) {
                int now = t;
                c.after(t, () -> {
                    for (String h : heard()) told[h.equals("85 cd00") ? 0 : 1] = h.equals("85 cd00") || h.equals("c5 cd00") ? now : -1;
                });
            }
            c.after(118, () -> {
                c.check("there already: it says so a tick after its answer", told[0] > 0 && told[1] == told[0] + 1, told[0] + ", " + told[1]);
                RailGraphData.get(c.level()).setStation(r.rail(), null);
                ask(206, new Command.Turn(1));
                ask(207, new Command.Stop());
                ask(208, new Command.Turn(-1));
            });
            c.after(122, () -> {
                var h = heard();
                c.check("stopped before it began, and off again: every end told", h.equals(List.of("84 ce00", "8b cf00", "c4 ce0a", "84 d000")), h + "");
                pc.send(new Packet(70, 20, PacketType.READ, Protocol.REG_SEQ, 0));
                pc.send(new Packet(70, 20, PacketType.READ, Protocol.REG_LAST_SEQ, 0));
            });
            c.after(126, () -> {
                var h = heard();
                c.check("the one under way, the last", h.equals(List.of("reg 10 = 208.0", "reg 8 = 206.0")), h + "");
            });
            c.after(156, () -> {
                var h = heard();
                c.check("turned", h.equals(List.of("c4 d000")) && r.facing() == Direction.NORTH, h + " " + at(c, r));
                ask(204, new Command.Describe());
            });
        }

        public void measure(TestContext c) {
            StringBuilder b = new StringBuilder();
            int n = 0;
            for (Packet p; (p = pc.poll()) != null; n++) {
                byte[] d = p.data();
                c.check("part " + n, (d[0] & 0xFF) == 204 && d[1] == 0 && d[2] == n && d.length <= 64, "");
                b.append(new String(d, 4, d.length - 4, StandardCharsets.US_ASCII));
            }
            String want = "{:pos [" + r.rail().getX() + " " + r.rail().getY() + " " + r.rail().getZ() + "] :facing :north :state :idle :fault nil :supply 1.00 :mast nil :modules [] "
                + ":stations [\"station number 0\" \"station number 1\" \"station number 2\" \"the \\\"end\\\" of the line\"]}";
            c.check("itself, in " + n + " parts", b.toString().equals(want) && n == (want.length() + Protocol.PART - 1) / Protocol.PART, b + "");
            BusNet.detach(List.of(pc));
            done(r);
        }
    }

    /** Two on one rail: neither gets into the other's place, moving or standing; a block put ahead stops one. */
    static final class TwoOnARail extends Room {
        RobotBogie r, s;
        BlockPos a;

        public String id() {
            return "robot_two_on_a_rail";
        }

        public int ticks() {
            return 240;
        }

        public void build(TestContext c) {
            a = c.at(1, 1, 3);
            RobotRailCases.row(c, a, Direction.EAST, 7);
            source = feeder(c, a.east(6), Direction.EAST);
            r = robot(c, a, Direction.EAST);
            s = robot(c, a.east(6), Direction.EAST);
            c.after(10, () -> {
                r.commands.accept(new Command.Move(Direction.EAST, 6));
                s.commands.accept(new Command.Move(Direction.WEST, 6));
            });
            for (int t = 12; t < 80; t += 2) c.after(t, () -> {
                if (r.position().distanceTo(s.position()) < 1) c.check("never into each other", false, r.position() + " " + s.position());
            });
            c.after(80, () -> {
                c.check("side by side, both blocked", r.rail().east().equals(s.rail()) && r.commands.fault() == Result.BLOCKED && s.commands.fault() == Result.BLOCKED,
                    at(c, r) + ", " + at(c, s) + " " + r.commands.fault() + " " + s.commands.fault());
                s.discard();
                r.commands.accept(new Command.Move(Direction.EAST, 6 - (r.rail().getX() - a.getX())));
            });
            c.after(150, () -> {
                c.check("the other gone: to the end", r.rail().equals(a.east(6)), at(c, r) + " " + r.commands.fault());
                c.check("and back", r.commands.accept(new Command.Move(Direction.WEST, 6)) == Result.OK, "");
            });
            // (a rail taken away while it is on its way)
            c.after(156, () -> c.level().setBlock(a.east(1), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL));
        }

        public void measure(TestContext c) {
            c.check("its rail gone ahead of it: it stops short", r.rail().equals(a.east(2)) && r.commands.fault() == Result.NO_RAIL && r.driver().idle(), at(c, r) + " " + r.commands.fault());
            done(r);
        }
    }

    /** Its chunk saved and unloaded on the way: its place stays its own; loaded again it goes on, and says so when it is there. */
    static final class SavedOnTheWay extends Room {
        RobotBogie r;
        final BusPort pc = new BusPort();
        BlockPos a;
        final List<String> regs = new ArrayList<>();

        void read(int reg) {
            pc.send(new Packet(71, 20, PacketType.READ, reg, 0));
        }

        public String id() {
            return "robot_saved_on_the_way";
        }

        public int ticks() {
            return 130;
        }

        public void build(TestContext c) {
            var l = c.level();
            a = c.at(2, 1, 3);
            RobotRailCases.row(c, a, Direction.EAST, 6);
            source = feeder(c, a, Direction.WEST);
            r = robot(c, a, Direction.SOUTH);
            r.commands.port.setAddress(71);
            r.setOwner(c.player().getUUID());
            pc.setAddress(20);
            pc.listen(true);
            var f = (RailFeederElement) ((mods.eln.node.transparent.TransparentNode) c.nodeAt(a.west())).element;
            BusNet.link(pc, f.port());
            c.after(10, () -> pc.send(Packet.data(71, 20, Op.MOVE_AXIS.id, new byte[]{5, (byte) Direction.EAST.get3DDataValue(), 0, 5})));
            c.after(40, () -> {
                while (pc.poll() != null) ;
                double x = r.getX();
                c.check("on its way", x > a.getX() + 1 && x < a.getX() + 5, x - a.getX() + "");
                var tag = c.saved(r);
                r.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                var data = RailGraphData.get(l);
                c.check("unloaded: its places stay its own", !data.claimOf(r.getUUID()).isEmpty(), "");
                RobotBogie b = Robotics.ROBOT_BOGIE.get().create(l, EntitySpawnReason.LOAD);
                c.load(b, tag);
                c.check("loaded where it was", b.getUUID().equals(r.getUUID()) && Math.abs(b.getX() - x) < 1e-9 && c.player().getUUID().equals(b.owner()), b.getX() - x + "");
                l.addFreshEntity(b);
                r = b;
            });
            c.after(43, () -> mods.eln.robotics.rail.RailNet.of(l).leave(r));   // (as when its chunk is hidden, and shown again without a word)
            c.after(46, () -> read(Protocol.REG_SEQ));
            c.after(120, () -> {
                read(Protocol.REG_SEQ);
                read(Protocol.REG_LAST_SEQ);
                read(Protocol.REG_LAST_RESULT);
            });
        }

        public void measure(TestContext c) {
            c.check("there", r.rail().equals(a.east(5)) && r.driver().idle() && r.facing() == Direction.SOUTH, at(c, r));
            Packet done = null;
            for (Packet p; (p = pc.poll()) != null; ) {
                if (p.type() == PacketType.REPLY) regs.add(p.index() + " = " + p.value());
                else done = p;
            }
            c.check("and said so", done != null && done.index() == (Protocol.DONE | Op.MOVE_AXIS.id) && done.data()[0] == 5 && done.data()[1] == 0, done + "");
            c.check("its address", r.commands.port.address() == 71, "");
            c.check("its registers: under way, then over, and OK", regs.equals(List.of("10 = 5.0", "10 = 0.0", "8 = 5.0", "9 = 0.0")), regs + "");
            BusNet.detach(List.of(pc));
            done(r);
        }
    }

    /** In a chunk only a chunk loader holds, it runs; where things stop ticking it stops, and says why. */
    static final class TickingEdge extends Room {
        RobotBogie r;
        BlockPos in;

        public String id() {
            return "robot_runs_in_a_forced_chunk_and_stops_at_its_edge";
        }

        public int ticks() {
            return 200;
        }

        public void build(TestContext c) {
            var l = c.level();
            BlockPos o = c.at(0, 0, 0).offset(0, 0, -6000);
            in = new BlockPos((o.getX() & ~15) + 8, 200, (o.getZ() & ~15) + 8);
            l.setChunkForced(in.getX() >> 4, in.getZ() >> 4, true);
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) l.getChunk((in.getX() >> 4) + x, (in.getZ() >> 4) + z);
            c.after(60, () -> {
                RobotRailCases.row(c, in, Direction.EAST, 20);
                c.floor(in.west().below());
                source = feeder(c, in, Direction.WEST);
                r = robot(c, in, Direction.EAST);
            });
            c.after(75, () -> r.commands.accept(new Command.Move(Direction.EAST, 19)));
        }

        public void measure(TestContext c) {
            var l = c.level();
            c.check("to the chunk's last block", r.rail().equals(in.east(7)) && r.commands.fault() == Result.UNLOADED_EDGE, r.rail().getX() - in.getX() + " " + r.commands.fault());
            done(r);
            l.setBlock(in.west().below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            for (int i = -1; i < 20; i++) l.setBlock(in.east(i), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            l.setChunkForced(in.getX() >> 4, in.getZ() >> 4, false);
        }
    }

    /** Its screen's buttons and what they show; the pendant bound to it, from how far; stations named with one. */
    static final class ScreenAndPendant extends Room {
        RobotBogie r;
        BlockPos a;
        RobotMenu m;

        public String id() {
            return "robot_screen_and_pendant";
        }

        public int ticks() {
            return 130;
        }

        /** What the screen shows now. */
        RobotStatusPayload look() {
            for (int i = 0; i < 20; i++) m.broadcastChanges();
            return m.status;
        }

        public void build(TestContext c) {
            var l = c.level();
            a = c.at(2, 1, 3);
            RobotRailCases.row(c, a, Direction.EAST, 4);
            source = feeder(c, a, Direction.WEST);
            r = robot(c, a, Direction.NORTH);
            var p = c.player();
            ItemStack pendant = new ItemStack(Robotics.ROBOT_PENDANT.get());
            c.holding(pendant, q -> {
                p.setShiftKeyDown(true);
                r.interact(p, InteractionHand.MAIN_HAND, Vec3.ZERO);
                p.setShiftKeyDown(false);
                return null;
            });
            c.check("sneak-used on it, the pendant is its own", r.getUUID().equals(RobotPendantItem.robot(pendant)), "");
            BlockPos end = a.east(3);
            c.withPlayerAt(p, Vec3.atCenterOf(a).add(0, 0, 2), 180, 30, () -> {
                c.check("no pendant, no name", !StationPayload.name(p, new StationPayload(end, "end")), "");
                c.holding(pendant, q -> {
                    c.check("named with one", StationPayload.name(p, new StationPayload(end, "end")), "");
                    c.check("not so", !StationPayload.name(p, new StationPayload(end, "caf\u00e9")), "");
                    c.check("nor where there is no rail", !StationPayload.name(p, new StationPayload(end.above(), "up")), "");
                    c.withPlayerAt(p, Vec3.atCenterOf(a).add(40, 0, 0), 0, 0, () -> c.check("nor from afar",
                        !StationPayload.name(p, new StationPayload(end, "far")), ""));
                    return null;
                });
            });
            c.check("the rail has it", "end".equals(RobotRailBlock.waila(l, end).get("Station")), RobotRailBlock.waila(l, end) + "");
            c.after(10, () -> {
                m = new RobotMenu(1, p.getInventory(), r, false);
                var s = look();
                c.check("shows where it is, its power and its stations", s.at().equals(a) && s.facing() == Direction.NORTH && s.supply() > 0.9 && s.stations().equals(List.of("end"))
                    && s.onBus() && s.address() == 0 && s.others() == 0 && s.free() >= Packet.FIRST_DEVICE, s + "");
                c.check("an address for a channel is none", !m.clickMenuButton(p, 5), "");
                c.check("no such buttons", !m.clickMenuButton(p, -1) && !m.clickMenuButton(p, RobotMenu.order(RobotMenu.Order.STOP, 3)) && !m.clickMenuButton(p, RobotMenu.station(1)), "");
                m.clickMenuButton(p, s.free());
                m.clickMenuButton(p, RobotMenu.order(RobotMenu.Order.RIGHT, 0));
                m.clickMenuButton(p, RobotMenu.order(RobotMenu.Order.UP, 0));
                var t = look();
                c.check("it has the address and goes; a second order is refused", t.address() == s.free() && t.others() == 0 && t.state() == Protocol.State.MOVING && t.refused() == Result.BUSY, t + "");
                for (int i = 0; i < 3; i++) look();
                c.check("... said for three seconds", look().refused() == Result.OK, "");
                var probe = r.waila();
                c.check("a probe reads it", probe.get("State").equals("Moving") && probe.get("Address").equals(String.valueOf(s.free())), probe + "");
                var b = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
                RobotStatusPayload.CODEC.encode(b, t);
                c.check("the same at the client", RobotStatusPayload.CODEC.decode(b).equals(t), "");
            });
            c.after(50, () -> {
                c.check("one rail on", r.rail().equals(a.east()) && r.driver().idle(), at(c, r));
                m.clickMenuButton(p, RobotMenu.station(0));
                c.check("off to the station", look().refused() == Result.OK && !r.driver().idle(), m.status + "");
            });
        }

        public void measure(TestContext c) {
            var s = look();
            c.check("there, and it says so", s.at().equals(a.east(3)) && s.here().equals("end") && s.state() == Protocol.State.IDLE, s + "");
            var p = c.player();
            ItemStack pendant = new ItemStack(Robotics.ROBOT_PENDANT.get());
            var far = new RobotMenu(2, p.getInventory(), r, true);
            Vec3 at = r.position();
            c.withPlayerAt(p, at.add(20, 0, 0), 0, 0, () -> {
                c.check("its own screen stays open as it drives off; an unbound pendant is no use", m.stillValid(p) && c.holding(pendant, q -> !far.stillValid(p)), "");
                c.holding(pendant, q -> {
                    p.setShiftKeyDown(true);
                    r.interact(p, InteractionHand.MAIN_HAND, Vec3.ZERO);
                    p.setShiftKeyDown(false);
                    c.check("bound, it works from there", far.stillValid(p), "");
                    c.withPlayerAt(p, at.add(200, 0, 0), 0, 0, () -> c.check("not from 200 m", !far.stillValid(p) && !m.stillValid(p), ""));
                    return null;
                });
                c.check("put away, it doesn't", !far.stillValid(p), "");
            });
            r.discard();
            c.check("nor for a robot that is gone", !m.stillValid(p), "");
            done();
        }
    }

    /** A real computer's Janet program (rom/janet/ea.janet, bot/...) sends a robot to a station, turns it, and learns why it can't go on. */
    static final class DrivenByAProgram extends Room {
        RobotBogie r;
        BlockPos a, pc;
        boolean asked;
        mods.eln.sim.IProcess watch;

        public String id() {
            return "robot_driven_by_a_program";
        }

        public int ticks() {
            return 400;
        }

        public void build(TestContext c) {
            a = c.at(2, 1, 5);
            pc = c.at(7, 1, 3);
            RobotRailCases.row(c, a, Direction.EAST, 4);
            RailGraphData.get(c.level()).setStation(a.east(3), "dock");
            source = feeder(c, a, Direction.WEST);
            r = robot(c, a, Direction.EAST);
            r.commands.port.setAddress(70);
            ComputerCases.TalkInDataPackets.janet(c, pc, 40, null);
            var f = (RailFeederElement) ((mods.eln.node.transparent.TransparentNode) c.nodeAt(a.west())).element;
            mods.eln.Eln.simulator.addSlowProcess(watch = dt -> {
                var e = ComputerCases.at(c, pc);
                if (e == null || asked) return;
                if (e.port.bus() == null || e.port.bus() != f.port().bus()) BusNet.link(e.port, f.port());
                if (!ComputerCases.replUp(e)) return;
                asked = true;
                ComputerCases.submit(c, e, 1, "[((bot/describe 70) :facing) (bot/goto 70 \"dock\") (bot/turn 70 :left) (bot/move 70 :forward 2)]");
            });
        }

        public void measure(TestContext c) {
            mods.eln.Eln.simulator.removeSlowProcess(watch);
            String log = ComputerCases.terminal(ComputerCases.at(c, pc));
            c.check("the program saw it all", log.contains("(:east :ok :ok :no-rail)"), log);
            c.check("it is at the station, facing north", r.rail().equals(a.east(3)) && r.facing() == Direction.NORTH, at(c, r));
            r.discard();
            done();
        }
    }

    /** Not every tick is its own (as in a Stasis field of slow time): it still hears the bus. Stopped for long, it forgets what came. */
    static final class InSlowTime extends Room {
        RobotBogie r;
        BlockPos a;
        final BusPort pc = new BusPort();
        boolean stopped;
        final java.util.function.Consumer<net.neoforged.neoforge.event.tick.EntityTickEvent.Pre> skips = e -> {
            if (e.getEntity() == r && stopped) e.setCanceled(true);
        };

        public String id() {
            return "robot_in_slow_time";
        }

        public int ticks() {
            return 90;
        }

        void turn(int seq) {
            pc.send(Packet.data(70, 20, Op.TURN.id, new byte[]{(byte) seq, 1}));
        }

        public void build(TestContext c) {
            a = c.at(2, 1, 3);
            RobotRailCases.row(c, a, Direction.EAST, 2);
            source = feeder(c, a, Direction.WEST);
            r = robot(c, a, Direction.EAST);
            r.commands.port.setAddress(70);
            pc.setAddress(20);
            pc.listen(true);
            BusNet.link(pc, ((RailFeederElement) ((mods.eln.node.transparent.TransparentNode) c.nodeAt(a.west())).element).port());
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.EntityTickEvent.Pre.class, skips);
            c.after(5, () -> stopped = true);
            c.after(7, () -> turn(1));
            c.after(12, () -> {
                c.check("it stands still", r.driver().idle(), "");
                stopped = false;
            });
            c.after(16, () -> {
                c.check("it heard, five ticks late", r.commands.state() == Protocol.State.TURNING && pc.poll() != null, r.commands.state() + "");
                stopped = true;
            });
            c.after(30, () -> turn(2));
            c.after(60, () -> stopped = false);
        }

        public void measure(TestContext c) {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(skips);
            c.check("it turned on where it had stopped, and only once", r.driver().idle() && r.facing() == Direction.SOUTH, at(c, r));
            r.discard();
            done();
        }
    }
}
