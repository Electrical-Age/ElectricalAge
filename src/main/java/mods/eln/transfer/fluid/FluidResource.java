package mods.eln.transfer.fluid;

import mods.eln.transfer.Resource;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidType;

/** A fluid with its components, without an amount (26.x's FluidResource). */
public final class FluidResource implements Resource {
    public static final FluidResource EMPTY = new FluidResource(FluidStack.EMPTY);

    /** One mB of the fluid; never handed out. */
    private final FluidStack prototype;

    private FluidResource(FluidStack prototype) {
        this.prototype = prototype;
    }

    public static FluidResource of(Fluid fluid) {
        return fluid == null || fluid == Fluids.EMPTY ? EMPTY : new FluidResource(new FluidStack(fluid, 1));
    }

    public static FluidResource of(FluidStack stack) {
        return stack == null || stack.isEmpty() ? EMPTY : new FluidResource(stack.copyWithAmount(1));
    }

    @Override
    public boolean isEmpty() {
        return prototype.isEmpty();
    }

    public Fluid getFluid() {
        return prototype.getFluid();
    }

    public FluidType getFluidType() {
        return prototype.getFluidType();
    }

    public DataComponentPatch getComponentsPatch() {
        return prototype.getComponentsPatch();
    }

    public boolean is(Fluid fluid) {
        return prototype.is(fluid);
    }

    public boolean is(TagKey<Fluid> tag) {
        return prototype.is(tag);
    }

    /** Same fluid and components as the stack (amount ignored). */
    public boolean matches(FluidStack stack) {
        return !isEmpty() && FluidStack.isSameFluidSameComponents(prototype, stack);
    }

    public FluidStack toStack(int amount) {
        return isEmpty() || amount <= 0 ? FluidStack.EMPTY : prototype.copyWithAmount(amount);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof FluidResource r)) return false;
        if (isEmpty() || r.isEmpty()) return isEmpty() && r.isEmpty();
        return FluidStack.isSameFluidSameComponents(prototype, r.prototype);
    }

    @Override
    public int hashCode() {
        return isEmpty() ? 0 : FluidStack.hashFluidAndComponents(prototype);
    }

    @Override
    public String toString() {
        return isEmpty() ? "FluidResource[empty]" : "FluidResource[" + prototype.getFluid() + "]";
    }
}
