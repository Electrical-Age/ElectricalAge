package mods.eln.bed;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.ryanhcode.sable.companion.math.Pose3d;
import mods.eln.Eln;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A level's beds by plot. Saved with the level, not with their entities: EA's machines run with no chunk loaded, and need to
 * know where they stand then too. A client has those whose entities it sees.
 */
public final class Beds extends SavedData {
    private record Saved(int plot, UUID id, Pose3d pose) {
        static final Codec<Saved> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("plot").forGetter(Saved::plot),
            UUIDUtil.CODEC.fieldOf("id").forGetter(Saved::id),
            Pose3d.CODEC.fieldOf("pose").forGetter(Saved::pose)
        ).apply(i, Saved::new));
    }

    static final Codec<Beds> CODEC = RecordCodecBuilder.create(i -> i.group(
        Saved.CODEC.listOf().fieldOf("beds").forGetter(b -> b.beds.values().stream().map(x -> new Saved(x.plot, x.getUniqueId(), new Pose3d(x.logicalPose()))).toList()),
        Codec.INT.fieldOf("next").forGetter(b -> b.next)
    ).apply(i, Beds::new));

    static final SavedDataType<Beds> TYPE = new SavedDataType<>(Identifier.fromNamespaceAndPath(Eln.MODID, "beds"), Beds::new, CODEC);

    /** The client's. */
    static final Map<Integer, Bed> CLIENT = new ConcurrentHashMap<>();

    private final Map<Integer, Bed> beds = new ConcurrentHashMap<>();
    /** Plots are not used twice. */
    private int next;

    Beds() {
    }

    private Beds(List<Saved> saved, int next) {
        for (Saved s : saved) beds.put(s.plot, new Bed(s.plot, s.id, s.pose));
        this.next = next;
    }

    static Beds of(ServerLevel l) {
        return l.getDataStorage().computeIfAbsent(TYPE);
    }

    Bed add(UUID id, java.util.function.IntFunction<Pose3d> pose) {
        for (Bed b : beds.values()) if (b.getUniqueId().equals(id)) return b;
        Bed b = new Bed(next, id, pose.apply(next));
        beds.put(next++, b);
        setDirty();
        return b;
    }

    static @Nullable Bed at(Level l, int cx, int cz) {
        if (!PlotGrid.containsChunk(cx, cz)) return null;
        int plot = PlotGrid.plotOf(cx, cz);
        return l instanceof ServerLevel s ? of(s).beds.get(plot) : CLIENT.get(plot);
    }

    static Collection<Bed> all(Level l) {
        return l instanceof ServerLevel s ? of(s).beds.values() : new ArrayList<>(CLIENT.values());
    }
}
