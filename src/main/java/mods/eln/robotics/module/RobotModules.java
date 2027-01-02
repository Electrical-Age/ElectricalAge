package mods.eln.robotics.module;

import com.mojang.serialization.MapCodec;
import mods.eln.robotics.motion.Drive;
import mods.eln.robotics.motion.Footprint;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What is bolted onto a robot and how it hangs together, in the robot's own frame (facing north, its core at 0). Modules
 * lie within one block of the core; only the one on the mast's end may lie outside, and it moves out with the mast. Nothing
 * else lies in the mast's way, and nothing in front of a saw. No level here.
 */
public final class RobotModules {
    public static final int MAX = 12;
    /** The mast's reach, blocks. */
    public static final int MAST_REACH = 16;
    /** What the mast's tubes weigh, kg: they go out with whatever is on its end. */
    static final double TUBES_KG = 30;

    /** Why a module can't be put there, or taken off. */
    public enum Refusal {
        FULL, TOO_FAR, TAKEN, ONE_MAST, MAST_WAY, SAW_WAY, MAST_END, HOLDS
    }

    private static final MapCodec<CompoundTag> RAW = MapCodec.assumeMapUnsafe(CompoundTag.CODEC);
    private final Map<Vec3i, RobotModule> all = new LinkedHashMap<>();
    /** Saved modules of kinds this version doesn't know: kept, and saved again as they were. */
    private final List<CompoundTag> unknown = new ArrayList<>();
    /** By how far the mast is out; made when asked for, until something changes. */
    private final Footprint[] footprints = new Footprint[MAST_REACH + 1];

    public Collection<RobotModule> all() {
        return all.values();
    }

    public @Nullable RobotModule get(Vec3i at) {
        return all.get(at);
    }

    public @Nullable RobotModule mast() {
        for (RobotModule m : all.values()) if (m.type == ModuleType.MAST) return m;
        return null;
    }

    /** The module on the mast's end, or null. */
    public @Nullable RobotModule tip() {
        RobotModule mast = mast();
        return mast == null ? null : all.get(mast.at.relative(mast.facing));
    }

    // ---- directions

    /** A direction of the robot's own, in the world, when it faces this way. */
    public static Direction toWorld(Direction d, Direction facing) {
        return d.getAxis().isVertical() ? d : Direction.from2DDataValue(d.get2DDataValue() + facing.get2DDataValue() + 4 - Direction.NORTH.get2DDataValue());
    }

    /** A direction in the world, as the robot's own. */
    public static Direction toRobot(Direction d, Direction facing) {
        return d.getAxis().isVertical() ? d : Direction.from2DDataValue(d.get2DDataValue() - facing.get2DDataValue() + Direction.NORTH.get2DDataValue() + 4);
    }

    // ---- putting on, taking off

    private boolean free(Vec3i p) {
        return !p.equals(Vec3i.ZERO) && !all.containsKey(p);
    }

    /** Which way it would face there: a mast away from what holds it, a saw the same way if that is level, else ahead, or the first way that is free; null: none is. */
    private @Nullable Direction facingFor(ModuleType type, Vec3i at, Direction side) {
        if (type == ModuleType.MAST) return side;
        if (type != ModuleType.SAW) return Direction.NORTH;
        return freeFrom(at, side.getAxis().isVertical() ? Direction.NORTH : side);
    }

    /** The first way, clockwise from this one, a saw there has nothing in front. */
    private @Nullable Direction freeFrom(Vec3i at, Direction d) {
        RobotModule mast = mast();
        boolean end = mast != null && mast.at.relative(mast.facing).equals(at);   // (it goes ahead of the tubes)
        for (int i = 0; i < 4; i++, d = d.getClockWise()) {
            Vec3i p = at.relative(d);
            if (free(p) && (end || mast == null || onRay(mast.at, mast.facing, p) == 0)) return d;
        }
        return null;
    }

    /** How many blocks from `from` that way p is; 0: not that way. */
    private static int onRay(Vec3i from, Direction way, Vec3i p) {
        int n = (p.getX() - from.getX()) * way.getStepX() + (p.getY() - from.getY()) * way.getStepY() + (p.getZ() - from.getZ()) * way.getStepZ();
        return n > 0 && from.relative(way, n).equals(p) ? n : 0;
    }

    private static boolean near(Vec3i p) {
        return Math.abs(p.getX()) <= 1 && Math.abs(p.getY()) <= 1 && Math.abs(p.getZ()) <= 1;
    }

