package mods.eln.gametest.cases;

import mods.eln.Eln;
import mods.eln.bed.Bed;
import mods.eln.bed.BedCompanion;
import mods.eln.bed.PlotGrid;
import mods.eln.bed.Plots;
import mods.eln.bed.CarriedBed;
import mods.eln.trailer.Trailer;
import mods.eln.registry.ElnRegistry;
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

/** The deck of a parked trailer: what stands on it, by a player's own clicks. (Towing: TrailerCases.) */
public final class TrailerBedCases {
    private TrailerBedCases() {
    }

    public static void addTo(List<TestCase> l) {
        l.add(new MaceratorOnBed());
        l.add(new SafeBed());
    }

    /** A trailer standing here, its plot loaded (tests run faster than chunks load). */
    static Trailer spawn(TestContext c, BlockPos at, float yaw) {
        Trailer t = ElnRegistry.QUAD_BIKE_TRAILER_ENTITY.get().create(c.level(), EntitySpawnReason.COMMAND);
        Vec3 p = Vec3.atBottomCenterOf(at);
        t.snapTo(p.x, p.y, p.z, yaw, 0);
        c.level().addFreshEntity(t);
        c.after(5, () -> {
            var chunk = PlotGrid.chunk(t.carried().bed().plot);
            c.level().getChunk(chunk.x(), chunk.z());
        });
        return t;
    }

    static final class MaceratorOnBed implements TestCase {
        private static final float YAW = 33;
        Trailer bed;
        BlockPos on;

