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
                c.check("loaded: as it was", r.modules.all().size() == 2 && crate.module.crate().getItem(3).getCount() == 32 && l.getEntityOrPart(crate.getId()) == crate, "");
            });
        }

        public void measure(TestContext c) {
            var p = c.player();
            for (int i = 0; i < 3; i++) part(r, new Vec3i(-1, 0, 0)).hurtServer(c.level(), c.level().damageSources().playerAttack(p), 1);
            var fell = c.drops(r.rail(), 3);
            c.check("broken by hits on a part: it, its modules and its load fall", r.isRemoved() && fell.stream().anyMatch(s -> s.is(Robotics.ROBOT_BOGIE_ITEM.get()))
                && fell.stream().anyMatch(s -> s.is(Robotics.CRATE_BAY.get())) && fell.stream().anyMatch(s -> s.is(Robotics.CHASSIS_FRAME.get()))
                && fell.stream().filter(s -> s.is(Items.COBBLESTONE)).mapToInt(ItemStack::getCount).sum() == 32, fell + "");
            c.check("no part left", c.level().dragonParts().stream().noneMatch(q -> q.getParent() == r), "");
            done();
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