    /** Can this go onto that side of what is at `on` (the core: 0)? Null: it can. */
    public @Nullable Refusal refuses(ModuleType type, Vec3i on, Direction side) {
        if (all.size() >= MAX) return Refusal.FULL;
        RobotModule mast = mast(), tip = tip(), holder = all.get(on);
        if (tip != null && holder == tip) return Refusal.MAST_END;
        if (type == ModuleType.MAST && mast != null) return Refusal.ONE_MAST;
        Vec3i at = on.relative(side);
        if (!free(at)) return Refusal.TAKEN;
        boolean end = mast != null && holder == mast && side == mast.facing;
        if (!end && !near(at)) return Refusal.TOO_FAR;
        if (!end && mast != null && onRay(mast.at, mast.facing, at) > 0) return Refusal.MAST_WAY;
        for (RobotModule m : all.values()) if (m.type == ModuleType.SAW && m.at.relative(m.facing).equals(at)) return Refusal.SAW_WAY;
        if (type == ModuleType.SAW && facingFor(type, at, side) == null) return Refusal.SAW_WAY;
        if (type == ModuleType.MAST) for (RobotModule m : all.values()) {
            if (onRay(at, side, m.at) > 0) return Refusal.MAST_WAY;
            if (m.type == ModuleType.SAW && onRay(at, side, m.at.relative(m.facing)) > 0) return Refusal.SAW_WAY;
        }
        return null;
    }

    /** Put it there; refuses() has said it can be. */
    public RobotModule put(ModuleType type, Vec3i on, Direction side) {
        Vec3i at = on.relative(side);
        RobotModule m = new RobotModule(at, type, facingFor(type, at, side));
        add(m);
        return m;
    }

    void add(RobotModule m) {
        all.put(m.at, m);
        changed();
    }

    /** Can it come off? Null: it can. */
    public @Nullable Refusal keeps(RobotModule m) {
        RobotModule tip = tip();
        if (m == tip) return null;
        if (tip != null && m.type == ModuleType.MAST) return Refusal.HOLDS;
        // the others must still hang on the core, not by way of what is on the mast's end
        Set<Vec3i> held = new HashSet<>(Set.of(Vec3i.ZERO));
        ArrayDeque<Vec3i> todo = new ArrayDeque<>(held);
        for (Vec3i p; (p = todo.poll()) != null; ) {
            for (Direction d : Direction.values()) {
                RobotModule n = all.get(p.relative(d));
                if (n != null && n != m && n != tip && held.add(n.at)) todo.add(n.at);
            }
        }
        return held.size() - 1 == all.size() - 1 - (tip == null ? 0 : 1) ? null : Refusal.HOLDS;
    }

    public void take(RobotModule m) {
        all.remove(m.at);
        changed();
    }

    /** Turn a saw to its next free way, clockwise; false: it is no saw, or has no other. */
    public boolean turn(RobotModule m) {
        if (m.type != ModuleType.SAW) return false;
        Direction d = freeFrom(m.at, m.facing.getClockWise());
        if (d == null || d == m.facing) return false;
        m.facing = d;
        return true;
    }

    // ---- what they come to

    private void changed() {
        java.util.Arrays.fill(footprints, null);
    }

    /** Where one of them is with the mast so far out (the robot's own frame): the one on the mast's end goes along. */
    public Vec3i at(RobotModule m, int out) {
        return m == tip() ? m.at.relative(mast().facing, out) : m.at;
    }

    /** The blocks it takes up with its mast so far out: the tubes', and what is on their end. */
    public Footprint footprint(int out) {
        if (all.isEmpty()) return Footprint.CORE;
        out = Math.clamp(out, 0, MAST_REACH);
        if (footprints[out] != null) return footprints[out];
        List<Vec3i> cells = new ArrayList<>(List.of(Vec3i.ZERO));
        RobotModule mast = mast();
        for (RobotModule m : all.values()) cells.add(at(m, out));
        if (mast != null) for (int i = 1; i <= out; i++) cells.add(mast.at.relative(mast.facing, i));
        return footprints[out] = new Footprint(cells);
    }

    public double massKg() {
        double kg = 0;
        for (RobotModule m : all.values()) kg += m.massKg();
        return kg;
    }

    /** What the mast moves against, N (Drive.travelForce). */
    public double mastForce(boolean out) {
        RobotModule mast = mast(), tip = tip();
        if (mast == null) return 0;
        return Drive.travelForce(TUBES_KG + (tip == null ? 0 : tip.massKg()), out ? mast.facing : mast.facing.getOpposite());
    }

    /** The sides of a module (or the core) where another is bolted to it. */
    public List<Direction> links(Vec3i at) {
        List<Direction> out = new ArrayList<>();
        RobotModule mast = mast(), tip = tip(), here = all.get(at);
        if (here != null && here == tip) return List.of(mast.facing.getOpposite());
        for (Direction d : Direction.values()) {
            Vec3i p = at.relative(d);
            if (!free(p) && (tip == null || !p.equals(tip.at))) out.add(d);
        }
        return out;
    }

    // ---- saved

    public void save(ValueOutput.ValueOutputList out) {
        for (RobotModule m : all.values()) m.save(out.addChild());
        for (CompoundTag t : unknown) out.addChild().store(RAW, t);
    }

    public void load(ValueInput.ValueInputList in) {
        all.clear();
        unknown.clear();
        in.stream().forEach(c -> {
            RobotModule m = RobotModule.load(c);
            // (one whose place was taken while its type was unknown stays packed away, rather than replace what is there)
            if (m != null && free(m.at) && (m.type != ModuleType.MAST || mast() == null)) add(m);
            else c.read(RAW).ifPresent(unknown::add);
        });
        changed();
    }
}
