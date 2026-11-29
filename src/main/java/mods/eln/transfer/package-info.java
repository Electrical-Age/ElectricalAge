/**
 * 1.21.1 backport: the subset of NeoForge 26.x's transfer API (net.neoforged.neoforge.transfer) that Electrical Age
 * uses, written for NeoForge 21.1, with the same names and semantics (resources, handlers, transactions that roll
 * back). EA's own blocks expose it through EA capabilities ({@link mods.eln.transfer.Capabilities}); {@code bridge}
 * adapts it to and from 21.1's IFluidHandler, IItemHandler and IEnergyStorage for other mods.
 */
package mods.eln.transfer;
