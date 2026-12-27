package mods.eln.robotics.rail;

import mods.eln.api.element.ElementMachine;
import mods.eln.api.element.Machines;
import mods.eln.bus.BusPort;
import mods.eln.fluid.FluidPlacement;
import mods.eln.i18n.I18N;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.misc.Utils;
import mods.eln.node.MachinePowered;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeElement;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.ThermalLoad;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

/**
 * A Rail Feeder (RailFeederDescriptor): an ordinary 400 V machine whose energy the robots on its rail's network take
 * (RailNet). It is on the network while its node is in the simulation: a node keeps running in an unloaded chunk, and one
 * that Stasis stopped feeds nothing.
 */
public class RailFeederElement extends TransparentNodeElement implements MachinePowered, RailNet.Member, FluidPlacement.Turnable {
    public final ElementMachine machine;

    public RailFeederElement(TransparentNode node, TransparentNodeDescriptor d) {
        super(node, d);
        machine = Machines.forElement(this, RailFeederDescriptor.spec());
    }

    /** The wrench turns it any level way; it has no fluid ports. */
    @Override
    public void remakePorts() {
    }

    private @Nullable RailNet net() {
        return node.coordonate.world() instanceof ServerLevel l ? RailNet.of(l) : null;
    }

    /** The block its front is against. */
    @Override
    public BlockPos rail() {
        return node.coordonate.pos().relative(front.toEnumFacing());
    }

    @Override
    public BusPort port() {
        return machine.busPort();
    }

    @Override
    public void connectJob() {
        super.connectJob();
        RailNet n = net();
        if (n != null) n.join(this);
    }

    @Override
    public void disconnectJob() {
        super.disconnectJob();
        RailNet n = net();
        if (n != null) n.leave(this);
    }

    @Override
    public void initialize() {
        connect();
    }

    @Override
    public boolean onBlockActivated(net.minecraft.world.entity.player.Player player, Direction side, float vx, float vy, float vz) {
        return false;
    }

    @Override
    public ElementMachine elementMachine() {
        return machine;
    }

    @Override
    public BusPort busPortOn(Direction side) {
        return machine.busPortOn(side);
    }

    @Override
    public List<mods.eln.node.FacePins.FacePin> facePins(Direction side) {
        return machine.facePins(side);
    }

    @Override
    public ElectricalLoad getElectricalLoad(Direction side, LRDU lrdu) {
        return machine.electricalLoad(side, lrdu);
    }

    @Override
    public ThermalLoad getThermalLoad(Direction side, LRDU lrdu) {
        return null;
    }

    @Override
    public int getConnectionMask(Direction side, LRDU lrdu) {
        return machine.connectionMask(side, lrdu);
    }

    @Override
    public String multiMeterString(Direction side) {
        return Utils.plotUIP(machine.volts(), machine.amps());
    }

    @Override
    public String thermoMeterString(Direction side) {
        return "";
    }

    @Override
    public Map<String, String> getWaila() {
        var info = mods.eln.compat.jade.ProbeLines.of();
        RailNet n = net();
        var g = node.coordonate.world() instanceof ServerLevel l ? RailGraphData.get(l).graph.network(rail()) : null;
        if (g == null) info.headline(I18N.tr("State"), I18N.tr("No rail in front"));
        else {
            info.headline(I18N.tr("Rails"), String.valueOf(g.size()));
            int[] f = n.feeders(rail());
            if (f[0] > 1) info.detail(I18N.tr("Feeders"), I18N.tr("%1$ of %2$ on", f[1], f[0]));
        }
        machine.wailaLines().forEach(info::headline);
        return info;
    }
}
