package mods.eln.client;

import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.environment.FogEnvironment;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

/** What the camera sees inside an EA liquid: fog of its colour (ARGB), full at sight blocks; as dark as it is around. */
record LiquidFog(int colour, float sight) implements IClientFluidTypeExtensions {
    @Override
    public void modifyFogColor(Camera camera, float partialTick, ClientLevel level, int renderDistance, float darken, Vector4f fog) {
        if (camera.entity().isSpectator()) return;
        // (the fog's own colour already follows the time of day: keep its brightness, as a floor for caves)
        float light = Math.min(1, Math.max(0.15f, Math.max(fog.x, Math.max(fog.y, fog.z))));
        fog.set((colour >> 16 & 255) / 255f * light, (colour >> 8 & 255) / 255f * light, (colour & 255) / 255f * light, fog.w);
    }

    @Override
    public void modifyFogRender(Camera camera, @Nullable FogEnvironment environment, float renderDistance, float partialTick, FogData fog) {
        // (blindness may see less far already)
        if (camera.entity().isSpectator() || fog.environmentalEnd <= sight) return;
        fog.environmentalStart = 0;
        fog.environmentalEnd = sight;
        fog.skyEnd = Math.min(fog.skyEnd, sight);
        fog.cloudEnd = Math.min(fog.cloudEnd, sight);
    }
}
