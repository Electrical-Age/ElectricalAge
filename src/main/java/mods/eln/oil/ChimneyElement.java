package mods.eln.oil;

import mods.eln.i18n.I18N;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.node.NodePeriodicPublishProcess;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeElement;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.ThermalLoad;
import mods.eln.sim.fluid.EaUnits;
import mods.eln.sim.fluid.FluidDevice;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.Water;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;

import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * The Chimney (ChimneyDescriptor; Baughn 2026-11-27, option C): a small vessel behind the flange on its front (and an
 * opening in its floor, so it can stand right on a furnace's flue), and a stack over it of the bricks stacked on its top (CHIMNEY_BRICKS, up to MAX_STACK blocks counting its own).
 * <p>
 * Gas leaves up the stack inside each fluid step: a gas-only vent to the air as wide as a furnace's own open stack,
 * helped along by the stack draught (Vent.boost). The draught is
 * g H (rho_air - rho_gas): a column of gas lighter (hotter) than the air outside pulls, so a tall stack over hot flue
 * gas holds its foot, and the flue piped to it, below the air's pressure, and a natural-draught furnace on it gets more
 * air. Cold air in a stack pulls nothing. Liquid never goes up it: as the liquid nears the top the vent's float shuts
 * (Baughn: piped oil just doesn't escape), and the vessel and its pipe fill. Air comes down it only once
 * the vessel is BREAKER_BAND below the outlet's pressure. Its floor opening lets anything down, liquid too: on a furnace's
 * flue or a pipe, oil piped into it runs down that way (it still never goes up).
 */
public class ChimneyElement extends TransparentNodeElement implements FluidDevice, mods.eln.fluid.FluidPlacement.Turnable {
    /** Its vessel (m^3: the stack's throat, small so it takes the flue's heat quickly) and height in the block (m); the flange half way up. */
    static final double VESSEL_M3 = 0.05, VESSEL_H = 1.0, FLANGE_Y = 0.5;
    /** Its flange's conductance (the flare's), and the stack's (a furnace's open stack), its way down for air too. */
    static final double PORT_K = 6e-11, STACK_K = mods.eln.fluid.Flue.STACK_K;
    /** The liquid share of the vessel at which the stack's float has shut (it closes over the 2 % under it). */
    static final double FLOAT_SHUT = 0.97;
    /** The tallest stack it reads (blocks, its own counted). */
    public static final int MAX_STACK = 32;
    static final double G = 9.81;
    /** The bricks a stack is built of (a block tag: bricks, stone, deepslate, nether and mud bricks, and more by datapack). */
    public static final net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> CHIMNEY_BRICKS =
        net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK, net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "chimney_bricks"));

    public FluidNode vessel;
    private FluidDevice.Vent stack, airIn;
    private double[] loaded;
    /** Its stack's height (blocks, its own counted), read every second. */
    public int height = 1;
    /** The stack's draught (Pa) and outlet pressure (Pa) this step; what went up it (kg/s, averaged over whole seconds). */
    public double draughtPa, outletPa = Water.P_ATM, ventKgS;
    double meterKg, meterTime;
    /** What it lets off most of, as the client is told ("" for nothing). */
    String venting = "";
    /** The same as players read it (Jade). */
    private String ventingName = "";

    public ChimneyElement(TransparentNode node, TransparentNodeDescriptor d) {
        super(node, d);
        slowProcessList.add(new NodePeriodicPublishProcess(node, 1, 0.5));
        slowProcessList.add(dt -> {
            if ((stackTimer += dt) < 1) return;
            stackTimer = 0;
            int h = readHeight();
            if (h != height) {
                height = h;
                needPublish();
            }
        });
    }

    double stackTimer = 1;

    /**
     * Its stack's height: itself and the chimney bricks straight above it (blocks). Read only while its column is loaded:
     * unloaded, or at start-up before the chunk is, it keeps the height it had (saved), so the draught doesn't collapse
     * when nobody is near (review: the simulation runs in unloaded chunks too).
     */
    int readHeight() {
        var level = node.coordonate.world();
        BlockPos p = node.coordonate.pos();
        if (!level.isLoaded(p.above())) return height;
        int h = 1;
        while (h < MAX_STACK) {
            BlockPos q = p.above(h);
            if (!level.isLoaded(q)) return Math.max(h, height);   // (over the build limit)
            if (!level.getBlockState(q).is(CHIMNEY_BRICKS)) break;
            h++;
        }
        return h;
    }

    @Override
    public Object fluidLevel() {
        return node.coordonate.dimention;
    }

    /** Its openings' names (the HUD line). */
    static final String INLET_LABEL = I18N.tr("Chimney inlet"), FLOOR_LABEL = I18N.tr("Chimney floor opening");

    /** The wrench turns its flange (fluidPorts reads the front each time). */
    @Override
    public void remakePorts() {
    }

    @Override
    public List<FluidPort> fluidPorts() {
        if (vessel == null) return List.of();
        int face = front.toEnumFacing().get3DDataValue();
        long pos = node.coordonate.pos().asLong();
        // the flange on its front, and its floor: set straight on a furnace's flue (its flange on top), it takes the smoke
        return List.of(new FluidPort(vessel, pos, face, FLANGE_Y / VESSEL_H, PORT_K, TankElement.sideSpot(face, 8)).labelled(INLET_LABEL),
            new FluidPort(vessel, pos, 0, 0.0, mods.eln.fluid.Flue.STACK_K).labelled(FLOOR_LABEL));
    }

    @Override
    public List<FluidDevice.Vent> fluidVents() {
        if (stack == null) return List.of();
        return List.of(stack, airIn);
    }

    /**
     * The stack draught (Pa): g H (rho_air - rho_gas) with rho_air the outside air's at the ambient and rho_gas the gas in
     * its vessel (the stack is taken to be full of it); none if the gas is no lighter than the air.
     */
    public static double draught(FluidNode v, int height, double ambK) {
        double gasV = v.volume - v.liquidVolume(), gasKg = 0;
        if (gasV < 0.01 * v.volume) return 0;   // (flooded: no column of gas to pull)
        for (int id = 0; id < v.speciesBound(); id++) gasKg += v.vapour(id);
        double rhoGas = gasKg / gasV, rhoAir = Water.P_ATM / (Water.R_AIR * ambK);
        return Math.max(0, G * height * (rhoAir - rhoGas));
    }

    /** The stack's float: 1 open, 0 shut as the liquid nears the top. */
    double floatOpen(FluidNode v) {
        return FluidDevice.Vent.floatOpen(v, FLOAT_SHUT);
    }

    /**
     * The air outside where the stack ends (K): at its top (the foot, under its own stack, read as underground and
     * colder: review), read by the terrain's height where its chunk isn't loaded.
     */
    double ambient() {
        return mods.eln.sim.Ambient.kelvin(node.coordonate.world(), node.coordonate.pos().above(height));
    }

    /** The stack's brick walls' loss to the air (W/K): a stack left hot by a fire that went out cools over a minute or two. */
    static final double WALL_UA = 0.3;
    /** How far the foot falls under the pull's hold before air comes down the stack (Pa). */
    static final double BREAKER_BAND = 15;

    @Override
    public void beforeFluidStep(double dt) {
        if (vessel == null) return;
        double amb = ambient();
        vessel.wallUA = WALL_UA;
        vessel.wallT = amb;
        // (to 0.01 Pa: a cooling stack's last trembling would keep its network from sleeping)
        draughtPa = Math.round(100 * draught(vessel, height, amb)) / 100.0;
        outletPa = Water.P_ATM - draughtPa;
        double fl = floatOpen(vessel);
        stack.open = fl;
        stack.boost = draughtPa;   // (the stack's gas is lighter than the air by this much, foot to top)
        // (air down the stack once the foot is BREAKER_BAND under the pull's hold: a check valve inside the step; an
        // opening set from the last step's pressure let too much in, and out again, every third step)
        airIn.open = 1;
        airIn.boost = -draughtPa - BREAKER_BAND;
    }

    @Override
    public void afterFluidStep(double dt) {
        if (vessel == null) return;
        // what went up it this step, and what most of it was (the vessel's main gas)
        double kgS = 0;
        if (stack.edge != null) kgS += Math.max(0, stack.edge.flow);
        int most = -1;
        double mostKg = 0;
        for (int id = 0; id < vessel.speciesBound(); id++)
            if (vessel.vapour(id) > mostKg) {
                most = id;
                mostKg = vessel.vapour(id);
            }
        meterKg += kgS * dt;
        meterTime += dt;
        if (meterTime >= 1) {
            ventKgS = meterKg / meterTime;
            meterKg = 0;
            meterTime = 0;
        }
        String what = most < 0 || kgS < 1e-6 ? "" : FlareStackElement.name(most, true);
        if (!what.equals(venting)) {
            venting = what;
            ventingName = most < 0 ? "" : most == mods.eln.sim.fluid.SpeciesRegistry.WATER ? "steam" : mods.eln.sim.fluid.SpeciesRegistry.get().byId(most).displayName();
            needPublish();
        }
    }

    @Override
    public void connectJob() {
        super.connectJob();
        if (vessel != null) mods.eln.fluid.FluidWorld.add(this);
    }

    @Override
    public void disconnectJob() {
        super.disconnectJob();
        mods.eln.fluid.FluidWorld.remove(this);
    }

    @Override
    public void networkSerialize(DataOutputStream stream) {
        super.networkSerialize(stream);
        try {
            stream.writeUTF(venting);
            stream.writeByte(height);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public ElectricalLoad getElectricalLoad(Direction side, LRDU lrdu) {
        return null;
    }

    @Override
    public ThermalLoad getThermalLoad(Direction side, LRDU lrdu) {
        return null;
    }

    @Override
    public int getConnectionMask(Direction side, LRDU lrdu) {
        return 0;
    }

    @Override
    public String multiMeterString(Direction side) {
        return "";
    }

    @Override
    public String thermoMeterString(Direction side) {
        return null;
    }

    @Override
    public void initialize() {
        height = readHeight();
        double amb = ambient();
        FluidNode v = new FluidNode(VESSEL_M3, node.coordonate.y, VESSEL_H, false);
        if (loaded != null) {
            mods.eln.fluid.FluidSaves.restore(v, loaded);
            v.update();
        } else v.fill(0, Water.P_ATM, amb);
        loaded = null;
        vessel = v;
        stack = new FluidDevice.Vent(v, 1.0, STACK_K);
        stack.gasOnly = true;
        airIn = new FluidDevice.Vent(v, 1.0, STACK_K);   // (the stack is open: air comes down it as freely as gas goes up)
        airIn.inward = true;
        connect();
    }

    @Override
    public boolean onBlockActivated(Player player, Direction side, float vx, float vy, float vz) {
        return false;
    }

    @Override
    public void writeToNBT(CompoundTag nbt) {
        super.writeToNBT(nbt);
        if (vessel != null) {
            mods.eln.fluid.FluidWorld.writeBackOf(vessel);
            mods.eln.fluid.FluidSaves.put(nbt, "vessel", vessel);
        }
        nbt.putByte("height", (byte) height);
    }

    @Override
    public void readFromNBT(CompoundTag nbt) {
        super.readFromNBT(nbt);
        loaded = mods.eln.fluid.FluidSaves.array(nbt, "vessel");
        height = Math.max(1, Math.min(MAX_STACK, nbt.getByteOr("height", (byte) 1)));
    }

    @Override
    public Map<String, String> getWaila() {
        var info = mods.eln.compat.jade.ProbeLines.of();
        info.headline(I18N.tr("Venting"), venting.isEmpty() ? I18N.tr("nothing") : String.format("%.1f g/s %s", ventKgS * 1000, ventingName));
        info.headline(I18N.tr("Draught"), String.format(height == 1 ? I18N.tr("%.0f Pa (1 block of stack)") : I18N.tr("%.0f Pa (%d blocks of stack)"), draughtPa, height));
        if (vessel != null) {
            info.headline(I18N.tr("Contents"), EaUnits.composition(vessel));
            if (floatOpen(vessel) < 1) info.headline(I18N.tr("Blocked"), I18N.tr("liquid in it: a chimney takes gas only"));
        }
        return info;
    }

    /** GameTests: the vessel's pressure now (Pa). */
    public double pressure() {
        return vessel == null ? Double.NaN : vessel.P();
    }
}
