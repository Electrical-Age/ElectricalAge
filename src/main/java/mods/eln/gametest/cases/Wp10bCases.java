package mods.eln.gametest.cases;

import mods.eln.Eln;
import mods.eln.misc.Direction;
import mods.eln.misc.FunctionTable;
import mods.eln.misc.LRDU;
import mods.eln.node.NodeManager;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeElement;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.ThermalLoad;
import mods.eln.sim.mna.component.PowerSource;
import mods.eln.sim.mna.component.Resistor;
import mods.eln.sixnode.electricalsource.ElectricalSourceElement;
import mods.eln.transparentnode.LargeRheostatDescriptor;
import mods.eln.transparentnode.LargeRheostatElement;
import mods.eln.transparentnode.electricalantennarx.ElectricalAntennaRxElement;
import mods.eln.transparentnode.electricalantennatx.ElectricalAntennaTxElement;
import mods.eln.transparentnode.heatfurnace.HeatFurnaceElement;
import mods.eln.transparentnode.solarpanel.SolarPanelElement;
import mods.eln.transparentnode.teleporter.TeleporterElement;
import mods.eln.transparentnode.thermaldissipatoractive.ThermalDissipatorActiveElement;
import mods.eln.transparentnode.thermaldissipatorpassive.ThermalDissipatorPassiveElement;
import mods.eln.transparentnode.turret.TurretElement;
import mods.eln.transparentnode.waterturbine.WaterTurbineElement;
import mods.eln.transparentnode.windturbine.WindTurbineElement;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.BlockPos;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.lang.reflect.Method;
import java.util.List;

import static mods.eln.gametest.TestContext.field;
import static mods.eln.gametest.cases.Wp10aCases.off;
import static mods.eln.gametest.cases.Wp9aCases.f;
import static mods.eln.gametest.cases.Wp9cCases.TICK;
import static mods.eln.gametest.cases.Wp9cCases.elapsed;
import static mods.eln.gametest.cases.Wp9cCases.setField;
import static mods.eln.gametest.cases.Wp9cCases.within;

/**
 * Selftest cases of device batch Wp10b (registry/batch/Wp10bContent): transparent-node generators and thermal devices.
 * <p>
 * Thermal loads hold the temperature above ambient (Tc; ambient = 0). A lone thermal load with Rp to ambient and
 * capacity C decays as T(t) = T0 exp(-t / (Rp C)); EA's dissipator descriptor sets C = P_nom tau / T_nom and
 * Rp = T_nom / P_nom, so Rp C = tau (nominalTao, 10 s for the small passive dissipator). Elapsed time = world ticks
 * between build and measure * 0.05 s, judged with +-1.5 ticks. Electrical model as wp9a/wp10a: connection(a, b) =
 * Rs(a) + Rs(b), read from the loads.
 * Generators whose input is weather/sky dependent (solar, wind) are checked against the device's own input function
 * evaluated at measure time (P = Pmax * light, P = PfW(wind)), not against a fixed number.
 * Not tested server-side: water turbine with water (flowing water would spread over the lab world; only "no water ->
 * no power" is checked), heat furnaces burning (fuel + regulator items; only idle at ambient), active dissipator fan
 * (placement only), teleporting and turret aiming/shooting (need entities; placement, ghosts and idle state only),
 * 200V variants (same elements).
 */
public final class Wp10bCases {
    private Wp10bCases() {
    }

    // damage = subId + (id << 6), 1.7.10 ids
    static final int SIGNAL_SOURCE = 1 + (3 << 6);
    static final int GROUND = 0 + (2 << 6);
    static final int HEAT_FURNACE = 0 + (3 << 6);
    static final int FUEL_HEAT_FURNACE = 1 + (3 << 6);
    static final int ANTENNA_TX_LOW = 0 + (7 << 6);
    static final int ANTENNA_RX_LOW = 1 + (7 << 6);
    static final int SOLAR_SMALL = 1 + (48 << 6);
    static final int WIND_TURBINE = 0 + (49 << 6);
    static final int WATER_TURBINE = 16 + (49 << 6);
    static final int DISSIPATOR_PASSIVE = 0 + (64 << 6);
    static final int DISSIPATOR_ACTIVE = 32 + (64 << 6);
    static final int TELEPORTER = 0 + (65 << 6);
    static final int TURRET = 0 + (66 << 6);
    static final int FUEL_GENERATOR_50V = 1 + (67 << 6);
    static final int LARGE_RHEOSTAT = 39 + (96 << 6);

    public static void addTo(List<TestCase> cases) {
        cases.add(new DissipatorCase());
        cases.add(new FurnaceFlue());
        cases.add(new FurnaceFlueChoke());
        cases.add(new LargeRheostatCase(true));
        cases.add(new LargeRheostatCase(false));
        cases.add(new RemovedMachine("heat turbine", 1 + (4 << 6), "50v_turbine", "warmLoadTc"));   // (eln-ids: transparent_node@257)
        cases.add(new RemovedMachine("heat turbine", 8 + (4 << 6), "200v_turbine", "warmLoadTc"));  // (@264)
        cases.add(new RemovedMachine("servo drive", 86 << 6, "linear_servo_drive", "speedLimit"));   // (@5504)
        cases.add(new RemovedFace("floor sensor", 6 + (117 << 6), "floor_sensor"));   // (six_node@7494)
        cases.add(new FuelGeneratorCase());
        cases.add(new SolarCase());
        cases.add(new WindWaterCase());
        cases.add(new AntennaCase());
        cases.add(new TeleporterCase());
        cases.add(new IdleCase());
        cases.add(new HeatFurnaceExternalCase());
        cases.add(new HeatFurnaceFuelRemainder());
        cases.add(new HeatFurnaceToggleKeepsSettings());
        cases.add(new SteamExplained());
        cases.add(new HeatFurnaceTrimmerCase());
        cases.add(new HeatFurnaceModelCase());
        cases.add(new FuelHeatFurnaceModelCase());
    }

    // ------------------------------------------------------------------ helpers

    /** Right click on a transparent node with `held` in the main hand; returns what the hand holds afterwards. */
    static ItemStack click(TestContext ctx, TransparentNodeElement e, ItemStack held) {
        return ctx.holding(held, p -> {
            e.onBlockActivated(p, Direction.YP, 0.5F, 1F, 0.5F);
            return p.getMainHandItem().copy();
        });
    }

    /** Place with the fake player's view chosen so that the placed element's front is `front` (PlayerViewHorizontal). */
    public static TransparentNodeElement placeFacing(TestContext ctx, int damage, BlockPos p, Direction front) {
        FakePlayer fp = ctx.player();
        TransparentNodeDescriptor d = Eln.transparentNodeItem.getDescriptor(damage);
        Direction clicked = Direction.fromIntMinecraftSide(net.minecraft.core.Direction.UP.get3DDataValue()).getInverse();
        float oldYaw = fp.getYRot();
        try {
            for (float yaw = 0; yaw < 360; yaw += 90) {
                fp.setYRot(yaw);
                if (d.getFrontFromPlace(clicked, fp) == front) return ctx.placeTransparent(damage, p);
            }
        } finally {
            fp.setYRot(oldYaw);
        }
        throw new IllegalStateException("no view gives " + d.name + " the front " + front);
    }

