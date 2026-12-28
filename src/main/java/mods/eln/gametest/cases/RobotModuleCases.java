package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.robotics.Robotics;
import mods.eln.robotics.bogie.Protocol;
import mods.eln.robotics.bogie.Protocol.Command;
import mods.eln.robotics.bogie.Protocol.Result;
import mods.eln.robotics.bogie.RobotBogie;
import mods.eln.robotics.module.ModuleType;
import mods.eln.robotics.module.RobotModule;
import mods.eln.robotics.module.RobotModules;
import mods.eln.robotics.module.RobotModulesPayload;
import mods.eln.robotics.module.RobotPart;
import mods.eln.robotics.rail.RailGraphData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.List;
import java.util.Set;

/** What bolts onto a robot (robotics v2 phase 2a, board #117): by hand, in the level, on the mast, saved, broken. */
public final class RobotModuleCases {
    private RobotModuleCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new ByHand());
        cases.add(new MastDown());
        cases.add(new AtTheDock());
        cases.add(new DockOnTheCeiling());
        cases.add(new Fells());
        cases.add(new LeavesInOrder());
        cases.add(new FellsForWhom());
        cases.add(new FarmedByAProgram());
    }

    static final Vec3i CORE = Vec3i.ZERO;

    static RobotPart part(RobotBogie r, Vec3i at) {
        for (var p : r.getParts()) if (((RobotPart) p).module.at.equals(at)) return (RobotPart) p;
        return null;
    }

    /** Use this on that side of the robot (its core: null), as a click there does; it is left with. */
    static ItemStack click(TestContext c, ItemStack held, Entity on, Direction side, boolean sneak) {
        var p = c.player();
        AABB b = on.getBoundingBox();
        Vec3 hit = b.getCenter().add(side.getStepX() * b.getXsize() / 2, side.getStepY() * b.getYsize() / 2, side.getStepZ() * b.getZsize() / 2);
        c.withPlayerAt(p, hit.add(0, 0, 2), 180, 0, () -> {
            c.holding(held, q -> {
                p.setShiftKeyDown(sneak);
                p.interactOn(on, InteractionHand.MAIN_HAND, hit.subtract(on.position()));
                p.setShiftKeyDown(false);
                return null;
            });
        });
        return held;
    }

    static ItemStack wrench() {
        ItemStack s = new ItemStack(Items.STICK);
        s.set(DataComponents.CUSTOM_NAME, Component.literal("Wrench"));
        return s;
    }

    /** Put on and taken off by hand: where it was clicked, not into a wall; the level finds each as itself, and nothing is built in it; it drives as wide as it is. */
    static final class ByHand extends RobotBogieCases.Room {
        RobotBogie r;
        BlockPos a;

        public String id() {
            return "robot_modules_by_hand";
        }

        public int ticks() {
            return 150;
        }

        public void build(TestContext c) {
            var l = c.level();
            a = c.at(2, 1, 3);
            RobotRailCases.row(c, a, Direction.EAST, 5);
            source = RobotBogieCases.feeder(c, a, Direction.WEST);
            r = RobotBogieCases.robot(c, a.east(), Direction.EAST);
            c.check("one entity, no parts", !r.isMultipartEntity(), "");
            l.setBlock(a.east(3).north(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);   // (on the way of a crate on its north side)
            c.after(12, () -> {
                l.setBlock(a.east().south(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
                c.check("not into a block", click(c, new ItemStack(Robotics.CRATE_BAY.get()), r, Direction.SOUTH, false).getCount() == 1 && r.modules.all().isEmpty(), "");
                l.removeBlock(a.east().south(), false);
                c.check("nothing kept for it", RailGraphData.get(l).claimOf(r.getUUID()).equals(Set.of(a.east())), "");

                // facing east, its left is north
                Vec3i left = new Vec3i(-1, 0, 0);
                c.check("a crate on its north side", click(c, new ItemStack(Robotics.CRATE_BAY.get()), r, Direction.NORTH, false).isEmpty() && r.modules.get(left) != null, r.modules.all().size() + "");
                RobotPart crate = part(r, left);
                c.check("no way from elsewhere", crate.oldPosition().equals(crate.position()), crate.oldPosition() + "");
                c.check("no piston moves it", crate.getPistonPushReaction() == net.minecraft.world.level.material.PushReaction.IGNORE_ENTITY, "");
                c.inGameMode(c.player(), net.minecraft.world.level.GameType.ADVENTURE, () -> {
                    c.check("adventure mode puts nothing on", click(c, new ItemStack(Robotics.CHASSIS_FRAME.get()), crate, Direction.UP, true).getCount() == 1 && r.modules.all().size() == 1, "");
                    click(c, wrench(), crate, Direction.UP, true);
                    c.check("... and takes nothing off", r.modules.all().size() == 1, "");
                });
                c.check("there", crate.getBoundingBox().getCenter().distanceTo(Vec3.atCenterOf(a.east().north())) < 1e-6, crate.position() + "");
                c.check("a click names it by its id", l.getEntityOrPart(crate.getId()) == crate && l.dragonParts().contains(crate), "");
                c.check("a look finds it", l.getEntities((Entity) null, new AABB(a.east().north()), Entity::isPickable).equals(List.of(crate)), "");
                c.check("nothing is built there", !l.isUnobstructed(Blocks.STONE.defaultBlockState(), a.east().north(), CollisionContext.empty()), "");
                click(c, new ItemStack(Robotics.CHASSIS_FRAME.get()), crate, Direction.UP, true);
                Vec3i top = new Vec3i(-1, 1, 0);
                c.check("a frame on the crate, sneaking too", r.modules.get(top) != null, "");
                click(c, new ItemStack(Robotics.ROBOT_SAW.get()), part(r, top), Direction.EAST, false);
                Vec3i front = new Vec3i(-1, 1, -1);
                RobotModule saw = r.modules.get(front);
                c.check("a saw ahead of that, cutting ahead", saw != null && saw.facing() == Direction.NORTH, saw == null ? "none" : saw.facing() + "");
                click(c, wrench(), part(r, front), Direction.UP, false);
                c.check("a wrench turns it, away from what is behind", saw.facing() == Direction.EAST, saw.facing() + "");
                click(c, wrench(), part(r, top), Direction.UP, true);
                c.check("not off while it holds another", r.modules.get(top) != null, "");
                c.check("heavier", r.massKg() == 200 + 40 + 20 + 60, r.massKg() + "");
                crate.module.crate().setItem(3, new ItemStack(Items.COBBLESTONE, 32));
                c.check("... and with what it carries", r.massKg() == 328, r.massKg() + "");
                click(c, wrench(), part(r, front), Direction.UP, true);
                c.check("off it comes, an item again", r.modules.get(front) == null && c.drops(a.east(2).north().above(), 2).stream().anyMatch(s -> s.is(Robotics.ROBOT_SAW.get())), "");
                c.check("its part is gone from the level", l.dragonParts().stream().filter(q -> q.getParent() == r).count() == 2, "");
                c.check("it keeps the blocks it takes up", RailGraphData.get(l).claimOf(r.getUUID()).equals(Set.of(a.east(), a.east().north(), a.east().north().above())), "");

                var told = new RobotModulesPayload(r.getId(), java.util.Arrays.stream(r.getParts()).map(q -> (RobotPart) q)
                    .map(q -> new RobotModulesPayload.Entry(q.module.at, q.module.type, q.module.facing(), q.getId())).toList());
                var b = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
                RobotModulesPayload.CODEC.encode(b, told);
                c.check("the same at the client", RobotModulesPayload.CODEC.decode(b).equals(told), "");
                c.check("it goes", r.commands.accept(new Command.MoveRel(Protocol.Way.FORWARD, 3)) == Result.OK, "");
            });
            c.after(18, () -> c.check("nothing goes on or off as it moves", !r.driver().idle() && r.attach(null, ItemStack.EMPTY, ModuleType.FRAME, CORE, Direction.UP) != null
                && r.takeOff(r.modules.get(new Vec3i(-1, 1, 0))) != null, ""));
            c.after(70, () -> {
                c.check("as far as the crate clears the stone", r.rail().equals(a.east(2)) && r.commands.fault() == Result.BLOCKED, RobotBogieCases.at(c, r) + " " + r.commands.fault());
                c.check("its parts came along", part(r, new Vec3i(-1, 0, 0)).getBoundingBox().getCenter().distanceTo(Vec3.atCenterOf(a.east(2).north())) < 1e-6, "");
                var tag = c.saved(r);
                r.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                c.check("unloaded: no part left", l.dragonParts().stream().noneMatch(q -> q.getParent() == r), "");
                c.check("nothing fell out", c.drops(r.rail(), 2).stream().noneMatch(s -> s.is(Items.COBBLESTONE)), "");
                RobotBogie b = Robotics.ROBOT_BOGIE.get().create(l, EntitySpawnReason.LOAD);
                c.load(b, tag);
                l.addFreshEntity(b);
                r = b;
                RobotPart crate = part(r, new Vec3i(-1, 0, 0));
                var odd = c.saved(r);
                odd.getListOrEmpty("modules").getCompoundOrEmpty(1).putString("type", "from_the_future");
                c.load(r, odd);
                c.check("a module it doesn't know is no module", r.modules.all().size() == 1 && l.dragonParts().stream().filter(q -> q.getParent() == r).count() == 1, "");
                var kept = c.saved(r);
                c.check("... but is kept", kept.getListOrEmpty("modules").toString().contains("from_the_future"), kept.getListOrEmpty("modules") + "");
                bolt(r, ModuleType.FRAME, new Vec3i(-1, 0, 0), Direction.UP);   // (where that one was)
                kept = c.saved(r);
                String back = kept.getListOrEmpty("modules").toString().replace("from_the_future", "saw");
                c.check("its place taken meanwhile", back.contains("saw"), back);
                for (int i = 0; i < 3; i++) if (kept.getListOrEmpty("modules").getCompoundOrEmpty(i).toString().contains("from_the_future"))
                    kept.getListOrEmpty("modules").getCompoundOrEmpty(i).putString("type", "saw");
                c.load(r, kept);
                c.check("known again, it replaces nothing", r.modules.get(new Vec3i(-1, 1, 0)).type == ModuleType.FRAME && r.modules.all().size() == 2, "");
                c.check("... and is still kept", c.saved(r).getListOrEmpty("modules").size() == 3, c.saved(r).getListOrEmpty("modules") + "");
                c.load(r, tag);
                crate = part(r, new Vec3i(-1, 0, 0));
                c.check("loaded: as it was", r.modules.all().size() == 2 && crate.module.crate().getItem(3).getCount() == 32 && l.getEntityOrPart(crate.getId()) == crate, "");
            });
        }

        public void measure(TestContext c) {
            var p = c.player();
            c.check("a blast is the robot's alone", java.util.Arrays.stream(r.getParts()).allMatch(q -> q.ignoreExplosion(null)), "");
            for (int i = 0; i < 2; i++) part(r, new Vec3i(-1, 0, 0)).hurtServer(c.level(), c.level().damageSources().playerAttack(p), 1);
            c.check("two hits don't break it", !r.isRemoved(), "");
            part(r, new Vec3i(-1, 0, 0)).hurtServer(c.level(), c.level().damageSources().playerAttack(p), 1);
            var fell = c.drops(r.rail(), 3);
            c.check("broken by hits on a part: it, its modules and its load fall", r.isRemoved() && fell.stream().anyMatch(s -> s.is(Robotics.ROBOT_BOGIE_ITEM.get()))
                && fell.stream().anyMatch(s -> s.is(Robotics.CRATE_BAY.get())) && fell.stream().anyMatch(s -> s.is(Robotics.CHASSIS_FRAME.get()))
                && fell.stream().filter(s -> s.is(Items.COBBLESTONE)).mapToInt(ItemStack::getCount).sum() == 32, fell + "");
            c.check("no part left", c.level().dragonParts().stream().noneMatch(q -> q.getParent() == r), "");
            done();
        }
    }

    static void bolt(RobotBogie r, ModuleType t, Vec3i on, Direction side) {
        String no = r.attach(null, ItemStack.EMPTY, t, on, side);
        if (no != null) throw new IllegalStateException(t + ": " + no);
    }

    static int count(net.minecraft.world.Container c, net.minecraft.world.item.Item i) {
        return c == null ? -1 : c.countItem(i);
    }

    /** A trunk of so many logs, a crown of leaves round its upper end. */
    static void tree(TestContext c, BlockPos foot, int high) {
        var l = c.level();
        var leaf = Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true);
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) for (int dy = high - 2; dy <= high; dy++) l.setBlock(foot.offset(dx, dy, dz), leaf, Block.UPDATE_ALL);
        for (int y = 0; y < high; y++) l.setBlock(foot.above(y), Blocks.OAK_LOG.defaultBlockState(), Block.UPDATE_ALL);
    }

    static int treeLeft(TestContext c, BlockPos foot) {
        int n = 0;
        for (BlockPos p : BlockPos.betweenClosed(foot.offset(-2, -1, -2), foot.offset(2, 8, 2))) if (mods.eln.misc.TreeWalk.isTree(c.level().getBlockState(p))) n++;
        return n;
    }

    /** A saw fells the whole tree from the cut up, over a while, into the crate; saved halfway; the overflow falls to the ground, and it says so. */
    static final class Fells extends RobotBogieCases.Room {
        RobotBogie r;
        BlockPos a, foot;

        public String id() {
            return "robot_saw_fells_a_tree";
        }

        public int ticks() {
            return 260;
        }

        public void build(TestContext c) {
            var l = c.level();
            a = c.at(2, 1, 5);
            RobotRailCases.row(c, a, Direction.EAST, 4);
            source = RobotBogieCases.feeder(c, a, Direction.WEST);
            r = RobotBogieCases.robot(c, a.east(), Direction.NORTH);
            r.setOwner(new java.util.UUID(5, 6));
            foot = a.east().north(2);
            c.after(12, () -> {
                c.check("no saw", r.commands.accept(new Command.Use(ModuleType.SAW)) == Result.INVALID, "");
                bolt(r, ModuleType.SAW, CORE, Direction.NORTH);
                bolt(r, ModuleType.CRATE, CORE, Direction.EAST);
                c.check("nothing there", r.commands.accept(new Command.Use(ModuleType.SAW)) == Result.NOTHING_THERE, "");
                tree(c, foot, 5);
                l.setBlock(foot.below(), Blocks.OAK_LOG.defaultBlockState(), Block.UPDATE_ALL);
                c.check("off", r.commands.accept(new Command.Use(ModuleType.SAW)) == Result.OK, "");
                c.check("at work: nothing else", r.commands.state() == Protocol.State.WORKING && r.commands.accept(new Command.Turn(1)) == Result.BUSY
                    && r.takeOff(r.modules.get(new Vec3i(1, 0, 0))) != null, r.commands.state() + "");
            });
            c.after(20, () -> {
                int left = treeLeft(c, foot);
                c.check("bit by bit, as it is paid for; the leaves first", left < 32 && left > 6 && l.getBlockState(foot).is(Blocks.OAK_LOG) && l.getBlockState(foot.above(4)).is(Blocks.OAK_LOG), left + " left");
                var tag = c.saved(r);
                r.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                RobotBogie b = Robotics.ROBOT_BOGIE.get().create(l, EntitySpawnReason.LOAD);
                c.load(b, tag);
                l.addFreshEntity(b);
                r = b;
                c.check("loaded: still at it", r.commands.state() == Protocol.State.WORKING, "");
            });
            c.after(140, () -> {
                c.check("all of it, but nothing below the cut", treeLeft(c, foot) == 1 && l.getBlockState(foot.below()).is(Blocks.OAK_LOG), treeLeft(c, foot) + " left");
                c.check("it says so", r.commands.state() == Protocol.State.IDLE && r.commands.fault() == Result.OK, r.commands.fault() + "");
                c.check("the logs are in the crate", r.crates().get(0).countItem(Items.OAK_LOG) == 5 && c.drops(foot, 4).stream().noneMatch(s -> s.is(Items.OAK_LOG)), r.crates().get(0) + "");
                for (int i = 0; i < 27; i++) r.crates().get(0).setItem(i, new ItemStack(Items.STICK, 64));
                l.setBlock(foot, Blocks.OAK_LOG.defaultBlockState(), Block.UPDATE_ALL);
                l.setBlock(foot.above(), Blocks.OAK_LOG.defaultBlockState(), Block.UPDATE_ALL);
                c.check("again", r.commands.accept(new Command.Use(ModuleType.SAW)) == Result.OK, "");
            });
            c.after(200, () -> {
                c.check("full: on the ground, and it says so", r.commands.fault() == Result.FULL && c.drops(foot, 3).stream().filter(s -> s.is(Items.OAK_LOG)).mapToInt(ItemStack::getCount).sum() == 2, r.commands.fault() + "");
                tree(c, foot, 3);
                c.check("off once more", r.commands.accept(new Command.Use(ModuleType.SAW)) == Result.OK, "");
                r.commands.accept(new Command.Stop());
            });
        }

        public void measure(TestContext c) {
            c.check("told to stop, it does", treeLeft(c, foot) > 20 && r.commands.state() == Protocol.State.IDLE, treeLeft(c, foot) + "");
            r.crates().get(0).clearContent();
            done(r);
        }
    }

    /** While a tree with real leaves comes down, none is ever cut off from its log (it would decay, its drops on the ground); all of it is in the crate. */
    static final class LeavesInOrder extends RobotBogieCases.Room {
        RobotBogie r;
        BlockPos foot, hedge;
        int orphans;

        public String id() {
            return "robot_saw_leaves_no_leaf_to_decay";
        }

        public int ticks() {
            return 130;
        }

        public void build(TestContext c) {
            var l = c.level();
            BlockPos a = c.at(2, 1, 5);
            RobotRailCases.row(c, a, Direction.EAST, 4);
            source = RobotBogieCases.feeder(c, a, Direction.WEST);
            r = RobotBogieCases.robot(c, a.east(), Direction.NORTH);
            r.setOwner(new java.util.UUID(5, 6));
            foot = a.east().north(2);
            for (int y = 0; y < 4; y++) l.setBlock(foot.above(y), Blocks.OAK_LOG.defaultBlockState(), Block.UPDATE_ALL);
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int y = 2; y <= 4; y++) if (dx != 0 || dz != 0 || y == 4)
                l.setBlock(foot.offset(dx, y, dz), Blocks.OAK_LEAVES.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.LeavesBlock.DISTANCE, Math.abs(dx) + Math.abs(dz) + (y == 4 ? 1 : 0)), Block.UPDATE_ALL);
            for (int dx = 3; dx <= 5; dx++)   // (a bough beyond the walk's own range)
                l.setBlock(foot.offset(dx, 3, 0), Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.DISTANCE, dx), Block.UPDATE_ALL);
            hedge = foot.offset(5, 3, 1);
            l.setBlock(hedge, Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.DISTANCE, 6)
                .setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true), Block.UPDATE_ALL);
            c.after(12, () -> {
                bolt(r, ModuleType.SAW, CORE, Direction.NORTH);
                bolt(r, ModuleType.CRATE, CORE, Direction.EAST);
                c.check("off", r.commands.accept(new Command.Use(ModuleType.SAW)) == Result.OK, "");
            });
            for (int t = 13; t < 120; t++) c.after(t, () -> {
                for (BlockPos p : BlockPos.betweenClosed(foot.offset(-2, 0, -2), foot.offset(5, 4, 2)))
                    if (!p.equals(hedge) && l.getBlockState(p).getValueOrElse(net.minecraft.world.level.block.LeavesBlock.DISTANCE, 0) >= 7) orphans++;
            });
        }

        public void measure(TestContext c) {
            c.check("no leaf was ever cut off", orphans == 0, orphans + " seen");
            c.check("all of it, the bough too", treeLeft(c, foot) == 0 && treeLeft(c, foot.east(3)) == 1 && r.commands.fault() == Result.OK, treeLeft(c, foot) + " left, " + r.commands.fault());
            c.check("but the leaves somebody placed there", c.level().getBlockState(hedge).is(Blocks.OAK_LEAVES), "");
            c.check("nothing on the ground", c.drops(foot, 5).isEmpty(), c.drops(foot, 5) + "");
            c.check("the logs in the crate", r.crates().get(0).countItem(Items.OAK_LOG) == 4, "");
            r.crates().get(0).clearContent();
            done(r);
        }
    }

    /** Whose act it is: over the bus the owner's, by hand the player's at the controls; a block they may not break stays, and it says why. */
    static final class FellsForWhom extends RobotBogieCases.Room {
        static final java.util.UUID OWNER = new java.util.UUID(5, 6);
        RobotBogie r;
        BlockPos a, foot;
        /** Who asked to break what is in the room; nobody but the owner may, nor they the third log. */
        final List<java.util.UUID> asked = new java.util.ArrayList<>();
        final java.util.function.Consumer<net.neoforged.neoforge.event.level.block.BreakBlockEvent> claim = e -> {
            if (foot == null || !e.getPos().closerThan(foot, 8)) return;
            asked.add(e.getPlayer().getUUID());
            if (!e.getPlayer().getUUID().equals(OWNER) || e.getPos().equals(foot.above(2))) e.setCanceled(true);
        };

        public String id() {
            return "robot_saw_acts_for_its_owner_or_the_player";
        }

        public int ticks() {
            return 100;
        }

        public void build(TestContext c) {
            var l = c.level();
            a = c.at(2, 1, 5);
            RobotRailCases.row(c, a, Direction.EAST, 4);
            source = RobotBogieCases.feeder(c, a, Direction.WEST);
            r = RobotBogieCases.robot(c, a.east(), Direction.NORTH);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.level.block.BreakBlockEvent.class, claim);
            c.after(12, () -> {
                bolt(r, ModuleType.SAW, CORE, Direction.NORTH);
                foot = a.east().north(2);
                for (int y = 0; y < 5; y++) l.setBlock(foot.above(y), Blocks.OAK_LOG.defaultBlockState(), Block.UPDATE_ALL);
                c.check("nobody's robot does nothing by itself", r.commands.accept(new Command.Use(ModuleType.SAW)) == Result.CLAIM_DENIED, "");
                r.setOwner(OWNER);
                var m = new mods.eln.robotics.bogie.RobotMenu(1, c.player().getInventory(), r, false);
                c.check("by hand", m.clickMenuButton(c.player(), mods.eln.robotics.bogie.RobotMenu.order(mods.eln.robotics.bogie.RobotMenu.Order.SAW, 0)) && r.busy(), "");
            });
            c.after(40, () -> {
                c.check("the player's own act, refused", !asked.isEmpty() && asked.stream().allMatch(c.player().getUUID()::equals) && treeLeft(c, foot) == 5
                    && r.commands.fault() == Result.CLAIM_DENIED, asked + " " + r.commands.fault());
                asked.clear();
                c.check("over the bus", r.commands.accept(new Command.Use(ModuleType.SAW)) == Result.OK, "");
            });
        }

        public void measure(TestContext c) {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(claim);
            c.check("the owner's act; one log stays, and it says so", asked.stream().allMatch(OWNER::equals) && treeLeft(c, foot) == 1 && r.commands.fault() == Result.CLAIM_DENIED,
                asked.size() + " asked, " + treeLeft(c, foot) + " left, " + r.commands.fault());
            done(r);
        }
    }

    /** A program lowers the mast to a tree, fells it, counts what it has, and goes to the dock. */
    static final class FarmedByAProgram extends RobotBogieCases.Room {
        RobotBogie r;
        BlockPos a, pc, foot;
        boolean asked;
        mods.eln.sim.IProcess watch;

        public String id() {
            return "robot_tree_farm_by_a_program";
        }

        public int ticks() {
            return 700;
        }

        public void build(TestContext c) {
            var l = c.level();
            a = c.at(2, 6, 5);
            pc = c.at(7, 1, 1);
            for (int i = 0; i < 4; i++) RobotBogieCases.rail(c, a.east(i), Direction.UP, Direction.WEST, Direction.EAST);
            RailGraphData.get(l).setStation(a.east(3), "dock");
            l.setBlock(a.west().below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            source = RobotBogieCases.feeder(c, a, Direction.WEST);
            l.setBlock(a.east(3).above(), Robotics.RAIL_DOCK.get().defaultBlockState().setValue(mods.eln.robotics.rail.RailDockBlock.FACING, Direction.DOWN), Block.UPDATE_ALL);
            l.setBlock(a.east(3).above().south(), Blocks.BARREL.defaultBlockState(), Block.UPDATE_ALL);
            r = RobotBogieCases.robot(c, a.east(), Direction.NORTH);
            r.setOwner(new java.util.UUID(5, 6));
            r.commands.port.setAddress(70);
            bolt(r, ModuleType.MAST, CORE, Direction.DOWN);
            bolt(r, ModuleType.SAW, new Vec3i(0, -1, 0), Direction.DOWN);
            bolt(r, ModuleType.CRATE, CORE, Direction.EAST);
            foot = a.east().north().below(5);
            for (int y = 0; y < 3; y++) l.setBlock(foot.above(y), Blocks.OAK_LOG.defaultBlockState(), Block.UPDATE_ALL);
            ComputerCases.TalkInDataPackets.janet(c, pc, 40, null);
            var f = (mods.eln.robotics.rail.RailFeederElement) ((mods.eln.node.transparent.TransparentNode) c.nodeAt(a.west())).element;
            mods.eln.Eln.simulator.addSlowProcess(watch = dt -> {
                var e = ComputerCases.at(c, pc);
                if (e == null || asked) return;
                if (e.port.bus() == null || e.port.bus() != f.port().bus()) mods.eln.bus.BusNet.link(e.port, f.port());
                if (!ComputerCases.replUp(e)) return;
                asked = true;
                ComputerCases.submit(c, e, 1, "[(bot/mast 70 3) (bot/use 70 :saw) (bot/mast 70 0) (get-in (bot/inventory 70) [:items \"minecraft:oak_log\"]) (bot/goto 70 \"dock\") (bot/use 70 :saw) ((bot/describe 70) :modules)]");
            });
        }

        public void measure(TestContext c) {
            mods.eln.Eln.simulator.removeSlowProcess(watch);
            String log = ComputerCases.terminal(ComputerCases.at(c, pc));
            c.check("the program saw it all", log.contains("(:ok :ok :ok 3 :ok :nothing-there [:mast :saw :crate])"), log);
            var b = (net.minecraft.world.Container) c.level().getBlockEntity(a.east(3).above().south());
            c.check("the logs are in the barrel", count(b, Items.OAK_LOG) == 3 && treeLeft(c, foot) == 0, count(b, Items.OAK_LOG) + "");
            done(r);
        }
    }

    /** On a floor, its dock and its feeder under the rail: a robot with two crates comes, is emptied, filled by hoppers and from a chest, and what is on its way keeps its goods. */
    static final class AtTheDock extends RobotBogieCases.Room {
        RobotBogie r;
        BlockPos a, dock;

        public String id() {
            return "robot_dock_loads_and_unloads";
        }

        public int ticks() {
            return 330;
        }

        net.minecraft.world.Container chest(TestContext c, BlockPos p) {
            return (net.minecraft.world.Container) c.level().getBlockEntity(p);
        }

        public void build(TestContext c) {
            var l = c.level();
            a = c.at(2, 3, 3);
            RobotRailCases.row(c, a, Direction.EAST, 4);
            l.setBlock(a.below(2), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            source = RobotBogieCases.feeder(c, a, Direction.DOWN);
            dock = a.east(2).below();
            var p = c.player();
            Vec3 hit = Vec3.atCenterOf(dock.below()).add(0, 0.5, 0);
            l.setBlock(dock.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            l.setBlock(dock, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            c.holding(new ItemStack(Robotics.RAIL_DOCK_ITEM.get()), q -> c.withPlayerAt(p, hit.add(0, 0, 2), 180, 30, () -> c.useOn(p, dock.below(), Direction.UP, hit)));
            c.check("a dock under a rail faces it, and unloads", l.getBlockState(dock).equals(Robotics.RAIL_DOCK.get().defaultBlockState()), l.getBlockState(dock) + "");
            l.setBlock(dock.south(), Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
            r = RobotBogieCases.robot(c, a, Direction.EAST);
            c.after(12, () -> {
                bolt(r, ModuleType.CRATE, CORE, Direction.NORTH);
                bolt(r, ModuleType.CRATE, CORE, Direction.SOUTH);
                r.crates().get(0).setItem(5, new ItemStack(Items.OAK_LOG, 64));
                r.crates().get(0).setItem(6, new ItemStack(Items.OAK_LOG, 10));
                r.crates().get(1).setItem(26, new ItemStack(Items.APPLE, 3));
                c.check("its feeder feeds from below", r.commands.accept(new Command.MoveRel(Protocol.Way.FORWARD, 3)) == Result.OK, r.commands.fault() + "");
            });
            c.after(80, () -> {
                c.check("by the dock, not into it", r.rail().equals(a.east(3)) && count(chest(c, dock.south()), Items.OAK_LOG) == 0, RobotBogieCases.at(c, r));
                c.check("back", r.commands.accept(new Command.MoveRel(Protocol.Way.BACK, 1)) == Result.OK, "");
            });
            c.after(150, () -> {
                c.check("emptied into the chest, both crates", count(chest(c, dock.south()), Items.OAK_LOG) == 74 && count(chest(c, dock.south()), Items.APPLE) == 3
                    && r.crates().stream().allMatch(net.minecraft.world.SimpleContainer::isEmpty), RobotBogieCases.at(c, r));
                c.check("a probe says who is there", mods.eln.robotics.rail.RailDockBlock.waila(l, dock).get("Robot").equals(r.getDisplayName().getString()), "");
                c.withPlayerAt(p, Vec3.atCenterOf(dock).add(0, 0, 2), 180, 0, () -> l.getBlockState(dock).useWithoutItem(l, p,
                    new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(dock), Direction.EAST, dock, false)));
                c.check("an empty hand turns the goods round", l.getBlockState(dock).getValue(mods.eln.robotics.rail.RailDockBlock.LOADS), "");
                l.setBlock(dock.east(), Blocks.HOPPER.defaultBlockState().setValue(net.minecraft.world.level.block.HopperBlock.FACING, Direction.WEST), Block.UPDATE_ALL);
                chest(c, dock.east()).setItem(0, new ItemStack(Items.WHEAT, 2));
            });
            c.after(230, () -> {
                int logs = r.crates().stream().mapToInt(k -> k.countItem(Items.OAK_LOG)).sum(), wheat = r.crates().stream().mapToInt(k -> k.countItem(Items.WHEAT)).sum();
                c.check("filled again, a hopper's goods too", logs == 74 && wheat == 2 && chest(c, dock.south()).isEmpty(), logs + " logs, " + wheat + " wheat");
                l.setBlock(dock, l.getBlockState(dock).cycle(mods.eln.robotics.rail.RailDockBlock.LOADS), Block.UPDATE_ALL);
                l.setBlock(dock.east(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                l.setBlock(dock.south(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                l.setBlock(dock.below(), Blocks.HOPPER.defaultBlockState(), Block.UPDATE_ALL);
            });
        }

        public void measure(TestContext c) {
            var h = chest(c, dock.below());
            c.check("a hopper below takes them", count(h, Items.OAK_LOG) >= 64, count(h, Items.OAK_LOG) + "");
            for (var k : r.crates()) k.clearContent();
            h.clearContent();
            done(r);
        }
    }

    /** Under a ceiling, where no hopper reaches, the dock over the rail empties a robot into a barrel beside it. */
    static final class DockOnTheCeiling extends RobotBogieCases.Room {
        RobotBogie r;
        BlockPos a;

        public String id() {
            return "robot_dock_on_the_ceiling";
        }

        public int ticks() {
            return 40;
        }

        public void build(TestContext c) {
            var l = c.level();
            a = c.at(3, 4, 3);
            l.setBlock(a.above(), Robotics.RAIL_DOCK.get().defaultBlockState().setValue(mods.eln.robotics.rail.RailDockBlock.FACING, Direction.DOWN), Block.UPDATE_ALL);
            l.setBlock(a.above().north(), Blocks.BARREL.defaultBlockState(), Block.UPDATE_ALL);
            RobotBogieCases.rail(c, a, Direction.UP, Direction.WEST, Direction.EAST);
            l.setBlock(a.west().below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            source = RobotBogieCases.feeder(c, a, Direction.WEST);
            r = RobotBogieCases.robot(c, a, Direction.NORTH);
            c.after(5, () -> {
                bolt(r, ModuleType.CRATE, CORE, Direction.DOWN);
                r.crates().get(0).setItem(0, new ItemStack(Items.OAK_LOG, 64));
                r.crates().get(0).setItem(1, new ItemStack(Items.ENDER_PEARL, 16));
            });
        }

        public void measure(TestContext c) {
            var b = (net.minecraft.world.Container) c.level().getBlockEntity(a.above().north());
            c.check("emptied", count(b, Items.OAK_LOG) == 64 && count(b, Items.ENDER_PEARL) == 16 && r.crates().get(0).isEmpty(), count(b, Items.OAK_LOG) + "");
            done(r);
        }
    }

    /** Under a ceiling's rail the mast goes down with a saw on its end, as far as there is room; up again; saved with it out. */
    static final class MastDown extends RobotBogieCases.Room {
        RobotBogie r;
        BlockPos a;

        public String id() {
            return "robot_mast_goes_out_and_back";
        }

        public int ticks() {
            return 260;
        }

        public void build(TestContext c) {
            var l = c.level();
            a = c.at(3, 6, 3);
            for (int i = 0; i < 3; i++) RobotBogieCases.rail(c, a.east(i), Direction.UP, Direction.WEST, Direction.EAST);
            l.setBlock(a.west().below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            source = RobotBogieCases.feeder(c, a, Direction.WEST);
            r = RobotBogieCases.robot(c, a, Direction.NORTH);
            c.after(12, () -> {
                c.check("no mast yet", r.commands.accept(new Command.Mast(1)) == Result.INVALID, "");
                click(c, new ItemStack(Robotics.TELESCOPIC_MAST.get()), r, Direction.DOWN, false);
                Vec3i down = new Vec3i(0, -1, 0);
                c.check("a mast under it, going down", r.modules.mast() != null && r.modules.mast().facing() == Direction.DOWN, "");
                click(c, new ItemStack(Robotics.ROBOT_SAW.get()), part(r, down), Direction.DOWN, false);
                c.check("a saw on its end", r.modules.tip() != null, "");
                c.check("down", r.commands.accept(new Command.Mast(9)) == Result.OK, "");
            });
            c.after(222, () -> {
                var m = new mods.eln.robotics.bogie.RobotMenu(1, c.player().getInventory(), r, false);
                m.broadcastChanges();
                c.check("its screen: how far the mast is out", m.status.mast() == 0, m.status + "");
                c.check("... and refuses it while it moves", m.clickMenuButton(c.player(), mods.eln.robotics.bogie.RobotMenu.order(mods.eln.robotics.bogie.RobotMenu.Order.MAST_OUT, 0)), "");
                for (int i = 0; i < 5; i++) m.broadcastChanges();
                c.check("busy", m.status.refused() == Result.BUSY, m.status + "");
            });
            c.after(20, () -> c.check("says so", r.commands.state() == Protocol.State.MAST, r.commands.state() + ""));
            c.after(110, () -> {
                // (rail 6, mast 5, tubes 4..2, saw 1)
                c.check("to the floor", r.driver().motion().mast() == 3 && r.commands.fault() == Result.BLOCKED, r.driver().motion().mast() + " " + r.commands.fault());
                RobotPart saw = part(r, r.modules.tip().at);
                c.check("the saw is down there", saw.getBoundingBox().getCenter().distanceTo(Vec3.atCenterOf(a.below(5))) < 1e-6, saw.position() + "");
                c.check("it keeps all of that", RailGraphData.get(l).claimOf(r.getUUID()).size() == 6, "");
                c.check("the mast's box has its tubes", part(r, new Vec3i(0, -1, 0)).getBoundingBox().minY < a.getY() - 3.4, "");
                c.check("no taking it off like that", r.takeOff(r.modules.tip()) == null && r.takeOff(r.modules.mast()) != null, "");
                click(c, new ItemStack(Robotics.CRATE_BAY.get()), part(r, new Vec3i(0, -1, 0)), Direction.DOWN, false);
                RobotPart end = part(r, r.modules.tip().at);
                c.withPlayerAt(c.player(), end.position().add(2, 0, 0), 90, 0, () -> c.check("it opens for whoever stands by it, down there", end.module.crate().stillValid(c.player()), ""));
                c.withPlayerAt(c.player(), end.position().add(12, 0, 0), 90, 0, () -> c.check("not from afar", !end.module.crate().stillValid(c.player()), ""));
                c.check("another on its end, down there", r.modules.tip() != null && part(r, r.modules.tip().at).getY() < a.getY() - 4.5, "");
                l.setBlock(a.east().below(3), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
                c.check("not sideways into a stone", r.commands.accept(new Command.Move(Direction.EAST, 1)) == Result.BLOCKED, "");
                var tag = c.saved(r);
                r.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                RobotBogie b = Robotics.ROBOT_BOGIE.get().create(l, EntitySpawnReason.LOAD);
                c.load(b, tag);
                l.addFreshEntity(b);
                r = b;
                c.check("loaded with it out", r.mast() == 3 && part(r, r.modules.tip().at).getY() < a.getY() - 4.5, r.mast() + "");
            });
            c.after(115, () -> c.check("up", r.commands.accept(new Command.Mast(0)) == Result.OK, r.commands.fault() + ""));
            c.after(220, () -> {
                c.check("in again", r.driver().motion().mast() == 0 && r.driver().idle() && r.commands.fault() == Result.OK, r.driver().motion().mast() + " " + r.commands.fault());
                c.check("it lets go of the rest", RailGraphData.get(l).claimOf(r.getUUID()).equals(Set.of(a, a.below(), a.below(2))), "");
                c.check("over the stone it goes", r.commands.accept(new Command.Move(Direction.EAST, 1)) == Result.OK, "");
            });
        }

        public void measure(TestContext c) {
            c.check("there", r.rail().equals(a.east()), RobotBogieCases.at(c, r));
            c.check("as told in words", r.waila().containsKey("Mass"), "");
            done(r);
        }
    }
}
