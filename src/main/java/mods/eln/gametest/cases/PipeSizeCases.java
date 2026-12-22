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
}
