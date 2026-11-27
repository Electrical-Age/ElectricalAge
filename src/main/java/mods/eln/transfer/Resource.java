package mods.eln.transfer;

/** An immutable kind of thing a handler holds (a fluid or an item with its components), without an amount. */
public interface Resource {
    boolean isEmpty();
}
