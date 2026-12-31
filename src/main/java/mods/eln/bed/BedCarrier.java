package mods.eln.bed;

import dev.ryanhcode.sable.companion.math.Pose3d;

/** An entity that carries a bed (CarriedBed): the quad bike's trailer. */
public interface BedCarrier {
    CarriedBed carried();

    /** Each tick of its level, on both sides, before the bed follows it: not in its own tick, which a mod that stops time may cancel. */
    void carry();

    /** Does it stand still and level: may its deck be used and walked on? */
    boolean standing();

    /** Why its deck is shut when it isn't standing (message.eln.trailer.*). */
    String shut();

    /** Where its deck is (Bed.pose), at this part of a tick on a client; 1 on a server. */
    Pose3d deck(int plot, float partial);
}
