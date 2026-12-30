package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.quad.QuadPhysics;
import mods.eln.quad.Quadcopter;
import mods.eln.quad.Quadcopter.State;
import mods.eln.registry.ElnRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * The quadcopter (Baughn 2026-12-20): fuel by the bucket into a 1.5-bucket tank, ~45 min of hover on a bucket of
 * gasoline, the start (refused with no fuel, heavy fuel or no room for the swing), the box that grows when it runs,
 * stopping dry in the air (it falls), landing by itself when its rider hops off, and a save. (Flying is the rider's
 * client: QuadPhysicsTest covers its rules.)
 */
public final class QuadCases {
    private QuadCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new FuelAndStart());
        cases.add(new Refused());
        cases.add(new BurnRate());
        cases.add(new Dry());
        cases.add(new Landing());
        cases.add(new HopOff());
        cases.add(new Save());
        cases.add(new WoolCleans());
        cases.add(new SwingTrails());
    }

    static Quadcopter spawn(TestContext ctx, BlockPos p) {
        Quadcopter q = ElnRegistry.QUADCOPTER_ENTITY.get().create(ctx.level(), EntitySpawnReason.TRIGGERED);
        q.snapTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0, 0);
        ctx.level().addFreshEntity(q);
        return q;
    }

    /** A bucket of species key's liquid. */
    static ItemStack bucket(String key) {
        int id = mods.eln.sim.fluid.SpeciesRegistry.get().id(key);
        return new ItemStack(mods.eln.fluid.FluidSpecies.fluid(id, false).getBucket());
    }

    /** A player beside the copter (TestContext.mockPlayer). */
    static net.minecraft.world.entity.player.Player player(TestContext ctx, String name, Quadcopter near) {
        return ctx.mockPlayer("quad", name, near, 2);
    }

    /** Bucket in hand pours (empty bucket back); the slot pours too; the 1.5-bucket tank takes one more only with room. Start: spins up, tall box, waits. */
    static final class FuelAndStart implements TestCase {
        public String id() {
            return "quad_fuel_and_start";
        }

        public int width() {
            return 10;
        }

        public int height() {
            return 5;
        }

        public int depth() {
            return 10;
        }

        public int ticks() {
            return 1;
        }

        Quadcopter q;

        public void build(TestContext ctx) {
            q = spawn(ctx, ctx.at(2, 1, 2));
        }

        public void measure(TestContext ctx) {
            var p = player(ctx, "fuel", q);
            try {
                ctx.check("placed: off, flat box", q.state() == State.OFF && Math.abs(q.getBbHeight() - Quadcopter.LOW) < 1e-6, q.state() + " " + q.getBbHeight());
                ctx.check("no fuel: no start", !q.start(p), "");
                p.setItemInHand(InteractionHand.MAIN_HAND, bucket("eln:gasoline"));
                q.interact(p, InteractionHand.MAIN_HAND, Vec3.ZERO);
                ctx.check("a bucket pours in, the empty one comes back", Math.abs(q.fuelMb() - 1000) < 1e-6 && p.getMainHandItem().is(Items.BUCKET),
                    q.fuelMb() + " " + p.getMainHandItem());
                q.trunk.setItem(Quadcopter.POWER_SLOT, bucket("eln:gasoline"));
                q.serverTick();
                ctx.check("a second bucket doesn't fit (1.5 buckets)", Math.abs(q.fuelMb() - 1000) < 1e-6
                    && !q.trunk.getItem(Quadcopter.POWER_SLOT).is(Items.BUCKET), q.fuelMb() + "");
                ctx.check("the gauge reads two thirds", Math.abs(q.gauge() - 2 / 3f) < 1e-4, "" + q.gauge());
                ctx.check("it starts", q.start(p) && q.state() == State.STARTING, "" + q.state());
                ctx.check("running, the box is tall", Math.abs(q.getBbHeight() - Quadcopter.TALL) < 1e-6, "" + q.getBbHeight());
                for (int t = 0; t < Quadcopter.SPIN_UP; t++) q.serverTick();
                ctx.check("spun up, it waits for its rider", q.state() == State.WAITING, "" + q.state());
                ctx.check("full power on gasoline", q.power() > 0.99, "" + q.power());
            } finally {
                q.discard();
            }
        }
    }

    /** Diesel is too heavy to lift off; heavy oil chokes it; a roof over it leaves no room for the swing. */
    static final class Refused implements TestCase {
        public String id() {
            return "quad_start_refused";
        }

        public int width() {
            return 10;
        }

        public int height() {
            return 5;
        }

        public int ticks() {
            return 1;
        }

        Quadcopter diesel, heavy, roofed;

        public void build(TestContext ctx) {
            diesel = spawn(ctx, ctx.at(1, 1, 1));
            heavy = spawn(ctx, ctx.at(4, 1, 1));
            roofed = spawn(ctx, ctx.at(7, 1, 1));
            ctx.level().setBlockAndUpdate(ctx.at(7, 3, 1), Blocks.STONE.defaultBlockState());
        }

        public void measure(TestContext ctx) {
            try {
                ctx.check("diesel pours", diesel.pour(bucket("eln:diesel")), "");
                ctx.check("on diesel it won't lift off", !diesel.start(null) && diesel.state() == State.OFF, "" + diesel.rating());
                ctx.check("heavy oil pours", heavy.pour(bucket("eln:heavy_oil")), "");
                ctx.check("heavy oil chokes it", !heavy.start(null) && heavy.rating().choked(mods.eln.sim.fluid.FuelQuality.PISTON_CHOKE), "" + heavy.rating());
                roofed.pour(bucket("eln:gasoline"));
                ctx.check("a block 2 up: no room for the swing", !roofed.start(null) && roofed.state() == State.OFF, "");
                ctx.check("water isn't fuel", !mods.eln.vehicle.FuelTank.accepts(new ItemStack(Items.WATER_BUCKET)), "");
            } finally {
                diesel.discard();
                heavy.discard();
                roofed.discard();
            }
        }
    }

    /** Baughn: about 45 minutes of Normal hover on a bucket of gasoline; Sport at speed burns three times that. */
    static final class BurnRate implements TestCase {
        public String id() {
            return "quad_burn_rate";
        }

        public int width() {
            return 10;
        }

        public int height() {
            return 5;
        }

        public int depth() {
            return 10;
        }

        public int ticks() {
            return 1;
        }

        Quadcopter q;

        public void build(TestContext ctx) {
            q = spawn(ctx, ctx.at(2, 1, 2));
        }

        public void measure(TestContext ctx) {
            try {
                q.pour(bucket("eln:gasoline"));
                double bucketJ = q.fuelJoules();
                ctx.check("a bucket lasts 45 min hovering", Math.abs(bucketJ / Quadcopter.hoverWatts() - 45 * 60) < 1, bucketJ / Quadcopter.hoverWatts() + " s");
                q.start(null);
                for (int t = 0; t < Quadcopter.SPIN_UP; t++) q.serverTick();
                double j0 = q.fuelJoules();
                for (int t = 0; t < 200; t++) q.serverTick();
                double used = j0 - q.fuelJoules();
                ctx.check("10 s of hover burns 10 s of hover watts", Math.abs(used - 10 * Quadcopter.hoverWatts()) < 1e-6 * bucketJ, used + " J");
                // (a teleport or a lag spike's bunched moves: a jump in position mustn't burn minutes of fuel)
                double j1 = q.fuelJoules();
                q.setPos(q.getX() + 100, q.getY(), q.getZ());
                q.serverTick();
                double jump = j1 - q.fuelJoules();
                ctx.check("a 100-block jump burns about a tick of hover", jump < 2 * Quadcopter.hoverWatts() * QuadPhysics.DT, jump + " J");
                double sport = QuadPhysics.fuelWatts(18, 0, 1);
                ctx.check("Sport's top speed burns 2-3x a hover", sport > 2 && sport < 3, sport + "x");
            } finally {
                q.discard();
            }
        }
    }

    /** Dry in the air: the engine stops, the rider comes off, it falls and settles flat on the ground. */
    static final class Dry implements TestCase {
        public String id() {
            return "quad_dry_falls";
        }

        public int width() {
            return 11;
        }

        public int height() {
            return 12;
        }

        public int depth() {
            return 9;
        }

        public int ticks() {
            return 1;
        }

        Quadcopter q;

        public void build(TestContext ctx) {
            q = spawn(ctx, ctx.at(2, 1, 2));
        }

        public void measure(TestContext ctx) {
            var p = player(ctx, "dry", q);
            try {
                q.pour(bucket("eln:gasoline"));
                q.start(p);
                for (int t = 0; t < Quadcopter.SPIN_UP; t++) q.serverTick();
                p.startRiding(q);
                ctx.check("ridden: flying", q.state() == State.FLYING, "" + q.state());
                q.setPos(q.getX(), q.getY() + 3, q.getZ());
                // nearly dry: the next ticks burn the last of it
                q.drain(q.fuelMb() - 0.01);
                for (int t = 0; t < 40 && q.state() != State.FALLING; t++) q.serverTick();
                ctx.check("dry: it stops and falls", q.state() == State.FALLING, "" + q.state());
                ctx.check("the rider comes off", p.getVehicle() == null, "");
                for (int t = 0; t < 100 && q.state() != State.OFF; t++) q.tick();
                ctx.check("on the ground: off, flat", q.state() == State.OFF && q.onGround() && Math.abs(q.getBbHeight() - Quadcopter.LOW) < 1e-6,
                    q.state() + " " + q.onGround());
            } finally {
                p.stopRiding();
                q.discard();
            }
        }
    }

    /** Its rider hops off in the air: it sinks, lands and stops by itself; on the ground with the rider off it waits. */
    static final class Landing implements TestCase {
        public String id() {
            return "quad_lands_itself";
        }

        public int width() {
            return 11;
        }

        public int height() {
            return 12;
        }

        public int depth() {
            return 9;
        }

        public int ticks() {
            return 1;
        }

        Quadcopter q;

        public void build(TestContext ctx) {
            q = spawn(ctx, ctx.at(2, 1, 2));
        }

        public void measure(TestContext ctx) {
            var p = player(ctx, "land", q);
            try {
                q.pour(bucket("eln:gasoline"));
                q.start(p);
                for (int t = 0; t < Quadcopter.SPIN_UP; t++) q.serverTick();
                p.startRiding(q);
                q.setPos(q.getX(), q.getY() + 4, q.getZ());
                p.stopRiding();
                ctx.check("rider off in the air: it lands", q.state() == State.LANDING, "" + q.state());
                for (int t = 0; t < 20; t++) q.tick();   // (it eases into the sink)
                double y0 = q.getY();
                for (int t = 0; t < 20; t++) q.tick();
                ctx.check("it sinks about 2 b/s", Math.abs(y0 - q.getY() - Quadcopter.LAND_SPEED) < 0.5, (y0 - q.getY()) + "");
                for (int t = 0; t < 100 && q.state() != State.OFF; t++) q.tick();
                ctx.check("down: it stops", q.state() == State.OFF && q.onGround(), q.state() + " " + q.onGround());
            } finally {
                p.stopRiding();
                q.discard();
            }
        }
    }

    /**
     * Its rider hops off at speed: it carries on and slows to a stop in the air, as a real one would, rather than
     * stopping dead (AdventurAgent). The rider's moves reach the server between ticks, as here.
     */
    static final class HopOff implements TestCase {
        public String id() {
            return "quad_hop_off_carries_on";
        }

        public int width() {
            return 24;
        }

        public int height() {
            return 8;
        }

        public int depth() {
            return 24;
        }

        public int ticks() {
            return 1;
        }

        Quadcopter q;

        public void build(TestContext ctx) {
            q = spawn(ctx, ctx.at(12, 1, 2));
        }

        public void measure(TestContext ctx) {
            var p = player(ctx, "hop", q);
            try {
                q.pour(bucket("eln:gasoline"));
                q.start(p);
                for (int t = 0; t < Quadcopter.SPIN_UP; t++) q.serverTick();
                p.startRiding(q);
                q.setPos(q.getX(), q.getY() + 3, q.getZ());
                q.setYRot(0);
                for (int t = 0; t < 8; t++) {   // 12 b/s toward +z, moved between ticks
                    q.setPos(q.getX(), q.getY(), q.getZ() + 0.6);
                    q.tick();
                }
                p.stopRiding();
                double z0 = q.getZ();
                for (int t = 0; t < 10; t++) q.tick();
                double moved = q.getZ() - z0;
                ctx.check("it carries on after the rider is off", moved > 3 && moved < 6, moved + " blocks in 0.5 s");
                for (int t = 0; t < 60; t++) q.tick();
                double z1 = q.getZ();
                q.tick();
                ctx.check("then stops", Math.abs(q.getZ() - z1) < 0.02, (q.getZ() - z1) + " b/tick");
            } finally {
                p.stopRiding();
                q.discard();
            }
        }
    }

    /** The tank, fouling and mode survive a save; a copter saved running in the air comes back falling. */
    static final class Save implements TestCase {
        public String id() {
            return "quad_save";
        }

        public int width() {
            return 11;
        }

        public int height() {
            return 12;
        }

        public int depth() {
            return 9;
        }

        public int ticks() {
            return 1;
        }

        Quadcopter q;

        public void build(TestContext ctx) {
            q = spawn(ctx, ctx.at(2, 1, 2));
        }

        public void measure(TestContext ctx) {
            Quadcopter copy = null;
            try {
                q.pour(bucket("eln:gasoline"));
                q.setMode(QuadPhysics.Mode.CRUISE);
                q.start(null);
                for (int t = 0; t < Quadcopter.SPIN_UP; t++) q.serverTick();
                q.setPos(q.getX(), q.getY() + 3, q.getZ());
                q.setFoul(0.2);
                var tag = ctx.saved(q);
                copy = ElnRegistry.QUADCOPTER_ENTITY.get().create(ctx.level(), EntitySpawnReason.LOAD);
                ctx.load(copy, tag);
                ctx.check("the tank survives", Math.abs(copy.fuelMb() - q.fuelMb()) < 1e-6, copy.fuelMb() + " " + q.fuelMb());
                ctx.check("the mode survives", copy.mode() == QuadPhysics.Mode.CRUISE, "" + copy.mode());
                ctx.check("the fouling survives", Math.abs(copy.fouling() - 0.2) < 1e-4, "" + copy.fouling());
                var bad = ctx.saved(q);
                bad.putDouble("foul", Double.NaN);
                ctx.load(copy, bad);
                ctx.check("a NaN fouling loads as clean", copy.fouling() == 0, "" + copy.fouling());
                ctx.check("saved hovering in the air, it comes back falling", copy.state() == State.FALLING, "" + copy.state());
            } finally {
                q.discard();
                if (copy != null) copy.discard();
            }
        }
    }
    /** Wool on a fouled, stopped copter cleans it (the wool used, carbon black back), as on the Fuel Generator; not while it runs. */
    static final class WoolCleans implements TestCase {
        public String id() {
            return "quad_wool_cleans";
        }

        public int width() {
            return 10;
        }

        public int height() {
            return 5;
        }

        public int depth() {
            return 10;
        }

        public int ticks() {
            return 1;
        }

        Quadcopter q;

        public void build(TestContext ctx) {
            q = spawn(ctx, ctx.at(2, 1, 2));
        }

        public void measure(TestContext ctx) {
            var p = player(ctx, "wool", q);
            try {
                q.pour(bucket("eln:gasoline"));
                q.setFoul(0.35);
                ctx.check("fouled, it still starts", q.start(p), "" + q.cantStart());
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Blocks.WOOL.pick(net.minecraft.world.item.DyeColor.WHITE), 2));
                q.interact(p, InteractionHand.MAIN_HAND, Vec3.ZERO);
                ctx.check("running, wool doesn't clean it", Math.abs(q.fouling() - 0.35) < 1e-4 && p.getMainHandItem().getCount() == 2,
                    q.fouling() + " " + p.getMainHandItem());
                q.stop();
                q.interact(p, InteractionHand.MAIN_HAND, Vec3.ZERO);
                ctx.check("stopped, wool cleans it", q.fouling() == 0 && p.getMainHandItem().getCount() == 1, q.fouling() + " " + p.getMainHandItem());
                ctx.check("and the soot comes back as carbon black", p.getInventory().countItem(ElnRegistry.CARBON_BLACK.get()) == 3,
                    "" + p.getInventory().countItem(ElnRegistry.CARBON_BLACK.get()));
            } finally {
                q.discard();
            }
        }
    }
    /** Flying forward at a steady 12 b/s the swing trails back about 12.5° (QuadSwing), the rider behind the bar; in a turn it swings out. */
    static final class SwingTrails implements TestCase {
        public String id() {
            return "quad_swing_trails";
        }

        public int width() {
            return 11;
        }

        public int height() {
            return 12;
        }

        public int depth() {
            return 9;
        }

        public int ticks() {
            return 1;
        }

        Quadcopter q;

        public void build(TestContext ctx) {
            q = spawn(ctx, ctx.at(2, 1, 2));
        }

        public void measure(TestContext ctx) {
            try {
                q.pour(bucket("eln:gasoline"));
                q.start(null);
                for (int t = 0; t < Quadcopter.SPIN_UP; t++) q.serverTick();
                ctx.check("hovering, it hangs plumb", Math.abs(q.swing.back) < 1e-9, "" + q.swing.back);
                // yaw 0 faces +z: 0.6 b a tick is 12 b/s (moved by hand, as the rider's client would move it)
                q.setYRot(0);
                for (int t = 0; t < 20 * 20; t++) {
                    q.xo = q.getX();
                    q.yo = q.getY();
                    q.zo = q.getZ();
                    q.setPos(q.getX(), q.getY(), q.getZ() + 0.6);
                    q.swingTick();
                }
                ctx.check("at 12 b/s it trails back about 12.5°", Math.abs(Math.toDegrees(q.swing.back) - 12.5) < 1, "" + Math.toDegrees(q.swing.back));
                var seat = q.seatAt(q.swing.back, q.swing.left);
                ctx.check("the rider's seat is behind the bar", seat.z < -0.2 && Math.abs(seat.x) < 1e-6, "" + seat);
                // then a right turn at 45 degrees a second: the swing swings out, to the left
                for (int t = 0; t < 20 * 10; t++) {
                    q.xo = q.getX();
                    q.yo = q.getY();
                    q.zo = q.getZ();
                    q.setYRot(q.getYRot() + (float) (45 * QuadPhysics.DT));
                    float yr = q.getYRot() * net.minecraft.util.Mth.DEG_TO_RAD;
                    q.setPos(q.getX() - 0.6 * net.minecraft.util.Mth.sin(yr), q.getY(), q.getZ() + 0.6 * net.minecraft.util.Mth.cos(yr));
                    q.swingTick();
                }
                ctx.check("turning right it swings out to the left", Math.toDegrees(q.swing.left) > 3, "" + Math.toDegrees(q.swing.left));
            } finally {
                q.discard();
            }
        }
    }
}
