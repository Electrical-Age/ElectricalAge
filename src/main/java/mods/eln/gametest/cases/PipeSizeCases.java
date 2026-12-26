package mods.eln.gametest.cases;

import mods.eln.node.voxel.PipeSpec;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.Laying;
import mods.eln.node.voxel.PipeKitItem;
import mods.eln.node.voxel.PipePart;
import mods.eln.node.voxel.SafetyValvePart;
import mods.eln.node.voxel.ValvePart;
import mods.eln.node.voxel.VoxelNode;
import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * Pipe sizes (Baughn 2026-10-29): iron and alloy pipes drawn at a quarter of their old 4 and 6 voxels and taking 2 on
 * the grid; the large alloy pipe drawn and taking 6. Fittings saved before keep loading (their old widths mapped).
 */
public final class PipeSizeCases {
    private PipeSizeCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new Widths());
        cases.add(new SideBySide());
        cases.add(new OldFittingsLoad());
        cases.add(new LargeFittings());
        cases.add(new KitStock());
        cases.add(new Joins());
        cases.add(new Rings());
    }

    /**
     * Pipe kits hold stock and lay a size and wall set on them (Baughn 2026-12-05, the pipe bender): a voxel of size b
     * takes b^2 x wall of stock; old kits keep what they held (an alloy kit's voxels of size 1.5, the old large alloy
     * kit's of XL light); a pipe broken gives its stock back set to it; the Toolbag lays its chosen size from a metal's
     * stock.
     */
    static final class KitStock implements TestCase {
        public String id() {
            return "pipe_kit_stock";
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext ctx) {
        }

        public void measure(TestContext ctx) {
            var iron = PipeKitItem.kitVoxels(0, 160);
            mods.eln.node.voxel.PipeKitItem.setSpec(iron, new mods.eln.node.voxel.PipeSpec(2, false, false));
            var sup = mods.eln.node.voxel.KitSupply.of(iron);
            int before = sup.length();
            sup.take(10);
            ctx.check("kit stock: 160 of stock lays 40 voxels of size 2; 10 laid take 40", before == 40 && PipeKitItem.voxelsOf(iron) == 120
                && sup.spec().equals(new mods.eln.node.voxel.PipeSpec(2, false, false)), before + " / " + PipeKitItem.voxelsOf(iron));
            mods.eln.node.voxel.PipeKitItem.setSpec(iron, new mods.eln.node.voxel.PipeSpec(0.5, false, true));
            ctx.check("kit stock: set to 0.5 light, 120 lays 1200 voxels (0.1 a voxel)", mods.eln.node.voxel.KitSupply.of(iron).length() == 1200,
                "" + mods.eln.node.voxel.KitSupply.of(iron).length());
            // kits from before stock: their length was voxels of their own pipe
            var oldAlloy = new net.minecraft.world.item.ItemStack(mods.eln.registry.ElnRegistry.PIPE_KIT_ALLOY.get());
            net.minecraft.world.item.component.CustomData.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, oldAlloy, tag("kitLen", 16));
            var oldLarge = new net.minecraft.world.item.ItemStack(mods.eln.registry.ElnRegistry.PIPE_KIT_LARGE_ALLOY.get());
            net.minecraft.world.item.component.CustomData.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, oldLarge, tag("kitLen", 16));
            var conv = mods.eln.node.voxel.PipeKitItem.convertForTests(oldLarge);
            ctx.check("kit stock: an old alloy kit of a block holds a block of size 1.5 and lays it",
                PipeKitItem.length(oldAlloy) == 16 * 180 && mods.eln.node.voxel.KitSupply.of(oldAlloy).length() == 16, "" + PipeKitItem.length(oldAlloy));
            ctx.check("kit stock: an old large alloy kit of a block becomes an alloy kit of its stock set to XL light",
                conv.getItem() == mods.eln.registry.ElnRegistry.PIPE_KIT_ALLOY.get() && PipeKitItem.length(conv) == 16 * 1152
                    && mods.eln.node.voxel.PipeSpec.LARGE_ALLOY.equals(mods.eln.node.voxel.PipeKitItem.specOf(conv)), conv + " " + PipeKitItem.length(conv));
            var drop = mods.eln.node.voxel.PipeKitItem.forPipe(new mods.eln.node.voxel.PipeSpec(1.25, true, false), 16);
            ctx.check("kit stock: a block of 1.25 alloy pipe broken gives an alloy kit of its stock set to it",
                drop.getItem() == mods.eln.registry.ElnRegistry.PIPE_KIT_ALLOY.get() && PipeKitItem.length(drop) == 16 * 125
                    && new mods.eln.node.voxel.PipeSpec(1.25, true, false).equals(mods.eln.node.voxel.PipeKitItem.specOf(drop)), drop + " " + PipeKitItem.length(drop));
            ctx.check("kit stock: the old large kit, converted, still lays the block it held", mods.eln.node.voxel.KitSupply.of(conv).length() == 16,
                "" + mods.eln.node.voxel.KitSupply.of(conv).length());
            // laid once and broken a block at a time (each block its own piece), no spec gives back more than it took
            String gain = "";
            for (double size : new double[]{0.5, 0.75, 1, 1.25, 1.5, 2, mods.eln.node.voxel.PipeSpec.XL})
                for (boolean light : new boolean[]{false, true}) {
                    var spec = new mods.eln.node.voxel.PipeSpec(size, true, light);
                    var lay = mods.eln.node.voxel.PipeKitItem.kit(1, PipeKitItem.CAPACITY);
                    mods.eln.node.voxel.PipeKitItem.setSpec(lay, spec);
                    var sup2 = mods.eln.node.voxel.KitSupply.of(lay);
                    int had = PipeKitItem.length(lay), voxels = Math.min(16 * 64, sup2.length()) / 16 * 16;
                    sup2.take(voxels);
                    int taken = had - PipeKitItem.length(lay), back = voxels / 16 * PipeKitItem.length(mods.eln.node.voxel.PipeKitItem.forPipe(spec, 16));
                    if (back != taken || PipeKitItem.length(mods.eln.node.voxel.PipeKitItem.forPipe(spec, 3)) != 3 * spec.stockPerVoxel())
                        gain += " " + spec.name() + " " + taken + "->" + back;
                }
            ctx.check("kit stock: a route laid from a kit and cut a block (or 3 voxels) at a time gives back exactly what it took", gain.isEmpty(), gain);
            // the setting survives plates put in and a block unrolled
            var set = PipeKitItem.kitVoxels(0, 32);
            mods.eln.node.voxel.PipeKitItem.setSpec(set, new mods.eln.node.voxel.PipeSpec(2, false, false));
            var plates = mods.eln.Eln.findItemStack("Iron Plate");
            var topped = mods.eln.node.voxel.PipeKitRecipes.FromPlates.INSTANCE.assemble(net.minecraft.world.item.crafting.CraftingInput.of(3, 1,
                List.of(set.copy(), plates.copy(), plates.copy())));
            var unrollIn = net.minecraft.world.item.crafting.CraftingInput.of(1, 1, List.of(set.copy()));
            var rest = mods.eln.node.voxel.PipeKitRecipes.ToPlates.INSTANCE.getRemainingItems(unrollIn);
            var two = new mods.eln.node.voxel.PipeSpec(2, false, false);
            ctx.check("kit stock: a kit topped up with plates, or unrolled a plate, keeps its size",
                PipeKitItem.voxelsOf(topped) == 48 && two.equals(mods.eln.node.voxel.PipeKitItem.specOf(topped))
                    && PipeKitItem.voxelsOf(rest.get(0)) == 20 && two.equals(mods.eln.node.voxel.PipeKitItem.specOf(rest.get(0))),
                topped + " " + rest);
            // a lone kit's radial: the choice sets the pipe it lays; another metal's is refused
            var fp = ctx.listener();
            var held = PipeKitItem.kitVoxels(0, 64);
            fp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, held);
            mods.eln.node.voxel.ToolbagItem.choice(fp, mods.eln.node.voxel.ToolbagItem.CHOOSE,
                mods.eln.node.voxel.ToolbagItem.Kind.pipe(new mods.eln.node.voxel.PipeSpec(0.75, false, true)));
            var afterRight = mods.eln.node.voxel.PipeKitItem.specOf(fp.getMainHandItem());
            mods.eln.node.voxel.ToolbagItem.choice(fp, mods.eln.node.voxel.ToolbagItem.CHOOSE, mods.eln.node.voxel.ToolbagItem.Kind.pipe(mods.eln.node.voxel.PipeSpec.ALLOY));
            var afterWrong = mods.eln.node.voxel.PipeKitItem.specOf(fp.getMainHandItem());
            fp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            ctx.check("kit stock: a pipe kit's radial sets 0.75 light iron; an alloy choice leaves it",
                new mods.eln.node.voxel.PipeSpec(0.75, false, true).equals(afterRight) && afterRight.equals(afterWrong), afterRight + " / " + afterWrong);
            // a bare kit (the creative tab, a recipe's ingredient) has no custom data: named and described without a crash
            var bare = new net.minecraft.world.item.ItemStack(mods.eln.registry.ElnRegistry.PIPE_KIT_IRON.get());
            String bareName = bare.getHoverName().getString();
            var lines = new java.util.ArrayList<net.minecraft.network.chat.Component>();
            bare.getItem().appendHoverText(bare, net.minecraft.world.item.Item.TooltipContext.EMPTY, net.minecraft.world.item.component.TooltipDisplay.DEFAULT,
                lines::add, net.minecraft.world.item.TooltipFlag.NORMAL);
            ctx.check("kit stock: a bare iron kit is named and described", bareName.contains("iron") && !lines.isEmpty(), bareName + " / " + lines.size());
            var bag = ToolbagCases.bag(PipeKitItem.kitVoxels(0, 64), PipeKitItem.kitVoxels(1, 72));
            var kind = mods.eln.node.voxel.ToolbagItem.Kind.pipe(new mods.eln.node.voxel.PipeSpec(2, false, false));
            mods.eln.node.voxel.ToolbagItem.select(bag, kind);
            var bs = mods.eln.node.voxel.ToolbagItem.supply(bag);
            ctx.check("kit stock: a Toolbag set to size-2 iron lays 16 voxels from its 64 of iron stock (not the alloy)",
                bs != null && bs.length() == 16 && bs.spec().equals(new mods.eln.node.voxel.PipeSpec(2, false, false)), bs == null ? "none" : bs.length() + " " + bs.spec());
        }

        static net.minecraft.nbt.CompoundTag tag(String k, int v) {
            var t = new net.minecraft.nbt.CompoundTag();
            t.putInt(k, v);
            return t;
        }
    }

    static int across(PipePart p) {
        int[] b = p.boxes().get(0);
        return b[3] - b[0];   // (a pipe along z: its x extent)
    }

    /** Each tier's grid width and drawn width. */
    static final class Widths implements TestCase {
        public String id() {
            return "pipe_widths_per_tier";
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext ctx) {
        }

        public void measure(TestContext ctx) {
            int[] want = {2, 2, 6};
            double[] drawn = {1.0, 1.5, 6.0};
            for (int t = 0; t < 3; t++) {
                PipePart p = new PipePart(t, new int[]{8, 8, 0, 8, 8, 16});
                ctx.check("pipe " + PipePart.TIER_NAME[t] + ": " + want[t] + " voxels on the grid, drawn " + drawn[t],
                    across(p) == want[t] && p.drawn() == drawn[t], across(p) + " / " + p.drawn());
            }
            ctx.check("large alloy pipe: 16 x the alloy's area and volume, 32 x its conductance (d^2.5)",
                Math.abs(PipeSpec.LARGE_ALLOY.volumePerBlock() / PipeSpec.ALLOY.volumePerBlock() - 16) < 1e-6
                    && Math.abs(PipeSpec.LARGE_ALLOY.kPerBlock() / PipeSpec.ALLOY.kPerBlock() - 32) < 1e-6, "");
        }
    }

    /** In one block: iron pipes at 4 and 8 fit side by side (2 wide); large ones at 4 and 12 do, at 4 and 8 they don't. */
    static final class SideBySide implements TestCase {
        String iron, large, clash;

        public String id() {
            return "pipe_side_by_side_by_width";
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext ctx) {
            BlockPos a = ctx.at(2, 1, 1), b = ctx.at(5, 1, 1);
            iron = Laying.place(ctx.level(), a, new PipePart(0, new int[]{4, 8, 0, 4, 8, 16}), null);
            if (iron == null) iron = Laying.place(ctx.level(), a, new PipePart(0, new int[]{8, 8, 0, 8, 8, 16}), null);
            large = Laying.place(ctx.level(), b, new PipePart(2, new int[]{4, 8, 0, 4, 8, 16}), null);
            if (large == null) large = Laying.place(ctx.level(), b, new PipePart(2, new int[]{12, 8, 0, 12, 8, 16}), null);
            clash = Laying.place(ctx.level(), b, new PipePart(2, new int[]{8, 4, 0, 8, 4, 16}), null);
        }

        public void measure(TestContext ctx) {
            ctx.check("iron pipes 4 voxels apart fit", iron == null, "" + iron);
            ctx.check("large pipes at 4 and 12 fit", large == null, "" + large);
            ctx.check("a third large pipe between them doesn't", clash != null, "" + clash);
        }
    }

    /** A valve, safety valve and sensor saved with their old widths (4: iron, 6: alloy; no "g" key) load at 2. */
    static final class OldFittingsLoad implements TestCase {
        public String id() {
            return "pipe_old_fittings_load_with_new_widths";
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext ctx) {
        }

        public void measure(TestContext ctx) {
            var v = new ValvePart(8, 8, 8, 0, 6, ValvePart.ON_OFF);
            var t = new net.minecraft.nbt.CompoundTag();
            v.write(t);
            t.remove("g");
            t.putIntArray("at", new int[]{8, 8, 8, 0, 6});
            var old = (ValvePart) mods.eln.node.voxel.VoxelPart.load(withKind(t, ValvePart.KIND));
            var s = new SafetyValvePart(8, 8, 8, 1, 4, 10e5);
            var ts = new net.minecraft.nbt.CompoundTag();
            s.write(ts);
            ts.remove("g");
            var oldS = (SafetyValvePart) mods.eln.node.voxel.VoxelPart.load(withKind(ts, SafetyValvePart.KIND));
            var now = new ValvePart(8, 8, 8, 0, 6, ValvePart.ON_OFF);
            var tn = new net.minecraft.nbt.CompoundTag();
            now.write(tn);
            var kept = (ValvePart) mods.eln.node.voxel.VoxelPart.load(withKind(tn, ValvePart.KIND));
            ctx.check("an old alloy valve (6) loads at the alloy pipe's 2", old.bore == 2, "" + old.bore);
            ctx.check("an old iron safety valve (4) loads at 2", oldS.bore == 2, "" + oldS.bore);
            ctx.check("a large pipe's valve saved now (6, with the g key) stays 6", kept.bore == 6, "" + kept.bore);
        }

        static net.minecraft.nbt.CompoundTag withKind(net.minecraft.nbt.CompoundTag t, String kind) {
            if (!t.contains("kind")) t.putString("kind", kind);
            return t;
        }
    }

    /** A valve and a safety valve fit on a large pipe, and its fittings are sized to it. */
    static final class LargeFittings implements TestCase {
        String valve, safety;
        VoxelNode n;

        public String id() {
            return "pipe_large_fittings";
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext ctx) {
            BlockPos a = ctx.at(2, 1, 1), b = ctx.at(4, 1, 1);
            PipeCases.lay(ctx, a, 2, 8, 8, 0, 8, 8, 16);
            PipeCases.lay(ctx, b, 2, 8, 8, 0, 8, 8, 16);
            n = ctx.voxelByEntity(a);
            valve = n.addValve(8, 8, 8, ValvePart.ON_OFF);
            safety = ctx.voxelByEntity(b).addSafetyValveNear(0.5, 0.68, 0.5);   // (on its top: the 6-voxel pipe reaches to 11)
        }

        public void measure(TestContext ctx) {
            ValvePart v = null;
            for (var p : n.parts) if (p instanceof ValvePart vp) v = vp;
            ctx.check("a valve fits on a large pipe, sized to it", valve == null && v != null && v.bore == 6, valve + " " + (v == null ? "none" : v.bore));
            ctx.check("a safety valve fits on a large pipe", safety == null, "" + safety);
        }
    }

    /**
     * A route of each pipe size joins an old pipe of each size (an XL one onto an XL one was refused: "it crosses the pipe
     * it joins"): on its side, on its top, at its end inside a block and at one on a block's face; finishing there and
     * starting there. Nothing of it lies over the old pipe but at the junction, also when it leaves the pipe on one side and
     * goes on to the other (over it, or refused); a given route straight back across the pipe is refused.
     */
    static final class Joins implements TestCase {
        private static final double[] SIZES = {0.5, 1, 2, 4, PipeSpec.XL};
        private static final int Z = 4;
        final java.util.List<String[]> rows = new java.util.ArrayList<>();

        public String id() {
            return "pipe_join_every_size";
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

        public int ticks() {
            return 1;
        }

        public void build(TestContext c) {
            c.inGameMode(c.player(), net.minecraft.world.level.GameType.CREATIVE, () -> {
                for (int y = 1; y <= 2; y++) c.level().setBlockAndUpdate(c.at(3, y, 1), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                for (double old : SIZES)
                    for (double size : SIZES)
                        for (String where : new String[]{"side", "top", "end", "face", "across", "back"})
                            for (boolean start : new boolean[]{false, true}) if (start || !where.equals("across") && !where.equals("back")) join(c, old, size, where, start);
            });
        }

        private void join(TestContext c, double old, double size, String where, boolean start) {
            for (int x = 0; x < width(); x++)
                for (int y = 1; y < height(); y++)
                    for (int z = 0; z < depth(); z++) if (c.voxelByEntity(c.at(x, y, z)) != null) c.level().removeBlock(c.at(x, y, z), false);
            int endX = where.equals("face") ? 16 : 8;
            for (int b = 2; b <= 5; b++) {
                String err = Laying.place(c.level(), c.at(b, 1, Z), new PipePart(new PipeSpec(old, false, false), new int[]{b == 2 ? 8 : 0, 4, 8, b == 5 ? endX : 16, 4, 8}), null);
                if (err != null) throw new IllegalStateException("old pipe: " + err);
            }
            double r = old / 2 / 16;
            boolean end = where.equals("end") || where.equals("face"), top = where.equals("top");
            BlockPos run = c.at(end ? 5 : 3, 1, Z), far = end ? c.at(8, 0, Z) : top ? c.at(3, 2, 1) : c.at(3, 0, 7);
            var face = end ? net.minecraft.core.Direction.EAST : top ? net.minecraft.core.Direction.UP : net.minecraft.core.Direction.SOUTH;
            var onRun = net.minecraft.world.phys.Vec3.atLowerCornerOf(run).add(end ? endX / 16.0 : 0.5, 0.25 + (top ? r : 0), 0.5 + (top || end ? 0 : r));
            var up = net.minecraft.core.Direction.UP;
            var p = c.player();
            mods.eln.node.voxel.KitPreview.clearNoteForTests(p.getUUID());
            mods.eln.node.voxel.PipePlacer.forget(p.getUUID());
            var kit = PipeKitItem.kitVoxels(0, 160);
            PipeKitItem.setSpec(kit, new PipeSpec(size, false, false));
            var sup = mods.eln.node.voxel.KitSupply.of(kit);
            if (!start) c.kitClick(p, sup, far, false);
            c.kitClick(p, sup, run, face, onRun, false);
            if (where.equals("back")) {
                back(c, p, sup, run, PipeSpec.sizeLabel(size) + " from " + PipeSpec.sizeLabel(old));
                return;
            }
            if (start) c.kitClick(p, sup, far, false);
            if (where.equals("across")) c.kitClick(p, sup, far = c.at(4, 0, 1), false);
            if (start) c.kitClick(p, sup, far, false);
            boolean laid = !mods.eln.node.voxel.PipePlacer.active(p.getUUID());
            String note = laid ? "laid" : String.valueOf(mods.eln.node.voxel.KitPreview.lastNoteForTests(p.getUUID()));
            mods.eln.node.voxel.PipePlacer.forget(p.getUUID());
            String what = PipeSpec.sizeLabel(size) + (start ? " from " : " onto ") + PipeSpec.sizeLabel(old) + ", " + where;
            rows.add(new String[]{what, note, where.equals("across") && note.contains("crosses the pipe it joins") ? note : "laid"});
            rows.add(new String[]{what + ": clear of the old pipe but at the junction", over(c, new PipeSpec(old, false, false).grid() / 2, endX), ""});
        }

        /** A client's route out of the pipe on one side and back across it half a block on, clicked: no waypoint. */
        private void back(TestContext c, net.minecraft.server.level.ServerPlayer p, mods.eln.node.voxel.KitSupply sup, BlockPos run, String what) {
            long x = run.getX() * 16L + 8, y = run.getY() * 16L + 4, z = run.getZ() * 16L + 8;
            try {
                mods.eln.node.voxel.RouteSync.sendClickForTests(p, List.of(new long[]{x, y, z}, new long[]{x, y, z + 12}, new long[]{x + 4, y, z + 12}, new long[]{x + 4, y, z - 16}), 0);
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            BlockPos far = c.at(3, 0, Z - 1);
            c.kitClick(p, sup, far, net.minecraft.core.Direction.UP, net.minecraft.world.phys.Vec3.atLowerCornerOf(far).add(0.75, 1, 0.5), false);
            String note = String.valueOf(mods.eln.node.voxel.KitPreview.lastNoteForTests(p.getUUID()));
            rows.add(new String[]{what + ", back across it: " + note, String.valueOf(note.contains("it crosses the pipe it joins")), "true"});
            mods.eln.node.voxel.PipePlacer.forget(p.getUUID());
        }

        /** The new pieces' voxels in the old pipe's, more than 4 from a junction (or from its end on a face): the first, or "". */
        private String over(TestContext c, int half, int endX) {
            for (int b = 2; b <= 5; b++) {
                VoxelNode n = c.voxelByEntity(c.at(b, 1, Z));
                if (n == null) return "the old pipe is gone";
                int from = b == 2 ? 8 : 0, to = b == 5 ? endX : 16;
                java.util.List<int[]> at = new java.util.ArrayList<>();
                if (endX == 16 && b == 5) at.add(new int[]{16, 4, 8});
                for (var q : n.parts) if (q instanceof mods.eln.node.voxel.JunctionPart j) at.add(new int[]{j.x, j.y, j.z});
                for (var q : n.parts) {
                    if (!(q instanceof PipePart pp)) continue;
                    boolean olds = true;
                    for (int i = 0; i < pp.points.length; i += 3) olds &= pp.points[i + 1] == 4 && pp.points[i + 2] == 8 && pp.points[i] >= from && pp.points[i] <= to;
                    if (olds) continue;
                    for (int[] x : pp.boxes())
                        for (int vx = Math.max(x[0], from); vx < Math.min(x[3], to); vx++)
                            for (int vy = Math.max(x[1], 4 - half); vy < Math.min(x[4], 4 + half); vy++)
                                for (int vz = Math.max(x[2], 8 - half); vz < Math.min(x[5], 8 + half); vz++) {
                                    boolean near = false;
                                    for (int[] j : at) near |= vx >= j[0] - 4 && vx < j[0] + 4 && vy >= j[1] - 4 && vy < j[1] + 4 && vz >= j[2] - 4 && vz < j[2] + 4;
                                    if (!near) return "over it at " + vx + ", " + vy + ", " + vz + " of block " + b + ": " + java.util.Arrays.toString(pp.points);
                                }
                }
            }
            return "";
        }

        public void measure(TestContext c) {
            for (String[] r : rows) c.check(id() + ": " + r[0], r[1].equals(r[2]), r[1]);
        }
    }

    /**
     * A pipe laid round in a ring, its finish on its own start (it was refused: "the route crosses itself" there): the start
     * block's two pieces are one, a corner like any other, or straight on where the ring starts in the middle of a side, and each
     * block's pipe goes on in the next all round.
     */
    static final class Rings implements TestCase {
        final java.util.List<String[]> rows = new java.util.ArrayList<>();

        public String id() {
            return "pipe_ring_in_one_route";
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

        public int ticks() {
            return 1;
        }

        public void build(TestContext c) {
            c.inGameMode(c.player(), net.minecraft.world.level.GameType.CREATIVE, () -> {
                for (double size : new double[]{0.5, 1, 2, 4, PipeSpec.XL})
                    for (int side : new int[]{2, 4, 8}) {
                        String what = PipeSpec.sizeLabel(size) + ", " + side + " a side";
                        ring(c, size, what, "laid, 4 corners, ring of " + 4 * side, new int[][]{{0, 0}, {side, 0}, {side, side}, {0, side}, {0, 0}});
                        ring(c, size, what + ", from a side's middle", "laid, 4 corners, ring of " + 4 * side,
                            new int[][]{{side / 2, 0}, {side, 0}, {side, side}, {0, side}, {0, 0}, {side / 2, 0}});
                    }
            });
        }

        private void ring(TestContext c, double size, String what, String want, int[][] at) {
            for (int x = 0; x < width(); x++)
                for (int y = 1; y < height(); y++)
                    for (int z = 0; z < depth(); z++) if (c.voxelByEntity(c.at(x, y, z)) != null) c.level().removeBlock(c.at(x, y, z), false);
            var p = c.player();
            mods.eln.node.voxel.KitPreview.clearNoteForTests(p.getUUID());
            mods.eln.node.voxel.PipePlacer.forget(p.getUUID());
            var kit = PipeKitItem.kitVoxels(0, 160);
            PipeKitItem.setSpec(kit, new PipeSpec(size, false, false));
            var sup = mods.eln.node.voxel.KitSupply.of(kit);
            for (int[] q : at) c.kitClick(p, sup, c.at(q[0], 0, q[1]), false);
            int[] end = at[at.length - 1];
            c.kitClick(p, sup, c.at(end[0], 0, end[1]), false);
            boolean laid = !mods.eln.node.voxel.PipePlacer.active(p.getUUID());
            String got = laid ? "laid" : String.valueOf(mods.eln.node.voxel.KitPreview.lastNoteForTests(p.getUUID()));
            mods.eln.node.voxel.PipePlacer.forget(p.getUUID());
            if (laid) got += round(c);
            rows.add(new String[]{what, got, want});
        }

        /** The pieces laid: how many turn, and how many blocks a way out of the first one's end takes to come back to it. */
        private String round(TestContext c) {
            java.util.Map<BlockPos, PipePart> in = new java.util.HashMap<>();
            int corners = 0;
            for (int x = 0; x < width(); x++)
                for (int y = 1; y < height(); y++)
                    for (int z = 0; z < depth(); z++) {
                        VoxelNode n = c.voxelByEntity(c.at(x, y, z));
                        if (n == null) continue;
                        if (n.parts.size() != 1 || !(n.parts.get(0) instanceof PipePart q)) return ", " + n.parts + " in one block";
                        in.put(c.at(x, y, z), q);
                        if (q.points.length == 9) corners++;
                    }
            BlockPos first = in.keySet().iterator().next(), at = first;
            net.minecraft.core.Direction from = null;
            int n = 0;
            do {
                PipePart q = in.get(at);
                if (q == null) return ", open at " + at;
                net.minecraft.core.Direction out = null;
                for (var f : net.minecraft.core.Direction.values()) {
                    int axis = f.getAxis().ordinal(), v = f.getAxisDirection() == net.minecraft.core.Direction.AxisDirection.POSITIVE ? 16 : 0;
                    if (f != from && (q.points[axis] == v || q.points[q.points.length - 3 + axis] == v)) out = f;
                }
                if (out == null) return ", an end in " + at;
                at = at.relative(out);
                from = out.getOpposite();
                n++;
            } while (!at.equals(first) && n < 100);
            return ", " + corners + " corners, ring of " + n;
        }

        public void measure(TestContext c) {
            for (String[] r : rows) c.check(id() + ": " + r[0], r[1].equals(r[2]), r[1]);
        }
    }
}
