package mods.eln.gametest.cases;

import mods.eln.Eln;
import mods.eln.bed.BedRules;
import mods.eln.bed.PlotGrid;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.node.transparent.TransparentNodeItem;
import mods.eln.quadbike.PowerPostElement;
import mods.eln.quadbike.QuadBike;
import mods.eln.registry.ElnRegistry;
import mods.eln.trailer.HeadboardSocket;
import mods.eln.trailer.Towing;
import mods.eln.trailer.Trailer;
import mods.eln.trailer.TrailerShape;
import mods.eln.transparentnode.electricalmachine.ElectricalMachineElement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** The quad bike's trailer (Baughn 2026-12-31): hitching, towing, parking, and picking it up. (What the driver's client works out: TowingTest.) */
public final class TrailerCases {
    private TrailerCases() {
    }

    public static void addTo(List<TestCase> l) {
        l.add(new Towed());
        l.add(new Falling());
        l.add(new Ashore());
        l.add(new Parked());
        l.add(new SolidDeck());
        l.add(new PoweredDeck());
        l.add(new Corners());
    }

    abstract static class Case implements TestCase {
        public int width() {
            return 24;
        }

        public int height() {
            return 8;
        }

        public int depth() {
            return 24;
        }

        public int floorDepth() {
            return 24;
        }
    }

    /** The coupler, as the trailer stands. */
    static Vec3 coupler(Trailer t) {
        var d = t.deck(0, 1);
        BlockPos a = PlotGrid.anchor(0);
        return d.transformPosition(new Vec3(a.getX() + 0.5, a.getY() + 1 + (TrailerShape.HITCH_Y - TrailerShape.TOP) / 16.0,
            a.getZ() + (PlotGrid.MIN_Z + PlotGrid.MAX_Z + 1) / 2.0 - TrailerShape.HITCH_Z / 16.0));
    }

    static Vec3 ball(QuadBike q) {
        return q.position().add(-Towing.BALL * Towing.dirX(q.getYRot()), TrailerShape.HITCH_Y / 16.0, -Towing.BALL * Towing.dirZ(q.getYRot()));
    }

