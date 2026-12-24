package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.JunctionPart;
import mods.eln.node.voxel.PipePart;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.node.voxel.VoxelPart;
import mods.eln.sim.fluid.Water;
import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * Pipe junctions (routing phase 2; Baughn 2026-11-11, LabAgent's review): a tee has its own fluid node linked to each
 * arm, so each branch is its own run; a sealed riser over it drains through it; it goes when fewer than two arms are
 * left, and its contents with it (Baughn 2026-11-25: as a broken pipe's; given to the last arm, they squeezed its run).
 */
public final class JunctionCases {
    private JunctionCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new RiserDrains());
        cases.add(new GoesWithItsArms());
        cases.add(new EndJoinKeepsRunWater());
        cases.add(new PruneKeepsRunWater());
        for (BurstPipe.How h : BurstPipe.How.values()) cases.add(new BurstPipe(h));
        cases.add(new PastBurst());
        for (WideJunction.Row r : WideJunction.Row.values()) cases.add(new WideJunction(r));
    }

    /** The water in the runs and junctions of the pipes in ns, as the fluid world holds them now (each run's lump once). */
    static double runWater(VoxelNode... ns) {
        java.util.Set<mods.eln.sim.fluid.FluidNode> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        double m = 0;
        for (VoxelNode n : ns)
            for (VoxelPart p : n.parts) {
                mods.eln.sim.fluid.FluidNode f = p instanceof PipePart pp ? pp.fluid : p instanceof JunctionPart j ? j.fluid : null;
                if (f != null && seen.add(f = mods.eln.fluid.FluidWorld.nodeFor(f))) m += f.mWater;
            }
        return m;
    }

    /** A sealed level pipe (x 2..14, 4 px up) in a block, a riser joined to its middle up into the block above (sealed). */
    static VoxelNode tee(TestContext c, BlockPos at) {
        PipeCases.lay(c, at, 0, 2, 4, 8, 14, 4, 8);
        VoxelNode n = c.voxelByEntity(at);
        String err = n.addJoined(new PipePart(0, new int[]{8, 4, 8, 8, 16, 8}), 8, 4, 8);
        if (err != null) throw new IllegalStateException("tee: " + err);
        PipeCases.lay(c, at.above(), 0, 8, 0, 8, 8, 12, 8);
        return n;
    }

    static double water(VoxelNode... ns) {
        double m = 0;
        for (VoxelNode n : ns)
            for (VoxelPart p : n.parts) {
                if (p instanceof PipePart pp && pp.fluid != null) m += pp.fluid.mWater;
                if (p instanceof JunctionPart j && j.fluid != null) m += j.fluid.mWater;
            }
        return m;
    }

    /**
     * The riser half full of water, the level arms and the junction full of air: the water runs down into them while
     * their air goes up the riser (the junction's links carry both ways, as between pipes' ends), and none is lost.
     */
    static final class RiserDrains implements TestCase {
        BlockPos at;
        double before, riserBefore;

        public String id() {
            return "pipe_junction_sealed_riser_drains";
        }

        public int width() {
            return 3;
        }

        public int ticks() {
            return 200;
        }

        public void build(TestContext c) {
            at = c.at(1, 1, 1);
            VoxelNode n = tee(c, at);
            for (VoxelNode v : new VoxelNode[]{n, c.voxelByEntity(at.above())})
                for (VoxelPart p : v.parts)
                    if (p instanceof PipePart pp && pp.points[0] == pp.points[3] && pp.points[2] == pp.points[5])   // (the vertical ones)
                        pp.fluid.fill(0.6 * pp.fluid.volume * Water.RHO_L, Water.P_ATM, 293);
            for (VoxelNode v : new VoxelNode[]{n, c.voxelByEntity(at.above())}) mods.eln.fluid.FluidWorld.changed(v);
            before = water(n, c.voxelByEntity(at.above()));
            riserBefore = before;
        }

        public void measure(TestContext c) {
            VoxelNode n = c.voxelByEntity(at), up = c.voxelByEntity(at.above());
            double low = 0;
            for (VoxelPart p : n.parts) {
                if (p instanceof PipePart pp && pp.points[1] == pp.points[4]) low += pp.fluid.mWater;   // (the level arms)
                if (p instanceof JunctionPart j) low += j.fluid.mWater;
            }
            double after = water(n, up);
            c.line(String.format("junction riser: water %.5f kg before, %.5f after; %.5f in the level arms and junction", before, after, low));
            // (90 %: 99 % with the exchange on its vertical arm's link, 71 % with the counter-flow pair alone)
            c.check("pipe junction: a sealed riser's water runs down into the level arms through it (90 %+)", low > 0.9 * riserBefore,
                String.format("%.5f of %.5f kg", low, riserBefore));
            c.check("pipe junction: no water made or lost", Math.abs(after - before) < 0.01 * before, String.format("%.5f -> %.5f kg", before, after));
        }
    }

    /**
     * Arms taken away one by one: with two left it stays (a node in a straight run), with one it goes and its water
     * with it; the last arm keeps its own.
     */
    static final class GoesWithItsArms implements TestCase {
        BlockPos at;
        boolean stayedAtTwo, goneAtOne;
        double before, after;
        String err;

        public String id() {
            return "pipe_junction_goes_with_its_arms";
        }

        public int width() {
            return 3;
        }

        public int ticks() {
            return 20;
        }

        public void build(TestContext c) {
            at = c.at(1, 1, 1);
            VoxelNode n = tee(c, at);
            JunctionPart j = null;
            for (VoxelPart p : n.parts) if (p instanceof JunctionPart jp) j = jp;
            if (j == null) {
                err = "no junction";
                return;
            }
            j.fluid.fill(0.5 * j.fluid.volume * Water.RHO_L, Water.P_ATM, 293);
            // (the level arms too, so the last one has water of its own to keep)
            for (VoxelPart p : n.parts)
                if (p instanceof PipePart pp && pp.points[1] == pp.points[4]) pp.fluid.fill(0.3 * pp.fluid.volume * Water.RHO_L, Water.P_ATM, 293);
            before = water(n);
            // the riser first (the vertical piece here), then one level arm
            for (int i = 0; i < n.parts.size(); i++)
                if (n.parts.get(i) instanceof PipePart pp && pp.points[0] == pp.points[3] && pp.points[2] == pp.points[5]) {
                    before -= pp.fluid.mWater;
                    n.removePart(i, false);
                    break;
                }
            stayedAtTwo = n.parts.stream().anyMatch(q -> q instanceof JunctionPart);
            for (int i = 0; i < n.parts.size(); i++)
                if (n.parts.get(i) instanceof PipePart pp) {
                    before -= pp.fluid.mWater;
                    n.removePart(i, false);
                    break;
                }
            before -= j.fluid.mWater;
            goneAtOne = n.parts.stream().noneMatch(q -> q instanceof JunctionPart);
            after = water(n);
        }

        public void measure(TestContext c) {
            c.check("pipe junction: built", err == null, "" + err);
            c.check("pipe junction: with two arms left it stays", stayedAtTwo, "");
            c.check("pipe junction: with one left it goes", goneAtOne, "");
            c.check("pipe junction: its water goes with it, the last arm keeps its own", before > 0 && Math.abs(after - before) < 1e-9 + 1e-6 * Math.abs(before),
                String.format("%.6f expected, %.6f there", before, after));
        }
    }

    /**
     * A pipe joined at the end of a run whose lump holds water written since the last step (a fill, as a test or a device
     * makes): the junction takes its share of the run once, and a rebuild neither duplicates that share nor loses the
     * fill (FluidWorld.handBack: the rebuild writes runs' lumps back into their pieces, except a run handed back for
     * editing, as this one is).
     */
    static final class EndJoinKeepsRunWater implements TestCase {
        BlockPos at;
        double before, after, junction;
        boolean endJoin;
        String err;

        public String id() {
            return "pipe_junction_end_join_keeps_run_water";
        }

        public int width() {
            return 3;
        }

        public int ticks() {
            return 5;
        }

        public void build(TestContext c) {
            at = c.at(1, 1, 2);
            PipeCases.lay(c, at.north(), 0, 8, 8, 4, 8, 8, 16);   // (capped at z 4)
            PipeCases.lay(c, at, 0, 8, 8, 0, 8, 8, 8);           // (ends at the block's centre)
            VoxelNode n = c.voxelByEntity(at);
            PipePart end = null;
            for (VoxelPart p : n.parts) if (p instanceof PipePart pp) end = pp;
            var run = mods.eln.fluid.FluidWorld.nodeFor(end.fluid);
            run.fill(0.5 * run.volume * Water.RHO_L, Water.P_ATM, 293);
            before = run.mWater;
            err = n.addJoined(new PipePart(0, new int[]{8, 8, 8, 12, 8, 8}), 8, 8, 8);
            if (err != null) return;
            endJoin = n.parts.contains(end) && n.parts.stream().anyMatch(q -> q instanceof JunctionPart);
            for (VoxelPart p : n.parts) if (p instanceof JunctionPart j) junction = j.fluid.mWater;
            mods.eln.fluid.FluidWorld.changed(n);
            after = runWater(n, c.voxelByEntity(at.north()));
        }

        public void measure(TestContext c) {
            c.line(String.format("end join: %.6f kg in the run before, %.6f after the join and a rebuild (%.6f in the junction)", before, after, junction));
            c.check("pipe junction end join: joined", err == null, "" + err);
            c.check("pipe junction end join: at the run's end (the pipe kept whole, a junction made)", endJoin, "");
            c.check("pipe junction end join: the junction took a share", junction > 0, String.format("%.6f kg", junction));
            c.check("pipe junction end join: no water made or lost across a rebuild", Math.abs(after - before) < 1e-9 * before,
                String.format("%.9f -> %.9f kg", before, after));
        }
    }

    /**
     * A junction left with one arm whose run's lump holds water written since the last step: the junction's water goes
     * with the junction, and the arm's run keeps its fill (the rebuild writes the lump back into its pieces first).
     */
    static final class PruneKeepsRunWater implements TestCase {
        BlockPos at;
        double before, after;
        boolean gone;
        String err;

        public String id() {
            return "pipe_junction_prune_keeps_run_water";
        }

        public int width() {
            return 3;
        }

        public int ticks() {
            return 5;
        }

        public void build(TestContext c) {
            at = c.at(1, 1, 1);
            VoxelNode n = tee(c, at);
            for (int i = 0; i < n.parts.size(); i++)
                if (n.parts.get(i) instanceof PipePart pp && pp.points[0] == pp.points[3] && pp.points[2] == pp.points[5]) {
                    n.removePart(i, false);   // (the riser: two level arms left)
                    break;
                }
            JunctionPart j = null;
            List<PipePart> arms = new java.util.ArrayList<>();
            for (VoxelPart p : n.parts) {
                if (p instanceof JunctionPart jp) j = jp;
                if (p instanceof PipePart pp) arms.add(pp);
            }
            if (j == null || arms.size() != 2) {
                err = "no junction with two arms";
                return;
            }
            j.fluid.fill(0.5 * j.fluid.volume * Water.RHO_L, Water.P_ATM, 293);
            var run = mods.eln.fluid.FluidWorld.nodeFor(arms.get(1).fluid);
            run.fill(0.5 * run.volume * Water.RHO_L, Water.P_ATM, 293);
            before = run.mWater + mods.eln.fluid.FluidWorld.nodeFor(arms.get(0).fluid).mWater;
            double removed = mods.eln.fluid.FluidWorld.nodeFor(arms.get(0).fluid).mWater;
            n.removePart(n.parts.indexOf(arms.get(0)), false);
            before -= removed;
            gone = n.parts.stream().noneMatch(q -> q instanceof JunctionPart);
            after = runWater(n);
        }

        public void measure(TestContext c) {
            c.line(String.format("prune: %.6f kg in the last arm's run before, %.6f after", before, after));
            c.check("pipe junction prune: built", err == null, "" + err);
            c.check("pipe junction prune: with one arm left it goes", gone, "");
            c.check("pipe junction prune: the last arm's run keeps its fill, and gains nothing from the junction", Math.abs(after - before) < 1e-9 * before,
                String.format("%.9f expected, %.9f there", before, after));
        }
    }

    /** What a kit's click from the floor beside it onto run (at the point on it) would do and does: its preview, its note. */
    static String[] kitOnto(TestContext c, BlockPos floor, BlockPos run, net.minecraft.world.phys.Vec3 on) {
        String[] out = new String[2];
        c.inGameMode(c.player(), net.minecraft.world.level.GameType.CREATIVE, () -> {
            var p = c.player();
            var kit = mods.eln.node.voxel.KitSupply.of(mods.eln.node.voxel.PipeKitItem.kitVoxels(0, 16 * 16));
            mods.eln.node.voxel.KitPreview.clearNoteForTests(p.getUUID());
            mods.eln.node.voxel.PipePlacer.forget(p.getUUID());
            boolean started = c.kitClick(p, kit, floor, false);
            out[0] = started ? c.previewAt(p, kit, run, net.minecraft.core.Direction.UP, on) : "not started";
            c.kitClick(p, kit, run, net.minecraft.core.Direction.UP, on, false);
            out[1] = mods.eln.node.voxel.KitPreview.lastNoteForTests(p.getUUID());
            mods.eln.node.voxel.PipePlacer.forget(p.getUUID());
        });
        return out;
    }

    /**
     * A burst pipe is mended by breaking it and laying a new one (Baughn: players should fix burst pipes before reusing
     * them): a pipe joined to it, or a valve cut into it, is refused with that reason; a sensor or a safety valve on it
     * leaves it as it was. Its middle, its end inside the block, its end at a junction, and by a kit, whose preview says
     * what its click does; a kit's route started on it is refused as from its start. Laid anew it takes the join.
     */
    static final class BurstPipe implements TestCase {
        enum How {MIDDLE, END, JUNCTION, KIT, KIT_START, VALVE, SENSOR, SAFETY_VALVE}

        final How how;

        BurstPipe(How how) {
            this.how = how;
        }

        public String id() {
            return "pipe_burst_not_reused_" + how.name().toLowerCase(java.util.Locale.ROOT);
        }

        public int width() {
            return 4;
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext c) {
        }

        static String shape(VoxelNode n) {
            StringBuilder b = new StringBuilder();
            for (VoxelPart p : n.parts)
                b.append(p instanceof PipePart q ? " pipe" + java.util.Arrays.toString(q.points) + (q.burst ? " burst " + q.burstDir : "") : " " + p.kind());
            return b.toString();
        }

        String fit(VoxelNode n) {
            return switch (how) {
                case VALVE -> n.addValve(8, 4, 8);
                case SENSOR -> n.addSensorNearForTests(0.5, 0.25, 0.5, mods.eln.node.voxel.PipeSensorPart.PRESSURE);
                case SAFETY_VALVE -> n.addSafetyValveNear(0.5, 0.25, 0.5);
                default -> n.addJoined(new PipePart(0, new int[]{8, 4, 8, 8, 16, 8}), 8, 4, 8);
            };
        }

        public void measure(TestContext c) {
            BlockPos at = c.at(1, 1, 1);
            int[] pts = how == How.END || how == How.JUNCTION ? new int[]{0, 4, 8, 8, 4, 8} : new int[]{0, 4, 8, 16, 4, 8};
            PipeCases.lay(c, at, 0, pts);
            VoxelNode n = c.voxelByEntity(at);
            if (how == How.JUNCTION) {
                String err = n.addJoined(new PipePart(0, new int[]{8, 4, 8, 16, 4, 8}), 8, 4, 8);
                c.check(id() + ": the junction laid", err == null, "" + err);
            }
            PipePart old = null;
            for (VoxelPart p : n.parts) if (p instanceof PipePart q && java.util.Arrays.equals(q.points, pts)) old = q;
            old.burst = true;   // (as VoxelNode.afterFluidStep bursts it)
            old.burstDir = 1;
            mods.eln.fluid.FluidWorld.changed(n);
            String before = shape(n);
            boolean refused = how != How.SENSOR && how != How.SAFETY_VALVE;
            if (how == How.KIT) {
                String[] said = kitOnto(c, c.at(3, 0, 2), at, net.minecraft.world.phys.Vec3.atLowerCornerOf(at).add(0.5, 5 / 16.0 + 0.001, 0.5));
                String want = "Can't join there: the pipe is burst; break it and lay a new one";
                c.check(id() + ": the preview says why", want.equals(said[0]), "" + said[0]);
                c.check(id() + ": the click says the same", said[1] != null && said[1].startsWith(want), "" + said[1]);
            } else if (how == How.KIT_START) {
                String want = "Can't join at the start: the pipe is burst; break it and lay a new one";
                c.inGameMode(c.player(), net.minecraft.world.level.GameType.CREATIVE, () -> {
                    var p = c.player();
                    var kit = mods.eln.node.voxel.KitSupply.of(mods.eln.node.voxel.PipeKitItem.kitVoxels(0, 16 * 16));
                    mods.eln.node.voxel.PipePlacer.forget(p.getUUID());
                    c.kitClick(p, kit, at, net.minecraft.core.Direction.UP, net.minecraft.world.phys.Vec3.atLowerCornerOf(at).add(0.5, 5 / 16.0 + 0.001, 0.5), false);
                    c.check(id() + ": a route starts on it", mods.eln.node.voxel.PipePlacer.active(p.getUUID()), "");
                    BlockPos floor = c.at(3, 0, 2);
                    String said = c.previewAt(p, kit, floor, net.minecraft.core.Direction.UP, net.minecraft.world.phys.Vec3.atLowerCornerOf(floor).add(0.5, 1, 0.5));
                    c.check(id() + ": aimed on, the preview says it is the start", want.equals(said), "" + said);
                    mods.eln.node.voxel.KitPreview.clearNoteForTests(p.getUUID());
                    c.kitClick(p, kit, floor, false);
                    String note = mods.eln.node.voxel.KitPreview.lastNoteForTests(p.getUUID());
                    c.check(id() + ": the click says the same", note != null && note.startsWith(want), "" + note);
                    mods.eln.node.voxel.PipePlacer.forget(p.getUUID());
                });
            } else {
                String err = fit(n);
                c.check(id() + ": " + (refused ? "refused, with what to do" : "fitted"), refused ? "the pipe is burst; break it and lay a new one".equals(err) : err == null, "" + err);
            }
            if (refused) c.check(id() + ": the block is as it was", shape(n).equals(before), before + " ->" + shape(n));
            else c.check(id() + ": the pipe is burst as it was, its jet too", n.parts.contains(old) && old.burst && old.burstDir == 1 && n.fluidVents().stream().anyMatch(v -> v.node == old(n)), shape(n));
            if (!refused) return;
            n.removePart(n.parts.indexOf(old), false);
            if (n.parts.isEmpty()) n.removeEmptyBlock();
            String laid = null;
            if (how == How.JUNCTION) laid = n.addJoined(new PipePart(0, pts), 8, 4, 8);   // (its other arm was left)
            else PipeCases.lay(c, at, 0, pts);
            String err = laid != null ? laid : how == How.KIT || how == How.KIT_START ? c.voxelByEntity(at).addJoined(new PipePart(0, new int[]{8, 4, 8, 8, 16, 8}), 8, 4, 8) : fit(c.voxelByEntity(at));
            c.check(id() + ": broken and laid anew, it takes it", err == null, "" + err);
        }

        static mods.eln.sim.fluid.FluidNode old(VoxelNode n) {
            for (VoxelPart p : n.parts) if (p instanceof PipePart q && q.burst) return q.fluid;
            return null;
        }
    }

    /**
     * A route from a whole pipe towards the burst piece it runs on into in the next block: it leaves the whole one before
     * it, not inside the burst one (JoinRun), where it would be refused; the burst stays as it was.
     */
    static final class PastBurst implements TestCase {
        public String id() {
            return "pipe_route_past_burst";
        }

        public int width() {
            return 4;
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext c) {
        }

        public void measure(TestContext c) {
            BlockPos a = c.at(0, 1, 1), b = c.at(1, 1, 1), floor = c.at(3, 0, 1);
            PipeCases.lay(c, a, 0, 2, 4, 8, 16, 4, 8);
            PipeCases.lay(c, b, 0, 0, 4, 8, 2, 4, 8);
            PipePart burst = (PipePart) c.voxelByEntity(b).parts.get(0);
            burst.burst = true;
            burst.burstDir = 1;
            mods.eln.fluid.FluidWorld.changed(c.voxelByEntity(b));
            var p = c.player();
            c.inGameMode(p, net.minecraft.world.level.GameType.CREATIVE, () -> {
                var kit = mods.eln.node.voxel.KitSupply.of(mods.eln.node.voxel.PipeKitItem.kitVoxels(0, 16 * 16));
                mods.eln.node.voxel.KitPreview.clearNoteForTests(p.getUUID());
                mods.eln.node.voxel.PipePlacer.forget(p.getUUID());
                c.kitClick(p, kit, a, net.minecraft.core.Direction.UP, net.minecraft.world.phys.Vec3.atLowerCornerOf(a).add(12 / 16.0, 5 / 16.0 + 0.001, 0.5), false);
                c.kitClick(p, kit, floor, false);
                c.kitClick(p, kit, floor, false);
                mods.eln.node.voxel.PipePlacer.forget(p.getUUID());
            });
            String note = mods.eln.node.voxel.KitPreview.lastNoteForTests(p.getUUID());
            VoxelNode va = c.voxelByEntity(a), vb = c.voxelByEntity(b);
            c.check(id() + ": laid", note == null && c.voxelByEntity(floor.above()) != null, "" + note);
            c.check(id() + ": it left the whole pipe", va.parts.stream().anyMatch(q -> q instanceof JunctionPart), BurstPipe.shape(va));
            c.check(id() + ": the burst piece is as it was", vb.parts.contains(burst) && burst.burst && vb.parts.stream().noneMatch(q -> q instanceof JunctionPart), BurstPipe.shape(vb));
        }
    }

    /**
     * A thin pipe joined onto a wide one gets a junction of the wide one's size (PipeSpec.junctionOf): the room tested is
     * that junction's. An iron pipe joined onto an XL one with another iron pipe right beside it is refused, where its
     * junction would lie into that pipe; with nothing there it is laid, clear of all but the pipes it joins. By a kit the
     * preview says what its click does.
     */
    static final class WideJunction implements TestCase {
        enum Row {BESIDE, CLEAR, KIT_BESIDE}

        final Row row;

        WideJunction(Row row) {
            this.row = row;
        }

        public String id() {
            return "pipe_wide_junction_" + row.name().toLowerCase(java.util.Locale.ROOT);
        }

        public int width() {
            return 4;
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext c) {
        }

        public void measure(TestContext c) {
            BlockPos at = c.at(1, 1, 1);
            PipeCases.lay(c, at, mods.eln.node.voxel.PipeSpec.LARGE_ALLOY, 0, 8, 8, 16, 8, 8);
            if (row != Row.CLEAR) PipeCases.lay(c, at, 0, 0, 8, 4, 16, 8, 4);   // (2 wide, touching the 6 wide one)
            VoxelNode n = c.voxelByEntity(at);
            int before = n.parts.size();
            String err;
            if (row == Row.KIT_BESIDE) {
                String[] said = kitOnto(c, c.at(3, 0, 2), at, net.minecraft.world.phys.Vec3.atLowerCornerOf(at).add(0.5, 11 / 16.0 + 0.001, 0.5));
                String want = "Can't join there: " + "something is in the way";
                c.check(id() + ": the preview refuses it", want.equals(said[0]), "" + said[0]);
                err = said[1];
                c.check(id() + ": the click says the same", err != null && err.startsWith(want), "" + err);
            } else err = n.addJoined(new PipePart(0, new int[]{8, 8, 8, 8, 16, 8}), 8, 8, 8);
            JunctionPart j = null;
            int over = 0;
            for (VoxelPart p : n.parts) if (p instanceof JunctionPart q) j = q;
            if (j != null)
                for (VoxelPart p : n.parts)
                    if (p instanceof PipePart q && !q.passes(j.x, j.y, j.z))
                        for (int[] a : q.boxes()) for (int[] b : j.boxes()) if (VoxelNode.overlaps(a, b)) over++;
            c.check(id() + ": no junction lies into another pipe", over == 0, over + " overlapping, " + n.parts.size() + " parts, " + err);
            if (row == Row.CLEAR) c.check(id() + ": laid, its junction as wide as the wide pipe", err == null && j != null && j.spec.size() == mods.eln.node.voxel.PipeSpec.XL,
                err + ", " + (j == null ? null : j.spec));
            else c.check(id() + ": refused, nothing laid", err != null && n.parts.size() == before, err + ", " + before + " -> " + n.parts.size() + " parts");
        }
    }
}
