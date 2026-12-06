package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.misc.Coordonate;
import mods.eln.misc.Direction;
import mods.eln.transparentnode.teleporter.ITeleporter;
import mods.eln.transparentnode.teleporter.Target;
import mods.eln.transparentnode.teleporter.TeleportLanding;
import mods.eln.transparentnode.teleporter.TeleporterElement;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;

import java.util.List;

/**
 * The transporter's destinations (Baughn 2026-12-06: a list of teleporters like Waystones, and coordinates with a 10 %
 * Gaussian error landing on the nearest safe ground): the list, the checked choices, a destination saved by name, the
 * landing search.
 */
public final class TeleporterCases {
    private TeleporterCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new ListAndTargets());
        cases.add(new Landing());
        cases.add(new CoordinateTrip());
        cases.add(new CancelWaiting());
    }

    static int transporter() {
        return Ids.transparent("Experimental Transporter");
    }

    /** A screen's packet to the element: the id, then what write adds. */
    static void send(TestContext ctx, TeleporterElement t, byte id, TestContext.Writer write) {
        t.networkUnserialize(ctx.stream(o -> {
            o.writeByte(id);
            write.write(o);
        }));
    }

    static Coordonate floor(TeleporterElement t) {
        return t.getTeleportCoordonate();
    }

    /** Sets an element's saved fields through its tag (no screen in a test). */
    static void edit(TeleporterElement t, java.util.function.Consumer<CompoundTag> change) {
        CompoundTag tag = new CompoundTag();
        t.writeToNBT(tag);
        change.accept(tag);
        t.readFromNBT(tag);
    }

    /**
     * Two transporters, Alpha and Beta: each lists the other and not itself; Beta's floor is a valid choice, a position
     * with no teleporter is refused (the old target stays), a point is clamped to the build height; a destination saved
     * by name before the list ("targetName" only) becomes Beta's floor once Beta is loaded.
     */
    static final class ListAndTargets implements TestCase {
        TeleporterElement a, b;

        public String name() {
            return "teleporter list and targets";
        }

        public int width() {
            return 16;
        }

        public void build(TestContext ctx) {
            a = (TeleporterElement) Wp10bCases.placeFacing(ctx, transporter(), ctx.at(1, 1, 1), Direction.XN);
            b = (TeleporterElement) Wp10bCases.placeFacing(ctx, transporter(), ctx.at(9, 1, 1), Direction.XN);
            edit(a, t -> t.putString("name", "Alpha"));
            edit(b, t -> t.putString("name", "Beta"));
            // a save from before the list: only the destination's name
            edit(a, t -> {
                t.remove("targetKind");
                t.putString("targetName", "Beta");
            });
        }

        public void measure(TestContext ctx) {
            Coordonate fb = floor(b);
            ctx.check("teleporter legacy target name 'Beta' resolved to Beta's floor", a.target().equals(Target.of(fb)), String.valueOf(a.target()));
            List<ITeleporter> la = a.listed();
            ctx.check("teleporter Alpha lists Beta and not itself", la.contains(b) && !la.contains(a), la.size() + " listed");
            ctx.check("teleporter Beta lists Alpha", b.listed().contains(a), b.listed().size() + " listed");

            // a point first, as the screen's coordinate packet sets it, so a refused choice shows as keeping it
            Coordonate fa = floor(a);
            send(ctx, a, TeleporterElement.setTargetCoordsId, o -> {
                o.writeInt(fa.x + 100);
                o.writeInt(fa.y);
                o.writeInt(fa.z);
            });
            Target point = Target.of(Target.KIND_COORDS, fa.x + 100, fa.y, fa.z);
            ctx.check("teleporter coordinate packet sets a point", a.target().equals(point), String.valueOf(a.target()));
            Target ok = a.chosen(TeleporterElement.setTargetBoothId, fb.x, fb.y, fb.z);
            ctx.check("teleporter choosing Beta's floor", ok.equals(Target.of(fb)), String.valueOf(ok));
            Target bogus = a.chosen(TeleporterElement.setTargetBoothId, fb.x + 3, fb.y, fb.z);
            ctx.check("teleporter choosing a position with no teleporter keeps the old target (the point)", bogus.equals(point), String.valueOf(bogus));
            Target self = a.chosen(TeleporterElement.setTargetBoothId, fa.x, fa.y, fa.z);
            ctx.check("teleporter choosing itself is refused (keeps the point)", self.equals(point), String.valueOf(self));
            Target high = a.chosen(TeleporterElement.setTargetCoordsId, 10, 100000, -50_000_000);
            ctx.check("teleporter point clamped to the highest feet height and +-30 000 000",
                high.kind() == Target.KIND_COORDS && high.y() == TeleportLanding.highestFeet(ctx.world()) && high.z() == -30_000_000, String.valueOf(high));

            double d = a.distanceTo(Target.of(fb));
            ctx.check("teleporter distance to Beta is the floors' distance (8 m)", Math.abs(d - 8) < 1e-9, String.valueOf(d));
            double e = TeleporterElement.tripEnergy(10000, 250);
            ctx.check("teleporter trip energy: 10 kJ x (1 + sqrt(250 / 250)) = 20 kJ", Math.abs(e - 20000) < 1e-6, String.valueOf(e));
            Coordonate land = a.landing(Target.of(fb));
            ctx.check("teleporter landing at a teleporter is its floor", land != null && land.x == fb.x && land.y == fb.y && land.z == fb.z, String.valueOf(land));
        }
    }

    /**
     * The landing search on a column built in the structure: stone, then the search from inside it finds the first air
     * with stone under it; lava under, a head in water, and a cobweb are not safe; a water surface is (float on it).
     * A jump of 0 m aimed at a safe spot lands there (no error).
     */
    static final class Landing implements TestCase {
        public String name() {
            return "teleporter landing spot";
        }

        public int height() {
            return 7;   // (floor_8x7x3)
        }

        public void build(TestContext ctx) {
        }

        public void measure(TestContext ctx) {
            var w = ctx.world();
            // built here, not in build(): flowing water and lava would have spread over the columns by now
            // column A at (1, z=1): stone y 1..4, air above
            for (int y = 1; y <= 4; y++) w.setBlockAndUpdate(ctx.at(1, y, 1), Blocks.STONE.defaultBlockState());
            // column B at (3, z=1): lava at y 1, air above
            w.setBlockAndUpdate(ctx.at(3, 1, 1), Blocks.LAVA.defaultBlockState());
            // column C at (5, z=1): water y 1..2 (head height under water at feet 1), air above
            w.setBlockAndUpdate(ctx.at(5, 1, 1), Blocks.WATER.defaultBlockState());
            w.setBlockAndUpdate(ctx.at(5, 2, 1), Blocks.WATER.defaultBlockState());
            // column D at (7, z=1): cobweb at y 1
            w.setBlockAndUpdate(ctx.at(7, 1, 1), Blocks.COBWEB.defaultBlockState());
            BlockPos a = ctx.at(1, 2, 1);
            BlockPos found = TeleportLanding.nearestSafe(w, a.getX(), a.getY(), a.getZ(), ctx.at(0, 1, 0).getY(), ctx.at(0, 6, 0).getY());
            ctx.check("teleporter landing: from inside stone, the first air over it (y 5)", ctx.at(1, 5, 1).equals(found), String.valueOf(found));
            ctx.check("teleporter landing: lava under the feet is not safe", !TeleportLanding.safe(w, ctx.at(3, 2, 1)), "");
            ctx.check("teleporter landing: feet on the stone floor beside lava is safe", TeleportLanding.safe(w, ctx.at(2, 1, 1)), "");
            ctx.check("teleporter landing: head under water is not safe", !TeleportLanding.safe(w, ctx.at(5, 1, 1)), "");
            ctx.check("teleporter landing: on the water's surface is safe", TeleportLanding.safe(w, ctx.at(5, 3, 1)), "");
            ctx.check("teleporter landing: in a cobweb is not safe", !TeleportLanding.safe(w, ctx.at(7, 1, 1)), "");
            BlockPos aim = ctx.at(2, 1, 1);
            BlockPos zero = TeleportLanding.attempt(w, aim, aim.getY(), 0, w.getRandom());
            ctx.check("teleporter landing: a 0 m jump at a safe spot lands there", aim.equals(zero), String.valueOf(zero));
            // the error's spread, on a seeded random: a 1000 m jump climbing 60 m: sigma 100 m on x and z, and on y
            // min(60 / 3, 1 % of 1000) = 10 m
            var r = net.minecraft.util.RandomSource.create(42);
            int n = 4000;
            double[] sum = new double[3], sq = new double[3];
            for (int k = 0; k < n; k++) {
                BlockPos p = TeleportLanding.aimed(BlockPos.ZERO, -60, 1000, r);
                int[] v = {p.getX(), p.getY(), p.getZ()};
                for (int i = 0; i < 3; i++) {
                    sum[i] += v[i];
                    sq[i] += (double) v[i] * v[i];
                }
            }
            StringBuilder spread = new StringBuilder();
            boolean ok = true;
            for (int i = 0; i < 3; i++) {
                double mean = sum[i] / n, sd = Math.sqrt(sq[i] / n - mean * mean);
                double sigma = i == 1 ? 10 : 100;
                ok &= Math.abs(mean) < 0.06 * sigma && sd > 0.94 * sigma && sd < 1.06 * sigma;
                spread.append(String.format("%c mean %.2f sd %.2f; ", "xyz".charAt(i), mean, sd));
            }
            ctx.check("teleporter landing: a 1000 m jump climbing 60 m: error mean 0, sigma 100 m on x and z, 10 m on y", ok, spread.toString());
            double flat = TeleportLanding.sigmaY(new BlockPos(0, 70, 0), 70, 1000), steep = TeleportLanding.sigmaY(new BlockPos(0, 160, 0), 70, 300);
            ctx.check("teleporter landing: y sigma 0 on the level, 1 % of 300 m (3) when a third of the climb (30) is more",
                flat == 0 && Math.abs(steep - 3) < 1e-9, flat + ", " + steep);
        }
    }

    /**
     * A powered transporter (a test supply at its nominal voltage) sends an item to a point 8 m away: after Start, the
     * doors and the charge, the item lands on safe ground within the error (sigma 0.8 m) of the point, and the booth is
     * empty.
     */
    static final class CoordinateTrip implements TestCase {
        TeleporterElement tp;
        mods.eln.sim.mna.component.VoltageSource supply;
        net.minecraft.world.entity.item.ItemEntity item;
        BlockPos aim;

        public String name() {
            return "teleporter coordinate trip";
        }

        public int width() {
            return 24;
        }

        public int height() {
            return 8;
        }

        public int depth() {
            return 24;   // (floor_24x8x24: an error of 3 sigma stays on the floor around the point at z 12)
        }

        public int floorDepth() {
            return 24;
        }

        public int ticks() {
            return 500;   // (2 s with someone in, 3 s of doors, ~9 s of charge at 2 kW)
        }

        public void build(TestContext ctx) {
            tp = (TeleporterElement) Wp10bCases.placeFacing(ctx, transporter(), ctx.at(1, 1, 12), Direction.XN);
            mods.eln.sim.ElectricalLoad load = TestContext.field(tp, "powerLoad");
            Object cable = TestContext.field(TestContext.field(tp, "descriptor"), "cable");
            double u = TestContext.<Double>field(cable, "electricalNominalVoltage");
            supply = new mods.eln.sim.mna.component.VoltageSource("test supply", load, null).setU(u);
            mods.eln.Eln.simulator.addElectricalComponent(supply);
            Coordonate f = floor(tp);
            aim = new BlockPos(f.x + 8, f.y, f.z);
            send(ctx, tp, TeleporterElement.setTargetCoordsId, o -> {
                o.writeInt(aim.getX());
                o.writeInt(aim.getY());
                o.writeInt(aim.getZ());
            });
            item = new net.minecraft.world.entity.item.ItemEntity(ctx.world(), f.x + 0.5, f.y + 0.1, f.z + 0.5,
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE));
            item.setNeverPickUp();
            item.setDeltaMovement(0, 0, 0);
            ctx.world().addFreshEntity(item);
            tp.networkUnserialize(ctx.stream(o -> o.writeByte(TeleporterElement.startId)));
        }

        public void measure(TestContext ctx) {
            mods.eln.Eln.simulator.removeElectricalComponent(supply);
            BlockPos at = item.blockPosition();
            double dx = at.getX() - aim.getX(), dz = at.getZ() - aim.getZ();
            ctx.check("teleporter coordinate trip: the item is alive and within 5 m of the point (sigma 0.8 m)",
                item.isAlive() && Math.abs(dx) <= 5 && Math.abs(dz) <= 5 && Math.abs(at.getY() - aim.getY()) <= 5, at + " for " + aim);
            ctx.check("teleporter coordinate trip: it stands on safe ground", TeleportLanding.safe(ctx.world(), at), String.valueOf(at));
            ctx.check("teleporter coordinate trip: the transporter is idle again", TestContext.<Byte>field(tp, "state") == TeleporterElement.StateIdle,
                String.valueOf(TestContext.<Byte>field(tp, "state")));
        }
    }

    /**
     * Start with nobody in the booth waits (StateStart) and reserves the target teleporter; Cancel calls it off, back to
     * idle, and the target, no longer refreshed, frees itself.
     */
    static final class CancelWaiting implements TestCase {
        TeleporterElement tp, other;
        final java.util.List<mods.eln.sim.mna.component.VoltageSource> supplies = new java.util.ArrayList<>();

        public String name() {
            return "teleporter cancel a waiting start";
        }

        public int width() {
            return 16;
        }

        void feed(TeleporterElement t) {
            mods.eln.sim.ElectricalLoad load = TestContext.field(t, "powerLoad");
            Object cable = TestContext.field(TestContext.field(t, "descriptor"), "cable");
            var s = new mods.eln.sim.mna.component.VoltageSource("test supply", load, null)
                .setU(TestContext.<Double>field(cable, "electricalNominalVoltage"));
            mods.eln.Eln.simulator.addElectricalComponent(s);
            supplies.add(s);
        }

        public void build(TestContext ctx) {
            tp = (TeleporterElement) Wp10bCases.placeFacing(ctx, transporter(), ctx.at(1, 1, 1), Direction.XN);
            other = (TeleporterElement) Wp10bCases.placeFacing(ctx, transporter(), ctx.at(9, 1, 1), Direction.XN);
            feed(tp);
            feed(other);
            Coordonate f = floor(other);
            send(ctx, tp, TeleporterElement.setTargetBoothId, o -> {
                o.writeInt(f.x);
                o.writeInt(f.y);
                o.writeInt(f.z);
            });
            ctx.after(20, () -> tp.networkUnserialize(ctx.stream(o -> o.writeByte(TeleporterElement.startId))));
        }

        public void measure(TestContext ctx) {
            byte waiting = TestContext.<Byte>field(tp, "state"), reserved = TestContext.<Byte>field(other, "state");
            ctx.check("teleporter cancel: Start with nobody inside waits", waiting == TeleporterElement.StateStart, String.valueOf(waiting));
            ctx.check("teleporter cancel: the target is reserved meanwhile", reserved == TeleporterElement.StateReserved, String.valueOf(reserved));
            tp.networkUnserialize(ctx.stream(o -> o.writeByte(TeleporterElement.cancelId)));
            byte after = TestContext.<Byte>field(tp, "state");
            ctx.check("teleporter cancel: Cancel puts it back to idle", after == TeleporterElement.StateIdle, String.valueOf(after));
            // the target's next slow ticks see no refresh
            Object proc = TestContext.field(other, "slowProcess");
            for (int k = 0; k < 3; k++) ((mods.eln.sim.IProcess) proc).process(0.05);
            byte freed = TestContext.<Byte>field(other, "state");
            ctx.check("teleporter cancel: the target frees itself", freed == TeleporterElement.StateIdle, String.valueOf(freed));
            for (var s : supplies) mods.eln.Eln.simulator.removeElectricalComponent(s);
        }
    }
}
