# Voxel cables and pipes

Scope: the 26.x voxel node (a block whose 16x16x16 voxels hold cable pieces, pipes, fittings and hosted six-node
devices), the routers and kits, and the six-node -> voxel cable converter. Package `src/main/java/mods/eln/node/voxel/`
unless a path says otherwise. Fluid physics and the MNA itself: see simulation.md; NBT layout of other nodes: persistence.md.

## Key classes

| Class | Side | Role |
|---|---|---|
| `VoxelNode` | server | `extends SixNode implements FluidDevice`; uuid `"v"` (registered in `Eln.java` via `NodeManager.registerUuid`). Holds `parts`, a `used` voxel BitSet, `legacy` (six-node NBT for revert), `host` (imitated BlockState), `carved` |
| `VoxelPart` | both | Base of the parts; `read`/`deserialize` dispatch on `kind` |
| `CablePart` (`"cable"`) | both | Polyline on one face (`face` 0..5, 3D value) or a knuckle (`face == -1`, a point on an edge); `TIERS[]` maps tiers to the six-node cable descriptors by name (Signal, LV, MV, HV, VHV, Copper Thermal, Field Bus, then 1 kV at index 7, appended: tiers are stored by index in kits, windings and packets; compare power tiers by `CableSpec.rank`, voltage order `CableSpec.POWER_TIERS`) |
| `PipeSpec` | both | What a pipe is (Baughn 2026-12-05, the pipe bender): size (0.5..2 or XL, in iron bores), iron or alloy, standard or light wall; volume, conductance, wall and ratings all come from it. The old tiers are `PipeSpec.ofTier` (iron 1, alloy 1.5, large alloy = alloy XL light), with their exact numbers (`PipeSpecTest`) |
| `PipePart` / `ValvePart` / `SafetyValvePart` / `PipeSensorPart` / `AdapterPart` | both | Pipes and fittings (`PipeSensorPart`: a signal output on a pin, as a control valve's input (see Fitting pins); fitted by the pipe sensor items again since plan #653 step 2, several to a block: Pipe sensors on pipes); `AdapterPart.tanks` is the fluid capability (capabilities.md) |
| `SignalFitting` | both (pure) | A fitting with a signal (control and pressure valves, pipe sensors; `ValvePart` and `PipeSensorPart` implement it): its head's way, its pin's geometry (`pinAt`: tip, box, contact), the wrench's order round the pipe (`round`) and the placing order (`preference`). See Fitting pins |
| `CableNet` | server | Groups a node's cable pieces into `Conductor`s and builds their loads |
| `CableRouter`, `PipeRouter` | server | A* routers, pure Java (world behind a `Space` interface); cables search with `SurfaceRouter` |
| `RoutePlacer`, `CablePlacer`, `PipePlacer`, `KitPreview` | server | Kit UX, one flow for both kinds: `RoutePlacer` holds the route (start, waypoints, finish, undo, lapse); `CablePlacer.ROUTE` and `PipePlacer.ROUTE` are the kinds' specs (where a click ends, routing, laying, the preview's answer); `KitPreview` one preview through the spec, outlines sent as `Eln.packetKitPreview`; a failed click's reason (no route, can't reach a waypoint, can't lay) as `Eln.packetRouteNote`, drawn by client `RouteNoteHud` above the action bar for 3 s, since the preview's length line takes the action bar at once (Baughn 2026-11-18, #521) |
| `PortAt` | server | What the port the player points at is for (client `PortHud`): the port a kit clicked there would take (`PipePlacer.portNear`, `CablePlacer.endAt` / `deviceEnd` / `fittingEnd`, a shaft end), the nearer of a flange and a terminal within 0.75 block of the aim; named by `FluidPort.label`, the element's `portLabel`, a fitting's `SignalFitting.portLabel`, else its kind (`node/PortLabels.generic`). Not for old six-node blocks (servers with voxel cables convert them on load) |
| `KitItem`, `KitRecipes`, `CableKitItem`, `PipeKitItem`, `CableKitRecipes`, `PipeKitRecipes` | both | Kits: length in custom data "kitLen" (1024 voxels max). One shared fill/unroll code for both kinds (`KitRecipes`): coils or plates into a kit, a lone kit back to one block of coil or plates, kits merge up to a full kit with the rest left in the grid. A craft takes one unit a slot. Kits of a kind merge wherever they meet (`KitItem.pour`: `tick` in a player's inventory, the Toolbag's slots, `KitMoveMixin` on shift-click, `onClose` in containers, `onPickup`, kit clicked on kit) |
| `Support` (`node`), `DeviceTarget` | server | What holds a device; which block and face a click with one means (see Chisel) |
| `Mimic`, `ChiselItem`, `ChiselBrush` | server (`ChiselBrush`: both, pure) | Imitate passive decorative blocks (stairs, slabs, fences, walls, panes, bars, carpets); carve plain blocks (see Chisel) |
| `CableConverter` | server | Six-node block -> voxel node and back |
| `VoxelGeometry` | both (pure) | Parts -> textured quads; no client classes |
| `VoxelNodeBlock`, `VoxelNodeEntity` | both | Block (shape = part boxes, waterloggable) and BE (`extends SixNodeEntity`; client keeps parts/host from publish) |
| `client/render/VoxelModel`, `client/render/KitOutline`, `client/render/ChiselOutline` | client | Chunk-mesh model; kit/chisel outlines |
| `client/ChiselRadial`, `client/gui/RadialMenu` | client | The chisel's brush menu (wrench key) |

Blocks: `voxel_node`, `voxel_node_wooden_fence`, `voxel_node_fence`, `voxel_node_wall` (fence/wall variants carry the
vanilla tags so neighbours join an imitated fence), one BE type `voxel_node` (`registry/ElnRegistry.java`).

## Voxel grid invariants

- Parts never overlap (`VoxelNode.canAdd` / `fits`), except cable pieces that touch a cable being added (joints).
- A hosted six-node element on face f occupies `VoxelNode.plate(f)`: 3 voxels thick, inset 2 from the edges, so edge
  midpoints (its ports) and inner-corner cables stay free.
- An empty node (`isEmptyNode`: no parts, no elements) removes its block, restoring `host` if it imitated one.
- Cable-only nodes are NOT added to `FluidWorld` (`connectJob` checks `hasFluid()`): the fluid world steps every device.

## Cables and the MNA

`connectJob` (on every connect): `connectElements()` -> `cables.build()` -> `addToSimulation()` ->
`connectElementsToCables()` -> per neighbour: `connectVoxel` (voxel neighbour) or `tryConnectTwoNode` (six-node /
transparent neighbour).

- Conductor = pieces of one tier, one face, touching (union-find in `CableNet.build`); knuckles are always alone.
- Each conductor: one `ElectricalLoad` with `setCanBeSimplifiedByLine(true)` (so runs collapse into MNA `Line`s,
  `sim/mna/component/Line.java`), scaled by `share()` = length/16 clamped to [0.25, 1]; knuckles use
  `KNUCKLE_SHARE` = 1e-3 and get no thermal load or watchdogs. Thermal tier: thermal load only (`load == null`).
- An electrical conductor's thermal load keeps C Rs at least the slow thermal step (`CableNet.SLOW_STEP`, 0.05 s; both
  raised alike): scaled by `share()`, C Rs falls with its square, and below one step the explicit update swings and grows
  once the piece is joined to a stiff thermal load (a relay's 2-voxel pin cable beside a Power Resistor burnt in half a
  second). Pieces of half a block and more are unchanged.
- Conductors touching inside a block (inner corner, tier change) are joined by `ElectricalConnection`/`ThermalConnection`
  if their masks match (`NodeBase.compareConnectionMask`).
- Voxel-to-voxel: ends meet only at the exact same point across the face (`Port.mirrored()`), one `NodeConnection` each.
- Voxel-to-legacy: EA's (side, edge) rule; `VoxelNode.legacy(side, lrdu)` picks the conductor that a six-node cable on
  that face would be. No outer-corner wraps through air: an outer corner is a knuckle in the corner block.
