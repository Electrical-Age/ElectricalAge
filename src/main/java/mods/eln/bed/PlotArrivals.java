package mods.eln.bed;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/** Entities don't live in plots. What a deck's blocks drop comes out at the trailer; anything else that appears there doesn't. */
final class PlotArrivals {
    private PlotArrivals() {
    }

    static void register() {
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, e -> {
            Entity x = e.getEntity();
            if (e.getLevel().isClientSide() || x instanceof ServerPlayer || !PlotGrid.contains(x.getX(), x.getZ())) return;
            Level l = e.getLevel();
            Bed b = Beds.at(l, x.getBlockX() >> 4, x.getBlockZ() >> 4);
            if (x instanceof ItemEntity || x instanceof ExperienceOrb) {
                if (b != null) bringOut(b, x);
                return;   // (from a bed that is gone: it stays where it is rather than being lost)
            }
            if (b != null && x instanceof FallingBlockEntity f) l.addFreshEntity(new ItemEntity(l, x.getX(), x.getY(), x.getZ(), new ItemStack(f.getBlockState().getBlock())));
            e.setCanceled(true);
        });
    }

    private static void bringOut(Bed b, Entity x) {
        Vec3 at = b.logicalPose().transformPosition(x.position());
        x.setDeltaMovement(b.logicalPose().transformNormal(x.getDeltaMovement()));
        x.snapTo(at.x, at.y, at.z);
    }

    /** A player who got into a plot (another mod's teleport) is put on its trailer's deck, or if there is none back to where they respawn. */
    static void putOut(ServerLevel l) {
        for (ServerPlayer p : java.util.List.copyOf(l.players())) {
            if (p.isSpectator() || !PlotGrid.contains(p.getX(), p.getZ())) continue;
            Bed b = Beds.at(l, p.getBlockX() >> 4, p.getBlockZ() >> 4);
            BlockPos spawn = l.getRespawnData().pos();
            Vec3 at = b == null ? Vec3.atBottomCenterOf(spawn) : b.logicalPose().transformPosition(new Vec3(p.getX(), Math.max(p.getY(), PlotGrid.DECK_Y + 1), p.getZ()));
            p.teleportTo(at.x, at.y, at.z);
        }
    }
}
