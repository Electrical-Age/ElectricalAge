package mods.eln.sixnode.pipetransmitter;

import mods.eln.Eln;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.misc.Utils;
import mods.eln.node.NodeBase;
import mods.eln.node.six.SixNode;
import mods.eln.node.six.SixNodeDescriptor;
import mods.eln.node.six.SixNodeElement;
import mods.eln.node.voxel.CablePart;
import mods.eln.node.voxel.PipePart;
import mods.eln.node.voxel.PipeSensorPart;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.IProcess;
import mods.eln.sim.ThermalLoad;
import mods.eln.sim.nbt.NbtElectricalGateOutput;
import mods.eln.sim.nbt.NbtElectricalGateOutputProcess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A pipe sensor device (PipeTransmitterDescriptor): reads the run of the pipe at its port, in its descriptor's mode, and
 * puts reading / full scale out as 0-5 V on its front pin, as the pipe sensor fitted on a pipe did (PipeSensorPart:
 * same modes). Its full scale is set on its screen (Baughn 2026-11-27: a slider, PipeSensorPart.scaleRange). The device
 * holds no fluid: the pipe laid to it ends capped at the port, so the fluid world is unchanged. Without a pipe at the
 * port it reads nothing and outputs 0 V.
 */
public class PipeTransmitterElement extends SixNodeElement {
    public final PipeTransmitterDescriptor descriptor;
    public final NbtElectricalGateOutput outputGate = new NbtElectricalGateOutput("outputGate");
    public final NbtElectricalGateOutputProcess outputGateProcess = new NbtElectricalGateOutputProcess("outputGateProcess", outputGate);
    /** Full scale (bar, degrees C or % wet). */
    public double scale;
    /** The last reading, and whether a pipe was at the port then. */
    public double reading;
    public boolean connected;
    /** The screen's packet: the full scale (a float). */
    public static final byte setScaleId = 1;
    /** The reading and connection as last published (the screen's readout), and the time to the next look (s). */
    private double publishedReading = Double.NaN, publishIn = Math.random() * 0.5;
    private boolean publishedConnected;

    public PipeTransmitterElement(SixNode sixNode, Direction side, SixNodeDescriptor descriptor) {
        super(sixNode, side, descriptor);
        this.descriptor = (PipeTransmitterDescriptor) descriptor;
        scale = this.descriptor.defaultScale();
        electricalLoadList.add(outputGate);
        electricalComponentList.add(outputGateProcess);
        slowProcessList.add(new Reader());
    }

    /** Reads the run every slow step (as the fitted sensor read it before each fluid step). */
    final class Reader implements IProcess {
        @Override
        public void process(double time) {
            read();
            publishIn -= time;
            if (publishIn < 0) {
                publishIn = 0.5;
                publishReading();
            }
        }
    }

    /** The port (block-local voxels): PORT_HEIGHT off the face, over the device's centre. */
    public int[] port() {
        return PipeTransmitterDescriptor.port(side, ox, oy, oz);
    }

    /** The pipe passing through or ending at the port, or null. */
    public PipePart pipe() {
        if (!(sixNode instanceof VoxelNode v)) return null;
        int[] p = port();
        return v.pipeAt(p[0], p[1], p[2]);
    }

    public void read() {
        PipePart pipe = pipe();
        connected = pipe != null && pipe.fluid != null;
        reading = connected ? PipeSensorPart.reading(descriptor.sensing, mods.eln.fluid.FluidWorld.nodeFor(pipe.fluid)) : 0;
        outputGateProcess.setOutputNormalized(reading / scale);
    }

    /** The screen's readout, at most twice a second (Reader) and only when it changed: a publish sends the whole block
     *  to everyone near it. */
    void publishReading() {
        if (connected == publishedConnected && Math.abs(reading - publishedReading) < 0.001 * scale) return;
        publishedConnected = connected;
        publishedReading = reading;
        needPublish();
    }

    /** Share of full scale (0..1). */
    public double share() {
        return Math.max(0, Math.min(1, reading / scale));
    }

    @Override
    public ElectricalLoad getElectricalLoad(LRDU lrdu) {
        return lrdu == front ? outputGate : null;
    }

    @Override
    public ThermalLoad getThermalLoad(LRDU lrdu) {
        return null;
    }

    @Override
    public int getConnectionMask(LRDU lrdu) {
        return lrdu == front ? NodeBase.maskElectricalOutputGate : 0;
    }

