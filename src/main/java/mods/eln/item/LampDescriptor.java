package mods.eln.item;

import mods.eln.api.Meters;
import mods.eln.Eln;
import mods.eln.misc.IConfigSharing;
import mods.eln.misc.Utils;
import mods.eln.misc.VoltageLevelColor;
import mods.eln.sim.mna.component.Resistor;
import mods.eln.sixnode.lampsocket.LampSocketType;
import mods.eln.wiki.Data;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;

import static mods.eln.i18n.I18N.tr;

public class LampDescriptor extends GenericItemUsingDamageDescriptorUpgrade implements IConfigSharing {

    public enum Type {Incandescent, eco, LED}

    public double nominalP, nominalLight, nominalLife;
    public Type type;
    public LampSocketType socket;

    public double nominalU, minimalU;
    public double stableU, stableUNormalised, stableTime, vegetableGrowRate;

    double serverNominalLife;

    public LampDescriptor(
        String name, String iconName,
        Type type, LampSocketType socket,
        double nominalU, double nominalP, double nominalLight, double nominalLife,
        double vegetableGrowRate) {
        super(name);
        setDefaultIcon(iconName);
        this.type = type;
        this.socket = socket;
        this.nominalU = nominalU;
        this.nominalP = nominalP;
        this.nominalLight = nominalLight;
        this.nominalLife = nominalLife;
        this.vegetableGrowRate = vegetableGrowRate;

        switch (type) {
            case Incandescent:
                minimalU = nominalU * 0.5;
                break;

            case eco:
                stableUNormalised = 0.75;
                minimalU = nominalU * 0.5;
                stableU = nominalU * stableUNormalised;
                stableTime = 4;
                break;

            case LED:
                minimalU = nominalU * 0.75;
                break;

            default:
                break;
        }

        // 1.12 Eln.configShared (lamp life synced to clients): with the client in P3/P4
        voltageLevelColor = VoltageLevelColor.fromVoltage(nominalU);
    }

    @Override
    public void setParent(Item item, int damage) {
        super.setParent(item, damage);
        Data.addLight(newItemStack());
    }

    public double getR() {
        return nominalU * nominalU / nominalP;
    }

    public double getLifeInTag(ItemStack stack) {
        // read only: the client reads it for the tooltip (see GenericItemUsingDamageDescriptor.getNbt)
        CompoundTag t = mods.eln.generic.ItemNbt.get(stack);
        if (t != null && t.contains("life"))
            return t.getDoubleOr("life", 0.0);
        return Utils.rand(0.75, 1.50);
    }

    public void setLifeInTag(ItemStack stack, double life) {
        if (!mods.eln.generic.ItemNbt.has(stack))
            mods.eln.generic.ItemNbt.set(stack, getDefaultNBT());
        mods.eln.generic.ItemNbt.edit(stack, t -> t.putDouble("life", life));
    }

    @Override
    public CompoundTag getDefaultNBT() {
        return new CompoundTag();
    }

    @Override
    public ItemStack newItemStack(int size) {
        return super.newItemStack(size);
    }

    public void applyTo(Resistor resistor) {
        resistor.setR(getR());
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void addInformation(ItemStack itemStack, Player entityPlayer, List list, boolean par4) {
        super.addInformation(itemStack, entityPlayer, list, par4);

        if (!Utils.isEmpty(itemStack)) {
            String cond;
            if (!mods.eln.generic.ItemNbt.has(itemStack) || !mods.eln.generic.ItemNbt.get(itemStack).contains("life"))
                cond = tr("New");
            else if (getLifeInTag(itemStack) > 0.5)
                cond = tr("Good");
            else if (getLifeInTag(itemStack) > 0.2)
                cond = tr("Used");
            else if (getLifeInTag(itemStack) > 0.1)
                cond = tr("End of life");
            else
                cond = tr("Bad");
            list.add(tr("Condition: %1$", cond));
        }
        // (the server's life in seconds, when a config sync sent one; else this jar's, so it never reads 0 h)
        double life = serverNominalLife > 0 ? serverNominalLife : nominalLife;
        list.add(tr("Range: %1$ blocks | Power: %2$ | Life: %3$ h", (int) (nominalLight * 15), mods.eln.api.Meters.watts(nominalP), String.format("%.0f", life / 3600)));
        String tech = type == Type.eco ? tr("Energy-saving") : type.toString();
        mods.eln.client.ItemTooltips.detail(list,
            tr("Type: %1$ | Resistance: %2$", tech, Meters.ohms(getR())));
    }

    @Override
    public void serializeConfig(DataOutputStream stream) throws IOException {
        stream.writeDouble(nominalLife);
    }

    @Override
    public void deserialize(DataInputStream stream) throws IOException {
        serverNominalLife = stream.readDouble();
    }
}
