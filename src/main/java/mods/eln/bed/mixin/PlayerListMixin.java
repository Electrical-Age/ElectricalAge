package mods.eln.bed.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import mods.eln.bed.BedCompanion;
import mods.eln.bed.PlotGrid;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Sounds and events of a trailer's blocks go to those near the trailer (whose clients put them in place: ClientLevelMixin). */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
    @Shadow
    public abstract MinecraftServer getServer();

    @WrapMethod(method = "broadcast")
    private void eln$plot(@Nullable Player except, double x, double y, double z, double range, ResourceKey<Level> dimension, Packet<?> packet, Operation<Void> send) {
        if (PlotGrid.contains(x, z) && getServer().getLevel(dimension) instanceof Level l) {
            Vec3 at = BedCompanion.place(l, x, y, z);
            send.call(except, at.x, at.y, at.z, range, dimension, packet);
        } else send.call(except, x, y, z, range, dimension, packet);
    }
}