    static BlockPos pos(TransparentNodeElement e) {
        return new BlockPos(e.node.coordonate.x, e.node.coordonate.y, e.node.coordonate.z);
    }

    static ElectricalLoad tload(TransparentNodeElement e, Direction side) {
        ElectricalLoad l = e.getElectricalLoad(side, LRDU.Down);
        if (l == null) throw new IllegalStateException("no load on " + side + " of " + e);
        return l;
    }

    static int ghosts(TestContext ctx, BlockPos center, int r) {
        int n = 0;
        for (BlockPos p : BlockPos.betweenClosed(center.offset(-r, -r, -r), center.offset(r, r, r)))
            if (ctx.world().getBlockState(p).getBlock() == Eln.ghostBlock) n++;
        return n;
    }

    static Object callPrefix(Object o, String prefix) {
        for (Method m : o.getClass().getMethods()) {
            if (m.getName().startsWith(prefix) && m.getParameterCount() == 0) {
                try {
                    return m.invoke(o);
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
            }
        }
        throw new IllegalStateException("no method " + prefix + "* in " + o.getClass());
    }

    static double decay(double t0, double tau, double t) {
        return t0 * Math.exp(-t / tau);
    }

    // ------------------------------------------------------------------ cases

    /**
     * Two Small Passive Thermal Dissipators (P_nom 250 W at T_nom 30 K, tau 10 s), warmed to 100 K. A: water bucket ->
     * T halves to 50 K, the bucket comes back empty; B: 2 ice blocks, one used -> T * 0.2 = 20 K. Then free decay:
     * T = T0 exp(-t / 10 s). An Active Dissipator is only placed (its fan needs a powered network).
     */
    static final class DissipatorCase implements TestCase {
        ThermalDissipatorPassiveElement a, b;
        TransparentNodeElement active;
        ItemStack afterWater, afterIce;
        long t0;

        public String name() {
            return "wp10b passive dissipator";
        }

        public int width() {
            return 8;
        }

        public void build(TestContext ctx) {
            a = (ThermalDissipatorPassiveElement) ctx.placeTransparent(DISSIPATOR_PASSIVE, ctx.at(1, 1, 1));
            b = (ThermalDissipatorPassiveElement) ctx.placeTransparent(DISSIPATOR_PASSIVE, ctx.at(4, 1, 1));
            active = ctx.placeTransparent(DISSIPATOR_ACTIVE, ctx.at(7, 1, 1));
            TestContext.<ThermalLoad>field(a, "thermalLoad").Tc = 100;
            TestContext.<ThermalLoad>field(b, "thermalLoad").Tc = 100;
            afterWater = click(ctx, a, new ItemStack(Items.WATER_BUCKET));
            afterIce = click(ctx, b, new ItemStack(Blocks.ICE, 2));
            t0 = ctx.world().getGameTime();
        }

        public void measure(TestContext ctx) {
            double t = elapsed(ctx, t0);
            ThermalLoad la = field(a, "thermalLoad"), lb = field(b, "thermalLoad");
            ctx.checkValue("wp10b dissipator time constant Rp * C [s] (= nominalTao)", la.Rp * la.C, 10);
            ctx.check("wp10b dissipator water bucket returns an empty bucket", afterWater.getItem() == Items.BUCKET, String.valueOf(afterWater));
            ctx.check("wp10b dissipator ice: one of two used", afterIce.getItem() == net.minecraft.world.level.block.Blocks.ICE.asItem()
                && afterIce.getCount() == 1, String.valueOf(afterIce));
            double tol = 1.5 * TICK;
            within(ctx, f("wp10b dissipator after water [K] (100 / 2 * exp(-%.2f s / 10 s))", t), la.Tc, decay(50, 10, t),
                Math.abs(decay(50, 10, t - tol) - decay(50, 10, t + tol)) / 2 + 0.01 * decay(50, 10, t));
            within(ctx, f("wp10b dissipator after ice [K] (100 * 0.2 * exp(-%.2f s / 10 s))", t), lb.Tc, decay(20, 10, t),
                Math.abs(decay(20, 10, t - tol) - decay(20, 10, t + tol)) / 2 + 0.01 * decay(20, 10, t));
            ctx.check("wp10b active dissipator placed", active instanceof ThermalDissipatorActiveElement, String.valueOf(active));
        }
    }

    /**
     * Large Rheostat (core: 24 coal dust -> E12 from 1 ohm, index 24 = 100 ohm), control pin at SVU (normalized 1 ->
     * R = (1 + 0.01) / 1.01 * 100 = 100 ohm), between an LVU source (LV cable) and a ground cable.
     * I = LVU / (Rs(src) + 2 Rs(cable) + Rs(a) + R + Rs(b) + Rs(ground)); heat = I^2 R into its thermal load. With
     * nothing on the control pin it is at full resistance too (Baughn 2026-11-27).
     */
    static final class LargeRheostatCase implements TestCase {
        final boolean signalled;
        LargeRheostatElement rh;
        TransparentNodeElement e;
        mods.eln.node.six.SixNodeElement src, cable, gnd;

        public String name() {
            return signalled ? "wp10b large rheostat" : "wp10b large rheostat unconnected";
        }

        LargeRheostatCase(boolean signalled) {
            this.signalled = signalled;
        }

        public int width() {
            return 5;
        }

        public void build(TestContext ctx) {
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            BlockPos p = ctx.at(2, 1, 1);
            e = placeFacing(ctx, LARGE_RHEOSTAT, p, Direction.ZN); // control pin toward z0, a/b terminals along X
            l.used.add(p);
            rh = (LargeRheostatElement) e;
            rh.getInventory().setItem(0, Wp9aCases.coal(24)); // ResistorContainer.coreId
            rh.getInventory().setChanged();
            rh.inventoryChange(rh.getInventory());
            mods.eln.node.six.SixNodeElement[] fed = l.feed(p, rh.front.right()); // aLoad side
            src = fed[0];
            cable = fed[1];
            gnd = l.six(GROUND, off(p, rh.front.left()));
            if (!signalled) return;
            BlockPos cp = off(p, rh.front);
            ElectricalSourceElement s = (ElectricalSourceElement) l.six(SIGNAL_SOURCE, cp);
            ctx.setVolts(s, Eln.SVU);
        }

        public void measure(TestContext ctx) {
            LargeRheostatDescriptor d = (LargeRheostatDescriptor) rh.getDescriptor();
            ctx.checkValue(name() + " nominal R [ohm] (E12 index 24 = 100)", rh.getNominalRs(), 100);
            ctx.check(name() + ": control connected iff a signal source is", rh.getControl().isConnected() == signalled, "");
            Resistor r = rh.getResistor();
            ctx.checkValue(name() + (signalled ? " R at control SVU" : " R, control unconnected") + " [ohm] ((1 + 0.01) / 1.01 * nominal)", r.getR(), rh.getNominalRs());
            double rt = src.getElectricalLoad(LRDU.Up).getRs() + 2 * cable.getElectricalLoad(LRDU.Up).getRs()
                + tload(rh, rh.front.right()).getRs() + r.getR() + tload(rh, rh.front.left()).getRs() + gnd.getElectricalLoad(LRDU.Up).getRs();
            ctx.checkValue(name() + " current [A] (LVU / R_total)", Math.abs(r.getI()), Eln.LVU / rt);
            ctx.check(name() + " heats (I^2 R > 0 into its thermal load)", rh.getThermalLoad().Tc > 0,
                f("T %.4f K above ambient, %s", rh.getThermalLoad().Tc, d.name));
        }
    }

    /**
     * Removed machines: the 48V/230V heat turbines (Baughn 2026-11-23; eid 257 and 264), the Linear Servo Drive (Baughn
     * 2026-12-27; 5504). An old save's machine loads as a kept orphan (no node, its tag written back unchanged by the next save), no device or item takes its id or registry name,
     * and the orphan is dropped at the end so it does not outlive the case.
     */
    static final class RemovedMachine implements TestCase {
        final String what;
        final int eid;
        final String registryName;
        /** A number the machine saved. */
        final String key;
        BlockPos pos;
        int dim;
        net.minecraft.nbt.CompoundTag old;

        RemovedMachine(String what, int eid, String registryName, String key) {
            this.what = what;
            this.eid = eid;
            this.registryName = registryName;
            this.key = key;
        }

        public String name() {
            return "wp10b removed " + what + " " + registryName;
        }

        public int width() {
            return 3;
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext ctx) {
            pos = ctx.at(1, 1, 1);
            dim = mods.eln.misc.Dimensions.id(ctx.world());
            net.minecraft.nbt.CompoundTag node = new net.minecraft.nbt.CompoundTag();
            node.putInt("cx", pos.getX());
            node.putInt("cy", pos.getY());
            node.putInt("cz", pos.getZ());
            node.putInt("cd", dim);
            node.putByte("NBOpaque", (byte) 0);
            node.putByte("NBWrap", (byte) 0);
            net.minecraft.nbt.CompoundTag element = new net.minecraft.nbt.CompoundTag();
            element.putByte("others", (byte) Direction.XN.getInt());
            element.putDouble(key, 1.5);
            old = new net.minecraft.nbt.CompoundTag();
            old.putString("tag", "t");
            old.put("node", node);
            old.putShort("eid", (short) eid);
            old.put("element", element);
            net.minecraft.nbt.CompoundTag file = new net.minecraft.nbt.CompoundTag();
            file.put("n0", old.copy());
            NodeManager.instance.loadFromNbt(file, dim);
        }

        public void measure(TestContext ctx) {
            mods.eln.misc.Coordonate at = new mods.eln.misc.Coordonate(pos, ctx.world());
            ctx.check("removed " + what + ": no device registered under its id", !Eln.transparentNodeItem.all().containsKey(eid),
                String.valueOf(Eln.transparentNodeItem.all().get(eid)));
            ctx.check("removed " + what + ": no item or block named " + registryName,
                unregistered(registryName), registryName);
            ctx.check("removed " + what + ": no node built from the old save", NodeManager.instance.getNodeFromCoordonate(at) == null,
                String.valueOf(NodeManager.instance.getNodeFromCoordonate(at)));
            ctx.check("removed " + what + ": kept as an orphan", NodeManager.instance.hasOrphanAt(at), at.toString());
            net.minecraft.nbt.CompoundTag saved = new net.minecraft.nbt.CompoundTag();
            NodeManager.instance.saveToNbt(saved, dim);
            boolean kept = false;
            for (String k : saved.keySet()) if (old.equals(saved.get(k))) kept = true;
            ctx.check("removed " + what + ": the next save writes its tag back unchanged", kept, old.toString());
            ctx.check("removed " + what + ": orphan dropped after the case", NodeManager.instance.dropOrphans(at, "test done") == 1, at.toString());
        }
    }

    /** Is no item and no block called eln:name? */
    static boolean unregistered(String name) {
        var id = net.minecraft.resources.Identifier.parse("eln:" + name);
        return !net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(id) && !net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(id);
    }

    /**
     * A removed six-node device: the Floor Sensor (Baughn 2026-12-27; EID 7494). Its block still loads; its face is kept
     * (taken, its saved data written back unchanged), and no device or item takes its id or registry name.
     */
    static final class RemovedFace implements TestCase {
        final String what;
        final int eid;
        final String registryName;
        BlockPos pos;
        net.minecraft.nbt.CompoundTag data;

        RemovedFace(String what, int eid, String registryName) {
            this.what = what;
            this.eid = eid;
            this.registryName = registryName;
        }

        public String name() {
            return "wp10b removed " + what + " " + registryName;
        }

        public int width() {
            return 3;
        }

        public int ticks() {
            return 1;
        }

        public void build(TestContext ctx) {
            pos = ctx.at(1, 1, 1);
            int dim = mods.eln.misc.Dimensions.id(ctx.world()), side = Direction.YN.getInt();
            net.minecraft.nbt.CompoundTag at = new net.minecraft.nbt.CompoundTag();
            at.putInt("cx", pos.getX());
            at.putInt("cy", pos.getY());
            at.putInt("cz", pos.getZ());
            at.putInt("cd", dim);
            data = new net.minecraft.nbt.CompoundTag();
            data.putByte("sixFront", (byte) 1);
            data.putInt("addr", 30);
            net.minecraft.nbt.CompoundTag node = new net.minecraft.nbt.CompoundTag();
            node.putString("tag", mods.eln.node.voxel.VoxelNode.UUID);
            node.put("node", at);
            for (int i = 0; i < 6; i++) node.putShort("EID" + i, (short) 0);
            node.putShort("EID" + side, (short) eid);
            node.put("ED" + side, data.copy());
            net.minecraft.nbt.CompoundTag file = new net.minecraft.nbt.CompoundTag();
            file.put("n0", node);
            NodeManager.instance.loadFromNbt(file, dim);
            ctx.level().setBlock(pos, mods.eln.registry.ElnRegistry.VOXEL_NODE_BLOCK.get().defaultBlockState(), 3);
        }

        public void measure(TestContext ctx) {
            int side = Direction.YN.getInt();
            ctx.check("removed " + what + ": no device registered under its id", !Eln.sixNodeItem.all().containsKey(eid),
                String.valueOf(Eln.sixNodeItem.all().get(eid)));
            ctx.check("removed " + what + ": no item or block named " + registryName, unregistered(registryName), registryName);
            var v = ctx.voxelByEntity(pos);
            ctx.check("removed " + what + ": its block loads, its face kept and taken", v != null && v.isSideKept(side) && v.getSideEnable(Direction.YN)
                && v.getElement(Direction.YN) == null, String.valueOf(v));
            if (v == null) return;
            net.minecraft.nbt.CompoundTag saved = new net.minecraft.nbt.CompoundTag();
            v.writeToNBT(saved);
            ctx.check("removed " + what + ": the next save writes its face back unchanged", saved.getShortOr("EID" + side, (short) 0) == eid
                && data.equals(saved.getCompoundOrEmpty("ED" + side)), saved.toString());
        }
    }

    /**
     * 50V Fuel Generator (nominal 300 W * fuelGeneratorPowerFactor, Umax = 1.05 LVU, tank 2 buckets, tank energy =
     * tank seconds * nominal P). Lava is no fuel: a lava bucket is refused (tank 0, bucket kept). A bucket of a
     * registered gasoline fuel (if any and bucketable) fills half the tank and comes back empty. With fuel, a click
     * starts it: open circuit -> U = Umax; tank drains at the minimum load 0.1 * P_nom with efficiency factor 1.375:
     * dLevel/dt = 1.375 * 0.1 * P_nom / tank energy.
     */
    static final class FuelGeneratorCase implements TestCase {
        TransparentNodeElement gen;
        ItemStack afterLava, afterFuel;
        String fuelName;
        double level0, lavaLevel;
        long t0;

        public String name() {
            return "wp10b fuel generator";
        }

        public int width() {
            return 4;
        }

        public void build(TestContext ctx) {
            gen = ctx.placeTransparent(FUEL_GENERATOR_50V, ctx.at(2, 1, 1));
            afterLava = click(ctx, gen, new ItemStack(Items.LAVA_BUCKET));
            lavaLevel = ((mods.eln.transparentnode.FuelGeneratorElement) gen).getTankLevel();
            for (net.minecraft.world.level.material.Fluid fl : mods.eln.fluid.FuelRegistry.INSTANCE.fluidListToFluids(mods.eln.fluid.FuelRegistry.INSTANCE.getGasolineList())) {
                String name = mods.eln.fluid.FuelRegistry.INSTANCE.fluidName(fl);
                ItemStack bucket = new ItemStack(fl.getBucket()); // 26.x: the fluid's bucket item (AIR if none)
                if (bucket.isEmpty()) continue;
                fuelName = name;
                afterFuel = click(ctx, gen, bucket);
                break;
            }
            level0 = ((mods.eln.transparentnode.FuelGeneratorElement) gen).getTankLevel();
            if (fuelName == null) {
                level0 = 0.5;
                ((mods.eln.transparentnode.FuelGeneratorElement) gen).inlet.put(mods.eln.oil.Oil.Cut.GASOLINE.source.get(), 1000, 293.15);
            }
            click(ctx, gen, ItemStack.EMPTY); // switch on
            t0 = ctx.world().getGameTime();
        }

        public void measure(TestContext ctx) {
            double t = elapsed(ctx, t0);
            ctx.check("wp10b fuel generator refuses lava (not a fuel): tank empty, bucket kept", lavaLevel == 0 && gen.getWaila().get(mods.eln.i18n.I18N.tr("Fuel")) != null
                && afterLava.getItem() == Items.LAVA_BUCKET, "level " + lavaLevel + ", hand " + afterLava);
            if (fuelName == null) {
                ctx.line("wp10b fuel generator: SKIP bucket fill (no bucketable gasoline fuel registered); tank set to 0.5");
            } else {
                ctx.check("wp10b fuel generator takes a bucket of " + fuelName + ": half tank, empty bucket back",
                    Math.abs(level0 - 0.5) < 1e-3 && afterFuel.getItem() == Items.BUCKET, "level " + level0 + ", hand " + afterFuel);
            }
            boolean on = (Boolean) callPrefix(gen, "getOn");
            double umax = Eln.LVU * 1.05;
            ElectricalLoad pos = field(gen, "positiveLoad");
            ctx.check("wp10b fuel generator running", on, "on " + on);
            ctx.checkValue("wp10b fuel generator open-circuit voltage [V] (Umax = 1.05 * LVU)", pos.getU(), umax);
            double pNom = 300 * Eln.fuelGeneratorPowerFactor;
            double rate = 1.375 * 0.1 * pNom / (Eln.fuelGeneratorTankCapacity * pNom);
            // (the fuel it burnt, as a share of the old tank: its vessel's liquid also flashes a little into its gas cap)
            double level = level0 - ((mods.eln.transparentnode.FuelGeneratorElement) gen).burntMb / mods.eln.transparentnode.FuelGeneratorElement.TANK_MB;
            within(ctx, f("wp10b fuel generator fuel used in %.2f s (1.375 * 0.1 P_nom / tank energy * t)", t), level0 - level, rate * t,
                rate * 1.5 * TICK + rate * t * 0.01);
        }
    }


    /**
     * Small Solar Panel: its diode curve follows light = cos(panel angle - sun angle), halved by rain and by thunder,
     * attenuated by blocks on the ray to the sun (SolarPannelSlowProcess.getSolarLight, refreshed every 0.1..0.2 s);
     * checked by SolarCases.checkCurve (1.12 checked P = Pmax * light of its constant-power source).
     */
    static final class SolarCase implements TestCase {
        SolarPanelElement panel;

        public String name() {
            return "wp10b solar panel";
        }

        public int width() {
            return 4;
        }

        public void build(TestContext ctx) {
            panel = (SolarPanelElement) ctx.placeTransparent(SOLAR_SMALL, ctx.at(2, 1, 1));
        }

        public void measure(TestContext ctx) {
            SolarCases.checkCurve(ctx, panel, "wp10b solar panel");
        }
    }

    /**
     * Wind Turbine: P = PfW(wind) with wind = |Eln wind at the rotor height| * environment factor (1 - 0.07 per block
     * around the rotor beyond 2); checked against its own getWind() at measure time; 7 ghost blocks (mast + blades).
     * Water Turbine without water (its water block, the platform stone under x7, is made air: placement needs air/water): water
     * factor -1 -> power stays 0.
     */
    static final class WindWaterCase implements TestCase {
        WindTurbineElement wind;
        WaterTurbineElement water;

        public String name() {
            return "wp10b wind + water turbine";
        }

        public int width() {
            return 8;
        }

        /** The mast and blades reach y + 3; GameTest encases each box in barriers, so the box must hold them. */
        public int height() {
            return 5;
        }

        public void build(TestContext ctx) {
            wind = (WindTurbineElement) ctx.placeTransparent(WIND_TURBINE, ctx.at(2, 1, 1));
            // WaterTurbineDescriptor.checkCanPlaceWater: the water block (waterCoord rotated by the front, here
            // (1,-1,0) = the platform stone under x7) must be air or water, else placement is refused. Make it air.
            BlockPos wp = ctx.at(6, 1, 1);
            mods.eln.misc.Coordonate wc = field(Eln.transparentNodeItem.getDescriptor(WATER_TURBINE), "waterCoord");
            int[] v = {wc.x, wc.y, wc.z};
            Direction.XN.rotateFromXN(v);
            ctx.world().removeBlock(wp.offset(v[0], v[1], v[2]), false);
            water = (WaterTurbineElement) placeFacing(ctx, WATER_TURBINE, wp, Direction.XN);
        }

        public void measure(TestContext ctx) {
            Object process = field(wind, "slowProcess");
            double w = (double) Wp9cCases.call(process, "getWind");
            FunctionTable pfw = field(field(wind, "descriptor"), "PfW");
            PowerSource ps = field(wind, "powerSource");
            within(ctx, f("wp10b wind turbine power [W] (PfW(wind %.3f))", w), ps.getP(), pfw.getValue(w), 0.01 * pfw.getValue(w) + 1e-9);
            // another mod's wind (Utils.windSource: Watershed's wind map): used where it has one, scaled by height like EA's
            mods.eln.misc.Coordonate wc = new mods.eln.misc.Coordonate(pos(wind), ctx.world());
            var before = mods.eln.misc.Utils.windSource;
            try {
                mods.eln.misc.Utils.windSource = (l, p) -> 12.0;
                double got = mods.eln.misc.Utils.getWind(wc, 3), want = 12.0 * Math.min(Math.max(wc.y + 3, 0), 100) / 100.0;
                within(ctx, "wp10b wind from another mod's wind source [m/s]", got, want, 1e-9);
                mods.eln.misc.Utils.windSource = (l, p) -> Double.NaN;
                within(ctx, "wp10b no wind there from the source: EA's own", mods.eln.misc.Utils.getWind(wc, 3),
                    mods.eln.misc.Utils.getWind(wc.dimention, wc.y + 3), 1e-9);
            } finally {
                mods.eln.misc.Utils.windSource = before;
            }
            int g = ghosts(ctx, pos(wind), 3);
            ctx.check("wp10b wind turbine ghost blocks (mast 3 + blades 4)", g == 7, g + " ghost block(s)");
            Object wp = field(water, "slowProcess");
            double factor = (double) Wp9cCases.call(wp, "getWaterFactor");
            PowerSource wps = field(water, "powerSource");
            ctx.check("wp10b water turbine without water: factor -1, P = 0", factor == -1 && Math.abs(wps.getP()) < 1e-9,
                f("factor %.3f, P %.4f W", factor, wps.getP()));
        }
    }

    /**
     * Low Power Transmitter / Receiver Antennas 4 blocks apart, facing each other (fronts set as when placed against
     * walls: tx +X, rx -X). The tx finds the rx on its first scan; efficiency = 1 - (offset + perBlock * distance) with
     * offset = 1 - 0.9, perBlock = (0.9 - 0.7) / range 200 -> 0.896 at 4 blocks, * 0.707 when raining, * 0.707 when
     * thundering.
     */
    static final class AntennaCase implements TestCase {
        ElectricalAntennaTxElement tx;
        ElectricalAntennaRxElement rx;

        public String name() {
            return "wp10b antennas";
        }

        public int width() {
            return 6;
        }

        public void build(TestContext ctx) {
            tx = (ElectricalAntennaTxElement) ctx.placeTransparent(ANTENNA_TX_LOW, ctx.at(1, 1, 1));
            rx = (ElectricalAntennaRxElement) ctx.placeTransparent(ANTENNA_RX_LOW, ctx.at(5, 1, 1));
            tx.front = Direction.XP;
            rx.front = Direction.XN;
            tx.reconnect();
            rx.reconnect();
        }

        public void measure(TestContext ctx) {
            Object found = field(tx, "rxElement");
            ctx.check("wp10b antenna tx found the rx 4 blocks ahead", found == rx, String.valueOf(found));
            double eff = 1 - ((1 - 0.9) + (0.9 - 0.7) / 200 * 4);
            double measured = field(tx, "powerEfficency");
            // x 0.707 for rain, x 0.707 more for thunder, as sampled by the antenna's last update: the weather can
            // change between that and now, so accept any of the three factors
            double factor = measured / eff;
            boolean ok = false;
            for (double w : new double[]{1, 0.707, 0.707 * 0.707}) ok |= Math.abs(factor - w) < 0.01 * w;
            ctx.check("wp10b antenna link efficiency (1 - 0.1 - 0.001 * 4) x weather (1 / 0.707 / 0.5)", ok,
                String.format("measured %.4f = %.4f x %.4f", measured, eff, factor));
        }
    }

    /**
     * Experimental Transporter: spawn delta (4, 0, 0) and 22 ghost blocks (platform, walls, roof, floor marker, door
     * frame) plus its closed door (2). Placed so its front is -X (no rotation of the ghost group). Broken: the ghosts go.
     */
    static final class TeleporterCase implements TestCase {
        TeleporterElement tp;
        BlockPos clicked;

        public String name() {
            return "wp10b teleporter";
        }

        public int width() {
            return 8;
        }

        public void build(TestContext ctx) {
            clicked = ctx.at(1, 1, 1);
            tp = (TeleporterElement) placeFacing(ctx, TELEPORTER, clicked, Direction.XN);
        }

        public void measure(TestContext ctx) {
            BlockPos p = pos(tp);
            ctx.check("wp10b teleporter node at the clicked position + spawn delta (4, 0, 0)", p.equals(clicked.offset(4, 0, 0)), String.valueOf(p));
            int g = ghosts(ctx, p, 4);
            ctx.check("wp10b teleporter ghost blocks (22 structure + 2 closed door)", g == 24 || g == 22, g + " ghost block(s)");
            ctx.world().removeBlock(p, false);
            int left = ghosts(ctx, p, 4);
            ctx.check("wp10b teleporter broken: ghosts removed, node gone", left == 0
                && NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(p.getX(), p.getY(), p.getZ(), ctx.world())) == null,
                left + " ghost(s) left");
        }
    }