    String readingText() {
        return readingText(descriptor.sensing, reading);
    }

    /** "Not connected" where no pipe is at its port (the meter, Jade and the screen). */
    static String noPipe() {
        return mods.eln.i18n.I18N.tr("Not connected");
    }

    /** A reading as Jade and the screen show it. */
    static String readingText(int sensing, double reading) {
        return sensing == PipeSensorPart.TEMPERATURE ? mods.eln.api.Meters.celsius(reading)
            : String.format(sensing == PipeSensorPart.PRESSURE ? "%.2f %s absolute" : "%.0f %s", reading, PipeSensorPart.unit(sensing));
    }

    /** A full scale as Jade and the screen show it. */
    static String scaleText(int sensing, double scale) {
        return String.format("%.0f %s at ", scale, PipeSensorPart.unit(sensing)) + mods.eln.api.Meters.volts(Eln.SVU);
    }

    @Override
    public String multiMeterString() {
        return (connected ? readingText() : noPipe()) + "  " + Utils.plotVolt("Uout:", outputGate.getU());
    }

    @Override
    public String thermoMeterString() {
        return "";
    }

    @Override
    public Map<String, String> getWaila() {
        var info = mods.eln.compat.jade.ProbeLines.of()
            .headline(PipeSensorPart.name(descriptor.sensing), connected ? readingText() : noPipe())
            .headline(mods.eln.i18n.I18N.tr("Output"), Utils.plotVolt("", outputGate.getU()))
            .headline(mods.eln.i18n.I18N.tr("Full scale"), scaleText(descriptor.sensing, scale));
        PipePart pipe = pipe();
        if (pipe != null && pipe.fluid != null) mods.eln.sim.fluid.EaUnits.putViscosity(info, mods.eln.fluid.FluidWorld.nodeFor(pipe.fluid));
        return info;
    }

    /** A wrench turns it; otherwise a right-click opens its screen (hasGui). */
    @Override
    public boolean onBlockActivated(Player player, Direction side, float vx, float vy, float vz) {
        return onBlockActivatedRotate(player);
    }

    @Override
    public boolean hasGui() {
        return true;
    }

    /** Front, full scale, reading and whether a pipe is at the port (PipeTransmitterRender). */
    @Override
    public void networkSerialize(DataOutputStream stream) {
        super.networkSerialize(stream);
        try {
            stream.writeFloat((float) scale);
            stream.writeFloat((float) reading);
            stream.writeBoolean(connected);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /** The screen's full scale, clamped to the slider's range (a NaN changes nothing). */
    @Override
    public void networkUnserialize(DataInputStream stream) {
        super.networkUnserialize(stream);
        try {
            if (stream.readByte() == setScaleId) {
                double[] r = PipeSensorPart.scaleRange(descriptor.sensing);
                // snapped to the slider's step (a typed 37.4 bar is 37, as Jade and the slider show it)
                double v = mods.eln.network.ClientValues.clamp(stream.readFloat(), r[0], r[1], scale);
                scale = Math.max(r[0], Math.min(r[1], Math.round(v / r[2]) * r[2]));
                read();
                needPublish();
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /** The pipe sensor item of its kind (it was placed with one). */
    @Override
    public ItemStack getDropItemStack() {
        return new ItemStack(switch (descriptor.sensing) {
            case PipeSensorPart.PRESSURE -> mods.eln.registry.ElnRegistry.PIPE_PRESSURE_SENSOR.get();
            case PipeSensorPart.TEMPERATURE -> mods.eln.registry.ElnRegistry.PIPE_TEMPERATURE_SENSOR.get();
            default -> mods.eln.registry.ElnRegistry.PIPE_QUALITY_SENSOR.get();
        });
    }

    @Override
    public void readFromNBT(CompoundTag nbt) {
        super.readFromNBT(nbt);
        double[] r = PipeSensorPart.scaleRange(descriptor.sensing);
        scale = mods.eln.network.ClientValues.load(nbt.getDoubleOr("scale", descriptor.defaultScale()), r[0], r[1], descriptor.defaultScale());
    }

    @Override
    public void writeToNBT(CompoundTag nbt) {
        super.writeToNBT(nbt);
        nbt.putDouble("scale", scale);
    }

    @Override
    public void initialize() {
    }
}
