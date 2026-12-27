package mods.eln.robotics.rail;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import mods.eln.Eln;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * A level's robot rails (RailGraph) and which robot has which blocks, saved with it: both hold while their chunks are
 * unloaded, so a network isn't cut by one and nothing drives into a robot that isn't there to see. The blocks have the
 * last word on the rails: each chunk's are compared as it loads (an edited or restored one), and look() corrects one a
 * robot comes to. The robots have it on their places: one that loads claims them again.
 */
public final class RailGraphData extends SavedData {
    private record Saved(BlockPos pos, int mount, int arms, String station) {
        static final Codec<Saved> CODEC = RecordCodecBuilder.create(i -> i.group(
            BlockPos.CODEC.fieldOf("pos").forGetter(Saved::pos),
            Codec.INT.optionalFieldOf("mount", -1).forGetter(Saved::mount),
            Codec.INT.fieldOf("arms").forGetter(Saved::arms),
            Codec.STRING.optionalFieldOf("station", "").forGetter(Saved::station)
        ).apply(i, Saved::new));
    }

    public static final Codec<RailGraphData> CODEC = RecordCodecBuilder.create(i -> i.group(
        Saved.CODEC.listOf().fieldOf("rails").forGetter(RailGraphData::savedRails),
        Codec.unboundedMap(UUIDUtil.STRING_CODEC, BlockPos.CODEC.listOf()).optionalFieldOf("robots", Map.of()).forGetter(RailGraphData::savedClaims)
    ).apply(i, RailGraphData::new));

    public static final SavedDataType<RailGraphData> TYPE = new SavedDataType<>(
        Identifier.fromNamespaceAndPath(Eln.MODID, "robot_rails"), RailGraphData::new, CODEC);

    /** Read only: change it through this class, which saves it. */
    public final RailGraph graph = new RailGraph();
    private final Map<UUID, Set<BlockPos>> claims = new HashMap<>();
    private final Map<BlockPos, UUID> claimed = new HashMap<>();

    public RailGraphData() {
    }

    private RailGraphData(List<Saved> rails, Map<UUID, List<BlockPos>> robots) {
        for (Saved s : rails) {
            graph.put(s.pos, s.mount < 0 || s.mount > 5 ? null : Direction.from3DDataValue(s.mount), s.arms);
            if (!s.station.isEmpty()) graph.setStation(s.pos, s.station);
        }
        robots.forEach((id, cells) -> put(id, cells));
    }

    private List<Saved> savedRails() {
        List<Saved> l = new java.util.ArrayList<>(graph.size());
        for (var e : graph.entries()) {
            RailGraph.Cell c = e.getValue();
            l.add(new Saved(BlockPos.of(e.getLongKey()), c.mount() == null ? -1 : c.mount().get3DDataValue(), c.arms(), c.station() == null ? "" : c.station()));
        }
        return l;
    }

    private Map<UUID, List<BlockPos>> savedClaims() {
        Map<UUID, List<BlockPos>> m = new HashMap<>();
        claims.forEach((id, cells) -> m.put(id, List.copyOf(cells)));
        return m;
    }

    public static RailGraphData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    // ---- the rails

    void placed(BlockPos pos, BlockState s) {
        if (graph.put(pos, RobotRailBlock.mount(s), RobotRailBlock.arms(s))) setDirty();
    }

    void removed(BlockPos pos) {
        if (graph.remove(pos)) setDirty();
    }

    /** The rail at pos, put right by its block if its chunk is loaded; null: none. */
    public RailGraph.@Nullable Cell look(ServerLevel level, BlockPos pos) {
        if (level.isLoaded(pos)) {
            BlockState s = level.getBlockState(pos);
            if (s.getBlock() instanceof RobotRailBlock) placed(pos, s);
            else removed(pos);
        }
        return graph.get(pos);
    }

