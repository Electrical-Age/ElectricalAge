package mods.eln.robotics.rail;

import mods.eln.robotics.Robotics;
import mods.eln.robotics.bogie.RobotBogie;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.CombinedResourceHandler;
import net.neoforged.neoforge.transfer.DelegatingResourceHandler;
import net.neoforged.neoforge.transfer.EmptyResourceHandler;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.ResourceHandlerUtil;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.VanillaContainerWrapper;
import org.jspecify.annotations.Nullable;

/** A Rail Dock at work. It holds nothing and saves nothing. */
public final class RailDockEntity extends BlockEntity {
    /** It moves a stack every so many ticks (a hopper: one item). */
    static final int EVERY = 8;

    /**
     * The crates of the robot at rest on its rail; no slots without one. Always the same object, as hoppers and pipes keep
     * what they once got: it looks for the robot at each call.
     */
    public final ResourceHandler<ItemResource> items = new DelegatingResourceHandler<>(this::crates);

    /** The robot last found there, and when one was last looked for. */
    private @Nullable RobotBogie robot;
    private long looked = Long.MIN_VALUE;

    public RailDockEntity(BlockPos pos, BlockState state) {
        super(Robotics.RAIL_DOCK_ENTITY.get(), pos, state);
    }

    public BlockPos rail() {
        return worldPosition.relative(getBlockState().getValue(RailDockBlock.FACING));
    }

    private @Nullable RobotBogie robot() {
        if (!(level instanceof ServerLevel l)) return null;
        BlockPos rail = rail();
        if (robot != null && robot.restsOn(rail)) return robot;
        if (looked == l.getGameTime()) return null;
        looked = l.getGameTime();
        return robot = RailNet.of(l).robotAt(rail);
    }

    @SuppressWarnings("unchecked")
    private ResourceHandler<ItemResource> crates() {
        RobotBogie r = robot();
        var crates = r == null ? java.util.List.<mods.eln.robotics.module.RobotModule.Crate>of() : r.crates();
        if (crates.isEmpty()) return EmptyResourceHandler.instance();
        if (crates.size() == 1) return VanillaContainerWrapper.of(crates.getFirst());
        return new CombinedResourceHandler<>(crates.stream().map(VanillaContainerWrapper::of).toArray(ResourceHandler[]::new));
    }

    void tick() {
        ServerLevel l = (ServerLevel) level;
        if ((l.getGameTime() + worldPosition.hashCode()) % EVERY != 0) return;
        ResourceHandler<ItemResource> crates = crates();
        if (crates.size() == 0) return;
        Direction rail = getBlockState().getValue(RailDockBlock.FACING);
        boolean loads = getBlockState().getValue(RailDockBlock.LOADS);
        for (Direction d : Direction.values()) {
            BlockPos at = worldPosition.relative(d);
            // (another dock is a robot's crates, not a store: two would pass goods back and forth)
            if (d == rail || !l.isLoaded(at) || l.getBlockState(at).getBlock() instanceof RailDockBlock) continue;
            ResourceHandler<ItemResource> store = l.getCapability(Capabilities.Item.BLOCK, at, d.getOpposite());
            if (store == null) continue;
            var moved = loads ? ResourceHandlerUtil.moveFirstStacking(store, crates, i -> true, Item.ABSOLUTE_MAX_STACK_SIZE, null)
                : ResourceHandlerUtil.moveFirstStacking(crates, store, i -> true, Item.ABSOLUTE_MAX_STACK_SIZE, null);
            if (moved != null && !moved.isEmpty()) return;
        }
    }
}
