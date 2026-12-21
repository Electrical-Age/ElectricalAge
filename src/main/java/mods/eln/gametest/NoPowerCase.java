package mods.eln.gametest;

import mods.eln.Eln;
import mods.eln.compat.jade.VoxelProbe;
import mods.eln.i18n.I18N;
import mods.eln.misc.Direction;
import mods.eln.node.PoweredDevice;
import mods.eln.node.six.SixNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import net.minecraft.core.BlockPos;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Every device that needs line power says "State: No power" first in Jade while it has none (node/PoweredDevice;
 * Baughn 2026-12-21): each device is placed with no cable, and its lines as Jade gets them (VoxelProbe.lines) are read.
 * One switched off says no such thing. Every Machine API device is a PoweredDevice, and so is every device of
 * EXPECTED (the line-powered machines that are not on the Machine API).
 */
final class NoPowerCase implements TestCase {
    public String id() {
        return "no_power_state";
    }

    public int width() {
        return 9;
    }

    public int height() {
        return 7;
    }

    public int depth() {
        return 7;
    }

    public int ticks() {
        return 1;
    }

    public void build(TestContext ctx) {
    }

    /** The element classes (simple names) of line-powered machines not on the Machine API: each must be a PoweredDevice. */
    static final Set<String> EXPECTED = Set.of(
        "OilPumpElement", "BatteryChargerElement", "ElectricalAnvilElement", "AutoMinerElement", "SteamOvenElement",
        "SmelterElement", "SubmersiblePumpElement", "InlinePumpElement", "AirBlowerElement", "ElectricHeaterElement",
        "PipeHeaterElement", "ShaftMotorElement", "ElectricalFurnaceElement", "EggIncubatorElement", "TeleporterElement",
        "ThermalDissipatorActiveElement", "TurretElement", "ElectricalAntennaTxElement");
    /** Of EXPECTED, not placed here (PublishRenderCase.NOT_HERE: it needs a free 3x3x4 volume): checked by its code only. */
    static final Set<String> NOT_PLACED = Set.of("TeleporterElement");

    public void measure(TestContext ctx) {
        BlockPos p = ctx.at(4, 1, 1);
        Map<Object, Boolean> seen = new IdentityHashMap<>();
        Set<String> powered = new TreeSet<>(), notPowered = new TreeSet<>(), wrong = new TreeSet<>(), off = new TreeSet<>();
        Set<String> classes = new TreeSet<>(), failed = new TreeSet<>();
        String state = I18N.tr("State"), noPower = I18N.tr("No power");
        for (var e : Eln.sixNodeItem.all().entrySet()) {
            SixNodeDescriptor d = e.getValue();
            if (seen.put(d, true) != null) continue;
            Object el;
            try {
                var node = ctx.placeSix(e.getKey(), p, Direction.YN).sixNode;
                el = node.sideElementList[Direction.YN.getInt()];
            } catch (RuntimeException ex) {
                failed.add(d.name);
                GoldenSlotsCase.clear(ctx);
                continue;
            }
            if (el != null) classes.add(el.getClass().getSimpleName());
            look(d.name, el, state, noPower, powered, notPowered, wrong, off);
            GoldenSlotsCase.clear(ctx);
        }
        for (var e : Eln.transparentNodeItem.all().entrySet()) {
            TransparentNodeDescriptor d = e.getValue();
            if (seen.put(d, true) != null || PublishRenderCase.NOT_HERE.contains(d.name)) continue;
            Object el;
            try {
                ctx.floor(p.below());
                if (d instanceof mods.eln.oil.SubmersiblePumpDescriptor)   // (it goes in water)
                    ctx.level().setBlock(p, net.minecraft.world.level.block.Blocks.WATER.defaultBlockState(), 2);
                el = ctx.placeTransparent(e.getKey(), p).node.element;
            } catch (RuntimeException ex) {
                failed.add(d.name);
                GoldenSlotsCase.clear(ctx);
                continue;
            }
            if (el != null) classes.add(el.getClass().getSimpleName());
            look(d.name, el, state, noPower, powered, notPowered, wrong, off);
            GoldenSlotsCase.clear(ctx);
        }
        ctx.line("no power: powered devices " + powered + "; switched off when placed " + off + "; not placed (wall or ceiling only, or a setting this box can't give) " + failed);
        Set<String> unseen = new TreeSet<>(EXPECTED);
        unseen.removeAll(classes);
        unseen.removeAll(NOT_PLACED);
        ctx.check("no power: every device of EXPECTED was placed and checked", unseen.isEmpty(), "not placed: " + unseen);
        ctx.check("no power: every powered device without a cable says \"State: No power\" first, and one switched off doesn't",
            wrong.isEmpty(), "wrong: " + wrong);
        ctx.check("no power: every Machine API device and every line-powered machine of EXPECTED is a PoweredDevice",
            notPowered.isEmpty(), "not: " + notPowered);
    }

    static void look(String name, Object el, String state, String noPower, Set<String> powered, Set<String> notPowered,
                     Set<String> wrong, Set<String> off) {
        if (el == null) return;
        String cls = el.getClass().getSimpleName();
        boolean machine = el instanceof mods.eln.node.transparent.TransparentNodeElement t
            && mods.eln.api.impl.ElementHost.find(t.slowProcessList) != null
            || el instanceof mods.eln.node.six.SixNodeElement s && mods.eln.api.impl.ElementHost.find(s.slowProcessList) != null;
        if (!(el instanceof PoweredDevice d)) {
            if (machine || EXPECTED.contains(cls)) notPowered.add(name + " (" + cls + ")");
            return;
        }
        powered.add(name);
        var b = (mods.eln.sim.process.destruct.IBurnable) el;
        var waila = el instanceof mods.eln.node.transparent.TransparentNodeElement t ? t.getWaila() : ((mods.eln.node.six.SixNodeElement) el).getWaila();
        var lines = VoxelProbe.lines(waila, b, 3);
        String first = lines.isEmpty() ? null : lines.keySet().iterator().next();
        if (d.switchedOn()) {
            if (!state.equals(first) || !noPower.equals(lines.get(state))) wrong.add(name + ": " + lines);
        } else {
            off.add(name);
            if (noPower.equals(lines.get(state))) wrong.add(name + " (switched off): " + lines);
        }
    }
}
