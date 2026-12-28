package mods.eln.robotics.mixin;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.entity.PartEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The parts of a server level's entities by id. The level reads an entity's own only when it is added; a robot's come and go. */
@Mixin(ServerLevel.class)
public interface ServerLevelParts {
    @Accessor("dragonParts")
    Int2ObjectMap<PartEntity<?>> eln$parts();
}