    /**
     * The stone heat furnace's coal oven model (Baughn 2026-11-03, mods.eln.cad.models.HeatFurnace): it loads with its
     * body, the fire bed behind the window and the window's pane, its hitbox is the model's, and the fire's full
     * brightness is at the power of all four chambers.
     */
    static final class HeatFurnaceModelCase implements TestCase {
        public String name() {
            return "wp10b heat furnace model";
        }

        public void build(TestContext ctx) {
        }

        public void measure(TestContext ctx) {
            var obj = mods.eln.Eln.obj.getObj("stonefurnace");
            ctx.check("wp10b heat furnace model: parts main, glow and glass", obj != null && obj.getPart("main") != null
                && obj.getPart("glow") != null && obj.getPart("glass") != null, "" + obj);
            var d = (mods.eln.transparentnode.heatfurnace.HeatFurnaceDescriptor) mods.eln.Eln.transparentNodeItem.getDescriptor(HEAT_FURNACE);
            ctx.check("wp10b heat furnace model: the model's hitbox", d.modelHitbox() != null, "" + d.modelHitbox());
            within(ctx, "wp10b heat furnace model: the glow's full power [W]", d.maxPower(), 3000, 1e-6);
        }
    }

    /**
     * The fuel heat furnace's oil heater model (Baughn 2026-11-03, mods.eln.cad.models.FuelHeater): it loads with its
     * housing, a burner gun of each size, both lamps, the flame behind the sight port and the port's pane, its hitbox is
     * the model's, and the flame's full brightness is the big burner's power (type 0, the strongest).
     */
    static final class FuelHeatFurnaceModelCase implements TestCase {
        public String name() {
            return "wp10b fuel heat furnace model";
        }

