package mods.eln.transparentnode.teleporter;

import mods.eln.misc.Coordonate;

/** A teleporter's destination: nothing, another teleporter (by its teleport coordinate), or a point to jump to. */
public record Target(byte kind, int x, int y, int z) {
    public static final byte KIND_NONE = 0, KIND_BOOTH = 1, KIND_COORDS = 2;
    public static final Target NONE = new Target(KIND_NONE, 0, 0, 0);

    public static Target of(byte kind, int x, int y, int z) {
        return kind == KIND_BOOTH || kind == KIND_COORDS ? new Target(kind, x, y, z) : NONE;
    }

    /** The teleporter whose teleport coordinate is c. */
    public static Target of(Coordonate c) {
        return new Target(KIND_BOOTH, c.x, c.y, c.z);
    }

    /** Whether this names the teleporter (or the point) at c. */
    public boolean isAt(Coordonate c) {
        return kind != KIND_NONE && x == c.x && y == c.y && z == c.z;
    }
}
