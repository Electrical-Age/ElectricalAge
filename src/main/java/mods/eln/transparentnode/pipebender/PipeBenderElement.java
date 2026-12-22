package mods.eln.transparentnode.pipebender;

import mods.eln.api.element.ElementMachine;
import mods.eln.api.element.Machines;
import mods.eln.i18n.I18N;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.misc.Utils;
import mods.eln.node.NodePeriodicPublishProcess;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeElement;
import mods.eln.node.voxel.KitItem;
import mods.eln.node.voxel.PipeKitItem;
import mods.eln.node.voxel.PipeKitRecipes;
import mods.eln.node.voxel.PipeSpec;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.IProcess;
import mods.eln.sim.ThermalLoad;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Map;

/**
 * A pipe bender (PipeBenderDescriptor), run as the wire drawer is. The screen sets the pipe (a size and wall within the
 * machine's limits) and a length in blocks. Started, it bends a little each tick at its rated power, taking plates from
 * its slot a whole one at a time into a buffer (one per metal) that keeps the fraction, and puts a pipe kit set to that
 * pipe in its output slot when the length is done, or tops up a kit of the same metal there; then it stops: one kit a
 * Start. The metal is the plates' (Baughn 2026-12-06), chosen when a kit starts and kept until it is done. It waits
 * while the output slot holds anything else, and pauses (keeping its progress) without plates of its metal. Changing
 * the pipe or the length scraps the pipe bent so far.
 */
public class PipeBenderElement extends TransparentNodeElement implements mods.eln.node.PoweredDevice {
    public static final int PLATES = 0, OUT = 1;
    public static final byte SET = 1, RUN = 2;
    public static final byte STOPPED = 0, RUNNING = 1, NO_PLATES = 2, OUTPUT_FULL = 3, NO_POWER = 4, NEEDS_IRON = 5, NEEDS_ALLOY = 6;

    final PipeBenderDescriptor descriptor;
    final PipeBenderInventory inventory = new PipeBenderInventory(this);
    public final ElementMachine machine;

    /** The pipe (its size's PipeSpec.sizeIndex, its wall) and the length (blocks). */
    public int sizeIndex = 2, blocks = 16;
    public boolean light;
    /** The kit's metal tier (0 iron, 1 alloy): its plates'. */
    public int metal;
    public boolean running;
    /** Blocks bent for the current kit; plates taken but not yet bent, per metal. */
    public double done;
    public final double[] plates = new double[2];
    public byte status = STOPPED;
    double watts;

    public PipeBenderElement(TransparentNode node, TransparentNodeDescriptor d) {
        super(node, d);
        descriptor = (PipeBenderDescriptor) d;
        machine = Machines.forElement(this, descriptor.spec());
        slowProcessList.add(process);
        slowProcessList.add(new NodePeriodicPublishProcess(node, 2, 1));
    }

    /** Plates this machine bends (PipeBenderDescriptor.takes). */
    public boolean takes(ItemStack s) {
        return descriptor.takes(s);
    }

    /** The pipe it bends. */
    public PipeSpec spec() {
        return new PipeSpec(PipeSpec.sizeAt(sizeIndex), metal == 1, light);
    }

    /** Plates and energy for the whole kit. */
    public double platesNeeded() {
        return blocks * PipeBenderDescriptor.platesPerBlock(spec());
    }

    public double energyNeeded() {
        return blocks * PipeBenderDescriptor.energyPerBlock(spec());
    }

    /** The kit it makes. */
    public ItemStack product() {
        return PipeKitItem.ofStock(spec(), blocks * spec().stockPerBlock());
    }

    public double progress() {
        return blocks <= 0 ? 0 : Math.min(1, done / blocks);
    }

    /** Sets the pipe and length, clamped to the machine's limits (whatever the client sent); a change scraps the pipe
     *  bent for the kit. */
    public void configure(int sizeIndex, boolean light, int blocks) {
        apply(sizeIndex, light, blocks);
        needPublish();
    }