    /** The test player stands here and clicks what they look at with this in hand. */
    static void click(TestContext c, Entity e, Vec3 from, Vec3 at, ItemStack held) {
        var p = c.player();
        Vec3 look = at.subtract(from.add(0, p.getEyeHeight(), 0));
        float yaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z)), pitch = (float) -Math.toDegrees(Math.atan2(look.y, look.horizontalDistance()));
        c.withPlayerAt(p, from, yaw, pitch, () -> c.holding(held, q -> {
            e.interact(q, InteractionHand.MAIN_HAND, Vec3.ZERO);
            return null;
        }));
    }

    /** Driven over an edge, past an island and out of the world with its bike, a trailer is back on the land it came from, room for a bike before it. */
    static final class Ashore extends Case {
        private static final int EDGE = 17;
        Trailer t;
        QuadBike q;
        Player p;

        public String id() {
            return "trailer_back_from_the_void";
        }

        public int ticks() {
            return 100;
        }

        public void build(TestContext c) {
            for (int x = 7; x < 16; x++) for (int z = 0; z < EDGE; z++) c.level().setBlockAndUpdate(c.at(x, 5, z), Blocks.STONE.defaultBlockState());
            for (int x = 8; x < 15; x++) for (int z = EDGE - 1; z < 22; z++) c.level().setBlockAndUpdate(c.at(x, 2, z), Blocks.STONE.defaultBlockState());
            t = TrailerBedCases.spawn(c, c.at(11, 6, 3), 0);
            q = QuadBikeCases.spawn(c, c.at(11, 6, 8));
            c.after(10, () -> {
                t.hitch(q);
                p = c.mockPlayer("trailer", "edge", q, 2);
                p.startRiding(q);
            });
            double end = c.at(0, 0, EDGE).getZ() + 2;
            for (int i = 11; i < 85; i++) c.after(i, () -> {
                q.setPos(q.getZ() < end ? q.position().add(0, 0, 0.25) : q.position().add(0, q.getY() > c.at(0, 3, 0).getY() + 0.2 ? -0.2 : 0, 0));
            });
            c.after(88, () -> q.setPos(q.position().with(Direction.Axis.Y, c.level().getMinY() - 10)));
        }

        public void measure(TestContext c) {
            c.check("back on its land with its deck open", !t.hitched() && t.standing() && t.getY() == c.at(0, 6, 0).getY(), t.hitched() + " " + t.standing() + " " + (t.getY() - c.at(0, 6, 0).getY()));
            double room = c.at(0, 0, EDGE).getZ() - coupler(t).z;
            // (where its bike last stood, if only with its hind edge, up to ten ticks back: 0.49 to about 3 blocks)
            c.check("... a bike can stand before it", room > Towing.BALL - QuadBike.WIDTH / 2 - 0.01, room + "");
            p.stopRiding();
            p.discard();
            t.discard();
            q.discard();
        }
    }

    /** Nothing under it, a trailer comes down: with its bike, whose driver got off in the air, or alone. */
    static final class Falling extends Case {
        Trailer t, alone, over;
        QuadBike q, high;
        double off;
        int shut;

        public String id() {
            return "trailer_comes_down";
        }

        public int ticks() {
            return 100;
        }

        public void build(TestContext c) {
            q = QuadBikeCases.spawn(c, c.at(6, 1, 12));
            t = TrailerBedCases.spawn(c, c.at(6, 1, 7), 0);
            alone = TrailerBedCases.spawn(c, c.at(16, 5, 8), 0);
            // over a wall, which would be in its way as high as its bike
            for (int x = 16; x < 19; x++) for (int z = 20; z < 23; z++) c.level().setBlockAndUpdate(c.at(x, 1, z), Blocks.STONE.defaultBlockState());
            high = QuadBikeCases.spawn(c, c.at(17, 2, 21));
            over = TrailerBedCases.spawn(c, c.at(17, 1, 16), 0);
            c.after(10, () -> {
                for (int y = 1; y < 3; y++) c.level().setBlockAndUpdate(c.at(17, y, 16), Blocks.STONE.defaultBlockState());
                over.hitch(high);
            });
            for (int i = 12; i < 95; i++) c.after(i, () -> shut += over.standing() ? 0 : 1);
            c.after(10, () -> {
                t.hitch(q);
                Player p = c.mockPlayer("trailer", "jumper", q, 2);
                p.startRiding(q);
                mods.eln.bed.CarriedBed.followAll(c.level());
                q.setPos(q.position().add(0, 5, 0.5));
                mods.eln.bed.CarriedBed.followAll(c.level());
                c.check("up in the air with it", t.towed() && t.getY() > c.at(0, 2, 0).getY(), t.getY() + "");
                p.stopRiding();
                p.discard();
            });
            for (int i = 12; i < 60; i++) c.after(i, () -> off = Math.max(off, t.towed() ? coupler(t).distanceTo(ball(q)) : 0));
        }

        public void measure(TestContext c) {
            double y = c.at(0, 1, 0).getY();
            c.check("the bike is down", q.getY() == y, q.getY() - y + "");
            c.check("the trailer too, on its legs, its coupler on the ball", t.standing() && !t.towed() && t.getY() == y && coupler(t).distanceTo(ball(q)) < 0.02, t.standing() + " " + (t.getY() - y) + " " + coupler(t).distanceTo(ball(q)));
            c.check("... all the way", off < 0.5, off + "");
            c.check("one without a bike comes down as well", alone.standing() && alone.getY() == y && alone.carried().bed().isOpen(), alone.getY() - y + "");
            c.check("it stays on its legs over a wall", shut == 0, shut + "");
            // the bike out of the world, the trailer dragged through the ground after it
            Player p = c.mockPlayer("trailer", "faller", q, 2);
            p.startRiding(q);
            for (int i = 0; i < 400 && t.hitched(); i++) {
                q.setPos(q.position().add(0, -2, 0));
                mods.eln.bed.CarriedBed.followAll(c.level());
            }
            c.check("it doesn't follow its bike into the void", !t.hitched() && t.standing() && t.getY() == y && q.getY() < c.level().getMinY(), t.hitched() + " " + (t.getY() - y) + " " + q.getY());
            p.stopRiding();
            p.discard();
            for (Entity e : List.of(t, q, alone, over, high)) e.discard();
        }
    }

    /** Hitched by a click on its drawbar, towed round a bend and up a step, its load on it; its deck is shut meanwhile, and open once the driver is off. */
    static final class Towed extends Case {
        Trailer t;
        QuadBike q;
        Player driver;
        BlockPos on;
        double worst, tilt;
        float turned;
        int shut;

        public String id() {
            return "trailer_hitched_and_towed";
        }

        public int ticks() {
            return 140;
        }

        public void build(TestContext c) {
            t = TrailerBedCases.spawn(c, c.at(12, 1, 6), 0);
            q = QuadBikeCases.spawn(c, c.at(12, 1, 11));
            // a step up across the way
            for (int x = 0; x < 24; x++) for (int z = 17; z < 24; z++) c.level().setBlockAndUpdate(c.at(x, 1, z), Blocks.STONE.defaultBlockState());
            c.after(20, () -> {
                BlockPos a = PlotGrid.anchor(t.carried().bed().plot);
                on = a.above();
                c.withPlayerAt(c.player(), t.position().add(2.5, 0, 0), 90, 30, () -> c.holding(new ItemStack(Items.STONE), p -> c.rightClick(p, a, Direction.UP, Vec3.atBottomCenterOf(on))));
                c.check("a stone on its deck", c.level().getBlockState(on).is(Blocks.STONE), c.level().getBlockState(on) + "");
                Vec3 coupler = coupler(t), beside = new Vec3(coupler.x + 1.5, t.getY(), coupler.z);
                click(c, t, beside, coupler, ItemStack.EMPTY);
                c.check("a click on the drawbar hitches it to the bike in front of it", t.hitched() && t.bike() == q, t.bike() + "");
                c.check("... its coupler on the ball", coupler(t).distanceTo(ball(q)) < 0.02, coupler(t) + " " + ball(q));
                click(c, t, beside, coupler(t), ItemStack.EMPTY);
                c.check("another lets it go", !t.hitched(), "");
                click(c, t, beside, coupler(t), ItemStack.EMPTY);
                c.check("still standing, and open", t.hitched() && t.standing() && t.carried().bed().isOpen(), "");
            });
            c.after(24, () -> {
                driver = c.mockPlayer("trailer", "driver", q, 2);
                driver.startRiding(q);
            });
            for (int i = 0; i < 70; i++) {
                int k = i;
                c.after(26 + i, () -> drive(c, k));
            }
            c.after(100, () -> driver.stopRiding());
        }

        /** As the driver's client does: round a bend, then up the step. */
        private void drive(TestContext c, int k) {
            Towing.Rig r = Towing.drive(new Towing.Rig(q.getX(), q.getZ(), q.getYRot(), t.heading()), k < 60 ? 0.12 : 0.05, 30);
            double y = c.level().getBlockState(BlockPos.containing(r.x(), q.getY() + 0.5, r.z())).isAir() ? q.getY() : c.at(0, 2, 0).getY();
            q.setYRot((float) r.yaw());
            q.setPos(r.x(), y, r.z());
            t.headed((float) r.trailer());
            mods.eln.bed.CarriedBed.followAll(c.level());
            worst = Math.max(worst, coupler(t).distanceTo(ball(q)));
            tilt = Math.min(tilt, t.getXRot());
            turned = t.getYRot();
            if (t.towed() && !t.standing() && !t.carried().bed().isOpen()) shut++;
        }

        public void measure(TestContext c) {
            c.check("the coupler never left the ball", worst < 0.02, worst + "");
            c.check("it came round behind the bike", turned > 8 && turned <= 30, turned + "");
            c.check("it tilted up to the bike on the step", tilt < -4, tilt + "");
            c.check("its deck shut on the way", shut == 70, shut + "");
            c.check("on its legs again, level, open", t.standing() && !t.towed() && t.getXRot() == 0 && t.carried().bed().isOpen(), t.standing() + " " + t.towed() + " " + t.getXRot());
            c.check("its load still on it", c.level().getBlockState(on).is(Blocks.STONE), "");
            Trailer r = ElnRegistry.QUAD_BIKE_TRAILER_ENTITY.get().create(c.level(), EntitySpawnReason.LOAD);
            c.load(r, c.saved(t));
            c.check("it remembers its bike", r.bike() == q, r.bike() + "");
            q.setPos(q.position().add(30, 0, 0));
            mods.eln.bed.CarriedBed.followAll(c.level());
            c.check("a bike that is suddenly far off is let go", !t.hitched(), "");
            c.level().removeBlock(on, false);
            t.discard();
            q.discard();
        }
    }

    /** Placed on uneven ground it stands level on its legs, if they reach; it is picked up once its deck is clear, with its paint. */
    static final class Parked extends Case {
        Trailer t, cliff;

        public String id() {
            return "trailer_parked_and_picked_up";
        }

        public int ticks() {
            return 60;
        }

        public void build(TestContext c) {
            var l = c.level();
            // a block under one corner; and an edge three deep
            for (int x = 10; x < 14; x++) for (int z = 4; z < 7; z++) l.setBlockAndUpdate(c.at(x, 1, z), Blocks.STONE.defaultBlockState());
            t = TrailerBedCases.spawn(c, c.at(10, 1, 7), 0);
            for (int x = 14; x < 24; x++) for (int z = 14; z < 24; z++) for (int y = 1; y < 4; y++) l.setBlockAndUpdate(c.at(x, y, z), Blocks.STONE.defaultBlockState());
            cliff = TrailerBedCases.spawn(c, c.at(14, 4, 18), 0);
            // by its item, on the flat
            Vec3 at = Vec3.atBottomCenterOf(c.at(4, 1, 17));
            ItemStack item = new ItemStack(ElnRegistry.QUAD_BIKE_TRAILER.get());
            mods.eln.vehicle.OwnedVehicle.putPaint(item, new int[]{0x123456, -1, -1, -1});
            c.withPlayerAt(c.player(), at.add(0, 0, -3), 0, 40, () -> c.holding(item, p -> c.rightClick(p, c.at(4, 0, 17), Direction.UP, at)));
            c.after(6, () -> {
                for (Trailer p : placed(c)) {
                    var chunk = PlotGrid.chunk(p.carried().bed().plot);
                    l.getChunk(chunk.x(), chunk.z());
                }
            });
        }

        private static List<Trailer> placed(TestContext c) {
            return c.level().getEntitiesOfClass(Trailer.class, new AABB(c.at(4, 1, 17)).inflate(0.4), p -> !p.isRemoved());
        }

        public void measure(TestContext c) {
            var l = c.level();
            double up = t.getY() - c.at(0, 1, 0).getY();
            c.check("level over the bump, no higher than it needs", t.standing() && up > 0.4 && up <= 1.01, up + " " + t.standing());
            c.check("over an edge its legs don't reach, its deck is shut", !cliff.standing() && !cliff.carried().bed().isOpen(), "");
            List<Trailer> placed = placed(c);
            c.check("its item stands it there", placed.size() == 1, placed.size() + "");
            if (placed.isEmpty()) return;
            Trailer p = placed.get(0);
            c.check("... with its paint, and its owner", p.color(0) == 0x123456 && c.player().getUUID().equals(p.owner()), p.color(0) + "");
            Vec3 board = p.position().add(0, 1.5, 2.1);
            click(c, p, p.position().add(0, 0, 4), board, new ItemStack(Items.DYE.red()));
            c.check("a dye paints the headboard", p.color(TrailerShape.BOARD) != -1 && p.color(0) == 0x123456, p.color(1) + "");
            int plot = p.carried().bed().plot;
            BlockPos on = PlotGrid.anchor(plot).above();
            l.setBlockAndUpdate(on, Blocks.STONE.defaultBlockState());
            for (int i = 0; i < 10; i++) p.hurtServer(l, l.damageSources().playerAttack(c.player()), 5);
            c.check("not with something on its deck", !p.isRemoved(), "");
            l.removeBlock(on, false);
            for (int i = 0; i < 10; i++) p.hurtServer(l, l.damageSources().generic(), 5);
            c.check("nor by anything but a player", !p.isRemoved() && p.getDamage() == 0, p.getDamage() + "");
            for (int i = 0; i < 20 && !p.isRemoved(); i++) p.hurtServer(l, l.damageSources().playerAttack(c.player()), 5);
            var drops = l.getEntitiesOfClass(ItemEntity.class, new AABB(p.position(), p.position()).inflate(3), e -> e.getItem().is(ElnRegistry.QUAD_BIKE_TRAILER.get()));
            c.check("clear, a player picks it up, paint and all", p.isRemoved() && drops.size() == 1 && mods.eln.vehicle.OwnedVehicle.paintOf(drops.get(0).getItem())[0] == 0x123456, drops + "");
            c.check("and its plot is free", l.getBlockState(on.below()).isAir(), "");
            drops.forEach(Entity::discard);
            // killed by a command it leaves its load, and an admin gives that a new trailer
            int kept = t.carried().bed().plot;
            BlockPos load = PlotGrid.anchor(kept).above();
            l.setBlockAndUpdate(load, Blocks.STONE.defaultBlockState());
            var src = l.getServer().createCommandSourceStack().withLevel(l).withPosition(t.position()).withSuppressedOutput();
            c.check("a trailer that is there isn't restored", mods.eln.bed.BedCommands.restore(src, kept) == 0, "");
            t.kill(l);
            c.check("... a killed one is", t.isRemoved() && mods.eln.bed.BedCommands.restore(src, kept) == 1, t.isRemoved() + "");
            mods.eln.bed.CarriedBed.followAll(l);
            Trailer again = l.getEntity(t.getUUID()) instanceof Trailer x ? x : null;
            c.check("with its load", again != null && again.carried().bed() != null && again.carried().bed().plot == kept && l.getBlockState(load).is(Blocks.STONE), again + "");
            l.removeBlock(load, false);
            if (again != null) again.discard();
            cliff.discard();
        }
    }

    /** Standing, its deck and what is on it are solid at the angle it stands at: things rest on it, walkers go round it, along it and up a step on it, and nobody is built in. */
    static final class SolidDeck extends Case {
        private static final float YAW = 33;
        Trailer t;
        Entity inside, dropped;

        public String id() {
            return "trailer_deck_is_solid";
        }

        public int ticks() {
            return 60;
        }

        private static Entity stand(TestContext c, Vec3 at) {
            var e = net.minecraft.world.entity.EntityTypes.PIG.create(c.level(), EntitySpawnReason.COMMAND);
            e.setNoAi(true);
            e.snapTo(at.x, at.y, at.z, 0, 0);
            c.level().addFreshEntity(e);
            return e;
        }

        /** A place by the deck: to its right, its front (blocks), over its top. */
        private Vec3 at(double right, double up, double back) {
            BlockPos a = PlotGrid.anchor(0);
            return t.deck(0, 1).transformPosition(new Vec3(a.getX() + 0.5 + right, a.getY() + 1 + up, a.getZ() + (PlotGrid.MIN_Z + PlotGrid.MAX_Z + 1) / 2.0 + back));
        }

        /** ... and back. */
        private Vec3 on(Vec3 p) {
            BlockPos a = PlotGrid.anchor(0);
            return t.deck(0, 1).transformPositionInverse(p).subtract(a.getX() + 0.5, a.getY() + 1, a.getZ() + (PlotGrid.MIN_Z + PlotGrid.MAX_Z + 1) / 2.0);
        }

        public void build(TestContext c) {
            t = TrailerBedCases.spawn(c, c.at(12, 1, 12), YAW);
            inside = stand(c, t.position().add(0.2, 0, 0.3));
            c.after(10, () -> {
                dropped = new ItemEntity(c.level(), at(1, 2, 1).x, at(1, 2, 1).y, at(1, 2, 1).z, new ItemStack(Items.APPLE), 0, 0, 0);
                c.level().addFreshEntity(dropped);
            });
        }

        public void measure(TestContext c) {
            var l = c.level();
            double top = at(0, 0, 0).y;
            c.check("who was in its way when it came to stand is on top", Math.abs(inside.getY() - top) < 1e-3, on(inside.position()) + "");
            c.check("a thing dropped on it stays on it", Math.abs(dropped.getY() - top) < 1e-3 && !dropped.isRemoved(), on(dropped.position()) + "");
            BlockPos a = PlotGrid.anchor(t.carried().bed().plot);
            // beside it on the ground, walking at it from the right and a little to the back: stopped at its side, on along it
            Entity e = stand(c, at(3, 0, 0).with(Direction.Axis.Y, t.getY()));
            double half = e.getBbWidth() / 2;
            Vec3 way = at(-0.1, 0, 0.05).subtract(at(0, 0, 0));
            for (int i = 0; i < 30; i++) e.move(net.minecraft.world.entity.MoverType.SELF, way.add(0, -0.08, 0));
            Vec3 now = on(e.position());
            c.check("a walker stops at its side", Math.abs(now.x - 1.5 - half) < 1e-3 && e.getY() == t.getY(), now + "");
            c.check("... and goes on along it", Math.abs(now.z - 1.5) < 1e-3, now + "");
            // from the front, on the ground: the headboard keeps who jumps out of the load
            e.setPos(at(1, 0.5, 3));
            for (int i = 0; i < 20; i++) e.move(net.minecraft.world.entity.MoverType.SELF, at(0, 0, -0.1).subtract(at(0, 0, 0)));
            c.check("the headboard is solid beside its socket", Math.abs(on(e.position()).z - 2 - 3.6 / 16 - half) < 1e-3, on(e.position()) + "");
            e.setPos(at(0, 0.7, 3));
            for (int i = 0; i < 20; i++) e.move(net.minecraft.world.entity.MoverType.SELF, at(0, 0, -0.1).subtract(at(0, 0, 0)));
            c.check("... and over it", Math.abs(on(e.position()).z - 2 - 3.6 / 16 - half) < 1e-3, on(e.position()) + "");
            // on the deck: up on a slab, and not through a block
            l.setBlockAndUpdate(a.offset(0, 1, 0), Blocks.STONE_SLAB.defaultBlockState());
            for (int y = 1; y < 3; y++) l.setBlockAndUpdate(a.offset(0, y, 1), Blocks.STONE.defaultBlockState());
            Vec3 start = at(0, 0, -1.2), back = at(0, 0, 0.1).subtract(at(0, 0, 0));
            e.setPos(start);
            e.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(0, -0.08, 0));
            for (int i = 0; i < 5; i++) e.move(net.minecraft.world.entity.MoverType.SELF, back.add(0, -0.08, 0));
            c.check("on the deck it walks as on the ground", Math.abs(on(e.position()).z + 0.7) < 1e-3 && Math.abs(on(e.position()).y) < 1e-3 && e.onGround(), on(e.position()) + "");
            if (e instanceof net.minecraft.world.entity.LivingEntity w) w.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.STEP_HEIGHT).setBaseValue(0.6);
            for (int i = 0; i < 20; i++) e.move(net.minecraft.world.entity.MoverType.SELF, back.add(0, -0.08, 0));
            now = on(e.position());
            c.check("up a slab, to the block behind it", Math.abs(now.y - 0.5) < 1e-3 && Math.abs(now.z - 1 + half) < 1e-3, now + "");
            // a step that only rounding makes is none: pushed on, straight or at a slant, nobody climbs to the seam between the two
            // blocks and hangs there
            for (int x = -1; x < 2; x += 2) {
                l.setBlockAndUpdate(a.offset(x, 1, 0), Blocks.STONE_SLAB.defaultBlockState());
                for (int y = 1; y < 3; y++) l.setBlockAndUpdate(a.offset(x, y, 1), Blocks.STONE.defaultBlockState());
            }
            for (double side : new double[]{0, 0.003, 0.05}) {
                Vec3 slant = at(side, 0, 0.1).subtract(at(0, 0, 0)).add(0, -0.08, 0);
                int up = 0, walks = 100;
                for (int k = 0; k < walks; k++) {
                    e.setPos(at((k % 20 - 10) * 0.00371 - 9.5 * side, 0.5, -0.4 + k * 0.00113));
                    for (int i = 0; i < 12; i++) e.move(net.minecraft.world.entity.MoverType.SELF, slant);
                    if (Math.abs(on(e.position()).y - 0.5) > 1e-3) up++;
                }
                c.check("... and stays on the slab, wherever it comes from, " + side + " sideways", up == 0, up + " of " + walks + " too high");
            }
            for (int x = -1; x < 2; x += 2) for (int y = 1; y < 3; y++) for (int z = 0; z < 2; z++) l.setBlockAndUpdate(a.offset(x, y, z), Blocks.AIR.defaultBlockState());
            // sneaking on it
            var p = c.player();
            c.withPlayerAt(p, at(1, 0, -1.2), 0, 0, () -> {
                p.setShiftKeyDown(true);
                try {
                    p.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(0, -0.08, 0));
                    for (int i = 0; i < 5; i++) p.move(net.minecraft.world.entity.MoverType.SELF, back.add(0, -0.08, 0));
                    c.check("a sneaking player walks on it", Math.abs(on(p.position()).z + 0.7) < 1e-3, on(p.position()) + "");
                    for (int i = 0; i < 40; i++) p.move(net.minecraft.world.entity.MoverType.SELF, back.add(0, -0.08, 0));
                    double board = on(p.position()).z;
                    c.check("... up to the headboard", Math.abs(board - 2.05 + p.getBbWidth() / 2) < 1e-3, on(p.position()) + "");
                    for (int i = 0; i < 60; i++) p.move(net.minecraft.world.entity.MoverType.SELF, back.scale(-1).add(0, -0.08, 0));
                    c.check("... and not off its other end", on(p.position()).z > -2 - 0.45 && on(p.position()).z < -2 && Math.abs(p.getY() - top) < 1e-3, on(p.position()) + "");
                } finally {
                    p.setShiftKeyDown(false);
                }
            });
            // nobody is built in
            BlockPos under = a.offset(-1, 1, -1);
            e.setPos(at(-1, 0, -0.5));
            c.withPlayerAt(p, at(2.5, 0, 0), YAW + 90, 30, () -> c.holding(new ItemStack(Items.STONE), q -> c.rightClick(q, under.below(), Direction.UP, Vec3.atBottomCenterOf(under))));
            c.check("no block goes where somebody stands", l.getBlockState(under).isAir(), "");
            e.discard();
            inside.discard();
            c.withPlayerAt(p, at(2.5, 0, 0), YAW + 90, 30, () -> c.holding(new ItemStack(Items.STONE), q -> c.rightClick(q, under.below(), Direction.UP, Vec3.atBottomCenterOf(under))));
            c.check("... once they are gone it does", l.getBlockState(under).is(Blocks.STONE), "");
            for (BlockPos b : PlotGrid.room(t.carried().bed().plot)) l.removeBlock(b, false);
            dropped.discard();
            t.discard();
            Entity gone = stand(c, at(0, 0.5, 0));
            gone.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(0, -3, 0));
            c.check("without the trailer there is no deck", Math.abs(gone.getY() - t.getY()) < 1e-3, on(gone.position()) + "");
            gone.discard();
        }
    }

    /** The headboard's socket feeds the deck from the engine of the bike in front, parked and driving; it is part of the trailer. */
    static final class PoweredDeck extends Case {
        Trailer t;
        QuadBike q;
        Player driver;
        ElectricalMachineElement mill;
        BlockPos socket, cable;
        double before;
        int ran;

        public String id() {
            return "trailer_powers_its_deck";
        }

        public int ticks() {
            return 490;
        }

        private PowerPostElement post(TestContext c) {
            return c.nodeAt(socket) instanceof TransparentNode n && n.element instanceof PowerPostElement p ? p : null;
        }

        public void build(TestContext c) {
            t = TrailerBedCases.spawn(c, c.at(12, 1, 6), 0);
            q = QuadBikeCases.spawn(c, c.at(12, 1, 11));
            c.after(20, () -> {
                var l = c.level();
                socket = HeadboardSocket.at(t.carried().bed().plot);
                cable = socket.north();
                c.check("a socket before the front row", post(c) != null && PlotGrid.inRoom(cable) && !PlotGrid.inRoom(socket), l.getBlockState(socket) + "");
                c.check("it doesn't count as a load", t.carried().isEmpty(), "");
                c.placeSix(Wp10aCases.LV_CABLE, cable);
                // a macerator beside the cable, its power side to it
                var mills = (TransparentNodeItem) Eln.transparentNodeItem.getDescriptor(33 << 6).newItemStack(1).getItem();
                for (var f : mods.eln.fluid.FluidPlacement.horizontal())
                    if (cable.east().relative(f.left().toEnumFacing()).equals(cable)) mills.set(l, cable.east(), f);
                mill = (ElectricalMachineElement) ((TransparentNode) c.nodeAt(cable.east())).element;
                mill.getInventory().setItem(mill.inSlotId, new ItemStack(Items.COPPER_INGOT, 8));
                mill.getInventory().setChanged();
                t.hitch(q);
            });
            c.after(50, () -> {
                c.check("no fuel, no power", post(c).machine.volts() < 1 && !q.engineRunning(), post(c).machine.volts() + " V");
                QuadBikeCases.gasoline(q, 2);
            });
            c.after(110, () -> {
                c.check("parked, the engine feeds the deck", q.engineRunning() && post(c).machine.volts() > 45 && post(c).machine.amps() > 1, post(c).machine.volts() + " V, " + post(c).machine.amps() + " A");
                c.check("... by the trailer's own lead", q.pluggedInto().isEmpty(), q.pluggedInto() + "");
                driver = c.mockPlayer("trailer", "driver", q, 2);
                driver.startRiding(q);
                before = post(c).machine.joulesGiven();
            });
            for (int i = 0; i < 60; i++) c.after(112 + i, () -> {
                Towing.Rig r = Towing.drive(new Towing.Rig(q.getX(), q.getZ(), q.getYRot(), t.heading()), 0.08, 10);
                q.setYRot((float) r.yaw());
                q.setPos(r.x(), q.getY(), r.z());
                t.headed((float) r.trailer());
                if (t.towed() && post(c).machine.volts() > 45) ran++;
            });
            c.after(173, () -> {
                double watts = (post(c).machine.joulesGiven() - before) / (63 / 20.0);
                c.check("... and driving", ran > 55 && watts > 100 && watts < 410, ran + " ticks, " + watts + " W");
                driver.stopRiding();
            });
            c.after(420, () -> {
                ItemStack out = mill.getInventory().getItem(mill.outSlotId);
                c.check("it ground copper on the way", out.getItem() == Eln.findItemStack("Copper Dust").getItem(), out + "");
                t.letGo();
            });
        }

        public void measure(TestContext c) {
            var l = c.level();
            c.check("unhitched, the deck is dead", post(c).machine.volts() < 10, post(c).machine.volts() + " V");
            var p = c.player();
            c.withPlayerAt(p, t.position().add(2, 0, 0), 90, 0, () -> {
                c.check("nobody takes the socket out", BedRules.refuses(p, socket, ItemStack.EMPTY, InteractionHand.MAIN_HAND, Direction.UP, true) != null, "");
                c.check("... or anything but the load", BedRules.refuses(p, cable.below(), ItemStack.EMPTY, InteractionHand.MAIN_HAND, Direction.UP, true) != null
                    && BedRules.refuses(p, cable, ItemStack.EMPTY, InteractionHand.MAIN_HAND, Direction.UP, true) == null, "");
                c.check("a click on it is allowed", BedRules.refuses(p, socket, ItemStack.EMPTY, InteractionHand.MAIN_HAND, Direction.UP, false) == null, "");
            });
            c.check("no wrench turns it", !mods.eln.fluid.FluidPlacement.turn(post(c)), "");
            l.destroyBlock(socket, true);
            c.check("it drops nothing", l.getEntitiesOfClass(ItemEntity.class, t.getBoundingBox().inflate(3)).isEmpty(), "");
            mods.eln.bed.CarriedBed.followAll(l);
            c.check("... and is put back", post(c) != null, l.getBlockState(socket) + "");
            l.removeBlock(cable.east(), false);
            l.removeBlock(cable, false);
            for (int i = 0; i < 20 && !t.isRemoved(); i++) t.hurtServer(l, l.damageSources().playerAttack(p), 5);
            c.check("picked up, it leaves nothing in its plot", t.isRemoved() && l.getBlockState(socket).isAir() && c.nodeAt(socket) == null, t.isRemoved() + " " + l.getBlockState(socket));
            l.getEntitiesOfClass(ItemEntity.class, t.getBoundingBox().inflate(3)).forEach(Entity::discard);
            q.discard();
        }
    }

    /** Decks beside walls and each other: nobody hangs in a corner between them or gets into one, or comes through a ceiling. And what ends a hitch, and which plot a trailer gets back. */
    static final class Corners extends Case {
        Trailer t, a, b, low;
        Entity below;

        public String id() {
            return "trailer_decks_in_corners";
        }

        public int ticks() {
            return 60;
        }

        public void build(TestContext c) {
            t = TrailerBedCases.spawn(c, c.at(5, 1, 6), 40);
            a = TrailerBedCases.spawn(c, c.at(14, 1, 16), 0);
            b = TrailerBedCases.spawn(c, c.at(18, 1, 16), 25);
            // under a ceiling one block up, room over that
            for (int x = 14; x < 22; x++) for (int z = 2; z < 9; z++) c.level().setBlockAndUpdate(c.at(x, 2, z), Blocks.STONE.defaultBlockState());
            below = SolidDeck.stand(c, Vec3.atBottomCenterOf(c.at(18, 1, 5)));
            low = TrailerBedCases.spawn(c, c.at(18, 1, 5), 0);
        }

        public void measure(TestContext c) {
            var l = c.level();
            c.check("who has a ceiling over them isn't put on the deck", low.standing() && below.getY() < c.at(0, 2, 0).getY(), below.getY() + "");
            // a wall along x beside the deck turned 40 degrees; things fall into the corner between them, pushed into it from all sides
            Vec3 side = t.deck(0, 1).transformPosition(Vec3.atBottomCenterOf(PlotGrid.anchor(0).offset(2, 1, 0)));
            int wall = net.minecraft.util.Mth.floor(side.z) + 1;
            for (int x = 0; x < 12; x++) for (int y = 1; y < 6; y++) l.setBlockAndUpdate(new BlockPos(c.at(x, y, 0).getX(), c.at(0, y, 0).getY(), wall), Blocks.STONE.defaultBlockState());
            int hung = 0, inside = 0;
            for (int k = 0; k < 16; k++) {
                Entity e = SolidDeck.stand(c, new Vec3(side.x + 0.6, t.getY() + 2.5, wall - 0.5));
                Vec3 push = new Vec3(0.15 * Math.cos(k * Math.PI / 8), -0.2, 0.15 * Math.sin(k * Math.PI / 8));
                for (int i = 0; i < 40; i++) {
                    double y = e.getY();
                    e.move(net.minecraft.world.entity.MoverType.SELF, push);
                    boolean ends = Math.abs(e.getY() - t.getY()) < 1e-3 || Math.abs(e.getY() - t.getY() - TrailerShape.TOP / 16.0) < 1e-3;
                    if (e.getY() == y && !ends) hung++;
                    if (mods.eln.bed.SolidDecks.touches(e, l, e.getBoundingBox().deflate(1e-3))) inside++;
                }
                e.discard();
            }
            c.check("nobody hangs in a corner between a deck and a wall", hung == 0, hung + "");
            // between two decks at an angle
            for (int k = 0; k < 32; k++) {
                Vec3 mid = a.position().add(b.position()).scale(0.5);
                Entity e = SolidDeck.stand(c, new Vec3(mid.x, a.getY(), mid.z + (k % 2 == 0 ? 3.5 : -3.5)));
                Vec3 push = new Vec3(0.12 * Math.cos(k * Math.PI / 16), -0.08, 0.12 * Math.sin(k * Math.PI / 16));
                for (int i = 0; i < 60; i++) {
                    e.move(net.minecraft.world.entity.MoverType.SELF, push);
                    if (mods.eln.bed.SolidDecks.touches(e, l, e.getBoundingBox().deflate(1e-3))) inside++;
                }
                e.discard();
            }
            c.check("nobody gets into a deck", inside == 0, inside + "");
            // a client that says it walked into one
            Vec3 deck = a.position().add(0, 0.8, 0);
            AABB out = below.getBoundingBox().move(a.position().add(2.2, 0, 0).subtract(below.position())), in = out.move(-0.3, 0, 0);
            c.check("a client doesn't get to say it is in one", mods.eln.bed.SolidDecks.entered(below, out, in) && !mods.eln.bed.SolidDecks.entered(below, in, in) && !mods.eln.bed.SolidDecks.entered(below, in, out), deck + "");
            // the bike destroyed
            QuadBike q = QuadBikeCases.spawn(c, c.at(5, 1, 14));
            t.hitch(q);
            mods.eln.bed.CarriedBed.followAll(l);
            c.check("hitched", t.hitched() && q.trailer() == t, "");
            q.discard();
            c.check("a bike that is gone lets its trailer go", !t.hitched(), "");
            // parked behind a bike that stands a block higher
            for (int x = 5; x < 8; x++) for (int z = 20; z < 23; z++) l.setBlockAndUpdate(c.at(x, 1, z), Blocks.STONE.defaultBlockState());
            QuadBike high = QuadBikeCases.spawn(c, c.at(6, 2, 21));
            Trailer behind = TrailerBedCases.spawn(c, c.at(6, 1, 16), high.getYRot());
            behind.hitch(high);
            c.check("on its legs it stands as high as its bike", behind.standing() && Math.abs(behind.getY() - high.getY()) < 1e-3, behind.getY() + " " + high.getY());
            // ... also as it comes back, whether its bike is there yet or not; and not as high as a bike in the air
            high.setPos(high.position().add(0, 0.7, 0));
            mods.eln.bed.CarriedBed.followAll(l);
            behind.hitch(high);
            c.check("not up to a bike in the air", behind.getY() < high.getY() - 1, behind.getY() + " " + high.getY());
            high.setPos(high.position().add(0, -0.7, 0));
            behind.hitch(high);
            var kept = c.saved(behind);
            behind.discard();
            high.discard();
            Trailer again = ElnRegistry.QUAD_BIKE_TRAILER_ENTITY.get().create(l, EntitySpawnReason.LOAD);
            c.load(again, kept);
            l.addFreshEntity(again);
            mods.eln.bed.CarriedBed.followAll(l);
            c.check("loaded without its bike it stands where it stood", again.standing() && Math.abs(again.getY() - behind.getY()) < 1e-3, again.getY() + " " + behind.getY());
            // the list of beds lost in a crash: the trailer knows its plot, but doesn't take another's
            Trailer back = loaded(c, PlotGrid.COUNT - 3, true), other = loaded(c, a.carried().bed().plot, true), copy = loaded(c, PlotGrid.COUNT - 4, false);
            mods.eln.bed.CarriedBed.followAll(l);
            c.check("a trailer whose bed isn't listed gets its plot back", back.carried().bed().plot == PlotGrid.COUNT - 3, back.carried().bed().plot + "");
            c.check("... but not one that is another's", other.carried().bed().plot != a.carried().bed().plot, "");
            c.check("... and a copy of one doesn't get it", copy.carried().bed().plot != PlotGrid.COUNT - 4, "");
            for (Trailer x : List.of(back, other, copy)) x.carried().giveUp();   // (the world may be used again)
            for (Entity e : List.of(t, a, b, low, below, back, other, copy, behind, again)) e.discard();
        }

        /** One loaded from a's data, with this plot saved as its own or as the one it was copied from's. */
        private Trailer loaded(TestContext c, int plot, boolean its) {
            Trailer x = ElnRegistry.QUAD_BIKE_TRAILER_ENTITY.get().create(c.level(), EntitySpawnReason.LOAD);
            var tag = c.saved(a);
            java.util.UUID id = java.util.UUID.randomUUID();
            tag.putInt("plot", plot);
            tag.store("UUID", net.minecraft.core.UUIDUtil.CODEC, id);
            if (its) tag.store("plot_of", net.minecraft.core.UUIDUtil.CODEC, id);
            c.load(x, tag);
            c.level().addFreshEntity(x);
            return x;
        }
    }
}
