package mods.eln.bed;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import mods.eln.registry.ElnRegistry;
import mods.eln.trailer.Trailer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Comparator;

/** For admins: /eln trailer list tells where each trailer of this dimension was last; restore gives a load whose trailer is lost (killed by a command, say) a new one. */
public final class BedCommands {
    private BedCommands() {
    }

    static void register() {
        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, e -> e.getDispatcher().register(Commands.literal("eln")
            .then(Commands.literal("trailer").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("list").executes(c -> list(c.getSource())))
                .then(Commands.literal("restore").then(Commands.argument("number", IntegerArgumentType.integer(0))
                    .executes(c -> restore(c.getSource(), IntegerArgumentType.getInteger(c, "number"))))))));
    }

    private static BlockPos last(Bed b) {
        var p = b.logicalPose().position();
        return BlockPos.containing(p.x(), p.y(), p.z());
    }

    /** Is it certain that the bed's trailer is gone: not loaded, though what stands where it was last is? */
    private static boolean lost(ServerLevel l, Bed b) {
        return l.getEntity(b.getUniqueId()) == null && l.areEntitiesLoaded(ChunkPos.pack(last(b)));
    }

    private static int list(CommandSourceStack src) {
        ServerLevel l = src.getLevel();
        var beds = Beds.all(l).stream().sorted(Comparator.comparingInt(b -> b.plot)).toList();
        src.sendSuccess(() -> Component.translatable("commands.eln.trailer.count", beds.size()), false);
        for (Bed b : beds) {
            var there = l.getEntity(b.getUniqueId());
            String how = there != null ? "loaded" : lost(l, b) ? "lost" : "unloaded";
            src.sendSuccess(() -> Component.translatable("commands.eln.trailer." + how, b.plot, last(b).toShortString()), false);
        }
        return beds.size();
    }

    /** A new trailer for this bed where the command is given. */
    public static int restore(CommandSourceStack src, int plot) {
        ServerLevel l = src.getLevel();
        Bed b = Beds.all(l).stream().filter(x -> x.plot == plot).findAny().orElse(null);
        if (b == null) {
            src.sendFailure(Component.translatable("commands.eln.trailer.none", plot));
            return 0;
        }
        if (!lost(l, b)) {   // (two trailers would share one load)
            src.sendFailure(Component.translatable("commands.eln.trailer.not_lost", plot, last(b).toShortString()));
            return 0;
        }
        Trailer t = ElnRegistry.QUAD_BIKE_TRAILER_ENTITY.get().create(l, EntitySpawnReason.COMMAND);
        if (t == null) return 0;
        t.setUUID(b.getUniqueId());
        t.setOwner(b.owner);
        t.snapTo(src.getPosition(), src.getRotation().y, 0);
        if (!l.addFreshEntity(t)) {   // (there is one in a chunk that is still being unloaded)
            src.sendFailure(Component.translatable("commands.eln.trailer.not_lost", plot, last(b).toShortString()));
            return 0;
        }
        src.sendSuccess(() -> Component.translatable("commands.eln.trailer.restored", plot), true);
        return 1;
    }
}