    void apply(int sizeIndex, boolean light, int blocks) {
        sizeIndex = (int) Utils.limit(sizeIndex, 0, descriptor.maxSizeIndex);
        blocks = (int) Utils.limit(blocks, 1, PipeBenderDescriptor.maxBlocks(new PipeSpec(PipeSpec.sizeAt(sizeIndex), false, light)));
        if (sizeIndex != this.sizeIndex || light != this.light || blocks != this.blocks) done = 0;
        this.sizeIndex = sizeIndex;
        this.light = light;
        this.blocks = blocks;
    }

    /** Before a kit is started its metal follows the plates in the slot (those this machine bends). */
    void followPlates() {
        int t = PipeKitRecipes.plateTier(inventory.getItem(PLATES));
        if (done <= 0 && t >= 0 && descriptor.bends(t)) metal = t;
    }

    /** Tops the metal's buffer up from the slot, a plate at a time, until it holds need (false: the slot ran out of
     *  plates of the metal first). */
    boolean fill(double need) {
        while (plates[metal] < need - 1e-9) {
            ItemStack s = inventory.getItem(PLATES);
            if (PipeKitRecipes.plateTier(s) != metal) return false;
            inventory.removeItem(PLATES, 1);
            plates[metal] += 1;
        }
        return true;
    }

    public final IProcess process = this::tick;

    /** A tick's bending (public for GameTests). */
    public void tick(double dt) {
        watts = 0;
        if (!running) {
            status = STOPPED;
            return;
        }
        followPlates();
        ItemStack out = inventory.getItem(OUT), kit = product();
        if (!out.isEmpty() && !KitItem.poursWhole(kit, out)) {
            status = OUTPUT_FULL;
            return;
        }
        PipeSpec spec = spec();
        double jpb = PipeBenderDescriptor.energyPerBlock(spec), ppb = PipeBenderDescriptor.platesPerBlock(spec);
        double step = Math.min(machine.ratedJoulesPerTick() / jpb, blocks - done);
        if (!fill(step * ppb)) {
            ItemStack s = inventory.getItem(PLATES);
            // (plates of the other metal: a 48 V machine given alloy, or a kit started on the other)
            status = PipeKitRecipes.plateTier(s) < 0 ? NO_PLATES : metal == 0 ? NEEDS_IRON : NEEDS_ALLOY;
            return;
        }
        double got = machine.takeJoules(step * jpb);
        watts = got / Math.max(1e-6, dt);
        double d = got / jpb;
        done += d;
        plates[metal] = Math.max(0, plates[metal] - d * ppb);
        status = got > 0 ? RUNNING : NO_POWER;
        if (done >= blocks - 1e-9) {
            if (out.isEmpty()) inventory.setItem(OUT, kit);
            else PipeKitItem.topUp(out, kit, spec);
            done = 0;
            // one kit a Start, as the wire drawer
            running = false;
            status = STOPPED;
            inventory.setChanged();
            needPublish();
        }
    }

    // ---- the rest

    @Override
    public byte networkUnserialize(DataInputStream stream) {
        byte type = super.networkUnserialize(stream);
        try {
            if (type == SET) {
                String[] f = stream.readUTF().split(",");
                // (not while bending: the screen greys its settings then; a stale packet mustn't scrap the kit)
                if (f.length == 3 && !running) configure(Integer.parseInt(f[0]), Boolean.parseBoolean(f[1]), Integer.parseInt(f[2]));
            } else if (type == RUN) {
                running = stream.readBoolean();
                needPublish();
            }
        } catch (IOException | NumberFormatException e) {
            e.printStackTrace();
        }
        return type;
    }

