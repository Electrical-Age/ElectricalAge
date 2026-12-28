package mods.eln.robotics.rail;

import mods.eln.misc.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import mods.eln.Eln;
import mods.eln.api.Brownout;
import mods.eln.api.MachineSpec;
import mods.eln.api.RelativeFace;
import mods.eln.api.Tier;
import mods.eln.misc.Obj3D;
import mods.eln.node.transparent.FrontDrawnRender;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.List;

import static mods.eln.i18n.I18N.tr;

/**
 * The Rail Feeder (Baughn 2026-12-27: 400 V, factory equipment): stands at a Robot Rail, its front against it, and feeds the
 * rail's network with power and joins the RS485 bus on its right flank to it. 400 V on its back. Model:
 * mods.eln.cad.models.RobotParts.
 */
public class RailFeederDescriptor extends TransparentNodeDescriptor implements FrontDrawnRender.Drawn {
    public static final double RATED_WATTS = 10_000, IDLE_WATTS = 20;
    final Obj3D obj;

    public RailFeederDescriptor(String name, String model) {
        super(name, RailFeederElement.class, FrontDrawnRender.class);
        obj = Eln.obj.getObj(model);
        voltageLevelColor = mods.eln.sixnode.electricalcable.ElectricalCableDescriptor.voltageLevelColorOf(mods.eln.registry.ElnDeviceRegistry.highVoltageCableDescriptor);
    }

    /** It gives what a sagging line has (robots go slower), and trips on an overvoltage until that is over. */
    public static MachineSpec spec() {
        return MachineSpec.consumer(Tier.V400).ratedWatts(RATED_WATTS).idleWatts(IDLE_WATTS).onBrownout(Brownout.SLOW)
            .power(RelativeFace.BACK)
            .bus(RelativeFace.RIGHT)
            .build();
    }

    /** Its front to a rail beside it, one towards the player first; then to one above or below (under the rail it is in no wide robot's way). */
    @Override
    public Direction frontAt(Direction front, Level level, BlockPos at) {
        Direction f = front;
        for (int i = 0; i < 4; i++, f = f.right())
            if (level.getBlockState(at.relative(f.toEnumFacing())).getBlock() instanceof RobotRailBlock) return f;
        for (Direction v : new Direction[]{Direction.YP, Direction.YN})
            if (level.getBlockState(at.relative(v.toEnumFacing())).getBlock() instanceof RobotRailBlock) return v;
        return front;
    }

    /** Bolted to its rail: facing up or down, its cable comes from where a floor would be, or it hangs over a ceiling's rail. */
    @Override
    public boolean mustHaveFloor() {
        return false;
    }

    @Override
    public void draw() {
        if (obj == null) return;
        var m = obj.getPart("main");
        if (m != null) m.draw();
    }

    @Override
    public boolean hasItemDraw() {
        return true;
    }

    @Override
    public void drawItem(boolean entity) {
        draw();
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void addInformation(ItemStack stack, Player player, List list, boolean par4) {
        super.addInformation(stack, player, list, par4);
        list.add(tr("Powers the robots on a Robot Rail and joins the rail to an RS485 bus."));
        list.add(tr("Faces any adjacent rail, including above or below; a wrench turns it."));
        mods.eln.client.ItemTooltips.detail(list, tr("Several feeders on one rail share the load."));
    }
}
