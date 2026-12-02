package mods.eln.gametest.cases;

import mods.eln.Eln;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.item.electricalitem.DrillFaces;
import mods.eln.item.electricalitem.ElectricalPickaxe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

import java.util.List;

/**
 * The Mining Drill's 3x3 (Lashtear 2026-12-02: as a mining hammer): a charged drill in 3x3 mode digs the middle of a
 * 5 x 5 x 5 stone cube from a face; the 3 x 3 square across that face, one block deep, is gone and nothing else: from
 * the top a layer of 9 (it was two layers deep), from the north a 3 x 3 wall, from the east likewise.
 */
public final class DrillCases {
    private DrillCases() {
    }

    public static void addTo(List<TestCase> cases) {
        for (Direction face : new Direction[]{Direction.UP, Direction.NORTH, Direction.EAST}) cases.add(new Square(face));
    }

    static final class Square extends FittingPinCases.Scene {
        final Direction face;
        BlockPos o, mid;
        String err = "";

        Square(Direction face) {
            this.face = face;
        }

        public String id() {
            return "drill_3x3_from_" + face.getName();
        }

        public int ticks() {
            return 2;
        }

        public void build(TestContext c) {
            o = c.at(2, 1, 1);
            for (int x = 0; x < 5; x++)
                for (int y = 0; y < 5; y++)
                    for (int z = 0; z < 5; z++) c.level().setBlock(o.offset(x, y, z), Blocks.STONE.defaultBlockState(), 3);
            mid = o.offset(2, 2, 2);
            var p = c.player();
            p.setGameMode(GameType.SURVIVAL);
            var d = (ElectricalPickaxe) Eln.sharedItemStackOne.getDescriptor(Wp12Cases.MINING_DRILL);
            ItemStack drill = d.newItemStack();
            d.setEnergy(drill, d.getEnergyMax(drill));
            p.setItemInHand(InteractionHand.MAIN_HAND, drill);
            DrillFaces.rememberForTests(p, mid, face);
            if (!p.gameMode.destroyBlock(mid)) err = "the middle block didn't break";
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }

        public void measure(TestContext c) {
            int gone = 0, wrong = 0;
            for (int x = -2; x <= 2; x++)
                for (int y = -2; y <= 2; y++)
                    for (int z = -2; z <= 2; z++) {
                        BlockPos q = mid.offset(x, y, z);
                        int along = face.getAxis().choose(x, y, z);
                        int a = face.getAxis() == Direction.Axis.X ? y : x, b = face.getAxis() == Direction.Axis.Z ? y : z;
                        boolean should = along == 0 && Math.abs(a) <= 1 && Math.abs(b) <= 1;
                        boolean air = c.level().getBlockState(q).isAir();
                        if (air) gone++;
                        if (air != should) wrong++;
                    }
            c.line(id() + ": " + gone + " gone, " + wrong + " wrong" + (err.isEmpty() ? "" : ", " + err));
            c.check(id() + ": the middle broke", err.isEmpty(), err);
            c.check(id() + ": the 3 x 3 across the face, one deep, and nothing else", gone == 9 && wrong == 0, gone + " gone, " + wrong + " wrong");
        }
    }
}
