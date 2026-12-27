package mods.eln.gametest.cases;

import mods.eln.Eln;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.misc.Direction;
import mods.eln.node.voxel.CableLinks;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.CablePlacer;
import mods.eln.node.voxel.CableRouter;
import mods.eln.node.voxel.VoxelNode;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * Stored cable links (routing phase 3a): what the editors write. A laid run carries the layer's own joints between its
 * pieces; a device put in line on it re-points them to the cut's pieces; a piece broken leaves no joint pointing at it.
 * (The harness's links check compares every test's joints with its live network.)
 */
public final class LinksCases {
    private LinksCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new LaidCutBroken());
        cases.add(new TrimBurnRepair());
        cases.add(new FrozenBoundary());
        for (String row : EditWrites.ROWS) cases.add(new EditWrites(row));
        for (String row : EdgeHeight.ROWS) cases.add(new EdgeHeight(row));
        for (String row : LayScope.ROWS) cases.add(new LayScope(row));
        for (String row : ClimbNearEnds.ROWS) cases.add(new ClimbNearEnds(row));
        cases.add(new FrozenBlockSaves());
        cases.add(new FrozenContact());
        cases.add(new FrozenMigrates());
        for (String row : ApiMachine.ROWS) cases.add(new ApiMachine(row));
        for (String row : DeferredScope.ROWS) cases.add(new DeferredScope(row));
        for (String row : CutScope.ROWS) cases.add(new CutScope(row));
        for (String row : EditJoins.ROWS) cases.add(new EditJoins(row));
        for (String row : BesideBurnt.ROWS) cases.add(new BesideBurnt(row));
        for (String row : Adopted.ROWS) cases.add(new Adopted(row));
        cases.add(new ApiCircuit(true));
        cases.add(new ApiCircuit(false));
        for (String what : new String[]{"machine", "device"})
            for (String how : RemovalForgets.PATHS) if (!(what.equals("device") && how.equals("burnout"))) cases.add(new RemovalForgets(what, how));
    }

    /**
     * Links freeze (todo #681): a block whose joints have been authoritative ("lf") saves none of the joints a rule finds
     * by itself under the rules (the switch off, or an older version): a floor cable in two pieces whose joints are lost
     * (as a contact no edit wrote), reconnected under the rules, is one conductor again, but its save holds no joint
     * between them, so switching back to frozen joints doesn't keep a link nobody laid.
     */
    static final class FrozenBlockSaves implements TestCase {
        String err = "", saved = "";
        boolean lf, oneConductor;

        public String id() {
            return "links_frozen_block_saves_no_rule_joints";
        }

        public void build(TestContext c) {
            BlockPos p = c.at(1, 1, 1);
            try {
                CableCases.voxel(c, p, List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{0, 0, 8, 8, 0, 8}),
                    new CablePart(CableCases.LV, CableCases.DOWN, new int[]{8, 0, 8, 16, 0, 8})));
                VoxelNode v = c.voxelByEntity(p);
                boolean was = VoxelNode.linksFrozen;
                try {
                    VoxelNode.linksFrozen = true;
                    v.reconnect();
                } finally {
                    VoxelNode.linksFrozen = was;
                }
                v.clearJointsForTests();
                try {
                    VoxelNode.linksFrozen = false;
                    v.reconnect();   // (the rules: the two pieces touch, so they join; but no edit wrote that)
                } finally {
                    VoxelNode.linksFrozen = was;
                }
                var a = v.cableAt(2, 0, 8);
                var b = v.cableAt(14, 0, 8);
                oneConductor = a != null && b != null && a[0] == b[0];
                net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
                v.writeToNBT(t);
                lf = t.getIntOr("lf", 0) == 1;
                for (String k : t.keySet())
                    if (t.get(k) instanceof net.minecraft.nbt.CompoundTag part && part.contains("j")) saved += k + " " + part.get("j") + "; ";
            } catch (RuntimeException e) {
                err = String.valueOf(e);
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            c.check(id() + ": the block is marked frozen (lf)", lf, "");
            c.check(id() + ": under the rules its two pieces are one conductor", oneConductor, "");
            c.check(id() + ": its save holds no joint the rules found by themselves", saved.isEmpty(), saved);
        }
    }

    /**
     * Links freeze: contact no edit wrote links nothing when frozen. A floor cable in two pieces whose joints are lost
     * (contact nobody laid): frozen, two conductors, and the contact is reported; under the rules, one.
     */
    static final class FrozenContact implements TestCase {
        String err = "";
        boolean frozenTwo, rulesOne;

        public String id() {
            return "links_frozen_contact_no_link";
        }

        public void build(TestContext c) {
            BlockPos p = c.at(1, 1, 1);
            boolean was = VoxelNode.linksFrozen;
            try {
                CableCases.voxel(c, p, List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{0, 0, 8, 8, 0, 8}),
                    new CablePart(CableCases.LV, CableCases.DOWN, new int[]{8, 0, 8, 16, 0, 8})));
                VoxelNode v = c.voxelByEntity(p);
                v.clearJointsForTests();
                VoxelNode.linksFrozen = true;
                v.reconnect();
                frozenTwo = v.cableAt(2, 0, 8)[0] != v.cableAt(14, 0, 8)[0];
                VoxelNode.linksFrozen = false;
                v.reconnect();
                rulesOne = v.cableAt(2, 0, 8)[0] == v.cableAt(14, 0, 8)[0];
                VoxelNode.linksFrozen = true;
                v.reconnect();
            } catch (RuntimeException e) {
                err = String.valueOf(e);
            } finally {
                VoxelNode.linksFrozen = was;
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            c.check(id() + ": frozen, the pieces with no joint are two conductors", frozenTwo, "");
            c.check(id() + ": under the rules, one", rulesOne, "");
        }
    }

    /**
     * Links freeze: a block saved before stored links (no "lk", no joints), loaded frozen, connects once under the rules
     * and keeps what they find: a floor cable ending at a machine (x 2) and at a device hosted in the next block (x 0).
     * Its links are then what the rules give, and it is marked frozen.
     */
    static final class FrozenMigrates implements TestCase {
        String err = "", diff = "";
        boolean same, lf;
        int joints;

        public String id() {
            return "links_frozen_migrates_unrecorded_block";
        }

        public int width() {
            return 6;
        }

        public void build(TestContext c) {
            BlockPos cable = c.at(1, 1, 1);
            boolean was = VoxelNode.linksFrozen;
            try {
                VoxelNode.linksFrozen = true;
                CableCases.voxel(c, cable, CablePart.arms(CablePart.tierOf("Signal Cable"), CableCases.DOWN, CableCases.WEST, CableCases.EAST));
                Wp10bCases.placeFacing(c, Ids.transparent("48V Electric Heater"), c.at(2, 1, 1), Direction.XN);
                CableCases.host(c, Wp9cCases.SIGNAL_TRIMMER, c.at(0, 1, 1), Direction.YN);
                mods.eln.gametest.Reload.node(c.level(), cable, t -> {
                    t.remove("lk");
                    t.remove("lf");
                    for (String k : t.keySet()) if (t.get(k) instanceof net.minecraft.nbt.CompoundTag part) part.remove("j");
                    return t;
                });
                VoxelNode v = c.voxelByEntity(cable);
                for (var part : v.parts) if (part instanceof CablePart cp) joints += cp.joints.size();
                List<VoxelNode> scope = new ArrayList<>();
                for (int x = 0; x < 2; x++) scope.add(c.voxelByEntity(c.at(x, 1, 1)));
                var frozen = mods.eln.gametest.LinksDiff.canonical(scope);
                var rules = mods.eln.gametest.LinksDiff.connectedFrozen(scope, false);
                mods.eln.gametest.LinksDiff.connectedFrozen(scope, true);
                same = frozen.equals(rules);
                diff = mods.eln.gametest.LinksDiff.difference(rules, frozen, 6);
                net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
                v.writeToNBT(t);
                lf = t.getIntOr("lf", 0) == 1 && t.getBooleanOr("lk", false);
            } catch (RuntimeException | ReflectiveOperationException e) {
                err = String.valueOf(e);
            } finally {
                VoxelNode.linksFrozen = was;
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            c.check(id() + ": loaded without joints, it recorded them (the machine's edge, the device's)", joints >= 2, joints + " joints");
            c.check(id() + ": its links are the rules'", same, diff);
            c.check(id() + ": it is marked as connected under stored links and frozen", lf, "");
        }
    }

    /**
     * Links freeze, frozen: a Machine API machine (the test fixture, its back a power face) placed beside a voxel floor
     * cable's end is linked to it (hosted for the first time: placed); its block entity unloaded with its chunk and loaded
     * again, the cable keeps its joint meanwhile and links again (nothing placed); broken, the joint goes.
     */
    static final class ApiMachine implements TestCase {
        static final String[] ROWS = {"placed_beside", "chunk_reload", "broken", "turned_toward", "swapped", "unmarked_reload"};
        final String row;
        String err = "", jointsPlaced = "", jointsBetween = "", jointsAfter = "";
        boolean linkedPlaced, linkedAfter, linkedUnhosted;
        BlockPos pos;
        net.minecraft.nbt.CompoundTag saved;
        net.minecraft.world.level.block.entity.BlockEntity fresh;

        ApiMachine(String row) {
            this.row = row;
        }

        public String id() {
            return "links_api_machine_" + row;
        }

        public int width() {
            return 6;
        }

        public int ticks() {
            return 20;
        }

        static String neighbourJoints(VoxelNode v) {
            StringBuilder b = new StringBuilder();
            if (v == null) return "";
            for (var p : v.parts)
                if (p instanceof CablePart c)
                    for (int[] j : c.joints) if (CableLinks.kind(j) == CableLinks.TERM_NEIGHBOUR) b.append(CableLinks.describe(j)).append("; ");
            return b.toString();
        }

        public void build(TestContext c) {
            BlockPos cable = c.at(2, 1, 1);
            boolean was = VoxelNode.linksFrozen;
            VoxelNode.linksFrozen = true;
            try {
                CableCases.voxel(c, cable, CablePart.arms(CableCases.LV, CableCases.DOWN, CableCases.WEST, CableCases.EAST));
                pos = HostedMachineCases.machine(c, 3, row.equals("turned_toward") ? net.minecraft.core.Direction.NORTH : net.minecraft.core.Direction.EAST);
                if (row.equals("chunk_reload")) {   // (and a second pair, z 2: the cable's west half only, not at the machine yet)
                    CableCases.voxel(c, c.at(2, 1, 2), List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{0, 0, 8, 8, 0, 8})));
                    c.level().setBlock(c.at(3, 1, 2), mods.eln.apitest.ApiTestMachines.BLOCK.get().defaultBlockState().setValue(
                        net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING, net.minecraft.core.Direction.EAST), 3);
                }
            } catch (RuntimeException e) {
                err = String.valueOf(e);
                VoxelNode.linksFrozen = was;
                return;
            }
            c.after(3, () -> {
                VoxelNode.linksFrozen = true;
                VoxelNode v = c.voxelByEntity(cable);
                jointsPlaced = neighbourJoints(v);
                linkedPlaced = HostedMachineCases.linked(v, c.nodeAt(pos));
                var e = HostedMachineCases.entity(c, pos);
                if (e != null) saved = e.saveWithFullMetadata(c.level().registryAccess());
                if (row.equals("placed_beside")) {   // (then replaced by a chest, another block entity, not a machine: the joints go)
                    c.level().setBlock(pos, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState(), 3);
                    mods.eln.api.impl.HostedMachines.INSTANCE.retireGone();
                    return;
                }
                if (row.equals("turned_toward")) {   // (its back, the power face, turned to the cable: a turn is an edit)
                    c.level().setBlock(pos, c.level().getBlockState(pos).setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING,
                        net.minecraft.core.Direction.EAST), 3);
                    return;
                }
                if (row.equals("swapped")) {   // (its block entity swapped in place with its data, in a loaded chunk)
                    c.level().removeBlockEntity(pos);
                    fresh = net.minecraft.world.level.block.entity.BlockEntity.loadStatic(pos, c.level().getBlockState(pos), saved, c.level().registryAccess());
                    c.level().setBlockEntity(fresh);
                    mods.eln.api.impl.HostedMachines.INSTANCE.retireGone();
                    jointsBetween = neighbourJoints(c.voxelByEntity(cable));
                    return;
                }
                if (row.equals("chunk_reload")) {   // (the second machine unloaded, back but not hosted yet, the cable laid on to it)
                    BlockPos p2 = c.at(3, 1, 2);
                    var e2 = HostedMachineCases.entity(c, p2);
                    if (e2 != null) {
                        var saved2 = e2.saveWithFullMetadata(c.level().registryAccess());
                        mods.eln.api.impl.HostFaces.testUnloading = true;
                        try {
                            c.level().removeBlockEntity(p2);
                            mods.eln.api.impl.HostedMachines.INSTANCE.retireGone();
                        } finally {
                            mods.eln.api.impl.HostFaces.testUnloading = false;
                        }
                        c.level().setBlockEntity(net.minecraft.world.level.block.entity.BlockEntity.loadStatic(p2, c.level().getBlockState(p2), saved2, c.level().registryAccess()));
                        CableCases.voxel(c, c.at(2, 1, 2), List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{8, 0, 8, 16, 0, 8})));
                    }
                }
                boolean broken = row.equals("broken");
                mods.eln.api.impl.HostFaces.testUnloading = !broken;
                try {
                    if (broken) c.level().setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                    else c.level().removeBlockEntity(pos);
                    mods.eln.api.impl.HostedMachines.INSTANCE.retireGone();
                } finally {
                    mods.eln.api.impl.HostFaces.testUnloading = false;
                }
                jointsBetween = neighbourJoints(c.voxelByEntity(cable));
                if (row.equals("unmarked_reload")) {   // (saved before the freeze: no hostedAt; the cable never recorded it)
                    c.voxelByEntity(cable).clearJointsForTests();
                    var att = saved.getCompoundOrEmpty("neoforge:attachments").getCompoundOrEmpty("eln:machine");
                    att.remove("hostedAt");
                }
            });
            c.after(5, () -> {
                if (row.equals("broken") && saved != null)   // (then put back where it was, with its data: a contraption, Carry On)
                    c.level().setBlock(pos, mods.eln.apitest.ApiTestMachines.BLOCK.get().defaultBlockState().setValue(
                        net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING, net.minecraft.core.Direction.EAST), 3);
                if (!(row.equals("chunk_reload") || row.equals("unmarked_reload") || row.equals("broken")) || saved == null) return;
                fresh = net.minecraft.world.level.block.entity.BlockEntity.loadStatic(pos, c.level().getBlockState(pos), saved, c.level().registryAccess());
                c.level().setBlockEntity(fresh);
                mods.eln.api.ElnApi.machines().of(fresh);
            });
            c.after(8, () -> {
                VoxelNode v = c.voxelByEntity(cable);
                jointsAfter = neighbourJoints(v);
                linkedAfter = HostedMachineCases.linked(v, c.nodeAt(pos));
                if (row.equals("chunk_reload")) linkedUnhosted = HostedMachineCases.linked(c.voxelByEntity(c.at(2, 1, 2)), c.nodeAt(c.at(3, 1, 2)));
                VoxelNode.linksFrozen = was;
            });
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            if (row.equals("turned_toward")) {
                c.check(id() + ": placed facing away, not linked", !linkedPlaced, jointsPlaced);
                c.check(id() + ": turned with its power face to the cable, linked through a joint the turn wrote", linkedAfter && !jointsAfter.isEmpty(), jointsAfter);
                return;
            }
            c.check(id() + ": placed beside the cable's end, it is linked through a joint the placing wrote", linkedPlaced && !jointsPlaced.isEmpty(), jointsPlaced);
            switch (row) {
                case "chunk_reload" -> {
                    c.check(id() + ": unloaded, the cable keeps its joint", jointsBetween.equals(jointsPlaced), jointsBetween);
                    c.check(id() + ": loaded again, linked again by the kept joint", linkedAfter && jointsAfter.equals(jointsPlaced), jointsAfter);
                    c.check(id() + ": a cable laid on to a machine not hosted yet links once it is hosted (the edit waited)", linkedUnhosted, "");
                }
                case "broken" -> {
                    c.check(id() + ": broken, the cable's joint to it goes", jointsBetween.isEmpty(), jointsBetween);
                    c.check(id() + ": put back with its data, it counts as placed and links again", linkedAfter && !jointsAfter.isEmpty(), jointsAfter);
                }
                case "swapped" -> c.check(id() + ": swapped in place with its data, the joint stays and it is linked", jointsBetween.equals(jointsPlaced) && linkedAfter, jointsBetween + " | " + jointsAfter);
                case "placed_beside" -> c.check(id() + ": replaced by a chest, the cable's joint to it goes", jointsAfter.isEmpty(), jointsAfter);
                case "unmarked_reload" -> c.check(id() + ": loaded without a hosted mark (saved before the freeze), it counts as placed and links", linkedAfter && !jointsAfter.isEmpty(), jointsAfter);
                default -> {
                }
            }
        }
    }

    /**
     * Links freeze, frozen: a low-level circuit hosted at a barrel beside a voxel floor cable's end (its back face) links
     * to it, as the block is hosted there for the first time (placed; eln:hosted marks it). Rows: placed; rehosted (the
     * barrel unloaded with its chunk and loaded again, its circuit hosted anew: back, not placed, linked by the kept joint).
     */
    static final class ApiCircuit implements TestCase {
        final boolean rehosted;
        String err = "", jointsBetween = "";
        boolean linked, linkedAgain;
        BlockPos at;
        net.minecraft.nbt.CompoundTag saved;
        net.minecraft.world.level.block.entity.BlockEntity fresh;

        ApiCircuit(boolean rehosted) {
            this.rehosted = rehosted;
        }

        public String id() {
            return "links_api_circuit_" + (rehosted ? "rehosted" : "placed");
        }

        public int width() {
            return 6;
        }

        public int ticks() {
            return 14;
        }

        static mods.eln.api.lowlevel.HostedNode host(net.minecraft.world.level.block.entity.BlockEntity be) {
            var circuit = mods.eln.api.lowlevel.Circuit.create("links test");
            var line = circuit.load("line");
            circuit.resistorToGround("heater", line, 10);
            return circuit.hostAt(be, new mods.eln.api.lowlevel.FaceConnection(mods.eln.api.RelativeFace.BACK, line));
        }

        public void build(TestContext c) {
            BlockPos cable = c.at(2, 1, 1);
            at = c.at(3, 1, 1);
            boolean was = VoxelNode.linksFrozen;
            VoxelNode.linksFrozen = true;
            try {
                CableCases.voxel(c, cable, CablePart.arms(CableCases.LV, CableCases.DOWN, CableCases.WEST, CableCases.EAST));
                host(LowLevelCases.barrel(c, 3, net.minecraft.core.Direction.EAST));
            } catch (RuntimeException e) {
                err = String.valueOf(e);
            }
            c.after(4, () -> {
                linked = HostedMachineCases.linked(c.voxelByEntity(cable), c.nodeAt(at));
                if (!rehosted) return;
                saved = c.level().getBlockEntity(at).saveWithFullMetadata(c.level().registryAccess());
                mods.eln.api.impl.HostFaces.testUnloading = true;
                try {
                    c.level().removeBlockEntity(at);
                    mods.eln.api.impl.lowlevel.CircuitHosts.INSTANCE.retireGone();
                } finally {
                    mods.eln.api.impl.HostFaces.testUnloading = false;
                }
                jointsBetween = ApiMachine.neighbourJoints(c.voxelByEntity(cable));
                fresh = net.minecraft.world.level.block.entity.BlockEntity.loadStatic(at, c.level().getBlockState(at), saved, c.level().registryAccess());
                c.level().setBlockEntity(fresh);
                host(fresh);
            });
            c.after(9, () -> {
                linkedAgain = HostedMachineCases.linked(c.voxelByEntity(cable), c.nodeAt(at));
                VoxelNode.linksFrozen = was;
            });
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            c.check(id() + ": hosted for the first time beside the cable, it is linked", linked, "");
            if (rehosted) {
                c.check(id() + ": unloaded, the cable keeps its joint", !jointsBetween.isEmpty(), "");
                c.check(id() + ": hosted again, linked again", linkedAgain, "");
            }
        }
    }

    /**
     * Links freeze, frozen: an edit beside a block out of the simulation (Stasis) is recorded when that block joins, and
     * only what the edit made. Every row saves and loads the edited block while the other is out. Rows: a floor cable
     * laid ending against one in a frozen block (x 2), then thawed: linked; a machine (x 2) placed while it is frozen,
     * then thawed: linked to the cable ending at it; a new block (no lk, x 1) and an old one (lk, x 2), both frozen,
     * thawed new first or old first: linked either way; two cables meeting across the face with no joint (contact no
     * edit made), an unrelated cable laid elsewhere in x 1 while x 2 is frozen, thawed: still no link.
     */
    static final class DeferredScope implements TestCase {
        static final String[] ROWS = {"lay_beside_frozen", "machine_placed_frozen", "thaw_new_first", "thaw_old_first", "unrelated_edit_no_link"};
        final String row;
        String err = "";
        boolean linkedFrozen = true, linked;

        DeferredScope(String row) {
            this.row = row;
        }

        public String id() {
            return "links_deferred_scope_" + row;
        }

        public int width() {
            return 6;
        }

        public void build(TestContext c) {
            BlockPos a = c.at(1, 1, 1), b = c.at(2, 1, 1);
            boolean was = VoxelNode.linksFrozen;
            var veto = mods.eln.node.NodeBase.simulationVeto;
            VoxelNode.linksFrozen = true;
            try {
                List<CablePart> run = CablePart.arms(CableCases.LV, CableCases.DOWN, CableCases.WEST, CableCases.EAST);
                switch (row) {
                    case "machine_placed_frozen" -> {
                        CableCases.voxel(c, a, run);
                        // (a Machine API machine, its back a power face toward the cable, hosted while frozen)
                        mods.eln.node.NodeBase.simulationVeto = n -> n.coordonate.pos().equals(b);
                        HostedMachineCases.machine(c, 2, net.minecraft.core.Direction.EAST);
                        mods.eln.api.ElnApi.machines().of(HostedMachineCases.entity(c, b));   // (hosted at once)
                        c.reload(a);
                        linkedFrozen = HostedMachineCases.linked(c.voxelByEntity(a), c.nodeAt(b));
                        mods.eln.node.NodeBase.simulationVeto = veto;
                        c.nodeAt(b).connect();   // (the thaw)
                    }
                    case "lay_beside_frozen", "unrelated_edit_no_link" -> {
                        CableCases.voxel(c, b, CablePart.arms(CableCases.LV, CableCases.DOWN, CableCases.WEST, CableCases.EAST));
                        if (row.equals("unrelated_edit_no_link")) {   // (the two cables meet, but no edit joined them)
                            CableCases.voxel(c, a, run);
                            c.voxelByEntity(a).clearJointsForTests();
                            c.voxelByEntity(b).clearJointsForTests();
                            c.voxelByEntity(a).reconnect();
                            c.voxelByEntity(b).reconnect();
                        }
                        VoxelNode vb = c.voxelByEntity(b);
                        mods.eln.node.NodeBase.simulationVeto = n -> n == vb;
                        vb.reconnect();
                        if (row.equals("lay_beside_frozen")) CableCases.voxel(c, a, run);
                        else CableCases.voxel(c, a, List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{0, 0, 2, 6, 0, 2})));
                        c.reload(a);
                        linkedFrozen = HostedMachineCases.linked(c.voxelByEntity(a), vb);
                        mods.eln.node.NodeBase.simulationVeto = veto;
                        vb.connect();
                    }
                    default -> {   // (b old, with lk; a new, never connected: both frozen, then thawed in turn)
                        CableCases.voxel(c, b, CablePart.arms(CableCases.LV, CableCases.DOWN, CableCases.WEST, CableCases.EAST));
                        mods.eln.node.NodeBase.simulationVeto = n -> n.coordonate.pos().equals(a) || n.coordonate.pos().equals(b);
                        c.voxelByEntity(b).reconnect();
                        CableCases.voxel(c, a, run);
                        c.reload(a);
                        VoxelNode va = c.voxelByEntity(a), vb = c.voxelByEntity(b);
                        linkedFrozen = va.isAdded() || vb.isAdded();
                        mods.eln.node.NodeBase.simulationVeto = veto;
                        if (row.equals("thaw_new_first")) {
                            mods.eln.node.NodeBase.simulationVeto = n -> n == vb;
                            va.connect();
                            mods.eln.node.NodeBase.simulationVeto = veto;
                            vb.connect();
                        } else {
                            mods.eln.node.NodeBase.simulationVeto = n -> n == va;
                            vb.connect();
                            mods.eln.node.NodeBase.simulationVeto = veto;
                            va.connect();
                        }
                    }
                }
                linked = HostedMachineCases.linked(c.voxelByEntity(a), c.nodeAt(b));
            } catch (RuntimeException e) {
                err = String.valueOf(e);
            } finally {
                mods.eln.node.NodeBase.simulationVeto = veto;
                VoxelNode.linksFrozen = was;
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            c.check(id() + ": while out of the simulation, no link", !linkedFrozen, "");
            if (row.equals("unrelated_edit_no_link")) c.check(id() + ": thawed, still no link: the edit didn't touch that contact", !linked, "");
            else c.check(id() + ": thawed, linked by the recorded edit", linked, "");
        }
    }

    /**
     * A device put in line on a cable (which cuts it) links the cable to that device and to nothing else new: what its
     * pieces touch, unjoined, stays unjoined. Rows: a VHV cable (x 1) whose end lies against the side of another beside the face; that with the
     * cut made, saved and loaded while its own block, or the one beside, is out of the simulation, then thawed; the two
     * joined there by an edit: still joined; laid against it in stopped land and cut before the thaw records it: joined, as
     * uncut; an LV cable meeting another end to end across the face, unjoined; an LV cable ending at a Voltage Probe's pin
     * in the next block, unjoined, and one joined to it: still joined. More rows (Scenes): "own_route", a route that ends
     * against its own first leg across the face, cut there in running time, laid and cut while its blocks are out of the
     * simulation, or laid while the first leg's is out: not joined to it; "touch", two cables side by side overlapping
     * across the face, joined by a touch, a relay put on the one and then on the other (before the thaw): still joined; one of them burnt
     * while the other is cut, then repaired: still joined; "doubles_back", a cable that goes on into one that comes back
     * against its other half: the relay between isn't bypassed; "hairpin", a route that turns back in the
     * next block and ends where it began: its two legs before and after the hairpin aren't joined; "own_route_relaid", the
     * first leg broken and another cable laid in its place, in stopped land: that one is joined.
     */
    static final class CutScope implements TestCase {
        static final String[] ROWS = {"beside_no_link", "beside_frozen_no_link", "beside_frozen_there_no_link", "beside_joined", "beside_laid_frozen",
            "end_to_end_no_link", "at_pin_no_link", "at_pin_joined",
            "own_route_no_link", "own_route_frozen_no_link", "own_route_frozen_there_no_link", "own_route_laid_frozen_no_link",
            "touch_two_cuts", "touch_two_cuts_frozen", "touch_two_cuts_frozen_there", "touch_burnt", "doubles_back", "hairpin_no_link", "own_route_relaid_frozen"};
        final String row;
        String err = "", joints = "";
        boolean before, after, relay;
        int pieces;

        CutScope(String row) {
            this.row = row;
        }

        public String id() {
            return "links_cut_" + row;
        }

        public int width() {
            return row.startsWith("own_route") ? 9 : 6;
        }

        public int height() {
            return row.startsWith("own_route") ? 7 : TestCase.super.height();
        }

        public int depth() {
            return row.startsWith("own_route") ? 7 : TestCase.super.depth();
        }

        public int floorDepth() {
            return row.startsWith("own_route") ? 7 : TestCase.super.floorDepth();
        }

        /** The rows of a scene of its own. */
        void scene(TestContext c, BlockPos a, BlockPos b) {
            var veto = mods.eln.node.NodeBase.simulationVeto;
            int vhv = CablePart.tierOf("Very High Voltage Cable");
            boolean there = row.contains("_there"), frozen = row.contains("frozen");
            Runnable stop = () -> {
                mods.eln.node.NodeBase.simulationVeto = there ? n -> n.coordonate.pos().equals(b) : n -> true;
                for (BlockPos q : there ? new BlockPos[]{b} : new BlockPos[]{a, b}) if (c.voxelByEntity(q) != null) c.voxelByEntity(q).reconnect();
            };
            if (row.startsWith("own_route")) {
                // (from the block's side of the face, x 18, round to the face, x 16: its end lies against its first leg)
                if (row.contains("laid") || there) stop.run();
                List<CableRouter.Step> steps = new ArrayList<>();
                long x = a.getX() * 16L, y = a.getY() * 16L, z = a.getZ() * 16L;
                for (int[] q : new int[][]{{18, 2}, {18, 30}, {-10, 30}, {-10, 8}, {16, 8}}) steps.add(new CableRouter.Step(x + q[0], y, z + q[1], 0, false));
                String e = CablePlacer.lay(c.level(), vhv, steps, null);
                if (e != null) throw new IllegalStateException("lay: " + e);
                if (frozen) stop.run();
                if (row.contains("relaid")) {
                    VoxelNode w = c.voxelByEntity(b);
                    int id = w.parts.get(0).id;
                    c.level().destroyBlock(b, false);
                    if (c.voxelByEntity(b) != null) throw new IllegalStateException("the block beside isn't gone");
                    CableCases.voxel(c, b, List.of(new CablePart(vhv, CableCases.DOWN, new int[]{2, 0, 0, 2, 0, 16})));
                    if (c.voxelByEntity(b).parts.get(0).id != id) throw new IllegalStateException("another id");
                }
            } else if (row.startsWith("hairpin")) {
                List<CableRouter.Step> steps = new ArrayList<>();
                for (int[] q : new int[][]{{20, 2}, {20, 12}, {0, 12}, {0, 4}, {20, 4}, {20, 2}})
                    steps.add(new CableRouter.Step(a.getX() * 16L + q[0], a.getY() * 16L, a.getZ() * 16L + q[1], 0, false));
                String e = CablePlacer.lay(c.level(), vhv, steps, null);
                if (e != null) throw new IllegalStateException("lay: " + e);
            } else if (row.startsWith("touch")) {
                CableCases.voxel(c, a, List.of(new CablePart(vhv, CableCases.DOWN, new int[]{0, 0, 8, 16, 0, 8})));
                CableCases.voxel(c, b, List.of(new CablePart(vhv, CableCases.DOWN, new int[]{0, 0, 10, 16, 0, 10})));
                if (frozen) stop.run();
            } else {
                CableCases.voxel(c, a, List.of(new CablePart(vhv, CableCases.DOWN, new int[]{16, 0, 10, 0, 0, 10, 0, 0, 2, 16, 0, 2})));
                CableCases.voxel(c, b, List.of(new CablePart(vhv, CableCases.DOWN, new int[]{0, 0, 10, 2, 0, 10, 2, 0, 0})));
            }
            before = joinedTo(c, a, vhv, false);
            VoxelNode vb = c.voxelByEntity(b);
            CablePart other = (CablePart) vb.parts.get(0);
            if (row.equals("touch_burnt")) vb.burnableOf(other).burn(mods.eln.sim.process.destruct.FailureCause.OVERHEAT, mods.eln.sim.process.destruct.Failure.Kind.CABLE);
            relay(c, a, row.equals("doubles_back") ? 10 / 16.0 : row.startsWith("hairpin") ? 12 / 16.0 : 0.5);
            if (row.contains("two_cuts")) relay(c, b, 10 / 16.0);
            if (row.equals("touch_burnt")) vb.burnableOf(other).repair();
            if (frozen) {
                List<BlockPos> all = new ArrayList<>();
                for (int x = 0; x < 4; x++) for (int z = 0; z < 5; z++) if (c.voxelByEntity(c.at(x, 1, z)) != null) all.add(c.at(x, 1, z));
                for (BlockPos q : all) c.reload(q);
                if (row.contains("relaid")) java.util.Collections.reverse(all);   // (the block beside first: its record pass, then this one's)
                mods.eln.node.NodeBase.simulationVeto = veto;
                for (BlockPos q : all) c.voxelByEntity(q).reconnect();   // (the thaw)
            }
        }

        static void relay(TestContext c, BlockPos p, double z) {
            String e = c.voxelByEntity(p).placeAnywhere(VoxelDeviceCases.desc("Very High Voltage Relay").newItemStack(), Direction.YN, 0.5, 0.03, z, c.player());
            if (e != null) throw new IllegalStateException("relay: " + e);
        }

        /** Is j a joint to a cable piece with this id? */
        static boolean leadsTo(int[] j, int id) {
            return (CableLinks.kind(j) == CableLinks.CONT || CableLinks.kind(j) == CableLinks.SPLICE || CableLinks.kind(j) == CableLinks.TOUCH) && j[5] == id;
        }

        /** Both halves of the cable in a, joined to the cable in b (the joint on both sides)? */
        static boolean bypassed(TestContext c, BlockPos a, BlockPos b) {
            int n = 0;
            for (var p : c.voxelByEntity(a).parts)
                if (p instanceof CablePart k)
                    for (var q : c.voxelByEntity(b).parts) if (q instanceof CablePart o && k.joints.stream().anyMatch(j -> leadsTo(j, o.id) && j[2] == 1)) n++;
            return n > 1;
        }

        public void build(TestContext c) {
            BlockPos a = c.at(1, 1, 1), b = c.at(2, 1, 1), n0 = a.north();
            if (row.startsWith("own_route") || row.startsWith("touch") || row.equals("doubles_back") || row.startsWith("hairpin")) {
                var veto = mods.eln.node.NodeBase.simulationVeto;
                boolean was = VoxelNode.linksFrozen;
                VoxelNode.linksFrozen = true;
                try {
                    scene(c, a, b);
                    after = joinedTo(c, a, CablePart.tierOf("Very High Voltage Cable"), false) && !bypassed(c, a, b);
                    if (row.startsWith("hairpin"))
                        for (var p : c.voxelByEntity(b).parts) if (p instanceof CablePart k) after |= k.joints.stream().anyMatch(j -> CableLinks.kind(j) != CableLinks.TERM_ELEMENT && j[2] == 0 && j[3] == 0 && j[4] == 0);
                    int slot = c.voxelByEntity(a).lastSlotForTests();
                    relay = true;
                    for (var p : c.voxelByEntity(a).parts)
                        if (p instanceof CablePart k) {
                            pieces++;
                            relay &= k.joints.stream().anyMatch(j -> CableLinks.kind(j) == CableLinks.TERM_ELEMENT && j[5] == slot);
                        }
                    for (BlockPos q : new BlockPos[]{a, b})
                        for (var p : c.voxelByEntity(q).parts)
                            if (p instanceof CablePart k) joints += (q == a ? "a" : "b") + k.id + " " + java.util.Arrays.toString(k.points) + k.joints.stream().map(CableLinks::describe).toList() + "; ";
                } catch (RuntimeException e) {
                    err = String.valueOf(e);
                } finally {
                    mods.eln.node.NodeBase.simulationVeto = veto;
                    VoxelNode.linksFrozen = was;
                }
                return;
            }
            boolean was = VoxelNode.linksFrozen, beside = row.startsWith("beside"), pin = row.startsWith("at_pin"), joined = !row.endsWith("no_link");
            var veto = mods.eln.node.NodeBase.simulationVeto;
            VoxelNode.linksFrozen = true;
            try {
                int vhv = CablePart.tierOf("Very High Voltage Cable");
                int tier = beside ? vhv : CableCases.LV;
                CablePart cable = new CablePart(tier, CableCases.DOWN, pin ? new int[]{8, 0, 0, 8, 0, 16} : new int[]{0, 0, 8, 16, 0, 8});
                if (row.equals("beside_laid_frozen")) {
                    CableCases.voxel(c, a, List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{0, 0, 2, 4, 0, 2})));   // (in the simulation before)
                    CableCases.voxel(c, b, List.of(new CablePart(tier, CableCases.DOWN, new int[]{2, 0, 0, 2, 0, 16})));
                    mods.eln.node.NodeBase.simulationVeto = n -> n.coordonate.pos().equals(a);
                    c.voxelByEntity(a).reconnect();
                }
                if (pin) {
                    // (a probe in the block north, its pin's tip on the face, where the cable's end comes)
                    CableCases.voxel(c, n0, List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{0, 0, 2, 4, 0, 2})));
                    String e = c.voxelByEntity(n0).placeAnywhere(VoxelDeviceCases.desc("Voltage Probe").newItemStack(), Direction.YN, 0.5, 0.03, 12 / 16.0, c.player());
                    if (e != null) throw new IllegalStateException("probe: " + e);
                    joints += "contact " + java.util.Arrays.toString(c.voxelByEntity(n0).pinContactsForTests().get(0)) + " ";
                }
                CableCases.voxel(c, a, List.of(cable));
                if (!pin && !row.equals("beside_laid_frozen"))
                    CableCases.voxel(c, b, List.of(new CablePart(tier, CableCases.DOWN, beside ? new int[]{2, 0, 0, 2, 0, 16} : new int[]{0, 0, 8, 16, 0, 8})));
                if (!joined) {   // (they touch, but no edit joined them)
                    c.voxelByEntity(a).clearJointsForTests();
                    if (!pin) c.voxelByEntity(b).clearJointsForTests();
                    c.voxelByEntity(a).reconnect();
                    if (!pin) c.voxelByEntity(b).reconnect();
                }
                before = joinedTo(c, a, cable.tier, pin);
                BlockPos out = row.equals("beside_frozen_no_link") ? a : row.equals("beside_frozen_there_no_link") ? b : null;
                if (out != null) {
                    mods.eln.node.NodeBase.simulationVeto = n -> n.coordonate.pos().equals(out);
                    c.voxelByEntity(out).reconnect();
                }
                String e = c.voxelByEntity(a).placeAnywhere(VoxelDeviceCases.desc(beside ? "Very High Voltage Relay" : "Low Voltage Relay").newItemStack(), Direction.YN,
                    0.5, 0.03, 0.5, c.player());
                if (e != null) throw new IllegalStateException("relay: " + e);
                if (mods.eln.node.NodeBase.simulationVeto != veto) {
                    c.reload(a);
                    mods.eln.node.NodeBase.simulationVeto = veto;
                    c.voxelByEntity(out == null ? a : out).reconnect();   // (the thaw)
                }
                after = joinedTo(c, a, cable.tier, pin);
                List<CablePart> cut = new ArrayList<>();
                for (var p : c.voxelByEntity(a).parts) if (p instanceof CablePart k && k.tier == tier && mine(k)) cut.add(k);
                pieces = cut.size();
                relay = true;
                int slot = c.voxelByEntity(a).lastSlotForTests();
                for (CablePart k : cut) {
                    relay &= k.joints.stream().anyMatch(j -> CableLinks.kind(j) == CableLinks.TERM_ELEMENT && j[5] == slot);
                    joints += k.joints.stream().map(CableLinks::describe).toList() + "; ";
                }
            } catch (RuntimeException e) {
                err = String.valueOf(e);
            } finally {
                mods.eln.node.NodeBase.simulationVeto = veto;
                VoxelNode.linksFrozen = was;
            }
        }

        /** Is the piece the cable under test (or part of it)? */
        static boolean mine(CablePart k) {
            return k.points[0] == 8 || k.points[2] == 8 || k.points[2] == 10;
        }

        /** Is the cable in a joined to the one beside, or to the probe in the block north? */
        static boolean joinedTo(TestContext c, BlockPos a, int tier, boolean pin) {
            for (var p : c.voxelByEntity(a).parts)
                if (p instanceof CablePart k && k.tier == tier && mine(k))
                    for (int[] j : k.joints)
                        if (pin ? CableLinks.kind(j) == CableLinks.TERM_ELEMENT && j[4] == -1
                            : (CableLinks.kind(j) == CableLinks.TOUCH || CableLinks.kind(j) == CableLinks.CONT) && j[2] == 1
                                && c.voxelByEntity(a.east()).partById(j[5]) instanceof CablePart o && o.joints.stream().anyMatch(i -> leadsTo(i, k.id) && i[2] == -1)) return true;
            return false;
        }

        public void measure(TestContext c) {
            boolean joined = !row.endsWith("no_link");
            c.check(id() + ": built", err.isEmpty(), err + " " + joints);
            c.check(id() + ": the cable cut in two, both pieces joined to the relay", pieces == 2 && relay, pieces + " pieces: " + joints);
            c.check(id() + ": before the cut " + (joined ? "joined" : "not joined") + " to what it touches", row.equals("beside_laid_frozen") || row.contains("relaid") || row.startsWith("hairpin") || before == joined, joints);
            c.check(id() + ": after it, the same", after == joined, joints);
        }
    }

    /**
     * What a player does to an old cable (A, VHV, x 3) that lies against another across the block's face (B, x 4), the two
     * unjoined: the new cable or device is joined to A, and A and B stay unjoined (an edit records a joint between two
     * cable pieces only if one of them is new: VoxelNode.scopedByEdit). Rows, with a kit where a cable is laid: a branch
     * from A's side; A's end laid on from; a route ended on A's end, clicked; the same with B away and A's end at the face,
     * from the next block; the first, the third and the fourth while A is burnt, then A repaired; the same in stopped land, then thawed; a Voltage Probe
     * with its pin on A's side (LV cables, end to end); A and B joined, A burnt, B given a branch, A repaired: still joined, the branch too; B laid against A
     * while A is burnt, then A repaired: joined; a probe, a machine and a machine with face pins (signal cable) placed
     * against A while it is burnt: joined.
     */
    static final class EditJoins implements TestCase {
        static final String[] ROWS = {"branch", "extend", "against_end", "end_at_face", "burnt_end", "burnt_branch", "burnt_face", "burnt_touch", "burnt_tap", "burnt_machine", "burnt_machine_pin", "frozen_end", "tap", "repaired"};
        static final int VHV = CablePart.tierOf("Very High Voltage Cable");
        final String row;
        String err = "", note = "";
        boolean joined, across;

        EditJoins(String row) {
            this.row = row;
        }

        public String id() {
            return "links_edit_joins_" + row;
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

        public int floorDepth() {
            return 10;
        }

        public void build(TestContext c) {
            BlockPos a = c.at(3, 1, 3), b = a.east();
            var veto = mods.eln.node.NodeBase.simulationVeto;
            boolean was = VoxelNode.linksFrozen, rests = mods.eln.node.voxel.Rests.enabled;
            var p = c.player();
            VoxelNode.linksFrozen = true;
            mods.eln.node.voxel.Rests.enabled = false;
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            mods.eln.node.voxel.RoutePlacer.forget(p.getUUID());
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, mods.eln.node.voxel.CableKitItem.kit(VHV, 1024));
            var kit = mods.eln.node.voxel.KitSupply.of(p.getMainHandItem());
            try {
                // (tapped: LV cables meeting end to end, a VHV one leaves a probe no room beside it)
                boolean tap = row.endsWith("tap"), machine = row.contains("machine"), pin = row.endsWith("_pin"), face = row.endsWith("_face");
                boolean burntTap = row.equals("burnt_tap");
                int tier = burntTap ? VHV : pin ? CablePart.tierOf("Signal Cable") : tap || machine ? CableCases.LV : VHV, za = burntTap ? 14 : tap ? 12 : pin ? 4 : 8, zb = tap ? 12 : 10;
                CablePart ka = new CablePart(tier, CableCases.DOWN, new int[]{6, 0, za, 16, 0, za}), kb = new CablePart(tier, CableCases.DOWN, new int[]{0, 0, zb, 16, 0, zb});
                CableCases.voxel(c, a, List.of(ka));
                boolean later = row.equals("burnt_touch") || machine;
                if (!face && !later) CableCases.voxel(c, b, List.of(kb));
                if (!row.equals("repaired") && !face && !later)
                    for (int i = 0; i < 2; i++) for (BlockPos q : new BlockPos[]{a, b}) if (i == 0) c.voxelByEntity(q).clearJointsForTests(); else c.voxelByEntity(q).reconnect();
                VoxelNode va = c.voxelByEntity(a);
                if (row.startsWith("burnt") || row.equals("repaired")) va.burnableOf(ka).burn(mods.eln.sim.process.destruct.FailureCause.OVERHEAT, mods.eln.sim.process.destruct.Failure.Kind.CABLE);
                if (later && !machine) CableCases.voxel(c, b, List.of(kb));
                if (machine && !pin) Wp10bCases.placeFacing(c, Ids.transparent("48V Electric Heater"), b, Direction.XN);
                if (pin) flankPins(c, b);
                if (row.startsWith("frozen")) mods.eln.node.NodeBase.simulationVeto = n -> true;
                if (row.startsWith("frozen")) for (BlockPos q : new BlockPos[]{a, b}) c.voxelByEntity(q).reconnect();
                // (clicks in voxels from block (1, 1, 1): A x 38..48, z 40; B x 48..64, z 42; tops at 2)
                int[][] clicks = switch (row) {
                    case "branch", "burnt_branch" -> new int[][]{{44, 0, 70}, {44, 2, 40}};
                    case "extend" -> new int[][]{{38, 2, 40}, {12, 0, 40}, {12, 0, 40}};
                    case "end_at_face", "burnt_face" -> new int[][]{{70, 0, 40}, {47, 2, 40}};
                    case "repaired" -> new int[][]{{58, 0, 70}, {58, 2, 42}};
                    case "tap", "burnt_tap", "burnt_touch", "burnt_machine", "burnt_machine_pin" -> new int[0][];
                    default -> new int[][]{{12, 0, 40}, {39, 2, 40}};
                };
                for (int[] at : clicks) SelfCrossCases.Loop.click(c, p, kit, at);
                note += "charged " + (1024 - kit.length()) + ", active " + mods.eln.node.voxel.RoutePlacer.active(p.getUUID()) + "; ";
                if (tap) {
                    // (a burnt cable isn't aimed at: the probe set down where its pin touches it)
                    String e = va.placeAnywhere(VoxelDeviceCases.desc("Voltage Probe").newItemStack(), Direction.YN, 11 / 16.0, 0.03, burntTap ? 0.5 : 0.65, p);
                    if (e != null) throw new IllegalStateException("probe: " + e);
                }
                if (row.startsWith("burnt") || row.equals("repaired")) va.burnableOf(ka).repair();
                if (row.startsWith("frozen")) {
                    List<BlockPos> all = SelfCrossCases.Loop.blocks(c);
                    for (BlockPos q : all) c.reload(q);
                    mods.eln.node.NodeBase.simulationVeto = veto;
                    for (BlockPos q : all) c.voxelByEntity(q).reconnect();   // (the thaw)
                }
                va = c.voxelByEntity(a);
                // (every piece's joints by block and id; the new ones that A, or B's branch, is joined to)
                BlockPos of = row.equals("repaired") ? b : a;
                for (BlockPos q : SelfCrossCases.Loop.blocks(c))
                    for (var part : c.voxelByEntity(q).parts) {
                        if (!(part instanceof CablePart k)) continue;
                        note += q.subtract(c.at(0, 0, 0)).toShortString() + " #" + k.id + " " + java.util.Arrays.toString(k.points) + k.joints.stream().map(CableLinks::describe).toList() + "; ";
                        boolean old = k.id == 1 && (q.equals(a) || q.equals(b) && !face);
                        for (int[] j : k.joints) {
                            if (CableLinks.kind(j) == CableLinks.TERM_ELEMENT) joined |= tap && q.equals(a);
                            if (CableLinks.kind(j) == CableLinks.TERM_NEIGHBOUR) joined |= machine && (pin == (j[4] == CableLinks.TERM_PIN));
                            if (CableLinks.kind(j) != CableLinks.CONT && CableLinks.kind(j) != CableLinks.SPLICE && CableLinks.kind(j) != CableLinks.TOUCH) continue;
                            BlockPos t = q.offset(j[2], j[3], j[4]);
                            boolean toOld = j[5] == 1 && (t.equals(a) || t.equals(b) && !face);
                            if (old && toOld) {
                                across = true;
                                joined |= later;
                            } else if (old && q.equals(of) || toOld && t.equals(of)) joined = true;
                        }
                    }
            } catch (RuntimeException e) {
                err = String.valueOf(e);
            } finally {
                mods.eln.node.NodeBase.simulationVeto = veto;
                VoxelNode.linksFrozen = was;
                mods.eln.node.voxel.Rests.enabled = rests;
                mods.eln.node.voxel.RoutePlacer.forget(p.getUUID());
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err + " " + note);
            c.check(id() + ": what was added is joined to the old cable", joined, note);
            boolean want = row.equals("repaired") || row.equals("burnt_touch");
            c.check(id() + (want ? ": the two cables lying against each other are joined" : ": the two old cables stay unjoined"), across == want, note);
        }
    }

    /**
     * Two LV cables side by side in one block, both ending at a 48V Electric Heater's face, one of them burnt: the machine
     * takes the working one. Rows: the burnt one laid first, or last, then the heater placed; "replaced", the heater there
     * first, its cable burnt, a new one laid beside it. Then the burnt one is repaired (the edge
     * takes one cable: which was joined first), and then broken: the machine is on the other.
     */
    static final class BesideBurnt implements TestCase {
        static final String[] ROWS = {"burnt_first", "burnt_last", "replaced"};
        final String row;
        String err = "", note = "";
        boolean working, burnt, workingAfter, burntAfter, workingAlone;

        BesideBurnt(String row) {
            this.row = row;
        }

        public String id() {
            return "links_beside_burnt_" + row;
        }

        public void build(TestContext c) {
            BlockPos a = c.at(1, 1, 1), b = a.east();
            boolean was = VoxelNode.linksFrozen;
            VoxelNode.linksFrozen = true;
            try {
                CablePart bad = new CablePart(CableCases.LV, CableCases.DOWN, new int[]{6, 0, 4, 16, 0, 4});
                CablePart good = new CablePart(CableCases.LV, CableCases.DOWN, new int[]{6, 0, 10, 16, 0, 10});
                if (row.equals("burnt_last")) CableCases.voxel(c, a, List.of(good));
                CableCases.voxel(c, a, List.of(bad));
                if (row.equals("burnt_first")) CableCases.voxel(c, a, List.of(good));
                if (row.equals("replaced")) Wp10bCases.placeFacing(c, Ids.transparent("48V Electric Heater"), b, Direction.ZN);
                VoxelNode v = c.voxelByEntity(a);
                note(c, a, "at first");
                v.burnableOf(bad).burn(mods.eln.sim.process.destruct.FailureCause.OVERHEAT, mods.eln.sim.process.destruct.Failure.Kind.CABLE);
                if (row.equals("replaced")) CableCases.voxel(c, a, List.of(good));
                else Wp10bCases.placeFacing(c, Ids.transparent("48V Electric Heater"), b, Direction.ZN);
                var heater = v.getNeighbor(Direction.XP);
                working = v.linkedForTests(good, heater);
                burnt = v.linkedForTests(bad, heater);
                note(c, a, "with one burnt");
                v.burnableOf(bad).repair();
                workingAfter = v.linkedForTests(good, heater);
                burntAfter = v.linkedForTests(bad, heater);
                note(c, a, "repaired");
                v.playerAskToBreakPart(c.player(), v.parts.indexOf(bad));
                workingAlone = v.linkedForTests(good, heater);
            } catch (RuntimeException e) {
                err = String.valueOf(e);
            } finally {
                VoxelNode.linksFrozen = was;
            }
        }

        private void note(TestContext c, BlockPos a, String when) {
            note += when + ":";
            for (var p : c.voxelByEntity(a).parts) if (p instanceof CablePart k) note += " #" + k.id + k.joints.stream().map(CableLinks::describe).toList();
            note += "; ";
        }

        public void measure(TestContext c) {
            note += "linked with one burnt: working " + working + ", burnt " + burnt + "; repaired: working " + workingAfter + ", other " + burntAfter;
            c.check(id() + ": built", err.isEmpty(), err + " " + note);
            c.check(id() + ": the machine is linked to the working cable, not to the burnt one", working && !burnt, note);
            c.check(id() + ": the other repaired, the machine is still linked to one", workingAfter != burntAfter, note);
            c.check(id() + ": that one broken, it is linked to the other", workingAlone, note);
        }
    }

    /**
     * Links freeze, adopting a save written by the rules (lk, no lf): its joints are the old rules', and the first frozen
     * connect completes them without changing a link. Rows: two floor cables in neighbouring blocks lying side by side
     * across their face, one of them in two pieces, saved with the touch on one pair only (the old rules): adopted, the
     * piece holding that pair removed, the other still linked; a Hub (a plain six-node block, x 2) whose slot toward the
     * cable's end is empty, saved without a joint to it (the kinds didn't match): adopted, a cable put in the slot links.
     */
    static final class Adopted implements TestCase {
        static final String[] ROWS = {"touch_piece_removed", "hub_slot_filled"};
        final String row;
        String err = "";
        boolean linked;

        Adopted(String row) {
            this.row = row;
        }

        public String id() {
            return "links_adopted_" + row;
        }

        public int width() {
            return 6;
        }

        public void build(TestContext c) {
            BlockPos a = c.at(1, 1, 1), b = c.at(2, 1, 1);
            boolean was = VoxelNode.linksFrozen;
            VoxelNode.linksFrozen = true;
            try {
                if (row.equals("touch_piece_removed")) {
                    CableCases.voxel(c, a, List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{15, 0, 2, 15, 0, 8}),
                        new CablePart(CableCases.LV, CableCases.DOWN, new int[]{15, 0, 8, 15, 0, 14})));
                    CableCases.voxel(c, b, List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{1, 0, 2, 1, 0, 14})));
                    VoxelNode va = c.voxelByEntity(a);
                    int first = -1, second = -1;
                    for (var p : va.parts)
                        if (p instanceof CablePart cp) {
                            if (cp.points[2] == 2) first = cp.id;
                            else second = cp.id;
                        }
                    int keep = first, drop = second;
                    // (as the old rules saved it: the touch on the first pair only, no lf)
                    mods.eln.gametest.Reload.node(c.level(), a, t -> {
                        t.remove("lf");
                        for (String k : t.keySet())
                            if (t.get(k) instanceof net.minecraft.nbt.CompoundTag part && part.getIntOr("id", -1) == drop) part.remove("j");
                        return t;
                    });
                    mods.eln.gametest.Reload.node(c.level(), b, t -> {
                        t.remove("lf");
                        for (String k : t.keySet())
                            if (t.get(k) instanceof net.minecraft.nbt.CompoundTag part && part.contains("j")) {
                                var l = part.getListOrEmpty("j");
                                var kept = new net.minecraft.nbt.ListTag();
                                for (int i = 0; i < l.size(); i++) {
                                    int[] j = l.getIntArray(i).orElse(new int[0]);
                                    if (j.length > 5 && CableLinks.kind(j) == CableLinks.TOUCH && j[5] == drop) continue;
                                    kept.add(new net.minecraft.nbt.IntArrayTag(j));
                                }
                                part.put("j", kept);
                            }
                        return t;
                    });
                    va = c.voxelByEntity(a);
                    for (int i = 0; i < va.parts.size(); i++)
                        if (va.parts.get(i).id == keep) {
                            va.removePart(i, false);
                            break;
                        }
                    linked = HostedMachineCases.linked(c.voxelByEntity(a), c.voxelByEntity(b));
                } else {
                    CableCases.voxel(c, a, CablePart.arms(CableCases.LV, CableCases.DOWN, CableCases.WEST, CableCases.EAST));
                    var hub = (mods.eln.sixnode.hub.HubElement) c.placeSix(Wp9cCases.HUB, b);
                    // (as the old rules saved it: no joint to the Hub's empty edge, no lf)
                    mods.eln.gametest.Reload.node(c.level(), a, t -> {
                        t.remove("lf");
                        for (String k : t.keySet()) if (t.get(k) instanceof net.minecraft.nbt.CompoundTag part) part.remove("j");
                        return t;
                    });
                    var l = hub.side.getLRDUGoingTo(Direction.XN);
                    hub.getInventory().setItem(l.toInt(), mods.eln.Eln.sixNodeItem.getDescriptor(Wp10aCases.LV_CABLE).newItemStack());
                    hub.getInventory().setChanged();
                    linked = HostedMachineCases.linked(c.voxelByEntity(a), c.nodeAt(b));
                }
            } catch (RuntimeException | ReflectiveOperationException e) {
                err = String.valueOf(e);
            } finally {
                VoxelNode.linksFrozen = was;
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            c.check(id() + ": still linked as the rules would link it", linked, "");
        }
    }

    /**
     * Links freeze (todo #681): joints name a device by its slot and a machine by its face, so whatever takes the place
     * of one that went would inherit its links unless they go with it. A floor cable (x 1) ends at a machine (x 2: a 48V
     * Electric Heater) or at a device hosted in the next voxel block (x 2: a Signal Trimmer on its floor); the machine or
     * device goes, each row a way: a player breaking it, /setblock, an explosion, a block breaker (destroyBlock, no
     * player), a burn-out (the machine's self-destruction), and broken while the cable's block is frozen out of the
     * simulation (Stasis). The cable's joint to it goes every time. (A six-node device burnt stays in place, its links
     * with it.)
     */
    static final class RemovalForgets implements TestCase {
        static final String[] PATHS = {"player", "setblock", "explosion", "breaker", "burnout", "stasis"};
        final String what, how;
        String err = "", before = "", after = "";
        boolean cableKept, gone;

        RemovalForgets(String what, String how) {
            this.what = what;
            this.how = how;
        }

        public String id() {
            return "links_removal_forgets_" + what + "_" + how;
        }

        public int width() {
            return 6;
        }

        /** The cable's joints toward x 2 of the kind the row checks. */
        String toward(VoxelNode v) {
            StringBuilder b = new StringBuilder();
            if (v == null) return "";
            for (var p : v.parts)
                if (p instanceof CablePart c)
                    for (int[] j : c.joints) {
                        boolean hit = what.equals("machine") ? CableLinks.kind(j) == CableLinks.TERM_NEIGHBOUR
                            : CableLinks.kind(j) == CableLinks.TERM_ELEMENT && j[2] == 1 && j[3] == 0 && j[4] == 0;
                        if (hit) b.append(CableLinks.describe(j)).append("; ");
                    }
            return b.toString();
        }

        public void build(TestContext c) {
            BlockPos cable = c.at(1, 1, 1), at = c.at(2, 1, 1);
            var level = c.level();
            try {
                CableCases.voxel(c, cable, CablePart.arms(what.equals("machine") ? CableCases.LV : CablePart.tierOf("Signal Cable"),
                    CableCases.DOWN, CableCases.WEST, CableCases.EAST));
                mods.eln.node.transparent.TransparentNodeElement machine = null;
                VoxelNode dev = null;
                if (what.equals("machine")) machine = Wp10bCases.placeFacing(c, Ids.transparent("48V Electric Heater"), at, Direction.XN);
                else {
                    CableCases.host(c, Wp9cCases.SIGNAL_TRIMMER, at, Direction.YN);
                    dev = c.voxelByEntity(at);
                }
                VoxelNode v = c.voxelByEntity(cable);
                before = toward(v);
                var player = c.player();
                var was = mods.eln.node.NodeBase.simulationVeto;
                try {
                    switch (how) {
                        case "player" -> {
                            if (dev != null) dev.playerAskToBreakSlot(player, Direction.YN.getInt());
                            else player.gameMode.destroyBlock(at);
                        }
                        case "setblock" -> level.setBlock(at, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                        case "explosion" -> level.explode(null, at.getX() + 1.5, at.getY() + 0.5, at.getZ() + 0.5, 1.2f,
                            net.minecraft.world.level.Level.ExplosionInteraction.BLOCK);
                        case "breaker" -> level.destroyBlock(at, true);
                        case "burnout" -> machine.node.physicalSelfDestruction(0f);
                        default -> {   // (stasis: the cable's block out of the simulation while the other goes)
                            mods.eln.node.NodeBase.simulationVeto = n -> n == v;
                            v.reconnect();
                            if (dev != null) dev.playerAskToBreakSlot(player, Direction.YN.getInt());
                            else level.setBlock(at, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                        }
                    }
                } finally {
                    mods.eln.node.NodeBase.simulationVeto = was;
                }
                if (how.equals("stasis")) v.connect();
                VoxelNode after0 = c.voxelByEntity(cable);
                cableKept = after0 != null;
                after = toward(after0);
                gone = dev != null && !how.equals("player") && !how.equals("stasis")
                    ? c.voxelByEntity(at) == null || c.voxelByEntity(at).getElement(Direction.YN.getInt()) == null
                    : what.equals("device") ? dev.getElement(Direction.YN.getInt()) == null : c.nodeAt(at) == null;
            } catch (RuntimeException e) {
                err = String.valueOf(e);
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            c.check(id() + ": the cable had its joint to it", !before.isEmpty(), before);
            c.check(id() + ": it went, the cable's block stayed", gone && cableKept, gone + " " + cableKept);
            c.check(id() + ": the cable's joint to it went with it", after.isEmpty(), after);
        }
    }

    /** The joints of kind (CableLinks) in block v that are the editor's (not implied), as text; and how many are implied. */
    static String editorJoints(VoxelNode v, int kind, int[] implied) {
        StringBuilder b = new StringBuilder();
        if (v == null) return "no block";
        for (var p : v.parts)
            if (p instanceof CablePart c)
                for (int[] j : c.joints) {
                    if (CableLinks.kind(j) != kind) continue;
                    if (CableLinks.implied(j)) implied[0]++;
                    else b.append(CableLinks.describe(j)).append("; ");
                }
        return b.toString();
    }

    /**
     * Links freeze (todo #681): an edit writes the joints of what it makes, so the frozen links have them. Rows: a machine
     * placed beside a floor cable's end (the cable's block records the machine's edge: TERM_NEIGHBOUR, the editor's), and
     * a device put on a laid run's free end (its pin on the trimmed piece: TERM_ELEMENT, the editor's). The harness's
     * linksExplicit checks every case's blocks the same way.
     */
    static final class EditWrites implements TestCase {
        static final String[] ROWS = {"machine_placed_beside", "device_on_run_end"};
        final String row;
        String err = "", joints = "";
        final int[] implied = {0};

        EditWrites(String row) {
            this.row = row;
        }

        public String id() {
            return "links_edit_writes_" + row;
        }

        public int width() {
            return 6;
        }

        public void build(TestContext c) {
            try {
                switch (row) {
                    case "machine_placed_beside" -> {
                        CableCases.voxel(c, c.at(1, 1, 1), CablePart.arms(CableCases.LV, CableCases.DOWN, CableCases.WEST, CableCases.EAST));
                        Wp10bCases.placeFacing(c, Ids.transparent("48V Electric Heater"), c.at(2, 1, 1), Direction.XN);
                        joints = editorJoints(c.voxelByEntity(c.at(1, 1, 1)), CableLinks.TERM_NEIGHBOUR, implied);
                    }
                    default -> {
                        BlockPos o = c.at(0, 0, 0);
                        int tier = CablePart.tierOf("Low Voltage Cable");
                        var a = new CableRouter.End(o.getX() * 16L + 4, (o.getY() + 1) * 16L, (o.getZ() + 1) * 16L + 8, 0, -1);
                        var b = new CableRouter.End((o.getX() + 3) * 16L + 8, (o.getY() + 1) * 16L, (o.getZ() + 1) * 16L + 8, 0, -1);
                        String e = CablePlacer.routeAndLayForTests(c.level(), tier, a, b);
                        if (e != null) throw new IllegalStateException("lay: " + e);
                        VoxelNode end = c.voxelByEntity(c.at(3, 1, 1));
                        e = end.placeAnywhere(VoxelDeviceCases.desc("Voltage Probe").newItemStack(), Direction.YN, 9.5 / 16, 0.5 / 16, 8.0 / 16, c.player());
                        if (e != null) throw new IllegalStateException("probe: " + e);
                        joints = editorJoints(end, CableLinks.TERM_ELEMENT, implied);
                    }
                }
            } catch (RuntimeException e) {
                err = String.valueOf(e.getMessage());
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            c.check(id() + ": the edit wrote the joint (the editor's, none implied)", !joints.isEmpty() && implied[0] == 0,
                joints + " (" + implied[0] + " implied)");
        }
    }

    /** The Machine API's test machine at p, facing north, with its pins a quarter block either side of both flanks' middles
     *  (PINS_SPEC), hosted at once. */
    static void flankPins(TestContext c, BlockPos p) {
        c.level().setBlock(p, mods.eln.apitest.ApiTestMachines.BLOCK.get().defaultBlockState().setValue(
            net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING, net.minecraft.core.Direction.NORTH), 3);
        var e = HostedMachineCases.entity(c, p);
        if (e == null) throw new IllegalStateException("no test machine at " + p);
        e.useSpec(mods.eln.apitest.ApiTestMachines.PINS_SPEC);
        mods.eln.api.ElnApi.machines().of(e);
    }

    /**
     * EA's edge rule toward a machine takes only a cable lying on the block's face: a machine placed beside a floor
     * cable's end links it (TERM_NEIGHBOUR), but beside an air run's end, 4 voxels up on the same face's side, it
     * doesn't: the rule checks no height, and a raised cable that only points at the machine's face was wired to it. The
     * same for a machine's face pins (flankPins: TERM_PIN), three to an edge, each its own signal: "enable" reads the volts
     * on the cable at its pin (and, with the cable raised, that nothing is connected), each output drives the cable at its
     * own, and pointing at a pin names it (PortAt).
     */
    static final class EdgeHeight implements TestCase {
        static final String[] ROWS = {"floor_links", "air_no_link", "face_pin_floor_links", "face_pin_air_no_link"};
        final String row;
        String err = "", joints = "";
        final int[] implied = {0};
        int mask;
        /** The face pins' levels: "enable"'s, held on its cable, and the outputs' (0..1). */
        static final double ENABLE = 0.4;
        static final java.util.Map<String, Double> OUT = new java.util.TreeMap<>(java.util.Map.of("left_a", 0.2, "left_b", 0.3, "right_a", 0.6, "right_b", 0.8));
        mods.eln.sim.mna.component.VoltageSource held;

        EdgeHeight(String row) {
            this.row = row;
        }

        public String id() {
            return "links_edge_" + row;
        }

        public int width() {
            return 6;
        }

        public void build(TestContext c) {
            try {
                if (row.startsWith("face_pin")) {
                    facePins(c);
                    return;
                }
                int y = row.startsWith("floor") ? 0 : 4;
                CableCases.voxel(c, c.at(1, 1, 1), List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{0, y, 8, 16, y, 8})));
                Wp10bCases.placeFacing(c, Ids.transparent("48V Electric Heater"), c.at(2, 1, 1), Direction.XN);
                VoxelNode v = c.voxelByEntity(c.at(1, 1, 1));
                joints = editorJoints(v, CableLinks.TERM_NEIGHBOUR, implied);
                for (mods.eln.misc.LRDU l : mods.eln.misc.LRDU.values()) mask |= v.getSideConnectionMask(Direction.XP, l);
            } catch (RuntimeException e) {
                err = String.valueOf(e.getMessage());
            }
        }

        /** A machine with flank pins placed between two voxel blocks whose signal cables end at its flanks, a quarter block
         *  either side of the middle (its face pins' places), on the floor or 4 voxels up. */
        void facePins(TestContext c) {
            int y = row.contains("floor") ? 0 : 4;
            BlockPos at = c.at(3, 1, 1);
            int sig = CablePart.tierOf("Signal Cable");
            List<CablePart> west = new ArrayList<>(), east = new ArrayList<>();
            for (int z : new int[]{4, 8, 12}) {
                west.add(new CablePart(sig, CableCases.DOWN, new int[]{8, y, z, 16, y, z}));
                east.add(new CablePart(sig, CableCases.DOWN, new int[]{0, y, z, 8, y, z}));
            }
            CableCases.voxel(c, at.west(), west);
            CableCases.voxel(c, at.east(), east);
            flankPins(c, at);
            held = TestContext.hold(cable(c, "enable"), ENABLE * Eln.SVU);
            var m = mods.eln.api.ElnApi.machines().of(HostedMachineCases.entity(c, at));
            OUT.forEach(m::setSignal);
            for (BlockPos b : new BlockPos[]{at.west(), at.east()}) {
                VoxelNode v = c.voxelByEntity(b);
                for (var part : v.parts)
                    if (part instanceof CablePart cp)
                        for (int[] j : cp.joints)
                            if (CableLinks.kind(j) == CableLinks.TERM_NEIGHBOUR && j.length >= 6 && j[4] == CableLinks.TERM_PIN) {
                                joints += CableLinks.describe(j) + "; ";
                                mask = 1;
                            }
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            boolean want = row.contains("floor");
            c.check(id() + (want ? ": the placing wrote the machine's edge joint" : ": no edge joint for the raised cable"),
                want == (!joints.isEmpty() || implied[0] > 0), joints + " (" + implied[0] + " implied)");
            c.check(id() + (want ? ": linked toward the machine" : ": not linked toward the machine"), want == (mask != 0), "mask " + mask);
            if (row.startsWith("face_pin") && err.isEmpty()) pins(c, want);
        }

        /** Where the test machine's pins are, facing north: its left flank is LEFT, and seen facing a flank from outside a
         *  pin at its edge's left (_a) is to the north on the west flank, to the south on the east one. */
        static final net.minecraft.core.Direction LEFT = net.minecraft.core.Direction.EAST;

        /** The flank the pin of that name is on, and (z) its place along it, in block voxels. */
        static net.minecraft.core.Direction flank(String pin) {
            return pin.startsWith("right") ? LEFT.getOpposite() : LEFT;
        }

        static int z(String pin) {
            if (pin.equals("enable")) return 8;
            return pin.endsWith("_a") == (flank(pin) == net.minecraft.core.Direction.WEST) ? 4 : 12;
        }

        /** The load of the cable that ends before that pin. */
        mods.eln.sim.ElectricalLoad cable(TestContext c, String pin) {
            BlockPos b = c.at(3, 1, 1).relative(flank(pin));
            return (mods.eln.sim.ElectricalLoad) c.voxelByEntity(b).cableAt(flank(pin) == net.minecraft.core.Direction.WEST ? 12 : 4,
                row.contains("floor") ? 0 : 4, z(pin))[0];
        }

        void pins(TestContext c, boolean wired) {
            BlockPos at = c.at(3, 1, 1);
            var m = mods.eln.api.ElnApi.machines().of(HostedMachineCases.entity(c, at));
            c.check(id() + ": enable is " + (wired ? "" : "not ") + "connected", m.signalConnected("enable") == wired, "");
            double level = m.signal("enable"), want = wired ? ENABLE : 1;   // (unwired: the spec's default)
            c.check(id() + ": enable reads " + (wired ? "its cable's level" : "its default"), Math.abs(level - want) < 0.01, level + " (want " + want + ")");
            for (var o : OUT.entrySet()) {
                double u = cable(c, o.getKey()).getU(), v = wired ? o.getValue() * Eln.SVU : 0;
                c.check(id() + ": " + o.getKey() + (wired ? " drives" : " doesn't drive") + " the cable at its pin", Math.abs(u - v) < 0.05, u + " V (want " + v + ")");
            }
            for (String[] p : new String[][]{{"enable", "Enable (signal input)"}, {"left_a", "Left a (signal output)"}, {"left_b", "Left b (signal output)"}}) {
                // (aimed at from outside, low on the flank at the pin)
                var face = flank(p[0]);
                var hit = new net.minecraft.world.phys.Vec3(at.getX() + (face.getStepX() > 0 ? 1 : 0), at.getY() + 0.1, at.getZ() + z(p[0]) / 16.0);
                String got = mods.eln.node.voxel.PortAt.label(c.level(), at, face, hit, hit.add(face.getStepX() * 1.5, 0, 0));
                c.check(id() + ": pointing at the pin " + p[0] + " names it", p[1].equals(got), got + " (want " + p[1] + ")");
            }
            Eln.simulator.removeElectricalComponent(held);
        }
    }

    /**
     * A laid route records joints only between its own pieces and at its ends, not for what its body touches on the way
     * (Baughn 2026-12-02: with no clearance, routes lie beside and over cables, pins and fittings): an air run over a
     * control valve's signal contact, a VHV run beside a wide cable across a block face, an LV run across a device pin's
     * contact. None links, none is drawn as a joint.
     */
    static final class LayScope implements TestCase {
        static final String[] ROWS = {"air_over_fitting_pin_no_link", "wide_parallel_across_face_no_link", "across_device_pin_no_link"};
        final String row;
        String err = "", joints = "", marks = "", note = "";
        boolean covered;

        LayScope(String row) {
            this.row = row;
        }

        public String id() {
            return "links_lay_" + row;
        }

        public int width() {
            return 9;
        }

        public int height() {
            return 7;
        }

        public int depth() {
            return 7;
        }

        public int floorDepth() {
            return 7;
        }

        public void build(TestContext c) {
            try {
                BlockPos p = c.at(2, 1, 2);
                List<CableRouter.Step> steps = new ArrayList<>();
                int tier;
                List<BlockPos> look = new ArrayList<>();
                switch (row) {
                    case "air_over_fitting_pin_no_link" -> {
                        // a control valve on a pipe along x; a signal cable laid straight along x through its pin's contact voxel
                        var f = FittingPinCases.fit(c, p, 0, "control", true);
                        int[] k = f.pin()[2];
                        note = "contact " + java.util.Arrays.toString(k);
                        tier = FittingPinCases.SIGNAL;
                        long y = p.getY() * 16L + k[1], z = p.getZ() * 16L + k[2];
                        steps.add(new CableRouter.Step(p.getX() * 16L - 16, y, z, 0, false));
                        steps.add(new CableRouter.Step(p.getX() * 16L + 32, y, z, 0, false));
                        look.add(p);
                        covered = true;
                    }
                    case "wide_parallel_across_face_no_link" -> {
                        // a VHV cable on the floor of the block east, along z against the face; a VHV run laid along z beside it
                        tier = CablePart.tierOf("Very High Voltage Cable");
                        BlockPos e = p.east();
                        CableCases.voxel(c, e, List.of(new CablePart(tier, CableCases.DOWN, new int[]{2, 0, 6, 2, 0, 10})));
                        long x = p.getX() * 16L + 14, y = p.getY() * 16L;
                        steps.add(new CableRouter.Step(x, y, p.getZ() * 16L - 16, 0, false));
                        steps.add(new CableRouter.Step(x, y, p.getZ() * 16L + 32, 0, false));
                        look.add(p);
                        look.add(e);
                        covered = true;
                    }
                    default -> {
                        // a Voltage Probe off centre on the floor; an LV run laid across its pin's contact
                        VoxelNode v = c.voxelByEntity(p);
                        if (v == null) {
                            CableCases.voxel(c, p, List.of(new CablePart(CableCases.LV, CableCases.DOWN, new int[]{0, 0, 2, 4, 0, 2})));
                            v = c.voxelByEntity(p);
                        }
                        String e = v.placeAnywhere(VoxelDeviceCases.desc("Voltage Probe").newItemStack(), Direction.YN, 8.5 / 16, 0.5 / 16, 8.5 / 16, c.player());
                        if (e != null) throw new IllegalStateException("probe: " + e);
                        int[] k = v.pinContactsForTests().get(0);
                        note = "contact " + java.util.Arrays.toString(k);
                        tier = CableCases.LV;
                        // (along the axis the contact is thinner on, through its middle: across the pin's line)
                        boolean alongX = k[3] - k[0] <= k[5] - k[2];
                        long y = p.getY() * 16L;
                        if (alongX) {
                            long z = p.getZ() * 16L + ((k[2] + k[5]) / 2) / 2 * 2;
                            steps.add(new CableRouter.Step(p.getX() * 16L - 16, y, z, 0, false));
                            steps.add(new CableRouter.Step(p.getX() * 16L + 32, y, z, 0, false));
                        } else {
                            long x = p.getX() * 16L + ((k[0] + k[3]) / 2) / 2 * 2;
                            steps.add(new CableRouter.Step(x, y, p.getZ() * 16L - 16, 0, false));
                            steps.add(new CableRouter.Step(x, y, p.getZ() * 16L + 32, 0, false));
                        }
                        look.add(p);
                    }
                }
                String e = CablePlacer.lay(c.level(), tier, steps, null);
                if (e != null) throw new IllegalStateException("lay: " + e + " (" + note + ")");
                VoxelNode v = c.voxelByEntity(p);
                if (row.startsWith("across_device")) {
                    int[] k = v.pinContactsForTests().get(0);
                    covered = false;
                    for (var q : v.parts)
                        if (q instanceof CablePart cp && cp.tier == tier && cp.points.length > 0 && cp.points[1] == 0 && cp.points[2] != 2)
                            for (int[] b : cp.boxes()) covered |= b[0] < k[3] && k[0] < b[3] && b[1] < k[4] && k[1] < b[4] && b[2] < k[5] && k[2] < b[5];
                }
                for (BlockPos q : look) {
                    VoxelNode n = c.voxelByEntity(q);
                    for (var part : n.parts)
                        if (part instanceof CablePart cp) {
                            for (int[] j : cp.joints) {
                                int kind = CableLinks.kind(j);
                                if (kind == CableLinks.TERM_FITTING || kind == CableLinks.TERM_ELEMENT || kind == CableLinks.TOUCH) joints += CableLinks.describe(j) + "; ";
                            }
                            if (cp.marks.length > 0) marks += java.util.Arrays.toString(cp.marks) + "; ";
                        }
                }
            } catch (RuntimeException e) {
                err = String.valueOf(e.getMessage());
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": built", err.isEmpty(), err);
            c.check(id() + ": the run passes over the contact", covered, note);
            c.check(id() + ": no joint toward what its body touches", joints.isEmpty(), joints);
            c.check(id() + ": nothing drawn as a joint there", marks.isEmpty(), marks);
        }
    }

    /**
     * A route that climbs over an old cable near its ends (lashtear 2026-12-10, Incognito 198 77 226; pin leads let a
     * route from a pin reach the cable): three old signal cables along x at z 2, 6 and 10; the route, laid as the kit laid
     * it there, comes 6 voxels from its start onto the first old cable, climbs it, runs along its top and comes down onto
     * it again by its finish. With no join points it rests on that cable: no joint toward the old cables, so no link.
     * Joined at its first landing (the row "joined_at_landing"), it joins there and nowhere else.
     */
    static final class ClimbNearEnds implements TestCase {
        static final String[] ROWS = {"no_link", "joined_at_landing"};
        static final int SIGNAL = CablePart.tierOf("Signal Cable");
        final boolean joined;
        String err = "";
        BlockPos row;
        /** The old pieces' ids, by block, taken before the lay. */
        final java.util.Map<BlockPos, java.util.Set<Integer>> old = new java.util.HashMap<>();

        ClimbNearEnds(String r) {
            this.joined = r.equals("joined_at_landing");
        }

        public String id() {
            return joined ? "links_lay_climb_joined_at_landing_joins_only_there" : "links_lay_climb_over_cable_near_ends_no_link";
        }

        public int width() {
            return 9;
        }

        public int height() {
            return 7;
        }

        public int depth() {
            return 7;
        }

        public void build(TestContext c) {
            try {
                row = c.at(1, 1, 3);
                for (int x = 0; x < 7; x++)
                    for (int z : new int[]{2, 6, 10})
                        CableCases.voxel(c, row.east(x), List.of(new CablePart(SIGNAL, CableCases.DOWN, new int[]{0, 0, z, 16, 0, z})));
                for (int x = 0; x < 7; x++) {
                    java.util.Set<Integer> ids = new java.util.HashSet<>();
                    for (var p : c.voxelByEntity(row.east(x)).parts) if (p instanceof CablePart cp) ids.add(cp.id);
                    old.put(row.east(x), ids);
                }
                long sx = row.east(4).getX() * 16L + 8, lx = row.east(2).getX() * 16L + 8, y = row.getY() * 16L, zr = row.getZ() * 16L, zd = zr - 16;
                // (the live route's pieces: floor, a riser against the old cable, its top, a riser down, floor)
                List<CableRouter.Step> steps = List.of(
                    new CableRouter.Step(sx, y, zd + 12, 0, false), new CableRouter.Step(sx, y, zr + 2, 0, false),
                    new CableRouter.Step(sx, y, zr + 2, CableCases.SOUTH, false), new CableRouter.Step(sx, y + 2, zr + 2, CableCases.SOUTH, false),
                    new CableRouter.Step(sx, y + 2, zr + 2, 0, false), new CableRouter.Step(lx, y + 2, zr + 2, 0, false),
                    new CableRouter.Step(lx, y + 2, zr + 2, CableCases.SOUTH, false), new CableRouter.Step(lx, y, zr + 2, CableCases.SOUTH, false),
                    new CableRouter.Step(lx, y, zr + 2, 0, false), new CableRouter.Step(lx, y, zd + 12, 0, false));
                List<long[]> joins = new ArrayList<>();
                if (joined) joins.add(new long[]{sx, y, zr + 2});
                String e = CablePlacer.layAsKitForTests(c.level(), SIGNAL, steps, joins);
                if (e != null) throw new IllegalStateException("lay: " + e);
            } catch (RuntimeException e) {
                err = String.valueOf(e.getMessage());
            }
        }

        public void measure(TestContext c) {
            c.check(id() + ": laid", err.isEmpty(), err);
            if (!err.isEmpty()) return;
            // (joints between an old piece and a new one, by the block of the old piece)
            StringBuilder out = new StringBuilder();
            java.util.Set<BlockPos> at4 = new java.util.HashSet<>();
            for (int x = 0; x < 7; x++) {
                BlockPos at = row.east(x);
                for (var p : c.voxelByEntity(at).parts)
                    if (p instanceof CablePart cp)
                        for (int[] j : cp.joints) {
                            int k = CableLinks.kind(j);
                            if (k != CableLinks.CONT && k != CableLinks.SPLICE && k != CableLinks.TOUCH) continue;
                            BlockPos tb = at.offset(j[2], j[3], j[4]);
                            boolean mineOld = old.get(at).contains(cp.id), targetOld = old.getOrDefault(tb, java.util.Set.of()).contains(j[5]);
                            if (mineOld == targetOld) continue;
                            BlockPos oldAt = mineOld ? at : tb;
                            if (joined && oldAt.equals(row.east(4))) at4.add(oldAt);
                            else out.append(at.toShortString()).append(" #").append(cp.id).append(' ').append(CableLinks.describe(j)).append("; ");
                        }
            }
            c.check(id() + (joined ? ": no joint to the old cables but at the join" : ": no joint between the old cables and the route"), out.isEmpty(), out.toString());
            if (joined) c.check(id() + ": joined at its first landing", !at4.isEmpty(), "");
        }
    }

    /** The joints of every cable piece in the block, as text, the implied ones marked. */
    static String joints(VoxelNode v) {
        if (v == null) return "no block";
        StringBuilder b = new StringBuilder();
        for (var p : v.parts)
            if (p instanceof CablePart c) {
                b.append('#').append(c.id).append('{');
                List<int[]> sorted = new ArrayList<>(c.joints);
                sorted.sort(java.util.Arrays::compare);
                for (int[] j : sorted) b.append(CableLinks.describe(j)).append("; ");
                b.append("} ");
            }
        return b.toString();
    }

    /** The layer's (not implied) CONT joints of the block's pieces toward the block at (dx, dy, dz). */
    static int laidConts(VoxelNode v, int dx, int dy, int dz) {
        int n = 0;
        if (v == null) return 0;
        for (var p : v.parts)
            if (p instanceof CablePart c)
                for (int[] j : c.joints)
                    if (!CableLinks.implied(j) && CableLinks.kind(j) == CableLinks.CONT && j[2] == dx && j[3] == dy && j[4] == dz) n++;
        return n;
    }

    /** No joint in these blocks points at a piece that isn't there (CONT, SPLICE, TOUCH targets). */
    static String dangling(TestContext c, List<BlockPos> at) {
        StringBuilder b = new StringBuilder();
        for (BlockPos p : at) {
            VoxelNode v = c.voxelByEntity(p);
            if (v == null) continue;
            for (var part : v.parts)
                if (part instanceof CablePart cp)
                    for (int[] j : cp.joints) {
                        int k = CableLinks.kind(j);
                        if (k != CableLinks.CONT && k != CableLinks.SPLICE && k != CableLinks.TOUCH) continue;
                        VoxelNode t = c.voxelByEntity(p.offset(j[2], j[3], j[4]));
                        if (t == null || t.partById(j[5]) == null) b.append(p.toShortString()).append(" #").append(cp.id).append(' ').append(CableLinks.describe(j)).append("; ");
                    }
        }
        return b.toString();
    }

    /** Every joint of the cable pieces in these blocks, as text (to compare states). */
    static String allJoints(TestContext c, List<BlockPos> at) {
        StringBuilder b = new StringBuilder();
        for (BlockPos p : at) b.append(p.toShortString()).append(':').append(joints(c.voxelByEntity(p))).append(' ');
        return b.toString();
    }

    /**
     * A block of a laid run frozen out of the simulation (Stasis: NodeBase.simulationVeto), its neighbours reconnected,
     * then thawed: the neighbours keep their joints toward it while it is out, the check counts it as out of the
     * simulation rather than a problem, and after the thaw everything is as before.
     */
    static final class FrozenBoundary implements TestCase {
        String layErr, before = "", frozenState = "", thawed = "", frozenReport = "", thawedReport = "";
        boolean frozenOk, thawedOk, outCounted;

        public String id() {
            return "links_frozen_boundary";
        }

        public int width() {
            return 6;
        }

        public void build(TestContext c) {
            BlockPos o = c.at(0, 0, 0);
            int tier = CablePart.tierOf("Low Voltage Cable");
            var a = new CableRouter.End(o.getX() * 16L + 4, (o.getY() + 1) * 16L, (o.getZ() + 1) * 16L + 8, 0, -1);
            var b = new CableRouter.End((o.getX() + 4) * 16L + 12, (o.getY() + 1) * 16L, (o.getZ() + 1) * 16L + 8, 0, -1);
            layErr = CablePlacer.routeAndLayForTests(c.level(), tier, a, b);
            List<BlockPos> run = new ArrayList<>();
            for (int x = 0; x < 5; x++) run.add(c.at(x, 1, 1));
            VoxelNode mid = c.voxelByEntity(c.at(2, 1, 1)), left = c.voxelByEntity(c.at(1, 1, 1)), right = c.voxelByEntity(c.at(3, 1, 1));
            if (mid == null || left == null || right == null) return;
            // let every block connect first (new blocks connect when their block entity loads)
            for (BlockPos p : run) {
                VoxelNode v = c.voxelByEntity(p);
                if (v != null && !v.isAdded()) v.connect();
            }
            before = allJoints(c, run);
            var was = mods.eln.node.NodeBase.simulationVeto;
            try {
                mods.eln.node.NodeBase.simulationVeto = n -> n == mid;
                mid.reconnect();
                left.reconnect();
                right.reconnect();
                frozenState = allJoints(c, run);
                List<VoxelNode> scope = new ArrayList<>();
                for (BlockPos p : run) if (c.voxelByEntity(p) != null) scope.add(c.voxelByEntity(p));
                var rep = mods.eln.node.voxel.CableVerify.verify(scope);
                frozenOk = rep.ok() && !mid.isAdded();
                outCounted = rep.excludedBlocks() == 1 && rep.unjoinedToAbsent() == 0;
                frozenReport = rep.summary() + " " + String.join("; ", rep.problems());
            } finally {
                mods.eln.node.NodeBase.simulationVeto = was;
            }
            mid.connect();
            left.reconnect();
            right.reconnect();
            thawed = allJoints(c, run);
            List<VoxelNode> scope = new ArrayList<>();
            for (BlockPos p : run) if (c.voxelByEntity(p) != null) scope.add(c.voxelByEntity(p));
            var rep = mods.eln.node.voxel.CableVerify.verify(scope);
            thawedOk = rep.ok() && mid.isAdded();
            thawedReport = rep.summary() + " " + String.join("; ", rep.problems());
        }

        public void measure(TestContext c) {
            c.check("frozen: the run was laid", layErr == null, String.valueOf(layErr));
            c.check("frozen: with the middle block out, the joints match and nothing is a problem", frozenOk, frozenReport);
            c.check("frozen: the frozen block is counted as out, no end meets it unjoined", outCounted, frozenReport);
            c.check("frozen: the neighbours keep their joints toward it", frozenState.equals(before), "before " + before + " | frozen " + frozenState);
            c.check("frozen: thawed, the joints match again", thawedOk, thawedReport);
            c.check("frozen: thawed, every joint is as before", thawed.equals(before), "before " + before + " | thawed " + thawed);
        }
    }

    /**
     * A device put at a laid run's free end trims the last piece (DevicePlacer.trim): the joint from the block before it
     * follows the trimmed piece. A piece of the run burnt and repaired keeps the layer's joints, both ways.
     */
    static final class TrimBurnRepair implements TestCase {
        String layErr, trimErr, danglingAfterTrim = "", trimmedJoints = "", burnt = "", repaired = "", trimmedShape = "";
        int contsToTrimmed = -1, laidBeforeBurn = -1, laidWhileBurnt = -1, laidAfterRepair = -1;

        public String id() {
            return "links_trim_burn_repair";
        }

        public int width() {
            return 6;
        }

        public void build(TestContext c) {
            BlockPos o = c.at(0, 0, 0);
            int tier = CablePart.tierOf("Low Voltage Cable");
            // a run on the floor from block x 0 to the middle of block x 3 (its end in the block, free)
            var a = new CableRouter.End(o.getX() * 16L + 4, (o.getY() + 1) * 16L, (o.getZ() + 1) * 16L + 8, 0, -1);
            var b = new CableRouter.End((o.getX() + 3) * 16L + 8, (o.getY() + 1) * 16L, (o.getZ() + 1) * 16L + 8, 0, -1);
            layErr = CablePlacer.routeAndLayForTests(c.level(), tier, a, b);
            VoxelNode end = c.voxelByEntity(c.at(3, 1, 1));
            if (end != null) {
                var stack = VoxelDeviceCases.desc("Voltage Probe").newItemStack();
                trimErr = end.placeAnywhere(stack, Direction.YN, 9.5 / 16, 0.5 / 16, 8.0 / 16, c.player());
            }
            List<BlockPos> run = new ArrayList<>();
            for (int x = 0; x < 4; x++) run.add(c.at(x, 1, 1));
            danglingAfterTrim = dangling(c, run);
            VoxelNode before = c.voxelByEntity(c.at(2, 1, 1));
            contsToTrimmed = laidConts(before, 1, 0, 0);
            trimmedJoints = joints(end);
            trimmedShape = shapes(end);
            // burn the middle block's piece, then repair it
            VoxelNode mid = c.voxelByEntity(c.at(1, 1, 1));
            laidBeforeBurn = laidConts(mid, 1, 0, 0) + laidConts(mid, -1, 0, 0);
            CablePart piece = null;
            if (mid != null) for (var part : mid.parts) if (part instanceof CablePart cp) piece = cp;
            if (piece != null && mid.burnableOf(piece) != null) {
                mid.burnableOf(piece).burn(mods.eln.sim.process.destruct.FailureCause.OVERHEAT, mods.eln.sim.process.destruct.Failure.Kind.CABLE);
                laidWhileBurnt = laidConts(mid, 1, 0, 0) + laidConts(mid, -1, 0, 0)
                    + laidConts(c.voxelByEntity(c.at(0, 1, 1)), 1, 0, 0) + laidConts(c.voxelByEntity(c.at(2, 1, 1)), -1, 0, 0);
                burnt = joints(mid);
                if (mid.burnableOf(piece) != null) mid.burnableOf(piece).repair();
                laidAfterRepair = laidConts(mid, 1, 0, 0) + laidConts(mid, -1, 0, 0)
                    + laidConts(c.voxelByEntity(c.at(0, 1, 1)), 1, 0, 0) + laidConts(c.voxelByEntity(c.at(2, 1, 1)), -1, 0, 0);
                repaired = joints(mid);
            }
        }

        public void measure(TestContext c) {
            c.check("trim: the run was laid", layErr == null, String.valueOf(layErr));
            c.check("trim: a Voltage Probe went on its free end", trimErr == null, String.valueOf(trimErr));
            c.check("trim: no joint points at the replaced piece", danglingAfterTrim.isEmpty(), danglingAfterTrim);
            c.check("trim: the block before keeps the layer's joint to the trimmed piece", contsToTrimmed == 1, contsToTrimmed + "; end block: " + trimmedJoints);
            c.check("trim: the trimmed piece keeps its shape, capped at the device", trimmedShape.equals("capped"), trimmedShape);
            c.check("burn: the middle piece held the layer's joints both ways", laidBeforeBurn == 2, String.valueOf(laidBeforeBurn));
            c.check("burn: burnt, it and its neighbours keep them", laidWhileBurnt == 4, laidWhileBurnt + ": " + burnt);
            c.check("burn: repaired, still", laidAfterRepair == 4, laidAfterRepair + ": " + repaired);
        }
    }

    /** "capped" if every cable piece in v has a shape (CablePart.shape) with an END ring (a capped end); else what each
     *  has. */
    static String shapes(VoxelNode v) {
        if (v == null) return "no node";
        List<String> out = new ArrayList<>();
        boolean ok = true;
        for (var part : v.parts)
            if (part instanceof CablePart cp) {
                var sl = mods.eln.node.voxel.CableShape.decode(cp.shape);
                long ends = sl == null ? 0 : sl.chains().stream().flatMap(List::stream).filter(r -> r.kind() == mods.eln.node.voxel.CableShape.END).count();
                ok &= ends > 0;
                out.add(sl == null ? "no shape" : sl.chains().size() + " chains, " + ends + " ends");
            }
        return ok && !out.isEmpty() ? "capped" : out.toString();
    }

    static final class LaidCutBroken implements TestCase {
        String layErr, laidBefore = "", cutErr, afterCut = "", afterBreak = "", cutShape = "", emptyAfterBreak = "";
        int contsBefore, contsAfterCut, leftToBroken = -1;

        public String id() {
            return "links_laid_cut_broken";
        }

        public int width() {
            return 6;
        }

        public void build(TestContext c) {
            BlockPos o = c.at(0, 0, 0);
            int tier = CablePart.tierOf("Low Voltage Cable");
            // a straight run on the floor through blocks x 0..4 at z 1
            var a = new CableRouter.End(o.getX() * 16L + 4, (o.getY() + 1) * 16L, (o.getZ() + 1) * 16L + 8, 0, -1);
            var b = new CableRouter.End((o.getX() + 4) * 16L + 12, (o.getY() + 1) * 16L, (o.getZ() + 1) * 16L + 8, 0, -1);
            layErr = CablePlacer.routeAndLayForTests(c.level(), tier, a, b);
            VoxelNode mid = c.voxelByEntity(c.at(2, 1, 1));
            laidBefore = joints(mid);
            contsBefore = laidConts(mid, 1, 0, 0) + laidConts(mid, -1, 0, 0);
            // a relay in line in the middle block (DevicePlacer cuts the piece in two)
            if (mid != null) {
                var stack = VoxelDeviceCases.desc("Low Voltage Relay").newItemStack();
                cutErr = mid.placeAnywhere(stack, Direction.YN, 0.55, 0, 0.5, c.player());
            }
            afterCut = joints(mid);
            cutShape = shapes(mid);
            contsAfterCut = laidConts(mid, 1, 0, 0) + laidConts(mid, -1, 0, 0);
            // break the last block's piece: the block before it keeps no joint to it. The piece before it stands in for one
            // whose share of the shape the broken piece drew (an empty slice, as a short piece at a corner can have): it
            // is drawn from its boxes from then on, not left drawing nothing
            VoxelNode last = c.voxelByEntity(c.at(4, 1, 1));
            CablePart standIn = null;
            VoxelNode prev = c.voxelByEntity(c.at(3, 1, 1));
            if (prev != null) for (var part : prev.parts) if (part instanceof CablePart cp) standIn = cp;
            if (standIn != null) standIn.shape = new int[]{1, 0, 0};
            if (last != null)
                for (int i = last.parts.size() - 1; i >= 0; i--)
                    if (last.parts.get(i) instanceof CablePart) {
                        if (last.removePart(i, false)) last.removeEmptyBlock();
                        break;
                    }
            VoxelNode before = c.voxelByEntity(c.at(3, 1, 1));
            leftToBroken = laidConts(before, 1, 0, 0);
            afterBreak = joints(before);
            emptyAfterBreak = standIn == null ? "no piece before" : standIn.shape == null ? "" : java.util.Arrays.toString(standIn.shape);
        }

        public void measure(TestContext c) {
            c.check("links: the run was laid", layErr == null, String.valueOf(layErr));
            c.check("links: the middle block's piece holds the layer's joints to both neighbours", contsBefore == 2, contsBefore + ": " + laidBefore);
            c.check("links: a relay went in line on it", cutErr == null, String.valueOf(cutErr));
            c.check("links: the cut's pieces took over the joints to both neighbours", contsAfterCut == 2, contsAfterCut + ": " + afterCut);
            c.check("links: each cut piece keeps its shape, capped at the device", cutShape.equals("capped"), cutShape);
            c.check("links: no joint points at a broken piece", leftToBroken == 0, leftToBroken + ": " + afterBreak);
            c.check("links: a piece the broken one drew for is drawn from its boxes", emptyAfterBreak.isEmpty(), emptyAfterBreak);
            List<VoxelNode> scope = new ArrayList<>();
            for (int x = 0; x < 5; x++) {
                VoxelNode v = c.voxelByEntity(c.at(x, 1, 1));
                if (v != null) scope.add(v);
            }
            var rep = mods.eln.node.voxel.CableVerify.verify(scope);
            c.check("links: the joints match the network after it all", rep.ok(), rep.summary() + " " + String.join("; ", rep.problems()));
        }
    }
}