    @Override
    public void networkSerialize(DataOutputStream stream) {
        super.networkSerialize(stream);
        try {
            stream.writeByte(sizeIndex);
            stream.writeBoolean(light);
            stream.writeShort(blocks);
            stream.writeByte(metal);
            stream.writeBoolean(running);
            stream.writeByte(status);
            stream.writeFloat((float) progress());
            stream.writeFloat((float) plates[0]);
            stream.writeFloat((float) plates[1]);
            stream.writeFloat((float) watts);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public void writeToNBT(CompoundTag nbt) {
        super.writeToNBT(nbt);
        nbt.putDouble("size", PipeSpec.sizeAt(sizeIndex));   // (the size, not its index: a size added later keeps the rest)
        nbt.putBoolean("light", light);
        nbt.putInt("blocks", blocks);
        nbt.putInt("metal", metal);
        nbt.putBoolean("running", running);
        nbt.putDouble("done", done);
        nbt.putDouble("iron", plates[0]);
        nbt.putDouble("alloy", plates[1]);
    }

    @Override
    public void readFromNBT(CompoundTag nbt) {
        super.readFromNBT(nbt);
        double d = nbt.getDoubleOr("done", 0);
        apply(nearestSizeIndex(nbt.getDoubleOr("size", 1)), nbt.getBooleanOr("light", light), nbt.getIntOr("blocks", blocks));
        int m = nbt.getIntOr("metal", 0);
        metal = descriptor.bends(m) ? m : 0;
        done = Utils.limit(Utils.finiteOr(d, 0), 0, blocks);
        running = nbt.getBooleanOr("running", false);
        plates[0] = Utils.finiteOr(nbt.getDoubleOr("iron", 0), 0);
        plates[1] = Utils.finiteOr(nbt.getDoubleOr("alloy", 0), 0);
    }

    /** The index (PipeSpec.sizeIndex) of the size nearest a saved one (a size no longer offered: the closest that is). */
    static int nearestSizeIndex(double size) {
        double s = PipeSpec.saneSize(size);
        int best = 0;
        for (int i = 1; i <= PipeSpec.SIZES.length; i++)
            if (Math.abs(PipeSpec.sizeAt(i) - s) < Math.abs(PipeSpec.sizeAt(best) - s)) best = i;
        return best;
    }

    @Override
    public Container getInventory() {
        return inventory;
    }

    @Override
    public boolean onBlockActivated(net.minecraft.world.entity.player.Player player, Direction side, float vx, float vy, float vz) {
        return false;
    }

    @Override
    public boolean hasGui() {
        return true;
    }

    @Override
    public ElectricalLoad getElectricalLoad(Direction side, LRDU lrdu) {
        return machine.powerLoad();
    }

    @Override
    public ThermalLoad getThermalLoad(Direction side, LRDU lrdu) {
        return null;
    }

    @Override
    public int getConnectionMask(Direction side, LRDU lrdu) {
        if (lrdu != LRDU.Down) return 0;
        return machine.connectionMask(side);
    }

    @Override
    public void initialize() {
        connect();
    }

    @Override
    public void inventoryChange(Container inventory) {
        super.inventoryChange(inventory);
        followPlates();   // (so the screen's cost and the Jade line name the metal before Start)
        needPublish();
    }

    @Override
    public String multiMeterString(Direction side) {
        return Utils.plotUIP(machine.volts(), machine.amps());
    }

    @Override
    public String thermoMeterString(Direction side) {
        return null;
    }

    /** "Pipe kit: 16 blocks of 1.25 light iron". */
    public static String jobText(PipeSpec spec, int blocks) {
        return I18N.tr("Pipe kit: %1$ of %2$", mods.eln.node.voxel.KitItem.blockCount(blocks), spec.name());
    }

    public static String statusText(byte status) {
        return switch (status) {
            case RUNNING -> I18N.tr("Bending pipe");
            case NO_PLATES -> I18N.tr("Needs plates");
            case NEEDS_IRON -> I18N.tr("Needs iron plates");
            case NEEDS_ALLOY -> I18N.tr("Needs alloy plates");
            case OUTPUT_FULL -> I18N.tr("Output full");
            case NO_POWER -> I18N.tr("No power");
            default -> I18N.tr("Stopped");
        };
    }

    @Override
    public Map<String, String> getWaila() {
        return mods.eln.compat.jade.ProbeLines.of()
            .addAll(machine.wailaLines())
            .headline(I18N.tr("Making"), jobText(spec(), blocks))
            .headline(I18N.tr("State"), statusText(status) + (running && done > 0 ? " (" + Utils.plotPercent(progress()) + ")" : ""));
    }

    /** Its power terminal and the spec's nominal: Jade says "No power" under 2 % of it (node/PoweredDevice). */
    @Override
    public mods.eln.sim.ElectricalLoad powerLoad() {
        return machine.powerLoad();
    }

    @Override
    public double nominalVolts() {
        return machine.spec().nominalVolts();
    }
}