    public boolean setStation(BlockPos pos, @Nullable String name) {
        if (!graph.setStation(pos, name)) return false;
        setDirty();
        return true;
    }

    /** Put the graph right by the rails in a loaded chunk. */
    void reconcile(LevelChunk chunk) {
        ChunkPos cp = chunk.getPos();
        LongOpenHashSet gone = new LongOpenHashSet(graph.inChunk(cp.x(), cp.z()));
        var sections = chunk.getSections();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int i = 0; i < sections.length; i++) {
            if (!sections[i].maybeHas(s -> s.getBlock() instanceof RobotRailBlock)) continue;
            int y0 = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
            for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
                BlockState s = sections[i].getBlockState(x, y, z);
                if (!(s.getBlock() instanceof RobotRailBlock)) continue;
                p.set(cp.getMinBlockX() + x, y0 + y, cp.getMinBlockZ() + z);
                placed(p.immutable(), s);
                gone.remove(p.asLong());
            }
        }
        for (long k : gone) removed(BlockPos.of(k));
    }

    // ---- the robots' places

    /**
     * These blocks are robot id's, in place of those it had. False, and nothing changes, if another has one of them
     * (blocker).
     */
    public boolean claim(ServerLevel level, UUID id, Collection<BlockPos> cells) {
        if (blocker(level, id, cells) != null) return false;
        Set<BlockPos> had = claims.get(id);
        if (had == null || had.size() != cells.size() || !had.containsAll(cells)) {
            put(id, cells);
            setDirty();
        }
        return true;
    }

    private void put(UUID id, Collection<BlockPos> cells) {
        drop(id);
        Set<BlockPos> s = new LinkedHashSet<>();
        for (BlockPos p : cells) {
            BlockPos q = p.immutable();
            s.add(q);
            claimed.put(q, id);
        }
        claims.put(id, s);
    }

    private boolean drop(UUID id) {
        Set<BlockPos> had = claims.remove(id);
        if (had == null) return false;
        for (BlockPos p : had) claimed.remove(p, id);
        return true;
    }

    /** Robot id is gone for good. */
    public void release(UUID id) {
        if (drop(id)) setDirty();
    }

    /**
     * The other robot that has one of these blocks, or null. One that isn't there though its chunk's entities are loaded
     * (a chunk restored from a backup) loses them now.
     */
    public @Nullable UUID blocker(ServerLevel level, UUID id, Collection<BlockPos> cells) {
        for (BlockPos p : cells) {
            UUID other = claimed.get(p);
            if (other == null || other.equals(id)) continue;
            if (level.getEntity(other) == null && claims.get(other).stream().allMatch(q -> level.areEntitiesLoaded(ChunkPos.pack(q.getX() >> 4, q.getZ() >> 4)))) release(other);
            else return other;
        }
        return null;
    }

    public Set<BlockPos> claimOf(UUID id) {
        return java.util.Collections.unmodifiableSet(claims.getOrDefault(id, Set.of()));
    }

    // ---- chunks as they load

    private static final Map<ServerLevel, LongOpenHashSet> LOADED = new WeakHashMap<>();

    public static void register() {
        // (compared in the tick: the event comes while the chunk is still being put into the level)
        NeoForge.EVENT_BUS.addListener(ChunkEvent.Load.class, e -> {
            if (!(e.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
            ChunkPos cp = e.getChunk().getPos();
            LOADED.computeIfAbsent(level, l -> new LongOpenHashSet()).add(cp.pack());
        });
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, e -> {
            if (LOADED.isEmpty()) return;
            for (var en : List.copyOf(LOADED.entrySet())) {
                ServerLevel level = en.getKey();
                for (long k : en.getValue()) {
                    LevelChunk c = level.getChunkSource().getChunkNow(ChunkPos.getX(k), ChunkPos.getZ(k));
                    if (c != null) get(level).reconcile(c);
                }
            }
            LOADED.clear();
        });
    }
}
