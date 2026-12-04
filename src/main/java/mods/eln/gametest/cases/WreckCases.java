package mods.eln.gametest.cases;

import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.oil.TankElement;
import mods.eln.sim.process.destruct.Failure;
import mods.eln.sim.process.destruct.FailureCause;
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
 * a blast of strength 3. The blast still takes the dirt beside it, but the tank's block and the stone under it stay;
 * the tank is burnt and wrecked, keeps the cause and the pressure (saved), says so on a right-click, can't be repaired
 * unless the config allows a rebuild with another tank, and broken it drops iron nuggets, not a tank.
 */
public final class WreckCases {
    private WreckCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new TankBurst());
        cases.add(new Rebuilt());
        cases.add(new BoxBurstsWhole());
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
            dirt = ctx.at(4, 1, 4);   // (next to it: a blast's rays are random, two blocks off it sometimes stood)
            tank = (TankElement) ctx.placeTransparent(PlumbingCases.IRON_TANK, at);
            ctx.level().setBlock(dirt, Blocks.DIRT.defaultBlockState(), 3);
            new Failure(tank).pressureVessel(() -> 135e3).fail(FailureCause.OVERPRESSURE, 30e5);
        }

        public void measure(TestContext ctx) {
            boolean stands = ctx.nodeAt(at) instanceof TransparentNode t && t.element == tank;
            var lp = ctx.listener();
            lp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            ctx.rightClick(lp, at, net.minecraft.core.Direction.UP, net.minecraft.world.phys.Vec3.atCenterOf(at));
            String said = lp.lastActionBar();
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
            ctx.check("wreck: the blast still happened (the dirt beside it is gone)", ctx.level().getBlockState(dirt).isAir(), "" + ctx.level().getBlockState(dirt));
            ctx.check("wreck: what it stands on stays", !ctx.level().getBlockState(at.below()).isAir(), "" + ctx.level().getBlockState(at.below()));
            ctx.check("wreck: saved as a wreck with the pressure it burst at", tag.getBooleanOr("wrecked", false) && tag.getDoubleOr("burntValue", 0) == 30e5, "" + tag.keySet());
            ctx.check("wreck: a right-click says it burst at 30 bar and gives scrap", said.equals(mods.eln.i18n.I18N.tr("%1$ — break it for scrap",
                mods.eln.i18n.I18N.tr("Wrecked (%1$ at %2$)", FailureCause.OVERPRESSURE.text, mods.eln.i18n.I18N.tr("%1$ bar", "30")))), said);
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

    /**
     * With failure.wrecksRepairable on, a tank burst full (air past its burst pressure) is rebuilt by a right-click with
     * another tank, and stays whole: the burst let its contents out (TransparentNodeElement.onWrecked), so it doesn't
     * burst again on its first tick (review 2026-12-02: it kept the pressure that burst it).
     */
    static final class Rebuilt extends FittingPinCases.Scene {
        BlockPos at;
        TankElement tank;
        double pAfterBurst;
        boolean wreckedThen, repairedThen;
        int handAfter;

        public String id() {
            return "wreck_tank_rebuilt_stays_whole";
        }

        public int ticks() {
            return 40;
        }

        public void build(TestContext ctx) {
            at = ctx.at(4, 1, 3);
            tank = (TankElement) ctx.placeTransparent(PlumbingCases.IRON_TANK, at);
            tank.vessel.fill(0, 100e5, mods.eln.sim.fluid.Water.T_AMBIENT);   // (far past any tank's burst pressure)
            Wreck.repairable = true;
            try {
                // (as the burst does, without its blast)
                tank.wreck(FailureCause.OVERPRESSURE, Failure.Kind.PRESSURE_VESSEL, tank.vessel.P());
                wreckedThen = tank.isWrecked();
                pAfterBurst = tank.vessel.P();
                var lp = ctx.listener();
                lp.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                lp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, tank.transparentNodeDescriptor.newItemStack());
                ctx.rightClick(lp, at, net.minecraft.core.Direction.UP, net.minecraft.world.phys.Vec3.atCenterOf(at));
                repairedThen = !tank.isBurnt();
                handAfter = lp.getMainHandItem().getCount();
            } finally {
                Wreck.repairable = false;
                ctx.listener().setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            }
        }

        public void measure(TestContext ctx) {
            ctx.line(String.format("rebuilt: wrecked %s, %.2f bar after the burst, repaired %s (hand %d), burnt now %s, %.2f bar now",
                wreckedThen, pAfterBurst / 1e5, repairedThen, handAfter, tank.getBurnt(), tank.vessel.P() / 1e5));
            ctx.check("rebuilt: the burst let its contents out (about 1 atm)", wreckedThen && Math.abs(pAfterBurst - mods.eln.sim.fluid.Water.P_ATM) < 0.1e5,
                String.format("%.2f bar", pAfterBurst / 1e5));
            ctx.check("rebuilt: a right-click with a tank rebuilds it and takes the tank", repairedThen && handAfter == 0, repairedThen + " " + handAfter);
            ctx.check("rebuilt: 2 s later it is still whole (no second burst)", !tank.isBurnt() && ctx.nodeAt(at) instanceof TransparentNode, "" + tank.getBurnt());
        }
    }

    /**
     * A 2 x 1 x 2 iron box over its burst pressure bursts whole (Baughn 2026-12-04, todo #710: one tear for the box): every
     * block is wrecked by the one failure, holds air, joins no box, and remembers the box, so its lowest corner draws one
     * torn shell over all of it (TankElement.drawnBox; saved "wreckBox"). One block broken breaks the box up: the rest draw
     * their own wrecks.
     */
    static final class BoxBurstsWhole extends FittingPinCases.Scene {
        final TankElement[] t = new TankElement[4];
        boolean boxedBefore;

        public String id() {
            return "wreck_tank_box_bursts_whole";
        }

        public int ticks() {
            return 30;
        }

        public void build(TestContext ctx) {
            for (int i = 0; i < 4; i++)
                t[i] = PlumbingCases.tank(ctx, PlumbingCases.IRON_TANK, ctx.at(4 + i % 2, 1, 3 + i / 2), mods.eln.misc.Direction.XN);
            boxedBefore = t[0].group != null && t[0].group.members.size() == 4;
            if (!boxedBefore) return;
            // (under its burst pressure, so its own watchdog stays quiet, then failed at full strength, 4, as a hot box
            // bursts: a blast that takes neighbours of a tank's resistance)
            PlumbingCases.fill(t[0].group.node, 0, 30e5, mods.eln.sim.fluid.Water.T_AMBIENT);
            new Failure(t[3]).pressureVessel(() -> 1e6).fail(FailureCause.OVERPRESSURE, 45e5);
        }

        public void measure(TestContext ctx) {
            int wrecked = 0, grouped = 0, vented = 0;
            for (TankElement e : t) {
                if (e.isWrecked()) wrecked++;
                if (e.group != null) grouped++;
                if (e.vessel != null && Math.abs(e.vessel.P() - mods.eln.sim.fluid.Water.P_ATM) < 0.1e5) vented++;
            }
            int standing = 0;
            for (int i = 0; i < 4; i++)
                if (ctx.nodeAt(ctx.at(4 + i % 2, 1, 3 + i / 2)) instanceof TransparentNode n && n.element == t[i]) standing++;
            int[] lo = t[0].drawnBox(), far = t[3].drawnBox();
            var tag = new net.minecraft.nbt.CompoundTag();
            t[3].writeToNBT(tag);
            t[3].readFromNBT(tag);
            boolean saved = java.util.Arrays.equals(t[3].drawnBox(), lo);
            ctx.level().destroyBlock(ctx.at(5, 1, 4), false);
            int[] after = t[0].drawnBox();
            ctx.line(String.format("box burst: boxed %s, standing %d/4, wrecked %d/4, in a box %d, vented %d, drawn box %s / %s, saved %s, after a block broken %s",
                boxedBefore, standing, wrecked, grouped, vented, java.util.Arrays.toString(lo), java.util.Arrays.toString(far), saved, java.util.Arrays.toString(after)));
            ctx.check("box burst: the four tanks made a box", boxedBefore, "");
            ctx.check("box burst: the full-strength blast spares every block of the box", standing == 4, standing + "/4");
            ctx.check("box burst: every block wrecked by the one burst, none left in a box, all vented to 1 atm", wrecked == 4 && grouped == 0 && vented == 4,
                wrecked + " " + grouped + " " + vented);
            var o = ctx.at(4, 1, 3);
            ctx.check("box burst: every block is drawn as the burst box (from its lowest corner), and saves and loads it",
                lo != null && java.util.Arrays.equals(lo, far) && lo[0] == o.getX() && lo[1] == o.getY() && lo[2] == o.getZ()
                    && lo[3] == 2 && lo[4] == 1 && lo[5] == 2 && saved, java.util.Arrays.toString(lo) + " " + saved);
            ctx.check("box burst: one block broken breaks the box up (each wreck drawn alone)", after == null, java.util.Arrays.toString(after));
        }
    }
}
