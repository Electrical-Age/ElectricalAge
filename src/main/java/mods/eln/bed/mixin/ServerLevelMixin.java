package mods.eln.bed.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import mods.eln.bed.BedCompanion;
import mods.eln.bed.PlotGrid;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;

/** As PlayerListMixin, for particles; and no snow or ice on a load (the weather over a plot is nobody's). */
@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
    @WrapMethod(method = "sendParticles(Lnet/minecraft/server/level/ServerPlayer;ZDDDLnet/minecraft/network/protocol/Packet;)Z")
    private boolean eln$plot(ServerPlayer player, boolean far, double x, double y, double z, Packet<?> packet, Operation<Boolean> send) {
        if (!PlotGrid.contains(x, z)) return send.call(player, far, x, y, z, packet);
        Vec3 at = BedCompanion.place((ServerLevel) (Object) this, x, y, z);
        return send.call(player, far, at.x, at.y, at.z, packet);
    }

    @WrapMethod(method = "tickPrecipitation")
    private void eln$noWeather(BlockPos pos, Operation<Void> tick) {
        if (!PlotGrid.contains(pos)) tick.call(pos);
    }
}
