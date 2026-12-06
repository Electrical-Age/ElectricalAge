package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.voxel.PipeKitItem;
import mods.eln.node.voxel.PipeKitRecipes;
import mods.eln.node.voxel.PipeSpec;
import mods.eln.transparentnode.pipebender.PipeBenderDescriptor;
import mods.eln.transparentnode.pipebender.PipeBenderElement;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * The pipe benders (Baughn 2026-12-06): pipe kits of a set size, wall and length from plates at the machine's rate
 * (a third less metal than by hand), the machines' limits, the metal following the plates, pauses, top-ups, saves.
 */
public final class PipeBenderCases {
    private PipeBenderCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new Rules());
        // 4 blocks of 1.25 light iron (0.833 plate and 2.5 kJ a block) topping up a one-block iron kit, on 48 V
        cases.add(new Bends("pipe_bender_tops_up_an_iron_kit", "48V Pipe Bender", 3, true, 4, false, 10, 16, 800));
        // 1 block of XL light alloy (4.27 plates and 57.6 kJ a block), on 230 V
        cases.add(new Bends("pipe_bender_makes_xl_light_alloy", "230V Pipe Bender", PipeSpec.SIZES.length, true, 1, true, 8, 0, 1100));
    }

    static ItemStack plates(boolean alloy, int n) {
        return mods.eln.Eln.findItemStack(alloy ? "Alloy Plate" : "Iron Plate", n);
    }

    /** Limits, costs, products, pauses and the save, ticked by hand (no supply). */
    static final class Rules implements TestCase {
        public String id() {
            return "pipe_bender_rules";
        }

        public int width() {
            return 5;
        }

        public int ticks() {
            return 1;
        }

        PipeBenderElement lv, mv;

        public void build(TestContext ctx) {
            lv = (PipeBenderElement) ctx.placeTransparent(Ids.transparent("48V Pipe Bender"), ctx.at(1, 1, 1));
            mv = (PipeBenderElement) ctx.placeTransparent(Ids.transparent("230V Pipe Bender"), ctx.at(3, 1, 1));
        }

        public void measure(TestContext ctx) {
            ctx.check("pipe bender: a plate bends 12 voxels of size-1 iron pipe or 54 of alloy (by hand 8 and 36)",
                PipeKitRecipes.BENDER_STOCK_PER_PLATE[0] == 12 * PipeSpec.UNITS && PipeKitRecipes.BENDER_STOCK_PER_PLATE[1] == 54 * PipeSpec.UNITS, "");
            ctx.check("pipe bender: it starts on 16 blocks of size-1 standard iron pipe", lv.spec().equals(PipeSpec.IRON) && lv.blocks == 16,
                lv.spec() + " " + lv.blocks);
            ctx.checkValue("pipe bender: 16 blocks of size-1 iron take 21.3 plates", lv.platesNeeded(), 16 * 4 / 3.0);
            ctx.checkValue("pipe bender: ... and 4 kJ a block", lv.energyNeeded(), 16 * 4000);
            ctx.checkValue("pipe bender: a block of 1.25 light iron takes 2.5 kJ (by its metal)",
                PipeBenderDescriptor.energyPerBlock(new PipeSpec(1.25, false, true)), 2500);
            ctx.checkValue("pipe bender: a block of alloy pipe (1.5) takes two thirds of an alloy plate", PipeBenderDescriptor.platesPerBlock(PipeSpec.ALLOY), 2 / 3.0);
            lv.configure(PipeSpec.SIZES.length, false, 100);
            ctx.check("pipe bender: the 48 V machine bends at most size 1.25, 64 blocks", lv.spec().size() == 1.25 && lv.blocks == 64,
                lv.spec() + " " + lv.blocks);
            // the 48 V machine and alloy plates
            lv.getInventory().setItem(PipeBenderElement.PLATES, plates(true, 4));
            lv.running = true;
            lv.tick(0.05);
            ctx.check("pipe bender: the 48 V machine refuses alloy plates (needs iron)", lv.status == PipeBenderElement.NEEDS_IRON && lv.metal == 0
                && lv.getInventory().getItem(PipeBenderElement.PLATES).getCount() == 4, lv.status + " metal " + lv.metal);
            var lvInv = (mods.eln.transparentnode.pipebender.PipeBenderInventory) lv.getInventory();
            var mvInv = (mods.eln.transparentnode.pipebender.PipeBenderInventory) mv.getInventory();
            ctx.check("pipe bender: the 48 V machine's slot (hoppers, its screen) refuses alloy plates and takes iron; the 230 V one takes both",
                !lvInv.canInsertItem(PipeBenderElement.PLATES, plates(true, 1), 1)
                    && lvInv.canInsertItem(PipeBenderElement.PLATES, plates(false, 1), 1)
                    && mvInv.canInsertItem(PipeBenderElement.PLATES, plates(true, 1), 1)
                    && !lv.takes(plates(true, 1)) && lv.takes(plates(false, 1)) && mv.takes(plates(true, 1)), "");
            lv.getInventory().setItem(PipeBenderElement.PLATES, ItemStack.EMPTY);
            lv.tick(0.05);
            ctx.check("pipe bender: no plates, it waits for plates", lv.status == PipeBenderElement.NO_PLATES, "" + lv.status);
            lv.getInventory().setItem(PipeBenderElement.PLATES, plates(false, 3));
            lv.tick(0.05);
            ctx.check("pipe bender: unpowered, it says so, having taken one plate into its buffer", lv.status == PipeBenderElement.NO_POWER
                && lv.plates[0] == 1 && lv.getInventory().getItem(PipeBenderElement.PLATES).getCount() == 2, lv.status + " " + lv.plates[0]);
            for (Object[] o : new Object[][]{{"a stick", new ItemStack(Items.STICK)}, {"an alloy kit", PipeKitItem.kitVoxels(1, 16)},
                {"an iron kit without room", PipeKitItem.kit(0, PipeKitItem.CAPACITY - 100)}}) {
                lv.getInventory().setItem(PipeBenderElement.OUT, (ItemStack) o[1]);
                lv.tick(0.05);
                ctx.check("pipe bender: the output slot holding " + o[0] + ", it waits", lv.status == PipeBenderElement.OUTPUT_FULL, "" + lv.status);
            }
            lv.getInventory().setItem(PipeBenderElement.OUT, PipeKitItem.kitVoxels(0, 16));
            lv.tick(0.05);
            ctx.check("pipe bender: ... an iron kit with room, it bends (to top it up)", lv.status == PipeBenderElement.NO_POWER, "" + lv.status);
            lv.running = false;
            // the 230 V machine: alloy, XL
            mv.getInventory().setItem(PipeBenderElement.PLATES, plates(true, 1));
            mv.getInventory().setChanged();   // (as a player's or a hopper's change: the metal follows the plates)
            mv.configure(PipeSpec.SIZES.length, true, 64);
            ItemStack k = mv.product();
            PipeSpec xl = new PipeSpec(PipeSpec.XL, true, true);
            ctx.check("pipe bender: the 230 V machine bends alloy plates into 64 blocks of XL light alloy pipe", mv.metal == 1
                && k.getItem() == mods.eln.registry.ElnRegistry.PIPE_KIT_ALLOY.get() && xl.equals(PipeKitItem.specOf(k))
                && PipeKitItem.length(k) == 64 * 16 * xl.stockPerVoxel(), k + " " + k.getComponents());
            mv.configure(PipeSpec.SIZES.length, false, 64);
            ctx.check("pipe bender: XL standard pipe, at most 28 blocks (what a kit holds)", mv.blocks == 28
                && 28 * PipeBenderDescriptor.stockPerBlock(mv.spec()) <= PipeKitItem.CAPACITY, "" + mv.blocks);
            // a kit started on iron keeps iron
            mv.getInventory().setItem(PipeBenderElement.PLATES, plates(false, 1));
            mv.getInventory().setChanged();
            mv.configure(2, false, 4);
            mv.done = 1;
            mv.getInventory().setItem(PipeBenderElement.PLATES, plates(true, 5));
            mv.running = true;
            mv.tick(0.05);
            ctx.check("pipe bender: a kit started on iron waits for iron, given alloy", mv.metal == 0 && mv.status == PipeBenderElement.NEEDS_IRON
                && mv.done == 1, mv.metal + " " + mv.status + " " + mv.done);
            // the save
            mv.plates[0] = 0.25;
            mv.plates[1] = 0.5;
            var nbt = new net.minecraft.nbt.CompoundTag();
            mv.writeToNBT(nbt);
            mv.running = false;
            mv.configure(5, true, 9);
            mv.metal = 1;
            mv.plates[0] = 3;
            mv.plates[1] = 4;
            mv.readFromNBT(nbt);
            ctx.check("pipe bender: a save keeps the pipe, its progress, its metal and its buffers", mv.spec().equals(PipeSpec.IRON) && mv.blocks == 4
                && mv.done == 1 && mv.running && mv.metal == 0 && mv.plates[0] == 0.25 && mv.plates[1] == 0.5,
                mv.spec() + " " + mv.blocks + " " + mv.done + " " + mv.plates[0] + " " + mv.plates[1]);
            // settings: not while it bends; a change scraps the progress
            mv.networkUnserialize(ctx.stream(out -> {
                out.writeByte(PipeBenderElement.SET);
                out.writeUTF("5,true,9");
            }));
            ctx.check("pipe bender: while bending, a settings packet changes nothing", mv.spec().equals(PipeSpec.IRON) && mv.done == 1, mv.spec() + " " + mv.done);
            mv.running = false;
            mv.networkUnserialize(ctx.stream(out -> {
                out.writeByte(PipeBenderElement.SET);
                out.writeUTF("5,true,9");
            }));
            ctx.check("pipe bender: ... stopped, the same packet sets it and scraps the progress", mv.spec().size() == 2 && mv.light && mv.blocks == 9
                && mv.done == 0, mv.spec() + " " + mv.blocks + " " + mv.done);
        }
    }

    /**
     * A machine fed at its voltage on its back bends a kit: the plates it takes (whole ones) and keeps (the fraction),
     * the kit's stock exactly, a kit of the same metal in the output topped up and set to the pipe, then it stops.
     */
    static final class Bends implements TestCase {
        final String id, machine;
        final int sizeIndex, blocks, platesIn, ticks;
        final boolean light, alloy;
        /** Voxels of iron pipe in a kit in the output slot before (0: none). */
        final int kitBefore;
        PipeBenderElement m;

        Bends(String id, String machine, int sizeIndex, boolean light, int blocks, boolean alloy, int platesIn, int kitBefore, int ticks) {
            this.id = id;
            this.machine = machine;
            this.sizeIndex = sizeIndex;
            this.light = light;
            this.blocks = blocks;
            this.alloy = alloy;
            this.platesIn = platesIn;
            this.kitBefore = kitBefore;
            this.ticks = ticks;
        }

        public String id() {
            return id;
        }

        public int width() {
            return 8;
        }

        public int ticks() {
            return ticks;
        }

        public void build(TestContext ctx) {
            var l = new Wp10aCases.Layout(ctx, width());
            BlockPos p = ctx.at(3, 1, 1);
            m = (PipeBenderElement) l.device(Ids.transparent(machine), 3, 1);
            boolean mv = m.machine.spec().nominalVolts() > 100;
            l.feed(p, m.front.back(), mv ? MachineApiCases.MV_CABLE : Wp10aCases.LV_CABLE, m.machine.spec().nominalVolts());
            m.getInventory().setItem(PipeBenderElement.PLATES, plates(alloy, platesIn));
            m.getInventory().setItem(PipeBenderElement.OUT, PipeKitItem.kitVoxels(0, kitBefore));
            m.configure(sizeIndex, light, blocks);
            m.running = true;
        }

        public void measure(TestContext ctx) {
            PipeSpec spec = new PipeSpec(PipeSpec.sizeAt(sizeIndex), alloy, light);
            double need = blocks * PipeBenderDescriptor.platesPerBlock(spec);
            int taken = (int) Math.ceil(need - 1e-9), stock = kitBefore * PipeSpec.IRON.stockPerVoxel() + blocks * PipeBenderDescriptor.stockPerBlock(spec);
            ItemStack out = m.getInventory().getItem(PipeBenderElement.OUT);
            ctx.line("pipe bender: " + m.getWaila());
            ctx.check("pipe bender: a kit of " + spec.name() + " came out holding " + stock + " stock" + (kitBefore == 0 ? "" : " (topped up)"),
                out.getItem() instanceof PipeKitItem k && k.alloy() == alloy && spec.equals(PipeKitItem.specOf(out)) && PipeKitItem.length(out) == stock,
                out + " " + PipeKitItem.length(out) + " " + out.getComponents());
            ctx.check("pipe bender: it took " + taken + " plates", m.getInventory().getItem(PipeBenderElement.PLATES).getCount() == platesIn - taken,
                "" + m.getInventory().getItem(PipeBenderElement.PLATES));
            ctx.checkValue("pipe bender: the fraction of a plate it keeps", m.plates[alloy ? 1 : 0], taken - need);
            ctx.check("pipe bender: then it stops: one kit a Start", !m.running && m.status == PipeBenderElement.STOPPED, m.running + " " + m.status);
        }
    }
}
