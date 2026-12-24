# REVIEW.md: what a pre-push review checks in Electrical Age

Read by the reviewer subagent before a change is enqueued (wiki proc/merge-queue). Its first question is whether
the change **adds a second way to do something that already exists**: a helper, a test fixture, a UX. Use the
canonical pieces below. If one doesn't fit, extend it, or say in the commit why not. Don't copy it.

Kept current by the weekly consolidation (first: 2026-11-21). When a finding keeps coming back in review, add it
here.

## Canonical helpers (use these, don't re-write them)

| Need | Use | Not |
|---|---|---|
| A load whose resistance follows the line or a demand every step (U^2 / P) | `Resistor.setRWithin(r, share)` (keeps small moves either way); a motor whose demand hunts with its flow: `sim/AveragedDraw` (1 s mean, at once on start/stop); `/elnlab mnastats` names what rebuilds | `setR` every step without need: a change is a low-rank update of the circuit's matrix (`SubSystem.lowRank`), but a change over 100x, a switch or more than 8 resistors changed rebuilds it (an inline pump cost Incognito 1.7 ms a tick before) |
| Route a cable or pipe (A*) | cables: `node/voxel/SurfaceRouter` (the one move rule `Leg.legal`; `replay` checks a route by it; a placement's preview `SurfaceRouter.Placement` with its world cache `RouteCache`), reached through `CableRouter.route` / `Router.surface`; pipes: `Router.free` (the one step rule `Router.freeRefused`; `Router.replayFree` checks a route by it); what's in the way: `RouteView.obstacles`, `hard`, `wires` (and `freeAround` a junction); a cable route's own earlier legs in its way: `OwnLegs` | another pathfinder or a second move rule; a cable-only or pipe-only copy of a router step or of the obstacle test. `LegacySurfaceRouter` is the cable router before, lab only (`/elnlab routecompare`, `SurfaceRouterLabTest`): it goes once the route lab no longer compares against it (with the client-side routing study's end) |
| Check a route a client sent | `CablePlacer.validated` (SurfaceRouter.replay from the plan's ends), `PipePlacer.validated` (Router.replayFree), behind `RoutePlacer.Spec.validate`; for every kind `RoutePlacer.unready` (size, loaded) and `mayNotBuild` | a second check of steps |
| A kit's route UX (start, waypoints, finish, undo, lapse, preview) | `node/voxel/RoutePlacer` with the kind's `RoutePlacer.Spec` (`CablePlacer.ROUTE`, `PipePlacer.ROUTE`); the preview `KitPreview.tick`; laying `Laying.lay` (joins included) | a per-kind plan, plans map, click handler or preview tick; a kind check (`pipe()`) in a caller instead of a spec hook |
| A tank on a vehicle (its node, contents to and from TankContents, heat to the local ambient, burst; docking at a Tank Loading Station) | `oil/TankVessel` (the Tank Minecart, the pressure tank cars); the one docking rule `TankVessel.tick(owner, still)` (burst, dock after standing still, undock when off the station, heat while undocked; the vehicle gives `DockedTank.stationUnder` and its standing-still test); its Jade lines and burnable boilerplate are `DockedTank`'s defaults (`waila`, `undock`, `gone`, `getBurntKind`, `repair`) | a vehicle with its own node, `rebase`, `exchangeHeat`, standing counter or dock/undock bookkeeping |
| Do two fluid ports couple | `FluidWorld.couples(p, q)` (the rule the rebuild's plan uses); in the world: `FluidPlacement.partners(level, p)` (its block lookup `FluidPlacement.portsAt`; a multiblock with ports on several blocks, its ghosts included, implements `fluid/GhostPortHost`; a vanilla block entity with ports, `FluidPlacement.PortBlockEntity`); is one port taken: `FluidPlacement.coupled(level, p)`; the topology: `FluidWorld.plan` | another facing / opposite-face / same-spot check by hand (PipePlacer, FluidPlacement and TankElement each had one); `!partners(level, p).isEmpty()` spelled out; an instanceof case per multiblock in `portsAt` |
| A device with one static model and nothing animated | `node/transparent/FrontDrawnRender` (the descriptor implements `FrontDrawnRender.Drawn`) | a new `XRender` whose draw() is `front.glRotateXnRef(); desc.draw();` |
| A static model with a sight glass showing its liquid | `oil/SightGlassRender` (the descriptor implements `SightGlassRender.Glazed`, the element `SightGlass.Host` and publishes `SightGlass.of(vessel)` when it `differs`; the model has a white `level` part with its origin at the glass's foot and a .txt `height`) | a level painted into a texture; another fill float and render pair |
| A machine with power/run LEDs and an on/off lever (its element sends powered, running, lever) | `node/transparent/LeverMachineRender` (the descriptor implements `LeverMachineRender.Drawn`; extend it for more, as `PolymeriserRender` does for its stirrer) | another `XRender` with its own lever `Travel` and the same three-boolean `networkUnserialize` |
| What a tank's contents drop as, and a vessel's Jade lines as a tank's | `oil/TankDescriptor.dropStack(node)` (plain if fresh or over burst; the tank, the Tank Minecart), its rule `TankDescriptor.kept(node, burstPa)` (a vehicle's tank: `TankVessel.dropContents`), `TankDescriptor.putProbe` (the rating and burst warning in its pressure line; the tank; a vehicle's tank: `TankVessel.putProbe`) | another empty/burst check before `TankContents.of`; a copied Pressure/Contents/Liquid block |
| The Iron or Alloy Tank by tier; a tank vehicle item's tooltip | `TankDescriptor.tier(alloy)`; `TankDescriptor.vehicleTooltip(contents, volume, out)` | `getDescriptor(alloy ? ALLOY_ID : IRON_ID)` with a cast; the contents/rating/hint lines spelled in the item |
| A pressure rating in text (tooltips, Jade) | `EaUnits.rating(workPa, burstPa)` ("20 bar, bursts at 50 bar": a Jade value, under the key "Rated"), `EaUnits.ratedLine` in a tooltip ("Rated 20 bar, bursts at 50 bar"); both translated | another "working/burst" wording; an untranslated `String.format` |
| A machine without power in Jade | the element implements `node/PoweredDevice` (`powerLoad`, `nominalVolts`, `switchedOn` if it has a switch); `VoxelProbe.lines` puts "State: No power" first; `NoPowerCase` checks every one | a new device's own "No power" line or threshold (still to fold: the servo's and computer's state texts, the `getOrDefault(State, "No power")` fallbacks of the resin collector, steam cracker, polymeriser and desulfuriser, the wire drawing / pipe bender NO_POWER status, the charger's POWERED_SHARE and the smelter's CONTROL_MIN; Jade's headline overrides them under 2 %) |
| A heat furnace's flue in Jade | `fluid/Flue.jade()` ("Piped, 1.20 bar" / "Open stack"; null with no node, which ProbeLines skips) | the piped/open-stack line spelled in the furnace |
| Item custom data (counters, lengths, settings) | `generic/ItemNbt`; data a tooltip or stacking depends on and other mods may read (a tank's contents): a typed component in `ElnRegistry.DATA_COMPONENTS` (`TANK_CONTENTS`), read on placing by `TransparentNodeElement.readItemStack` | hand-rolled `CustomData` get/put in the item class |
| Numbers with units in text | `api/Meters` (`volts`, `amps`, `watts`, `joules`, `ohms`, `celsius`, `kelvin`; another unit: `of(v, "Hz")`, "1.50 kHz", the prefix after the space; `number` only for a gain or ratio) for a bare value; `misc/Utils.plot*(header, v)` only for the padded meter lines built from them | `String.format("%.2f kV", …)`, `(int) w + " W"`, `Utils.plotValue(v, "W")` (gone 2026-12-19: it was Meters.of), `plotPower("", w).trim()`, a local `fmt()` |
| A cable cross-section in text | `CableSpec.mm2Number(mm2)` ("2.5", "4") | a local `fmt()` dropping ".0" |
| A power tier's voltage (48 V … 11 kV) | `node/voxel/CableSpec.voltsLabel(tier)` ("48 V", "11 kV", as the device names show it; readings use Meters.volts) | `(int) v / 1000 + " kV"` |
| Comparing or stepping power tiers | `CableSpec.rank(tier)`, `CableSpec.POWER_TIERS` (voltage order), `stepTier`/`clampTier` (the 1 kV tier is index 7) | `tier <= maxTier`, `tier + 1`, loops `1..4` |
| Temperatures | Tc scale (K above ambient, thermal loads): `Utils.plotCelsius(t)`; absolute °C: `Meters.celsius`; a difference: `Meters.kelvin` | `plotValue(t + Tamb) + "°C"`, `"%.0f °C"`, plotCelsius on an absolute °C or a difference |
| Percent | `Utils.plotPercent(share)` ("50 %"; 1 is 100 %) | `(int) (x * 100) + "%"`, `tr("…%1$%", round(x * 100))`, `plotPercent("", x).trim()` |
| A fluid pressure in text (Jade, tooltips, the multimeter) | `EaUnits.pressureLine(node)` ("2.00 bar of steam, 120 °C", Jade's Pressure line), `EaUnits.pressureOf(node)` (no temperature: where it shows apart) or `pressureOf(pa, contents)` (a saved reading); a warning goes after it | `String.format("%.2f bar of %s, %s", …)` or another spelling of it |
| Fluid amounts and contents | `sim/fluid/EaUnits` (`volume`, `tank` for "fill / capacity", `contents`, `composition`, `steamGrams`; viscosity: `viscosityText` for a value, `viscosity(node)` for a container's line, `putViscosity(probeLines, node)` to put it in Jade (a headline if a layer is thick, else a detail: the one rule); the scale: `LITRES_PER_MB`, `KG_PER_MB_WATER`, `STEAM_MB_PER_WATER_MB`) | `+ " mB"` or `"%.0f / %d mB"` by hand (EaUnits switches to buckets at 1000 mB); a restated 6.75e-5 or 67.5; a headline-or-detail choice on the viscosity text ("heat or dilute", "thick", ";") |
| Telling the player something | Transient (a refusal, "needs X", a mode toggle, out of range, a passing reading): the action bar, `player.sendOverlayMessage(Component.literal(…))`; why a kit click failed: `KitPreview.note` (the kit's preview owns the action bar). Chat (`Utils.sendMessage`) only for what is read later: meter readings, multi-line reports, lasting warnings, commands and debug | `Utils.sendMessage` for a refusal |
| Voltage tiers | `Eln.LVU/MVU/HVU/KVU/VVU` (48, 230, 400, 1000, 11000 V) | a literal 50, 200, 800 or other old 1.12 voltage in code or comments |
| Wrench turning | six-node: `SixNodeElement.onBlockActivatedRotate` (`wrenchStep` for half turns); transparent: override `TransparentNodeElement.wrenchTurn`; voxel: `VoxelNode.wrenchTurn` (a device off centre; a fitting's head: `wrenchTurn(part)`); fluid devices: implement `fluid/FluidPlacement.Turnable` (the base wrenchTurn turns it); a wire's brush: `SixNodeElement.brushPaint` | a per-device rotate handler; a wrench turn in onBlockActivated |
| GUI text colours | `ElnScreen.LABEL`, `ERROR_TEXT` (a fault, a missing input), `ERROR_TEXT_BRIGHT`, `OK_TEXT` (at work) | a literal `0xFFA02020` / `0xFF206020` in a screen |
| A battery-charge bar | `client/gui/EaGauge.chargeBar` (`chargeColor`) | another bar fill or charge palette |
| Is anything on a signal input; its default when nothing is | `NbtElectricalGateInput.isConnected()`, `normalizedOr(unconnected)` | `getConnectedComponents().isEmpty()` / `connectedComponents.count() > 0` inline |
| Clamping | `misc/Utils.limit` (also to [0, 1] and an acos argument to [-1, 1]); a sensor reading's share of full scale: `PipeSensorPart.share(reading, scale)` | another local `clamp`/`clamp01`, an inline `Math.max(0, Math.min(1, x))` |
| A route kit item (cable, pipe, track) | `node/voxel/KitItemBase` (one per slot, the length bar, the name with its length, no vanilla repair, `useOn` to the kit's `place`) | the bar/name/repair overrides or the server-click skeleton copied into a new kit item |
| Do two voxel boxes overlap; is a point out of a box | `VoxelNode.overlaps(a, b)` (int boxes); `Router.out(q, lo, hi)` (lattice points) | another `overlap`/`intersects` or a six-way inline comparison |
| A snapshot box round route points | `RouteView.Around.blockBox(points, pad, up)` (`Around.box` for the preview's) | floorDiv min/max per axis by hand (RouteBench passes its own `up`, so its box still differs from `Around.box` on purpose) |
| Vector arithmetic on double[3] in voxel geometry | `VoxelGeometry.add/sub/scale/lerp/dot/cross/axpy`, distance `VoxelGeometry.dist` (CableHang held both until 2026-12-12) | a class's own copies (CableKnees' are the old drawing's, going with it at the next MC version: PORTING.md) |
| Turning a cable's frame onto the next run's direction (least rotation) | `CableShape.turned(t1, t2, vs…)` (the vectors themselves on a straight run, null on a hairpin), over `CableHang.rotate` | a cross/atan2/rotate step written out again (`twisted` and `mitre` each had one until 2026-12-19) |
| A unit vector in voxel geometry (cables, hung spans, knees) | `VoxelGeometry.unit(v)` (zero length: up), `unit(v, fallback)` where up would be wrong (a normal off a vertical tangent) | a local `unit`/`norm` with its own zero-length answer (CableHang's gave x, VoxelGeometry's up) |
| Dot and cross products in voxel geometry | `VoxelGeometry.dot`, `VoxelGeometry.cross` | a local copy (CableHang had both, CableKnees `dot`) |
| The axis of a face or direction (3D value) | `CablePart.normalAxis(face)`; in the routers `CableRouter.axis(dir)` (-1 maps to y there) | another switch or `dir < 2 ? 1 : …` table |
| A saved or computed value that may be NaN/infinite | `misc/Utils.finiteOr(v, fallback)` | `if (isNaN(x)) x = 0; if (x == POSITIVE_INFINITY) …` |
| What a port is for (the HUD line when pointing at it) | a flange: `FluidPort.labelled` / the helpers' `.label(…)` (`DeviceInlet`, `DeviceOutlet`, `PortBridge`, `Flue`); a terminal: the element's `portLabel` (six-node `(lrdu, offset)`, transparent `(side, lrdu, leftward)`); the kind alone: `node/PortLabels`; finding the aimed port: `node/voxel/PortAt` (on the kit placers' picks) | another port-name table, a per-device hover handler or a Jade line naming ports; a new flange without a label (`PortLabelCases` fails) |
| A kit's click beside a machine that goes to the machine's port | `CablePlacer.nearPorts(pos, face, …)` for the neighbours, `PORT_REACH`, `snapHit`; the port: `CablePlacer.snapToPort`, `PipePlacer.snapToPort`; are two blocks one fluid machine: `FluidPlacement.deviceAt(level, pos).machine()` | another neighbour loop or reach |
| A client packet to the server | `ElnNet.sendToServer(byte[])` (or the stream form) | a ByteArrayOutputStream filled only to be sent |
| Anything a pipe does by its kind (grid width, volume, conductance, ratings, stock) | `PipeSpec` (an old tier's: `PipeSpec.ofTier(tier)`; stock: `stockPerVoxel`, `stockPerBlock`) | a per-tier array; `16 * stockPerVoxel()` |
| Put a part in a block (a new voxel node, or into one there) | `node/voxel/Laying.place` | a VoxelNode made by hand |
| Kit recipes | `node/voxel/KitRecipes` | a per-kit recipe skeleton |
| Merging kits and overhead cable (any place two of a kind meet; `Pourable`) | `KitItem.pour`, `poursWhole` (would it all go in), `tidy`, `pourIntoSlots`, `closing`, `clickedKit`, `onPickup` | a top-up loop with `setLength`, a per-item pickup or click merge |
| What the crosshair, a click or an item's click is on in a voxel block (Jade, outline, break, tool, right-click, middle-click, kits, Toolbag, valves, device placing) | `node/voxel/VoxelPick` through `VoxelNode.aimed(eye, hit)` / `VoxelNodeEntity.aimed(eye, hit)` (by the line of sight; the eye: `VoxelNode.eyeOf(player)` on the server, `VoxelOutline.aimed` on the client, `VoxelNodeBlock.aimedBy` where the server must trace); with no viewer `VoxelNode.aimed(x, y, z)`, `partAt`; where on the part (a branch, a join, a valve, a pin): `VoxelNode.met(eye, hit)`, the place the line met it, not the hit; a click kept for later keeps its eye (`ToolbagItem.Click`, `RoutePlacer.use(…, eye, …)`); Jade's per-part entries and the client's choice: `compat/jade/VoxelProbe` | a loop over `parts` or device boxes with `VoxelPart.contains` (the old `elementAt`), an "element, then part, then element grown" order, a first/last-match rule, a tie broken by list index, a pick by the hit point where there is a player |
| Which block a player looks at, where it may be a voxel block (a preview, a label, an item's own trace) | `node/voxel/SightLine.pick(player, reach)` (past a voxel block's outline the ray only brushes, as the client's crosshair; an item's `getPlayerPOVHitResult` does so by itself); in a block the client named without its ray (breaking, a left-click): `VoxelNodeBlock.aimedBy`, `SightLine.pickIn` | `player.pick(…)` or a `level.clip` of its own |
| A device that may stand on another EA device or a pipe | `TransparentNodeDescriptor.onDeviceOrPipe(below)` from its `isFloor` (the Boiler, the Condenser Coil) | its own `instanceof TransparentNodeBlock \|\| VoxelNodeBlock` check |
| An opening in a device model's solid (a cup, a trough, a duct, a bore you can see into) | `org.erisia.cad.Hollow.hollow(solid, faces, wall)` (one closed concave solid); a dark bore: a tube with a thin dark disc down it (docs/cad.md) | a face left out (`Box.skip`, `Frustum.open`: runtime voxel geometry only), an inside-out wall, a lone face |
| Leaving hidden faces out of a model | the OBJ writer's culling pass (`org.erisia.cad.Cull`, after the checker; a blended part is `NodeModel.seeThrough`) | a solid shortened or left open to save faces |
| GameTest ids | `gametest/cases/Ids` | a per-file `transparent(String)` / `six(String)` lookup |
| GameTest world access | `TestContext` (`at`, `floor`, `placeSix`, `player()`, `holding`, `nodeAt`/`voxelAt`/`voxelByEntity`, `reload` (save and load a node, unchecked), `useOn` (the held item clicked on a block), `rightClick` (a whole right-click: the block, then the item), `kitClick` (a kit's click as a player, snapped over the point), `drops(p, r)` (the item stacks lying near p, taken), `saved(entity)` / `load(entity, tag)` (an entity's tag round trip, as a chunk save and load or `/data merge`), `source`/`setVolts`, static `field` (by reflection, up the class chain); docs/testing.md); six-node electrical fixtures `Wp9aCases` (`orient`, `load`, `resistor`, `current`); `Wp10aCases.rs()`/`off()`; shaft lines `ShaftSteamCases.turbineLine`; HP plants `HpPlantCases.hpTurbine`/`condensateOut`/`WallMeter`; steam in pipes `PipeCases.steam` | per-file `node(ctx,pos)`, `player(ctx)`, `FakePlayerFactory.getMinecraft(level)` (that is `player()`), convertOnLoad set and restored by hand (that is `inVoxelBlocks`), `click`/`kitClick` (snapTo, XPlacer.use, snap back), `source(u)`, `resistor()` or reflective `field()` copies; a hand-written `setVoltageId` packet |
| The fake player standing somewhere in a GameTest | `TestContext.withPlayerAt(p, at, yaw, pitch, body)` (back where it was, also on a throw); a kit's preview aimed at a point: `previewAt` | `snapTo` there and back by hand (a few old cases still do: PipeCases, PipeBreakCases, FittingPinCases, VoxelPickCases) |
| The fake player in another game mode in a GameTest | `TestContext.inGameMode(p, mode, body)` (the mode it had back, also on a throw) | `setGameMode(CREATIVE)` on `player()` left so, or put back by hand |
| A GameTest load held at a voltage without a block | `TestContext.hold(load, u)` (static; take the source out when done) | `new VoltageSource(…)` and `addElectricalComponent` by hand (`MpptCases` adds its parts as one batch) |
| A tank or rails in a GameTest | `PlumbingCases.tank(ctx, IRON_TANK, p, front)` (`OilOnPipes.tank` turns its back somewhere); `TankCartCases.rails` (a row, round its stations) | `placeTransparent`, `front =`, `reconnect()` for a tank; a loop setting `Blocks.RAIL` |

## Invariants

- **One UX per player action.** Placing cables and pipes is one interaction (kits, waypoints, undo, lapse), and route
  results and failures appear in the same place. A new placement or configuration path matches the existing one, or
  the change says why it's different and Baughn agreed.
- **Text the player reads uses the canonical formatters,** so the same quantity reads the same everywhere (same
  unit, prefix and precision). Check the GUI JSON `sample` of a fixed-width line when its text changes.
- **A crafting recipe's result is exactly what one unit from each slot makes, and a stack lying in a crafting grid is
  never changed in place.** A result that counts more than the grid takes is a dup in every container that isn't
  vanilla's (AE2's terminal, the Crafter); a grid stack changed without `slotsChanged` leaves a stale result, and
  taking a result no recipe gives hands the grid's stacks back doubled (`ResultSlot.onTake`). Merging and filling
  kits goes through `KitItem.pour` / `KitItem.owned`, which keep out of grids, result slots and other mods' ghost slots.
- **GameTest outcomes don't depend on neighbours** (21-block padding; Baughn). Cases that differ only in parameters
  are rows of one parameterised case (see `HpPlantCases.addTo`), not copies.
- **Every solid of a device model is closed** (Baughn 2026-12-08: "there should be no zero-volume parts to a model";
  `Checker.closure`, run by generateCadModels). A cap that z-fights is sunk or shortened by a hair, never reopened.
- **The simulation runs in unloaded chunks too:** nodes stay. A test or feature that assumes otherwise is wrong.
- **Comments state the current numbers.** When a tier, rating or recipe changes, grep the comments and docs too:
  stale "800 V" comments outlived the 400 V anvil by three weeks.

## Findings that keep coming back

- Unit formatting re-done locally (consolidation 2026-11-21 found 5 voltage formatters, 3 Celsius formatters, and
  4 ways of showing percent; folded the same day, todo #553). Use `Meters`/`Utils.plot*`/`EaUnits`.
- Feeding the wrong scale to a formatter: plotCelsius takes the Tc scale, so an absolute °C or a difference read
  20 °C off (the tank's and servo's thermometers, the turbine's dT, until 2026-11-21).
- Hard-coded GUI colours (the error red `0xFFA02020` was in 8 places; now `ElnScreen.ERROR_TEXT`). Put a named constant in `ElnScreen`.
- Copy-pasted GameTest fixtures (sources, resistors, `node()`, `player()`; folded into `TestContext` 2026-11-21). Use or extend `TestContext`.
- Copy-pasted Element/Render/Container pairs differing only in constants (capacitor vs inductor, six-node vs
  transparent power capacitor). Parameterise the descriptor instead of copying the class.

## Known duplication not yet folded (don't add to it)

The Tank draws and publishes its layered glass itself (`TankDescriptor.drawGlass`, `TankElement.layerSignature` and
its wire code): the same layers as `oil/SightGlass`, which the Still Pot and Column base use. Fold the tank onto
`SightGlass` (write/read/differs/draw) rather than adding a third.

`EaUnits.compact` (two significant figures, no prefix) stays beside `Meters.number`: fluid units switch unit
themselves (mB to B, g to kg), and Meters.number would print "120m mB". Descriptor tooltips that state ratings in
prose (`"%.0f V, %.0f W"`), amps in cable and winding names (`"%.0f A"`) and mB/s rates are not yet on the formatters.
Many Jade lines still use the padded `Utils.plot*("", v)` (trailing spaces in the value); new ones use `Meters`.

Two cylinder builders stay: `Mc.prism`/`tube`/`ring` (cadmodels, `Mesh` polygons, ported corner for corner from
mcmodel.py, so their output is hash-pinned) and cad's `Frustum`/`Ring`/`Sweep` (`Solid`s with faces). New device
models use `Mc` for plain prisms and tubes, and `Frustum`/`Sweep` only where a coil, a taper or a sweep needs them;
don't add a third, and don't merge the two (Baughn, consolidation 2026-12-19 G11).