        public String name() {
            return "trailer bed macerator at an odd angle";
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

        public int floorDepth() {
            return 24;
        }

        public int ticks() {
            return 320;
        }

        public void build(TestContext c) {
            bed = spawn(c, c.at(6, 1, 6), YAW);
            c.after(20, () -> place(c));
        }

        private void place(TestContext c) {
            Bed b = bed.carried().bed();
            BlockPos a = PlotGrid.anchor(b.plot);
            c.check("a floor", c.level().getBlockState(a).is(Plots.FLOOR.get()), c.level().getBlockState(a) + "");
            on = a.above();
            Vec3 top = Vec3.atBottomCenterOf(on), really = BedCompanion.place(c.level(), top.x, top.y, top.z);
            c.check("beside the deck's middle, on its top", Math.abs(really.distanceTo(bed.position().add(0, 1, 0)) - 0.5) < 1e-6, really + " " + bed.position());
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
            if (!PlotGrid.inRoom(source)) source = cable.relative(m.front.toEnumFacing());
            c.placeSix(Wp10aCases.LV_CABLE, cable);
            c.setVolts((ElectricalSourceElement) c.placeSix(Ids.six("Electrical Source"), source), 50);
            BlockPos k = a.offset(-1, 0, PlotGrid.MIN_Z), k2 = a.offset(0, 0, PlotGrid.MIN_Z);
            c.withPlayerAt(p, really.add(0, 0.5, 0), 20, 90, () -> {
                var h = mods.eln.node.voxel.SightLine.pick(p, 4) instanceof net.minecraft.world.phys.BlockHitResult b2 ? b2 : null;
                c.check("a kit's preview sees the deck's block under the crosshair", h != null && h.getBlockPos().equals(on), h == null ? "none" : h.getBlockPos() + "");
                Vec3 eye = mods.eln.bed.BedView.near(c.level(), Vec3.atCenterOf(on), p.getEyePosition());
                c.check("... from over it", Math.abs(eye.x - top.x) < 1e-5 && Math.abs(eye.z - top.z) < 1e-5 && eye.y > on.getY() + 1, eye + "");
            });
            c.forgetRoutes(p);
            c.withPlayerAt(p, really.add(1.5, 0, 0.5), YAW, 0, () -> c.holding(mods.eln.node.voxel.CableKitItem.kit(4,
                new mods.eln.node.voxel.CableSpec(6, mods.eln.node.voxel.CableSpec.preset(4).colour()), 64), q -> {
                    c.rightClick(q, k, Direction.UP, Vec3.atCenterOf(k).add(0, 0.5, 0));
                    c.check("a kit's route starts on the deck", mods.eln.node.voxel.RoutePlacer.active(q.getUUID()), "");
                    BlockPos ground = c.at(9, 0, 6);
                    c.rightClick(q, ground, Direction.UP, Vec3.atCenterOf(ground).add(0, 0.5, 0));
                    c.check("it can't lead off the deck, and goes on", mods.eln.node.voxel.RoutePlacer.active(q.getUUID()) && mods.eln.node.voxel.RoutePlacer.waypoints(q.getUUID()) == 0,
                        mods.eln.node.voxel.RoutePlacer.waypoints(q.getUUID()) + "");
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
            Trailer again = ElnRegistry.QUAD_BIKE_TRAILER_ENTITY.get().create(c.level(), EntitySpawnReason.LOAD);
            again.setId(bed.getId());
            again.setUUID(java.util.UUID.randomUUID());
            again.snapTo(bed.position(), YAW, 0);
            again.onAddedToLevel();
            CarriedBed.followAll(c.level());
            c.check("an entity with an old one's id gets its bed too", again.carried().bed() != null, "");
            again.onRemovedFromLevel();
            CarriedBed.followAll(c.level());
            bed.discard();
        }
    }

    /** What keeps a load, and the world round it, safe: the plot's bounds, what comes out of it, and what may not go in. */
    static final class SafeBed implements TestCase {
        Trailer bed;
        BlockPos a;
        int items;

        public String name() {
            return "trailer bed keeps its load safe";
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

        public int floorDepth() {
            return 24;
        }

        public int ticks() {
            return 120;
        }

        private static List<net.minecraft.world.entity.item.ItemEntity> items(TestContext c, Vec3 at) {
            return c.level().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(at, at).inflate(5));
        }

        public void build(TestContext c) {
            bed = spawn(c, c.at(6, 1, 6), 50);
            c.after(20, () -> {
                a = PlotGrid.anchor(bed.carried().bed().plot);
                use(c);
            });
        }

        private void use(TestContext c) {
            var l = c.level();
            Bed b = bed.carried().bed();
            for (var w : l.getServer().getAllLevels()) c.check("room for a load in " + w.dimension().identifier(), !w.isOutsideBuildHeight(a) && !w.isOutsideBuildHeight(a.above(PlotGrid.HEIGHT + 1)), w.getMaxY() + "");
            c.check("no land in the plot", l.getBlockState(a.below()).isAir() && l.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR, a.getX() + 5, a.getZ() + 5) == l.getMinY(),
                l.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR, a.getX() + 5, a.getZ() + 5) + "");
            c.check("empty", Plots.isEmpty(l, b.plot) && Plots.untouched(l, b.plot), "");
            int floor = 0, edge = 0, board = 0;
            for (BlockPos p : PlotGrid.shell(b.plot)) {
                if (l.getBlockState(p).is(Plots.FLOOR.get())) floor++;
                if (l.getBlockState(p).is(Plots.EDGE.get())) edge++;
                if (l.getBlockState(p).is(Plots.BOARD.get())) board++;
            }
            c.check("a 3 x 4 floor in edges on every side but below, and the socket in the headboard", floor == 12 && board == 2 && edge == 5 * 6 * 5 - 12 - 36 - 3 && !l.getBlockState(mods.eln.trailer.HeadboardSocket.at(b.plot)).isAir(), floor + " " + edge + " " + board);
            var p = c.player();
            BlockPos side = a.offset(PlotGrid.HALF_X, 1, 0), chest = a.offset(0, 1, 0);
            c.withPlayerAt(p, bed.position().add(0, 0, 2), 180, 0, () -> {
                c.holding(new ItemStack(Items.STONE), q -> c.rightClick(q, side.below(), Direction.UP, Vec3.atBottomCenterOf(side)));
                c.check("stone on the deck", l.getBlockState(side).is(net.minecraft.world.level.block.Blocks.STONE), l.getBlockState(side) + "");
                c.check("no longer empty", !Plots.isEmpty(l, b.plot) && !Plots.untouched(l, b.plot), "");
                c.holding(new ItemStack(Items.STONE), q -> c.rightClick(q, side, Direction.EAST, Vec3.atCenterOf(side).add(0.5, 0, 0)));
                c.check("none past its edge", l.getBlockState(side.east()).is(Plots.EDGE.get()), l.getBlockState(side.east()) + "");
                java.util.function.BiPredicate<net.minecraft.world.item.Item, Direction> refused = (i, d) -> mods.eln.bed.BedRules.refuses(p, side, new ItemStack(i), net.minecraft.world.InteractionHand.MAIN_HAND, d, false) != null;
                c.check("no water, no dragon egg", refused.test(Items.WATER_BUCKET, Direction.UP) && refused.test(Items.DRAGON_EGG, Direction.UP) && !refused.test(Items.STONE, Direction.UP), "");
                c.check("nothing under the floor or against the outside of the edges", mods.eln.bed.BedRules.refuses(p, side.below(), ItemStack.EMPTY, net.minecraft.world.InteractionHand.MAIN_HAND, Direction.DOWN, false) != null
                    && mods.eln.bed.BedRules.refuses(p, side.east(), ItemStack.EMPTY, net.minecraft.world.InteractionHand.MAIN_HAND, Direction.EAST, false) != null, "");
                c.holding(new ItemStack(Items.TNT), q -> c.rightClick(q, side, Direction.UP, Vec3.atCenterOf(side).add(0, 0.5, 0)));
                c.check("no TNT on it", l.getBlockState(side.above()).isAir(), l.getBlockState(side.above()) + "");
                b.setOpen(l, false);
                c.holding(new ItemStack(Items.STONE), q -> c.rightClick(q, side, Direction.UP, Vec3.atCenterOf(side).add(0, 0.5, 0)));
                c.check("nor anything on the move", l.getBlockState(side.above()).isAir(), "");
                b.setOpen(l, true);
            });
            // past the world's border (Incognito's), where the server refuses clicks and digging (mayInteract)
            var border = l.getWorldBorder();
            double size = border.getSize();
            border.setSize(50000);
            b.ownedBy(p.getUUID());   // (this trailer stands past the border itself, where only its owner may)
            try {
                BlockPos far = new BlockPos(40000, a.getY(), 40000);
                c.check("the border stops clicks out there, but not on a trailer", !l.mayInteract(p, far) && l.mayInteract(p, side), l.mayInteract(p, far) + " " + l.mayInteract(p, side));
                l.setBlockAndUpdate(side, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                boolean broke = c.withPlayerAt(p, bed.position().add(0, 0, 2), 180, 0, () -> c.inGameMode(p, net.minecraft.world.level.GameType.CREATIVE, () -> {
                    p.gameMode.handleBlockBreakAction(side, net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, Direction.UP, l.getMaxY(), 0);
                    return l.getBlockState(side).isAir();
                }));
                c.check("... nor breaking", broke, "");
            } finally {
                border.setSize(size);
                b.ownedBy(null);
            }
            // a full chest broken: its things come out at the trailer
            l.setBlockAndUpdate(chest, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
            if (l.getBlockEntity(chest) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity e) e.setItem(3, new ItemStack(Items.DIAMOND, 5));
            l.destroyBlock(chest, true);
            for (var e : items(c, bed.position())) if (e.getItem().is(Items.DIAMOND) || e.getItem().is(Items.CHEST)) items += e.getItem().getCount();
            c.check("the chest and its diamonds at the trailer", items == 6, items + "");
            c.check("... and none in the plot", items(c, Vec3.atCenterOf(chest)).isEmpty(), items(c, Vec3.atCenterOf(chest)) + "");
            // sand with nothing under it, and lit TNT
            l.setBlockAndUpdate(chest.above(), net.minecraft.world.level.block.Blocks.SAND.defaultBlockState());
            c.check("no lit TNT", !l.addFreshEntity(new net.minecraft.world.entity.item.PrimedTnt(l, chest.getX(), chest.getY(), chest.getZ(), null)), "");
            // what a device feels is where the trailer stands
            BlockPos real = BedCompanion.place(l, side);
            c.check("... beside the trailer", real.closerToCenterThan(bed.position(), 4), real + "");
            c.check("its warmth", mods.eln.sim.Ambient.celsius(l, side) == mods.eln.sim.Ambient.celsius(l, real), "");
            var had = mods.eln.misc.Utils.windSource;
            BlockPos[] asked = new BlockPos[1];
            mods.eln.misc.Utils.windSource = (w, q) -> {
                asked[0] = q;
                return 7;
            };
            try {
                mods.eln.misc.Utils.getWind(new Coordonate(side, l), 0);
            } finally {
                mods.eln.misc.Utils.windSource = had;
            }
            c.check("its wind", real.equals(asked[0]), asked[0] + "");
        }

        public void measure(TestContext c) {
            boolean sand = items(c, bed.position()).stream().anyMatch(e -> e.getItem().is(Items.SAND));
            c.check("falling sand came out as an item", sand && c.level().getBlockState(a.offset(0, 2, 0)).isAir(), c.level().getBlockState(a.offset(0, 1, 0)) + "");
            for (var e : items(c, bed.position())) e.discard();
            for (BlockPos p : PlotGrid.room(bed.carried().bed().plot)) c.level().removeBlock(p, false);
            c.check("empty again", Plots.isEmpty(c.level(), bed.carried().bed().plot), "");
            bed.discard();
        }
    }
}