        public void build(TestContext ctx) {
        }

        public void measure(TestContext ctx) {
            var d = (mods.eln.transparentnode.FuelHeatFurnaceDescriptor) mods.eln.Eln.transparentNodeItem.getDescriptor(FUEL_HEAT_FURNACE);
            ctx.check("wp10b fuel heat furnace model: its parts", d.hasParts("main", "burnerbig", "burnermedium", "burnersmall", "powerled",
                "heatled", "glow", "glass"), "" + mods.eln.Eln.obj.getObj("fuelheater"));
            ctx.check("wp10b fuel heat furnace model: the model's hitbox", d.modelHitbox() != null, "" + d.modelHitbox());
            double big = mods.eln.item.FuelBurnerDescriptor.Companion.powerForType(0), medium = mods.eln.item.FuelBurnerDescriptor.Companion.powerForType(1),
                small = mods.eln.item.FuelBurnerDescriptor.Companion.powerForType(2);
            ctx.check("wp10b fuel heat furnace model: the big burner is the strongest", big > medium && medium > small && small > 0,
                big + " " + medium + " " + small);
        }
    }

    /**
     * Stone heat furnace under external control (Baughn: a player's signal input didn't work): a signal source on its
     * left at half the signal voltage gives the fire half gain and takes fuel; at 0 V it takes no fuel.
     */
    static final class HeatFurnaceExternalCase implements TestCase {
        HeatFurnaceElement half, off;

