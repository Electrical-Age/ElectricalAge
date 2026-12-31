package mods.eln.bed;

import dev.ryanhcode.sable.companion.math.Pose3d;

/** An entity that carries a bed (CarriedBed): the quad bike's trailer. */
public interface BedCarrier {
    CarriedBed carried();

    /** Each tick of its level, on both sides, before the bed follows it: not in its own tick, which a mod that stops time may cancel. */
    void carry();

    /** Where its deck is (Bed.pose), at this part of a tick on a client; 1 on a server. */
    Pose3d deck(int plot, float partial);
}
