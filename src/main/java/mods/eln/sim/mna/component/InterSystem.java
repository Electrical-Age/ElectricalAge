package mods.eln.sim.mna.component;

public class InterSystem extends Resistor {

    @Override
    public boolean canBeReplacedByInterSystem() {
        return aPin != null && bPin != null;   // (to ground: nothing on the other side to couple to)
    }
}