        public String name() {
            return "wp10b heat furnace external control";
        }

        public int width() {
            return 7;
        }

        public int ticks() {
            return 40;
        }

        HeatFurnaceElement place(TestContext ctx, Wp10aCases.Layout l, int x, float volts, boolean right) {
            BlockPos p = ctx.at(x, 1, 1);
            HeatFurnaceElement f = (HeatFurnaceElement) ctx.placeTransparent(HEAT_FURNACE, p);
            l.used.add(p);
            // as a player: the GUI's toggle packet, and a signal cable between source and furnace, on either side
            f.networkUnserialize(ctx.stream(o -> o.writeByte(HeatFurnaceElement.unserializeToogleControlExternalId)));
            BlockPos cp = off(p, right ? f.front.right() : f.front.left());
            l.six(0 + (32 << 6), cp);   // (signal cable)
            ElectricalSourceElement s = (ElectricalSourceElement) l.six(SIGNAL_SOURCE, cp.south());   // (beside the cable, on the platform)
            ctx.setVolts(s, volts);
            return f;
        }

        public void build(TestContext ctx) {
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            half = place(ctx, l, 1, (float) (mods.eln.Eln.SVU / 2), false);
            off = place(ctx, l, 5, (float) mods.eln.Eln.SVU, true);
        }

