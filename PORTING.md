# Code to delete at the next Minecraft version change

Servers never survive a Minecraft upgrade: with some two hundred mods, the world starts fresh even when one mod
could carry its saves over (Baughn, Discord 1580896417705238651). Code that exists only to read or draw saves from
older versions of this port can therefore go at the next major version change. List it here when you add it, with
the reason and what replaces it.

## Old cable drawing (cables without a stored shape)

Cables laid since the cable shape (docs/voxel-cables.md, "Cable shape") store their slice of one route-wide
`CableShape` (`CablePart.shape`) and are drawn from it (unless a fallback below applies). Cables laid by earlier jars, and cables made by
`CableConverter`, have no shape and keep the old drawing (Baughn, option C, Discord 1580896417705238651: rebuilding
their shape from the stored pieces is lossy, and the old drawing goes with the old saves).

Delete when the world is new:
- `CableKnees` (the knee chains drawn across pieces), its draw-time uses in `VoxelGeometry` and its uses in
  `CableMarks`, with the published KNEE mark, which changes the mark stream. Not `knee`/`end`/`eligible` while
  `VoxelGeometry.joinedEndNear` uses them: `shortEnds` (the BONDED short ends) serves the shape drawing too
  (`drawnSlice`). RestCases picks a climb's pieces with `CableKnees.chains`.
- In `VoxelGeometry`: `cable()` for unshaped pieces with `cornerFill`, the trimmed knee ends, and the `hang2`/`hang`
  sweep (`c.drawn()`) for unshaped pieces. `shortEnds` stays.
- In `CablePart`: `hang` (the 11-12 format), its branch in `drawn()` and `arcOf`, which only that branch uses. `hang2`
  stays: `shapeUnder` reads it (through `drawn()`) to refuse a cut in a hung span.
- The fallback to the old drawing for a piece that loses a shape (`CablePart.shapeUnder`/`CableShape.clip`
  returning null, the empty-slice fallback in `CableLinks.dropTargeting`). By then every piece has a shape, so these
  need a drawing of their own: a per-piece shape built from the piece's boxes.
- `CableConverter` (six-node to voxel cables) is a save upgrade too, with `VoxelNode.legacy` (the six-node NBT kept
  for a revert), the `convertOnLoad` config (`ElnConfig`, `Eln`, `SixNodeItem`) and its users in GameTests
  (`CableCases`, `IncandescenceCases`, `VoxelDeviceCases`, `Wp10bCases`), `CableBench` and `LabCommands`. Removing
  `convertOnLoad` changes what the old six-node cable items do in a new world (they'd place six-node cables again), so
  that part is a gameplay decision for Baughn, not only deletion.
- Tests that pin the old drawing: `LegacyVoxelGeometry`, the knee cases in `RestCases`, and the parts of
  `VoxelPreviewTest`, `VoxelGeometryCadTest` and `VoxelSurveyTest` that draw unshaped cables.
