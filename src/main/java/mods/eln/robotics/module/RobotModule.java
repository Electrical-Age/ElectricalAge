package mods.eln.robotics.module;

import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.Vec3i;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

import java.util.function.Predicate;

/** One module on a robot. Its place and its facing are the robot's own: facing north, x right, -z ahead (Footprint). */
public final class RobotModule {
    public static final int CRATE_SLOTS = 27;
    /** What a full stack of anything weighs, kg. */
    static final double STACK_KG = 16;

    /** Its place, a module on the mast's end as with the mast drawn in. */
    public final Vec3i at;
    public final ModuleType type;
    /** The way a mast goes out or a saw cuts; north for the others. */
    Direction facing;
    private @Nullable Crate crate;

    RobotModule(Vec3i at, ModuleType type, Direction facing) {
        this.at = at;
        this.type = type;
        this.facing = facing;
    }

    public Direction facing() {
        return facing;
    }

    /** What a crate holds; open to those `near` says. */
    public static final class Crate extends SimpleContainer {
        public Predicate<Player> near = p -> true;

        Crate() {
            super(CRATE_SLOTS);
        }

        @Override
        public boolean stillValid(Player p) {
            return near.test(p);
        }
    }

    /** What it holds, or null: it is no crate. */
    public @Nullable Crate crate() {
        if (type == ModuleType.CRATE && crate == null) crate = new Crate();
        return crate;
    }

    public double massKg() {
        double kg = type.kg;
        if (crate != null) for (ItemStack s : crate) if (!s.isEmpty()) kg += STACK_KG * s.getCount() / s.getMaxStackSize();
        return kg;
    }

    void save(ValueOutput out) {
        out.putIntArray("at", new int[]{at.getX(), at.getY(), at.getZ()});
        out.store("type", ModuleType.CODEC, type);
        out.store("facing", Direction.CODEC, facing);
        if (crate != null) ContainerHelper.saveAllItems(out, crate.getItems(), false);
    }

    /** Null: a kind of module this version doesn't know. */
    static @Nullable RobotModule load(ValueInput in) {
        int[] at = in.getIntArray("at").orElse(null);
        ModuleType type = in.read("type", ModuleType.CODEC).orElse(null);
        if (at == null || at.length != 3 || type == null) return null;
        RobotModule m = new RobotModule(new Vec3i(at[0], at[1], at[2]), type, in.read("facing", Direction.CODEC).orElse(Direction.NORTH));
        if (m.crate() != null) {
            NonNullList<ItemStack> items = NonNullList.withSize(CRATE_SLOTS, ItemStack.EMPTY);
            ContainerHelper.loadAllItems(in, items);
            for (int i = 0; i < CRATE_SLOTS; i++) m.crate.setItem(i, items.get(i));
        }
        return m;
    }
}