        public void measure(TestContext ctx) {
            within(ctx, "wp10b heat furnace: control input reads the signal [V]", half.electricalCmdLoad.getU(), mods.eln.Eln.SVU / 2, 0.05 * mods.eln.Eln.SVU);
            within(ctx, "wp10b heat furnace: half the signal, half the gain", half.furnaceProcess.getGain(), 0.5, 0.05);
            within(ctx, "wp10b heat furnace: full signal on its right side, full gain", off.furnaceProcess.getGain(), 1.0, 0.05);
            ctx.check("wp10b heat furnace: a signal takes fuel (left and right)", half.getTakeFuel() && off.getTakeFuel(),
                "left " + half.getTakeFuel() + ", right " + off.getTakeFuel());
        }
    }

    /**
     * A stone heat furnace leaves what its fuel leaves when burnt (nero 2026-11-14: it ate Occultism's unbreakable core
     * piece, which a vanilla furnace gives back): a lava bucket leaves its bucket in the fuel slot, coal leaves nothing.
     */
    static final class HeatFurnaceFuelRemainder implements TestCase {
        HeatFurnaceElement lava, coal;

        public String name() {
            return "wp10b heat furnace leaves its fuel's remainder";
        }

        public int width() {
            return 7;
        }

        public int ticks() {
            return 40;
        }

        HeatFurnaceElement place(TestContext ctx, int x, net.minecraft.world.item.ItemStack fuel) {
            HeatFurnaceElement f = (HeatFurnaceElement) ctx.placeTransparent(HEAT_FURNACE, ctx.at(x, 1, 1));
            f.getInventory().setItem(mods.eln.transparentnode.heatfurnace.HeatFurnaceContainer.combustibleId, fuel);
            f.setTakeFuel(true);
            f.furnaceProcess.setGain(1);
            return f;
        }