- A straight block = 2 x Rs (`ElectricalConnection` adds both ends' Rs), as six-node cables.
- Hosted elements' edges are `End`s too (`VoxelNode.ends()`), linked to cables at the same point. An element may put
  several terminals on one edge (`SixNodeElement.edgePins()`: the three-channel data logger's inputs, board #45):
  each is an `End` of its own, offset voxels from the edge's middle toward `side.applyLRDU(lrdu.left())`, and that edge
  then has no middle point. In a plain six-node block such an element falls back to one connection an edge.

### Stored links (routing phase 3a)

Every part has an id unique in its block, never reused (`VoxelPart.id`, `VoxelNode.nextPartId`, assigned in
`changed()` and after load). Every cable piece keeps joints (`CablePart.joints`, `CableLinks`): what each end (0, 1; a
knuckle's port index) or its body (-1) connects to: CONT (the next piece, here or across a face; on both pieces), SPLICE
(an end on another piece's line; on the branch), TERM_ELEMENT (a device in this or the neighbouring voxel block: slot,
edge, terminal offset), TERM_NEIGHBOUR (a machine in a non-voxel neighbour: EA's edge rule, a bus peer, a face pin),
TERM_FITTING (a valve's or pipe sensor's signal, at its point; with the fitting's block offset appended when its pin's
tip is on the face and the cable in the next block), TOUCH (bodies touching across a face). The networks are built
from the joints (below); the rules above only record them:
- **Implied** joints (flag `IMPLIED`): every rule that links a piece records one (`CableNet.build`, `connectElementsToCables`,
  `connectPins`, fittings (`connectFittings`, `connectFittingsAcross`), `connectVoxel`, `connectTouching`, `pinToCables`, `newConnectionAt`, bus peers,
  `connectPeerPins`); joints toward a block out of the simulation and burnt pieces' are kept.
- **Editors' joints:** `Laying.lay` writes CONT/SPLICE between consecutive pieces of a route (`CableLinks.laid`);
  `removePart` drops joints pointing at the piece (`forgetPiece`), a block broken or reverted drops all joints into it
  (`forget`); a device put on a cable hands the old piece's joints to the cut's pieces (`CableLinks.cut`, `VoxelNode.noteCut`); a recolour
  keeps id and joints (`copyStateFrom`).
- **What an edit makes, recorded (links freeze, todo #681):** every connect runs the rules in record-only mode, and
  the joints they add that touch what an edit just made become the editor's (`VoxelNode.pending`, `settle`): a part
  given its id (laid, converted, fitted), a device placed in a slot or turned by the wrench (`elementPlaced`,
  `scopeSlot`: its old joints go first), a fitting fitted, turned or given its pin (`refit`, `applyPins`: the joints at
  its point go first), a pin whose kind changed (a Hub's slots: `scopePins`), a machine placed beside (EA's
  `NodeBase.onBlockPlacedBy` and a six-node element in a plain block: `neighbourPlaced`; a Machine API machine hosted
  for the first time, no saved `eln:machine` state yet: `MachineNode.place`), any conductor holding a new piece (its pins and fittings only), or the
  whole block if it never connected under stored links (`lk` absent). A joint a rule adds that touches none of these is
  contact no edit asked for: still linked under the rules, but marked (`CablePart.ruleOnly`) and reported (`Unwritten`:
  the log at most once a minute, the GameTest harness's `linksExplicit`), as is a stored joint the rules stop giving.
  The rules' joints are geometry, not order: a pin or fitting records a joint on every piece taking its contact, touching
  conductors on every touching pair, an old fitting on the piece already holding its joint (else its noted one, handed
  on with the note); where a cable meets a device's edge or pin, or ends at a machine's edge, is recorded whatever the
  kinds, and the kinds decide the link (`terminalMatches`: a device turned, a Hub's slots, a machine's faces). Joints
  toward a machine's edge that is a voxel block now always go (`pruneUnconfirmed`). After the connect the implied joints
  its rules no longer give go (`pruneUnconfirmed`, after the connect, so a joint given again keeps its identity).
- **Frozen links (`[cables] linksFrozen`, default on):** stored joints alone are the links. A frozen connect drops the rules' own
  joints (ruleOnly, here and in the voxel neighbours) and this block's joints to what is surely gone (`purgeUntrusted`:
  a piece, device or fitting missing from a block that is there; a machine's edge that is a voxel block now; joints
  toward a block not loaded yet stay), runs the rules only if an edit made something (`pending`), keeps what they find
  that touches it as the editor's and drops the rest (contact no edit wrote: no joint, no link, reported), then builds
  every link from the stored joints (`CableLinks.trustAll`), the kinds checked as always. A pair of conductors joined end
  to end across a face takes no touch link besides (as `connectTouching`). The block is marked `lf` (persistence.md).
  Off: the rules record at every connect (routing phase 3b, with the editors' joints above). `ElnGameTests.linksNeutral`
  reconnects every test's voxel blocks under the rules and frozen and compares their links, conductors and connection
  flags (`LinksDiff`; tests in `LINKS_BY_CONTACT` must differ); `/elnlab links diff frozen [r]` does the same on a world
  (`eln-links-diff-frozen.txt`). GameTests `links_frozen_contact_no_link`, `links_frozen_migrates_unrecorded_block`.
- **Machines (legacy terminals) from joints:** frozen, a cable takes EA's (side, edge) connection to a non-voxel
  neighbour only where a TERM_NEIGHBOUR joint (edge rule or bus port) puts one of its ends (`VoxelNode.jointPort`): so
  `getSideConnectionMask`, its loads and `busPortAt` answer from the joints, whichever side connects
  (`tryConnectTwoNode` from the voxel block, `TransparentNode` and `MachineNode` from theirs), and a machine's face pins
  link only where a TERM_PIN joint names them (`connectPeerPins`). The machine's kind there still decides the link. No
  joint is recorded outside an edit's record pass (`recordNeighbour`), and only for a cable lying on the block's face of
  that edge (`CablePart.onBlockFace`): the edge rule checks no height, so a raised cable (an air run, a cable on a
  stair's step) ending at the machine's face was wired to it when laid (`LinksCases`: `links_edge_floor_links`, `links_edge_face_pin_floor_links`, `links_edge_face_pin_air_no_link`,
  `links_edge_air_no_link`). A Machine API machine or low-level circuit hosted
  at a position for the first time counts as placed (new, moved, or saved before: `eln:machine`'s `hostedAt`, the
  `eln:hosted` attachment; `HostFaces.placed`); one back with its chunk, or swapped in place with its data, is not, and
  its retirement then keeps the joints (`HostFaces.unloading`: the chunk unloaded, `ChunkEvent.Unload` that tick, or
  another block entity in its place). A six-node block a revert puts back is placed too (`CableConverter.revert`). A machine turned (the wrench on a
  `TransparentNode`, a hosted machine's or circuit's block turned: `followFacing`) is an edit too: the cables at its
  faces record what they meet now. GameTests `links_api_machine_*` (`turned_toward` too), `links_api_circuit_*`.
- **What goes forgets its joints:** joints name a device by its slot, a fitting by its point and a machine by its face,
  so whatever takes the place of one that went would inherit its links. A device leaving its slot (`SixNode.deleteSlot`,
  however: a player, dropped unsupported) forgets the joints toward that slot here and in the face neighbours
  (`elementRemoved`, `CableLinks.forgetSlot`); a fitting removed, turned or given its pin those at its point
  (`removePart`, `refit`, `CableLinks.forgetPoint`); a whole voxel block those into it (`forget`); a non-voxel node that
  goes for good (`NodeBase.onBreakBlock`: broken, replaced by `/setblock` or `/fill`, blown up, broken by another mod;
  `physicalSelfDestruction`: burnt out, a voxel block's too) the TERM_NEIGHBOUR joints of the voxel blocks beside it
  (`neighbourGone`), but not
  a Machine API machine or circuit leaving with its chunk (`NodeBase.unloadingOnly`, `HostFaces.unloading`: they come
  back to the same place). A node removed as an orphan (`NodeOrphans.remove`: its block went another way) or never
  placed (`removeUnplaced`) forgets the same way, a voxel block its neighbours' joints into it. Removals forget whether
  or not the blocks are in the simulation: a device broken beside a block Stasis froze still takes its joints there.
  `LinksCases`: `links_removal_forgets_<machine|device>_<path>`.
- **A laid route records only its own joints:** while `CablePlacer.lay` lays a route its pieces carry the lay
  (`CablePart.lay`) and which of their ends are the route's start or finish (`layEnds`: within 4 voxels of them, a
  knuckle's every port). Their record pass keeps a joint only between pieces next to each other along the route (or two
  apart over a short one, as in a climb: at most the cable's thickness and 2 voxels, `CablePart.Lay.step`; over a longer
  one, a hairpin, a device put on it would be bypassed. `CableLinks.laid` joins the same), at a route end (the join, a
  device, a pin, a fitting, a machine there), or touching something within `VoxelNode.ROUTE_END_REACH` (6) voxels of
  one (`midRouteOk`: a touch, a pin's or a fitting's contact); what the body merely touches on the way (a wide cable
  across a face, a pin's or fitting's contact passed over) is dropped. An old cable joins a kit's routed lay only at
  one of its join points (`CablePart.Lay`, within `VoxelNode.JOIN_REACH`, 2 voxels), and only the cable with that point on
  its line (`VoxelNode.joinedBy`: cables may lie 2 voxels apart, within the reach),
  at its ends too; a lay that doesn't know its joins (`lay` without them) joins as before. So a route that climbs over
  a cable beside its end rests on it (lashtear 2026-12-10: a route from a pin over the floor cable next to it,
  `links_lay_climb_over_cable_near_ends_no_link`), and one joined to a cable doesn't take the one beside it. A kit's
  route ended on the floor against an old cable's free end, not clicked on that cable, doesn't join it either. Placing
  a device or fitting, a block recorded whole record as before. An edit deferred for a neighbour out of the simulation loses the lay (it is not
  saved) and records all it touches when the neighbour joins, but for its own route's other pieces (next). GameTests `links_lay_*`.
- **A route isn't joined to its own earlier part** where it passes beside it, rests on it or ends against it, though they
  touch across a block face: that would short the loop between (`VoxelNode.apart`; before, any two pieces of a lay that
  touched were joined). Where the record waits for a block out of the simulation, the pairs to leave apart wait and are saved
  with it (`VoxelNode.keepApart`, `Pending.apart`). A cable laid onto a piece later joins that piece; it doesn't join the
  old pieces of that conductor to old ones they lie against (`scopedByEdit`: a joint between two cable pieces is an edit's only if one
  of the two is new; pins and fittings are still read for the whole conductor). So no edit joins two
  old cables that touch unjoined any more; what is laid or placed itself joins as ever (`links_edit_joins_*`). What is laid
  against a burnt cable, also across a block face, is joined to it, and linked once it is repaired (`VoxelNode.ends(true)`); so is a device, a pin, a
  fitting or a machine placed against it (`cableTaking`, `legacyPort`, `connectPeerPins`). A machine's edge takes one
  cable, a working one before a burnt one (`links_beside_burnt_*`). A cable laid beside a burnt one that was joined to the
  machine is joined too; the burnt one repaired, the machine is on that again (the older of two joined to an edge), and on
  the other once it is broken. Loops made of several lays join at their
  ends as ever. GameTests `route_beside_its_first_leg*`, `route_over_its_leg_in_a_trench*`.
- **A cut joins nothing new:** the pieces a device's cut or trim leaves aren't new cable. They keep what the whole cable
  was joined to, are joined to the device, and record nothing else they touch (a cable they rest on or lie against, a
  pin they end at). Joints at its ends, and touches where a piece still touches, are handed on at once (also to a burnt
  cable, or into stopped land); a pin on its side is found
  again by the record pass, which takes only what the whole cable was joined to (`Pending.cuts`, `CableLinks.held`).
  That list waits and is saved with the edit, so a cut made in stopped land, or beside it, joins no more on the thaw than
  one made in running time. A cable cut before its own laying was recorded waits for all it touches, as uncut, but stays
  apart from its own route's pieces as uncut (above). Where a waiting list, here or in a block beside, names the whole cable,
  it names the pieces too (`Pending.alsoNames`). A piece or block that goes is dropped from these lists, here and beside
  (`VoxelNode.forgetWaiting`): a new block counts its pieces from 1 again, and would be taken for it. GameTests
  `links_cut_*`, `rest_cut_across_frozen*`.
- **Edits beside a block out of the simulation:** an edit's frozen record pass can't record contacts with a neighbour
  that isn't in the simulation (Stasis), or isn't there yet but may come without being placed (no node, and its chunk
  unloaded or a block entity there: a Machine API machine or circuit hosted a tick later; `mayHostLater`). It keeps, per face, what the edit made (`deferred`: its pieces,
  slots, fitting points, a machine's face, or the whole block if it was never recorded), never a whole face, and never
  from the adoption pass or under the rules. When the neighbour joins (`neighbourConnected`, from `NodeBase.connect`),
  the block reconnects and records exactly those (`connectFromJoints` takes them back into `pending`). Kept while the
  neighbour isn't in the node manager yet (blocks load one by one; API machines are hosted later); dropped when it
  goes for good (`neighbourGone`), or at `globalBoot` when nothing can come there (`mayHostLater` false). An edit
  inside a block that is itself out of the simulation waits in its `pending` and is saved too, replayed at `globalBoot`
  (and again when the machines are hosted: their joining replays what waits for them); a device's inventory change in
  such a block (a Hub's cables) is such an edit (`scopeHeld`). Pieces and fittings gone since are left out of the save. Saved as `ld` (a list per face; face -1: the block's own). A block loaded without stored
  links records again at `globalBoot`, its neighbours there. A save/load in between keeps all of it.
  `links_deferred_scope_*`, `links_deferred_scope_unrelated_edit_no_link` (an edit elsewhere links no old contact).
- **Adopting a save written by the rules (`lk`, no `lf`):** its joints are the old rules' (one touching pair per
  conductor pair, terminals only where the kinds matched). Its first frozen connect runs the rules once and keeps what
  changes no link (`Adoption`): in the block or touching across a face between pieces already joined (one conductor,
  or conductors an existing joint pairs; not a CONT across a face, which is a link of its own), and terminals already
  joined to the same conductor through another piece. Not a terminal whose kinds don't match now: it would link later
  without an edit. A player changing a plain six-node device's inventory (a Hub's cables) is an edit when what the block
  offers at its faces changes (`SixNodeElementInventory`, `SixNode.sideMasks`), so its new edges link. One difference
  stays: a block recorded by this version keeps joints to terminals whose kinds don't match yet (they link when the
  kinds change, edit or not), while an adopted save has only those the old rules stored, so there a kind changed without
  an edit links nothing. What the adoption leaves out is logged and counted apart (`Unwritten.adoptionLeftovers`).
  `links_adopted_*`.
- **Check:** `CableVerify` compares the joints' groups with the live conductors, and their links (electrical, thermal,
  bus; conductor to anything) with the blocks' own link lists; it also counts blocks out of the simulation, blocks never
  connected under stored links (`VoxelNode.linksRecorded`, NBT `lk`) and ends meeting a block out of the simulation with
  no joint. `/elnlab links verify [r]` (report `eln-links.txt`), and the GameTest harness after every test
  (`ElnGameTests.links`).
- **Networks from joints (routing phase 3b):** `connectFromJoints` runs the rules in record-only mode (`recordOnly`: joints, no simulator objects or flags); each joint they give is confirmed for
  this connect (`CableLinks.pass`). Then the links are made from confirmed joints only: `CableNet.buildFromJoints`
  (conductors = same-cable same-face pieces joined by same-block CONT/SPLICE; other same-block joints pair conductors,
  one link per pair), `elementsFromJoints` (face elements' ends, off-centre pins), `fittingsFromJoints`,
  `acrossFromJoints` (CONT one NodeConnection each, TERM_ELEMENT either side, pins across, TOUCH one per conductor pair).
  Links that aren't a cable's (pin to pin, element to element across a face; `nonCableOnly`) and links to non-voxel
  neighbours (`connectLegacy`: EA's edge rule, bus peers, face pins) stay rule-made. Editors' joints no rule gives now are
  logged (`[eln links]`), not linked. With `[cables] linksFrozen` off, the rules run at every connect and the network is
  theirs; on, the joints alone (Frozen links, above). The rules make no link themselves any more (the 3a path,
  `linksBuild`, went with the freeze); they record joints, and make only the links that aren't a cable's.

## Devices off centre (chips)

- A voxel block has `SixNode.SLOTS` element slots: 0..5 are the faces (a device centred on face f, as six-node blocks
  have), the rest hold devices placed anywhere on a face (`SixNodeDescriptor.placeAnywhere()`: the logic and analog
  chips). Such an element keeps its face in `side` and its centre's offset from the face's centre in `ox/oy/oz` (world
  voxels); packets, menus, activation and breaking address it by `slot`.
- `VoxelNode.placeAnywhere` snaps the click to voxels, keeps the model on the face, and `placeError` applies Baughn's
  rule: the model box (`SixNodeDescriptor.footprint()`, chips drawn at `CHIP_SCALE` 0.75: a case 6 voxels across) is
  clear, with a voxel of air all round, except where a pin touches a cable of a matching kind or meets another
  device's pin tip to tip.
- A device that goes anywhere always goes off centre, a click in the middle of a free face too, and connects only at
  its pins: no face slot, so no cable stubs drawn to the face's edges and no edge-rule link to a machine beside it
  (Baughn 2026-11-18, #515: "I'd like all cables to be explicit"; a cable is laid to the machine). Devices placed
  earlier in a face slot stay there and keep working as they were.
- Ports are pins (`VoxelNode.pins`): a tip on the face plane at the model's edge, and a contact box just outside it.
  `connectPins` links a pin to every cable conductor whose boxes take its contact box, and to another device's pin
  that meets it. These devices draw no cable stubs to the block's edges. The cable kit ends at the nearest pin; routes
  keep their usual clearance (`CableRouter.CLEARANCE`). In the block's outline (what the crosshair hits) each pin's box
  is grown by `VoxelNodeEntity.PIN_AIM` (1 voxel), so a click just beside a pin still ends the kit there (Baughn
  2026-11-18, #515); the drawn box, the highlight and the used voxels stay the pin's own.
- A pin at the block's edge reaches the next voxel block (`connectPinsAcross`): a cable there taking its contact voxel,
  or a pin there tip to tip (a NodeConnection, dropped when either block disconnects).
- A device whose model is not a square round its centre gives its model's bounds across the face
  (`SixNodeDescriptor.bodyBounds`, px at `modelScale`) and the turn its render gives the model (`modelTurn`, as its
  `drawPlaced`); its body then reaches toward each edge as far as the turned model, rounded up to an odd number of voxels
  (`bodyExtents`: with the centre on an even voxel, each pin's tip is on an even voxel, where the kit can end), and the
  grey pin boxes are drawn from the model's edge. Without bounds the body is a square of `bodyHalf`. Since the body and
  pins follow the front, a wrench turn of a device off centre skips fronts where the turned device would not fit
  (`VoxelNode.turnError`) and goes to the next clockwise that does (Baughn 2026-11-18, #512); with none it stays and
  says why. A device whose pins are joined to cables turns to the next front at which pins of the same kinds sit where
  those are, so a two-pin device in line turns straight round, or not at all (`VoxelNode.wrenchTurn`). Placing anywhere and its preview honour a device's allowed sides (`allowedOnSide`: the power
  sockets and the anemometer, walls only).
- Placed anywhere (Baughn): chips, the small sensors and sources of a0d38750, and the relays (drawn and measured at half
  scale), the four probes, the wireless receiver, transmitter and repeater, the Electrical Timer, the LED vuMeter, the
  Signal Switch with LED, the pipe sensor devices (see Pipe sensor devices), the power sockets, the Ground Cable, the Hub and the anemometer; the Energy Meter and Advanced Energy Meter (in line on a power run: its sign follows
  which way it faces), the Weak 50V, 50V and 200V Battery Chargers (four power pins, one load) and the Nuclear and
  Standard Alarms; the in-line passives (Baughn, batch 3: the 10A, 25A and Signal Diodes, Power Capacitor, Power
  Inductor, Power Resistor, Rheostat, Thermistor and Electrical Fuse Holder), and the Electrical Breaker (Baughn
  2026-11-17, drawn as the fuse holder). Their models run their base and leads edge
  to edge for the face slot, which is kept as it was; off centre the same model is drawn with the base and leads
  stretched by `SixNodeDescriptor.SHORT_LEADS` (6/8) along them so they end at the pins, 6 voxels from the centre, and
  the body is the core (`inlineBounds`). Their renders don't call `super.draw()`, so they call `drawPins()` themselves.
  Not: the redstone converters
  (Baughn), the analog vuMeter and the power switches (they take the face). A thermal probe's pins join Copper Thermal
  Cable (thermal loads both ways); a Temperature Probe's back pin and a Hub's pins change with their slots after
  placement: the links follow the new kind (a mismatched cable simply isn't joined), but the placement rules are not
  checked again.
- Placed where cables already run (`DevicePlacer`, AdventurAgent: with a cable across the floor every place was
  refused). A click on a cable, or a click refused within 6 voxels of one, tries in order: in line (two opposite pins
  with the same mask, of the cable's kind: the device sits on the cable, turned so they lie along it; the cable is cut
  between the pin tips and the cut-out length comes back to the player as a kit of its tier, a converted piece's `paid`
  shared by length, so cable is neither made nor lost; a cut end on the block's side keeps 2 voxels, since a pin there
  would face the next block); on a free cable end inside the block (one pin of its kind on the end; tried first for a click within 5 voxels of
  an end or anywhere in the block past it, so every aim there gives the same place; if the device doesn't fit beyond the end, the end is drawn back 2
  voxels at a time and the cable comes back as a kit); beside the cable
  (one pin of its kind touching its side: a tap); then at the click as before, else the refusal says what to do. Where
  the cable leaves a choice the player's facing is tried first, then turned clockwise. The preview shows the same plan.
  Breaking a device in line leaves the gap; the two ends stay where they were. A click on a cable places on the face
  the cable lies on (`VoxelNode.placeFace`), not on the side of the block the click hit. Every refusal of
  `SixNodeItem.placeAt` says why on the action bar, and a use key held down (the client repeats it every 4 ticks) does
  nothing on the block just placed in while the repeats go on (each one within 6 ticks of the last), so no "No room"
  follows a placement.
- A cable kit ends at the nearest pin of its own kind (`CablePlacer.deviceEnd` with the kit's tier; a face-slot device's
  edges likewise): a Copper Thermal Cable kit at a Thermal Probe's side pins, a signal kit at its front. The pin boxes are
  coloured by their cable: copper for thermal, pale for signal, dark grey for power.
- Pins that change after placement (a Hub's with its slots, a Temperature Probe's back pin) are published when they
  change (`VoxelNode.pinsChanged`), and one that now lands on something is logged; links follow the kind as always.
- `placeErrorAt` and `DevicePlacer.masks` build a stand-in element to read its pins and unload it after. Devices join
  their static registries (wireless channels and spots, power socket channels) in `initialize`, which a stand-in never
  gets: a Wireless Signal Repeater made here used to join the spots (its empty spot crashed the receivers' process),
  and a Wireless Button left a phantom transmitter on "Default channel" for every probe the preview built.
  `VoxelDeviceCases.ProbesLeaveNoTraceCase` checks every device that goes anywhere.
- Holding such a device shows it see-through where a click would put it (`DevicePreview`, client
  `DevicePreviewRender`, `GlFrame.ghost`), reddish where it may not go. A press of the wrench key (C) with it in hand
  turns it before it is placed (Baughn 2026-11-18, #513; `DevicePreview.wrenchPressed`, sent as the key's down state):
  to the next front clockwise at which the preview shows another place it may go, as a wrench click on a placed device
  skips fronts that don't fit; the turn is kept per player for that kind of device and applied by every placement path
  (`DevicePreview.placeFront`, `SixNode.frontFor`, `DevicePlacer.plan`). Not while aiming at a device in a voxel block
  or another EA block (C there is for turning it). A click on a device in a voxel block places on
  that device's face (`placeFace`).
- `CableConverter.revert` refuses a block holding such devices.

## Fluid bus sensor

Baughn 2026-12-17 (todo #800): "pressure (overall), temperature (overall), fraction by species and quantity by species,
selectable in the UI", each on a bus channel. `eln:pipe_bus_sensor` (recipe: a pipe pressure sensor, a pipe
temperature sensor and a Field Bus Cable) is a fourth kind of pipe sensor (`PipeSensorPart.BUS`), so it fits, turns,
reverses, drops and goes on a device's flange stub as the others do (below). Its look (Baughn 2026-12-18: it holds six
sensors, so it looks like a device that does; after the Stationeers pipe analyzer): an analyzer
(`VoxelGeometry.analyzer`), a steel sleeve clamped round the pipe with a gold collar near each end and three probe
bosses down each side, under a violet housing with bevelled edges in a lighter trim (`VoxelGeometry.chamfered`) and a
dark screen facing across with a lamp for each row in its reading colour (dark when off), and a violet pin
(`PinBox.BUS_RGB`).
- Room: its boxes add a cube round its point (`PipeSensorPart.half`: a valve body's half-width, 2 at least), so nothing
  else is fitted on its sleeve (the other sensors take only their side of the pipe), and its housing is that wide.
  Its lamps step by `LAMP_STEP` (5 %, `Row.shown`, in its bytes), so a reading's change re-meshes the section only then.
- Its pin is a field bus pin (`SignalFitting.busPin`): it takes Field Bus cables, not signal cables, and its port
  (`busPort`) joins theirs by a bus link (`VoxelNode.fittingTakes`, `linkFitting`; the cable placer's end at the pin
  for a bus kit only, `CablePlacer.fittingEnd`). `busPorts` lists it, so a disconnect detaches it; a removed sensor's
  or a broken block's ports are detached too. The joint format is unchanged: the fitting decides what its pin takes.
- Up to six rows (`PipeSensorPart.Row`): what (off, pressure in bar absolute, temperature in °C, a fluid's fraction in
  %, a fluid's quantity in B), the fluid (saved by key; an unknown key keeps its row and reads 0), a full scale (the
  reading at a bus level of 1; the screen's 0 or less is refused) and a channel. New: pressure and temperature, no
  channels. Each fluid step it writes each row's share of full scale to its channel (a channel not written in a tick is
  let go: `BusPort.write`; two rows on one channel: the first wins) and claims the channels its rows use.
- What it reads is what the other sensors read: the run, or on a stub off a device's flange the device at the flange.
  Fraction is by volume of what is there (`PipeSensorPart.fraction`): at a flange, the liquid layer at the flange's
  height (`layerAt`, the layers' `layerTop`; the fluid core finds a port's pressure its own way, so near an interface
  the two may differ a little), or the gas over the liquid; in a run, all its liquid if liquid fills 5 % of it
  (`RUN_LIQUID`), else its gas. Baughn 2026-12-17: by volume. A liquid's volume is its mass over its liquid density, a gas's its moles. Quantity is the fluid's buckets in the
  node read, both phases, as liquid (`FluidSpecies.kgPerMb`; a gas at its own density): the vessel at a flange, the run
  on a pipe.
- An empty-hand click opens its screen (`FluidBusSensorScreen`, a `PART` menu: docs/networking-gui.md): per row a
  drop-down for what, one for the fluid (no mixture aliases, as crude oil, which a node never holds), the full scale,
  the channel and the reading now, under column headings (`ElnScreen.heading`). Jade lists its rows' readings and
  channels and whether its pin is on a bus. Its readings are published after the parts (`VoxelNode.publishReadings`),
  not in its bytes, which the client hashes to decide on a re-mesh.
- Test: `FluidBusSensorCases` (`fluid_bus_sensor_on_a_tank`: rows set by the screen's packets, bad ones refused, the
  readings at a low flange in water and a high one in gasoline, the gas, a run, a Field Bus kit to its pin, the bus
  levels, the rows in a save, the client's copy and the readings' publish, Jade, its item, and mined: off the bus, its
  screen closed); the model loops of the CAD tests take it too.

## Pipe sensors on pipes

Plan #653, step 2 (Baughn 2026-11-28: sensors back on the pipe; 2026-11-29: several to a block, Q6). The three pipe
sensor items (`eln:pipe_{pressure,temperature,quality}_sensor`, ids and recipes unchanged) fit a `PipeSensorPart` on a
straight stretch of pipe (`PipeSensorItem.fit`, `VoxelNode.addSensorAimed`): at the free lattice point nearest where the
line of sight meets the pipe (VoxelPick.Met; a click past a thin pipe takes the pipe looked at, `ValveItem.lookedAt`),
with its pin, its head turned as a new valve's (Fitting pins: toward the player, then a surface a cable can come from).
Refused in the "Can't fit sensor: …" frame: off a pipe ("must fit on a pipe"), on a fitting ("a valve is already
there", …), where the pipe turns, or with no room for its pin. Several go in one block, each at its own lattice point
(fits and the shared-point check keep them apart; valves stay one to a block). Jade: each sensor's line (reading of full
scale, output volts, its pin wired or not), same-kind sensors numbered by their place in the block ("Pressure sensor",
"Pressure sensor 2"), the one aimed at first. An empty-hand click steps its full scale as before. A sensor reads what
the retired device reads at the same run (`PipeSensorPart.reading`, shared). Tests: `PipeSensorFitCases`
(`pipe_sensor_fits_on_pipe_<kind>`, `pipe_sensors_several_in_one_block`, `pipe_sensor_reads_as_the_device_<kind>`),
`fitting_pin_kit_*_new_sensor_*`.

- On a device's flange (Baughn 2026-12-17: "short stub" when placed directly on a flange; Baughn 2026-12-18: thin stub
  proportioned to the sensor): a sensor clicked on a device that isn't a voxel block (`PipeSensorItem.onFlange`) takes
  the flange nearest the click (`PipePlacer.portNear`) and lays a short 0.5-bore stub (`FlangeStub.SENSOR_LENGTH = 6`
  voxels, `SENSOR_SIZE = 0.5`, shared with the safety valves' 8-voxel stubs on a flange), then fits 4 voxels out
  along the flange's axis (`FlangeStub.sensorPoint`). The stub is a tank's own metal (iron or alloy), else the first of
  iron or alloy (`FlangeStub.SENSOR_SPECS`) carried that holds the pressure at the flange now. Refusals as the valves'
  on a tank, naming "the flange": "port already connected", "the <block> in front of the flange is in the way", "the
  flange is at … bar, over the iron pipe's … bar", "needs a short stub of iron pipe from a pipe kit in your inventory"
  (a pipe that would hold it but isn't carried is named over a smaller pipe's pressure refusal). A pressure or
  temperature sensor on a stub off a device's flange (one end on the block's face, coupled there to a device's port, not
  a voxel block's; the other a dead end, no junction or other pipe there) reads the device's port instead of the run
  (`VoxelNode.flangeUnder`, looked up once a second): the stub holds no flow, so the run would go stale. Pressure is
  then the device's at the flange's height with the liquid over it (`FluidNode.pressureAt`), temperature the device's
  node. A wetness sensor keeps its run (a high flange draws gas; the vessel's whole liquid share would misstate it).
  Jade, the multimeter and the thermometer on the stub still read its run. Ports that front a small stub node of their
  own (a boiler's feed, a still pot's fill) read that stub. Test: `FlangeSensorCases` (`pipe_sensor_on_a_tanks_flange`).
- The retired devices' own items (`eln:pipe_{pressure,temperature,quality}_transmitter`, kept registered, in old
  inventories) fit a sensor on a pipe in the same click (`PipeSensorItem.fitByClick`, from `SixNodeItem.useOn`), and show
  no device preview: no new device goes on a face (`pipe_sensor_old_device_item_fits_on_pipe`). Clicked on a device that
  isn't a pipe, a sensor says "must fit on a pipe, or on a device's flange".
- Valves, safety valves and sensors take the nearest free lattice point where the pipe runs straight
  (`VoxelNode.fittingPoint`; a safety valve also a free upward end): a point another fitting holds is skipped, and with
  none "no free straight stretch of pipe here" (a valve clicked beside a sensor tried the sensor's point and said "no
  room for its pin"; a sensor at a pipe's end said "the pipe turns there"; a purge valve where two pipes meet at a valve
  said "the pipe ends there").
- A mined pipe takes what is fitted on it (`removePart`): its sensors, safety, purge and breather valves (side or end),
  each dropping its item, and a valve between two halves when either half goes (it can't work on one; its cut isn't
  mended). A whole block broken drops everything once, as before (`pipe_mined_takes_its_fittings_*`).
- Pipe ends meeting a drawn tank port (`TankElement.drawsPort`) skip their block-boundary flange and end cap: `VoxelNode`
  marks `PipePart.tankEnds` (2 bits in the pipe's published flags byte, not saved) via `FluidPlacement.partners`, and
  `TankRender` draws the pipe continuing into the tank shell with a compact bolted collar seated on the shell.
- Pipe end flanges and bend rings scale proportionally with pipe diameter (`PipeSpec.flangeRadius` ~30 % wider than the
  pipe, shared with `TankRender`, `flangeLength` 0.45–1.0 px, and `bendPad` strictly narrower than the flange; XL stays
  at 3.75 px / 1.0 px / +0.35 px). On fluid devices, the compact pipe flange meets the device's own port flange without
  covering its bolt rings or IN/OUT labels.

## Pipe sensor devices (retired)

Retired by plan #653 step 2 (Baughn 2026-11-29, option b): the pipe sensor items no longer place them; those placed keep
working and saving exactly as before, and drop the pipe sensor item when broken, which fits on a pipe now. Their
descriptors (six-node ids 6402-6404) stay registered. `PipeSensorItem.placeDeviceForTests` places one for the GameTests
(`PipeTransmitterCases`). As they were:

- `sixnode/pipetransmitter/PipeTransmitter{Descriptor,Element,Render}` (Baughn 2026-11-02): placed by the pipe sensor
  items on any face, always off centre (`VoxelNode.placeOffCentre`, a slot past the faces even
  at the face's centre) with its centre on the pipe routers' lattice (4, 8 or 12 across the face), the lattice point
  nearest the click where it fits, its front from the player's (as the Voltage Probe's) then turned clockwise. Refused
  in mid-air, on a pipe or fitting, and where its body or the column up past its port would come within a voxel of a
  pipe or fitting (`PipeSensorItem.nearPipe`: a lab test put one under a floor pipe, its port inside it).
- The pick (`VoxelPick`, below) gives the device, not the pipe, for a line of sight into its body grown by a voxel or
  within 3 voxels of its port (`PipeTransmitterDescriptor.aimBoxes`): the end of the pipe laid to it covered the body
  from most angles, so Jade and clicks got the pipe. Breaking picks the same way.
- A pipe kit route doesn't start or end at a device's port that already has a pipe (`PipePlacer.portTaken`; a lab test
  laid a second pipe beside the first). The same holds for every machine's fluid port, the Large Boiler's ghost ports
  included (`FluidPlacement.partners`: FluidWorld's one coupling rule, `FluidWorld.couples`, asked of the block in front of the port;
  AdventurAgent: a second route to a tank's piped port "gave up"), in the preview and on the click.
- Its kind shows on the body's top: a coloured plate (pressure blue, temperature red, quality green) with a raised white
  letter P, T or Q for colourblind players. Jade's three headline lines: the reading, the output volts, the full scale. When the run holds a liquid other than water, its viscosity
  (`EaUnits.putViscosity`, todo #590): a headline under them when a layer is thick (200x water or more), else a detail.
  A pipe's own Jade has the same line by the same rule: in the headline after its Liquid line when thick, else a detail.
  That line is a tank's ("Liquid: 240 mB, 60 %"; `EaUnits.putPipeLiquid`, the Pipe Heater's too), a headline from 1 % full, else a detail.
- Its own hidden items are out of the creative tab (`addWithoutRegistry`) and JEI (`compat/JeiPages.hidden`).
- Its port is `PORT_HEIGHT` (4) voxels off the face over its centre (`PipeTransmitterElement.port`), clear of its
  2-voxel body. `PipePlacer.devicePort` makes it a routing end any way round (dir -1) when a pipe kit clicks the
  device, for a route's start and its finish (laid with `lay`; the piece ends capped at the port). `KitPreview` does
  the same.
- The element reads `VoxelNode.pipeAt(port)` (any pipe through or ending at the port) via `FluidWorld.nodeFor` each
  slow step, no fluid of its own; `PipeSensorPart.reading/name/unit` are shared with the fitted sensor.
- A right-click opens its screen (`PipeTransmitterScreen`, `gui/pipe_sensor.json`; Baughn 2026-11-27): the reading,
  and the full scale on a slider or typed (`PipeSensorPart.scaleRange`: 2-100 bar, 50-500 C, 1-100 % wet; the packet
  and a save clamped to it). The element publishes full scale, reading and connection, the reading at most twice a
  second and only when it changed. The fitted sensor still steps its full scale on an empty-hand right-click.

## Safety, purge and breather valves: on a pipe, on its end, on a tank

One part, `SafetyValvePart` (modes SAFETY, PURGE, BREATHER), one item class, `SafetyValveItem`; one to a block.

- On a pipe's side (`VoxelNode.addSafetyValveNear`/`Aimed`): at the lattice point nearest where the line of sight met
  the pipe, on a straight stretch (the pipe 2 voxels either way), its outlet the first way with room (the body not cut
  by the block's edge, `outletRoom`) in the player's order (`Facing`, below; Baughn 2026-12-02); with no player up,
  the sides, down. On an upright pipe a side only. The wrench turns it about the pipe as it does other fittings
  (`VoxelNode.wrenchTurn(SafetyValvePart)`; one on a pipe's end has no other way). A top outlet draws at the top of the run, a side outlet half way up
  (`SafetyValvePart.draw`), where liquid shuts a purge valve or breather.
- On a pipe's end (`VoxelNode.addSafetyValveOnEnd`; Baughn 2026-11-28): when that nearest lattice point is the pipe's
  own end inside the block, the end points up (its last piece comes up from below) and nothing is on it (no junction,
  second pipe, valve, sensor or pipe sensor device's port), the valve stands on the end in place of the cap, outlet
  up, and draws at the top of the run. An end pointing sideways or down is refused ("only an end pointing up takes
  one"). The part's `end` flag says so (saved as `"end"`, absent on the others); it is set when fitted and stays if
  the pipe is later cut (the valve stands where it stood, as any fitting); mined, the pipe takes it (below); the fluid
  reads only the outlet.
  Its box starts on top of the pipe's own box (which runs half the grid width past the pipe's last point) and is
  exactly as tall as the valve is drawn there (`SafetyValvePart.endHeight`: 3 voxels on iron and alloy, 4 on the large
  pipe; 4 across), so an iron end at 8 has the valve at 9..12 and needs it inside the block ("no room over the pipe's
  end": a large pipe's end at 12; an iron one's at 12 just fits). The model (`VoxelGeometry.endValve`) is the body and
  cap in line with the pipe from the box's foot to its top, with a collar of the pipe's own look from the pipe's last
  point up to the foot: the collar is inside the pipe's box, so the crosshair on it reads the pipe and on anything
  brass or capped the valve. (On a pipe's side the box is still 4 tall for every tier, sized for the large pipe: on
  iron it reaches 2.5 voxels over the cap, and the half voxel of body between the drawn pipe's skin and the pipe's box
  picks as the pipe. Left as it is: shrinking it by tier changes the placing rule, the saved valves' used voxels and
  the pick cases.) No route joins at a capped end (`fittingAt`).
- On a device's flange (`SafetyValveItem.onFlange`, through `FlangeStub.lay`; Baughn 2026-11-28 "C4: A", after Lashtear 2026-11-28: a breather fitted only
  on a pipe, and a stub over a tank's top port could not be laid without scaffolding, a pipe route ending only at a
  port, on a pipe or at a face clicked; any device's flange since Baughn 2026-12-20, "one flange rule, nothing
  existing breaks", as the sensors): the item clicked on a device takes the flange nearest the click
  (`PipePlacer.portNear`, as a sensor) and lays a pipe `STUB` (8 voxels, half a block, the normal size) out of it into
  the block in front. On a top flange (a tank's top: `oil/TankElement`, so a Still Pot's receivers and a box's top row;
  a tank lower in a box clicked on its top says it has no top port) the valve stands on the stub's end; on a side or
  lower flange it sits on the stub's side 4 voxels out (`FlangeStub.sensorPoint`, `VoxelNode.addSafetyValveOnSide`),
  its outlet toward the player if it has room, else across (the stub is taken back if no way has). The pipe is the
  device's kind (`FlangeStub.tierFor`): a tank's own, else the first of iron, alloy and large alloy
  (`FlangeStub.ANY_TIER`) carried that holds the flange's pressure. A tank's is its kind (`TankDescriptor.pipeTier`: iron for the Iron Tank, alloy for the Alloy Tank, in
  creative too; an iron stub on an Alloy Tank at its pressure would burst) and comes from a kit of it the player
  carries (`KitSupply.pipeCarried`: a kit in the inventory or a Toolbag's kits there holding 8 voxels, not a Toolbag
  whose menu is open; none: "needs half a block of alloy pipe from a pipe kit in your inventory"; creative: free). A
  safety valve is set to the lower of the pipe's default and the tank's rating (10 bar, 100 bar); on another device to
  the pipe's default. Stub and a valve on its end are checked together (`Laying.check`) before either is placed, and
  the stub is taken back if the valve still fails (a valve on its side is fitted once the stub stands, its outlet
  chosen then). `FlangeSensorCases` (`safety_valve_on_a_devices_flange`): one on a heat exchanger's flange.
  Refused, in the valve's "Can't fit …" frame on the action bar: "port already connected" (`PipePlacer.PORT_TAKEN`'s
  words: a pipe or a device's flange there), "the <block> over the tank is in the way", "no room over the tank" (the
  build limit; on another flange "in front of the flange"), "block already has a … valve", "something is in the way at x, y, z", "the tank is at 22.0 bar, over the
  iron pipe's 20 bar" (its pressure now over the stub's working pressure). On a block with no flange there: "must fit on a
  pipe, or on a device's flange" (the sensors' words). Broken, the valve drops as its item and the stub as a kit of 8 voxels, as any fitting and
  pipe. `Laying.place` refuses a position outside the world's height before it makes a node, and takes its node back out, the part first and without drops, when the world refuses the block (another mod):
  before, the node stayed without a block and kept the port beside it coupled.
- GameTests (`PlumbingCases`): `valve_on_tank_<breather|purge|safety>` (through the item, `TestContext.useOn`: a side
  click, no kit, built with one, one valve of three and 8 voxels taken, the drawn valve against its box, Jade on its
  lowest and highest voxel and on the collar, a second refused, broken and returned), `_toolbag` (a kit of exactly 8
  used up, an open menu's bag left alone), `_tiers` (alloy for the Alloy Tank, creative, the pressure refusal),
  `_refused` (with the take-back and the build limit), `_pipe_end`, `_relieves`, `_boiling`, `_reopens`; the
  breather's and purge valve's fluid cases run again on the stub the click builds
  (`pipe_breather_valve_on_tank_<fills|keeps_liquid|pulls_air>`, `pipe_purge_valve_on_tank_*`);
  `pipe_breather_valve_saves` checks an old valve's tag loads and writes back unchanged. The model:
  `VoxelCases.fittings` ("safety valve on a stub's end").

## Fitting pins

Plan #653, step 1 (Baughn 2026-11-28/29). A control or pressure valve's signal input and a pipe sensor's output
(`SignalFitting`) are a pin on the fitting's head: the valve's stem and actuator or dome, the sensor's stem and dial.
The head points out across the pipe (`ValvePart.head`, `PipeSensorPart.outlet`) and carries the pin (Q1: P2).

- **Geometry:** the pin is a 2 x 2 stub from the head's end (`headEnd`: the actuator's far side, `reach() + 1`; the
  sensor's stack, `bore / 2 + 3`) to a tip on the 2-voxel cable lattice one voxel or more past it
  (`SignalFitting.tipDistance`); its contact box is the voxel just past the tip, 2 x 2 across, as a device's pin
  (`VoxelNode.Pin`). The pin's box is the part's last box (`boxes().get(0)` stays the body), so the outline, the used
  voxels and the pick follow it. Iron and alloy fittings at a block's middle have their tip 6 voxels out (2 or 14);
  large pipe fittings reach 7 (a sensor 6), so their tip is on the block's face and the contact in the next block.
- **Linking** (`VoxelNode.connectFittings`, one rule for valves and sensors, in both connect passes): every working
  signal cable (`fittingCable(k)`: a load and a signal descriptor, the test `fittingsFromJoints` links by too) whose
  boxes take the contact is joined to the fitting (Q4: a pin ties all the cables touching it), by the one conductor
  test device pins use (`cableTaking(block, contact, mask)`; also `connectPins`, `pinToCables`). Each records a
  TERM_FITTING joint on the piece taking the contact. A tip on the block's face takes a cable in the face neighbour
  (`connectFittingsAcross`, from either block's connect, a NodeConnection either drops; the joint carries the
  fitting's block offset, and `acrossFromJoints` links those).
- **Old fittings** (plan option B; Baughn 2026-12-02: "there's no way to make them sensible", so they are listed and
  players replace them): a valve or sensor saved before the pins (no `pin` key) loads pinless with its head where it
  was. No rule wires it any more (the nearest-cable rule is gone: a route laid through its block once took it over, as
  AdventurAgent saw at Incognito 561 73 340). A link it has as a stored joint (TERM_FITTING at its point, the old rule's
  from a save) stays, and moves with the piece holding it to the nearest piece of the same cable left when that piece is
  trimmed or cut (`handOnWire`); nothing new. It gets its pin when the wrench turns it or a signal route is laid to it
  (`givePin`, head by the placing rule below), which drops the old joint (`refit`). Jade: "Signal: old fitting: replace
  it, or give it a pin with the wrench". `/elnlab oldfittings [r]` lists them, every voxel block or within r blocks,
  with coordinates, wired or not, chunk loaded or not (eln-oldfittings.txt). The `wire` note is kept for older
  versions. Fittings fitted since are pin-only.
- **Facing the player** (Baughn 2026-12-02: "pointing at the player if possible, otherwise normal to the player,
  pointing away as a last resort"): every fitting clicked onto a pipe (safety, purge and breather valves, valves,
  pipe sensors) takes its way by `Facing`: the ways ranked by the cosine to the line from the fitting's point to the
  player's eye, toward first, away last (`Facing.byPlayer`; `Facing.tier`: toward within 60 degrees, away likewise,
  else across). A handwheel valve takes the first way with room for its head (else `ValvePart.defaultHead`); a
  safety valve as above; a valve or sensor with a pin as below. No player (GameTests, a fake player, an old fitting
  rewired): the old orders.
- **Where the head points** (Q2): by the player first (`Facing.tier`), then, among ways that stand alike to the
  player, by the cable. With no player, when a valve is fitted (`addValve`) or an old fitting gets its pin, the first way of
  down, the two sides, up (`SignalFitting.preference`; an upright pipe: east, west, south, north) where the head and
  pin fit inside the block clear of everything but the fitting's own pipe (`headFits`), and the line on from the
  tip meets a solid block past a lattice step of air within a cable's reach of a pin (40 voxels, `solidAhead`); else
  the first that fits not pointing straight into a block; else the first that fits; none: "no room for its pin".
  So a large pipe's (bore 8) head goes to a side when the pipe lies low in its block (no room below for the head) or
  at the middle of a block resting on the ground (the pin's tip would sit on it, a cable can't come in); a large pipe
  with air below takes it down as an iron pipe does (GameTest `pipe_sensor_default_head`).
- **The wrench** (`VoxelNode.wrenchTurn(part)`, dispatched where `onBlockActivated` handles part clicks, before the
  hand's use, as `TransparentNode`'s wrench): the head turns a quarter turn about the pipe (`SignalFitting.round`)
  to the next way where it and its pin fit, skipping the rest; an old fitting whose own way is the only one with room
  gets its pin there, unturned; refused while a signal cable is joined at its pin, in the devices' words ("Can't turn
  without disconnecting pins"). Handwheel valves (on/off, throttle) turn too (Q9), and safety, purge and breather
  valves on a pipe's side (2026-12-02; GameTest `fitting_facing_wrench_safety`). A pipe tool in hand (a valve, a
  kit) is used by the item, not here.
- **Reversing a sensor** (Baughn 2026-12-09: "there's actually six -- that is to say, the visual sensor part of it should
  be reversible"): a pressure or steam quality sensor with its pin (`PipeSensorPart.reversible`) can be reversed
  (`PipeSensorPart.flip`): its head turned half round about its own axis, so the gauge's dial faces -across instead of
  +across and the calorimeter's band sits at the can's other end. The stem, the pin and the boxes are on the head's
  axis or symmetric across it, so nothing else moves: the outline, the pick, the used voxels and the pin's joints stay.
  The wrench steps each way the head fits, then that way reversed, then the next way unreversed (`VoxelNode.reverse`
  between the turns): six where three ways fit (a pipe on a floor or beside another), eight on an open pipe. Wired at
  its pin, where turning is refused, the wrench reverses it and back, its links kept (no `refit`), and where it would
  have turned says so ("Can't turn without disconnecting pins"). A reversed sensor
  with no other way free goes back unreversed. Fitted, a sensor is unreversed. The temperature sensor's thermowell is
  round about its axis, so reversing would show nothing: it only turns. Valves aren't reversed (the actuator's yoke and
  the pressure valve's arrows are alike on both sides).
- A block with a fitting with a signal (or one at its last connect: `fittingsBuilt`) reconnects on every change, cables
  or not, so a pin on the face is joined or let go of when its fitting comes, turns or goes; a removed fitting's load
  (and a sensor's output process) leaves the simulation with it, and so do all of them when the block is broken whole.
- The route debug kit's replay token ends with which of its ends are pins (a token without it reads as none).
- **Kits** (`CablePlacer.fittingEnd`): a signal kit clicked on a fitting with a pin starts at its tip, leaving
  straight out along the head (lying against a face across it), or ends there, arriving along it (attach -1); the
  click finishes the route and the preview says " — connects" in the machine port's colour. On an old fitting the
  preview and the clicks end where its pin will be, and it gets the pin only when the route lays (`CablePlacer.lay`).
  Only the fitting an end was aimed at, named by the end (`CableRouter.End.fit`: block, part id, way); an end that
  names none (the floor under it, an old floor cable's end, another pin) changes nothing. Before laying, the heads and
  pins are checked against the blocks as they will be, the route's pieces in and the other changing fittings turned
  (`VoxelNode.pinsFit`, two old fittings in one block wired to each other too), and the lay refused if one has no room: a route started at a live old
  valve and cancelled, lapsed, short of cable or failed leaves it on its old cable. The player is told "Rewired to its
  pin: the old cable no longer drives it" (the kit's note; the wrench says the same on the action bar when it rewires
  one). Another kit on an old fitting ends on the floor under it, as before; on a pinned one it has no end. A route to a
  fitting's pin that finds no path says "Can't reach: pin out of reach; the wrench turns it"; other failures (too far
  or tangled, a leg before it) keep their words.
- **Reach** (Baughn 2026-11-29, Q3 (c); since 2026-11-30 the plain air rule): a pin is an ordinary end for the air
  limit (Routers, air runs), so a pipe up to 2 blocks (32 voxels) over a floor or out from a wall can be wired from it,
  straight or with its lead bent near the tip. `cable_air_reach_to_pin`: from the floor up to a pin, a pin down to the floor, a wall to a pin and back.
- **Drawing** (`VoxelGeometry.valve`, `sensor`, `pin`): each head turned with it, every model inside its part's boxes,
  built in the fitting's own frame (`VoxelGeometry.Local`: along the pipe, out along the head, across). Own models since
  step 3: the pressure sensor a bourdon gauge (steel siphon, an eight-sided steel case whose white dial faces across
  both the pipe and the head, toward +across (-across reversed, as above: built in `Local`'s frame turned half round
  about the head, so it still reads clockwise), so up when the head is sideways on a level pipe; twelve o'clock
  is world up, or away from the pipe on a dial facing up, and the needle rises clockwise from half past seven at zero
  to half past four at full scale with the published reading: the section re-meshes on a 5 % change, as the old
  dial's colour did; the CAD rows draw it at 0, 0.5 and 1 on every outlet, and `VoxelPreviewTest.gaugeNeedle` draws
  it with the head down, up and sideways; its pin comes out of the case's top),
  the temperature sensor a thermowell (hex boss, thin well, round copper head with a band round it), the steam quality
  sensor a sampling probe (thin tube, square calorimeter can lying across, a band round one end); told apart by shape.
  Their bands show the published reading as the old dial did, green at zero to red at full scale (`readingRgb`;
  Baughn 2026-11-29), so every kind shows it (the fluid bus sensor on a lamp for each row). The control valve's actuator
  is a diaphragm "pancake" (two shallow cones) on a two-post yoke, coloured by its opening; the handwheels as before.
  The pin is a stub in the signal colour of device pins (`PinBox.SIGNAL_RGB`), 1 voxel across (`PIN_HALF`; Baughn
  2026-11-29: thinner), centred in its 2 x 2 box, which with the pick (grown by `PIN_AIM`) and the kit's marker keeps its
  size; device pins are drawn on their own (`PinBox`) and unchanged. A pinned pressure valve's flow arrows
  are on the dome's flanks, the pin standing on its top. CAD rows for every head way (`VoxelCases`, the gauge's needle
  at zero, half and full scale), exempt from the old drawing. Pictures: `VoxelPreviewTest.fittingModels`,
  `gaugeNeedle`, `sensorBands` (-PcadPreviews=DIR; lit more strongly than the game, `Raster.ambient`, `direct`,
  `headlight`; `gauge-head-down-game-light` in the game's light: the dial, needle, pins and bands are drawn on the
  light `PLAIN` sprite so they read in their own colours in play too).
- Publish: the valve's mode byte carries `head << 2` and the pin (0x80), the sensor's outlet byte its pin (0x40) and
  whether it is reversed (0x08).
- Tests: `FittingPinCases` (`fitting_pin_links_one_cable_<control|pressure|sensor>`,
  `fitting_pin_kit_<iron|large>_<control|sensor>_<floor_level|block_above>`, `fitting_pin_kit_out_of_reach`,
  `fitting_pin_old_valve_<kept|wrenched|wired>`, `wrench_turn_fitting_<control|blocked|wired|handwheel|old_sensor>`,
  `wrench_turn_fitting_sensor_<open|blocked|wired|saved|temperature>`: eight and six ways, reversed while wired, saved),
  `VoxelGeometryCadTest.aReversedGaugeFacesTheOtherWayAndStillReadsClockwise`, the reversed CAD rows (`VoxelCases`),
  `voxel_pick_fittings` (the pin, with the client's view), `pipe_valve_refit_and_one_cable` (and `_old_save`),
  `cable_air_reach_to_pin`.

## Burn chain

Conductor watchdogs (`ThermalLoadWatchDog`, `VoltageStateWatchDog`, both in one slow process) -> `Failure(...).cable()`
-> `Simulator` keeps one failure per connected network per tick (`sim/process/destruct/FaultNetwork.java`; relieves the
others, including voxel nodes via `VoxelNode.slowProcesses()`) -> `Conductor.burn`: disconnect, mark every piece
`burnt`, reconnect (burnt conductors drop out of `live()`, i.e. an open circuit). Burnt pieces render brown
(`VoxelGeometry`) and drop nothing when broken. `Conductor.repair()` is called by `VoxelNode.repairCable` (repairing a burnt cable with a kit, Baughn 2026-11-11).
It mends the whole conductor, so `CablePlacer.burntRun` counts every burnt piece of each conductor it reaches, in at most
`REPAIR_MAX_BLOCKS` blocks.

## Persistence (`VoxelNode.writeToNBT` / `readFromNBT`)

- SixNode layout (coordinates and hosted elements under `"node"`, `"EID<f>"`, `"ED<f>"`), PLUS the `"node"` compound's
  keys copied to the top level so a pre-hosting version still loads the node (f10fd800). Read accepts both.
- `"legacy"` (six-node NBT, converter), `"host"` (`NbtUtils.writeBlockState`), `"carved"` (long array),
  `"parts"` (count), `"p<i>"` (one compound per part, `"kind"` + the part's keys).
- `CablePart`: `"tier"` (descriptor name), `"face"`, `"pts"`, `"burnt"` (FailureCause name), `"conv"` (laid by the
  converter), `"paid"` (voxels returned on break), `"u"`, `"t"` (voltage, temperature: `CableNet.save()` copies them in
  before a write or rebuild), `"hang"`/`"hang2"` (drawn hang), `"shape"` (its slice of the route's shape, what it is
drawn as: Cable shape; an older jar ignores it, draws the piece from its boxes and `hang2`, and drops the key on its
next save), `"j"` (joints: a list of int arrays, sorted; see Stored links), `"rest"` (what it rests on,
  7 ints a rest: Resting cables; absent: nothing, so older saves are as they were), `"restx"` (its rests across a block
  face, flush on a support in the next block, the layer one voxel outside 0..16; older jars ignore it).
- Each part `"id"` (in its `p<i>` compound), the node `"nextPartId"`.
- `PipePart`: `"tier"`, `"pts"`, `"burst"`, `"burstDir"`, `"w"`, `"a"`, `"u"`; a pipe that is none of the old three also
  `"size"`, `"alloy"`, `"light"` (its `PipeSpec`; `"tier"` is then the nearest old kind, so an older jar loads it as that). `ValvePart`: `"at"`, `"open"`, `"head"` (absent: up,
  or east on an upright pipe), `"pin"` (absent: an old valve on the nearest-cable rule; Fitting pins).
  `SafetyValvePart`: `"at"`, `"set"`, `"purge"` (a purge valve), `"breather"` (a breather valve; absent on the others, so their saves are as before), `"end"` (on a pipe's end, 2026-11-28; absent on a valve on a pipe's side, so those save as before). `PipeSensorPart`: `"at"` (x, y, z, outlet, bore, kind), `"scale"`, `"pin"` (as a valve's), `"flip"` (reversed, 2026-12-09; written only when true, so others save as before; an older jar ignores it and draws it unreversed), its output. `AdapterPart`: `"face"`. Unknown kinds load as nothing (dropped).
- Client publish: part count, then kind + length-prefixed bytes per part, then SixNode's elements
  (`publishBeforeElements`). A cable piece's bytes end with what its joints look like (`CableMarks`, derived just
  before): a byte of joined ends, a mark count, 5 bytes a mark.

## CableConverter

- `plan(SixNode)` -> `Plan(parts, knuckles, cableFaces, skip)`: for each element, which edges are linked by EA's own
  rules (inner corner, same-plane neighbour, outer-corner wrap); cables -> `CablePart.arms(tier, face, dirs)` with
  state (`u`, `t`, burnt) copied and `paid` sharing the one 16-voxel item; devices stay hosted; outer corners -> a
  knuckle (signal or LV by the device's edge mask) in the wrap block.
- Skip reasons (`Plan.skip`): `already a voxel block`, `no level`, `next to an unloaded chunk`, `an outer corner goes
  through <block>` (not air nor a voxel node, e.g. a torch or ghost block), `a non-electrical outer corner (<Class>)`,
  `empty`. Waterlogged blocks convert (70dc2915).
- `convert`: writes the six-node NBT to `legacy`, strips cable elements, removes the node (disconnect, `unload`,
  `removeNode`) BEFORE `setBlock`, builds a `VoxelNode` from the stripped NBT, `globalBoot`, adds parts, places
  knuckles (`Laying.place`), skipping knuckles a neighbour's conversion already laid.
- `revert`: devices as they are now + cables from `legacy`; `revertKnuckles` removes `conv` pieces.
- Auto-convert: config `[cables] convertOnLoad` (`ElnConfig.java`, default false; decision: off until Baughn approves
  the conversion), at most `PER_TICK` = 2000 blocks per tick, chunk and its 8 neighbours queued on load. With it on,
  `SixNodeItem` treats old cable items as coils and puts new devices into voxel blocks.
- Commands: `/elnlab voxelcables convert|dry|revert <r>` (`gametest/LabCommands.java`).

## Kits in devices (`CableItems`)

Baughn 2026-11-07: recipes take bare Copper Cable, hand recipes make cable kits, and the 1.12 LV/MV/HV/VHV cable
items leave the creative tab (`ElnDeviceRegistry`: `addWithoutRegistry`). Devices that took a cable item take a kit:
`node/voxel/CableItems` gives a stack's `ElectricalCableDescriptor` (a 1.12 item's, or the kit's spec:
`CableSpec.descriptor(tier)`, the preset's if it has none), its thermal descriptor, tier, blocks (16 voxels) and
`take(stack, voxels)` (a kit piece keeps the spec). Old items stay valid wherever they are, so saves need nothing.
- The breaker has no slot since 2026-11-17 (Baughn): its contacts are a Medium Voltage Cable's, its trip current is set
  in its GUI; a piece in an old breaker's slot sets that current once on load and drops with it.
- Hub slots, the temperature probe's: `SlotSpec.cablePiece` (kind `CablePiece`) takes a block of a kit
  (`ElnSlot.safeInsert` for clicks, `ElnNodeMenu.quickMoveStack` for shift-clicks); the spec sets contacts, trip
  current and thermals.
  Each such slot is one side's cable, not storage: the merging of kits as a screen closes or on a shift-click leaves it
  alone (`KitItem.piece`; from 2026-11-28 to #872 closing a Hub's screen poured its kits into the lowest filled slot, so
  only that side had a pin). A Hub that was merged so keeps the longer kit in that slot. GameTests `hub_kits_*`,
  `hub_keeps_its_cables`.
- Lamp supply: range + blocks (`AutoAcceptInventoryProxy.acceptCable`: a right click adds a block).
- DC-DC converters: a kit's blocks are turns (as the items were one a turn); windings are the efficient way; the
  one-time rewind skips kits.
- Utility poles: a kit of the pole's tier (any cross-section), `ceil(distance)` blocks taken; the line keeps the
  piece (dropped on a break) and its Rs from the spec. Lines saved with 1.12 items still load and drop them.
- Clients get only the item id (`Utils.serialiseItemStack`): a spec kit in a device draws as its tier's preset.
Tests: `gametest/cases/KitDeviceCases`.

## Routers

One router for cables and pipes (Baughn 2026-11-11): `Router` holds the A* core (queue, best costs, expansion limit,
wall-clock deadline) and the moves by the `RouteKind`'s placement; `RouteKind` carries what the search needs
(placement, cross-section, lattice, bend and block costs, clearance, margin, support). `CableRouter` and `PipeRouter`
are the kinds' entry points (same signatures) and output stages (`pieces`, `perBlock`). On random little worlds,
`CableRoutePropertyTest`, `CableRouteSeededTest` (every tier, waypoints, device ends, off-centre points) and
`PipeRoutePropertyTest` check every route they return (from start to end through its waypoints, whole, clear of solid
voxels). The frozen copies of the routers before the merge, and the test comparing against them, were
retired on 2026-11-29 once a router change (pin reach) passed it unchanged (Baughn).
- SURFACE kinds (cables): `SurfaceRouter` (router study, 2026-11-30, Baughn 1576958980779937895; `Router.surface`
  calls it). Lattice 2 voxels, states (point, attach face, last dir), moves along a face / inner corner / lift-off /
  outer corner (knuckle); `BEND` 4, `BLOCK_ENTERED` 1, up to 800000 expansions a leg (`SurfaceRouter.MAX_EXPANSIONS`),
  budget `PipeRouter.TIME_BUDGET_MS` (200 ms) for a click, `KitPreview.PREVIEW_BUDGET_MS` (1500) for the preview: all
  searches of one preview together, cables' and pipes' (`SurfaceRouter.within`), and they stop when the aim moves on.
  - What the pieces add at a turn is checked with the turn (`Leg.legal`, so the search, the replay and the preview
    alike): the run before a corner reaching on along its edge, the run after it reaching back (a state right after a
    corner remembers the edge's axis, `Leg.afterCorner`, in a direction code no run on that face uses), a bend's outer
    square, and a one-voxel cable's stubs at block boundaries (todo #757). Before, a route could turn over the end of
    an old cable: shown by the preview, refused by the lay. `RouteCornerSweepTest`, GameTest `rest_bend_past_cables`.
  - One search: an air stretch is walked whole as edges from the state it leaves (to where it lands, or the leg's end
    in mid-air), so the state carries no air counter and there is no supports-only pass first. Core: states packed in
    a long, a primitive map and node arrays, a heap on (f, larger g), a cancel check. Heuristic (admissibility argued
    in `Leg.h`): the larger of Manhattan's distance and the block-distance bound, plus bend x the least number of bends.
    The block-distance bound (`Leg.coarse`): the end's block's distance, in block steps through blocks that aren't shut,
    from the blocks a point touches; a route from there crosses at least d block boundaries, so it is at least 16 (d - 3)
    voxels long (it sees walls). A block is shut only where that is sure (solid, or in the way in every voxel:
    `CableRouter.Space.filled`); one wrongly open only loosens the bound.
  - The constrained end: each leg's search takes `SurfaceRouter.FLOOD` (4000) expansions, then the far end is tried
    (`deadEnd`): a quick search from it, and where that runs out of states the flood (`refuted`), which walks the move
    rule backwards (a superset of every legal route reversed) and so proves there is no route; only then is the leg
    refused at once. `FloodProofTest`, `SurfaceRouterLabTest.floodProof`.
  - The placement cache keeps no answer whose queries reach past its snapshot (`RouteCache.cov`: the box shrunk by 3
    blocks); a snapshot of another box forgets what lies outside it, and a placement's search whose box it covers
    differently starts again (`RouteCacheCoverTest`). Changed blocks are compared by what the router reads of a state.
  - One transition rule, `SurfaceRouter.Leg.legal` (a move from a state: its cost and the state reached, or why not,
    `WHY`): the search asks it for every move, and `SurfaceRouter.replay` checks a given route with it in linear time
    (the first violation, or the route's cost; for the server's check of a route it didn't search). `SurfaceReplayTest`.
  - World answers: the space directly, or for the preview one `RouteCache` per placement (`KitPreview.cacheFor`, from
    the first click until laid or cancelled, Baughn): the predicates memoised per lattice point and face, carried
    across preview jobs; each job's snapshot is diffed with the last (`RouteView.Snapshot.changed`) and the answers
    within a block of a changed block are forgotten. Near a route's joins the route's own space is asked
    (`World.NEAR`).
  - The server's gate for a route it didn't search (`CablePlacer.validated`, `RoutePlacer.Spec.validate`): the route
    is replayed from the plan's resolved ends (its joins freed as for a search), capped at a full kit's length (creative
    too), every block it touches loaded (no chunk is loaded for it) and buildable by the player (`mayInteract`); its
    length is recomputed for the kit charge. Laying it checks each piece against every used voxel of the block
    (`VoxelNode.canAddRouted`: device bodies, plates, kept slots, what is left of an imitated block, other cables)
    except cables it joins at a route join. `RouteGateCases`.
    A pipe route goes through the same gate (`PipePlacer.validated`; what it asks of both kinds is
    `RoutePlacer.unready` and `mayNotBuild`), below; tracks have none.
  - The client's route view (for routing on the client): `RouteView.live`/`snapshot` over a client level read each voxel
    block from what it publishes (`VoxelNodeEntity.clientVoxels`: its parts, the slots' devices with their place, front
    and pins and the kept face slots, `VoxelNode.writeRouteSlots`, and the imitated block), as the server's node fills
    them (`fillUsed`, `wireBoxes`); never the node. `RouteClientViewCases` reads each node's publish as a client does and
    compares the router's Space over the area voxel by voxel (`SpaceCheck`); on a live server `/elnc spacecheck [r]`
    hashes the client's view round the player and has `/elnlab spacecheck` compare the server's.
  - Ends and clicks between client and server (`RouteSync`): the server sends the player's plan after every change
    (`packetRoutePlan`: id, kind, tier, spec, start, waypoints; the first state always, none included) and, for every
    new aim, the click it resolves there (`packetRouteAim`: the aimed cell, the plan and its revision, and `RoutePlacer.Click`: the end, its join,
    finish, port and its name, or why none). Until that answer comes the client resolves plain surfaces, and branches of a cable, itself (`Spec.localEnd`, null
    where only the server knows: devices, machines, fittings, a surface near a port it may snap to; for a pipe any voxel
    block, and a machine or station beside the place, `PipePlacer.localEnd`); the server's
    answer replaces it (`client.RouteClient`). A click may bring the route the client found (`packetRouteClick`: plan
    id and revision (`RoutePlacer.Plan.revision`: every change of its waypoints), the kind's path: cable steps, at most a full kit's, or a pipe's points, at most
    `PipePlacer.MAX_POINTS`, both as zigzag-varint moves, `writeMove`), sent just before the
    click (both come through the server's one packet queue in order, and EA's payload handler runs at once on the server
    thread: `ServerPacketHandler`). An aim's cell (`RoutePlacer.Spec.cell`) is an eighth of a block, cut where the kind's nearest
    surface end changes: for a cable rounded as its lattice point is, for a pipe (ends 4 voxels apart) from 2 voxels to the
    next 2 across the face, and the face's own voxel along its normal; so every hit in a cell resolves to the same surface end. `RoutePlacer.use` takes it for that click only: for
    another plan or revision, unreadable, or found for other ends than the server resolves, the server routes as
    before; otherwise the gate replays it (G1) and lays it, or refuses with the reason ("Can't add the waypoint: ...",
    "Can't lay: ..."). Tracks send no path (`Spec.readPath` null): the server routes them. (The server's own pipe route
    passes the gate too.) `RouteClientClickCases`, `RouteClientPipeCases`.
  - The preview runs on the client while a cable or pipe route is being laid (`RoutePreviewDriver`; the client's one:
    `ClientRoutePreview`, drawn by `client.RoutePreviewClient`): each tick the aim's end (above) and the client's copy of
    the plan go to the server's own preview job (`KitPreview.build`: the kind's router; for a cable the placement's search
    and its `RouteCache` too, `Spec.grows`) on the client's worker, over a snapshot the client takes of its own world
    (reused for two seconds while it covers the ends, the blocks under the route shown watched meanwhile; each job's
    snapshot diffed with the last, as on the server). The search and cache are kept under the client's own key (in a
    single-player game the integrated server shares those maps). The outline and the action-bar line are drawn by the
    client (server outlines still on their way are dropped); a right-click sends the route of the answer for the end
    clicked (its route as searched, `Answer.raw`) just before the click, else nothing (the server routes it). Where
    only the server knows the end, the outline before stays till its answer comes, and a click before that goes without a
    route. A click refused for any reason says why in a note (`KitPreview.note`: a line of its own over the action bar, which
    the preview writes; `/elnc routedebug` puts it in the chat too), and the note lets the preview go on, held since the
    click. A server's own search that ran out of time (`PipeRouter.TIME_BUDGET_MS`, less than the client's) says that,
    and "If previewed, click again."; a note wider than the screen goes on several lines (`RouteNoteHud`). What differs between the
    kinds is in their `Spec`, nothing else asks which kind it is, but for the growing search (`Spec.grows`), cables' alone.
    The server still resolves every aim's end and draws the start marker, and previews on its worker: tracks; a route
    whose start or a waypoint lies where the player's client has no chunks (`RouteSync.sees`: a wall to its router; told in
    the plan packet); and with `-Deln.serverCablePreview=true` on the server cables and pipes too, as before G4.
    `/elnc routedebug` says how long each answer took from the aim. `RouteClientClickCases.PreviewCase` and
    `RouteClientPipeCases` run the client's job over the test world and click with its route, late ones and slow lines too.
    A pipe search along a floor takes 2 to 4 ms to 28 blocks off, 30 at most; one across open air can take its whole time. It was the
    server's one preview thread that did it for everybody, and its main thread at the click (up to 200 ms); the click's
    replay takes 0.3 ms.
  - `LegacySurfaceRouter` is the router before it (two passes, air counter), FOR REMOVAL: kept only for
    `/elnlab routecompare` and the route lab's comparison (`SurfaceRouterLabTest`: the same reachability and costs on
    202 cases, before pin leads: it has none, so pin chains may differ now).
- A lift-off at a leg's first point is refused where it would turn round the support's edge toward the side the support
  goes on (`Leg.legal`, "round the support's edge: an outer corner"): that turn is the outer-corner move, its knuckle
  box checked and its knuckle laid. Before, from a device's port on the edge of the block under it, a route lifted off
  down the block's face, laid no knuckle, and its first piece began in the block diagonal to the device and took no link
  (Baughn 2026-12-03, a data logger at 211 72 212; GameTest `cable_from_a_logger_port_on_a_block`, and
  `cable_up_the_back_to_a_device_*`).
- A route that crosses itself (`Laying.crossings`, the lay's own check) is searched again (`OwnLegs`, asked by
  `JoinLoop`; #687, the owner's choice: only then, and its later legs give way). From the first leg that
  comes over an earlier part, the legs before stay as they are and stand in its way as old cables do (`RouteView.with`):
  it goes round them, or over them with `cableRests` on. A leg that crosses its own line (nothing earlier to avoid): if it
  started in mid-air, where a cable can't turn (a cable wider than a signal cable, along its top, isn't held there), the
  leg before is kept on supports; else the places it crossed itself are barred to it, twice at most. Around the waypoint
  a leg starts at, its own route is free, and holds nothing. A leg's own world is never put in the placement's
  `RouteCache`. If no way is found the first route stands, and the preview and the click say "the route crosses itself".
  The gate (`CablePlacer.validated`) replays a route in the plain world, and where it breaks the rule there with its
  earlier legs in the world (`OwnLegs.replay`), from the leg that breaks it on; if that leg is then too long in the air,
  once more from the leg before it. At most three times over the route, however many legs it has: it is a client's route,
  checked on the server's thread. With `cableRests` on, the lay is told where every route's legs end
  (`Routed.legs`), so whatever part of a later leg lies on an earlier one has its rest recorded and breaks with it, also
  where the route could cross the air there without it (`route_over_its_leg_in_a_trench`). In random
  scenes about nine in ten such routes find a way. Not solved: a thermal cable (4 high) over a cable 1 or 2 high: its
  runs before and after the 2-voxel riser overlap, which the check calls a crossing (as before).
  At most three searches for a way round (`OwnLegs.SEARCHES`) and three for a join's faults (below). On the server's
  thread (a click without the client's route) each has 200 ms and all of a click's 400 ms (`RoutePlacer.CLICK_BUDGET_MS`); in the
  preview all share its 1500 ms. One that runs out of it before a way is found says the route crosses itself.
  A piece that turns round inside a block and comes back to its own line is a crossing too (`Laying.loop`, for pipes too):
  what is put on it would be bypassed. So is an end of the route on another piece of it (`Laying.ends`),
  also flat against it (a one-voxel cable climbing over comes down on the line), near a block's edge or in the next block.
  Pieces that touch and meet at their ends are excused only one right after the other along the route (and not where the
  second comes back onto the first's line: `Laying.back`), or round the point where a route closes into a ring (`Laying.follows`; a ring in one
  block, a single piece, is refused as a loop): a leg that crosses another where both are cut at a block's edge, or that runs back along its own line, is a crossing
  (before, 3 to 6 in 100 routes with waypoints in random scenes were laid so, in the same voxels).
  The two ends of a ring are joined where it closes, as any two pieces one after the other (`Laying.closing`: `CableLinks.laid`,
  `CablePart.Lay.next`; GameTest `cable_ring_in_one_route`; not one of three pieces, a hairpin back to its start or the smallest ring, over two blocks: that stays open there), and drawn as one mitred corner if it turns there (`CableShape.close`). Their boxes still
  end square at the point, as two routes' do that meet there.
  Not seen as crossing: two legs that meet end to end at a block face, which look like one cable there and aren't joined.
  Broken, a route gives back what it cost: a piece that reaches over a corner is longer than its stretch of the route and
  keeps that as `paid` (`route_gives_back*`).
  `SelfCrossTest`, `RestPropertyTest`, GameTests `SelfCrossCases` (`route_hv_over_a_signal_cable`,
  `route_over_its_first_leg`, `route_round_its_first_leg`, `route_no_way_round*`, each also `_client`).
- A device end (`End.dir` >= 0) is left straight out, or round an outer corner at the pin; it is reached arriving
  along `dir`, or round an outer corner at the pin from the face whose support lies toward `dir` (Baughn 2026-11-18,
  #514: a pin at the edge of a block on a pillar took routes from it, down the pillar's side, but none to it).
  `CableAirCases.ToPinOnPillarCase`.
- Air runs: a SURFACE kind's `airTiers` let it leave its support: cables up to 32 voxels (2 blocks) from the last
  support, every stretch alike (a pin doubles nothing), each air voxel costing `cableAirCost` (config, default 1.4)
  times a supported one (Baughn 2026-11-30; before, 10 voxels at +4 a step and 20 at +16, 40 to a pin). Costs are in
  `SurfaceRouter.UNIT` (10) per voxel. An air stretch is one straight line: off an edge, or lifted off a face (a turn
  as if a wall stood straight ahead, only from a support; at a leg's start toward any side), to where it lands (a
  supported step, or an inner corner onto a wall). No bends in the air, except a pin's lead: within `SurfaceRouter.PIN_LEAD`
  (8 voxels, |dx| + |dy| + |dz|) of a route's start or end pin's tip, and off a start pin only in its first 8 voxels
  of air, an air run may turn, still counted toward the 2 blocks
  (Baughn 2026-12-09, #754: a sensor's pin pointing up into open air, its pipe 6 voxels under the tip, could reach
  nothing; its lead now bends down onto the pipe). In the air a step's own voxels must be free and
  its clearance free only of hard things (blocks, machines, decorative shapes: `CableRouter.Space.hard`); it may pass
  beside and over pipes and other parts (one part per voxel; D3). On a support the clearance is kept from what is in
  the way but no cable (`Space.bare`: `VoxelNode.bareCopy`, the client's from its publish). Cables keep no clearance
  from cables or pins' contacts, in the air or on a support (Baughn 2026-12-02: with links explicit and joints drawn,
  the no-adjacent rule goes): they lie directly beside and on each other. `Space.wires` is read only by the space
  checks and dumps now. What a route's body touches on the way is not joined: its record pass writes joints only
  between its own pieces and at or near its ends (Stored links). Under the rules (`linksFrozen` off, or an older jar)
  such contact links, so rolling back joins cables laid side by side, over pins or over fittings' contacts. An air piece is an ordinary flat piece whose
  plane is off any surface; whether it is supported is read live (`CablePlacer.supported`): no device goes on its face
  (`VoxelNode.placeFace`) and no branch starts on it (`endAt`), so air allowances can't chain.
- Ends have no direction (Baughn 2026-11-30, "these are voxels; why do they have orientation?"): an end is a point on a
  face (a pin's on any face), reached and left any way the geometry allows, so a route and its reverse cost the same
  (`SurfaceRouterLabTest`: 6 of the 202 lab cases still differ, where an air stretch ends turning onto a wall in mid-air,
  which no move mirrors). A pin keeps its line: today's link rule wires a cable to a pin only if it covers the voxel
  past the tip (`VoxelNode.cableTaking`), so until joints alone decide links (#409) a pin is left and reached along it,
  and one whose line meets a part at its tip is refused at once ("something blocks the line to the pin"); a part further
  along the line is left to the search, as the lead may bend round it. A fitting's head
  turns toward the player, then a support it can be reached from within 2 blocks (`VoxelNode.headFor`).
- How air cables hang (Baughn 2026-11-12: energy minimisation once at placement; route, preview and hitbox stay as
  routed): `CableHang` finds the free spans (from where the cable leaves a support to where it lands, round corners: a
  drop past an air block onto a floor is one span) and searches, for each, where it leaves the surface before (peeling
  back up to 8 voxels), where it lands after, and a curve between: a Hermite curve along the surfaces' directions there,
  lowered by a smooth bump. Score over the same stretch of route for every candidate: gravity per voxel of length,
  bending (turn squared per voxel), tension per voxel of length (so a short slant wins over a vertical drop and a
  right angle; length may exceed the route's by 5 %, so a straight bridge can sag), and a cost per voxel peeled;
  candidates whose cable would touch a blocked voxel are out (none fits: drawn as routed; a would-be best is checked
  along the curve as drawn, `CableHang.clear`, as probes a link apart missed a block's corner; the bottom may dip `SINK`, 0.22 voxel, as the frame still rolls a little
  just before it lands). Where nothing fits and the route turns right at an end of the span, that corner is drawn as
  routed and the span hangs from past it (`CableHang.pastCorners`). Coarse grid, then a local
  search. A candidate is also out where it bends tighter than the cable (toward its body, a radius under its
  height; across, under half its width, an odd width's far side half a voxel more; bent both ways at once the two shares
  add up; `TIGHTEST` keeps 5 % off that): the
  Hermite curve's own curvature, at its ends and twice per link (`CableHang.curvature`; a short handle bends hard right at
  take-off), against the cross-section as it will be drawn (`CableHang.frames`; by the route's normals, which turn at its
  corners, a curve onto a short strip of floor was let through and folded). The curve leaves
  and lands along its runs (`CableHang.ends`: at a corner, the run's own direction, not the two runs' mean), and is
  stored finely where it bends (`CableHang.fine`: sampled 8 times as densely, thinned to a point per 8 degrees of turn or
  1 voxel); its points map to route arcs by length along it (`Hang.arcs`, `indexAt`), not by index. The cross-section's normals along the curve (`CableHang.frames`) are carried without
  turning about it (a rotation-minimising frame), from the support at the end that has one when the other is in the
  air (a pin's lead), and with both ends on supports the turn between their faces is spread evenly (before, the route's
  normals along the arc, which twisted where the route turned faces in mid-air: #754, #709); that turn is spread by
  length along the curve. Each piece stores its share (`CablePart.hang2`: the arc range of its own polyline the curve
  replaces, the curve's points, normals and tangents; NBT `hang2`, its own stream slot after the old `hang` slot).
  `VoxelGeometry.cable` draws the boxes outside those ranges and `sweep` carries the cross-section along the curve with
  a turning frame. Cables laid by the 11-12 jar keep their `hang` (drawn through the same path).
- FREE kinds (pipes): lattice 4, `BEND` 6, steps with nothing within reach of the pipe's side cost more (`UNSUPPORTED`;
  the reach, `RouteKind.rest`, is 3 voxels, 4 for the 2-voxel pipes, all sizes but XL: they lie 3 off the floor on the
  lattice's lowest line, and from 2026-10-29, when they became that thin, to 2026-12-25 a floor held none of them: they ran
  through the air as gladly, and a search along a floor spread every way), an end clicked on a slab or a stair's step lies as
  near that face as a run along it does (`PipePlacer.surfacePoint`), off-lattice ports jog onto the
  lattice, waypoints as legs; gives up on the wall-clock budget (Baughn: it runs on the server thread).
  - One rule for a lattice step, `Router.freeRefused` (no doubling back, no run in a block's face, nothing in the way): the
    search asks it for every step, and `Router.replayFree` checks a given route with it in linear time (from the start,
    along a port's direction or by the jog the search takes, through the waypoints in order, into the end the same way;
    why not, or null). `PipeRoutePropertyTest`: it takes every route found and refuses each changed at one point; the
    routes themselves are pinned there by a digest, with the states expanded.
  - The server's gate for a pipe route (`PipePlacer.validated`): the route as searched is replayed from the plan's ends
    in the live world, freed round its joins as a search is and then not, cut at its joins, checked there
    (`JoinLoop`, which the search's route goes through too), its length recomputed for the kit's charge; every
    block near it loaded (past the world's top and bottom nothing is asked), the player allowed to build in each it lays
    in. Before any block is looked at, a point out of the world and a move along two axes are refused. Its size limit (1024 blocks, 4096 points) is
    only against a client that sends anything. `RouteGateCases` (`route_gate_pipes`).
  - A pipe leg never sets off back over the last step of the one before, however short that was (a waypoint one lattice step
    on: `Router.freeLegs`, and the gate's `replayFree`; only a port's jog onto the lattice, less than a step, may be gone back
    over: `Router.jog`): it goes round, and where the only way on is back it is refused ("no path
    on leg 3"). `pipe_route_back_past_a_step*`, `PipeSelfCrossTest`.
  - A pipe route that ends where it starts, a ring, goes on there: its first and last piece are one (`PipeRouter.close`,
    GameTest `pipe_ring_in_one_route`), so it doesn't cross itself there. One that has to be searched round its own earlier legs can't
    close: its start is in its way.
  - A pipe route that crosses itself (waypoints) is searched once more (`PipeLegs`, asked by `JoinLoop`): from the first leg
    that crosses an earlier one on, the pieces of the legs before are in each leg's way, but for a cube of the pipe's width round
    the waypoint it starts at (`Router.Legs`); the legs before it stay as they are, and the search begins where they end
    (`Router.LegStart`): a click's has 200 ms, and a long route's first legs may take most of that. If it runs out of time the
    answer is that ("too far or tangled"), not that the route crosses itself. A stop on the route's own earlier part, or in a
    gap too narrow for the pipe (every way back from it ends within a few lattice steps), is told without a search (`Router.shut`). It rests on nothing of its own, so nothing is new to the gate: its replay is in the
    plain world. In the random scenes two in three such routes find a way (`PipeSelfCrossTest`: 635 of 943); most of the others have
    a waypoint on their own earlier leg. If none is found the first route stands, and is refused by the preview
    (`PipePlacer.ROUTE.layCheck`, `Laying.checkAlone` of the very pieces the lay takes) in the click's words: "Can't lay: the
    route crosses itself at ...". Of either kind, such a route's last point isn't taken as a waypoint (`RoutePlacer.refusedAlone`):
    every finish after it would be refused. A loop inside one block, all one piece, is a crossing too (`Laying.loop`: the
    middles of two of its runs meet, in the block of a pipe it joins too: `PipePlacer.Pieces`; a step back along itself, as from a port off the lattice, is none). At most three searches for a pipe: this one, and one without the joined pipe's
    voxels. Not solved: a route that crosses itself and also the pipe it joins, with that pipe's voxels in its way too, is
    refused for the join, with no search for a way round itself; and an extra-large pipe's way round may be found and
    then refused as crossing again, as the sweep of a step leaves out the outer corner of a bend (`Router.freeStepBlocked`),
    which the piece laid has.
    `SelfCrossCases` (`pipe_route_over_its_first_leg*`, `_onto_its_first_leg`, `_beside_its_first_leg`,
    `_over_its_port_xl`: with no gap, `_back_in_its_block*`).
  - `RouteWorldCases` has a digest of whole kits' routes of both kinds in random little worlds, joins, waypoints and refusals
    included (`RouteWorlds`): a change meant to change no route changes none there.

- Pipe junctions (Baughn 2026-11-11, LabAgent's review): where a route joins a pipe's body or another pipe's end,
  `VoxelNode.addJoined` cuts the pipe and adds a `JunctionPart` at the point: its own fluid node, never lumped, 3/4
  block of its bore in volume (smaller nodes troubled the core: #374, #370), a wall as a pipe's, and filled with its
  share of the pipe it was cut into (after `FluidWorld.writeBackOf`). `fluidJoins` never joins at a junction;
  `fluidLinks` links each arm's end to it (the end's own conductance and height; a level end an opening as tall as the
  bore, the junction an opening as tall as its body, so a vertical arm gets the counter-flow pair: a sealed riser drains,
  `FluidDevice.Link.spanA/spanB`). So each branch is its own run. It takes up to four arms, isn't aimed at on its own
  (the pick gives the arm nearest the place looked at: `VoxelPick.armNear`), and goes when fewer than two arms are left, its contents with it (Baughn
  2026-11-25: given to the last arm, they squeezed its run to thousands of bar). Over its arms' rating an arm at it
  bursts. Old saves' coinciding ends (no part) stay lumped until the phase 3 converter.
  A new junction is of the widest pipe's size there, with the weakest's metal and wall, and that body is what `joinError`
  finds room for (`VoxelNode.newJunction`, both the lay's and the check's; a thin pipe joined onto a wide one was checked
  for a thin junction and laid a wide one).
  `FluidWorld` reports any node under `MIN_RELIABLE_VOLUME` (1e-6 m^3) once (Baughn). Tests: `JunctionCases`.
- A burst pipe is mended by breaking it and laying a new one (Baughn: players should fix burst pipes before reusing them).
  Until then no pipe joins it, at its middle, an end inside the block or a junction it ends at, and no fitting goes onto it
  (valves of every kind, sensors, the adapter: `VoxelNode.noFitting`, `burstOn`): "the pipe is burst; break it and lay a new
  one" (`VoxelNode.burstAt`; a valve cut into its middle made two whole halves); on a whole arm of a tee they do, clicked by
  the middle too. A fitting on it since before stays. A
  route doesn't run on through one from a whole pipe (`JoinRun.pipe`), and none starts or finishes on one, its free end in a
  block's face included: "Can't join there: ...", for a start already in the preview (`PipePlacer.endAt`); where the pipe a
  route started on burst since, "Can't join at the start: ..." (its free end too: `PipePlacer.burstStart`), at each click and
  at the lay. Broken, its neighbours' ends are free
  ports, which a route between them, or from anywhere, takes. A pipe end laid by other means against its end across a block
  face couples as ever. Tests: `JunctionCases` (`pipe_burst_not_reused_*`, `pipe_burst_takes_no_fitting`,
  `pipe_burst_arm_of_a_tee`, `pipe_burst_replaced`, `pipe_route_past_burst`; the junction's room: `pipe_wide_junction_*`).

## Resting cables (`Rests`; config `[cables] cableRests`, default off)

Baughn 2026-12-02: cables may run across the top of other cables and rest on pipes ("superglued to pipes in spots"),
with links explicit (frozen) and joints drawn; taking a support away breaks what rests on it into kits (Q2, 2026-12-01).
- **Cost:** a step resting on a support costs `cableRestCost` times one on a block (config, default 1.3; Baughn
  2026-12-03: a route rode along a cable's top where it could run beside it). Keep it under `cableAirCost`, so a pipe
  across a gap is still taken before the air (`RestPreviewTest.routeRunsBesideACableNotOnIt`).
- **Supports:** pipes, junctions, and cable pieces held where they lie (on their block's face, resting, or on what is
  left of an imitated block: `Rests.held`); never a cable crossing the air (air allowances don't chain) nor a knuckle.
  Not fittings, adapters, devices or machines.
- **Ground:** each support's boxes grown to the even voxels round them (the cable lattice), in its block; their voxels
  that are the support's own, free, or a pad (`Rests.ground`; the server's `VoxelNode.groundCopy`, the client's from the
  publish, `RouteView.Voxels.ground`, worked out when first asked and kept with the block's route data:
  `VoxelNode.routeVoxels` by its `stamp`). `CableRouter.Space.ground(box)`: every voxel solid or ground (default: solid;
  on only while `cableRests`); `Space.support(box)`: a support's own voxel in it. A step is held (`Router.held`, from
  `surfaceSupported`) by solid, or by ground with a support's voxel in its layer (flush) or the layer beyond (a pad's), as
  `Rests.of` records a rest: a grown box's corner alone holds no step, but a corner's one-voxel probe (`solidBeyond`)
  takes it, so a cable turns round a support's grown edge. On a plane that is a block face, whose layer below is the next
  block's, solid holds, or a support there flush (no pad across a face; Baughn 2026-12-04, see "A climb meeting a block
  face" under the cable look). So a
  cable lies along a support's top, side or underside, climbs onto it by an inner corner and leaves by an outer corner as
  over a slab, may cross a floor cable (it couldn't before: an air stretch may not bend), and an air stretch is measured
  from a rest. On an even-sided support (a 2- or 4-high cable) it lies flush; on an odd one (pipes, 1-high cables) the
  next lattice plane is a voxel off and a pad fills the layer (Baughn: no forced stand-off, "pads are fine").
- **Rests:** `Laying.restsFor` gives each piece laid into a voxel block its rests (`Rests.of`: per stretch on ground
  that isn't solid, flush: one record; a voxel off: pads 2 voxels long, one in the middle of a short stretch, at both ends
  and every 8 voxels on a long one; where another piece of the same lay already has a pad's voxel, the half of it
  clear of that, else none; a half may lie beside a support an odd width wide, so what has to stay supported is the
  pad's whole 2-voxel step along the cable, never what lies beside it). `CablePart.rests`
  (NBT `"rest"`, published after the marks); `CablePart.taken()` (its boxes and pads) is what it occupies (used voxels,
  canAdd, the pick, the shape), `boxes()` stays the conductor (links, marks, meters). A cut or trim keeps the rests under
  each piece (`restsUnder`); a recolour keeps them.
  A device cuts or trims (`DevicePlacer.cuttable`) a cable on the block's face that rests across it, but none resting
  inside the block (on pads, or flush: off the face the device's pins are on); and only if every piece kept rests or
  lies on solid all along. No device cuts any cable, resting or not, where another one, here or beside, would lose its
  rest by it (`DevicePlacer.tryAt`, `VoxelNode.lostRests`; one that had lost it already doesn't count): the device goes
  beside the cable, or the refusal says why. GameTests `rest_cut_*`.
- **Breaking:** at the end of every `VoxelNode.changed()` (every way a part leaves: a player, the shears, `removePart`,
  a junction pruned, a lay taken back, a revert), `settleRests` finds pieces whose rest lost its support (`Rests.lost`:
  no cable piece, pipe or junction beyond a pad, or in a flush rest's layer), and with them the air stretch that leaned
  on them through CONT and SPLICE joints, here and in the voxel blocks beside, up to a piece held where it lies or ending
  at a terminal; they are removed and dropped as kits where they lay, a block's kits poured together. Chains fall the
  same way. A voxel block broken whole drops its resting pieces with its other parts. DevicePlacer's trial cuts don't
  call `changed()`. A walk stops at a block whose chunk isn't loaded (the simulation runs there, but no kit can be dropped):
  an air stretch there stays as it is.
- **Drawn:** `VoxelGeometry.pads`: glue (Baughn 2026-12-04: "the pads basically represent glue"): every voxel of the layer
  just under a resting cable that no part takes and that has a support's voxel just beyond is drawn cream, every other
  one a darker groove set in from the cable's sides, down to a pipe's drawn surface. So a crossing's saddle, a run along
  a pipe and the sides of a climb over one read as glued along their whole contact; flush rests show none. Drawing only:
  the rest records and the pad voxels they take are as before; glue is drawn along any supported stretch of a resting
  piece, but only the recorded rests bind it (break it when their support goes).
  `CableHang` counts rests as supports and never peels a hung span back off one (`Route.rest`).
- Turning `cableRests` off keeps what is laid: existing rests, their pads drawn and taking their voxels, and the break
  when a support goes. Only new routes stop resting.
- A creative player taking a support away breaks what rests on it with no kits, as the support itself drops none.
- A click with a cable kit on a support (a pipe; a cable it doesn't branch from) starts, waypoints or finishes on it:
  `CablePlacer.restEnd`, on the grown face facing the click.
- A pipe joining a pipe a cable rests on may overlap, round the join point, only the pipe it joins and the junction there,
  not the resting cable or its pads; a new junction's body must be clear too (`VoxelNode.joinError`).
- No device goes on a resting cable (`VoxelNode.placeFace` reads `CablePlacer.supported`, solid only); a branch may start
  on one (`branchEnd`).
- Tests: `RestsTest`, `RestRouteTest` (the climb over a floor cable by replay and by search), GameTests `RestCases`
  (`rest_lay_*`, `rest_break_*`, `rest_keep_other_part`, `rest_refuse_into_pad`, `rest_off_no_rest`). The route lab's v3
  dumps carry bare and ground bitmaps (`VoxelDump`, `DumpSpace`).

## Laying and the kit UX

- `Laying`: all or nothing for both kits. Every new part is checked against the world and the route's other parts in
  its block (pieces of one cable may overlap where they touch), then all are placed; a late failure takes back what
  was placed. A pipe's joins (`Laying.Join`) are part of the same lay: checked first (`VoxelNode.joinError`), put in
  after the pieces (`addJoined`), and a refused one takes the pieces back.
- Both kits are one flow, `RoutePlacer` (Baughn 2026-11-11: one kit UX; 2026-11-21: cables have the better UX, pipes
  move onto it): start at a port, on an old run (a branch) or any surface; waypoints are points on clicked surfaces
  (pipes: as near the face as the lattice allows, `PipePlacer.surfacePoint`); finish at a port,
  on a run, or by clicking the last waypoint again: the run ends there, a pipe capped, or, with a port near it (within
  `CablePlacer.PORT_REACH`, 0.75 blocks; both kits' `snapToPort`), at that port in the waypoint's place
  (`RoutePlacer.nearPort`, `Click.last`; Baughn 2026-12-25: a floor click by a machine used to finish at once, so no
  waypoint could be set near one); never back at the start spot,
  neither as the first waypoint nor as the finish; a cable's or pipe's route takes at most 64 waypoints
  (`RoutePlacer.MAX_WAYPOINTS`, one a block over a full kit; not a track's); sneak-click takes back a waypoint (and draws the route left as
  particles) or cancels; a failed click's note says how to cancel the route; a route lapses (`RoutePlacer.lapse`: another
  dimension or item, a minute idle, too far), checked each tick and on each click. A player has one route, of either
  kind. The pipe kit's old one-straight-block click is gone (Baughn). A pipe route may start and end on pipes
  (`PipePlacer.layJoined` with both joins).
- Near a join (a route started or finished on an old run) the route may run inside the old run (`JoinRun`, todo #516;
  Baughn: "let the pathfinder pass through same-type voxels of the cable within 4-5 voxels of the waypoint"): within
  `JoinRun.REACH` (6) voxels along it from the join point (across block faces too), the old run's voxels are taken out of the
  used voxels the router sees (`RouteView.freeing`; the view's `parts` give the old run, a snapshot's too), and the route
  is cut where it leaves the old run's centre line (`Spec.route`, so the preview's outline, the length and the kit's cost
  are of what is laid). The new run starts or ends there: a splice, or at the old run's end its continuation (a pipe's
  join moves there, `Routed.startJoin/endJoin`; on a block's face it is a port coupling, no junction). Only the kit's own
  cable (same tier, spec and face) or any pipe (the join rule) is run through; a pipe's fittings, junctions and burst pieces are not.
  Before, a route from a point just short of a cable's end laid a piece over its last voxels, and a pipe hopped over a
  dead stub. Routes along the old run past its end from further away still run beside it (a parallel run, not
  overlapping): `JoinRouteCases`' unchecked rows. A route wholly inside the old run lays nothing: "That path is already laid" (`RoutePlacer.INSIDE`, wording Neon); a
  waypoint whose route so far lies inside it is taken (nothing laid yet). A route that comes back onto or across the old
  run away from its cut (after a waypoint; `JoinRun.crosses`: past 4 voxels, or past the two pipes' halves if they are wider) is routed again without the freed voxels, and if it still
  crosses (through the free cube round the join point) it is refused: "it crosses the cable it joins" (a pipe route that
  passes back through the joined pipe's block, over or under it, says the same for the pipe). A pipe route joining an
  old pipe doesn't rest against it within `JoinRun.REST_REACH` (2 blocks) of the join (`PipeRouter.Space.rests`, which
  is `blocked` elsewhere): the soft support drew a short loop's first leg along beside the old pipe for a block
  (AdventurAgent). A pipe's moved
  junction is checked when routed (`VoxelNode.joinError` on the view's parts and used voxels), so the preview refuses as
  the click does. A cut at an old pipe's end inside a block makes a two-armed junction there, as a join at that end
  always did, not a plain straight pipe. `JoinRun` walks the old run voxel by voxel on the route's view (a preview
  snapshot off the server thread too, through other branches' splices, at most `REACH` voxels); the toolbag shears'
  walk (`ToolbagShears.run`) follows whole pieces by their CONT joints on the live level and stops at splices, so the two
  stay separate. The snapshot shares the part objects; what JoinRun reads of them is final.
- Right at a cable join (the free cube of half-side 4 round the join point, `CablePlacer.around`) the route may run
  through the cable joined there and no other: `CablePlacer.joinSpace` frees the pieces `VoxelNode.joinedBy` names (those
  with the join point on their line; the joints recorded go by it too, `midRouteOk`). The lay allows less: a new piece may
  take a joined cable's voxels only if it also touches it, an end of one on the other's line (`VoxelNode.mayMeet`). The
  router can't know that before its route is cut into pieces, so `CablePlacer.route` asks `mayMeet` of the pieces of the
  route found (`overOld`), and if one fails (a riser inside a wide cable beside its line) routes again with the joined
  cable free only for runs on its own face (`onItsFace`). A route that still fails is refused by the preview as by the
  click. So nearly every route takes one search, one with such a fault two or three. The searches after the first
  also try supports only within their time, in the preview as on the server (`fallback`), so the preview doesn't refuse a
  route the server would find.
  Another cable stays in the way however near it lies, side by side with the joined one included (it was freed too, so
  the preview showed a route through it and the click refused: "something is in the way"). Only solid blocks reduce its clearance there.
- Per kind, in its spec (`RoutePlacer.Spec`): the ends (`endAt`: a cable's connectors and edge rule, a pipe's ports,
  with "Its port already has a pipe" for a machine's piped port or a pipe sensor's), routing (surface or free), laying (cables with their hang,
  pipes with their junctions), the join rule (cables: the same tier or two power cables; pipes: any pipe tier, the
  junction takes the lower; Baughn 2026-11-21), the parts' outline for the preview (`boxes`), mending a burnt cable run
  by clicking it (cables; a pipe bursts), the particles' colour, what the start message names as a finish, and the
  size of the preview's markers, of a start and a waypoint (`half`: a pipe's bore, else small; on an old pipe a voxel
  outside it, `Click.under`). A route's path is the spec's type (`Spec<P>`, `Routed<P>`).
  The placers' end is `CableRouter.End` for both (a pipe's: attach -1, dir as a face; `PipePlacer.end` adapts it,
  `PipeEndAdapterTest`); the routers and their direction orders are unchanged.
- A pipe's start on a surface beside a machine, or its last waypoint there clicked again, goes to the machine's free port
  within 0.75 blocks of the point clicked (`PipePlacer.snapToPort`, Baughn 2026-12-05: as cables go to a terminal). The neighbours
  are the cables' (`CablePlacer.nearPorts`), and of the ports on a neighbour's face the nearest free one is taken. Passed
  over, so that the click is a point on the surface as before: a taken port; one a pipe of the kit's bore can't leave
  (`PipeRouter.open`, the search's own first step: an old pipe right in front); and every port of the machine the route
  starts on (a tank's high port brought down to the floor went to the same tank's low one). The machine is
  `FluidDevice.machine()` of `FluidPlacement.deviceAt`: a multiblock's device for its ghost cells, a box of tanks, a stack
  of exchangers, a column. A cable goes to any terminal but the one it starts at. The preview
  names the port it goes to by the device's name for it (`FluidPort.label`): "Pipe: 3 blocks — connects: Cooling water
  inlet", before a start the name alone; every device's ports are looked at so in `port_labels_machines_*`. A click on a pipe, a
  fitting, a device or a machine's own port stays what it is, and a pipe's end or fitting in a voxel block beside the click
  isn't gone to. A pipe's own end on a block's face is a port only while free: where it meets the next pipe (the outline, wider
  than the pipe, shows its face there to a slanting look) the click is a place on that pipe, to join or start from; a machine's
  port with a pipe on it stays "Port already connected". Tests: `PipeAimCases`.
  The Toolbag's question which kit fits the block clicked (`portStart`) doesn't see a neighbour's port, so a floor by a
  tank still offers every kit; the kit chosen then goes to the port.
- The preview (`KitPreview.tick`, one for both; once a route is on, the client's: `RoutePreviewDriver`, above, with the
  same job): the start before a route (the port cube at a machine's port,
  else a cube of `Spec.half`; where none can be, why, for both kinds), then the route to the aim, with the port cube where
  it ends at a port, on the preview
  thread over a snapshot (`KitPreview.Job`, one `KitPreview.answer` through the spec: "Can't reach: ...", "Too long:
  ...", or "Cable: 7.5 blocks") ending with what the click would do: " — connects" at a machine or a fitting's pin, " — joins", " — open
  end" at the last waypoint, or " — waypoint" (wording: Neon). It shows the click's refusals too: back at the start
  spot or a waypoint too many (`RoutePlacer.clickRefusal`), a pipe sensor's port that has a pipe. Right after a lay, while the aim stays on the
  block the route finished at with no route started, it says no "no end here" line (`KitPreview.laidAt`, `quiet`: aimed
  at a fitting's pin just taken it said "Not a place for a cable" over "Laid", todo #665; GameTests
  `kit_lay_quiet_after_<floor|device>` and the `fitting_pin_kit_*` cases; a pipe's, `pipe_aim_no_room`). Its line leaves the
  action bar when the aim has none any more, for the 3 s it shows and unless a click, a lapsed route or the Toolbag's choice
  has said something since (`KitPreview.say`, `spoke`; `pipe_aim_line_goes`, `pipe_aim_line_late`; a route's drawn by
  the client: `RoutePreviewClient`). Slow steps go to the log (`KitPreview.slow`) and the
  route debug kit (`RouteDebug`, `/elnlab debugkit` on a cable or pipe kit; a pipe's replay token starts `p_`) reports
  each preview, for both kinds.
- Breaking a pipe deletes what was in it (Baughn 2026-11-25), whichever way it goes (mined, the shears, `removePart`, the
  block destroyed): the rebuild writes the old run's lump into all its pieces and sums the new runs from those left, so
  the rest keep their shares at the same state and the piece's share is gone. Tests: `PipeBreakCases`
  (`pipe_break_deletes_<water|steam>_<player|nobody|shears|end_join|tee>`, `pipe_break_deletes_water_burst`: the runs left
  hold exactly their shares, at the same pressure and temperature, also after a reload).
- Tests: `RouteLeakCases` (lay/break/re-lay rounds leave nothing in the simulator or fluid world),
  `PipeCases` (`pipe_laying_all_or_nothing`, `pipe_kit_starts_anywhere_and_caps` with the start-spot refusal,
  `pipe_kit_branches_pipe_to_pipe`, `kit_preview_says_what_the_click_does`, `pipe_kit_refuses_a_taken_port`),
  `PipeAimCases` (`pipe_aim_*`: the markers' size, no room said before a start, going to a port beside the click),
  `HandbookFixCases` (a cable route can't end where it started), `CableRouteLapseTest`, `JoinRouteCases` (routes started
  or finished on an old cable or pipe near its end, at its end, from the side: no piece over it, no dead stub, one
  network; rows logged unchecked for routes along it past its end and an MV kit on an LV run), `RouteJoinCases`
  (`route_join_scenes*`: random signal routes past or onto old cables; each joins only the one clicked, and carries;
  `route_join_pair*`: every cable, routes from and to one of two old cables side by side, past the other).

## Toolbag

- **Pipe kits hold stock** (Baughn 2026-12-05, the pipe bender; `PipeKitItem`): one kit per metal (iron, alloy; the old
  large alloy kit item is an alloy kit set to XL light, converted when a player carries it: `KitItem.tick`). Its
  `kitLen` is stock: voxels of size-1 standard pipe of its metal, up to `PipeKitItem.CAPACITY` 16384 (`KitItem.capacityOf`;
  cable and track kits keep `KitItem.MAX`). The pipe it lays is a setting (`pipeSize`, `pipeLight`: `PipeKitItem.specOf`,
  default its metal's old pipe), set by its own radial (sneak-right-click in the air: `ToolbagItem.openKitRadial`, the
  Toolbag's radial with one metal); a route on goes on in the new pipe, from its start through its waypoints
  (`RoutePlacer.relay`). A voxel laid takes `PipeSpec.stockPerVoxel` (size^2 x 0.4 for a light wall):
  `KitSupply` gives the placer voxels (`KitSupply.PipeStock`). Iron plates put a block of iron pipe in by hand
  (`PipeKitRecipes.stockPerBlock`: 16 voxels; alloy plates make no kit by hand since 2026-12-06: alloy pipe comes only
  from the 230V Pipe Bender, `PipeKitRecipes.handPlateTier`); a kit unrolls a plate for what a plate puts in on a pipe bender
  (`BENDER_STOCK_PER_PLATE`: iron 12, alloy 54 voxels; the best rate, so plates never come back more). A pipe broken gives its stock back set
  to it (`PipeKitItem.forPipe`). Kits saved before stock (no `pipeStock`) held voxels of their own pipe (`oldStock`).
  Kits of one metal merge whatever their settings. Test `pipe_kit_stock`.
- `ToolbagItem` (`eln:toolbag`; Baughn 2026-11-18, todos #510/#517): a bag of cable and pipe kits used in place of a
  kit. Its contents are a `DataComponents.CONTAINER` of `SLOTS` 16: kit slots 0..14 (three rows of five; cable and pipe
  kits only) and `SHEARS_SLOT` 15 (vanilla shears: the cutting below). `ToolbagMenu` /
  client `ToolbagScreen` as the battery belt's (written back on every change, its hotbar slot locked). The chosen kind
  (`Kind`: a cable tier with a power cable's mm² index and colour, or pipe of a metal with a size index and wall) is in
  its custom data (`toolbagKind`). Its pipe kits are stock of their metal (`Kind.stock`); a pipe kind lays its size and
  wall from it, and the radial's rings for a metal are every size and both walls.
- Placers read the main hand through `KitSupply` (a kit, or the bag's kits of its chosen kind taken together:
  `ToolbagItem.supply`, its length their sum, `take` from the first slots on, emptied kits removed).
- Right-click: the air opens it (sneaking: the radial); a cable or pipe (no route on) takes its kind (a cable laid
  without a spec is its tier's preset; colour must match) and starts or finishes a route from it as that kit would,
  else "No ... kit in toolbag" (`KitPreview.note`). A port (no route on) is judged by what it takes, not by the kind
  chosen last (`ToolbagItem.fitAt`; Baughn 2026-12-09: "the toolbag should be stateless, which means every port needs to
  be available"). Each kind's `Spec.portStart` says whether it starts at a port there (a machine's or device's connector
  of its kind, a fitting's signal pin, a fluid port), or that the port is there but refused (`RoutePlacer.Click.refused`:
  a pin whose cable runs on, a socket in Lamp Supply mode, a port already piped). A cable kind counts only at the
  connector nearest the click of any kind's (tier -1), so a face with power and signal edges gives the one clicked near;
  a power cable only of the device's voltage (`CablePlacer.tierFits` by the descriptor's `VoltageLevelColor`: a 230V
  machine takes 230V cable, a high-voltage one 400V and 1kV, a neutral one (resistor, transformer) any; so do batteries,
  solar panels and the Capacitor Bank, wired in series: `voltageLevel()`, Baughn 2026-12-25). The port is the
  end nearest where the line of sight met what it picked (`VoxelNode.met`).
  - A signal pin or port, a bus or thermal connector starts at once with its kit (one obvious kit).
  - A pipe port or power terminal (`Kind.asks`) opens the radial filtered to the bag's kits that start at that port
    (both pipe metals with their sizes and walls; the power tiers that fit), even when only one fits (Baughn 2026-12-10:
    "the bag may have a great number of kits that would fit. Even if it only has one, that might simply be because the
    other was used up"). The click is kept and replays as the route's start once a kind is chosen.
  - Preferred, and preselected: the kind chosen last, then the one last chosen in its family, then slot order. The bag
    keeps the last kind of each family (`toolbagLast`: each pipe metal with its size and wall, the power cable, each
    other cable), so a radial choice of 1.25 light iron pipe survives a signal cable picked at a pin.
  - A refused port says its kind's reason; a port nothing in the bag fits names the kit missing ("No Signal cable kit
    in toolbag", "No 230V cable kit in toolbag"; `Kind.label`, a family all of whose kinds fit by `Kind.familyLabel`),
    and no radial opens. The no-route preview shows the same kind or refusal (`KitPreview.bagFit`, cached by aim, bag
    and second: no world state in its key).
  Anywhere else with no route on (a floor beside a machine too), or sneaking, opens the radial of all the bag holds
  (sneaking bypasses the choice by port: 11kV cable on any machine; the preview marks the port for any voltage held and
  says no refusal; a kind that starts there is preselected)
  (`packetToolbagRadial` -> client `ToolbagRadial`, `RadialMenu` with `stayOpen`): kind or voltage, then cross-section,
  then colour, only what it holds; a pick that leaves no choice beyond, or the centre, sends `packetToolbagChoice`.
  The click that opened it is kept (`PENDING`, 30 s, same dimension, within 10 blocks) and replayed as the route's
  start once the kind is chosen. With a route on the radial adds Undo and Cancel (the bag's sneak-click is the radial),
  and a new kind goes on with the route: another pipe with a pipe's as it is ("Switched to ... (route kept)",
  `RoutePlacer.relay`), another cable with a cable's from its start click (`STARTED`, replayed wherever the player is by
  now), its waypoints kept ("Switched to ... (waypoints kept)"); between the two only the start click is ("Restarted as
  ...": a cable's face points and a pipe's block-middle points don't carry over). Where the new kind can't start there a
  note says why, and "... route cancelled"; so too, with "(too far)", where the start isn't loaded or the route would lapse.
- Client `ToolbagHud`: the chosen kind and a terse usage line above the route note while the bag is in hand.
- A kit or bag click must be within reach, its point on or in the clicked block (`CablePlacer.reachable`; else "Out
  of reach"; the player's reach plus `REACH_SLACK` 0.25, where the server itself takes a block more): AdventurAgent's
  clicks past reach made waypoints. With the bag in hand
  the client sends its sneak state before a click (`ClientKeys.beforeClick`), so a sneak-click opens the radial even
  when shift goes down in the same tick. Its tooltip lists the kits by kind only (the container's own list hidden).
- Shears (`ToolbagShears`, #517; the piece clicked or aimed at is the one the line of sight is on, the pick above: with
  two cables side by side, the one Jade names): with shears in the bag, a left-click on a cable or pipe (no block is broken with the
  bag) starts a cut; the run through that piece is found once (a cable by its CONT joints, stopping at a device
  joint, at an end where several pieces or a splice meet, and before a piece another's end splices onto; a pipe by its
  ends, in the block or across a face, stopping at fittings and where several pipes meet), and the span from the first
  piece to the one aimed at is outlined red (KitPreview's outline packet, sent from `KitPreview.tick` instead of the
  route preview) with its length on the action bar. A second left-click removes the span (`VoxelNode.partItem` for
  each: burnt pieces give nothing), puts it back into the bag (its kits of that kind topped up, then empty slots, the
  rest dropped at the player) and wears the shears by one. A right-click, or the bag leaving the hand, cancels.
- `ToolbagCases`: slots; a cable click lays its kind across two kits; a kind it lacks; the radial starts at the click
  and a new kind keeps the start; a pipe click; a new pipe kind keeps the waypoints, a cable kind doesn't; Cancel; reach, sneak on a pipe route, Undo; the shears (a span back
  into the bag, not past a junction; a full bag drops; no shears; cancel; a pipe run); `toolbag_port_*` (a pipe sensor's
  dial after a cancelled iron pipe route starts signal; a tank's port, and a Still Pot's on a ghost cell, offer the pipe
  radial of both metals, with signal chosen last; a 230V turbine's terminal offers 230V cable only, its flank takes signal
  at once; a port the bag has no kit for names it; the radial's pipe size preselected after a signal pick; a piped port
  refused alike in preview and click; a pipe sensor device by where the line of sight met it).

## Chisel

- Left-click carves the brush out of the block just inside the face hit (cancels mining, both sides:
  `ChiselItem.onLeftClick`); right-click puts the block's own material back into the block just outside it (not into
  parts). Sneak + right-click is the same put-back (the sneak cycling of sizes is gone, Baughn). A plain carvable block
  (`Mimic.carvable`) becomes a voxel node with `host` = the block and `carved` = the voxels taken; all carved away and
  empty: air; nothing carved and empty: the plain block again.
- Brush = size (1, 2, 4, 8) x shape, `ChiselBrush.box(shape, size, axis, vx, vy, vz)`: `CUBE` the grid-aligned size
  cube round the voxel hit; `FLAT` a 1-deep size x size layer at the hit voxel's depth, grid-aligned across the face
  (reliefs, trims); `TUNNEL` the size x size footprint through all 16 voxels along the face normal (the cable hole; put
  back fills the same column). Always inside one block. `ChiselItem.brushBox` turns a hit into that box; the client
  outline (`client/render/ChiselOutline`) draws the same box, so it shows the shape. There is no server-side chisel
  preview (`KitPreview` is kits only).
- Stored in the stack's custom data: `"brush"` (size, the pre-shape key) and `"shape"` (`ChiselBrush.Shape` ordinal,
  missing = cube). The name shows both: "Chisel (4, flat)" (`item.eln.chisel.shape.*`).
- Devices on a chiselled block (Baughn: ground cables and breakers couldn't be placed on one). `DeviceTarget.of` says
  what a click with a small device means, for the click and its preview: a voxel block takes it itself, on the face
  behind the click, but a click on the outer face of the block it imitates (on the block's own plane, on a voxel left
  of it: also right beside a cable's mouth, where `VoxelPick` goes by the cable's outline) puts it in front, as on a
  plain block. On the block's own material inside it (a hollow's floor halfway up, a ledge) there is nothing to hang on:
  refused as on a slab's top, the red ghost in the block in front (`DeviceTarget.buried`).
  `Support` is the one rule for what holds a device, small or big: a full face (`SupportType.FULL`); a voxel block imitating something holds where that does, by the voxels of it
  that are left, so a stair or fence with a cable in it holds what it holds without, and taking the cable out drops
  nothing. To place (`Support.holds`): at least one voxel left right behind the device's body (a big machine: anywhere
  on that face). To stay (`Support.keeps`): any of the block left; so chiselling behind a device doesn't drop it, and
  the last of the block going does (`VoxelNode.clearHost` and the chisel tell the neighbours: a cable in the block keeps
  its block state). A cable kit still can't reach a pin with a hole's edge right under it (half the cable would hang over
  the hole, too near the stone beside it), carved before or after the device was placed. `ChiselledSupportCases`.
- Chosen in a radial menu: the wrench key (`key.eln.wrench`, C) with a chisel in the main hand opens
  `client/ChiselRadial` (inner ring sizes, outer ring shapes, centre = the brush so far) instead of reporting the
  wrench key to the server. Release the key over a segment (or click; clicks while held pick without closing; a click
  on the centre commits), Esc cancels. A changed brush is sent as `Eln.packetChiselBrush`; `ChiselItem.applyBrush` sets
  it on the server's main-hand stack only if that is a chisel and the size and shape are valid.

## The pick: what the crosshair is on

One function, `VoxelPick.pick(Scene, eye, look, hit)` (pure, both sides; Baughn 2026-11-28), answers it for Jade, the
outline (`client/render/VoxelOutline`), breaking and its tool (`VoxelNodeBlock.aimedBy`), right-click
(`VoxelNode.onBlockActivated`), middle-click, and every item clicked on the block: kits and their preview, the
Toolbag and its shears, valves, pipe sensors, devices. It returns `VoxelNode.Aimed(element slot, part index)`, one of
them set, or neither. Before, there were five copies (Jade and clicks, the outline, breaking, the breaking tool, the
kits' `elementAt`/`partAt` order): Jade named the last cable laid within 2 voxels of the hit point, the outline the
first.

- The `Scene` is the block's boxes: the parts, each slot's device boxes, a pipe sensor device's aim boxes, what's left
  of the imitated block (from the block entity's kept shapes on both sides). `VoxelNode.scene()` on the server,
  `VoxelNodeEntity.scene()` on the client (from the last publish; a device's boxes by `VoxelNode.deviceBoxes`).
  Callers use `VoxelNode.aimed(eye, hit)` / `VoxelNodeEntity.aimed(eye, hit)`, world coordinates.
- It follows the line of sight, not the hit point. The hit is on the block's outline, which stands 2 voxels proud of
  every part (`VoxelNodeBlock.outlineOf`), so seen at an angle the ray stops on one cable's outline while the crosshair
  is drawn over the next. The line runs from the hit point on (nothing of the block is in front of it), from the eye
  through the hit, to where it leaves the block or meets the imitated block.
- **Which block** (`SightLine`, #661): the game's ray stops at the first outline it touches, so a pipe it only brushed was
  picked over a cable behind it looked at squarely. So where the ray enters no part, device or imitated block of the
  voxel block it stopped on (`VoxelPick.touch`: the pick's own first pass; the voxel round a device's pin, `PIN_AIM`,
  counts as entered, so a kit still finds the pin with a cable right behind it), it goes on, past any more voxel blocks it only
  brushes, and the first voxel block in which it enters a part or device is the one aimed at: within reach, and before
  any other block's outline (stone, glass, a machine, grass: whatever a crosshair stops at), an imitated block or an
  entity. Else the first block stays, so a thin cable on a wall or floor is as easy to hit as ever. The hit is on that
  block's outline, traced from the eye, as if the brushed block were not there; the pick in the block is unchanged.
  - The client's crosshair: `mixin/client/LocalPlayerMixin` on `LocalPlayer.raycastHitResult`'s result, so the outline,
    clicks and breaking follow it. Optional, and it leaves alone a hit that isn't on the camera entity's own line
    (another mod's camera). Jade traces for itself: `VoxelProbe.sight`, by Jade's ray trace callback, gives it the
    crosshair's block instead, if Jade's own ray would go on to that block (`VoxelNodeEntity.seenPast`: the game's hit
    may be a tick older).
  - Not with a block in the main hand (a `BlockItem`, or a machine: `TransparentNodeItem`; both sides know it): it is placed
    against what is clicked, and against a cable right behind the pipe it would have to stand in the pipe's own block. So
    the pipe is outlined and built against, as before.
  - An item's own ray (`Item.getPlayerPOVHitResult`: buckets, bottles, boats, spawn eggs), on both sides:
    `mixin/common/ItemPickMixin`. Where it stops at fluid, the fluid before the cable (or in the brushed block) is hit.
  - Server traces that must find the block themselves use `SightLine.pick`: the kit and Toolbag preview (`KitPreview`), the
    device preview and its wrench key (`DevicePreview`), the port label (`PortAt`), the shears' span (`ToolbagShears.tick`),
    `ValveItem.lookedAt`; on the client the route search's long look (`RoutePreviewClient`).
  - Where the client named the block but sent no ray (breaking, its speed and tool, middle-click: `VoxelNodeBlock.aimedBy`;
    the chisel's and shears' left click) `SightLine.pickIn` finds the player's ray in that block, past voxel blocks only
    and no block one of them imitates (whatever a client says): the client has applied the rule, and a lagging eye asked
    again might choose the other block.
  - Not by it: `NodeBlock` and `SixNodeBlock` (the rule never moves an aim onto or off a block that isn't a voxel block),
    the rays that aim at no block (the lamp beam, bikes, quadcopters), and other mods' items that trace neither by the
    crosshair nor by `getPlayerPOVHitResult`.
  - Known limits: only a block in the main hand turns the rule off, so one placed from the off hand past a pipe's edge, or a
    fluid that can't waterlog (lava), finds no room between the pipe and a cable right behind it, and nothing happens. The
    voxel around a device's pin counts as the device, also in the block looked on to.
  - A trace costs a few microseconds more, only while the crosshair is on a voxel block. GameTests `sight_*`
    (`SightLineCases`); the mixin's target: `LocalPlayerMixinTest`.
- The eye is the one the ray was traced from. Client: the camera entity's at the frame's partial tick
  (`VoxelOutline.aimed`, for the outline and Jade's tooltip alike; the eye at the tick's end is up to a tick's walk
  away, and the line swung between neighbouring cables while the player moved). Server: `VoxelNode.eyeOf(player)`, a
  real player's eye (its idea of the look lags, the hit is the client's own, so eye to hit); `VoxelNodeBlock.aimedBy`
  traces its own ray for breaking and middle-click, which send none. Anything but a real player (a fake player, a
  deployer; GameTests' clicks): no eye, the point form.
- An eye that could not have traced the hit is not believed, and the pick is by the point (`VoxelPick.believable`,
  the one guard: another mod's fake `ServerPlayer`, a stale eye, a rider whose place on the server lags): farther
  than 8 blocks from the hit, or with one of the block's own boxes (a part's, a device's, the imitated block's)
  between it and the hit. The hit is where the ray first touched the outline and every box lies inside the outline,
  so an eye behind or inside what was hit fails that; it is the "does the clicked face look at the eye" test without
  needing the face. There is no "the picked part's outline must hold the hit" rule: nearly every angled pick breaks it.
- A click kept and replayed keeps its eye: the Toolbag's `Click` (the radial's choice, another kind chosen
  mid-route) holds the eye of the click and `RoutePlacer.use(…, eye, …)` takes it, so the route starts again from
  the same cable or pin wherever the player stands by then. The kit preview's cache key holds what is aimed at
  (`KitPreview.tick`), since that changes with the eye while the crosshair stays in one cell.
- Rule: the box it enters first (true boxes, grown 0.05); if it enters none, the part or device whose own box is
  nearest the line, among those whose outline (2.05 voxels) it passes through. Entered together or equally near: a
  pipe sensor device's aim box, a fitting (a valve's box takes in its pipe), a pipe or cable, a junction, a device;
  then the lower first box or slot. Never the order in the parts list: the client isn't sent part ids, and both sides
  must agree.
- Never nothing: a ray that stopped on the block's outline is on some part's or device's outline (the outline is
  the union of their boxes grown 2 voxels, and reach is counted the same way, per axis: a box grown 2.05, so the far
  corner of an outline, 3.46 voxels off in a straight line, is in), so the pick gives one, by the line and by the
  point alone; only with an imitated block can it give neither. GameTest `voxel_pick_never_nothing` (the edges, and
  every ray of a grid of eyes and directions on three blocks). What reads as a dead zone at the end of reach is not
  the pick: a ray that runs out of reach in the air of the block's cell is a MISS whose position is the voxel block
  (seen from 4 to 5 blocks, aimed at the floor just past the far cable: it ends a little over the outline), and on a
  miss vanilla draws no outline, asks Jade nothing and mines nothing, as for any block
  (`voxel_pick_at_the_end_of_reach`).
- A junction is never the answer: its arm whose first piece (from the junction to the pipe's next corner) is nearest
  the place the line met it (`armNear`).
- The imitated block hides what is behind it: a line that meets it first is on nothing of ours (its own outline and
  breaking). When the hit is on the imitated block's own face the line is that point alone, and the nearest-within-
  2.05 pass can still give a part: a cable in a channel carved into the block is named and mined from the block's
  face within 2 voxels of it, as before.
- The point form (`VoxelNode.aimed(x, y, z)`, `partAt(x, y, z)`; `aimed(null, hit)`) is the same rule for a point: the
  box holding it, else the nearest of those within 2.05 voxels. It is for a point with no viewer: a fake player's
  click, a click the code works out (`CablePlacer.endAt` beside a machine), GameTests. Item clicks pick WHAT is
  clicked by the line (`CablePlacer.endAt`/`isDevice`/`noEnd`/`repair`, `PipePlacer.joinPoint`/`deviceAt`,
  `ToolbagShears.pieceAt`, `ToolbagItem.kindAt`, `ValveItem`, `SafetyValveItem`, `PipeSensorItem`, `placeFace`,
  `DevicePreview`). WHERE on it (the branch point on a cable, the lattice point on a pipe for a join or a valve, the
  nearest pin) is nearest the place the line met the picked thing (`VoxelPick.Met`, `VoxelNode.met`: where it
  entered its box or came nearest), not the hit: the hit is on the outline of the first thing the ray touched, which
  may be another part's (a pipe crossing over a floor cable seen low: the pick is the cable, the hit on the pipe's
  outline at the other end). With no eye, and for a device being placed (its own spot on the face), it is the hit.
  For one cable or pipe alone in a block the place is the same or nearer what the crosshair covers (the hit stands 2
  voxels proud, so at an angle it was up to a few voxels short). So with a kit or the Toolbag in hand the shears
  cut, and the kit joins, the cable Jade names. A point 0.3 voxels off a
  device's pin and 1.7 from a cable is the device (the outline is fattened round pins for kit clicks, `PIN_AIM`).
  A fitting's signal pin is entered a voxel round (`VoxelNodeEntity.PIN_AIM`, as a device pin in the outline), so a
  line onto the stub's foot that grazes the cable laid to its tip names the fitting (a client test named the cable).
  `VoxelNode.holdingForTests` (the exact pass alone) is for GameTests of a model box's extent; `placeFaceForTests`
  and `addSensorNearForTests` are the point forms GameTests use.
- Jade (`compat/jade/VoxelProbe`): the server sends an entry for every device and part of the block (`elnParts`: the
  device's `slot`, or the part's `id` and first `box`; title, lines, headline count), 64 at most, in the order of the
  asker's line of sight (`VoxelPick.ranked`: the one aimed at, then the nearest), and last a keyless entry for the
  block as a whole. The client chooses the entry each time the tooltip is built, with the call the outline makes
  (through the hook `VoxelProbe.clientAimed`, set by `client/ElnClient`: the plugin names no client class), so
  the tooltip follows the crosshair within a block without waiting for the server and names what is outlined. It
  matches a part by its first box (parts don't overlap). One with no entry (past 64, or laid since the answer) shows
  the block's lines as a whole until the next answer.
- The outline is still off while a kit, the Toolbag or the chisel is held.
- GameTests `gametest/cases/VoxelPickCases.java`: `voxel_pick_parallel_cables`, `_fittings`, `_junction`,
  `_behind_imitated_block`, `_device_beside_cable` (rows of lines of sight and points; each also checks the client's
  view: parts read back from their publish bytes, devices from their published place),
  `voxel_pick_never_nothing`, `voxel_pick_at_the_end_of_reach`, (fittings: a control valve's pin and a sensor's,
  from the side and below),
  `voxel_pick_outline_jade_and_break_agree`, `voxel_pick_item_clicks_follow_the_line` (clicks with an eye: kit,
  shears, Toolbag replay, valve), `voxel_pick_jade_entry_per_part`; the sensor device's rays in
  `pipe_transmitter_lab_fixes`.

## Cable shape (`CableShape`)

Baughn (1580733081307062342): a laid cable's geometry comes from one common, tested function, and the renderer is too
simple to have continuity errors. `CableShape.of(steps, width, height, hangs)` gives the whole route's shape at laying
(pure Java, world voxels):
- Chains of rings. A ring is a cross-section: arc `s` along the steps' line, centre `c`, half-extent directions `n` (the
  body's normal) and `b` (across); corners `c + b x + n y`. Kinds: END (a route end), SMOOTH, MITRE (a corner's ring on
  the bisector plane, `n`/`b` stretched, at most 4x), BUTT (a chain's end flush on a corner box), SEAM (cut between two
  rings, below).
- Straight runs lie as their boxes do (an odd width half a voxel to the high side of its across axis). A turn on a face
  or a foot of a climb is mitred (least rotation from one run's frame to the next). A corner over an edge is a quarter
  turn of radius height/2 about it (6 links) where both runs have room, else mitred. (Over an edge: bending toward
  the support. An inner corner the router marks outer, as the wall it turns up is missing, is mitred.) A corner no ring can make (runs
  too short for its mitres, or the cable must also roll about its length) is an axis-aligned corner box: both runs'
  sections at the corner; the chains end flush on its faces. Where the two sections lie in one plane (the cable rolls
  over an edge and goes on the same way) the box reaches half the width back or on along the edge, whichever is clear of
  what's in the way, and stays flat (not drawn) when neither is. Known gaps (CableShapeTest reports them): where the two
  sections touch corner to corner (outer corners on a block boundary, OuterCornerBoundaryTest's), no box over both
  keeps clear of the supports, so a 1-wide roll between a ceiling and a wall meets along an edge and a bend's box
  reaches into the next run's support (hidden in a solid block; the pieces' corner stubs fill the square beside both).
- Hung spans come from `CableHang`, their bottom line raised to the section's middle, an odd width's shift carried from
  the run before to the run after (at the route's own end, the shift of the segment there, `CableShape.endShift`);
  mitred onto the runs they leave and land on, or, two meeting at one point (an
  even width, on one face), onto each other.

Slicing (`CableShape.slices`): `CableRouter.pieces` gives each piece the route arcs it was cut from (`Piece.lo`/`hi`; a
knuckle or a corner's stub has `lo == hi`). A piece takes each chain from arc `lo` to `hi`, with a SEAM ring where no ring
is: measured from the ring that isn't a mitre, so a cut at a block face lies on the face, and computed the same by both
neighbours. A knee's rings, all at its corner's arc, go to the knuckle or stub at that arc, else to the piece ending
there; a box to the piece at its arc alone, else the first holding it, else the nearest. Every piece cut from the route stores its slice
(`CablePart.shape`, NBT `shape`, its own stream slot after the rests), an empty one too (`{1, 0, 0}`: drawn by a
neighbour). `CableShape.encode`: block-local, centres in 1/64 voxel, frames in 1/4096, rounded once in world units so a
ring two pieces share is the same on both; null (drawn as before) if a value won't fit the stream's shorts.

Drawing: `VoxelGeometry.shape` sweeps each chain (`ringSweep`: four flat quads between each two rings, capped at both
ends, the stripes a sprite every 16 voxels of arc) and draws the corner boxes. A piece without a shape (laid by an
older jar, converted) is drawn from its boxes and `hang2` as before (PORTING.md); knee chains with a shaped piece in
them are dropped at draw time. A route's capped end with no joint, on a block face or in another cable, is drawn
short as the box drawing does it (`VoxelGeometry.drawnSlice`: `shortEnds`, cut by `CableShape.clip`; BONDED, Baughn
2026-12-02: touching but unjoined must look unjoined). (The client config `rendering.cableShapes`, for the in-game A/B, went once step 3 was
live: Baughn 1581004936068595773.)

Edits: a device's cut or trim (`DevicePlacer`) keeps each new piece's share of the old one's slice
(`CablePart.shapeUnder`, `CableShape.clip`). The rings are placed along the piece's line in order (`arcsAlong`: a
hairpin's return leg stays on its own leg). Where a cut falls between two rings, an END ring (capped) goes in on the
cut's plane, square across the run; a ring left at a cut end becomes END; a box goes with its centre. The new piece is
drawn from its boxes instead if the cut lands on a mitre, a knee's turn or a corner box's end (its cap would lie askew; also when a chunk
is meshed and an unjoined end drawn short, `drawnSlice`, so a cable laid before 2026-12-24 whose short end falls on a
knee's turn is drawn at full length now), in a hung span
(the cable sags there, the device stands on the line), or nothing of the slice is left. Shears and dropped pieces remove
whole pieces, so their neighbours' slices stand. A piece with an empty slice that loses a joint to a removed piece drops
it and is drawn from its boxes (`CableLinks.dropTargeting`; it may then overlap a neighbour still drawing that stretch).
A whole block broken doesn't go through it, and a piece with an empty slice that a device cuts gives halves drawn from
boxes while the neighbour still draws that stretch.

Older saves and converted cables keep the old drawing for good (Baughn, option C, Discord 1580896417705238651): their
shape can't be rebuilt reliably from the stored pieces (the router stretches pieces past corners and adds stubs, the
joints there are one-way), and worlds don't survive a Minecraft upgrade, so the old drawing goes with the old saves
(PORTING.md). The glow follows the shape (`VoxelGeometry.shapeGlow`, docs/rendering.md). Not on the shape: the route preview (Baughn 1580752940841312399: route previews needn't follow
the shape), the pick and hitbox (they stay on boxes).

## Rendering pointers

`VoxelGeometry` (quads) -> `VoxelModel` (NeoForge dynamic block-state model, `{"type": "eln:voxel_node"}`,
registered in `client/ElnClient.java`), reading parts from `VoxelNodeEntity.getModelData()`; a publish that changes
parts re-meshes the section. Every sprite the geometry uses is resolved when the model bakes (`VoxelModel.bake`:
`PIPE`, `BURNT`, `PLAIN`, the cable tiers'); a new one goes there, its PNG under `textures/block/` (the block atlas
takes that folder). Parts are tinted onto their sprite, so a colour that must read as itself (the gauge's white dial,
needle, pins, reading bands) uses `PLAIN` (`block/fitting_plain`, near white), not the pipe's metal (about 45 % grey).
Hosted elements are drawn by the six-node renderer. A voxel floor cable draws `CableTerminals`' lug where a
TERM_NEIGHBOUR joint puts its end at a machine's terminal plate (the plate's height still read client-side,
`VoxelNodeEntity.lugHeights`).

**Joints drawn (`CableMarks`; Baughn 2026-12-02, "BONDED": touching but unjoined must look unjoined).** Since the links
freeze a cable may touch another, a pin or a device without a link, so what the mesh shows comes from the stored joints,
never from where pieces touch (the old geometric sleeve went). Added material means joined: a sleeve where a branch is
spliced (SPLICE, or three ends of a run meeting by CONT), a bridge band across a TOUCH (each block draws its half, up to
the face), a ferrule where a cable ends on a terminal (TERM_ELEMENT, TERM_FITTING), a clamp where it taps one in passing
(a pin's or fitting's joint on the body: the server resolves its contact), a lug or else a ferrule at TERM_NEIGHBOUR.
Each in the jacket's colour, `SLEEVE_PROUD` 0.225 voxel proud on the thin tiers (half the old sleeve's, Baughn: too
bulky), more on the thick ones (`proud`: a quarter of the thickness; Baughn: on VHV, thermal, bus and 1 kV the joint
didn't cover the joint), reaching 0.75 voxel past a branch's sides and over its top (`branchBoxes`, `coverAt`), with a
tinned ring round its middle (brass sleeve on the 1 kV twist); `branchBoxes` takes in branches across the cable only, not
its own continuation. Two runs laid apart and joined end to end are fused: no sleeve (Baughn 2026-12-03: sleeves are
unnecessary without at least a Y; until then a butt sleeve). The continuation recorded at a laid route's own end is
still flagged `CableLinks.JOIN` (`CableLinks.laid` notes the route's ends, `VoxelNode.settle` flags what the connect
then records there) and saved with the joint; nothing draws from it now.
A lay's own corners draw nothing: the joints between consecutive pieces of one lay are flagged `CableLinks.OWN`
(an outer corner's riser reaches past the next run's end, so that end lies on its line, a SPLICE; the run then ends at
the corner point also where it came along the edge: `CableRouter.nextFills`, todo #708), and only a SPLICE
without it, a real branch, takes a sleeve (AdventurAgent 2026-12-03: a climb over a cable read as a junction;
`RestCases` `rest_lay_cross_cable`, `rest_lay_flush`). Corners laid before the flag keep their sleeves until relaid.
A terminal where the run goes on past the end it is at draws one sleeve there, not a ferrule on each piece. A bridge's
half leaves out its face on the block face (back to back with the other half's). A continuation (CONT) draws nothing. An end without a joint is
drawn short (`VoxelGeometry.shortEnds`): 0.5 voxel from a block face it butts, 1 voxel from another cable's body it lies
on; boxes, routes and links are as laid. Every jacket's sprite has a dark rim along its edges for its width
(`textures/block/cable/rim/<base>_<width>.png`, written by `tools/cable_rim_sprites.py`, checked by
`CableRimSpriteTest`), so bodies side by side read as two; the plain bases (cable, thermal) also carry near-black stripes
along the cable, 80:20 (Baughn 2026-12-03: every cable striped, so a crossing shows which way each runs; VHV keeps its
own, the 1 kV cable its twist). Where a cable climbs (over a cable it rests on, up a step, from the floor up a wall),
`CableKnees` joins the single-segment pieces of a block meeting at right angles in the plane of the thickness
(a joint at one end of each knee, no other piece at its corner) into one chain drawn by `VoxelGeometry.sweep`: a knee
over the top is rounded at half the thickness (inner corner sharp) so the stripes bend round it; a knee at the foot
(bending toward the cable's back) is mitred, so the cable hugs what it climbs (Baughn: a climb drawn as boxes read as a
stub on a four-way hub; a rounded foot left a void). Only drawn; boxes, picks and links are the pieces' own. A knee
without room for its radius splits the chain there; pieces with several segments, hung or with an end drawn short stay
boxes (`CableShapeTest.knees`, `RestCases` `rest_lay_cross_cable`, `rest_lay_flush`).
A climb meeting a block face (AdventurAgent 2026-12-03): a lay's consecutive pieces across a face whose ends don't meet
(the riser lies on the face, reaching past the run's end) are joined by a TOUCH flagged `OWN` (`CableLinks.laid`), which
draws no bridge band; `CableMarks` gives the riser a `KNEE` hint (end, face), from which `CableKnees` adds the leg up to
the face so its top knee rounds in its own block. A riser on a block face rests on a support across that face, flush in the layer under it (Baughn 2026-12-04: rests may cross a block
face; the block border had made the data layout a game rule): `Rests.of` records it (its layer one voxel outside 0..16,
NBT `restx`), `Router.held` and `Router.solidBeyond` hold a step on a face plane on a support there, flush only (no pad
across a face), and `VoxelNode.settleRests` wakes the blocks beside that rest across a face, so taking the support
away breaks them (`RestCases` `rest_lay_flush_edge_low`, `rest_break_support_across`, `rest_break_whole_across`; a
block broken whole wakes them from `onBreakBlock`). Not woken: a block in a chunk that isn't loaded, and blocks beside
one the converter's revert takes back (it removes the node first); those break at their next change. A drop that stands a voxel off
the face (an odd-sided run) is still a free span, drawn as routed when short (`CableHang.shortDrop`). The OWN touch also
marks both pieces' ends at the corner joined (not drawn short). The riser's contact with the run it crossed links nothing
(frozen links). A cut drops body joints, so cutting the riser loses the OWN touch, as with any TOUCH.
Only joints that link are drawn: frozen, every stored joint but a rule's own; under the rules, those the last connect
confirmed (`CablePart.unlinked`, `CableMarks.noteLinked`); a terminal's only where the kinds match now
(`VoxelNode.terminalJoins`: a signal cable on a power pin, an LV cable at a machine's side that takes nothing show
nothing, and that end is drawn short). The server derives the marks after every connect (and its voxel neighbours'
when the rules' record ran), when a machine beside connects or drops its links (`newConnectionAt`,
`externalDisconnect`, `connectPeerPins`), and when a joint forget in `CableLinks` removed something
(`CableLinks.changed`); a change asks for a publish. Not on a publish itself (the thermal glow publishes often). Not
drawn: a splice across a block face; marks over a hung span, and the short ends of a hung piece (the sag is drawn
along a curve the boxes don't follow). Tests: `FittingsTest`,
`VoxelCases.joints` (checker), `CableMarkCases` (GameTests: joined tee, touch, pin publish their marks; unjoined none),
previews `CableLookPreviewTest`.

## Tests

- Unit (`src/test/java/mods/eln/node/voxel/`): `CableRouterTest` (floor, hole, wall climb, bump, sealed box gives up),
  `PipeRouterTest` (obstacles, ports, floor preference, sealed cube in/out gives up in time, slow world, waypoints),
  `CableArmsPropertyTest` (jqwik: arms are one conductor open exactly at linked edges; perpendicular cables touch iff
  linked both ways; knuckles sit on an edge), `ChiselBrushTest` (every shape, size, axis and hit voxel: inside the
  block, volumes, flat/tunnel boxes, brush validation). MNA lines ending at ground: `sim/mna/TopologyTest`
  (`lineEndingAtGround`, `lineGroundedAtBothEnds`), `MnaPropertyTest.lineCollapseKeepsThePhysics`.
- `CableContinuityTest`: random small worlds (blocks, ledges, old cables and pipes, every third one hops across several
  old cables), a route laid as the kit lays it, drawn by `VoxelGeometry`; every voxel boundary a straight run crosses is
  cut either side (no gap, no jog, no step in size past the run's slope), and the drawn route is one piece. Fails on any
  finding (`-PcableContinuity=FILE` writes the report, `-PcableContinuityReportOnly` doesn't fail,
  `-PcableContinuityPictures=DIR` draws the findings; the old drawing had them at hung spans). Ends are even voxels, as
  clicks are (`RoutePreviewDriver` snaps them): the router finds no path from an odd one. After these scenes come rooms
  (`room`, seeds from 1000, `-PcableRooms=N`, default 120; and `FOUND`, those that found a fault): ends on any face of a
  closed room with blocks, cables and pipes in it, every cable size its spec gives, with rests or without. A span hung
  round a corner is cut square across itself (`sections`), not along the axes.
- `CableShapeTest`: the same scenes' shapes (no fold, no kink at a smooth ring, frames square, mitres within their cap,
  supported stretches inside the laid boxes, hung ones and corner boxes clear of blocks, corner boxes with volume (or
  flat where the runs' ends on them share an area) and the chains' whole sections on their faces, the route covered, deterministic; free spans the solver found no curve for
  are counted, and more than a few fail, `CableHang` having got too strict; a knee over an edge with room for it is a round quarter turn), the CAD checker over every block laid
  through, a device cut at a random place out of each straight stretch, and the pieces' stored slices put back together: ring for ring the shape, every box once, sound as
  stored. `outerCornersOnABlockBoundary` checks OuterCornerBoundaryTest's corners, every tier's size, against the layers
  that test keeps clear; `aHangLandingJustBeforeABoxedCorner` a box that takes a hang's landing. `-PcableShape=FILE`,
  `-PcableShapeScenes=N` (default 60), `-PcableShapeDebug=SEEDS` (`-i`: lines starting SHAPEDBG). `ShapeStorageTest`:
  the slice through saves, the stream and an older reader, what isn't stored, the stripes.
- GameTests `gametest/cases/CableCases.java` (currents vs six-node to 0.1%): "voxel cable straight / inner corners /
  outer corners / tee", their "converted ..." and "reverted ..." variants, "voxel cable burn chain" (exactly one of 6
  burns), "routed cable over a wall", "cable kits", "six-node device hosted in a voxel block", "break a device in a
  mixed voxel block", "thermal cable converted", "cable through a fence and under a slab", "cable up a staircase",
  "chisel a cable hole through a wall", "chisel brush shapes" (flat 16 + 16 voxels, tunnel 256 and put back 64, sneak
  + right-click puts back and keeps the brush, the brush packet: held chisel only, invalid ignored), "fence joins an imitated fence", "a short cable piece beside a resistor stays cool", "converted wall device round two corners"
  (every order), "converted cable under water", lamp round two corners (six-node / converted / reverted).
- `gametest/cases/VoxelDeviceCases.java`: the devices placed anywhere since a0d38750: sizes and pins of each (logged), a
  click in the middle of a free face puts each off centre too, leaving the face's slot empty (#515), lopsided bodies turn with the front; relays switch a
  resistor's current, probes read through their pins, a thermal probe reads a hot Copper Thermal Cable, temperature probes
  by their slot, wireless link, timer, LED vuMeter and switch, ground and hub currents, sockets and anemometer walls only;
  devices put in line on an LV run (relays switch, a probe reads, the cable kept) and tapping a cable beside them.
- `gametest/cases/PipeCases.java`: `pipe_boiler_to_turbine`, `pipe_two_in_one_block`, `pipe_routed_over_a_wall`,
  `pipe_join_mid_run`, `pipe_kit_crafting`, `pipe_burst_vents`, `pipe_valve`, `pipe_adapter_capability`,
  `pipe_valve_by_player`, `pipe_kit_pickup_merges`.
- `gametest/cases/PipeTransmitterCases.java`: `pipe_transmitter_floor_pressure` (a route laid to the port, pressure,
  volts on its signal cable, Jade, the screen's full scale clamped and kept by NBT), `pipe_transmitter_wall_temperature` (wall, signal pin down,
  temperature; a ceiling one not connected), `pipe_transmitter_break_and_refuse` (lattice snap, drop, pipe stays,
  refused in mid-air and on a pipe), `pipe_transmitter_joins_a_run` (a route from its port joins a run mid-way), `pipe_transmitter_lab_fixes` (beside or under a
  pipe, aim, a second route refused, Jade's headline, the creative tab).
- Benchmark `gametest/bench/CableBench.java` (id `cable_bench`): `runGameTestServer -PelnBench=out.json
  [-PelnBenchLabel=x] [-PelnBenchConvert]`; when set, it is the only test registered
  (`ElnGameTests`). ~20k cables; phases steady, churn, fault, teardown.

## Gotchas

- Javadocs cite `notes/cables/*.md` and `notes/pipes/DESIGN.md`; those design notes are not in the repo.
- `CableConverter`'s class javadoc still says blocks with anything but cables are skipped; since 1e0a6280 devices are
  hosted and only the reasons above skip.
- The light level of node blocks comes from a cache written on the server thread (`node/NodeBlock.java`): the light
  engine thread must not read nodes (a mass conversion killed the light worker, 7dea5329).
