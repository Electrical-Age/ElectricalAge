package mods.eln.robotics.module;

import com.mojang.serialization.Codec;
import mods.eln.robotics.Robotics;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.Item;

import java.util.function.Supplier;

/** What can be bolted onto a robot. Saved by name; sent by ordinal. */
public enum ModuleType implements StringRepresentable {
    /** Nothing but a place for more modules. */
    FRAME("frame", 20, () -> Robotics.CHASSIS_FRAME.get()),
    /** Carries goods. */
    CRATE("crate", 40, () -> Robotics.CRATE_BAY.get()),
    /** Reaches out, with a module on its end. */
    MAST("mast", 120, () -> Robotics.TELESCOPIC_MAST.get()),
    /** Fells trees. */
    SAW("saw", 60, () -> Robotics.ROBOT_SAW.get());

    public static final Codec<ModuleType> CODEC = StringRepresentable.fromEnum(ModuleType::values);

    private final String name;
    /** Its own mass. */
    public final double kg;
    private final Supplier<Item> item;

    ModuleType(String name, double kg, Supplier<Item> item) {
        this.name = name;
        this.kg = kg;
        this.item = item;
    }

    public Item item() {
        return item.get();
    }

    @Override
    public String getSerializedName() {
        return name;
    }

    static ModuleType byId(int i) {
        return i >= 0 && i < values().length ? values()[i] : FRAME;
    }
}