        public void build(TestContext ctx) {
            lava = place(ctx, 1, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.LAVA_BUCKET));
            coal = place(ctx, 5, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COAL));
        }

        public void measure(TestContext ctx) {
            var l = lava.getInventory().getItem(mods.eln.transparentnode.heatfurnace.HeatFurnaceContainer.combustibleId);
            var c = coal.getInventory().getItem(mods.eln.transparentnode.heatfurnace.HeatFurnaceContainer.combustibleId);
            ctx.check("wp10b heat furnace: a burnt lava bucket leaves its bucket in the fuel slot",
                l.is(net.minecraft.world.item.Items.BUCKET) && l.getCount() == 1 && lava.furnaceProcess.combustibleEnergy > 0, String.valueOf(l));
            ctx.check("wp10b heat furnace: burnt coal leaves nothing", c.isEmpty() && coal.furnaceProcess.combustibleEnergy > 0, String.valueOf(c));
        }
    }

    /**
     * Steam explained in game (Erisi's chat review of 2026-10-27, todo #111): a stone heat furnace's Jade says its power
     * now and at full fire with its combustion chambers counted, and what controls it; a boiler's says at what
     * temperature its water boils at its pressure.
     */
    static final class SteamExplained implements TestCase {
        HeatFurnaceElement f;
        mods.eln.oil.BoilerElement b;

        public String name() {
            return "wp10b steam explained in jade";
        }

        public int width() {
            return 5;
        }

        public int ticks() {
            return 20;
        }

        public void build(TestContext ctx) {
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            BlockPos p = ctx.at(1, 1, 1);
            f = (HeatFurnaceElement) ctx.placeTransparent(HEAT_FURNACE, p);
            l.used.add(p);
            f.getInventory().setItem(mods.eln.transparentnode.heatfurnace.HeatFurnaceContainer.combustrionChamberId, mods.eln.Eln.findItemStack("Combustion Chamber", 2));
            b = (mods.eln.oil.BoilerElement) l.device(8 + (82 << 6), 3, 1);
            b.fromTanks(4000, 0);
        }

        public void measure(TestContext ctx) {
            var w = f.getWaila();
            ctx.line("steam explained: furnace " + w + "; boiler " + b.getWaila());
            ctx.check("furnace Jade: power with its combustion chambers counted", w.containsKey("Thermal power") && "2 / 4".equals(w.get("Chambers")), "" + w);
            ctx.check("furnace Jade: without a regulator, its gauge controls it", String.valueOf(w.get("Control")).startsWith("Manual ("), "" + w.get("Control"));
            ctx.check("boiler Jade: where its water boils at its pressure", String.valueOf(b.getWaila().get("Boils at")).endsWith("°C"), "" + b.getWaila().get("Boils at"));
        }
    }

    /**
     * Toggling to external control and back gives the player's settings back (AdventurAgent 1567270870605504572: the
     * gauge came back at 10 % and the fuel declined): gauge 60 %, taking fuel; external with no signal (it declines fuel,
     * gauge at its 10 % floor); internal again: 60 %, taking fuel.
     */
    static final class HeatFurnaceToggleKeepsSettings implements TestCase {
        HeatFurnaceElement f;
        int tick;
        double inExternal = Double.NaN;
        boolean fuelInExternal = true;
        mods.eln.sim.IProcess watch;

        public String name() {
            return "wp10b heat furnace control toggle keeps the settings";
        }

        public int width() {
            return 3;
        }

        public int ticks() {
            return 40;
        }

        public void build(TestContext ctx) {
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            BlockPos p = ctx.at(1, 1, 1);
            f = (HeatFurnaceElement) ctx.placeTransparent(HEAT_FURNACE, p);
            l.used.add(p);
            f.networkUnserialize(ctx.stream(o -> {
                o.writeByte(HeatFurnaceElement.unserializeGain);
                o.writeFloat(0.6f);
            }));
            // (a new furnace already takes fuel: Baughn 1573669111920066631)
            f.networkUnserialize(ctx.stream(o -> o.writeByte(HeatFurnaceElement.unserializeToogleControlExternalId)));
            mods.eln.Eln.simulator.addSlowProcess(watch = dt -> {
                if (++tick == 20) {   // (the signal has driven it a while: read, then back to internal control)
                    inExternal = f.furnaceProcess.getGain();
                    fuelInExternal = f.getTakeFuel();
                    f.networkUnserialize(ctx.stream(o -> o.writeByte(HeatFurnaceElement.unserializeToogleControlExternalId)));
                }
            });
        }

        public void measure(TestContext ctx) {
            mods.eln.Eln.simulator.removeSlowProcess(watch);
            within(ctx, "wp10b heat furnace: external, no signal: the gauge at its floor", inExternal, 0.1, 0.01);
            ctx.check("wp10b heat furnace: external, no signal: it declines fuel", !fuelInExternal, "");
            ctx.check("wp10b heat furnace: back to internal control", !f.getControlExternal(), "");
            within(ctx, "wp10b heat furnace: internal again: the gauge where the player left it", f.furnaceProcess.getGain(), 0.6, 0.001);
            ctx.check("wp10b heat furnace: internal again: taking fuel, as the player left it", f.getTakeFuel(), "");
        }
    }

    /**
     * A Signal Trimmer placed right beside a heat furnace's side, facing it, with no cable between (a player's report via
     * Baughn): the furnace reads its signal. The stone heat furnace on its left with a six-node trimmer and on its right with
     * one hosted in a voxel block (as placed in-world once cables are converted); the fuel heat furnace likewise.
     */
    static final class HeatFurnaceTrimmerCase implements TestCase {
        HeatFurnaceElement left, right;
        TransparentNodeElement fuelLeft, fuelRight;

        public String name() {
            return "wp10b heat furnace with a signal trimmer beside it";
        }

        public int width() {
            return 15;
        }

        public int ticks() {
            return 40;
        }

        static void trimmer(TestContext ctx, Wp10aCases.Layout l, TransparentNodeElement f, boolean onRight, boolean voxel) {
            BlockPos p = f.node.coordonate.pos();
            Direction side = onRight ? f.front.right() : f.front.left();
            BlockPos tp = off(p, side);
            boolean conv = mods.eln.node.voxel.CableConverter.convertOnLoad;
            mods.eln.node.voxel.CableConverter.convertOnLoad = voxel;
            mods.eln.sixnode.electricalgatesource.ElectricalGateSourceElement t;
            try {
                l.used.add(tp);
                t = (mods.eln.sixnode.electricalgatesource.ElectricalGateSourceElement) ctx.placeSix(Wp9cCases.SIGNAL_TRIMMER, tp);
            } finally {
                mods.eln.node.voxel.CableConverter.convertOnLoad = conv;
            }
            Wp9aCases.orient(t, x -> x, side.getInverse());
            t.networkUnserialize(ctx.stream(o -> {
                o.writeByte(mods.eln.sixnode.electricalgatesource.ElectricalGateSourceElement.setVoltagerId);
                o.writeFloat((float) (Eln.SVU / 2));
            }));
        }

        TransparentNodeElement furnace(TestContext ctx, Wp10aCases.Layout l, int damage, int x, boolean onRight, boolean voxel) {
            BlockPos p = ctx.at(x, 1, 1);
            TransparentNodeElement f = ctx.placeTransparent(damage, p);
            l.used.add(p);
            if (f instanceof HeatFurnaceElement h)
                h.networkUnserialize(ctx.stream(o -> o.writeByte(HeatFurnaceElement.unserializeToogleControlExternalId)));
            else
                f.networkUnserialize(ctx.stream(o -> o.writeByte(mods.eln.transparentnode.FuelHeatFurnaceElement.Companion.getExternalControlledToggleEvent())));
            trimmer(ctx, l, f, onRight, voxel);
            return f;
        }

        public void build(TestContext ctx) {
            Wp10aCases.Layout l = new Wp10aCases.Layout(ctx, width());
            left = (HeatFurnaceElement) furnace(ctx, l, HEAT_FURNACE, 1, false, false);
            right = (HeatFurnaceElement) furnace(ctx, l, HEAT_FURNACE, 5, true, true);
            fuelLeft = furnace(ctx, l, FUEL_HEAT_FURNACE, 9, false, true);
            fuelRight = furnace(ctx, l, FUEL_HEAT_FURNACE, 13, true, false);
        }

        public void measure(TestContext ctx) {
            within(ctx, "wp10b heat furnace: a six-node trimmer on its left, no cable [V]", left.electricalCmdLoad.getU(), Eln.SVU / 2, 0.05 * Eln.SVU);
            within(ctx, "wp10b heat furnace: a voxel-hosted trimmer on its right, no cable [V]", right.electricalCmdLoad.getU(), Eln.SVU / 2, 0.05 * Eln.SVU);
            within(ctx, "wp10b heat furnace: half the signal from a trimmer, half the gain", right.furnaceProcess.getGain(), 0.5, 0.05);
            within(ctx, "wp10b fuel heat furnace: a voxel-hosted trimmer on its left [V]",
                TestContext.<ElectricalLoad>field(fuelLeft, "controlLoad").getU(), Eln.SVU / 2, 0.05 * Eln.SVU);
            within(ctx, "wp10b fuel heat furnace: a six-node trimmer on its right [V]",
                TestContext.<ElectricalLoad>field(fuelRight, "controlLoad").getU(), Eln.SVU / 2, 0.05 * Eln.SVU);
        }
    }

    /** Placement + idle state without power: turret (energy buffer 0), stone heat furnace and fuel heat furnace at ambient. */
    static final class IdleCase implements TestCase {
        TurretElement turret;
        HeatFurnaceElement furnace;
        TransparentNodeElement fuelFurnace;

        public String name() {
            return "wp10b idle devices";
        }

        public int width() {
            return 7;
        }

        public void build(TestContext ctx) {
            turret = (TurretElement) ctx.placeTransparent(TURRET, ctx.at(0, 1, 1));
            furnace = (HeatFurnaceElement) ctx.placeTransparent(HEAT_FURNACE, ctx.at(3, 1, 1));
            fuelFurnace = ctx.placeTransparent(FUEL_HEAT_FURNACE, ctx.at(6, 1, 1));
        }

        public void measure(TestContext ctx) {
            ctx.check("wp10b turret idle without power: energy buffer 0", turret.energyBuffer == 0,
                f("buffer %.3f J, charge power %.1f W", turret.energyBuffer, turret.chargePower));
            within(ctx, "wp10b stone heat furnace without fuel stays at ambient [K]", furnace.thermalLoad.Tc, 0, 1e-6);
            ctx.check("wp10b fuel heat furnace placed", fuelFurnace instanceof mods.eln.transparentnode.FuelHeatFurnaceElement,
                String.valueOf(fuelFurnace));
        }
    }

    /**
     * A coal oven's piped flue takes its smoke only up to Flue.PLAIN_CHOKED_PA (Baughn 2026-12-04, "C"): burning hard into
     * a dead-ended pipe, the pipe fills to about that and no further (it pushed shared flues to 3 bar, over an Air
     * Blower's head, and starved a fuel heat furnace beside it). The rest goes up at the oven.
     */
    static final class FurnaceFlueChoke implements TestCase {
        mods.eln.transparentnode.heatfurnace.HeatFurnaceElement piped;
        String err;

        public String id() {
            return "heat_furnace_flue_choke";
        }

        public int width() {
            return 3;
        }

        public int ticks() {
            return 200;
        }

        public void build(TestContext ctx) {
            piped = FurnaceFlue.lit(ctx, ctx.at(1, 1, 1));
            try {
                PipeCases.lay(ctx, ctx.at(1, 2, 1), 0, 8, 0, 8, 8, 12, 8);   // (up from its flange, capped: nowhere to go)
            } catch (IllegalStateException e) {
                err = e.getMessage();
            }
        }

        public void measure(TestContext ctx) {
            ctx.check("flue choke: a pipe goes up from its top flange", err == null, "" + err);
            var n = piped.flue.node;
            double p = n == null ? 0 : mods.eln.fluid.FluidWorld.nodeFor(n).P();
            ctx.line(String.format("flue choke: fire %.0f W, its flue at %.3f bar (choke %.3f bar); %s", piped.furnaceProcess.getP(), p / 1e5,
                mods.eln.fluid.Flue.PLAIN_CHOKED_PA / 1e5, piped.getWaila()));
            ctx.check("flue choke: the dead-ended flue fills toward the choke", p > mods.eln.sim.fluid.Water.P_ATM + 0.3e5, String.format("%.3f bar", p / 1e5));
            ctx.check("flue choke: and no further (well under an Air Blower's head)", p < mods.eln.fluid.Flue.PLAIN_CHOKED_PA + 0.1e5,
                String.format("%.3f bar", p / 1e5));
            ctx.check("flue choke: it says so, and smokes at the oven", piped.flue.choked && piped.flue.smoking
                && piped.getWaila().get("Flue").contains("choked"), piped.getWaila().get("Flue"));
        }
    }

    /**
     * The coal oven's flue (Baughn 2026-11-03): burning, with an iron pipe up from its top flange into a tank, its smoke
     * (eln:flue_gas, hot) goes into the tank; one with nothing on its flange smokes out of its stack. Its load gets 80 %
     * of the fire's power, the smoke 35 % over the ambient.
     */
    static final class FurnaceFlue implements TestCase {
        mods.eln.transparentnode.heatfurnace.HeatFurnaceElement piped, open;
        mods.eln.oil.TankElement tank;
        String err;

        public String id() {
            return "heat_furnace_flue";
        }

        public int width() {
            return 4;
        }

        public int ticks() {
            return 100;
        }

        static mods.eln.transparentnode.heatfurnace.HeatFurnaceElement lit(TestContext ctx, BlockPos p) {
            var f = (mods.eln.transparentnode.heatfurnace.HeatFurnaceElement) ctx.placeTransparent(HEAT_FURNACE, p);
            f.getInventory().setItem(mods.eln.transparentnode.heatfurnace.HeatFurnaceContainer.combustibleId, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COAL, 16));
            f.setTakeFuel(true);
            f.furnaceProcess.setGain(1);
            f.furnaceProcess.fire.set(1);   // (lit and burning hard already: a coal fire takes minutes to come up)
            f.furnaceProcess.combustibleEnergy = f.furnaceProcess.nominalCombustibleEnergy;   // (a full fire bed)
            return f;
        }

        public void build(TestContext ctx) {
            piped = lit(ctx, ctx.at(1, 1, 1));
            try {
                PipeCases.lay(ctx, ctx.at(1, 2, 1), 0, 8, 0, 8, 8, 12, 8, 16, 12, 8);   // (up, then east into the tank's high port)
            } catch (IllegalStateException e) {
                err = e.getMessage();
            }
            ctx.level().setBlockAndUpdate(ctx.at(2, 1, 1), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            tank = PlumbingCases.tank(ctx, PlumbingCases.IRON_TANK, ctx.at(2, 2, 1), mods.eln.misc.Direction.XP);   // (its back, with its side ports, west)
            open = lit(ctx, ctx.at(3, 1, 2));
        }

        public void measure(TestContext ctx) {
            ctx.check("heat furnace flue: a pipe goes up from its top flange", err == null, "" + err);
            int id = mods.eln.sim.fluid.SpeciesRegistry.get().id("eln:flue_gas");
            double smoke = tank.vessel == null || id < 2 ? 0 : tank.vessel.mass(id);
            double T = tank.vessel == null ? 0 : tank.vessel.T();
            ctx.line(String.format("heat furnace flue: P %.0f W, smoke %.6f kg in the tank at %.1f K; piped %s; open %s", piped.furnaceProcess.getP(), smoke, T, piped.getWaila(), open.getWaila()));
            ctx.check("heat furnace flue: its smoke goes up the pipe into the tank", smoke > 1e-5, String.format("%.6f kg", smoke));
            ctx.check("heat furnace flue: and warms it", T > mods.eln.sim.Ambient.kelvin(open.node.coordonate) + 1, String.format("%.1f K", T));
            ctx.check("heat furnace flue: its load gets 80 % of the fire", piped.furnaceProcess.heatShare == 0.8, "" + piped.furnaceProcess.heatShare);
            ctx.check("heat furnace flue: with nothing on its flange it smokes out of its stack", open.getWaila().get("Flue").contains("stack"), open.getWaila().get("Flue"));
        }
    }
}
