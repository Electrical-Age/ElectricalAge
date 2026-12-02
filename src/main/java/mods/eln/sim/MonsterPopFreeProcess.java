package mods.eln.sim;

import mods.eln.Eln;
import mods.eln.misc.Coordonate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/**
 * A lit lamp keeps monsters from spawning naturally within range (Baughn 2026-10-27: only while it is lit).
 * <p>
 * It used to delete every new monster in range, which also took mobs from spawn eggs, soul gems, spawners and summons
 * (Lashtear 2026-12-01; nero's OK 1577612656691388528). Now each lit lamp marks itself lit in a per-level table every
 * slow tick, and {@link #onPositionCheck} refuses a NATURAL monster spawn within range of a lamp marked in the last
 * {@link #STALE_TICKS}. A lamp that goes dark or is broken stops marking and drops out by itself; a lit lamp in an
 * unloaded chunk keeps marking (the simulation runs there too). Patrols, sieges, reinforcements and spawners are not
 * NATURAL and are let be.
 * Range is the old one: Manhattan distance from the socket's centre below {@link Eln#killMonstersAroundLampsRange}.
 * Endermen and withers are spared, as before.
 */
public class MonsterPopFreeProcess implements IProcess {

    /** A lamp not marked lit for this many game ticks no longer counts (slow processes run every tick). */
    static final long STALE_TICKS = 40;

    /** Per level: packed socket position -> game time it was last seen lit. */
    private static final Map<Level, Map<Long, Long>> LIT = new ConcurrentHashMap<>();

    private final Coordonate coordonate;
    private final BooleanSupplier active;

    public MonsterPopFreeProcess(Coordonate coordonate, BooleanSupplier active) {
        this.coordonate = coordonate;
        this.active = active;
    }

    @Override
    public void process(double time) {
        if (!Eln.killMonstersAroundLamps || !active.getAsBoolean()) return;
        Level level = coordonate.world();
        if (level == null || level.isClientSide()) return;
        LIT.computeIfAbsent(level, l -> new ConcurrentHashMap<>())
            .put(BlockPos.asLong(coordonate.x, coordonate.y, coordonate.z), level.getGameTime());
    }

    /** Is (x, y, z) within range of a lamp lit in the last {@link #STALE_TICKS}? Prunes stale lamps on the way. */
    public static boolean nearLitLamp(Level level, double x, double y, double z) {
        if (!Eln.killMonstersAroundLamps) return false;
        Map<Long, Long> lamps = LIT.get(level);
        if (lamps == null || lamps.isEmpty()) return false;
        long now = level.getGameTime();
        int range = Eln.killMonstersAroundLampsRange;
        for (Iterator<Map.Entry<Long, Long>> it = lamps.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Long, Long> e = it.next();
            long age = now - e.getValue();
            if (age > STALE_TICKS || age < 0) {
                it.remove();
                continue;
            }
            long p = e.getKey();
            double d = Math.abs(x - (BlockPos.getX(p) + 0.5)) + Math.abs(y - (BlockPos.getY(p) + 0.5))
                + Math.abs(z - (BlockPos.getZ(p) + 0.5));
            if (d < range) return true;
        }
        return false;
    }

    /** Does a lit lamp refuse this kind of mob? Monsters, but not endermen or withers (as 1.12). */
    public static boolean refused(Object entity) {
        return entity instanceof Monster && !(entity instanceof Enderman) && !(entity instanceof WitherBoss);
    }

    public static void onPositionCheck(MobSpawnEvent.PositionCheck e) {
        if (e.getSpawnType() != EntitySpawnReason.NATURAL) return;
        if (!refused(e.getEntity())) return;
        if (nearLitLamp(e.getLevel().getLevel(), e.getX(), e.getY(), e.getZ()))
            e.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
    }

    /** Forget every level's lamps (server stopped). */
    public static void clear() {
        LIT.clear();
    }
}
