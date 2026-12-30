package mods.eln.item.electricalinterface;

import net.minecraft.world.item.ItemStack;

public interface IItemEnergyBattery {

    //double putEnergy(ItemStack stack,double energy,double time);
    void setEnergy(ItemStack stack, double value);

    double getEnergy(ItemStack stack);

    double getEnergyMax(ItemStack stack);

    double getChargePower(ItemStack stack);

    double getDischagePower(ItemStack stack);

    int getPriority(ItemStack stack);

    void electricalItemUpdate(ItemStack stack, double time);

    /**
     * Charge a stack from a supply of this many joules for some seconds: no more than it has room for, nor than its
     * charge power (times boost) takes in that time. What it took (J). (The Battery Charger's rule.)
     */
    default double charge(ItemStack stack, double joules, double seconds, double boost) {
        double e = Math.min(Math.min(joules, getChargePower(stack) * seconds * boost), getEnergyMax(stack) - getEnergy(stack));
        setEnergy(stack, getEnergy(stack) + e);
        return e;
    }
}
