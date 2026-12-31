package mods.eln.gametest.cases;

import mods.eln.Eln;
import mods.eln.bed.Bed;
import mods.eln.bed.BedCompanion;
import mods.eln.bed.PlotGrid;
import mods.eln.bed.TrailerBed;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.misc.Coordonate;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.sixnode.electricalsource.ElectricalSourceElement;
import mods.eln.transparentnode.electricalmachine.ElectricalMachineElement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** The test bed (board #122): a macerator on a deck at an odd angle, by a player's own click. */
public final class TrailerBedCases {
    private TrailerBedCases() {
    }

    public static void addTo(List<TestCase> l) {
        l.add(new MaceratorOnBed());
    }

    static final class MaceratorOnBed implements TestCase {
        private static final float YAW = 33, PITCH = 8;
        TrailerBed bed;
        BlockPos on;

        public String name() {
            return "trailer bed macerator at an odd angle";
        }

        public int width() {
            return 6;
        }

        public int ticks() {
            return 320;
        }

        public void build(TestContext c) {
            bed = TrailerBed.TYPE.get().create(c.level(), EntitySpawnReason.COMMAND);
            Vec3 at = Vec3.atBottomCenterOf(c.at(3, 1, 1));
            bed.snapTo(at.x, at.y, at.z, YAW, PITCH);
            c.level().addFreshEntity(bed);
            // (tests run faster than chunks load: its plot at once)
            c.after(5, () -> {
                var chunk = PlotGrid.chunk(bed.bed().plot);
                c.level().getChunk(chunk.x(), chunk.z());
            });
            c.after(20, () -> place(c));
        }

        private void place(TestContext c) {
            Bed b = bed.bed();
            BlockPos a = PlotGrid.anchor(b.plot);
            c.check("a deck", c.level().getBlockState(a).is(net.minecraft.world.level.block.Blocks.SMOOTH_STONE), c.level().getBlockState(a) + "");
            on = a.above();
            Vec3 top = Vec3.atBottomCenterOf(on), really = BedCompanion.place(c.level(), top.x, top.y, top.z);
            c.check("its middle's top is a block along its own up", Math.abs(really.distanceTo(bed.position()) - 1) < 1e-6 && really.y < bed.getY() + 1, really + " " + bed.position());
            Vec3 back = b.logicalPose().transformPositionInverse(really);
            c.check("... and back", back.distanceTo(top) < 1e-5, back + " " + top);
            var p = c.player();
            // standing off the deck's side, facing along it: on the deck that is due south
            c.withPlayerAt(p, really.add(1.5, 0, 0.5), YAW, 0, () -> {
                c.check("in reach", p.isWithinBlockInteractionRange(a, 1), "");
                c.check("near, for a screen", p.distanceToSqr(on.getX() + 0.5, on.getY() + 0.5, on.getZ() + 0.5) < 16, p.distanceToSqr(Vec3.atCenterOf(on)) + "");
                c.check("near, for a node", new Coordonate(on, c.level()).distanceTo(p) < 6, new Coordonate(on, c.level()).distanceTo(p) + "");
                c.holding(Eln.transparentNodeItem.getDescriptor(33 << 6).newItemStack(1), q -> c.rightClick(q, a, Direction.UP, top));
                c.check("the player looks as before", p.getYRot() == YAW && p.getXRot() == 0, "");
            });
            var border = new net.minecraft.world.level.border.WorldBorder();
            border.setSize(50000);
            c.check("past a small world border, but not shut out", border.isWithinBounds(on) && !border.isWithinBounds(new BlockPos(30000, 64, 0)), "");
            c.withPlayerAt(p, really.add(12, 0, 0), YAW, 0, () -> c.check("out of reach from afar", !p.isWithinBlockInteractionRange(a, 1), ""));
            if (!(c.nodeAt(on) instanceof TransparentNode n && n.element instanceof ElectricalMachineElement m)) {
                c.check("the macerator stands", false, c.level().getBlockState(on) + "");
                return;
            }
            c.check("it faces the player on the deck", m.front == mods.eln.misc.Direction.ZN, m.front + "");
            BlockPos cable = on.relative(m.front.left().toEnumFacing()), source = cable.relative(m.front.left().toEnumFacing());
            // (the deck is three wide: the source goes behind the cable instead)
            if (c.level().getBlockState(source.below()).isAir()) source = cable.relative(m.front.toEnumFacing());
            c.placeSix(Wp10aCases.LV_CABLE, cable);
            c.setVolts((ElectricalSourceElement) c.placeSix(Ids.six("Electrical Source"), source), 50);
            BlockPos k = a.offset(-1, 0, 2), k2 = a.offset(0, 0, 2);
            c.forgetRoutes(p);
            c.withPlayerAt(p, really.add(1.5, 0, 0.5), YAW, 0, () -> c.holding(mods.eln.node.voxel.CableKitItem.kit(4,
                new mods.eln.node.voxel.CableSpec(6, mods.eln.node.voxel.CableSpec.preset(4).colour()), 64), q -> {
                    c.rightClick(q, k, Direction.UP, Vec3.atCenterOf(k).add(0, 0.5, 0));
                    c.check("a kit's route starts on the deck", mods.eln.node.voxel.RoutePlacer.active(q.getUUID()), "");
                    c.rightClick(q, k2, Direction.UP, Vec3.atCenterOf(k2).add(0, 0.5, 0));
                    c.rightClick(q, k2, Direction.UP, Vec3.atCenterOf(k2).add(0, 0.5, 0));   // (the same spot again: the route ends there)
                    return null;
                }));
            c.check("... and lays cable there", c.voxelAt(k.above()) != null || c.voxelAt(k2.above()) != null, c.level().getBlockState(k.above()) + "");
            c.forgetRoutes(p);
            m.getInventory().setItem(m.inSlotId, new ItemStack(Items.COPPER_INGOT));
            m.getInventory().setChanged();
        }

        public void measure(TestContext c) {
            if (on != null && c.nodeAt(on) instanceof TransparentNode n && n.element instanceof ElectricalMachineElement m) {
                ItemStack out = m.getInventory().getItem(m.outSlotId);
                c.check("it ground the ingot", out.getItem() == Eln.findItemStack("Copper Dust").getItem(), out + " in " + m.getInventory().getItem(m.inSlotId));
            } else c.check("the macerator is still there", false, "");
            // the same bed with its old entity's id, as a client has it after a reconnect
            TrailerBed again = TrailerBed.TYPE.get().create(c.level(), EntitySpawnReason.LOAD);
            again.setId(bed.getId());
            again.setUUID(java.util.UUID.randomUUID());
            again.snapTo(bed.position(), YAW, PITCH);
            again.onAddedToLevel();
            TrailerBed.followAll(c.level());
            c.check("an entity with an old one's id gets its bed too", again.bed() != null, "");
            again.onRemovedFromLevel();
            TrailerBed.followAll(c.level());
            bed.discard();
        }
    }
}
