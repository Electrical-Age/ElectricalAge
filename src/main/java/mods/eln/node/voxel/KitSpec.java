package mods.eln.node.voxel;

/**
 * What a kit lays beyond its kind and tier: a power cable's CableSpec (cross-section and colour) or a pipe's PipeSpec
 * (size, material, wall). One slot in the placer for both (RoutePlacer.Plan, KitSupply.spec, the Spec hooks): a plan
 * is laid by the supply whose spec equals it, so a change of size starts a new route as a change of colour does.
 */
public sealed interface KitSpec permits CableSpec, PipeSpec {
}
