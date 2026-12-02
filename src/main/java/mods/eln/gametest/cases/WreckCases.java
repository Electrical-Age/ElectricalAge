package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.oil.TankElement;
import mods.eln.sim.process.destruct.Failure;
import mods.eln.sim.process.destruct.FailureCause;
import mods.eln.sim.process.destruct.Repair;
import mods.eln.sim.process.destruct.Wreck;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * A machine that explodes stays as a wreck (Wreck; Baughn 2026-12-02): an Iron Tank burst at 30 bar with the energy of
 * a blast of strength 2. The blast still takes the dirt two blocks away, but the tank's block and the stone under it stay;
 * the tank is burnt and wrecked, keeps the cause and the pressure (saved), says so on a right-click, can't be repaired
 * unless the config allows a rebuild with another tank, and broken it drops iron nuggets, not a tank.
 */
public final class WreckCases {
    private WreckCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new TankBurst());
    }

    static final class TankBurst extends FittingPinCases.Scene {
        BlockPos at, dirt;
        TankElement tank;

        public String id() {
            return "wreck_tank_burst";
        }

        public int ticks() {
            return 20;
        }

        public void build(TestContext ctx) {
            at = ctx.at(4, 1, 3);
            dirt = ctx.at(4, 1, 5);
            tank = (TankElement) ctx.placeTransparent(PlumbingCases.IRON_TANK, at);
            ctx.level().setBlock(dirt, Blocks.DIRT.defaultBlockState(), 3);
            new Failure(tank).pressureVessel(() -> 60e3).fail(FailureCause.OVERPRESSURE, 30e5);
        }

        public void measure(TestContext ctx) {
            var node = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(at, ctx.level()));
            boolean stands = node instanceof TransparentNode t && t.element == tank;
            String said = tank.isBurnt() ? Repair.describe(tank) : "";
            CompoundTag tag = new CompoundTag();
            tank.writeToNBT(tag);
            ItemStack partOff = tank.getRepairPart();
            Wreck.repairable = true;
            ItemStack partOn;
            try {
                partOn = tank.getRepairPart();
            } finally {
                Wreck.repairable = false;
            }
            ctx.line("wreck: stands " + stands + ", burnt " + tank.getBurnt() + ", wrecked " + tank.isWrecked() + ", says \"" + said + "\", tag " + tag.keySet()
                + ", part off " + partOff + ", on " + partOn + ", dirt " + ctx.level().getBlockState(dirt));
            ctx.check("wreck: the tank's block stays, the tank burnt by the burst and wrecked", stands && tank.getBurnt() == FailureCause.OVERPRESSURE && tank.isWrecked(), "");
            ctx.check("wreck: the blast still happened (the dirt two blocks away is gone)", ctx.level().getBlockState(dirt).isAir(), "" + ctx.level().getBlockState(dirt));
            ctx.check("wreck: what it stands on stays", !ctx.level().getBlockState(at.below()).isAir(), "" + ctx.level().getBlockState(at.below()));
            ctx.check("wreck: saved as a wreck with the pressure it burst at", tag.getBooleanOr("wrecked", false) && tag.getDoubleOr("burntValue", 0) == 30e5, "" + tag.keySet());
            ctx.check("wreck: a right-click says it burst at 30 bar and gives scrap", said.equals(mods.eln.i18n.I18N.tr("%1$ — break it for scrap",
                mods.eln.i18n.I18N.tr("Wrecked (%1$ at %2$)", FailureCause.OVERPRESSURE.text, "30 bar"))), said);
            ctx.check("wreck: no repair by default; with the config, rebuilt with another tank", partOff.isEmpty()
                && ItemStack.isSameItem(partOn, tank.transparentNodeDescriptor.newItemStack()), partOff + " / " + partOn);
            // broken: iron nuggets, never a tank
            AABB box = new AABB(at).inflate(2);
            for (ItemEntity e : ctx.level().getEntitiesOfClass(ItemEntity.class, box)) e.discard();
            ctx.level().destroyBlock(at, false);
            int nuggets = 0, tanks = 0;
            for (ItemEntity e : ctx.level().getEntitiesOfClass(ItemEntity.class, box)) {
                if (e.getItem().is(Items.IRON_NUGGET)) nuggets += e.getItem().getCount();
                if (ItemStack.isSameItem(e.getItem(), tank.transparentNodeDescriptor.newItemStack())) tanks++;
            }
            ctx.line("wreck broken: " + nuggets + " iron nuggets, " + tanks + " tanks");
            ctx.check("wreck: broken, it drops iron nuggets and no tank", nuggets > 0 && tanks == 0, nuggets + " nuggets, " + tanks + " tanks");
        }
    }
}
